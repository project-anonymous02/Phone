package com.phone.storage

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.io.IOException
import java.util.ArrayDeque
import java.util.Locale

data class StorageFileMetadata(
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long?,
    val modifiedAtMillis: Long?,
    val mimeType: String?,
    val source: StorageEntrySource,
    val relativePath: String? = null,
    val documentId: String? = null
)

data class StorageTreeNode(
    val entry: StorageEntry,
    val children: List<StorageTreeNode>,
    val depthLimited: Boolean,
    val entriesLimited: Boolean
)

internal object StorageDiscoveryPolicy {
    const val DEFAULT_MAX_DEPTH = 5
    const val MAX_DEPTH = 12
    const val DEFAULT_MAX_RESULTS = 100
    const val MAX_RESULTS = 500
    const val MAX_TREE_CHILDREN = 100

    fun depth(value: Int): Int {
        require(value in 0..MAX_DEPTH) { "Depth must be between 0 and $MAX_DEPTH." }
        return value
    }

    fun resultLimit(value: Int): Int {
        require(value in 1..MAX_RESULTS) { "Result limit must be between 1 and $MAX_RESULTS." }
        return value
    }
}

/**
 * Bounded discovery operations. Roots are supplied by the app's StorageInventory
 * and SAF trees must already have a persisted read grant.
 */
class StorageDiscovery(context: android.content.Context) {
    private val appContext = context.applicationContext
    private val resolver: ContentResolver = appContext.contentResolver
    private val browser = StorageBrowser(appContext)

    fun statAppFile(root: StorageRoot, relativePath: String): StorageFileMetadata {
        val rootFile = File(root.location).canonicalFile
        val target = SafePathResolver.resolve(rootFile, relativePath)
        if (!SafePathResolver.isWithinRoot(rootFile, target)) {
            throw SecurityException("The requested path is outside the approved root.")
        }
        if (!target.exists() || !target.canRead()) {
            throw IOException("The requested item is not readable.")
        }
        return StorageFileMetadata(
            name = target.name.ifBlank { root.label },
            isDirectory = target.isDirectory,
            sizeBytes = target.length().takeIf { target.isFile },
            modifiedAtMillis = target.lastModified().takeIf { it > 0L },
            mimeType = null,
            source = StorageEntrySource.APP_FILE,
            relativePath = if (target == rootFile) "" else {
                target.relativeTo(rootFile).invariantSeparatorsPath
            }
        )
    }

    fun searchAppFiles(
        root: StorageRoot,
        query: String,
        maxDepth: Int = StorageDiscoveryPolicy.DEFAULT_MAX_DEPTH,
        maxResults: Int = StorageDiscoveryPolicy.DEFAULT_MAX_RESULTS
    ): List<StorageEntry> {
        require(query.isNotBlank()) { "Search query cannot be blank." }
        val depthLimit = StorageDiscoveryPolicy.depth(maxDepth)
        val resultLimit = StorageDiscoveryPolicy.resultLimit(maxResults)
        val rootFile = File(root.location).canonicalFile
        if (!rootFile.isDirectory || !rootFile.canRead()) {
            throw IOException("The selected storage root is not readable.")
        }

        val needle = query.trim().lowercase(Locale.ROOT)
        val queue = ArrayDeque<Pair<File, Int>>()
        val visitedDirectories = HashSet<String>()
        val results = ArrayList<StorageEntry>(minOf(resultLimit, 32))
        queue.add(rootFile to 0)
        visitedDirectories.add(rootFile.path)

        while (queue.isNotEmpty() && results.size < resultLimit) {
            val (directory, depth) = queue.removeFirst()
            val children = directory.listFiles() ?: continue
            for (child in children) {
                if (results.size >= resultLimit) break
                val canonical = runCatching { child.canonicalFile }.getOrNull() ?: continue
                if (!SafePathResolver.isWithinRoot(rootFile, canonical)) continue
                val relative = canonical.relativeTo(rootFile).invariantSeparatorsPath
                if (canonical.name.lowercase(Locale.ROOT).contains(needle)) {
                    results += StorageEntry(
                        id = "file:$relative",
                        name = canonical.name,
                        isDirectory = canonical.isDirectory,
                        source = StorageEntrySource.APP_FILE,
                        relativePath = relative,
                        sizeBytes = canonical.length().takeIf { canonical.isFile },
                        modifiedAtMillis = canonical.lastModified().takeIf { it > 0L }
                    )
                }
                if (canonical.isDirectory && depth < depthLimit &&
                    visitedDirectories.add(canonical.path)
                ) {
                    queue.add(canonical to depth + 1)
                }
            }
        }
        return results
    }

    fun searchDocumentTree(
        tree: GrantedDocumentTree,
        query: String,
        maxDepth: Int = StorageDiscoveryPolicy.DEFAULT_MAX_DEPTH,
        maxResults: Int = StorageDiscoveryPolicy.DEFAULT_MAX_RESULTS
    ): List<StorageEntry> {
        require(query.isNotBlank()) { "Search query cannot be blank." }
        val depthLimit = StorageDiscoveryPolicy.depth(maxDepth)
        val resultLimit = StorageDiscoveryPolicy.resultLimit(maxResults)
        val rootId = DocumentsContract.getTreeDocumentId(tree.uri)
        val queue = ArrayDeque<Pair<String, Int>>()
        val visited = HashSet<String>()
        val results = ArrayList<StorageEntry>(minOf(resultLimit, 32))
        queue.add(rootId to 0)
        visited.add(rootId)
        while (queue.isNotEmpty() && results.size < resultLimit) {
            val (parentId, depth) = queue.removeFirst()
            val listing = browser.listDocumentTree(tree, parentId)
            for (entry in listing.entries) {
                if (results.size >= resultLimit) break
                if (entry.name.contains(query.trim(), ignoreCase = true)) {
                    results += entry
                }
                val childId = entry.documentId
                if (entry.isDirectory && childId != null && depth < depthLimit &&
                    visited.add(childId)
                ) {
                    queue.add(childId to depth + 1)
                }
            }
        }
        return results
    }

    fun statDocument(tree: GrantedDocumentTree, documentId: String): StorageFileMetadata {
        ensurePersistedReadGrant(tree.uri)
        val rootId = DocumentsContract.getTreeDocumentId(tree.uri)
        val rootUri = DocumentsContract.buildDocumentUriUsingTree(tree.uri, rootId)
        val targetUri = DocumentsContract.buildDocumentUriUsingTree(tree.uri, documentId)
        if (documentId != rootId &&
            !DocumentsContract.isChildDocument(resolver, rootUri, targetUri)
        ) {
            throw SecurityException("The document is outside the granted folder.")
        }
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )
        return resolver.query(targetUri, projection, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) throw IOException("The document no longer exists.")
            val nameIndex = cursor.getColumnIndexOrThrow(
                DocumentsContract.Document.COLUMN_DISPLAY_NAME
            )
            val mimeIndex = cursor.getColumnIndexOrThrow(
                DocumentsContract.Document.COLUMN_MIME_TYPE
            )
            val sizeIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            val modifiedIndex = cursor.getColumnIndex(
                DocumentsContract.Document.COLUMN_LAST_MODIFIED
            )
            val mime = cursor.getString(mimeIndex)
            StorageFileMetadata(
                name = cursor.getString(nameIndex) ?: "Unknown",
                isDirectory = mime == DocumentsContract.Document.MIME_TYPE_DIR,
                sizeBytes = if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                    cursor.getLong(sizeIndex).takeIf { it >= 0L }
                } else null,
                modifiedAtMillis = if (modifiedIndex >= 0 && !cursor.isNull(modifiedIndex)) {
                    cursor.getLong(modifiedIndex).takeIf { it > 0L }
                } else null,
                mimeType = mime,
                source = StorageEntrySource.DOCUMENT_TREE,
                documentId = documentId
            )
        } ?: throw IOException("The document provider returned no metadata.")
    }

    private fun ensurePersistedReadGrant(uri: Uri) {
        if (!DocumentsContract.isTreeUri(uri) ||
            resolver.persistedUriPermissions.none { it.uri == uri && it.isReadPermission }
        ) {
            throw SecurityException("Read access to this folder is no longer available.")
        }
    }
}
