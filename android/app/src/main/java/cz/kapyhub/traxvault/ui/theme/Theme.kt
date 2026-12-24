package cz.kapyhub.traxvault.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

data class ThemeAccentOption(
    val id: String,
    val label: String,
    val primary: Color,
    val bright: Color,
    val dark: Color,
    val deepTint: Color,
    val secondary: Color
)

data class ThemeSurfaceOption(
    val id: String,
    val label: String,
    val bg: Color,
    val surface: Color,
    val card: Color,
    val border: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color
)

data class ThemeBundleOption(
    val id: String,
    val label: String,
    val surfaceId: String,
    val accentId: String
)

data class TraxThemePalette(
    val bg: Color,
    val surface: Color,
    val card: Color,
    val border: Color,
    val accentPrimary: Color,
    val accentBright: Color,
    val accentDark: Color,
    val accentSecondary: Color,
    val surfaceTint: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color
)

val THEME_ACCENTS: List<ThemeAccentOption> = listOf(
    ThemeAccentOption("emerald", "Emerald", Color(0xFF10B981), Color(0xFF34D399), Color(0xFF064E3B), Color(0xFF022C22), Color(0xFF2DD4BF)),
    ThemeAccentOption("cyan", "Cyan", Color(0xFF06B6D4), Color(0xFF22D3EE), Color(0xFF164E63), Color(0xFF083344), Color(0xFF38BDF8)),
    ThemeAccentOption("violet", "Violet", Color(0xFF8B5CF6), Color(0xFFA78BFA), Color(0xFF4C1D95), Color(0xFF2E1065), Color(0xFFE879F9)),
    ThemeAccentOption("rose", "Rose", Color(0xFFF43F5E), Color(0xFFFB7185), Color(0xFF881337), Color(0xFF4C0519), Color(0xFFF472B6)),
    ThemeAccentOption("amber", "Amber", Color(0xFFF59E0B), Color(0xFFFBBF24), Color(0xFF78350F), Color(0xFF451A03), Color(0xFFFB923C)),
    ThemeAccentOption("blue", "Blue", Color(0xFF3B82F6), Color(0xFF60A5FA), Color(0xFF1E3A8A), Color(0xFF172554), Color(0xFF818CF8)),
    ThemeAccentOption("mono", "Monochrome", Color(0xFFD4D4D4), Color(0xFFE5E5E5), Color(0xFF404040), Color(0xFF262626), Color(0xFFA3A3A3)),
    ThemeAccentOption("tokyonight", "Tokyo Blue", Color(0xFF5A87E8), Color(0xFF7AA2F7), Color(0xFF1F336B), Color(0xFF152145), Color(0xFFBB9AF7)),
    ThemeAccentOption("mauve", "Catppuccin Mauve", Color(0xFFB487EE), Color(0xFFCBA6F7), Color(0xFF492D75), Color(0xFF291A45), Color(0xFFF5C2E7)),
    ThemeAccentOption("dracula", "Dracula Purple", Color(0xFFA472F2), Color(0xFFBD93F9), Color(0xFF422473), Color(0xFF271545), Color(0xFFFF79C6)),
    ThemeAccentOption("frost", "Nord Frost", Color(0xFF6CA9BC), Color(0xFF88C0D0), Color(0xFF2A4854), Color(0xFF1A2D36), Color(0xFF81A1C1)),
    ThemeAccentOption("gruvbox", "Gruvbox Gold", Color(0xFFE5A41E), Color(0xFFFABD2F), Color(0xFF5E3D08), Color(0xFF382305), Color(0xFFFE8019)),
    ThemeAccentOption("rosepine", "Rosé Pine", Color(0xFFD99E9B), Color(0xFFEBBCBA), Color(0xFF5C3634), Color(0xFF382020), Color(0xFFC4A7E7))
)

val THEME_SURFACES: List<ThemeSurfaceOption> = listOf(
    ThemeSurfaceOption("obsidian", "Obsidian", Color(0xFF0A0A0A), Color(0xFF141414), Color(0xFF1A1A1A), Color(0xFF262626), Color(0xFFF5F5F5), Color(0xFFA3A3A3), Color(0xFF737373)),
    ThemeSurfaceOption("oled", "OLED Black", Color(0xFF000000), Color(0xFF0A0A0A), Color(0xFF0F0F0F), Color(0xFF1F1F1F), Color(0xFFFAFAFA), Color(0xFF999999), Color(0xFF666666)),
    ThemeSurfaceOption("midnight", "Midnight Slate", Color(0xFF070B14), Color(0xFF0F172A), Color(0xFF162033), Color(0xFF1E293B), Color(0xFFF1F5F9), Color(0xFF94A3B8), Color(0xFF64748B)),
    ThemeSurfaceOption("charcoal", "Warm Charcoal", Color(0xFF110F0D), Color(0xFF1C1917), Color(0xFF23201D), Color(0xFF292524), Color(0xFFF5F5F4), Color(0xFFA8A29E), Color(0xFF78716C)),
    ThemeSurfaceOption("tokyonight", "Tokyo Night", Color(0xFF13141C), Color(0xFF1A1B26), Color(0xFF1F2233), Color(0xFF24283B), Color(0xFFDCE3FF), Color(0xFF787C99), Color(0xFF565F89)),
    ThemeSurfaceOption("catppuccin", "Catppuccin Mocha", Color(0xFF11111B), Color(0xFF1E1E2E), Color(0xFF242537), Color(0xFF313244), Color(0xFFE2E8FF), Color(0xFFA6ADC8), Color(0xFF7F849C)),
    ThemeSurfaceOption("dracula", "Dracula", Color(0xFF191A21), Color(0xFF282A36), Color(0xFF2E303E), Color(0xFF343746), Color(0xFFF8F8F2), Color(0xFF9CA2C2), Color(0xFF6272A4)),
    ThemeSurfaceOption("nord", "Nord", Color(0xFF20252E), Color(0xFF2E3440), Color(0xFF353C4A), Color(0xFF3B4252), Color(0xFFECEFF4), Color(0xFF9AA5B8), Color(0xFF6B778D)),
    ThemeSurfaceOption("gruvbox", "Gruvbox Dark", Color(0xFF1D2021), Color(0xFF282828), Color(0xFF32302F), Color(0xFF3C3836), Color(0xFFFBF1C7), Color(0xFFA89984), Color(0xFF7C6F64)),
    ThemeSurfaceOption("rosepine", "Rosé Pine", Color(0xFF14121D), Color(0xFF1F1D2E), Color(0xFF232036), Color(0xFF26233A), Color(0xFFF0EEFC), Color(0xFF908CAA), Color(0xFF6E6A86)),
    ThemeSurfaceOption("kanagawa", "Kanagawa", Color(0xFF16161D), Color(0xFF1F1F28), Color(0xFF252530), Color(0xFF2A2A37), Color(0xFFEAE5CC), Color(0xFF9E9B84), Color(0xFF727169))
)

val THEME_BUNDLES: List<ThemeBundleOption> = listOf(
    ThemeBundleOption("default", "Trax Default", "obsidian", "emerald"),
    ThemeBundleOption("tokyonight", "Tokyo Night", "tokyonight", "tokyonight"),
    ThemeBundleOption("catppuccin", "Catppuccin Mocha", "catppuccin", "mauve"),
    ThemeBundleOption("dracula", "Dracula", "dracula", "dracula"),
    ThemeBundleOption("nord", "Nord", "nord", "frost"),
    ThemeBundleOption("gruvbox", "Gruvbox", "gruvbox", "gruvbox"),
    ThemeBundleOption("rosepine", "Rosé Pine", "rosepine", "rosepine"),
    ThemeBundleOption("kanagawa", "Kanagawa", "kanagawa", "amber")
)

fun resolveThemePalette(surfaceId: String, accentId: String): TraxThemePalette {
    val surface = THEME_SURFACES.firstOrNull { it.id == surfaceId } ?: THEME_SURFACES.first()
    val accent = THEME_ACCENTS.firstOrNull { it.id == accentId } ?: THEME_ACCENTS.first()
    val tint = lerp(surface.bg, accent.deepTint, 0.45f)
    return TraxThemePalette(
        bg = surface.bg,
        surface = surface.surface,
        card = surface.card,
        border = surface.border,
        accentPrimary = accent.primary,
        accentBright = accent.bright,
        accentDark = accent.dark,
        accentSecondary = accent.secondary,
        surfaceTint = tint,
        textPrimary = surface.textPrimary,
        textSecondary = surface.textSecondary,
        textMuted = surface.textMuted
    )
}

internal var currentThemePalette by mutableStateOf(resolveThemePalette("obsidian", "emerald"))

val ObsidianBg: Color get() = currentThemePalette.bg
val ObsidianSurface: Color get() = currentThemePalette.surface
val ObsidianCard: Color get() = currentThemePalette.card
val ObsidianBorder: Color get() = currentThemePalette.border
val EmeraldPrimary: Color get() = currentThemePalette.accentPrimary
val EmeraldBright: Color get() = currentThemePalette.accentBright
val EmeraldDark: Color get() = currentThemePalette.accentDark
val EmeraldSurfaceTint: Color get() = currentThemePalette.surfaceTint
val AmberAccent = Color(0xFFF59E0B)
val RoseError = Color(0xFFF43F5E)
val TextPrimary: Color get() = currentThemePalette.textPrimary
val TextSecondary: Color get() = currentThemePalette.textSecondary
val TextMuted: Color get() = currentThemePalette.textMuted

@Composable
fun TraxVaultTheme(
    surfaceId: String = "obsidian",
    accentId: String = "emerald",
    content: @Composable () -> Unit
) {
    val palette = resolveThemePalette(surfaceId, accentId)
    if (currentThemePalette != palette) {
        currentThemePalette = palette
    }

    val colorScheme = darkColorScheme(
        primary = palette.accentPrimary,
        onPrimary = palette.bg,
        primaryContainer = palette.accentDark,
        onPrimaryContainer = palette.accentBright,
        secondary = palette.accentSecondary,
        onSecondary = palette.bg,
        background = palette.bg,
        onBackground = palette.textPrimary,
        surface = palette.surface,
        onSurface = palette.textPrimary,
        surfaceVariant = palette.card,
        onSurfaceVariant = palette.textSecondary,
        outline = palette.border,
        error = RoseError,
        onError = Color.White
    )

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
