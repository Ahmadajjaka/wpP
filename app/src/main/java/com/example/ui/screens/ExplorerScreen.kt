package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.storage.AdvancedSearchFilter
import com.example.core.storage.ExplorerCategory
import com.example.core.storage.FileNode
import com.example.core.storage.SortField
import com.example.core.storage.SortOrder
import com.example.data.db.FavoriteEntity
import com.example.ui.components.Layered3DIconBadge
import com.example.ui.components.formatBytes
import com.example.ui.components.formatTimestamp
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusEmerald
import com.example.ui.theme.StatusViolet
import com.example.ui.viewmodel.ExplorerUiState

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ExplorerScreen(
    state: ExplorerUiState,
    favorites: List<FavoriteEntity>,
    showHiddenFiles: Boolean,
    onNavigateUp: () -> Boolean,
    onOpenNode: (FileNode) -> Unit,
    onToggleSelect: (String) -> Unit,
    onClearSelection: () -> Unit,
    onSelectAll: () -> Unit,
    onSortChanged: (SortField, SortOrder) -> Unit,
    onToggleHiddenFiles: (Boolean) -> Unit,
    onToggleSearch: (Boolean) -> Unit,
    onRunSearch: (AdvancedSearchFilter) -> Unit,
    onCreateFolder: (String) -> Unit,
    onRenameNode: (FileNode, String) -> Unit,
    onDeleteSelected: () -> Unit,
    onStageClipboard: (Boolean) -> Unit,
    onPasteHere: () -> Unit,
    onComputeSize: (FileNode) -> Unit,
    onToggleFavorite: (FileNode) -> Unit,
    onCompressSelected: (List<FileNode>) -> Unit,
    onSmartInspectNode: (FileNode) -> Unit,
    onShareNodes: (List<FileNode>) -> Intent?,
    onMountSaf: () -> Unit,
    onPickMedia: () -> Unit
) {
    val strings = LocalAppStrings.current
    val context = LocalContext.current

    var showSortMenu by remember { mutableStateOf(false) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<FileNode?>(null) }
    var renameText by remember { mutableStateOf("") }
    var searchQuery by remember(state.searchFilter.query) { mutableStateOf(state.searchFilter.query) }
    var searchCategory by remember { mutableStateOf("ALL") }
    var searchMinSizeMb by remember { mutableIntStateOf(0) }
    var inspectedNode by remember(state.items) { mutableStateOf(state.items.firstOrNull()) }

    BackHandler(enabled = state.selectedIds.isNotEmpty() || state.isSearchMode) {
        when {
            state.selectedIds.isNotEmpty() -> onClearSelection()
            state.isSearchMode -> onToggleSearch(false)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = if (state.selectedIds.isNotEmpty()) {
                                "${state.selectedIds.size} ${strings.selectedCount}"
                            } else state.title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        state.currentLocalDir?.let { dir ->
                            Text(
                                text = dir.name,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                },
                navigationIcon = {
                    if (state.selectedIds.isNotEmpty()) {
                        IconButton(onClick = onClearSelection) {
                            Icon(Icons.Rounded.Close, contentDescription = strings.cancel)
                        }
                    } else {
                        IconButton(onClick = { onNavigateUp() }) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                actions = {
                    if (state.selectedIds.isNotEmpty()) {
                        IconButton(onClick = onSelectAll) {
                            Icon(Icons.Rounded.SelectAll, contentDescription = "Select all")
                        }
                    } else {
                        IconButton(onClick = { onToggleSearch(!state.isSearchMode) }) {
                            Icon(Icons.Rounded.Search, contentDescription = strings.searchFiles)
                        }
                        IconButton(onClick = onMountSaf) {
                            Icon(Icons.Rounded.FolderShared, contentDescription = strings.grantSafAccess)
                        }
                        Box {
                            IconButton(onClick = { showSortMenu = true }) {
                                Icon(Icons.Rounded.Sort, contentDescription = strings.sortBy)
                            }
                            DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                                listOf(
                                    SortField.NAME to strings.sortName,
                                    SortField.SIZE to strings.sortSize,
                                    SortField.DATE to strings.sortDate,
                                    SortField.TYPE to strings.sortType
                                ).forEach { (field, label) ->
                                    DropdownMenuItem(
                                        text = { Text(label) },
                                        leadingIcon = {
                                            if (state.sortField == field) Icon(Icons.Rounded.Check, contentDescription = null)
                                        },
                                        onClick = {
                                            val nextOrder = if (state.sortField == field && state.sortOrder == SortOrder.ASC) {
                                                SortOrder.DESC
                                            } else SortOrder.ASC
                                            onSortChanged(field, nextOrder)
                                            showSortMenu = false
                                        }
                                    )
                                }
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text(strings.showHidden) },
                                    trailingIcon = {
                                        Checkbox(checked = showHiddenFiles, onCheckedChange = null)
                                    },
                                    onClick = {
                                        onToggleHiddenFiles(!showHiddenFiles)
                                        showSortMenu = false
                                    }
                                )
                            }
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            if (state.currentLocalDir != null || state.currentSafUri != null) {
                FloatingActionButton(
                    onClick = {
                        newFolderName = ""
                        showCreateFolderDialog = true
                    },
                    modifier = Modifier.testTag("create_folder_fab")
                ) {
                    Icon(Icons.Rounded.CreateNewFolder, contentDescription = strings.createFolder)
                }
            }
        },
        bottomBar = {
            if (state.selectedIds.isNotEmpty()) {
                val selectedNodes = state.items.filter { it.id in state.selectedIds }
                Surface(tonalElevation = 6.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        IconButton(onClick = { onStageClipboard(false) }) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = strings.copy)
                        }
                        IconButton(onClick = { onStageClipboard(true) }) {
                            Icon(Icons.Rounded.DriveFileMove, contentDescription = strings.move)
                        }
                        if (selectedNodes.size == 1) {
                            IconButton(onClick = {
                                val single = selectedNodes.first()
                                renameTarget = single
                                renameText = single.name
                            }) {
                                Icon(Icons.Rounded.Edit, contentDescription = strings.rename)
                            }
                            if (selectedNodes.first().isDirectory) {
                                IconButton(onClick = { onComputeSize(selectedNodes.first()) }) {
                                    Icon(Icons.Rounded.Calculate, contentDescription = strings.computeSize)
                                }
                            } else {
                                IconButton(onClick = { onSmartInspectNode(selectedNodes.first()) }) {
                                    Icon(Icons.Rounded.AutoFixHigh, contentDescription = strings.inspectFile)
                                }
                            }
                        }
                        IconButton(onClick = { onCompressSelected(selectedNodes) }) {
                            Icon(Icons.Rounded.Archive, contentDescription = strings.compressFiles)
                        }
                        IconButton(onClick = {
                            onShareNodes(selectedNodes)?.let { intent ->
                                context.startActivity(Intent.createChooser(intent, strings.share))
                            }
                        }) {
                            Icon(Icons.Rounded.Share, contentDescription = strings.share)
                        }
                        IconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = strings.delete)
                        }
                    }
                }
            } else if (state.clipboard != null && (state.currentLocalDir != null || state.currentSafUri != null)) {
                Surface(tonalElevation = 6.dp, color = MaterialTheme.colorScheme.primaryContainer) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${state.clipboard.nodes.size} ${strings.selectedCount}",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Button(onClick = onPasteHere) {
                            Icon(Icons.Rounded.ContentPaste, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(strings.pasteHere)
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (state.isSearchMode) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = {
                            searchQuery = it
                            onRunSearch(
                                AdvancedSearchFilter(
                                    query = it,
                                    categoryFilter = searchCategory,
                                    minSizeMb = searchMinSizeMb,
                                    includeHidden = showHiddenFiles
                                )
                            )
                        },
                        label = { Text(strings.searchFiles) },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("explorer_search_input")
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(listOf("ALL", "ARCHIVE", "DOCUMENT", "IMAGE", "APK")) { cat ->
                            FilterChip(
                                selected = searchCategory == cat,
                                onClick = {
                                    searchCategory = cat
                                    onRunSearch(
                                        AdvancedSearchFilter(searchQuery, cat, searchMinSizeMb, showHiddenFiles)
                                    )
                                },
                                label = { Text(cat) }
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val sizeOptions = listOf(
                            0 to (if (strings.isArabic) "كل الأحجام" else "Any Size"),
                            10 to "≥ 10 MB",
                            50 to "≥ 50 MB",
                            100 to "≥ 100 MB"
                        )
                        items(sizeOptions) { (sizeMb, label) ->
                            FilterChip(
                                selected = searchMinSizeMb == sizeMb,
                                onClick = {
                                    searchMinSizeMb = sizeMb
                                    onRunSearch(
                                        AdvancedSearchFilter(searchQuery, searchCategory, sizeMb, showHiddenFiles)
                                    )
                                },
                                label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }
            }

            if (state.isLoading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            if (state.needsSafAccessPrompt) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = strings.storageAccessBannerTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = strings.storageAccessBannerBody,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onMountSaf,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("explorer_grant_storage_button")
                            ) {
                                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(strings.grantStorageAccessBtn)
                            }
                            if (state.currentCategory == ExplorerCategory.IMAGES || state.currentCategory == ExplorerCategory.VIDEOS) {
                                OutlinedButton(
                                    onClick = onPickMedia,
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(strings.pickMediaBtn)
                                }
                            }
                        }
                    }
                }
            }

            if (state.items.isEmpty() && !state.isLoading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Rounded.FolderOff,
                            contentDescription = null,
                            modifier = Modifier.size(56.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(strings.emptyFolder, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } else {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val isTabletSplit = maxWidth >= 720.dp
                    val activeDetailNode = state.items.firstOrNull { it.id in state.selectedIds }
                        ?: inspectedNode?.takeIf { cur -> state.items.any { it.id == cur.id } }
                        ?: state.items.firstOrNull()

                    Row(modifier = Modifier.fillMaxSize()) {
                        LazyColumn(
                            modifier = Modifier
                                .weight(if (isTabletSplit) 1.3f else 1f)
                                .fillMaxHeight(),
                            contentPadding = PaddingValues(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(state.items, key = { it.id }) { node ->
                                val isSelected = node.id in state.selectedIds
                                val isInspected = isTabletSplit && activeDetailNode?.id == node.id
                                val isFav = favorites.any { it.uriOrPath == (node.localFile?.absolutePath ?: node.contentUri?.toString()) }
                                val computedDirSize = state.computedSizes[node.id]

                                ElevatedCard(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .combinedClickable(
                                            onClick = {
                                                inspectedNode = node
                                                if (state.selectedIds.isNotEmpty()) {
                                                    onToggleSelect(node.id)
                                                } else {
                                                    onOpenNode(node)
                                                }
                                            },
                                            onLongClick = {
                                                inspectedNode = node
                                                onToggleSelect(node.id)
                                            }
                                        ),
                                    colors = CardDefaults.elevatedCardColors(
                                        containerColor = when {
                                            isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                            isInspected -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                                            else -> MaterialTheme.colorScheme.surface
                                        }
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        val (icon, tint) = iconForNode(node)
                                        Layered3DIconBadge(icon = icon, tint = tint, size = 42.dp)

                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = node.name,
                                                style = MaterialTheme.typography.titleMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            val sizeText = when {
                                                node.isDirectory && computedDirSize != null -> formatBytes(computedDirSize)
                                                node.isDirectory -> "${node.childCount ?: "-"} items"
                                                else -> formatBytes(node.sizeBytes)
                                            }
                                            Text(
                                                text = "$sizeText • ${formatTimestamp(node.lastModified)}",
                                                fontFamily = MonoFontFamily,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }

                                        if (isTabletSplit) {
                                            IconButton(onClick = { inspectedNode = node }) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Info,
                                                    contentDescription = strings.inspectFile,
                                                    tint = if (isInspected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }

                                        IconButton(onClick = { onToggleFavorite(node) }) {
                                            Icon(
                                                imageVector = if (isFav) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                                                contentDescription = strings.favorites,
                                                tint = if (isFav) StatusAmber else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }

                                        if (state.selectedIds.isNotEmpty()) {
                                            Checkbox(
                                                checked = isSelected,
                                                onCheckedChange = { onToggleSelect(node.id) }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (isTabletSplit && activeDetailNode != null) {
                            VerticalDivider()
                            ExplorerDetailPane(
                                node = activeDetailNode,
                                computedDirSize = state.computedSizes[activeDetailNode.id],
                                isFavorite = favorites.any {
                                    it.uriOrPath == (activeDetailNode.localFile?.absolutePath ?: activeDetailNode.contentUri?.toString())
                                },
                                onOpen = { onOpenNode(activeDetailNode) },
                                onToggleFavorite = { onToggleFavorite(activeDetailNode) },
                                onComputeSize = { onComputeSize(activeDetailNode) },
                                onSmartInspect = { onSmartInspectNode(activeDetailNode) },
                                onCompress = { onCompressSelected(listOf(activeDetailNode)) },
                                onRename = {
                                    renameTarget = activeDetailNode
                                    renameText = activeDetailNode.name
                                },
                                onShare = {
                                    onShareNodes(listOf(activeDetailNode))?.let { intent ->
                                        context.startActivity(Intent.createChooser(intent, strings.share))
                                    }
                                },
                                modifier = Modifier
                                    .weight(0.9f)
                                    .fillMaxHeight()
                                    .padding(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCreateFolderDialog) {
        AlertDialog(
            onDismissRequest = { showCreateFolderDialog = false },
            title = { Text(strings.createFolder) },
            text = {
                OutlinedTextField(
                    value = newFolderName,
                    onValueChange = { newFolderName = it },
                    label = { Text(strings.folderName) },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    onCreateFolder(newFolderName)
                    showCreateFolderDialog = false
                }) { Text(strings.confirm) }
            },
            dismissButton = {
                TextButton(onClick = { showCreateFolderDialog = false }) { Text(strings.cancel) }
            }
        )
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text(strings.rename) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    label = { Text(strings.newName) },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    onRenameNode(target, renameText)
                    renameTarget = null
                }) { Text(strings.confirm) }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text(strings.cancel) }
            }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(strings.confirmDeleteTitle) },
            text = { Text(strings.confirmDeleteMessage) },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteSelected()
                        showDeleteConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text(strings.delete) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text(strings.cancel) }
            }
        )
    }
}

@Composable
private fun iconForNode(node: FileNode): Pair<androidx.compose.ui.graphics.vector.ImageVector, Color> {
    if (node.isDirectory) return Icons.Rounded.Folder to StatusAmber
    val ext = node.name.substringAfterLast('.', "").lowercase()
    return when {
        ext in setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "iso", "cab", "zst") ->
            Icons.Rounded.FolderZip to MaterialTheme.colorScheme.primary
        ext in setOf("apk", "xapk", "apks", "aab") ->
            Icons.Rounded.Android to StatusEmerald
        ext == "pdf" ->
            Icons.Rounded.PictureAsPdf to Color(0xFFEF4444)
        node.mimeType.startsWith("image/") ->
            Icons.Rounded.Image to Color(0xFFEC4899)
        node.mimeType.startsWith("video/") ->
            Icons.Rounded.VideoFile to StatusViolet
        node.mimeType.startsWith("audio/") ->
            Icons.Rounded.AudioFile to StatusAmber
        else -> Icons.Rounded.InsertDriveFile to MaterialTheme.colorScheme.secondary
    }
}

@Composable
private fun ExplorerDetailPane(
    node: FileNode,
    computedDirSize: Long?,
    isFavorite: Boolean,
    onOpen: () -> Unit,
    onToggleFavorite: () -> Unit,
    onComputeSize: () -> Unit,
    onSmartInspect: () -> Unit,
    onCompress: () -> Unit,
    onRename: () -> Unit,
    onShare: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val (icon, tint) = iconForNode(node)

    ElevatedCard(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Layered3DIconBadge(icon = icon, tint = tint, size = 52.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = node.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (node.isDirectory) "Directory" else node.mimeType,
                        fontFamily = MonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onToggleFavorite) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                        contentDescription = strings.favorites,
                        tint = if (isFavorite) StatusAmber else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            HorizontalDivider()

            val sizeDisplay = when {
                node.isDirectory && computedDirSize != null -> formatBytes(computedDirSize)
                node.isDirectory -> "${node.childCount ?: "-"} items"
                else -> formatBytes(node.sizeBytes)
            }
            Text(
                text = "${strings.sortSize}: $sizeDisplay",
                fontFamily = MonoFontFamily,
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                text = "${strings.sortDate}: ${formatTimestamp(node.lastModified)}",
                fontFamily = MonoFontFamily,
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                text = node.localFile?.absolutePath ?: node.contentUri?.toString() ?: node.id,
                fontFamily = MonoFontFamily,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(Modifier.weight(1f))

            Button(
                onClick = onOpen,
                modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize()
            ) {
                Icon(Icons.Rounded.FileOpen, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(strings.openFile)
            }

            if (node.isDirectory) {
                OutlinedButton(
                    onClick = onComputeSize,
                    modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.Rounded.Calculate, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(strings.computeSize)
                }
            } else {
                OutlinedButton(
                    onClick = onSmartInspect,
                    modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.Rounded.AutoFixHigh, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(strings.inspectFile)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(onClick = onCompress, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.Archive, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                OutlinedButton(onClick = onRename, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                OutlinedButton(onClick = onShare, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}
