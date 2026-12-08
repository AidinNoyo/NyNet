package org.ny.Nynet.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import org.ny.Nynet.model.*

class NyNetRepository private constructor(context: Context) {
    companion object {
        @Volatile private var instance: NyNetRepository? = null
        operator fun invoke(context: Context): NyNetRepository =
            instance ?: synchronized(this) {
                instance ?: NyNetRepository(context.applicationContext).also { instance = it }
            }
        private const val USAGE_FLUSH_INTERVAL_MS = 5_000L
    }

    private val prefs = context.getSharedPreferences("nynet_store", Context.MODE_PRIVATE)
    private val _configs = MutableStateFlow<List<ServerConfig>>(emptyList()); val configs: StateFlow<List<ServerConfig>> = _configs.asStateFlow()
    private val _subscriptions = MutableStateFlow<List<SubscriptionGroup>>(emptyList()); val subscriptions: StateFlow<List<SubscriptionGroup>> = _subscriptions.asStateFlow()
    private val _selectedConfigId = MutableStateFlow<String?>(null); val selectedConfigId: StateFlow<String?> = _selectedConfigId.asStateFlow()
    private val _collapsedSubIds = MutableStateFlow<Set<String>>(emptySet()); val collapsedSubIds: StateFlow<Set<String>> = _collapsedSubIds.asStateFlow()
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
    private val _dynamicIslandEnabled = MutableStateFlow(true); val dynamicIslandEnabled: StateFlow<Boolean> = _dynamicIslandEnabled.asStateFlow()
    private val _widgetsEnabled = MutableStateFlow(true); val widgetsEnabled: StateFlow<Boolean> = _widgetsEnabled.asStateFlow()

    private val usageLock = Any()
    private val pendingUsage = HashMap<String, LongArray>()
    private var lastUsageFlushMs = 0L

    init { load() }

    private fun endpointKey(c: ServerConfig) = "${c.protocol.name}|${c.address}|${c.port}"

    // ---------- selection ----------
    fun selectConfig(id: String) {
        _selectedConfigId.value = id
        prefs.edit().putString("selected_id", id).apply()
    }

    private fun selectOrClear(id: String?) {
        _selectedConfigId.value = id
        prefs.edit().putString("selected_id", id).apply()
    }

    fun toggleSubExpanded(subId: String) {
        val next = _collapsedSubIds.value.toMutableSet().apply { if (!add(subId)) remove(subId) }
        _collapsedSubIds.value = next
        prefs.edit().putStringSet("collapsed_subs", next).apply()
    }

    fun setAllSubsExpanded(expand: Boolean) {
        val next = if (expand) emptySet() else _subscriptions.value.map { it.id }.toSet()
        _collapsedSubIds.value = next
        prefs.edit().putStringSet("collapsed_subs", next).apply()
    }

    // ---------- settings ----------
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
    fun setDynamicIslandEnabled(v: Boolean) { _dynamicIslandEnabled.value = v; prefs.edit().putBoolean("dynamic_island_enabled", v).apply() }
    fun isDynamicIslandEnabled(): Boolean = _dynamicIslandEnabled.value
    fun setWidgetsEnabled(v: Boolean) { _widgetsEnabled.value = v; prefs.edit().putBoolean("widgets_enabled", v).apply() }
    fun isWidgetsEnabled(): Boolean = _widgetsEnabled.value

    // ---------- configs ----------
    /** Adds standalone configs, skipping duplicates. Returns the number of configs actually added. */
    fun addConfigs(newConfigs: List<ServerConfig>): Int {
        if (newConfigs.isEmpty()) return 0
        val seen = _configs.value.filter { it.subscriptionId == null }.map { it.rawUri }.toHashSet()
        val fresh = newConfigs.filter { it.rawUri.isBlank() || seen.add(it.rawUri) }
        if (fresh.isEmpty()) return 0
        val updated = _configs.value + fresh
        _configs.value = updated
        if (_selectedConfigId.value == null || updated.none { it.id == _selectedConfigId.value }) selectConfig(updated.first().id)
        saveConfigs(updated)
        return fresh.size
    }

    fun upsertSubscription(group: SubscriptionGroup, newConfigs: List<ServerConfig>) {
        val prevSelected = _configs.value.firstOrNull { it.id == _selectedConfigId.value }
        val existingInGroup = _configs.value.filter { it.subscriptionId == group.id }
        val byUri = existingInGroup.associateBy { it.rawUri }
        val byKey = existingInGroup.associateBy { "${it.protocol.name}|${it.address}|${it.port}|${it.name}" }
        val byEndpoint = existingInGroup.associateBy { endpointKey(it) }
        val used = HashSet<String>()
        val merged = newConfigs.map { c ->
            val old = (byUri[c.rawUri] ?: byKey["${c.protocol.name}|${c.address}|${c.port}|${c.name}"] ?: byEndpoint[endpointKey(c)])
                ?.takeIf { used.add(it.id) }
            if (old != null) c.copy(id = old.id, pingMs = old.pingMs, uploadBytes = old.uploadBytes, downloadBytes = old.downloadBytes) else c
        }
        val oldIdx = _subscriptions.value.indexOfFirst { it.id == group.id }
        val updatedSubs = _subscriptions.value.toMutableList().apply { if (oldIdx >= 0) set(oldIdx, group) else add(group) }
        val updatedConfigs = _configs.value.filterNot { it.subscriptionId == group.id } + merged
        _subscriptions.value = updatedSubs
        _configs.value = updatedConfigs

        val sel = _selectedConfigId.value
        if (sel == null || updatedConfigs.none { it.id == sel }) {
            val fallback = prevSelected?.let { p -> merged.firstOrNull { endpointKey(it) == endpointKey(p) } } ?: updatedConfigs.firstOrNull()
            fallback?.let { selectConfig(it.id) }
        }
        saveSubscriptions(updatedSubs)
        saveConfigs(updatedConfigs)
    }

    fun moveSubscription(fromIndex: Int, toIndex: Int) {
        val list = _subscriptions.value.toMutableList()
        if (fromIndex !in list.indices || toIndex !in list.indices || fromIndex == toIndex) return
        list.add(toIndex, list.removeAt(fromIndex))
        _subscriptions.value = list
        saveSubscriptions(list)
    }

    fun reorderSubscriptions(orderedIds: List<String>) {
        val byId = _subscriptions.value.associateBy { it.id }
        val ordered = orderedIds.mapNotNull { byId[it] } + _subscriptions.value.filter { it.id !in orderedIds }
        if (ordered == _subscriptions.value) return
        _subscriptions.value = ordered
        saveSubscriptions(ordered)
    }

    fun renameSubscription(subId: String, newName: String, newUrl: String? = null) {
        val cleanName = newName.trim()
        if (cleanName.isBlank()) return
        val updated = _subscriptions.value.map { s ->
            if (s.id == subId) s.copy(name = cleanName, url = newUrl?.trim()?.ifBlank { s.url } ?: s.url) else s
        }
        _subscriptions.value = updated
        saveSubscriptions(updated)
    }

    fun updateConfig(updatedConfig: ServerConfig) {
        val updated = _configs.value.map { c ->
            if (c.id != updatedConfig.id) c
            else updatedConfig.copy(
                uploadBytes = c.uploadBytes, downloadBytes = c.downloadBytes,
                pingMs = if (c.address != updatedConfig.address || c.port != updatedConfig.port) null else c.pingMs
            )
        }
        _configs.value = updated
        saveConfigs(updated)
    }

    fun updatePings(pingMap: Map<String, Int>) {
        _configs.update { list -> list.map { c -> pingMap[c.id]?.let { c.copy(pingMs = it) } ?: c } }
        saveConfigs(_configs.value)
    }

    fun sortByPing() {
        val sorted = _configs.value.sortedWith(compareBy { val p = it.pingMs; if (p == null || p < 0) Int.MAX_VALUE else p })
        _configs.value = sorted; saveConfigs(sorted)
    }

    fun selectNextConfig(): ServerConfig? {
        val list = _configs.value
        if (list.isEmpty()) return null
        val cur = list.indexOfFirst { it.id == _selectedConfigId.value }
        val next = list[(cur + 1) % list.size]
        selectConfig(next.id)
        return next
    }

    fun selectFastestConfig(): ServerConfig? {
        val best = _configs.value.filter { (it.pingMs ?: -1) > 0 }.minByOrNull { it.pingMs!! }
        if (best != null) selectConfig(best.id)
        return best
    }

    // Traffic is accumulated in memory and flushed in batches, so the UI/disk are not hit every second.
    fun addTrafficUsage(configId: String, dUp: Long, dDown: Long) {
        if (dUp <= 0L && dDown <= 0L) return
        val shouldFlush = synchronized(usageLock) {
            val a = pendingUsage.getOrPut(configId) { LongArray(2) }
            a[0] += dUp; a[1] += dDown
            System.currentTimeMillis() - lastUsageFlushMs >= USAGE_FLUSH_INTERVAL_MS
        }
        if (shouldFlush) flushTraffic()
    }

    fun flushTraffic() {
        val snapshot: Map<String, LongArray> = synchronized(usageLock) {
            if (pendingUsage.isEmpty()) return
            val s = HashMap(pendingUsage)
            pendingUsage.clear()
            lastUsageFlushMs = System.currentTimeMillis()
            s
        }
        _configs.update { list ->
            list.map { c -> snapshot[c.id]?.let { c.copy(uploadBytes = c.uploadBytes + it[0], downloadBytes = c.downloadBytes + it[1]) } ?: c }
        }
        saveConfigs(_configs.value)
    }

    fun resetAllTrafficUsage() {
        synchronized(usageLock) { pendingUsage.clear() }
        val updated = _configs.value.map { it.copy(uploadBytes = 0L, downloadBytes = 0L) }
        _configs.value = updated; saveConfigs(updated)
    }

    fun deleteConfig(id: String) {
        val updated = _configs.value.filterNot { it.id == id }
        _configs.value = updated
        if (_selectedConfigId.value == id) selectOrClear(updated.firstOrNull()?.id)
        saveConfigs(updated)
    }

    fun deleteSubscription(subId: String) {
        val updatedSubs = _subscriptions.value.filterNot { it.id == subId }
        val updatedConfigs = _configs.value.filterNot { it.subscriptionId == subId }
        _subscriptions.value = updatedSubs; _configs.value = updatedConfigs
        if (updatedConfigs.none { it.id == _selectedConfigId.value }) selectOrClear(updatedConfigs.firstOrNull()?.id)
        val collapsed = _collapsedSubIds.value - subId
        _collapsedSubIds.value = collapsed
        prefs.edit().putStringSet("collapsed_subs", collapsed).apply()
        saveSubscriptions(updatedSubs); saveConfigs(updatedConfigs)
    }

    fun getSelectedConfig(): ServerConfig? = _configs.value.firstOrNull { it.id == _selectedConfigId.value } ?: _configs.value.firstOrNull()

    // ---------- persistence ----------
    private fun load() {
        _dnsServer.value = prefs.getString("dns_server", "1.1.1.1") ?: "1.1.1.1"
        _routingMode.value = runCatching { RoutingMode.valueOf(prefs.getString("routing_mode", RoutingMode.BYPASS_LAN_AND_IR.name)!!) }.getOrDefault(RoutingMode.BYPASS_LAN_AND_IR)
        _appRoutingMode.value = runCatching { AppRoutingMode.valueOf(prefs.getString("app_routing_mode", AppRoutingMode.ALL_APPS.name)!!) }.getOrDefault(AppRoutingMode.ALL_APPS)
        _selectedAppPackages.value = prefs.getStringSet("selected_apps", emptySet())?.toSet() ?: emptySet()
        _collapsedSubIds.value = prefs.getStringSet("collapsed_subs", emptySet())?.toSet() ?: emptySet()
        _lanShareEnabled.value = prefs.getBoolean("lan_share_enabled", false)
        _httpProxyPort.value = prefs.getInt("http_proxy_port", 10809)
        _socksProxyPort.value = prefs.getInt("socks_proxy_port", 10808)
        _enableFragment.value = prefs.getBoolean("enable_fragment", false)
        _enableMux.value = prefs.getBoolean("enable_mux", false)
        _allowInsecure.value = prefs.getBoolean("allow_insecure", false)
        _dynamicIslandEnabled.value = prefs.getBoolean("dynamic_island_enabled", true)
        _widgetsEnabled.value = prefs.getBoolean("widgets_enabled", true)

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
        val savedId = prefs.getString("selected_id", null)
        _selectedConfigId.value = if (savedId != null && _configs.value.any { it.id == savedId }) savedId else _configs.value.firstOrNull()?.id
    }

    @Synchronized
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

    @Synchronized
    private fun saveSubscriptions(list: List<SubscriptionGroup>) {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(JSONObject().put("id", s.id).put("name", s.name).put("url", s.url).put("uploadBytes", s.uploadBytes)
                .put("downloadBytes", s.downloadBytes).put("totalBytes", s.totalBytes).put("expireTimestampSec", s.expireTimestampSec).put("lastUpdatedMs", s.lastUpdatedMs))
        }
        prefs.edit().putString("subs_json", arr.toString()).apply()
    }
}
