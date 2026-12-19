package com.phone.storage

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.util.ArrayDeque

/** Bounded directory metadata traversal. Symlinks are skipped. */
object StorageDirectoryOperations {
    fun execute(root: StorageRoot, tool: String, args: JSONObject): JSONObject {
        val base = File(root.location).canonicalFile
        val relative = args.optString("relativePath", "")
        val start = if (relative.isBlank()) base else SafePathResolver.resolve(base, relative)
        require(start.isDirectory && start.canRead()) { "Target must be a readable directory." }
        val maxDepth = args.optInt("maxDepth", if (tool == "phone_folder_size") 12 else 5)
        val maxEntries = args.optInt("maxEntries", if (tool == "phone_folder_size") 2000 else 200)
        require(maxDepth in 0..12 && maxEntries in 1..2000) { "Traversal bounds are invalid." }
        val queue = ArrayDeque<Node>()
        queue.add(Node(start, relative, 0))
        val entries = JSONArray()
        var bytes = 0L
        var files = 0
        var directories = 0
        var visited = 0
        var truncated = false
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            val stream = try { Files.newDirectoryStream(node.file.toPath()) } catch (_: Exception) { truncated = true; continue }
            try {
            for (childPath in stream) {
                if (visited >= maxEntries) { truncated = true; break }
                val child = childPath.toFile()
                if (runCatching { Files.isSymbolicLink(child.toPath()) }.getOrDefault(true)) continue
                val canonical = runCatching { child.canonicalFile }.getOrNull() ?: continue
                if (!SafePathResolver.isWithinRoot(base, canonical)) continue
                visited++
                val childPath = if (node.relative.isBlank()) child.name else "${node.relative}/${child.name}"
                if (child.isDirectory) {
                    directories++
                    if (tool == "phone_generate_directory_tree") {
                        entries.put(JSONObject().put("path", childPath).put("name", child.name)
                            .put("type", "directory"))
                    }
                    if (node.depth < maxDepth) queue.add(Node(child, childPath, node.depth + 1))
                    else truncated = true
                } else if (child.isFile) {
                    files++
                    bytes += child.length()
                    if (tool == "phone_generate_directory_tree") {
                        entries.put(JSONObject().put("path", childPath).put("name", child.name)
                            .put("type", "file").put("sizeBytes", child.length()))
                    }
                }
            }
            } finally { stream.close() }
            if (truncated && visited >= maxEntries) break
        }
        return if (tool == "phone_folder_size") {
            JSONObject().put("sizeBytes", bytes).put("fileCount", files)
                .put("directoryCount", directories).put("visitedEntries", visited).put("truncated", truncated)
        } else {
            JSONObject().put("root", relative).put("entries", entries)
                .put("visitedEntries", visited).put("truncated", truncated)
        }
    }

    private data class Node(val file: File, val relative: String, val depth: Int)
}
