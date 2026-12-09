/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.ui.browser.medialibrary

import android.content.Intent
import android.os.Environment
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.gyrolet.mpvrx.R
import app.gyrolet.mpvrx.database.repository.SecureFolderRepository
import app.gyrolet.mpvrx.domain.media.model.Video
import app.gyrolet.mpvrx.preferences.BrowserPreferences
import app.gyrolet.mpvrx.preferences.MediaLibraryType
import app.gyrolet.mpvrx.preferences.PlayerPreferences
import app.gyrolet.mpvrx.preferences.SecureFolderPreferences
import app.gyrolet.mpvrx.preferences.preference.collectAsState
import app.gyrolet.mpvrx.presentation.components.captureLiquidGlassBackdrop
import app.gyrolet.mpvrx.ui.browser.LocalNavigationBarHeight
import app.gyrolet.mpvrx.ui.browser.MainScreen
import app.gyrolet.mpvrx.ui.browser.components.BrowserBottomBar
import app.gyrolet.mpvrx.ui.browser.components.BrowserTopBar
import app.gyrolet.mpvrx.ui.browser.components.rememberBrowserBottomBarBackdrop
import app.gyrolet.mpvrx.ui.browser.dialogs.AddToPlaylistDialog
import app.gyrolet.mpvrx.ui.browser.dialogs.DeleteConfirmationDialog
import app.gyrolet.mpvrx.ui.browser.dialogs.FileOperationProgressDialog
import app.gyrolet.mpvrx.ui.browser.dialogs.FolderPickerDialog
import app.gyrolet.mpvrx.ui.browser.dialogs.FolderTransfer
import app.gyrolet.mpvrx.ui.browser.dialogs.RenameDialog
import app.gyrolet.mpvrx.ui.browser.dialogs.VideoCompressorOverlay
import app.gyrolet.mpvrx.ui.browser.dialogs.VideoSortDialog
import app.gyrolet.mpvrx.ui.browser.dialogs.rememberBrowserSortDialogOpen
import app.gyrolet.mpvrx.ui.browser.dialogs.rememberSelectionInfoAction
import app.gyrolet.mpvrx.ui.browser.dialogs.toPlaylistCandidates
import app.gyrolet.mpvrx.ui.browser.fab.FabPlacement
import app.gyrolet.mpvrx.ui.browser.fab.FabScrollHelper
import app.gyrolet.mpvrx.ui.browser.playlist.ALL_VIDEOS_PLAYLIST_ID
import app.gyrolet.mpvrx.ui.browser.selection.rememberSelectionManager
import app.gyrolet.mpvrx.ui.browser.states.EmptyState
import app.gyrolet.mpvrx.ui.browser.videolist.VideoListContent
import app.gyrolet.mpvrx.ui.browser.videolist.VideoWithPlaybackInfo
import app.gyrolet.mpvrx.ui.components.InlineSearchBar
import app.gyrolet.mpvrx.ui.components.themedSegmentedButtonColors
import app.gyrolet.mpvrx.ui.icons.Icon
import app.gyrolet.mpvrx.ui.icons.Icons
import app.gyrolet.mpvrx.ui.player.ContainerGeometryProbe
import app.gyrolet.mpvrx.ui.player.PlaybackIdentity
import app.gyrolet.mpvrx.ui.player.PlaybackItem
import app.gyrolet.mpvrx.ui.player.PlayerActivity
import app.gyrolet.mpvrx.ui.player.PreparedPlaybackLaunchStore
import app.gyrolet.mpvrx.ui.securefolder.SecureFolderGateScreen
import app.gyrolet.mpvrx.ui.theme.AppMotion
import app.gyrolet.mpvrx.ui.tv.focusableWhen
import app.gyrolet.mpvrx.ui.utils.LocalBackStack
import app.gyrolet.mpvrx.ui.utils.navigateTo
import app.gyrolet.mpvrx.utils.history.RecentlyPlayedOps
import app.gyrolet.mpvrx.utils.media.CopyPasteOps
import app.gyrolet.mpvrx.utils.media.MediaUtils
import app.gyrolet.mpvrx.utils.media.OpenDocumentTreeContract
import app.gyrolet.mpvrx.utils.sort.SortUtils
import app.gyrolet.mpvrx.utils.storage.FileTypeUtils
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import java.io.File
import app.gyrolet.mpvrx.ui.components.AppToast as Toast
import app.gyrolet.mpvrx.ui.utils.NavigationBackHandler as BackHandler

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MediaLibraryContent(forceAudio: Boolean = false) {
  val context = LocalContext.current
  val coroutineScope = rememberCoroutineScope()
  val backstack = LocalBackStack.current
  val browserPreferences = koinInject<BrowserPreferences>()
  val appearancePreferences = koinInject<app.gyrolet.mpvrx.preferences.AppearancePreferences>()
  val showQuickPlayFab by appearancePreferences.showQuickPlayFab.collectAsState()
  val playerPreferences = koinInject<PlayerPreferences>()
  val navigationBarHeight = LocalNavigationBarHeight.current

  val viewModel: MediaLibraryViewModel =
    viewModel(
      factory = MediaLibraryViewModel.factory(context.applicationContext as android.app.Application),
    )
  val videos by viewModel.videos.collectAsState()
  val videosWithPlaybackInfo by viewModel.videosWithPlaybackInfo.collectAsState()
  val isLoading by viewModel.isLoading.collectAsState()

  val videoSortType by browserPreferences.videoSortType.collectAsState()
  val videoSortOrder by browserPreferences.videoSortOrder.collectAsState()
  val mediaLayoutMode by browserPreferences.mediaLayoutMode.collectAsState()
  val includeAudioBrowser by browserPreferences.includeAudioBrowser.collectAsState()
  val savedMediaType by browserPreferences.mediaLibraryType.collectAsState()
  val mediaType =
    if (forceAudio) {
      MediaLibraryType.Audio
    } else if (includeAudioBrowser) {
      savedMediaType
    } else {
      MediaLibraryType.Video
    }
  val musicCoverArtSize by browserPreferences.musicCoverArtSize.collectAsState()
  val sortedVideos =
    remember(videos, videoSortType, videoSortOrder) {
      SortUtils.sortVideos(videos, videoSortType, videoSortOrder)
    }
  val sortedVideosWithInfo =
    remember(sortedVideos, videosWithPlaybackInfo) {
      val infoById = videosWithPlaybackInfo.associateBy { it.video.path }
      sortedVideos.map { video ->
        infoById[video.path] ?: VideoWithPlaybackInfo(video)
      }
    }
  val mediaTypeVideosWithInfo =
    remember(sortedVideosWithInfo, mediaType) {
      sortedVideosWithInfo.filter { item ->
        item.video.isAudio == (mediaType == MediaLibraryType.Audio)
      }
    }

  var searchQuery by rememberSaveable { mutableStateOf("") }
  var isSearching by rememberSaveable { mutableStateOf(false) }
  val keyboardController = LocalSoftwareKeyboardController.current
  val focusRequester = remember { FocusRequester() }
  val filteredVideosWithInfo =
    remember(mediaTypeVideosWithInfo, isSearching, searchQuery) {
      if (isSearching && searchQuery.isNotBlank()) {
        mediaTypeVideosWithInfo.filter { item ->
          item.video.displayName.contains(searchQuery, ignoreCase = true) ||
            item.video.path.contains(searchQuery, ignoreCase = true)
        }
      } else {
        mediaTypeVideosWithInfo
      }
    }

  val listedVideos = remember(filteredVideosWithInfo) { filteredVideosWithInfo.map { it.video } }
  val lastPlayedPath = remember(listedVideos) { RecentlyPlayedOps.observeLastPlayedVideoPath(flowOf(listedVideos)) }
  val recentlyPlayedFilePath by lastPlayedPath.collectAsStateWithLifecycle(initialValue = null)

  val selectionManager =
    rememberSelectionManager(
      items = filteredVideosWithInfo.map { it.video },
      getId = { it.path.hashCode().toLong() },
      onDeleteItems = { items, _ -> viewModel.deleteVideos(items) },
      onRenameItem = { video, newName ->
        coroutineScope.launch { viewModel.renameVideo(video, newName) }
        Result.success(Unit)
      },
      onOperationComplete = { viewModel.refresh() },
    )
  val selectedVideos = selectionManager.getSelectedItems()
  val showSelectionInfo =
    rememberSelectionInfoAction(
      videos = { selectionManager.getSelectedItems() },
      onSingleOpened = { selectionManager.clear() },
    )
  val watchedVideoIds =
    remember(filteredVideosWithInfo) {
      filteredVideosWithInfo.filter(VideoWithPlaybackInfo::isWatched).mapTo(hashSetOf()) { it.video.id }
    }

  val isRefreshing = remember { mutableStateOf(false) }
  val sortDialogOpen = rememberBrowserSortDialogOpen(useHomeState = !forceAudio)
  val deleteDialogOpen = rememberSaveable { mutableStateOf(false) }
  val renameDialogOpen = rememberSaveable { mutableStateOf(false) }
  val addToPlaylistDialogOpen = rememberSaveable { mutableStateOf(false) }
  val isFabVisible = remember { mutableStateOf(true) }
  val isFabExpanded = remember { mutableStateOf(false) }
  val quickPlayFabDirect by appearancePreferences.quickPlayFabDirect.collectAsState()
  var showFloatingBottomBar by remember { mutableStateOf(false) }
  val animationDuration = 300
  val lastPlayRequestIndex = remember { mutableIntStateOf(-1) }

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

  val compressorDialogOpen = rememberSaveable { mutableStateOf(false) }
  val folderPickerOpen = rememberSaveable { mutableStateOf(false) }
  val operationType = remember { mutableStateOf<CopyPasteOps.OperationType?>(null) }
  val progressDialogOpen = rememberSaveable { mutableStateOf(false) }
  val operationProgress by CopyPasteOps.operationProgress.collectAsState()

  // Move-to-Secure-Folder state
  val secureFolderRepository = koinInject<SecureFolderRepository>()
  val secureFolderPreferences = koinInject<SecureFolderPreferences>()
  val moveToSecureConfirmOpen = rememberSaveable { mutableStateOf(false) }
  val moveToSecureProgressOpen = rememberSaveable { mutableStateOf(false) }
  val secureFolderProgress by secureFolderRepository.progress.collectAsState()

  fun moveSelectedToSecureFolder() {
    val selectedVideos = selectionManager.getSelectedItems()
    if (selectedVideos.isEmpty()) return
    moveToSecureProgressOpen.value = true
    coroutineScope.launch {
      val result = secureFolderRepository.moveIn(context, selectedVideos)
      moveToSecureProgressOpen.value = false
      if (result.isSuccess) selectionManager.clear()
      viewModel.refresh()
      result
        .onSuccess { batch ->
          val message =
            if (batch.failedIds.isEmpty()) {
              context.getString(R.string.secure_folder_moved_success, batch.succeededIds.size)
            } else {
              context.getString(R.string.secure_folder_moved_partial, batch.succeededIds.size, batch.failedIds.size)
            }
          Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }.onFailure { error ->
          Toast.error(
            context,
            context.getString(
              R.string.secure_folder_move_failed_details,
              error.localizedMessage ?: context.getString(R.string.generic_unknown_error),
            ),
          )
        }
    }
  }
  val treePickerLauncher =
    rememberLauncherForActivityResult(OpenDocumentTreeContract()) { uri ->
      if (uri == null) {
        return@rememberLauncherForActivityResult
      }
      val selectedVideos = selectionManager.getSelectedItems()
      if (selectedVideos.isEmpty()) {
        return@rememberLauncherForActivityResult
      }

      val _ =
        runCatching {
          context.contentResolver.takePersistableUriPermission(
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
          )
        }

      when {
        operationType.value != null -> {
          progressDialogOpen.value = true
          coroutineScope.launch {
            when (operationType.value) {
              is CopyPasteOps.OperationType.Copy -> {
                CopyPasteOps.copyFilesToTreeUri(context, selectedVideos, uri)
              }

              is CopyPasteOps.OperationType.Move -> {
                CopyPasteOps.moveFilesToTreeUri(context, selectedVideos, uri)
              }

              else -> {}
            }
          }
        }
      }
    }

  LaunchedEffect(isSearching) {
    if (isSearching) {
      focusRequester.requestFocus()
      keyboardController?.show()
    }
  }

  LaunchedEffect(includeAudioBrowser, savedMediaType, forceAudio) {
    if (!forceAudio && !includeAudioBrowser && savedMediaType != MediaLibraryType.Video) {
      browserPreferences.mediaLibraryType.set(MediaLibraryType.Video)
    }
  }

  LaunchedEffect(selectionManager.isInSelectionMode, mediaType) {
    showFloatingBottomBar = selectionManager.isInSelectionMode
  }
  app.gyrolet.mpvrx.ui.browser.NavigationBarSelectionEffect(
    inSelectionMode = selectionManager.isInSelectionMode,
    onlyVideos = mediaType == MediaLibraryType.Video,
  )

  fun playFromMediaLibrary(video: Video) {
    if (!playerPreferences.shouldBuildAutomaticQueue(video.isAudio) || mediaTypeVideosWithInfo.size <= 1) {
      MediaUtils.playFile(video, context, "media_library")
      return
    }

    val playlistVideos = mediaTypeVideosWithInfo.map { it.video }
    val index = playlistVideos.indexOfFirst { it.path == video.path }.coerceAtLeast(0)
    lastPlayRequestIndex.intValue = index

    val queueItems =
      playlistVideos.map { item ->
        PlaybackItem.fromUri(
          uri = item.uri.toString(),
          stableId =
            if (app.gyrolet.mpvrx.BuildConfig.SCOPED_STORAGE_ONLY && item.uri.scheme == "content") {
              app.gyrolet.mpvrx.ui.browser.videolist
                .videoPlaybackIdentifiers(item)
                .first()
            } else {
              PlaybackIdentity.forLocalPath(item.path)
            },
          title = item.displayName,
          mimeType = item.mimeType,
          durationSeconds = (item.duration / 1000L).toInt().takeIf { it > 0 },
          videoWidth = item.width,
          videoHeight = item.height,
        )
      }
    val isAudio = mediaType == MediaLibraryType.Audio || video.isAudio
    if (MediaUtils.shouldPlayInMiniPlayerOnly(isAudio)) {
      MediaUtils.playInMiniPlayer(context, queueItems, index)
      return
    }

    val launchToken =
      PreparedPlaybackLaunchStore.stage(
        items = queueItems,
        currentIndex = index,
        isExplicitQueue = true,
      )

    val intent =
      android.content.Intent(android.content.Intent.ACTION_VIEW, video.uri).apply {
        setClass(context, PlayerActivity::class.java)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        putExtra("internal_launch", true)
        putExtra(PlayerActivity.EXTRA_PREPARED_PLAYBACK_QUEUE, true)
        putExtra(PlayerActivity.EXTRA_PREPARED_PLAYBACK_TOKEN, launchToken)
        putExtra("playlist_id", ALL_VIDEOS_PLAYLIST_ID)
        putExtra("playlist_index", index)
        putExtra("launch_source", "media_library")
        putExtra("media_library_audio", mediaType == MediaLibraryType.Audio)
        putExtra("is_audio", video.isAudio)
        putExtra("title", video.displayName)
        putExtra("local_media_path", video.path)
        putExtra(PlayerActivity.EXTRA_VIDEO_WIDTH, video.width)
        putExtra(PlayerActivity.EXTRA_VIDEO_HEIGHT, video.height)
        putExtra(PlayerActivity.EXTRA_VIDEO_ROTATION, video.rotation)
      }
    ContainerGeometryProbe.prefetch(video.path, video.width, video.height, video.rotation, isAudio)
    app.gyrolet.mpvrx.utils.media.MediaUtils
      .startPlayer(context, intent)
  }

  BackHandler(
    enabled =
      selectionManager.isInSelectionMode || isSearching || (isFabExpanded.value && !quickPlayFabDirect),
  ) {
    when {
      isFabExpanded.value && !quickPlayFabDirect -> isFabExpanded.value = false
      selectionManager.isInSelectionMode -> selectionManager.clear()
      isSearching -> {
        isSearching = false
        searchQuery = ""
      }
    }
  }

  val bottomBarBackdrop = rememberBrowserBottomBarBackdrop()

  Box(modifier = Modifier.fillMaxSize()) {
    Scaffold(
      contentWindowInsets = FabPlacement.scaffoldInsets(),
      modifier = Modifier.captureLiquidGlassBackdrop(bottomBarBackdrop),
      containerColor =
        app.gyrolet.mpvrx.ui.theme
          .wallpaperAwareBackgroundColor(),
      topBar = {
        if (isSearching) {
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
                if (mediaType ==
                  MediaLibraryType.Audio
                ) {
                  androidx.compose.ui.res
                    .stringResource(app.gyrolet.mpvrx.R.string.ui_search_audio)
                } else {
                  androidx.compose.ui.res
                    .stringResource(app.gyrolet.mpvrx.R.string.ui_search_videos)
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
          )
        } else {
          BrowserTopBar(
            title =
              if (forceAudio) {
                androidx.compose.ui.res
                  .stringResource(app.gyrolet.mpvrx.R.string.ui_music)
              } else {
                androidx.compose.ui.res
                  .stringResource(app.gyrolet.mpvrx.R.string.pref_media_library_section)
              },
            isInSelectionMode = selectionManager.isInSelectionMode,
            selectedCount = selectionManager.selectedCount,
            totalCount = filteredVideosWithInfo.size,
            onBackClick = null,
            onCancelSelection = { selectionManager.clear() },
            onSortClick = { sortDialogOpen.value = true },
            onSearchClick = { isSearching = true },
            onSettingsClick = {
              backstack.navigateTo(app.gyrolet.mpvrx.ui.preferences.PreferencesScreen)
            },
            onTitleDoubleTap = { backstack.navigateTo(SecureFolderGateScreen) },
            onTitleLongPress = { backstack.navigateTo(SecureFolderGateScreen) },
            isSingleSelection = selectionManager.isSingleSelection,
            onInfoClick = showSelectionInfo,
            onShareClick = { selectionManager.shareSelected() },
            onPlayClick = { selectionManager.playSelected() },
            onSelectAll = { selectionManager.selectAll() },
            onInvertSelection = { selectionManager.invertSelection() },
            onDeselectAll = { selectionManager.clear() },
            onMoveToSecureClick = {
              if (!secureFolderPreferences.isPinSet()) {
                backstack.navigateTo(SecureFolderGateScreen)
              } else if (secureFolderPreferences.dontAskBeforeMove.get()) {
                moveSelectedToSecureFolder()
              } else {
                moveToSecureConfirmOpen.value = true
              }
            },
          )
        }
      },
      floatingActionButton = {
        val isFabShouldBeVisible =
          filteredVideosWithInfo.isNotEmpty() &&
            showQuickPlayFab &&
            !selectionManager.isInSelectionMode &&
            isFabVisible.value &&
            !MainScreen.getPermissionDeniedState()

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
                      val videos = filteredVideosWithInfo.map { it.video }
                      playFromMediaLibrary(RecentlyPlayedOps.lastPlayedOf(videos) ?: videos.first())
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
                filePicker.launch(
                  if (mediaType == MediaLibraryType.Audio) arrayOf("audio/*") else FileTypeUtils.videoPickerMimeTypes(),
                )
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
                  val videos = filteredVideosWithInfo.map { it.video }
                  playFromMediaLibrary(RecentlyPlayedOps.lastPlayedOf(videos) ?: videos.first())
                }
              },
              icon = { Icon(Icons.RoundedFilled.PlayArrow, contentDescription = null) },
              text = {
                Text(
                  text =
                    if (mediaType == MediaLibraryType.Audio) {
                      androidx.compose.ui.res
                        .stringResource(app.gyrolet.mpvrx.R.string.ui_play_recent_or_first_audio)
                    } else {
                      androidx.compose.ui.res
                        .stringResource(app.gyrolet.mpvrx.R.string.ui_play_recent_or_first_video)
                    },
                )
              },
            )
          }
        }
      },
    ) { padding ->
      val autoScrollToLastPlayed by browserPreferences.autoScrollToLastPlayed.collectAsState()
      val videosWereDeletedOrMoved = false

      Box(modifier = Modifier.fillMaxSize()) {
        Column(
          modifier =
            Modifier
              .fillMaxSize()
              .padding(padding),
        ) {
          if (includeAudioBrowser && !forceAudio) {
            SingleChoiceSegmentedButtonRow(
              modifier =
                Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
              MediaLibraryType.entries.forEachIndexed { index, type ->
                SegmentedButton(
                  selected = mediaType == type,
                  onClick = {
                    if (mediaType != type) {
                      selectionManager.clear()
                      browserPreferences.mediaLibraryType.set(type)
                    }
                  },
                  shape = SegmentedButtonDefaults.itemShape(index, MediaLibraryType.entries.size),
                  colors = themedSegmentedButtonColors(),
                ) {
                  Text(type.name)
                }
              }
            }
          }

          Box(modifier = Modifier.weight(1f)) {
            if (isSearching && filteredVideosWithInfo.isEmpty() && searchQuery.isNotBlank()) {
              Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
              ) {
                EmptyState(
                  icon = Icons.RoundedFilled.Search,
                  title =
                    if (mediaType ==
                      MediaLibraryType.Audio
                    ) {
                      androidx.compose.ui.res
                        .stringResource(app.gyrolet.mpvrx.R.string.ui_no_audio_found)
                    } else {
                      androidx.compose.ui.res
                        .stringResource(app.gyrolet.mpvrx.R.string.ui_no_videos_found)
                    },
                  message = "Try a different search term",
                )
              }
            } else {
              VideoListContent(
                folderId = "media_library_${mediaType.name.lowercase()}",
                videosWithInfo = filteredVideosWithInfo,
                isLoading = isLoading && videos.isEmpty(),
                isRefreshing = isRefreshing,
                recentlyPlayedFilePath = recentlyPlayedFilePath,
                videosWereDeletedOrMoved = videosWereDeletedOrMoved,
                autoScrollToLastPlayed = autoScrollToLastPlayed,
                onRefresh = { viewModel.refresh() },
                selectionManager = selectionManager,
                onVideoClick = { video ->
                  if (selectionManager.isInSelectionMode) {
                    selectionManager.toggleFromUser(video)
                  } else {
                    playFromMediaLibrary(video)
                  }
                },
                onVideoLongClick = { video -> selectionManager.handleLongClick(video) },
                isFabVisible = isFabVisible,
                modifier = Modifier.fillMaxSize(),
                showFloatingBottomBar = showFloatingBottomBar,
                mediaLayoutMode = mediaLayoutMode,
                musicCoverArtSize = musicCoverArtSize,
                isFabExpanded = isFabExpanded.value,
                onFabExpandedChange = { isFabExpanded.value = it },
              )
            }
          }
        }

        FabScrollHelper.FabScrim(
          visible = isFabExpanded.value && !quickPlayFabDirect,
          onDismiss = { isFabExpanded.value = false },
        )
      }
    }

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
        onDeleteClick = { deleteDialogOpen.value = true },
        onAddToPlaylistClick = { addToPlaylistDialogOpen.value = true },
        showCopy = true,
        showMove = true,
        showDownscale =
          selectionManager.getSelectedItems().let { items ->
            items.isNotEmpty() &&
              items.none { it.isAudio }
          },
        showRename = selectionManager.selectedCount > 0,
        modifier = Modifier.padding(bottom = 0.dp),
      )
    }
  }

  if (sortDialogOpen.value) {
    VideoSortDialog(
      isOpen = sortDialogOpen.value,
      onDismiss = { sortDialogOpen.value = false },
      sortType = videoSortType,
      sortOrder = videoSortOrder,
      onSortTypeChange = { browserPreferences.videoSortType.set(it) },
      onSortOrderChange = { browserPreferences.videoSortOrder.set(it) },
      isFolderView = false,
      enableViewModeOptions = !forceAudio,
      isAudio = mediaType == MediaLibraryType.Audio,
      onMetadataFieldEnabled = viewModel::refresh,
    )
  }

  if (deleteDialogOpen.value) {
    DeleteConfirmationDialog(
      onDismiss = { deleteDialogOpen.value = false },
      onConfirm = {
        selectionManager.deleteSelected()
        deleteDialogOpen.value = false
      },
      itemCount = selectionManager.selectedCount,
      isOpen = deleteDialogOpen.value,
      itemType = if (mediaType == MediaLibraryType.Audio) "audio file" else "video",
      itemNames = selectionManager.getSelectedItems().map { it.displayName },
      itemPaths = selectionManager.getSelectedItems().map { it.uri.toString() },
      totalSizeBytes = selectionManager.getSelectedItems().sumOf { it.size.coerceAtLeast(0L) }.takeIf { it > 0L },
    )
  }

  if (renameDialogOpen.value) {
    val video = selectionManager.getSelectedItems().firstOrNull()
    if (video != null) {
      RenameDialog(
        onDismiss = { renameDialogOpen.value = false },
        onConfirm = { newName ->
          selectionManager.renameSelected(newName)
          renameDialogOpen.value = false
        },
        currentName = video.displayName,
        isOpen = renameDialogOpen.value,
        itemType = if (mediaType == MediaLibraryType.Audio) "audio file" else "video",
      )
    }
  }

  AddToPlaylistDialog(
    isOpen = addToPlaylistDialogOpen.value,
    candidates = selectionManager.getSelectedItems().toPlaylistCandidates(),
    onDismiss = { addToPlaylistDialogOpen.value = false },
    onSuccess = {
      selectionManager.clear()
      viewModel.refresh()
    },
  )

  if (folderPickerOpen.value) {
    FolderPickerDialog(
      isOpen = folderPickerOpen.value,
      currentPath =
        videos.firstOrNull()?.let { File(it.path).parent }
          ?: Environment.getExternalStorageDirectory().absolutePath,
      onDismiss = {
        folderPickerOpen.value = false
      },
      transfer = operationType.value?.let { type -> FolderTransfer(type) { selectionManager.getSelectedItems() } },
      onFolderSelected = { destinationPath ->
        folderPickerOpen.value = false
        val selectedVideos = selectionManager.getSelectedItems()
        if (selectedVideos.isNotEmpty() && operationType.value != null) {
          progressDialogOpen.value = true
          coroutineScope.launch {
            when (operationType.value) {
              is CopyPasteOps.OperationType.Copy -> {
                CopyPasteOps.copyFiles(context, selectedVideos, destinationPath)
              }

              is CopyPasteOps.OperationType.Move -> {
                CopyPasteOps.moveFiles(context, selectedVideos, destinationPath)
              }

              else -> {}
            }
          }
        }
      },
    )
  }

  if (operationType.value != null) {
    FileOperationProgressDialog(
      isOpen = progressDialogOpen.value,
      operationType = operationType.value!!,
      progress = operationProgress,
      onCancel = {
        CopyPasteOps.cancelOperation()
      },
      onDismiss = {
        progressDialogOpen.value = false
        operationType.value = null
        selectionManager.clear()
        viewModel.refresh()
      },
    )
  }

  if (compressorDialogOpen.value) {
    val selectedVideos = selectionManager.getSelectedItems()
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
    }
  }

  // Move to Secure Folder — confirm (skippable via "don't ask again"), then progress
  app.gyrolet.mpvrx.ui.securefolder.SecureConfirmDialog(
    isOpen = moveToSecureConfirmOpen.value,
    title = stringResource(R.string.secure_folder_move_items_title, selectionManager.selectedCount),
    subtitle = stringResource(R.string.secure_folder_move_items_subtitle),
    dontAskAgain = secureFolderPreferences.dontAskBeforeMove,
    onConfirm = {
      moveToSecureConfirmOpen.value = false
      moveSelectedToSecureFolder()
    },
    onDismiss = { moveToSecureConfirmOpen.value = false },
  )

  app.gyrolet.mpvrx.ui.securefolder.SecureFolderProgressDialog(
    isOpen = moveToSecureProgressOpen.value,
    progress = secureFolderProgress,
    label = stringResource(R.string.secure_folder_moving_progress),
    onCancel = { secureFolderRepository.cancelOperation() },
  )
}
