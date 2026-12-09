package org.ny.Nynet.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.ny.Nynet.model.GroupConnectMode
import org.ny.Nynet.model.ServerConfig
import org.ny.Nynet.model.GroupSortBy
import org.ny.Nynet.model.SubscriptionGroup
import org.ny.Nynet.model.sortConfigsForGroup
import org.ny.Nynet.model.formatBytes
import org.ny.Nynet.ui.theme.*

private sealed interface ListRow {
    val key: String
    data class Group(val sub: SubscriptionGroup, val visible: List<ServerConfig>, val total: Int, val expanded: Boolean) : ListRow {
        override val key: String get() = "g_${sub.id}"
    }
    data class Child(val cfg: ServerConfig, val isLast: Boolean) : ListRow {
        override val key: String get() = "c_${cfg.id}"
    }
    data class SingleHeader(val count: Int) : ListRow {
        override val key: String get() = "single_hdr"
    }
    data class Single(val cfg: ServerConfig) : ListRow {
        override val key: String get() = "s_${cfg.id}"
    }
}

private class ConfigActions(
    val onSelect: (ServerConfig) -> Unit, val onPing: (ServerConfig) -> Unit, val onEdit: (ServerConfig) -> Unit,
    val onShare: (ServerConfig) -> Unit, val onCopy: (ServerConfig) -> Unit, val onPreview: (ServerConfig) -> Unit,
    val onDelete: (ServerConfig) -> Unit
)

@Composable
fun ConfigsTab(
    configs: List<ServerConfig>,
    subscriptions: List<SubscriptionGroup>,
    selectedId: String?,
    collapsedSubIds: Set<String>,
    pingingIds: Set<String>,
    refreshingSubIds: Set<String>,
    listState: LazyListState,
    revealSelected: Boolean,
    onRevealConsumed: () -> Unit,
    onSelect: (ServerConfig) -> Unit,
    onPingSingle: (ServerConfig) -> Unit,
    onPingGroup: (List<ServerConfig>) -> Unit,
    onPingAll: () -> Unit,
    onSortByPing: () -> Unit,
    onSelectFastest: () -> Unit,
    onRefreshSub: (SubscriptionGroup) -> Unit,
    onToggleSub: (String) -> Unit,
    onSetAllExpanded: (Boolean) -> Unit,
    onEditSub: (SubscriptionGroup) -> Unit,
    onSubSettings: (SubscriptionGroup) -> Unit,
    onShareSubLink: (SubscriptionGroup) -> Unit,
    onShareSubAll: (SubscriptionGroup) -> Unit,
    onArrangeGroups: () -> Unit,
    onEditConfig: (ServerConfig) -> Unit,
    onShareConfig: (ServerConfig) -> Unit,
    onCopyConfig: (ServerConfig) -> Unit,
    onPreviewJson: (ServerConfig) -> Unit,
    onRequestDeleteConfig: (ServerConfig) -> Unit,
    onRequestDeleteSub: (SubscriptionGroup) -> Unit,
    onOpenImport: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var query by remember { mutableStateOf("") }
    var toolbarMenu by remember { mutableStateOf(false) }
    var pendingScrollId by remember { mutableStateOf<String?>(null) }
    val isAnyPinging = pingingIds.isNotEmpty()

    val rows = remember(configs, subscriptions, collapsedSubIds, query) {
        val q = query.trim()
        val searching = q.isNotEmpty()
        fun matches(c: ServerConfig) = c.name.contains(q, true) || c.address.contains(q, true) || c.protocol.label.contains(q, true)
        val bySub = configs.groupBy { it.subscriptionId }
        val subIds = subscriptions.mapTo(HashSet()) { it.id }
        buildList<ListRow> {
            subscriptions.forEach { sub ->
                val rawAll = bySub[sub.id].orEmpty()
                val all = if (sub.autoSortEnabled) sortConfigsForGroup(rawAll, sub.autoSortBy) else rawAll
                val nameHit = searching && sub.name.contains(q, true)
                val visible = if (!searching || nameHit) all else all.filter { matches(it) }
                if (searching && visible.isEmpty() && !nameHit) return@forEach
                val expanded = searching || sub.id !in collapsedSubIds
                add(ListRow.Group(sub, visible, all.size, expanded))
                if (expanded) visible.forEachIndexed { i, c -> add(ListRow.Child(c, i == visible.lastIndex)) }
            }
            val standalone = configs.filter { c ->
                val sid = c.subscriptionId
                (sid == null || sid !in subIds) && (!searching || matches(c))
            }
            if (standalone.isNotEmpty()) {
                add(ListRow.SingleHeader(standalone.size))
                standalone.forEach { add(ListRow.Single(it)) }
            }
        }
    }

    LaunchedEffect(revealSelected, selectedId) {
        if (!revealSelected) return@LaunchedEffect
        val cfg = configs.firstOrNull { it.id == selectedId } ?: return@LaunchedEffect
        onRevealConsumed()
        val sid = cfg.subscriptionId
        if (sid != null && sid in collapsedSubIds && subscriptions.any { it.id == sid }) onToggleSub(sid)
        pendingScrollId = cfg.id
    }
    LaunchedEffect(pendingScrollId, rows) {
        val id = pendingScrollId ?: return@LaunchedEffect
        val idx = rows.indexOfFirst { (it is ListRow.Child && it.cfg.id == id) || (it is ListRow.Single && it.cfg.id == id) }
        if (idx >= 0) { listState.scrollToItem((idx - 1).coerceAtLeast(0)); pendingScrollId = null }
    }

    val cardActions = ConfigActions(
        onSelect = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onSelect(it) },
        onPing = onPingSingle, onEdit = onEditConfig, onShare = onShareConfig, onCopy = onCopyConfig,
        onPreview = onPreviewJson, onDelete = onRequestDeleteConfig
    )

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("Configs", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                Text("${configs.size} servers • ${subscriptions.size} groups", fontSize = 12.sp, color = TextSecondary)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onSelectFastest() }, enabled = configs.isNotEmpty()) {
                    Icon(Icons.Rounded.FlashOn, "Fastest", tint = EmeraldPrimary)
                }
                IconButton(onClick = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onPingAll() }, enabled = configs.isNotEmpty()) {
                    if (isAnyPinging) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = CyanAccent)
                    else Icon(Icons.Rounded.Speed, "Ping All", tint = TextPrimary)
                }
                Box {
                    IconButton(onClick = { toolbarMenu = true }) { Icon(Icons.Rounded.MoreVert, "More", tint = TextPrimary) }
                    DropdownMenu(expanded = toolbarMenu, onDismissRequest = { toolbarMenu = false }) {
                        DropdownMenuItem(text = { Text("Sort by ping") }, leadingIcon = { Icon(Icons.Rounded.SwapVert, null) }, enabled = configs.isNotEmpty(),
                            onClick = { toolbarMenu = false; onSortByPing() })
                        DropdownMenuItem(text = { Text("Arrange groups") }, leadingIcon = { Icon(Icons.Rounded.DragHandle, null) }, enabled = subscriptions.size > 1,
                            onClick = { toolbarMenu = false; onArrangeGroups() })
                        DropdownMenuItem(text = { Text("Expand all") }, leadingIcon = { Icon(Icons.Rounded.UnfoldMore, null) }, enabled = subscriptions.isNotEmpty(),
                            onClick = { toolbarMenu = false; onSetAllExpanded(true) })
                        DropdownMenuItem(text = { Text("Collapse all") }, leadingIcon = { Icon(Icons.Rounded.UnfoldLess, null) }, enabled = subscriptions.isNotEmpty(),
                            onClick = { toolbarMenu = false; onSetAllExpanded(false) })
                    }
                }
            }
        }

        if (configs.isNotEmpty()) {
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                placeholder = { Text("Search server, host, protocol…") },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "Clear") } },
                singleLine = true, shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = EmeraldPrimary, unfocusedBorderColor = BorderSubtle, cursorColor = EmeraldPrimary),
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 10.dp)
            )
        }

        when {
            configs.isEmpty() && subscriptions.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.Public, null, tint = TextSecondary, modifier = Modifier.size(52.dp))
                    Spacer(Modifier.height(10.dp))
                    Text("No configs yet", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Text("Import a subscription or paste server links", color = TextSecondary, fontSize = 12.sp)
                    Spacer(Modifier.height(14.dp))
                    Button(onClick = onOpenImport, shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = Color(0xFF032118))) {
                        Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Add configs", fontWeight = FontWeight.Bold)
                    }
                }
            }
            rows.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No results for “${query.trim()}”", color = TextSecondary, fontSize = 13.sp)
            }
            else -> LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
                items(rows, key = { it.key }, contentType = { it::class }) { row ->
                    val m = Modifier.animateItem()
                    when (row) {
                        is ListRow.Group -> GroupHeader(
                            row = row, isRefreshing = refreshingSubIds.contains(row.sub.id),
                            isPinging = row.visible.any { it.id in pingingIds }, modifier = m,
                            onToggle = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onToggleSub(row.sub.id) },
                            onPing = { onPingGroup(row.visible) }, onRefresh = { onRefreshSub(row.sub) },
                            onEdit = { onEditSub(row.sub) }, onSettings = { onSubSettings(row.sub) }, onShareLink = { onShareSubLink(row.sub) },
                            onShareAll = { onShareSubAll(row.sub) }, onDelete = { onRequestDeleteSub(row.sub) }
                        )
                        is ListRow.Child -> ChildRow(row.isLast, m) {
                            ConfigCard(row.cfg, row.cfg.id == selectedId, pingingIds.contains(row.cfg.id), cardActions)
                        }
                        is ListRow.SingleHeader -> Text(
                            "Single configs (${row.count})", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                            modifier = m.padding(top = 8.dp, start = 4.dp, bottom = 8.dp)
                        )
                        is ListRow.Single -> Box(m.padding(bottom = 8.dp)) {
                            ConfigCard(row.cfg, row.cfg.id == selectedId, pingingIds.contains(row.cfg.id), cardActions)
                        }
                    }
                }
            }
        }
    }
}

private fun relativeTime(ms: Long): String {
    if (ms <= 0L) return ""
    val s = ((System.currentTimeMillis() - ms) / 1000L).coerceAtLeast(0L)
    return when {
        s < 60 -> "just now"
        s < 3600 -> "${s / 60}m ago"
        s < 86_400 -> "${s / 3600}h ago"
        else -> "${s / 86_400}d ago"
    }
}

@Composable
private fun GroupHeader(
    row: ListRow.Group, isRefreshing: Boolean, isPinging: Boolean, modifier: Modifier,
    onToggle: () -> Unit, onPing: () -> Unit, onRefresh: () -> Unit, onEdit: () -> Unit, onSettings: () -> Unit,
    onShareLink: () -> Unit, onShareAll: () -> Unit, onDelete: () -> Unit
) {
    val sub = row.sub
    val used = sub.uploadBytes + sub.downloadBytes
    val ratio by animateFloatAsState(
        if (sub.totalBytes > 0L) (used.toFloat() / sub.totalBytes.toFloat()).coerceIn(0f, 1f) else 0f, tween(500), label = "sub_progress"
    )
    val chevron by animateFloatAsState(if (row.expanded) 180f else 0f, spring(stiffness = Spring.StiffnessMediumLow), label = "chev")
    val daysLeft = if (sub.expireTimestampSec > 0L) (sub.expireTimestampSec * 1000L - System.currentTimeMillis()) / 86_400_000L else null
    var menu by remember { mutableStateOf(false) }

    val parts = buildList {
        add(if (row.visible.size != row.total) "${row.visible.size}/${row.total} servers" else "${row.total} servers")
        if (daysLeft != null) add(if (daysLeft < 0) "expired" else "${daysLeft}d left")
        relativeTime(sub.lastUpdatedMs).takeIf { it.isNotEmpty() }?.let { add("updated $it") }
        if (sub.autoUpdateEnabled) add("Auto ${sub.autoUpdateIntervalHours}h")
        when (sub.connectMode) {
            GroupConnectMode.LOWEST_DELAY -> add(if (sub.autoPingEnabled) "Lowest ${sub.autoPingIntervalMinutes}m" else "Lowest")
            GroupConnectMode.RANDOM -> add("Random")
            GroupConnectMode.LAST_USED -> {}
        }
        if (sub.dataSaver.enabled) add("Saver")
        if (sub.autoSortEnabled) add("Sort: ${sub.autoSortBy.label}")
    }
    val warn = daysLeft != null && daysLeft <= 3

    Box(modifier.padding(top = 4.dp, bottom = 8.dp)) {
        Card(
            Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceElevated),
            border = BorderStroke(1.dp, CyanAccent.copy(0.38f))
        ) {
            Column(Modifier.clickable { onToggle() }.padding(horizontal = 10.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.ExpandMore, null, tint = CyanAccent, modifier = Modifier.padding(start = 2.dp).rotate(chevron))
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(sub.name, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(parts.joinToString(" • "), color = if (warn) AmberWarn else TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = onPing, enabled = row.visible.isNotEmpty(), modifier = Modifier.size(34.dp)) {
                        if (isPinging) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = EmeraldPrimary)
                        else Icon(Icons.Rounded.Speed, "Ping group", tint = EmeraldPrimary, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onRefresh, enabled = !isRefreshing && sub.url.isNotBlank(), modifier = Modifier.size(34.dp)) {
                        if (isRefreshing) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = CyanAccent)
                        else Icon(Icons.Rounded.Refresh, "Refresh", tint = CyanAccent, modifier = Modifier.size(18.dp))
                    }
                    Box {
                        IconButton(onClick = { menu = true }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Rounded.MoreVert, "More", tint = TextSecondary, modifier = Modifier.size(18.dp))
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Edit group") }, leadingIcon = { Icon(Icons.Rounded.Edit, null) }, onClick = { menu = false; onEdit() })
                            DropdownMenuItem(text = { Text("Settings") }, leadingIcon = { Icon(Icons.Rounded.Tune, null) }, onClick = { menu = false; onSettings() })
                            if (sub.url.isNotBlank()) DropdownMenuItem(text = { Text("Share subscription link") }, leadingIcon = { Icon(Icons.Rounded.Link, null) }, onClick = { menu = false; onShareLink() })
                            DropdownMenuItem(text = { Text("Share all servers") }, leadingIcon = { Icon(Icons.Rounded.Share, null) }, enabled = row.total > 0, onClick = { menu = false; onShareAll() })
                            DropdownMenuItem(text = { Text("Delete group", color = RoseError) }, leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = RoseError) }, onClick = { menu = false; onDelete() })
                        }
                    }
                }
                if (sub.totalBytes > 0L) {
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(progress = { ratio }, modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)), color = if (ratio > 0.9f) AmberWarn else CyanAccent, trackColor = BgObsidian)
                    Spacer(Modifier.height(4.dp))
                    Text("${formatBytes(used)} / ${formatBytes(sub.totalBytes)}", color = TextSecondary, fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun ChildRow(isLast: Boolean, modifier: Modifier, content: @Composable () -> Unit) {
    val line = CyanAccent.copy(alpha = 0.3f)
    Box(
        modifier.fillMaxWidth().drawBehind {
            val x = 12.dp.toPx(); val stroke = 2.dp.toPx()
            val mid = (size.height - 8.dp.toPx()) / 2f
            drawLine(line, Offset(x, 0f), Offset(x, if (isLast) mid else size.height), strokeWidth = stroke)
            drawLine(line, Offset(x, mid), Offset(x + 12.dp.toPx(), mid), strokeWidth = stroke)
        }.padding(start = 28.dp, bottom = 8.dp)
    ) { content() }
}

@Composable
private fun ConfigCard(cfg: ServerConfig, isSelected: Boolean, isPinging: Boolean, a: ConfigActions) {
    var menu by remember { mutableStateOf(false) }
    val border by animateColorAsState(if (isSelected) EmeraldPrimary else BorderSubtle, tween(250), label = "cfg_border")
    val bg by animateColorAsState(if (isSelected) Color(0xFF1E293B) else SurfaceCard, tween(250), label = "cfg_bg")
    val subtitle = buildString {
        append("${cfg.address}:${cfg.port} • ${cfg.network.uppercase()}")
        if (cfg.security != "none" && cfg.security.isNotBlank()) append(" • ${cfg.security.uppercase()}")
        if (cfg.totalUsedBytes > 0L) append(" • ${formatBytes(cfg.totalUsedBytes)}")
    }

    Card(
        modifier = Modifier.fillMaxWidth().clickable { a.onSelect(cfg) },
        shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = bg),
        border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, border)
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null,
                tint = if (isSelected) EmeraldPrimary else BorderSubtle, modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(shape = RoundedCornerShape(6.dp), color = EmeraldPrimary.copy(0.15f)) {
                        Text(cfg.protocol.label, color = EmeraldPrimary, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(cfg.name, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(4.dp))
                Text(subtitle, color = TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(6.dp))
            PingBadge(pingMs = cfg.pingMs, isPinging = isPinging, onClick = { a.onPing(cfg) })
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(34.dp)) { Icon(Icons.Rounded.MoreVert, null, tint = TextSecondary, modifier = Modifier.size(18.dp)) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Edit") }, leadingIcon = { Icon(Icons.Rounded.Edit, null) }, onClick = { menu = false; a.onEdit(cfg) })
                    DropdownMenuItem(text = { Text("Share") }, leadingIcon = { Icon(Icons.Rounded.Share, null) }, onClick = { menu = false; a.onShare(cfg) })
                    DropdownMenuItem(text = { Text("Copy URI") }, leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) }, onClick = { menu = false; a.onCopy(cfg) })
                    DropdownMenuItem(text = { Text("View Xray JSON") }, leadingIcon = { Icon(Icons.Rounded.Code, null) }, onClick = { menu = false; a.onPreview(cfg) })
                    DropdownMenuItem(text = { Text("Delete", color = RoseError) }, leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = RoseError) }, onClick = { menu = false; a.onDelete(cfg) })
                }
            }
        }
    }
}
