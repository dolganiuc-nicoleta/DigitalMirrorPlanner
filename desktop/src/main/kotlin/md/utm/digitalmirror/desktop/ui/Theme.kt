package md.utm.digitalmirror.desktop.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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

/** Modul întunecat: aceleași nuanțe de verde, pe fond închis (pentru seară și pentru ochi obosiți). */
private val darkColors = darkColorScheme(
    primary = Color(0xFF7FD3C0),
    onPrimary = Color(0xFF00382F),
    primaryContainer = Color(0xFF14463D),
    onPrimaryContainer = Color(0xFFBDEDE1),
    secondaryContainer = Color(0xFF1E3A34),
    onSecondaryContainer = Color(0xFFDCE7E3),
    tertiary = Color(0xFFF0B271),
    error = Color(0xFFFFB0BE),
    background = Color(0xFF0F1513),
    surface = Color(0xFF171E1C),
    surfaceVariant = Color(0xFF26302D),
    onSurface = Color(0xFFE1E7E4),
    onSurfaceVariant = Color(0xFFA9B5B0),
    outline = Color(0xFF7B8884),
    outlineVariant = Color(0xFF3A4541),
    surfaceContainerLow = Color(0xFF141A18),
    surfaceContainer = Color(0xFF1B2220),
    surfaceContainerHigh = Color(0xFF222A27)
)

/** Tema aleasă (Luminos / Întunecat / ca sistemul), ținută pe calculator. */
object ThemeChoice {
    enum class Mode(val label: String) { SYSTEM("Ca sistemul"), LIGHT("Luminos"), DARK("Întunecat") }

    private val file = java.io.File(md.utm.digitalmirror.desktop.data.AppDirs.root, "theme.txt")

    var mode by mutableStateOf(runCatching { Mode.valueOf(file.readText().trim()) }.getOrDefault(Mode.SYSTEM))
        private set

    fun set(value: Mode) {
        mode = value
        runCatching { file.parentFile.mkdirs(); file.writeText(value.name) }
    }
}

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
    val dark = when (ThemeChoice.mode) {
        ThemeChoice.Mode.SYSTEM -> isSystemInDarkTheme()
        ThemeChoice.Mode.LIGHT -> false
        ThemeChoice.Mode.DARK -> true
    }
    MaterialTheme(colorScheme = if (dark) darkColors else colors, typography = typography(), content = content)
}
