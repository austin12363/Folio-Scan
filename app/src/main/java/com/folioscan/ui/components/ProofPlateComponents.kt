package com.folioscan.ui.components

import android.content.res.Configuration
import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.folioscan.ui.theme.FolioScanTheme
import com.folioscan.ui.theme.FolioScanTokens
import com.folioscan.ui.theme.NavIndicatorShape
import com.folioscan.ui.theme.SealShape
import kotlin.math.min

/**
 * Checks Android's system "Remove animations" setting (ANIMATOR_DURATION_SCALE == 0).
 * Always returns false inside Compose Preview inspection mode.
 */
@Composable
fun rememberReducedMotion(): Boolean {
    if (LocalInspectionMode.current) return false
    val context = LocalContext.current
    return remember(context) {
        try {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        } catch (_: SecurityException) {
            false
        }
    }
}

/**
 * Uncoated Stock (light) / Darkroom Plate (dark) background canvas with subtle warm top-left
 * and cool bottom-right paper drift.
 */
@Composable
fun ProofPlateCanvas(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val ground = MaterialTheme.colorScheme.background
    val warm = FolioScanTokens.colors.plateWarmDrift
    val cool = FolioScanTokens.colors.plateCoolDrift

    Box(
        modifier = modifier
            .background(ground)
            .background(
                Brush.radialGradient(
                    colors = listOf(warm, Color.Transparent),
                    center = Offset(80f, 60f),
                    radius = 900f,
                ),
            )
            .background(
                Brush.radialGradient(
                    colors = listOf(cool, Color.Transparent),
                    center = Offset(980f, 1900f),
                    radius = 1000f,
                ),
            ),
        content = content,
    )
}

/**
 * Crisp 1dp structural horizontal rule.
 */
@Composable
fun HairlineDivider(
    modifier: Modifier = Modifier,
    color: Color = FolioScanTokens.colors.hairline,
    thickness: Dp = 1.dp,
) {
    HorizontalDivider(
        modifier = modifier,
        thickness = thickness,
        color = color,
    )
}

/**
 * Sharp 0dp proof frame marked with 9dp '+' registration crosshairs at requested corners.
 */
@Composable
fun CrosshairPlateFrame(
    modifier: Modifier = Modifier,
    backgroundColor: Color = MaterialTheme.colorScheme.surfaceContainerLowest,
    borderColor: Color = FolioScanTokens.colors.hairline,
    crosshairColor: Color = MaterialTheme.colorScheme.onBackground,
    showAllCorners: Boolean = false,
    contentPadding: Dp = 0.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .background(backgroundColor, MaterialTheme.shapes.small)
            .border(1.dp, borderColor, MaterialTheme.shapes.small),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            content = content,
        )
        Canvas(modifier = Modifier.matchParentSize()) {
            val arm = 4.5.dp.toPx()
            val stroke = 1.1.dp.toPx()
            drawCrosshair(Offset(0f, 0f), arm, stroke, crosshairColor)
            drawCrosshair(Offset(size.width, size.height), arm, stroke, crosshairColor)
            if (showAllCorners) {
                drawCrosshair(Offset(size.width, 0f), arm, stroke, crosshairColor)
                drawCrosshair(Offset(0f, size.height), arm, stroke, crosshairColor)
            }
        }
    }
}

private fun DrawScope.drawCrosshair(
    center: Offset,
    arm: Float,
    strokeWidth: Float,
    color: Color,
) {
    drawLine(
        color = color,
        start = Offset(center.x - arm, center.y),
        end = Offset(center.x + arm, center.y),
        strokeWidth = strokeWidth,
    )
    drawLine(
        color = color,
        start = Offset(center.x, center.y - arm),
        end = Offset(center.x, center.y + arm),
        strokeWidth = strokeWidth,
    )
}

/**
 * Circular periwinkle verification stamp (52dp) with rotating ring text and centered checkmark.
 * Pauses rotation automatically when system Remove Animations is active.
 * Tapping opens Offline Models.
 */
@Composable
fun LocalProofSeal(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = rememberReducedMotion()
    val angle = if (reducedMotion) {
        0f
    } else {
        val transition = rememberInfiniteTransition(label = "sealRotation")
        val animated by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 28_000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "sealAngle",
        )
        animated
    }

    val sealBg = FolioScanTokens.colors.sealContainer
    val sealBorder = FolioScanTokens.colors.sealBorder
    val sealInk = FolioScanTokens.colors.onSealContainer
    val density = LocalDensity.current
    val ringTextSizePx = with(density) { FolioScanTokens.mono.sealStamp.fontSize.toPx() * 0.56f }
    val ringLetterSpacing = 0.14f

    val paint = remember(sealInk, ringTextSizePx) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = sealInk.toArgb()
            textSize = ringTextSizePx
            typeface = android.graphics.Typeface.create(
                android.graphics.Typeface.MONOSPACE,
                android.graphics.Typeface.BOLD,
            )
            letterSpacing = ringLetterSpacing
            textAlign = android.graphics.Paint.Align.LEFT
        }
    }

    Box(
        modifier = modifier
            .size(52.dp)
            .clip(SealShape)
            .background(sealBg, SealShape)
            .border(1.dp, sealBorder, SealShape)
            .clickable(onClick = onClick)
            .semantics {
                contentDescription = "Local proof offline — open model manager"
                role = Role.Button
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val radius = min(size.width, size.height) * 0.345f

            rotate(degrees = angle, pivot = Offset(cx, cy)) {
                val circlePath = android.graphics.Path().apply {
                    addCircle(cx, cy, radius, android.graphics.Path.Direction.CW)
                }
                drawContext.canvas.nativeCanvas.drawTextOnPath(
                    "LOCAL PROOF · 0 B CLOUD · ",
                    circlePath,
                    0f,
                    ringTextSizePx * 0.36f,
                    paint,
                )
            }

            // Crisp centered check mark
            val s = size.minDimension * 0.032f
            val checkPath = Path().apply {
                moveTo(cx - 4.2f * s, cy + 0.2f * s)
                lineTo(cx - 1.1f * s, cy + 3.2f * s)
                lineTo(cx + 4.8f * s, cy - 3.2f * s)
            }
            drawPath(
                path = checkPath,
                color = sealInk,
                style = Stroke(
                    width = 1.5.dp.toPx(),
                    cap = StrokeCap.Square,
                    join = StrokeJoin.Miter,
                ),
            )
        }
    }
}

/**
 * Full-width top-hairline monospace token telemetry bar safe for font_scale 1.3 wrapping.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MonoTokenBar(
    tokens: List<String>,
    modifier: Modifier = Modifier,
    showTopDivider: Boolean = true,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        if (showTopDivider) {
            HairlineDivider()
        }
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 9.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            tokens.forEachIndexed { index, token ->
                Text(
                    text = token.uppercase(),
                    style = FolioScanTokens.mono.tokenBar,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (index < tokens.lastIndex) Modifier.padding(end = 8.dp) else Modifier,
                )
            }
        }
    }
}

enum class SealBadgeTone {
    SEAL,
    PASS,
    CAUTION,
    QUEUED,
}

/**
 * Sharp rectangular status/token badge (PASS, CHECK, ACTIVE, FLAG, GGUF, QUEUED).
 */
@Composable
fun ProofSealBadge(
    label: String,
    tone: SealBadgeTone = SealBadgeTone.SEAL,
    modifier: Modifier = Modifier,
) {
    val (bg, border, ink) = when (tone) {
        SealBadgeTone.SEAL -> Triple(
            FolioScanTokens.colors.sealContainer,
            FolioScanTokens.colors.sealBorder,
            FolioScanTokens.colors.onSealContainer,
        )
        SealBadgeTone.PASS -> Triple(
            FolioScanTokens.colors.verifiedContainer,
            FolioScanTokens.colors.verifiedInk,
            FolioScanTokens.colors.verifiedInk,
        )
        SealBadgeTone.CAUTION -> Triple(
            FolioScanTokens.colors.cautionContainer,
            FolioScanTokens.colors.cautionInk,
            FolioScanTokens.colors.cautionInk,
        )
        SealBadgeTone.QUEUED -> Triple(
            Color.Transparent,
            FolioScanTokens.colors.hairline,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    Box(
        modifier = modifier
            .background(bg, MaterialTheme.shapes.small)
            .border(1.dp, border, MaterialTheme.shapes.small)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label.uppercase(),
            style = FolioScanTokens.mono.sealStamp,
            color = ink,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/**
 * Sharp 0dp primary Plate Ink button (min 48dp height).
 */
@Composable
fun ProofPlatePrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.small,
        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            disabledContainerColor = FolioScanTokens.colors.hairline,
            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        modifier = modifier.heightIn(min = 48.dp),
    ) {
        if (leadingIcon != null) {
            leadingIcon()
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = text.uppercase(),
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Sharp 0dp secondary hairline-outline button (min 48dp height).
 */
@Composable
fun ProofPlateOutlineButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    borderColor: Color = MaterialTheme.colorScheme.onBackground,
    contentColor: Color = MaterialTheme.colorScheme.onBackground,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    OutlinedButton(
        onClick = onClick,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, borderColor),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = Color.Transparent,
            contentColor = contentColor,
        ),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        modifier = modifier.heightIn(min = 48.dp),
    ) {
        if (leadingIcon != null) {
            leadingIcon()
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = text.uppercase(),
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Square hairline icon button with guaranteed 48x48dp minimum touch target.
 */
@Composable
fun ProofPlateIconButton(
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    borderColor: Color = FolioScanTokens.colors.hairline,
    icon: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .size(48.dp)
            .border(1.dp, borderColor, MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .semantics {
                this.contentDescription = contentDescription
                role = Role.Button
            },
        contentAlignment = Alignment.Center,
    ) {
        icon()
    }
}

/**
 * Hairline underlined tab button (48dp min touch height) with 2dp Plate Ink active underline.
 */
@Composable
fun ProofHairlineTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeColor = MaterialTheme.colorScheme.onBackground
    val inactiveColor = MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        modifier = modifier
            .heightIn(min = 48.dp)
            .selectable(
                selected = selected,
                onClick = onClick,
                role = Role.Tab,
            )
            .padding(horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Bottom,
    ) {
        Box(
            modifier = Modifier
                .weight(1f, fill = false)
                .padding(vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) activeColor else inactiveColor,
                maxLines = 1,
                softWrap = false,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(if (selected) activeColor else Color.Transparent),
        )
    }
}

/**
 * Flat 4dp linear progress track (sharp 0dp corners).
 */
@Composable
fun ProofProgressTrack(
    progress: Float,
    modifier: Modifier = Modifier,
    trackColor: Color = FolioScanTokens.colors.hairline,
    fillColor: Color = MaterialTheme.colorScheme.primary,
) {
    val clamped = progress.coerceIn(0f, 1f)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(4.dp)
            .background(trackColor),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(clamped)
                .height(4.dp)
                .background(fillColor),
        )
    }
}

/**
 * Full-border Caution banner (never a side-bar strip) for RAM pressure or equation review flags.
 */
@Composable
fun ProofCautionBanner(
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val bg = FolioScanTokens.colors.cautionContainer
    val ink = FolioScanTokens.colors.cautionInk

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(bg, MaterialTheme.shapes.small)
            .border(1.dp, ink, MaterialTheme.shapes.small)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ProofWarningIcon(tint = ink, modifier = Modifier.size(16.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = ink,
            modifier = Modifier.weight(1f),
        )
        if (actionLabel != null && onAction != null) {
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .widthIn(min = 48.dp)
                    .border(1.dp, ink, MaterialTheme.shapes.small)
                    .clickable(onClick = onAction)
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = actionLabel.uppercase(),
                    style = FolioScanTokens.mono.sealStamp,
                    color = ink,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/**
 * Full-border Verified Pass banner.
 */
@Composable
fun ProofVerifiedBanner(
    message: String,
    modifier: Modifier = Modifier,
) {
    val bg = FolioScanTokens.colors.verifiedContainer
    val ink = FolioScanTokens.colors.verifiedInk

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(bg, MaterialTheme.shapes.small)
            .border(1.dp, ink, MaterialTheme.shapes.small)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ProofCheckIcon(tint = ink, modifier = Modifier.size(16.dp))
        Text(
            text = message.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            color = ink,
        )
    }
}

enum class ProofNavDestination(val label: String) {
    LIBRARY("LIBRARY"),
    SCAN("SCAN"),
    COMPARE("COMPARE"),
    MODELS("MODELS"),
}

/**
 * Material 3 bottom navigation bar themed to Proof Plate:
 * 76dp+ height, edge-to-edge navigation bar inset, 48dp+ hit targets,
 * periwinkle pill indicator, and uppercase monospace labels.
 */
@Composable
fun ProofPlateNavBar(
    selectedDestination: ProofNavDestination,
    onSelect: (ProofNavDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background),
    ) {
        HairlineDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .heightIn(min = 76.dp)
                .selectableGroup()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ProofNavDestination.entries.forEach { dest ->
                val selected = dest == selectedDestination
                val contentColor = if (selected) {
                    MaterialTheme.colorScheme.onBackground
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
                val iconColor = if (selected) {
                    FolioScanTokens.colors.onSealContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 56.dp)
                        .selectable(
                            selected = selected,
                            onClick = { onSelect(dest) },
                            role = Role.Tab,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        )
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
                ) {
                    Box(
                        modifier = Modifier
                            .clip(NavIndicatorShape)
                            .background(
                                if (selected) FolioScanTokens.colors.sealContainer else Color.Transparent,
                                NavIndicatorShape,
                            )
                            .padding(horizontal = 16.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        when (dest) {
                            ProofNavDestination.LIBRARY -> ProofBookIcon(tint = iconColor, modifier = Modifier.size(18.dp))
                            ProofNavDestination.SCAN -> ProofScanIcon(tint = iconColor, modifier = Modifier.size(18.dp))
                            ProofNavDestination.COMPARE -> ProofCompareIcon(tint = iconColor, modifier = Modifier.size(18.dp))
                            ProofNavDestination.MODELS -> ProofModelsIcon(tint = iconColor, modifier = Modifier.size(18.dp))
                        }
                    }
                    Text(
                        text = dest.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = contentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/* ─── Consistent 1.6dp Stroke Vector Icons (matching design/folioscan-design.html) ─── */

@Composable
fun ProofBookIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val u = size.minDimension / 24f
        val stroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Square, join = StrokeJoin.Miter)
        val path = Path().apply {
            moveTo(4f * u, 19.5f * u)
            lineTo(4f * u, 4.5f * u)
            cubicTo(4f * u, 3.1f * u, 5.1f * u, 2f * u, 6.5f * u, 2f * u)
            lineTo(20f * u, 2f * u)
            lineTo(20f * u, 22f * u)
            lineTo(6.5f * u, 22f * u)
            cubicTo(5.1f * u, 22f * u, 4f * u, 20.9f * u, 4f * u, 19.5f * u)
            cubicTo(4f * u, 18.1f * u, 5.1f * u, 17f * u, 6.5f * u, 17f * u)
            lineTo(20f * u, 17f * u)
        }
        drawPath(path, color = tint, style = stroke)
    }
}

@Composable
fun ProofScanIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val u = size.minDimension / 24f
        val stroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Square, join = StrokeJoin.Miter)
        val corners = Path().apply {
            moveTo(4f * u, 8f * u); lineTo(4f * u, 4f * u); lineTo(8f * u, 4f * u)
            moveTo(20f * u, 8f * u); lineTo(20f * u, 4f * u); lineTo(16f * u, 4f * u)
            moveTo(4f * u, 16f * u); lineTo(4f * u, 20f * u); lineTo(8f * u, 20f * u)
            moveTo(20f * u, 16f * u); lineTo(20f * u, 20f * u); lineTo(16f * u, 20f * u)
        }
        drawPath(corners, color = tint, style = stroke)
        drawLine(tint, Offset(7f * u, 12f * u), Offset(17f * u, 12f * u), strokeWidth = 1.6.dp.toPx())
    }
}

@Composable
fun ProofCompareIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val u = size.minDimension / 24f
        val stroke = Stroke(width = 1.6.dp.toPx())
        drawRect(tint, Offset(3f * u, 3f * u), Size(18f * u, 18f * u), style = stroke)
        drawLine(tint, Offset(12f * u, 3f * u), Offset(12f * u, 21f * u), strokeWidth = 1.6.dp.toPx())
    }
}

@Composable
fun ProofModelsIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val u = size.minDimension / 24f
        val stroke = Stroke(width = 1.6.dp.toPx())
        drawRect(tint, Offset(4f * u, 4f * u), Size(16f * u, 16f * u), style = stroke)
        drawRect(tint, Offset(9f * u, 9f * u), Size(6f * u, 6f * u), style = stroke)
        val w = 1.6.dp.toPx()
        drawLine(tint, Offset(9f * u, 1.5f * u), Offset(9f * u, 4f * u), w)
        drawLine(tint, Offset(15f * u, 1.5f * u), Offset(15f * u, 4f * u), w)
        drawLine(tint, Offset(9f * u, 20f * u), Offset(9f * u, 22.5f * u), w)
        drawLine(tint, Offset(15f * u, 20f * u), Offset(15f * u, 22.5f * u), w)
    }
}

@Composable
fun ProofCameraIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val u = size.minDimension / 24f
        val stroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Square, join = StrokeJoin.Miter)
        val body = Path().apply {
            moveTo(14.5f * u, 4f * u)
            lineTo(9.5f * u, 4f * u)
            lineTo(7f * u, 7f * u)
            lineTo(3.5f * u, 7f * u)
            lineTo(3.5f * u, 19.5f * u)
            lineTo(20.5f * u, 19.5f * u)
            lineTo(20.5f * u, 7f * u)
            lineTo(17f * u, 7f * u)
            close()
        }
        drawPath(body, color = tint, style = stroke)
        drawCircle(tint, radius = 3.2f * u, center = Offset(12f * u, 13.2f * u), style = stroke)
    }
}

@Composable
fun ProofSearchIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val u = size.minDimension / 24f
        val w = 1.6.dp.toPx()
        drawCircle(tint, radius = 7.5f * u, center = Offset(11f * u, 11f * u), style = Stroke(w))
        drawLine(tint, Offset(21f * u, 21f * u), Offset(16.6f * u, 16.6f * u), strokeWidth = w, cap = StrokeCap.Square)
    }
}

@Composable
fun ProofBackIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val u = size.minDimension / 24f
        val path = Path().apply {
            moveTo(15f * u, 18f * u)
            lineTo(9f * u, 12f * u)
            lineTo(15f * u, 6f * u)
        }
        drawPath(path, color = tint, style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Square, join = StrokeJoin.Miter))
    }
}

@Composable
fun ProofCloseIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val u = size.minDimension / 24f
        val w = 1.6.dp.toPx()
        drawLine(tint, Offset(6f * u, 6f * u), Offset(18f * u, 18f * u), strokeWidth = w, cap = StrokeCap.Square)
        drawLine(tint, Offset(18f * u, 6f * u), Offset(6f * u, 18f * u), strokeWidth = w, cap = StrokeCap.Square)
    }
}

@Composable
fun ProofCheckIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val u = size.minDimension / 24f
        val path = Path().apply {
            moveTo(20f * u, 6f * u)
            lineTo(9f * u, 17f * u)
            lineTo(4f * u, 12f * u)
        }
        drawPath(path, color = tint, style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Square, join = StrokeJoin.Miter))
    }
}

@Composable
fun ProofCopyIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val u = size.minDimension / 24f
        val stroke = Stroke(1.6.dp.toPx())
        drawRect(tint, Offset(9f * u, 9f * u), Size(12.5f * u, 12.5f * u), style = stroke)
        val back = Path().apply {
            moveTo(5f * u, 15f * u)
            lineTo(3.5f * u, 15f * u)
            lineTo(3.5f * u, 3.5f * u)
            lineTo(15f * u, 3.5f * u)
            lineTo(15f * u, 5f * u)
        }
        drawPath(back, color = tint, style = stroke)
    }
}

@Composable
fun ProofReplayIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val u = size.minDimension / 24f
        val stroke = Stroke(1.6.dp.toPx(), cap = StrokeCap.Square, join = StrokeJoin.Miter)
        drawArc(
            color = tint,
            startAngle = -140f,
            sweepAngle = 290f,
            useCenter = false,
            topLeft = Offset(3.5f * u, 3.5f * u),
            size = Size(17f * u, 17f * u),
            style = stroke,
        )
        val arrow = Path().apply {
            moveTo(3.5f * u, 3.5f * u)
            lineTo(3.5f * u, 8.5f * u)
            lineTo(8.5f * u, 8.5f * u)
        }
        drawPath(arrow, color = tint, style = stroke)
    }
}

@Composable
fun ProofWarningIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val u = size.minDimension / 24f
        val stroke = Stroke(1.6.dp.toPx(), cap = StrokeCap.Square, join = StrokeJoin.Miter)
        val tri = Path().apply {
            moveTo(12f * u, 3.5f * u)
            lineTo(21f * u, 19.5f * u)
            lineTo(3f * u, 19.5f * u)
            close()
        }
        drawPath(tri, color = tint, style = stroke)
        drawLine(tint, Offset(12f * u, 9.5f * u), Offset(12f * u, 14f * u), strokeWidth = 1.6.dp.toPx())
        drawCircle(tint, radius = 0.9f * u, center = Offset(12f * u, 16.8f * u))
    }
}

@Preview(name = "Proof Plate Components — Light", showBackground = true, widthDp = 390)
@Preview(
    name = "Proof Plate Components — Dark",
    showBackground = true,
    widthDp = 390,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun ProofPlateComponentsPreview() {
    FolioScanTheme {
        ProofPlateCanvas(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "FolioScan",
                        style = MaterialTheme.typography.displaySmall,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    LocalProofSeal(onClick = {})
                }
                MonoTokenBar(tokens = listOf("PADDLE-VL-1.6", "1.3 GB RAM", "300 DPI"))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ProofSealBadge("PASS", SealBadgeTone.PASS)
                    ProofSealBadge("CHECK", SealBadgeTone.CAUTION)
                    ProofSealBadge("GGUF", SealBadgeTone.SEAL)
                    ProofSealBadge("QUEUED", SealBadgeTone.QUEUED)
                }
                CrosshairPlateFrame(
                    contentPadding = 12.dp,
                    showAllCorners = true,
                ) {
                    Text(
                        text = "Crosshair registered plate frame",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
                ProofCautionBanner(
                    message = "Eq. 2 subscript check pending",
                    actionLabel = "Verify",
                    onAction = {},
                )
                ProofPlateNavBar(
                    selectedDestination = ProofNavDestination.LIBRARY,
                    onSelect = {},
                )
            }
        }
    }
}
