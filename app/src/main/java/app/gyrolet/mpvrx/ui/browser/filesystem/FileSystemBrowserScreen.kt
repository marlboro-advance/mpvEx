/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.ui.browser.filesystem

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.ToggleFloatingActionButtonDefaults.animateIcon
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.animateFloatingActionButton
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.gyrolet.mpvrx.R
import app.gyrolet.mpvrx.domain.archive.ZipArchiveMedia
import app.gyrolet.mpvrx.domain.browser.FileSystemItem
import app.gyrolet.mpvrx.preferences.AppearancePreferences
import app.gyrolet.mpvrx.preferences.BrowserPreferences
import app.gyrolet.mpvrx.preferences.GesturePreferences
import app.gyrolet.mpvrx.preferences.MediaLayoutMode
import app.gyrolet.mpvrx.preferences.preference.collectAsState
import app.gyrolet.mpvrx.presentation.components.captureLiquidGlassBackdrop
import app.gyrolet.mpvrx.presentation.components.pullrefresh.PullRefreshBox
import app.gyrolet.mpvrx.ui.browser.cards.FolderCard
import app.gyrolet.mpvrx.ui.browser.cards.MediaSelectionGridGap
import app.gyrolet.mpvrx.ui.browser.cards.MediaSelectionListGap
import app.gyrolet.mpvrx.ui.browser.cards.VideoCard
import app.gyrolet.mpvrx.ui.browser.cards.VideoCardUiConfig
import app.gyrolet.mpvrx.ui.browser.cards.mediaSelectionNeighbors
import app.gyrolet.mpvrx.ui.browser.cards.rememberFolderCardUiConfig
import app.gyrolet.mpvrx.ui.browser.components.BrowserBottomBar
import app.gyrolet.mpvrx.ui.browser.components.BrowserTopBar
import app.gyrolet.mpvrx.ui.browser.components.ExpressiveScrollBar
import app.gyrolet.mpvrx.ui.browser.components.fastScrollGlyph
import app.gyrolet.mpvrx.ui.browser.components.rememberBrowserBottomBarBackdrop
import app.gyrolet.mpvrx.ui.browser.components.rememberSwipePlaybackInfo
import app.gyrolet.mpvrx.ui.browser.components.rememberVideoSwipeActions
import app.gyrolet.mpvrx.ui.browser.dialogs.AddToPlaylistDialog
import app.gyrolet.mpvrx.ui.browser.dialogs.DeleteConfirmationDialog
import app.gyrolet.mpvrx.ui.browser.dialogs.FileOperationProgressDialog
import app.gyrolet.mpvrx.ui.browser.dialogs.FileSystemSortDialog
import app.gyrolet.mpvrx.ui.browser.dialogs.FolderPickerDialog
import app.gyrolet.mpvrx.ui.browser.dialogs.FolderTransfer
import app.gyrolet.mpvrx.ui.browser.dialogs.RenameDialog
import app.gyrolet.mpvrx.ui.browser.dialogs.VideoCompressorOverlay
import app.gyrolet.mpvrx.ui.browser.dialogs.rememberBrowserSortDialogOpen
import app.gyrolet.mpvrx.ui.browser.dialogs.rememberSelectionInfoAction
import app.gyrolet.mpvrx.ui.browser.dialogs.toPlaylistCandidates
import app.gyrolet.mpvrx.ui.browser.fab.FabPlacement
import app.gyrolet.mpvrx.ui.browser.fab.FabScrollHelper
import app.gyrolet.mpvrx.ui.browser.selection.rememberSelectionManager
import app.gyrolet.mpvrx.ui.browser.sheets.PlayLinkSheet
import app.gyrolet.mpvrx.ui.browser.states.EmptyState
import app.gyrolet.mpvrx.ui.browser.states.LoadingState
import app.gyrolet.mpvrx.ui.browser.states.PermissionDeniedState
import app.gyrolet.mpvrx.ui.components.InlineSearchBar
import app.gyrolet.mpvrx.ui.icons.Icon
import app.gyrolet.mpvrx.ui.icons.Icons
import app.gyrolet.mpvrx.ui.securefolder.SecureFolderGateScreen
import app.gyrolet.mpvrx.ui.theme.AppMotion
import app.gyrolet.mpvrx.ui.tv.focusableWhen
import app.gyrolet.mpvrx.ui.tv.isTelevision
import app.gyrolet.mpvrx.ui.utils.BottomOverlayAwareScreen
import app.gyrolet.mpvrx.ui.utils.LocalBackStack
import app.gyrolet.mpvrx.ui.utils.calculateResponsiveGridSpans
import app.gyrolet.mpvrx.ui.utils.navigateTo
import app.gyrolet.mpvrx.ui.utils.popSafely
import app.gyrolet.mpvrx.ui.utils.popUpTo
import app.gyrolet.mpvrx.utils.history.RecentlyPlayedOps
import app.gyrolet.mpvrx.utils.logging.Log
import app.gyrolet.mpvrx.utils.media.CopyPasteOps
import app.gyrolet.mpvrx.utils.media.MediaUtils
import app.gyrolet.mpvrx.utils.media.OpenDocumentTreeContract
import app.gyrolet.mpvrx.utils.permission.PermissionUtils
import app.gyrolet.mpvrx.utils.storage.FileTypeUtils
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.PermissionStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.koin.compose.koinInject
import java.io.File
import kotlin.coroutines.coroutineContext
import app.gyrolet.mpvrx.ui.utils.NavigationBackHandler as BackHandler

/**
 * Root File System Browser screen - shows storage volumes
 */
@Serializable
object FileSystemBrowserRootScreen : app.gyrolet.mpvrx.presentation.Screen {
  @OptIn(ExperimentalPermissionsApi::class)
  @Composable
  override fun Content() {
    FileSystemBrowserScreen(path = null)
  }
}

/**
 * File System Directory screen - shows contents of a specific directory
 */
@Serializable
data class FileSystemDirectoryScreen(
  val path: String,
) : BottomOverlayAwareScreen {
  @OptIn(ExperimentalPermissionsApi::class)
  @Composable
  override fun Content() {
    FileSystemBrowserScreen(path = path)
  }
}

/**
 * File System Browser screen - browses directories and shows both folders and videos
 * @param path The directory path to browse, or null for storage roots
 */
@OptIn(ExperimentalPermissionsApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FileSystemBrowserScreen(path: String? = null) {
  val context = LocalContext.current
  val backstack = LocalBackStack.current
  val coroutineScope = rememberCoroutineScope()
  val browserPreferences = koinInject<BrowserPreferences>()
  val appearancePreferences = koinInject<app.gyrolet.mpvrx.preferences.AppearancePreferences>()
  val showQuickPlayFab by appearancePreferences.showQuickPlayFab.collectAsState()
  val quickPlayFabDirect by appearancePreferences.quickPlayFabDirect.collectAsState()
  val playerPreferences = koinInject<app.gyrolet.mpvrx.preferences.PlayerPreferences>()

  // ViewModel - use path parameter if provided, otherwise show roots
  val viewModel: FileSystemBrowserViewModel =
    viewModel(
      key = "FileSystemBrowser_${path ?: "root"}",
      factory =
        FileSystemBrowserViewModel.factory(
          context.applicationContext as android.app.Application,
          path,
        ),
    )

  // State collection
  val currentPath by viewModel.currentPath.collectAsState()
  val isActiveBrowserPage = app.gyrolet.mpvrx.ui.utils.LocalNavigationPageActive.current
  androidx.lifecycle.compose.LifecycleResumeEffect(viewModel, isActiveBrowserPage, currentPath) {
    if (isActiveBrowserPage) viewModel.startWatching()
    onPauseOrDispose { viewModel.stopWatching() }
  }
  val sortedItems by viewModel.items.collectAsState()
  val foldersPreferences = koinInject<app.gyrolet.mpvrx.preferences.FoldersPreferences>()
  val pinnedVideoPaths by foldersPreferences.pinnedVideos.collectAsState()
  // Pinned videos lead the video section; folders keep their sorted positions.
  val items =
    remember(sortedItems, pinnedVideoPaths) {
      val videoItems = sortedItems.filterIsInstance<FileSystemItem.VideoFile>()
      if (pinnedVideoPaths.isEmpty() || videoItems.none { it.video.path in pinnedVideoPaths }) {
        sortedItems
      } else {
        val (pinned, unpinned) = videoItems.partition { it.video.path in pinnedVideoPaths }
        val reordered = (pinned + unpinned).iterator()
        sortedItems.map { item -> if (item is FileSystemItem.VideoFile) reordered.next() else item }
      }
    }
  val videoFilesWithPlayback by viewModel.videoFilesWithPlayback.collectAsState()
  val recentlyPlayedFilePath by viewModel.recentlyPlayedFilePath.collectAsState()
  val newVideoIds by viewModel.newVideoIds.collectAsState()
  val watchedVideoIds by viewModel.watchedVideoIds.collectAsState()
  val isLoading by viewModel.isLoading.collectAsState()
  val error by viewModel.error.collectAsState()
  val isAtRoot by viewModel.isAtRoot.collectAsState()
  val isArchiveBrowser = path?.let(ZipArchiveMedia::isBrowserPath) == true
  val isAppRoot = isAtRoot && !isArchiveBrowser
  val breadcrumbs by viewModel.breadcrumbs.collectAsState()
  val playlistMode by playerPreferences.playlistMode.collectAsState()
  val itemsWereDeletedOrMoved by viewModel.itemsWereDeletedOrMoved.collectAsState()
  val showSubtitleIndicator by browserPreferences.showSubtitleIndicator.collectAsState()

  // Use standalone local states instead of CompositionLocal to avoid scroll issues with predictive back gesture
  val mediaLayoutMode by browserPreferences.mediaLayoutMode.collectAsState()
  val listState = remember { LazyListState() }
  val gridState = rememberLazyGridState()

  // UI state
  val isRefreshing = remember { mutableStateOf(false) }
  val showLinkDialog = remember { mutableStateOf(false) }
  val sortDialogOpen = rememberBrowserSortDialogOpen(useHomeState = path == null)
  var deleteDialogOpen by rememberSaveable { mutableStateOf(false) }
  val renameDialogOpen = rememberSaveable { mutableStateOf(false) }
  val addToPlaylistDialogOpen = rememberSaveable { mutableStateOf(false) }
  val compressorDialogOpen = rememberSaveable { mutableStateOf(false) }

  // FAB visibility for scroll-based hiding
  val isFabVisible = remember { mutableStateOf(true) }
  val isFabExpanded = remember { mutableStateOf(false) }

  // Search state
  var searchQuery by rememberSaveable { mutableStateOf("") }
  var isSearching by rememberSaveable { mutableStateOf(false) }
  var searchResults by remember { mutableStateOf<List<FileSystemItem>>(emptyList()) }
  var isSearchLoading by remember { mutableStateOf(false) }
  val keyboardController = LocalSoftwareKeyboardController.current
  val focusRequester = remember { FocusRequester() }

  // Get navigation bar height from MainScreen
  val navigationBarHeight = app.gyrolet.mpvrx.ui.browser.LocalNavigationBarHeight.current

  // Copy/Move state
  val folderPickerOpen = rememberSaveable { mutableStateOf(false) }
  val operationType = remember { mutableStateOf<CopyPasteOps.OperationType?>(null) }
  val progressDialogOpen = rememberSaveable { mutableStateOf(false) }
  val operationProgress by CopyPasteOps.operationProgress.collectAsState()
  var transferRunning by remember { mutableStateOf(false) }
  var transferError by remember { mutableStateOf<String?>(null) }

  // Bottom bar visibility state
  var showFloatingBottomBar by remember { mutableStateOf(false) }
  var showBottomNavigation by remember { mutableStateOf(true) }

  // Animation duration for responsive slide animations
  val animationDuration = 200

  val videos = items.filterIsInstance<FileSystemItem.VideoFile>().map { it.video }

  val selectionManager =
    rememberSelectionManager(
      items = items,
      getId = ::fileSystemSelectionId,
      onDeleteItems = { selectedItems, _ ->
        viewModel.deleteItems(selectedItems)
      },
      onRenameItem = { selectedItem, newName ->
        when (selectedItem) {
          is FileSystemItem.Folder ->
            if (viewModel.renameFolder(selectedItem, newName)) {
              Result.success(Unit)
            } else {
              Result.failure(IllegalStateException("Rename failed"))
            }

          is FileSystemItem.VideoFile -> viewModel.renameVideo(selectedItem.video, newName)
        }
      },
      onOperationComplete = { viewModel.refreshAfterOperation() },
    )

  val selectedItems = selectionManager.getSelectedItems()
  val selectedFolders = selectedItems.filterIsInstance<FileSystemItem.Folder>()
  val selectedVideos = selectedItems.filterIsInstance<FileSystemItem.VideoFile>().map { it.video }
  val isInSelectionMode = selectionManager.isInSelectionMode
  val selectedCount = selectionManager.selectedCount
  val totalCount = items.size
  val onlyVideosSelected = selectedVideos.isNotEmpty() && selectedFolders.isEmpty()
  val foldersBlacklistedMessage = stringResource(app.gyrolet.mpvrx.R.string.pref_folders_blacklisted)
  val showSelectionInfo =
    rememberSelectionInfoAction(
      videos = { selectedVideos },
      onSingleOpened = { selectionManager.clear() },
      folders = {
        selectedFolders.map { folder ->
          app.gyrolet.mpvrx.domain.media.model.VideoFolder(
            bucketId = folder.path,
            name = folder.name,
            path = folder.path,
            videoCount = folder.videoCount,
            totalSize = folder.totalSize,
            totalDuration = folder.totalDuration,
            lastModified = folder.lastModified / 1000,
            isHidden = folder.isHidden,
          )
        }
      },
      loadFolderVideos = { folder -> collectVideosForSelectionInfo(context, folder.path) },
    )

  suspend fun selectedPlayableVideos(): List<app.gyrolet.mpvrx.domain.media.model.Video> {
    val videosFromFolders =
      selectedFolders.flatMap { folder ->
        collectVideosRecursively(context, folder.path)
      }
    return (selectedVideos + videosFromFolders).distinctBy { it.path }
  }

  // Update bottom bar visibility with optimized animation sequencing
  LaunchedEffect(isInSelectionMode) {
    if (isInSelectionMode) {
      // Entering selection mode: Hide bottom navigation immediately, then show floating bar
      showBottomNavigation = false
      showFloatingBottomBar = true
    } else {
      // Exiting selection mode: Hide floating bar and show bottom navigation immediately for better responsiveness
      showFloatingBottomBar = false
      showBottomNavigation = true
    }
  }

  // Permissions
  val permissionState =
    PermissionUtils.handleStoragePermission(
      onPermissionGranted = { viewModel.refresh() },
    )

  var isPermissionSetupCompleted by androidx.compose.runtime.saveable.rememberSaveable {
    androidx.compose.runtime.mutableStateOf(
      permissionState.status == com.google.accompanist.permissions.PermissionStatus.Granted ||
        browserPreferences.onboardingCompleted.get(),
    )
  }

  // As in Folder mode, Play Store builds can browse the folders the user granted without media access.
  val selectedTreeUris by foldersPreferences.scopedHiddenFolderUris.collectAsState()
  val includeSelectedFolders by foldersPreferences.includeNoMediaFolders.collectAsState()
  val treeHiddenScanEnabled by foldersPreferences.treeHiddenScanEnabled.collectAsState()
  val canBrowseSelectedFolders =
    app.gyrolet.mpvrx.BuildConfig.SCOPED_STORAGE_ONLY &&
      includeSelectedFolders &&
      treeHiddenScanEnabled &&
      selectedTreeUris.isNotEmpty()

  app.gyrolet.mpvrx.ui.browser
    .NavigationBarSelectionEffect(isInSelectionMode)
  val isActiveRoot = isAppRoot && app.gyrolet.mpvrx.ui.utils.LocalNavigationPageActive.current
  androidx.lifecycle.compose.LifecycleResumeEffect(isActiveRoot, showBottomNavigation, isPermissionSetupCompleted) {
    if (isActiveRoot) {
      try {
        val mainScreenObj = app.gyrolet.mpvrx.ui.browser.MainScreen

        // Update all MainScreen states in one call to reduce overhead
        mainScreenObj.updateBottomBarVisibility(showBottomNavigation)
        mainScreenObj.updatePermissionState(
          isDenied = !isPermissionSetupCompleted,
        )
      } catch (e: Exception) {
        Log.e("FileSystemBrowserScreen", "Failed to update MainScreen state", e)
      }
    }
    onPauseOrDispose { }
  }

  // File picker
  val filePicker =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
      uri?.let {
        val _ =
          runCatching {
            context.contentResolver.takePersistableUriPermission(
              it,
              Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
          }
        MediaUtils.playFile(it.toString(), context, "open_file")
      }
    }

  // Tree picker for Play Store-safe copy/move destinations
  val treePickerLauncher =
    rememberLauncherForActivityResult(
      contract = OpenDocumentTreeContract(),
    ) { uri ->
      if (uri == null || operationType.value == null) return@rememberLauncherForActivityResult

      val _ =
        runCatching {
          context.contentResolver.takePersistableUriPermission(
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
          )
        }

      coroutineScope.launch {
        val op = operationType.value
        val foldersToTransfer = selectedFolders.toList()
        val videosToTransfer = selectedPlayableVideos()
        if (videosToTransfer.isEmpty()) return@launch
        val request =
          if (op is CopyPasteOps.OperationType.Move) {
            viewModel.beginItemRemoval(
              foldersToTransfer +
                videosToTransfer
                  .filter { video ->
                    foldersToTransfer.none { video.path.startsWith(it.path.trimEnd('/') + "/") }
                  }.map {
                    FileSystemItem.VideoFile(it.displayName, it.path, it.dateModified, it)
                  },
            )
          } else {
            emptyMap()
          }
        val targets =
          videosToTransfer.filter { video ->
            op !is CopyPasteOps.OperationType.Move ||
              video.path in request ||
              foldersToTransfer.any {
                it.path in request && video.path.startsWith(it.path.trimEnd('/') + "/")
              }
          }
        if (targets.isEmpty()) {
          viewModel.finishItemChanges(request)
          return@launch
        }
        val movedPaths = mutableSetOf<String>()
        CopyPasteOps.resetOperation()
        transferError = null
        transferRunning = true
        progressDialogOpen.value = true
        selectionManager.clear()
        try {
          when (op) {
            is CopyPasteOps.OperationType.Copy -> CopyPasteOps.copyFilesToTreeUri(context, targets, uri)
            is CopyPasteOps.OperationType.Move ->
              CopyPasteOps.moveFilesToTreeUri(context, targets, uri) {
                movedPaths += it.path
                viewModel.confirmItemChanges(request, listOf(it.path))
              }
            else -> {}
          }
        } finally {
          transferRunning = false
          foldersToTransfer.forEach { folder ->
            val children = targets.filter { it.path.startsWith(folder.path.trimEnd('/') + "/") }
            if (children.isNotEmpty() && children.all { it.path in movedPaths }) {
              viewModel.confirmItemChanges(request, listOf(folder.path))
            }
          }
          viewModel.finishItemChanges(request)
          viewModel.refreshAfterOperation()
          app.gyrolet.mpvrx.utils.media.MediaLibraryEvents
            .notifyChanged()
        }
      }
    }

  // Search functionality - recursive search through all subfolders
  LaunchedEffect(isSearching) {
    if (isSearching) {
      focusRequester.requestFocus()
      keyboardController?.show()
    }
  }

  LaunchedEffect(searchQuery, isSearching, isAppRoot, items) {
    if (isSearching && searchQuery.isNotBlank()) {
      delay(250)
      isSearchLoading = true
      try {
        val results =
          if (isAppRoot) {
            items
              .filterIsInstance<FileSystemItem.Folder>()
              .flatMap { storageVolume ->
                runCatching {
                  Log.d("FileSystemBrowserScreen", "Searching in storage volume: ${storageVolume.path}")
                  app.gyrolet.mpvrx.ui.browser.filesystem.searchRecursively(
                    context,
                    storageVolume.path,
                    searchQuery,
                  )
                }.getOrElse { error ->
                  Log.e("FileSystemBrowserScreen", "Error searching volume ${storageVolume.path}", error)
                  emptyList()
                }
              }.distinctBy { item ->
                when (item) {
                  is FileSystemItem.VideoFile -> item.video.path
                  is FileSystemItem.Folder -> item.path
                }
              }
          } else {
            Log.d("FileSystemBrowserScreen", "Searching in directory: $currentPath")
            app.gyrolet.mpvrx.ui.browser.filesystem
              .searchRecursively(context, currentPath, searchQuery)
          }

        searchResults = results
      } catch (e: Exception) {
        Log.e("FileSystemBrowserScreen", "Error during search", e)
        searchResults = emptyList()
      } finally {
        isSearchLoading = false
      }
    } else {
      searchResults = emptyList()
    }
  }

  // Optimized predictive back handler for immediate response
  val shouldHandleBack = isInSelectionMode || isSearching || isFabExpanded.value
  BackHandler(enabled = shouldHandleBack) {
    when {
      isFabExpanded.value -> isFabExpanded.value = false
      isInSelectionMode -> selectionManager.clear()
      isSearching -> {
        isSearching = false
        searchQuery = ""
      }
    }
  }

  // Track scroll for FAB visibility
  app.gyrolet.mpvrx.ui.browser.fab.FabScrollHelper.trackScrollForFabVisibility(
    listState = listState,
    gridState = if (mediaLayoutMode == app.gyrolet.mpvrx.preferences.MediaLayoutMode.GRID) gridState else null,
    isFabVisible = isFabVisible,
    expanded = isFabExpanded.value,
    onExpandedChange = { isFabExpanded.value = it },
  )

  // Main content
  Box(modifier = Modifier.fillMaxSize()) {
    val bottomBarBackdrop = rememberBrowserBottomBarBackdrop()
    Scaffold(
      contentWindowInsets = FabPlacement.scaffoldInsets(),
      modifier = Modifier.captureLiquidGlassBackdrop(bottomBarBackdrop),
      containerColor =
        app.gyrolet.mpvrx.ui.theme
          .wallpaperAwareBackgroundColor(),
      topBar = {
        if (isSearching) {
          // Search mode - show search bar instead of top bar
          InlineSearchBar(
            query = searchQuery,
            onQueryChange = { searchQuery = it },
            onSearch = { },
            modifier =
              Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            inputFieldModifier = Modifier.focusRequester(focusRequester),
            placeholder = {
              Text(
                if (isAppRoot) {
                  "Search in all storage volumes..."
                } else {
                  "Search in ${breadcrumbs.lastOrNull()?.name ?: "folder"}..."
                },
              )
            },
            leadingIcon = {
              Icon(
                imageVector = Icons.RoundedFilled.Search,
                contentDescription =
                  androidx.compose.ui.res.stringResource(
                    app.gyrolet.mpvrx.R.string.settings_search_title,
                  ),
              )
            },
            trailingIcon = {
              IconButton(
                onClick = {
                  isSearching = false
                  searchQuery = ""
                },
              ) {
                Icon(
                  imageVector = Icons.RoundedFilled.Close,
                  contentDescription =
                    androidx.compose.ui.res.stringResource(
                      app.gyrolet.mpvrx.R.string.generic_cancel,
                    ),
                )
              }
            },
            shape = RoundedCornerShape(28.dp),
            tonalElevation = 6.dp,
          )
        } else {
          BrowserTopBar(
            title =
              if (isAppRoot) {
                stringResource(app.gyrolet.mpvrx.R.string.app_name)
              } else {
                breadcrumbs.lastOrNull()?.name ?: "Tree View"
              },
            isInSelectionMode = isInSelectionMode,
            selectedCount = selectedCount,
            totalCount = totalCount,
            onBackClick =
              if (isAppRoot) {
                null
              } else {
                { backstack.popSafely() }
              },
            onCancelSelection = { selectionManager.clear() },
            onSortClick = { sortDialogOpen.value = true },
            onSearchClick = {
              isSearching = !isSearching
            },
            onSettingsClick = {
              backstack.navigateTo(app.gyrolet.mpvrx.ui.preferences.PreferencesScreen)
            },
            onTitleDoubleTap = { backstack.navigateTo(SecureFolderGateScreen) },
            onTitleLongPress = { backstack.navigateTo(SecureFolderGateScreen) },
            isSingleSelection = selectionManager.isSingleSelection,
            onInfoClick = showSelectionInfo,
            onShareClick = {
              coroutineScope.launch {
                val videosToShare = selectedPlayableVideos()
                if (videosToShare.isNotEmpty()) {
                  MediaUtils.shareVideos(context, videosToShare)
                }
              }
            },
            onPlayClick = {
              coroutineScope.launch {
                val videosToPlay = selectedPlayableVideos()
                if (videosToPlay.isNotEmpty()) {
                  playVideosAsPlaylist(context, videosToPlay)
                }
                selectionManager.clear()
              }
            },
            onBlacklistClick =
              if (selectedFolders.isNotEmpty()) {
                {
                  coroutineScope.launch {
                    val paths = selectedFolders.map { it.path }.toSet()
                    foldersPreferences.addBlacklistedFolders(
                      paths,
                      app.gyrolet.mpvrx.preferences.BlacklistScope.VIDEO_ONLY,
                    )
                    selectionManager.clear()
                    viewModel.refresh()
                    app.gyrolet.mpvrx.ui.components.AppToast
                      .makeText(
                        context,
                        foldersBlacklistedMessage,
                        app.gyrolet.mpvrx.ui.components.AppToast.LENGTH_SHORT,
                      ).show()
                  }
                }
              } else {
                null
              },
            onDeleteClick = null,
            onSelectAll = { selectionManager.selectAll() },
            onInvertSelection = { selectionManager.invertSelection() },
            onDeselectAll = { selectionManager.clear() },
          )
        }
      },
      floatingActionButton = {
        if (isAppRoot) {
          val isFabShouldBeVisible =
            showQuickPlayFab &&
              !isInSelectionMode &&
              isFabVisible.value &&
              !app.gyrolet.mpvrx.ui.browser.MainScreen
                .getPermissionDeniedState()

          FloatingActionButtonMenu(
            modifier = FabPlacement.scaffoldMenu(),
            expanded = isFabExpanded.value && !quickPlayFabDirect,
            button = {
              TooltipBox(
                positionProvider =
                  TooltipDefaults.rememberTooltipPositionProvider(
                    if (isFabExpanded.value && !quickPlayFabDirect) {
                      TooltipAnchorPosition.Start
                    } else {
                      TooltipAnchorPosition.Above
                    },
                  ),
                tooltip = {
                  PlainTooltip {
                    Text(
                      androidx.compose.ui.res
                        .stringResource(app.gyrolet.mpvrx.R.string.ui_toggle_menu),
                    )
                  }
                },
                state = rememberTooltipState(),
              ) {
                ToggleFloatingActionButton(
                  modifier =
                    Modifier
                      .animateFloatingActionButton(
                        visible = isFabShouldBeVisible,
                        alignment = Alignment.BottomEnd,
                      ).focusableWhen(isFabShouldBeVisible),
                  checked = isFabExpanded.value && !quickPlayFabDirect,
                  onCheckedChange = {
                    if (quickPlayFabDirect) {
                      coroutineScope.launch {
                        val lastPlayed =
                          app.gyrolet.mpvrx.utils.history.RecentlyPlayedOps
                            .getLastPlayedEntity(audio = false)
                        if (lastPlayed != null) {
                          MediaUtils.playFile(
                            source = lastPlayed.filePath,
                            context = context,
                            launchSource = "quick_play_fab",
                            title =
                              lastPlayed.videoTitle?.takeIf { it.isNotBlank() }
                                ?: lastPlayed.fileName.takeIf { it.isNotBlank() },
                          )
                        } else {
                          RecentlyPlayedOps.showNothingToResume(audio = false)
                        }
                      }
                    } else {
                      isFabExpanded.value = !isFabExpanded.value
                    }
                  },
                ) {
                  val imageVector by remember {
                    derivedStateOf {
                      if (checkedProgress > 0.5f &&
                        !quickPlayFabDirect
                      ) {
                        Icons.RoundedFilled.Close
                      } else {
                        Icons.RoundedFilled.PlayArrow
                      }
                    }
                  }
                  Icon(
                    imageVector = imageVector,
                    contentDescription = null,
                    modifier = Modifier.animateIcon({ if (quickPlayFabDirect) 0f else checkedProgress }),
                  )
                }
              }
            },
          ) {
            if (!quickPlayFabDirect) {
              FloatingActionButtonMenuItem(
                onClick = {
                  isFabExpanded.value = false
                  filePicker.launch(FileTypeUtils.videoPickerMimeTypes())
                },
                icon = { Icon(Icons.RoundedFilled.FileOpen, contentDescription = null) },
                text = {
                  Text(
                    text =
                      androidx.compose.ui.res
                        .stringResource(app.gyrolet.mpvrx.R.string.ui_open_file),
                  )
                },
              )

              FloatingActionButtonMenuItem(
                onClick = {
                  isFabExpanded.value = false
                  coroutineScope.launch {
                    val lastPlayed =
                      app.gyrolet.mpvrx.utils.history.RecentlyPlayedOps
                        .getLastPlayedEntity(audio = false)
                    if (lastPlayed != null) {
                      MediaUtils.playFile(lastPlayed.filePath, context, "recently_played_button")
                    } else {
                      RecentlyPlayedOps.showNothingToResume(audio = false)
                    }
                  }
                },
                icon = { Icon(Icons.RoundedFilled.History, contentDescription = null) },
                text = {
                  Text(
                    text =
                      androidx.compose.ui.res.stringResource(
                        app.gyrolet.mpvrx.R.string.pref_advanced_enable_recently_played_title,
                      ),
                  )
                },
              )

              FloatingActionButtonMenuItem(
                onClick = {
                  isFabExpanded.value = false
                  showLinkDialog.value = true
                },
                icon = { Icon(Icons.RoundedFilled.Link, contentDescription = null) },
                text = {
                  Text(
                    text =
                      androidx.compose.ui.res
                        .stringResource(app.gyrolet.mpvrx.R.string.ui_open_link),
                  )
                },
              )
            }
          }
        }
      },
    ) { padding ->
      Box(modifier = Modifier.padding(padding)) {
        if (isArchiveBrowser ||
          (isPermissionSetupCompleted && permissionState.status == PermissionStatus.Granted) ||
          canBrowseSelectedFolders
        ) {
          if (isSearching) {
            // Show search results
            FileSystemSearchContent(
              onChanged = { viewModel.refresh() },
              listState = listState, // Use the main listState for FAB tracking
              gridState = gridState,
              searchQuery = searchQuery,
              searchResults = searchResults,
              isLoading = isSearchLoading,
              videoFilesWithPlayback = videoFilesWithPlayback,
              recentlyPlayedFilePath = recentlyPlayedFilePath,
              newVideoIds = newVideoIds,
              showSubtitleIndicator = showSubtitleIndicator && !isArchiveBrowser,
              archiveMode = isArchiveBrowser,
              isAtRoot = isAppRoot,
              navigationBarHeight = navigationBarHeight,
              isFabVisible = isFabVisible, // Pass FAB visibility state
              onVideoClick = { video ->
                MediaUtils.playFile(video, context, "search")
              },
              onFolderClick = { folder ->
                backstack.navigateTo(FileSystemDirectoryScreen(folder.path))
                isSearching = false
                searchQuery = ""
              },
              modifier = Modifier,
            )
          } else {
            FileSystemBrowserContent(
              listState = listState,
              gridState = gridState,
              items = items,
              videoFilesWithPlayback = videoFilesWithPlayback,
              recentlyPlayedFilePath = recentlyPlayedFilePath,
              newVideoIds = newVideoIds,
              watchedVideoIds = watchedVideoIds,
              isLoading = isLoading && items.isEmpty(),
              isRefreshing = isRefreshing,
              error = error,
              isAtRoot = isAtRoot,
              isOpenedFolder = path != null || !isAtRoot,
              breadcrumbs = breadcrumbs,
              playlistMode = playlistMode,
              itemsWereDeletedOrMoved = itemsWereDeletedOrMoved,
              showSubtitleIndicator = showSubtitleIndicator && !isArchiveBrowser,
              archiveMode = isArchiveBrowser,
              navigationBarHeight = navigationBarHeight,
              onRefresh = { viewModel.refresh() },
              onFolderClick = { folder ->
                if (isInSelectionMode && !ZipArchiveMedia.isBrowserPath(folder.path)) {
                  selectionManager.toggleFromUser(folder)
                } else if (!isInSelectionMode) {
                  backstack.navigateTo(FileSystemDirectoryScreen(folder.path))
                }
              },
              onFolderLongClick = { folder ->
                if (!ZipArchiveMedia.isBrowserPath(folder.path)) selectionManager.handleLongClick(folder)
              },
              onVideoClick = { videoFile ->
                val video = videoFile.video
                val archiveEntry = ZipArchiveMedia.isPlaybackUri(video.uri.toString())
                if (isInSelectionMode && !archiveEntry) {
                  selectionManager.toggleFromUser(videoFile)
                } else if (!isInSelectionMode) {
                  if (playerPreferences.shouldBuildAutomaticQueue(video.isAudio) || archiveEntry) {
                    val allVideos = videos
                    val startIndex = allVideos.indexOfFirst { it.id == video.id }
                    if (startIndex >= 0) {
                      if (allVideos.size == 1) {
                        MediaUtils.playFile(video, context)
                      } else {
                        MediaUtils.playFiles(allVideos, context, startIndex)
                      }
                    } else {
                      MediaUtils.playFile(video, context)
                    }
                  } else {
                    MediaUtils.playFile(video, context)
                  }
                }
              },
              onVideoLongClick = { videoFile ->
                if (!ZipArchiveMedia.isPlaybackUri(videoFile.video.uri.toString())) {
                  selectionManager.handleLongClick(videoFile)
                }
              },
              onBreadcrumbClick = { component ->
                val target = FileSystemDirectoryScreen(component.fullPath)
                when {
                  !ZipArchiveMedia.isBrowserPath(component.fullPath) -> backstack.navigateTo(target)
                  component.fullPath == path -> Unit
                  // Unwind to an ancestor already on the stack instead of stacking duplicates.
                  target in backstack -> backstack.popUpTo { it == target }
                  // The archive root is hosted by its playlist page, not a directory screen.
                  ZipArchiveMedia.isArchiveRoot(component.fullPath) ->
                    backstack.popUpTo { !(it is FileSystemDirectoryScreen && ZipArchiveMedia.isBrowserPath(it.path)) }
                  else -> backstack.navigateTo(target)
                }
              },
              selectionManager = selectionManager,
              modifier = Modifier,
              isInSelectionMode = isInSelectionMode,
              pinnedVideoPaths = pinnedVideoPaths,
            )
          }
        } else if (isPermissionSetupCompleted) {
          app.gyrolet.mpvrx.ui.browser.states.StoragePermissionPrompt(
            onRequestPermission = { permissionState.launchPermissionRequest() },
          )
        } else {
          PermissionDeniedState(
            onRequestPermission = { permissionState.launchPermissionRequest() },
            onNext = {
              isPermissionSetupCompleted = true
              viewModel.refresh()
            },
            modifier = Modifier,
          )
        }

        FabScrollHelper.FabScrim(
          visible = isFabExpanded.value && !quickPlayFabDirect,
          onDismiss = { isFabExpanded.value = false },
        )
      }
    }

    // Independent Floating Bottom Bar - positioned at absolute bottom
    // Play Store gating is intentionally bypassed here.
    AnimatedVisibility(
      visible = showFloatingBottomBar,
      enter =
        slideInVertically(
          animationSpec =
            spring(
              dampingRatio = AppMotion.Spatial.Expressive.dampingRatio,
              stiffness = AppMotion.Spatial.Expressive.stiffness,
            ),
          initialOffsetY = { fullHeight -> fullHeight },
        ),
      exit =
        slideOutVertically(
          animationSpec =
            spring(
              dampingRatio = AppMotion.Spatial.Standard.dampingRatio,
              stiffness = AppMotion.Spatial.Standard.stiffness,
            ),
          targetOffsetY = { fullHeight -> fullHeight },
        ),
      modifier = Modifier.align(Alignment.BottomCenter),
    ) {
      BrowserBottomBar(
        backdrop = bottomBarBackdrop,
        isSelectionMode = selectionManager.isInSelectionMode,
        onCopyClick = {
          operationType.value = CopyPasteOps.OperationType.Copy
          if (CopyPasteOps.canUseDirectFileOperations()) {
            folderPickerOpen.value = true
          } else {
            treePickerLauncher.launch(null)
          }
        },
        onMoveClick = {
          operationType.value = CopyPasteOps.OperationType.Move
          if (CopyPasteOps.canUseDirectFileOperations()) {
            folderPickerOpen.value = true
          } else {
            treePickerLauncher.launch(null)
          }
        },
        onDownscaleClick = { compressorDialogOpen.value = true },
        onRenameClick = { renameDialogOpen.value = true },
        onDeleteClick = { deleteDialogOpen = true },
        onAddToPlaylistClick = { addToPlaylistDialogOpen.value = true },
        onPinClick =
          if (onlyVideosSelected) {
            {
              foldersPreferences.togglePinnedVideos(selectedVideos.map { it.path })
              selectionManager.clear()
            }
          } else {
            null
          },
        unpinSelected = onlyVideosSelected && selectedVideos.all { it.path in pinnedVideoPaths },
        pinLabelRes = R.string.ui_pin_videos,
        unpinLabelRes = R.string.ui_unpin_videos,
        showDownscale =
          selectedVideos.isNotEmpty() && selectedVideos.none { it.isAudio } && selectedFolders.isEmpty(),
        showRename =
          selectionManager.isSingleSelection &&
            (!app.gyrolet.mpvrx.BuildConfig.SCOPED_STORAGE_ONLY || onlyVideosSelected),
        showDelete = !app.gyrolet.mpvrx.BuildConfig.SCOPED_STORAGE_ONLY || onlyVideosSelected,
        showAddToPlaylist = onlyVideosSelected,
        modifier = Modifier.padding(bottom = 0.dp),
      )
    }

    // Dialogs
    PlayLinkSheet(
      isOpen = showLinkDialog.value,
      onDismiss = { showLinkDialog.value = false },
      onPlayLink = { url -> MediaUtils.playFile(url, context, "play_link") },
    )

    FileSystemSortDialog(
      isOpen = sortDialogOpen.value,
      onDismiss = { sortDialogOpen.value = false },
      isAtRoot = isAppRoot,
      onMetadataFieldEnabled = viewModel::refresh,
      isArchive = isArchiveBrowser,
    )

    if (deleteDialogOpen) {
      DeleteConfirmationDialog(
        isOpen = true,
        onDismiss = { deleteDialogOpen = false },
        onConfirm = {
          deleteDialogOpen = false
          selectionManager.deleteSelected()
        },
        itemType =
          when {
            selectedFolders.isNotEmpty() && selectedVideos.isNotEmpty() -> "item"
            selectedFolders.isNotEmpty() -> "folder"
            else -> "video"
          },
        itemCount = selectedCount,
        itemNames = selectedItems.map { it.name },
        itemPaths =
          selectedItems.map { item ->
            if (item is FileSystemItem.VideoFile) item.video.uri.toString() else item.path
          },
      )
    }

    // Rename Dialog
    if (renameDialogOpen.value) {
      val selectedItem = selectedItems.firstOrNull()
      when (selectedItem) {
        is FileSystemItem.Folder -> {
          RenameDialog(
            isOpen = true,
            onDismiss = { renameDialogOpen.value = false },
            onConfirm = { newName ->
              renameDialogOpen.value = false
              selectionManager.renameSelected(newName)
            },
            currentName = selectedItem.name,
            itemType = "folder",
          )
        }

        is FileSystemItem.VideoFile -> {
          val video = selectedItem.video
          val baseName = video.displayName.substringBeforeLast('.')
          val extension = "." + video.displayName.substringAfterLast('.', "")
          RenameDialog(
            isOpen = true,
            onDismiss = { renameDialogOpen.value = false },
            onConfirm = { newName ->
              renameDialogOpen.value = false
              selectionManager.renameSelected(newName)
            },
            currentName = baseName,
            itemType = "file",
            extension = if (extension != ".") extension else null,
          )
        }

        null -> Unit
      }
    }

    // Video Compressor Overlay (for file system browser)
    if (compressorDialogOpen.value) {
      if (selectedVideos.isNotEmpty() && selectedVideos.none { it.isAudio }) {
        VideoCompressorOverlay(
          isOpen = true,
          videos = selectedVideos,
          onDismiss = {
            compressorDialogOpen.value = false
            selectionManager.clear()
            viewModel.refresh()
          },
        )
      } else {
        LaunchedEffect(Unit) {
          compressorDialogOpen.value = false
        }
      }
    }

    // Folder Picker Dialog
    FolderPickerDialog(
      isOpen = folderPickerOpen.value,
      currentPath = currentPath,
      onDismiss = { folderPickerOpen.value = false },
      transfer =
        operationType.value?.let { type ->
          FolderTransfer(type) {
            selectedVideos + selectedFolders.flatMap { collectVideosRecursively(context, it.path) }
          }
        },
      onFolderSelected = { destinationPath ->
        folderPickerOpen.value = false
        val op = operationType.value
        if (op != null) {
          coroutineScope.launch {
            val request =
              if (op is CopyPasteOps.OperationType.Move) {
                viewModel.beginItemRemoval(
                  selectedFolders +
                    selectedVideos.map {
                      FileSystemItem.VideoFile(it.displayName, it.path, it.dateModified, it)
                    },
                )
              } else {
                emptyMap()
              }
            val foldersToTransfer =
              selectedFolders.filter {
                op !is CopyPasteOps.OperationType.Move ||
                  it.path in request
              }
            val videosToTransfer =
              selectedVideos.filter {
                op !is CopyPasteOps.OperationType.Move || it.path in request
              }
            if (foldersToTransfer.isEmpty() && videosToTransfer.isEmpty()) return@launch
            CopyPasteOps.resetOperation()
            transferError = null
            transferRunning = true
            selectionManager.clear()
            try {
              when (op) {
                is CopyPasteOps.OperationType.Move -> {
                  val needFallback = mutableListOf<FileSystemItem.Folder>()
                  for (folder in foldersToTransfer) {
                    val dst = File(destinationPath, folder.name)
                    if (dst.absolutePath == folder.path ||
                      destinationPath.startsWith(folder.path.trimEnd('/') + "/")
                    ) {
                      continue
                    }
                    withContext(Dispatchers.IO) {
                      if (File(folder.path).renameTo(dst)) {
                        viewModel.confirmItemChanges(request, listOf(folder.path))
                      } else {
                        needFallback.add(folder)
                      }
                    }
                  }

                  if (videosToTransfer.isNotEmpty()) {
                    progressDialogOpen.value = true
                    CopyPasteOps
                      .moveFiles(context, videosToTransfer, destinationPath) {
                        viewModel.confirmItemChanges(request, listOf(it.path))
                      }.getOrThrow()
                  }

                  if (needFallback.isNotEmpty()) {
                    progressDialogOpen.value = true
                    for (folder in needFallback) {
                      val videos = collectVideosRecursively(context, folder.path)
                      if (videos.isNotEmpty()) {
                        val subDest =
                          withContext(Dispatchers.IO) {
                            File(destinationPath, folder.name).also { it.mkdirs() }.absolutePath
                          }
                        CopyPasteOps.moveFiles(context, videos, subDest).getOrThrow()
                        viewModel.confirmItemChanges(request, listOf(folder.path))
                      }
                    }
                  }

                  if (videosToTransfer.isEmpty() && needFallback.isEmpty()) {
                    viewModel.setItemsWereDeletedOrMoved()
                    selectionManager.clear()
                    viewModel.refreshAfterOperation()
                  }
                }

                is CopyPasteOps.OperationType.Copy -> {
                  if (videosToTransfer.isNotEmpty()) {
                    progressDialogOpen.value = true
                    CopyPasteOps.copyFiles(context, videosToTransfer, destinationPath).getOrThrow()
                  }

                  if (foldersToTransfer.isNotEmpty()) {
                    progressDialogOpen.value = true
                    for (folder in foldersToTransfer) {
                      if (destinationPath == folder.path ||
                        destinationPath.startsWith(folder.path.trimEnd('/') + "/")
                      ) {
                        continue
                      }
                      val videos = collectVideosRecursively(context, folder.path)
                      if (videos.isNotEmpty()) {
                        val subDest =
                          withContext(Dispatchers.IO) {
                            File(destinationPath, folder.name).also { it.mkdirs() }.absolutePath
                          }
                        CopyPasteOps.copyFiles(context, videos, subDest).getOrThrow()
                      }
                    }
                  }
                }
              }
            } catch (cancelled: CancellationException) {
              throw cancelled
            } catch (error: Exception) {
              transferError = error.message ?: context.getString(R.string.generic_unknown_error)
              Log.w("FileSystemBrowser", "File transfer did not finish", error)
            } finally {
              transferRunning = false
              viewModel.finishItemChanges(request)
              viewModel.refreshAfterOperation()
              app.gyrolet.mpvrx.utils.media.MediaLibraryEvents
                .notifyChanged()
            }
          }
        }
      },
    )

    // File Operation Progress Dialog
    if (operationType.value != null) {
      FileOperationProgressDialog(
        isOpen = progressDialogOpen.value,
        operationType = operationType.value!!,
        progress =
          operationProgress.copy(
            isComplete =
              !transferRunning &&
                !operationProgress.isCancelled &&
                transferError == null &&
                operationProgress.error == null,
            error = transferError ?: operationProgress.error,
          ),
        onCancel = {
          CopyPasteOps.cancelOperation()
        },
        onDismiss = {
          progressDialogOpen.value = false
          // Set flag if move operation was successful
          if (operationType.value is CopyPasteOps.OperationType.Move &&
            operationProgress.isComplete &&
            operationProgress.error == null
          ) {
            viewModel.setItemsWereDeletedOrMoved()
          }
          operationType.value = null
          selectionManager.clear()
          viewModel.refreshAfterOperation()
        },
      )
    }

    // Add to Playlist Dialog
    AddToPlaylistDialog(
      isOpen = addToPlaylistDialogOpen.value,
      candidates = selectedVideos.toPlaylistCandidates(),
      onDismiss = { addToPlaylistDialogOpen.value = false },
      onSuccess = {
        selectionManager.clear()
        viewModel.refresh()
      },
    )
  }
}

/**
 * Recursively searches for files matching the query in a directory and its subdirectories
 */
suspend fun searchRecursively(
  context: Context,
  directoryPath: String,
  query: String,
): List<FileSystemItem> {
  coroutineContext.ensureActive()
  val results = mutableListOf<FileSystemItem>()

  try {
    Log.d("FileSystemBrowserScreen", "Scanning directory: $directoryPath for query: $query")
    if (ZipArchiveMedia.isBrowserPath(directoryPath)) {
      // One central-directory read covers every nested ZIP folder.
      return kotlinx.coroutines
        .withContext(kotlinx.coroutines.Dispatchers.IO) {
          ZipArchiveMedia.allMedia(context, directoryPath, includeAudio = true).getOrDefault(emptyList())
        }.filter { it.displayName.contains(query, ignoreCase = true) }
        .map { video -> FileSystemItem.VideoFile(video.displayName, video.path, video.dateModified * 1000L, video) }
    }
    // Scan the current directory
    val items =
      app.gyrolet.mpvrx.repository.MediaFileRepository
        .scanDirectory(context, directoryPath, showAllFileTypes = false)
        .getOrNull() ?: emptyList()

    Log.d("FileSystemBrowserScreen", "Found ${items.size} items in $directoryPath")

    // Filter items that match the search query (case-insensitive)
    items.forEach { item ->
      coroutineContext.ensureActive()
      when (item) {
        is FileSystemItem.VideoFile -> {
          if (item.video.displayName.contains(query, ignoreCase = true)) {
            Log.d("FileSystemBrowserScreen", "Found matching video: ${item.video.displayName}")
            results.add(item)
          }
        }
        is FileSystemItem.Folder -> {
          if (item.name.contains(query, ignoreCase = true)) {
            Log.d("FileSystemBrowserScreen", "Found matching folder: ${item.name}")
            results.add(item)
          }
          val subResults = searchRecursively(context, item.path, query)
          results.addAll(subResults)
        }
      }
    }

    Log.d("FileSystemBrowserScreen", "Returning ${results.size} results from $directoryPath")
  } catch (e: Exception) {
    Log.e("FileSystemBrowserScreen", "Error searching directory $directoryPath", e)
  }

  return results
}

private fun fileSystemSelectionId(item: FileSystemItem): String =
  when (item) {
    is FileSystemItem.Folder -> "folder:${item.path}"
    is FileSystemItem.VideoFile -> "video:${item.path}"
  }

/**
 * Recursively collects all videos from a folder and its subfolders
 */
private suspend fun collectVideosForSelectionInfo(
  context: Context,
  folderPath: String,
): List<app.gyrolet.mpvrx.domain.media.model.Video> {
  val pending = ArrayDeque<String>()
  val visited = mutableSetOf<String>()
  val videos = mutableListOf<app.gyrolet.mpvrx.domain.media.model.Video>()
  pending.add(folderPath)
  while (pending.isNotEmpty()) {
    kotlinx.coroutines.currentCoroutineContext().ensureActive()
    val path = pending.removeFirst()
    if (!visited.add(path)) continue
    val items =
      if (ZipArchiveMedia.isBrowserPath(path)) {
        ZipArchiveMedia.scan(context, path, includeAudio = true)
      } else {
        app.gyrolet.mpvrx.repository.MediaFileRepository
          .scanDirectory(context, path)
      }.getOrThrow()
    items.forEach { item ->
      when (item) {
        is FileSystemItem.VideoFile -> videos.add(item.video)
        is FileSystemItem.Folder -> pending.add(item.path)
      }
    }
  }
  return videos
}

private suspend fun collectVideosRecursively(
  context: Context,
  folderPath: String,
): List<app.gyrolet.mpvrx.domain.media.model.Video> {
  val videos = mutableListOf<app.gyrolet.mpvrx.domain.media.model.Video>()

  try {
    // Scan the current directory using MediaFileRepository
    val items =
      app.gyrolet.mpvrx.repository.MediaFileRepository
        .scanDirectory(context, folderPath, showAllFileTypes = false)
        .getOrNull() ?: emptyList()

    // Add videos from current folder
    items.filterIsInstance<FileSystemItem.VideoFile>().forEach { videoFile ->
      videos.add(videoFile.video)
    }

    // Recursively scan subfolders
    items.filterIsInstance<FileSystemItem.Folder>().forEach { folder ->
      val subVideos = collectVideosRecursively(context, folder.path)
      videos.addAll(subVideos)
    }
  } catch (e: Exception) {
    Log.e("FileSystemBrowserScreen", "Error collecting videos from $folderPath", e)
  }

  return videos
}

/**
 * Plays a list of videos as a playlist
 */
private fun playVideosAsPlaylist(
  context: Context,
  videos: List<app.gyrolet.mpvrx.domain.media.model.Video>,
) {
  if (videos.isEmpty()) return

  if (videos.size == 1) {
    // Single video - play normally
    MediaUtils.playFile(videos.first(), context)
  } else {
    MediaUtils.playFiles(videos, context)
  }
}

@Composable
private fun FileSystemBrowserContent(
  listState: LazyListState,
  gridState: LazyGridState,
  items: List<FileSystemItem>,
  videoFilesWithPlayback: Map<Long, Float>,
  recentlyPlayedFilePath: String?,
  newVideoIds: Set<Long>,
  watchedVideoIds: Set<Long>,
  isLoading: Boolean,
  isRefreshing: androidx.compose.runtime.MutableState<Boolean>,
  error: String?,
  isAtRoot: Boolean,
  isOpenedFolder: Boolean,
  breadcrumbs: List<app.gyrolet.mpvrx.domain.browser.PathComponent>,
  playlistMode: Boolean,
  itemsWereDeletedOrMoved: Boolean,
  showSubtitleIndicator: Boolean,
  navigationBarHeight: Dp,
  onRefresh: suspend () -> Unit,
  onFolderClick: (FileSystemItem.Folder) -> Unit,
  onFolderLongClick: (FileSystemItem.Folder) -> Unit,
  onVideoClick: (FileSystemItem.VideoFile) -> Unit,
  onVideoLongClick: (FileSystemItem.VideoFile) -> Unit,
  onBreadcrumbClick: (app.gyrolet.mpvrx.domain.browser.PathComponent) -> Unit,
  selectionManager: app.gyrolet.mpvrx.ui.browser.selection.SelectionManager<FileSystemItem, String>,
  modifier: Modifier = Modifier,
  isInSelectionMode: Boolean = false,
  pinnedVideoPaths: Set<String> = emptySet(),
  archiveMode: Boolean = false,
) {
  val swipeScope = rememberCoroutineScope()
  val swipeActions = rememberVideoSwipeActions { swipeScope.launch { onRefresh() } }
  val gesturePreferences = koinInject<GesturePreferences>()
  val browserPreferences = koinInject<BrowserPreferences>()
  val appearancePreferences = koinInject<AppearancePreferences>()
  val thumbnailRepository = koinInject<app.gyrolet.mpvrx.domain.thumbnail.ThumbnailRepository>()
  val mediaLayoutMode by browserPreferences.mediaLayoutMode.collectAsState()
  val musicCoverArtSize by browserPreferences.musicCoverArtSize.collectAsState()
  val audioCoverArtSizePx = with(LocalDensity.current) { musicCoverArtSize.dp.roundToPx() }
  val tapThumbnailToSelect by gesturePreferences.tapThumbnailToSelect.collectAsState()
  val showVideoThumbnails by browserPreferences.showVideoThumbnails.collectAsState()
  val unlimitedNameLines by appearancePreferences.unlimitedNameLines.collectAsState()
  val showSizeChip by browserPreferences.showSizeChip.collectAsState()
  val showResolutionChip by browserPreferences.showResolutionChip.collectAsState()
  val showFramerateInResolution by browserPreferences.showFramerateInResolution.collectAsState()
  val showProgressBar by browserPreferences.showProgressBar.collectAsState()
  val grayscaleWatchedThumbnails by browserPreferences.grayscaleWatchedThumbnails.collectAsState()
  val showDateChip by browserPreferences.showDateChip.collectAsState()
  val showCodecSupportIndicator by browserPreferences.showCodecSupportIndicator.collectAsState()
  val showUnplayedOldVideoLabel by appearancePreferences.showUnplayedOldVideoLabel.collectAsState()
  val unplayedOldVideoDays by appearancePreferences.unplayedOldVideoDays.collectAsState()
  val showExtensionField by browserPreferences.showExtensionField.collectAsState()
  val showDurationField by browserPreferences.showDurationField.collectAsState()
  val centerGridTitles by browserPreferences.centerGridTitles.collectAsState()
  val thumbnailGenerator by browserPreferences.thumbnailGenerator.collectAsState()
  val swipeLeft by browserPreferences.videoSwipeLeft.collectAsState()
  val swipeRight by browserPreferences.videoSwipeRight.collectAsState()
  val videoCardUiConfig =
    remember(
      unlimitedNameLines,
      showVideoThumbnails,
      showSizeChip,
      showResolutionChip,
      showFramerateInResolution,
      showProgressBar,
      grayscaleWatchedThumbnails,
      showDateChip,
      showUnplayedOldVideoLabel,
      unplayedOldVideoDays,
      showExtensionField,
      showDurationField,
      centerGridTitles,
      showCodecSupportIndicator,
      thumbnailGenerator,
      swipeLeft,
      swipeRight,
      archiveMode,
    ) {
      VideoCardUiConfig(
        unlimitedNameLines = unlimitedNameLines,
        showThumbnails = showVideoThumbnails,
        showSizeChip = showSizeChip,
        showResolutionChip = showResolutionChip && !archiveMode,
        showFramerateInResolution = showFramerateInResolution && !archiveMode,
        showCodecSupportIndicator = showCodecSupportIndicator && !archiveMode,
        showProgressBar = showProgressBar,
        grayscaleWatchedThumbnails = grayscaleWatchedThumbnails,
        showDateChip = showDateChip,
        showUnplayedOldVideoLabel = showUnplayedOldVideoLabel,
        unplayedOldVideoDays = unplayedOldVideoDays,
        showExtensionField = showExtensionField,
        showDurationField = showDurationField && !archiveMode,
        centerGridTitles = centerGridTitles,
        thumbnailGenerator = thumbnailGenerator,
        swipeLeft = swipeLeft,
        swipeRight = swipeRight,
      )
    }

  // ZIP entries support thumbnails, but folder totals have no probed duration.
  val baseFolderCardUiConfig = rememberFolderCardUiConfig()
  val folderCardUiConfig =
    remember(baseFolderCardUiConfig, archiveMode) {
      if (archiveMode) {
        baseFolderCardUiConfig.copy(showTotalDurationChip = false)
      } else {
        baseFolderCardUiConfig
      }
    }

  // Calculate thumbnail dimensions for list mode
  val thumbWidthDp = 160.dp
  val density = androidx.compose.ui.platform.LocalDensity.current
  val aspect = if (mediaLayoutMode == MediaLayoutMode.GRID) 16f / 10f else 16f / 9f
  val thumbWidthPx = with(density) { thumbWidthDp.roundToPx() }
  val thumbHeightPx = ((thumbWidthPx.toFloat() / aspect).toInt())

  val folders = items.filterIsInstance<FileSystemItem.Folder>()
  val videoFiles = items.filterIsInstance<FileSystemItem.VideoFile>()
  val videos = videoFiles.map { it.video }

  // Create a unique folderId based on the current directories
  val folderId =
    remember(folders, isAtRoot, breadcrumbs) {
      if (isAtRoot && breadcrumbs.isEmpty()) {
        "filesystem_root"
      } else {
        breadcrumbs.lastOrNull()?.fullPath ?: "filesystem_${breadcrumbs.size}"
      }
    }

  when {
    isLoading -> {
      LoadingState(
        icon = Icons.RoundedFilled.Folder,
        title = stringResource(R.string.ui_scanning_for_videos),
        message = "Please wait while we search your device",
        modifier = modifier.fillMaxSize().padding(bottom = 80.dp),
      )
    }

    error != null -> {
      Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
      ) {
        EmptyState(
          icon = Icons.RoundedFilled.Folder,
          title = stringResource(R.string.ui_error_loading_directory),
          message = error,
        )
      }
    }

    items.isEmpty() && itemsWereDeletedOrMoved && !isAtRoot -> {
      Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
      ) {
        EmptyState(
          icon = Icons.RoundedFilled.FolderOpen,
          title = stringResource(R.string.ui_empty_folder),
          message = "This folder contains no videos or subfolders",
        )
      }
    }

    else -> {
      val isGridMode = mediaLayoutMode == MediaLayoutMode.GRID
      val latestVideos by rememberUpdatedState(videos)
      // Root displays folders/cached art only; new thumbnails begin after opening a directory.
      LaunchedEffect(
        folderId,
        isOpenedFolder,
        showVideoThumbnails,
        thumbnailGenerator,
        thumbWidthPx,
        thumbHeightPx,
        mediaLayoutMode,
        videos.size,
        listState,
        gridState,
      ) {
        val generationId = "tree:$folderId:${mediaLayoutMode.name}"
        try {
          if (isOpenedFolder && showVideoThumbnails && latestVideos.isNotEmpty()) {
            snapshotFlow { if (isGridMode) gridState.isScrollInProgress else listState.isScrollInProgress }
              .collectLatest { scrolling ->
                thumbnailRepository.cancelFolderThumbnailGeneration(generationId)
                if (!scrolling) {
                  delay(850L)
                  thumbnailRepository.startFolderThumbnailGeneration(
                    folderId = generationId,
                    videos = latestVideos,
                    widthPx = thumbWidthPx,
                    heightPx = thumbHeightPx,
                  )
                }
              }
          }
        } finally {
          thumbnailRepository.cancelFolderThumbnailGeneration(generationId)
        }
      }

      // Only show scrollbar if list has more than 20 items
      val hasEnoughItems = items.size > 20

      // Animate scrollbar alpha
      val scrollbarAlpha by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (hasEnoughItems) 1f else 0f,
        animationSpec =
          androidx.compose.animation.core.spring(
            dampingRatio = app.gyrolet.mpvrx.ui.theme.AppMotion.Effect.Alpha.dampingRatio,
            stiffness = app.gyrolet.mpvrx.ui.theme.AppMotion.Effect.Alpha.stiffness,
          ),
        label = "scrollbarAlpha",
      )

      val folderItems = remember(items) { items.filterIsInstance<FileSystemItem.Folder>() }
      val videoItems = remember(items) { items.filterIsInstance<FileSystemItem.VideoFile>() }

      PullRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        listState = listState,
        modifier = modifier.fillMaxSize(),
      ) {
        Box(
          modifier = Modifier.fillMaxSize(),
        ) {
          if (isGridMode) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
              val spansInfo =
                calculateResponsiveGridSpans(
                  maxWidth = maxWidth,
                  isGridMode = true,
                )

              LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(spansInfo.spans),
                modifier = Modifier.fillMaxSize(),
                contentPadding =
                  PaddingValues(
                    start = 8.dp,
                    end = 8.dp,
                    top = 4.dp,
                    bottom = navigationBarHeight,
                  ),
                horizontalArrangement = Arrangement.spacedBy(MediaSelectionGridGap),
                verticalArrangement = Arrangement.spacedBy(MediaSelectionGridGap),
              ) {
                // Breadcrumb navigation (if not at root)
                if (!isAtRoot && breadcrumbs.isNotEmpty()) {
                  item(span = { GridItemSpan(maxLineSpan) }) {
                    app.gyrolet.mpvrx.ui.browser.filesystem.BreadcrumbNavigation(
                      breadcrumbs = breadcrumbs,
                      onBreadcrumbClick = onBreadcrumbClick,
                    )
                  }
                }

                // Folders first
                items(
                  count = folderItems.size,
                  key = { index -> folderItems[index].path },
                  contentType = { "folder_item" },
                  span = { GridItemSpan(spansInfo.folderSpan) },
                ) { index ->
                  val folder = folderItems[index]
                  val archiveFolder = ZipArchiveMedia.isBrowserPath(folder.path)
                  val folderModel =
                    app.gyrolet.mpvrx.domain.media.model.VideoFolder(
                      bucketId = folder.path,
                      name = folder.name,
                      path = ZipArchiveMedia.displayPath(folder.path) ?: folder.path,
                      videoCount = folder.videoCount,
                      totalSize = folder.totalSize,
                      totalDuration = folder.totalDuration,
                      lastModified = folder.lastModified / 1000,
                      isHidden = folder.isHidden,
                    )

                  FolderCard(
                    folder = folderModel,
                    isSelected = selectionManager.isSelected(folder),
                    selectionNeighbors =
                      mediaSelectionNeighbors(
                        index,
                        folderItems.size,
                        (
                          spansInfo.spans /
                            spansInfo.folderSpan
                        ).coerceAtLeast(1),
                      ) { neighbor ->
                        selectionManager.isSelected(folderItems[neighbor])
                      },
                    isRecentlyPlayed = false,
                    onClick = { onFolderClick(folder) },
                    onLongClick = if (archiveFolder) null else ({ onFolderLongClick(folder) }),
                    uiConfig = folderCardUiConfig,
                    onThumbClick =
                      if (tapThumbnailToSelect && !archiveFolder) {
                        { selectionManager.toggleFromUser(folder) }
                      } else {
                        { onFolderClick(folder) }
                      },
                    customIcon =
                      if (ZipArchiveMedia.isArchiveRoot(
                          folder.path,
                        )
                      ) {
                        Icons.RoundedFilled.FolderZip
                      } else {
                        null
                      },
                    newVideoCount = folder.newCount,
                    isGridMode = true,
                    allowThumbnailGeneration = archiveFolder && isOpenedFolder,
                  )
                }

                // Videos second
                items(
                  count = videoItems.size,
                  key = { index -> "${videoItems[index].video.id}_${videoItems[index].video.path}" },
                  contentType = { "video_item" },
                  span = { GridItemSpan(spansInfo.videoSpan) },
                ) { index ->
                  val videoFile = videoItems[index]
                  val archiveEntry = ZipArchiveMedia.isPlaybackUri(videoFile.video.uri.toString())
                  VideoCard(
                    video = videoFile.video,
                    progressPercentage = videoFilesWithPlayback[videoFile.video.id],
                    isRecentlyPlayed = RecentlyPlayedOps.matchesVideoPath(recentlyPlayedFilePath, videoFile.video),
                    isSelected = selectionManager.isSelected(videoFile),
                    selectionNeighbors =
                      mediaSelectionNeighbors(
                        index,
                        videoItems.size,
                        (
                          spansInfo.spans /
                            spansInfo.videoSpan
                        ).coerceAtLeast(1),
                      ) { neighbor ->
                        selectionManager.isSelected(videoItems[neighbor])
                      },
                    onClick = { onVideoClick(videoFile) },
                    onLongClick = if (archiveEntry) null else ({ onVideoLongClick(videoFile) }),
                    onThumbClick =
                      if (tapThumbnailToSelect && !archiveEntry) {
                        { selectionManager.toggleFromUser(videoFile) }
                      } else {
                        { onVideoClick(videoFile) }
                      },
                    isOldAndUnplayed = newVideoIds.contains(videoFile.video.id),
                    isWatched = watchedVideoIds.contains(videoFile.video.id),
                    isPinned = videoFile.video.path in pinnedVideoPaths,
                    isGridMode = true,
                    showSubtitleIndicator = showSubtitleIndicator,
                    overrideShowSizeChip = null,
                    overrideShowResolutionChip = null,
                    useFolderNameStyle = false,
                    allowThumbnailGeneration = isOpenedFolder,
                    uiConfig = videoCardUiConfig,
                  )
                }
              }

              if (hasEnoughItems && scrollbarAlpha > 0.01f) {
                val scrollbarLabels =
                  remember(folderItems, videoItems, isAtRoot, breadcrumbs) {
                    buildList<String?> {
                      if (!isAtRoot && breadcrumbs.isNotEmpty()) add(null)
                      folderItems.forEach { add(it.name) }
                      videoItems.forEach { add(it.video.displayName) }
                    }
                  }

                ExpressiveScrollBar(
                  gridState = gridState,
                  dragLabelProvider = { index ->
                    fastScrollGlyph(scrollbarLabels.getOrNull(index))
                  },
                  modifier =
                    Modifier
                      .align(Alignment.CenterEnd)
                      .padding(end = 2.dp, top = 6.dp, bottom = navigationBarHeight + 6.dp)
                      .graphicsLayer { alpha = scrollbarAlpha },
                )
              }
            }
          } else {
            LazyColumn(
              state = listState,
              modifier = Modifier.fillMaxSize(),
              verticalArrangement = Arrangement.spacedBy(MediaSelectionListGap),
              contentPadding =
                PaddingValues(
                  start = 8.dp,
                  end = 8.dp,
                  top = 4.dp,
                  bottom = navigationBarHeight,
                ),
            ) {
              // Breadcrumb navigation (if not at root)
              if (!isAtRoot && breadcrumbs.isNotEmpty()) {
                item {
                  app.gyrolet.mpvrx.ui.browser.filesystem.BreadcrumbNavigation(
                    breadcrumbs = breadcrumbs,
                    onBreadcrumbClick = onBreadcrumbClick,
                  )
                }
              }

              // Folders first
              items(
                count = folderItems.size,
                key = { index -> folderItems[index].path },
                contentType = { "folder_item" },
              ) { index ->
                val folder = folderItems[index]
                val archiveFolder = ZipArchiveMedia.isBrowserPath(folder.path)
                val folderModel =
                  app.gyrolet.mpvrx.domain.media.model.VideoFolder(
                    bucketId = folder.path,
                    name = folder.name,
                    path = ZipArchiveMedia.displayPath(folder.path) ?: folder.path,
                    videoCount = folder.videoCount,
                    totalSize = folder.totalSize,
                    totalDuration = folder.totalDuration,
                    lastModified = folder.lastModified / 1000,
                    isHidden = folder.isHidden,
                  )

                FolderCard(
                  folder = folderModel,
                  isSelected = selectionManager.isSelected(folder),
                  selectionNeighbors =
                    mediaSelectionNeighbors(index, folderItems.size, 1) { neighbor ->
                      selectionManager.isSelected(folderItems[neighbor])
                    },
                  isRecentlyPlayed = false,
                  onClick = { onFolderClick(folder) },
                  onLongClick = if (archiveFolder) null else ({ onFolderLongClick(folder) }),
                  uiConfig = folderCardUiConfig,
                  onThumbClick =
                    if (tapThumbnailToSelect && !archiveFolder) {
                      { selectionManager.toggleFromUser(folder) }
                    } else {
                      { onFolderClick(folder) }
                    },
                  newVideoCount = folder.newCount,
                  isGridMode = false,
                  allowThumbnailGeneration = archiveFolder && isOpenedFolder,
                  customIcon = if (ZipArchiveMedia.isArchiveRoot(folder.path)) Icons.RoundedFilled.FolderZip else null,
                  onSwipeAction =
                    swipeActions.folder.takeUnless {
                      archiveFolder ||
                        selectionManager.isInSelectionMode ||
                        isInSelectionMode
                    },
                )
              }

              // Videos second
              items(
                count = videoItems.size,
                key = { index -> "${videoItems[index].video.id}_${videoItems[index].video.path}" },
                contentType = { "video_item" },
              ) { index ->
                val videoFile = videoItems[index]
                val archiveEntry = ZipArchiveMedia.isPlaybackUri(videoFile.video.uri.toString())
                VideoCard(
                  video = videoFile.video,
                  progressPercentage = videoFilesWithPlayback[videoFile.video.id],
                  isRecentlyPlayed = RecentlyPlayedOps.matchesVideoPath(recentlyPlayedFilePath, videoFile.video),
                  isSelected = selectionManager.isSelected(videoFile),
                  selectionNeighbors =
                    mediaSelectionNeighbors(index, videoItems.size, 1) { neighbor ->
                      selectionManager.isSelected(videoItems[neighbor])
                    },
                  onClick = { onVideoClick(videoFile) },
                  onLongClick = if (archiveEntry) null else ({ onVideoLongClick(videoFile) }),
                  onThumbClick =
                    if (tapThumbnailToSelect && !archiveEntry) {
                      { selectionManager.toggleFromUser(videoFile) }
                    } else {
                      { onVideoClick(videoFile) }
                    },
                  isOldAndUnplayed = newVideoIds.contains(videoFile.video.id),
                  isWatched = watchedVideoIds.contains(videoFile.video.id),
                  isPinned = videoFile.video.path in pinnedVideoPaths,
                  isGridMode = false,
                  onSwipeAction =
                    swipeActions.video.takeUnless {
                      archiveEntry ||
                        selectionManager.isInSelectionMode ||
                        isInSelectionMode
                    },
                  showSubtitleIndicator = showSubtitleIndicator,
                  overrideShowSizeChip = null,
                  overrideShowResolutionChip = null,
                  useFolderNameStyle = false,
                  allowThumbnailGeneration = isOpenedFolder,
                  uiConfig = videoCardUiConfig,
                  thumbnailWidthPx = if (videoFile.video.isAudio) audioCoverArtSizePx else null,
                  thumbnailHeightPx = if (videoFile.video.isAudio) audioCoverArtSizePx else null,
                )
              }
            }

            if (hasEnoughItems && scrollbarAlpha > 0.01f) {
              val scrollbarLabels =
                remember(items, isAtRoot, breadcrumbs) {
                  buildList<String?> {
                    if (!isAtRoot && breadcrumbs.isNotEmpty()) add(null)
                    items.filterIsInstance<FileSystemItem.Folder>().forEach { add(it.name) }
                    items.filterIsInstance<FileSystemItem.VideoFile>().forEach { add(it.video.displayName) }
                  }
                }

              ExpressiveScrollBar(
                listState = listState,
                dragLabelProvider = { index ->
                  fastScrollGlyph(scrollbarLabels.getOrNull(index))
                },
                modifier =
                  Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 2.dp, top = 6.dp, bottom = navigationBarHeight + 6.dp)
                    .graphicsLayer { alpha = scrollbarAlpha },
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun FileSystemSearchContent(
  listState: LazyListState,
  gridState: LazyGridState,
  searchQuery: String,
  searchResults: List<FileSystemItem>,
  isLoading: Boolean,
  videoFilesWithPlayback: Map<Long, Float>,
  recentlyPlayedFilePath: String?,
  newVideoIds: Set<Long>,
  showSubtitleIndicator: Boolean,
  isAtRoot: Boolean,
  navigationBarHeight: Dp,
  isFabVisible: androidx.compose.runtime.MutableState<Boolean>, // Add FAB visibility state
  onVideoClick: (app.gyrolet.mpvrx.domain.media.model.Video) -> Unit,
  onFolderClick: (FileSystemItem.Folder) -> Unit,
  onChanged: () -> Unit,
  modifier: Modifier = Modifier,
  archiveMode: Boolean = false,
) {
  val swipeActions = rememberVideoSwipeActions(onChanged = onChanged)
  val swipePlaybackInfo =
    rememberSwipePlaybackInfo(
      searchResults.filterIsInstance<FileSystemItem.VideoFile>().map { it.video },
    )
  val gesturePreferences = koinInject<GesturePreferences>()
  val browserPreferences = koinInject<BrowserPreferences>()
  val appearancePreferences = koinInject<AppearancePreferences>()
  val musicCoverArtSize by browserPreferences.musicCoverArtSize.collectAsState()
  val audioCoverArtSizePx = with(LocalDensity.current) { musicCoverArtSize.dp.roundToPx() }
  val tapThumbnailToSelect by gesturePreferences.tapThumbnailToSelect.collectAsState()
  val showVideoThumbnails by browserPreferences.showVideoThumbnails.collectAsState()
  val showSizeChip by browserPreferences.showSizeChip.collectAsState()
  val showResolutionChip by browserPreferences.showResolutionChip.collectAsState()
  val showFramerateInResolution by browserPreferences.showFramerateInResolution.collectAsState()
  val showProgressBar by browserPreferences.showProgressBar.collectAsState()
  val grayscaleWatchedThumbnails by browserPreferences.grayscaleWatchedThumbnails.collectAsState()
  val showDateChip by browserPreferences.showDateChip.collectAsState()
  val showCodecSupportIndicator by browserPreferences.showCodecSupportIndicator.collectAsState()
  val unlimitedNameLines by appearancePreferences.unlimitedNameLines.collectAsState()
  val showUnplayedOldVideoLabel by appearancePreferences.showUnplayedOldVideoLabel.collectAsState()
  val unplayedOldVideoDays by appearancePreferences.unplayedOldVideoDays.collectAsState()
  val showExtensionField by browserPreferences.showExtensionField.collectAsState()
  val showDurationField by browserPreferences.showDurationField.collectAsState()
  val centerGridTitles by browserPreferences.centerGridTitles.collectAsState()
  val thumbnailGenerator by browserPreferences.thumbnailGenerator.collectAsState()
  val swipeLeft by browserPreferences.videoSwipeLeft.collectAsState()
  val swipeRight by browserPreferences.videoSwipeRight.collectAsState()
  val videoCardUiConfig =
    remember(
      unlimitedNameLines,
      showVideoThumbnails,
      showSizeChip,
      showResolutionChip,
      showFramerateInResolution,
      showProgressBar,
      grayscaleWatchedThumbnails,
      showDateChip,
      showUnplayedOldVideoLabel,
      unplayedOldVideoDays,
      showExtensionField,
      showDurationField,
      centerGridTitles,
      showCodecSupportIndicator,
      thumbnailGenerator,
      swipeLeft,
      swipeRight,
      archiveMode,
    ) {
      VideoCardUiConfig(
        unlimitedNameLines = unlimitedNameLines,
        showThumbnails = showVideoThumbnails,
        showSizeChip = showSizeChip,
        showResolutionChip = showResolutionChip && !archiveMode,
        showFramerateInResolution = showFramerateInResolution && !archiveMode,
        showCodecSupportIndicator = showCodecSupportIndicator && !archiveMode,
        showProgressBar = showProgressBar,
        grayscaleWatchedThumbnails = grayscaleWatchedThumbnails,
        showDateChip = showDateChip,
        showUnplayedOldVideoLabel = showUnplayedOldVideoLabel,
        unplayedOldVideoDays = unplayedOldVideoDays,
        showExtensionField = showExtensionField,
        showDurationField = showDurationField && !archiveMode,
        centerGridTitles = centerGridTitles,
        thumbnailGenerator = thumbnailGenerator,
        swipeLeft = swipeLeft,
        swipeRight = swipeRight,
      )
    }

  // ZIP entries support thumbnails, but folder totals have no probed duration.
  val baseFolderCardUiConfig = rememberFolderCardUiConfig()
  val folderCardUiConfig =
    remember(baseFolderCardUiConfig, archiveMode) {
      if (archiveMode) {
        baseFolderCardUiConfig.copy(showTotalDurationChip = false)
      } else {
        baseFolderCardUiConfig
      }
    }

  val mediaLayoutMode by browserPreferences.mediaLayoutMode.collectAsState()
  val isGridMode = mediaLayoutMode == app.gyrolet.mpvrx.preferences.MediaLayoutMode.GRID
  val searchFolders =
    remember(searchResults) {
      searchResults.filterIsInstance<FileSystemItem.Folder>().distinctBy { it.path }
    }
  val searchVideos =
    remember(searchResults) {
      searchResults.filterIsInstance<FileSystemItem.VideoFile>().distinctBy { it.video.id }
    }
  val scrollbarLabels =
    remember(searchFolders, searchVideos) {
      buildList<String?> {
        searchFolders.forEach { add(it.name) }
        searchVideos.forEach { add(it.video.displayName) }
      }
    }

  // Keep high-frequency scroll reads out of composition in large search result sets.
  // On TV the FAB stays put: every D-pad step scrolls the list, and a hidden FAB still takes focus.
  val isTelevision = isTelevision()
  LaunchedEffect(isGridMode, listState, gridState, isTelevision) {
    if (isTelevision) {
      isFabVisible.value = true
      return@LaunchedEffect
    }
    var previousIndex = if (isGridMode) gridState.firstVisibleItemIndex else listState.firstVisibleItemIndex
    var previousOffset =
      if (isGridMode) gridState.firstVisibleItemScrollOffset else listState.firstVisibleItemScrollOffset

    snapshotFlow {
      if (isGridMode) {
        gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
      } else {
        listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
      }
    }.distinctUntilChanged()
      .collect { (currentIndex, currentOffset) ->
        if (currentIndex == 0 && currentOffset == 0) {
          isFabVisible.value = true
        } else {
          val isScrollingDown =
            if (currentIndex != previousIndex) {
              currentIndex > previousIndex
            } else {
              currentOffset > previousOffset
            }
          isFabVisible.value = !isScrollingDown
        }
        previousIndex = currentIndex
        previousOffset = currentOffset
      }
  }

  Box(modifier = modifier.fillMaxSize()) {
    when {
      isLoading -> {
        Box(
          modifier =
            Modifier
              .fillMaxSize()
              .padding(bottom = 80.dp),
          // Account for bottom navigation bar
          contentAlignment = Alignment.Center,
        ) {
          Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
          ) {
            CircularProgressIndicator(
              modifier = Modifier.size(48.dp),
              color = MaterialTheme.colorScheme.primary,
            )
            Text(
              text = if (isAtRoot) "Searching all storage volumes..." else "Searching...",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }

      searchResults.isEmpty() && searchQuery.isNotBlank() -> {
        Box(
          modifier = Modifier.fillMaxSize(),
          contentAlignment = Alignment.Center,
        ) {
          EmptyState(
            icon = Icons.RoundedFilled.Search,
            title = stringResource(R.string.ui_no_results_found),
            message = "No files or folders match \"$searchQuery\"",
          )
        }
      }

      else -> {
        Box(
          modifier = Modifier.fillMaxSize(),
        ) {
          if (isGridMode) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
              val spansInfo =
                calculateResponsiveGridSpans(
                  maxWidth = maxWidth,
                  isGridMode = true,
                )

              LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(spansInfo.spans),
                modifier = Modifier.fillMaxSize(),
                contentPadding =
                  PaddingValues(
                    start = 8.dp,
                    end = 8.dp,
                    top = 12.dp,
                    bottom = navigationBarHeight,
                  ),
                horizontalArrangement = Arrangement.spacedBy(MediaSelectionGridGap),
                verticalArrangement = Arrangement.spacedBy(MediaSelectionGridGap),
              ) {
                // Folders first
                items(
                  items = searchFolders,
                  key = { "search_folder_${it.path}" },
                  contentType = { "folder_item" },
                  span = { GridItemSpan(spansInfo.folderSpan) },
                ) { folder ->
                  val archiveFolder = ZipArchiveMedia.isBrowserPath(folder.path)
                  val folderModel =
                    app.gyrolet.mpvrx.domain.media.model.VideoFolder(
                      bucketId = folder.path,
                      name = folder.name,
                      path = ZipArchiveMedia.displayPath(folder.path) ?: folder.path,
                      videoCount = folder.videoCount,
                      totalSize = folder.totalSize,
                      totalDuration = folder.totalDuration,
                      lastModified = folder.lastModified / 1000,
                      isHidden = folder.isHidden,
                    )

                  FolderCard(
                    folder = folderModel,
                    isSelected = false,
                    isRecentlyPlayed = false,
                    onClick = { onFolderClick(folder) },
                    onLongClick = null,
                    onThumbClick = { onFolderClick(folder) },
                    newVideoCount = folder.newCount,
                    isGridMode = true,
                    uiConfig = folderCardUiConfig,
                    customIcon =
                      if (ZipArchiveMedia.isArchiveRoot(
                          folder.path,
                        )
                      ) {
                        Icons.RoundedFilled.FolderZip
                      } else {
                        null
                      },
                  )
                }

                // Videos second
                items(
                  items = searchVideos,
                  key = { "search_video_${it.video.id}_${it.video.path}" },
                  contentType = { "video_item" },
                  span = { GridItemSpan(spansInfo.videoSpan) },
                ) { videoFile ->
                  VideoCard(
                    video = videoFile.video,
                    progressPercentage =
                      videoFilesWithPlayback[videoFile.video.id]
                        ?: swipePlaybackInfo[videoFile.video.path]?.progressPercentage,
                    isRecentlyPlayed = RecentlyPlayedOps.matchesVideoPath(recentlyPlayedFilePath, videoFile.video),
                    isSelected = false,
                    onClick = { onVideoClick(videoFile.video) },
                    onLongClick = null,
                    onThumbClick = { onVideoClick(videoFile.video) },
                    isOldAndUnplayed = swipePlaybackInfo[videoFile.video.path]?.isOldAndUnplayed == true,
                    isWatched = swipePlaybackInfo[videoFile.video.path]?.isWatched == true,
                    isGridMode = true,
                    showSubtitleIndicator = showSubtitleIndicator,
                    overrideShowSizeChip = null,
                    overrideShowResolutionChip = null,
                    useFolderNameStyle = false,
                    uiConfig = videoCardUiConfig,
                  )
                }
              }

              if (scrollbarLabels.size > 20) {
                ExpressiveScrollBar(
                  gridState = gridState,
                  dragLabelProvider = { index ->
                    fastScrollGlyph(scrollbarLabels.getOrNull(index))
                  },
                  modifier =
                    Modifier
                      .align(Alignment.CenterEnd)
                      .padding(end = 2.dp, top = 6.dp, bottom = navigationBarHeight + 6.dp),
                )
              }
            }
          } else {
            // Content extends full height for transparency
            LazyColumn(
              state = listState,
              modifier = Modifier.fillMaxSize(),
              verticalArrangement = Arrangement.spacedBy(MediaSelectionListGap),
              contentPadding =
                PaddingValues(
                  start = 8.dp,
                  end = 8.dp,
                  top = 12.dp,
                  bottom = navigationBarHeight,
                ),
            ) {
              // Folders first
              items(
                items = searchFolders,
                key = { "search_folder_${it.path}" },
                contentType = { "folder_item" },
              ) { folder ->
                val archiveFolder = ZipArchiveMedia.isBrowserPath(folder.path)
                val folderModel =
                  app.gyrolet.mpvrx.domain.media.model.VideoFolder(
                    bucketId = folder.path,
                    name = folder.name,
                    path = ZipArchiveMedia.displayPath(folder.path) ?: folder.path,
                    videoCount = folder.videoCount,
                    totalSize = folder.totalSize,
                    totalDuration = folder.totalDuration,
                    lastModified = folder.lastModified / 1000,
                    isHidden = folder.isHidden,
                  )

                FolderCard(
                  folder = folderModel,
                  isSelected = false,
                  isRecentlyPlayed = false,
                  onClick = { onFolderClick(folder) },
                  onLongClick = null,
                  onThumbClick = { onFolderClick(folder) },
                  newVideoCount = folder.newCount,
                  isGridMode = false,
                  uiConfig = folderCardUiConfig,
                  customIcon = if (ZipArchiveMedia.isArchiveRoot(folder.path)) Icons.RoundedFilled.FolderZip else null,
                  onSwipeAction = swipeActions.folder.takeUnless { archiveFolder },
                )
              }

              // Videos second
              items(
                items = searchVideos,
                key = { "search_video_${it.video.id}_${it.video.path}" },
                contentType = { "video_item" },
              ) { videoFile ->
                val archiveEntry = ZipArchiveMedia.isPlaybackUri(videoFile.video.uri.toString())
                VideoCard(
                  video = videoFile.video,
                  progressPercentage =
                    videoFilesWithPlayback[videoFile.video.id]
                      ?: swipePlaybackInfo[videoFile.video.path]?.progressPercentage,
                  isRecentlyPlayed = RecentlyPlayedOps.matchesVideoPath(recentlyPlayedFilePath, videoFile.video),
                  isSelected = false,
                  onClick = { onVideoClick(videoFile.video) },
                  onLongClick = null,
                  onThumbClick = { onVideoClick(videoFile.video) },
                  isOldAndUnplayed = swipePlaybackInfo[videoFile.video.path]?.isOldAndUnplayed == true,
                  isGridMode = false,
                  isWatched = swipePlaybackInfo[videoFile.video.path]?.isWatched == true,
                  onSwipeAction = swipeActions.video.takeUnless { archiveEntry },
                  showSubtitleIndicator = showSubtitleIndicator,
                  overrideShowSizeChip = null,
                  overrideShowResolutionChip = null,
                  useFolderNameStyle = false,
                  uiConfig = videoCardUiConfig,
                  thumbnailWidthPx = if (videoFile.video.isAudio) audioCoverArtSizePx else null,
                  thumbnailHeightPx = if (videoFile.video.isAudio) audioCoverArtSizePx else null,
                )
              }
            }

            if (scrollbarLabels.size > 20) {
              ExpressiveScrollBar(
                listState = listState,
                dragLabelProvider = { index ->
                  fastScrollGlyph(scrollbarLabels.getOrNull(index))
                },
                modifier =
                  Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 2.dp, top = 6.dp, bottom = navigationBarHeight + 6.dp),
              )
            }
          }
        }
      }
    }
  }
}
