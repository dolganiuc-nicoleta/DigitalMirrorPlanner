package md.utm.digitalmirror.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font

/** Aceleași culori și fonturi ca pe telefon, ca cele două aplicații să se simtă una singură. */
val Green = Color(0xFF0E6B5C)
val GreenSoft = Color(0xFFE3F1EE)
val Ink = Color(0xFF14201C)
val InkSoft = Color(0xFF56635E)
val Line = Color(0xFFC9D2CF)
val Paper = Color(0xFFF3F5F4)
val CardWhite = Color(0xFFFFFFFF)
val Amber = Color(0xFF9A5512)
val Berry = Color(0xFFA3304A)

val Fraunces = FontFamily(Font(resource = "font/fraunces.ttf"))

private val Jakarta = FontFamily(
    Font(resource = "font/plus_jakarta_sans_regular.ttf", weight = FontWeight.Normal),
    Font(resource = "font/plus_jakarta_sans_medium.ttf", weight = FontWeight.Medium),
    Font(resource = "font/plus_jakarta_sans_semibold.ttf", weight = FontWeight.SemiBold),
    Font(resource = "font/plus_jakarta_sans_bold.ttf", weight = FontWeight.Bold)
)

private val colors = lightColorScheme(
    primary = Green,
    onPrimary = Color.White,
    primaryContainer = GreenSoft,
    onPrimaryContainer = Color(0xFF09493F),
    secondaryContainer = GreenSoft,
    onSecondaryContainer = Ink,
    tertiary = Amber,
    error = Berry,
    background = Paper,
    surface = CardWhite,
    surfaceVariant = Color(0xFFE6EBE9),
    onSurface = Ink,
    onSurfaceVariant = InkSoft,
    outline = Color(0xFF8A9792),
    outlineVariant = Line,
    surfaceContainerLow = Color(0xFFF7F9F8),
    surfaceContainer = Color(0xFFEFF3F1),
    surfaceContainerHigh = Color(0xFFE9EEEC)
)

private fun typography(): Typography {
    val base = Typography()
    fun TextStyle.j() = copy(fontFamily = Jakarta)
    return base.copy(
        displaySmall = base.displaySmall.copy(fontFamily = Fraunces),
        headlineMedium = base.headlineMedium.copy(fontFamily = Fraunces),
        headlineSmall = base.headlineSmall.copy(fontFamily = Fraunces),
        titleLarge = base.titleLarge.j(), titleMedium = base.titleMedium.j(), titleSmall = base.titleSmall.j(),
        bodyLarge = base.bodyLarge.j(), bodyMedium = base.bodyMedium.j(), bodySmall = base.bodySmall.j(),
        labelLarge = base.labelLarge.j(), labelMedium = base.labelMedium.j(), labelSmall = base.labelSmall.j()
    )
}

@Composable
fun MirrorTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, typography = typography(), content = content)
}
