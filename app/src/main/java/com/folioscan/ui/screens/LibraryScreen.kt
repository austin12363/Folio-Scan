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
import com.folioscan.ui.components.ProofCautionBanner
import com.folioscan.ui.components.ProofHairlineTab
import com.folioscan.ui.components.ProofPlateCanvas
import com.folioscan.ui.components.ProofPlateOutlineButton
import com.folioscan.ui.components.ProofPlatePrimaryButton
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
    onImportImage: (() -> Unit)? = null,
    onOpenSetup: (() -> Unit)? = null,
) {
    val filteredDocs = remember(docs, searchQuery, selectedFilter) {
        val q = searchQuery.trim().lowercase()
        docs.filter { doc ->
            val matchesFilter = selectedFilter == "All" || doc.categories.contains(selectedFilter)
            val matchesQuery = q.isEmpty() ||
                doc.title.lowercase().contains(q) ||
                doc.meta.lowercase().contains(q) ||
                doc.plate.lowercase().contains(q)
            matchesFilter && matchesQuery
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar: Wordmark + circular LOCAL PROOF seal + active engine telemetry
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
                    tokens = listOf(
                        activeModel.token,
                        if (activeModel.installed) "READY" else "NOT INSTALLED",
                        "${docs.size} SCAN${if (docs.size == 1) "" else "S"}",
                    ),
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
            HairlineDivider()

            // Search + category filter tabs (shown when library has at least 1 real scan)
            if (docs.isNotEmpty()) {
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
                                    text = "Filter scans by title or token",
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
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 96.dp),
            ) {
                if (!activeModel.installed) {
                    item(key = "engine_missing_banner") {
                        ProofCautionBanner(
                            message = "${activeModel.name} weights are not downloaded yet.",
                            actionLabel = "Setup",
                            onAction = onOpenSetup ?: onSealClick,
                            modifier = Modifier.padding(top = 14.dp),
                        )
                    }
                }

                when {
                    docs.isEmpty() -> {
                        item(key = "true_empty_state") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 28.dp),
                            ) {
                                CrosshairPlateFrame(
                                    backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
                                    contentPadding = 18.dp,
                                    showAllCorners = true,
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Text(
                                            text = "No scans yet",
                                            style = MaterialTheme.typography.headlineSmall,
                                            color = MaterialTheme.colorScheme.onBackground,
                                        )
                                        Text(
                                            text = "Photograph a printed page or import an image to extract editable text, tables, and Markdown locally on this device.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        ProofPlatePrimaryButton(
                                            text = "Scan Paper",
                                            onClick = onScanClick,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        if (onImportImage != null) {
                                            ProofPlateOutlineButton(
                                                text = "Import Image",
                                                onClick = onImportImage,
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                        }
                                        if (onOpenSetup != null) {
                                            ProofPlateOutlineButton(
                                                text = "Open Setup Guide",
                                                onClick = onOpenSetup,
                                                borderColor = FolioScanTokens.colors.hairline,
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    filteredDocs.isEmpty() -> {
                        item(key = "filtered_empty_state") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    text = "No scans match \"$searchQuery\"",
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
                    }

                    else -> {
                        items(items = filteredDocs, key = { it.id }) { doc ->
                            val effectivePass = doc.isPass || (doc.regions.isNotEmpty() && doc.regions.all { it.verified })
                            PlateListRow(
                                doc = doc,
                                isPass = effectivePass,
                                onClick = { onDocClick(doc.id) },
                            )
                            HairlineDivider()
                        }
                    }
                }
            }
        }

        // Sharp rectangular Scan Paper FAB (single primary action)
        if (docs.isNotEmpty()) {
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
                text = "${doc.plate} · ${doc.pages} PAGE${if (doc.pages == 1) "" else "S"}",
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

@Preview(name = "Library Empty — Light", showBackground = true, widthDp = 390, heightDp = 768)
@Preview(
    name = "Library Empty — Dark",
    showBackground = true,
    widthDp = 390,
    heightDp = 768,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun LibraryScreenEmptyPreview() {
    FolioScanTheme {
        ProofPlateCanvas(modifier = Modifier.fillMaxSize()) {
            LibraryScreen(
                docs = emptyList(),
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
                onImportImage = {},
                onOpenSetup = {},
            )
        }
    }
}

@Preview(name = "Library Populated — Light", showBackground = true, widthDp = 390, heightDp = 768)
@Composable
private fun LibraryScreenPopulatedPreview() {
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
