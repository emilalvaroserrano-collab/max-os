package com.maxos.app.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.maxos.app.R

/** One set of colors. Dark is the original calm space; light follows a phone set to light. */
private class Palette(
    val ink: Color,
    val surface: Color,
    val menu: Color,
    val hairline: Color,
    val text: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val ember: Color,
    val amber: Color,
    val rose: Color,
    val magenta: Color,
    val violet: Color,
    val error: Color,
    val highest: Color,
    val tint: Color,
    val outline: Color
)

private val DARK = Palette(
    ink = Color(0xFF0B0C0E),
    surface = Color(0xFF15171B),
    menu = Color(0xFF1C1F24),
    hairline = Color(0x1FF3EFE9),
    text = Color(0xFFF3EFE9),
    textSecondary = Color(0xFFB0AAA2),
    textTertiary = Color(0xFF8C867F),
    ember = Color(0xFFFF8A3D),
    amber = Color(0xFFFFC48A),
    rose = Color(0xFFE2557A),
    magenta = Color(0xFFD9468F),
    violet = Color(0xFF8A3FA0),
    error = Color(0xFFFF8A8A),
    highest = Color(0xFF2A2E35),
    tint = Color(0xFF3A2A1E),
    outline = Color(0xFF5A5650)
)

private val LIGHT = Palette(
    ink = Color(0xFFFAF7F2),
    surface = Color(0xFFFFFFFF),
    menu = Color(0xFFF1ECE5),
    hairline = Color(0x1F0B0C0E),
    text = Color(0xFF17191C),
    textSecondary = Color(0xFF4F4A43),
    textTertiary = Color(0xFF6B655D),
    ember = Color(0xFFB54F0C),
    amber = Color(0xFF8A540F),
    rose = Color(0xFFB83A5E),
    magenta = Color(0xFFA82C68),
    violet = Color(0xFF6F2E85),
    error = Color(0xFFB3261E),
    highest = Color(0xFFE7E1D8),
    tint = Color(0xFFFBE3D0),
    outline = Color(0xFF9B948A)
)

/** Chosen once when a screen is created; Android recreates it when the system theme changes. */
object MaxColors {
    private var palette = DARK
    var light = false
        private set

    fun use(light: Boolean) {
        this.light = light
        palette = if (light) LIGHT else DARK
    }

    val ink get() = palette.ink
    val surface get() = palette.surface
    val menu get() = palette.menu
    val hairline get() = palette.hairline
    val text get() = palette.text
    val textSecondary get() = palette.textSecondary
    val textTertiary get() = palette.textTertiary
    val ember get() = palette.ember
    val amber get() = palette.amber
    val rose get() = palette.rose
    val magenta get() = palette.magenta
    val violet get() = palette.violet
    val error get() = palette.error
    val highest get() = palette.highest
    val tint get() = palette.tint
    val outline get() = palette.outline
}

@OptIn(ExperimentalTextApi::class)
private fun family(res: Int, vararg weights: Int) = FontFamily(
    weights.map { Font(res, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) }
)

val SpaceGrotesk = family(R.font.space_grotesk, 500, 600)
val Inter = family(R.font.inter, 400, 500, 600)
val JetBrainsMono = family(R.font.jetbrains_mono, 400)

private fun display(size: Int) = TextStyle(fontFamily = SpaceGrotesk, fontWeight = FontWeight.SemiBold, fontSize = size.sp, lineHeight = (size * 1.2f).sp, letterSpacing = (-0.01).em)
private fun body(size: Int, weight: Int = 400) = TextStyle(fontFamily = Inter, fontWeight = FontWeight(weight), fontSize = size.sp, lineHeight = (size * 1.45f).sp)

private val TYPE = Typography(
    displaySmall = display(34),
    headlineMedium = display(28),
    headlineSmall = display(24),
    titleLarge = display(20),
    titleMedium = body(16, 600),
    titleSmall = body(14, 600),
    bodyLarge = body(16),
    bodyMedium = body(14),
    bodySmall = body(13),
    labelLarge = body(14, 600),
    labelMedium = body(12, 500),
    labelSmall = body(11, 600).copy(letterSpacing = 0.08.em)
)

private fun colors(): ColorScheme {
    val base = if (MaxColors.light) lightColorScheme() else darkColorScheme()
    return base.copy(
        primary = MaxColors.ember,
        onPrimary = MaxColors.ink,
        secondary = MaxColors.amber,
        onSecondary = MaxColors.ink,
        background = MaxColors.ink,
        onBackground = MaxColors.text,
        surface = MaxColors.ink,
        onSurface = MaxColors.text,
        surfaceVariant = MaxColors.menu,
        onSurfaceVariant = MaxColors.textSecondary,
        surfaceContainerLow = MaxColors.surface,
        surfaceContainer = MaxColors.menu,
        surfaceContainerHigh = MaxColors.menu,
        surfaceContainerHighest = MaxColors.highest,
        secondaryContainer = MaxColors.tint,
        onSecondaryContainer = MaxColors.amber,
        outline = MaxColors.outline,
        outlineVariant = MaxColors.hairline,
        error = MaxColors.error,
        onError = MaxColors.ink
    )
}

private val SHAPES = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun MaxTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = colors(), typography = TYPE, shapes = SHAPES, content = content)

/** Keeps a column readable on tablets and unfolded phones instead of stretching edge to edge. */
fun Modifier.readableWidth(): Modifier = fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = 640.dp)
