/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.ui.player.controls

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.gyrolet.mpvrx.R
import app.gyrolet.mpvrx.domain.download.AppDownloadManager
import app.gyrolet.mpvrx.domain.download.DownloadLocations
import app.gyrolet.mpvrx.domain.download.DownloadMetadata
import app.gyrolet.mpvrx.domain.download.DownloadSources
import app.gyrolet.mpvrx.domain.download.YtdlpDownloadEngine
import app.gyrolet.mpvrx.preferences.AdvancedPreferences
import app.gyrolet.mpvrx.preferences.MpvConfigControlledFeatures
import app.gyrolet.mpvrx.preferences.MpvConfigOverride
import app.gyrolet.mpvrx.preferences.preference.collectAsState
import app.gyrolet.mpvrx.repository.subtitle.OnlineSubtitleSearchMode
import app.gyrolet.mpvrx.ui.browser.dialogs.subtitlePickerExtensions
import app.gyrolet.mpvrx.ui.mediainfo.PlaybackMediaInfoSheet
import app.gyrolet.mpvrx.ui.player.Decoder
import app.gyrolet.mpvrx.ui.player.Panels
import app.gyrolet.mpvrx.ui.player.PlayerViewModel
import app.gyrolet.mpvrx.ui.player.Sheets
import app.gyrolet.mpvrx.ui.player.TrackNode
import app.gyrolet.mpvrx.ui.player.controls.components.MpvConfigOwnedSheet
import app.gyrolet.mpvrx.ui.player.controls.components.sheets.AmbientSheet
import app.gyrolet.mpvrx.ui.player.controls.components.sheets.AspectRatioSheet
import app.gyrolet.mpvrx.ui.player.controls.components.sheets.AudioOutputSheet
import app.gyrolet.mpvrx.ui.player.controls.components.sheets.AudioPropertiesSheet
import app.gyrolet.mpvrx.ui.player.controls.components.sheets.AudioPropertyItem
import app.gyrolet.mpvrx.ui.player.controls.components.sheets.AudioTracksSheet
import app.gyrolet.mpvrx.ui.player.controls.components.sheets.ChaptersSheet
import app.gyrolet.mpvrx.ui.player.controls.components.sheets.DecodersSheet
import app.gyrolet.mpvrx.ui.player.controls.components.sheets.FrameNavigationSheet
import app.gyrolet.mpvrx.ui.player.controls.components.sheets.MoreSheet
import app.gyrolet.mpvrx.ui.player.controls.components.sheets.MusicSleepTimerSheet
import app.gyrolet.mpvrx.ui.player.controls.components.sheets.OnlineSubtitleSearchSheet
import app.gyrolet.mpvrx.ui.player.controls.components.sheets.PlaybackBookmarkEditor
import app.gyrolet.mpvrx.ui.player.controls.components.sheets.PlaybackSpeedSheet
import app.gyrolet.mpvrx.ui.player.controls.components.sheets.PlaylistSheet
import app.gyrolet.mpvrx.ui.player.controls.components.sheets.PostProcessingSheet
import app.gyrolet.mpvrx.ui.player.controls.components.sheets.ScopesSheet
import app.gyrolet.mpvrx.ui.player.controls.components.sheets.SleepTimerSheet
import app.gyrolet.mpvrx.ui.player.controls.components.sheets.SubtitlesSheet
import app.gyrolet.mpvrx.ui.player.controls.components.sheets.VideoQualitySheet
import app.gyrolet.mpvrx.ui.player.controls.components.sheets.VideoZoomSheet
import app.gyrolet.mpvrx.ui.player.controls.components.sheets.VisualizerStyleSheet
import app.gyrolet.mpvrx.ui.player.setTrackSelectionId
import app.gyrolet.mpvrx.ui.tv.TvDocumentUris
import app.gyrolet.mpvrx.ui.tv.TvPickerActivity
import app.gyrolet.mpvrx.utils.device.DeviceFormFactor
import dev.vivvvek.seeker.Segment
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import java.io.File
import java.io.IOException
import androidx.compose.runtime.collectAsState as composeCollectAsState
import app.gyrolet.mpvrx.ui.components.AppToast as Toast

@Composable
fun PlayerSheets(
  sheetShown: Sheets,
  viewModel: app.gyrolet.mpvrx.ui.player.PlayerViewModel,
  // subtitles sheet
  subtitles: ImmutableList<TrackNode>,
  onAddSubtitle: (Uri) -> Unit,
  onToggleSubtitle: (Int) -> Unit,
  isSubtitleSelected: (Int) -> Boolean,
  subtitleSelectionIndicator: (Int) -> String?,
  onRemoveSubtitle: (Int) -> Unit,
  // audio sheet
  audioTracks: ImmutableList<TrackNode>,
  onAddAudio: (Uri) -> Unit,
  onSelectAudio: (TrackNode) -> Unit,
  // chapters sheet
  chapter: Segment?,
  chapters: ImmutableList<Segment>,
  onSeekToChapter: (Int) -> Unit,
  // Decoders sheet
  decoder: Decoder,
  onUpdateDecoder: (Decoder) -> Unit,
  // Speed sheet
  speed: Float,
  speedPresets: List<Float>,
  onSpeedChange: (Float) -> Unit,
  onAddSpeedPreset: (Float) -> Unit,
  onRemoveSpeedPreset: (Float) -> Unit,
  // More sheet
  onStartSleepTimer: (Int) -> Unit,
  onOpenPanel: (Panels) -> Unit,
  onShowSheet: (Sheets) -> Unit,
  onDismissRequest: () -> Unit,
  // Statistics pages belong to the video layout only.
  statisticsAvailable: Boolean = true,
) {
  val context = LocalContext.current
  val isTelevision = DeviceFormFactor.isTelevision(context)
  val qualityDownloadAction = rememberQualityDownloadAction(viewModel)
  val advancedPreferences = koinInject<AdvancedPreferences>()
  val storedConfigOverrides by advancedPreferences.mpvConfOverrides.collectAsState()
  val configOwnedOptions =
    remember(storedConfigOverrides) { MpvConfigOverride.resolveOptionNames(storedConfigOverrides) }
  val fullyOwnedOptions =
    when (sheetShown) {
      Sheets.Decoders -> MpvConfigControlledFeatures.HARDWARE_DECODER
      Sheets.AmbientConfig -> MpvConfigControlledFeatures.AMBIENT
      Sheets.Equalizer -> setOf("af")
      Sheets.AspectRatios -> MpvConfigControlledFeatures.VIDEO_ASPECT
      else -> null
    }
  if (fullyOwnedOptions?.any(configOwnedOptions::contains) == true) {
    MpvConfigOwnedSheet(onDismissRequest)
    return
  }

  when (sheetShown) {
    Sheets.None -> {}
    Sheets.MusicSleepTimer -> MusicSleepTimerSheet(onDismissRequest)
    Sheets.MediaInfo -> PlaybackMediaInfoSheet(onDismissRequest)
    Sheets.BookmarkEditor -> PlaybackBookmarkEditor(viewModel, { onShowSheet(Sheets.Chapters) }, onDismissRequest)
    Sheets.AudiobookRewind,
    Sheets.AudiobookSleepTimer,
    ->
      app.gyrolet.mpvrx.ui.player.controls.components.sheets.AudiobookSheet(
        sheetShown,
        viewModel::sleepAtCurrentChapterEnd,
        onDismissRequest,
      )
    Sheets.SubtitleTracks -> {
      val subtitlesPreferences = koinInject<app.gyrolet.mpvrx.preferences.SubtitlesPreferences>()
      val savedPickerPath = subtitlesPreferences.pickerPath.get()
      val subtitlesPicker = rememberTrackFilePicker(onAddSubtitle) { subtitlesPreferences.pickerPath.set(it) }
      val subtitleMimeTypes =
        arrayOf(
          "text/plain",
          "text/srt",
          "text/vtt",
          "application/x-subrip",
          "application/x-subtitle",
          "text/x-ssa",
          "*/*",
        )
      val openSystemSubtitlePicker = { subtitlesPicker.launch(TrackFileRequest(subtitleMimeTypes)) }

      val currentMediaTitle = viewModel.currentMediaTitle
      val matchToName =
        if (currentMediaTitle.isNotBlank()) {
          // Remove extension if present to improve matching
          currentMediaTitle.substringBeforeLast(".")
        } else {
          null
        }

      var showFilePicker by remember { mutableStateOf(false) }

      if (showFilePicker) {
        app.gyrolet.mpvrx.ui.browser.dialogs.FilePickerDialog(
          isOpen = true,
          currentPath = savedPickerPath,
          onDismiss = { showFilePicker = false },
          onPathChanged = { path ->
            if (path != null) {
              subtitlesPreferences.pickerPath.set(path)
            }
          },
          onFileSelected = { path ->
            showFilePicker = false
            onAddSubtitle(Uri.parse("file://$path"))
          },
          onSystemPickerRequest = {
            showFilePicker = false
            openSystemSubtitlePicker()
          },
          matchToName = matchToName,
        )
      }

      val isTranslating by viewModel.isTranslatingSub.composeCollectAsState()
      val translationProgress by viewModel.translationProgress.composeCollectAsState()
      val translationStatus by viewModel.translationStatus.composeCollectAsState()
      val translatingTrackId by viewModel.translatingTrackId.composeCollectAsState()
      val translatingTrackName by viewModel.translatingTrackName.composeCollectAsState()
      val isGeneratingSubtitles by viewModel.isGeneratingSubtitles.composeCollectAsState()
      val subtitleGenerationProgress by viewModel.subtitleGenerationProgress.composeCollectAsState()
      val subtitleGenerationStatus by viewModel.subtitleGenerationStatus.composeCollectAsState()
      val isRealtimeSubsActive by viewModel.isRealtimeSubsActive.composeCollectAsState()
      val realtimeSubsProgress by viewModel.realtimeSubsProgress.composeCollectAsState()
      val realtimeSubsStatus by viewModel.realtimeSubsStatus.composeCollectAsState()
      val aiPreferences = koinInject<app.gyrolet.mpvrx.preferences.AiPreferences>()
      val aiEnabled by aiPreferences.enabled.collectAsState()
      val realtimeSubsEnabled by aiPreferences.realtimeSubsEnabled.collectAsState()
      val translationEnabled by aiPreferences.subtitleTranslationEnabled.collectAsState()
      val autoTranslateLanguages by aiPreferences.autoTranslateLanguages.collectAsState()

      val subtitlesOff = subtitles.none { isSubtitleSelected(it.id) }

      SubtitlesSheet(
        tracks = subtitles.toImmutableList(),
        onToggleSubtitle = { id ->
          if (isTelevision) {
            viewModel.selectPrimarySubtitle(id)
            onDismissRequest()
          } else {
            onToggleSubtitle(id)
          }
        },
        isSubtitleSelected = isSubtitleSelected,
        subtitleSelectionIndicator = subtitleSelectionIndicator,
        onAddSubtitle = {
          when {
            isTelevision ->
              subtitlesPicker.launch(
                TrackFileRequest(subtitleMimeTypes, subtitlePickerExtensions, savedPickerPath, matchToName),
              )
            app.gyrolet.mpvrx.BuildConfig.SCOPED_STORAGE_ONLY -> openSystemSubtitlePicker()
            else -> showFilePicker = true
          }
        },
        onRemoveSubtitle = onRemoveSubtitle,
        onOpenSubtitleSettings = { onOpenPanel(Panels.SubtitleSettings) },
        onOpenSubtitleDelay = { onOpenPanel(Panels.SubtitleDelay) },
        delayControlEnabled = setOf("sub-delay", "sub-speed").any { it !in configOwnedOptions },
        onOpenOnlineSearch = { onShowSheet(Sheets.OnlineSubtitleSearch) },
        onDismissRequest = onDismissRequest,
        onTranslateSubtitle = { track, lang -> viewModel.translateSubtitle(track, lang) },
        onGenerateSubtitle = { viewModel.generateSubtitles("", "") },
        onStartRealtimeSubtitle = viewModel::startRealtimeSubtitles,
        onStopRealtimeSubtitle = { viewModel.stopRealtimeSubtitles() },
        onCancelTranslation = { viewModel.cancelTranslation() },
        isTranslating = isTranslating,
        translationProgress = translationProgress,
        translationStatus = translationStatus,
        realtimeSubsStatus = realtimeSubsStatus,
        translationEnabled = aiEnabled && translationEnabled,
        isGeneratingSubtitles = isGeneratingSubtitles,
        isRealtimeSubsActive = isRealtimeSubsActive,
        realtimeSubsProgress = realtimeSubsProgress,
        subtitleGenerationProgress = subtitleGenerationProgress,
        subtitleGenerationStatus = subtitleGenerationStatus,
        translatingTrackId = translatingTrackId,
        translatingTrackName = translatingTrackName,
        autoTranslateLanguages = autoTranslateLanguages,
        aiEnabled = aiEnabled,
        realtimeSubsEnabled = realtimeSubsEnabled,
        subtitlesOff = subtitlesOff,
        onDisableSubtitles = {
          setTrackSelectionId("sid", null)
          setTrackSelectionId("secondary-sid", null)
          subtitlesPreferences.autoEnableSubtitles.set(false)
          if (isTelevision) onDismissRequest()
        },
      )
    }

    Sheets.OnlineSubtitleSearch -> {
      val isSearching by viewModel.isSearchingSub.composeCollectAsState()
      val isDownloading by viewModel.isDownloadingSub.composeCollectAsState()
      val results by viewModel.onlineSubtitleSearchResults.composeCollectAsState()
      val isOnlineSectionExpanded by viewModel.isOnlineSectionExpanded.composeCollectAsState()
      val subtitlesPreferences = koinInject<app.gyrolet.mpvrx.preferences.SubtitlesPreferences>()
      val subtitleSearchMode by subtitlesPreferences.onlineSubtitleSearchMode.collectAsState()

      // Media Search / Autocomplete
      val mediaResults by viewModel.mediaSearchResults.composeCollectAsState()
      val isSearchingMedia by viewModel.isSearchingMedia.composeCollectAsState()

      // TV Show / Seasons / Episodes
      val selectedTvShow by viewModel.selectedTvShow.composeCollectAsState()
      val isFetchingTvDetails by viewModel.isFetchingTvDetails.composeCollectAsState()
      val selectedSeason by viewModel.selectedSeason.composeCollectAsState()
      val seasonEpisodes by viewModel.seasonEpisodes.composeCollectAsState()
      val isFetchingEpisodes by viewModel.isFetchingEpisodes.composeCollectAsState()
      val selectedEpisode by viewModel.selectedEpisode.composeCollectAsState()

      OnlineSubtitleSearchSheet(
        onDismissRequest = onDismissRequest,
        onDownloadOnline = { viewModel.downloadSubtitle(it) },
        isSearching = isSearching,
        isDownloading = isDownloading,
        searchResults = results.toImmutableList(),
        isOnlineSectionExpanded = isOnlineSectionExpanded,
        onToggleOnlineSection = { viewModel.toggleOnlineSection() },
        mediaTitle = viewModel.currentMediaTitle,
        showWyzieSelection = subtitleSearchMode != OnlineSubtitleSearchMode.SUBHUB,
        // Autocomplete & Series Selection
        mediaSearchResults = mediaResults.toImmutableList(),
        isSearchingMedia = isSearchingMedia,
        onSearchMedia = viewModel::searchOnlineSubtitles,
        onSelectMedia = { viewModel.selectMedia(it) },
        selectedTvShow = selectedTvShow,
        isFetchingTvDetails = isFetchingTvDetails,
        selectedSeason = selectedSeason,
        onSelectSeason = { viewModel.selectSeason(it) },
        seasonEpisodes = seasonEpisodes.toImmutableList(),
        isFetchingEpisodes = isFetchingEpisodes,
        selectedEpisode = selectedEpisode,
        onSelectEpisode = { viewModel.selectEpisode(it) },
        onClearMediaSelection = { viewModel.clearMediaSelection() },
      )
    }

    Sheets.AudioTracks -> {
      val audioPreferences = koinInject<app.gyrolet.mpvrx.preferences.AudioPreferences>()
      val savedPickerPath = audioPreferences.pickerPath.get()
      val audioPicker = rememberTrackFilePicker(onAddAudio) { audioPreferences.pickerPath.set(it) }
      val audioMimeTypes =
        arrayOf(
          "audio/*",
          "application/ogg",
          "application/x-flac",
          "video/x-matroska",
          "video/*",
          "*/*",
        )
      val openSystemAudioPicker = { audioPicker.launch(TrackFileRequest(audioMimeTypes)) }

      val currentMediaTitle = viewModel.currentMediaTitle
      val matchToName =
        if (currentMediaTitle.isNotBlank()) {
          currentMediaTitle.substringBeforeLast(".")
        } else {
          null
        }

      var showAudioFilePicker by remember { mutableStateOf(false) }

      val audioAllowedExtensions =
        remember {
          listOf(
            // Common compressed audio
            "mp3",
            "m4a",
            "aac",
            "ogg",
            "oga",
            "opus",
            "wma",
            // Lossless audio
            "flac",
            "alac",
            "wav",
            "wave",
            "ape",
            "tta",
            "tak",
            "aif",
            "aiff",
            "aifc",
            // Multichannel & surround / cinema formats
            "ac3",
            "eac3",
            "dts",
            "dtshd",
            "dts-hd",
            "thd",
            "truehd",
            "mlp",
            // Audio containers & video files with audio
            "mka",
            "mkv",
            "mp4",
            "webm",
            "caf",
            "weba",
            // Voice / telephony
            "amr",
            "awb",
            "spx",
            "3ga",
            // High-resolution DSD
            "dsf",
            "dff",
            // Legacy / Tracker / Misc
            "au",
            "snd",
            "ra",
            "mp1",
            "mp2",
            "mpa",
            "mpc",
            "mid",
            "midi",
          )
        }

      if (showAudioFilePicker) {
        app.gyrolet.mpvrx.ui.browser.dialogs.FilePickerDialog(
          isOpen = true,
          title =
            androidx.compose.ui.res.stringResource(
              app.gyrolet.mpvrx.R.string.player_sheets_external_audio_tracks,
            ),
          currentPath = savedPickerPath,
          onDismiss = { showAudioFilePicker = false },
          onPathChanged = { path ->
            if (path != null) {
              audioPreferences.pickerPath.set(path)
            }
          },
          onFileSelected = { path ->
            showAudioFilePicker = false
            onAddAudio(Uri.parse("file://$path"))
          },
          onSystemPickerRequest = {
            showAudioFilePicker = false
            openSystemAudioPicker()
          },
          matchToName = matchToName,
          allowedExtensions = audioAllowedExtensions,
        )
      }

      AudioTracksSheet(
        tracks = audioTracks,
        onSelect = { track ->
          onSelectAudio(track)
          if (isTelevision) onDismissRequest()
        },
        onAddAudioTrack = {
          when {
            isTelevision ->
              audioPicker.launch(
                TrackFileRequest(audioMimeTypes, audioAllowedExtensions, savedPickerPath, matchToName),
              )
            app.gyrolet.mpvrx.BuildConfig.SCOPED_STORAGE_ONLY -> openSystemAudioPicker()
            else -> showAudioFilePicker = true
          }
        },
        onOpenDelayPanel = { onOpenPanel(Panels.AudioDelay) },
        onOpenEqualizerSheet = { onShowSheet(Sheets.Equalizer) },
        delayControlEnabled = "audio-delay" !in configOwnedOptions,
        equalizerControlEnabled = "af" !in configOwnedOptions,
        audioChannelsEnabled = "audio-channels" !in configOwnedOptions,
        reverseStereoEnabled = "af" !in configOwnedOptions,
        audioEffectsEnabled = "af" !in configOwnedOptions,
        onDismissRequest = onDismissRequest,
      )
    }

    Sheets.VideoQuality -> {
      val videoQualityTracks by viewModel.videoQualityTracks.collectAsState()
      val playbackState by app.gyrolet.mpvrx.ui.player.PlaybackSession.state
        .composeCollectAsState()
      val selectionGeneration = playbackState.generation
      VideoQualitySheet(
        tracks = videoQualityTracks,
        onSelect = { track -> viewModel.selectVideoQuality(track, selectionGeneration) },
        onDownload = qualityDownloadAction,
        onDismissRequest = onDismissRequest,
      )
    }

    Sheets.Chapters -> {
      ChaptersSheetWithBookmarks(
        viewModel = viewModel,
        chapters = chapters,
        chapter = chapter,
        onSeekToChapter = onSeekToChapter,
        onShowSheet = onShowSheet,
        onDismissRequest = onDismissRequest,
      )
    }

    Sheets.Decoders -> {
      DecodersSheet(
        selectedDecoder = decoder,
        onSelect = onUpdateDecoder,
        onDismissRequest,
      )
    }

    Sheets.More -> {
      val anime4KUiState by viewModel.anime4KUiState.composeCollectAsState()
      val isAudioOnly by viewModel.isAudioOnly.composeCollectAsState()
      // Read here: an active sleep timer ticks every second, and collecting it in PlayerControls
      // re-ran the entire controls tree on each tick even while this sheet was closed.
      val sleepTimerTimeRemaining by viewModel.remainingTime.composeCollectAsState()
      MoreSheet(
        remainingTime = sleepTimerTimeRemaining,
        onOpenSleepTimerSheet = { onShowSheet(Sheets.SleepTimer) },
        onDismissRequest = onDismissRequest,
        onEnterFiltersPanel = { onOpenPanel(Panels.VideoFilters) },
        onEnterLuaScriptsPanel = { onOpenPanel(Panels.LuaScripts) },
        onEnterSettingsPanel =
          if (!isTelevision && !isAudioOnly) ({ onOpenPanel(Panels.PlayerSettings) }) else null,
        onEnterEqualizerSheet = { onShowSheet(Sheets.Equalizer) },
        anime4KUiState = anime4KUiState,
        onAnime4KModeSelected = viewModel::selectAnime4KMode,
        filtersEnabled = MpvConfigOverride.VIDEO_FILTERS.optionNames.any { it !in configOwnedOptions },
        equalizerEnabled = "af" !in configOwnedOptions,
        anime4KEnabled = MpvConfigControlledFeatures.ANIME4K.none(configOwnedOptions::contains),
        showStatistics = statisticsAvailable,
      )
    }

    Sheets.SleepTimer -> {
      val sleepTimerTimeRemaining by viewModel.remainingTime.composeCollectAsState()
      SleepTimerSheet(
        remainingTime = sleepTimerTimeRemaining,
        onStartTimer = onStartSleepTimer,
        onDismissRequest = onDismissRequest,
      )
    }

    Sheets.PlaybackSpeed -> {
      PlaybackSpeedSheet(
        speed,
        onSpeedChange = onSpeedChange,
        speedPresets = speedPresets,
        onAddSpeedPreset = onAddSpeedPreset,
        onRemoveSpeedPreset = onRemoveSpeedPreset,
        onDismissRequest = onDismissRequest,
        speedControlEnabled = "speed" !in configOwnedOptions,
        pitchCorrectionEnabled = "audio-pitch-correction" !in configOwnedOptions,
      )
    }

    Sheets.VideoZoom -> {
      val videoZoom by viewModel.videoZoom.composeCollectAsState()
      VideoZoomSheet(
        videoZoom = videoZoom,
        onSetVideoZoom = viewModel::setVideoZoom,
        snapVideoZoom = viewModel::snapVideoZoom,
        onResetVideoPan = viewModel::resetVideoPan,
        onDismissRequest = onDismissRequest,
        zoomControlEnabled = "video-zoom" !in configOwnedOptions,
        panControlEnabled = setOf("video-pan-x", "video-pan-y").any { it !in configOwnedOptions },
      )
    }

    Sheets.AspectRatios -> {
      val playerPreferences = koinInject<app.gyrolet.mpvrx.preferences.PlayerPreferences>()
      val customRatiosSet by playerPreferences.customAspectRatios.collectAsState()
      val currentRatio by viewModel.currentAspectRatio.composeCollectAsState()
      val currentMode by viewModel.videoAspect.composeCollectAsState()
      val customRatios =
        customRatiosSet.mapNotNull { str ->
          val parts = str.split("|")
          if (parts.size == 2) {
            app.gyrolet.mpvrx.ui.player.controls.components.sheets.AspectRatio(
              label = parts[0],
              ratio = parts[1].toDoubleOrNull() ?: return@mapNotNull null,
              isCustom = true,
            )
          } else {
            null
          }
        }

      AspectRatioSheet(
        currentMode = currentMode,
        currentRatio = currentRatio,
        customRatios = customRatios,
        onSelectMode = { viewModel.changeVideoAspect(it) },
        onSelectRatio = { viewModel.setCustomAspectRatio(it) },
        onAddCustomRatio = { label, ratio ->
          playerPreferences.customAspectRatios.set(customRatiosSet + "$label|$ratio")
          viewModel.setCustomAspectRatio(ratio)
        },
        onDeleteCustomRatio = { ratio ->
          val toRemove = "${ratio.label}|${ratio.ratio}"
          playerPreferences.customAspectRatios.set(customRatiosSet - toRemove)
          // If the deleted ratio is currently active, reset to default (Fit)
          if (kotlin.math.abs(currentRatio - ratio.ratio) < 0.01) {
            viewModel.changeVideoAspect(app.gyrolet.mpvrx.ui.player.VideoAspect.Fit)
          }
        },
        onDismissRequest = onDismissRequest,
      )
    }

    Sheets.FrameNavigation -> {
      LaunchedEffect(Unit) {
        viewModel.hideControls()
        viewModel.panelShown.value = Panels.None
      }
      val currentFrame by viewModel.currentFrame.composeCollectAsState()
      val totalFrames by viewModel.totalFrames.composeCollectAsState()
      FrameNavigationSheet(
        currentFrame = currentFrame,
        totalFrames = totalFrames,
        onUpdateFrameInfo = viewModel::updateFrameInfo,
        onPause = viewModel::pause,
        onUnpause = viewModel::unpause,
        onPauseUnpause = viewModel::pauseUnpause,
        onSeekToFrame = { targetFrame, finished ->
          viewModel.seekToFrame(targetFrame, totalFrames, finished)
        },
        onCancelFrameSeek = viewModel::cancelFrameSeek,
        onDismissRequest = onDismissRequest,
      )
    }

    Sheets.Playlist -> {
      val playbackState by app.gyrolet.mpvrx.ui.player.PlaybackSession.state
        .composeCollectAsState()
      if (playbackState.currentItem?.audiobook != null) {
        ChaptersSheetWithBookmarks(
          viewModel = viewModel,
          chapters = chapters,
          chapter = chapter,
          onSeekToChapter = onSeekToChapter,
          onShowSheet = onShowSheet,
          onDismissRequest = onDismissRequest,
        )
      } else {
        // Observe playlist updates
        val playlist by viewModel.playlistItems.collectAsState()
        val isAudioOnly by viewModel.isAudioOnly.collectAsState()
        val playerPreferences = koinInject<app.gyrolet.mpvrx.preferences.PlayerPreferences>()
        val isPlaylistSwipeActive by viewModel.isPlaylistSwipeActive.collectAsState()
        val playlistSwipeOffset by viewModel.playlistSwipeOffset.collectAsState()

        val playlistImmutable = remember(playlist) { playlist.toImmutableList() }

        if (playlistImmutable.isNotEmpty()) {
          val totalCount = playlistImmutable.size
          val isM3U = viewModel.isPlaylistM3U()
          PlaylistSheet(
            playlist = playlistImmutable,
            onDismissRequest = onDismissRequest,
            onItemClick = { item ->
              viewModel.playPlaylistItem(item.index)
            },
            onReorder = { from, to ->
              viewModel.reorderPlaylistItem(from, to)
            },
            totalCount = totalCount,
            isM3UPlaylist = isM3U,
            playerPreferences = playerPreferences,
            isSwipeActive = isPlaylistSwipeActive,
            swipeOffset = playlistSwipeOffset,
            isAudioOnly = isAudioOnly,
            onOpenSleepTimer = if (isAudioOnly) ({ onShowSheet(Sheets.MusicSleepTimer) }) else null,
          )
        }
      }
    }

    Sheets.AmbientConfig -> {
      AmbientSheet(
        viewModel = viewModel,
        onDismissRequest = onDismissRequest,
      )
    }

    Sheets.PostProcessingConfig -> {
      PostProcessingSheet(
        viewModel = viewModel,
        onDismissRequest = onDismissRequest,
      )
    }

    Sheets.MotionInterpolation -> {
      app.gyrolet.mpvrx.ui.player.controls.components.sheets.MotionInterpolationSheet(
        controller = viewModel.motionInterpolation,
        onDismissRequest = onDismissRequest,
      )
    }

    Sheets.Equalizer -> {
      val equalizerState by viewModel.equalizerState.collectAsState()
      app.gyrolet.mpvrx.ui.player.controls.components.sheets.EqualizerSheet(
        state = equalizerState,
        onEnabledChanged = viewModel::setEqualizerEnabled,
        onModeChanged = viewModel::setEqualizerMode,
        onPresetSelected = viewModel::applyEqualizerPreset,
        onBandChanged = viewModel::setEqualizerBandGain,
        onToneChanged = viewModel::setEqualizerTone,
        onToneFocusChanged = viewModel::setEqualizerToneFocused,
        onVolumeBoostChanged = viewModel::setEqualizerVolumeBoost,
        onDismissRequest = onDismissRequest,
      )
    }

    Sheets.AudioOutput ->
      AudioOutputSheet(
        onDismissRequest = onDismissRequest,
        onOpenAudioInfo = { onShowSheet(Sheets.AudioProperties) },
      )

    Sheets.AudioProperties -> {
      val playback by app.gyrolet.mpvrx.ui.player.PlaybackSession.state
        .collectAsState()
      val metadata by app.gyrolet.mpvrx.ui.player.PlaybackSession.propNode["metadata"]
        .collectAsState()
      val tracks by viewModel.audioTracks.collectAsState()
      val sampleRate by app.gyrolet.mpvrx.ui.player.PlaybackSession.propInt["audio-params/samplerate"]
        .collectAsState()
      androidx.compose.runtime.key(playback.generation) {
        val artwork =
          rememberAudioAlbumArt(
            pathOrUri = playback.currentItem?.originalUri,
            artworkUri = playback.currentItem?.artworkUri,
          )
        val properties by produceState<List<AudioPropertyItem>?>(
          null,
          playback.phase,
          metadata,
          tracks,
          sampleRate,
        ) {
          value = viewModel.getAudioPropertiesData()
        }
        AudioPropertiesSheet(
          properties = properties.orEmpty(),
          onDismissRequest = onDismissRequest,
          isLoading = properties == null,
          artwork = artwork,
          mediaTitle = playback.currentItem?.title,
          artistName = playback.currentItem?.artist,
        )
      }
    }

    Sheets.VisualizerStyle -> {
      val audioPreferences = koinInject<app.gyrolet.mpvrx.preferences.AudioPreferences>()
      val audioVisualizerStyle by audioPreferences.audioVisualizerStyle.collectAsState()
      VisualizerStyleSheet(
        selectedStyle = audioVisualizerStyle,
        onSelectStyle = { audioPreferences.audioVisualizerStyle.set(it) },
        onDismissRequest = onDismissRequest,
      )
    }

    Sheets.Lyrics -> {
      app.gyrolet.mpvrx.ui.player.controls.components.sheets.LyricsSheet(
        viewModel = viewModel,
        onDismiss = onDismissRequest,
        onOpenProviderSheet = {
          viewModel.lyricsProviderSheetOrigin = Sheets.Lyrics
          onShowSheet(Sheets.LyricsProvider)
        },
      )
    }

    Sheets.LyricsProvider -> {
      app.gyrolet.mpvrx.ui.player.controls.components.sheets.LyricsProviderSheet(
        viewModel = viewModel,
        onDismissRequest = {
          val origin = viewModel.lyricsProviderSheetOrigin
          viewModel.lyricsProviderSheetOrigin = Sheets.None
          onShowSheet(origin)
        },
      )
    }

    Sheets.LyricsTranslate -> {
      app.gyrolet.mpvrx.ui.player.controls.components.sheets.LyricsTranslateDialog(
        viewModel = viewModel,
        onDismiss = onDismissRequest,
      )
    }

    Sheets.LyricsEditor -> {
      app.gyrolet.mpvrx.ui.player.controls.components.sheets.LyricsEditorSheet(
        viewModel = viewModel,
        onDismiss = { onShowSheet(viewModel.finishLyricsEditing()) },
      )
    }

    Sheets.Scopes -> {
      ScopesSheet(
        viewModel = viewModel,
        audioTracks = audioTracks,
        onSelectAudio = onSelectAudio,
        onDismissRequest = onDismissRequest,
      )
    }
  }
}

private class TrackFileRequest(
  val mimeTypes: Array<String>,
  val extensions: List<String> = emptyList(),
  val initialPath: String? = null,
  val matchToName: String? = null,
)

private class TrackFileContract : ActivityResultContract<TrackFileRequest, Uri?>() {
  private val openDocument = ActivityResultContracts.OpenDocument()

  override fun createIntent(
    context: Context,
    input: TrackFileRequest,
  ): Intent =
    openDocument.createIntent(context, input.mimeTypes).apply {
      if (input.extensions.isNotEmpty()) {
        putExtra(TvPickerActivity.EXTRA_EXTENSIONS, input.extensions.toTypedArray())
        putExtra(TvPickerActivity.EXTRA_INITIAL_PATH, input.initialPath)
        putExtra(TvPickerActivity.EXTRA_MATCH_TO_NAME, input.matchToName)
      }
    }

  override fun parseResult(
    resultCode: Int,
    intent: Intent?,
  ): Uri? = openDocument.parseResult(resultCode, intent)
}

@Composable
private fun rememberTrackFilePicker(
  onPicked: (Uri) -> Unit,
  onLocalFolderSelected: (String) -> Unit,
): ActivityResultLauncher<TrackFileRequest> {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val contract = remember { TrackFileContract() }
  return rememberLauncherForActivityResult(contract) { uri ->
    if (uri == null) return@rememberLauncherForActivityResult
    if (uri.authority != TvDocumentUris.authority(context)) {
      onPicked(uri)
    } else {
      scope.launch {
        val localFile =
          withContext(Dispatchers.IO) {
            try {
              TvDocumentUris.file(context, DocumentsContract.getDocumentId(uri)).takeIf(File::canRead)
            } catch (_: IOException) {
              null // Let the player report an unavailable document through its existing URI path.
            }
          }
        localFile?.parent?.let(onLocalFolderSelected)
        // Keep the real path for mpv formats with sidecar files (e.g. .idx + .sub).
        onPicked(localFile?.let(Uri::fromFile) ?: uri)
      }
    }
  }
}

@Composable
private fun rememberQualityDownloadAction(viewModel: PlayerViewModel): ((TrackNode) -> Unit)? {
  val context = LocalContext.current
  val downloadManager = koinInject<AppDownloadManager>()
  val ytdlpEngine = koinInject<YtdlpDownloadEngine>()
  var pendingRequest by remember { mutableStateOf<PlayerViewModel.QualityDownloadRequest?>(null) }

  val enqueueRequest: (PlayerViewModel.QualityDownloadRequest) -> Unit = enqueue@{ request ->
    if (request.jellyfinItemId != null) {
      downloadManager.enqueueVideo(
        url = request.sourceUrl,
        directory = downloadManager.locations.linksDir(),
        fileName = "${DownloadLocations.sanitizeName(request.title)}.${request.fileExtension}",
        meta =
          DownloadMetadata(
            source = DownloadSources.JELLYFIN,
            title = request.title,
            sourceUrl = request.sourceUrl,
            jellyfinItemId = request.jellyfinItemId,
          ),
        headers = request.headers,
      )
    } else {
      val formatSelector = request.formatSelector ?: return@enqueue
      ytdlpEngine.enqueue(
        url = request.sourceUrl,
        title = request.title,
        directory = downloadManager.locations.linksDir(),
        formatSelector = formatSelector,
        mergeSeparateStreams = request.mergeSeparateStreams,
      )
    }
    Toast.makeText(context, R.string.downloads_queued, Toast.LENGTH_SHORT).show()
  }
  val locationPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
      val request = pendingRequest
      pendingRequest = null
      if (uri == null || request == null) return@rememberLauncherForActivityResult

      val _ =
        runCatching {
          context.contentResolver.takePersistableUriPermission(
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
          )
        }
      if (downloadManager.locations.setLocationFromTree(uri) == null) {
        Toast.makeText(context, R.string.downloads_location_invalid, Toast.LENGTH_LONG).show()
      } else {
        enqueueRequest(request)
      }
    }

  if (!viewModel.canDownloadCurrentVideoQuality()) return null
  return download@{ track ->
    val request = viewModel.qualityDownloadRequest(track) ?: return@download
    if (downloadManager.locations.isUsingCustomLocation()) {
      enqueueRequest(request)
    } else {
      pendingRequest = request
      locationPicker.launch(null)
    }
  }
}

@Composable
private fun ChaptersSheetWithBookmarks(
  viewModel: app.gyrolet.mpvrx.ui.player.PlayerViewModel,
  chapters: ImmutableList<Segment>,
  chapter: Segment?,
  onSeekToChapter: (Int) -> Unit,
  onShowSheet: (Sheets) -> Unit,
  onDismissRequest: () -> Unit,
) {
  val bookmarks by viewModel.playbackBookmarks.composeCollectAsState()
  val mediaId by viewModel.bookmarkMediaId.composeCollectAsState()
  val scope = rememberCoroutineScope()
  val context = LocalContext.current
  var deleting by remember(mediaId) { mutableStateOf(false) }
  ChaptersSheet(
    chapters = chapters,
    currentChapter = chapter,
    onClick = { onSeekToChapter(chapters.indexOf(it)) },
    onDismissRequest = onDismissRequest,
    itemActions = { segment ->
      bookmarks
        .firstOrNull {
          it.mediaId == mediaId &&
            it.title == segment.name &&
            viewModel.bookmarkPositionMs(it) / 1000f == segment.start
        }?.let { bookmark ->
          androidx.compose.material3.IconButton(enabled = !deleting, onClick = {
            if (viewModel.preparePlaybackBookmark(bookmark)) onShowSheet(Sheets.BookmarkEditor)
          }) {
            app.gyrolet.mpvrx.ui.icons.Icon(
              app.gyrolet.mpvrx.ui.icons.Icons.RoundedFilled.Edit,
              androidx.compose.ui.res
                .stringResource(R.string.audiobook_bookmark_name),
            )
          }
          androidx.compose.material3.IconButton(enabled = !deleting, onClick = {
            deleting = true
            scope.launch {
              try {
                viewModel.deletePlaybackBookmark(bookmark)
              } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
              } catch (_: Exception) {
                Toast.makeText(context, R.string.playback_bookmark_update_failed, Toast.LENGTH_SHORT).show()
              } finally {
                deleting = false
              }
            }
          }) {
            app.gyrolet.mpvrx.ui.icons.Icon(
              app.gyrolet.mpvrx.ui.icons.Icons.RoundedFilled.Delete,
              androidx.compose.ui.res
                .stringResource(R.string.audiobook_delete_bookmark),
            )
          }
        }
    },
  )
}
