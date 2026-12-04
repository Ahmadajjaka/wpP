package com.example.ui.screens

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.example.core.recognition.PreviewSupport
import com.example.core.security.FileThreatInspector
import com.example.ui.components.Layered3DIconBadge
import com.example.ui.components.SecurityBanner
import com.example.ui.components.formatBytes
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.MonoFontFamily
import com.example.ui.viewmodel.PreviewUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilePreviewScreen(
    state: PreviewUiState,
    onBack: () -> Unit,
    onOpenWithExternal: (File?, Uri?, String) -> Intent?,
    onOpenAsArchive: (File) -> Unit
) {
    val strings = LocalAppStrings.current
    val context = LocalContext.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = state.file?.name ?: strings.openFile,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        state.recognized?.let { rec ->
                            Text(
                                text = "${rec.formatLabel} • ${formatBytes(state.file?.length() ?: 0L)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    val rec = state.recognized
                    if (rec != null) {
                        IconButton(
                            onClick = {
                                onOpenWithExternal(state.file, state.originalUri, rec.mimeType)?.let { intent ->
                                    runCatching { context.startActivity(Intent.createChooser(intent, strings.openWithExternal)) }
                                }
                            },
                            modifier = Modifier.testTag("open_external_app_button")
                        ) {
                            Icon(Icons.Rounded.OpenInNew, contentDescription = strings.openWithExternal)
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (state.isLoading) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            } else {
                val file = state.file
                val rec = state.recognized
                if (file == null || rec == null) {
                    Text(
                        text = state.errorMessage ?: strings.emptyFolder,
                        modifier = Modifier.align(Alignment.Center)
                    )
                } else {
                    Column(modifier = Modifier.fillMaxSize()) {
                        if (rec.isExtensionMismatch) {
                            SecurityBanner(
                                message = "${strings.extensionMismatchWarning} (${rec.formatLabel})",
                                isError = false,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                            )
                        }
                        val threat = FileThreatInspector.assess(file.name, rec.mimeType)
                        if (threat.level == FileThreatInspector.RiskLevel.EXECUTABLE_WARNING) {
                            SecurityBanner(
                                message = "Executable / Package file detected. Inspection only — never auto-executed.",
                                isError = false,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                            )
                        }

                        when (rec.previewSupport) {
                            PreviewSupport.INTERNAL_PDF -> PdfRendererPreview(file, Modifier.weight(1f))
                            PreviewSupport.INTERNAL_IMAGE -> ZoomableImagePreview(file, Modifier.weight(1f))
                            PreviewSupport.INTERNAL_MEDIA -> Media3PlayerPreview(
                                file = file,
                                isAudio = rec.mimeType.startsWith("audio/"),
                                modifier = Modifier.weight(1f)
                            )
                            PreviewSupport.INTERNAL_CODE_TEXT -> CodeAndTextPreview(
                                text = state.textContent.orEmpty(),
                                extension = rec.detectedExtension,
                                modifier = Modifier.weight(1f)
                            )
                            PreviewSupport.INTERNAL_OFFICE_XML -> {
                                val sections = state.officePreview?.sections.orEmpty()
                                LazyColumn(
                                    modifier = Modifier.weight(1f).padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    items(sections) { section ->
                                        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                                            Text(
                                                text = section,
                                                style = MaterialTheme.typography.bodyLarge,
                                                modifier = Modifier.padding(14.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            PreviewSupport.INTERNAL_APK_INFO -> ApkInspectorView(
                                report = state.apkReport,
                                onExtractContents = { onOpenAsArchive(file) },
                                modifier = Modifier.weight(1f)
                            )
                            PreviewSupport.INTERNAL_ARCHIVE -> {
                                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    Button(onClick = { onOpenAsArchive(file) }) {
                                        Icon(Icons.Rounded.FolderZip, contentDescription = null)
                                        Spacer(Modifier.width(8.dp))
                                        Text(strings.archiveContents)
                                    }
                                }
                            }
                            PreviewSupport.INTERNAL_HEX_ONLY, PreviewSupport.EXTERNAL_ONLY -> {
                                BinaryHexAndExternalFallback(
                                    magicHex = rec.magicHexHeader,
                                    mime = rec.mimeType,
                                    hexDump = state.hexDump.orEmpty(),
                                    onOpenExternal = {
                                        onOpenWithExternal(file, state.originalUri, rec.mimeType)?.let { intent ->
                                            runCatching { context.startActivity(Intent.createChooser(intent, strings.openWithExternal)) }
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfRendererPreview(file: File, modifier: Modifier = Modifier) {
    val pages = remember { mutableStateListOf<Bitmap>() }
    var pageCount by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(file.absolutePath) {
        pages.clear()
        withContext(Dispatchers.IO) {
            runCatching {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        pageCount = renderer.pageCount
                        val limit = renderer.pageCount.coerceAtMost(25)
                        for (i in 0 until limit) {
                            renderer.openPage(i).use { page ->
                                val bmp = Bitmap.createBitmap(
                                    (page.width * 2).coerceAtMost(1400),
                                    (page.height * 2).coerceAtMost(2000),
                                    Bitmap.Config.ARGB_8888
                                )
                                bmp.eraseColor(android.graphics.Color.WHITE)
                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                pages.add(bmp)
                            }
                        }
                    }
                }
            }.onFailure { error = it.message }
        }
    }

    if (error != null) {
        Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            SecurityBanner(message = error ?: "Unable to render PDF", isError = true, modifier = Modifier.padding(16.dp))
        }
    } else {
        LazyColumn(
            modifier = modifier.fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text(
                    text = "PDF • $pageCount page(s)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            items(pages) { bmp ->
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "PDF Page",
                        modifier = Modifier.fillMaxWidth(),
                        contentScale = ContentScale.FillWidth
                    )
                }
            }
        }
    }
}

@Composable
private fun ZoomableImagePreview(file: File, modifier: Modifier = Modifier) {
    var scale by remember { mutableFloatStateOf(1f) }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(Color.Black.copy(alpha = 0.85f))
            .pointerInput(Unit) {
                detectTransformGestures { _, _, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, 5f)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        AsyncImage(
            model = file,
            contentDescription = file.name,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(scaleX = scale, scaleY = scale),
            contentScale = ContentScale.Fit
        )
    }
}

@Composable
private fun Media3PlayerPreview(file: File, isAudio: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val player = remember(file.absolutePath) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            prepare()
            playWhenReady = false
        }
    }

    DisposableEffect(player) {
        onDispose { player.release() }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (isAudio) {
            Layered3DIconBadge(icon = Icons.Rounded.MusicNote, tint = MaterialTheme.colorScheme.primary, size = 76.dp)
            Spacer(Modifier.height(14.dp))
            Text(file.name, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(16.dp))
        }
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = true
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(if (isAudio) 120.dp else 320.dp)
        )
    }
}

@Composable
private fun CodeAndTextPreview(text: String, extension: String, modifier: Modifier = Modifier) {
    val lines = remember(text) { text.lines().take(2000) }
    Column(modifier = modifier.fillMaxWidth().padding(12.dp)) {
        AssistChip(
            onClick = {},
            label = { Text("${extension.uppercase()} • ${lines.size} lines") }
        )
        Spacer(Modifier.height(8.dp))
        Surface(
            modifier = Modifier.fillMaxSize(),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(lines.indices.toList()) { idx ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "${idx + 1}",
                            fontFamily = MonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.width(38.dp)
                        )
                        Text(
                            text = lines[idx],
                            fontFamily = MonoFontFamily,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ApkInspectorView(
    report: com.example.core.storage.ApkMetadataReport?,
    onExtractContents: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    if (report == null) {
        Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text("Unable to parse APK manifest.")
        }
        return
    }
    LazyColumn(
        modifier = modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(report.appLabel, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(report.packageName, fontFamily = MonoFontFamily, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                    Text("Version: ${report.versionName} (${report.versionCode})", style = MaterialTheme.typography.bodyMedium)
                    Text("SDK: min ${report.minSdk} / target ${report.targetSdk} • ${report.entryCount} entries", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        item {
            Button(
                onClick = onExtractContents,
                modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize()
            ) {
                Icon(Icons.Rounded.FolderZip, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(strings.archiveContents)
            }
        }
        item {
            Text("Requested Permissions (${report.permissions.size})", style = MaterialTheme.typography.titleMedium)
        }
        items(report.permissions) { perm ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainer
            ) {
                Text(
                    text = perm,
                    fontFamily = MonoFontFamily,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }
    }
}

@Composable
private fun BinaryHexAndExternalFallback(
    magicHex: String,
    mime: String,
    hexDump: String,
    onOpenExternal: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    Column(
        modifier = modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SecurityBanner(message = strings.previewNotSupported, isError = false)
        Button(
            onClick = onOpenExternal,
            modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize()
        ) {
            Icon(Icons.Rounded.OpenInNew, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(strings.openWithExternal)
        }
        Text(
            text = "MIME: $mime\nMagic Bytes: $magicHex",
            fontFamily = MonoFontFamily,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Surface(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Text(
                text = hexDump.ifBlank { "(empty file)" },
                fontFamily = MonoFontFamily,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .padding(12.dp)
                    .verticalScroll(rememberScrollState())
            )
        }
    }
}
