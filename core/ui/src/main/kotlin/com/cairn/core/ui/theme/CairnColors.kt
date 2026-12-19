package com.cairn.core.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// Dark palette (default)
val Basalt = Color(0xFF14161A)
val Granite = Color(0xFF1E2228)
val GraniteElevated = Color(0xFF262B33)
val StoneOutline = Color(0xFF343B46)
val StoneOutlineSubtle = Color(0xFF282E37)
val Mist = Color(0xFFE6E8EB)
val SlateMuted = Color(0xFF9AA3B0)
val Ember = Color(0xFFE8743B)
val EmberContainerDark = Color(0xFF3A2115)
val OnEmberContainerDark = Color(0xFFFFB593)
val Lichen = Color(0xFF5FB08A)
val LichenContainerDark = Color(0xFF172E24)
val OnLichenContainerDark = Color(0xFFA7E3C6)
val AmberWarning = Color(0xFFE0B04A)
val AmberContainerDark = Color(0xFF352B14)
val CairnErrorDark = Color(0xFFE5604D)
val CairnErrorContainerDark = Color(0xFF3B1A16)
val OnErrorContainerDark = Color(0xFFFFB4A8)
val ExperimentalBlueDark = Color(0xFF7FA6E8)
val ExperimentalContainerDark = Color(0xFF1B273A)

// Light palette
val Chalk = Color(0xFFF6F4F0)
val Sand = Color(0xFFECE8E1)
val SandElevated = Color(0xFFFFFFFF)
val LimestoneOutline = Color(0xFFD5CFC4)
val LimestoneOutlineSubtle = Color(0xFFE2DDD3)
val Ink = Color(0xFF1A1C20)
val PebbleMuted = Color(0xFF59606B)
val EmberLight = Color(0xFFC95A24)
val EmberContainerLight = Color(0xFFFBE3D7)
val OnEmberContainerLight = Color(0xFF4A1D07)
val LichenLight = Color(0xFF2F7D58)
val LichenContainerLight = Color(0xFFD9EFE4)
val OnLichenContainerLight = Color(0xFF0E3724)
val AmberWarningLight = Color(0xFF9C6F0B)
val AmberContainerLight = Color(0xFFF9EED2)
val CairnErrorLight = Color(0xFFC43D2D)
val CairnErrorContainerLight = Color(0xFFFCE0DC)
val OnErrorContainerLight = Color(0xFF4C110A)
val ExperimentalBlueLight = Color(0xFF365FA8)
val ExperimentalContainerLight = Color(0xFFDDE7F9)

val CairnDarkColorScheme = darkColorScheme(
    primary = Ember,
    onPrimary = Basalt,
    primaryContainer = EmberContainerDark,
    onPrimaryContainer = OnEmberContainerDark,
    secondary = Lichen,
    onSecondary = Basalt,
    secondaryContainer = LichenContainerDark,
    onSecondaryContainer = OnLichenContainerDark,
    tertiary = AmberWarning,
    onTertiary = Basalt,
    tertiaryContainer = AmberContainerDark,
    onTertiaryContainer = AmberWarning,
    background = Basalt,
    onBackground = Mist,
    surface = Granite,
    onSurface = Mist,
    surfaceVariant = GraniteElevated,
    onSurfaceVariant = SlateMuted,
    surfaceContainerLowest = Basalt,
    surfaceContainerLow = Color(0xFF181B20),
    surfaceContainer = Granite,
    surfaceContainerHigh = GraniteElevated,
    surfaceContainerHighest = Color(0xFF2E343E),
    outline = StoneOutline,
    outlineVariant = StoneOutlineSubtle,
    error = CairnErrorDark,
    onError = Basalt,
    errorContainer = CairnErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
)

val CairnLightColorScheme = lightColorScheme(
    primary = EmberLight,
    onPrimary = Color.White,
    primaryContainer = EmberContainerLight,
    onPrimaryContainer = OnEmberContainerLight,
    secondary = LichenLight,
    onSecondary = Color.White,
    secondaryContainer = LichenContainerLight,
    onSecondaryContainer = OnLichenContainerLight,
    tertiary = AmberWarningLight,
    onTertiary = Color.White,
    tertiaryContainer = AmberContainerLight,
    onTertiaryContainer = Color(0xFF3F2B00),
    background = Chalk,
    onBackground = Ink,
    surface = Sand,
    onSurface = Ink,
    surfaceVariant = SandElevated,
    onSurfaceVariant = PebbleMuted,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF2EFEA),
    surfaceContainer = Sand,
    surfaceContainerHigh = Color(0xFFE5E0D7),
    surfaceContainerHighest = Color(0xFFDDD7CC),
    outline = LimestoneOutline,
    outlineVariant = LimestoneOutlineSubtle,
    error = CairnErrorLight,
    onError = Color.White,
    errorContainer = CairnErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
)

@Immutable
data class CairnExtendedColors(
    val offlineReady: Color,
    val offlineReadyContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val experimental: Color,
    val experimentalContainer: Color,
    val stoneBottom: Color,
    val stoneMiddle: Color,
    val stoneTop: Color,
    val cardBorder: Color,
)

val DarkCairnExtendedColors = CairnExtendedColors(
    offlineReady = Lichen,
    offlineReadyContainer = LichenContainerDark,
    warning = AmberWarning,
    warningContainer = AmberContainerDark,
    experimental = ExperimentalBlueDark,
    experimentalContainer = ExperimentalContainerDark,
    stoneBottom = Color(0xFF4A5362),
    stoneMiddle = Color(0xFF8E98A8),
    stoneTop = Ember,
    cardBorder = StoneOutlineSubtle,
)

val LightCairnExtendedColors = CairnExtendedColors(
    offlineReady = LichenLight,
    offlineReadyContainer = LichenContainerLight,
    warning = AmberWarningLight,
    warningContainer = AmberContainerLight,
    experimental = ExperimentalBlueLight,
    experimentalContainer = ExperimentalContainerLight,
    stoneBottom = Color(0xFF5D6573),
    stoneMiddle = Color(0xFF88909E),
    stoneTop = EmberLight,
    cardBorder = LimestoneOutline,
)

val LocalCairnExtendedColors = staticCompositionLocalOf { DarkCairnExtendedColors }
