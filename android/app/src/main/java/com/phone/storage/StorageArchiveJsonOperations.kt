package com.phone.storage

import android.util.Base64
import android.util.JsonReader
import android.util.JsonToken
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Bounded ZIP and JSON operations confined to an approved filesystem root. */
object StorageArchiveJsonOperations {
    private const val MAX_FILE_BYTES = 1_048_576L
    private const val MAX_ARCHIVE_BYTES = 10_485_760L
    private const val MAX_ENTRIES = 100
    private const val MAX_PATH_CHARS = 2048

    fun execute(root: StorageRoot, tool: String, args: JSONObject): JSONObject = when (tool) {
        "phone_validate_json" -> validateJson(root, args)
        "phone_patch_json" -> patchJson(root, args)
        "phone_compress_files" -> compress(root, args)
        "phone_extract_archive" -> extract(root, args)
        else -> throw IllegalArgumentException("Unsupported archive/JSON operation.")
    }

    private fun validateJson(root: StorageRoot, args: JSONObject): JSONObject {
        val file = resolve(root, args.getString("relativePath"))
        require(file.isFile && file.canRead()) { "JSON target must be a readable file." }
        val content = readText(file, MAX_FILE_BYTES)
        return try {
            JSONObject().put("valid", true).put("topLevelType", parseStrictJson(content))
                .put("sizeBytes", file.length())
        } catch (_: Exception) {
            JSONObject().put("valid", false).put("error", "The file does not contain valid UTF-8 JSON.")
                .put("sizeBytes", file.length())
        }
    }

    private fun patchJson(root: StorageRoot, args: JSONObject): JSONObject {
        val path = args.getString("relativePath")
        val file = resolve(root, path)
        require(file.isFile && file.canRead()) { "JSON patch target must be an existing readable file." }
        val existing = readText(file, MAX_FILE_BYTES)
        require(parseStrictJson(existing) == "object") { "The existing JSON document must be an object." }
        val patchText = args.getString("patchJson")
        require(patchText.toByteArray(StandardCharsets.UTF_8).size <= 65_536) { "patchJson exceeds 64 KiB." }
        require(parseStrictJson(patchText) == "object") { "patchJson must be a JSON object." }
        val target = JSONObject(existing)
        val patch = JSONObject(patchText)
        val changed = JSONArray()
        val keys = patch.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            target.put(key, patch.get(key))
            changed.put(key)
        }
        val bytes = target.toString(2).toByteArray(StandardCharsets.UTF_8)
        require(bytes.size <= MAX_FILE_BYTES) { "Patched JSON would exceed 1 MiB." }
        StorageFileWriter().write(root, path, Base64.encodeToString(bytes, Base64.NO_WRAP), true)
        return JSONObject().put("success", true).put("changedKeys", changed).put("sizeBytes", bytes.size)
    }

    private fun compress(root: StorageRoot, args: JSONObject): JSONObject {
        val base = File(root.location).canonicalFile
        val archive = resolve(root, args.getString("archivePath"))
        require(archive.parentFile?.isDirectory == true) { "Archive parent directory must already exist." }
        require(!archive.exists()) { "Archive target already exists." }
        val paths = args.getJSONArray("paths")
        require(paths.length() in 1..50) { "Provide between 1 and 50 source files." }
        val sources = ArrayList<Pair<String, File>>()
        val seen = HashSet<String>()
        var expectedTotal = 0L
        for (index in 0 until paths.length()) {
            val path = paths.getString(index)
            require(!hasSymlinkComponent(base, path)) { "Symbolic links cannot be archived." }
            val source = resolve(root, path)
            require(source.isFile && source.canRead()) { "Every archive source must be a readable regular file." }
            require(source.length() <= MAX_FILE_BYTES) { "Each source file is limited to 1 MiB." }
            require(seen.add(path)) { "Duplicate source paths are not allowed." }
            require(source.canonicalFile != archive.canonicalFile) { "Archive cannot include itself." }
            expectedTotal += source.length()
            require(expectedTotal <= MAX_ARCHIVE_BYTES) { "Total uncompressed input is limited to 10 MiB." }
            sources.add(path to source)
        }
        val temp = File(archive.parentFile, ".phone-zip-${UUID.randomUUID()}.tmp")
        try {
            val fileOut = FileOutputStream(temp)
            val zip = ZipOutputStream(fileOut)
            try {
                var total = 0L
                for ((entryName, source) in sources) {
                    zip.putNextEntry(ZipEntry(entryName))
                    val written = FileInputStream(source).use { copyBounded(it, zip, MAX_FILE_BYTES) }
                    total += written
                    require(total <= MAX_ARCHIVE_BYTES) { "Total uncompressed input exceeds 10 MiB." }
                    zip.closeEntry()
                }
                zip.finish()
                zip.flush()
                fileOut.fd.sync()
            } finally {
                zip.close()
            }
            require(temp.length() <= MAX_ARCHIVE_BYTES) { "Compressed archive exceeds 10 MiB." }
            if (!temp.renameTo(archive)) throw IOException("Unable to publish the completed archive safely.")
            return JSONObject().put("success", true).put("archivePath", archive.relativeTo(base).invariantSeparatorsPath)
                .put("fileCount", sources.size).put("sizeBytes", archive.length())
        } finally {
            temp.takeIf { it.exists() }?.delete()
        }
    }

    private fun extract(root: StorageRoot, args: JSONObject): JSONObject {
        val archive = resolve(root, args.getString("archivePath"))
        require(archive.isFile && archive.canRead()) { "Archive must be an existing readable file." }
        require(archive.length() <= MAX_ARCHIVE_BYTES) { "Compressed archive is limited to 10 MiB." }
        val destination = resolve(root, args.getString("destinationPath"))
        require(destination.parentFile?.isDirectory == true) { "Destination parent directory must already exist." }
        require(!destination.exists()) { "Destination already exists; extraction never overwrites files." }
        val staging = File(destination.parentFile, ".phone-extract-${UUID.randomUUID()}")
        if (!staging.mkdir()) throw IOException("Unable to create a safe extraction staging directory.")
        var committed = false
        var count = 0
        var total = 0L
        val seen = HashSet<String>()
        try {
            ZipInputStream(FileInputStream(archive)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    count++
                    require(count <= MAX_ENTRIES) { "Archive exceeds the 100-entry limit." }
                    val name = entry.name
                    require(name.isNotBlank() && name.length <= MAX_PATH_CHARS && !name.startsWith("/") &&
                        !name.contains('\\') && !name.contains('\u0000')) { "Archive contains an unsafe entry path." }
                    val normalized = if (entry.isDirectory) name.removeSuffix("/") else name
                    require(normalized.isNotBlank() && normalized.split('/').none { it.isBlank() || it == "." || it == ".." }) {
                        "Archive contains a path traversal entry."
                    }
                    require(seen.add(normalized)) { "Archive contains duplicate paths." }
                    val target = File(staging, normalized).canonicalFile
                    require(SafePathResolver.isWithinRoot(staging.canonicalFile, target)) { "Archive entry escapes the staging directory." }
                    if (entry.isDirectory) {
                        require(entry.size == 0L) { "Directory entries must not contain data." }
                        if (!target.exists() && !target.mkdirs()) throw IOException("Unable to create an extracted directory.")
                    } else {
                        require(entry.size <= MAX_FILE_BYTES || entry.size < 0) { "Each extracted file is limited to 1 MiB." }
                        val parent = target.parentFile ?: throw IOException("Extracted file parent is unavailable.")
                        if (!parent.exists() && !parent.mkdirs()) throw IOException("Unable to create an extracted parent directory.")
                        if (target.exists()) throw IOException("Archive file/directory collision detected.")
                        val written = FileOutputStream(target).use { output -> copyBounded(zip, output, MAX_FILE_BYTES) }
                        total += written
                        require(total <= MAX_ARCHIVE_BYTES) { "Expanded archive exceeds 10 MiB." }
                    }
                    zip.closeEntry()
                }
            }
            if (!staging.renameTo(destination)) throw IOException("Unable to publish the extracted directory safely.")
            committed = true
            return JSONObject().put("success", true).put("destinationPath", destination.relativeTo(File(root.location)).invariantSeparatorsPath)
                .put("entryCount", count).put("expandedBytes", total)
        } finally {
            if (!committed) staging.deleteRecursively()
        }
    }

    private fun parseStrictJson(content: String): String {
        val reader = JsonReader(StringReader(content)).apply { isLenient = false }
        reader.use {
            val topLevel = when (reader.peek()) {
                JsonToken.BEGIN_OBJECT -> "object"
                JsonToken.BEGIN_ARRAY -> "array"
                JsonToken.STRING -> "string"
                JsonToken.NUMBER -> "number"
                JsonToken.BOOLEAN -> "boolean"
                JsonToken.NULL -> "null"
                else -> throw IllegalArgumentException("Invalid JSON root value.")
            }
            consumeJson(reader)
            require(reader.peek() == JsonToken.END_DOCUMENT) { "Trailing data after JSON value." }
            return topLevel
        }
    }

    private fun consumeJson(reader: JsonReader) {
        when (reader.peek()) {
            JsonToken.BEGIN_OBJECT -> {
                reader.beginObject()
                while (reader.hasNext()) { reader.nextName(); consumeJson(reader) }
                reader.endObject()
            }
            JsonToken.BEGIN_ARRAY -> {
                reader.beginArray()
                while (reader.hasNext()) consumeJson(reader)
                reader.endArray()
            }
            JsonToken.STRING, JsonToken.NUMBER -> reader.nextString()
            JsonToken.BOOLEAN -> reader.nextBoolean()
            JsonToken.NULL -> reader.nextNull()
            else -> throw IllegalArgumentException("Invalid JSON token.")
        }
    }

    private fun readText(file: File, maxBytes: Long): String {
        val bytes = FileInputStream(file).use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            var total = 0L
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count.toLong()
                if (total > maxBytes) throw IOException("File exceeds the JSON size limit.")
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
        return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
    }

    private fun copyBounded(input: InputStream, output: java.io.OutputStream, maxBytes: Long): Long {
        val buffer = ByteArray(8 * 1024)
        var total = 0L
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count.toLong()
            if (total > maxBytes) throw IOException("Stream exceeds the configured size limit.")
            output.write(buffer, 0, count)
        }
        return total
    }

    private fun hasSymlinkComponent(base: File, path: String): Boolean {
        var current = base
        for (segment in path.split('/')) {
            current = File(current, segment)
            if (java.nio.file.Files.isSymbolicLink(current.toPath())) return true
        }
        return false
    }

    private fun resolve(root: StorageRoot, path: String): File {
        require(path.isNotBlank() && path.length <= MAX_PATH_CHARS && !path.startsWith("/") && !path.contains('\\')) {
            "A safe relative path is required."
        }
        require(path.split('/').none { it.isBlank() || it == "." || it == ".." }) { "Path traversal is not allowed." }
        val base = File(root.location).canonicalFile
        return SafePathResolver.resolve(base, path)
    }
}
