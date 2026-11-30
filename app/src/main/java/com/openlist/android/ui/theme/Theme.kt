package com.openlist.android.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.openlist.android.domain.model.ThemeMode

private val OpenListLightScheme = lightColorScheme(
    primary = SkyCyan700,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE0F2FE),
    onPrimaryContainer = SkyCyan900,
    secondary = OceanIndigo600,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDBEAFE),
    onSecondaryContainer = OceanIndigo700,
    tertiary = Color(0xFF0D9488),
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    outline = Color(0xFFCBD5E1)
)

private val OpenListDarkScheme = darkColorScheme(
    primary = SkyCyan400,
    onPrimary = OceanDark950,
    primaryContainer = OceanIndigo700,
    onPrimaryContainer = SkyCyan300,
    secondary = SkyCyan300,
    onSecondary = OceanDark900,
    secondaryContainer = OceanSlate800,
    onSecondaryContainer = Color(0xFFE2E8F0),
    tertiary = Color(0xFF2DD4BF),
    background = OceanDark950,
    onBackground = Color(0xFFF1F5F9),
    surface = OceanDark900,
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = OceanSlate800,
    onSurfaceVariant = Color(0xFF94A3B8),
    surfaceContainerLow = Color(0xFF111827),
    surfaceContainer = OceanSlate800,
    surfaceContainerHigh = OceanSlate700,
    outline = Color(0xFF475569)
)

private fun ColorScheme.toAmoled(): ColorScheme = copy(
    background = PureBlack,
    surface = PureBlack,
    surfaceContainerLowest = PureBlack,
    surfaceContainerLow = AmoledSurfaceLow,
    surfaceContainer = AmoledSurfaceContainer,
    surfaceContainerHigh = AmoledSurfaceHigh,
    surfaceVariant = AmoledSurfaceContainer
)

@Composable
fun OpenListTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK, ThemeMode.AMOLED -> true
    }

    val context = LocalContext.current
    val supportsDynamic = dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    val baseScheme = when {
        supportsDynamic && useDark -> dynamicDarkColorScheme(context)
        supportsDynamic && !useDark -> dynamicLightColorScheme(context)
        useDark -> OpenListDarkScheme
        else -> OpenListLightScheme
    }

    val finalScheme = if (themeMode == ThemeMode.AMOLED) {
        baseScheme.toAmoled()
    } else {
        baseScheme
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !useDark
            insetsController.isAppearanceLightNavigationBars = !useDark
        }
    }

    MaterialTheme(
        colorScheme = finalScheme,
        typography = OpenListTypography,
        content = content
    )
}
