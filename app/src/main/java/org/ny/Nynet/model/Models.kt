package org.ny.Nynet.model

import java.util.UUID

enum class ProtocolType(val label: String) { VLESS("VLESS"), VMESS("VMess"), TROJAN("Trojan"), SHADOWSOCKS("SS") }
enum class ConnectionState { DISCONNECTED, CONNECTING, CONNECTED }
enum class RoutingMode(val label: String) { GLOBAL("Global Proxy"), BYPASS_LAN_AND_IR("Bypass LAN & IR") }
enum class AppRoutingMode(val label: String) { ALL_APPS("All Apps"), ONLY_SELECTED("Only Selected"), BYPASS_SELECTED("Bypass Selected") }
enum class GroupConnectMode(val label: String) { LOWEST_DELAY("Lowest delay"), LAST_USED("Last used"), RANDOM("Random") }
enum class PingMode(val label: String) { PROXY_GET("Via proxy GET"), PROXY_HEAD("Via proxy HEAD"), TCP("TCP"), ICMP("ICMP") }

const val DEFAULT_PING_TEST_URL = "https://www.gstatic.com/generate_204"

data class InstalledAppItem(val packageName: String, val appName: String, val isSystem: Boolean)

enum class GroupSortBy(val label: String) {
    NAME("Name"),
    LAST_USED("Last used"),
    PING("Ping"),
    ADDED_TIME("Added time")
}

data class ServerConfig(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val protocol: ProtocolType,
    val address: String,
    val port: Int,
    val uuidOrPassword: String,
    val encryption: String = "none",
    val network: String = "tcp",
    val headerType: String = "none",
    val security: String = "none",
    val sni: String = "",
    val host: String = "",
    val path: String = "",
    val flow: String = "",
    val publicKey: String = "",
    val shortId: String = "",
    val fingerprint: String = "",
    val alpn: String = "",
    val serviceName: String = "",
    val xhttpMode: String = "auto",
    val xhttpExtra: String = "",
    val spiderX: String = "",
    val allowInsecure: Boolean = false,
    val method: String = "chacha20-ietf-poly1305",
    val alterId: Int = 0,
    val rawUri: String = "",
    val subscriptionId: String? = null,
    val pingMs: Int? = null,
    val uploadBytes: Long = 0L,
    val downloadBytes: Long = 0L,
    val addedAtMs: Long = 0L,
    val lastUsedAtMs: Long = 0L
) { val totalUsedBytes: Long get() = uploadBytes + downloadBytes }

data class GroupDataSaverConfig(
    val enabled: Boolean = false,
    val autoDisconnectOnIdle: Boolean = true,
    val idleMinutes: Int = 10,
    val disconnectOnScreenOff: Boolean = true,
    val screenOffMinutes: Int = 2,
    val blockAdsAndTrackers: Boolean = true,
    val blockQuicAndTorrent: Boolean = true,
    val preferMuxAndLowKeepAlive: Boolean = true,
    val smartDirectBypass: Boolean = true
)

data class SubscriptionGroup(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val url: String,
    val uploadBytes: Long = 0L,
    val downloadBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val expireTimestampSec: Long = 0L,
    val lastUpdatedMs: Long = System.currentTimeMillis(),
    val autoUpdateEnabled: Boolean = false,
    val autoUpdateIntervalHours: Int = 6,
    val connectMode: GroupConnectMode = GroupConnectMode.LAST_USED,
    val autoPingEnabled: Boolean = false,
    val autoPingIntervalMinutes: Int = 15,
    val lastPingedMs: Long = 0L,
    val dataSaver: GroupDataSaverConfig = GroupDataSaverConfig(),
    val autoSortEnabled: Boolean = false,
    val autoSortBy: GroupSortBy = GroupSortBy.PING
)

data class VpnRuntimeStats(
    val state: ConnectionState = ConnectionState.DISCONNECTED,
    val activeConfigId: String? = null,
    val uploadSpeedBps: Long = 0L,
    val downloadSpeedBps: Long = 0L,
    val sessionUploadBytes: Long = 0L,
    val sessionDownloadBytes: Long = 0L,
    val connectedDurationSec: Long = 0L,
    val coreLoaded: Boolean = false,
    val lanShareActive: Boolean = false,
    val httpProxyPort: Int = 10809,
    val statusMessage: String = "Ready"
)

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val u = arrayOf("B", "KB", "MB", "GB", "TB")
    var v = bytes.toDouble(); var i = 0
    while (v >= 1024.0 && i < u.lastIndex) { v /= 1024.0; i++ }
    return if (i <= 1) "${v.toLong()} ${u[i]}" else String.format("%.2f %s", v, u[i])
}

fun formatDuration(sec: Long): String = String.format("%02d:%02d:%02d", sec / 3600, (sec % 3600) / 60, sec % 60)

fun sortConfigsForGroup(list: List<ServerConfig>, by: GroupSortBy): List<ServerConfig> = when (by) {
    GroupSortBy.NAME -> list.sortedWith(
        compareBy<ServerConfig>({ it.name.lowercase() }, { it.address.lowercase() }, { it.port })
    )
    GroupSortBy.LAST_USED -> list.sortedWith(
        compareByDescending<ServerConfig> { it.lastUsedAtMs }.thenBy { it.addedAtMs }
    )
    GroupSortBy.PING -> list.sortedWith(
        compareBy<ServerConfig>({ val p = it.pingMs; if (p == null || p <= 0) Int.MAX_VALUE else p }, { it.name.lowercase() })
    )
    GroupSortBy.ADDED_TIME -> list.sortedWith(
        compareBy<ServerConfig>({ if (it.addedAtMs > 0L) 0 else 1 }, { it.addedAtMs })
    )
}
