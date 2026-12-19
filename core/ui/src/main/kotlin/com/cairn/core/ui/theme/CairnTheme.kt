package com.cairn.core.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalContext
import com.cairn.domain.model.ThemeMode

@Composable
fun CairnTheme(themeMode: ThemeMode = ThemeMode.DARK, dynamicColor: Boolean = false, content: @Composable () -> Unit) {
    val useDarkTheme = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (useDarkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        useDarkTheme -> CairnDarkColorScheme
        else -> CairnLightColorScheme
    }

    val extendedColors = if (useDarkTheme) DarkCairnExtendedColors else LightCairnExtendedColors

    CompositionLocalProvider(LocalCairnExtendedColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = CairnTypography,
            shapes = CairnShapes,
            content = content,
        )
    }
}

object CairnThemeTokens {
    val extendedColors: CairnExtendedColors
        @Composable
        @ReadOnlyComposable
        get() = LocalCairnExtendedColors.current
}
