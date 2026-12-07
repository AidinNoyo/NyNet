package org.ny.Nynet.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BgObsidian = Color(0xFF090D16)
val SurfaceCard = Color(0xFF121927)
val SurfaceElevated = Color(0xFF1A2336)
val EmeraldPrimary = Color(0xFF00E5A3)
val CyanAccent = Color(0xFF38BDF8)
val AmberWarn = Color(0xFFF59E0B)
val RoseError = Color(0xFFF43F5E)
val TextPrimary = Color(0xFFF1F5F9)
val TextSecondary = Color(0xFF94A3B8)
val BorderSubtle = Color(0xFF233047)

private val NyNetColorScheme = darkColorScheme(
    primary = EmeraldPrimary,
    onPrimary = Color(0xFF032118),
    secondary = CyanAccent,
    background = BgObsidian,
    surface = SurfaceCard,
    surfaceVariant = SurfaceElevated,
    onBackground = TextPrimary,
    onSurface = TextPrimary,
    onSurfaceVariant = TextSecondary,
    outline = BorderSubtle,
    error = RoseError
)

@Composable
fun NyNetTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = NyNetColorScheme,
        content = content
    )
}
