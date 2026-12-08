package org.ny.Nynet.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.ny.Nynet.ui.theme.*

@Composable
internal fun ConfirmDeleteDialog(title: String, message: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = SurfaceCard, shape = RoundedCornerShape(24.dp),
        title = { Text(title, color = TextPrimary) }, text = { Text(message, color = TextSecondary) },
        confirmButton = { Button(onClick = onConfirm, colors = ButtonDefaults.buttonColors(containerColor = RoseError)) { Text("Delete") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextSecondary) } }
    )
}

@Composable
internal fun ConfigJsonPreviewDialog(configName: String, json: String, onCopy: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = SurfaceCard, shape = RoundedCornerShape(24.dp),
        title = { Text("Xray JSON • $configName", color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = { Box(modifier = Modifier.height(340.dp).verticalScroll(rememberScrollState())) { Text(json, color = CyanAccent, fontSize = 11.sp, fontFamily = FontFamily.Monospace) } },
        confirmButton = { Button(onClick = onCopy) { Text("Copy") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

internal fun copyToClipboard(context: Context, text: String, toast: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("NyNet", text))
    Toast.makeText(context, toast, Toast.LENGTH_SHORT).show()
}

internal fun shareText(context: Context, text: String, title: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, title)
        putExtra(Intent.EXTRA_TEXT, text)
    }
    val chooser = Intent.createChooser(send, title).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
    runCatching { context.startActivity(chooser) }
        .onFailure { Toast.makeText(context, "Nothing to share with", Toast.LENGTH_SHORT).show() }
}
