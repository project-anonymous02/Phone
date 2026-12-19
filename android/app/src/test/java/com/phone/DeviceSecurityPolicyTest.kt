package com.phone

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceSecurityPolicyTest {
    @Test
    fun approvalIsRequiredByDefault() {
        assertTrue(DeviceSecurityPolicy.requiresApproval(fullAccessEnabled = false))
    }

    @Test
    fun fullAccessOnlySkipsPerOperationApproval() {
        assertFalse(DeviceSecurityPolicy.requiresApproval(fullAccessEnabled = true))
    }

    @Test
    fun dispatcherAllowsOnlyImplementedReadOnlyOperations() {
        listOf("phone_status", "phone_list", "phone_search", "phone_stat", "phone_read")
            .forEach { assertTrue(DeviceSecurityPolicy.supportsReadOnlyOperation(it)) }

        listOf("phone_write", "phone_delete", "phone_move", "shell", "exec")
            .forEach { assertFalse(DeviceSecurityPolicy.supportsReadOnlyOperation(it)) }
    }
}
