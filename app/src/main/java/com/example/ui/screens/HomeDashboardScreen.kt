package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.storage.ExplorerCategory
import com.example.core.storage.StorageVolumeStats
import com.example.data.db.SafRootEntity
import com.example.ui.components.Layered3DIconBadge
import com.example.ui.components.formatBytes
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusCoral
import com.example.ui.theme.StatusEmerald
import com.example.ui.theme.StatusViolet

private data class CategoryTile(
    val category: ExplorerCategory,
    val title: String,
    val icon: ImageVector,
    val tint: Color,
    val tag: String
)

@Composable
fun HomeDashboardScreen(
    volumes: List<StorageVolumeStats>,
    safRoots: List<SafRootEntity>,
    largeThresholdMb: Int,
    trashCount: Int,
    favoritesCount: Int,
    isExpandedScreen: Boolean,
    onExtractAnyArchive: () -> Unit,
    onOpenFilePicker: () -> Unit,
    onNavigateCompress: () -> Unit,
    onNavigateConvert: () -> Unit,
    onNavigateSmartExtract: () -> Unit,
    onNavigateSearch: () -> Unit,
    onOpenCategory: (ExplorerCategory, String) -> Unit,
    onOpenSafRoot: (SafRootEntity) -> Unit,
    onUnmountSafRoot: (SafRootEntity) -> Unit,
    onRequestMountSaf: () -> Unit,
    onPickMedia: () -> Unit,
    onToggleTheme: () -> Unit,
    onToggleLanguage: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val strings = LocalAppStrings.current

    val categoryTiles = listOf(
        CategoryTile(ExplorerCategory.RECENT, strings.recentFiles, Icons.Rounded.Schedule, MaterialTheme.colorScheme.primary, "cat_recent"),
        CategoryTile(ExplorerCategory.INTERNAL_STORAGE, strings.internalStorage, Icons.Rounded.PhoneAndroid, MaterialTheme.colorScheme.tertiary, "cat_internal"),
        CategoryTile(ExplorerCategory.DOWNLOADS, strings.downloads, Icons.Rounded.Download, StatusEmerald, "cat_downloads"),
        CategoryTile(ExplorerCategory.DOCUMENTS, strings.documents, Icons.Rounded.Description, Color(0xFF0EA5E9), "cat_documents"),
        CategoryTile(ExplorerCategory.IMAGES, strings.images, Icons.Rounded.Image, Color(0xFFEC4899), "cat_images"),
        CategoryTile(ExplorerCategory.VIDEOS, strings.videos, Icons.Rounded.VideoFile, StatusViolet, "cat_videos"),
        CategoryTile(ExplorerCategory.AUDIO, strings.audio, Icons.Rounded.AudioFile, StatusAmber, "cat_audio"),
        CategoryTile(ExplorerCategory.ARCHIVES, strings.archives, Icons.Rounded.FolderZip, MaterialTheme.colorScheme.primary, "cat_archives"),
        CategoryTile(ExplorerCategory.APK_FILES, strings.apkFiles, Icons.Rounded.Android, StatusEmerald, "cat_apk"),
        CategoryTile(ExplorerCategory.LARGE_FILES, "${strings.largeFiles} (≥${largeThresholdMb}MB)", Icons.Rounded.DataUsage, StatusCoral, "cat_large"),
        CategoryTile(ExplorerCategory.HIDDEN_FILES, strings.hiddenFiles, Icons.Rounded.VisibilityOff, MaterialTheme.colorScheme.secondary, "cat_hidden"),
        CategoryTile(ExplorerCategory.FAVORITES, "${strings.favorites} ($favoritesCount)", Icons.Rounded.Star, StatusAmber, "cat_favorites"),
        CategoryTile(ExplorerCategory.TRASH, "${strings.trash} ($trashCount)", Icons.Rounded.DeleteOutline, StatusCoral, "cat_trash")
    )

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header Row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.appName,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = strings.tagline,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(
                        onClick = onToggleLanguage,
                        modifier = Modifier.minimumInteractiveComponentSize().testTag("toggle_language_button")
                    ) {
                        Icon(Icons.Rounded.Translate, contentDescription = strings.languageMode)
                    }
                    IconButton(
                        onClick = onToggleTheme,
                        modifier = Modifier.minimumInteractiveComponentSize().testTag("toggle_theme_button")
                    ) {
                        Icon(Icons.Rounded.Brightness6, contentDescription = strings.themeMode)
                    }
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.minimumInteractiveComponentSize().testTag("open_settings_button")
                    ) {
                        Icon(Icons.Rounded.Settings, contentDescription = strings.settings)
                    }
                }
            }
        }

        // Hero Extract Any Archive Card
        item {
            ElevatedCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .clickable(onClick = onExtractAnyArchive)
                    .testTag("extract_any_archive_button"),
                shape = RoundedCornerShape(24.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    MaterialTheme.colorScheme.primary,
                                    MaterialTheme.colorScheme.tertiary
                                )
                            )
                        )
                        .padding(20.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Surface(
                            modifier = Modifier.size(56.dp),
                            shape = RoundedCornerShape(18.dp),
                            color = Color.White.copy(alpha = 0.2f)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Unarchive,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.extractAnyArchive,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = strings.extractAnySubtitle,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.9f)
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.ArrowForward,
                            contentDescription = null,
                            tint = Color.White
                        )
                    }
                }
            }
        }

        // Quick Actions Strip
        item {
            Text(
                text = strings.quickActions,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    QuickActionPill(strings.openFile, Icons.Rounded.FileOpen, "qa_open_file", onOpenFilePicker)
                }
                item {
                    QuickActionPill(strings.pickMediaBtn, Icons.Rounded.PhotoLibrary, "qa_pick_media", onPickMedia)
                }
                item {
                    QuickActionPill(strings.compressFiles, Icons.Rounded.Archive, "qa_compress", onNavigateCompress)
                }
                item {
                    QuickActionPill(strings.convertFiles, Icons.Rounded.Transform, "qa_convert", onNavigateConvert)
                }
                item {
                    QuickActionPill(strings.smartExtract, Icons.Rounded.AutoFixHigh, "qa_smart_extract", onNavigateSmartExtract)
                }
                item {
                    QuickActionPill(strings.searchFiles, Icons.Rounded.Search, "qa_search", onNavigateSearch)
                }
            }
        }

        // Storage Overview + SAF Mounts
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.storageOverview,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                FilledTonalButton(
                    onClick = onRequestMountSaf,
                    modifier = Modifier.minimumInteractiveComponentSize().testTag("grant_saf_button")
                ) {
                    Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(strings.grantSafAccess)
                }
            }
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                volumes.forEach { vol ->
                    ElevatedCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val cat = if (vol.isRemovable) ExplorerCategory.SD_CARD else ExplorerCategory.INTERNAL_STORAGE
                                onOpenCategory(cat, vol.label)
                            }
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Layered3DIconBadge(
                                        icon = if (vol.isRemovable) Icons.Rounded.SdStorage else Icons.Rounded.Storage,
                                        tint = if (vol.isRemovable) StatusAmber else MaterialTheme.colorScheme.primary,
                                        size = 38.dp
                                    )
                                    Text(
                                        text = if (vol.isRemovable) strings.sdCard else strings.internalStorage,
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                }
                                if (vol.totalBytes > 0L) {
                                    Text(
                                        text = "${formatBytes(vol.usedBytes)} / ${formatBytes(vol.totalBytes)}",
                                        fontFamily = MonoFontFamily,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (vol.totalBytes > 0L) {
                                Spacer(Modifier.height(10.dp))
                                LinearProgressIndicator(
                                    progress = { vol.usedRatio },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                )
                            }
                        }
                    }
                }
                if (safRoots.isEmpty()) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .clickable(onClick = onRequestMountSaf),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PhonelinkSetup,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = strings.storageAccessBannerTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(
                                text = strings.storageAccessBannerBody,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Button(
                                onClick = onRequestMountSaf,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("request_storage_access_card_button")
                            ) {
                                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(strings.grantStorageAccessBtn)
                            }
                        }
                    }
                } else {
                    Text(
                        text = "${strings.mountedFoldersCount} (${safRoots.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(safRoots) { root ->
                            InputChip(
                                selected = true,
                                onClick = { onOpenSafRoot(root) },
                                label = { Text(root.displayName) },
                                leadingIcon = {
                                    Icon(
                                        if (root.isSdCard) Icons.Rounded.SdCard else Icons.Rounded.FolderShared,
                                        contentDescription = null
                                    )
                                },
                                trailingIcon = {
                                    IconButton(
                                        onClick = { onUnmountSafRoot(root) },
                                        modifier = Modifier.size(20.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.Close,
                                            contentDescription = strings.cancel,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }

        // Categories Grid
        item {
            Text(
                text = strings.categories,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(10.dp))
            val cols = if (isExpandedScreen) 4 else 2
            val rows = categoryTiles.chunked(cols)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                rows.forEach { rowTiles ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        rowTiles.forEach { tile ->
                            ElevatedCard(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(18.dp))
                                    .clickable { onOpenCategory(tile.category, tile.title) }
                                    .testTag(tile.tag),
                                shape = RoundedCornerShape(18.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Layered3DIconBadge(icon = tile.icon, tint = tile.tint, size = 40.dp)
                                    Text(
                                        text = tile.title,
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                        repeat(cols - rowTiles.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // Offline Privacy Shield Footer
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = StatusEmerald)
                    Text(
                        text = strings.offlinePrivacyNote,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickActionPill(
    label: String,
    icon: ImageVector,
    tag: String,
    onClick: () -> Unit
) {
    ElevatedCard(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .minimumInteractiveComponentSize()
            .testTag(tag),
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Text(text = label, style = MaterialTheme.typography.labelLarge)
        }
    }
}
