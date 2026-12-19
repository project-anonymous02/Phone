package com.phone

internal object BridgeEndpoints {
    private const val BASE_URL = "https://phone-bridge-seven.vercel.app"

    const val MCP_ENDPOINT = BASE_URL + "/api/mcp"
    const val DEVICE_API_BASE = BASE_URL + "/api/device"
    const val PAIR_URL = DEVICE_API_BASE + "/pair"
}
