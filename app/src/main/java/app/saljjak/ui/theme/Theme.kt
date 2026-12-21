package app.saljjak.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import app.saljjak.data.settings.ThemeMode

// 차분한 청록 계열의 독자 팔레트
private val Teal = Color(0xFF0E7C7B)
private val TealDark = Color(0xFF5FD4CF)

private val Light = lightColorScheme(
    primary = Teal,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD3F1EF),
    onPrimaryContainer = Color(0xFF00201F),
    secondary = Color(0xFF4A6362),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE3EEED),
    onSecondaryContainer = Color(0xFF051F1F),
    tertiary = Color(0xFF7A5900),
    tertiaryContainer = Color(0xFFFFE6A8),
    background = Color.White,
    onBackground = Color(0xFF191C1C),
    surface = Color.White,
    onSurface = Color(0xFF191C1C),
    surfaceVariant = Color(0xFFF1F4F4),
    onSurfaceVariant = Color(0xFF5C6767),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF8FAFA),
    surfaceContainer = Color(0xFFF3F6F6),
    surfaceContainerHigh = Color(0xFFEDF1F1),
    surfaceContainerHighest = Color(0xFFE7ECEC),
    outline = Color(0xFFBFC8C8),
    outlineVariant = Color(0xFFE2E7E7),
    error = Color(0xFFD32F2F),
)

private val Dark = darkColorScheme(
    primary = TealDark,
    onPrimary = Color(0xFF003736),
    primaryContainer = Color(0xFF00504F),
    onPrimaryContainer = Color(0xFFB3F0EC),
    secondary = Color(0xFFB0CCCA),
    secondaryContainer = Color(0xFF324B4A),
    tertiary = Color(0xFFF0C048),
    tertiaryContainer = Color(0xFF5C4300),
    background = Color(0xFF111414),
    onBackground = Color(0xFFE0E3E2),
    surface = Color(0xFF111414),
    onSurface = Color(0xFFE0E3E2),
    surfaceVariant = Color(0xFF1E2323),
    onSurfaceVariant = Color(0xFFA9B3B2),
    surfaceContainerLowest = Color(0xFF0C0F0F),
    surfaceContainerLow = Color(0xFF171B1B),
    surfaceContainer = Color(0xFF1B1F1F),
    surfaceContainerHigh = Color(0xFF252A2A),
    surfaceContainerHighest = Color(0xFF303535),
    outline = Color(0xFF5B6565),
    outlineVariant = Color(0xFF2E3434),
    error = Color(0xFFFF8A80),
)

@Composable
fun isDark(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
fun SaljjakTheme(mode: ThemeMode, fontScale: Float = 1f, content: @Composable () -> Unit) {
    val dark = isDark(mode)
    val density = LocalDensity.current
    // 시스템 글자 크기 설정 위에 앱 자체 배율을 곱한다.
    val scaled = Density(density.density, density.fontScale * fontScale)
    CompositionLocalProvider(LocalDensity provides scaled) {
        MaterialTheme(
            colorScheme = if (dark) Dark else Light,
            typography = Typography(),
            content = content,
        )
    }
}
