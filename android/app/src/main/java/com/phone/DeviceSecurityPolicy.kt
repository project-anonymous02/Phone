package com.phone

internal object DeviceSecurityPolicy {
    private val supportedOperations = setOf(
        "phone_status",
        "phone_list",
        "phone_search",
        "phone_stat",
        "phone_read",
        "phone_storage_info", "phone_battery", "phone_network_info", "phone_app_list",
        "phone_device_info", "phone_media_list", "phone_recent_files",
        "phone_screen_info", "phone_system_info",
        "phone_write_file", "phone_append_file", "phone_create_directory", "phone_copy_file", "phone_rename_file", "phone_move_file",
        "phone_file_exists", "phone_file_hash", "phone_compare_files",
        "phone_edit_file", "phone_replace_text", "phone_insert_text",
        "phone_read_file_range", "phone_batch_stat", "phone_file_preview",
        "phone_folder_size", "phone_generate_directory_tree", "phone_validate_json", "phone_patch_json",
        "phone_compress_files", "phone_extract_archive", "phone_get_permissions",
        "phone_connection_info", "phone_performance_info", "phone_directory_changes", "phone_multi_execution"
    )

    fun requiresApproval(fullAccessEnabled: Boolean, authenticatedProvider: Boolean): Boolean =
        !fullAccessEnabled || !authenticatedProvider

    // Full Access is an explicit device-owner override. A stale server flag or
    // provider-auth fallback must never re-enable the approval gate in this mode.
    fun requiresApproval(
        serverRequiresApproval: Boolean?,
        fullAccessEnabled: Boolean,
        authenticatedProvider: Boolean
    ): Boolean {
        if (fullAccessEnabled) return false
        return serverRequiresApproval ?: requiresApproval(false, authenticatedProvider)
    }

    fun supportsOperation(name: String): Boolean =
        name in supportedOperations
}
