package com.folioscan.ui.screens

import android.content.res.Configuration
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.folioscan.ui.FolioScanSampleData
import com.folioscan.ui.ModelInfo
import com.folioscan.ui.ScanDoc
import com.folioscan.ui.ThumbKind
import com.folioscan.ui.components.CrosshairPlateFrame
import com.folioscan.ui.components.HairlineDivider
import com.folioscan.ui.components.LocalProofSeal
import com.folioscan.ui.components.MonoTokenBar
import com.folioscan.ui.components.ProofCameraIcon
import com.folioscan.ui.components.ProofHairlineTab
import com.folioscan.ui.components.ProofPlateCanvas
import com.folioscan.ui.components.ProofPlateOutlineButton
import com.folioscan.ui.components.ProofSealBadge
import com.folioscan.ui.components.ProofSearchIcon
import com.folioscan.ui.components.SealBadgeTone
import com.folioscan.ui.theme.FolioScanTheme
import com.folioscan.ui.theme.FolioScanTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun LibraryScreen(
    docs: List<ScanDoc>,
    activeModel: ModelInfo,
    searchQuery: String,
    selectedFilter: String,
    eqVerified: Boolean,
    onSearchChange: (String) -> Unit,
    onFilterSelect: (String) -> Unit,
    onResetFilters: () -> Unit,
    onDocClick: (String) -> Unit,
    onActiveProofClick: () -> Unit,
    onSealClick: () -> Unit,
    onScanClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val filteredDocs = remember(docs, searchQuery, selectedFilter) {
        val q = searchQuery.trim().lowercase()
        docs.filter { doc ->
            val matchesFilter = selectedFilter == "All" || doc.categories.contains(selectedFilter)
            val matchesQuery = q.isEmpty() ||
                doc.title.lowercase().contains(q) ||
                doc.meta.lowercase().contains(q)
            matchesFilter && matchesQuery
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar: Wordmark + circular LOCAL PROOF seal + monospace token bar
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 12.dp),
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
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    LocalProofSeal(onClick = onSealClick)
                }
                MonoTokenBar(
                    tokens = listOf(activeModel.token, "${activeModel.ramLabel} RAM", "300 DPI"),
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
            HairlineDivider()

            // Underlined search field + hairline category tabs
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 18.dp, top = 10.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ProofSearchIcon(
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = "Filter archive by title or token",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = onSearchChange,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.onBackground,
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.onBackground),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                HairlineDivider(color = MaterialTheme.colorScheme.onBackground)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .selectableGroup()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    FolioScanSampleData.filterTabs.forEach { tab ->
                        ProofHairlineTab(
                            label = tab,
                            selected = selectedFilter == tab,
                            onClick = { onFilterSelect(tab) },
                        )
                    }
                }
            }
            HairlineDivider()

            // Scrollable plate list + Active Proof preview strip
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 92.dp),
            ) {
                if (filteredDocs.isEmpty()) {
                    item(key = "empty_state") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = "No plates match \"$searchQuery\"",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Check title spelling or clear the active filter.",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            ProofPlateOutlineButton(
                                text = "Reset Filters",
                                onClick = onResetFilters,
                            )
                        }
                        HairlineDivider()
                    }
                } else {
                    items(items = filteredDocs, key = { it.id }) { doc ->
                        val effectivePass = doc.isPass || (doc.id == "chem" && eqVerified)
                        PlateListRow(
                            doc = doc,
                            isPass = effectivePass,
                            onClick = { onDocClick(doc.id) },
                        )
                        HairlineDivider()
                    }
                }

                item(key = "active_proof") {
                    ActiveProofStrip(
                        onClick = onActiveProofClick,
                        modifier = Modifier.padding(top = 16.dp),
                    )
                }
            }
        }

        // Sharp rectangular Scan Paper FAB (single primary action)
        FloatingActionButton(
            onClick = onScanClick,
            shape = MaterialTheme.shapes.small,
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            elevation = FloatingActionButtonDefaults.elevation(
                defaultElevation = 6.dp,
                pressedElevation = 2.dp,
            ),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .heightIn(min = 52.dp),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                ProofCameraIcon(
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "SCAN PAPER",
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun PlateListRow(
    doc: ScanDoc,
    isPass: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .clickable(onClick = onClick)
            .semantics { role = Role.Button }
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CrosshairPlateFrame(
            modifier = Modifier.size(width = 52.dp, height = 64.dp),
            backgroundColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            contentPadding = if (doc.processedImagePath.isNullOrBlank()) 6.dp else 1.dp,
        ) {
            val isInspection = LocalInspectionMode.current
            val thumbBitmap by produceState(
                initialValue = null as android.graphics.Bitmap?,
                key1 = doc.processedImagePath,
                key2 = isInspection,
            ) {
                val path = doc.processedImagePath
                if (!isInspection && !path.isNullOrBlank()) {
                    value = withContext(Dispatchers.IO) {
                        val file = File(path)
                        if (file.isFile) {
                            val opts = BitmapFactory.Options().apply { inSampleSize = 8 }
                            BitmapFactory.decodeFile(file.absolutePath, opts)
                        } else {
                            null
                        }
                    }
                } else {
                    value = null
                }
            }

            if (thumbBitmap != null) {
                Image(
                    bitmap = thumbBitmap!!.asImageBitmap(),
                    contentDescription = doc.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                PlateThumbnailSkeleton(kind = doc.thumb)
            }
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "${doc.plate} · ${doc.pages} PAGES",
                style = FolioScanTokens.mono.tokenBar,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = doc.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = doc.meta,
                style = FolioScanTokens.mono.tokenBar,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        ProofSealBadge(
            label = if (isPass) "PASS" else "CHECK",
            tone = if (isPass) SealBadgeTone.SEAL else SealBadgeTone.CAUTION,
        )
    }
}

@Composable
private fun PlateThumbnailSkeleton(kind: ThumbKind) {
    val ink = MaterialTheme.colorScheme.onBackground
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        when (kind) {
            ThumbKind.MATH -> {
                Box(modifier = Modifier.fillMaxWidth(0.82f).height(2.dp).background(ink.copy(alpha = 0.78f)))
                Box(modifier = Modifier.fillMaxWidth().height(2.dp).background(ink.copy(alpha = 0.3f)))
                Box(modifier = Modifier.fillMaxWidth(0.58f).height(2.dp).background(ink.copy(alpha = 0.3f)))
                Box(modifier = Modifier.fillMaxWidth(0.74f).height(2.dp).background(ink.copy(alpha = 0.78f)))
            }
            ThumbKind.MIXED -> {
                Box(modifier = Modifier.fillMaxWidth(0.65f).height(2.dp).background(ink.copy(alpha = 0.78f)))
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .border(1.dp, muted.copy(alpha = 0.72f)),
                )
                Box(modifier = Modifier.fillMaxWidth().height(2.dp).background(ink.copy(alpha = 0.3f)))
            }
            ThumbKind.TABLE -> {
                Box(modifier = Modifier.fillMaxWidth(0.74f).height(2.dp).background(ink.copy(alpha = 0.78f)))
                Box(modifier = Modifier.fillMaxWidth().height(2.dp).background(ink.copy(alpha = 0.3f)))
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .border(1.dp, muted.copy(alpha = 0.72f)),
                )
            }
        }
    }
}

@Composable
private fun ActiveProofStrip(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    CrosshairPlateFrame(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .semantics { role = Role.Button },
        backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
        contentPadding = 12.dp,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "ACTIVE PROOF · PLATE 01",
                    style = FolioScanTokens.mono.tokenBar,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "1:1 SCALE",
                    style = FolioScanTokens.mono.tokenBar,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Mini merged table snapshot
                CompactProofTable(modifier = Modifier.weight(1f))

                // Hairline-divided equation preview
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(54.dp)
                            .background(FolioScanTokens.colors.hairline),
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "∫ e⁻ˣ² dx = √π",
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontFamily = FontFamily.Serif,
                            ),
                            color = MaterialTheme.colorScheme.onBackground,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "NATIVE OMML",
                            style = FolioScanTokens.mono.sealStamp,
                            color = FolioScanTokens.colors.verifiedInk,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactProofTable(modifier: Modifier = Modifier) {
    val hairline = FolioScanTokens.colors.hairline
    val headerBg = MaterialTheme.colorScheme.surfaceContainerLow

    Column(
        modifier = modifier.border(1.dp, hairline),
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            TableCell(
                text = "Id",
                isHeader = true,
                modifier = Modifier.weight(0.9f).background(headerBg),
            )
            Column(modifier = Modifier.weight(2f)) {
                TableCell(
                    text = "W/mK",
                    isHeader = true,
                    modifier = Modifier.fillMaxWidth().background(headerBg),
                )
                Row(modifier = Modifier.fillMaxWidth()) {
                    TableCell(
                        text = "A",
                        isHeader = true,
                        modifier = Modifier.weight(1f).background(headerBg),
                    )
                    TableCell(
                        text = "B",
                        isHeader = true,
                        modifier = Modifier.weight(1f).background(headerBg),
                    )
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            TableCell("Cu", modifier = Modifier.weight(0.9f))
            TableCell("398", modifier = Modifier.weight(1f))
            TableCell("401", modifier = Modifier.weight(1f))
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            TableCell("Al", modifier = Modifier.weight(0.9f))
            TableCell("167", modifier = Modifier.weight(1f))
            TableCell("166", modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun TableCell(
    text: String,
    modifier: Modifier = Modifier,
    isHeader: Boolean = false,
) {
    Box(
        modifier = modifier
            .border(0.5.dp, FolioScanTokens.colors.hairline)
            .padding(horizontal = 4.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = FolioScanTokens.mono.tokenBar.copy(
                fontWeight = if (isHeader) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
        )
    }
}

@Preview(name = "Library — Light", showBackground = true, widthDp = 390, heightDp = 768)
@Preview(
    name = "Library — Dark",
    showBackground = true,
    widthDp = 390,
    heightDp = 768,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun LibraryScreenPreview() {
    FolioScanTheme {
        ProofPlateCanvas(modifier = Modifier.fillMaxSize()) {
            LibraryScreen(
                docs = FolioScanSampleData.docs,
                activeModel = FolioScanSampleData.models.first(),
                searchQuery = "",
                selectedFilter = "All",
                eqVerified = false,
                onSearchChange = {},
                onFilterSelect = {},
                onResetFilters = {},
                onDocClick = {},
                onActiveProofClick = {},
                onSealClick = {},
                onScanClick = {},
            )
        }
    }
}

@Preview(name = "Library Empty — Light", showBackground = true, widthDp = 390, heightDp = 768)
@Composable
private fun LibraryScreenEmptyPreview() {
    FolioScanTheme {
        ProofPlateCanvas(modifier = Modifier.fillMaxSize()) {
            LibraryScreen(
                docs = FolioScanSampleData.docs,
                activeModel = FolioScanSampleData.models.first(),
                searchQuery = "xyz",
                selectedFilter = "All",
                eqVerified = false,
                onSearchChange = {},
                onFilterSelect = {},
                onResetFilters = {},
                onDocClick = {},
                onActiveProofClick = {},
                onSealClick = {},
                onScanClick = {},
            )
        }
    }
}
