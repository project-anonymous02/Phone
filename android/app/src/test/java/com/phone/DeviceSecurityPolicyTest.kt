package com.phone

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceSecurityPolicyTest {
    @Test
    fun approvalIsRequiredByDefault() {
        assertTrue(DeviceSecurityPolicy.requiresApproval(fullAccessEnabled = false, authenticatedProvider = true))
        assertTrue(DeviceSecurityPolicy.requiresApproval(fullAccessEnabled = false, authenticatedProvider = false))
    }

    @Test
    fun fullAccessSkipsApprovalOnlyForAuthenticatedProviders() {
        assertFalse(DeviceSecurityPolicy.requiresApproval(fullAccessEnabled = true, authenticatedProvider = true))
        assertTrue(DeviceSecurityPolicy.requiresApproval(fullAccessEnabled = true, authenticatedProvider = false))
    }

    @Test
    fun serverApprovalDecisionIsAuthoritative() {
        // A database Full Access decision must override stale local preferences and
        // the legacy authenticated-provider fallback.
        assertFalse(DeviceSecurityPolicy.requiresApproval(false, false, false))
        assertTrue(DeviceSecurityPolicy.requiresApproval(true, true, true))
        assertTrue(DeviceSecurityPolicy.requiresApproval(null, true, false))
    }

    @Test
    fun dispatcherAllowsOnlyImplementedOperations() {
        listOf(
            "phone_status", "phone_list", "phone_search", "phone_stat", "phone_read",
            "phone_storage_info", "phone_battery", "phone_network_info", "phone_app_list",
            "phone_device_info", "phone_media_list", "phone_recent_files", "phone_screen_info",
            "phone_system_info", "phone_write_file", "phone_append_file", "phone_create_directory",
            "phone_copy_file", "phone_rename_file", "phone_move_file", "phone_file_exists", "phone_file_hash",
            "phone_compare_files", "phone_edit_file", "phone_replace_text", "phone_insert_text",
            "phone_read_file_range", "phone_batch_stat", "phone_file_preview", "phone_folder_size",
            "phone_generate_directory_tree", "phone_validate_json", "phone_patch_json",
            "phone_compress_files", "phone_extract_archive", "phone_get_permissions",
            "phone_connection_info", "phone_performance_info", "phone_directory_changes", "phone_multi_execution"
        ).forEach { assertTrue("Expected supported operation: $it", DeviceSecurityPolicy.supportsOperation(it)) }

        listOf("phone_delete_file", "phone_delete", "shell", "exec", "phone_execute_command")
            .forEach { assertFalse("Unexpectedly supported operation: $it", DeviceSecurityPolicy.supportsOperation(it)) }
    }
}
