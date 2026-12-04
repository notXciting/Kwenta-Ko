package com.kwentako.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.kwentako.app.data.repository.ColorTheme

/**
 * The colours of one theme in one mode: a tinted page [background] with lighter [card]s on it.
 * Every slot is set (no Material defaults leak in), and every
 * text/background pair is at least 4.5:1 contrast (WCAG AA), checked for all themes in both modes.
 */
private data class Palette(
    val primary: Long, val onPrimary: Long, val primaryContainer: Long, val onPrimaryContainer: Long,
    val secondary: Long, val onSecondary: Long, val secondaryContainer: Long, val onSecondaryContainer: Long,
    val background: Long, val card: Long, val onBackground: Long, val surfaceVariant: Long, val onSurfaceVariant: Long,
    val outline: Long, val outlineVariant: Long,
    val error: Long, val onError: Long, val errorContainer: Long, val onErrorContainer: Long,
) {
    fun scheme(dark: Boolean): ColorScheme {
        val c = { v: Long -> Color(v) }
        return if (dark) darkColorScheme(
            primary = c(primary), onPrimary = c(onPrimary), primaryContainer = c(primaryContainer), onPrimaryContainer = c(onPrimaryContainer),
            secondary = c(secondary), onSecondary = c(onSecondary), secondaryContainer = c(secondaryContainer), onSecondaryContainer = c(onSecondaryContainer),
            tertiary = c(secondary), onTertiary = c(onSecondary), tertiaryContainer = c(secondaryContainer), onTertiaryContainer = c(onSecondaryContainer),
            background = c(background), onBackground = c(onBackground), surface = c(card), onSurface = c(onBackground),
            surfaceVariant = c(surfaceVariant), onSurfaceVariant = c(onSurfaceVariant), outline = c(outline), outlineVariant = c(outlineVariant),
            error = c(error), onError = c(onError), errorContainer = c(errorContainer), onErrorContainer = c(onErrorContainer),
            surfaceContainerLowest = c(card), surfaceContainerLow = c(card), surfaceContainer = c(card),
            surfaceContainerHigh = c(surfaceVariant), surfaceContainerHighest = c(surfaceVariant), surfaceBright = c(card),
        ) else lightColorScheme(
            primary = c(primary), onPrimary = c(onPrimary), primaryContainer = c(primaryContainer), onPrimaryContainer = c(onPrimaryContainer),
            secondary = c(secondary), onSecondary = c(onSecondary), secondaryContainer = c(secondaryContainer), onSecondaryContainer = c(onSecondaryContainer),
            tertiary = c(secondary), onTertiary = c(onSecondary), tertiaryContainer = c(secondaryContainer), onTertiaryContainer = c(onSecondaryContainer),
            background = c(background), onBackground = c(onBackground), surface = c(card), onSurface = c(onBackground),
            surfaceVariant = c(surfaceVariant), onSurfaceVariant = c(onSurfaceVariant), outline = c(outline), outlineVariant = c(outlineVariant),
            error = c(error), onError = c(onError), errorContainer = c(errorContainer), onErrorContainer = c(onErrorContainer),
            surfaceContainerLowest = c(card), surfaceContainerLow = c(card), surfaceContainer = c(card),
            surfaceContainerHigh = c(surfaceVariant), surfaceContainerHighest = c(surfaceVariant), surfaceBright = c(card),
        )
    }
}

private const val RED_LIGHT = 0xFFB3261E
private const val RED_LIGHT_CONTAINER = 0xFFF9DEDC
private const val RED_LIGHT_ON_CONTAINER = 0xFF410E0B
private const val RED_DARK = 0xFFFFB4AB
private const val RED_DARK_CONTAINER = 0xFF8C1D18

/** Palay Green (default): green for money and growth, warm amber accent, cream background. */
private val PalayLight = Palette(
    0xFF2E7D32, 0xFFFFFFFF, 0xFFC8E6C9, 0xFF1B5E20,
    0xFF8A5A00, 0xFFFFFFFF, 0xFFFFE9B8, 0xFF3D2A00,
    0xFFF6F1E6, 0xFFFFFFFF, 0xFF1C1B17, 0xFFEDE6D6, 0xFF4A4639, 0xFF7B7768, 0xFFD3CCBC,
    RED_LIGHT, 0xFFFFFFFF, RED_LIGHT_CONTAINER, RED_LIGHT_ON_CONTAINER,
)
private val PalayDark = Palette(
    0xFFA5D6A7, 0xFF00390A, 0xFF1B5E20, 0xFFC8E6C9,
    0xFFFFD98A, 0xFF3D2A00, 0xFF5A4300, 0xFFFFE9B8,
    0xFF0F1610, 0xFF1A241B, 0xFFE3E8E0, 0xFF2A332B, 0xFFC3CBC1, 0xFF8D958B, 0xFF424B42,
    RED_DARK, 0xFF690005, RED_DARK_CONTAINER, RED_LIGHT_CONTAINER,
)

/** Bigas Gold: rice-straw gold with a brown accent, like the store's sacks. */
private val BigasLight = Palette(
    0xFF7A5900, 0xFFFFFFFF, 0xFFFFE08F, 0xFF261A00,
    0xFF7B4F2C, 0xFFFFFFFF, 0xFFF5DCC6, 0xFF2E1A0B,
    0xFFF7F0E2, 0xFFFFFFFF, 0xFF1F1B13, 0xFFEFE3CC, 0xFF4D4536, 0xFF7F7563, 0xFFD6C9B1,
    RED_LIGHT, 0xFFFFFFFF, RED_LIGHT_CONTAINER, RED_LIGHT_ON_CONTAINER,
)
private val BigasDark = Palette(
    0xFFF2C14E, 0xFF3F2E00, 0xFF5C4300, 0xFFFFE08F,
    0xFFE8BD9A, 0xFF462A12, 0xFF5E3F24, 0xFFF5DCC6,
    0xFF15110A, 0xFF221C13, 0xFFECE1CF, 0xFF352E22, 0xFFD2C5AE, 0xFF9A8F7B, 0xFF4D4536,
    RED_DARK, 0xFF690005, RED_DARK_CONTAINER, RED_LIGHT_CONTAINER,
)

/** Dagat Blue: calm ocean blue with a coral accent. */
private val DagatLight = Palette(
    0xFF1B5E9A, 0xFFFFFFFF, 0xFFD3E4FF, 0xFF001C38,
    0xFFA63D25, 0xFFFFFFFF, 0xFFFFDAD1, 0xFF3D0700,
    0xFFEEF3F9, 0xFFFFFFFF, 0xFF181C22, 0xFFDFE3EC, 0xFF42474F, 0xFF727780, 0xFFC2C7D0,
    RED_LIGHT, 0xFFFFFFFF, RED_LIGHT_CONTAINER, RED_LIGHT_ON_CONTAINER,
)
private val DagatDark = Palette(
    0xFFA3C9FF, 0xFF00315C, 0xFF004881, 0xFFD3E4FF,
    0xFFFFB4A1, 0xFF5F1504, 0xFF7F2B17, 0xFFFFDAD1,
    0xFF0E1216, 0xFF1A2027, 0xFFE0E2E8, 0xFF2B3139, 0xFFC2C7D0, 0xFF8C9199, 0xFF42474F,
    RED_DARK, 0xFF690005, RED_DARK_CONTAINER, RED_LIGHT_CONTAINER,
)

/** Ube Purple: soft ube with a gold accent. */
private val UbeLight = Palette(
    0xFF6B3FA0, 0xFFFFFFFF, 0xFFEEDCFF, 0xFF26004D,
    0xFF7C5800, 0xFFFFFFFF, 0xFFFFDEA4, 0xFF271900,
    0xFFF6F0F8, 0xFFFFFFFF, 0xFF1D1A20, 0xFFE9DFEB, 0xFF4A454E, 0xFF7B757F, 0xFFCCC4CE,
    RED_LIGHT, 0xFFFFFFFF, RED_LIGHT_CONTAINER, RED_LIGHT_ON_CONTAINER,
)
private val UbeDark = Palette(
    0xFFD7BAFF, 0xFF3E0B71, 0xFF552A88, 0xFFEEDCFF,
    0xFFF5BE48, 0xFF412D00, 0xFF5E4200, 0xFFFFDEA4,
    0xFF131016, 0xFF201B24, 0xFFE8E0E8, 0xFF332D38, 0xFFCDC3D0, 0xFF968E99, 0xFF4A454E,
    RED_DARK, 0xFF690005, RED_DARK_CONTAINER, RED_LIGHT_CONTAINER,
)

/** High Contrast: pure black and white with bold navy/yellow, for tired eyes and bright sunlight. */
private val HighContrastLight = Palette(
    0xFF002D72, 0xFFFFFFFF, 0xFF002D72, 0xFFFFFFFF,
    0xFFFFD400, 0xFF000000, 0xFFFFD400, 0xFF000000,
    0xFFEDEDED, 0xFFFFFFFF, 0xFF000000, 0xFFDEDEDE, 0xFF000000, 0xFF000000, 0xFF5C5C5C,
    0xFFA30000, 0xFFFFFFFF, 0xFFA30000, 0xFFFFFFFF,
)
private val HighContrastDark = Palette(
    0xFFFFD400, 0xFF000000, 0xFFFFD400, 0xFF000000,
    0xFF8CC4FF, 0xFF000000, 0xFF8CC4FF, 0xFF000000,
    0xFF000000, 0xFF161616, 0xFFFFFFFF, 0xFF262626, 0xFFFFFFFF, 0xFFFFFFFF, 0xFFA0A0A0,
    0xFFFF8A80, 0xFF000000, 0xFFFF8A80, 0xFF000000,
)

private fun ColorTheme.palette(dark: Boolean): Palette = when (this) {
    ColorTheme.PALAY -> if (dark) PalayDark else PalayLight
    ColorTheme.BIGAS -> if (dark) BigasDark else BigasLight
    ColorTheme.DAGAT -> if (dark) DagatDark else DagatLight
    ColorTheme.UBE -> if (dark) UbeDark else UbeLight
    ColorTheme.HIGH_CONTRAST -> if (dark) HighContrastDark else HighContrastLight
}

/** Soft, friendly corners: cards 22dp, buttons and fields 16dp. */
val KwentaKoShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/** The full colour scheme of [theme], for previews such as the theme picker swatches. */
fun colorSchemeFor(theme: ColorTheme, dark: Boolean): ColorScheme = theme.palette(dark).scheme(dark)

/**
 * Bigger-than-default type scale: body text starts at 18sp because the main user reads
 * best with large text. [scale] grows everything further when "Large text" is ON.
 */
private fun kwentaKoTypography(scale: Float): Typography {
    fun style(size: Int, weight: FontWeight = FontWeight.Normal) =
        TextStyle(fontSize = (size * scale).sp, lineHeight = (size * scale * 1.3f).sp, fontWeight = weight)
    return Typography(
        displaySmall = style(36, FontWeight.Bold),
        headlineLarge = style(32, FontWeight.Bold),
        headlineMedium = style(28, FontWeight.Bold),
        headlineSmall = style(24, FontWeight.SemiBold),
        titleLarge = style(22, FontWeight.SemiBold),
        titleMedium = style(20, FontWeight.Medium),
        titleSmall = style(18, FontWeight.Medium),
        bodyLarge = style(18),
        bodyMedium = style(17),
        bodySmall = style(15),
        labelLarge = style(18, FontWeight.SemiBold),
        labelMedium = style(16, FontWeight.Medium),
        labelSmall = style(14, FontWeight.Medium),
    )
}

@Composable
fun KwentaKoTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    largeText: Boolean = false,
    colorTheme: ColorTheme = ColorTheme.PALAY,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = colorSchemeFor(colorTheme, darkTheme),
        typography = kwentaKoTypography(if (largeText) 1.2f else 1f),
        shapes = KwentaKoShapes,
        content = content,
    )
}
