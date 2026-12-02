package com.premraj.notiflow.ui

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.premraj.notiflow.data.AppThemeMode

private val LightColors = lightColorScheme(
    primary = Color(0xFF414BB1),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE3E7FF),
    onPrimaryContainer = Color(0xFF252B75),
    secondary = Color(0xFF4C567A),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE3E8F9),
    onSecondaryContainer = Color(0xFF26304F),
    tertiary = Color(0xFF166551),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD8F4EA),
    onTertiaryContainer = Color(0xFF084A3A),
    background = Color(0xFFF4F5F8),
    onBackground = Color(0xFF1C2233),
    surface = Color.White,
    onSurface = Color(0xFF1C2233),
    surfaceVariant = Color(0xFFE5E9F3),
    onSurfaceVariant = Color(0xFF505B70),
    outline = Color(0xFF646E83),
    outlineVariant = Color(0xFFD8DEEA),
    surfaceDim = Color(0xFFDBE0ED),
    surfaceBright = Color.White,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF6F7FB),
    surfaceContainer = Color(0xFFEEF0F7),
    surfaceContainerHigh = Color(0xFFE8ECF5),
    surfaceContainerHighest = Color(0xFFE0E5F2),
    inverseSurface = Color(0xFF2F364C),
    inverseOnSurface = Color(0xFFF1F3FE),
    inversePrimary = Color(0xFFBFC6FF)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFBFC6FF),
    onPrimary = Color(0xFF20296C),
    primaryContainer = Color(0xFF303A83),
    onPrimaryContainer = Color(0xFFEBEDFF),
    secondary = Color(0xFFC0CAEB),
    onSecondary = Color(0xFF26304F),
    secondaryContainer = Color(0xFF394263),
    onSecondaryContainer = Color(0xFFE3E8F9),
    tertiary = Color(0xFFA4E4D0),
    onTertiary = Color(0xFF084A3A),
    tertiaryContainer = Color(0xFF193F38),
    onTertiaryContainer = Color(0xFFBDEEDD),
    background = Color(0xFF10131E),
    onBackground = Color(0xFFE8EBFB),
    surface = Color(0xFF191E2E),
    onSurface = Color(0xFFE8EBFB),
    surfaceVariant = Color(0xFF343D54),
    onSurfaceVariant = Color(0xFFB9C2DB),
    outline = Color(0xFF929DB8),
    outlineVariant = Color(0xFF3F4860),
    surfaceDim = Color(0xFF10131E),
    surfaceBright = Color(0xFF353D53),
    surfaceContainerLowest = Color(0xFF151926),
    surfaceContainerLow = Color(0xFF1D2334),
    surfaceContainer = Color(0xFF22283B),
    surfaceContainerHigh = Color(0xFF282F43),
    surfaceContainerHighest = Color(0xFF323B51),
    inverseSurface = Color(0xFFE8EBFB),
    inverseOnSurface = Color(0xFF242B3F),
    inversePrimary = Color(0xFF414BB1)
)

private val AmoledColors = DarkColors.copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceDim = Color.Black,
    surfaceBright = Color(0xFF222329),
    surfaceVariant = Color(0xFF1D1E23),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF111217),
    surfaceContainer = Color(0xFF15161B),
    surfaceContainerHigh = Color(0xFF1B1C21),
    surfaceContainerHighest = Color(0xFF222329)
)

private val NotiFlowShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp)
)

private val SystemTypography = Typography()
private val NotiFlowTypography = SystemTypography.copy(
    headlineLarge = SystemTypography.headlineLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.7).sp),
    headlineMedium = SystemTypography.headlineMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.55).sp),
    headlineSmall = SystemTypography.headlineSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.35).sp),
    titleLarge = SystemTypography.titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.25).sp),
    titleMedium = SystemTypography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelMedium = SystemTypography.labelMedium.copy(letterSpacing = 0.1.sp)
)

object ThemeResolver {
    fun isDark(mode: AppThemeMode, systemDark: Boolean): Boolean = when (mode) {
        AppThemeMode.SYSTEM -> systemDark
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK, AppThemeMode.AMOLED -> true
    }

    fun isAmoled(mode: AppThemeMode): Boolean = mode == AppThemeMode.AMOLED

    fun shouldUseDynamicColor(mode: AppThemeMode, useDynamicColor: Boolean): Boolean =
        useDynamicColor && mode != AppThemeMode.AMOLED
}

val LocalNotiFlowDarkTheme = staticCompositionLocalOf { false }

@Composable
fun NotiFlowTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    useDynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val dark = ThemeResolver.isDark(themeMode, systemDark)

    val scheme = when {
        ThemeResolver.isAmoled(themeMode) -> AmoledColors
        ThemeResolver.shouldUseDynamicColor(themeMode, useDynamicColor) &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        dark -> DarkColors
        else -> LightColors
    }

    SideEffect {
        val activity = context as? Activity ?: return@SideEffect
        WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }

    CompositionLocalProvider(LocalNotiFlowDarkTheme provides dark) {
        MaterialTheme(
            colorScheme = scheme,
            typography = NotiFlowTypography,
            shapes = NotiFlowShapes,
            content = content
        )
    }
}
