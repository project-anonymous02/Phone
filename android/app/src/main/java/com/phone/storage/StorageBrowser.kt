package com.phone.storage

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.io.IOException
import java.util.Locale

enum class StorageEntrySource { APP_FILE, DOCUMENT_TREE }

data class StorageEntry(
    val id: String,
    val name: String,
    val isDirectory: Boolean,
    val source: StorageEntrySource,
    val relativePath: String? = null,
    val documentId: String? = null,
    val mimeType: String? = null,
    val sizeBytes: Long? = null,
    val modifiedAtMillis: Long? = null
)

data class DirectoryListing(
    val title: String,
    val pathLabel: String,
    val entries: List<StorageEntry>,
    val totalCount: Int,
    val truncated: Boolean,
    val canGoUp: Boolean
)

data class GrantedDocumentTree(val uri: Uri, val label: String)

/** Read-only browser for app-owned roots and user-authorized Storage Access Framework trees. */
class StorageBrowser(context: Context) {
    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver

    fun listFileDirectory(root: StorageRoot, relativePath: String = ""): DirectoryListing {
        val rootFile = File(root.location).canonicalFile
        val target = SafePathResolver.resolve(rootFile, relativePath)
        if (!target.exists() || !target.isDirectory || !target.canRead()) {
            throw IOException("This directory is not currently readable.")
        }

        val children = target.listFiles()
            ?: throw IOException("Android did not allow this directory to be listed.")

        val safeChildren = children.mapNotNull { child ->
            val canonical = runCatching { child.canonicalFile }.getOrNull()
                ?: return@mapNotNull null
            if (!SafePathResolver.isWithinRoot(rootFile, canonical)) {
                return@mapNotNull null
            }
            canonical
        }.distinctBy { it.path }
            .sortedWith(
                compareByDescending<File> { it.isDirectory }
                    .thenBy { it.name.lowercase(Locale.ROOT) }
            )

        val currentRelativePath = if (target == rootFile) {
            ""
        } else {
            target.relativeTo(rootFile).invariantSeparatorsPath
        }

        val entries = safeChildren.take(MAX_ENTRIES).map { child ->
            val childRelativePath = child.relativeTo(rootFile).invariantSeparatorsPath
            StorageEntry(
                id = "file:$childRelativePath",
                name = child.name,
                isDirectory = child.isDirectory,
                source = StorageEntrySource.APP_FILE,
                relativePath = childRelativePath,
                sizeBytes = if (child.isFile) child.length() else null,
                modifiedAtMillis = child.lastModified().takeIf { it > 0L }
            )
        }

        return DirectoryListing(
            title = root.label,
            pathLabel = if (currentRelativePath.isBlank()) {
                root.label
            } else {
                root.label + "/" + currentRelativePath
            },
            entries = entries,
            totalCount = safeChildren.size,
            truncated = safeChildren.size > MAX_ENTRIES,
            canGoUp = currentRelativePath.isNotBlank()
        )
    }

    fun describeDocumentTree(treeUri: Uri): GrantedDocumentTree {
        ensurePersistedReadGrant(treeUri)
        val rootId = DocumentsContract.getTreeDocumentId(treeUri)
        return GrantedDocumentTree(
            treeUri,
            queryDocumentName(treeUri, rootId) ?: "Granted folder"
        )
    }

    fun listDocumentTree(
        tree: GrantedDocumentTree,
        parentDocumentId: String? = null
    ): DirectoryListing {
        ensurePersistedReadGrant(tree.uri)
        val rootDocumentId = DocumentsContract.getTreeDocumentId(tree.uri)
        val currentDocumentId = parentDocumentId ?: rootDocumentId
        if (queryDocumentMimeType(tree.uri, currentDocumentId) !=
            DocumentsContract.Document.MIME_TYPE_DIR
        ) {
            throw SecurityException("Only directories inside the selected tree can be opened.")
        }

        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
            tree.uri,
            currentDocumentId
        )
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )

        val cursor = resolver.query(childrenUri, projection, null, null, null)
            ?: throw IOException("The selected document provider returned no directory listing.")

        val entries = cursor.use { result ->
            val idIndex = result.getColumnIndexOrThrow(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID
            )
            val nameIndex = result.getColumnIndexOrThrow(
                DocumentsContract.Document.COLUMN_DISPLAY_NAME
            )
            val mimeIndex = result.getColumnIndexOrThrow(
                DocumentsContract.Document.COLUMN_MIME_TYPE
            )
            val sizeIndex = result.getColumnIndex(
                DocumentsContract.Document.COLUMN_SIZE
            )
            val modifiedIndex = result.getColumnIndex(
                DocumentsContract.Document.COLUMN_LAST_MODIFIED
            )

            buildList {
                while (result.moveToNext()) {
                    val documentId = result.getString(idIndex) ?: continue
                    val name = result.getString(nameIndex)?.takeIf { it.isNotBlank() }
                        ?: continue
                    val mimeType = result.getString(mimeIndex)
                    val size = if (sizeIndex >= 0 && !result.isNull(sizeIndex)) {
                        result.getLong(sizeIndex).takeIf { it >= 0L }
                    } else {
                        null
                    }
                    val modified = if (
                        modifiedIndex >= 0 && !result.isNull(modifiedIndex)
                    ) {
                        result.getLong(modifiedIndex).takeIf { it > 0L }
                    } else {
                        null
                    }
                    add(
                        StorageEntry(
                            id = "document:$documentId",
                            name = name,
                            isDirectory = mimeType == DocumentsContract.Document.MIME_TYPE_DIR,
                            source = StorageEntrySource.DOCUMENT_TREE,
                            documentId = documentId,
                            mimeType = mimeType,
                            sizeBytes = size,
                            modifiedAtMillis = modified
                        )
                    )
                }
            }.sortedWith(
                compareByDescending<StorageEntry> { it.isDirectory }
                    .thenBy { it.name.lowercase(Locale.ROOT) }
            )
        }

        val currentName = queryDocumentName(tree.uri, currentDocumentId) ?: tree.label
        return DirectoryListing(
            title = tree.label,
            pathLabel = if (currentDocumentId == rootDocumentId) {
                tree.label
            } else {
                tree.label + "/" + currentName
            },
            entries = entries.take(MAX_ENTRIES),
            totalCount = entries.size,
            truncated = entries.size > MAX_ENTRIES,
            canGoUp = currentDocumentId != rootDocumentId
        )
    }

    fun getPersistedDocumentTrees(): List<GrantedDocumentTree> {
        return resolver.persistedUriPermissions
            .asSequence()
            .filter { it.isReadPermission && DocumentsContract.isTreeUri(it.uri) }
            .mapNotNull { permission ->
                runCatching { describeDocumentTree(permission.uri) }.getOrNull()
            }
            .distinctBy { it.uri.toString() }
            .sortedBy { it.label.lowercase(Locale.ROOT) }
            .toList()
    }

    private fun ensurePersistedReadGrant(uri: Uri) {
        if (!DocumentsContract.isTreeUri(uri)) {
            throw SecurityException("A selected folder URI is required.")
        }
        val granted = resolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission
        }
        if (!granted) {
            throw SecurityException("Read access to this folder is no longer available.")
        }
    }

    private fun queryDocumentName(treeUri: Uri, documentId: String): String? {
        val documentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
        return resolver.query(
            documentUri,
            arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                cursor.getString(
                    cursor.getColumnIndexOrThrow(
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME
                    )
                )
            } else null
        }
    }

    private fun queryDocumentMimeType(treeUri: Uri, documentId: String): String? {
        val documentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
        return resolver.query(
            documentUri,
            arrayOf(DocumentsContract.Document.COLUMN_MIME_TYPE),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                cursor.getString(
                    cursor.getColumnIndexOrThrow(
                        DocumentsContract.Document.COLUMN_MIME_TYPE
                    )
                )
            } else null
        }
    }

    private companion object {
        const val MAX_ENTRIES = 500
    }
}
