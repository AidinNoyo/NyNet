package org.ny.Nynet.ui

import androidx.compose.runtime.LaunchedEffect
import org.ny.Nynet.widget.NyNetWidgetUpdater
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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

private fun ServerConfig.shareUri(): String = rawUri.ifBlank { ConfigParser.toUri(this) }

@Composable
fun NyNetApp(repository: NyNetRepository, onRequestStartVpn: () -> Unit, onStopVpn: () -> Unit) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val configs by repository.configs.collectAsState()
    val subscriptions by repository.subscriptions.collectAsState()
    val selectedId by repository.selectedConfigId.collectAsState()
    val widgetSyncContext = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(configs.map { "${it.id}:${it.name}:${it.pingMs}" }, selectedId) {
        NyNetWidgetUpdater.updateAll(widgetSyncContext)
    }

    val collapsedSubIds by repository.collapsedSubIds.collectAsState()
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
    val widgetsEnabled by repository.widgetsEnabled.collectAsState()
    val vpnStats by NyNetVpnService.stats.collectAsState()

    // Survives tab switches, rotation and process death.
    var tab by rememberSaveable { mutableStateOf(0) }
    var revealSelected by rememberSaveable { mutableStateOf(true) }
    val configsListState = rememberLazyListState()

    var showImport by remember { mutableStateOf(false) }
    var showAppPicker by remember { mutableStateOf(false) }
    var showReorder by remember { mutableStateOf(false) }
    var editingSub by remember { mutableStateOf<SubscriptionGroup?>(null) }
    var editingConfig by remember { mutableStateOf<ServerConfig?>(null) }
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

    // ACTION_START on a running service restarts the tunnel in place (no stop/start race).
    fun reconnectIfActive() { if (vpnStats.state != ConnectionState.DISCONNECTED) onRequestStartVpn() }

    suspend fun importInput(input: String, subName: String): Result<String> {
        val t = input.trim()
        return if (t.startsWith("http://", true) || t.startsWith("https://", true)) {
            val existing = subscriptions.firstOrNull { it.url.equals(t, true) }
            SubscriptionFetcher.fetch(t, existingGroupId = existing?.id, customName = subName.takeIf { it.isNotBlank() } ?: existing?.name)
                .mapCatching {
                    repository.upsertSubscription(it.group, it.configs)
                    Toast.makeText(context, "Imported ${it.configs.size} servers", Toast.LENGTH_SHORT).show()
                    "ok"
                }
        } else {
            val parsed = ConfigParser.parseBatch(t)
            if (parsed.isEmpty()) Result.failure(IllegalArgumentException("No valid config found"))
            else {
                val added = repository.addConfigs(parsed)
                if (added == 0) Result.failure(IllegalArgumentException("These configs are already added"))
                else { Toast.makeText(context, "Added $added config(s)", Toast.LENGTH_SHORT).show(); Result.success("ok") }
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
                        icon = { Icon(icon, null) }, label = { Text(label) }
                    )
                }
            }
        },
        floatingActionButton = {
            AnimatedVisibility(visible = tab == 1, enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut()) {
                FloatingActionButton(onClick = { showImport = true }, containerColor = EmeraldPrimary, contentColor = Color(0xFF032118)) {
                    Icon(Icons.Rounded.Add, "Add configs")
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
                    collapsedSubIds = collapsedSubIds, pingingIds = pingingIds, refreshingSubIds = refreshingSubIds,
                    listState = configsListState, revealSelected = revealSelected, onRevealConsumed = { revealSelected = false },
                    onSelect = { c ->
                        if (c.id != activeConfig?.id) { repository.selectConfig(c.id); reconnectIfActive() }
                    },
                    onPingSingle = { runPingTargets(listOf(it)) },
                    onPingGroup = { runPingTargets(it) },
                    onPingAll = { runPingTargets(configs) },
                    onSortByPing = { repository.sortByPing() },
                    onSelectFastest = {
                        val best = repository.selectFastestConfig()
                        if (best != null) reconnectIfActive()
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
                    onToggleSub = repository::toggleSubExpanded,
                    onSetAllExpanded = repository::setAllSubsExpanded,
                    onEditSub = { editingSub = it },
                    onShareSubLink = { shareText(context, it.url, it.name) },
                    onShareSubAll = { sub ->
                        val text = configs.filter { it.subscriptionId == sub.id }.joinToString("\n") { it.shareUri() }
                        shareText(context, text, sub.name)
                    },
                    onArrangeGroups = { showReorder = true },
                    onEditConfig = { editingConfig = it },
                    onShareConfig = { shareText(context, it.shareUri(), it.name) },
                    onCopyConfig = { copyToClipboard(context, it.shareUri(), "Config URI copied") },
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
                    widgetsEnabled = widgetsEnabled,
                    onWidgetsEnabledChange = { repository.setWidgetsEnabled(it); NyNetWidgetUpdater.updateAll(context, forceFull = true) },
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

    if (showImport) ImportSheet(onDismiss = { showImport = false }, onSubmit = { input, name -> importInput(input, name) })
    if (showAppPicker) AppRoutingDialog(selectedApps, repository::toggleAppPackage, repository::clearSelectedApps) { showAppPicker = false }
    if (showReorder) {
        ReorderGroupsSheet(
            groups = subscriptions,
            counts = configs.mapNotNull { it.subscriptionId }.groupingBy { it }.eachCount(),
            onDismiss = { showReorder = false },
            onCommit = { repository.reorderSubscriptions(it) }
        )
    }
    editingSub?.let { sub ->
        EditGroupDialog(sub, onDismiss = { editingSub = null }) { name, url ->
            repository.renameSubscription(sub.id, name, url); editingSub = null
            Toast.makeText(context, "Group updated", Toast.LENGTH_SHORT).show()
        }
    }
    editingConfig?.let { cfg ->
        EditConfigSheet(cfg, onDismiss = { editingConfig = null }) { updated ->
            repository.updateConfig(updated)
            if (updated.id == activeConfig?.id) reconnectIfActive()
            Toast.makeText(context, "Config updated", Toast.LENGTH_SHORT).show()
        }
    }
    pendingDeleteConfig?.let { cfg -> ConfirmDeleteDialog("Delete Config?", "Remove '${cfg.name}' permanently?", { pendingDeleteConfig = null }) { repository.deleteConfig(cfg.id); pendingDeleteConfig = null } }
    pendingDeleteSub?.let { sub -> ConfirmDeleteDialog("Delete Group?", "Delete '${sub.name}' and all its configs?", { pendingDeleteSub = null }) { repository.deleteSubscription(sub.id); pendingDeleteSub = null } }
    if (confirmResetStats) ConfirmDeleteDialog("Reset Traffic Stats?", "Clear recorded usage for all configs?", { confirmResetStats = false }) { repository.resetAllTrafficUsage(); confirmResetStats = false }
    previewConfig?.let { cfg ->
        val json = remember(cfg, routingMode, dnsServer, lanShare, httpPort, socksPort, enableFragment, enableMux, allowInsecure) {
            XrayConfigBuilder.build(cfg, routingMode, dnsServer, socksPort, httpPort, lanShare, allowInsecure, enableMux, enableFragment)
        }
        ConfigJsonPreviewDialog(cfg.name, json, { copyToClipboard(context, json, "JSON copied"); previewConfig = null }) { previewConfig = null }
    }
}
