package org.ny.Nynet.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.ny.Nynet.model.*
import org.ny.Nynet.network.NetworkUtils
import org.ny.Nynet.ui.theme.*

@Composable
internal fun HomeTab(
    activeConfig: ServerConfig?,
    stats: VpnRuntimeStats,
    isPingingActive: Boolean,
    lanShare: Boolean,
    httpPort: Int,
    onToggle: () -> Unit,
    onQuickPing: () -> Unit,
    onOpenConfigs: () -> Unit
) {
    val isConnected = stats.state == ConnectionState.CONNECTED
    val isConnecting = stats.state == ConnectionState.CONNECTING
    val ringColor by animateColorAsState(
        when (stats.state) {
            ConnectionState.CONNECTED -> EmeraldPrimary
            ConnectionState.CONNECTING -> CyanAccent
            ConnectionState.DISCONNECTED -> BorderSubtle
        },
        tween(400), label = "ring"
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
                        when (stats.state) {
                            ConnectionState.CONNECTED -> "CONNECTED"
                            ConnectionState.CONNECTING -> "CONNECTING"
                            ConnectionState.DISCONNECTED -> "TAP TO CONNECT"
                        },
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
private fun StatTile(modifier: Modifier, title: String, speed: String, total: String, icon: ImageVector, accent: Color) {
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
            if (isPinging) CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = CyanAccent)
            else Text(label, color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
    }
}
