package dev.bradonja.novacast.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/**
 * Colour roles. Values mirror replica/design/tokens.json, which is checked for WCAG contrast.
 * Components use roles only; no raw colours outside this file.
 */
@Immutable
data class NovaColors(
    val bg: Color,
    val surface: Color,
    val surfaceRaised: Color,
    val surfaceHigh: Color,
    val border: Color,
    val borderInput: Color,
    val text: Color,
    val textMuted: Color,
    val textFaint: Color,
    val accent: Color,
    val accentStrong: Color,
    val onAccent: Color,
    val accentContainer: Color,
    val onAccentContainer: Color,
    /** Reserved for "connected to a TV": the one colour that always means the cast link is live. */
    val ice: Color,
    val onIce: Color,
    val danger: Color,
    val success: Color,
    val warning: Color,
    val scrim: Color,
    val isDark: Boolean,
) {
    /** Text and icons on [scrim]; the scrim is dark in both themes. */
    val onScrim: Color get() = Color(0xFFF3F3F8)
    val accentGradient: Brush get() = Brush.linearGradient(listOf(accent, accentStrong))
    val artworkGradient: Brush get() = Brush.linearGradient(listOf(accentContainer, surfaceHigh))
}

val DarkNovaColors = NovaColors(
    bg = Color(0xFF0B0B10), surface = Color(0xFF14141C), surfaceRaised = Color(0xFF1C1C27), surfaceHigh = Color(0xFF262634),
    border = Color(0xFF2C2C3B), borderInput = Color(0xFF77778C),
    text = Color(0xFFF3F3F8), textMuted = Color(0xFFA9A9BD), textFaint = Color(0xFF8A8AA0),
    accent = Color(0xFFA594FF), accentStrong = Color(0xFF8B78FF), onAccent = Color(0xFF120E2B),
    accentContainer = Color(0xFF2A2450), onAccentContainer = Color(0xFFE4DEFF),
    ice = Color(0xFF8FDCFF), onIce = Color(0xFF06202C),
    danger = Color(0xFFFF7B88), success = Color(0xFF63D9A6), warning = Color(0xFFF6C56B),
    scrim = Color(0xCC050508), isDark = true,
)

val LightNovaColors = NovaColors(
    bg = Color(0xFFF6F6FA), surface = Color(0xFFFFFFFF), surfaceRaised = Color(0xFFEFEFF6), surfaceHigh = Color(0xFFE4E4EE),
    border = Color(0xFFDCDCE8), borderInput = Color(0xFF74748A),
    text = Color(0xFF14141C), textMuted = Color(0xFF55556A), textFaint = Color(0xFF6A6A80),
    accent = Color(0xFF5843D6), accentStrong = Color(0xFF4A36C4), onAccent = Color(0xFFFFFFFF),
    accentContainer = Color(0xFFE6E1FF), onAccentContainer = Color(0xFF241A6B),
    ice = Color(0xFF0B6E99), onIce = Color(0xFFFFFFFF),
    danger = Color(0xFFB3261E), success = Color(0xFF136C45), warning = Color(0xFF8A5A00),
    scrim = Color(0xB3101018), isDark = false,
)

/** 4-pt spacing scale. */
object Space {
    val xxs = 4.dp
    val xs = 8.dp
    val sm = 12.dp
    val md = 16.dp
    val lg = 20.dp
    val xl = 24.dp
    val xxl = 32.dp
    val xxxl = 48.dp

    /** Horizontal page margin. */
    val page = 20.dp
}

object Radius {
    val sm = RoundedCornerShape(10.dp)
    val md = RoundedCornerShape(16.dp)
    val lg = RoundedCornerShape(22.dp)
    val xl = RoundedCornerShape(28.dp)
    val pill = RoundedCornerShape(50)
    val sheet = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
}

object Size {
    /** Minimum touch target. */
    val touch = 48.dp
    val navBar = 64.dp
    val miniPlayer = 64.dp
}

object Motion {
    const val FAST = 120
    const val BASE = 220
    const val SLOW = 320
}

@Immutable
data class NovaType(
    val display: TextStyle,
    val headline: TextStyle,
    val title: TextStyle,
    val bodyStrong: TextStyle,
    val body: TextStyle,
    val label: TextStyle,
    val caption: TextStyle,
    val overline: TextStyle,
)

private val NovaTypography = NovaType(
    display = TextStyle(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.02).em),
    headline = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.015).em),
    title = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.01).em),
    bodyStrong = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    body = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Normal),
    label = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.005.em),
    caption = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.01.em),
    overline = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.09.em),
)

private val LocalNovaColors = staticCompositionLocalOf { DarkNovaColors }
private val LocalNovaType = staticCompositionLocalOf { NovaTypography }

object Nova {
    val colors: NovaColors @Composable @ReadOnlyComposable get() = LocalNovaColors.current
    val type: NovaType @Composable @ReadOnlyComposable get() = LocalNovaType.current
}

@Composable
fun NovaTheme(dark: Boolean = true, content: @Composable () -> Unit) {
    val c = if (dark) DarkNovaColors else LightNovaColors
    val scheme = if (dark) {
        darkColorScheme(
            primary = c.accent, onPrimary = c.onAccent, primaryContainer = c.accentContainer, onPrimaryContainer = c.onAccentContainer,
            secondary = c.ice, onSecondary = c.onIce, background = c.bg, onBackground = c.text,
            surface = c.surface, onSurface = c.text, surfaceVariant = c.surfaceRaised, onSurfaceVariant = c.textMuted,
            surfaceContainer = c.surfaceRaised, surfaceContainerHigh = c.surfaceHigh, surfaceContainerHighest = c.surfaceHigh,
            surfaceContainerLow = c.surface, surfaceContainerLowest = c.bg,
            outline = c.borderInput, outlineVariant = c.border, error = c.danger, onError = c.onAccent, scrim = c.scrim,
        )
    } else {
        lightColorScheme(
            primary = c.accent, onPrimary = c.onAccent, primaryContainer = c.accentContainer, onPrimaryContainer = c.onAccentContainer,
            secondary = c.ice, onSecondary = c.onIce, background = c.bg, onBackground = c.text,
            surface = c.surface, onSurface = c.text, surfaceVariant = c.surfaceRaised, onSurfaceVariant = c.textMuted,
            surfaceContainer = c.surfaceRaised, surfaceContainerHigh = c.surfaceHigh, surfaceContainerHighest = c.surfaceHigh,
            surfaceContainerLow = c.surface, surfaceContainerLowest = c.bg,
            outline = c.borderInput, outlineVariant = c.border, error = c.danger, onError = c.onAccent, scrim = c.scrim,
        )
    }
    val t = NovaTypography
    CompositionLocalProvider(LocalNovaColors provides c, LocalNovaType provides t) {
        MaterialTheme(
            colorScheme = scheme,
            typography = Typography(
                displaySmall = t.display, headlineSmall = t.headline, titleLarge = t.headline, titleMedium = t.title,
                titleSmall = t.bodyStrong, bodyLarge = t.body, bodyMedium = t.body, bodySmall = t.caption,
                labelLarge = t.label, labelMedium = t.label, labelSmall = t.caption,
            ),
            content = content,
        )
    }
}
