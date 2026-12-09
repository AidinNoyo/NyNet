package org.ny.Nynet.ui

import android.appwidget.AppWidgetProvider
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import org.ny.Nynet.model.AppRoutingMode
import org.ny.Nynet.model.DEFAULT_PING_TEST_URL
import org.ny.Nynet.model.PingMode
import org.ny.Nynet.model.RoutingMode
import org.ny.Nynet.network.NetworkUtils
import org.ny.Nynet.service.HyperIslandHelper
import org.ny.Nynet.ui.theme.*
import org.ny.Nynet.widget.NyNetWidgetUpdater

@Composable
internal fun SettingsTab(
    routingMode: RoutingMode,
    dnsServer: String,
    appRoutingMode: AppRoutingMode,
    selectedAppsCount: Int,
    lanShare: Boolean,
    httpPort: Int,
    socksPort: Int,
    enableFragment: Boolean,
    enableMux: Boolean,
    allowInsecure: Boolean,
    coreAvailable: Boolean,
    dynamicIsland: Boolean,
    onDynamicIslandChange: (Boolean) -> Unit,
    widgetsEnabled: Boolean,
    onWidgetsEnabledChange: (Boolean) -> Unit,
    onRoutingChange: (RoutingMode) -> Unit,
    onDnsSave: (String) -> Unit,
    onAppModeChange: (AppRoutingMode) -> Unit,
    onOpenAppPicker: () -> Unit,
    onLanShareChange: (Boolean) -> Unit,
    onPortsSave: (Int, Int) -> Unit,
    onFragmentChange: (Boolean) -> Unit,
    onMuxChange: (Boolean) -> Unit,
    onInsecureChange: (Boolean) -> Unit,
    pingMode: PingMode,
    onPingModeChange: (PingMode) -> Unit,
    pingTimeoutSec: Int,
    onPingTimeoutChange: (Int) -> Unit,
    pingTestUrl: String,
    onPingTestUrlSave: (String) -> Unit
) {
    val context = LocalContext.current
    var dnsText by remember(dnsServer) { mutableStateOf(dnsServer) }
    var httpText by remember(httpPort) { mutableStateOf(httpPort.toString()) }
    var socksText by remember(socksPort) { mutableStateOf(socksPort.toString()) }
    var testUrlText by remember(pingTestUrl) { mutableStateOf(pingTestUrl) }
    var lanIps by remember { mutableStateOf(NetworkUtils.getLanEndpoints()) }
    val isXiaomi = remember { HyperIslandHelper.isXiaomiDevice() }
    val hyperReady = remember(dynamicIsland) { HyperIslandHelper.canPostLiveUpdates(context) }
    var widgetCounts by remember { mutableStateOf(NyNetWidgetUpdater.getWidgetCounts(context)) }
    var showWidgetSheet by remember { mutableStateOf(false) }
    val totalActiveWidgets = widgetCounts.values.sum()
    val lifecycleOwner = context as? LifecycleOwner
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                widgetCounts = NyNetWidgetUpdater.getWidgetCounts(context)
            }
        }
        lifecycleOwner?.lifecycle?.addObserver(observer)
        onDispose { lifecycleOwner?.lifecycle?.removeObserver(observer) }
    }

    LazyColumn(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Settings", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = TextPrimary) }

        item { SettingsSectionTitle("EXPERIENCE", Icons.Rounded.AutoAwesome) }
        item {
            val statusLabel = when {
                !dynamicIsland -> "Off"
                isXiaomi && hyperReady -> "Ready"
                isXiaomi -> "Enable Focus"
                else -> "Live Notif"
            }
            val statusColor = when {
                !dynamicIsland -> TextSecondary
                hyperReady -> EmeraldPrimary
                else -> AmberWarn
            }
            SettingsCard {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Xiaomi Dynamic Island", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Surface(shape = RoundedCornerShape(6.dp), color = statusColor.copy(0.15f)) {
                                Text(statusLabel, color = statusColor, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                        Text("Minimal speed & quick server controls in HyperOS Island", color = TextSecondary, fontSize = 12.sp)
                    }
                    Switch(checked = dynamicIsland, onCheckedChange = onDynamicIslandChange)
                }
                AnimatedVisibility(visible = isXiaomi && dynamicIsland) {
                    OutlinedButton(onClick = { HyperIslandHelper.openLiveNotificationSettings(context) }, modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
                        Icon(Icons.Rounded.Tune, null, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                        Text("HyperOS Focus Settings", fontSize = 12.sp)
                    }
                }
            }
        }
        item {
            val widgetStatusLabel = when {
                !widgetsEnabled -> "Off"
                totalActiveWidgets > 0 -> "$totalActiveWidgets Active"
                else -> "Ready"
            }
            val widgetStatusColor = when {
                !widgetsEnabled -> TextSecondary
                totalActiveWidgets > 0 -> EmeraldPrimary
                else -> CyanAccent
            }
            SettingsCard {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Home Screen Widgets", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Surface(shape = RoundedCornerShape(6.dp), color = widgetStatusColor.copy(0.15f)) {
                                Text(widgetStatusLabel, color = widgetStatusColor, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                        Text("Quick toggle, server switcher & live speeds on your home screen", color = TextSecondary, fontSize = 12.sp)
                    }
                    Switch(checked = widgetsEnabled, onCheckedChange = onWidgetsEnabledChange)
                }
                AnimatedVisibility(visible = widgetsEnabled) {
                    Row(modifier = Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            onClick = { widgetCounts = NyNetWidgetUpdater.getWidgetCounts(context); showWidgetSheet = true },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Widgets, null, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                            Text("Add Widget to Home", fontSize = 12.sp)
                        }
                        if (totalActiveWidgets > 0) {
                            OutlinedButton(onClick = {
                                NyNetWidgetUpdater.updateAll(context, forceFull = true)
                                widgetCounts = NyNetWidgetUpdater.getWidgetCounts(context)
                                Toast.makeText(context, "Widgets refreshed", Toast.LENGTH_SHORT).show()
                            }) {
                                Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }

        item { SettingsSectionTitle("NETWORK & ROUTING", Icons.Rounded.AltRoute) }
        item {
            SettingsCard {
                Text("Traffic Routing", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RoutingMode.entries.forEach { m -> FilterChip(selected = routingMode == m, onClick = { onRoutingChange(m) }, label = { Text(m.label, fontSize = 12.sp) }) }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = BorderSubtle.copy(0.7f))
                Text("Per-App Routing", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppRoutingMode.entries.forEach { m -> FilterChip(selected = appRoutingMode == m, onClick = { onAppModeChange(m) }, label = { Text(m.label, fontSize = 11.sp) }) }
                }
                AnimatedVisibility(visible = appRoutingMode != AppRoutingMode.ALL_APPS) {
                    OutlinedButton(onClick = onOpenAppPicker, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                        Text("Choose Apps ($selectedAppsCount selected)", fontSize = 12.sp)
                    }
                }
            }
        }

        item { SettingsSectionTitle("PROXY & LAN SHARE", Icons.Rounded.WifiTethering) }
        item {
            SettingsCard {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text("Share VPN on Wi-Fi / Hotspot", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text("Expose local HTTP & SOCKS proxy on LAN", color = TextSecondary, fontSize = 12.sp)
                    }
                    Switch(checked = lanShare, onCheckedChange = { onLanShareChange(it); lanIps = NetworkUtils.getLanEndpoints() })
                }
                AnimatedVisibility(visible = lanShare) {
                    Column(modifier = Modifier.padding(top = 10.dp)) {
                        if (lanIps.isEmpty()) Text("Connect to Wi-Fi or Hotspot, then tap Refresh.", color = AmberWarn, fontSize = 12.sp)
                        else lanIps.forEach { ep ->
                            Surface(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable { copyToClipboard(context, "${ep.ip}:$httpPort", "Copied ${ep.ip}:$httpPort") },
                                shape = RoundedCornerShape(10.dp), color = SurfaceElevated
                            ) {
                                Row(modifier = Modifier.padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column {
                                        Text("${ep.label} HTTP Proxy", color = CyanAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        Text("${ep.ip}:$httpPort  (SOCKS :$socksPort)", color = TextPrimary, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                                    }
                                    Icon(Icons.Rounded.ContentCopy, null, tint = TextSecondary, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                        TextButton(onClick = { lanIps = NetworkUtils.getLanEndpoints() }) { Text("Refresh IP", fontSize = 12.sp) }
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = BorderSubtle.copy(0.7f))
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

        item { SettingsSectionTitle("XRAY CORE", Icons.Rounded.Memory) }
        item {
            SettingsCard {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Engine Status", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Surface(shape = RoundedCornerShape(6.dp), color = (if (coreAvailable) EmeraldPrimary else AmberWarn).copy(0.15f)) {
                        Text(if (coreAvailable) "libv2ray Ready" else "Core Missing", color = if (coreAvailable) EmeraldPrimary else AmberWarn, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = BorderSubtle.copy(0.7f))
                SettingToggleRow("TLS Fragment", "Anti-DPI packet splitting", enableFragment, onFragmentChange)
                HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp), color = BorderSubtle.copy(0.5f))
                SettingToggleRow("Mux Multiplexing", "Concurrency 8 over single connection", enableMux, onMuxChange)
                HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp), color = BorderSubtle.copy(0.5f))
                SettingToggleRow("Allow Insecure TLS", "Skip certificate verification", allowInsecure, onInsecureChange)
            }
        }

        item { SettingsSectionTitle("ADVANCED", Icons.Rounded.Tune) }
        item {
            SettingsCard {
                Text("Ping mode", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Spacer(Modifier.height(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    PingMode.entries.chunked(2).forEach { pair ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { mode ->
                                FilterChip(
                                    selected = pingMode == mode,
                                    onClick = { onPingModeChange(mode) },
                                    label = { Text(mode.label, fontSize = 12.sp, maxLines = 1) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = BorderSubtle.copy(0.7f))
                NyNetTrackSlider(
                    label = "Ping timeout",
                    valueText = "${pingTimeoutSec}s",
                    value = pingTimeoutSec,
                    minValue = 5,
                    maxValue = 15,
                    snapPoints = listOf(5, 10, 15),
                    unitSuffix = "s",
                    enabled = true,
                    accentColor = CyanAccent,
                    onValueChange = onPingTimeoutChange
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = BorderSubtle.copy(0.7f))
                Text("URL test setting", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = testUrlText,
                        onValueChange = { testUrlText = it },
                        label = { Text("Test URL") },
                        placeholder = { Text(DEFAULT_PING_TEST_URL, fontSize = 12.sp) },
                        trailingIcon = {
                            if (testUrlText != DEFAULT_PING_TEST_URL) {
                                IconButton(onClick = {
                                    testUrlText = DEFAULT_PING_TEST_URL
                                    onPingTestUrlSave(DEFAULT_PING_TEST_URL)
                                }) {
                                    Icon(Icons.Rounded.RestartAlt, "Reset default URL", tint = TextSecondary)
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = { onPingTestUrlSave(testUrlText) }) { Text("Save") }
                }
            }
        }
    }
    if (showWidgetSheet) {
        HomeWidgetsSheet(
            widgetCounts = widgetCounts,
            onPinWidget = { cls ->
                val ok = NyNetWidgetUpdater.requestPinWidget(context, cls)
                if (!ok) {
                    Toast.makeText(context, "Long-press home screen → Widgets → NyNet", Toast.LENGTH_LONG).show()
                }
                showWidgetSheet = false
            },
            onDismiss = { showWidgetSheet = false }
        )
    }
}

@Composable
private fun SettingsSectionTitle(title: String, icon: ImageVector) {
    Row(modifier = Modifier.padding(top = 4.dp, start = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = EmeraldPrimary, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(6.dp))
        Text(title, color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
    }
}

@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().animateContentSize(), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = SurfaceCard), border = BorderStroke(1.dp, BorderSubtle)) {
        Column(modifier = Modifier.padding(16.dp), content = content)
    }
}

@Composable
private fun SettingToggleRow(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = TextSecondary, fontSize = 11.sp)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeWidgetsSheet(
    widgetCounts: Map<Class<out AppWidgetProvider>, Int>,
    onPinWidget: (Class<out AppWidgetProvider>) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SurfaceCard,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(shape = RoundedCornerShape(10.dp), color = EmeraldPrimary.copy(0.15f)) {
                    Icon(Icons.Rounded.Widgets, null, tint = EmeraldPrimary, modifier = Modifier.padding(8.dp).size(20.dp))
                }
                Column {
                    Text("Home Screen Widgets", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text("Tap Add to pin any widget to your home screen", color = TextSecondary, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(4.dp))
            NyNetWidgetUpdater.widgetOptions.forEach { opt ->
                val count = widgetCounts[opt.providerClass] ?: 0
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = SurfaceElevated,
                    border = BorderStroke(1.dp, if (count > 0) EmeraldPrimary.copy(0.45f) else BorderSubtle)
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(shape = RoundedCornerShape(8.dp), color = CyanAccent.copy(0.15f)) {
                            Text(
                                opt.sizeLabel,
                                color = CyanAccent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(opt.title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                if (count > 0) {
                                    Surface(shape = RoundedCornerShape(6.dp), color = EmeraldPrimary.copy(0.15f)) {
                                        Text(
                                            "$count on home",
                                            color = EmeraldPrimary,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                            Text(opt.description, color = TextSecondary, fontSize = 11.sp)
                        }
                        Button(
                            onClick = { onPinWidget(opt.providerClass) },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = Color(0xFF032118))
                        ) {
                            Text("Add", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
