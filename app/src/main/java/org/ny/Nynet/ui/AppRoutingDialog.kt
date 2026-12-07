package org.ny.Nynet.ui

import android.content.pm.ApplicationInfo
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.ny.Nynet.model.InstalledAppItem
import org.ny.Nynet.ui.theme.*

@Composable
fun AppRoutingDialog(
    selectedPackages: Set<String>,
    onTogglePackage: (String) -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var apps by remember { mutableStateOf<List<InstalledAppItem>>(emptyList()) }
    var search by remember { mutableStateOf("") }
    var showSystem by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            pm.getInstalledApplications(0)
                .filter { it.packageName != context.packageName }
                .map { info ->
                    val isSys = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                    val label = runCatching { pm.getApplicationLabel(info).toString() }.getOrDefault(info.packageName)
                    InstalledAppItem(info.packageName, label, isSys)
                }
                .sortedWith(compareByDescending<InstalledAppItem> { selectedPackages.contains(it.packageName) }.thenBy { it.appName.lowercase() })
        }
    }

    val filtered = remember(apps, search, showSystem) {
        apps.filter { (showSystem || !it.isSystem) && (search.isBlank() || it.appName.contains(search, true) || it.packageName.contains(search, true)) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        title = { Text("Select Apps (${selectedPackages.size})", color = TextPrimary) },
        text = {
            Column(modifier = Modifier.height(420.dp)) {
                OutlinedTextField(value = search, onValueChange = { search = it }, label = { Text("Search app or package") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = showSystem, onCheckedChange = { showSystem = it })
                        Text("System Apps", color = TextSecondary, fontSize = 12.sp)
                    }
                    TextButton(onClick = onClearAll) { Text("Clear", color = RoseError) }
                }
                LazyColumn(modifier = Modifier.weight(1f)) {
                    items(filtered, key = { it.packageName }) { app ->
                        val checked = selectedPackages.contains(app.packageName)
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { onTogglePackage(app.packageName) }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = checked, onCheckedChange = { onTogglePackage(app.packageName) })
                            Column(modifier = Modifier.weight(1f)) {
                                Text(app.appName, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(app.packageName, color = TextSecondary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { Button(onClick = onDismiss) { Text("Done") } }
    )
}
