package com.phone

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceSecurityPolicyTest {
    @Test fun approvalIsRequiredByDefault() {
        assertTrue(DeviceSecurityPolicy.requiresApproval(false, true))
        assertTrue(DeviceSecurityPolicy.requiresApproval(false, false))
    }

    @Test fun fullAccessSkipsApprovalForEveryProvider() {
        assertFalse(DeviceSecurityPolicy.requiresApproval(true, true))
        assertFalse(DeviceSecurityPolicy.requiresApproval(true, false))
    }

    @Test fun fullAccessOverridesStaleServerApprovalFlag() {
        assertFalse(DeviceSecurityPolicy.requiresApproval(true, true, true))
        assertFalse(DeviceSecurityPolicy.requiresApproval(false, true, false))
        assertFalse(DeviceSecurityPolicy.requiresApproval(null, true, false))
    }

    @Test fun withoutFullAccessServerDecisionIsAuthoritative() {
        assertFalse(DeviceSecurityPolicy.requiresApproval(false, false, false))
        assertTrue(DeviceSecurityPolicy.requiresApproval(true, false, true))
        assertTrue(DeviceSecurityPolicy.requiresApproval(null, false, true))
        assertTrue(DeviceSecurityPolicy.requiresApproval(null, false, false))
    }
}
