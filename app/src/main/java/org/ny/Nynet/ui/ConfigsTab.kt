package org.ny.Nynet.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.ny.Nynet.model.ServerConfig
import org.ny.Nynet.model.SubscriptionGroup
import org.ny.Nynet.model.formatBytes
import org.ny.Nynet.ui.theme.*

@Composable
fun ConfigsTab(
    configs: List<ServerConfig>,
    subscriptions: List<SubscriptionGroup>,
    selectedId: String?,
    pingingIds: Set<String>,
    refreshingSubIds: Set<String>,
    onSelect: (ServerConfig) -> Unit,
    onPingSingle: (ServerConfig) -> Unit,
    onPingGroup: (List<ServerConfig>) -> Unit,
    onPingAll: () -> Unit,
    onSortByPing: () -> Unit,
    onSelectFastest: () -> Unit,
    onRefreshSub: (SubscriptionGroup) -> Unit,
    onCopyConfig: (ServerConfig) -> Unit,
    onPreviewJson: (ServerConfig) -> Unit,
    onRequestDeleteConfig: (ServerConfig) -> Unit,
    onRequestDeleteSub: (SubscriptionGroup) -> Unit,
    onOpenImport: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var query by remember { mutableStateOf("") }
    val expandedMap = remember { mutableStateMapOf<String, Boolean>() }

    val filtered = remember(configs, query) {
        if (query.isBlank()) configs
        else configs.filter {
            it.name.contains(query, true) || it.address.contains(query, true) || it.protocol.label.contains(query, true)
        }
    }
    val subIds = remember(subscriptions) { subscriptions.map { it.id }.toSet() }
    val standalone = remember(filtered, subIds) { filtered.filter { it.subscriptionId == null || !subIds.contains(it.subscriptionId) } }
    val isAnyPinging = pingingIds.isNotEmpty()

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Configs (${configs.size})", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onSelectFastest() }, enabled = configs.isNotEmpty()) {
                    Icon(Icons.Rounded.FlashOn, "Fastest", tint = EmeraldPrimary)
                }
                IconButton(onClick = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onPingAll() }, enabled = configs.isNotEmpty()) {
                    if (isAnyPinging) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = CyanAccent)
                    } else {
                        Icon(Icons.Rounded.Speed, "Ping All", tint = TextPrimary)
                    }
                }
                IconButton(onClick = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onSortByPing() }, enabled = configs.isNotEmpty()) {
                    Icon(Icons.Rounded.SwapVert, "Sort", tint = TextPrimary)
                }
            }
        }

        if (configs.isNotEmpty()) {
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                placeholder = { Text("Search server, host, protocol...") },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "Clear") }
                    }
                },
                singleLine = true, shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
            )
        }

        if (configs.isEmpty() && subscriptions.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.Public, null, tint = TextSecondary, modifier = Modifier.size(48.dp))
                    Spacer(Modifier.height(10.dp))
                    Text("No configs imported", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = onOpenImport, colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = Color(0xFF032118))) { Text("Import Now") }
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 86.dp)) {
                items(subscriptions, key = { "sub_box_${it.id}" }) { sub ->
                    val subConfigs = filtered.filter { it.subscriptionId == sub.id }
                    val isExpanded = expandedMap[sub.id] ?: true
                    SubscriptionBoxCard(
                        sub = sub,
                        configs = subConfigs,
                        selectedId = selectedId,
                        pingingIds = pingingIds,
                        isRefreshing = refreshingSubIds.contains(sub.id),
                        expanded = isExpanded,
                        onToggleExpand = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            expandedMap[sub.id] = !isExpanded
                        },
                        onPingGroup = { onPingGroup(subConfigs) },
                        onRefresh = { onRefreshSub(sub) },
                        onDeleteSub = { onRequestDeleteSub(sub) },
                        onSelectConfig = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onSelect(it) },
                        onPingConfig = onPingSingle,
                        onCopyConfig = onCopyConfig,
                        onPreviewConfig = onPreviewJson,
                        onDeleteConfig = onRequestDeleteConfig
                    )
                }

                if (standalone.isNotEmpty()) {
                    item(key = "standalone_hdr") {
                        Text("Single Configs (${standalone.size})", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp, start = 4.dp))
                    }
                    items(standalone, key = { it.id }) { cfg ->
                        ConfigItemCard(
                            cfg = cfg,
                            isSelected = cfg.id == selectedId,
                            isPinging = pingingIds.contains(cfg.id),
                            onSelect = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onSelect(cfg) },
                            onPing = { onPingSingle(cfg) },
                            onCopy = { onCopyConfig(cfg) },
                            onPreview = { onPreviewJson(cfg) },
                            onDelete = { onRequestDeleteConfig(cfg) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SubscriptionBoxCard(
    sub: SubscriptionGroup,
    configs: List<ServerConfig>,
    selectedId: String?,
    pingingIds: Set<String>,
    isRefreshing: Boolean,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onPingGroup: () -> Unit,
    onRefresh: () -> Unit,
    onDeleteSub: () -> Unit,
    onSelectConfig: (ServerConfig) -> Unit,
    onPingConfig: (ServerConfig) -> Unit,
    onCopyConfig: (ServerConfig) -> Unit,
    onPreviewConfig: (ServerConfig) -> Unit,
    onDeleteConfig: (ServerConfig) -> Unit
) {
    val used = sub.uploadBytes + sub.downloadBytes
    val ratio by animateFloatAsState(
        targetValue = if (sub.totalBytes > 0L) (used.toFloat() / sub.totalBytes.toFloat()).coerceIn(0f, 1f) else 0f,
        animationSpec = tween(500),
        label = "sub_progress"
    )
    val daysLeft = if (sub.expireTimestampSec > 0L) ((sub.expireTimestampSec * 1000L - System.currentTimeMillis()) / 86_400_000L).coerceAtLeast(0L) else null
    val chevronRot by animateFloatAsState(targetValue = if (expanded) 180f else 0f, animationSpec = spring(stiffness = Spring.StiffnessMediumLow), label = "chev")
    val isGroupPinging = configs.any { pingingIds.contains(it.id) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceElevated),
        border = BorderStroke(1.dp, CyanAccent.copy(0.42f))
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.fillMaxWidth().clickable { onToggleExpand() }.padding(14.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.ExpandMore, null, tint = CyanAccent, modifier = Modifier.rotate(chevronRot))
                    Spacer(Modifier.width(6.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${sub.name} (${configs.size})", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (daysLeft != null) Text("${daysLeft}d remaining", color = TextSecondary, fontSize = 11.sp)
                    }
                    IconButton(onClick = onPingGroup, enabled = configs.isNotEmpty(), modifier = Modifier.size(32.dp)) {
                        if (isGroupPinging) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = EmeraldPrimary)
                        } else {
                            Icon(Icons.Rounded.Speed, "Ping Group", tint = EmeraldPrimary, modifier = Modifier.size(18.dp))
                        }
                    }
                    IconButton(onClick = onRefresh, enabled = !isRefreshing, modifier = Modifier.size(32.dp)) {
                        if (isRefreshing) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = CyanAccent)
                        } else {
                            Icon(Icons.Rounded.Refresh, "Refresh", tint = CyanAccent, modifier = Modifier.size(18.dp))
                        }
                    }
                    IconButton(onClick = onDeleteSub, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.DeleteOutline, "Delete", tint = RoseError, modifier = Modifier.size(18.dp))
                    }
                }
                if (sub.totalBytes > 0L) {
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(progress = { ratio }, modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)), color = CyanAccent, trackColor = BgObsidian)
                    Spacer(Modifier.height(4.dp))
                    Text("${formatBytes(used)} / ${formatBytes(sub.totalBytes)}", color = TextSecondary, fontSize = 11.sp)
                }
            }
            AnimatedVisibility(
                visible = expanded && configs.isNotEmpty(),
                enter = fadeIn(tween(200)) + expandVertically(spring(dampingRatio = 0.85f)),
                exit = fadeOut(tween(150)) + shrinkVertically()
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    configs.forEach { cfg ->
                        ConfigItemCard(
                            cfg = cfg,
                            isSelected = cfg.id == selectedId,
                            isPinging = pingingIds.contains(cfg.id),
                            onSelect = { onSelectConfig(cfg) },
                            onPing = { onPingConfig(cfg) },
                            onCopy = { onCopyConfig(cfg) },
                            onPreview = { onPreviewConfig(cfg) },
                            onDelete = { onDeleteConfig(cfg) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ConfigItemCard(
    cfg: ServerConfig, isSelected: Boolean, isPinging: Boolean, onSelect: () -> Unit, onPing: () -> Unit,
    onCopy: () -> Unit, onPreview: () -> Unit, onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val borderColor by animateColorAsState(if (isSelected) EmeraldPrimary else BorderSubtle, tween(250), label = "cfg_border")
    val bgColor by animateColorAsState(if (isSelected) Color(0xFF1E293B) else SurfaceCard, tween(250), label = "cfg_bg")

    Card(
        modifier = Modifier.fillMaxWidth().clickable { onSelect() },
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = bgColor),
        border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, borderColor)
    ) {
        Row(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(shape = RoundedCornerShape(6.dp), color = EmeraldPrimary.copy(0.15f)) {
                        Text(cfg.protocol.label, color = EmeraldPrimary, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(cfg.name, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(5.dp))
                Text("${cfg.address}:${cfg.port} • ${cfg.network.uppercase()} • ${formatBytes(cfg.totalUsedBytes)}", color = TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(6.dp))
            PingBadge(pingMs = cfg.pingMs, isPinging = isPinging, onClick = onPing)
            Box {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(30.dp)) { Icon(Icons.Rounded.MoreVert, null, tint = TextSecondary, modifier = Modifier.size(18.dp)) }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text("Copy URI") }, onClick = { menuOpen = false; onCopy() })
                    DropdownMenuItem(text = { Text("View Xray JSON") }, onClick = { menuOpen = false; onPreview() })
                    DropdownMenuItem(text = { Text("Delete", color = RoseError) }, onClick = { menuOpen = false; onDelete() })
                }
            }
        }
    }
}
