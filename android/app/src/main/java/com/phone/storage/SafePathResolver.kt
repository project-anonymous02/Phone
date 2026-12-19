package com.phone.storage

import java.io.File

/** Canonical path guard for read-only operations inside an approved root. */
internal object SafePathResolver {
    fun resolve(root: File, relativePath: String): File {
        val canonicalRoot = root.canonicalFile
        require(!File(relativePath).isAbsolute) { "Absolute paths are not allowed." }
        require(relativePath.replace('\\', '/').split('/').none { it == ".." }) {
            "Parent traversal is not allowed."
        }
        require(!relativePath.contains('\u0000')) { "Invalid path." }

        val candidate = File(canonicalRoot, relativePath).canonicalFile
        if (!isWithinRoot(canonicalRoot, candidate)) {
            throw SecurityException("The requested path escapes the approved storage root.")
        }
        return candidate
    }

    fun isWithinRoot(root: File, candidate: File): Boolean {
        val canonicalRoot = root.canonicalFile
        val canonicalCandidate = candidate.canonicalFile
        val rootPath = canonicalRoot.path.trimEnd(File.separatorChar)
        return canonicalCandidate.path == canonicalRoot.path ||
            canonicalCandidate.path.startsWith(rootPath + File.separator)
    }
}
