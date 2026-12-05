package cz.kapyhub.traxvault.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val ObsidianBg = Color(0xFF0A0A0A)
val ObsidianSurface = Color(0xFF141414)
val ObsidianCard = Color(0xFF1A1A1A)
val ObsidianBorder = Color(0xFF262626)
val EmeraldPrimary = Color(0xFF10B981)
val EmeraldBright = Color(0xFF34D399)
val EmeraldDark = Color(0xFF064E3B)
val EmeraldSurfaceTint = Color(0xFF0C1F1A)
val AmberAccent = Color(0xFFF59E0B)
val RoseError = Color(0xFFF43F5E)
val TextPrimary = Color(0xFFF5F5F5)
val TextSecondary = Color(0xFFA3A3A3)
val TextMuted = Color(0xFF737373)

private val TraxDarkColorScheme = darkColorScheme(
    primary = EmeraldPrimary,
    onPrimary = Color(0xFF042F2E),
    primaryContainer = EmeraldDark,
    onPrimaryContainer = EmeraldBright,
    secondary = Color(0xFF2DD4BF),
    onSecondary = Color(0xFF042F2E),
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = ObsidianSurface,
    onSurface = TextPrimary,
    surfaceVariant = ObsidianCard,
    onSurfaceVariant = TextSecondary,
    outline = ObsidianBorder,
    error = RoseError,
    onError = Color.White
)

@Composable
fun TraxVaultTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = TraxDarkColorScheme,
        content = content
    )
}
