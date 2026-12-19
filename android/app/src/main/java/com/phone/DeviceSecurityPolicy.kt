package com.phone

internal object DeviceSecurityPolicy {
    private val supportedReadOnlyOperations = setOf(
        "phone_status",
        "phone_list",
        "phone_search",
        "phone_stat",
        "phone_read"
    )

    fun requiresApproval(fullAccessEnabled: Boolean): Boolean = !fullAccessEnabled

    fun supportsReadOnlyOperation(name: String): Boolean =
        name in supportedReadOnlyOperations
}
