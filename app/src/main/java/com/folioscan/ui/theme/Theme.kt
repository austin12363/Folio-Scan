package com.folioscan.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf

val LocalFolioColors = staticCompositionLocalOf { LightFolioExtended }
val LocalFolioCode = staticCompositionLocalOf { DefaultFolioCodeTypography }

@Composable
fun FolioScanTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) FolioDarkColorScheme else FolioLightColorScheme
    val extendedColors = if (darkTheme) DarkFolioExtended else LightFolioExtended

    CompositionLocalProvider(
        LocalFolioColors provides extendedColors,
        LocalFolioCode provides DefaultFolioCodeTypography,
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
    val colors: FolioExtendedColors
        @Composable get() = LocalFolioColors.current

    val code: FolioCodeTypography
        @Composable get() = LocalFolioCode.current
}
