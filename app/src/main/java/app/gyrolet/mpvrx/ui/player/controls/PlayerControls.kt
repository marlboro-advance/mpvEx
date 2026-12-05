/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.ui.player.controls

import android.content.Intent
import android.content.res.Configuration.ORIENTATION_PORTRAIT
import android.database.ContentObserver
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.areNavigationBarsVisible
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.constraintlayout.compose.ConstrainScope
import androidx.constraintlayout.compose.ConstraintLayout
import androidx.constraintlayout.compose.Dimension
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.gyrolet.mpvrx.R
import app.gyrolet.mpvrx.domain.torrent.TorrentStreamingState
import app.gyrolet.mpvrx.preferences.AdvancedPreferences
import app.gyrolet.mpvrx.preferences.AiPreferences
import app.gyrolet.mpvrx.preferences.AppearancePreferences
import app.gyrolet.mpvrx.preferences.AudioPreferences
import app.gyrolet.mpvrx.preferences.BrowserPreferences
import app.gyrolet.mpvrx.preferences.DecoderPreferences
import app.gyrolet.mpvrx.preferences.GesturePreferences
import app.gyrolet.mpvrx.preferences.PlaybackControlsPlacement
import app.gyrolet.mpvrx.preferences.PlayerButton
import app.gyrolet.mpvrx.preferences.PlayerPreferences
import app.gyrolet.mpvrx.preferences.allPlayerButtons
import app.gyrolet.mpvrx.preferences.preference.collectAsState
import app.gyrolet.mpvrx.preferences.preference.minusAssign
import app.gyrolet.mpvrx.preferences.preference.plusAssign
import app.gyrolet.mpvrx.ui.components.SwipeDismissibleToast
import app.gyrolet.mpvrx.ui.icons.Icon
import app.gyrolet.mpvrx.ui.icons.Icons
import app.gyrolet.mpvrx.ui.liquidglass.AdaptiveControlsContainer
import app.gyrolet.mpvrx.ui.liquidglass.LiquidPillButton
import app.gyrolet.mpvrx.ui.liquidglass.LocalKyantPlayerBackdrop
import app.gyrolet.mpvrx.ui.liquidglass.LocalPlayerHdrOutputEnabled
import app.gyrolet.mpvrx.ui.liquidglass.LocalPlayerLiquidGlassActive
import app.gyrolet.mpvrx.ui.player.ControlsAnimationStyle
import app.gyrolet.mpvrx.ui.player.DeclaredPlaybackMediaKind
import app.gyrolet.mpvrx.ui.player.Decoder.Companion.getDecoderFromValue
import app.gyrolet.mpvrx.ui.player.InAppMusicSheetState
import app.gyrolet.mpvrx.ui.player.MPVView
import app.gyrolet.mpvrx.ui.player.MediaPlaybackService
import app.gyrolet.mpvrx.ui.player.Panels
import app.gyrolet.mpvrx.ui.player.PlaybackPhase
import app.gyrolet.mpvrx.ui.player.PlaybackSession
import app.gyrolet.mpvrx.ui.player.PlayerActivity
import app.gyrolet.mpvrx.ui.player.PlayerControlsMotion
import app.gyrolet.mpvrx.ui.player.PlayerUpdates
import app.gyrolet.mpvrx.ui.player.PlayerViewModel
import app.gyrolet.mpvrx.ui.player.Sheets
import app.gyrolet.mpvrx.ui.player.VideoOpenAnimationOverlay
import app.gyrolet.mpvrx.ui.player.components.VideoGlassBackdropSource
import app.gyrolet.mpvrx.ui.player.components.rememberVideoGlassSource
import app.gyrolet.mpvrx.ui.player.components.rememberViewGlassSource
import app.gyrolet.mpvrx.ui.player.controls.components.AnimatedPlayPauseIcon
import app.gyrolet.mpvrx.ui.player.controls.components.BrightnessSlider
import app.gyrolet.mpvrx.ui.player.controls.components.BufferingPhase
import app.gyrolet.mpvrx.ui.player.controls.components.ControlsButton
import app.gyrolet.mpvrx.ui.player.controls.components.HorizontalSeekPlayerUpdate
import app.gyrolet.mpvrx.ui.player.controls.components.LocalForceDarkPlayerButtonsBackground
import app.gyrolet.mpvrx.ui.player.controls.components.LocalPlayerButtonsOpacity
import app.gyrolet.mpvrx.ui.player.controls.components.MediaScopesOverlay
import app.gyrolet.mpvrx.ui.player.controls.components.MultipleSpeedPlayerUpdate
import app.gyrolet.mpvrx.ui.player.controls.components.PlaybackFormatBadgeRow
import app.gyrolet.mpvrx.ui.player.controls.components.ResumeAvailablePlayerUpdate
import app.gyrolet.mpvrx.ui.player.controls.components.ResumedFromPlayerUpdate
import app.gyrolet.mpvrx.ui.player.controls.components.SeekbarWithTimers
import app.gyrolet.mpvrx.ui.player.controls.components.TextPlayerUpdate
import app.gyrolet.mpvrx.ui.player.controls.components.VolumeSlider
import app.gyrolet.mpvrx.ui.player.controls.components.asPlayerButtonBackground
import app.gyrolet.mpvrx.ui.player.controls.components.playerButtonContentColor
import app.gyrolet.mpvrx.ui.player.controls.components.rememberBufferingState
import app.gyrolet.mpvrx.ui.player.controls.components.rememberTvInitialFocusRequester
import app.gyrolet.mpvrx.ui.player.controls.components.sheets.toFixed
import app.gyrolet.mpvrx.ui.player.controls.components.tvFocusHighlight
import app.gyrolet.mpvrx.ui.player.controls.components.tvInitialFocus
import app.gyrolet.mpvrx.ui.player.declaredMediaKind
import app.gyrolet.mpvrx.ui.player.shouldUseTextureRendering
import app.gyrolet.mpvrx.ui.theme.AppMotion
import app.gyrolet.mpvrx.ui.theme.playerRippleConfiguration
import app.gyrolet.mpvrx.ui.theme.spacing
import app.gyrolet.mpvrx.utils.device.DeviceFormFactor
import app.gyrolet.mpvrx.utils.logging.Log
import app.gyrolet.mpvrx.utils.storage.FileTypeUtils
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import kotlin.math.abs

@Suppress("CompositionLocalAllowlist")
val LocalPlayerButtonsClickEvent = staticCompositionLocalOf { {} }

fun <T> playerControlsExitAnimationSpec(durationMillis: Int = 300): FiniteAnimationSpec<T> =
  tween(durationMillis = durationMillis, easing = FastOutSlowInEasing)

fun <T> playerControlsEnterAnimationSpec(durationMillis: Int = 100): FiniteAnimationSpec<T> =
  tween(durationMillis = durationMillis, easing = LinearOutSlowInEasing)

/**
 * The full music player with its sheets and panels. PlayerActivity shows it for audio, and the
 * browser's in-app sheet ([inAppSheet]) shows the same screen live while the service keeps playing.
 */
@Composable
@Suppress("ViewModelForwarding")
internal fun AudioPlayerScreen(
  viewModel: PlayerViewModel,
  onBackPress: () -> Unit,
  modifier: Modifier = Modifier,
  titleForControls: () -> String? = { null },
  inAppSheet: InAppMusicSheetState? = null,
) {
  val playerPreferences = koinInject<PlayerPreferences>()
  val appearancePreferences = koinInject<AppearancePreferences>()
  val enableLiquidGlass by appearancePreferences.liquidGlassEnabled.collectAsState()
  val playbackQueue by PlaybackSession.queue.collectAsStateWithLifecycle()
  val activity = LocalActivity.current
  val currentPlaybackItem = playbackQueue.currentItem
  val chapters by viewModel.playbackChapters.collectAsStateWithLifecycle(persistentListOf())
  val playbackSpeed by PlaybackSession.propFloat["speed"].collectAsStateWithLifecycle()
  val configuredDecoder by PlaybackSession.propString["hwdec"].collectAsStateWithLifecycle()
  val activeDecoder by PlaybackSession.propString["hwdec-current"].collectAsStateWithLifecycle()
  val decoder =
    remember(activeDecoder, configuredDecoder) {
      getDecoderFromValue(activeDecoder?.takeIf { it.isNotBlank() } ?: configuredDecoder ?: "auto")
    }
  // Closing a sheet or panel leaves the controls hidden; only a tap brings them back.
  val onOpenSheet: (Sheets) -> Unit =
    remember(viewModel) {
      {
        viewModel.sheetShown.update { _ -> it }
        if (it != Sheets.None) {
          viewModel.hideControls()
          viewModel.panelShown.update { Panels.None }
        }
      }
    }
  val onOpenPanel: (Panels) -> Unit =
    remember(viewModel) {
      {
        viewModel.panelShown.update { _ -> it }
        if (it != Panels.None) {
          viewModel.hideControls()
          viewModel.sheetShown.update { Sheets.None }
        }
      }
    }

  val audioBook by app.gyrolet.mpvrx.ui.player.AudiobookPlayback.book
    .collectAsState()
  val audioPositionState = viewModel.precisePosition.collectAsStateWithLifecycle()
  val audioPendingChapterSeekState = viewModel.pendingChapterSeek.collectAsStateWithLifecycle()
  // Only the chapter index is needed here. Reading the position clock directly re-ran this whole
  // screen every polling tick; a derived index recomposes only when the chapter changes.
  val audioChapterIndex by remember(chapters, currentPlaybackItem, audioBook) {
    derivedStateOf {
      val audioPosition = audioPositionState.value
      val audioTimelinePosition =
        currentPlaybackItem?.audiobook?.let { info ->
          audioBook
            ?.takeIf {
              it.book.id == info.bookId
            }?.positionInBook(info.trackId, (audioPosition * 1000).toLong())
            ?.div(1000f)
        } ?: audioPosition
      viewModel.resolveChapterIndex(chapters, audioTimelinePosition, audioPendingChapterSeekState.value)
    }
  }
  val rawMediaTitle by PlaybackSession.propString["media-title"].collectAsStateWithLifecycle()
  val queuedTitle =
    playbackQueue.currentItem?.title?.takeIf { playbackQueue.isExplicitQueue && it.isNotBlank() }
  val currentTitleForControls by rememberUpdatedState(titleForControls)
  val isYouTubeSource =
    app.gyrolet.mpvrx.utils.media.HttpUtils
      .isYouTubeUrl(currentPlaybackItem?.originalUri)
  val mediaTitle =
    remember(queuedTitle, rawMediaTitle, currentPlaybackItem?.title, isYouTubeSource) {
      sequenceOf(queuedTitle, currentTitleForControls(), rawMediaTitle, currentPlaybackItem?.title)
        .filterNotNull()
        .firstOrNull {
          it.isNotBlank() &&
            (
              !isYouTubeSource ||
                !app.gyrolet.mpvrx.utils.media.HttpUtils
                  .isLikelyJunkTitle(it)
            )
        }
    }

  val sheetShown by viewModel.sheetShown.collectAsState()
  val panel by viewModel.panelShown.collectAsState()
  val subtitles by viewModel.subtitleTracks.collectAsState(persistentListOf())
  val audioTracks by viewModel.audioTracks.collectAsState(persistentListOf())
  val speedPresets by playerPreferences.speedPresets.collectAsState()
  val sortedSpeedPresets = remember(speedPresets) { speedPresets.map { it.toFloat() }.sorted() }

  if (inAppSheet != null) {
    // PlayerActivity closes sheets and panels from its own back handling; the browser does not.
    BackHandler(enabled = sheetShown != Sheets.None || panel != Panels.None) {
      if (panel != Panels.None) onOpenPanel(Panels.None) else onOpenSheet(Sheets.None)
    }
  }

  // Statistics exist only in the video layout. The music player turns every page off, including
  // the one left open there when switching back, and anything mpv opens while it is on screen.
  val advancedPreferences = koinInject<AdvancedPreferences>()
  val visibleStatisticsPage by PlaybackSession.visibleStatisticsPage.collectAsStateWithLifecycle()
  val selectedStatisticsPage by advancedPreferences.enabledStatisticsPage.collectAsState()
  LaunchedEffect(visibleStatisticsPage, selectedStatisticsPage) {
    if (visibleStatisticsPage != 0 || selectedStatisticsPage != 0) PlaybackSession.setStatisticsPage(0)
  }

  // Only sheets and panels sample this layer; the controls would otherwise sample themselves.
  val audioBackdrop = rememberLayerBackdrop()
  Box(modifier = modifier.fillMaxSize()) {
    AudioPlayerControls(
      viewModel = viewModel,
      mediaTitle = mediaTitle,
      onBackPress = onBackPress,
      onOpenSheet = onOpenSheet,
      onOpenPanel = onOpenPanel,
      onSwitchToVideo = {
        if (inAppSheet != null && activity != null) {
          val intent =
            Intent(activity, PlayerActivity::class.java).apply {
              action = MediaPlaybackService.ACTION_OPEN_PLAYER
              putExtra("is_audio", true)
              putExtra("internal_launch", true)
              putExtra(PlayerActivity.EXTRA_PLAYER_PRESENTATION_VIDEO, true)
              flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
          activity.startActivity(intent)
        } else {
          viewModel.setAudioPlayerPresentation(false)
        }
      },
      modifier = if (enableLiquidGlass) Modifier.layerBackdrop(audioBackdrop) else Modifier,
      sheetBackdrop = audioBackdrop.takeIf { enableLiquidGlass },
      inAppSheet = inAppSheet,
    )

    CompositionLocalProvider(
      LocalKyantPlayerBackdrop provides audioBackdrop.takeIf { enableLiquidGlass },
    ) {
      PlayerSheets(
        viewModel = viewModel,
        sheetShown = sheetShown,
        subtitles = subtitles.toImmutableList(),
        onAddSubtitle = viewModel::addSubtitle,
        onToggleSubtitle = viewModel::toggleSubtitle,
        isSubtitleSelected = viewModel::isSubtitleSelected,
        subtitleSelectionIndicator = viewModel::subtitleSelectionIndicator,
        onRemoveSubtitle = viewModel::removeSubtitle,
        audioTracks = audioTracks.toImmutableList(),
        onAddAudio = viewModel::addAudio,
        onSelectAudio = viewModel::selectAudioTrack,
        chapter = chapters.getOrNull(audioChapterIndex),
        chapters = chapters.toImmutableList(),
        onSeekToChapter = {
          chapters.getOrNull(it)?.let(viewModel::seekToPlaybackChapter)
        },
        decoder = decoder,
        onUpdateDecoder = { PlaybackSession.setPropertyString("hwdec", it.value) },
        speed = playbackSpeed ?: playerPreferences.defaultSpeed.get(),
        onSpeedChange = {
          if (currentPlaybackItem?.audiobook !=
            null
          ) {
            app.gyrolet.mpvrx.ui.player.AudiobookPlayback
              .setSpeed(it.toFixed(2))
          } else {
            PlaybackSession.setPropertyFloat("speed", it.toFixed(2))
          }
        },
        onAddSpeedPreset = { playerPreferences.speedPresets += it.toFixed(2).toString() },
        onRemoveSpeedPreset = { playerPreferences.speedPresets -= it.toFixed(2).toString() },
        speedPresets = sortedSpeedPresets,
        onStartSleepTimer = viewModel::startTimer,
        onOpenPanel = onOpenPanel,
        onShowSheet = onOpenSheet,
        onDismissRequest = { onOpenSheet(Sheets.None) },
        statisticsAvailable = false,
      )

      PlayerPanels(
        panelShown = panel,
        viewModel = viewModel,
        onDismissRequest = { onOpenPanel(Panels.None) },
      )
    }
  }
}

@OptIn(
  ExperimentalMaterial3Api::class,
  ExperimentalMaterial3ExpressiveApi::class,
  ExperimentalFoundationApi::class,
  androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)
@Composable
@Suppress("CyclomaticComplexMethod", "ViewModelForwarding")
fun PlayerControls(
  viewModel: PlayerViewModel,
  onBackPress: () -> Unit,
  videoSurface: MPVView? = null,
  modifier: Modifier = Modifier,
  artworkView: View? = null,
  artworkBackdrop: LayerBackdrop? = null,
) {
  val spacing = MaterialTheme.spacing
  val isTelevision = DeviceFormFactor.isTelevision(LocalContext.current)
  val advancedPreferences = koinInject<AdvancedPreferences>()
  val appearancePreferences = koinInject<AppearancePreferences>()
  val aiPreferences = koinInject<AiPreferences>()
  val showMediaExtensions by koinInject<BrowserPreferences>().showExtensionField.collectAsState()
  val aiEnabled by aiPreferences.enabled.collectAsState()
  val realtimeSubsEnabled by aiPreferences.realtimeSubsEnabled.collectAsState()
  val liquidGlassPreference by appearancePreferences.liquidGlassEnabled.collectAsState()
  val liquidGlassInHdr by appearancePreferences.liquidGlassInHdr.collectAsState()
  val hdrOutputPreference by koinInject<DecoderPreferences>().hdrScreenOutput.collectAsState()
  val mediaCodecEmbedPreference by koinInject<DecoderPreferences>().mediaCodecEmbed.collectAsState()
  // Glass needs the video on the Compose-recordable renderer, so this mirrors the renderer choice.
  // When HDR output keeps the video on a native surface ("Liquid glass in HDR" off, or HDR owned by
  // mpv.conf), every player control uses its regular form, exactly as with Liquid Glass off.
  val videoLiquidGlass =
    shouldUseTextureRendering(
      liquidGlass = liquidGlassPreference,
      hdrOutput = hdrOutputPreference,
      liquidGlassInHdr = liquidGlassInHdr,
      mediaCodecEmbed = mediaCodecEmbedPreference,
    )
  val forceDarkButtonBackground by appearancePreferences.forceDarkPlayerButtonsBackground.collectAsState()
  val portraitSeekbarPlacement by appearancePreferences.portraitSeekbarPlacement.collectAsState()
  val landscapeSeekbarPlacement by appearancePreferences.landscapeSeekbarPlacement.collectAsState()
  val portraitPlaybackControlsPlacement by appearancePreferences.portraitPlaybackControlsPlacement.collectAsState()
  val landscapePlaybackControlsPlacement by appearancePreferences.landscapePlaybackControlsPlacement.collectAsState()
  val playerButtonsBackgroundOpacity by appearancePreferences.playerButtonsBackgroundOpacity.collectAsState()
  val playerPreferences = koinInject<PlayerPreferences>()
  val gesturePreferences = koinInject<GesturePreferences>()
  val reduceMotion by playerPreferences.reduceMotion.collectAsState()
  val audioPreferences = koinInject<AudioPreferences>()
  val showSystemStatusBar by playerPreferences.showSystemStatusBar.collectAsState()
  // Insets follow the actual system UI, including bars revealed temporarily in immersive mode.
  val navigationBarRequested by playerPreferences.showSystemNavigationBar.collectAsState()
  val showSystemNavigationBar = navigationBarRequested || WindowInsets.areNavigationBarsVisible
  val showControlsDrawer by playerPreferences.showControlsDrawer.collectAsState()
  val controlsShown by viewModel.controlsShown.collectAsState()
  val controlsInteractionEpoch by viewModel.controlsInteractionEpoch.collectAsState()
  val tvPlayFocusRequester = rememberTvInitialFocusRequester(enabled = controlsShown)
  val statisticsPage by advancedPreferences.enabledStatisticsPage.collectAsState()
  val areControlsLocked by viewModel.areControlsLocked.collectAsState()
  val seekBarShown by viewModel.seekBarShown.collectAsState()
  val paused by PlaybackSession.propBoolean["pause"].collectAsStateWithLifecycle()
  val playbackSessionState by PlaybackSession.state.collectAsStateWithLifecycle()
  var seekRippleRequest by remember(playbackSessionState.generation) { mutableStateOf<SeekRippleRequest?>(null) }
  val duration by PlaybackSession.propInt["duration"].collectAsStateWithLifecycle()
  val playbackQueue by PlaybackSession.queue.collectAsStateWithLifecycle()
  val preciseDuration by viewModel.preciseDuration.collectAsState()
  val scopeAudioTracks by viewModel.audioTracks.collectAsState(persistentListOf())
  val mediaScopesState by viewModel.mediaScopesUiState.collectAsState()
  val currentQueueItem = playbackSessionState.currentItem ?: playbackQueue.currentItem
  val playbackSpeed by PlaybackSession.propFloat["speed"].collectAsStateWithLifecycle()
  val seekbarDuration =
    if (preciseDuration > 0) {
      preciseDuration
    } else if ((duration ?: 0) > 0) {
      duration!!.toFloat()
    } else {
      currentQueueItem?.durationSeconds?.takeIf { it > 0 }?.toFloat() ?: 0f
    }
  val seekState by viewModel.seekState.collectAsState()
  val brightness by viewModel.currentBrightness.collectAsState()
  val doubleTapSeekAmount = seekState.amount
  val showDoubleTapOvals by playerPreferences.showDoubleTapOvals.collectAsState()
  val showSeekTime by playerPreferences.showSeekTimeWhileSeeking.collectAsState()
  val doubleTapSeekAreaWidth by gesturePreferences.doubleTapSeekAreaWidth.collectAsState()
  val seekAreaFraction = (doubleTapSeekAreaWidth / 100f).coerceIn(0.01f, 0.5f)
  val showSeekbarDuringHorizontalSeeking by gesturePreferences.showSeekbarDuringHorizontalSeeking.collectAsState()
  val showBufferedRange by playerPreferences.showBufferedRange.collectAsState()
  val showChapterIndicators by playerPreferences.showChapterIndicators.collectAsState()
  // The buffering pill reads torrent details itself, so stats ticks do not re-run the controls tree.
  val torrentStateHolder = viewModel.torrentState.collectAsState()
  val isOpeningMedia by viewModel.isOpeningMedia.collectAsState()
  val showLoadingCircle by playerPreferences.showLoadingCircle.collectAsState()

  var isSeeking by remember { mutableStateOf(false) }
  // Only whether a swipe-seek runs matters at this level. Reading the update itself here re-ran the
  // whole controls tree for every player update.
  val playerUpdateState = viewModel.playerUpdate.collectAsState()
  val isHorizontalSeekGesture by remember {
    derivedStateOf { playerUpdateState.value is PlayerUpdates.HorizontalSeek }
  }
  // Opening a network item (including link resolution before mpv starts) waits on the network too.
  val openingNetworkStream =
    isOpeningMedia &&
      playbackSessionState.error == null &&
      playbackSessionState.phase != app.gyrolet.mpvrx.ui.player.PlaybackPhase.ERROR &&
      currentQueueItem?.let { item ->
        sequenceOf(item.playableUri, item.originalUri).any { uri ->
          app.gyrolet.mpvrx.utils.media.HttpUtils
            .isNetworkStream(android.net.Uri.parse(uri))
        }
      } == true
  val bufferingState =
    rememberBufferingState(
      // A swipe-seek scrubs like the seekbar does, so its seeks do not flash the spinner either.
      enabled = showLoadingCircle && !isSeeking && !isHorizontalSeekGesture,
      sessionState = playbackSessionState,
      openingNetworkStream = openingNetworkStream,
    )
  val isMpvBuffering = bufferingState.isCacheStall
  val safeAreaWindow by playerPreferences.safeAreaWindow.collectAsState()
  val safeAreaInsetModifier =
    if (safeAreaWindow) {
      Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
    } else {
      Modifier
    }
  // The bottom safe area is reserved whether or not the navigation bar is showing. Following its
  // visibility lifted the whole bottom cluster while Home or Recents revealed the bar and dropped
  // it again on return.
  val bottomSafeAreaInsets =
    WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout).only(WindowInsetsSides.Bottom)
  val navigationBarBottomInsetModifier = Modifier.windowInsetsPadding(bottomSafeAreaInsets)
  // mpv toggles `seeking` for every seek of a scrub, so only the seekbar that needs it reads it.
  val mpvSeekingState = PlaybackSession.propBoolean["seeking"].collectAsStateWithLifecycle()
  // mpv can remain "seeking" until its cache refills. Only active scrubbing suppresses the spinner;
  // a real cache wait stays visible even when the controls have faded out.
  val showBufferingIndicator = bufferingState.visible
  var resetControlsTimestamp by remember { mutableStateOf(0L) }
  val configuredDecoder by PlaybackSession.propString["hwdec"].collectAsStateWithLifecycle()
  val activeDecoder by PlaybackSession.propString["hwdec-current"].collectAsStateWithLifecycle()
  val decoder =
    remember(activeDecoder, configuredDecoder) {
      getDecoderFromValue(activeDecoder?.takeIf { it.isNotBlank() } ?: configuredDecoder ?: "auto")
    }
  val isSpeedNonOne =
    remember(playbackSpeed) {
      abs((playbackSpeed ?: 1f) - 1f) > 0.001f
    }
  val playerTimeToDisappear by playerPreferences.playerTimeToDisappear.collectAsState()
  val chapters by viewModel.playbackChapters.collectAsStateWithLifecycle(persistentListOf())
  val chapterPositionState = viewModel.precisePosition.collectAsStateWithLifecycle()
  val pendingChapterSeekState = viewModel.pendingChapterSeek.collectAsStateWithLifecycle()
  val currentChapter by remember(chapters) {
    androidx.compose.runtime.derivedStateOf {
      viewModel
        .resolveChapterIndex(chapters, chapterPositionState.value, pendingChapterSeekState.value)
        .takeIf { it >= 0 }
    }
  }
  val skipSegments by viewModel.skipSegments.collectAsState(persistentListOf())
  val currentSkippableSegment by viewModel.currentSkippableSegment.collectAsState()
  val showSkipChipAuto by viewModel.showSkipChipAuto.collectAsState()
  val playlistMode by playerPreferences.playlistMode.collectAsState()
  val playlistItems by viewModel.playlistItems.collectAsState()

  val customButtons by viewModel.customButtons.collectAsState()
  val showVideoQualitySelector by viewModel.showVideoQualitySelector.collectAsState()

  val abLoop by viewModel.abLoopState.collectAsState()
  val abLoopA = abLoop.a
  val abLoopB = abLoop.b
  val repeatMode by viewModel.repeatMode.collectAsState()
  val shuffleEnabled by viewModel.shuffleEnabled.collectAsState()
  val transformState by viewModel.transformState.collectAsState()
  val isHdrOutputEnabled by viewModel.isHdrScreenOutputEnabled.collectAsState()
  val isAmbientEnabled by viewModel.isAmbientEnabled.collectAsState()
  val isPostProcessingEnabled by viewModel.isPostProcessingEnabled.collectAsState()
  val motionInterpolationState by viewModel.motionInterpolation.state.collectAsState()
  val isMotionInterpolationEnabled = motionInterpolationState.config.enabled
  val backgroundPlaybackEnabled by playerPreferences.videoBackgroundPlayback.collectAsState()

  // Closing a sheet or panel leaves the controls hidden on touch devices; a TV remote needs
  // them back to keep a focus target.
  val onOpenSheet: (Sheets) -> Unit =
    remember(viewModel, isTelevision) {
      {
        viewModel.sheetShown.update { _ -> it }
        if (it == Sheets.None) {
          if (isTelevision) viewModel.showControls()
        } else {
          viewModel.hideControls()
          viewModel.panelShown.update { Panels.None }
        }
      }
    }

  val onOpenPanel: (Panels) -> Unit =
    remember(viewModel, isTelevision) {
      {
        viewModel.panelShown.update { _ -> it }
        if (it == Panels.None) {
          if (isTelevision) viewModel.showControls()
        } else {
          viewModel.hideControls()
          viewModel.sheetShown.update { Sheets.None }
        }
      }
    }

  val isAudioOnly by viewModel.isAudioOnly.collectAsState()
  val activity = LocalActivity.current as? PlayerActivity
  val currentPlaybackItem = playbackQueue.currentItem
  val playerPresentation by viewModel.playerPresentation.collectAsState()
  val defaultAudioPlayer =
    when (currentPlaybackItem?.declaredMediaKind()) {
      null -> activity?.isCurrentMediaKnownAudio() == true
      DeclaredPlaybackMediaKind.VIDEO -> false
      DeclaredPlaybackMediaKind.AUDIO -> true
      DeclaredPlaybackMediaKind.UNKNOWN -> isAudioOnly || activity?.isCurrentMediaKnownAudio() == true
    }
  val useAudioPlayer = playerPresentation ?: defaultAudioPlayer
  // The album art layer and the volume feedback follow the layout resolved here.
  LaunchedEffect(viewModel, defaultAudioPlayer) { viewModel.onDefaultPlayerLayoutResolved(defaultAudioPlayer) }
  if (useAudioPlayer) {
    AudioPlayerScreen(
      viewModel = viewModel,
      onBackPress = onBackPress,
      modifier = modifier,
      titleForControls = { activity?.getTitleForControls() },
    )
    return
  }
  // Audio here shows album art from its own layer, which glass samples without a video renderer.
  val enableLiquidGlass = if (defaultAudioPlayer) liquidGlassPreference else videoLiquidGlass

  val playerActivity = LocalActivity.current as PlayerActivity
  val configuration = LocalConfiguration.current
  var playerBounds by remember { mutableStateOf(IntSize.Zero) }
  val isPortrait =
    remember(configuration.orientation, playerBounds) {
      if (playerBounds != IntSize.Zero) {
        playerBounds.width < playerBounds.height
      } else {
        configuration.orientation == ORIENTATION_PORTRAIT
      }
    }
  val aspect by viewModel.videoAspect.collectAsState()
  val currentZoom by viewModel.videoZoom.collectAsState()
  val rawMediaTitle by PlaybackSession.propString["media-title"].collectAsStateWithLifecycle()
  val queuedTitle =
    playbackQueue.currentItem?.title?.takeIf { playbackQueue.isExplicitQueue && it.isNotBlank() }
  val defaultMediaTitle =
    remember(queuedTitle, rawMediaTitle, playerActivity, showMediaExtensions) {
      val title =
        queuedTitle
          ?: playerActivity.getTitleForControls().takeIf { it.isNotBlank() }
          ?: rawMediaTitle
      title?.let { rawTitle ->
        val extension = rawTitle.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT)
        if (!showMediaExtensions &&
          (extension in FileTypeUtils.VIDEO_EXTENSIONS || extension in FileTypeUtils.AUDIO_EXTENSIONS)
        ) {
          FileTypeUtils.stripExtension(rawTitle)
        } else {
          rawTitle
        }
      }
    }

  val topRightControlsPref by appearancePreferences.topRightControls.collectAsState()
  val bottomRightControlsPref by appearancePreferences.bottomRightControls.collectAsState()
  val bottomLeftControlsPref by appearancePreferences.bottomLeftControls.collectAsState()
  val portraitBottomControlsPref by appearancePreferences.portraitBottomControls.collectAsState()

  val (configuredTopRightButtons, configuredBottomRightButtons, configuredBottomLeftButtons) =
    remember(
      topRightControlsPref,
      bottomRightControlsPref,
      bottomLeftControlsPref,
    ) {
      val usedButtons = mutableSetOf<app.gyrolet.mpvrx.preferences.PlayerButton>()
      val topR = appearancePreferences.parseButtons(topRightControlsPref, usedButtons)
      val bottomR = appearancePreferences.parseButtons(bottomRightControlsPref, usedButtons)
      val bottomL = appearancePreferences.parseButtons(bottomLeftControlsPref, usedButtons)
      listOf(topR, bottomR, bottomL)
    }

  val configuredPortraitBottomButtons =
    remember(portraitBottomControlsPref) {
      appearancePreferences.parseButtons(portraitBottomControlsPref, mutableSetOf())
    }
  val hasPlaylistSupport = viewModel.hasPlaylistSupport()

  fun visibleLayoutButtons(
    buttons: List<PlayerButton>,
    portrait: Boolean,
  ) = buttons.filter { button ->
    when (button) {
      PlayerButton.VIDEO_QUALITY -> showVideoQualitySelector
      PlayerButton.CURRENT_CHAPTER -> portrait || chapters.isNotEmpty()
      PlayerButton.PICTURE_IN_PICTURE -> !isAudioOnly
      PlayerButton.SHUFFLE -> hasPlaylistSupport
      else -> true
    }
  }
  val topRightButtons = visibleLayoutButtons(configuredTopRightButtons, false)
  val bottomRightButtons = visibleLayoutButtons(configuredBottomRightButtons, false)
  val bottomLeftButtons = visibleLayoutButtons(configuredBottomLeftButtons, false)
  val portraitBottomButtons = visibleLayoutButtons(configuredPortraitBottomButtons, true)
  val landscapeHasConfiguredQualityButton =
    remember(topRightButtons, bottomRightButtons, bottomLeftButtons) {
      PlayerButton.VIDEO_QUALITY in topRightButtons ||
        PlayerButton.VIDEO_QUALITY in bottomRightButtons ||
        PlayerButton.VIDEO_QUALITY in bottomLeftButtons
    }
  val portraitHasConfiguredQualityButton = PlayerButton.VIDEO_QUALITY in portraitBottomButtons
  val playerDrawerButtons =
    remember(
      showVideoQualitySelector,
      chapters,
      isAudioOnly,
      hasPlaylistSupport,
    ) {
      allPlayerButtons.filter { button ->
        when (button) {
          PlayerButton.PICTURE_IN_PICTURE -> !isAudioOnly
          PlayerButton.VIDEO_QUALITY -> showVideoQualitySelector
          PlayerButton.SHUFFLE -> hasPlaylistSupport
          else -> true
        }
      }
    }

  var showUnlockOnLeft by remember { mutableStateOf(true) }
  var isPlayerDrawerShown by remember { mutableStateOf(false) }
  LaunchedEffect(showControlsDrawer, areControlsLocked) {
    if (areControlsLocked || !showControlsDrawer) {
      val wasOpen = isPlayerDrawerShown
      isPlayerDrawerShown = false
      if (wasOpen && !areControlsLocked) viewModel.showControls()
    }
  }
  val setPlayerDrawerShown: (Boolean) -> Unit = { visible ->
    if (visible && showControlsDrawer && !areControlsLocked) {
      isPlayerDrawerShown = true
      viewModel.dismissAdjustmentOverlays()
      viewModel.hideControls()
    } else if (!visible && isPlayerDrawerShown) {
      isPlayerDrawerShown = false
      if (isTelevision && viewModel.sheetShown.value == Sheets.None && viewModel.panelShown.value == Panels.None) {
        viewModel.showControls()
      }
    }
  }
  val isBrightnessSliderShown by viewModel.isBrightnessSliderShown.collectAsState()
  val isVolumeSliderShown by viewModel.isVolumeSliderShown.collectAsState()
  val showVolumeGestureOverlay by playerPreferences.showVolumeGestureOverlay.collectAsState()
  val showBrightnessGestureOverlay by playerPreferences.showBrightnessGestureOverlay.collectAsState()
  val areSlidersShown =
    (isBrightnessSliderShown && showBrightnessGestureOverlay) ||
      (isVolumeSliderShown && showVolumeGestureOverlay)
  val hasLoadedVideo =
    playbackSessionState.phase == PlaybackPhase.READY || playbackSessionState.phase == PlaybackPhase.BACKGROUND
  val configuredTitle =
    if (hasLoadedVideo) {
      rememberConfiguredVideoTitle(
        playbackGeneration = playbackSessionState.generation,
        visible = isPlayerDrawerShown || (controlsShown && (isTelevision || (!areControlsLocked && !areSlidersShown))),
      )
    } else {
      null
    }
  val mediaTitle = configuredTitle ?: defaultMediaTitle
  // The auto-hide timer keeps running through a swipe-seek, even while paused.
  val isPlayingForAutoHide = paused == false || isHorizontalSeekGesture

  LaunchedEffect(
    controlsShown,
    controlsInteractionEpoch,
    isPlayingForAutoHide,
    isSeeking,
    resetControlsTimestamp,
    areControlsLocked,
    isAudioOnly,
    isPlayerDrawerShown,
  ) {
    if (!isTelevision &&
      !isAudioOnly &&
      controlsShown &&
      isPlayingForAutoHide &&
      !isSeeking &&
      !isPlayerDrawerShown
    ) {
      // Use 2 second delay when controls are locked, otherwise use user preference
      val delayTime = if (areControlsLocked) 2000L else playerTimeToDisappear.toLong()
      delay(delayTime)
      viewModel.hideControls()
    }
  }

  val videoOpenAnim by playerPreferences.videoOpenAnimation.collectAsState()
  val animSpeed by playerPreferences.animationSpeed.collectAsState()
  val controlsAnimStyle by playerPreferences.controlsAnimStyle.collectAsState()
  val playbackReady =
    playbackSessionState.phase == PlaybackPhase.READY || playbackSessionState.phase == PlaybackPhase.BACKGROUND
  val videoStarting =
    !defaultAudioPlayer &&
      (
        isOpeningMedia ||
          playbackSessionState.phase == PlaybackPhase.LOADING ||
          (playbackReady && playbackSessionState.playbackStartedAtMs == null)
      )
  // Keep the controls usable without animating layouts while the renderer is starting.
  val controlsStyle =
    if (videoStarting ||
      reduceMotion ||
      AppMotion.shouldReduceMotion()
    ) {
      ControlsAnimationStyle.None
    } else {
      controlsAnimStyle
    }
  val controlsMotion = remember(controlsStyle, animSpeed) { PlayerControlsMotion(controlsStyle, animSpeed) }
  val videoOpenedAtMs =
    playbackSessionState.playbackStartedAtMs.takeIf {
      playbackReady &&
        !videoStarting &&
        !defaultAudioPlayer
    }

  val transparentOverlay by animateFloatAsState(
    if (controlsShown && !areControlsLocked && !areSlidersShown) .8f else 0f,
    animationSpec =
      if (controlsStyle == ControlsAnimationStyle.None) {
        snap()
      } else if (controlsShown && !areControlsLocked && !areSlidersShown) {
        playerControlsEnterAnimationSpec(controlsMotion.enterMs)
      } else {
        playerControlsExitAnimationSpec(controlsMotion.exitMs)
      },
    label = "controls_transparent_overlay",
  )

  // Vignette behind the top and bottom bars. Fades with the bars instead of sliding, so it stays
  // anchored to the frame edges whatever animation style the bars themselves use.
  val edgeVignetteAlpha by animateFloatAsState(
    if (controlsShown && !areControlsLocked && !areSlidersShown) {
      if (enableLiquidGlass) 0.6f else 1f
    } else {
      0f
    },
    animationSpec =
      if (controlsStyle == ControlsAnimationStyle.None) {
        snap()
      } else if (controlsShown && !areControlsLocked && !areSlidersShown) {
        playerControlsEnterAnimationSpec(controlsMotion.enterMs)
      } else {
        playerControlsExitAnimationSpec(controlsMotion.exitMs)
      },
    label = "controls_edge_vignette",
  )

  val glassSource = rememberVideoGlassSource(videoSurface)
  val videoSurfaceReady = videoSurface?.surfaceReady?.collectAsState()?.value == true
  val videoFrameReady = videoSurface?.textureFrameReadyState?.collectAsState()?.value == true
  // Recreate the recorder when the source or color space changes so it cannot replay stale frames.
  val videoBackdrop =
    key(glassSource, isHdrOutputEnabled, liquidGlassInHdr) {
      rememberLayerBackdrop(onDraw = { with(glassSource) { drawVideo() } })
    }
  // Audio has no picture in mpv's output, only the album art layer PlayerActivity shows under the
  // OSD layer. The glass samples that recording, live, the same way as the video's GPU layer.
  val artworkGlassSource = rememberViewGlassSource(artworkView, artworkBackdrop)
  val artworkGlassBackdrop =
    key(artworkGlassSource) {
      rememberLayerBackdrop(onDraw = { with(artworkGlassSource) { drawVideo() } })
    }
  val activeGlassSource = if (defaultAudioPlayer) artworkGlassSource else glassSource
  val playerKyantBackdrop =
    if (defaultAudioPlayer) {
      artworkGlassBackdrop.takeIf { enableLiquidGlass && artworkGlassSource.scene != null }
    } else {
      videoBackdrop.takeIf {
        enableLiquidGlass &&
          (!isHdrOutputEnabled || liquidGlassInHdr) &&
          videoSurface?.isTextureSurface == true &&
          videoSurfaceReady &&
          videoFrameReady &&
          glassSource.scene != null
      }
    }

  if (isTelevision) {
    val tvSheetShown by viewModel.sheetShown.collectAsState()
    val tvPanelShown by viewModel.panelShown.collectAsState()
    val tvSubtitles by viewModel.subtitleTracks.collectAsState(persistentListOf())
    val tvAudioTracks by viewModel.audioTracks.collectAsState(persistentListOf())
    val tvSpeedPresets by playerPreferences.speedPresets.collectAsState()
    val tvSortedSpeedPresets = remember(tvSpeedPresets) { tvSpeedPresets.map { it.toFloat() }.sorted() }
    val tvChapterStarts = remember(chapters) { chapters.map { it.start } }
    val tvVolumeVisible by viewModel.isVolumeSliderShown.collectAsState()
    val tvShowVolumeOverlay by playerPreferences.showVolumeGestureOverlay.collectAsState()
    val tvVolumeTimestamp by viewModel.volumeSliderTimestamp.collectAsState()
    val tvVolume by viewModel.currentVolume.collectAsState()
    val tvVolumePercent by viewModel.currentVolumePercent.collectAsState()
    val tvMpvVolume by PlaybackSession.propInt["volume"].collectAsStateWithLifecycle()
    val tvSwapVolumeAndBrightness by playerPreferences.swapVolumeAndBrightness.collectAsState()
    val tvVolumeMotion = if (tvSwapVolumeAndBrightness) controlsMotion.right else controlsMotion.left
    val tvVolumeBoostCap by audioPreferences.volumeBoostCap.collectAsState()
    val tvDisplayVolumeAsPercentage by playerPreferences.displayVolumeAsPercentage.collectAsState()
    // Some TV remotes send volume keys to Android instead of to this Activity.
    // Observe actual system-stream changes as well as the handled key events.
    DisposableEffect(playerActivity, viewModel) {
      val audio = playerActivity.getSystemService(android.content.Context.AUDIO_SERVICE) as AudioManager
      var lastVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
      val volumeObserver =
        object : ContentObserver(Handler(Looper.getMainLooper())) {
          override fun onChange(selfChange: Boolean) {
            val observedVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            if (observedVolume != lastVolume) {
              lastVolume = observedVolume
              if (viewModel.currentVolume.value != observedVolume) {
                viewModel.syncCurrentVolumeState()
                viewModel.displayVolumeSlider()
              }
            }
          }
        }
      playerActivity.contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, volumeObserver)
      onDispose { playerActivity.contentResolver.unregisterContentObserver(volumeObserver) }
    }
    // The regular volume slider is below the TV-only return; keep its timing identical here.
    LaunchedEffect(tvVolumeTimestamp) {
      if (tvVolumeVisible && tvVolumeTimestamp > 0L) {
        delay(1_000L)
        viewModel.isVolumeSliderShown.value = false
      }
    }

    CompositionLocalProvider(
      LocalPlayerHdrOutputEnabled provides isHdrOutputEnabled,
      LocalPlayerLiquidGlassActive provides enableLiquidGlass,
      LocalForceDarkPlayerButtonsBackground provides forceDarkButtonBackground,
    ) {
      PlayerControlsContentTheme {
        Box(
          modifier =
            modifier
              .fillMaxSize()
              .clipToBounds()
              .onSizeChanged { playerBounds = it },
        ) {
          if (playerKyantBackdrop != null) {
            VideoGlassBackdropSource(activeGlassSource, playerKyantBackdrop)
          }
          VideoOpenAnimationOverlay(
            style = videoOpenAnim,
            speedMultiplier = animSpeed,
            playbackStartedAtMs = videoOpenedAtMs,
          )
          key(playbackSessionState.generation) {
            DoubleTapToSeekOvals(
              amount = doubleTapSeekAmount,
              showOvals = false,
              showSeekIcon = true,
              showSeekTime = true,
              rippleRequest = null,
              seekAreaFraction = seekAreaFraction,
            )
          }
          // Status HUD remains visible even after playback controls fade away.
          PersistentStatusHud(
            viewModel = viewModel,
            preferences = playerPreferences,
            durationSeconds = seekbarDuration,
            playbackSpeed = playbackSpeed ?: 1f,
          )

          MediaScopesOverlay(
            viewModel = viewModel,
            audioTracks = scopeAudioTracks.toImmutableList(),
            durationSeconds = seekbarDuration,
            modifier = Modifier.fillMaxSize(),
          )

          CompositionLocalProvider(LocalKyantPlayerBackdrop provides playerKyantBackdrop) {
            TvPlayerControls(
              viewModel = viewModel,
              controlsShown = controlsShown,
              overlayOpen = tvSheetShown != Sheets.None || tvPanelShown != Panels.None,
              paused = paused == true,
              mediaTitle = mediaTitle,
              chapterTitle = currentChapter?.let(chapters::getOrNull)?.name,
              durationSeconds = seekbarDuration,
              chapterStarts = if (showChapterIndicators) tvChapterStarts else emptyList(),
              showBufferedRange = showBufferedRange,
              hasSubtitles = true,
              hasAudioTracks = tvAudioTracks.isNotEmpty(),
              hasChapters = chapters.isNotEmpty(),
              showQualityButton = showVideoQualitySelector,
              playbackSpeed = playbackSpeed ?: 1f,
              decoder = decoder,
              skipSegmentLabel = currentSkippableSegment?.type?.labelRes?.let { stringResource(it) },
              showBuffering = showBufferingIndicator,
              autoHideMillis = playerTimeToDisappear.toLong(),
              onOpenSheet = onOpenSheet,
            )
          }

          PlayerSheets(
            viewModel = viewModel,
            sheetShown = tvSheetShown,
            subtitles = tvSubtitles.toImmutableList(),
            onAddSubtitle = viewModel::addSubtitle,
            onToggleSubtitle = viewModel::toggleSubtitle,
            isSubtitleSelected = viewModel::isSubtitleSelected,
            subtitleSelectionIndicator = viewModel::subtitleSelectionIndicator,
            onRemoveSubtitle = viewModel::removeSubtitle,
            audioTracks = tvAudioTracks.toImmutableList(),
            onAddAudio = viewModel::addAudio,
            onSelectAudio = viewModel::selectAudioTrack,
            chapter = currentChapter?.let(chapters::getOrNull),
            chapters = chapters.toImmutableList(),
            onSeekToChapter = {
              chapters.getOrNull(it)?.let(viewModel::seekToPlaybackChapter)
            },
            decoder = decoder,
            onUpdateDecoder = { PlaybackSession.setPropertyString("hwdec", it.value) },
            speed = playbackSpeed ?: playerPreferences.defaultSpeed.get(),
            onSpeedChange = { PlaybackSession.setPropertyFloat("speed", it.toFixed(2)) },
            onAddSpeedPreset = { playerPreferences.speedPresets += it.toFixed(2).toString() },
            onRemoveSpeedPreset = { playerPreferences.speedPresets -= it.toFixed(2).toString() },
            speedPresets = tvSortedSpeedPresets,
            onStartSleepTimer = viewModel::startTimer,
            onOpenPanel = onOpenPanel,
            onShowSheet = onOpenSheet,
            onDismissRequest = { onOpenSheet(Sheets.None) },
          )
          PlayerPanels(
            panelShown = tvPanelShown,
            viewModel = viewModel,
            onDismissRequest = { onOpenPanel(Panels.None) },
          )
          AnimatedVisibility(
            visible = tvVolumeVisible && tvShowVolumeOverlay,
            enter = tvVolumeMotion.enter,
            exit = tvVolumeMotion.exit,
            modifier =
              Modifier
                .align(if (tvSwapVolumeAndBrightness) Alignment.CenterEnd else Alignment.CenterStart)
                .padding(horizontal = 48.dp),
          ) {
            val currentBoost = (tvMpvVolume ?: 100) - 100
            val showBoost = tvVolumeBoostCap > 0 || currentBoost > 0
            VolumeSlider(
              tvVolume,
              volumePercentage = tvVolumePercent,
              mpvVolume = tvMpvVolume ?: 100,
              range = 0..viewModel.maxVolume,
              boostRange = if (showBoost) 0..maxOf(tvVolumeBoostCap, currentBoost) else null,
              displayAsPercentage = tvDisplayVolumeAsPercentage,
            )
          }
        }
      }
    }
    return
  }

  val renderLandscapeButton: @Composable (PlayerButton) -> Unit = { button ->
    RenderPlayerButton(
      button = button,
      chapters = chapters,
      currentChapter = currentChapter,
      isPortrait = false,
      isSpeedNonOne = isSpeedNonOne,
      currentZoom = currentZoom,
      aspect = aspect,
      mediaTitle = mediaTitle,
      decoder = decoder,
      playbackSpeed = playbackSpeed ?: 1f,
      onBackPress = onBackPress,
      onOpenSheet = onOpenSheet,
      onOpenPanel = onOpenPanel,
      viewModel = viewModel,
      activity = playerActivity,
      buttonSize = LandscapeActionSize,
      // Compact rendering belongs to drawer tiles; player controls retain live labels and expansion.
      compact = false,
    )
  }

  CompositionLocalProvider(
    LocalKyantPlayerBackdrop provides playerKyantBackdrop,
    LocalPlayerHdrOutputEnabled provides isHdrOutputEnabled,
    LocalPlayerLiquidGlassActive provides enableLiquidGlass,
    LocalForceDarkPlayerButtonsBackground provides forceDarkButtonBackground,
    LocalPlayerButtonsOpacity provides playerButtonsBackgroundOpacity.coerceIn(0f, 1f),
  ) {
    PlayerControlsContentTheme {
      GestureHandler(
        viewModel = viewModel,
        externalPanelShown = isPlayerDrawerShown,
        onDismissExternalPanel = { setPlayerDrawerShown(false) },
        onLockedTouchSideChanged = { isLeft ->
          showUnlockOnLeft = isLeft
          resetControlsTimestamp = System.currentTimeMillis()
        },
        onSeekRipple = { seekRippleRequest = it },
        modifier =
          modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { playerBounds = it },
      ) {
        key(playbackSessionState.generation) {
          DoubleTapToSeekOvals(
            amount = doubleTapSeekAmount,
            showOvals = showDoubleTapOvals,
            showSeekIcon = showSeekTime,
            showSeekTime = showSeekTime,
            rippleRequest = seekRippleRequest,
            seekAreaFraction = seekAreaFraction,
          )
        }

        VideoOpenAnimationOverlay(
          style = videoOpenAnim,
          speedMultiplier = animSpeed,
          playbackStartedAtMs = videoOpenedAtMs,
        )
        if (enableLiquidGlass && playerKyantBackdrop != null) {
          VideoGlassBackdropSource(activeGlassSource, playerKyantBackdrop)
        }
        if (brightness < 0) {
          Box(
            modifier =
              Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = -brightness }
                .background(Color.Black)
                .zIndex(0f),
          )
        }
        // Keep this outside the controls' AnimatedVisibility / constraint layout.
        PersistentStatusHud(
          viewModel = viewModel,
          preferences = playerPreferences,
          durationSeconds = seekbarDuration,
          playbackSpeed = playbackSpeed ?: 1f,
        )

        MediaScopesOverlay(
          viewModel = viewModel,
          audioTracks = scopeAudioTracks.toImmutableList(),
          durationSeconds = seekbarDuration,
          modifier = Modifier.fillMaxSize(),
        )

        CompositionLocalProvider(
          LocalRippleConfiguration provides playerRippleConfiguration,
          LocalPlayerButtonsClickEvent provides { resetControlsTimestamp = System.currentTimeMillis() },
          LocalKyantPlayerBackdrop provides playerKyantBackdrop,
          LocalForceDarkPlayerButtonsBackground provides forceDarkButtonBackground,
          LocalContentColor provides MaterialTheme.colorScheme.onSurface,
        ) {
          CompositionLocalProvider(
            LocalLayoutDirection provides LayoutDirection.Ltr,
          ) {
            val density = LocalDensity.current
            // One cache per orientation, so a rotation bounce on resume reuses real heights instead of fallbacks.
            val portraitHeights = remember { BottomClusterHeights() }
            val landscapeHeights = remember { BottomClusterHeights() }
            val bottomHeights = if (isPortrait) portraitHeights else landscapeHeights

            ConstraintLayout(
              modifier =
                Modifier
                  .fillMaxSize()
                  .drawBehind {
                    if (reduceMotion && !enableLiquidGlass && transparentOverlay > 0f) {
                      drawRect(FullScreenScrimBrush, alpha = transparentOverlay)
                    }
                    // Only while the bars are up, and only at the edges, so the frame stays clean.
                    if (edgeVignetteAlpha > 0f) {
                      drawRect(ControlsEdgeVignetteBrush, alpha = edgeVignetteAlpha)
                    }
                  }.then(safeAreaInsetModifier)
                  .then(navigationBarBottomInsetModifier),
            ) {
              val topControls = createRef()
              val (volumeSlider, brightnessSlider) = createRefs()
              val unlockControlsButton = createRef()
              val bottomRightControls = createRef()
              val playerPauseButton = createRef()
              val bufferingIndicator = createRef()
              val skipSegmentChip = createRef()
              val seekbar = createRef()
              val (playerUpdates) = createRefs()
              val (customLeftButtonsRef, customRightButtonsRef) = createRefs()
              val customButtonsPortraitRef = createRef()

              val automaticQualityButton =
                showVideoQualitySelector &&
                  !(if (isPortrait) portraitHasConfiguredQualityButton else landscapeHasConfiguredQualityButton)
              val hasBottomActions =
                automaticQualityButton ||
                  (
                    if (isPortrait) {
                      portraitBottomButtons.isNotEmpty()
                    } else {
                      bottomLeftButtons.isNotEmpty() || bottomRightButtons.isNotEmpty()
                    }
                  )
              val controlsWidth =
                if (playerBounds.width >
                  0
                ) {
                  with(density) { playerBounds.width.toDp() }
                } else {
                  configuration.screenWidthDp.dp
                }
              val hasPlaylistControls =
                playlistMode && (playlistItems.size > 1 || viewModel.getPlaylistTotalCount() > 1)
              val playbackControlsPlacement =
                if (isPortrait) portraitPlaybackControlsPlacement else landscapePlaybackControlsPlacement
              val sharedLandscapeRow = !isPortrait && playbackControlsPlacement != PlaybackControlsPlacement.Center
              val playbackGeometry =
                resolvePlaybackControlsGeometry(
                  width = controlsWidth,
                  spacing = spacing,
                  landscape = sharedLandscapeRow,
                )
              val playPauseSize = playbackGeometry.playPauseSize
              val skipButtonSize = playbackGeometry.skipButtonSize
              val playbackButtonGap = playbackGeometry.buttonGap
              val playbackShadowRoom = if (enableLiquidGlass) PlaybackShadowRoom else 0.dp
              val fullWidthPlaybackRow = isPortrait && hasPlaylistControls
              val landscapePlaybackWidth =
                if (hasPlaylistControls) playPauseSize + skipButtonSize * 2 + playbackButtonGap * 2 else playPauseSize
              val bottomLayout =
                resolveBottomControlsLayout(
                  seekbarPlacement = if (isPortrait) portraitSeekbarPlacement else landscapeSeekbarPlacement,
                  hasButtons = hasBottomActions,
                  playbackControlsPlacement = playbackControlsPlacement,
                  sharedLandscapeRow = sharedLandscapeRow,
                )
              val hasRightButtons =
                automaticQualityButton ||
                  (if (isPortrait) portraitBottomButtons.isNotEmpty() else bottomRightButtons.isNotEmpty())
              val separateBottomActions =
                if (isPortrait) hasRightButtons else !sharedLandscapeRow && hasBottomActions
              val bottomStack = bottomLayout.bottomToTop

              fun measured(
                px: Int,
                fallback: Dp,
              ): Dp = if (px == UNMEASURED_HEIGHT) fallback else with(density) { px.toDp() }
              val buttonsHeight =
                if (separateBottomActions) {
                  measured(
                    bottomHeights.rightButtons,
                    BottomClusterFallbackRowHeight,
                  )
                } else {
                  0.dp
                }

              fun bandHeight(slot: BottomSlot): Dp =
                when (slot) {
                  BottomSlot.Buttons -> buttonsHeight
                  BottomSlot.Seekbar -> measured(bottomHeights.seekbar, BottomClusterFallbackRowHeight)
                  BottomSlot.Playback -> measured(bottomHeights.playback, playPauseSize + playbackShadowRoom * 2)
                }

              // Keep the seekbar close to its controls. Bands come from remembered heights, so a
              // layer leaving the layout (buffering, volume/brightness sliders, hidden controls) moves nothing.
              fun portraitInset(slot: BottomSlot?): Dp =
                if (isPortrait) portraitGlassShadowRoom(slot, enableLiquidGlass) else 0.dp

              // The lowest visible surface rests on the bottom safe area, with no extra gap below it.
              // Its transparent glass shadow room may extend into the inset.
              val lowestBand = bottomStack.firstOrNull { bandHeight(it) > 0.dp }
              val topmostBand = bottomStack.lastOrNull { bandHeight(it) > 0.dp }
              val restingEdge = -portraitInset(lowestBand)
              // A thin or missing safe area (no navigation bar, or a hidden gesture bar that reports no
              // height) left that surface on the screen edge. It keeps a minimum gap instead: the top
              // bar's margin in landscape, so both edges match, and the section gap in portrait, where
              // the top bar sits lower to clear the cutout.
              val lowestBandShadowRoom =
                when {
                  isPortrait -> portraitInset(lowestBand)
                  lowestBand == BottomSlot.Playback -> playbackShadowRoom
                  else -> 0.dp
                }
              // The landscape seekbar centres its track and timers in its touch row, which already
              // keeps them that far off the edge; lifting the row as well floated it above the top bar.
              val lowestBandClearsEdge = !isPortrait && lowestBand == BottomSlot.Seekbar
              val bottomSafeArea = with(density) { bottomSafeAreaInsets.getBottom(density).toDp() }
              val minimumBottomGap = if (isPortrait) PortraitSectionGap else spacing.small
              val visibleBottomGap = bottomSafeArea + restingEdge + lowestBandShadowRoom
              val clusterEdge =
                if (lowestBandClearsEdge) {
                  restingEdge
                } else {
                  restingEdge + (minimumBottomGap - visibleBottomGap).coerceAtLeast(0.dp)
                }
              val clusterGap = if (isPortrait) PortraitSectionGap else spacing.extraSmall
              // Above a landscape seekbar the custom buttons keep the same gap as the buttons below it:
              // the track sits mid-row, so the row's own room is already on both sides of it.
              val customButtonsGap =
                if (!isPortrait && topmostBand == BottomSlot.Seekbar) clusterGap else spacing.smaller * 2
              val bandCenters = HashMap<BottomSlot, Dp>()
              var nextBandBottom = clusterEdge
              var bottomClusterTop = clusterEdge
              var previousVisibleSlot: BottomSlot? = null
              for (slot in bottomStack) {
                val height = bandHeight(slot)
                if (height > 0.dp && isPortrait && previousVisibleSlot != null) {
                  nextBandBottom -= portraitInset(previousVisibleSlot) + portraitInset(slot)
                }
                bandCenters[slot] = nextBandBottom + height / 2
                if (height > 0.dp) {
                  bottomClusterTop = nextBandBottom + height
                  nextBandBottom = bottomClusterTop + clusterGap
                  previousVisibleSlot = slot
                }
              }
              val idleBandCenter = clusterEdge.coerceAtLeast(0.dp)
              val buttonsBandCenter = createGuidelineFromBottom(bandCenters[BottomSlot.Buttons] ?: idleBandCenter)
              val seekbarBandCenter = createGuidelineFromBottom(bandCenters[BottomSlot.Seekbar] ?: idleBandCenter)
              val playbackBandCenter = createGuidelineFromBottom(bandCenters[BottomSlot.Playback] ?: idleBandCenter)

              fun ConstrainScope.linkInBottomStack(slot: BottomSlot) {
                val center =
                  when (slot) {
                    BottomSlot.Buttons -> buttonsBandCenter
                    BottomSlot.Seekbar -> seekbarBandCenter
                    BottomSlot.Playback -> playbackBandCenter
                  }
                top.linkTo(center)
                bottom.linkTo(center)
              }

              val volume by viewModel.currentVolume.collectAsState()
              val volumePercent by viewModel.currentVolumePercent.collectAsState()
              val mpvVolume by PlaybackSession.propInt["volume"].collectAsStateWithLifecycle()
              val swapVolumeAndBrightness by playerPreferences.swapVolumeAndBrightness.collectAsState()
              val brightnessMotion = if (swapVolumeAndBrightness) controlsMotion.left else controlsMotion.right
              val volumeMotion = if (swapVolumeAndBrightness) controlsMotion.right else controlsMotion.left

              // Slider display duration: 1000ms shown + 300ms exit animation = 1300ms total
              val sliderDisplayDuration = 1000L

              val volumeSliderTimestamp by viewModel.volumeSliderTimestamp.collectAsState()
              val brightnessSliderTimestamp by viewModel.brightnessSliderTimestamp.collectAsState()

              // Track timestamp to restart timer on every gesture event
              LaunchedEffect(volumeSliderTimestamp) {
                if (isVolumeSliderShown && volumeSliderTimestamp > 0) {
                  delay(sliderDisplayDuration)
                  viewModel.isVolumeSliderShown.update { false }
                }
              }

              LaunchedEffect(brightnessSliderTimestamp) {
                if (isBrightnessSliderShown && brightnessSliderTimestamp > 0) {
                  delay(sliderDisplayDuration)
                  viewModel.isBrightnessSliderShown.update { false }
                }
              }

              val navigationBarsPadding =
                if (showSystemNavigationBar && !safeAreaWindow) {
                  WindowInsets.navigationBars.asPaddingValues()
                } else {
                  null
                }
              val navigationStartPaddingModifier =
                navigationBarsPadding?.let { navBarPadding ->
                  Modifier.padding(
                    start = navBarPadding.calculateLeftPadding(LayoutDirection.Ltr),
                  )
                } ?: Modifier
              val navigationEndPaddingModifier =
                navigationBarsPadding?.let { navBarPadding ->
                  Modifier.padding(
                    end = navBarPadding.calculateRightPadding(LayoutDirection.Ltr),
                  )
                } ?: Modifier
              val navigationHorizontalPaddingModifier =
                navigationBarsPadding?.let { navBarPadding ->
                  Modifier.padding(
                    start = navBarPadding.calculateLeftPadding(LayoutDirection.Ltr),
                    end = navBarPadding.calculateRightPadding(LayoutDirection.Ltr),
                  )
                } ?: Modifier

              AnimatedVisibility(
                isBrightnessSliderShown && showBrightnessGestureOverlay,
                enter = brightnessMotion.enter,
                exit = brightnessMotion.exit,
                modifier =
                  Modifier
                    .clickable {
                      viewModel.dismissAdjustmentOverlays()
                      viewModel.showControls()
                    }.constrainAs(brightnessSlider) {
                      if (swapVolumeAndBrightness) {
                        start.linkTo(parent.start, if (isPortrait) spacing.large else spacing.extraLarge)
                      } else {
                        end.linkTo(parent.end, if (isPortrait) spacing.large else spacing.extraLarge)
                      }
                      top.linkTo(parent.top, spacing.larger)
                      bottom.linkTo(parent.bottom, spacing.extraLarge)
                    },
              ) { BrightnessSlider(brightness, 0f..1f, 0f..0.75f) }

              AnimatedVisibility(
                isVolumeSliderShown && showVolumeGestureOverlay,
                enter = volumeMotion.enter,
                exit = volumeMotion.exit,
                modifier =
                  Modifier
                    .clickable {
                      viewModel.dismissAdjustmentOverlays()
                      viewModel.showControls()
                    }.constrainAs(volumeSlider) {
                      if (swapVolumeAndBrightness) {
                        end.linkTo(parent.end, if (isPortrait) spacing.large else spacing.extraLarge)
                      } else {
                        start.linkTo(parent.start, if (isPortrait) spacing.large else spacing.extraLarge)
                      }
                      top.linkTo(parent.top, spacing.larger)
                      bottom.linkTo(parent.bottom, spacing.extraLarge)
                    },
              ) {
                val boostCap by audioPreferences.volumeBoostCap.collectAsState()
                val displayVolumeAsPercentage by playerPreferences.displayVolumeAsPercentage.collectAsState()

                // Show if boost is allowed (boostCap > 0) OR if we are currently boosted (> 100)
                val currentBoost = (mpvVolume ?: 100) - 100
                val showBoost = boostCap > 0 || currentBoost > 0
                val effBoostCap = maxOf(boostCap, currentBoost)

                VolumeSlider(
                  volume,
                  volumePercentage = volumePercent,
                  mpvVolume = mpvVolume ?: 100,
                  range = 0..viewModel.maxVolume,
                  boostRange = if (showBoost) 0..effBoostCap else null,
                  displayAsPercentage = displayVolumeAsPercentage,
                )
              }

              val holdForMultipleSpeed by playerPreferences.holdForMultipleSpeed.collectAsState()
              val currentPlayerUpdate by viewModel.playerUpdate.collectAsState()
              val isHorizontalSeekActive = currentPlayerUpdate is PlayerUpdates.HorizontalSeek
              val isTranslatingSub by viewModel.isTranslatingSub.collectAsState()
              val translationProgress by viewModel.translationProgress.collectAsState()
              val translationStatus by viewModel.translationStatus.collectAsState()
              val translatingTrackName by viewModel.translatingTrackName.collectAsState()
              val isRealtimeSubsActive by viewModel.isRealtimeSubsActive.collectAsState()
              val realtimeSubsLanguage by viewModel.realtimeSubsLanguage.collectAsState()
              val realtimeSubsStatus by viewModel.realtimeSubsStatus.collectAsState()
              val isGeneratingSubtitles by viewModel.isGeneratingSubtitles.collectAsState()
              val subtitleGenerationProgress by viewModel.subtitleGenerationProgress.collectAsState()
              val subtitleGenerationStatus by viewModel.subtitleGenerationStatus.collectAsState()

              // Overlay visibility — Groups 2 & 5
              val showHoldSpeedOverlay by playerPreferences.showHoldSpeedOverlay.collectAsState()
              val showAspectRatioOverlay by playerPreferences.showAspectRatioOverlay.collectAsState()
              val showZoomLevelOverlay by playerPreferences.showZoomLevelOverlay.collectAsState()
              val showRepeatShuffleOverlay by playerPreferences.showRepeatShuffleOverlay.collectAsState()
              val showActionFeedbackOverlay by playerPreferences.showActionFeedbackOverlay.collectAsState()
              val showResumeIndicatorOverlay by playerPreferences.showResumeIndicatorOverlay.collectAsState()
              val showProviderStatusOverlay by playerPreferences.showProviderStatusOverlay.collectAsState()

              // Determines whether the center action-pill should be visible for the current update.
              // Each update type is gated by its own toggle so the user can silence individual
              // categories without affecting the others or the underlying gesture behaviour.
              val shouldShowPlayerUpdate =
                when (currentPlayerUpdate) {
                  is PlayerUpdates.MultipleSpeed -> showHoldSpeedOverlay
                  is PlayerUpdates.DynamicSpeedControl -> showHoldSpeedOverlay
                  is PlayerUpdates.AspectRatio -> showAspectRatioOverlay
                  is PlayerUpdates.VideoZoom -> showZoomLevelOverlay
                  is PlayerUpdates.SubtitleZoom -> showZoomLevelOverlay
                  is PlayerUpdates.RepeatMode -> showActionFeedbackOverlay
                  is PlayerUpdates.Shuffle -> showRepeatShuffleOverlay
                  is PlayerUpdates.ShowText -> showActionFeedbackOverlay
                  is PlayerUpdates.ProviderStatusText -> showProviderStatusOverlay
                  is PlayerUpdates.ResumedFrom -> showResumeIndicatorOverlay
                  is PlayerUpdates.ResumeAvailable -> true
                  is PlayerUpdates.StartedAfresh -> showResumeIndicatorOverlay
                  is PlayerUpdates.HorizontalSeek -> showActionFeedbackOverlay
                  is PlayerUpdates.FrameInfo -> true // Groups 3/4 — not in scope
                  is PlayerUpdates.None -> false
                }
              val aspectRatio by viewModel.videoAspect.collectAsState()
              val currentAspectRatio by viewModel.currentAspectRatio.collectAsState()
              val videoZoom by viewModel.videoZoom.collectAsState()

              val areButtonsVisible = controlsShown && !areControlsLocked && !areSlidersShown
              val seekbarVisible =
                (controlsShown || if (isHorizontalSeekActive) showSeekbarDuringHorizontalSeeking else seekBarShown) &&
                  !areControlsLocked &&
                  !areSlidersShown
              val leftCustomButtons = remember(customButtons) { customButtons.filter { it.isLeft } }
              val rightCustomButtons = remember(customButtons) { customButtons.filterNot { it.isLeft } }
              val showLandscapeLeftCustomButtons = areButtonsVisible && !isPortrait && leftCustomButtons.isNotEmpty()
              val showLandscapeRightCustomButtons = areButtonsVisible && !isPortrait && rightCustomButtons.isNotEmpty()
              val showPortraitCustomButtons = areButtonsVisible && isPortrait && customButtons.isNotEmpty()
              // Custom rows carry transparent padding for liquid-glass shadows; offset it so the visible
              // pills have twice the old 8dp clearance, independently of the tighter seekbar gaps.
              val customRowBottomOffset = bottomClusterTop + customButtonsGap - CustomButtonsRowInsetVertical
              val customRowEdgeMargin = spacing.large - CustomButtonsRowInsetHorizontal
              val hasCustomRowInOrientation =
                if (isPortrait) {
                  customButtons.isNotEmpty()
                } else {
                  (
                    leftCustomButtons.isNotEmpty() ||
                      rightCustomButtons.isNotEmpty()
                  )
                }
              val customRowRestingHeight =
                (
                  maxOf(
                    if (!isPortrait && leftCustomButtons.isNotEmpty()) {
                      measured(bottomHeights.leftCustomRow, CustomButtonsRowFallbackHeight)
                    } else {
                      0.dp
                    },
                    if ((!isPortrait && rightCustomButtons.isNotEmpty()) ||
                      (isPortrait && customButtons.isNotEmpty())
                    ) {
                      measured(bottomHeights.rightCustomRow, CustomButtonsRowFallbackHeight)
                    } else {
                      0.dp
                    },
                  ) - CustomButtonsRowInsetVertical * 2
                ).coerceAtLeast(0.dp)
              // Keep the skip marker anchored at its resting clearance above the bottom controls
              // cluster whether controls are visible or hidden (#986).
              val skipChipBottomOffset =
                bottomClusterTop +
                  if (hasCustomRowInOrientation) {
                    customButtonsGap + customRowRestingHeight + spacing.smaller
                  } else {
                    spacing.smaller
                  }

              val skipChipVisible =
                currentSkippableSegment != null &&
                  !areSlidersShown &&
                  ((controlsShown && !areControlsLocked) || showSkipChipAuto)

              var updateInteracting by remember(currentPlayerUpdate) { mutableStateOf(false) }
              LaunchedEffect(currentPlayerUpdate, aspectRatio, videoZoom, updateInteracting) {
                if (updateInteracting) return@LaunchedEffect
                // Held gestures own their chips. A swipe-seek chip lasts as long as the swipe; its
                // GestureHandler dismisses it shortly after the finger lifts.
                if (currentPlayerUpdate is PlayerUpdates.MultipleSpeed ||
                  currentPlayerUpdate is PlayerUpdates.DynamicSpeedControl ||
                  currentPlayerUpdate is PlayerUpdates.HorizontalSeek ||
                  currentPlayerUpdate is PlayerUpdates.None
                ) {
                  return@LaunchedEffect
                }
                val dismissDelay =
                  if (
                    currentPlayerUpdate is PlayerUpdates.ResumedFrom ||
                    currentPlayerUpdate is PlayerUpdates.ResumeAvailable ||
                    currentPlayerUpdate is PlayerUpdates.StartedAfresh
                  ) {
                    4000L
                  } else {
                    2000L
                  }
                delay(dismissDelay)
                viewModel.playerUpdate.update { PlayerUpdates.None }
              }

              AnimatedVisibility(
                shouldShowPlayerUpdate,
                enter = controlsMotion.top.enter,
                exit = controlsMotion.top.exit,
                modifier =
                  Modifier
                    .then(
                      if (showSystemStatusBar && (!isPortrait || !controlsShown || areControlsLocked)) {
                        Modifier.windowInsetsPadding(WindowInsets.statusBars)
                      } else {
                        Modifier
                      },
                    ).constrainAs(playerUpdates) {
                      linkTo(parent.start, parent.end)
                      if (isPortrait && controlsShown && !areControlsLocked) {
                        top.linkTo(topControls.bottom, spacing.medium)
                      } else {
                        top.linkTo(parent.top, if (isPortrait) 104.dp else 64.dp)
                      }
                    },
              ) {
                // A new DynamicSpeedControl value must update the existing AnimatedContent.
                // Re-keying the toast for each speed would recreate it, dropping the
                // number's fade/scale/slide transition on every speed adjustment.
                key(
                  when (currentPlayerUpdate) {
                    PlayerUpdates.MultipleSpeed, is PlayerUpdates.DynamicSpeedControl -> PlayerUpdates.MultipleSpeed
                    else -> currentPlayerUpdate
                  },
                ) {
                  SwipeDismissibleToast(
                    onDismiss = {
                      if (viewModel.playerUpdate.value ==
                        currentPlayerUpdate
                      ) {
                        viewModel.playerUpdate.value = PlayerUpdates.None
                      }
                    },
                    onInteracting = { updateInteracting = it },
                  ) {
                    when (currentPlayerUpdate) {
                      is PlayerUpdates.MultipleSpeed ->
                        MultipleSpeedPlayerUpdate(
                          currentSpeed = holdForMultipleSpeed.coerceIn(0.5f, 4f),
                        )
                      is PlayerUpdates.DynamicSpeedControl -> {
                        val speedUpdate = currentPlayerUpdate as PlayerUpdates.DynamicSpeedControl
                        MultipleSpeedPlayerUpdate(currentSpeed = speedUpdate.speed)
                      }
                      is PlayerUpdates.AspectRatio -> {
                        val customRatiosSet by playerPreferences.customAspectRatios.collectAsState()
                        val displayText =
                          if (currentAspectRatio > 0) {
                            // Custom aspect ratio - try to find its label first
                            val customLabel =
                              customRatiosSet.firstNotNullOfOrNull { str ->
                                val parts = str.split("|")
                                if (parts.size == 2) {
                                  val savedRatio = parts[1].toDoubleOrNull()
                                  if (savedRatio != null && kotlin.math.abs(savedRatio - currentAspectRatio) < 0.01) {
                                    parts[0] // Return the label
                                  } else {
                                    null
                                  }
                                } else {
                                  null
                                }
                              }

                            customLabel ?: run {
                              // No custom label found, use preset names or format as ratio
                              val ratio = currentAspectRatio
                              when {
                                kotlin.math.abs(ratio - 16.0 / 9.0) < 0.01 -> "16:9"
                                kotlin.math.abs(ratio - 4.0 / 3.0) < 0.01 -> "4:3"
                                kotlin.math.abs(ratio - 16.0 / 10.0) < 0.01 -> "16:10"
                                kotlin.math.abs(ratio - 21.0 / 9.0) < 0.01 -> "21:9"
                                kotlin.math.abs(ratio - 32.0 / 9.0) < 0.01 -> "32:9"
                                kotlin.math.abs(ratio - 1.0) < 0.01 -> "1:1"
                                kotlin.math.abs(ratio - 2.35) < 0.01 -> "2.35:1"
                                kotlin.math.abs(ratio - 2.39) < 0.01 -> "2.39:1"
                                else -> String.format("%.2f:1", ratio)
                              }
                            }
                          } else {
                            // Standard mode (Fit/Crop/Stretch)
                            stringResource(aspectRatio.titleRes)
                          }
                        TextPlayerUpdate(displayText)
                      }
                      is PlayerUpdates.ShowText ->
                        TextPlayerUpdate((currentPlayerUpdate as PlayerUpdates.ShowText).value)

                      is PlayerUpdates.ProviderStatusText ->
                        TextPlayerUpdate((currentPlayerUpdate as PlayerUpdates.ProviderStatusText).value)

                      is PlayerUpdates.VideoZoom -> {
                        val zoomPercentage = (videoZoom * 100).toInt()
                        TextPlayerUpdate(String.format("Zoom: %d%%", zoomPercentage))
                      }

                      is PlayerUpdates.SubtitleZoom -> {
                        val zoomUpdate = currentPlayerUpdate as PlayerUpdates.SubtitleZoom
                        val label =
                          stringResource(
                            if (zoomUpdate.secondary) {
                              R.string.player_sheets_secondary_sub_scale
                            } else {
                              R.string.player_sheets_sub_primary_scale
                            },
                          )
                        TextPlayerUpdate(String.format("%s: %.2fx", label, zoomUpdate.scale))
                      }

                      is PlayerUpdates.HorizontalSeek -> {
                        val seekUpdate = currentPlayerUpdate as PlayerUpdates.HorizontalSeek
                        HorizontalSeekPlayerUpdate(
                          startPosition = seekUpdate.startPosition,
                          position = viewModel.precisePosition,
                        )
                      }

                      is PlayerUpdates.RepeatMode -> {
                        val mode = (currentPlayerUpdate as PlayerUpdates.RepeatMode).mode
                        val text =
                          when (mode) {
                            app.gyrolet.mpvrx.ui.player.RepeatMode.OFF -> "Repeat: Off"
                            app.gyrolet.mpvrx.ui.player.RepeatMode.ONE -> "Repeat: Current file"
                            app.gyrolet.mpvrx.ui.player.RepeatMode.ALL -> {
                              if (playlistMode && playlistItems.isNotEmpty()) {
                                "Repeat: All playlist"
                              } else {
                                "Repeat: Current file"
                              }
                            }
                          }
                        TextPlayerUpdate(text)
                      }

                      is PlayerUpdates.Shuffle -> {
                        val enabled = (currentPlayerUpdate as PlayerUpdates.Shuffle).enabled
                        val text =
                          if (enabled) {
                            if (playlistMode && playlistItems.isNotEmpty()) {
                              "Shuffle: On"
                            } else {
                              "Shuffle: Not available"
                            }
                          } else {
                            "Shuffle: Off"
                          }
                        TextPlayerUpdate(text)
                      }

                      is PlayerUpdates.ResumedFrom -> {
                        val resumedUpdate = currentPlayerUpdate as PlayerUpdates.ResumedFrom
                        ResumedFromPlayerUpdate(
                          position = resumedUpdate.position,
                          onRestart = {
                            viewModel.playerUpdate.value = PlayerUpdates.None
                            viewModel.restartFromBeginning()
                          },
                        )
                      }

                      is PlayerUpdates.ResumeAvailable -> {
                        val resumeUpdate = currentPlayerUpdate as PlayerUpdates.ResumeAvailable
                        ResumeAvailablePlayerUpdate(
                          position = resumeUpdate.position,
                          onResume = {
                            viewModel.playerUpdate.value = PlayerUpdates.None
                            viewModel.seekTo(resumeUpdate.position)
                          },
                        )
                      }

                      is PlayerUpdates.StartedAfresh -> {
                        TextPlayerUpdate(stringResource(R.string.player_started_afresh_pill))
                      }

                      is PlayerUpdates.FrameInfo -> {
                        val frameInfo = (currentPlayerUpdate as PlayerUpdates.FrameInfo)
                        val text =
                          if (frameInfo.totalFrames > 0) {
                            "Frame: ${frameInfo.currentFrame}/${frameInfo.totalFrames}"
                          } else {
                            "Frame: ${frameInfo.currentFrame}"
                          }
                        TextPlayerUpdate(text)
                      }

                      else -> {}
                    }
                  }
                }
              }

              AnimatedVisibility(
                visible = showLandscapeLeftCustomButtons,
                enter = controlsMotion.left.enter,
                exit = controlsMotion.left.exit,
                modifier =
                  navigationStartPaddingModifier
                    .constrainAs(customLeftButtonsRef) {
                      start.linkTo(parent.start, customRowEdgeMargin)
                      bottom.linkTo(parent.bottom, customRowBottomOffset)
                      width = Dimension.preferredWrapContent
                      height = Dimension.wrapContent
                    }.onSizeChanged { if (it.height > 0) bottomHeights.leftCustomRow = it.height },
              ) {
                Row(
                  horizontalArrangement = Arrangement.spacedBy(12.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  modifier =
                    Modifier
                      .horizontalScroll(rememberScrollState())
                      .padding(horizontal = CustomButtonsRowInsetHorizontal, vertical = CustomButtonsRowInsetVertical),
                ) {
                  leftCustomButtons.forEach { button ->
                    key(button.id) {
                      CustomControlButton(
                        label = button.label,
                        liquidGlass = enableLiquidGlass,
                        onClick = {
                          resetControlsTimestamp = System.currentTimeMillis()
                          viewModel.callCustomButton(button.id)
                        },
                        onLongClick = {
                          resetControlsTimestamp = System.currentTimeMillis()
                          viewModel.callCustomButtonLongPress(button.id)
                        },
                      )
                    }
                  }
                }
              }

              AnimatedVisibility(
                visible = showLandscapeRightCustomButtons,
                enter = controlsMotion.right.enter,
                exit = controlsMotion.right.exit,
                modifier =
                  navigationEndPaddingModifier
                    .constrainAs(customRightButtonsRef) {
                      end.linkTo(parent.end, customRowEdgeMargin)
                      bottom.linkTo(parent.bottom, customRowBottomOffset)
                      width = Dimension.preferredWrapContent
                      height = Dimension.wrapContent
                    }.onSizeChanged { if (it.height > 0) bottomHeights.rightCustomRow = it.height },
              ) {
                Row(
                  horizontalArrangement = Arrangement.spacedBy(12.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  modifier =
                    Modifier
                      .horizontalScroll(rememberScrollState(), reverseScrolling = true)
                      .padding(horizontal = CustomButtonsRowInsetHorizontal, vertical = CustomButtonsRowInsetVertical),
                ) {
                  rightCustomButtons.forEach { button ->
                    key(button.id) {
                      CustomControlButton(
                        label = button.label,
                        liquidGlass = enableLiquidGlass,
                        onClick = {
                          resetControlsTimestamp = System.currentTimeMillis()
                          viewModel.callCustomButton(button.id)
                        },
                        onLongClick = {
                          resetControlsTimestamp = System.currentTimeMillis()
                          viewModel.callCustomButtonLongPress(button.id)
                        },
                      )
                    }
                  }
                }
              }

              AnimatedVisibility(
                visible = showPortraitCustomButtons,
                enter = controlsMotion.bottom.enter,
                exit = controlsMotion.bottom.exit,
                modifier =
                  navigationHorizontalPaddingModifier
                    .constrainAs(customButtonsPortraitRef) {
                      start.linkTo(parent.start, customRowEdgeMargin)
                      end.linkTo(parent.end, customRowEdgeMargin)
                      bottom.linkTo(parent.bottom, customRowBottomOffset)
                      width = Dimension.fillToConstraints
                      height = Dimension.wrapContent
                    }.onSizeChanged { if (it.height > 0) bottomHeights.rightCustomRow = it.height },
              ) {
                Row(
                  horizontalArrangement = Arrangement.spacedBy(12.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  modifier =
                    Modifier
                      .horizontalScroll(rememberScrollState())
                      .padding(horizontal = CustomButtonsRowInsetHorizontal, vertical = CustomButtonsRowInsetVertical),
                ) {
                  customButtons.forEach { button ->
                    key(button.id) {
                      CustomControlButton(
                        label = button.label,
                        liquidGlass = enableLiquidGlass,
                        onClick = {
                          resetControlsTimestamp = System.currentTimeMillis()
                          viewModel.callCustomButton(button.id)
                        },
                        onLongClick = {
                          resetControlsTimestamp = System.currentTimeMillis()
                          viewModel.callCustomButtonLongPress(button.id)
                        },
                      )
                    }
                  }
                }
              }

              AnimatedVisibility(
                visible = controlsShown && areControlsLocked,
                enter = controlsMotion.bottom.enter,
                exit = controlsMotion.bottom.exit,
                modifier =
                  Modifier
                    .then(
                      if (showSystemStatusBar) {
                        Modifier.windowInsetsPadding(WindowInsets.statusBars)
                      } else {
                        Modifier
                      },
                    ).then(
                      if (showSystemNavigationBar && !safeAreaWindow) {
                        val navBarPadding = WindowInsets.navigationBars.asPaddingValues()
                        Modifier.padding(
                          start = navBarPadding.calculateLeftPadding(LayoutDirection.Ltr),
                          end = navBarPadding.calculateRightPadding(LayoutDirection.Ltr),
                        )
                      } else {
                        Modifier
                      },
                    ).constrainAs(unlockControlsButton) {
                      top.linkTo(parent.top, if (isPortrait) spacing.extraLarge else spacing.small)
                      if (showUnlockOnLeft) {
                        start.linkTo(parent.start, spacing.large)
                      } else {
                        end.linkTo(parent.end, spacing.large)
                      }
                    },
              ) {
                PlayerButtonTheme {
                  ControlsButton(
                    icon = Icons.RoundedFilled.Lock,
                    onClick = viewModel::unlockControls,
                    title = stringResource(R.string.ui_unlock_controls),
                    color = MaterialTheme.colorScheme.primary,
                    active = true,
                    modifier = Modifier.size(48.dp),
                  )
                }
              }

              AnimatedVisibility(
                visible = skipChipVisible,
                enter = controlsMotion.right.enter,
                exit = controlsMotion.right.exit,
                modifier =
                  navigationEndPaddingModifier
                    .constrainAs(skipSegmentChip) {
                      end.linkTo(parent.end, spacing.large)
                      bottom.linkTo(parent.bottom)
                    }
                    // ConstraintLayout can miss state reads in constrainAs, so the animated lift is placement-only.
                    .offset { IntOffset(0, -skipChipBottomOffset.roundToPx()) },
              ) {
                val segment = currentSkippableSegment ?: return@AnimatedVisibility
                val segmentColor = segment.type.accentColor
                val segmentSurfaceColor =
                  Color(
                    red = segmentColor.red * 0.30f,
                    green = segmentColor.green * 0.30f,
                    blue = segmentColor.blue * 0.30f,
                    alpha = 0.88f,
                  ).asPlayerButtonBackground()
                val segmentBorderColor =
                  Color(
                    red = segmentColor.red * 0.72f,
                    green = segmentColor.green * 0.72f,
                    blue = segmentColor.blue * 0.72f,
                    alpha = 0.96f,
                  ).asPlayerButtonBackground()
                if (enableLiquidGlass) {
                  LiquidPillButton(
                    onClick = {
                      resetControlsTimestamp = System.currentTimeMillis()
                      viewModel.skipActiveSegment()
                    },
                    horizontalPadding = 16.dp,
                    height = 40.dp,
                  ) {
                    Text(
                      text = stringResource(segment.type.labelRes),
                      style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                      color = segmentColor.copy(alpha = 1f),
                    )
                  }
                } else {
                  Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = segmentSurfaceColor,
                    border = BorderStroke(1.5.dp, segmentBorderColor),
                    modifier =
                      Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable {
                          resetControlsTimestamp = System.currentTimeMillis()
                          viewModel.skipActiveSegment()
                        },
                  ) {
                    Text(
                      text = stringResource(segment.type.labelRes),
                      style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                      color = segmentColor.copy(alpha = 1f),
                      modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                  }
                }
              }

              AnimatedVisibility(
                visible = showBufferingIndicator,
                enter = fadeIn(tween(200)) + scaleIn(initialScale = 0.88f, animationSpec = tween(200)),
                exit = fadeOut(tween(250)) + scaleOut(targetScale = 0.88f, animationSpec = tween(250)),
                modifier =
                  Modifier.constrainAs(bufferingIndicator) {
                    start.linkTo(parent.absoluteLeft)
                    end.linkTo(parent.absoluteRight)
                    // Always centred: in the bottom cluster it would cover the seekbar while the play row is hidden.
                    top.linkTo(parent.top)
                    bottom.linkTo(parent.bottom)
                  },
              ) {
                Column(
                  horizontalAlignment = Alignment.CenterHorizontally,
                  verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                  LoadingIndicator(
                    modifier = Modifier.size(76.dp),
                  )
                  val cachePercent = bufferingState.cachePercent
                  val cacheSeconds = bufferingState.cacheSeconds
                  val currentTorrentState = torrentStateHolder.value
                  val bufferText =
                    when {
                      currentTorrentState is TorrentStreamingState.Streaming &&
                        currentQueueItem?.playableUri == currentTorrentState.localUrl -> {
                        val streamState = currentTorrentState
                        val speed =
                          app.gyrolet.mpvrx.domain.torrent
                            .formatTorrentSpeed(streamState.downloadSpeed)
                        val peers = "${streamState.peers} peers"
                        val progress = "${(streamState.bufferProgress * 100).toInt()}%"
                        "$speed | $peers | $progress"
                      }
                      // mpv only reports a fill target while it is actually holding playback for cache.
                      isMpvBuffering && cachePercent != null && cachePercent in 1..99 ->
                        stringResource(R.string.player_buffering_percent, cachePercent)
                      isMpvBuffering && cacheSeconds != null ->
                        stringResource(
                          R.string.player_buffering_seconds,
                          String.format(java.util.Locale.getDefault(), "%.1f", cacheSeconds),
                        )
                      bufferingState.phase == BufferingPhase.OPENING -> stringResource(R.string.player_opening_stream)
                      else -> stringResource(R.string.ui_buffering)
                    }
                  if (enableLiquidGlass) {
                    LiquidPillButton(
                      onClick = {},
                      isInteractive = false,
                      horizontalPadding = 12.dp,
                      height = 32.dp,
                    ) {
                      Box(
                        modifier =
                          Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                      )
                      Text(
                        text = bufferText,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                      )
                    }
                  } else {
                    Surface(
                      shape = CircleShape,
                      color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.9f),
                      border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
                    ) {
                      Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                      ) {
                        Box(
                          modifier =
                            Modifier
                              .size(6.dp)
                              .clip(CircleShape)
                              .background(MaterialTheme.colorScheme.primary),
                        )
                        Text(
                          text = bufferText,
                          style = MaterialTheme.typography.labelMedium,
                          color = MaterialTheme.colorScheme.onPrimaryContainer,
                          fontWeight = FontWeight.SemiBold,
                        )
                      }
                    }
                  }
                }
              }

              val playbackControls: @Composable () -> Unit = {
                if (sharedLandscapeRow && showBufferingIndicator) {
                  Box(Modifier.width(landscapePlaybackWidth).height(playPauseSize))
                } else if (hasPlaylistControls) {
                  androidx.compose.foundation.layout.Row(
                    modifier = if (fullWidthPlaybackRow) Modifier.fillMaxWidth() else Modifier,
                    horizontalArrangement =
                      Arrangement.spacedBy(playbackButtonGap, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    AdaptiveControlsContainer(
                      onClick = {
                        if (viewModel.hasPrevious()) {
                          resetControlsTimestamp = System.currentTimeMillis()
                          viewModel.playPrevious()
                        }
                      },
                      modifier =
                        Modifier
                          .size(skipButtonSize)
                          .tvFocusHighlight(CircleShape, enabled = viewModel.hasPrevious()),
                      color =
                        if (viewModel.hasPrevious()) {
                          playerButtonContentColor()
                        } else {
                          playerButtonContentColor().copy(alpha = 0.38f)
                        },
                      isInteractive = viewModel.hasPrevious(),
                      buttonSize = skipButtonSize,
                      horizontalPadding = 0.dp,
                    ) {
                      Icon(
                        imageVector = Icons.RoundedFilled.SkipPrevious,
                        contentDescription =
                          androidx.compose.ui.res.stringResource(
                            app.gyrolet.mpvrx.R.string.pref_gesture_media_previous,
                          ),
                        tint = LocalContentColor.current,
                        modifier =
                          Modifier
                            .fillMaxSize()
                            .padding(MaterialTheme.spacing.small),
                      )
                    }

                    AdaptiveControlsContainer(
                      onClick = {
                        resetControlsTimestamp = System.currentTimeMillis()
                        viewModel.pauseUnpause()
                      },
                      modifier =
                        Modifier
                          .size(playPauseSize)
                          .tvInitialFocus(tvPlayFocusRequester)
                          .tvFocusHighlight(CircleShape),
                      color = playerButtonContentColor(),
                      buttonSize = playPauseSize,
                      horizontalPadding = 0.dp,
                    ) {
                      AnimatedPlayPauseIcon(
                        isPlaying = paused == false,
                        modifier =
                          Modifier
                            .fillMaxSize()
                            .padding(if (isPortrait) MaterialTheme.spacing.medium else 12.dp),
                        tint = LocalContentColor.current,
                      )
                    }

                    AdaptiveControlsContainer(
                      onClick = {
                        if (viewModel.hasNext()) {
                          resetControlsTimestamp = System.currentTimeMillis()
                          viewModel.playNext()
                        }
                      },
                      modifier =
                        Modifier
                          .size(skipButtonSize)
                          .tvFocusHighlight(CircleShape, enabled = viewModel.hasNext()),
                      color =
                        if (viewModel.hasNext()) {
                          playerButtonContentColor()
                        } else {
                          playerButtonContentColor().copy(alpha = 0.38f)
                        },
                      isInteractive = viewModel.hasNext(),
                      buttonSize = skipButtonSize,
                      horizontalPadding = 0.dp,
                    ) {
                      Icon(
                        imageVector = Icons.RoundedFilled.SkipNext,
                        contentDescription =
                          androidx.compose.ui.res.stringResource(
                            app.gyrolet.mpvrx.R.string.pref_gesture_media_next,
                          ),
                        tint = LocalContentColor.current,
                        modifier =
                          Modifier
                            .fillMaxSize()
                            .padding(MaterialTheme.spacing.small),
                      )
                    }
                  }
                } else {
                  AdaptiveControlsContainer(
                    onClick = {
                      resetControlsTimestamp = System.currentTimeMillis()
                      viewModel.pauseUnpause()
                    },
                    modifier =
                      Modifier
                        .size(playPauseSize)
                        .tvInitialFocus(tvPlayFocusRequester)
                        .tvFocusHighlight(CircleShape),
                    color = playerButtonContentColor(),
                    buttonSize = playPauseSize,
                    horizontalPadding = 0.dp,
                  ) {
                    AnimatedPlayPauseIcon(
                      isPlaying = paused == false,
                      modifier =
                        Modifier
                          .fillMaxSize()
                          .padding(if (isPortrait) MaterialTheme.spacing.medium else 12.dp),
                      tint = LocalContentColor.current,
                    )
                  }
                }
              }

              AnimatedVisibility(
                visible =
                  controlsShown &&
                    !areControlsLocked &&
                    !areSlidersShown &&
                    (sharedLandscapeRow || !showBufferingIndicator),
                enter = controlsMotion.center.enter,
                exit = controlsMotion.center.exit,
                modifier =
                  navigationHorizontalPaddingModifier.constrainAs(playerPauseButton) {
                    val horizontalMargin = if (isPortrait) spacing.large else spacing.medium
                    start.linkTo(parent.start, horizontalMargin)
                    end.linkTo(parent.end, horizontalMargin)
                    if (playbackControlsPlacement == PlaybackControlsPlacement.Center) {
                      top.linkTo(parent.top)
                      bottom.linkTo(parent.bottom)
                    } else {
                      linkInBottomStack(BottomSlot.Playback)
                    }
                    if (sharedLandscapeRow || fullWidthPlaybackRow) width = Dimension.fillToConstraints
                  },
              ) {
                Box(
                  Modifier
                    .onSizeChanged { if (it.height > 0) bottomHeights.playback = it.height }
                    .padding(vertical = playbackShadowRoom),
                ) {
                  if (!sharedLandscapeRow) {
                    playbackControls()
                  } else {
                    PlayerButtonTheme {
                      LandscapeControlsRow(
                        leftButtons = bottomLeftButtons,
                        rightButtons =
                          if (automaticQualityButton) {
                            bottomRightButtons + PlayerButton.VIDEO_QUALITY
                          } else {
                            bottomRightButtons
                          },
                        playbackWidth = landscapePlaybackWidth,
                        renderButton = renderLandscapeButton,
                        playbackControls = playbackControls,
                      )
                    }
                  }
                }
              }

              AnimatedVisibility(
                visible =
                seekbarVisible,
                enter = controlsMotion.bottom.enter,
                exit = controlsMotion.bottom.exit,
                modifier =
                  Modifier
                    .then(
                      if (showSystemNavigationBar && !safeAreaWindow) {
                        val navBarPadding = WindowInsets.navigationBars.asPaddingValues()
                        Modifier.padding(
                          start = navBarPadding.calculateLeftPadding(androidx.compose.ui.unit.LayoutDirection.Ltr),
                          end = navBarPadding.calculateRightPadding(androidx.compose.ui.unit.LayoutDirection.Ltr),
                        )
                      } else {
                        Modifier
                      },
                    ).constrainAs(seekbar) {
                      linkInBottomStack(BottomSlot.Seekbar)
                      start.linkTo(parent.start, spacing.large)
                      end.linkTo(parent.end, spacing.large)
                    },
              ) {
                val precisePosition by viewModel.precisePosition.collectAsStateWithLifecycle()
                val invertDuration by playerPreferences.invertDuration.collectAsState()
                val remaining by PlaybackSession.propFloat["playtime-remaining"].collectAsStateWithLifecycle()
                val seekbarStyle by appearancePreferences.seekbarStyle.collectAsState()
                val useWavySeekbar by playerPreferences.useWavySeekbar.collectAsState()
                val displayedSeekbarPosition = precisePosition
                val isPlayerSeeking = isSeeking || (mpvSeekingState.value ?: false)
                // Memoize the immutable copies so they are not reallocated on every position
                // tick (this scope recomposes ~20x/sec while scrubbing).
                val seekbarChapters =
                  remember(chapters, showChapterIndicators) {
                    if (showChapterIndicators) chapters.toImmutableList() else persistentListOf()
                  }
                val skipSegmentsImmutable = remember(skipSegments) { skipSegments.toImmutableList() }

                // mpv republishes the cache endpoint several times per second during playback. Reading
                // it at the top of PlayerControls re-ran the whole controls tree (and re-solved its
                // ConstraintLayout) on every update, even with the controls hidden; keep it here.
                val demuxerCacheTimeFlow = remember { PlaybackSession.propDouble["demuxer-cache-time"] }
                val demuxerCacheTime = if (showBufferedRange) demuxerCacheTimeFlow.collectAsState().value else null
                val currentDemuxerCacheTime =
                  demuxerCacheTime
                    ?.toFloat()
                    ?.takeIf { it > 0f && !it.isNaN() && !it.isInfinite() && seekbarDuration > 0f }
                    ?.coerceIn(0f, seekbarDuration)
                var stableDemuxerCacheTime by remember { mutableFloatStateOf(currentDemuxerCacheTime ?: 0f) }
                LaunchedEffect(showBufferedRange, seekbarDuration, currentDemuxerCacheTime, isPlayerSeeking) {
                  when {
                    !showBufferedRange || seekbarDuration <= 0f -> stableDemuxerCacheTime = 0f
                    currentDemuxerCacheTime != null -> stableDemuxerCacheTime = currentDemuxerCacheTime
                    !isPlayerSeeking -> stableDemuxerCacheTime = 0f
                  }
                }

                val effectiveRemaining =
                  (remaining ?: 0f).takeIf { it > 0f }
                    ?: (seekbarDuration - displayedSeekbarPosition).coerceAtLeast(0f)

                val isLiveMedia by viewModel.isLiveMedia.collectAsState()
                SeekbarWithTimers(
                  isLive = isLiveMedia,
                  position = displayedSeekbarPosition,
                  committedPosition = precisePosition,
                  externalScrubbing = isHorizontalSeekActive,
                  duration = seekbarDuration,
                  remaining = effectiveRemaining,
                  onValueChange = {
                    isSeeking = true
                    resetControlsTimestamp = System.currentTimeMillis()
                    viewModel.scrubTo(it)
                  },
                  onValueChangeFinished = { targetPosition ->
                    isSeeking = false
                    resetControlsTimestamp = System.currentTimeMillis()
                    viewModel.seekFromScrub(targetPosition)
                    viewModel.showControls()
                  },
                  timersInverted = Pair(false, invertDuration),
                  durationTimerOnCLick = {
                    resetControlsTimestamp = System.currentTimeMillis()
                    playerPreferences.invertDuration.set(!invertDuration)
                  },
                  positionTimerOnClick = {},
                  chapters = seekbarChapters,
                  skipSegments = skipSegmentsImmutable,
                  paused = paused ?: false,
                  seekbarStyle = seekbarStyle,
                  useWavySeekbar = useWavySeekbar,
                  timerTextColor = Color.White,
                  loopStart = abLoopA?.toFloat(),
                  loopEnd = abLoopB?.toFloat(),
                  bufferDuration = stableDemuxerCacheTime.takeIf { showBufferedRange && it > 0f },
                  isPortrait = isPortrait,
                  modifier = Modifier.onSizeChanged { if (it.height > 0) bottomHeights.seekbar = it.height },
                )
              }

              Box(
                modifier =
                  Modifier
                    .then(
                      if (showSystemStatusBar) {
                        Modifier.windowInsetsPadding(WindowInsets.statusBars)
                      } else {
                        Modifier
                      },
                    ).then(
                      if (showSystemNavigationBar && !safeAreaWindow) {
                        val navBarPadding = WindowInsets.navigationBars.asPaddingValues()
                        Modifier.padding(
                          start = navBarPadding.calculateLeftPadding(androidx.compose.ui.unit.LayoutDirection.Ltr),
                          end = navBarPadding.calculateRightPadding(androidx.compose.ui.unit.LayoutDirection.Ltr),
                        )
                      } else {
                        Modifier
                      },
                    ).constrainAs(topControls) {
                      top.linkTo(parent.top, if (isPortrait) spacing.extraLarge else spacing.small)
                      start.linkTo(parent.start, spacing.large)
                      end.linkTo(parent.end, spacing.large)
                      width = Dimension.fillToConstraints
                    },
              ) {
                val titleControls: @Composable () -> Unit = {
                  AnimatedVisibility(
                    visible = controlsShown && !areControlsLocked && !areSlidersShown,
                    enter = controlsMotion.left.enter,
                    exit = controlsMotion.left.exit,
                  ) {
                    val showAiIndicators = aiEnabled
                    val showRealtimeSubs = aiEnabled && realtimeSubsEnabled
                    if (isPortrait) {
                      TopPlayerControlsPortrait(
                        mediaTitle = mediaTitle,
                        onBackPress = onBackPress,
                        onOpenSheet = onOpenSheet,
                        viewModel = viewModel,
                        isTranslatingSub = showAiIndicators && isTranslatingSub,
                        isRealtimeSubsActive = showRealtimeSubs && isRealtimeSubsActive,
                        realtimeSubsLanguage = realtimeSubsLanguage,
                        realtimeSubsStatus = realtimeSubsStatus,
                        translationStatus = translationStatus,
                        translatingTrackName = translatingTrackName,
                      )
                    } else {
                      TopLeftPlayerControlsLandscape(
                        mediaTitle = mediaTitle,
                        onBackPress = onBackPress,
                        onOpenSheet = onOpenSheet,
                        viewModel = viewModel,
                        isTranslatingSub = showAiIndicators && isTranslatingSub,
                        isRealtimeSubsActive = showRealtimeSubs && isRealtimeSubsActive,
                        realtimeSubsLanguage = realtimeSubsLanguage,
                        realtimeSubsStatus = realtimeSubsStatus,
                        translationStatus = translationStatus,
                        translatingTrackName = translatingTrackName,
                      )
                    }
                  }
                }
                Column {
                  if (isPortrait) {
                    titleControls()
                  } else {
                    LandscapePlayerHeader(
                      title = titleControls,
                      actions = {
                        AnimatedVisibility(
                          visible = controlsShown && !areControlsLocked && !areSlidersShown,
                          enter = controlsMotion.right.enter,
                          exit = controlsMotion.right.exit,
                        ) {
                          PlayerButtonTheme {
                            LandscapeActionGroup(
                              buttons = topRightButtons,
                              endAligned = true,
                              fillWidth = false,
                              renderButton = renderLandscapeButton,
                            )
                          }
                        }
                      },
                    )
                  }
                  AnimatedVisibility(
                    visible = controlsShown && !areControlsLocked && !areSlidersShown,
                    enter = controlsMotion.left.enter,
                    exit = controlsMotion.left.exit,
                  ) {
                    PlaybackFormatBadgeRow(Modifier.padding(top = 5.dp))
                  }
                }
              }

              AnimatedVisibility(
                visible = separateBottomActions && controlsShown && !areControlsLocked && !areSlidersShown,
                enter = controlsMotion.right.enter,
                exit = controlsMotion.right.exit,
                modifier =
                  Modifier
                    .then(
                      if (showSystemNavigationBar && !safeAreaWindow) {
                        val navBarPadding = WindowInsets.navigationBars.asPaddingValues()
                        Modifier.padding(
                          start = navBarPadding.calculateLeftPadding(androidx.compose.ui.unit.LayoutDirection.Ltr),
                          end = navBarPadding.calculateRightPadding(androidx.compose.ui.unit.LayoutDirection.Ltr),
                        )
                      } else {
                        Modifier
                      },
                    ).constrainAs(bottomRightControls) {
                      linkInBottomStack(BottomSlot.Buttons)
                      val horizontalMargin = if (isPortrait) spacing.large else spacing.medium
                      end.linkTo(parent.end, horizontalMargin)
                      start.linkTo(parent.start, horizontalMargin)
                      width = Dimension.fillToConstraints
                    },
              ) {
                if (isPortrait) {
                  BottomPlayerControlsPortrait(
                    buttons = portraitBottomButtons,
                    showVideoQualitySelector = automaticQualityButton,
                    chapters = chapters,
                    currentChapter = currentChapter,
                    isSpeedNonOne = isSpeedNonOne,
                    currentZoom = currentZoom,
                    aspect = aspect,
                    mediaTitle = mediaTitle,
                    decoder = decoder,
                    playbackSpeed = playbackSpeed ?: 1f,
                    onBackPress = onBackPress,
                    onOpenSheet = onOpenSheet,
                    onOpenPanel = onOpenPanel,
                    viewModel = viewModel,
                    activity = playerActivity,
                    alignToEnd = false,
                    horizontalArrangement = Arrangement.spacedBy(spacing.small, Alignment.CenterHorizontally),
                    modifier = Modifier.onSizeChanged { if (it.height > 0) bottomHeights.rightButtons = it.height },
                  )
                } else {
                  PlayerButtonTheme {
                    LandscapeControlsRow(
                      leftButtons = bottomLeftButtons,
                      rightButtons =
                        if (automaticQualityButton) {
                          bottomRightButtons + PlayerButton.VIDEO_QUALITY
                        } else {
                          bottomRightButtons
                        },
                      playbackWidth = 0.dp,
                      modifier = Modifier.onSizeChanged { if (it.height > 0) bottomHeights.rightButtons = it.height },
                      renderButton = renderLandscapeButton,
                      playbackControls = {},
                    )
                  }
                }
              }
            }
          }
        }

        val sheetShown by viewModel.sheetShown.collectAsState()
        val subtitles by viewModel.subtitleTracks.collectAsState(persistentListOf())
        val audioTracks by viewModel.audioTracks.collectAsState(persistentListOf())
        val speedPresets by playerPreferences.speedPresets.collectAsState()
        val sortedSpeedPresets =
          androidx.compose.runtime.remember(
            speedPresets,
          ) { speedPresets.map { it.toFloat() }.sorted() }

        PlayerSheets(
          viewModel = viewModel,
          sheetShown = sheetShown,
          subtitles = subtitles.toImmutableList(),
          onAddSubtitle = viewModel::addSubtitle,
          onToggleSubtitle = viewModel::toggleSubtitle,
          isSubtitleSelected = viewModel::isSubtitleSelected,
          subtitleSelectionIndicator = viewModel::subtitleSelectionIndicator,
          onRemoveSubtitle = viewModel::removeSubtitle,
          audioTracks = audioTracks.toImmutableList(),
          onAddAudio = viewModel::addAudio,
          onSelectAudio = viewModel::selectAudioTrack,
          chapter = currentChapter?.let(chapters::getOrNull),
          chapters = chapters.toImmutableList(),
          onSeekToChapter = {
            chapters.getOrNull(it)?.let(viewModel::seekToPlaybackChapter)
          },
          decoder = decoder,
          onUpdateDecoder = { PlaybackSession.setPropertyString("hwdec", it.value) },
          speed = playbackSpeed ?: playerPreferences.defaultSpeed.get(),
          onSpeedChange = { PlaybackSession.setPropertyFloat("speed", it.toFixed(2)) },
          onAddSpeedPreset = { playerPreferences.speedPresets += it.toFixed(2).toString() },
          onRemoveSpeedPreset = { playerPreferences.speedPresets -= it.toFixed(2).toString() },
          speedPresets = sortedSpeedPresets,
          onStartSleepTimer = viewModel::startTimer,
          onOpenPanel = onOpenPanel,
          onShowSheet = onOpenSheet,
          onDismissRequest = { onOpenSheet(Sheets.None) },
        )

        val panel by viewModel.panelShown.collectAsState()
        LaunchedEffect(sheetShown, panel) {
          if (sheetShown != Sheets.None || panel != Panels.None) isPlayerDrawerShown = false
        }
        PlayerPanels(
          panelShown = panel,
          viewModel = viewModel,
          onDismissRequest = { onOpenPanel(Panels.None) },
        )

        val activePlayerDrawerButtons =
          remember(
            isSpeedNonOne,
            currentZoom,
            repeatMode,
            shuffleEnabled,
            transformState,
            abLoopA,
            abLoopB,
            isHdrOutputEnabled,
            isAmbientEnabled,
            isPostProcessingEnabled,
            isMotionInterpolationEnabled,
            backgroundPlaybackEnabled,
            statisticsPage,
            mediaScopesState.overlayVisible,
          ) {
            buildSet {
              if (isSpeedNonOne) add(PlayerButton.PLAYBACK_SPEED)
              if (kotlin.math.abs(currentZoom) >= 0.005f) add(PlayerButton.VIDEO_ZOOM)
              if (repeatMode != app.gyrolet.mpvrx.ui.player.RepeatMode.OFF) add(PlayerButton.REPEAT_MODE)
              if (shuffleEnabled) add(PlayerButton.SHUFFLE)
              if (transformState.isMirrored) add(PlayerButton.MIRROR)
              if (transformState.isVerticalFlipped) add(PlayerButton.VERTICAL_FLIP)
              if (abLoopA != null || abLoopB != null) add(PlayerButton.AB_LOOP)
              if (isHdrOutputEnabled) add(PlayerButton.HDR_MODE)
              if (isAmbientEnabled) add(PlayerButton.AMBIENT_MODE)
              if (isPostProcessingEnabled) add(PlayerButton.POST_PROCESSING)
              if (isMotionInterpolationEnabled) add(PlayerButton.MOTION_INTERPOLATION)
              if (backgroundPlaybackEnabled) add(PlayerButton.BACKGROUND_PLAYBACK)
              if (statisticsPage == 7) add(PlayerButton.TIME_NETWORK)
              if (mediaScopesState.overlayVisible) add(PlayerButton.SCOPES)
            }
          }

        if (showControlsDrawer) {
          PlayerButtonTheme {
            PlayerControlDrawer(
              buttons = playerDrawerButtons,
              activeButtons = activePlayerDrawerButtons,
              controlsVisible =
                controlsShown &&
                  !areControlsLocked &&
                  !areSlidersShown &&
                  sheetShown == Sheets.None &&
                  panel == Panels.None,
              panelVisible = isPlayerDrawerShown,
              onPanelVisibilityChanged = setPlayerDrawerShown,
              safeAreaWindow = safeAreaWindow,
              renderButton = { button ->
                RenderPlayerButton(
                  button = button,
                  chapters = chapters,
                  currentChapter = currentChapter,
                  isPortrait = isPortrait,
                  isSpeedNonOne = isSpeedNonOne,
                  currentZoom = currentZoom,
                  aspect = aspect,
                  mediaTitle = mediaTitle,
                  borderless = true,
                  decoder = decoder,
                  playbackSpeed = playbackSpeed ?: 1f,
                  onBackPress = onBackPress,
                  onOpenSheet = onOpenSheet,
                  onOpenPanel = onOpenPanel,
                  viewModel = viewModel,
                  activity = playerActivity,
                  buttonSize = 44.dp,
                  compact = true,
                )
              },
            )
          }
        }
      }
    }
  }
}

@Composable
private fun rememberConfiguredVideoTitle(
  playbackGeneration: Long,
  visible: Boolean,
): String? {
  val format by PlaybackSession.propString["options/title"].collectAsStateWithLifecycle()
  val defaultFormat by PlaybackSession.propString["option-info/title/default-value"].collectAsStateWithLifecycle()
  // The built-in mpv format should not replace mpvRx's normal filename and queue titles.
  val customFormat = format?.takeUnless { it == defaultFormat } ?: return null
  if ('$' !in customFormat) return customFormat

  val lifecycleOwner = LocalLifecycleOwner.current
  var expandedTitle by remember(playbackGeneration, customFormat) { mutableStateOf<String?>(null) }
  LaunchedEffect(lifecycleOwner, playbackGeneration, customFormat, visible) {
    if (!visible) return@LaunchedEffect
    lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
      // Templates can reference live playback properties; refresh only while the controls are visible.
      while (PlaybackSession.state.value.generation == playbackGeneration) {
        val title =
          withContext(Dispatchers.IO) {
            PlaybackSession.commandNode("expand-text", customFormat)?.asString()
          }
        if (PlaybackSession.state.value.generation != playbackGeneration) break
        expandedTitle = title
        if (title == null) {
          Log.w("PlayerControls", "mpv could not expand the configured video title")
          break
        }
        delay(1_000)
      }
    }
  }
  return expandedTitle
}

private const val UNMEASURED_HEIGHT = -1

/** Last measured heights of the bottom-cluster layers, kept while a layer is hidden. */
@Stable
private class BottomClusterHeights {
  var rightButtons by mutableIntStateOf(UNMEASURED_HEIGHT)
  var seekbar by mutableIntStateOf(UNMEASURED_HEIGHT)
  var playback by mutableIntStateOf(UNMEASURED_HEIGHT)
  var leftCustomRow by mutableIntStateOf(UNMEASURED_HEIGHT)
  var rightCustomRow by mutableIntStateOf(UNMEASURED_HEIGHT)
}

// Used until a layer is first laid out: one 48dp touch-target row.
private val BottomClusterFallbackRowHeight = 48.dp
private val CustomButtonsRowInsetHorizontal = 8.dp
private val CustomButtonsRowInsetVertical = 8.dp
private val CustomButtonsRowFallbackHeight = 36.dp + CustomButtonsRowInsetVertical * 2

private val FullScreenScrimBrush =
  Brush.verticalGradient(
    Pair(0f, Color.Black),
    Pair(.4f, Color.Transparent),
    Pair(.6f, Color.Transparent),
    Pair(1f, Color.Black),
  )

/**
 * Subtle edge vignette for the control bars: darkening confined to the top and bottom of the
 * frame so white controls stay legible over bright footage without dimming the whole picture.
 */
private val ControlsEdgeVignetteBrush =
  Brush.verticalGradient(
    0.00f to Color.Black.copy(alpha = 0.55f),
    0.06f to Color.Black.copy(alpha = 0.38f),
    0.14f to Color.Black.copy(alpha = 0.18f),
    0.22f to Color.Transparent,
    0.62f to Color.Transparent,
    0.74f to Color.Black.copy(alpha = 0.16f),
    0.86f to Color.Black.copy(alpha = 0.36f),
    0.95f to Color.Black.copy(alpha = 0.52f),
    1.00f to Color.Black.copy(alpha = 0.58f),
  )

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CustomControlButton(
  label: String,
  liquidGlass: Boolean,
  onClick: () -> Unit,
  onLongClick: () -> Unit,
) {
  if (liquidGlass) {
    LiquidPillButton(
      onClick = onClick,
      onLongClick = onLongClick,
      height = 36.dp,
      horizontalPadding = 12.dp,
    ) {
      Text(
        text = label,
        modifier = Modifier.basicMarquee(),
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
        maxLines = 1,
        softWrap = false,
      )
    }
  } else {
    val buttonInteractionSource = remember { MutableInteractionSource() }
    val hideBackground = LocalPlayerButtonsOpacity.current <= 0f
    Surface(
      shape = CircleShape,
      color =
        MaterialTheme.colorScheme.secondaryContainer
          .copy(alpha = 0.85f)
          .asPlayerButtonBackground(),
      contentColor = if (hideBackground) playerButtonContentColor() else MaterialTheme.colorScheme.onSecondaryContainer,
      border =
        if (hideBackground) {
          null
        } else {
          BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outline
              .copy(alpha = 0.1f)
              .asPlayerButtonBackground(),
          )
        },
      modifier =
        Modifier
          .clip(CircleShape)
          .combinedClickable(
            interactionSource = buttonInteractionSource,
            indication = ripple(),
            onClick = onClick,
            onLongClick = onLongClick,
          ),
    ) {
      Text(
        text = label,
        modifier =
          Modifier
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .basicMarquee(),
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
        maxLines = 1,
        softWrap = false,
      )
    }
  }
}
