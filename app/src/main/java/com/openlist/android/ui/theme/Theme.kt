package com.openlist.android.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.openlist.android.domain.model.ThemeMode

val LocalIsDarkTheme = staticCompositionLocalOf { true }

object OpenListDesign {
    val hairlineColor: Color
        @Composable
        @ReadOnlyComposable
        get() = if (LocalIsDarkTheme.current) DarkHairlineBorder else LightHairlineBorder

    val hairlineBorder: BorderStroke
        @Composable
        @ReadOnlyComposable
        get() = BorderStroke(1.dp, hairlineColor)
}

private val OpenListLightScheme = lightColorScheme(
    primary = ElectricCyanDeep,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE0F2FE),
    onPrimaryContainer = Color(0xFF082F49),
    secondary = ElectricIndigo,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE0E7FF),
    onSecondaryContainer = Color(0xFF1E1B4B),
    tertiary = Color(0xFF0D9488),
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    surfaceContainerLowest = LightSurface,
    surfaceContainerLow = LightSurfaceLow,
    surfaceContainer = LightSurface,
    surfaceContainerHigh = LightSurfaceVariant,
    outline = Color(0xFFCBD5E1),
    outlineVariant = LightHairlineBorder
)

private val OpenListDarkScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = ObsidianBackground,
    primaryContainer = ElectricCyanContainer,
    onPrimaryContainer = ElectricCyanSoft,
    secondary = ElectricIndigo,
    onSecondary = Color.White,
    secondaryContainer = ElectricIndigoContainer,
    onSecondaryContainer = ElectricIndigoSoft,
    tertiary = Color(0xFF2DD4BF),
    background = ObsidianBackground,
    onBackground = Color(0xFFF1F5F9),
    surface = ObsidianBackground,
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = ObsidianCard,
    onSurfaceVariant = Color(0xFF94A3B8),
    surfaceContainerLowest = ObsidianBackground,
    surfaceContainerLow = ObsidianCard,
    surfaceContainer = ObsidianCard,
    surfaceContainerHigh = ObsidianSurfaceHigh,
    surfaceContainerHighest = ObsidianSurfaceHighest,
    outline = Color(0xFF334155),
    outlineVariant = DarkHairlineBorder
)

private fun ColorScheme.toAmoled(): ColorScheme = copy(
    background = PureBlack,
    surface = PureBlack,
    surfaceContainerLowest = PureBlack,
    surfaceContainerLow = AmoledSurfaceContainer,
    surfaceContainer = AmoledSurfaceContainer,
    surfaceContainerHigh = AmoledSurfaceHigh,
    surfaceVariant = AmoledSurfaceContainer,
    outlineVariant = DarkHairlineBorder
)

@Composable
fun OpenListTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    dynamicColor: Boolean = false,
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
        supportsDynamic && useDark -> dynamicDarkColorScheme(context).copy(
            background = ObsidianBackground,
            surface = ObsidianBackground,
            surfaceContainerLow = ObsidianCard,
            surfaceContainer = ObsidianCard,
            surfaceContainerHigh = ObsidianSurfaceHigh,
            outlineVariant = DarkHairlineBorder
        )
        supportsDynamic && !useDark -> dynamicLightColorScheme(context).copy(
            outlineVariant = LightHairlineBorder
        )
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

    CompositionLocalProvider(LocalIsDarkTheme provides useDark) {
        MaterialTheme(
            colorScheme = finalScheme,
            typography = OpenListTypography,
            content = content
        )
    }
}
