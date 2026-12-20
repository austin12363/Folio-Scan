package com.folioscan.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

// Sharp architectural plate geometry for actions, plates, and sheets.
// Circular / pill shapes stay reserved for the LOCAL PROOF seal and Material 3 nav indicator.
val FolioScanShapes = Shapes(
    extraSmall = RoundedCornerShape(0.dp),
    small = RoundedCornerShape(0.dp),
    medium = RoundedCornerShape(0.dp),
    large = RoundedCornerShape(0.dp),
    extraLarge = RoundedCornerShape(0.dp),
)

val SealShape = RoundedCornerShape(percent = 50)
val NavIndicatorShape = RoundedCornerShape(percent = 50)
