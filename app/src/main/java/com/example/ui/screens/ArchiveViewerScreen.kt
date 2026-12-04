package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.archive.ArchiveEntryNode
import com.example.core.archive.OperationState
import com.example.ui.components.*
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusViolet
import com.example.ui.viewmodel.ArchiveUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArchiveViewerScreen(
    state: ArchiveUiState,
    onBack: () -> Unit,
    onNavigateUpInner: () -> Boolean,
    onOpenInnerFolder: (String) -> Unit,
    onToggleEntry: (String) -> Unit,
    onSearchChanged: (String) -> Unit,
    onPasswordChanged: (String) -> Unit,
    onRetryInspectWithPassword: () -> Unit,
    onToggleAutoSubfolder: (Boolean) -> Unit,
    onConflictPolicyChanged: (com.example.core.archive.ConflictPolicy) -> Unit,
    onPickDestinationFolder: () -> Unit,
    onExtractAll: () -> Unit,
    onExtractSelected: () -> Unit,
    onExtractInBackground: () -> Unit,
    onTogglePause: () -> Unit,
    onCancelExtraction: () -> Unit,
    onOpenOutputFolder: (String) -> Unit
) {
    val strings = LocalAppStrings.current
    val context = androidx.compose.ui.platform.LocalContext.current
    var showPasswordDialog by remember(state.requiresPasswordPrompt) {
        mutableStateOf(state.requiresPasswordPrompt)
    }
    var showOverwriteConfirm by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { _ ->
        onExtractInBackground()
    }

    BackHandler {
        if (!onNavigateUpInner()) onBack()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = state.inspection?.archiveName ?: state.archiveFile?.name ?: strings.archives,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (state.currentInnerPath.isNotEmpty()) {
                            Text(
                                text = "/${state.currentInnerPath}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { if (!onNavigateUpInner()) onBack() }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (state.inspection != null) {
                        IconButton(
                            onClick = {
                                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
                                    androidx.core.content.ContextCompat.checkSelfPermission(
                                        context,
                                        android.Manifest.permission.POST_NOTIFICATIONS
                                    ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                                ) {
                                    notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    onExtractInBackground()
                                }
                            },
                            modifier = Modifier.testTag("background_extract_button")
                        ) {
                            Icon(Icons.Rounded.Downloading, contentDescription = "Background WorkManager")
                        }
                    }
                    IconButton(onClick = { showPasswordDialog = true }) {
                        Icon(Icons.Rounded.Lock, contentDescription = strings.enterPassword)
                    }
                    IconButton(onClick = onPickDestinationFolder) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = strings.chooseDestinationFolder)
                    }
                }
            )
        },
        bottomBar = {
            if (state.inspection != null && state.progress.state != OperationState.RUNNING) {
                Surface(tonalElevation = 6.dp) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = strings.extractToSubfolder,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Switch(
                                checked = state.autoSubfolder,
                                onCheckedChange = onToggleAutoSubfolder
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                com.example.core.archive.ConflictPolicy.RENAME to (if (strings.isArabic) "إعادة تسمية" else "Auto-Rename"),
                                com.example.core.archive.ConflictPolicy.SKIP to (if (strings.isArabic) "تخطي الموجود" else "Skip Existing"),
                                com.example.core.archive.ConflictPolicy.OVERWRITE to (if (strings.isArabic) "استبدال" else "Overwrite")
                            ).forEach { (policy, label) ->
                                FilterChip(
                                    selected = state.conflictPolicy == policy,
                                    onClick = {
                                        if (policy == com.example.core.archive.ConflictPolicy.OVERWRITE) {
                                            showOverwriteConfirm = true
                                        } else {
                                            onConflictPolicyChanged(policy)
                                        }
                                    },
                                    label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (state.selectedEntryPaths.isNotEmpty()) {
                                OutlinedButton(
                                    onClick = onExtractSelected,
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .testTag("extract_selected_button")
                                ) {
                                    Text("${strings.extractSelected} (${state.selectedEntryPaths.size})")
                                }
                            }
                            Button(
                                onClick = onExtractAll,
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("extract_all_button")
                            ) {
                                Icon(Icons.Rounded.Unarchive, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text(strings.extractAll)
                            }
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
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (state.isInspecting) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            state.errorMessage?.let { err ->
                SecurityBanner(message = err, isError = true)
            }

            OperationProgressCard(
                progress = state.progress,
                onTogglePause = onTogglePause,
                onCancel = onCancelExtraction
            )

            state.lastOutcome?.let { outcome ->
                SuccessOutcomeBanner(
                    summary = "${outcome.format.displayName} • ${outcome.extractedFilesCount} ${strings.filesCount} (${formatBytes(outcome.totalExtractedBytes)})",
                    onOpenOutput = {
                        val target = state.customDestinationTreeUri?.toString() ?: outcome.destinationDir.absolutePath
                        onOpenOutputFolder(target)
                    }
                )
            }

            state.inspection?.let { info ->
                // Archive Header Metadata Card
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AssistChip(
                                onClick = {},
                                label = { Text(info.format.displayName, fontWeight = FontWeight.Bold) },
                                leadingIcon = { Icon(Icons.Rounded.FolderZip, contentDescription = null) }
                            )
                            Text(
                                text = "${info.fileCount} ${strings.filesCount} • ${info.folderCount} ${strings.foldersCount}",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${strings.compressedSize}: ${formatBytes(info.archiveSizeBytes)}",
                                fontFamily = MonoFontFamily,
                                style = MaterialTheme.typography.labelSmall
                            )
                            Text(
                                text = "${strings.uncompressedSize}: ${formatBytes(info.totalUncompressedBytes)}",
                                fontFamily = MonoFontFamily,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        if (info.isMultiPart) {
                            Text(
                                text = "Multi-volume (${info.multiPartFiles.size} parts)",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                if (info.warnings.isNotEmpty()) {
                    SecurityBanner(message = info.warnings.first(), isError = false)
                }

                OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = onSearchChanged,
                    label = { Text(strings.searchFiles) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                val visibleNodes = remember(info.entries, state.currentInnerPath, state.searchQuery) {
                    buildVisibleLevel(info.entries, state.currentInnerPath, state.searchQuery)
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    items(visibleNodes, key = { it.path }) { node ->
                        val isSelected = node.path in state.selectedEntryPaths
                        ElevatedCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    if (node.isDirectory) {
                                        onOpenInnerFolder(node.path)
                                    } else {
                                        onToggleEntry(node.path)
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Layered3DIconBadge(
                                    icon = when {
                                        node.isDirectory -> Icons.Rounded.Folder
                                        node.isNestedArchive -> Icons.Rounded.FolderZip
                                        else -> Icons.Rounded.InsertDriveFile
                                    },
                                    tint = when {
                                        node.isDirectory -> StatusAmber
                                        node.isNestedArchive -> StatusViolet
                                        else -> MaterialTheme.colorScheme.primary
                                    },
                                    size = 38.dp
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = node.name,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val meta = if (node.isDirectory) {
                                        "Folder"
                                    } else {
                                        "${formatBytes(node.uncompressedSize)} • ${if (node.isEncrypted) "Encrypted" else "Ready"}"
                                    }
                                    Text(
                                        text = meta,
                                        fontFamily = MonoFontFamily,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Checkbox(
                                    checked = isSelected,
                                    onCheckedChange = { onToggleEntry(node.path) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPasswordDialog) {
        AlertDialog(
            onDismissRequest = { showPasswordDialog = false },
            title = { Text(strings.enterPassword) },
            text = {
                OutlinedTextField(
                    value = state.password,
                    onValueChange = onPasswordChanged,
                    label = { Text(strings.enterPassword) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.testTag("archive_password_input")
                )
            },
            confirmButton = {
                Button(onClick = {
                    showPasswordDialog = false
                    onRetryInspectWithPassword()
                }) { Text(strings.confirm) }
            },
            dismissButton = {
                TextButton(onClick = { showPasswordDialog = false }) { Text(strings.cancel) }
            }
        )
    }

    if (showOverwriteConfirm) {
        AlertDialog(
            onDismissRequest = { showOverwriteConfirm = false },
            icon = { Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = StatusAmber) },
            title = { Text(if (strings.isArabic) "تأكيد الاستبدال؟" else "Confirm Overwrite?") },
            text = {
                Text(
                    if (strings.isArabic) {
                        "سيتم استبدال الملفات الموجودة بنفس الاسم في مجلد الوجهة دون حفظ نسخة احتياطية."
                    } else {
                        "Existing files with identical names in the destination folder will be overwritten."
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onConflictPolicyChanged(com.example.core.archive.ConflictPolicy.OVERWRITE)
                        showOverwriteConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text(strings.confirm) }
            },
            dismissButton = {
                TextButton(onClick = { showOverwriteConfirm = false }) { Text(strings.cancel) }
            }
        )
    }
}

private fun buildVisibleLevel(
    entries: List<ArchiveEntryNode>,
    currentPath: String,
    query: String
): List<ArchiveEntryNode> {
    if (query.isNotBlank()) {
        return entries.filter { it.name.contains(query, ignoreCase = true) }
    }
    val prefix = if (currentPath.isEmpty()) "" else "$currentPath/"
    val direct = mutableMapOf<String, ArchiveEntryNode>()
    for (entry in entries) {
        if (!entry.path.startsWith(prefix)) continue
        val remainder = entry.path.removePrefix(prefix)
        if (remainder.isEmpty()) continue
        val slashIndex = remainder.indexOf('/')
        if (slashIndex == -1) {
            direct[entry.path] = entry
        } else {
            val folderName = remainder.substring(0, slashIndex)
            val folderPath = if (currentPath.isEmpty()) folderName else "$currentPath/$folderName"
            if (!direct.containsKey(folderPath)) {
                direct[folderPath] = ArchiveEntryNode(
                    path = folderPath,
                    name = folderName,
                    parentPath = currentPath,
                    isDirectory = true,
                    compressedSize = 0L,
                    uncompressedSize = 0L,
                    lastModified = entry.lastModified,
                    isEncrypted = false
                )
            }
        }
    }
    return direct.values.sortedWith(compareBy<ArchiveEntryNode> { !it.isDirectory }.thenBy { it.name.lowercase() })
}
