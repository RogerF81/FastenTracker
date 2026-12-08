package de.fasten.tracker.v4.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Farbwelt der RN-Version (Slate-Töne, Orange als Primärfarbe). */
object FtColors {
    val Bg = Color(0xFF0F172A)
    val Card = Color(0xFF1E293B)
    val Border = Color(0xFF334155)
    val Muted = Color(0xFF64748B)
    val SubText = Color(0xFF94A3B8)
    val Text = Color(0xFFE2E8F0)
    val Orange = Color(0xFFFF6D00)
    val Green = Color(0xFF69F0AE)
    val Eat = Color(0xFF00E676)
    val Cyan = Color(0xFF00E5FF)
    val Joker = Color(0xFFD946EF)
    val Red = Color(0xFFFF5252)
    val Amber = Color(0xFFFBBF24)
}

private val scheme = darkColorScheme(
    primary = FtColors.Orange,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF4A2300),
    onPrimaryContainer = Color(0xFFFFDCC7),
    secondary = FtColors.Joker,
    onSecondary = Color.White,
    // Getönte Flächen (FilledTonal…, Segmente) neutral in Slate statt Lila – wie die 3.x-Knöpfe
    secondaryContainer = FtColors.Border,
    onSecondaryContainer = Color.White,
    tertiary = FtColors.Green,
    background = FtColors.Bg,
    onBackground = FtColors.Text,
    surface = FtColors.Bg,
    onSurface = FtColors.Text,
    surfaceVariant = FtColors.Card,
    onSurfaceVariant = FtColors.SubText,
    surfaceContainer = FtColors.Card,
    surfaceContainerLow = Color(0xFF172033),
    surfaceContainerHigh = Color(0xFF243247),
    surfaceContainerHighest = FtColors.Border,
    outline = FtColors.Muted,
    outlineVariant = FtColors.Border,
    error = FtColors.Red,
)

/** Material 3 Expressive: großzügigere Radien … */
private val shapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

/**
 * Typografie: Systemschrift (Roboto) mit klarer Hierarchie. Zahlen grundsätzlich als Tabellenziffern ("tnum"),
 * damit Timer und Statistikwerte beim Hochzählen nicht springen – ohne die grobe Monospace-Schrift.
 */
private fun TextStyle.tnum() = copy(fontFeatureSettings = "tnum")
private val base = Typography()
val FtTypography = Typography(
    displayLarge = base.displayLarge.tnum(),
    displayMedium = base.displayMedium.copy(fontWeight = FontWeight.Medium, letterSpacing = (-0.5).sp).tnum(),
    displaySmall = base.displaySmall.copy(fontWeight = FontWeight.Medium).tnum(),
    headlineLarge = base.headlineLarge.copy(fontWeight = FontWeight.SemiBold).tnum(),
    headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.SemiBold).tnum(),
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold).tnum(),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold).tnum(),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold).tnum(),
    titleSmall = base.titleSmall.tnum(),
    bodyLarge = base.bodyLarge.tnum(),
    bodyMedium = base.bodyMedium.tnum(),
    bodySmall = base.bodySmall.tnum(),
    labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold).tnum(),
    labelMedium = base.labelMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp).tnum(),
    labelSmall = base.labelSmall.tnum(),
)

/** … und das federnde Expressive-Bewegungsschema (Buttons, Navigation, Indikatoren). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FastenTheme(content: @Composable () -> Unit) {
    MaterialExpressiveTheme(colorScheme = scheme, motionScheme = MotionScheme.expressive(), shapes = shapes, typography = FtTypography, content = content)
}
