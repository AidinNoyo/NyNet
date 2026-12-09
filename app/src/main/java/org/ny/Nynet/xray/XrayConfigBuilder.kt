package org.ny.Nynet.xray

import org.json.JSONArray
import org.json.JSONObject
import org.ny.Nynet.model.GroupDataSaverConfig
import org.ny.Nynet.model.ProtocolType
import org.ny.Nynet.model.RoutingMode
import org.ny.Nynet.model.ServerConfig

object XrayConfigBuilder {

    fun build(
        config: ServerConfig,
        routingMode: RoutingMode = RoutingMode.BYPASS_LAN_AND_IR,
        dnsServer: String = "1.1.1.1",
        socksPort: Int = 10808,
        httpPort: Int = 10809,
        lanShareEnabled: Boolean = false,
        allowInsecure: Boolean = false,
        enableMux: Boolean = false,
        enableFragment: Boolean = false,
        includeInbounds: Boolean = true,
        dataSaver: GroupDataSaverConfig? = null
    ): String {
        val saver = dataSaver?.takeIf { it.enabled }
        val listenIp = if (lanShareEnabled) "0.0.0.0" else "127.0.0.1"
        val sysPolicy = JSONObject().put("statsOutboundUplink", true).put("statsOutboundDownlink", true)
        val policy = JSONObject().put("system", sysPolicy)
        if (saver?.preferMuxAndLowKeepAlive == true) {
            policy.put("levels", JSONObject().put("0", JSONObject()
                .put("handshake", 4)
                .put("connIdle", 120)
                .put("uplinkOnly", 1)
                .put("downlinkOnly", 2)
            ))
        }

        val root = JSONObject()
            .put("log", JSONObject().put("loglevel", "warning"))
            .put("stats", JSONObject())
            .put("policy", policy)

        if (includeInbounds) {
            root.put("dns", JSONObject().put("servers", JSONArray().put("localhost").put(dnsServer)))
            root.put("inbounds", JSONArray()
                .put(JSONObject().put("tag", "socks-in").put("port", socksPort).put("listen", listenIp).put("protocol", "socks")
                    .put("settings", JSONObject().put("auth", "noauth").put("udp", true))
                    .put("sniffing", JSONObject().put("enabled", true).put("destOverride", JSONArray().put("http").put("tls").put("quic"))))
                .put(JSONObject().put("tag", "http-in").put("port", httpPort).put("listen", listenIp).put("protocol", "http")
                    .put("settings", JSONObject().put("allowTransparent", false)))
            )
        } else {
            root.put("inbounds", JSONArray())
        }

        val effectiveMux = enableMux || (saver?.preferMuxAndLowKeepAlive == true)
        val muxConcurrency = if (saver?.preferMuxAndLowKeepAlive == true) 4 else 8
        val outbounds = JSONArray()
            .put(buildOutbound(config, allowInsecure || config.allowInsecure, effectiveMux, muxConcurrency, enableFragment))
            .put(JSONObject().put("tag", "direct").put("protocol", "freedom"))
            .put(JSONObject().put("tag", "block").put("protocol", "blackhole"))
        if (enableFragment) {
            outbounds.put(JSONObject().put("tag", "fragment").put("protocol", "freedom").put("settings",
                JSONObject().put("fragment", JSONObject().put("packets", "tlshello").put("length", "100-200").put("interval", "10-20"))))
        }
        root.put("outbounds", outbounds)

        val privateCidrs = JSONArray().put("10.0.0.0/8").put("172.16.0.0/12").put("192.168.0.0/16").put("127.0.0.0/8").put("fc00::/7")
        val rules = JSONArray().put(JSONObject().put("type", "field").put("ip", privateCidrs).put("outboundTag", "direct"))
        if (routingMode == RoutingMode.BYPASS_LAN_AND_IR || saver?.smartDirectBypass == true) {
            rules.put(JSONObject().put("type", "field").put("domain", JSONArray().put("regexp:.*\\.ir$")).put("outboundTag", "direct"))
        }
        if (saver != null) {
            if (saver.smartDirectBypass) {
                rules.put(JSONObject().put("type", "field").put("ip", JSONArray().put("224.0.0.0/4").put("ff00::/8")).put("outboundTag", "direct"))
                rules.put(JSONObject().put("type", "field").put("network", "udp").put("port", "123").put("outboundTag", "direct"))
            }
            if (saver.blockAdsAndTrackers) {
                val adDomains = JSONArray()
                    .put("domain:doubleclick.net")
                    .put("domain:googlesyndication.com")
                    .put("domain:google-analytics.com")
                    .put("domain:googletagmanager.com")
                    .put("domain:app-measurement.com")
                    .put("domain:adservice.google.com")
                    .put("domain:ads.yahoo.com")
                    .put("domain:adnxs.com")
                    .put("domain:criteo.com")
                    .put("domain:taboola.com")
                    .put("domain:outbrain.com")
                    .put("domain:scorecardresearch.com")
                    .put("domain:branch.io")
                    .put("domain:appsflyer.com")
                    .put("domain:adjust.com")
                    .put("domain:crashlytics.com")
                    .put("domain:sentry.io")
                    .put("domain:mixpanel.com")
                    .put("domain:amplitude.com")
                    .put("domain:segment.io")
                    .put("domain:clarity.ms")
                    .put("domain:mc.yandex.ru")
                    .put("domain:umeng.com")
                    .put("domain:telemetry.mozilla.org")
                    .put("domain:vortex.data.microsoft.com")
                rules.put(JSONObject().put("type", "field").put("domain", adDomains).put("outboundTag", "block"))
            }
            if (saver.blockQuicAndTorrent) {
                rules.put(JSONObject().put("type", "field").put("protocol", JSONArray().put("bittorrent")).put("outboundTag", "block"))
                rules.put(JSONObject().put("type", "field").put("network", "udp").put("port", "443").put("outboundTag", "block"))
            }
        }
        root.put("routing", JSONObject().put("domainStrategy", "AsIs").put("rules", rules))
        return root.toString(2)
    }

    private fun buildOutbound(c: ServerConfig, allowInsecure: Boolean, enableMux: Boolean, muxConcurrency: Int, enableFragment: Boolean): JSONObject {
        val out = JSONObject().put("tag", "proxy")
        when (c.protocol) {
            ProtocolType.VLESS -> {
                out.put("protocol", "vless")
                val u = JSONObject().put("id", c.uuidOrPassword).put("encryption", c.encryption.ifBlank { "none" })
                    .apply { if (c.flow.isNotBlank()) put("flow", c.flow) }
                out.put("settings", JSONObject().put("vnext", JSONArray().put(JSONObject().put("address", c.address).put("port", c.port).put("users", JSONArray().put(u)))))
            }
            ProtocolType.VMESS -> {
                out.put("protocol", "vmess")
                val u = JSONObject().put("id", c.uuidOrPassword).put("alterId", c.alterId).put("security", "auto")
                out.put("settings", JSONObject().put("vnext", JSONArray().put(JSONObject().put("address", c.address).put("port", c.port).put("users", JSONArray().put(u)))))
            }
            ProtocolType.TROJAN -> out.put("protocol", "trojan").put("settings", JSONObject().put("servers", JSONArray().put(JSONObject().put("address", c.address).put("port", c.port).put("password", c.uuidOrPassword))))
            ProtocolType.SHADOWSOCKS -> out.put("protocol", "shadowsocks").put("settings", JSONObject().put("servers", JSONArray().put(JSONObject().put("address", c.address).put("port", c.port).put("method", c.method).put("password", c.uuidOrPassword))))
        }
        if (c.protocol != ProtocolType.SHADOWSOCKS) {
            val net = if (c.network == "splithttp") "xhttp" else c.network
            val stream = JSONObject().put("network", net).put("security", c.security)
            if (enableFragment) stream.put("sockopt", JSONObject().put("dialerProxy", "fragment"))
            if (c.security == "tls") {
                val tls = JSONObject().put("serverName", c.sni.ifBlank { c.host.ifBlank { c.address } })
                    .put("allowInsecure", allowInsecure)
                if (c.fingerprint.isNotBlank()) tls.put("fingerprint", c.fingerprint)
                if (c.alpn.isNotBlank()) tls.put("alpn", JSONArray(c.alpn.split(",").map { it.trim() }.filter { it.isNotEmpty() }))
                stream.put("tlsSettings", tls)
            } else if (c.security == "reality") {
                val reality = JSONObject().put("serverName", c.sni.ifBlank { c.address })
                    .put("fingerprint", c.fingerprint.ifBlank { "chrome" })
                    .put("publicKey", c.publicKey).put("shortId", c.shortId)
                if (c.spiderX.isNotBlank()) reality.put("spiderX", c.spiderX)
                stream.put("realitySettings", reality)
            }
            when (net) {
                "tcp" -> {
                    if (c.headerType == "http") {
                        val req = JSONObject().put("path", JSONArray().put(c.path.ifBlank { "/" }))
                        if (c.host.isNotBlank()) req.put("headers", JSONObject().put("Host", JSONArray(c.host.split(",").map { it.trim() })))
                        stream.put("tcpSettings", JSONObject().put("header", JSONObject().put("type", "http").put("request", req)))
                    }
                }
                "xhttp" -> {
                    val xhttp = JSONObject().put("path", c.path.ifBlank { "/" }).put("mode", c.xhttpMode.ifBlank { "auto" })
                    if (c.host.isNotBlank()) xhttp.put("host", c.host)
                    if (c.xhttpExtra.isNotBlank()) runCatching { xhttp.put("extra", JSONObject(c.xhttpExtra)) }
                    stream.put("xhttpSettings", xhttp)
                }
                "httpupgrade" -> {
                    val hu = JSONObject().put("path", c.path.ifBlank { "/" })
                    if (c.host.isNotBlank()) hu.put("host", c.host)
                    stream.put("httpupgradeSettings", hu)
                }
                "ws" -> {
                    val ws = JSONObject().put("path", c.path.ifBlank { "/" })
                    if (c.host.isNotBlank()) { ws.put("host", c.host); ws.put("headers", JSONObject().put("Host", c.host)) }
                    stream.put("wsSettings", ws)
                }
                "grpc" -> stream.put("grpcSettings", JSONObject().put("serviceName", c.serviceName))
                "h2", "http" -> {
                    val h2 = JSONObject().put("path", c.path.ifBlank { "/" })
                    if (c.host.isNotBlank()) h2.put("host", JSONArray(c.host.split(",").map { it.trim() }))
                    stream.put("httpSettings", h2)
                }
            }
            out.put("streamSettings", stream)
        }
        if (enableMux && c.flow.isBlank() && c.network != "xhttp") out.put("mux", JSONObject().put("enabled", true).put("concurrency", muxConcurrency))
        return out
    }
}
