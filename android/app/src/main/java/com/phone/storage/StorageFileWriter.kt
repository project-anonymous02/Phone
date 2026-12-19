package com.phone.storage

import android.util.Base64
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream

/** Bounded, app-root-only file mutations. No delete operation is exposed. */
class StorageFileWriter {
    fun write(root: StorageRoot, relativePath: String, contentBase64: String, overwrite: Boolean): File {
        val bytes = decode(contentBase64)
        val target = resolve(root, relativePath)
        require(target.parentFile?.isDirectory == true) { "Parent directory must already exist." }
        if (target.exists() && !overwrite) throw IOException("Target already exists; set overwrite=true explicitly.")
        if (target.exists() && !target.isFile) throw IOException("Target is not a regular file.")
        return atomicReplace(target, overwrite) { out -> out.write(bytes) }
    }

    fun append(root: StorageRoot, relativePath: String, contentBase64: String): File {
        val bytes = decode(contentBase64)
        val target = resolve(root, relativePath)
        require(target.isFile && target.canRead()) { "Append target must be an existing readable file." }
        require(target.length() + bytes.size <= MAX_FILE_BYTES) { "Result exceeds 1 MiB." }
        return atomicReplace(target, true) { out ->
            FileInputStream(target).use { input -> copyBounded(input, out, MAX_FILE_BYTES - bytes.size.toLong()) }
            out.write(bytes)
        }
    }

    fun createDirectory(root: StorageRoot, relativePath: String): File {
        val target = resolve(root, relativePath)
        if (target.exists()) throw IOException("Target already exists.")
        if (target.parentFile?.isDirectory != true) throw IOException("Parent directory must already exist.")
        if (!target.mkdir()) throw IOException("Unable to create directory.")
        verify(root, target)
        return target
    }

    fun copy(root: StorageRoot, sourcePath: String, targetPath: String, overwrite: Boolean): File {
        val source = resolve(root, sourcePath)
        val target = resolve(root, targetPath)
        require(source.isFile && source.canRead()) { "Copy source must be an existing readable file." }
        require(source.length() <= MAX_FILE_BYTES) { "Copy source exceeds 1 MiB." }
        require(target.parentFile?.isDirectory == true) { "Target parent directory must already exist." }
        if (target.exists() && !overwrite) throw IOException("Target already exists; set overwrite=true explicitly.")
        return atomicReplace(target, overwrite) { out -> FileInputStream(source).use { copyBounded(it, out, MAX_FILE_BYTES.toLong()) } }
    }

    fun move(root: StorageRoot, sourcePath: String, targetPath: String): File =
        rename(root, sourcePath, targetPath)

    fun rename(root: StorageRoot, sourcePath: String, targetPath: String): File {
        val source = resolve(root, sourcePath)
        val target = resolve(root, targetPath)
        require(source.exists()) { "Rename source does not exist." }
        require(target.parentFile?.isDirectory == true) { "Target parent directory must already exist." }
        if (target.exists()) throw IOException("Rename target already exists.")
        verify(root, source); verify(root, target)
        if (!source.renameTo(target)) throw IOException("Rename failed on this storage provider.")
        verify(root, target)
        return target
    }

    private fun atomicReplace(target: File, overwrite: Boolean, write: (FileOutputStream) -> Unit): File {
        val root = target.parentFile ?: throw IOException("Target parent is unavailable.")
        val temp = File(root, ".phone-tmp-${java.util.UUID.randomUUID()}")
        var backup: File? = null
        try {
            FileOutputStream(temp).use { stream -> write(stream); stream.fd.sync() }
            if (target.exists()) {
                if (!overwrite) throw IOException("Target already exists.")
                backup = File(root, ".${target.name}.phone-backup-${System.currentTimeMillis()}")
                if (!target.renameTo(backup)) throw IOException("Unable to preserve existing file safely.")
            }
            if (!temp.renameTo(target)) {
                backup?.takeIf { it.exists() }?.renameTo(target)
                throw IOException("Atomic replacement failed; previous content was restored when possible.")
            }
            return target
        } finally { temp.takeIf { it.exists() }?.delete() }
    }

    private fun copyBounded(input: InputStream, output: FileOutputStream, maxBytes: Long) {
        val buffer = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count.toLong()
            if (total > maxBytes) throw IOException("Source changed or exceeds the 1 MiB operation limit.")
            output.write(buffer, 0, count)
        }
    }

    private fun resolve(root: StorageRoot, path: String): File {
        require(path.isNotBlank() && path.length <= 2048) { "A non-empty relativePath is required." }
        val base = File(root.location).canonicalFile
        val target = SafePathResolver.resolve(base, path)
        verify(root, target)
        return target
    }

    private fun verify(root: StorageRoot, file: File) {
        val base = File(root.location).canonicalFile
        val canonical = file.canonicalFile
        if (!SafePathResolver.isWithinRoot(base, canonical)) throw SecurityException("Path escapes the approved storage root.")
    }

    private fun decode(value: String): ByteArray {
        require(value.length <= MAX_BASE64_CHARS) { "Content exceeds the 1 MiB limit." }
        val bytes = try { Base64.decode(value, Base64.DEFAULT) } catch (_: IllegalArgumentException) { throw IllegalArgumentException("contentBase64 is invalid.") }
        require(bytes.size <= MAX_FILE_BYTES) { "Content exceeds the 1 MiB limit." }
        return bytes
    }

    companion object { private const val MAX_FILE_BYTES = 1_048_576; private const val MAX_BASE64_CHARS = 1_400_000 }
}
