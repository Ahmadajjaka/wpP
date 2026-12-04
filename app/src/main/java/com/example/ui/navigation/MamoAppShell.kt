package com.example.ui.navigation

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.core.storage.ExplorerCategory
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.i18n.resolveStrings
import com.example.ui.screens.*
import com.example.ui.splash.MamoSplashScreen
import com.example.ui.theme.MamoFilesTheme
import com.example.ui.viewmodel.MamoViewModel
import kotlinx.serialization.Serializable

@Serializable object RouteHome
@Serializable object RouteExplorer
@Serializable object RouteTools
@Serializable object RouteHistory
@Serializable object RouteArchiveViewer
@Serializable object RouteSmartExtractor
@Serializable object RouteCreateArchive
@Serializable object RouteConverter
@Serializable object RoutePreview
@Serializable object RouteTrash
@Serializable object RouteSettings

private data class TopDestination(
    val route: Any,
    val label: String,
    val icon: ImageVector,
    val tag: String
)

@Composable
fun MamoAppRoot(
    viewModel: MamoViewModel,
    widthSizeClass: WindowWidthSizeClass,
    incomingUri: Uri? = null
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val themePref = viewModel.themePreference(settings)
    val langPref = viewModel.languagePreference(settings)
    val (strings, layoutDirection) = resolveStrings(langPref)

    var showSplash by remember { mutableStateOf(true) }

    CompositionLocalProvider(
        LocalAppStrings provides strings,
        LocalLayoutDirection provides layoutDirection
    ) {
        MamoFilesTheme(
            themePreference = themePref,
            isSplash = showSplash
        ) {
            AnimatedContent(
                targetState = showSplash,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "splash_to_main"
            ) { splashActive ->
                if (splashActive) {
                    MamoSplashScreen(onFinished = { showSplash = false })
                } else {
                    MamoMainScaffold(
                        viewModel = viewModel,
                        isExpandedScreen = widthSizeClass != WindowWidthSizeClass.Compact,
                        incomingUri = incomingUri
                    )
                }
            }
        }
    }
}

@Composable
private fun MamoMainScaffold(
    viewModel: MamoViewModel,
    isExpandedScreen: Boolean,
    incomingUri: Uri?
) {
    val strings = LocalAppStrings.current
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = backStackEntry?.destination

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val favorites by viewModel.favorites.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val trash by viewModel.trash.collectAsStateWithLifecycle()
    val safRoots by viewModel.safRoots.collectAsStateWithLifecycle()
    val volumes by viewModel.volumes.collectAsStateWithLifecycle()
    val explorerState by viewModel.explorer.collectAsStateWithLifecycle()
    val archiveState by viewModel.archive.collectAsStateWithLifecycle()
    val smartState by viewModel.smartExtractor.collectAsStateWithLifecycle()
    val createState by viewModel.createArchive.collectAsStateWithLifecycle()
    val converterState by viewModel.converter.collectAsStateWithLifecycle()
    val previewState by viewModel.preview.collectAsStateWithLifecycle()

    val defaultTreeInitialUri = remember { viewModel.storageRepo.defaultPrimaryStorageInitialUri() }
    var showStorageAccessDialog by rememberSaveable { mutableStateOf(false) }
    var hasEvaluatedStoragePrompt by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(incomingUri) {
        if (incomingUri != null) {
            viewModel.loadArchiveFromUri(incomingUri)
            navController.navigate(RouteArchiveViewer)
        }
    }

    LaunchedEffect(safRoots) {
        if (!hasEvaluatedStoragePrompt && incomingUri == null) {
            delay(280)
            if (safRoots.isEmpty()) {
                showStorageAccessDialog = true
            }
            hasEvaluatedStoragePrompt = true
        }
    }

    // SAF & Document Pickers & Photo Picker
    val safTreeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let {
            showStorageAccessDialog = false
            viewModel.registerSafRoot(it)
            navController.navigate(RouteExplorer)
        }
    }
    val pickMediaLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.handlePickedMediaUris(uris) { file, uri ->
                viewModel.loadPreviewFile(file, uri)
                navController.navigate(RoutePreview)
            }
            if (uris.size > 1) {
                navController.navigate(RouteExplorer)
            }
        }
    }
    val archiveDestTreeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let { viewModel.setArchiveDestinationTree(it) }
    }
    val createDestTreeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let { viewModel.updateCreateArchiveConfig(destTree = it) }
    }
    val pickArchiveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            viewModel.loadArchiveFromUri(it)
            navController.navigate(RouteArchiveViewer)
        }
    }
    val pickAnyOpenFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            viewModel.loadPreviewFromUri(it)
            navController.navigate(RoutePreview)
        }
    }
    val pickSmartFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            viewModel.analyzeForSmartExtractor(it)
            navController.navigate(RouteSmartExtractor)
        }
    }
    val pickCompressFilesLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) viewModel.addCompressionUris(uris)
    }
    val pickConvertFilesLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) viewModel.setConverterUris(uris)
    }

    val topDestinations = listOf(
        TopDestination(RouteHome, strings.navHome, Icons.Rounded.Home, "nav_home"),
        TopDestination(RouteExplorer, strings.navExplorer, Icons.Rounded.Folder, "nav_explorer"),
        TopDestination(RouteTools, strings.navTools, Icons.Rounded.Handyman, "nav_tools"),
        TopDestination(RouteHistory, strings.navHistory, Icons.Rounded.History, "nav_history")
    )

    val showTopLevelNav = currentDest?.let { d ->
        d.hasRoute<RouteHome>() || d.hasRoute<RouteExplorer>() || d.hasRoute<RouteTools>() || d.hasRoute<RouteHistory>()
    } ?: true

    fun navigateTopTab(route: Any) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = {
            if (!isExpandedScreen && showTopLevelNav) {
                NavigationBar {
                    topDestinations.forEach { item ->
                        val selected = when (item.route) {
                            is RouteHome -> currentDest?.hasRoute<RouteHome>() == true
                            is RouteExplorer -> currentDest?.hasRoute<RouteExplorer>() == true
                            is RouteTools -> currentDest?.hasRoute<RouteTools>() == true
                            is RouteHistory -> currentDest?.hasRoute<RouteHistory>() == true
                            else -> false
                        }
                        NavigationBarItem(
                            selected = selected,
                            onClick = { navigateTopTab(item.route) },
                            icon = { Icon(item.icon, contentDescription = item.label) },
                            label = { Text(item.label) },
                            modifier = Modifier.testTag(item.tag)
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (isExpandedScreen && showTopLevelNav) {
                NavigationRail(modifier = Modifier.padding(top = 8.dp)) {
                    topDestinations.forEach { item ->
                        val selected = when (item.route) {
                            is RouteHome -> currentDest?.hasRoute<RouteHome>() == true
                            is RouteExplorer -> currentDest?.hasRoute<RouteExplorer>() == true
                            is RouteTools -> currentDest?.hasRoute<RouteTools>() == true
                            is RouteHistory -> currentDest?.hasRoute<RouteHistory>() == true
                            else -> false
                        }
                        NavigationRailItem(
                            selected = selected,
                            onClick = { navigateTopTab(item.route) },
                            icon = { Icon(item.icon, contentDescription = item.label) },
                            label = { Text(item.label) }
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                NavHost(
                    navController = navController,
                    startDestination = RouteHome
                ) {
                    composable<RouteHome> {
                        HomeDashboardScreen(
                            volumes = volumes,
                            safRoots = safRoots,
                            largeThresholdMb = settings.largeFileThresholdMb,
                            trashCount = trash.size,
                            favoritesCount = favorites.size,
                            isExpandedScreen = isExpandedScreen,
                            onExtractAnyArchive = { pickArchiveLauncher.launch(arrayOf("*/*")) },
                            onOpenFilePicker = { pickAnyOpenFileLauncher.launch(arrayOf("*/*")) },
                            onNavigateCompress = { navController.navigate(RouteCreateArchive) },
                            onNavigateConvert = { navController.navigate(RouteConverter) },
                            onNavigateSmartExtract = { navController.navigate(RouteSmartExtractor) },
                            onNavigateSearch = {
                                viewModel.toggleSearchMode(true)
                                navigateTopTab(RouteExplorer)
                            },
                            onOpenCategory = { cat, title ->
                                if (cat == ExplorerCategory.TRASH) {
                                    navController.navigate(RouteTrash)
                                } else {
                                    viewModel.openCategory(cat, title)
                                    navigateTopTab(RouteExplorer)
                                }
                            },
                            onOpenSafRoot = { root ->
                                viewModel.openSafTree(Uri.parse(root.treeUri), root.displayName, clearStack = true)
                                navigateTopTab(RouteExplorer)
                            },
                            onUnmountSafRoot = { root ->
                                viewModel.unmountSafRoot(root.treeUri)
                            },
                            onRequestMountSaf = { safTreeLauncher.launch(defaultTreeInitialUri) },
                            onPickMedia = {
                                pickMediaLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                )
                            },
                            onToggleTheme = { viewModel.cycleTheme() },
                            onToggleLanguage = { viewModel.toggleLanguageQuick(strings.isArabic) },
                            onOpenSettings = { navController.navigate(RouteSettings) }
                        )
                    }

                    composable<RouteExplorer> {
                        ExplorerScreen(
                            state = explorerState,
                            favorites = favorites,
                            showHiddenFiles = settings.showHiddenFiles,
                            onNavigateUp = { viewModel.navigateUpInExplorer() },
                            onOpenNode = { node ->
                                viewModel.openExplorerNode(
                                    node = node,
                                    onOpenArchive = { file ->
                                        viewModel.loadArchiveFile(file)
                                        navController.navigate(RouteArchiveViewer)
                                    },
                                    onOpenPreview = { file, uri ->
                                        viewModel.loadPreviewFile(file, uri)
                                        navController.navigate(RoutePreview)
                                    }
                                )
                            },
                            onToggleSelect = viewModel::toggleSelectNode,
                            onClearSelection = viewModel::clearSelection,
                            onSelectAll = viewModel::selectAllExplorer,
                            onSortChanged = viewModel::setSort,
                            onToggleHiddenFiles = { enabled ->
                                viewModel.updateSettings { it.copy(showHiddenFiles = enabled) }
                            },
                            onToggleSearch = viewModel::toggleSearchMode,
                            onRunSearch = viewModel::executeSearch,
                            onCreateFolder = viewModel::createNewFolder,
                            onRenameNode = viewModel::renameSelectedNode,
                            onDeleteSelected = viewModel::deleteSelectedToTrash,
                            onStageClipboard = viewModel::stageClipboard,
                            onPasteHere = viewModel::pasteClipboardHere,
                            onComputeSize = viewModel::computeFolderSize,
                            onToggleFavorite = viewModel::toggleFavoriteNode,
                            onCompressSelected = { nodes ->
                                viewModel.setCompressionSources(nodes.mapNotNull { it.localFile })
                                navController.navigate(RouteCreateArchive)
                            },
                            onSmartInspectNode = { node ->
                                node.localFile?.let {
                                    viewModel.analyzeLocalForSmartExtractor(it)
                                    navController.navigate(RouteSmartExtractor)
                                } ?: node.contentUri?.let {
                                    viewModel.analyzeForSmartExtractor(it)
                                    navController.navigate(RouteSmartExtractor)
                                }
                            },
                            onShareNodes = viewModel.storageRepo::createShareIntent,
                            onMountSaf = { safTreeLauncher.launch(defaultTreeInitialUri) },
                            onPickMedia = {
                                pickMediaLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                )
                            }
                        )
                    }

                    composable<RouteTools> {
                        ToolsHubScreen(
                            onOpenCompress = { navController.navigate(RouteCreateArchive) },
                            onOpenConvert = { navController.navigate(RouteConverter) },
                            onOpenSmartExtract = { navController.navigate(RouteSmartExtractor) },
                            onOpenArchivePicker = { pickArchiveLauncher.launch(arrayOf("*/*")) }
                        )
                    }

                    composable<RouteHistory> {
                        HistoryScreen(
                            history = history,
                            onOpenOutputFolder = { pathOrUri ->
                                viewModel.openOutputFolderInExplorer(pathOrUri) {
                                    navigateTopTab(RouteExplorer)
                                }
                            },
                            onDeleteEntry = viewModel::deleteHistoryItem,
                            onClearHistory = viewModel::clearHistory
                        )
                    }

                    composable<RouteArchiveViewer> {
                        ArchiveViewerScreen(
                            state = archiveState,
                            onBack = { navController.popBackStack() },
                            onNavigateUpInner = viewModel::navigateArchiveUp,
                            onOpenInnerFolder = viewModel::navigateArchiveFolder,
                            onToggleEntry = viewModel::toggleArchiveEntrySelection,
                            onSearchChanged = viewModel::updateArchiveSearch,
                            onPasswordChanged = viewModel::updateArchivePassword,
                            onRetryInspectWithPassword = {
                                archiveState.archiveFile?.let { viewModel.loadArchiveFile(it, archiveState.password) }
                            },
                            onToggleAutoSubfolder = viewModel::setArchiveAutoSubfolder,
                            onConflictPolicyChanged = viewModel::setArchiveConflictPolicy,
                            onPickDestinationFolder = { archiveDestTreeLauncher.launch(defaultTreeInitialUri) },
                            onExtractAll = { viewModel.extractArchiveNow(onlySelected = false) },
                            onExtractSelected = { viewModel.extractArchiveNow(onlySelected = true) },
                            onExtractInBackground = { viewModel.extractArchiveInBackground(onlySelected = false) },
                            onTogglePause = viewModel::togglePauseExtraction,
                            onCancelExtraction = viewModel::cancelActiveOperation,
                            onOpenOutputFolder = { target ->
                                viewModel.openOutputFolderInExplorer(target) {
                                    navController.navigate(RouteExplorer)
                                }
                            }
                        )
                    }

                    composable<RouteSmartExtractor> {
                        SmartExtractorScreen(
                            state = smartState,
                            onBack = { navController.popBackStack() },
                            onPickFile = { pickSmartFileLauncher.launch(arrayOf("*/*")) },
                            onToggleEntry = viewModel::toggleSmartEntry,
                            onPasswordChange = viewModel::updateSmartPassword,
                            onExtractAllNested = viewModel::runSmartRecursiveExtract,
                            onTogglePause = viewModel::togglePauseExtraction,
                            onCancel = viewModel::cancelActiveOperation,
                            onOpenOutputFolder = { path ->
                                viewModel.openOutputFolderInExplorer(path) {
                                    navController.navigate(RouteExplorer)
                                }
                            }
                        )
                    }

                    composable<RouteCreateArchive> {
                        CreateArchiveScreen(
                            state = createState,
                            onBack = { navController.popBackStack() },
                            onPickFiles = { pickCompressFilesLauncher.launch(arrayOf("*/*")) },
                            onPickDestination = { createDestTreeLauncher.launch(defaultTreeInitialUri) },
                            onConfigChanged = { fmt, lvl, pw, name ->
                                viewModel.updateCreateArchiveConfig(fmt, lvl, pw, name)
                            },
                            onStartCompression = viewModel::startCreateArchive,
                            onTogglePause = viewModel::togglePauseExtraction,
                            onCancel = viewModel::cancelActiveOperation,
                            onOpenOutputFolder = { path ->
                                viewModel.openOutputFolderInExplorer(path) {
                                    navController.navigate(RouteExplorer)
                                }
                            }
                        )
                    }

                    composable<RouteConverter> {
                        FileConverterScreen(
                            state = converterState,
                            onBack = { navController.popBackStack() },
                            onPickFiles = { pickConvertFilesLauncher.launch(arrayOf("*/*")) },
                            onConfigChanged = viewModel::updateConverterConfig,
                            onStartConversion = viewModel::runConversion,
                            onOpenOutputFolder = { path ->
                                viewModel.openOutputFolderInExplorer(path) {
                                    navController.navigate(RouteExplorer)
                                }
                            }
                        )
                    }

                    composable<RoutePreview> {
                        FilePreviewScreen(
                            state = previewState,
                            onBack = { navController.popBackStack() },
                            onOpenWithExternal = viewModel.storageRepo::createExternalOpenIntent,
                            onOpenAsArchive = { file ->
                                viewModel.loadArchiveFile(file)
                                navController.navigate(RouteArchiveViewer)
                            }
                        )
                    }

                    composable<RouteTrash> {
                        TrashScreen(
                            items = trash,
                            onBack = { navController.popBackStack() },
                            onRestore = viewModel::restoreTrashItem,
                            onDeleteForever = viewModel::deleteTrashForever,
                            onEmptyTrash = viewModel::emptyTrash
                        )
                    }

                    composable<RouteSettings> {
                        SettingsScreen(
                            settings = settings,
                            onBack = { navController.popBackStack() },
                            onSetTheme = viewModel::setThemeMode,
                            onSetLanguage = viewModel::setLanguageMode,
                            onUpdateSettings = viewModel::updateSettings
                        )
                    }
                }
            }
        }
    }

    if (showStorageAccessDialog) {
        AlertDialog(
            onDismissRequest = { showStorageAccessDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.PhonelinkSetup,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = { Text(strings.storageAccessTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = strings.storageAccessSubtitle,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    OutlinedButton(
                        onClick = {
                            showStorageAccessDialog = false
                            pickMediaLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                            )
                        },
                        modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(strings.pickMediaBtn)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showStorageAccessDialog = false
                        safTreeLauncher.launch(defaultTreeInitialUri)
                    },
                    modifier = Modifier.testTag("dialog_grant_storage_button")
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(strings.grantStorageAccessBtn)
                }
            },
            dismissButton = {
                TextButton(onClick = { showStorageAccessDialog = false }) {
                    Text(strings.continueWorkspaceBtn)
                }
            }
        )
    }
}
