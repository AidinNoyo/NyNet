package org.ny.Nynet.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.ny.Nynet.ui.theme.*

@Composable
internal fun ConfirmDeleteDialog(title: String, message: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = SurfaceCard,
        title = { Text(title, color = TextPrimary) }, text = { Text(message, color = TextSecondary) },
        confirmButton = { Button(onClick = onConfirm, colors = ButtonDefaults.buttonColors(containerColor = RoseError)) { Text("Confirm") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextSecondary) } }
    )
}

@Composable
internal fun ConfigJsonPreviewDialog(configName: String, json: String, onCopy: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = SurfaceCard,
        title = { Text("Xray JSON • $configName", color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = { Box(modifier = Modifier.height(340.dp).verticalScroll(rememberScrollState())) { Text(json, color = CyanAccent, fontSize = 11.sp, fontFamily = FontFamily.Monospace) } },
        confirmButton = { Button(onClick = onCopy) { Text("Copy") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
internal fun ImportDialog(onDismiss: () -> Unit, onImport: (String, String) -> Unit) {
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

internal fun copyToClipboard(context: Context, text: String, toast: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("NyNet", text))
    Toast.makeText(context, toast, Toast.LENGTH_SHORT).show()
}
