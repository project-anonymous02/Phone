package com.phone.storage

import android.util.Base64
import org.json.JSONObject
import java.io.File
import java.io.ByteArrayOutputStream
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/** Bounded file inspection and text editing within one approved filesystem root. */
object StorageFileOperations {
    private const val MAX_FILE_BYTES = 1_048_576L
    private const val MAX_TEXT_CHARS = 65_536

    fun execute(root: StorageRoot, tool: String, args: JSONObject): JSONObject {
        return when (tool) {
            "phone_file_preview" -> preview(root, args)
            "phone_file_exists" -> {
                val file = resolve(root, args.getString("relativePath"))
                JSONObject().put("exists", file.exists()).put("isDirectory", file.isDirectory)
                    .put("sizeBytes", if (file.isFile) file.length() else JSONObject.NULL)
            }
            "phone_file_hash" -> {
                val file = resolve(root, args.getString("relativePath"))
                require(file.isFile && file.canRead()) { "Hash target must be an existing readable file." }
                require(file.length() <= MAX_FILE_BYTES) { "Hash target exceeds 1 MiB." }
                val digest = MessageDigest.getInstance("SHA-256").digest(readBounded(file))
                JSONObject().put("algorithm", "SHA-256").put("hash", digest.joinToString("") { "%02x".format(it.toInt() and 0xff) })
                    .put("sizeBytes", file.length())
            }
            "phone_compare_files" -> {
                val left = resolve(root, args.getString("pathA"))
                val right = resolve(root, args.getString("pathB"))
                require(left.isFile && right.isFile && left.canRead() && right.canRead()) { "Both compare targets must be readable files." }
                require(left.length() <= MAX_FILE_BYTES && right.length() <= MAX_FILE_BYTES) { "Compare targets must each be at most 1 MiB." }
                val sameSize = left.length() == right.length()
                val equal = sameSize && readBounded(left).contentEquals(readBounded(right))
                JSONObject().put("equal", equal).put("sizeA", left.length()).put("sizeB", right.length())
            }
            "phone_edit_file" -> {
                val file = resolve(root, args.getString("relativePath"))
                require(file.isFile) { "Edit target must already exist as a regular file." }
                val result = StorageFileWriter().write(root, args.getString("relativePath"), args.getString("contentBase64"), true)
                JSONObject().put("success", true).put("path", result.relativeTo(File(root.location)).invariantSeparatorsPath)
                    .put("sizeBytes", result.length())
            }
            "phone_replace_text" -> replaceText(root, args)
            "phone_insert_text" -> insertText(root, args)
            else -> throw IllegalArgumentException("Unsupported file operation.")
        }
    }

    private fun preview(root: StorageRoot, args: JSONObject): JSONObject {
        val file = resolve(root, args.getString("relativePath"))
        require(file.isFile && file.canRead()) { "Preview target must be an existing readable file." }
        require(file.length() <= MAX_FILE_BYTES) { "Preview target exceeds 1 MiB." }
        val bytes = FileInputStream(file).use { input ->
            val buffer = ByteArray(8 * 1024)
            val count = input.read(buffer).coerceAtLeast(0)
            buffer.copyOf(count)
        }
        require(bytes.none { it == 0.toByte() }) { "Binary files cannot be previewed as text." }
        val preview = String(bytes, StandardCharsets.UTF_8)
        return JSONObject().put("preview", preview).put("encoding", "UTF-8")
            .put("truncated", file.length() > bytes.size).put("sizeBytes", file.length())
    }

    private fun replaceText(root: StorageRoot, args: JSONObject): JSONObject {
        val path = args.getString("relativePath")
        val file = resolve(root, path)
        require(file.isFile && file.canRead()) { "Replace target must be an existing readable file." }
        require(file.length() <= MAX_FILE_BYTES) { "Text target exceeds 1 MiB." }
        val original = decodeUtf8(readBounded(file))
        val search = args.getString("find")
        val replacement = args.getString("replacement")
        require(search.isNotEmpty()) { "find must not be empty." }
        require(search.length <= MAX_TEXT_CHARS && replacement.length <= MAX_TEXT_CHARS) { "Text arguments exceed the limit." }
        var count = 0
        var cursor = 0
        while (true) {
            val index = original.indexOf(search, cursor)
            if (index < 0) break
            count++
            cursor = index + search.length
        }
        val updated = original.replace(search, replacement)
        val bytes = updated.toByteArray(StandardCharsets.UTF_8)
        require(bytes.size <= MAX_FILE_BYTES) { "Edited file would exceed 1 MiB." }
        val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
        StorageFileWriter().write(root, path, encoded, true)
        return JSONObject().put("success", true).put("replacements", count).put("sizeBytes", bytes.size)
    }

    private fun insertText(root: StorageRoot, args: JSONObject): JSONObject {
        val path = args.getString("relativePath")
        val file = resolve(root, path)
        require(file.isFile && file.canRead()) { "Insert target must be an existing readable file." }
        require(file.length() <= MAX_FILE_BYTES) { "Text target exceeds 1 MiB." }
        val original = decodeUtf8(readBounded(file))
        val inserted = args.getString("text")
        require(inserted.length <= MAX_TEXT_CHARS) { "Inserted text exceeds the limit." }
        val codePoints = original.codePointCount(0, original.length)
        val offset = args.getInt("offset")
        require(offset in 0..codePoints) { "offset is outside the file's Unicode code-point range." }
        val charOffset = original.offsetByCodePoints(0, offset)
        val updated = original.substring(0, charOffset) + inserted + original.substring(charOffset)
        val bytes = updated.toByteArray(StandardCharsets.UTF_8)
        require(bytes.size <= MAX_FILE_BYTES) { "Edited file would exceed 1 MiB." }
        StorageFileWriter().write(root, path, Base64.encodeToString(bytes, Base64.NO_WRAP), true)
        return JSONObject().put("success", true).put("insertedCodePoints", inserted.codePointCount(0, inserted.length))
            .put("sizeBytes", bytes.size)
    }

    private fun readBounded(file: File): ByteArray {
        val output = ByteArrayOutputStream()
        FileInputStream(file).use { input ->
            val buffer = ByteArray(8 * 1024)
            var total = 0L
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count.toLong()
                if (total > MAX_FILE_BYTES) throw IOException("File grew beyond the 1 MiB operation limit.")
                output.write(buffer, 0, count)
            }
        }
        return output.toByteArray()
    }

    private fun decodeUtf8(bytes: ByteArray): String = StandardCharsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes)).toString()

    private fun resolve(root: StorageRoot, path: String): File {
        require(path.isNotBlank() && path.length <= 2048 && !path.startsWith("/") && !path.contains('\\')) {
            "A safe relative path is required."
        }
        require(path.split('/').none { it.isEmpty() || it == "." || it == ".." }) { "Path traversal is not allowed." }
        val base = File(root.location).canonicalFile
        return SafePathResolver.resolve(base, path)
    }
}
