package org.ny.Nynet.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.ny.Nynet.data.NyNetRepository
import org.ny.Nynet.model.*
import org.ny.Nynet.network.NetworkUtils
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
        val ids = targets.map { it.id }.toSet()
        pingingIds = pingingIds + ids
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
                    activeConfig = activeConfig,
                    stats = vpnStats,
                    isPingingActive = activeConfig != null && pingingIds.contains(activeConfig.id),
                    lanShare = lanShare,
                    httpPort = httpPort,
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
                    configs = configs,
                    subscriptions = subscriptions,
                    selectedId = activeConfig?.id,
                    pingingIds = pingingIds,
                    refreshingSubIds = refreshingSubIds,
                    onSelect = { c ->
                        repository.selectConfig(c.id)
                        if (vpnStats.state == ConnectionState.CONNECTED) { onStopVpn(); onRequestStartVpn() }
                    },
                    onPingSingle = { c -> runPingTargets(listOf(c)) },
                    onPingGroup = { list -> runPingTargets(list) },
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
                    onCopyConfig = { c -> copyToClipboard(context, c.rawUri, "Config URI copied") },
                    onPreviewJson = { previewConfig = it },
                    onRequestDeleteConfig = { pendingDeleteConfig = it },
                    onRequestDeleteSub = { pendingDeleteSub = it },
                    onOpenImport = { showImport = true }
                )
                2 -> UsageTab(configs = configs, onRequestReset = { confirmResetStats = true })
                3 -> SettingsTab(
                    routingMode = routingMode, dnsServer = dnsServer, appRoutingMode = appRoutingMode, selectedAppsCount = selectedApps.size,
                    lanShare = lanShare, httpPort = httpPort, socksPort = socksPort, enableFragment = enableFragment, enableMux = enableMux,
                    allowInsecure = allowInsecure, coreAvailable = remember { Libv2rayBridge(context).isCoreAvailable() },
                    onRoutingChange = repository::setRoutingMode, onDnsSave = { repository.setDnsServer(it); Toast.makeText(context, "DNS saved", Toast.LENGTH_SHORT).show() },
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
    pendingDeleteConfig?.let { cfg -> ConfirmDeleteDialog("Delete Config?", "Remove \"${cfg.name}\" permanently?", { pendingDeleteConfig = null }) { repository.deleteConfig(cfg.id); pendingDeleteConfig = null } }
    pendingDeleteSub?.let { sub -> ConfirmDeleteDialog("Delete Subscription?", "Delete \"${sub.name}\" and all its configs?", { pendingDeleteSub = null }) { repository.deleteSubscription(sub.id); pendingDeleteSub = null } }
    if (confirmResetStats) ConfirmDeleteDialog("Reset Traffic Stats?", "Clear recorded usage for all configs?", { confirmResetStats = false }) { repository.resetAllTrafficUsage(); confirmResetStats = false }

    previewConfig?.let { cfg ->
        val json = remember(cfg, routingMode, dnsServer, lanShare, httpPort, socksPort, enableFragment, enableMux, allowInsecure) {
            XrayConfigBuilder.build(cfg, routingMode, dnsServer, socksPort, httpPort, lanShare, allowInsecure, enableMux, enableFragment)
        }
        AlertDialog(
            onDismissRequest = { previewConfig = null }, containerColor = SurfaceCard,
            title = { Text("Xray JSON • ${cfg.name}", color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = { Box(modifier = Modifier.height(340.dp).verticalScroll(rememberScrollState())) { Text(json, color = CyanAccent, fontSize = 11.sp, fontFamily = FontFamily.Monospace) } },
            confirmButton = { Button(onClick = { copyToClipboard(context, json, "JSON copied"); previewConfig = null }) { Text("Copy") } },
            dismissButton = { TextButton(onClick = { previewConfig = null }) { Text("Close") } }
        )
    }
}

@Composable
private fun HomeTab(
    activeConfig: ServerConfig?, stats: VpnRuntimeStats, isPingingActive: Boolean, lanShare: Boolean, httpPort: Int,
    onToggle: () -> Unit, onQuickPing: () -> Unit, onOpenConfigs: () -> Unit
) {
    val isConnected = stats.state == ConnectionState.CONNECTED
    val isConnecting = stats.state == ConnectionState.CONNECTING
    val ringColor by animateColorAsState(
        when (stats.state) { ConnectionState.CONNECTED -> EmeraldPrimary; ConnectionState.CONNECTING -> CyanAccent; ConnectionState.DISCONNECTED -> BorderSubtle },
        animationSpec = tween(400), label = "ring"
    )
    val inf = rememberInfiniteTransition(label = "btn")
    val pulse by inf.animateFloat(1f, if (isConnected) 1.09f else 1.03f, infiniteRepeatable(tween(1500), RepeatMode.Reverse), label = "pulse")
    val sweepAngle by inf.animateFloat(0f, 360f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "sweep")
    val btnScale by animateFloatAsState(if (isConnected) 1.03f else 1f, spring(dampingRatio = 0.6f), label = "bscale")
    val lanIps = remember(isConnected, lanShare) { if (lanShare) NetworkUtils.getLanEndpoints() else emptyList() }

    Column(
        modifier = Modifier.fillMaxSize().padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("NyNet", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                AnimatedContent(targetState = stats.statusMessage, transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) }, label = "status") { msg ->
                    Text(msg, fontSize = 12.sp, color = if (isConnected) EmeraldPrimary else TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Surface(shape = RoundedCornerShape(12.dp), color = SurfaceCard, border = BorderStroke(1.dp, BorderSubtle)) {
                Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Bolt, null, tint = EmeraldPrimary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (isConnected) formatDuration(stats.connectedDurationSec) else "Xray Core", fontSize = 12.sp, color = TextPrimary, fontWeight = FontWeight.Medium)
                }
            }
        }

        Box(contentAlignment = Alignment.Center) {
            Box(modifier = Modifier.size(216.dp).scale(pulse).clip(CircleShape).background(ringColor.copy(if (isConnected) 0.14f else 0.06f)).border(1.5.dp, ringColor.copy(0.45f), CircleShape))
            if (isConnecting) {
                Canvas(modifier = Modifier.size(182.dp)) {
                    drawArc(color = CyanAccent, startAngle = sweepAngle, sweepAngle = 100f, useCenter = false, style = Stroke(width = 6f, cap = StrokeCap.Round))
                }
            }
            Box(
                modifier = Modifier.size(166.dp).scale(btnScale).clip(CircleShape)
                    .background(Brush.verticalGradient(if (isConnected) listOf(EmeraldPrimary, Color(0xFF00B884)) else listOf(SurfaceElevated, SurfaceCard)))
                    .border(2.dp, ringColor, CircleShape).clickable { onToggle() },
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.PowerSettingsNew, "Connect", tint = if (isConnected) Color(0xFF032118) else TextPrimary, modifier = Modifier.size(54.dp))
                    Spacer(Modifier.height(6.dp))
                    Text(
                        when (stats.state) { ConnectionState.CONNECTED -> "CONNECTED"; ConnectionState.CONNECTING -> "CONNECTING"; ConnectionState.DISCONNECTED -> "TAP TO CONNECT" },
                        fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (isConnected) Color(0xFF032118) else TextSecondary
                    )
                }
            }
        }

        Column(modifier = Modifier.fillMaxWidth().animateContentSize()) {
            if (lanShare && lanIps.isNotEmpty()) {
                Surface(modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp), shape = RoundedCornerShape(12.dp), color = CyanAccent.copy(0.12f), border = BorderStroke(1.dp, CyanAccent.copy(0.4f))) {
                    Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.WifiTethering, null, tint = CyanAccent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("LAN HTTP Proxy: ${lanIps.first().ip}:$httpPort", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(Modifier.weight(1f), "Download", "${formatBytes(stats.downloadSpeedBps)}/s", formatBytes(stats.sessionDownloadBytes), Icons.Rounded.ArrowDownward, EmeraldPrimary)
                StatTile(Modifier.weight(1f), "Upload", "${formatBytes(stats.uploadSpeedBps)}/s", formatBytes(stats.sessionUploadBytes), Icons.Rounded.ArrowUpward, CyanAccent)
            }
            Spacer(Modifier.height(12.dp))
            Card(modifier = Modifier.fillMaxWidth().clickable { onOpenConfigs() }, shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = SurfaceCard), border = BorderStroke(1.dp, BorderSubtle)) {
                Row(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(activeConfig?.name ?: "No Server Selected", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            activeConfig?.let { "${it.protocol.label} • ${it.address}:${it.port} • Used ${formatBytes(it.totalUsedBytes)}" } ?: "Tap to import config or subscription",
                            color = TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (activeConfig != null) PingBadge(activeConfig.pingMs, isPingingActive, onQuickPing)
                }
            }
        }
    }
}

@Composable
private fun UsageTab(configs: List<ServerConfig>, onRequestReset: () -> Unit) {
    val totalAll = configs.sumOf { it.totalUsedBytes }
    val totalUp = configs.sumOf { it.uploadBytes }
    val totalDown = configs.sumOf { it.downloadBytes }
    val sorted = remember(configs) { configs.sortedByDescending { it.totalUsedBytes } }

    LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Usage", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                OutlinedButton(onClick = onRequestReset, enabled = totalAll > 0L) { Text("Reset Stats", color = RoseError, fontSize = 12.sp) }
            }
        }
        item {
            Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = SurfaceCard), border = BorderStroke(1.dp, BorderSubtle)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Total Traffic", color = TextSecondary, fontSize = 12.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(formatBytes(totalAll), color = EmeraldPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text("↑ Upload: ${formatBytes(totalUp)}   •   ↓ Download: ${formatBytes(totalDown)}", color = TextSecondary, fontSize = 12.sp)
                }
            }
        }
        item { Text("Per-Config Breakdown", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp) }
        items(sorted, key = { "u_${it.id}" }) { cfg ->
            val animRatio by animateFloatAsState(
                if (totalAll > 0L) (cfg.totalUsedBytes.toFloat() / totalAll.toFloat()).coerceIn(0f, 1f) else 0f,
                tween(500), label = "u_ratio"
            )
            Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = SurfaceCard), border = BorderStroke(1.dp, BorderSubtle)) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(cfg.name, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(formatBytes(cfg.totalUsedBytes), color = CyanAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(progress = { animRatio }, modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)), color = EmeraldPrimary, trackColor = BgObsidian)
                    Spacer(Modifier.height(4.dp))
                    Text("↑ ${formatBytes(cfg.uploadBytes)}   ↓ ${formatBytes(cfg.downloadBytes)}", color = TextSecondary, fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun SettingsTab(
    routingMode: RoutingMode, dnsServer: String, appRoutingMode: AppRoutingMode, selectedAppsCount: Int,
    lanShare: Boolean, httpPort: Int, socksPort: Int, enableFragment: Boolean, enableMux: Boolean, allowInsecure: Boolean,
    coreAvailable: Boolean, onRoutingChange: (RoutingMode) -> Unit, onDnsSave: (String) -> Unit,
    onAppModeChange: (AppRoutingMode) -> Unit, onOpenAppPicker: () -> Unit, onLanShareChange: (Boolean) -> Unit,
    onPortsSave: (Int, Int) -> Unit, onFragmentChange: (Boolean) -> Unit, onMuxChange: (Boolean) -> Unit, onInsecureChange: (Boolean) -> Unit
) {
    val context = LocalContext.current
    var dnsText by remember(dnsServer) { mutableStateOf(dnsServer) }
    var httpText by remember(httpPort) { mutableStateOf(httpPort.toString()) }
    var socksText by remember(socksPort) { mutableStateOf(socksPort.toString()) }
    var lanIps by remember { mutableStateOf(NetworkUtils.getLanEndpoints()) }

    LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Settings", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = TextPrimary) }
        item {
            Card(modifier = Modifier.animateContentSize(), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = SurfaceCard), border = BorderStroke(1.dp, BorderSubtle)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Share VPN on Wi-Fi / Hotspot", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            Text("Expose HTTP & SOCKS proxy on LAN (0.0.0.0)", color = TextSecondary, fontSize = 12.sp)
                        }
                        Switch(checked = lanShare, onCheckedChange = { onLanShareChange(it); lanIps = NetworkUtils.getLanEndpoints() })
                    }
                    AnimatedVisibility(visible = lanShare) {
                        Column(modifier = Modifier.padding(top = 10.dp)) {
                            if (lanIps.isEmpty()) Text("Connect to Wi-Fi or enable Hotspot, then tap Refresh.", color = AmberWarn, fontSize = 12.sp)
                            else lanIps.forEach { ep ->
                                Surface(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable { copyToClipboard(context, "${ep.ip}:$httpPort", "Copied ${ep.ip}:$httpPort") },
                                    shape = RoundedCornerShape(10.dp), color = SurfaceElevated
                                ) {
                                    Row(modifier = Modifier.padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Column {
                                            Text("${ep.label} HTTP Proxy", color = CyanAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                            Text("${ep.ip}:$httpPort  (SOCKS: :$socksPort)", color = TextPrimary, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                                        }
                                        Icon(Icons.Rounded.ContentCopy, null, tint = TextSecondary, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                            TextButton(onClick = { lanIps = NetworkUtils.getLanEndpoints() }) { Text("Refresh IP") }
                        }
                    }
                }
            }
        }
        item {
            Card(modifier = Modifier.animateContentSize(), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = SurfaceCard), border = BorderStroke(1.dp, BorderSubtle)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("App Routing (Split Tunnel)", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppRoutingMode.entries.forEach { m -> FilterChip(selected = appRoutingMode == m, onClick = { onAppModeChange(m) }, label = { Text(m.label, fontSize = 11.sp) }) }
                    }
                    AnimatedVisibility(visible = appRoutingMode != AppRoutingMode.ALL_APPS) {
                        OutlinedButton(onClick = onOpenAppPicker, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("Choose Apps ($selectedAppsCount selected)") }
                    }
                }
            }
        }
        item {
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = SurfaceCard), border = BorderStroke(1.dp, BorderSubtle)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Routing & DNS", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RoutingMode.entries.forEach { m -> FilterChip(selected = routingMode == m, onClick = { onRoutingChange(m) }, label = { Text(m.label, fontSize = 12.sp) }) }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(value = dnsText, onValueChange = { dnsText = it }, label = { Text("DNS IP") }, singleLine = true, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = { onDnsSave(dnsText) }) { Text("Save") }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = httpText, onValueChange = { httpText = it }, label = { Text("HTTP Port") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = socksText, onValueChange = { socksText = it }, label = { Text("SOCKS Port") }, singleLine = true, modifier = Modifier.weight(1f))
                        Button(onClick = { onPortsSave(httpText.toIntOrNull() ?: 10809, socksText.toIntOrNull() ?: 10808) }) { Text("Set") }
                    }
                }
            }
        }
        item {
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = SurfaceCard), border = BorderStroke(1.dp, BorderSubtle)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Xray Core Options", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(if (coreAvailable) "libv2ray.aar detected" else "Place libv2ray.aar inside app/libs/", color = if (coreAvailable) EmeraldPrimary else AmberWarn, fontSize = 12.sp)
                    Spacer(Modifier.height(8.dp))
                    SettingSwitch("TLS Fragment (Anti-DPI)", enableFragment, onFragmentChange)
                    SettingSwitch("Enable Mux (Concurrency 8)", enableMux, onMuxChange)
                    SettingSwitch("Allow Insecure TLS", allowInsecure, onInsecureChange)
                }
            }
        }
    }
}

@Composable
private fun SettingSwitch(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = TextPrimary, fontSize = 13.sp); Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun StatTile(modifier: Modifier, title: String, speed: String, total: String, icon: androidx.compose.ui.graphics.vector.ImageVector, accent: Color) {
    Card(modifier = modifier, shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = SurfaceCard), border = BorderStroke(1.dp, BorderSubtle)) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = accent, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                Text(title, color = TextSecondary, fontSize = 12.sp)
            }
            Spacer(Modifier.height(6.dp))
            Text(speed, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text("Session: $total", color = TextSecondary, fontSize = 11.sp)
        }
    }
}

@Composable
internal fun PingBadge(pingMs: Int?, isPinging: Boolean = false, onClick: () -> Unit) {
    val (label, color) = when {
        isPinging -> "" to CyanAccent
        pingMs == null -> "Test" to TextSecondary
        pingMs < 0 -> "Timeout" to RoseError
        pingMs < 150 -> "${pingMs}ms" to EmeraldPrimary
        pingMs < 350 -> "${pingMs}ms" to AmberWarn
        else -> "${pingMs}ms" to RoseError
    }
    Surface(
        modifier = Modifier.clickable(enabled = !isPinging) { onClick() }.animateContentSize(),
        shape = RoundedCornerShape(10.dp),
        color = color.copy(0.14f),
        border = BorderStroke(1.dp, color.copy(0.4f))
    ) {
        Box(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
            if (isPinging) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = CyanAccent)
            } else {
                Text(label, color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun ConfirmDeleteDialog(title: String, message: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = SurfaceCard,
        title = { Text(title, color = TextPrimary) }, text = { Text(message, color = TextSecondary) },
        confirmButton = { Button(onClick = onConfirm, colors = ButtonDefaults.buttonColors(containerColor = RoseError)) { Text("Confirm") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextSecondary) } }
    )
}

@Composable
private fun ImportDialog(onDismiss: () -> Unit, onImport: (String, String) -> Unit) {
    val context = LocalContext.current
    var input by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = SurfaceCard,
        title = { Text("Import Config or Subscription", color = TextPrimary) },
        text = {
            Column {
                OutlinedTextField(value = input, onValueChange = { input = it }, label = { Text("https://... or vless:// / vmess:// / trojan:// / ss://") }, minLines = 3, maxLines = 5, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Subscription Name (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        val clip = cm.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
                        if (clip.isNotBlank()) input = clip
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.ContentPaste, null, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Paste from Clipboard")
                }
            }
        },
        confirmButton = { Button(onClick = { onImport(input, name) }, enabled = input.isNotBlank(), colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = Color(0xFF032118))) { Text("Import") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextSecondary) } }
    )
}

private fun copyToClipboard(context: Context, text: String, toast: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("NyNet", text))
    Toast.makeText(context, toast, Toast.LENGTH_SHORT).show()
}
