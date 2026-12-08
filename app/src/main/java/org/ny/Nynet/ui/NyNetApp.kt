package org.ny.Nynet.ui

import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlinx.coroutines.launch
import org.ny.Nynet.data.NyNetRepository
import org.ny.Nynet.model.*
import org.ny.Nynet.network.PingTester
import org.ny.Nynet.network.SubscriptionFetcher
import org.ny.Nynet.parser.ConfigParser
import org.ny.Nynet.service.NyNetVpnService
import org.ny.Nynet.ui.theme.*
import org.ny.Nynet.xray.Libv2rayBridge
import org.ny.Nynet.xray.XrayConfigBuilder

@Composable
fun NyNetApp(repository: NyNetRepository, onRequestStartVpn: () -> Unit, onStopVpn: () -> Unit) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val configs by repository.configs.collectAsState()
    val subscriptions by repository.subscriptions.collectAsState()
    val selectedId by repository.selectedConfigId.collectAsState()
    val routingMode by repository.routingMode.collectAsState()
    val dnsServer by repository.dnsServer.collectAsState()
    val appRoutingMode by repository.appRoutingMode.collectAsState()
    val selectedApps by repository.selectedAppPackages.collectAsState()
    val lanShare by repository.lanShareEnabled.collectAsState()
    val httpPort by repository.httpProxyPort.collectAsState()
    val socksPort by repository.socksProxyPort.collectAsState()
    val enableFragment by repository.enableFragment.collectAsState()
    val enableMux by repository.enableMux.collectAsState()
    val allowInsecure by repository.allowInsecure.collectAsState()
    val dynamicIsland by repository.dynamicIslandEnabled.collectAsState()
    val vpnStats by NyNetVpnService.stats.collectAsState()

    var tab by remember { mutableIntStateOf(0) }
    var showImport by remember { mutableStateOf(false) }
    var showAppPicker by remember { mutableStateOf(false) }
    var pingingIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var refreshingSubIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pendingDeleteConfig by remember { mutableStateOf<ServerConfig?>(null) }
    var pendingDeleteSub by remember { mutableStateOf<SubscriptionGroup?>(null) }
    var confirmResetStats by remember { mutableStateOf(false) }
    var previewConfig by remember { mutableStateOf<ServerConfig?>(null) }
    val activeConfig = configs.firstOrNull { it.id == selectedId } ?: configs.firstOrNull()

    fun runPingTargets(targets: List<ServerConfig>) {
        if (targets.isEmpty()) return
        pingingIds = pingingIds + targets.map { it.id }
        scope.launch {
            PingTester.pingBatchIncremental(context, targets, allowInsecure, enableFragment) { id, ms ->
                repository.updatePings(mapOf(id to ms))
                pingingIds = pingingIds - id
            }
        }
    }

    Scaffold(
        containerColor = BgObsidian,
        bottomBar = {
            NavigationBar(containerColor = SurfaceCard) {
                listOf(
                    Triple(0, Icons.Rounded.Shield, "Connect"),
                    Triple(1, Icons.Rounded.Dns, "Configs"),
                    Triple(2, Icons.Rounded.DataUsage, "Usage"),
                    Triple(3, Icons.Rounded.Settings, "Settings")
                ).forEach { (idx, icon, label) ->
                    NavigationBarItem(
                        selected = tab == idx,
                        onClick = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); tab = idx },
                        icon = { Icon(icon, null) },
                        label = { Text(label) }
                    )
                }
            }
        },
        floatingActionButton = {
            AnimatedVisibility(visible = tab == 1, enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut()) {
                FloatingActionButton(onClick = { showImport = true }, containerColor = EmeraldPrimary, contentColor = Color(0xFF032118)) {
                    Icon(Icons.Rounded.Add, "Import")
                }
            }
        }
    ) { padding ->
        Crossfade(targetState = tab, animationSpec = tween(220), modifier = Modifier.fillMaxSize().padding(padding), label = "tabs") { currentTab ->
            when (currentTab) {
                0 -> HomeTab(
                    activeConfig = activeConfig, stats = vpnStats,
                    isPingingActive = activeConfig != null && pingingIds.contains(activeConfig.id),
                    lanShare = lanShare, httpPort = httpPort,
                    onToggle = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        if (vpnStats.state == ConnectionState.DISCONNECTED) {
                            if (activeConfig == null) showImport = true else onRequestStartVpn()
                        } else onStopVpn()
                    },
                    onQuickPing = { activeConfig?.let { runPingTargets(listOf(it)) } },
                    onOpenConfigs = { tab = 1 }
                )
                1 -> ConfigsTab(
                    configs = configs, subscriptions = subscriptions, selectedId = activeConfig?.id,
                    pingingIds = pingingIds, refreshingSubIds = refreshingSubIds,
                    onSelect = { c -> repository.selectConfig(c.id); if (vpnStats.state == ConnectionState.CONNECTED) { onStopVpn(); onRequestStartVpn() } },
                    onPingSingle = { runPingTargets(listOf(it)) },
                    onPingGroup = { runPingTargets(it) },
                    onPingAll = { runPingTargets(configs) },
                    onSortByPing = { repository.sortByPing() },
                    onSelectFastest = {
                        val best = repository.selectFastestConfig()
                        Toast.makeText(context, best?.let { "Selected ${it.name} (${it.pingMs}ms)" } ?: "Run Ping first", Toast.LENGTH_SHORT).show()
                    },
                    onRefreshSub = { sub ->
                        refreshingSubIds = refreshingSubIds + sub.id
                        scope.launch {
                            SubscriptionFetcher.fetch(sub.url, sub.id, sub.name)
                                .onSuccess { repository.upsertSubscription(it.group, it.configs); Toast.makeText(context, "Updated ${it.configs.size} servers", Toast.LENGTH_SHORT).show() }
                                .onFailure { Toast.makeText(context, "Error: ${it.message}", Toast.LENGTH_SHORT).show() }
                            refreshingSubIds = refreshingSubIds - sub.id
                        }
                    },
                    onCopyConfig = { copyToClipboard(context, it.rawUri, "Config URI copied") },
                    onPreviewJson = { previewConfig = it },
                    onRequestDeleteConfig = { pendingDeleteConfig = it },
                    onRequestDeleteSub = { pendingDeleteSub = it },
                    onOpenImport = { showImport = true }
                )
                2 -> UsageTab(configs = configs, onRequestReset = { confirmResetStats = true })
                3 -> SettingsTab(
                    routingMode = routingMode, dnsServer = dnsServer, appRoutingMode = appRoutingMode,
                    selectedAppsCount = selectedApps.size, lanShare = lanShare, httpPort = httpPort, socksPort = socksPort,
                    enableFragment = enableFragment, enableMux = enableMux, allowInsecure = allowInsecure,
                    coreAvailable = remember { Libv2rayBridge(context).isCoreAvailable() },
                    dynamicIsland = dynamicIsland,
                    onDynamicIslandChange = { repository.setDynamicIslandEnabled(it); NyNetVpnService.refreshNotification(context) },
                    onRoutingChange = repository::setRoutingMode,
                    onDnsSave = { repository.setDnsServer(it); Toast.makeText(context, "DNS saved", Toast.LENGTH_SHORT).show() },
                    onAppModeChange = repository::setAppRoutingMode, onOpenAppPicker = { showAppPicker = true },
                    onLanShareChange = { repository.setLanShareEnabled(it); if (vpnStats.state == ConnectionState.CONNECTED) Toast.makeText(context, "Reconnect VPN to apply", Toast.LENGTH_SHORT).show() },
                    onPortsSave = { h, s -> repository.setProxyPorts(h, s); Toast.makeText(context, "Ports updated", Toast.LENGTH_SHORT).show() },
                    onFragmentChange = repository::setEnableFragment, onMuxChange = repository::setEnableMux, onInsecureChange = repository::setAllowInsecure
                )
            }
        }
    }

    if (showImport) {
        ImportDialog(onDismiss = { showImport = false }) { input, subName ->
            val t = input.trim()
            if (t.startsWith("http://") || t.startsWith("https://")) {
                scope.launch {
                    SubscriptionFetcher.fetch(t, customName = subName)
                        .onSuccess { repository.upsertSubscription(it.group, it.configs); Toast.makeText(context, "Imported ${it.configs.size} servers", Toast.LENGTH_SHORT).show(); showImport = false }
                        .onFailure { Toast.makeText(context, "Subscription error: ${it.message}", Toast.LENGTH_LONG).show() }
                }
            } else {
                val parsed = ConfigParser.parseBatch(t)
                if (parsed.isNotEmpty()) { repository.addConfigs(parsed); Toast.makeText(context, "Added ${parsed.size} config(s)", Toast.LENGTH_SHORT).show(); showImport = false }
                else Toast.makeText(context, "Invalid link", Toast.LENGTH_SHORT).show()
            }
        }
    }
    if (showAppPicker) AppRoutingDialog(selectedApps, repository::toggleAppPackage, repository::clearSelectedApps) { showAppPicker = false }
    pendingDeleteConfig?.let { cfg -> ConfirmDeleteDialog("Delete Config?", "Remove '${cfg.name}' permanently?", { pendingDeleteConfig = null }) { repository.deleteConfig(cfg.id); pendingDeleteConfig = null } }
    pendingDeleteSub?.let { sub -> ConfirmDeleteDialog("Delete Subscription?", "Delete '${sub.name}' and all its configs?", { pendingDeleteSub = null }) { repository.deleteSubscription(sub.id); pendingDeleteSub = null } }
    if (confirmResetStats) ConfirmDeleteDialog("Reset Traffic Stats?", "Clear recorded usage for all configs?", { confirmResetStats = false }) { repository.resetAllTrafficUsage(); confirmResetStats = false }
    previewConfig?.let { cfg ->
        val json = remember(cfg, routingMode, dnsServer, lanShare, httpPort, socksPort, enableFragment, enableMux, allowInsecure) {
            XrayConfigBuilder.build(cfg, routingMode, dnsServer, socksPort, httpPort, lanShare, allowInsecure, enableMux, enableFragment)
        }
        ConfigJsonPreviewDialog(cfg.name, json, { copyToClipboard(context, json, "JSON copied"); previewConfig = null }) { previewConfig = null }
    }
}
