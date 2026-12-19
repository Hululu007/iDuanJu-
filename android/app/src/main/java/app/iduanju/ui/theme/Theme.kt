package app.iduanju.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Pixel-matched to iOS STVTheme (Theme.swift) and desktop/lib/theme/idj_theme.dart.
 * Slate Marquee × Acid Lime design system (see DESIGN.md).
 */
@androidx.compose.runtime.Immutable
data class IdjColors(
    val dark: Boolean,
    val bg: Color,
    val surface: Color,
    val elevated: Color,
    val text: Color,
    val secondary: Color,
    val accent: Color,
    val accentWarm: Color,
    val tertiary: Color,
    val glass: Color,
    val glassBorder: Color,
    val hairline: Color,
    val accentSoft: Color,
    val accentLine: Color,
    val onAccent: Color,
    val warmSoft: Color,
    val ok: Color,
    val okSoft: Color,
    val card: Color,
    val cardBorder: Color,
    val thumb: Color,
    val bar: Color,
    val sheet: Color,
    val rail: Color,
    val gold: Color,
    val silver: Color,
    val bronze: Color,
    val pin: Color,
    val dim: Color,
    val shadowSoft: Color,
    val shadowThumb: Color,
    val barShadow: Color,
    val ambientWarm: List<Color>,
    val ambientCool: List<Color>,
    /** Destructive actions, failures and the LIVE dot. */
    val danger: Color,
    val dangerSoft: Color,
    /** Coral-pink heart for favorited dramas (iOS STVTheme.favorite). */
    val favorite: Color,
    /** Header chrome band behind status bar & segment track (DESIGN.md). */
    val chrome: Color = if (dark) Color(0xFF0B0E11) else Color(0xFFF6F8FA),
    /** Active segment / meta pill fill (DESIGN.md). */
    val pill: Color = if (dark) Color(0xFF445566) else Color(0xFFC9D3DD),
    /** Highest-contrast display ink for wordmarks, titles & stat figures (DESIGN.md). */
    val ink: Color = if (dark) Color(0xFFFFFFFF) else Color(0xFF14181C),
) {
    fun rankColor(r: Int): Color = when (r) { 1 -> gold; 2 -> silver; 3 -> bronze; else -> tertiary }
}

private val Dark = IdjColors(
    dark = true,
    bg = Color(0xFF14181C),
    surface = Color(0xFF1C2228),
    elevated = Color(0xFF242C35),
    text = Color(0xFFD8E0E8),
    secondary = Color(0xFF99AABB),
    accent = Color(0xFFC8F542),
    accentWarm = Color(0xFFF2B55C),
    tertiary = Color(0xFF6D8399),
    glass = Color(0x14FFFFFF),
    glassBorder = Color(0x1FFFFFFF),
    hairline = Color(0xFF2C3440),
    accentSoft = Color(0x24C8F542),
    accentLine = Color(0x70C8F542),
    onAccent = Color(0xFF0B0E11),
    warmSoft = Color(0x24F2B55C),
    ok = Color(0xFF5FD08A),
    okSoft = Color(0x245FD08A),
    card = Color(0xFF1C2228),
    cardBorder = Color(0xFF2C3440),
    thumb = Color(0xFF445566),
    bar = Color(0xEB101418),
    sheet = Color(0xFF14181C),
    rail = Color(0xFF0B0E11),
    gold = Color(0xFFFFC740),
    silver = Color(0xFFC7D1E6),
    bronze = Color(0xFFDB8C52),
    pin = Color(0xEB0B0E11),
    dim = Color(0x8F000000),
    shadowSoft = Color(0x00000000),
    shadowThumb = Color(0x00000000),
    barShadow = Color(0x57000000),
    ambientWarm = listOf(Color(0x1AC8F542), Color(0x08445566)),
    ambientCool = listOf(Color(0x14445566), Color(0x081C2228)),
    danger = Color(0xFFFF6B6B),
    dangerSoft = Color(0x29FF6B6B),
    favorite = Color(0xFFFF5FA8),
    chrome = Color(0xFF0B0E11),
    pill = Color(0xFF445566),
    ink = Color(0xFFFFFFFF),
)

private val Light = IdjColors(
    dark = false,
    bg = Color(0xFFFFFFFF),
    surface = Color(0xFFEEF1F4),
    elevated = Color(0xFFE4E9EE),
    text = Color(0xFF2C3440),
    secondary = Color(0xFF556677),
    accent = Color(0xFF4F6B00),
    accentWarm = Color(0xFFD58514),
    tertiary = Color(0xFF738496),
    glass = Color(0x0E14181C),
    glassBorder = Color(0x1C14181C),
    hairline = Color(0xFFDDE3E9),
    accentSoft = Color(0x1C4F6B00),
    accentLine = Color(0x5C4F6B00),
    onAccent = Color(0xFFFFFFFF),
    warmSoft = Color(0x1FD58514),
    ok = Color(0xFF1E9E57),
    okSoft = Color(0x1F1E9E57),
    card = Color(0xFFFFFFFF),
    cardBorder = Color(0xFFDDE3E9),
    thumb = Color(0xFFC9D3DD),
    bar = Color(0xF0F0F3F6),
    sheet = Color(0xFFFFFFFF),
    rail = Color(0xFFF6F8FA),
    gold = Color(0xFFDB9A00),
    silver = Color(0xFF8793AD),
    bronze = Color(0xFFC5733A),
    pin = Color(0xF0F6F8FA),
    dim = Color(0x5714181C),
    shadowSoft = Color(0x0F14181C),
    shadowThumb = Color(0x1A14181C),
    barShadow = Color(0x1A14181C),
    ambientWarm = listOf(Color(0x124F6B00), Color(0x08C9D3DD)),
    ambientCool = listOf(Color(0x0FC9D3DD), Color(0x06EEF1F4)),
    danger = Color(0xFFD93A3A),
    dangerSoft = Color(0x1AD93A3A),
    favorite = Color(0xFFE03E82),
    chrome = Color(0xFFF6F8FA),
    pill = Color(0xFFC9D3DD),
    ink = Color(0xFF14181C),
)

val LocalIdjColors = staticCompositionLocalOf { Dark }

/** The player, image viewer and readers stay dark: wrap them in `IdjTheme(dark = true)`. */
@Composable
fun IdjTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = if (dark) Dark else Light
    val scheme = if (dark) darkColorScheme(
        primary = colors.accent, onPrimary = colors.onAccent, background = colors.bg,
        surface = colors.surface, onBackground = colors.text, onSurface = colors.text,
        secondary = colors.secondary, error = colors.danger, surfaceContainer = colors.sheet, surfaceContainerLow = colors.sheet,
        surfaceContainerHigh = colors.sheet, outline = colors.glassBorder, outlineVariant = colors.hairline,
    ) else lightColorScheme(
        primary = colors.accent, onPrimary = colors.onAccent, background = colors.bg,
        surface = colors.surface, onBackground = colors.text, onSurface = colors.text,
        secondary = colors.secondary, error = colors.danger, surfaceContainer = colors.sheet, surfaceContainerLow = colors.sheet,
        surfaceContainerHigh = colors.sheet, outline = colors.glassBorder, outlineVariant = colors.hairline,
    )
    CompositionLocalProvider(LocalIdjColors provides colors) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

val IdjThemeColors: IdjColors
    @Composable get() = LocalIdjColors.current

/** The player always renders on black with the dark palette (spec `.pl`), whatever the app theme is. */
val IdjDarkColors: IdjColors get() = Dark
