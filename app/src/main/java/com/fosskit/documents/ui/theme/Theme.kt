package com.fosskit.documents.ui.theme

import android.app.Activity
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.fosskit.documents.data.AppAccent
import com.fosskit.documents.data.AppThemeMode

private fun buildColorScheme(
    themeMode: AppThemeMode,
    accent: AppAccent
): ColorScheme {
    val isLight = themeMode == AppThemeMode.LIGHT
    val accentColor = if (accent == AppAccent.MONOCHROME) {
        if (isLight) Color(0xFF111111) else Color(0xFFFFFFFF)
    } else {
        Color(accent.hex)
    }

    val onAccent = if (accent == AppAccent.MONOCHROME) {
        if (isLight) Color(0xFFFFFFFF) else Color(0xFF000000)
    } else {
        Color(0xFFFFFFFF)
    }

    return when (themeMode) {
        AppThemeMode.OLED -> darkColorScheme(
            primary = accentColor,
            onPrimary = onAccent,
            primaryContainer = accentColor.copy(alpha = 0.16f),
            onPrimaryContainer = accentColor,
            secondary = accentColor,
            onSecondary = onAccent,
            secondaryContainer = Color(0xFF1A1A1A),
            onSecondaryContainer = Color(0xFFFFFFFF),
            tertiary = accentColor,
            onTertiary = onAccent,
            background = Color(0xFF000000),
            onBackground = Color(0xFFFFFFFF),
            surface = Color(0xFF000000),
            onSurface = Color(0xFFFFFFFF),
            surfaceVariant = Color(0xFF121212),
            onSurfaceVariant = Color(0xFFA3A3A3),
            surfaceContainerLowest = Color(0xFF000000),
            surfaceContainerLow = Color(0xFF0A0A0A),
            surfaceContainer = Color(0xFF121212),
            surfaceContainerHigh = Color(0xFF1A1A1A),
            surfaceContainerHighest = Color(0xFF242424),
            outline = Color(0xFF2C2C2C),
            outlineVariant = Color(0xFF1C1C1C),
            error = Color(0xFFEF4444),
            onError = Color(0xFFFFFFFF)
        )

        AppThemeMode.DARK -> darkColorScheme(
            primary = accentColor,
            onPrimary = onAccent,
            primaryContainer = accentColor.copy(alpha = 0.18f),
            onPrimaryContainer = accentColor,
            secondary = accentColor,
            onSecondary = onAccent,
            secondaryContainer = Color(0xFF2E2E2E),
            onSecondaryContainer = Color(0xFFFFFFFF),
            tertiary = accentColor,
            onTertiary = onAccent,
            background = Color(0xFF1E1E1E),
            onBackground = Color(0xFFF5F5F5),
            surface = Color(0xFF1E1E1E),
            onSurface = Color(0xFFF5F5F5),
            surfaceVariant = Color(0xFF2A2A2A),
            onSurfaceVariant = Color(0xFFB3B3B3),
            surfaceContainerLowest = Color(0xFF161616),
            surfaceContainerLow = Color(0xFF222222),
            surfaceContainer = Color(0xFF262626),
            surfaceContainerHigh = Color(0xFF2E2E2E),
            surfaceContainerHighest = Color(0xFF363636),
            outline = Color(0xFF404040),
            outlineVariant = Color(0xFF2E2E2E),
            error = Color(0xFFEF4444),
            onError = Color(0xFFFFFFFF)
        )

        AppThemeMode.LIGHT -> lightColorScheme(
            primary = accentColor,
            onPrimary = onAccent,
            primaryContainer = accentColor.copy(alpha = 0.12f),
            onPrimaryContainer = accentColor,
            secondary = accentColor,
            onSecondary = onAccent,
            secondaryContainer = Color(0xFFEAEAEA),
            onSecondaryContainer = Color(0xFF111111),
            tertiary = accentColor,
            onTertiary = onAccent,
            background = Color(0xFFFAFAFA),
            onBackground = Color(0xFF111111),
            surface = Color(0xFFFAFAFA),
            onSurface = Color(0xFF111111),
            surfaceVariant = Color(0xFFF0F0F0),
            onSurfaceVariant = Color(0xFF555555),
            surfaceContainerLowest = Color(0xFFFFFFFF),
            surfaceContainerLow = Color(0xFFF5F5F5),
            surfaceContainer = Color(0xFFF0F0F0),
            surfaceContainerHigh = Color(0xFFE8E8E8),
            surfaceContainerHighest = Color(0xFFE0E0E0),
            outline = Color(0xFFD0D0D0),
            outlineVariant = Color(0xFFE5E5E5),
            error = Color(0xFFDC2626),
            onError = Color(0xFFFFFFFF)
        )
    }
}

@Composable
fun FosskitDocumentsTheme(
    themeMode: AppThemeMode,
    accent: AppAccent,
    content: @Composable () -> Unit
) {
    val colorScheme = buildColorScheme(themeMode, accent)
    val isLight = themeMode == AppThemeMode.LIGHT
    val view = LocalView.current

    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = isLight
            insetsController.isAppearanceLightNavigationBars = isLight
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography(),
        content = content
    )
}