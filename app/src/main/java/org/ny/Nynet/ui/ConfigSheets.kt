package org.ny.Nynet.ui

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch
import org.ny.Nynet.model.GroupDataSaverConfig
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.rotate
import kotlin.math.roundToInt
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.abs
import org.ny.Nynet.model.GroupConnectMode
import org.ny.Nynet.model.ProtocolType
import org.ny.Nynet.model.ServerConfig
import org.ny.Nynet.model.SubscriptionGroup
import org.ny.Nynet.model.GroupSortBy
import org.ny.Nynet.parser.ConfigParser
import org.ny.Nynet.ui.theme.*

// ───────────────────────── shared helpers ─────────────────────────

@Composable
private fun nyFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = EmeraldPrimary, focusedLabelColor = EmeraldPrimary, cursorColor = EmeraldPrimary,
    unfocusedBorderColor = BorderSubtle, unfocusedLabelColor = TextSecondary,
    focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary,
    errorBorderColor = RoseError, errorLabelColor = RoseError
)

@Composable
private fun NyField(
    label: String, value: String, onChange: (String) -> Unit,
    modifier: Modifier = Modifier, error: Boolean = false, keyboardType: KeyboardType = KeyboardType.Text
) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true, isError = error,
        shape = RoundedCornerShape(14.dp), colors = nyFieldColors(),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        modifier = modifier.fillMaxWidth()
    )
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp, modifier = Modifier.padding(top = 8.dp, start = 2.dp))
}

@Composable
private fun ChoiceRow(options: List<String>, selected: String, onSelect: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o ->
            FilterChip(
                selected = o == selected, onClick = { onSelect(o) }, label = { Text(o, fontSize = 12.sp) },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = EmeraldPrimary.copy(0.18f), selectedLabelColor = EmeraldPrimary)
            )
        }
    }
}

@Composable
private fun SheetHeader(icon: ImageVector, title: String, subtitle: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(shape = CircleShape, color = EmeraldPrimary.copy(0.14f), modifier = Modifier.size(42.dp)) {
            Box(contentAlignment = Alignment.Center) { Icon(icon, null, tint = EmeraldPrimary) }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// ───────────────────────── import sheet ─────────────────────────

private enum class InputKind { EMPTY, SUBSCRIPTION, LINKS, INVALID }
private data class Detected(val kind: InputKind, val count: Int = 0)

private fun detectInput(raw: String): Detected {
    val t = raw.trim()
    if (t.isEmpty()) return Detected(InputKind.EMPTY)
    if (t.none { it.isWhitespace() } && (t.startsWith("http://", true) || t.startsWith("https://", true))) return Detected(InputKind.SUBSCRIPTION)
    val n = ConfigParser.parseBatch(t).size
    return if (n > 0) Detected(InputKind.LINKS, n) else Detected(InputKind.INVALID)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ImportSheet(onDismiss: () -> Unit, onSubmit: suspend (input: String, name: String) -> Result<String>) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var input by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val detected = remember(input) { detectInput(input) }
    val canSubmit = !loading && (detected.kind == InputKind.SUBSCRIPTION || detected.kind == InputKind.LINKS)

    fun submit() {
        if (!canSubmit) return
        loading = true; error = null
        scope.launch {
            onSubmit(input, name)
                .onSuccess { sheetState.hide(); onDismiss() }
                .onFailure { error = it.message ?: "Import failed"; loading = false }
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!loading) onDismiss() },
        sheetState = sheetState, containerColor = SurfaceCard, contentColor = TextPrimary
    ) {
        Column(
            Modifier.fillMaxWidth().imePadding().navigationBarsPadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 16.dp)
                .animateContentSize()
        ) {
            SheetHeader(Icons.Rounded.Add, "Add configs", "Paste a subscription URL or server links")
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                value = input, onValueChange = { input = it; error = null },
                placeholder = { Text("https://…  or  vless:// vmess:// trojan:// ss://", color = TextSecondary, fontSize = 13.sp) },
                minLines = 4, maxLines = 6, enabled = !loading, isError = detected.kind == InputKind.INVALID,
                shape = RoundedCornerShape(16.dp), colors = nyFieldColors(), modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                AssistChip(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        val clip = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                        if (clip.isNotBlank()) { input = clip; error = null }
                    },
                    label = { Text("Paste", fontSize = 12.sp) },
                    leadingIcon = { Icon(Icons.Rounded.ContentPaste, null, Modifier.size(16.dp)) },
                    enabled = !loading
                )
                AnimatedVisibility(input.isNotEmpty()) {
                    AssistChip(
                        onClick = { input = ""; error = null }, label = { Text("Clear", fontSize = 12.sp) },
                        leadingIcon = { Icon(Icons.Rounded.Close, null, Modifier.size(16.dp)) }, enabled = !loading
                    )
                }
            }
            AnimatedVisibility(detected.kind != InputKind.EMPTY) {
                val (label, color, icon) = when (detected.kind) {
                    InputKind.SUBSCRIPTION -> Triple("Subscription link", CyanAccent, Icons.Rounded.Link)
                    InputKind.LINKS -> Triple("${detected.count} server${if (detected.count > 1) "s" else ""} detected", EmeraldPrimary, Icons.Rounded.CheckCircle)
                    else -> Triple("Unrecognized format", AmberWarn, Icons.Rounded.ErrorOutline)
                }
                Surface(
                    shape = RoundedCornerShape(10.dp), color = color.copy(0.14f), border = BorderStroke(1.dp, color.copy(0.4f)),
                    modifier = Modifier.padding(top = 10.dp)
                ) {
                    Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(icon, null, tint = color, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                        Text(label, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            AnimatedVisibility(detected.kind == InputKind.SUBSCRIPTION) {
                NyField("Group name (optional)", name, { name = it }, Modifier.padding(top = 12.dp))
            }
            AnimatedVisibility(error != null) {
                Text(error.orEmpty(), color = RoseError, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onDismiss, enabled = !loading, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f).height(48.dp)) { Text("Cancel") }
                Button(
                    onClick = { submit() }, enabled = canSubmit, shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = Color(0xFF032118)),
                    modifier = Modifier.weight(1.4f).height(48.dp)
                ) {
                    if (loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color(0xFF032118))
                    else Text(if (detected.kind == InputKind.SUBSCRIPTION) "Fetch & Import" else "Import", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

// ───────────────────────── edit group ─────────────────────────

@Composable
internal fun EditGroupDialog(sub: SubscriptionGroup, onDismiss: () -> Unit, onSave: (name: String, url: String) -> Unit) {
    var name by remember(sub.id) { mutableStateOf(sub.name) }
    var url by remember(sub.id) { mutableStateOf(sub.url) }
    val urlOk = url.isBlank() || url.trim().startsWith("http://", true) || url.trim().startsWith("https://", true)
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = SurfaceCard, shape = RoundedCornerShape(24.dp),
        icon = { Icon(Icons.Rounded.Edit, null, tint = EmeraldPrimary) },
        title = { Text("Edit group", color = TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                NyField("Group name", name, { name = it }, error = name.isBlank())
                NyField("Subscription URL", url, { url = it }, error = !urlOk, keyboardType = KeyboardType.Uri)
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name.trim(), url.trim()) }, enabled = name.isNotBlank() && urlOk,
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = Color(0xFF032118))
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextSecondary) } }
    )
}

// ───────────────────────── edit config ─────────────────────────

private fun withCurrent(base: List<String>, current: String) = if (current.isBlank() || current in base) base else base + current

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EditConfigSheet(cfg: ServerConfig, onDismiss: () -> Unit, onSave: (ServerConfig) -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val isSS = cfg.protocol == ProtocolType.SHADOWSOCKS
    val isVmess = cfg.protocol == ProtocolType.VMESS
    val isVless = cfg.protocol == ProtocolType.VLESS
    val isTrojan = cfg.protocol == ProtocolType.TROJAN

    var name by remember(cfg.id) { mutableStateOf(cfg.name) }
    var address by remember(cfg.id) { mutableStateOf(cfg.address) }
    var port by remember(cfg.id) { mutableStateOf(cfg.port.toString()) }
    var secret by remember(cfg.id) { mutableStateOf(cfg.uuidOrPassword) }
    var method by remember(cfg.id) { mutableStateOf(cfg.method) }
    var alterId by remember(cfg.id) { mutableStateOf(cfg.alterId.toString()) }
    var encryption by remember(cfg.id) { mutableStateOf(cfg.encryption) }
    var network by remember(cfg.id) { mutableStateOf(cfg.network) }
    var security by remember(cfg.id) { mutableStateOf(cfg.security) }
    var sni by remember(cfg.id) { mutableStateOf(cfg.sni) }
    var host by remember(cfg.id) { mutableStateOf(cfg.host) }
    var path by remember(cfg.id) { mutableStateOf(cfg.path) }
    var serviceName by remember(cfg.id) { mutableStateOf(cfg.serviceName) }
    var flow by remember(cfg.id) { mutableStateOf(cfg.flow) }
    var fingerprint by remember(cfg.id) { mutableStateOf(cfg.fingerprint) }
    var alpn by remember(cfg.id) { mutableStateOf(cfg.alpn) }
    var publicKey by remember(cfg.id) { mutableStateOf(cfg.publicKey) }
    var shortId by remember(cfg.id) { mutableStateOf(cfg.shortId) }
    var spiderX by remember(cfg.id) { mutableStateOf(cfg.spiderX) }
    var allowInsecure by remember(cfg.id) { mutableStateOf(cfg.allowInsecure) }
    var showErrors by remember { mutableStateOf(false) }

    val portInt = port.toIntOrNull()
    val nameErr = name.isBlank()
    val addrErr = address.isBlank()
    val portErr = portInt == null || portInt !in 1..65535
    val secretErr = secret.isBlank()
    val valid = !nameErr && !addrErr && !portErr && !secretErr

    fun save() {
        showErrors = true
        if (!valid) return
        val updated = cfg.copy(
            name = name.trim(), address = address.trim(), port = portInt!!, uuidOrPassword = secret.trim(),
            method = if (isSS) method.trim().ifBlank { cfg.method } else cfg.method,
            alterId = if (isVmess) alterId.toIntOrNull() ?: 0 else cfg.alterId,
            encryption = if (isVless) encryption.trim().ifBlank { "none" } else cfg.encryption,
            network = if (isSS) cfg.network else network,
            security = if (isSS) cfg.security else security,
            sni = sni.trim(), host = host.trim(), path = path.trim(), serviceName = serviceName.trim(),
            flow = flow.trim(), fingerprint = fingerprint.trim(), alpn = alpn.trim(),
            publicKey = publicKey.trim(), shortId = shortId.trim(), spiderX = spiderX.trim(),
            allowInsecure = allowInsecure
        )
        onSave(updated.copy(rawUri = ConfigParser.toUri(updated)))
        scope.launch { sheetState.hide(); onDismiss() }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = SurfaceCard, contentColor = TextPrimary) {
        Column(Modifier.fillMaxWidth().imePadding().navigationBarsPadding()) {
            Box(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
                SheetHeader(Icons.Rounded.Edit, "Edit config", "${cfg.protocol.label} • ${cfg.address}")
            }
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SectionLabel("GENERAL")
                NyField("Name", name, { name = it }, error = showErrors && nameErr)
                NyField("Address", address, { address = it }, error = showErrors && addrErr, keyboardType = KeyboardType.Uri)
                NyField("Port", port, { port = it.filter(Char::isDigit).take(5) }, error = showErrors && portErr, keyboardType = KeyboardType.Number)
                NyField(if (isSS || isTrojan) "Password" else "UUID", secret, { secret = it }, error = showErrors && secretErr)
                if (isSS) {
                    SectionLabel("CIPHER")
                    ChoiceRow(withCurrent(listOf("chacha20-ietf-poly1305", "aes-256-gcm", "aes-128-gcm"), method), method) { method = it }
                }
                if (isVmess) NyField("Alter ID", alterId, { alterId = it.filter(Char::isDigit).take(4) }, keyboardType = KeyboardType.Number)
                if (isVless) NyField("Encryption", encryption, { encryption = it })
                if (!isSS) {
                    SectionLabel("TRANSPORT")
                    ChoiceRow(withCurrent(listOf("tcp", "ws", "grpc", "xhttp", "httpupgrade", "h2"), network), network) { network = it }
                    if (network in setOf("ws", "httpupgrade", "xhttp", "h2", "http")) {
                        NyField("Host", host, { host = it })
                        NyField("Path", path, { path = it })
                    }
                    if (network == "grpc") NyField("gRPC service name", serviceName, { serviceName = it })
                    SectionLabel("SECURITY")
                    ChoiceRow(withCurrent(listOf("none", "tls", "reality"), security), security) { security = it }
                    if (security != "none") NyField("SNI", sni, { sni = it })
                    if (security == "tls" || security == "reality") NyField("Fingerprint", fingerprint, { fingerprint = it })
                    if (security == "tls") NyField("ALPN", alpn, { alpn = it })
                    if (security == "reality") {
                        NyField("Public key", publicKey, { publicKey = it })
                        NyField("Short ID", shortId, { shortId = it })
                        NyField("SpiderX", spiderX, { spiderX = it })
                    }
                    if (isVless) NyField("Flow", flow, { flow = it })
                    if (security == "tls") {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Allow insecure", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                Text("Skip certificate verification", color = TextSecondary, fontSize = 11.sp)
                            }
                            Switch(checked = allowInsecure, onCheckedChange = { allowInsecure = it })
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onDismiss, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f).height(48.dp)) { Text("Cancel") }
                Button(
                    onClick = { save() }, shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = Color(0xFF032118)),
                    modifier = Modifier.weight(1.4f).height(48.dp)
                ) { Text("Save changes", fontWeight = FontWeight.Bold) }
            }
        }
    }
}

// ───────────────────────── reorder groups (drag & drop) ─────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReorderGroupsSheet(
    groups: List<SubscriptionGroup>, counts: Map<String, Int>,
    onDismiss: () -> Unit, onCommit: (List<String>) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val haptic = LocalHapticFeedback.current
    val order = remember { mutableStateListOf<SubscriptionGroup>().apply { addAll(groups) } }
    val listState = rememberLazyListState()
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = SurfaceCard, contentColor = TextPrimary) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 16.dp)) {
            SheetHeader(Icons.Rounded.DragHandle, "Arrange groups", "Hold the handle and drag to reorder")
            Spacer(Modifier.height(14.dp))
            LazyColumn(
                state = listState, modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(order, key = { it.id }) { g ->
                    val dragging = g.id == draggingId
                    val rowModifier = if (dragging) {
                        Modifier.zIndex(1f).graphicsLayer { translationY = dragOffset; scaleX = 1.02f; scaleY = 1.02f }
                    } else Modifier.animateItem()
                    Surface(
                        modifier = Modifier.fillMaxWidth().then(rowModifier),
                        shape = RoundedCornerShape(16.dp),
                        color = if (dragging) SurfaceElevated else BgObsidian,
                        border = BorderStroke(1.dp, if (dragging) EmeraldPrimary else BorderSubtle),
                        shadowElevation = if (dragging) 12.dp else 0.dp
                    ) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(g.name, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${counts[g.id] ?: 0} servers", color = TextSecondary, fontSize = 11.sp)
                            }
                            Icon(
                                Icons.Rounded.DragHandle, "Drag", tint = if (dragging) EmeraldPrimary else TextSecondary,
                                modifier = Modifier.size(28.dp).pointerInput(g.id) {
                                    detectDragGestures(
                                        onDragStart = { draggingId = g.id; dragOffset = 0f; haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                                        onDragEnd = { draggingId = null; dragOffset = 0f; onCommit(order.map { it.id }) },
                                        onDragCancel = { draggingId = null; dragOffset = 0f; onCommit(order.map { it.id }) },
                                        onDrag = { change, amount ->
                                            change.consume()
                                            dragOffset += amount.y
                                            val visible = listState.layoutInfo.visibleItemsInfo
                                            val cur = visible.firstOrNull { it.key == g.id } ?: return@detectDragGestures
                                            val center = cur.offset + cur.size / 2f + dragOffset
                                            val target = visible.firstOrNull { it.key != g.id && center >= it.offset && center <= it.offset + it.size }
                                            if (target != null) {
                                                val from = order.indexOfFirst { it.id == g.id }
                                                val to = order.indexOfFirst { it.id == target.key }
                                                if (from >= 0 && to >= 0 && from != to) {
                                                    order.add(to, order.removeAt(from))
                                                    dragOffset -= (target.offset - cur.offset)
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                }
                                            }
                                        }
                                    )
                                }
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = onDismiss, shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = Color(0xFF032118)),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) { Text("Done", fontWeight = FontWeight.Bold) }
        }
    }
}

// ───────────────────────── group settings sheet ─────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GroupSettingsSheet(
    sub: SubscriptionGroup,
    onDismiss: () -> Unit,
    onPingAndConnectLowest: (
        autoUpdateEnabled: Boolean,
        autoUpdateIntervalHours: Int,
        autoPingEnabled: Boolean,
        autoPingIntervalMinutes: Int,
        dataSaver: GroupDataSaverConfig
    ) -> Unit,
    onSave: (
        autoUpdateEnabled: Boolean,
        autoUpdateIntervalHours: Int,
        connectMode: GroupConnectMode,
        autoPingEnabled: Boolean,
        autoPingIntervalMinutes: Int,
        dataSaver: GroupDataSaverConfig,
        autoSortEnabled: Boolean,
        autoSortBy: GroupSortBy
    ) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val hasUrl = sub.url.isNotBlank()

    var autoUpdate by remember(sub.id) { mutableStateOf(sub.autoUpdateEnabled && hasUrl) }
    var autoSortEnabled by remember(sub.id) { mutableStateOf(sub.autoSortEnabled) }
    var autoSortBy by remember(sub.id) { mutableStateOf(sub.autoSortBy) }
    var intervalHours by remember(sub.id) { mutableIntStateOf(sub.autoUpdateIntervalHours.coerceIn(1, 72)) }

    var connectMode by remember(sub.id) { mutableStateOf(sub.connectMode) }
    var autoPing by remember(sub.id) { mutableStateOf(sub.autoPingEnabled) }
    var pingMinutes by remember(sub.id) { mutableIntStateOf(sub.autoPingIntervalMinutes.coerceIn(1, 60)) }

    var saverEnabled by remember(sub.id) { mutableStateOf(sub.dataSaver.enabled) }
    var autoIdle by remember(sub.id) { mutableStateOf(sub.dataSaver.autoDisconnectOnIdle) }
    var idleMinutes by remember(sub.id) { mutableIntStateOf(sub.dataSaver.idleMinutes.coerceIn(3, 60)) }
    var screenOff by remember(sub.id) { mutableStateOf(sub.dataSaver.disconnectOnScreenOff) }
    var screenOffMinutes by remember(sub.id) { mutableIntStateOf(sub.dataSaver.screenOffMinutes.coerceIn(1, 30)) }
    var blockAds by remember(sub.id) { mutableStateOf(sub.dataSaver.blockAdsAndTrackers) }
    var blockQuic by remember(sub.id) { mutableStateOf(sub.dataSaver.blockQuicAndTorrent) }
    var preferMux by remember(sub.id) { mutableStateOf(sub.dataSaver.preferMuxAndLowKeepAlive) }
    var smartBypass by remember(sub.id) { mutableStateOf(sub.dataSaver.smartDirectBypass) }

    var expandAutoUpdate by remember(sub.id) { mutableStateOf(false) }
    var expandConnect by remember(sub.id) { mutableStateOf(false) }
    var expandSaver by remember(sub.id) { mutableStateOf(false) }

    val activeSaverCount = listOf(autoIdle, screenOff, blockAds, blockQuic, preferMux, smartBypass).count { it }
    val saverSummary = if (!saverEnabled) {
        "Tap to expand data saving rules"
    } else buildList {
        if (autoIdle) add("Idle ${idleMinutes}m")
        if (screenOff) add("Screen ${screenOffMinutes}m")
        if (blockAds) add("No Ads")
        if (blockQuic) add("No QUIC")
        if (preferMux) add("Mux")
        if (smartBypass) add("Direct")
    }.ifEmpty { listOf("No rules active") }.joinToString(" • ")

    fun buildCurrentDataSaver() = GroupDataSaverConfig(
        enabled = saverEnabled,
        autoDisconnectOnIdle = autoIdle,
        idleMinutes = idleMinutes,
        disconnectOnScreenOff = screenOff,
        screenOffMinutes = screenOffMinutes,
        blockAdsAndTrackers = blockAds,
        blockQuicAndTorrent = blockQuic,
        preferMuxAndLowKeepAlive = preferMux,
        smartDirectBypass = smartBypass
    )

    val connectBadge = when (connectMode) {
        GroupConnectMode.LOWEST_DELAY -> if (autoPing) "Lowest • ${pingMinutes}m" else "Lowest delay"
        GroupConnectMode.RANDOM -> "Random"
        GroupConnectMode.LAST_USED -> "Last used"
    }
    val connectSummary = when (connectMode) {
        GroupConnectMode.LOWEST_DELAY -> if (autoPing) "Check every ${pingMinutes}m • Picks lowest delay" else "Picks lowest delay on connect"
        GroupConnectMode.RANDOM -> "Picks a random server when connecting"
        GroupConnectMode.LAST_USED -> "Reconnects to last used server"
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SurfaceCard,
        contentColor = TextPrimary
    ) {
        Column(Modifier.fillMaxWidth().imePadding().navigationBarsPadding().animateContentSize()) {
            Box(Modifier.padding(horizontal = 20.dp)) {
                SheetHeader(Icons.Rounded.Tune, "Group settings", sub.name)
            }
            Spacer(Modifier.height(14.dp))
            Column(
                Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CollapsibleSettingCard(
                    title = "Auto-update",
                    badgeText = if (autoUpdate) "Every ${intervalHours}h" else "Off",
                    summary = when {
                        !hasUrl -> "Group has no subscription URL"
                        autoUpdate -> "Refresh every ${intervalHours}h • Tap to adjust"
                        else -> "Scheduled refresh disabled • Tap to expand"
                    },
                    checked = autoUpdate,
                    switchEnabled = hasUrl,
                    onCheckedChange = { autoUpdate = it },
                    accentColor = CyanAccent,
                    expanded = expandAutoUpdate,
                    onToggleExpand = { expandAutoUpdate = !expandAutoUpdate }
                ) {
                    NyNetTrackSlider(
                        label = "Update interval",
                        valueText = "${intervalHours}h",
                        value = intervalHours,
                        minValue = 1,
                        maxValue = 72,
                        snapPoints = listOf(1, 3, 6, 12, 24, 48, 72),
                        unitSuffix = "h",
                        enabled = autoUpdate && hasUrl,
                        accentColor = CyanAccent,
                        onValueChange = { intervalHours = it }
                    )
                }

                CollapsibleSettingCard(
                    title = "Connect & Auto-Ping",
                    badgeText = connectBadge,
                    summary = connectSummary,
                    checked = connectMode != GroupConnectMode.LAST_USED || autoPing,
                    onCheckedChange = { turnOn ->
                        if (turnOn) {
                            connectMode = GroupConnectMode.LOWEST_DELAY
                            autoPing = true
                        } else {
                            connectMode = GroupConnectMode.LAST_USED
                            autoPing = false
                        }
                    },
                    accentColor = EmeraldPrimary,
                    expanded = expandConnect,
                    onToggleExpand = { expandConnect = !expandConnect }
                ) {
                    Text("Connect to", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GroupConnectMode.entries.forEach { mode ->
                            val selected = connectMode == mode
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    connectMode = mode
                                    if (mode != GroupConnectMode.LOWEST_DELAY) autoPing = false
                                },
                                label = { Text(mode.label, fontSize = 11.sp, maxLines = 1) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    AnimatedVisibility(visible = connectMode == GroupConnectMode.LOWEST_DELAY) {
                        Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            HorizontalDivider(color = BorderSubtle.copy(0.45f))
                            GroupSaverToggleRow(
                                title = "Periodic auto-ping check",
                                subtitle = "Re-check group delays automatically & switch if faster",
                                checked = autoPing,
                                enabled = true,
                                onCheckedChange = { autoPing = it }
                            )
                            NyNetTrackSlider(
                                label = "Check every",
                                valueText = "${pingMinutes}m",
                                value = pingMinutes,
                                minValue = 1,
                                maxValue = 60,
                                snapPoints = listOf(1, 3, 5, 10, 15, 30, 60),
                                unitSuffix = "m",
                                enabled = autoPing,
                                accentColor = EmeraldPrimary,
                                onValueChange = { pingMinutes = it }
                            )
                            OutlinedButton(
                                onClick = {
                                    onPingAndConnectLowest(autoUpdate, intervalHours, autoPing, pingMinutes, buildCurrentDataSaver())
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.FlashOn, null, tint = EmeraldPrimary, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Ping & Connect Lowest Now", fontSize = 12.sp, color = TextPrimary)
                            }
                        }
                    }
                    AnimatedVisibility(visible = connectMode == GroupConnectMode.RANDOM) {
                        Text(
                            "Picks a random available server from this group each time you connect.",
                            color = TextSecondary,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                    AnimatedVisibility(visible = connectMode == GroupConnectMode.LAST_USED) {
                        Text(
                            "Keeps connecting to the last server you selected in this group.",
                            color = TextSecondary,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                }

                CollapsibleSettingCard(
                    title = "Config Data Saver",
                    badgeText = if (saverEnabled) "$activeSaverCount rules" else "Off",
                    summary = saverSummary,
                    checked = saverEnabled,
                    onCheckedChange = { saverEnabled = it },
                    accentColor = EmeraldPrimary,
                    expanded = expandSaver,
                    onToggleExpand = { expandSaver = !expandSaver }
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        GroupSaverToggleRow(
                            title = "Disconnect when idle",
                            subtitle = "Auto-stop VPN when no data flows",
                            checked = autoIdle,
                            enabled = saverEnabled,
                            onCheckedChange = { autoIdle = it }
                        )
                        AnimatedVisibility(visible = autoIdle) {
                            NyNetTrackSlider(
                                label = "Idle timeout",
                                valueText = "${idleMinutes}m",
                                value = idleMinutes,
                                minValue = 3,
                                maxValue = 60,
                                snapPoints = listOf(3, 5, 10, 20, 30, 60),
                                unitSuffix = "m",
                                enabled = saverEnabled && autoIdle,
                                accentColor = EmeraldPrimary,
                                onValueChange = { idleMinutes = it }
                            )
                        }
                        HorizontalDivider(color = BorderSubtle.copy(0.4f))
                        GroupSaverToggleRow(
                            title = "Disconnect on screen off",
                            subtitle = "Stop background drain after display locks",
                            checked = screenOff,
                            enabled = saverEnabled,
                            onCheckedChange = { screenOff = it }
                        )
                        AnimatedVisibility(visible = screenOff) {
                            NyNetTrackSlider(
                                label = "Screen-off delay",
                                valueText = "${screenOffMinutes}m",
                                value = screenOffMinutes,
                                minValue = 1,
                                maxValue = 30,
                                snapPoints = listOf(1, 2, 3, 5, 10, 15, 30),
                                unitSuffix = "m",
                                enabled = saverEnabled && screenOff,
                                accentColor = EmeraldPrimary,
                                onValueChange = { screenOffMinutes = it }
                            )
                        }
                        HorizontalDivider(color = BorderSubtle.copy(0.4f))
                        GroupSaverToggleRow(
                            title = "Block ads & telemetry",
                            subtitle = "Drop analytics, trackers & crash reports at Xray core",
                            checked = blockAds,
                            enabled = saverEnabled,
                            onCheckedChange = { blockAds = it }
                        )
                        HorizontalDivider(color = BorderSubtle.copy(0.4f))
                        GroupSaverToggleRow(
                            title = "Block QUIC & BitTorrent",
                            subtitle = "Drop UDP 443 keepalives & P2P traffic; use TCP fallback",
                            checked = blockQuic,
                            enabled = saverEnabled,
                            onCheckedChange = { blockQuic = it }
                        )
                        HorizontalDivider(color = BorderSubtle.copy(0.4f))
                        GroupSaverToggleRow(
                            title = "Low-overhead Mux & fast idle close",
                            subtitle = "Reuse TLS sessions & close stale sockets in 120s",
                            checked = preferMux,
                            enabled = saverEnabled,
                            onCheckedChange = { preferMux = it }
                        )
                        HorizontalDivider(color = BorderSubtle.copy(0.4f))
                        GroupSaverToggleRow(
                            title = "Smart direct bypass",
                            subtitle = "Route LAN, multicast, NTP (:123) & .ir domains direct",
                            checked = smartBypass,
                            enabled = saverEnabled,
                            onCheckedChange = { smartBypass = it }
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
            
            AutoSortGroupCard(
                subId = sub.id,
                enabled = autoSortEnabled,
                sortBy = autoSortBy,
                onEnabledChange = { autoSortEnabled = it },
                onSortByChange = { autoSortBy = it }
            )
            Spacer(Modifier.height(12.dp))
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onDismiss, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f).height(48.dp)) { Text("Cancel") }
                Button(
                    onClick = { onSave(autoUpdate, intervalHours, connectMode, autoPing, pingMinutes, buildCurrentDataSaver(), autoSortEnabled, autoSortBy) },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = Color(0xFF032118)),
                    modifier = Modifier.weight(1.4f).height(48.dp)
                ) { Text("Save settings", fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable
private fun CollapsibleSettingCard(
    title: String,
    badgeText: String,
    summary: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    switchEnabled: Boolean = true,
    accentColor: Color = EmeraldPrimary,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val chevron by animateFloatAsState(if (expanded) 180f else 0f, spring(stiffness = Spring.StiffnessMediumLow), label = "card_chev")
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = BgObsidian,
        border = BorderStroke(1.dp, if (checked) accentColor.copy(0.45f) else BorderSubtle)
    ) {
        Column(Modifier.animateContentSize()) {
            Row(
                Modifier.fillMaxWidth().clickable { onToggleExpand() }.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = if (checked) accentColor else TextSecondary,
                    modifier = Modifier.size(20.dp).rotate(chevron)
                )
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(title, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val badgeColor = if (checked) accentColor else TextSecondary
                        Surface(shape = RoundedCornerShape(6.dp), color = badgeColor.copy(0.15f)) {
                            Text(
                                badgeText,
                                color = badgeColor, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(summary, color = TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Switch(checked = checked, enabled = switchEnabled, onCheckedChange = onCheckedChange)
            }
            AnimatedVisibility(visible = expanded) {
                Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp)) {
                    HorizontalDivider(color = BorderSubtle.copy(0.55f))
                    Spacer(Modifier.height(10.dp))
                    content()
                }
            }
        }
    }
}

private fun mapTrackXToValue(
    xPx: Float,
    widthPx: Float,
    padPx: Float,
    minValue: Int,
    maxValue: Int,
    snapPoints: List<Int>
): Int {
    val usable = (widthPx - padPx * 2f).coerceAtLeast(1f)
    val frac = ((xPx - padPx) / usable).coerceIn(0f, 1f)
    val span = (maxValue - minValue).coerceAtLeast(1).toFloat()
    val sorted = snapPoints.distinct().sorted()
    val minGap = if (sorted.size >= 2) {
        sorted.zipWithNext { a, b -> (b - a) / span }.minOrNull() ?: 0.05f
    } else 0.05f
    val snapThreshold = minOf(0.042f, minGap * 0.44f).coerceAtLeast(0.012f)
    var bestPt: Int? = null
    var bestDist = Float.MAX_VALUE
    for (pt in sorted) {
        val sf = (pt - minValue) / span
        val d = abs(frac - sf)
        if (d <= snapThreshold && d < bestDist) {
            bestDist = d
            bestPt = pt
        }
    }
    return (bestPt ?: (minValue + frac * span).roundToInt()).coerceIn(minValue, maxValue)
}

@Composable
internal fun NyNetTrackSlider(
    label: String,
    valueText: String,
    value: Int,
    minValue: Int,
    maxValue: Int,
    snapPoints: List<Int>,
    unitSuffix: String = "",
    enabled: Boolean = true,
    accentColor: Color = EmeraldPrimary,
    onValueChange: (Int) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val currentValue by rememberUpdatedState(value.coerceIn(minValue, maxValue))
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    var isDragging by remember { mutableStateOf(false) }
    val thumbRadiusDp by animateDpAsState(if (isDragging) 11.5.dp else 9.5.dp, label = "thumb_r")
    val activeFill = if (enabled) accentColor else TextSecondary.copy(alpha = 0.45f)
    val hollowStroke = BorderSubtle.copy(alpha = if (enabled) 0.95f else 0.45f)

    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Surface(shape = RoundedCornerShape(8.dp), color = activeFill.copy(alpha = 0.16f)) {
                Text(
                    valueText,
                    color = if (enabled) accentColor else TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .pointerInput(enabled, minValue, maxValue, snapPoints) {
                    if (!enabled) return@pointerInput
                    detectTapGestures { offset ->
                        val next = mapTrackXToValue(offset.x, size.width.toFloat(), 14.dp.toPx(), minValue, maxValue, snapPoints)
                        if (next != currentValue) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            currentOnValueChange(next)
                        }
                    }
                }
                .pointerInput(enabled, minValue, maxValue, snapPoints) {
                    if (!enabled) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            isDragging = true
                            val next = mapTrackXToValue(offset.x, size.width.toFloat(), 14.dp.toPx(), minValue, maxValue, snapPoints)
                            if (next != currentValue) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                currentOnValueChange(next)
                            }
                        },
                        onDragEnd = { isDragging = false },
                        onDragCancel = { isDragging = false },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            val next = mapTrackXToValue(change.position.x, size.width.toFloat(), 14.dp.toPx(), minValue, maxValue, snapPoints)
                            if (next != currentValue) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                currentOnValueChange(next)
                            }
                        }
                    )
                }
        ) {
            val pad = 14.dp.toPx()
            val startX = pad
            val endX = (size.width - pad).coerceAtLeast(startX + 1f)
            val usable = endX - startX
            val cy = size.height / 2f
            val trackH = 7.dp.toPx()
            val trackTop = cy - trackH / 2f
            val corner = CornerRadius(trackH / 2f, trackH / 2f)
            val span = (maxValue - minValue).coerceAtLeast(1).toFloat()
            val thumbFrac = ((currentValue - minValue) / span).coerceIn(0f, 1f)
            val thumbX = startX + thumbFrac * usable

            drawRoundRect(
                color = Color(0xFF0A101D),
                topLeft = Offset(startX, trackTop),
                size = Size(usable, trackH),
                cornerRadius = corner
            )
            drawRoundRect(
                color = hollowStroke,
                topLeft = Offset(startX, trackTop),
                size = Size(usable, trackH),
                cornerRadius = corner,
                style = Stroke(width = 1.3.dp.toPx())
            )

            if (thumbX > startX) {
                drawRoundRect(
                    color = activeFill,
                    topLeft = Offset(startX, trackTop),
                    size = Size((thumbX - startX).coerceAtLeast(trackH), trackH),
                    cornerRadius = corner
                )
            }

            val dotR = 3.8.dp.toPx()
            for (pt in snapPoints) {
                val f = ((pt - minValue) / span).coerceIn(0f, 1f)
                val dx = startX + f * usable
                val passed = pt <= currentValue
                if (passed) {
                    drawCircle(color = Color(0xFF06251C), radius = dotR, center = Offset(dx, cy))
                    drawCircle(color = Color.White.copy(alpha = 0.88f), radius = dotR * 0.55f, center = Offset(dx, cy))
                } else {
                    drawCircle(color = Color(0xFF0A101D), radius = dotR, center = Offset(dx, cy))
                    drawCircle(
                        color = activeFill.copy(alpha = 0.72f),
                        radius = dotR,
                        center = Offset(dx, cy),
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                }
            }

            val tr = thumbRadiusDp.toPx()
            if (isDragging && enabled) {
                drawCircle(color = accentColor.copy(alpha = 0.24f), radius = tr + 6.dp.toPx(), center = Offset(thumbX, cy))
            }
            drawCircle(color = activeFill, radius = tr, center = Offset(thumbX, cy))
            drawCircle(
                color = if (enabled) Color.White else SurfaceCard,
                radius = tr * 0.44f,
                center = Offset(thumbX, cy)
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            snapPoints.forEach { pt ->
                val isCurrent = pt == currentValue
                Text(
                    "$pt$unitSuffix",
                    color = when {
                        !enabled -> TextSecondary.copy(alpha = 0.45f)
                        isCurrent -> accentColor
                        else -> TextSecondary
                    },
                    fontSize = 10.sp,
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                    modifier = Modifier
                        .clickable(enabled = enabled) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            currentOnValueChange(pt.coerceIn(minValue, maxValue))
                        }
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun GroupSaverToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = if (enabled) TextPrimary else TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = TextSecondary, fontSize = 11.sp)
        }
        Switch(checked = checked, enabled = enabled, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun AutoSortGroupCard(
    subId: String,
    enabled: Boolean,
    sortBy: GroupSortBy,
    onEnabledChange: (Boolean) -> Unit,
    onSortByChange: (GroupSortBy) -> Unit
) {
    var expanded by remember(subId) { mutableStateOf(false) }
    val chevron by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "auto_sort_chev"
    )
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = SurfaceElevated,
        border = BorderStroke(1.dp, if (enabled) EmeraldPrimary.copy(0.42f) else BorderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.animateContentSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = CircleShape,
                    color = (if (enabled) EmeraldPrimary else TextSecondary).copy(0.14f),
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Rounded.SwapVert,
                            contentDescription = null,
                            tint = if (enabled) EmeraldPrimary else TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Auto Sort", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (enabled) "On • ${sortBy.label}" else "Off",
                        color = if (enabled) EmeraldPrimary else TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = TextSecondary,
                    modifier = Modifier.rotate(chevron)
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp)) {
                    HorizontalDivider(color = BorderSubtle.copy(0.6f))
                    Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f).padding(end = 12.dp)) {
                            Text("Auto sort", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text(
                                "Automatically keep this group's servers sorted",
                                color = TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                        Switch(
                            checked = enabled,
                            onCheckedChange = onEnabledChange,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color(0xFF032118),
                                checkedTrackColor = EmeraldPrimary
                            )
                        )
                    }
                    AnimatedVisibility(visible = enabled) {
                        Column(Modifier.padding(top = 12.dp)) {
                            Text("Sort by", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(8.dp))
                            val rows = listOf(
                                listOf(GroupSortBy.NAME, GroupSortBy.LAST_USED),
                                listOf(GroupSortBy.PING, GroupSortBy.ADDED_TIME)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                rows.forEach { pair ->
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        pair.forEach { option ->
                                            val selected = option == sortBy
                                            val icon = when (option) {
                                                GroupSortBy.NAME -> Icons.Rounded.SortByAlpha
                                                GroupSortBy.LAST_USED -> Icons.Rounded.History
                                                GroupSortBy.PING -> Icons.Rounded.Speed
                                                GroupSortBy.ADDED_TIME -> Icons.Rounded.Schedule
                                            }
                                            Surface(
                                                onClick = { onSortByChange(option) },
                                                shape = RoundedCornerShape(12.dp),
                                                color = if (selected) EmeraldPrimary.copy(0.16f) else SurfaceCard,
                                                border = BorderStroke(
                                                    1.dp,
                                                    if (selected) EmeraldPrimary else BorderSubtle
                                                ),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Row(
                                                    Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.Center
                                                ) {
                                                    Icon(
                                                        icon,
                                                        contentDescription = null,
                                                        tint = if (selected) EmeraldPrimary else TextSecondary,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(
                                                        option.label,
                                                        color = if (selected) EmeraldPrimary else TextPrimary,
                                                        fontSize = 12.sp,
                                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
