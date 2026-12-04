package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.archive.ArchiveFormat
import com.example.core.archive.CompressionLevelOption
import com.example.core.converter.ConversionType
import com.example.core.converter.ImageTargetFormat
import com.example.ui.components.*
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.MonoFontFamily
import com.example.ui.viewmodel.ConverterUiState
import com.example.ui.viewmodel.CreateArchiveUiState
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolsHubScreen(
    onOpenCompress: () -> Unit,
    onOpenConvert: () -> Unit,
    onOpenSmartExtract: () -> Unit,
    onOpenArchivePicker: () -> Unit
) {
    val strings = LocalAppStrings.current
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(strings.navTools, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        }
        item {
            ToolFeatureCard(
                title = strings.extractAnyArchive,
                subtitle = strings.extractAnySubtitle,
                icon = Icons.Rounded.Unarchive,
                onClick = onOpenArchivePicker
            )
        }
        item {
            ToolFeatureCard(
                title = strings.compressFiles,
                subtitle = "ZIP (AES-256), 7Z, TAR, GZ, TAR.GZ, TAR.BZ2, TAR.XZ, ZSTD",
                icon = Icons.Rounded.Archive,
                onClick = onOpenCompress
            )
        }
        item {
            ToolFeatureCard(
                title = strings.smartExtract,
                subtitle = "Magic-Byte deep inspection & recursive nested archive unpacking",
                icon = Icons.Rounded.AutoFixHigh,
                onClick = onOpenSmartExtract
            )
        }
        item {
            ToolFeatureCard(
                title = strings.convertFiles,
                subtitle = "JPG ↔ PNG ↔ WEBP • Images → PDF • TXT → PDF • DOCX → PDF • PDF → Text",
                icon = Icons.Rounded.Transform,
                onClick = onOpenConvert
            )
        }
    }
}

@Composable
private fun ToolFeatureCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Layered3DIconBadge(icon = icon, tint = MaterialTheme.colorScheme.primary, size = 48.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Rounded.ChevronRight, contentDescription = null)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateArchiveScreen(
    state: CreateArchiveUiState,
    onBack: () -> Unit,
    onPickFiles: () -> Unit,
    onPickDestination: () -> Unit,
    onConfigChanged: (ArchiveFormat, CompressionLevelOption, String, String) -> Unit,
    onStartCompression: () -> Unit,
    onTogglePause: () -> Unit,
    onCancel: () -> Unit,
    onOpenOutputFolder: (String) -> Unit
) {
    val strings = LocalAppStrings.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(strings.compressFiles) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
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
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilledTonalButton(
                        onClick = onPickFiles,
                        modifier = Modifier.weight(1f).minimumInteractiveComponentSize().testTag("pick_compress_files")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("${strings.pickFiles} (${state.sourceFiles.size})")
                    }
                    OutlinedButton(
                        onClick = onPickDestination,
                        modifier = Modifier.weight(1f).minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(strings.chooseDestinationFolder)
                    }
                }
            }

            if (state.sourceFiles.isNotEmpty()) {
                item {
                    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            state.sourceFiles.take(5).forEach { f ->
                                Text("• ${f.name} (${formatBytes(f.length())})", style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (state.sourceFiles.size > 5) {
                                Text("+ ${state.sourceFiles.size - 5} more...", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }

            item {
                Text(strings.compressionFormat, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ArchiveFormat.creatableFormats) { fmt ->
                        FilterChip(
                            selected = state.selectedFormat == fmt,
                            onClick = { onConfigChanged(fmt, state.level, state.password, state.outputName) },
                            label = { Text(fmt.displayName) }
                        )
                    }
                }
            }

            item {
                Text(strings.compressionLevel, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(CompressionLevelOption.entries) { lvl ->
                        FilterChip(
                            selected = state.level == lvl,
                            onClick = { onConfigChanged(state.selectedFormat, lvl, state.password, state.outputName) },
                            label = { Text(lvl.name) }
                        )
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = state.outputName,
                    onValueChange = { onConfigChanged(state.selectedFormat, state.level, state.password, it) },
                    label = { Text(strings.outputFileName) },
                    suffix = { Text(".${state.selectedFormat.extension}", fontFamily = MonoFontFamily) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (state.selectedFormat.supportsPassword) {
                item {
                    OutlinedTextField(
                        value = state.password,
                        onValueChange = { onConfigChanged(state.selectedFormat, state.level, it, state.outputName) },
                        label = { Text(strings.passwordOptional) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            item {
                OperationProgressCard(
                    progress = state.progress,
                    onTogglePause = onTogglePause,
                    onCancel = onCancel
                )
            }

            state.errorMessage?.let { err ->
                item { SecurityBanner(message = err, isError = true) }
            }

            state.createdFile?.let { file ->
                item {
                    SuccessOutcomeBanner(
                        summary = "${file.name} (${formatBytes(file.length())})",
                        onOpenOutput = { onOpenOutputFolder(file.parentFile?.absolutePath ?: file.absolutePath) }
                    )
                }
            }

            item {
                Button(
                    onClick = onStartCompression,
                    enabled = state.sourceFiles.isNotEmpty(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("start_compression_button")
                ) {
                    Icon(Icons.Rounded.Archive, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(strings.startCompression)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileConverterScreen(
    state: ConverterUiState,
    onBack: () -> Unit,
    onPickFiles: () -> Unit,
    onConfigChanged: (ConversionType, ImageTargetFormat, Int) -> Unit,
    onStartConversion: () -> Unit,
    onOpenOutputFolder: (String) -> Unit
) {
    val strings = LocalAppStrings.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(strings.convertFiles) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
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
            items(ConversionType.entries) { type ->
                val selected = state.conversionType == type
                ElevatedCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onConfigChanged(type, state.targetImageFormat, state.quality) },
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (strings.isArabic) type.labelAr else type.labelEn,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f)
                        )
                        RadioButton(selected = selected, onClick = { onConfigChanged(type, state.targetImageFormat, state.quality) })
                    }
                }
            }

            if (state.conversionType == ConversionType.IMAGE_FORMAT) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ImageTargetFormat.entries.forEach { fmt ->
                            FilterChip(
                                selected = state.targetImageFormat == fmt,
                                onClick = { onConfigChanged(state.conversionType, fmt, state.quality) },
                                label = { Text(fmt.label) }
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("${strings.qualityLabel}: ${state.quality}%")
                    Slider(
                        value = state.quality.toFloat(),
                        onValueChange = { onConfigChanged(state.conversionType, state.targetImageFormat, it.roundToInt()) },
                        valueRange = 20f..100f
                    )
                }
            }

            item {
                FilledTonalButton(
                    onClick = onPickFiles,
                    modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize().testTag("pick_convert_files")
                ) {
                    Icon(Icons.Rounded.FileOpen, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (state.sourceFiles.isEmpty()) strings.pickFiles
                        else "${state.sourceFiles.size} ${strings.selectedCount}: ${state.sourceFiles.first().name}"
                    )
                }
            }

            if (state.isConverting) {
                item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
            }

            state.errorMessage?.let { err ->
                item { SecurityBanner(message = err, isError = true) }
            }

            state.outcome?.let { out ->
                item {
                    SuccessOutcomeBanner(
                        summary = out.summary,
                        onOpenOutput = { onOpenOutputFolder(out.outputFile.parentFile?.absolutePath ?: out.outputFile.absolutePath) }
                    )
                }
                out.extractedTextPreview?.let { preview ->
                    item {
                        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = preview,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }
                }
            }

            item {
                Button(
                    onClick = onStartConversion,
                    enabled = state.sourceFiles.isNotEmpty() && !state.isConverting,
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("start_conversion_button")
                ) {
                    Icon(Icons.Rounded.Transform, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(strings.startConversion)
                }
            }
        }
    }
}
