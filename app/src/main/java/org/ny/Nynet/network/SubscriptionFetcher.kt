package org.ny.Nynet.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.ny.Nynet.model.ServerConfig
import org.ny.Nynet.model.SubscriptionGroup
import org.ny.Nynet.parser.ConfigParser
import java.net.HttpURLConnection
import java.net.URL

data class SubscriptionFetchResult(
    val group: SubscriptionGroup,
    val configs: List<ServerConfig>
)

object SubscriptionFetcher {

    suspend fun fetch(urlStr: String, existingGroupId: String? = null, customName: String? = null): Result<SubscriptionFetchResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = URL(urlStr.trim())
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10_000
                    readTimeout = 12_000
                    setRequestProperty("User-Agent", "NyNet/1.0 v2rayNG")
                }

                val code = conn.responseCode
                if (code !in 200..299) {
                    error("HTTP $code")
                }

                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val userInfo = parseUserInfo(conn.getHeaderField("Subscription-Userinfo"))
                val headerTitle = conn.getHeaderField("Profile-Title")?.let { raw ->
                    if (raw.startsWith("base64:")) {
                        ConfigParser.decodeBase64Safe(raw.removePrefix("base64:")) ?: raw
                    } else raw
                }

                val groupId = existingGroupId ?: java.util.UUID.randomUUID().toString()
                val configs = ConfigParser.parseBatch(body, subscriptionId = groupId)
                if (configs.isEmpty()) {
                    error("No valid configs found in subscription")
                }

                val group = SubscriptionGroup(
                    id = groupId,
                    name = customName?.takeIf { it.isNotBlank() }
                        ?: headerTitle?.takeIf { it.isNotBlank() }
                        ?: url.host
                        ?: "Subscription",
                    url = urlStr.trim(),
                    uploadBytes = userInfo["upload"] ?: 0L,
                    downloadBytes = userInfo["download"] ?: 0L,
                    totalBytes = userInfo["total"] ?: 0L,
                    expireTimestampSec = userInfo["expire"] ?: 0L,
                    lastUpdatedMs = System.currentTimeMillis()
                )

                SubscriptionFetchResult(group, configs)
            }
        }

    private fun parseUserInfo(header: String?): Map<String, Long> {
        if (header.isNullOrBlank()) return emptyMap()
        return header.split(";")
            .mapNotNull { part ->
                val kv = part.trim().split("=", limit = 2)
                if (kv.size == 2) {
                    kv[0].trim().lowercase() to (kv[1].trim().toLongOrNull() ?: 0L)
                } else null
            }.toMap()
    }
}
