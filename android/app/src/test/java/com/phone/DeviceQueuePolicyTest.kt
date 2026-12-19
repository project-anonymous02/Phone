package com.phone

import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceQueuePolicyTest {
    @Test
    fun activeQueueUsesFastPoll() {
        assertEquals(1L, DeviceQueuePolicy.nextPollDelaySeconds(hasQueuedJob = true))
    }

    @Test
    fun idleQueueUsesConservativePoll() {
        assertEquals(15L, DeviceQueuePolicy.nextPollDelaySeconds(hasQueuedJob = false))
    }
}
