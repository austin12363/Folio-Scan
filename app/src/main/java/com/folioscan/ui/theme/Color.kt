package com.folioscan.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// Light: Uncoated Stock
val UncoatedGround = Color(0xFFF5F4F6)
val WarmDrift = Color(0xFFFAF6F5)
val CoolDrift = Color(0xFFEEF3EF)
val PlateWhite = Color(0xFFFFFFFF)
val PlateSoft = Color(0xFFFAF9FB)
val PlateInk = Color(0xFF16181A)
val InkMuted = Color(0xFF4E525A)
val HairlineLight = Color(0xFFC9C7C4)
val SealPeriwinkle = Color(0xFFDCDDF3)
val SealBorderLight = Color(0xFFB5B8DE)
val VerifiedPassLight = Color(0xFF1E6B4B)
val VerifiedPassBgLight = Color(0xFFE6F2EC)
val CautionLight = Color(0xFF8F5100)
val CautionBgLight = Color(0xFFFBF1E1)
val ErrorLight = Color(0xFFB42318)
val ErrorBgLight = Color(0xFFFCECEB)

// Dark: Darkroom Plate
val DarkroomGround = Color(0xFF131517)
val DarkWarmDrift = Color(0xFF1A1819)
val DarkCoolDrift = Color(0xFF131917)
val DarkPlate = Color(0xFF1B1E21)
val DarkPlateSoft = Color(0xFF171A1D)
val DarkInk = Color(0xFFEEEDF0)
val DarkInkMuted = Color(0xFFA5A8B0)
val HairlineDark = Color(0xFF32363C)
val SealDark = Color(0xFF2C2F4A)
val SealBorderDark = Color(0xFF4A4E74)
val VerifiedPassDark = Color(0xFF62D4A0)
val VerifiedPassBgDark = Color(0xFF172B22)
val CautionDark = Color(0xFFF2B45A)
val CautionBgDark = Color(0xFF2C2214)
val ErrorDark = Color(0xFFFF847A)
val ErrorBgDark = Color(0xFF321A18)

val ProofPlateLightColorScheme = lightColorScheme(
    primary = PlateInk,
    onPrimary = UncoatedGround,
    primaryContainer = SealPeriwinkle,
    onPrimaryContainer = PlateInk,
    secondary = SealPeriwinkle,
    onSecondary = PlateInk,
    secondaryContainer = SealPeriwinkle,
    onSecondaryContainer = PlateInk,
    tertiary = VerifiedPassLight,
    onTertiary = PlateWhite,
    tertiaryContainer = VerifiedPassBgLight,
    onTertiaryContainer = VerifiedPassLight,
    background = UncoatedGround,
    onBackground = PlateInk,
    surface = UncoatedGround,
    onSurface = PlateInk,
    surfaceVariant = PlateSoft,
    onSurfaceVariant = InkMuted,
    surfaceContainerLowest = PlateWhite,
    surfaceContainerLow = PlateSoft,
    surfaceContainer = UncoatedGround,
    surfaceContainerHigh = CoolDrift,
    surfaceContainerHighest = WarmDrift,
    outline = PlateInk,
    outlineVariant = HairlineLight,
    error = ErrorLight,
    onError = PlateWhite,
    errorContainer = ErrorBgLight,
    onErrorContainer = ErrorLight,
)

val ProofPlateDarkColorScheme = darkColorScheme(
    primary = DarkInk,
    onPrimary = DarkroomGround,
    primaryContainer = SealDark,
    onPrimaryContainer = DarkInk,
    secondary = SealDark,
    onSecondary = DarkInk,
    secondaryContainer = SealDark,
    onSecondaryContainer = DarkInk,
    tertiary = VerifiedPassDark,
    onTertiary = DarkroomGround,
    tertiaryContainer = VerifiedPassBgDark,
    onTertiaryContainer = VerifiedPassDark,
    background = DarkroomGround,
    onBackground = DarkInk,
    surface = DarkroomGround,
    onSurface = DarkInk,
    surfaceVariant = DarkPlateSoft,
    onSurfaceVariant = DarkInkMuted,
    surfaceContainerLowest = DarkroomGround,
    surfaceContainerLow = DarkPlateSoft,
    surfaceContainer = DarkPlate,
    surfaceContainerHigh = DarkCoolDrift,
    surfaceContainerHighest = DarkWarmDrift,
    outline = DarkInk,
    outlineVariant = HairlineDark,
    error = ErrorDark,
    onError = DarkroomGround,
    errorContainer = ErrorBgDark,
    onErrorContainer = ErrorDark,
)

@Immutable
data class ProofPlateExtendedColors(
    val hairline: Color,
    val sealContainer: Color,
    val sealBorder: Color,
    val onSealContainer: Color,
    val plateWarmDrift: Color,
    val plateCoolDrift: Color,
    val verifiedInk: Color,
    val verifiedContainer: Color,
    val cautionInk: Color,
    val cautionContainer: Color,
    val viewfinderBg: Color,
    val viewfinderInk: Color,
    val viewfinderQuadActive: Color,
    val viewfinderQuadLocked: Color,
)

val LightProofPlateExtended = ProofPlateExtendedColors(
    hairline = HairlineLight,
    sealContainer = SealPeriwinkle,
    sealBorder = SealBorderLight,
    onSealContainer = PlateInk,
    plateWarmDrift = WarmDrift,
    plateCoolDrift = CoolDrift,
    verifiedInk = VerifiedPassLight,
    verifiedContainer = VerifiedPassBgLight,
    cautionInk = CautionLight,
    cautionContainer = CautionBgLight,
    viewfinderBg = PlateInk,
    viewfinderInk = UncoatedGround,
    viewfinderQuadActive = Color(0xFFF2A922),
    viewfinderQuadLocked = Color(0xFFFFC947),
)

val DarkProofPlateExtended = ProofPlateExtendedColors(
    hairline = HairlineDark,
    sealContainer = SealDark,
    sealBorder = SealBorderDark,
    onSealContainer = DarkInk,
    plateWarmDrift = DarkWarmDrift,
    plateCoolDrift = DarkCoolDrift,
    verifiedInk = VerifiedPassDark,
    verifiedContainer = VerifiedPassBgDark,
    cautionInk = CautionDark,
    cautionContainer = CautionBgDark,
    viewfinderBg = Color(0xFF0D0E10),
    viewfinderInk = DarkInk,
    viewfinderQuadActive = Color(0xFFF2A922),
    viewfinderQuadLocked = Color(0xFFFFC947),
)
