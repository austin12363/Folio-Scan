package com.folioscan.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf

val LocalProofPlateColors = staticCompositionLocalOf { LightProofPlateExtended }
val LocalProofPlateMono = staticCompositionLocalOf { DefaultFolioScanMonoTypography }

@Composable
fun FolioScanTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) ProofPlateDarkColorScheme else ProofPlateLightColorScheme
    val extendedColors = if (darkTheme) DarkProofPlateExtended else LightProofPlateExtended

    CompositionLocalProvider(
        LocalProofPlateColors provides extendedColors,
        LocalProofPlateMono provides DefaultFolioScanMonoTypography,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = FolioScanTypography,
            shapes = FolioScanShapes,
            content = content,
        )
    }
}

object FolioScanTokens {
    val colors: ProofPlateExtendedColors
        @Composable get() = LocalProofPlateColors.current

    val mono: FolioScanMonoTypography
        @Composable get() = LocalProofPlateMono.current
}
