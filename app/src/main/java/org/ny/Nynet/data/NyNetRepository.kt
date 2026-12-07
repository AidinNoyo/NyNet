package org.ny.Nynet.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import org.ny.Nynet.model.*

class NyNetRepository(context: Context) {
    private val prefs = context.getSharedPreferences("nynet_store", Context.MODE_PRIVATE)
    private val _configs = MutableStateFlow<List<ServerConfig>>(emptyList()); val configs: StateFlow<List<ServerConfig>> = _configs.asStateFlow()
    private val _subscriptions = MutableStateFlow<List<SubscriptionGroup>>(emptyList()); val subscriptions: StateFlow<List<SubscriptionGroup>> = _subscriptions.asStateFlow()
    private val _selectedConfigId = MutableStateFlow<String?>(null); val selectedConfigId: StateFlow<String?> = _selectedConfigId.asStateFlow()
    private val _routingMode = MutableStateFlow(RoutingMode.BYPASS_LAN_AND_IR); val routingMode: StateFlow<RoutingMode> = _routingMode.asStateFlow()
    private val _dnsServer = MutableStateFlow("1.1.1.1"); val dnsServer: StateFlow<String> = _dnsServer.asStateFlow()
    private val _appRoutingMode = MutableStateFlow(AppRoutingMode.ALL_APPS); val appRoutingMode: StateFlow<AppRoutingMode> = _appRoutingMode.asStateFlow()
    private val _selectedAppPackages = MutableStateFlow<Set<String>>(emptySet()); val selectedAppPackages: StateFlow<Set<String>> = _selectedAppPackages.asStateFlow()
    private val _lanShareEnabled = MutableStateFlow(false); val lanShareEnabled: StateFlow<Boolean> = _lanShareEnabled.asStateFlow()
    private val _httpProxyPort = MutableStateFlow(10809); val httpProxyPort: StateFlow<Int> = _httpProxyPort.asStateFlow()
    private val _socksProxyPort = MutableStateFlow(10808); val socksProxyPort: StateFlow<Int> = _socksProxyPort.asStateFlow()
    private val _enableFragment = MutableStateFlow(false); val enableFragment: StateFlow<Boolean> = _enableFragment.asStateFlow()
    private val _enableMux = MutableStateFlow(false); val enableMux: StateFlow<Boolean> = _enableMux.asStateFlow()
    private val _allowInsecure = MutableStateFlow(false); val allowInsecure: StateFlow<Boolean> = _allowInsecure.asStateFlow()

    init { load() }

    fun selectConfig(id: String) { _selectedConfigId.value = id; prefs.edit().putString("selected_id", id).apply() }
    fun setRoutingMode(m: RoutingMode) { _routingMode.value = m; prefs.edit().putString("routing_mode", m.name).apply() }
    fun setDnsServer(d: String) { _dnsServer.value = d.trim().ifBlank { "1.1.1.1" }; prefs.edit().putString("dns_server", _dnsServer.value).apply() }
    fun setAppRoutingMode(m: AppRoutingMode) { _appRoutingMode.value = m; prefs.edit().putString("app_routing_mode", m.name).apply() }
    fun toggleAppPackage(pkg: String) {
        val next = _selectedAppPackages.value.toMutableSet().apply { if (!add(pkg)) remove(pkg) }
        _selectedAppPackages.value = next; prefs.edit().putStringSet("selected_apps", next).apply()
    }
    fun clearSelectedApps() { _selectedAppPackages.value = emptySet(); prefs.edit().putStringSet("selected_apps", emptySet()).apply() }
    fun setLanShareEnabled(v: Boolean) { _lanShareEnabled.value = v; prefs.edit().putBoolean("lan_share_enabled", v).apply() }
    fun setProxyPorts(http: Int, socks: Int) {
        val h = http.coerceIn(1024, 65535); val s = socks.coerceIn(1024, 65535)
        _httpProxyPort.value = h; _socksProxyPort.value = s
        prefs.edit().putInt("http_proxy_port", h).putInt("socks_proxy_port", s).apply()
    }
    fun setEnableFragment(v: Boolean) { _enableFragment.value = v; prefs.edit().putBoolean("enable_fragment", v).apply() }
    fun setEnableMux(v: Boolean) { _enableMux.value = v; prefs.edit().putBoolean("enable_mux", v).apply() }
    fun setAllowInsecure(v: Boolean) { _allowInsecure.value = v; prefs.edit().putBoolean("allow_insecure", v).apply() }

    fun addConfigs(newConfigs: List<ServerConfig>) {
        if (newConfigs.isEmpty()) return
        val updated = _configs.value + newConfigs
        _configs.value = updated
        if (_selectedConfigId.value == null) selectConfig(updated.first().id)
        saveConfigs(updated)
    }

    fun upsertSubscription(group: SubscriptionGroup, newConfigs: List<ServerConfig>) {
        val oldTraffic = _configs.value.filter { it.subscriptionId == group.id }.associate { it.rawUri to (it.uploadBytes to it.downloadBytes) }
        val merged = newConfigs.map { c -> oldTraffic[c.rawUri]?.let { c.copy(uploadBytes = it.first, downloadBytes = it.second) } ?: c }
        val updatedSubs = _subscriptions.value.filterNot { it.id == group.id } + group
        val updatedConfigs = _configs.value.filterNot { it.subscriptionId == group.id } + merged
        _subscriptions.value = updatedSubs; _configs.value = updatedConfigs
        if (_selectedConfigId.value == null || updatedConfigs.none { it.id == _selectedConfigId.value }) {
            updatedConfigs.firstOrNull()?.let { selectConfig(it.id) }
        }
        saveSubscriptions(updatedSubs); saveConfigs(updatedConfigs)
    }

    fun updatePings(pingMap: Map<String, Int>) {
        val updated = _configs.value.map { c -> pingMap[c.id]?.let { c.copy(pingMs = it) } ?: c }
        _configs.value = updated; saveConfigs(updated)
    }

    fun sortByPing() {
        val sorted = _configs.value.sortedWith(compareBy { val p = it.pingMs; if (p == null || p < 0) Int.MAX_VALUE else p })
        _configs.value = sorted; saveConfigs(sorted)
    }

    fun selectFastestConfig(): ServerConfig? {
        val best = _configs.value.filter { (it.pingMs ?: -1) > 0 }.minByOrNull { it.pingMs!! }
        if (best != null) selectConfig(best.id)
        return best
    }

    fun addTrafficUsage(configId: String, dUp: Long, dDown: Long) {
        if (dUp <= 0L && dDown <= 0L) return
        val updated = _configs.value.map { c -> if (c.id == configId) c.copy(uploadBytes = c.uploadBytes + dUp, downloadBytes = c.downloadBytes + dDown) else c }
        _configs.value = updated; saveConfigs(updated)
    }

    fun resetAllTrafficUsage() {
        val updated = _configs.value.map { it.copy(uploadBytes = 0L, downloadBytes = 0L) }
        _configs.value = updated; saveConfigs(updated)
    }

    fun deleteConfig(id: String) {
        val updated = _configs.value.filterNot { it.id == id }
        _configs.value = updated
        if (_selectedConfigId.value == id) { _selectedConfigId.value = updated.firstOrNull()?.id; prefs.edit().putString("selected_id", _selectedConfigId.value).apply() }
        saveConfigs(updated)
    }

    fun deleteSubscription(subId: String) {
        val updatedSubs = _subscriptions.value.filterNot { it.id == subId }
        val updatedConfigs = _configs.value.filterNot { it.subscriptionId == subId }
        _subscriptions.value = updatedSubs; _configs.value = updatedConfigs
        if (updatedConfigs.none { it.id == _selectedConfigId.value }) {
            _selectedConfigId.value = updatedConfigs.firstOrNull()?.id; prefs.edit().putString("selected_id", _selectedConfigId.value).apply()
        }
        saveSubscriptions(updatedSubs); saveConfigs(updatedConfigs)
    }

    fun getSelectedConfig(): ServerConfig? = _configs.value.firstOrNull { it.id == _selectedConfigId.value } ?: _configs.value.firstOrNull()

    private fun load() {
        _selectedConfigId.value = prefs.getString("selected_id", null)
        _dnsServer.value = prefs.getString("dns_server", "1.1.1.1") ?: "1.1.1.1"
        _routingMode.value = runCatching { RoutingMode.valueOf(prefs.getString("routing_mode", RoutingMode.BYPASS_LAN_AND_IR.name)!!) }.getOrDefault(RoutingMode.BYPASS_LAN_AND_IR)
        _appRoutingMode.value = runCatching { AppRoutingMode.valueOf(prefs.getString("app_routing_mode", AppRoutingMode.ALL_APPS.name)!!) }.getOrDefault(AppRoutingMode.ALL_APPS)
        _selectedAppPackages.value = prefs.getStringSet("selected_apps", emptySet())?.toSet() ?: emptySet()
        _lanShareEnabled.value = prefs.getBoolean("lan_share_enabled", false)
        _httpProxyPort.value = prefs.getInt("http_proxy_port", 10809)
        _socksProxyPort.value = prefs.getInt("socks_proxy_port", 10808)
        _enableFragment.value = prefs.getBoolean("enable_fragment", false)
        _enableMux.value = prefs.getBoolean("enable_mux", false)
        _allowInsecure.value = prefs.getBoolean("allow_insecure", false)
        val subsArr = JSONArray(prefs.getString("subs_json", "[]") ?: "[]")
        _subscriptions.value = (0 until subsArr.length()).map { i ->
            val o = subsArr.getJSONObject(i)
            SubscriptionGroup(o.getString("id"), o.getString("name"), o.getString("url"), o.optLong("uploadBytes", 0L), o.optLong("downloadBytes", 0L), o.optLong("totalBytes", 0L), o.optLong("expireTimestampSec", 0L), o.optLong("lastUpdatedMs", 0L))
        }
        val cfgArr = JSONArray(prefs.getString("configs_json", "[]") ?: "[]")
        _configs.value = (0 until cfgArr.length()).map { i ->
            val o = cfgArr.getJSONObject(i)
            ServerConfig(
                id = o.getString("id"), name = o.getString("name"), protocol = ProtocolType.valueOf(o.getString("protocol")),
                address = o.getString("address"), port = o.getInt("port"), uuidOrPassword = o.getString("uuidOrPassword"),
                encryption = o.optString("encryption", "none"), network = o.optString("network", "tcp"), headerType = o.optString("headerType", "none"), allowInsecure = o.optBoolean("allowInsecure", false), security = o.optString("security", "none"), sni = o.optString("sni", ""),
                host = o.optString("host", ""), path = o.optString("path", ""), flow = o.optString("flow", ""),
                publicKey = o.optString("publicKey", ""), shortId = o.optString("shortId", ""),
                fingerprint = o.optString("fingerprint", "chrome"), alpn = o.optString("alpn", ""),
                serviceName = o.optString("serviceName", ""), xhttpMode = o.optString("xhttpMode", "auto"), xhttpExtra = o.optString("xhttpExtra", ""), spiderX = o.optString("spiderX", ""), method = o.optString("method", "chacha20-ietf-poly1305"),
                alterId = o.optInt("alterId", 0), rawUri = o.optString("rawUri", ""),
                subscriptionId = o.optString("subscriptionId").takeIf { it.isNotBlank() && it != "null" },
                pingMs = if (o.has("pingMs") && !o.isNull("pingMs")) o.getInt("pingMs") else null,
                uploadBytes = o.optLong("uploadBytes", 0L), downloadBytes = o.optLong("downloadBytes", 0L)
            )
        }
    }

    private fun saveConfigs(list: List<ServerConfig>) {
        val arr = JSONArray()
        list.forEach { c ->
            arr.put(JSONObject().put("id", c.id).put("name", c.name).put("protocol", c.protocol.name).put("address", c.address)
                .put("port", c.port).put("uuidOrPassword", c.uuidOrPassword).put("encryption", c.encryption).put("network", c.network).put("headerType", c.headerType).put("allowInsecure", c.allowInsecure).put("security", c.security)
                .put("sni", c.sni).put("host", c.host).put("path", c.path).put("flow", c.flow).put("publicKey", c.publicKey)
                .put("shortId", c.shortId).put("fingerprint", c.fingerprint).put("alpn", c.alpn).put("serviceName", c.serviceName).put("xhttpMode", c.xhttpMode).put("xhttpExtra", c.xhttpExtra).put("spiderX", c.spiderX)
                .put("method", c.method).put("alterId", c.alterId).put("rawUri", c.rawUri).put("subscriptionId", c.subscriptionId)
                .put("pingMs", c.pingMs).put("uploadBytes", c.uploadBytes).put("downloadBytes", c.downloadBytes))
        }
        prefs.edit().putString("configs_json", arr.toString()).apply()
    }

    private fun saveSubscriptions(list: List<SubscriptionGroup>) {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(JSONObject().put("id", s.id).put("name", s.name).put("url", s.url).put("uploadBytes", s.uploadBytes)
                .put("downloadBytes", s.downloadBytes).put("totalBytes", s.totalBytes).put("expireTimestampSec", s.expireTimestampSec).put("lastUpdatedMs", s.lastUpdatedMs))
        }
        prefs.edit().putString("subs_json", arr.toString()).apply()
    }
}
