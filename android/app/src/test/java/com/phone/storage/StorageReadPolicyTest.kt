package com.phone.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class StorageReadPolicyTest {
    @Test
    fun acceptsDefaultAndMaximumReadWindows() {
        assertEquals(
            StorageReadPolicy.Window(0L, StorageReadPolicy.DEFAULT_READ_BYTES),
            StorageReadPolicy.window(0L, StorageReadPolicy.DEFAULT_READ_BYTES)
        )
        assertEquals(
            StorageReadPolicy.Window(128L, StorageReadPolicy.MAX_READ_BYTES),
            StorageReadPolicy.window(128L, StorageReadPolicy.MAX_READ_BYTES)
        )
    }

    @Test
    fun rejectsNegativeOffsets() {
        assertThrows(IllegalArgumentException::class.java) {
            StorageReadPolicy.window(-1L, 10)
        }
    }

    @Test
    fun rejectsZeroNegativeAndOversizedReads() {
        listOf(0, -1, StorageReadPolicy.MAX_READ_BYTES + 1).forEach { length ->
            assertThrows(IllegalArgumentException::class.java) {
                StorageReadPolicy.window(0L, length)
            }
        }
    }
}
