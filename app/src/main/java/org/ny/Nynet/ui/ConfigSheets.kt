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
import org.ny.Nynet.model.ProtocolType
import org.ny.Nynet.model.ServerConfig
import org.ny.Nynet.model.SubscriptionGroup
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
