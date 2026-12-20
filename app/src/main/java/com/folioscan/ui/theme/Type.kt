package com.folioscan.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Bundle Public Sans & Roboto Mono in res/font/ when scaffolding Gradle,
// mapping to system sans/monospace fallback during preview.
val GrotesqueFamily: FontFamily = FontFamily.SansSerif
val TokenMonoFamily: FontFamily = FontFamily.Monospace

val FolioScanTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = GrotesqueFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 30.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.75).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = GrotesqueFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.33).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = GrotesqueFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 20.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.3).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = GrotesqueFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = (-0.15).sp,
    ),
    titleSmall = TextStyle(
        fontFamily = GrotesqueFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 13.5.sp,
        lineHeight = 18.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = GrotesqueFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 21.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = GrotesqueFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.5.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = GrotesqueFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = TokenMonoFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 1.2.sp,
        fontFeatureSettings = "tnum",
    ),
    labelMedium = TextStyle(
        fontFamily = TokenMonoFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 1.1.sp,
        fontFeatureSettings = "tnum",
    ),
    labelSmall = TextStyle(
        fontFamily = TokenMonoFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 1.05.sp,
        fontFeatureSettings = "tnum",
    ),
)

@Immutable
data class FolioScanMonoTypography(
    val tokenBar: TextStyle,
    val indexLabel: TextStyle,
    val sealStamp: TextStyle,
    val codeBlock: TextStyle,
)

val DefaultFolioScanMonoTypography = FolioScanMonoTypography(
    tokenBar = TextStyle(
        fontFamily = TokenMonoFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 1.05.sp,
        fontFeatureSettings = "tnum",
    ),
    indexLabel = TextStyle(
        fontFamily = TokenMonoFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 1.1.sp,
        fontFeatureSettings = "tnum",
    ),
    sealStamp = TextStyle(
        fontFamily = TokenMonoFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        lineHeight = 12.sp,
        letterSpacing = 0.85.sp,
        fontFeatureSettings = "tnum",
    ),
    codeBlock = TextStyle(
        fontFamily = TokenMonoFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        lineHeight = 17.sp,
        fontFeatureSettings = "tnum",
    ),
)
