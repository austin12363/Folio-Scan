package com.folioscan.ui.screens

import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.text.format.DateUtils
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.folioscan.ui.FolioSampleData
import com.folioscan.ui.ModelInfo
import com.folioscan.ui.RegionRole
import com.folioscan.ui.ScanDoc
import com.folioscan.ui.components.ElementTagChip
import com.folioscan.ui.components.FolioCard
import com.folioscan.ui.components.SectionHeader
import com.folioscan.ui.components.StatusBanner
import com.folioscan.ui.components.StatusTone
import com.folioscan.ui.theme.FolioScanTheme
import com.folioscan.ui.theme.FolioScanTokens
import com.folioscan.ui.theme.PillShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    docs: List<ScanDoc>,
    activeModel: ModelInfo,
    hasUpdateAvailable: Boolean,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    onDocClick: (String) -> Unit,
    onCancelQueuedDoc: (String) -> Unit,
    onDeleteFailedDoc: (String) -> Unit,
    onScanClick: () -> Unit,
    onImportClick: () -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var searchExpanded by remember { mutableStateOf(false) }

    val queuedOrProcessing = remember(docs) {
        docs.filter { it.processingStatus == "QUEUED" || it.processingStatus == "PROCESSING" }
    }
    val failedDocs = remember(docs) {
        docs.filter { it.processingStatus == "FAILED" }
    }
    val readyDocs = remember(docs, searchQuery) {
        val q = searchQuery.trim().lowercase()
        docs.filter { it.processingStatus == "READY" }.filter { doc ->
            q.isEmpty() ||
                doc.title.lowercase().contains(q) ||
                doc.rawMarkdown.lowercase().contains(q)
        }
    }
    val showSettingsDot = !activeModel.installed || hasUpdateAvailable

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Text(
                            text = "FolioScan",
                            style = MaterialTheme.typography.headlineSmall,
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground,
                    ),
                    actions = {
                        IconButton(
                            onClick = {
                                searchExpanded = !searchExpanded
                                if (!searchExpanded) onSearchChange("")
                            },
                        ) {
                            Icon(
                                imageVector = if (searchExpanded) Icons.Rounded.Close else Icons.Rounded.Search,
                                contentDescription = if (searchExpanded) "Close search" else "Search scans",
                            )
                        }
                        Box {
                            IconButton(onClick = onSettingsClick) {
                                Icon(
                                    imageVector = Icons.Rounded.Settings,
                                    contentDescription = "Settings",
                                )
                            }
                            if (showSettingsDot) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(top = 10.dp, end = 10.dp)
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary),
                                )
                            }
                        }
                    },
                )
                AnimatedVisibility(visible = searchExpanded) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = onSearchChange,
                        singleLine = true,
                        placeholder = { Text("Search titles or extracted text") },
                        leadingIcon = {
                            Icon(Icons.Rounded.Search, contentDescription = null)
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { onSearchChange("") }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                                }
                            }
                        },
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                    )
                }
            }
        },
        floatingActionButton = {
            Column(
                modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SmallFloatingActionButton(
                    onClick = onImportClick,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AddPhotoAlternate,
                        contentDescription = "Import image",
                    )
                }
                ExtendedFloatingActionButton(
                    onClick = onScanClick,
                    icon = { Icon(Icons.Rounded.DocumentScanner, contentDescription = null) },
                    text = { Text("Scan") },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shape = MaterialTheme.shapes.medium,
                )
            }
        },
    ) { innerPadding ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 112.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!activeModel.installed) {
                item(key = "model_missing", span = { GridItemSpan(2) }) {
                    StatusBanner(
                        message = "${activeModel.name} (${activeModel.sizeLabel}) is not downloaded yet.",
                        tone = StatusTone.WARNING,
                        actionLabel = "Download",
                        onAction = onSettingsClick,
                    )
                }
            }

            if (queuedOrProcessing.isNotEmpty()) {
                item(key = "queue_header", span = { GridItemSpan(2) }) {
                    SectionHeader(
                        title = "Processing (${queuedOrProcessing.size})",
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                items(
                    items = queuedOrProcessing,
                    key = { "q_${it.id}" },
                    span = { GridItemSpan(2) },
                ) { doc ->
                    QueueCard(
                        doc = doc,
                        onCancel = { onCancelQueuedDoc(doc.id) },
                        onClick = { onDocClick(doc.id) },
                    )
                }
            }

            if (failedDocs.isNotEmpty()) {
                items(
                    items = failedDocs,
                    key = { "f_${it.id}" },
                    span = { GridItemSpan(2) },
                ) { doc ->
                    FailedScanCard(
                        doc = doc,
                        onDelete = { onDeleteFailedDoc(doc.id) },
                        onClick = { onDocClick(doc.id) },
                    )
                }
            }

            if (docs.isEmpty()) {
                item(key = "empty_library", span = { GridItemSpan(2) }) {
                    EmptyLibraryState(
                        onScanClick = onScanClick,
                        onImportClick = onImportClick,
                    )
                }
            } else if (readyDocs.isEmpty() && searchQuery.isNotBlank()) {
                item(key = "empty_search", span = { GridItemSpan(2) }) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp, horizontal = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "No matching scans",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = "Try a different keyword or clear search.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        TextButton(onClick = { onSearchChange("") }) {
                            Text("Clear search")
                        }
                    }
                }
            } else if (readyDocs.isNotEmpty()) {
                item(key = "recent_header", span = { GridItemSpan(2) }) {
                    SectionHeader(
                        title = "Documents",
                        modifier = Modifier.padding(top = if (queuedOrProcessing.isNotEmpty()) 8.dp else 0.dp),
                    )
                }
                items(items = readyDocs, key = { it.id }) { doc ->
                    DocumentGridCard(
                        doc = doc,
                        onClick = { onDocClick(doc.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun QueueCard(
    doc: ScanDoc,
    onCancel: () -> Unit,
    onClick: () -> Unit,
) {
    FolioCard(
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ScanThumbnail(
                path = doc.processedImagePath,
                title = doc.title,
                modifier = Modifier
                    .size(width = 48.dp, height = 62.dp)
                    .clip(MaterialTheme.shapes.extraSmall),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = doc.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = doc.progressMessage.ifBlank {
                        if (doc.processingStatus == "QUEUED") "Waiting in queue..." else "Extracting..."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (doc.processingStatus == "PROCESSING" && doc.progressPercent > 0) {
                    LinearProgressIndicator(
                        progress = { (doc.progressPercent / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(PillShape),
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(PillShape),
                    )
                }
            }
            TextButton(onClick = onCancel) {
                Text("Cancel")
            }
        }
    }
}

@Composable
private fun FailedScanCard(
    doc: ScanDoc,
    onDelete: () -> Unit,
    onClick: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = doc.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = doc.progressMessage.ifBlank { "Scan could not be completed." },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(onClick = onDelete) {
                Text("Remove", color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DocumentGridCard(
    doc: ScanDoc,
    onClick: () -> Unit,
) {
    val tags = remember(doc.regions) {
        buildList {
            if (doc.regions.any { it.role == RegionRole.TABLE }) add("Table")
            if (doc.regions.any { it.role == RegionRole.EQUATION }) add("Math")
            if (doc.regions.any { it.role == RegionRole.CHART }) add("Chart")
            if (doc.regions.any { it.role == RegionRole.SEAL }) add("Seal")
        }
    }
    val relativeDate = remember(doc.updatedAtEpochMs) {
        if (doc.updatedAtEpochMs <= 0L) {
            "Just now"
        } else {
            DateUtils.getRelativeTimeSpanString(
                doc.updatedAtEpochMs,
                System.currentTimeMillis(),
                DateUtils.MINUTE_IN_MILLIS,
            ).toString()
        }
    }

    Surface(
        color = FolioScanTokens.colors.card,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, FolioScanTokens.colors.divider),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            ScanThumbnail(
                path = doc.processedImagePath,
                title = doc.title,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.86f)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = doc.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${doc.pages} pg · $relativeDate",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (tags.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(top = 2.dp),
                    ) {
                        tags.forEach { tag -> ElementTagChip(label = tag) }
                    }
                }
            }
        }
    }
}

@Composable
fun ScanThumbnail(
    path: String?,
    title: String,
    modifier: Modifier = Modifier,
) {
    val isInspection = LocalInspectionMode.current
    val bitmap by produceState(
        initialValue = null as android.graphics.Bitmap?,
        key1 = path,
        key2 = isInspection,
    ) {
        if (!isInspection && !path.isNullOrBlank()) {
            value = withContext(Dispatchers.IO) {
                val file = File(path)
                if (file.isFile) {
                    val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                    BitmapFactory.decodeFile(file.absolutePath, opts)
                } else {
                    null
                }
            }
        } else {
            value = null
        }
    }

    Box(
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.Description,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier.size(32.dp),
            )
        }
    }
}

@Composable
private fun EmptyLibraryState(
    onScanClick: () -> Unit,
    onImportClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 56.dp, horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.size(64.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.DocumentScanner,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(16.dp),
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "No documents yet",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Text(
            text = "Scan a page or import a photo to extract text, tables, formulas, charts, and seals offline.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = onImportClick,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Import")
            }
            Button(
                onClick = onScanClick,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Icon(Icons.Rounded.DocumentScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Scan page")
            }
        }
    }
}

@Preview(name = "Library Populated — Light", showBackground = true, widthDp = 390, heightDp = 844)
@Preview(
    name = "Library Populated — Dark",
    showBackground = true,
    widthDp = 390,
    heightDp = 844,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun LibraryScreenPreview() {
    FolioScanTheme {
        LibraryScreen(
            docs = FolioSampleData.docs,
            activeModel = FolioSampleData.model,
            hasUpdateAvailable = false,
            searchQuery = "",
            onSearchChange = {},
            onDocClick = {},
            onCancelQueuedDoc = {},
            onDeleteFailedDoc = {},
            onScanClick = {},
            onImportClick = {},
            onSettingsClick = {},
        )
    }
}
