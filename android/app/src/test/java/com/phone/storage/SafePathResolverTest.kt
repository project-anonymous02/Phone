package com.phone.storage

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

class SafePathResolverTest {
    private lateinit var temporaryDirectory: File
    private lateinit var approvedRoot: File
    private lateinit var outsideDirectory: File

    @Before
    fun setUp() {
        temporaryDirectory = Files.createTempDirectory("phone-storage-test").toFile()
        approvedRoot = File(temporaryDirectory, "approved").apply { mkdirs() }
        outsideDirectory = File(temporaryDirectory, "outside").apply { mkdirs() }
        File(approvedRoot, "nested").mkdirs()
    }

    @After
    fun tearDown() {
        temporaryDirectory.deleteRecursively()
    }

    @Test
    fun resolvesRootAndNestedPaths() {
        assertEquals(approvedRoot.canonicalFile, SafePathResolver.resolve(approvedRoot, ""))
        assertEquals(
            File(approvedRoot, "nested").canonicalFile,
            SafePathResolver.resolve(approvedRoot, "nested")
        )
    }

    @Test
    fun rejectsParentTraversal() {
        assertThrows(IllegalArgumentException::class.java) {
            SafePathResolver.resolve(approvedRoot, "../outside")
        }
    }

    @Test
    fun rejectsAbsolutePaths() {
        assertThrows(IllegalArgumentException::class.java) {
            SafePathResolver.resolve(approvedRoot, outsideDirectory.absolutePath)
        }
    }

    @Test
    fun rejectsSymlinkThatEscapesApprovedRoot() {
        val link = File(approvedRoot, "external-link")
        Files.createSymbolicLink(link.toPath(), outsideDirectory.toPath())

        assertThrows(SecurityException::class.java) {
            SafePathResolver.resolve(approvedRoot, "external-link")
        }
    }
}
