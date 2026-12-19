package com.phone

internal object BridgeEndpoints {
    // Keep the original Phone Bridge production host; do not replace it with a
    // generated Vercel deployment hostname.
    private const val BASE_URL = "https://phone-bridge-anonymousssssss.vercel.app"

    const val MCP_ENDPOINT = BASE_URL + "/api/mcp"
    const val DEVICE_API_BASE = BASE_URL + "/api/device"
    const val PAIR_URL = DEVICE_API_BASE + "/pair"
}
