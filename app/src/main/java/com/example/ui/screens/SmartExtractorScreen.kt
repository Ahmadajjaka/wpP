package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.components.*
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusViolet
import com.example.ui.viewmodel.SmartExtractorUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartExtractorScreen(
    state: SmartExtractorUiState,
    onBack: () -> Unit,
    onPickFile: () -> Unit,
    onToggleEntry: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onExtractAllNested: (Boolean) -> Unit,
    onTogglePause: () -> Unit,
    onCancel: () -> Unit,
    onOpenOutputFolder: (String) -> Unit
) {
    val strings = LocalAppStrings.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(strings.smartExtract) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(onClick = onPickFile) {
                        Text(strings.pickFiles)
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (state.report == null && !state.isAnalyzing) {
                item {
                    ElevatedCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .clickable(onClick = onPickFile)
                            .testTag("smart_pick_file_card")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Layered3DIconBadge(
                                icon = Icons.Rounded.AutoFixHigh,
                                tint = MaterialTheme.colorScheme.primary,
                                size = 56.dp
                            )
                            Text(strings.smartExtract, style = MaterialTheme.typography.titleLarge)
                            Text(
                                text = strings.selectFilesHint,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(onClick = onPickFile) {
                                Text(strings.pickFiles)
                            }
                        }
                    }
                }
            }

            if (state.isAnalyzing) {
                item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
            }

            state.errorMessage?.let { err ->
                item { SecurityBanner(message = err, isError = true) }
            }

            item {
                OperationProgressCard(
                    progress = state.progress,
                    onTogglePause = onTogglePause,
                    onCancel = onCancel
                )
            }

            state.result?.let { res ->
                item {
                    SuccessOutcomeBanner(
                        summary = "${res.totalExtractedFiles} ${strings.filesCount} • ${res.nestedArchivesExtracted} ${strings.nestedArchives} • ${formatBytes(res.totalExtractedBytes)}",
                        onOpenOutput = { onOpenOutputFolder(res.rootOutputDir.absolutePath) }
                    )
                }
            }

            state.report?.let { report ->
                item {
                    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Layered3DIconBadge(
                                    icon = if (report.recognized.isArchive) Icons.Rounded.FolderZip else Icons.Rounded.ManageSearch,
                                    tint = MaterialTheme.colorScheme.primary,
                                    size = 42.dp
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(report.sourceFile.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(report.recognized.formatLabel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                            Text(
                                text = "Magic Header: ${report.recognized.magicHexHeader}",
                                fontFamily = MonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (report.recognized.isExtensionMismatch) {
                                SecurityBanner(message = strings.extensionMismatchWarning, isError = false)
                            }
                            report.archiveInspection?.let { info ->
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("${info.fileCount} ${strings.filesCount} / ${info.folderCount} ${strings.foldersCount}", style = MaterialTheme.typography.labelMedium)
                                    Text(formatBytes(info.totalUncompressedBytes), fontFamily = MonoFontFamily, style = MaterialTheme.typography.labelMedium)
                                }
                                if (report.nestedArchiveEntries.isNotEmpty()) {
                                    AssistChip(
                                        onClick = {},
                                        label = { Text("${report.nestedArchiveEntries.size} ${strings.nestedArchives}") },
                                        leadingIcon = { Icon(Icons.Rounded.Layers, contentDescription = null, tint = StatusViolet) }
                                    )
                                }
                            }
                        }
                    }
                }

                if (report.archiveInspection != null) {
                    item {
                        OutlinedTextField(
                            value = state.password,
                            onValueChange = onPasswordChange,
                            label = { Text(strings.passwordOptional) },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    item {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (state.selectedEntryPaths.isNotEmpty()) {
                                OutlinedButton(
                                    onClick = { onExtractAllNested(true) },
                                    modifier = Modifier.weight(1f).minimumInteractiveComponentSize()
                                ) {
                                    Text("${strings.extractSelected} (${state.selectedEntryPaths.size})")
                                }
                            }
                            Button(
                                onClick = { onExtractAllNested(false) },
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("smart_extract_all_nested_button")
                            ) {
                                Icon(Icons.Rounded.Unarchive, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text(strings.extractAllNested)
                            }
                        }
                    }

                    items(report.archiveInspection.entries, key = { it.path }) { entry ->
                        val selected = entry.path in state.selectedEntryPaths
                        ElevatedCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onToggleEntry(entry.path) }
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = when {
                                        entry.isDirectory -> Icons.Rounded.Folder
                                        entry.isNestedArchive -> Icons.Rounded.FolderZip
                                        else -> Icons.Rounded.InsertDriveFile
                                    },
                                    contentDescription = null,
                                    tint = when {
                                        entry.isDirectory -> StatusAmber
                                        entry.isNestedArchive -> StatusViolet
                                        else -> MaterialTheme.colorScheme.primary
                                    }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(entry.path, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = if (entry.isDirectory) "Folder" else formatBytes(entry.uncompressedSize),
                                        fontFamily = MonoFontFamily,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Checkbox(checked = selected, onCheckedChange = { onToggleEntry(entry.path) })
                            }
                        }
                    }
                }
            }
        }
    }
}
