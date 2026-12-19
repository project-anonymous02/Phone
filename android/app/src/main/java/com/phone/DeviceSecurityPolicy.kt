package com.phone

internal object DeviceSecurityPolicy {
    private val supportedReadOnlyOperations = setOf(
        "phone_status",
        "phone_list",
        "phone_search",
        "phone_stat",
        "phone_read",
        "phone_storage_info", "phone_battery", "phone_network_info", "phone_app_list",
        "phone_device_info", "phone_media_list", "phone_recent_files",
        "phone_screen_info", "phone_system_info",
        "phone_write_file", "phone_append_file", "phone_create_directory", "phone_copy_file", "phone_rename_file"
    )

    fun requiresApproval(fullAccessEnabled: Boolean): Boolean = !fullAccessEnabled

    fun supportsReadOnlyOperation(name: String): Boolean =
        name in supportedReadOnlyOperations
}
