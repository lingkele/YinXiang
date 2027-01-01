package app.yinxiang.darkroom

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Darkroom palette: warm charcoal surfaces (like a dim safelight room), amber
 * accents (safelight / photo paper), muted teal for secondary information.
 * The photo preview itself sits on a near-black frame so print colours read true.
 */
private val DarkroomColors = darkColorScheme(
    primary = Color(0xFFF0B45A),
    onPrimary = Color(0xFF2B1C06),
    primaryContainer = Color(0xFF4C3614),
    onPrimaryContainer = Color(0xFFFFE2B4),
    secondary = Color(0xFF8CC3CC),
    onSecondary = Color(0xFF0D2A2F),
    secondaryContainer = Color(0xFF243F45),
    onSecondaryContainer = Color(0xFFCDEAF0),
    tertiary = Color(0xFFE0A594),
    onTertiary = Color(0xFF3D1B12),
    tertiaryContainer = Color(0xFF57302A),
    onTertiaryContainer = Color(0xFFFFDAD0),
    background = Color(0xFF100E0C),
    onBackground = Color(0xFFF2E9DC),
    surface = Color(0xFF15120F),
    onSurface = Color(0xFFF2E9DC),
    surfaceVariant = Color(0xFF2B251F),
    onSurfaceVariant = Color(0xFFB7A995),
    surfaceContainerLowest = Color(0xFF0A0908),
    surfaceContainerLow = Color(0xFF191613),
    surfaceContainer = Color(0xFF1E1A16),
    surfaceContainerHigh = Color(0xFF26211B),
    surfaceContainerHighest = Color(0xFF302A22),
    outline = Color(0xFF51473B),
    outlineVariant = Color(0xFF352E26),
    error = Color(0xFFFF9B90),
    onError = Color(0xFF3F0703),
    errorContainer = Color(0xFF5C1C16),
    onErrorContainer = Color(0xFFFFDAD4),
    scrim = Color(0xFF000000),
    inverseSurface = Color(0xFFEDE3D3),
    inverseOnSurface = Color(0xFF221E19),
    inversePrimary = Color(0xFF7A5314),
)

@Composable
fun YinXiangTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkroomColors, content = content)
}
