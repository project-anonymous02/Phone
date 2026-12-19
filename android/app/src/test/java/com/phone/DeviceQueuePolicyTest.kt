package com.phone

import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceQueuePolicyTest {
    @Test
    fun activeQueuePollsAfterOneSecond() {
        assertEquals(1L, DeviceQueuePolicy.nextPollDelaySeconds(hasQueuedJob = true))
    }

    @Test
    fun idleQueueAlsoPollsAfterOneSecond() {
        assertEquals(1L, DeviceQueuePolicy.nextPollDelaySeconds(hasQueuedJob = false))
    }
}
