package org.ny.Nynet.parser

import android.util.Base64
import org.json.JSONObject
import org.ny.Nynet.model.ProtocolType
import org.ny.Nynet.model.ServerConfig
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

object ConfigParser {

    fun parseBatch(rawContent: String, subscriptionId: String? = null): List<ServerConfig> {
        val trimmed = rawContent.trim()
        if (trimmed.isEmpty()) return emptyList()
        val decoded = if (!trimmed.contains("://") && trimmed.none { it.isWhitespace() }) {
            decodeBase64Safe(trimmed) ?: trimmed
        } else trimmed
        return decoded.lines().map { it.trim() }.filter { it.isNotEmpty() }.mapNotNull { parseSingle(it, subscriptionId) }
    }

    fun parseSingle(uri: String, subscriptionId: String? = null): ServerConfig? {
        val clean = uri.trim()
        return runCatching {
            when {
                clean.startsWith("vless://", true) -> parseAuthorityUri(clean, ProtocolType.VLESS, subscriptionId)
                clean.startsWith("trojan://", true) -> parseAuthorityUri(clean, ProtocolType.TROJAN, subscriptionId)
                clean.startsWith("vmess://", true) -> parseVmess(clean, subscriptionId)
                clean.startsWith("ss://", true) -> parseShadowsocks(clean, subscriptionId)
                else -> null
            }
        }.getOrNull()
    }

    private fun parseAuthorityUri(uriStr: String, protocol: ProtocolType, subscriptionId: String?): ServerConfig? {
        val schemeIdx = uriStr.indexOf("://")
        if (schemeIdx < 0) return null
        val rest = uriStr.substring(schemeIdx + 3)

        val hashIdx = rest.indexOf('#')
        val beforeHash = if (hashIdx >= 0) rest.substring(0, hashIdx) else rest
        val remark = if (hashIdx >= 0) decodeUrl(rest.substring(hashIdx + 1)) else ""

        val qIdx = beforeHash.indexOf('?')
        val authority = if (qIdx >= 0) beforeHash.substring(0, qIdx) else beforeHash
        val rawQuery = if (qIdx >= 0) beforeHash.substring(qIdx + 1) else ""

        val atIdx = authority.lastIndexOf('@')
        if (atIdx <= 0) return null
        val userInfo = decodeUrl(authority.substring(0, atIdx))
        val hostPort = authority.substring(atIdx + 1)

        val (host, port) = splitHostPort(hostPort) ?: return null
        val params = parseQuery(rawQuery)
        val rawNet = (params["type"] ?: "tcp").lowercase()
        val net = if (rawNet == "splithttp") "xhttp" else rawNet
        val defaultSec = if (protocol == ProtocolType.TROJAN) "tls" else "none"
        val insecure = params["allowInsecure"] in listOf("1", "true") || params["insecure"] in listOf("1", "true")

        return ServerConfig(
            name = remark.ifBlank { "$host:$port" },
            protocol = protocol,
            address = host,
            port = port,
            uuidOrPassword = userInfo,
            encryption = params["encryption"]?.ifBlank { "none" } ?: "none",
            network = net,
            headerType = params["headerType"] ?: "none",
            security = (params["security"] ?: defaultSec).lowercase(),
            sni = params["sni"] ?: params["peer"] ?: "",
            host = params["host"] ?: "",
            path = params["path"] ?: "",
            flow = params["flow"] ?: "",
            publicKey = params["pbk"] ?: "",
            shortId = params["sid"] ?: "",
            fingerprint = params["fp"] ?: "",
            alpn = params["alpn"] ?: "",
            serviceName = params["serviceName"] ?: "",
            xhttpMode = params["mode"] ?: "auto",
            xhttpExtra = params["extra"] ?: "",
            spiderX = params["spx"] ?: "",
            allowInsecure = insecure,
            rawUri = uriStr,
            subscriptionId = subscriptionId
        )
    }

    private fun parseVmess(uriStr: String, subscriptionId: String?): ServerConfig? {
        val encoded = uriStr.substringAfter("://").trim()
        val jsonText = decodeBase64Safe(encoded) ?: return null
        val json = JSONObject(jsonText)
        val address = json.optString("add")
        val port = json.optString("port").toIntOrNull() ?: json.optInt("port", 443)
        val id = json.optString("id")
        if (address.isBlank() || id.isBlank()) return null
        val rawNet = json.optString("net", "tcp").ifBlank { "tcp" }.lowercase()
        val net = if (rawNet == "splithttp") "xhttp" else rawNet

        return ServerConfig(
            name = json.optString("ps").ifBlank { "$address:$port" },
            protocol = ProtocolType.VMESS,
            address = address,
            port = port,
            uuidOrPassword = id,
            network = net,
            headerType = json.optString("type", "none").ifBlank { "none" },
            security = json.optString("tls", "none").ifBlank { "none" }.lowercase(),
            sni = json.optString("sni", ""),
            host = json.optString("host", ""),
            path = json.optString("path", ""),
            fingerprint = json.optString("fp", ""),
            alpn = json.optString("alpn", ""),
            xhttpMode = json.optString("type", "auto").ifBlank { "auto" },
            alterId = json.optInt("aid", 0),
            rawUri = uriStr,
            subscriptionId = subscriptionId
        )
    }

    private fun parseShadowsocks(uriStr: String, subscriptionId: String?): ServerConfig? {
        val withoutScheme = uriStr.substringAfter("://")
        val fragmentSplit = withoutScheme.split("#", limit = 2)
        val remark = if (fragmentSplit.size > 1) decodeUrl(fragmentSplit[1]) else ""
        val mainPart = fragmentSplit[0]
        val (methodAndPass, hostAndPort) = if (mainPart.contains("@")) {
            val parts = mainPart.split("@", limit = 2)
            (decodeBase64Safe(parts[0]) ?: parts[0]) to parts[1].substringBefore("?")
        } else {
            val decodedAll = decodeBase64Safe(mainPart) ?: return null
            val parts = decodedAll.split("@", limit = 2)
            if (parts.size != 2) return null
            parts[0] to parts[1]
        }
        val auth = methodAndPass.split(":", limit = 2)
        if (auth.size != 2) return null
        val (host, port) = splitHostPort(hostAndPort) ?: return null
        return ServerConfig(
            name = remark.ifBlank { "$host:$port" },
            protocol = ProtocolType.SHADOWSOCKS,
            address = host,
            port = port,
            uuidOrPassword = auth[1],
            method = auth[0],
            rawUri = uriStr,
            subscriptionId = subscriptionId
        )
    }

    private fun splitHostPort(hostPort: String): Pair<String, Int>? {
        val clean = hostPort.substringBefore("/")
        return if (clean.startsWith("[")) {
            val end = clean.indexOf(']')
            if (end <= 1) return null
            clean.substring(1, end) to (clean.substring(end + 1).removePrefix(":").toIntOrNull() ?: 443)
        } else {
            val idx = clean.lastIndexOf(':')
            if (idx <= 0) return null
            clean.substring(0, idx) to (clean.substring(idx + 1).toIntOrNull() ?: 443)
        }
    }

    private fun parseQuery(rawQuery: String): Map<String, String> {
        if (rawQuery.isBlank()) return emptyMap()
        return rawQuery.split("&").mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) null else decodeUrl(pair.substring(0, idx)) to decodeUrl(pair.substring(idx + 1))
        }.toMap()
    }

    private fun decodeUrl(v: String?): String =
        if (v.isNullOrBlank()) "" else runCatching { URLDecoder.decode(v, StandardCharsets.UTF_8.name()) }.getOrDefault(v)

    fun toUri(c: ServerConfig): String = when (c.protocol) {
        ProtocolType.VLESS, ProtocolType.TROJAN -> {
            val scheme = if (c.protocol == ProtocolType.VLESS) "vless" else "trojan"
            val q = mutableListOf<String>()
            q += "type=${enc(if (c.network == "xhttp") "xhttp" else c.network)}"
            if (c.protocol == ProtocolType.VLESS) q += "encryption=${enc(c.encryption.ifBlank { "none" })}"
            q += "security=${enc(c.security.ifBlank { "none" })}"
            if (c.sni.isNotBlank()) q += "sni=${enc(c.sni)}"
            if (c.host.isNotBlank()) q += "host=${enc(c.host)}"
            if (c.path.isNotBlank()) q += "path=${enc(c.path)}"
            if (c.flow.isNotBlank()) q += "flow=${enc(c.flow)}"
            if (c.publicKey.isNotBlank()) q += "pbk=${enc(c.publicKey)}"
            if (c.shortId.isNotBlank()) q += "sid=${enc(c.shortId)}"
            if (c.fingerprint.isNotBlank()) q += "fp=${enc(c.fingerprint)}"
            if (c.alpn.isNotBlank()) q += "alpn=${enc(c.alpn)}"
            if (c.serviceName.isNotBlank()) q += "serviceName=${enc(c.serviceName)}"
            if (c.network == "xhttp" && c.xhttpMode.isNotBlank()) q += "mode=${enc(c.xhttpMode)}"
            if (c.xhttpExtra.isNotBlank()) q += "extra=${enc(c.xhttpExtra)}"
            if (c.spiderX.isNotBlank()) q += "spx=${enc(c.spiderX)}"
            if (c.headerType.isNotBlank() && c.headerType != "none") q += "headerType=${enc(c.headerType)}"
            if (c.allowInsecure) q += "allowInsecure=1"
            "$scheme://${enc(c.uuidOrPassword)}@${c.address}:${c.port}?${q.joinToString("&")}#${enc(c.name)}"
        }
        ProtocolType.VMESS -> {
            val j = JSONObject()
                .put("v", "2").put("ps", c.name).put("add", c.address).put("port", c.port)
                .put("id", c.uuidOrPassword).put("aid", c.alterId).put("net", c.network)
                .put("type", if (c.network == "xhttp") c.xhttpMode else c.headerType)
                .put("host", c.host).put("path", c.path).put("tls", c.security)
                .put("sni", c.sni).put("fp", c.fingerprint).put("alpn", c.alpn)
            "vmess://" + Base64.encodeToString(j.toString().toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP)
        }
        ProtocolType.SHADOWSOCKS -> {
            val auth = Base64.encodeToString("${c.method}:${c.uuidOrPassword}".toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP or Base64.URL_SAFE or Base64.NO_PADDING)
            "ss://$auth@${c.address}:${c.port}#${enc(c.name)}"
        }
    }

    private fun enc(v: String): String = URLEncoder.encode(v, StandardCharsets.UTF_8.name()).replace("+", "%20")

    fun decodeBase64Safe(input: String): String? {
        val cleaned = input.trim().replace('-', '+').replace('_', '/')
        val padded = cleaned + "=".repeat((4 - cleaned.length % 4) % 4)
        return runCatching { String(Base64.decode(padded, Base64.DEFAULT), StandardCharsets.UTF_8) }.getOrNull()
    }
}
