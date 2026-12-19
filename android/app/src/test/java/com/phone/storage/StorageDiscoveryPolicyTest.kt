package com.phone.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class StorageDiscoveryPolicyTest {
    @Test
    fun acceptsSupportedDepthAndResultBounds() {
        assertEquals(0, StorageDiscoveryPolicy.depth(0))
        assertEquals(StorageDiscoveryPolicy.MAX_DEPTH,
            StorageDiscoveryPolicy.depth(StorageDiscoveryPolicy.MAX_DEPTH))
        assertEquals(1, StorageDiscoveryPolicy.resultLimit(1))
        assertEquals(StorageDiscoveryPolicy.MAX_RESULTS,
            StorageDiscoveryPolicy.resultLimit(StorageDiscoveryPolicy.MAX_RESULTS))
    }

    @Test
    fun rejectsExcessiveDepth() {
        assertThrows(IllegalArgumentException::class.java) {
            StorageDiscoveryPolicy.depth(StorageDiscoveryPolicy.MAX_DEPTH + 1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            StorageDiscoveryPolicy.depth(-1)
        }
    }

    @Test
    fun rejectsInvalidResultLimits() {
        listOf(0, -1, StorageDiscoveryPolicy.MAX_RESULTS + 1).forEach { value ->
            assertThrows(IllegalArgumentException::class.java) {
                StorageDiscoveryPolicy.resultLimit(value)
            }
        }
    }
}
