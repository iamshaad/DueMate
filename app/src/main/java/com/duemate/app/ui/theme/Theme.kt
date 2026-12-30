package com.duemate.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duemate.app.data.ThemeMode

private val Teal = Color(0xFF0F766E)

private val LightColors = lightColorScheme(
    primary = Teal, onPrimary = Color.White,
    primaryContainer = Color(0xFFCCEFEA), onPrimaryContainer = Color(0xFF00201D),
    secondary = Color(0xFF4A635F), secondaryContainer = Color(0xFFCCE8E3),
    background = Color(0xFFF6F9F8), onBackground = Color(0xFF161D1C),
    surface = Color(0xFFF6F9F8), onSurface = Color(0xFF161D1C),
    surfaceVariant = Color(0xFFDAE5E2), onSurfaceVariant = Color(0xFF3F4947),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFEEF4F2), surfaceContainerHigh = Color(0xFFE8EFED),
    outline = Color(0xFF6F7977), outlineVariant = Color(0xFFD3DEDB),
    error = Color(0xFFBA1A1A),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF4FD8CB), onPrimary = Color(0xFF003733),
    primaryContainer = Color(0xFF00504A), onPrimaryContainer = Color(0xFFCCEFEA),
    secondary = Color(0xFFB0CCC7), secondaryContainer = Color(0xFF324B47),
    background = Color(0xFF0E1514), onBackground = Color(0xFFDDE4E2),
    surface = Color(0xFF0E1514), onSurface = Color(0xFFDDE4E2),
    surfaceVariant = Color(0xFF3F4947), onSurfaceVariant = Color(0xFFBEC9C6),
    surfaceContainerLowest = Color(0xFF0A100F), surfaceContainerLow = Color(0xFF161D1C),
    surfaceContainer = Color(0xFF1A2120), surfaceContainerHigh = Color(0xFF242B2A),
    outline = Color(0xFF889390), outlineVariant = Color(0xFF3F4947),
    error = Color(0xFFFFB4AB),
)

/** Status colours (red = urgent/overdue, orange = due soon, green = done) that adapt to light/dark. */
@Immutable
data class StatusColors(
    val urgent: Color, val urgentContainer: Color,
    val soon: Color, val soonContainer: Color,
    val done: Color, val doneContainer: Color,
)

private val LightStatus = StatusColors(
    urgent = Color(0xFFB3261E), urgentContainer = Color(0xFFFDE7E4),
    soon = Color(0xFFB45309), soonContainer = Color(0xFFFEEBD0),
    done = Color(0xFF1B7F4B), doneContainer = Color(0xFFDDF3E6),
)
private val DarkStatus = StatusColors(
    urgent = Color(0xFFFF8A80), urgentContainer = Color(0xFF4A1C18),
    soon = Color(0xFFFFB866), soonContainer = Color(0xFF45290A),
    done = Color(0xFF6EDBA0), doneContainer = Color(0xFF0F3B26),
)

val LocalStatusColors = staticCompositionLocalOf { LightStatus }

private val AppTypography = Typography(
    headlineMedium = TextStyle(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.4.sp),
)

private val AppShapes = Shapes(
    small = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
    large = androidx.compose.foundation.shape.RoundedCornerShape(22.dp),
)

@Composable
fun DueMateTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalStatusColors provides if (dark) DarkStatus else LightStatus) {
        MaterialTheme(
            colorScheme = if (dark) DarkColors else LightColors,
            typography = AppTypography,
            shapes = AppShapes,
            content = content,
        )
    }
}
