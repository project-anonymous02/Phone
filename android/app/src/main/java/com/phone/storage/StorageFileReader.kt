package com.phone.storage

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException

internal data class StorageReadResult(
    val bytes: ByteArray,
    val offset: Long,
    val requestedBytes: Int,
    val truncated: Boolean,
    val mimeType: String?,
    val sizeBytes: Long?
)

/** Enforces bounded reads before any storage provider is opened. */
internal object StorageReadPolicy {
    const val MAX_READ_BYTES = 1_048_576
    const val DEFAULT_READ_BYTES = 65_536

    data class Window(val offset: Long, val length: Int)

    fun window(offset: Long, length: Int): Window {
        require(offset >= 0L) { "Offset cannot be negative." }
        require(length in 1..MAX_READ_BYTES) {
            "Read length must be between 1 byte and 1 MiB."
        }
        return Window(offset, length)
    }
}

/**
 * Read-only access to files inside app-owned roots and explicitly granted SAF trees.
 * Callers must still apply user approval and audit logging before invoking this class.
 */
class StorageFileReader(context: Context) {
    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver

    @Throws(IOException::class, SecurityException::class, IllegalArgumentException::class)
    fun readAppFile(
        root: StorageRoot,
        relativePath: String,
        offset: Long = 0L,
        length: Int = StorageReadPolicy.DEFAULT_READ_BYTES
    ): StorageReadResult {
        val window = StorageReadPolicy.window(offset, length)
        val rootFile = File(root.location).canonicalFile
        val target = SafePathResolver.resolve(rootFile, relativePath)

        if (!target.exists() || !target.isFile || !target.canRead()) {
            throw IOException("The requested path is not a readable file.")
        }
        if (!SafePathResolver.isWithinRoot(rootFile, target)) {
            throw SecurityException("The requested file is outside the approved root.")
        }

        val size = target.length()
        val result = FileInputStream(target).use { stream ->
            skipFully(stream, window.offset)
            readBounded(stream, window.length)
        }
        return StorageReadResult(
            bytes = result.first,
            offset = window.offset,
            requestedBytes = window.length,
            truncated = result.second,
            mimeType = null,
            sizeBytes = size
        )
    }

    @Throws(IOException::class, SecurityException::class, IllegalArgumentException::class)
    fun readDocument(
        treeUri: Uri,
        documentId: String,
        offset: Long = 0L,
        length: Int = StorageReadPolicy.DEFAULT_READ_BYTES
    ): StorageReadResult {
        val window = StorageReadPolicy.window(offset, length)
        ensurePersistedReadGrant(treeUri)

        val rootId = DocumentsContract.getTreeDocumentId(treeUri)
        val rootDocument = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootId)
        val targetDocument = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)

        if (documentId == rootId ||
            !DocumentsContract.isChildDocument(resolver, rootDocument, targetDocument)
        ) {
            throw SecurityException("The requested document is not inside the granted folder.")
        }

        val metadata = queryDocumentMetadata(targetDocument)
        if (metadata.first == DocumentsContract.Document.MIME_TYPE_DIR) {
            throw IOException("Directories cannot be read as files.")
        }

        val result = resolver.openInputStream(targetDocument)?.use { stream ->
            skipFully(stream, window.offset)
            readBounded(stream, window.length)
        } ?: throw IOException("The document provider could not open this file.")

        return StorageReadResult(
            bytes = result.first,
            offset = window.offset,
            requestedBytes = window.length,
            truncated = result.second,
            mimeType = metadata.first,
            sizeBytes = metadata.second
        )
    }

    private fun ensurePersistedReadGrant(uri: Uri) {
        if (!DocumentsContract.isTreeUri(uri)) {
            throw SecurityException("A granted folder URI is required.")
        }
        val granted = resolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission
        }
        if (!granted) {
            throw SecurityException("Read access to this folder is no longer available.")
        }
    }

    private fun queryDocumentMetadata(documentUri: Uri): Pair<String?, Long?> {
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )
        return resolver.query(documentUri, projection, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) {
                throw IOException("The document no longer exists.")
            }
            val mimeIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            val mime = if (mimeIndex >= 0) cursor.getString(mimeIndex) else null
            val size = if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                cursor.getLong(sizeIndex).takeIf { it >= 0L }
            } else null
            mime to size
        } ?: throw IOException("The document provider returned no metadata.")
    }

    private fun skipFully(stream: java.io.InputStream, requested: Long) {
        var remaining = requested
        while (remaining > 0L) {
            val skipped = stream.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                if (stream.read() == -1) return
                remaining--
            }
        }
    }

    /** Reads at most limit bytes and probes one additional byte to report truncation. */
    private fun readBounded(
        stream: java.io.InputStream,
        limit: Int
    ): Pair<ByteArray, Boolean> {
        val output = ByteArrayOutputStream(minOf(limit, 16 * 1024))
        val buffer = ByteArray(8 * 1024)
        var remaining = limit
        while (remaining > 0) {
            val count = stream.read(buffer, 0, minOf(buffer.size, remaining))
            if (count == -1) break
            output.write(buffer, 0, count)
            remaining -= count
        }
        val truncated = remaining == 0 && stream.read() != -1
        return output.toByteArray() to truncated
    }
}
