package com.folioscan.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// Light Theme: Warm Paper & Deep Slate-Teal
val LightGround = Color(0xFFF8F7F4)
val LightSurfaceCard = Color(0xFFFFFFFF)
val LightSurfaceTonal = Color(0xFFEFECE6)
val LightInk = Color(0xFF18191C)
val LightInkMuted = Color(0xFF5F6368)
val LightDivider = Color(0xFFE3E0D9)
val LightAccent = Color(0xFF1A5F7A)
val LightAccentContainer = Color(0xFFD6EBF3)
val LightOnAccentContainer = Color(0xFF0C3647)

val LightSuccess = Color(0xFF1B6B46)
val LightSuccessBg = Color(0xFFE3F4EB)
val LightWarning = Color(0xFF8C5000)
val LightWarningBg = Color(0xFFFFF1DB)
val LightError = Color(0xFFB3261E)
val LightErrorBg = Color(0xFFFCE8E6)

// Dark Theme: Elevated Charcoal & Soft Sky-Teal
val DarkGround = Color(0xFF111214)
val DarkSurfaceCard = Color(0xFF1B1D21)
val DarkSurfaceTonal = Color(0xFF24272C)
val DarkInk = Color(0xFFF1F2F4)
val DarkInkMuted = Color(0xFF9AA0A6)
val DarkDivider = Color(0xFF2D3138)
val DarkAccent = Color(0xFF6BC4E8)
val DarkAccentContainer = Color(0xFF163D4E)
val DarkOnAccentContainer = Color(0xFFC8ECFA)

val DarkSuccess = Color(0xFF6CD9A2)
val DarkSuccessBg = Color(0xFF142E22)
val DarkWarning = Color(0xFFF5B85D)
val DarkWarningBg = Color(0xFF2E2212)
val DarkError = Color(0xFFF28B82)
val DarkErrorBg = Color(0xFF331B1A)

val FolioLightColorScheme = lightColorScheme(
    primary = LightAccent,
    onPrimary = Color.White,
    primaryContainer = LightAccentContainer,
    onPrimaryContainer = LightOnAccentContainer,
    secondary = LightInk,
    onSecondary = Color.White,
    secondaryContainer = LightSurfaceTonal,
    onSecondaryContainer = LightInk,
    tertiary = LightSuccess,
    onTertiary = Color.White,
    tertiaryContainer = LightSuccessBg,
    onTertiaryContainer = LightSuccess,
    background = LightGround,
    onBackground = LightInk,
    surface = LightGround,
    onSurface = LightInk,
    surfaceVariant = LightSurfaceTonal,
    onSurfaceVariant = LightInkMuted,
    surfaceContainerLowest = LightSurfaceCard,
    surfaceContainerLow = Color(0xFFFBFBF9),
    surfaceContainer = LightSurfaceTonal,
    surfaceContainerHigh = Color(0xFFE9E5DD),
    surfaceContainerHighest = Color(0xFFE2DDD3),
    outline = LightInkMuted,
    outlineVariant = LightDivider,
    error = LightError,
    onError = Color.White,
    errorContainer = LightErrorBg,
    onErrorContainer = LightError,
    scrim = Color(0xFF0E1012),
)

val FolioDarkColorScheme = darkColorScheme(
    primary = DarkAccent,
    onPrimary = Color(0xFF0B2430),
    primaryContainer = DarkAccentContainer,
    onPrimaryContainer = DarkOnAccentContainer,
    secondary = DarkInk,
    onSecondary = DarkGround,
    secondaryContainer = DarkSurfaceTonal,
    onSecondaryContainer = DarkInk,
    tertiary = DarkSuccess,
    onTertiary = Color(0xFF072115),
    tertiaryContainer = DarkSuccessBg,
    onTertiaryContainer = DarkSuccess,
    background = DarkGround,
    onBackground = DarkInk,
    surface = DarkGround,
    onSurface = DarkInk,
    surfaceVariant = DarkSurfaceTonal,
    onSurfaceVariant = DarkInkMuted,
    surfaceContainerLowest = Color(0xFF141619),
    surfaceContainerLow = DarkSurfaceCard,
    surfaceContainer = DarkSurfaceTonal,
    surfaceContainerHigh = Color(0xFF2B2E35),
    surfaceContainerHighest = Color(0xFF333740),
    outline = DarkInkMuted,
    outlineVariant = DarkDivider,
    error = DarkError,
    onError = Color(0xFF3B0907),
    errorContainer = DarkErrorBg,
    onErrorContainer = DarkError,
    scrim = Color(0xFF000000),
)

@Immutable
data class FolioExtendedColors(
    val card: Color,
    val divider: Color,
    val success: Color,
    val successContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val viewfinderBg: Color,
    val viewfinderInk: Color,
    val viewfinderQuadActive: Color,
    val viewfinderQuadLocked: Color,
    val regionHeading: Color,
    val regionTable: Color,
    val regionFormula: Color,
    val regionChart: Color,
    val regionSeal: Color,
    val regionText: Color,
)

val LightFolioExtended = FolioExtendedColors(
    card = LightSurfaceCard,
    divider = LightDivider,
    success = LightSuccess,
    successContainer = LightSuccessBg,
    warning = LightWarning,
    warningContainer = LightWarningBg,
    viewfinderBg = Color(0xFF101214),
    viewfinderInk = Color(0xFFF5F6F8),
    viewfinderQuadActive = Color(0xFFF5A623),
    viewfinderQuadLocked = Color(0xFFFFCA3A),
    regionHeading = LightInk,
    regionTable = LightSuccess,
    regionFormula = LightWarning,
    regionChart = LightAccent,
    regionSeal = LightError,
    regionText = Color(0xFF4A5568),
)

val DarkFolioExtended = FolioExtendedColors(
    card = DarkSurfaceCard,
    divider = DarkDivider,
    success = DarkSuccess,
    successContainer = DarkSuccessBg,
    warning = DarkWarning,
    warningContainer = DarkWarningBg,
    viewfinderBg = Color(0xFF0A0B0D),
    viewfinderInk = Color(0xFFF5F6F8),
    viewfinderQuadActive = Color(0xFFF5A623),
    viewfinderQuadLocked = Color(0xFFFFCA3A),
    regionHeading = DarkInk,
    regionTable = DarkSuccess,
    regionFormula = DarkWarning,
    regionChart = DarkAccent,
    regionSeal = DarkError,
    regionText = Color(0xFF9AA5B4),
)
