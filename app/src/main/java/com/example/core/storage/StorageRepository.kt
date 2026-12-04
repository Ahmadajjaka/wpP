package com.example.core.storage

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import com.example.core.recognition.FileRecognizer
import com.example.core.recognition.RecognizedFile
import com.example.data.db.MamoRepository
import com.example.data.db.TrashEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

enum class SortField { NAME, SIZE, DATE, TYPE }
enum class SortOrder { ASC, DESC }

enum class ExplorerCategory {
    RECENT,
    INTERNAL_STORAGE,
    SD_CARD,
    DOWNLOADS,
    DOCUMENTS,
    IMAGES,
    VIDEOS,
    AUDIO,
    ARCHIVES,
    APK_FILES,
    LARGE_FILES,
    HIDDEN_FILES,
    FAVORITES,
    TRASH
}

data class FileNode(
    val id: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModified: Long,
    val mimeType: String,
    val localFile: File? = null,
    val contentUri: Uri? = null,
    val isHidden: Boolean = name.startsWith("."),
    val childCount: Int? = null,
    val recognized: RecognizedFile? = null
) {
    val displayPath: String get() = localFile?.absolutePath ?: contentUri?.toString().orEmpty()
}

data class StorageVolumeStats(
    val label: String,
    val totalBytes: Long,
    val freeBytes: Long,
    val isRemovable: Boolean,
    val path: String?
) {
    val usedBytes: Long get() = (totalBytes - freeBytes).coerceAtLeast(0L)
    val usedRatio: Float get() = if (totalBytes > 0) (usedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

data class AdvancedSearchFilter(
    val query: String = "",
    val categoryFilter: String? = null, // ALL, ARCHIVE, DOCUMENT, IMAGE, VIDEO, AUDIO, APK
    val minSizeMb: Int = 0,
    val includeHidden: Boolean = false
)

class StorageRepository(
    private val context: Context,
    private val mamoRepo: MamoRepository
) {
    val workspaceRoot: File by lazy {
        File(context.filesDir, "MamoWorkspace").apply { mkdirs() }
    }
    val extractedRoot: File by lazy {
        File(workspaceRoot, "Extracted").apply { mkdirs() }
    }
    val compressedRoot: File by lazy {
        File(workspaceRoot, "Compressed").apply { mkdirs() }
    }
    val convertedRoot: File by lazy {
        File(workspaceRoot, "Converted").apply { mkdirs() }
    }
    val trashRoot: File by lazy {
        File(context.filesDir, ".mamo_trash").apply { mkdirs() }
    }

    fun getStorageVolumes(): List<StorageVolumeStats> {
        val list = mutableListOf<StorageVolumeStats>()
        runCatching {
            val internalStat = StatFs(Environment.getDataDirectory().path)
            list.add(
                StorageVolumeStats(
                    label = "Internal Storage",
                    totalBytes = internalStat.totalBytes,
                    freeBytes = internalStat.availableBytes,
                    isRemovable = false,
                    path = Environment.getExternalStorageDirectory().absolutePath
                )
            )
        }
        runCatching {
            val sm = context.getSystemService(Context.STORAGE_SERVICE) as StorageManager
            sm.storageVolumes.forEach { vol ->
                if (vol.isRemovable) {
                    val dir = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) vol.directory else null
                    val stat = dir?.let { StatFs(it.path) }
                    list.add(
                        StorageVolumeStats(
                            label = vol.getDescription(context) ?: "SD Card",
                            totalBytes = stat?.totalBytes ?: 0L,
                            freeBytes = stat?.availableBytes ?: 0L,
                            isRemovable = true,
                            path = dir?.absolutePath
                        )
                    )
                }
            }
        }
        return list
    }

    fun defaultPrimaryStorageInitialUri(): Uri? {
        return runCatching {
            DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:")
        }.getOrNull()
    }

    fun releaseSafPermission(treeUri: Uri) {
        runCatching {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            context.contentResolver.releasePersistableUriPermission(treeUri, flags)
        }
    }

    suspend fun listLocalDirectory(
        dir: File,
        showHidden: Boolean,
        sortField: SortField,
        sortOrder: SortOrder
    ): List<FileNode> = withContext(Dispatchers.IO) {
        if (!dir.exists() || !dir.isDirectory) return@withContext emptyList()
        val children = dir.listFiles()?.toList().orEmpty()
            .filter { showHidden || !it.name.startsWith(".") }
            .map { file ->
                val isDir = file.isDirectory
                val mime = if (isDir) "inode/directory" else guessMimeFromName(file.name)
                FileNode(
                    id = file.absolutePath,
                    name = file.name,
                    isDirectory = isDir,
                    sizeBytes = if (isDir) 0L else file.length(),
                    lastModified = file.lastModified(),
                    mimeType = mime,
                    localFile = file,
                    isHidden = file.name.startsWith("."),
                    childCount = if (isDir) file.listFiles()?.size ?: 0 else null
                )
            }
        sortNodes(children, sortField, sortOrder)
    }

    suspend fun listSafTree(
        treeUri: Uri,
        showHidden: Boolean,
        sortField: SortField,
        sortOrder: SortOrder
    ): List<FileNode> = withContext(Dispatchers.IO) {
        val docDir = DocumentFile.fromTreeUri(context, treeUri) ?: DocumentFile.fromSingleUri(context, treeUri)
            ?: return@withContext emptyList()
        val children = docDir.listFiles()
            .filter { showHidden || !(it.name ?: "").startsWith(".") }
            .map { doc ->
                val name = doc.name ?: "Unnamed"
                val isDir = doc.isDirectory
                FileNode(
                    id = doc.uri.toString(),
                    name = name,
                    isDirectory = isDir,
                    sizeBytes = if (isDir) 0L else doc.length(),
                    lastModified = doc.lastModified(),
                    mimeType = doc.type ?: if (isDir) "inode/directory" else guessMimeFromName(name),
                    contentUri = doc.uri,
                    isHidden = name.startsWith(".")
                )
            }
        sortNodes(children, sortField, sortOrder)
    }

    suspend fun queryCategory(
        category: ExplorerCategory,
        largeFileThresholdMb: Int,
        showHidden: Boolean,
        sortField: SortField,
        sortOrder: SortOrder,
        safTreeUris: List<Uri> = emptyList()
    ): List<FileNode> = withContext(Dispatchers.IO) {
        val safFiles by lazy {
            safTreeUris.flatMap { collectSafFilesRecursive(it, showHidden = showHidden) }
        }
        val nodes = when (category) {
            ExplorerCategory.RECENT -> {
                val mediaRecent = queryMediaStoreFiles(
                    selection = null,
                    selectionArgs = null,
                    limit = 100
                )
                val localRecent = collectLocalFilesRecursive(workspaceRoot, showHidden).map { toLocalFileNode(it) }
                (localRecent + safFiles + mediaRecent).distinctBy { it.name + it.sizeBytes }
                    .sortedByDescending { it.lastModified }
                    .take(150)
            }
            ExplorerCategory.DOWNLOADS -> {
                val mediaDl = queryDownloads()
                val safDl = safFiles.filter { it.id.contains("Download", ignoreCase = true) }
                (safDl + mediaDl).distinctBy { it.name + it.sizeBytes }
            }
            ExplorerCategory.DOCUMENTS -> {
                val mediaDocs = queryMediaStoreFiles(
                    selection = "${MediaStore.Files.FileColumns.MIME_TYPE} IN (?, ?, ?, ?, ?, ?, ?)",
                    selectionArgs = arrayOf(
                        "application/pdf",
                        "text/plain",
                        "text/csv",
                        "application/msword",
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                        "application/vnd.ms-excel",
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                    )
                )
                val docExts = setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "rtf", "csv", "odt", "ods", "odp")
                val safDocs = safFiles.filter { it.name.substringAfterLast('.', "").lowercase() in docExts }
                val localDocs = collectLocalFilesRecursive(workspaceRoot, showHidden)
                    .filter { it.extension.lowercase() in docExts }
                    .map { toLocalFileNode(it) }
                (localDocs + safDocs + mediaDocs).distinctBy { it.name + it.sizeBytes }
            }
            ExplorerCategory.IMAGES -> {
                val mediaImgs = queryMediaStoreTyped(MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
                val safImgs = safFiles.filter { it.mimeType.startsWith("image/") }
                (safImgs + mediaImgs).distinctBy { it.name + it.sizeBytes }
            }
            ExplorerCategory.VIDEOS -> {
                val mediaVids = queryMediaStoreTyped(MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
                val safVids = safFiles.filter { it.mimeType.startsWith("video/") }
                (safVids + mediaVids).distinctBy { it.name + it.sizeBytes }
            }
            ExplorerCategory.AUDIO -> {
                val mediaAud = queryMediaStoreTyped(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI)
                val safAud = safFiles.filter { it.mimeType.startsWith("audio/") }
                (safAud + mediaAud).distinctBy { it.name + it.sizeBytes }
            }
            ExplorerCategory.ARCHIVES -> {
                val mediaArchives = queryMediaStoreFiles(
                    selection = "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ? OR " +
                        "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ? OR " +
                        "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ? OR " +
                        "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ? OR " +
                        "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?",
                    selectionArgs = arrayOf("%.zip", "%.rar", "%.7z", "%.tar%", "%.gz")
                )
                val archiveExts = setOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "tbz2", "xz", "txz", "z", "iso", "cab", "arj", "lzh", "lzma", "zst", "cpio", "wim", "dmg")
                val safArchives = safFiles.filter { it.name.substringAfterLast('.', "").lowercase() in archiveExts }
                val localArchives = collectLocalFilesRecursive(workspaceRoot, showHidden = true)
                    .filter { FileRecognizer.inspectFile(it).isArchive }
                    .map { toLocalFileNode(it) }
                (localArchives + safArchives + mediaArchives).distinctBy { it.name + it.sizeBytes }
            }
            ExplorerCategory.APK_FILES -> {
                val mediaApks = queryMediaStoreFiles(
                    selection = "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ? OR ${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?",
                    selectionArgs = arrayOf("%.apk", "%.xapk")
                )
                val apkExts = setOf("apk", "xapk", "apks", "aab")
                val safApks = safFiles.filter { it.name.substringAfterLast('.', "").lowercase() in apkExts }
                val localApks = collectLocalFilesRecursive(workspaceRoot, showHidden = true)
                    .filter { it.extension.lowercase() in apkExts }
                    .map { toLocalFileNode(it) }
                (localApks + safApks + mediaApks).distinctBy { it.name + it.sizeBytes }
            }
            ExplorerCategory.LARGE_FILES -> {
                val minBytes = largeFileThresholdMb.toLong() * 1024L * 1024L
                val mediaLarge = queryMediaStoreFiles(
                    selection = "${MediaStore.Files.FileColumns.SIZE} >= ?",
                    selectionArgs = arrayOf(minBytes.toString())
                )
                val safLarge = safFiles.filter { it.sizeBytes >= minBytes }
                val localLarge = collectLocalFilesRecursive(workspaceRoot, showHidden = true)
                    .filter { it.length() >= minBytes }
                    .map { toLocalFileNode(it) }
                (localLarge + safLarge + mediaLarge).distinctBy { it.id }
            }
            ExplorerCategory.HIDDEN_FILES -> {
                val localHidden = collectLocalFilesRecursive(workspaceRoot, showHidden = true)
                    .filter { it.name.startsWith(".") }
                    .map { toLocalFileNode(it) }
                val safHidden = safTreeUris.flatMap { collectSafFilesRecursive(it, showHidden = true) }
                    .filter { it.name.startsWith(".") }
                (localHidden + safHidden).distinctBy { it.id }
            }
            ExplorerCategory.INTERNAL_STORAGE -> {
                val extDir = runCatching { Environment.getExternalStorageDirectory() }.getOrNull()
                if (extDir != null && extDir.exists() && extDir.canRead() && !extDir.listFiles().isNullOrEmpty()) {
                    listLocalDirectory(extDir, showHidden, sortField, sortOrder)
                } else {
                    listLocalDirectory(workspaceRoot, showHidden, sortField, sortOrder)
                }
            }
            ExplorerCategory.SD_CARD -> {
                val removableDir = getStorageVolumes()
                    .firstOrNull { it.isRemovable && it.path != null }
                    ?.path?.let { File(it) }
                if (removableDir != null && removableDir.canRead()) {
                    listLocalDirectory(removableDir, showHidden, sortField, sortOrder)
                } else {
                    emptyList()
                }
            }
            else -> emptyList()
        }
        sortNodes(nodes, sortField, sortOrder)
    }

    suspend fun searchFiles(
        filter: AdvancedSearchFilter,
        currentDir: File?,
        safTreeUris: List<Uri> = emptyList()
    ): List<FileNode> = withContext(Dispatchers.IO) {
        val searchRoot = currentDir ?: workspaceRoot
        val localMatches = collectLocalFilesRecursive(searchRoot, filter.includeHidden)
            .map { toLocalFileNode(it) }
        val safMatches = safTreeUris.flatMap { collectSafFilesRecursive(it, filter.includeHidden, maxFiles = 200) }

        val mediaMatches = if (filter.query.isNotBlank()) {
            queryMediaStoreFiles(
                selection = "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?",
                selectionArgs = arrayOf("%${filter.query}%"),
                limit = 150
            )
        } else {
            emptyList()
        }

        val combined = (localMatches + safMatches + mediaMatches).distinctBy { it.id }
        val minBytes = filter.minSizeMb.toLong() * 1024L * 1024L
        combined.filter { node ->
            val matchesQuery = filter.query.isBlank() || node.name.contains(filter.query, ignoreCase = true)
            val matchesSize = node.isDirectory || node.sizeBytes >= minBytes
            val matchesCategory = when (filter.categoryFilter) {
                null, "ALL" -> true
                "ARCHIVE" -> node.name.substringAfterLast('.', "").lowercase() in setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "iso", "cab", "zst")
                "DOCUMENT" -> node.mimeType.contains("pdf") || node.mimeType.contains("text") || node.mimeType.contains("document")
                "IMAGE" -> node.mimeType.startsWith("image/")
                "VIDEO" -> node.mimeType.startsWith("video/")
                "AUDIO" -> node.mimeType.startsWith("audio/")
                "APK" -> node.name.lowercase().endsWith(".apk") || node.name.lowercase().endsWith(".xapk")
                else -> true
            }
            matchesQuery && matchesSize && matchesCategory
        }
    }

    suspend fun computeDirectorySize(node: FileNode): Long = withContext(Dispatchers.IO) {
        node.localFile?.let { file ->
            if (!file.isDirectory) return@withContext file.length()
            return@withContext file.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        }
        node.contentUri?.let { uri ->
            val doc = DocumentFile.fromTreeUri(context, uri) ?: return@withContext node.sizeBytes
            fun sumDoc(d: DocumentFile): Long {
                if (!d.isDirectory) return d.length()
                return d.listFiles().sumOf { sumDoc(it) }
            }
            return@withContext sumDoc(doc)
        }
        node.sizeBytes
    }

    suspend fun createFolder(parentDir: File?, parentTreeUri: Uri?, folderName: String): Boolean = withContext(Dispatchers.IO) {
        val cleanName = folderName.trim().replace("/", "_")
        if (cleanName.isEmpty()) return@withContext false
        if (parentDir != null) {
            return@withContext File(parentDir, cleanName).mkdirs()
        }
        if (parentTreeUri != null) {
            val doc = DocumentFile.fromTreeUri(context, parentTreeUri) ?: return@withContext false
            return@withContext doc.createDirectory(cleanName) != null
        }
        false
    }

    suspend fun renameNode(node: FileNode, newName: String): Boolean = withContext(Dispatchers.IO) {
        val clean = newName.trim().replace("/", "_")
        if (clean.isEmpty()) return@withContext false
        node.localFile?.let { file ->
            val target = File(file.parentFile, clean)
            return@withContext !target.exists() && file.renameTo(target)
        }
        node.contentUri?.let { uri ->
            val doc = DocumentFile.fromSingleUri(context, uri) ?: return@withContext false
            return@withContext doc.renameTo(clean)
        }
        false
    }

    suspend fun moveToTrash(node: FileNode): Boolean = withContext(Dispatchers.IO) {
        val local = node.localFile
        if (local != null && local.exists()) {
            val trashName = "${System.currentTimeMillis()}_${local.name}"
            val trashTarget = File(trashRoot, trashName)
            val totalSize = if (local.isDirectory) local.walkTopDown().filter { it.isFile }.sumOf { it.length() } else local.length()
            val moved = local.renameTo(trashTarget) || run {
                local.copyRecursively(trashTarget, overwrite = true) && local.deleteRecursively()
            }
            if (moved) {
                mamoRepo.addTrashItem(
                    TrashEntity(
                        originalName = local.name,
                        originalParentUriOrPath = local.parentFile?.absolutePath ?: workspaceRoot.absolutePath,
                        trashFilePath = trashTarget.absolutePath,
                        mimeType = node.mimeType,
                        isDirectory = node.isDirectory,
                        sizeBytes = totalSize
                    )
                )
                mamoRepo.addHistory(local.name, "DELETE", "SUCCESS", trashTarget.absolutePath, totalSize, "Moved to Trash")
                return@withContext true
            }
        }
        val uri = node.contentUri
        if (uri != null) {
            val doc = DocumentFile.fromSingleUri(context, uri)
            val deleted = doc?.delete() == true
            if (deleted) {
                mamoRepo.addHistory(node.name, "DELETE", "SUCCESS", uri.toString(), node.sizeBytes, "Deleted SAF item")
            }
            return@withContext deleted
        }
        false
    }

    suspend fun restoreFromTrash(item: TrashEntity): Boolean = withContext(Dispatchers.IO) {
        val trashFile = File(item.trashFilePath)
        if (!trashFile.exists()) {
            mamoRepo.removeTrashRecord(item.id)
            return@withContext false
        }
        val destDir = File(item.originalParentUriOrPath).apply { mkdirs() }
        var target = File(destDir, item.originalName)
        if (target.exists()) {
            target = File(destDir, "restored_${System.currentTimeMillis()}_${item.originalName}")
        }
        val ok = trashFile.renameTo(target) || run {
            trashFile.copyRecursively(target, overwrite = true) && trashFile.deleteRecursively()
        }
        if (ok) {
            mamoRepo.removeTrashRecord(item.id)
            mamoRepo.addHistory(item.originalName, "RESTORE", "SUCCESS", target.absolutePath, item.sizeBytes)
        }
        ok
    }

    suspend fun deletePermanentlyFromTrash(item: TrashEntity) = withContext(Dispatchers.IO) {
        File(item.trashFilePath).deleteRecursively()
        mamoRepo.removeTrashRecord(item.id)
    }

    suspend fun emptyTrash(items: List<TrashEntity>) = withContext(Dispatchers.IO) {
        items.forEach { File(it.trashFilePath).deleteRecursively() }
        mamoRepo.clearTrashRecords()
    }

    suspend fun copyOrMoveNodes(
        sources: List<FileNode>,
        destinationDir: File?,
        destinationTreeUri: Uri?,
        isMove: Boolean,
        onProgress: (Int, Int, String) -> Unit = { _, _, _ -> }
    ): Int = withContext(Dispatchers.IO) {
        var successCount = 0
        val total = sources.size
        sources.forEachIndexed { index, node ->
            onProgress(index, total, node.name)
            val copied = copySingleNode(node, destinationDir, destinationTreeUri)
            if (copied) {
                if (isMove) {
                    node.localFile?.deleteRecursively()
                    node.contentUri?.let { DocumentFile.fromSingleUri(context, it)?.delete() }
                }
                successCount++
            }
        }
        onProgress(total, total, "")
        successCount
    }

    private fun copySingleNode(node: FileNode, destDir: File?, destTreeUri: Uri?): Boolean {
        val localSrc = node.localFile
        if (destDir != null && localSrc != null) {
            val target = uniqueLocalTarget(destDir, localSrc.name)
            return if (localSrc.isDirectory) {
                localSrc.copyRecursively(target, overwrite = false)
            } else {
                localSrc.inputStream().use { inp -> target.outputStream().use { out -> inp.copyTo(out) } }
                true
            }
        }
        if (destDir != null && node.contentUri != null) {
            val target = uniqueLocalTarget(destDir, node.name)
            return context.contentResolver.openInputStream(node.contentUri)?.use { inp ->
                target.outputStream().use { out -> inp.copyTo(out) }
                true
            } ?: false
        }
        if (destTreeUri != null) {
            val parentDoc = DocumentFile.fromTreeUri(context, destTreeUri) ?: return false
            val targetDoc = parentDoc.createFile(node.mimeType, node.name) ?: return false
            val input = localSrc?.inputStream() ?: node.contentUri?.let { context.contentResolver.openInputStream(it) }
                ?: return false
            return input.use { inp ->
                context.contentResolver.openOutputStream(targetDoc.uri)?.use { out ->
                    inp.copyTo(out)
                    true
                } ?: false
            }
        }
        return false
    }

    /**
     * Stages any SAF/MediaStore Uri into an app-managed local working file so
     * random-access archive engines (Zip4j, 7-Zip-JBinding) and PdfRenderer can seek freely.
     */
    suspend fun materializeToLocalCache(uri: Uri, fallbackName: String = "document"): File = withContext(Dispatchers.IO) {
        if (uri.scheme == ContentResolver.SCHEME_FILE && uri.path != null) {
            return@withContext File(uri.path!!)
        }
        val name = resolveDisplayName(uri) ?: fallbackName
        val cacheDir = File(context.cacheDir, "staged_inputs").apply { mkdirs() }
        val target = File(cacheDir, "${System.currentTimeMillis()}_$name")
        context.contentResolver.openInputStream(uri)?.use { input ->
            BufferedInputStream(input, 64 * 1024).use { bis ->
                BufferedOutputStream(FileOutputStream(target), 64 * 1024).use { bos ->
                    bis.copyTo(bos, 64 * 1024)
                }
            }
        } ?: throw IllegalStateException("Unable to read URI: $uri")
        target
    }

    suspend fun copyDirectoryToSafTree(localDir: File, targetTreeUri: Uri): Int = withContext(Dispatchers.IO) {
        val rootDoc = DocumentFile.fromTreeUri(context, targetTreeUri) ?: return@withContext 0
        var count = 0
        fun copyDir(src: File, destDoc: DocumentFile) {
            src.listFiles()?.forEach { child ->
                if (child.isDirectory) {
                    val sub = destDoc.findFile(child.name)?.takeIf { it.isDirectory }
                        ?: destDoc.createDirectory(child.name)
                    if (sub != null) copyDir(child, sub)
                } else {
                    val mime = guessMimeFromName(child.name)
                    val outDoc = destDoc.createFile(mime, child.name)
                    if (outDoc != null) {
                        context.contentResolver.openOutputStream(outDoc.uri)?.use { out ->
                            FileInputStream(child).use { inp -> inp.copyTo(out, 64 * 1024) }
                        }
                        count++
                    }
                }
            }
        }
        copyDir(localDir, rootDoc)
        count
    }

    fun resolveDisplayName(uri: Uri): String? {
        if (uri.scheme == ContentResolver.SCHEME_FILE) return File(uri.path ?: return null).name
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return cursor.getString(idx)
                }
            }
        }
        return DocumentFile.fromSingleUri(context, uri)?.name
    }

    fun createShareIntent(nodes: List<FileNode>): Intent? {
        val uris = nodes.mapNotNull { node ->
            when {
                node.contentUri != null -> node.contentUri
                node.localFile != null && !node.isDirectory -> FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    node.localFile
                )
                else -> null
            }
        }
        if (uris.isEmpty()) return null
        return if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = nodes.first().mimeType.ifBlank { "*/*" }
                putExtra(Intent.EXTRA_STREAM, uris.first())
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }

    fun createExternalOpenIntent(file: File?, uri: Uri?, mimeType: String): Intent? {
        val targetUri = uri ?: file?.let {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", it)
        } ?: return null
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(targetUri, mimeType.ifBlank { "*/*" })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun queryDownloads(): List<FileNode> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            queryMediaStoreTyped(MediaStore.Downloads.EXTERNAL_CONTENT_URI)
        } else {
            emptyList()
        }
    }

    private fun queryMediaStoreTyped(collectionUri: Uri, limit: Int = 200): List<FileNode> {
        val results = mutableListOf<FileNode>()
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.MIME_TYPE
        )
        runCatching {
            context.contentResolver.query(
                collectionUri,
                projection,
                null,
                null,
                "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
                while (cursor.moveToNext() && results.size < limit) {
                    val id = cursor.getLong(idCol)
                    val name = cursor.getString(nameCol) ?: continue
                    val size = cursor.getLong(sizeCol)
                    val date = cursor.getLong(dateCol) * 1000L
                    val mime = cursor.getString(mimeCol) ?: guessMimeFromName(name)
                    val itemUri = ContentUris.withAppendedId(collectionUri, id)
                    results.add(
                        FileNode(
                            id = itemUri.toString(),
                            name = name,
                            isDirectory = false,
                            sizeBytes = size,
                            lastModified = date,
                            mimeType = mime,
                            contentUri = itemUri
                        )
                    )
                }
            }
        }
        return results
    }

    private fun queryMediaStoreFiles(
        selection: String?,
        selectionArgs: Array<String>?,
        limit: Int = 200
    ): List<FileNode> {
        val results = mutableListOf<FileNode>()
        val collection = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.DATE_MODIFIED,
            MediaStore.Files.FileColumns.MIME_TYPE
        )
        runCatching {
            context.contentResolver.query(
                collection,
                projection,
                selection,
                selectionArgs,
                "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)
                while (cursor.moveToNext() && results.size < limit) {
                    val id = cursor.getLong(idCol)
                    val name = cursor.getString(nameCol) ?: continue
                    val size = cursor.getLong(sizeCol)
                    val date = cursor.getLong(dateCol) * 1000L
                    val mime = cursor.getString(mimeCol) ?: guessMimeFromName(name)
                    val itemUri = ContentUris.withAppendedId(collection, id)
                    results.add(
                        FileNode(
                            id = itemUri.toString(),
                            name = name,
                            isDirectory = false,
                            sizeBytes = size,
                            lastModified = date,
                            mimeType = mime,
                            contentUri = itemUri
                        )
                    )
                }
            }
        }
        return results
    }

    private fun collectLocalFilesRecursive(root: File, showHidden: Boolean): List<File> {
        if (!root.exists()) return emptyList()
        return root.walkTopDown()
            .onEnter { dir -> showHidden || !dir.name.startsWith(".") }
            .filter { it.isFile && (showHidden || !it.name.startsWith(".")) }
            .toList()
    }

    private fun collectSafFilesRecursive(
        treeUri: Uri,
        showHidden: Boolean,
        maxFiles: Int = 250,
        maxDepth: Int = 4
    ): List<FileNode> {
        val root = runCatching { DocumentFile.fromTreeUri(context, treeUri) }.getOrNull() ?: return emptyList()
        val results = mutableListOf<FileNode>()
        fun walk(dir: DocumentFile, depth: Int) {
            if (depth > maxDepth || results.size >= maxFiles) return
            val children = runCatching { dir.listFiles() }.getOrNull() ?: return
            for (doc in children) {
                if (results.size >= maxFiles) break
                val name = doc.name ?: continue
                if (!showHidden && name.startsWith(".")) continue
                if (doc.isDirectory) {
                    walk(doc, depth + 1)
                } else {
                    results.add(
                        FileNode(
                            id = doc.uri.toString(),
                            name = name,
                            isDirectory = false,
                            sizeBytes = doc.length(),
                            lastModified = doc.lastModified(),
                            mimeType = doc.type ?: guessMimeFromName(name),
                            contentUri = doc.uri,
                            isHidden = name.startsWith(".")
                        )
                    )
                }
            }
        }
        walk(root, 0)
        return results
    }

    private fun toLocalFileNode(file: File): FileNode {
        return FileNode(
            id = file.absolutePath,
            name = file.name,
            isDirectory = file.isDirectory,
            sizeBytes = if (file.isDirectory) 0L else file.length(),
            lastModified = file.lastModified(),
            mimeType = guessMimeFromName(file.name),
            localFile = file,
            isHidden = file.name.startsWith(".")
        )
    }

    private fun uniqueLocalTarget(dir: File, name: String): File {
        val initial = File(dir, name)
        if (!initial.exists()) return initial
        val base = initial.nameWithoutExtension
        val ext = initial.extension
        var idx = 1
        while (true) {
            val candidate = File(dir, if (ext.isNotEmpty()) "${base}_($idx).$ext" else "${base}_($idx)")
            if (!candidate.exists()) return candidate
            idx++
        }
    }

    private fun sortNodes(nodes: List<FileNode>, field: SortField, order: SortOrder): List<FileNode> {
        val comparator = Comparator<FileNode> { a, b ->
            if (a.isDirectory != b.isDirectory) {
                return@Comparator if (a.isDirectory) -1 else 1
            }
            val cmp = when (field) {
                SortField.NAME -> a.name.lowercase().compareTo(b.name.lowercase())
                SortField.SIZE -> a.sizeBytes.compareTo(b.sizeBytes)
                SortField.DATE -> a.lastModified.compareTo(b.lastModified)
                SortField.TYPE -> a.name.substringAfterLast('.', "").lowercase()
                    .compareTo(b.name.substringAfterLast('.', "").lowercase())
            }
            if (order == SortOrder.ASC) cmp else -cmp
        }
        return nodes.sortedWith(comparator)
    }

    fun guessMimeFromName(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }
}
