package com.example.ui.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.archive.*
import com.example.core.converter.ConversionOutcome
import com.example.core.converter.ConversionType
import com.example.core.converter.FileConverterEngine
import com.example.core.converter.ImageTargetFormat
import com.example.core.recognition.FileRecognizer
import com.example.core.recognition.PreviewSupport
import com.example.core.recognition.RecognizedFile
import com.example.core.security.ArchiveSafetyLimits
import com.example.core.storage.*
import com.example.data.db.*
import com.example.ui.i18n.LanguagePreference
import com.example.ui.theme.ThemePreference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.charset.StandardCharsets

data class ClipboardState(
    val nodes: List<FileNode>,
    val isMove: Boolean
)

data class ExplorerUiState(
    val title: String = "MAMO Workspace",
    val currentLocalDir: File? = null,
    val currentSafUri: Uri? = null,
    val currentCategory: ExplorerCategory? = null,
    val items: List<FileNode> = emptyList(),
    val selectedIds: Set<String> = emptySet(),
    val sortField: SortField = SortField.NAME,
    val sortOrder: SortOrder = SortOrder.ASC,
    val searchFilter: AdvancedSearchFilter = AdvancedSearchFilter(),
    val isSearchMode: Boolean = false,
    val isLoading: Boolean = false,
    val clipboard: ClipboardState? = null,
    val computedSizes: Map<String, Long> = emptyMap(),
    val statusMessage: String? = null,
    val needsSafAccessPrompt: Boolean = false
)

data class ArchiveUiState(
    val archiveFile: File? = null,
    val inspection: ArchiveInspectionResult? = null,
    val currentInnerPath: String = "",
    val selectedEntryPaths: Set<String> = emptySet(),
    val searchQuery: String = "",
    val customDestinationTreeUri: Uri? = null,
    val customDestinationDir: File? = null,
    val autoSubfolder: Boolean = true,
    val password: String = "",
    val requiresPasswordPrompt: Boolean = false,
    val conflictPolicy: ConflictPolicy = ConflictPolicy.RENAME,
    val progress: OperationProgress = OperationProgress(),
    val lastOutcome: ExtractionOutcome? = null,
    val isInspecting: Boolean = false,
    val errorMessage: String? = null
)

data class SmartExtractorUiState(
    val targetFile: File? = null,
    val report: SmartInspectionReport? = null,
    val selectedEntryPaths: Set<String> = emptySet(),
    val password: String = "",
    val isAnalyzing: Boolean = false,
    val progress: OperationProgress = OperationProgress(),
    val result: SmartExtractionResult? = null,
    val errorMessage: String? = null
)

data class CreateArchiveUiState(
    val sourceFiles: List<File> = emptyList(),
    val selectedFormat: ArchiveFormat = ArchiveFormat.ZIP,
    val level: CompressionLevelOption = CompressionLevelOption.NORMAL,
    val password: String = "",
    val outputName: String = "mamo_archive",
    val customDestinationTreeUri: Uri? = null,
    val progress: OperationProgress = OperationProgress(),
    val createdFile: File? = null,
    val errorMessage: String? = null
)

data class ConverterUiState(
    val sourceFiles: List<File> = emptyList(),
    val conversionType: ConversionType = ConversionType.IMAGE_FORMAT,
    val targetImageFormat: ImageTargetFormat = ImageTargetFormat.PNG,
    val quality: Int = 92,
    val isConverting: Boolean = false,
    val outcome: ConversionOutcome? = null,
    val errorMessage: String? = null
)

data class PreviewUiState(
    val file: File? = null,
    val originalUri: Uri? = null,
    val recognized: RecognizedFile? = null,
    val textContent: String? = null,
    val officePreview: OfficeDocumentPreview? = null,
    val apkReport: ApkMetadataReport? = null,
    val hexDump: String? = null,
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

class MamoViewModel(application: Application) : AndroidViewModel(application) {

    private val db = MamoDatabase.getInstance(application)
    val repo = MamoRepository(db)
    val storageRepo = StorageRepository(application, repo)

    val settings: StateFlow<AppSettingsEntity> = repo.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettingsEntity())

    val favorites: StateFlow<List<FavoriteEntity>> = repo.favorites
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val history: StateFlow<List<HistoryEntity>> = repo.history
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val trash: StateFlow<List<TrashEntity>> = repo.trash
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val safRoots: StateFlow<List<SafRootEntity>> = repo.safRoots
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _volumes = MutableStateFlow<List<StorageVolumeStats>>(emptyList())
    val volumes: StateFlow<List<StorageVolumeStats>> = _volumes.asStateFlow()

    private val _explorer = MutableStateFlow(ExplorerUiState(currentLocalDir = storageRepo.workspaceRoot))
    val explorer: StateFlow<ExplorerUiState> = _explorer.asStateFlow()

    private val _archive = MutableStateFlow(ArchiveUiState())
    val archive: StateFlow<ArchiveUiState> = _archive.asStateFlow()

    private val _smartExtractor = MutableStateFlow(SmartExtractorUiState())
    val smartExtractor: StateFlow<SmartExtractorUiState> = _smartExtractor.asStateFlow()

    private val _createArchive = MutableStateFlow(CreateArchiveUiState())
    val createArchive: StateFlow<CreateArchiveUiState> = _createArchive.asStateFlow()

    private val _converter = MutableStateFlow(ConverterUiState())
    val converter: StateFlow<ConverterUiState> = _converter.asStateFlow()

    private val _preview = MutableStateFlow(PreviewUiState())
    val preview: StateFlow<PreviewUiState> = _preview.asStateFlow()

    private var activePauseController = PauseController()
    private val safNavigationStack = ArrayDeque<Pair<Uri, String>>()

    init {
        refreshVolumes()
        reconcilePersistedSafPermissions()
        openLocalDirectory(storageRepo.workspaceRoot)
    }

    private fun reconcilePersistedSafPermissions() {
        viewModelScope.launch(Dispatchers.IO) {
            val resolver = getApplication<Application>().contentResolver
            val persisted = resolver.persistedUriPermissions.filter { it.isReadPermission }
            persisted.forEach { perm ->
                val uri = perm.uri
                val doc = DocumentFile.fromTreeUri(getApplication(), uri)
                if (doc != null && doc.exists()) {
                    val name = doc.name ?: "Device Folder"
                    val isSd = uri.toString().contains("primary", ignoreCase = true).not()
                    repo.addSafRoot(SafRootEntity(uri.toString(), name, isSd))
                }
            }
        }
    }

    fun refreshVolumes() {
        viewModelScope.launch(Dispatchers.IO) {
            _volumes.value = storageRepo.getStorageVolumes()
        }
    }

    fun themePreference(s: AppSettingsEntity): ThemePreference = when (s.themeMode) {
        "DARK" -> ThemePreference.DARK
        "LIGHT" -> ThemePreference.LIGHT
        else -> ThemePreference.SYSTEM
    }

    fun languagePreference(s: AppSettingsEntity): LanguagePreference = when (s.languageMode) {
        "AR" -> LanguagePreference.AR
        "EN" -> LanguagePreference.EN
        else -> LanguagePreference.SYSTEM
    }

    fun cycleTheme() {
        viewModelScope.launch {
            repo.updateSettings { cur ->
                val next = when (cur.themeMode) {
                    "SYSTEM" -> "DARK"
                    "DARK" -> "LIGHT"
                    else -> "SYSTEM"
                }
                cur.copy(themeMode = next)
            }
        }
    }

    fun setThemeMode(mode: String) {
        viewModelScope.launch { repo.updateSettings { it.copy(themeMode = mode) } }
    }

    fun toggleLanguageQuick(currentlyArabic: Boolean) {
        viewModelScope.launch {
            repo.updateSettings { it.copy(languageMode = if (currentlyArabic) "EN" else "AR") }
        }
    }

    fun setLanguageMode(mode: String) {
        viewModelScope.launch { repo.updateSettings { it.copy(languageMode = mode) } }
    }

    fun updateSettings(transform: (AppSettingsEntity) -> AppSettingsEntity) {
        viewModelScope.launch {
            repo.updateSettings(transform)
            refreshCurrentExplorer()
        }
    }

    // --- SAF Mounts ---
    fun registerSafRoot(uri: Uri) {
        val resolver = getApplication<Application>().contentResolver
        runCatching {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            resolver.takePersistableUriPermission(uri, flags)
        }
        val doc = DocumentFile.fromTreeUri(getApplication(), uri)
        val name = doc?.name ?: "Device Storage"
        val isSd = uri.toString().contains("primary", ignoreCase = true).not()
        viewModelScope.launch {
            repo.addSafRoot(SafRootEntity(uri.toString(), name, isSd))
            openSafTree(uri, name, clearStack = true)
        }
    }

    fun unmountSafRoot(treeUri: String) {
        viewModelScope.launch {
            storageRepo.releaseSafPermission(Uri.parse(treeUri))
            repo.removeSafRoot(treeUri)
            refreshCurrentExplorer()
        }
    }

    fun handlePickedMediaUris(uris: List<Uri>, onOpenPreview: (File, Uri?) -> Unit) {
        if (uris.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val mediaDir = File(storageRepo.workspaceRoot, "PickedMedia").apply { mkdirs() }
            val stagedFiles = uris.mapNotNull { uri ->
                runCatching {
                    val name = storageRepo.resolveDisplayName(uri) ?: "media_${System.currentTimeMillis()}"
                    val staged = storageRepo.materializeToLocalCache(uri, name)
                    val target = File(mediaDir, name)
                    if (staged.absolutePath != target.absolutePath) {
                        staged.copyTo(target, overwrite = true)
                    }
                    target
                }.getOrNull()
            }
            if (stagedFiles.size == 1) {
                val first = stagedFiles.first()
                withContext(Dispatchers.Main) {
                    onOpenPreview(first, uris.firstOrNull())
                }
            } else if (stagedFiles.isNotEmpty()) {
                openLocalDirectory(mediaDir)
            }
        }
    }

    // --- Explorer Actions ---
    fun openLocalDirectory(dir: File) {
        safNavigationStack.clear()
        viewModelScope.launch {
            _explorer.update {
                it.copy(
                    title = if (dir == storageRepo.workspaceRoot) "MAMO Workspace" else dir.name,
                    currentLocalDir = dir,
                    currentSafUri = null,
                    currentCategory = null,
                    isSearchMode = false,
                    selectedIds = emptySet(),
                    isLoading = true,
                    needsSafAccessPrompt = safRoots.value.isEmpty() && dir == storageRepo.workspaceRoot
                )
            }
            val s = settings.value
            val items = storageRepo.listLocalDirectory(dir, s.showHiddenFiles, _explorer.value.sortField, _explorer.value.sortOrder)
            _explorer.update { it.copy(items = items, isLoading = false) }
        }
    }

    fun openSafTree(uri: Uri, title: String, clearStack: Boolean = false) {
        if (clearStack) safNavigationStack.clear()
        viewModelScope.launch {
            _explorer.update {
                it.copy(
                    title = title,
                    currentLocalDir = null,
                    currentSafUri = uri,
                    currentCategory = null,
                    isSearchMode = false,
                    selectedIds = emptySet(),
                    isLoading = true,
                    needsSafAccessPrompt = false
                )
            }
            val s = settings.value
            val items = storageRepo.listSafTree(uri, s.showHiddenFiles, _explorer.value.sortField, _explorer.value.sortOrder)
            _explorer.update { it.copy(items = items, isLoading = false) }
        }
    }

    fun navigateUpInExplorer(): Boolean {
        val curSaf = _explorer.value.currentSafUri
        if (curSaf != null && safNavigationStack.isNotEmpty()) {
            val (prevUri, prevTitle) = safNavigationStack.removeLast()
            openSafTree(prevUri, prevTitle, clearStack = false)
            return true
        }
        val curDir = _explorer.value.currentLocalDir
        if (curDir != null && curDir != storageRepo.workspaceRoot) {
            val parent = curDir.parentFile
            if (parent != null && parent.absolutePath.startsWith(getApplication<Application>().filesDir.absolutePath)) {
                openLocalDirectory(parent)
                return true
            }
        }
        return false
    }

    fun openExplorerNode(node: FileNode, onOpenArchive: (File) -> Unit, onOpenPreview: (File, Uri?) -> Unit) {
        if (node.isDirectory) {
            if (node.localFile != null) {
                openLocalDirectory(node.localFile)
            } else if (node.contentUri != null) {
                _explorer.value.currentSafUri?.let { cur ->
                    safNavigationStack.addLast(cur to _explorer.value.title)
                }
                openSafTree(node.contentUri, node.name, clearStack = false)
            }
            return
        }
        viewModelScope.launch {
            val localFile = node.localFile ?: runCatching {
                node.contentUri?.let { storageRepo.materializeToLocalCache(it, node.name) }
            }.getOrNull() ?: return@launch

            val recognized = FileRecognizer.inspectFile(localFile)
            if (recognized.isArchive && recognized.previewSupport == PreviewSupport.INTERNAL_ARCHIVE) {
                onOpenArchive(localFile)
            } else {
                onOpenPreview(localFile, node.contentUri)
            }
        }
    }

    fun openCategory(category: ExplorerCategory, title: String) {
        if (category == ExplorerCategory.INTERNAL_STORAGE) {
            val internalRoot = safRoots.value.firstOrNull { !it.isSdCard }
            if (internalRoot != null) {
                openSafTree(Uri.parse(internalRoot.treeUri), internalRoot.displayName, clearStack = true)
                return
            }
        }
        if (category == ExplorerCategory.SD_CARD) {
            val sdRoot = safRoots.value.firstOrNull { it.isSdCard }
            if (sdRoot != null) {
                openSafTree(Uri.parse(sdRoot.treeUri), sdRoot.displayName, clearStack = true)
                return
            }
        }
        safNavigationStack.clear()
        viewModelScope.launch {
            val needsPrompt = when (category) {
                ExplorerCategory.FAVORITES, ExplorerCategory.TRASH -> false
                ExplorerCategory.INTERNAL_STORAGE -> safRoots.value.none { !it.isSdCard }
                ExplorerCategory.SD_CARD -> safRoots.value.none { it.isSdCard }
                else -> safRoots.value.isEmpty()
            }
            _explorer.update {
                it.copy(
                    title = title,
                    currentLocalDir = null,
                    currentSafUri = null,
                    currentCategory = category,
                    isSearchMode = false,
                    selectedIds = emptySet(),
                    isLoading = true,
                    needsSafAccessPrompt = needsPrompt
                )
            }
            val s = settings.value
            val safUris = safRoots.value.map { Uri.parse(it.treeUri) }
            val items = if (category == ExplorerCategory.FAVORITES) {
                favorites.value.map { fav ->
                    val f = File(fav.uriOrPath).takeIf { it.exists() }
                    val uri = if (f == null) Uri.parse(fav.uriOrPath) else null
                    FileNode(
                        id = fav.uriOrPath,
                        name = fav.displayName,
                        isDirectory = fav.isDirectory,
                        sizeBytes = fav.sizeBytes,
                        lastModified = fav.addedAt,
                        mimeType = fav.mimeType,
                        localFile = f,
                        contentUri = uri
                    )
                }
            } else {
                storageRepo.queryCategory(
                    category = category,
                    largeFileThresholdMb = s.largeFileThresholdMb,
                    showHidden = s.showHiddenFiles,
                    sortField = _explorer.value.sortField,
                    sortOrder = _explorer.value.sortOrder,
                    safTreeUris = safUris
                )
            }
            _explorer.update { it.copy(items = items, isLoading = false) }
        }
    }

    fun refreshCurrentExplorer() {
        val st = _explorer.value
        when {
            st.isSearchMode -> executeSearch(st.searchFilter)
            st.currentLocalDir != null -> openLocalDirectory(st.currentLocalDir)
            st.currentSafUri != null -> openSafTree(st.currentSafUri, st.title)
            st.currentCategory != null -> openCategory(st.currentCategory, st.title)
        }
    }

    fun setSort(field: SortField, order: SortOrder) {
        _explorer.update { it.copy(sortField = field, sortOrder = order) }
        refreshCurrentExplorer()
    }

    fun toggleSearchMode(enabled: Boolean) {
        _explorer.update { it.copy(isSearchMode = enabled) }
        if (!enabled) refreshCurrentExplorer()
    }

    fun executeSearch(filter: AdvancedSearchFilter) {
        viewModelScope.launch {
            _explorer.update { it.copy(searchFilter = filter, isSearchMode = true, isLoading = true) }
            val safUris = safRoots.value.map { Uri.parse(it.treeUri) }
            val results = storageRepo.searchFiles(filter, _explorer.value.currentLocalDir, safUris)
            _explorer.update { it.copy(items = results, isLoading = false) }
        }
    }

    fun toggleSelectNode(id: String) {
        _explorer.update { st ->
            val next = if (id in st.selectedIds) st.selectedIds - id else st.selectedIds + id
            st.copy(selectedIds = next)
        }
    }

    fun clearSelection() {
        _explorer.update { it.copy(selectedIds = emptySet()) }
    }

    fun selectAllExplorer() {
        _explorer.update { st -> st.copy(selectedIds = st.items.map { it.id }.toSet()) }
    }

    fun createNewFolder(name: String) {
        val st = _explorer.value
        viewModelScope.launch {
            storageRepo.createFolder(st.currentLocalDir, st.currentSafUri, name)
            refreshCurrentExplorer()
        }
    }

    fun renameSelectedNode(node: FileNode, newName: String) {
        viewModelScope.launch {
            storageRepo.renameNode(node, newName)
            clearSelection()
            refreshCurrentExplorer()
        }
    }

    fun deleteSelectedToTrash() {
        val st = _explorer.value
        val selected = st.items.filter { it.id in st.selectedIds }
        if (selected.isEmpty()) return
        viewModelScope.launch {
            selected.forEach { storageRepo.moveToTrash(it) }
            clearSelection()
            refreshCurrentExplorer()
        }
    }

    fun stageClipboard(isMove: Boolean) {
        val st = _explorer.value
        val selected = st.items.filter { it.id in st.selectedIds }
        if (selected.isEmpty()) return
        _explorer.update { it.copy(clipboard = ClipboardState(selected, isMove), selectedIds = emptySet()) }
    }

    fun pasteClipboardHere() {
        val st = _explorer.value
        val clip = st.clipboard ?: return
        val destDir = st.currentLocalDir
        val destSaf = st.currentSafUri
        if (destDir == null && destSaf == null) return
        viewModelScope.launch {
            _explorer.update { it.copy(isLoading = true) }
            val count = storageRepo.copyOrMoveNodes(clip.nodes, destDir, destSaf, clip.isMove)
            repo.addHistory(
                fileName = "${clip.nodes.size} item(s)",
                operationType = if (clip.isMove) "MOVE" else "COPY",
                status = "SUCCESS",
                outputUriOrPath = destDir?.absolutePath ?: destSaf.toString(),
                outputSizeBytes = clip.nodes.sumOf { it.sizeBytes },
                details = "Pasted $count item(s)"
            )
            _explorer.update { it.copy(clipboard = null) }
            refreshCurrentExplorer()
        }
    }

    fun computeFolderSize(node: FileNode) {
        viewModelScope.launch {
            val size = storageRepo.computeDirectorySize(node)
            _explorer.update { st -> st.copy(computedSizes = st.computedSizes + (node.id to size)) }
        }
    }

    fun toggleFavoriteNode(node: FileNode) {
        viewModelScope.launch {
            val key = node.localFile?.absolutePath ?: node.contentUri?.toString() ?: return@launch
            val isFav = favorites.value.any { it.uriOrPath == key }
            repo.toggleFavorite(
                FavoriteEntity(
                    uriOrPath = key,
                    displayName = node.name,
                    mimeType = node.mimeType,
                    isDirectory = node.isDirectory,
                    sizeBytes = node.sizeBytes
                ),
                isFav
            )
        }
    }

    fun restoreTrashItem(item: TrashEntity) {
        viewModelScope.launch { storageRepo.restoreFromTrash(item) }
    }

    fun deleteTrashForever(item: TrashEntity) {
        viewModelScope.launch { storageRepo.deletePermanentlyFromTrash(item) }
    }

    fun emptyTrash() {
        viewModelScope.launch { storageRepo.emptyTrash(trash.value) }
    }

    fun deleteHistoryItem(id: Long) {
        viewModelScope.launch { repo.deleteHistoryItem(id) }
    }

    fun clearHistory() {
        viewModelScope.launch { repo.clearHistory() }
    }

    // --- Archive Viewer & Extractor ---
    fun loadArchiveFromUri(uri: Uri) {
        viewModelScope.launch {
            _archive.update { it.copy(isInspecting = true, errorMessage = null) }
            runCatching {
                val name = storageRepo.resolveDisplayName(uri) ?: "archive"
                storageRepo.materializeToLocalCache(uri, name)
            }.onSuccess { stagedFile ->
                loadArchiveFile(stagedFile)
            }.onFailure { err ->
                _archive.update { it.copy(isInspecting = false, errorMessage = err.message) }
            }
        }
    }

    fun loadArchiveFile(file: File, password: String? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            val autoSub = settings.value.defaultExtractToSubfolder
            _archive.update {
                it.copy(
                    archiveFile = file,
                    isInspecting = true,
                    errorMessage = null,
                    lastOutcome = null,
                    requiresPasswordPrompt = false,
                    autoSubfolder = autoSub,
                    currentInnerPath = "",
                    selectedEntryPaths = emptySet()
                )
            }
            runCatching {
                UniversalArchiveEngine.inspectArchive(file, password ?: _archive.value.password.ifBlank { null })
            }.onSuccess { inspection ->
                _archive.update {
                    it.copy(
                        inspection = inspection,
                        isInspecting = false,
                        requiresPasswordPrompt = inspection.isEncrypted && _archive.value.password.isBlank()
                    )
                }
            }.onFailure { err ->
                val needsPw = err is PasswordRequiredException || err is WrongPasswordException
                _archive.update {
                    it.copy(
                        isInspecting = false,
                        requiresPasswordPrompt = needsPw,
                        errorMessage = err.message ?: "Unable to inspect archive"
                    )
                }
            }
        }
    }

    fun navigateArchiveFolder(innerPath: String) {
        _archive.update { it.copy(currentInnerPath = innerPath.trim('/')) }
    }

    fun navigateArchiveUp(): Boolean {
        val cur = _archive.value.currentInnerPath
        if (cur.isEmpty()) return false
        val parent = cur.substringBeforeLast('/', "")
        _archive.update { it.copy(currentInnerPath = parent) }
        return true
    }

    fun toggleArchiveEntrySelection(path: String) {
        _archive.update { st ->
            val next = if (path in st.selectedEntryPaths) st.selectedEntryPaths - path else st.selectedEntryPaths + path
            st.copy(selectedEntryPaths = next)
        }
    }

    fun updateArchiveSearch(query: String) {
        _archive.update { it.copy(searchQuery = query) }
    }

    fun updateArchivePassword(pw: String) {
        _archive.update { it.copy(password = pw) }
    }

    fun setArchiveAutoSubfolder(enabled: Boolean) {
        _archive.update { it.copy(autoSubfolder = enabled) }
    }

    fun setArchiveDestinationTree(uri: Uri) {
        _archive.update { it.copy(customDestinationTreeUri = uri) }
    }

    fun setArchiveConflictPolicy(policy: ConflictPolicy) {
        _archive.update { it.copy(conflictPolicy = policy) }
    }

    fun extractArchiveInBackground(onlySelected: Boolean) {
        val st = _archive.value
        val file = st.archiveFile ?: return
        val baseDest = st.customDestinationDir ?: storageRepo.extractedRoot
        val folderName = file.name.substringBeforeLast('.').ifBlank { "extracted" }
        val finalDest = if (st.autoSubfolder) File(baseDest, folderName) else baseDest
        val appContext = getApplication<Application>()
        val workId = com.example.worker.ArchiveOperationWorker.enqueueExtraction(
            context = appContext,
            archiveFile = file,
            destDir = finalDest,
            password = st.password.ifBlank { null },
            smartNested = false
        )
        viewModelScope.launch {
            androidx.work.WorkManager.getInstance(appContext)
                .getWorkInfoByIdFlow(workId)
                .collect { info ->
                    if (info != null) {
                        val pct = info.progress.getInt(com.example.worker.ArchiveOperationWorker.KEY_PROGRESS_PERCENT, 0)
                        val entry = info.progress.getString(com.example.worker.ArchiveOperationWorker.KEY_CURRENT_ENTRY).orEmpty()
                        when (info.state) {
                            androidx.work.WorkInfo.State.RUNNING, androidx.work.WorkInfo.State.ENQUEUED -> {
                                _archive.update {
                                    it.copy(
                                        progress = OperationProgress(
                                            state = OperationState.RUNNING,
                                            processedEntries = pct,
                                            totalEntries = 100,
                                            currentEntryName = entry
                                        )
                                    )
                                }
                            }
                            androidx.work.WorkInfo.State.SUCCEEDED -> {
                                val fmt = runCatching { UniversalArchiveEngine.detectArchiveFormat(file) }.getOrDefault(ArchiveFormat.ZIP)
                                _archive.update {
                                    it.copy(
                                        progress = OperationProgress(state = OperationState.SUCCEEDED, processedEntries = 100, totalEntries = 100),
                                        lastOutcome = ExtractionOutcome(fmt, finalDest, 1, 0L)
                                    )
                                }
                            }
                            androidx.work.WorkInfo.State.FAILED -> {
                                val err = info.outputData.getString(com.example.worker.ArchiveOperationWorker.KEY_ERROR)
                                _archive.update {
                                    it.copy(
                                        errorMessage = err,
                                        progress = OperationProgress(state = OperationState.FAILED, errorMessage = err)
                                    )
                                }
                            }
                            else -> {}
                        }
                    }
                }
        }
    }

    fun extractArchiveNow(onlySelected: Boolean) {
        val st = _archive.value
        val file = st.archiveFile ?: return
        val selected = if (onlySelected && st.selectedEntryPaths.isNotEmpty()) st.selectedEntryPaths else null
        activePauseController = PauseController()

        viewModelScope.launch(Dispatchers.IO) {
            val s = settings.value
            val baseDest = st.customDestinationDir ?: storageRepo.extractedRoot
            val folderName = file.name.substringBeforeLast('.').ifBlank { "extracted" }
            val finalDest = if (st.autoSubfolder) File(baseDest, folderName) else baseDest
            val limits = ArchiveSafetyLimits(
                maxTotalUncompressedBytes = s.maxExtractSizeMb.toLong() * 1024L * 1024L,
                maxNestedDepth = s.maxNestedDepth
            )

            _archive.update { it.copy(errorMessage = null, lastOutcome = null, progress = OperationProgress(OperationState.RUNNING)) }
            runCatching {
                val outcome = UniversalArchiveEngine.extractArchive(
                    request = ExtractionRequest(
                        archiveFile = file,
                        destinationDir = finalDest,
                        selectedEntryPaths = selected,
                        password = st.password.ifBlank { null },
                        conflictPolicy = st.conflictPolicy,
                        safetyLimits = limits
                    ),
                    pauseController = activePauseController,
                    onProgress = { prog -> _archive.update { it.copy(progress = prog) } }
                )
                st.customDestinationTreeUri?.let { treeUri ->
                    storageRepo.copyDirectoryToSafTree(finalDest, treeUri)
                }
                repo.addHistory(
                    fileName = file.name,
                    operationType = "EXTRACT",
                    status = "SUCCESS",
                    outputUriOrPath = st.customDestinationTreeUri?.toString() ?: finalDest.absolutePath,
                    outputSizeBytes = outcome.totalExtractedBytes,
                    details = "${outcome.format.displayName} • ${outcome.extractedFilesCount} files"
                )
                outcome
            }.onSuccess { outcome ->
                _archive.update { it.copy(lastOutcome = outcome, selectedEntryPaths = emptySet()) }
            }.onFailure { err ->
                val state = if (err is ArchiveCancelledException) OperationState.CANCELLED else OperationState.FAILED
                val needsPw = err is PasswordRequiredException || err is WrongPasswordException
                repo.addHistory(
                    fileName = file.name,
                    operationType = "EXTRACT",
                    status = state.name,
                    outputUriOrPath = finalDest.absolutePath,
                    outputSizeBytes = 0L,
                    details = err.message ?: "Error"
                )
                _archive.update {
                    it.copy(
                        requiresPasswordPrompt = needsPw,
                        progress = it.progress.copy(state = state, errorMessage = err.message),
                        errorMessage = err.message
                    )
                }
            }
        }
    }

    fun togglePauseExtraction() {
        if (activePauseController.isPaused) {
            activePauseController.resume()
            _archive.update { it.copy(progress = it.progress.copy(state = OperationState.RUNNING)) }
            _smartExtractor.update { it.copy(progress = it.progress.copy(state = OperationState.RUNNING)) }
        } else {
            activePauseController.pause()
            _archive.update { it.copy(progress = it.progress.copy(state = OperationState.PAUSED)) }
            _smartExtractor.update { it.copy(progress = it.progress.copy(state = OperationState.PAUSED)) }
        }
    }

    fun cancelActiveOperation() {
        activePauseController.cancel()
    }

    // --- Smart Extractor ---
    fun analyzeForSmartExtractor(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            _smartExtractor.update { it.copy(isAnalyzing = true, errorMessage = null, result = null) }
            runCatching {
                val name = storageRepo.resolveDisplayName(uri) ?: "file"
                val staged = storageRepo.materializeToLocalCache(uri, name)
                staged to SmartExtractorEngine.analyzeFile(staged, _smartExtractor.value.password.ifBlank { null })
            }.onSuccess { (file, report) ->
                _smartExtractor.update {
                    it.copy(
                        targetFile = file,
                        report = report,
                        selectedEntryPaths = emptySet(),
                        isAnalyzing = false
                    )
                }
            }.onFailure { err ->
                _smartExtractor.update { it.copy(isAnalyzing = false, errorMessage = err.message) }
            }
        }
    }

    fun analyzeLocalForSmartExtractor(file: File) {
        viewModelScope.launch(Dispatchers.IO) {
            _smartExtractor.update { it.copy(isAnalyzing = true, errorMessage = null, result = null, targetFile = file) }
            runCatching {
                SmartExtractorEngine.analyzeFile(file, _smartExtractor.value.password.ifBlank { null })
            }.onSuccess { report ->
                _smartExtractor.update { it.copy(report = report, selectedEntryPaths = emptySet(), isAnalyzing = false) }
            }.onFailure { err ->
                _smartExtractor.update { it.copy(isAnalyzing = false, errorMessage = err.message) }
            }
        }
    }

    fun toggleSmartEntry(path: String) {
        _smartExtractor.update { st ->
            val next = if (path in st.selectedEntryPaths) st.selectedEntryPaths - path else st.selectedEntryPaths + path
            st.copy(selectedEntryPaths = next)
        }
    }

    fun updateSmartPassword(pw: String) {
        _smartExtractor.update { it.copy(password = pw) }
    }

    fun runSmartRecursiveExtract(onlySelected: Boolean) {
        val st = _smartExtractor.value
        val file = st.targetFile ?: return
        activePauseController = PauseController()
        viewModelScope.launch(Dispatchers.IO) {
            val s = settings.value
            val dest = File(storageRepo.extractedRoot, "Smart_${file.nameWithoutExtension}_${System.currentTimeMillis() % 10000}")
            val limits = ArchiveSafetyLimits(
                maxTotalUncompressedBytes = s.maxExtractSizeMb.toLong() * 1024L * 1024L,
                maxNestedDepth = s.maxNestedDepth
            )
            _smartExtractor.update { it.copy(errorMessage = null, progress = OperationProgress(OperationState.RUNNING)) }
            runCatching {
                val res = SmartExtractorEngine.extractAllNestedArchives(
                    archiveFile = file,
                    destinationDir = dest,
                    password = st.password.ifBlank { null },
                    selectedEntries = if (onlySelected && st.selectedEntryPaths.isNotEmpty()) st.selectedEntryPaths else null,
                    safetyLimits = limits,
                    pauseController = activePauseController,
                    onProgress = { prog -> _smartExtractor.update { it.copy(progress = prog) } }
                )
                repo.addHistory(
                    fileName = file.name,
                    operationType = "SMART_EXTRACT",
                    status = "SUCCESS",
                    outputUriOrPath = dest.absolutePath,
                    outputSizeBytes = res.totalExtractedBytes,
                    details = "${res.totalExtractedFiles} files • ${res.nestedArchivesExtracted} nested archives"
                )
                res
            }.onSuccess { res ->
                _smartExtractor.update {
                    it.copy(
                        result = res,
                        progress = it.progress.copy(state = OperationState.SUCCEEDED)
                    )
                }
            }.onFailure { err ->
                _smartExtractor.update {
                    it.copy(
                        errorMessage = err.message,
                        progress = it.progress.copy(state = OperationState.FAILED, errorMessage = err.message)
                    )
                }
            }
        }
    }

    // --- Create Archive ---
    fun addCompressionUris(uris: List<Uri>) {
        viewModelScope.launch(Dispatchers.IO) {
            val staged = uris.mapNotNull { uri ->
                runCatching {
                    val name = storageRepo.resolveDisplayName(uri) ?: "item"
                    storageRepo.materializeToLocalCache(uri, name)
                }.getOrNull()
            }
            _createArchive.update { st ->
                val merged = (st.sourceFiles + staged).distinctBy { it.absolutePath }
                val defaultName = if (st.outputName == "mamo_archive" && merged.isNotEmpty()) {
                    merged.first().nameWithoutExtension
                } else st.outputName
                st.copy(sourceFiles = merged, outputName = defaultName, createdFile = null, errorMessage = null)
            }
        }
    }

    fun setCompressionSources(files: List<File>) {
        _createArchive.update {
            it.copy(
                sourceFiles = files,
                outputName = files.firstOrNull()?.nameWithoutExtension ?: "mamo_archive",
                createdFile = null,
                errorMessage = null
            )
        }
    }

    fun updateCreateArchiveConfig(
        format: ArchiveFormat = _createArchive.value.selectedFormat,
        level: CompressionLevelOption = _createArchive.value.level,
        password: String = _createArchive.value.password,
        outputName: String = _createArchive.value.outputName,
        destTree: Uri? = _createArchive.value.customDestinationTreeUri
    ) {
        _createArchive.update {
            it.copy(
                selectedFormat = format,
                level = level,
                password = password,
                outputName = outputName,
                customDestinationTreeUri = destTree
            )
        }
    }

    fun startCreateArchive() {
        val st = _createArchive.value
        if (st.sourceFiles.isEmpty()) return
        activePauseController = PauseController()
        viewModelScope.launch(Dispatchers.IO) {
            val cleanName = st.outputName.trim().ifBlank { "mamo_archive" }
            val outFile = File(storageRepo.compressedRoot, "$cleanName.${st.selectedFormat.extension}")
            _createArchive.update { it.copy(errorMessage = null, createdFile = null, progress = OperationProgress(OperationState.RUNNING)) }
            runCatching {
                val created = UniversalArchiveEngine.createArchive(
                    request = CompressionRequest(
                        sourceFiles = st.sourceFiles,
                        outputFile = outFile,
                        format = st.selectedFormat,
                        level = st.level,
                        password = st.password.ifBlank { null }
                    ),
                    pauseController = activePauseController,
                    onProgress = { prog -> _createArchive.update { it.copy(progress = prog) } }
                )
                st.customDestinationTreeUri?.let { treeUri ->
                    val parentDoc = DocumentFile.fromTreeUri(getApplication(), treeUri)
                    parentDoc?.createFile(storageRepo.guessMimeFromName(created.name), created.name)?.let { outDoc ->
                        getApplication<Application>().contentResolver.openOutputStream(outDoc.uri)?.use { out ->
                            created.inputStream().use { inp -> inp.copyTo(out, 64 * 1024) }
                        }
                    }
                }
                repo.addHistory(
                    fileName = created.name,
                    operationType = "COMPRESS",
                    status = "SUCCESS",
                    outputUriOrPath = created.absolutePath,
                    outputSizeBytes = created.length(),
                    details = "${st.selectedFormat.displayName} • ${st.sourceFiles.size} item(s)"
                )
                created
            }.onSuccess { created ->
                _createArchive.update { it.copy(createdFile = created) }
            }.onFailure { err ->
                _createArchive.update {
                    it.copy(
                        errorMessage = err.message,
                        progress = it.progress.copy(state = OperationState.FAILED, errorMessage = err.message)
                    )
                }
            }
        }
    }

    // --- File Converter ---
    fun setConverterUris(uris: List<Uri>) {
        viewModelScope.launch(Dispatchers.IO) {
            val staged = uris.mapNotNull { uri ->
                runCatching {
                    val name = storageRepo.resolveDisplayName(uri) ?: "file"
                    storageRepo.materializeToLocalCache(uri, name)
                }.getOrNull()
            }
            _converter.update { it.copy(sourceFiles = staged, outcome = null, errorMessage = null) }
        }
    }

    fun updateConverterConfig(
        type: ConversionType = _converter.value.conversionType,
        imageFormat: ImageTargetFormat = _converter.value.targetImageFormat,
        quality: Int = _converter.value.quality
    ) {
        _converter.update { it.copy(conversionType = type, targetImageFormat = imageFormat, quality = quality) }
    }

    fun runConversion() {
        val st = _converter.value
        val first = st.sourceFiles.firstOrNull() ?: return
        viewModelScope.launch(Dispatchers.IO) {
            _converter.update { it.copy(isConverting = true, errorMessage = null, outcome = null) }
            runCatching {
                val outDir = storageRepo.convertedRoot
                val outcome = when (st.conversionType) {
                    ConversionType.IMAGE_FORMAT -> FileConverterEngine.convertImageFormat(first, outDir, st.targetImageFormat, st.quality)
                    ConversionType.IMAGES_TO_PDF -> FileConverterEngine.convertImagesToPdf(
                        st.sourceFiles,
                        File(outDir, "${first.nameWithoutExtension}_images_${System.currentTimeMillis() % 1000}.pdf")
                    )
                    ConversionType.TXT_TO_PDF -> FileConverterEngine.convertTextToPdf(
                        first,
                        File(outDir, "${first.nameWithoutExtension}_${System.currentTimeMillis() % 1000}.pdf"),
                        getApplication()
                    )
                    ConversionType.DOCX_TO_PDF -> FileConverterEngine.convertDocxToPdf(
                        first,
                        File(outDir, "${first.nameWithoutExtension}_${System.currentTimeMillis() % 1000}.pdf"),
                        getApplication()
                    )
                    ConversionType.PDF_TO_TEXT -> FileConverterEngine.extractTextFromPdf(
                        getApplication(),
                        first,
                        File(outDir, "${first.nameWithoutExtension}_${System.currentTimeMillis() % 1000}.txt")
                    )
                }
                repo.addHistory(
                    fileName = first.name,
                    operationType = "CONVERT",
                    status = "SUCCESS",
                    outputUriOrPath = outcome.outputFile.absolutePath,
                    outputSizeBytes = outcome.outputFile.length(),
                    details = outcome.summary
                )
                outcome
            }.onSuccess { outcome ->
                _converter.update { it.copy(isConverting = false, outcome = outcome) }
            }.onFailure { err ->
                _converter.update { it.copy(isConverting = false, errorMessage = err.message ?: "Conversion failed") }
            }
        }
    }

    // --- File Preview ---
    fun loadPreviewFromUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            _preview.update { it.copy(isLoading = true, errorMessage = null) }
            runCatching {
                val name = storageRepo.resolveDisplayName(uri) ?: "file"
                storageRepo.materializeToLocalCache(uri, name)
            }.onSuccess { staged ->
                loadPreviewFile(staged, uri)
            }.onFailure { err ->
                _preview.update { it.copy(isLoading = false, errorMessage = err.message) }
            }
        }
    }

    fun loadPreviewFile(file: File, originalUri: Uri? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            _preview.update {
                PreviewUiState(file = file, originalUri = originalUri, isLoading = true)
            }
            val recognized = FileRecognizer.inspectFile(file)
            var textContent: String? = null
            var officePreview: OfficeDocumentPreview? = null
            var apkReport: ApkMetadataReport? = null
            var hexDump: String? = null

            when (recognized.previewSupport) {
                PreviewSupport.INTERNAL_CODE_TEXT -> {
                    textContent = runCatching {
                        if (recognized.detectedExtension == "rtf") {
                            DocumentContentParser.parseRtfPlainText(file)
                        } else {
                            file.inputStream().bufferedReader(StandardCharsets.UTF_8).use { reader ->
                                val buf = CharArray(128 * 1024)
                                val n = reader.read(buf)
                                if (n > 0) String(buf, 0, n) else ""
                            }
                        }
                    }.getOrNull()
                }
                PreviewSupport.INTERNAL_OFFICE_XML -> {
                    officePreview = DocumentContentParser.parseOfficeOrOdf(file, recognized.detectedExtension)
                }
                PreviewSupport.INTERNAL_APK_INFO -> {
                    apkReport = DocumentContentParser.inspectApk(getApplication(), file)
                }
                PreviewSupport.INTERNAL_HEX_ONLY, PreviewSupport.EXTERNAL_ONLY -> {
                    hexDump = DocumentContentParser.readHexDump(file, 4096)
                }
                else -> {}
            }

            _preview.update {
                it.copy(
                    recognized = recognized,
                    textContent = textContent,
                    officePreview = officePreview,
                    apkReport = apkReport,
                    hexDump = hexDump,
                    isLoading = false
                )
            }
        }
    }

    fun openOutputFolderInExplorer(pathOrUri: String, onNavigateToExplorer: () -> Unit) {
        val f = File(pathOrUri)
        if (f.exists()) {
            val dir = if (f.isDirectory) f else f.parentFile ?: storageRepo.workspaceRoot
            openLocalDirectory(dir)
            onNavigateToExplorer()
        } else if (pathOrUri.startsWith("content://")) {
            openSafTree(Uri.parse(pathOrUri), "Output Folder", clearStack = true)
            onNavigateToExplorer()
        }
    }
}
