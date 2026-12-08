package org.ny.Nynet.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.ny.Nynet.model.ServerConfig
import org.ny.Nynet.model.formatBytes
import org.ny.Nynet.ui.theme.*

@Composable
internal fun UsageTab(configs: List<ServerConfig>, onRequestReset: () -> Unit) {
    val totalAll = configs.sumOf { it.totalUsedBytes }
    val totalUp = configs.sumOf { it.uploadBytes }
    val totalDown = configs.sumOf { it.downloadBytes }
    val sorted = remember(configs) { configs.sortedByDescending { it.totalUsedBytes } }

    LazyColumn(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text("Usage", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                    Text("${configs.size} configured servers", fontSize = 12.sp, color = TextSecondary)
                }
                OutlinedButton(
                    onClick = onRequestReset,
                    enabled = totalAll > 0L,
                    border = BorderStroke(1.dp, if (totalAll > 0L) RoseError.copy(0.45f) else BorderSubtle)
                ) {
                    Icon(Icons.Rounded.DeleteSweep, null, tint = if (totalAll > 0L) RoseError else TextSecondary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Reset", color = if (totalAll > 0L) RoseError else TextSecondary, fontSize = 12.sp)
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = SurfaceCard), border = BorderStroke(1.dp, BorderSubtle)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("TOTAL TRAFFIC", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(formatBytes(totalAll), color = EmeraldPrimary, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(14.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        UsageMetricBox(Modifier.weight(1f), "Download", formatBytes(totalDown), Icons.Rounded.ArrowDownward, EmeraldPrimary)
                        UsageMetricBox(Modifier.weight(1f), "Upload", formatBytes(totalUp), Icons.Rounded.ArrowUpward, CyanAccent)
                    }
                }
            }
        }

        item {
            Text(
                "PER-SERVER BREAKDOWN",
                color = TextSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.8.sp,
                modifier = Modifier.padding(top = 4.dp, start = 2.dp)
            )
        }

        if (sorted.isEmpty()) {
            item {
                Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = SurfaceCard), border = BorderStroke(1.dp, BorderSubtle)) {
                    Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text("No traffic recorded yet", color = TextSecondary, fontSize = 13.sp)
                    }
                }
            }
        } else {
            items(sorted, key = { "u_${it.id}" }) { cfg ->
                val ratio by animateFloatAsState(
                    if (totalAll > 0L) (cfg.totalUsedBytes.toFloat() / totalAll.toFloat()).coerceIn(0f, 1f) else 0f,
                    tween(450), label = "u_ratio"
                )
                Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = SurfaceCard), border = BorderStroke(1.dp, BorderSubtle)) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Surface(shape = RoundedCornerShape(6.dp), color = EmeraldPrimary.copy(0.14f)) {
                                Text(cfg.protocol.label, color = EmeraldPrimary, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(cfg.name, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Spacer(Modifier.width(8.dp))
                            Text(formatBytes(cfg.totalUsedBytes), color = CyanAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(progress = { ratio }, modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)), color = EmeraldPrimary, trackColor = BgObsidian)
                        Spacer(Modifier.height(6.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("↓ ${formatBytes(cfg.downloadBytes)}", color = TextSecondary, fontSize = 11.sp)
                            Text("↑ ${formatBytes(cfg.uploadBytes)}", color = TextSecondary, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UsageMetricBox(modifier: Modifier, label: String, value: String, icon: ImageVector, accent: Color) {
    Surface(modifier = modifier, shape = RoundedCornerShape(12.dp), color = SurfaceElevated) {
        Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = RoundedCornerShape(8.dp), color = accent.copy(0.16f)) {
                Icon(icon, null, tint = accent, modifier = Modifier.padding(6.dp).size(15.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column {
                Text(label, color = TextSecondary, fontSize = 11.sp)
                Text(value, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
