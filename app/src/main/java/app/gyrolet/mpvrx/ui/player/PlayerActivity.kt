/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.ui.player

import android.animation.ValueAnimator
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.view.Choreographer
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.PathInterpolator
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedCallback
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.IntSize
import androidx.core.content.ContextCompat
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.withStarted
import app.gyrolet.mpvrx.R
import app.gyrolet.mpvrx.database.entities.PlaybackStateEntity
import app.gyrolet.mpvrx.database.entities.PlaylistEntity
import app.gyrolet.mpvrx.database.entities.PlaylistItemEntity
import app.gyrolet.mpvrx.database.repository.NetworkStreamEntryRepository
import app.gyrolet.mpvrx.databinding.PlayerLayoutBinding
import app.gyrolet.mpvrx.domain.anime4k.Anime4KManager
import app.gyrolet.mpvrx.domain.fonts.GoogleFontsRepository
import app.gyrolet.mpvrx.domain.network.NetworkPlaybackUri
import app.gyrolet.mpvrx.domain.playbackstate.repository.PlaybackStateRepository
import app.gyrolet.mpvrx.domain.thumbnail.ThumbnailRepository
import app.gyrolet.mpvrx.domain.thumbnail.getArtwork
import app.gyrolet.mpvrx.domain.thumbnail.isLocalArtworkSource
import app.gyrolet.mpvrx.domain.torrent.TorrentStreamException
import app.gyrolet.mpvrx.domain.torrent.TorrentStreamRequest
import app.gyrolet.mpvrx.domain.torrent.TorrentStreamResult
import app.gyrolet.mpvrx.domain.torrent.TorrentStreamingEngine
import app.gyrolet.mpvrx.domain.torrent.canonicalInfoHash
import app.gyrolet.mpvrx.domain.torrent.isTorrentSource
import app.gyrolet.mpvrx.network.AndroidCookieJar
import app.gyrolet.mpvrx.network.NetworkUserAgent
import app.gyrolet.mpvrx.preferences.AdvancedPreferences
import app.gyrolet.mpvrx.preferences.AppearancePreferences
import app.gyrolet.mpvrx.preferences.AudioChannels
import app.gyrolet.mpvrx.preferences.AudioPreferences
import app.gyrolet.mpvrx.preferences.BrowserPreferences
import app.gyrolet.mpvrx.preferences.DecoderPreferences
import app.gyrolet.mpvrx.preferences.FoldersPreferences
import app.gyrolet.mpvrx.preferences.MpvConfigControlledFeatures
import app.gyrolet.mpvrx.preferences.MpvConfigOverridePolicy
import app.gyrolet.mpvrx.preferences.PlayerPreferences
import app.gyrolet.mpvrx.preferences.SubtitlesPreferences
import app.gyrolet.mpvrx.preferences.VideoSortType
import app.gyrolet.mpvrx.ui.browser.playlist.ALL_VIDEOS_PLAYLIST_ID
import app.gyrolet.mpvrx.ui.browser.playlist.buildAllVideosPlaylistEntity
import app.gyrolet.mpvrx.ui.browser.playlist.isAllVideosPlaylist
import app.gyrolet.mpvrx.ui.cast.CastMediaSnapshot
import app.gyrolet.mpvrx.ui.cast.CastPlaybackController
import app.gyrolet.mpvrx.ui.player.components.VideoAmbientBackground
import app.gyrolet.mpvrx.ui.player.components.rememberVideoAmbientFrame
import app.gyrolet.mpvrx.ui.player.controls.PlayerControls
import app.gyrolet.mpvrx.ui.player.controls.PresentationArtwork
import app.gyrolet.mpvrx.ui.player.controls.components.panels.toColorHexString
import app.gyrolet.mpvrx.ui.player.controls.tvScrubStepSeconds
import app.gyrolet.mpvrx.ui.player.ytdlp.YouTubeAuthenticationRecovery
import app.gyrolet.mpvrx.ui.player.ytdlp.YtdlpManager
import app.gyrolet.mpvrx.ui.remote.RemotePairingPrompt
import app.gyrolet.mpvrx.ui.theme.AppMotion
import app.gyrolet.mpvrx.ui.theme.DarkMode
import app.gyrolet.mpvrx.ui.theme.MpvrxTheme
import app.gyrolet.mpvrx.ui.torrent.torrentSelectionActivityClass
import app.gyrolet.mpvrx.ui.tv.startForResultOrToast
import app.gyrolet.mpvrx.utils.device.DeviceFormFactor
import app.gyrolet.mpvrx.utils.enableEdgeToEdgeCompat
import app.gyrolet.mpvrx.utils.device.VulkanCapabilities
import app.gyrolet.mpvrx.utils.device.appUiScaleOverrideConfiguration
import app.gyrolet.mpvrx.utils.history.RecentlyPlayedOps
import app.gyrolet.mpvrx.utils.logging.Log
import app.gyrolet.mpvrx.utils.media.HttpUtils
import app.gyrolet.mpvrx.utils.media.JellyfinSessionReporter
import app.gyrolet.mpvrx.utils.media.M3UParseResult
import app.gyrolet.mpvrx.utils.media.M3UParser
import app.gyrolet.mpvrx.utils.media.MediaUtils
import app.gyrolet.mpvrx.utils.media.PlaybackStateEvents
import app.gyrolet.mpvrx.utils.media.ScopedHiddenFolderScanner
import app.gyrolet.mpvrx.utils.media.SharedUrlExtractor
import app.gyrolet.mpvrx.utils.media.SubtitleOps
import app.gyrolet.mpvrx.utils.media.fileExtension
import app.gyrolet.mpvrx.utils.media.listTreeFilesSafely
import app.gyrolet.mpvrx.utils.media.openPersistedTreeDocument
import app.gyrolet.mpvrx.utils.storage.FileTypeUtils
import com.kyant.backdrop.backdrops.LayerBackdrop
import `is`.xyz.mpv.MPVLib
import `is`.xyz.mpv.MPVNode
import `is`.xyz.mpv.Utils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.koin.android.ext.android.inject
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import app.gyrolet.mpvrx.preferences.preference.collectAsState as collectPreferenceAsState
import app.gyrolet.mpvrx.ui.components.AppToast as Toast

/**
 * Supplies Compose animations started from Activity lifecycle coroutines with a frame clock.
 *
 * lifecycleScope has a Main dispatcher but is not a composition scope, so Compose animation
 * APIs that call withFrameNanos otherwise fail when predictive Back is cancelled.
 */
private object PlayerMonotonicFrameClock : MonotonicFrameClock {
  override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R =
    suspendCancellableCoroutine { continuation ->
      val choreographer = Choreographer.getInstance()
      val callback =
        Choreographer.FrameCallback { frameTimeNanos ->
          if (continuation.isActive) {
            continuation.resumeWith(Result.success(onFrame(frameTimeNanos)))
          }
        }
      choreographer.postFrameCallback(callback)
      continuation.invokeOnCancellation {
        choreographer.removeFrameCallback(callback)
      }
    }
}

/**
 * Main player activity that handles video playback using the MPV library.
 *
 * This activity manages:
 * - Video playback using MPV library
 * - System UI visibility (immersive mode)
 * - Audio focus management
 * - Picture-in-Picture (PiP) mode
 * - Background playback service, whose MediaSession serves external controls (Bluetooth, etc.)
 * - Playback state persistence and restoration
 * - Subtitle and audio track management
 * - Hardware key event handling
 *
 * @see PlayerViewModel for UI state management
 * @see MediaPlaybackService for background playback functionality
 */
@Suppress("TooManyFunctions", "LargeClass")
class PlayerActivity :
  AppCompatActivity(),
  PlayerHost {
  // ==================== ViewModels and Bindings ====================

  /**
   * View model for managing player UI state.
   */
  private val viewModel: PlayerViewModel by viewModels()

  /**
   * Binding for the player layout.
   */
  private val binding by lazy { PlayerLayoutBinding.inflate(layoutInflater) }
  private val isTelevision by lazy(LazyThreadSafetyMode.NONE) { DeviceFormFactor.isTelevision(this) }
  private var launchOrientationDecisionId = 0
  private var launchOrientationName: String? = null
  private var launchOrientationDecidedAtNs = 0L
  private var orientationFromPlayback = false
  private val consumedTvRemoteKeys = mutableSetOf<Int>()

  /**
   * Observer for MPV events.
   */
  private val playerObserver by lazy { PlayerObserver(this) }

  /**
   * True when the current playback session was launched from the Secure Folder. Files hidden
   * there should never leave a trail in Recents/playback-history, regardless of how playback
   * later navigates (single file, auto-playlist, etc.).
   *
   * `PlayerActivity` is `singleTask`, so opening a new file while the player is already running
   * goes through `onNewIntent` (not `onCreate`) and reuses this same instance. This is a `var`
   * set explicitly in `onCreate` and recomputed from the current intent in `onNewIntent`
   * whenever genuinely new media is loaded — not a `by lazy` computed once and cached for the
   * activity's whole lifetime — so a stale value from an earlier, non-secure session can't
   * survive into a later secure-folder one (or vice versa). Defaults to `false` here since
   * `intent` isn't safely readable this early (before `onCreate`/`attach`).
   */
  private var isSecureFolderLaunch = false

  // ==================== Dependency Injection ====================

  /**
   * Repository for managing playback state.
   */
  private val playbackStateRepository: PlaybackStateRepository by inject()

  private val torrentStreamingEngine: TorrentStreamingEngine by inject()

  private val networkStreamEntryRepository: NetworkStreamEntryRepository by inject()

  private val networkHttpClient: OkHttpClient by inject()

  private val androidCookieJar: AndroidCookieJar by inject()

  /**
   * Repository for managing playlists.
   */
  private val playlistRepository: app.gyrolet.mpvrx.database.repository.PlaylistRepository by inject()

  /**
   * Preferences for player settings.
   */
  private val playerPreferences: PlayerPreferences by inject()
  private val gesturePreferences: app.gyrolet.mpvrx.preferences.GesturePreferences by inject()

  /**
   * Preferences for audio settings.
   */
  private val audioPreferences: AudioPreferences by inject()

  /**
   * Preferences for subtitle settings.
   */
  private val subtitlesPreferences: SubtitlesPreferences by inject()

  /**
   * Preferences for decoder and renderer settings.
   */
  private val decoderPreferences: DecoderPreferences by inject()

  /**
   * Preferences for advanced settings.
   */
  private val advancedPreferences: AdvancedPreferences by inject()

  private val mpvConfigCache: MpvConfigCache by inject()

  /**
   * Preferences for browser settings.
   */
  private val browserPreferences: BrowserPreferences by inject()
  private val thumbnailRepository: ThumbnailRepository by inject()
  private val foldersPreferences: FoldersPreferences by inject()

  /**
   * Preferences for appearance settings.
   */
  private val appearancePreferences: AppearancePreferences by inject()

  private val googleFontsRepository: GoogleFontsRepository by inject()

  /**
   * Track selector for automatic audio/subtitle selection
   */
  private val trackSelector: TrackSelector by lazy {
    TrackSelector(audioPreferences, subtitlesPreferences)
  }

  // ==================== Views ====================

  /**
   * The MPV player view.
   */
  val player by lazy { binding.player }

  override fun currentThumbnailSource(): String? = currentPlayableUri

  override fun isCurrentMediaKnownAudio(): Boolean {
    val extension =
      sequenceOf(fileName, currentPlayableUri)
        .filterNotNull()
        .map { it.fileExtension() }
        .firstOrNull { it in FileTypeUtils.AUDIO_EXTENSIONS || it in FileTypeUtils.VIDEO_EXTENSIONS }
    if (extension != null) return extension in FileTypeUtils.AUDIO_EXTENSIONS
    return isKnownAudioLaunch(intent)
  }

  // ==================== State Management ====================

  /**
   * Current video file name being played.
   */
  private var fileName by mutableStateOf("")

  /**
   * Unique identifier for the current media, used for saving/loading playback state.
   * For network streams, this includes a hash of the URI to ensure uniqueness.
   */
  private var mediaIdentifier = ""
  private var legacyMediaIdentifier: String? = null

  /**
   * Identifier of the video whose playback state is currently being persisted.
   *
   * This is intentionally decoupled from [mediaIdentifier]: when switching playlist
   * items, [mediaIdentifier] is updated to the *next* video before MPV has finished
   * transitioning, but the still-loaded (previous) video is the one whose position
   * must be saved. If a save fires in that window (e.g. onPause/onStop/onDestroy or a
   * scheduled save), writing under the live [mediaIdentifier] would stamp the next
   * video's record with the previous video's position — making "next" resume from
   * where the prior item left off. [activeSaveMediaIdentifier] is only re-pointed to
   * the incoming video inside [handleFileLoaded], so any save during the transition
   * lands on the correct (outgoing) record.
   */
  @Volatile
  private var activeSaveMediaIdentifier: String = ""

  private var lastLockedControlsBackPressAtMs = 0L

  /**
   * Playlist of URIs for sequential playback
   */
  internal var playlist: List<Uri> = emptyList()

  /**
   * Database metadata for playlist items, if the current playlist was loaded from Room.
   */
  private var playlistItems: List<PlaylistItemEntity> = emptyList()

  /**
   * Original network metadata for intent-backed WebDAV/SMB/FTP playlists.
   */
  private var networkPlaylistPaths: List<String> = emptyList()
  private var networkPlaylistTitles: List<String> = emptyList()
  private var networkPlaylistArtworkUrls: List<String> = emptyList()
  private var networkPlaylistHeaders: List<Map<String, String>> = emptyList()
  private var networkPlaylistConnectionId: Long = -1L

  /**
   * Playlist metadata for the current Room-backed playlist.
   */
  private var playlistEntity: PlaylistEntity? = null

  /**
   * Current index in the playlist
   */
  internal var playlistIndex: Int = 0

  private data class SavedPlaylistSelection(
    val index: Int,
    val stableId: String?,
    val originalUri: String?,
  )

  private data class PendingMediaLoadRecovery(
    val item: PlaybackItem,
    val generation: Long,
    val attempt: Int,
    val requestGeneration: Long,
    val legacyMediaIdentifier: String? = null,
    val ytdlFormat: String? = null,
    val positionRestoreOverride: PlaybackPositionRestoreOverride? = null,
  )

  private var pendingSavedPlaylistSelection: SavedPlaylistSelection? = null
  private var acceptedPreparedPlaybackLaunch: PreparedPlaybackLaunch? = null
  private var scriptRuntimeRestartPending = false
  private var coreRecoveryPending = false
  private var youtubeAuthenticationRecovery: PendingMediaLoadRecovery? = null

  /**
   * Playlist ID for tracking play history (optional, only for custom playlists)
   */
  private var playlistId: Int? = null

  /**
   * Tracks the starting offset of the loaded playlist window in the full playlist.
   * Used for windowed loading to prevent ANR with large playlists.
   */
  private var playlistWindowOffset: Int = 0

  /**
   * Total count of items in the full playlist (when using windowed loading).
   * -1 means unknown or not using windowed loading.
   */
  var playlistTotalCount: Int = -1
    private set

  /**
   * Indicates whether the current playlist is an M3U playlist sourced from database.
   * Used to skip thumbnail/metadata extraction for network streams.
   */
  private var isM3uPlaylist: Boolean = false

  /**
   * Helper for managing Picture-in-Picture mode.
   */
  private lateinit var pipHelper: MPVPipHelper
  private lateinit var castPlaybackController: CastPlaybackController
  private var externalDisplayManager: ExternalDisplayManager? = null

  private var isReady = false // Single flag: true when video loaded and ready
  private var isUserFinishing = false
  private var lastExitBackPressAtMs: Long? = null
  private var isBackgroundPlaybackSessionActive = false
  private var reusingPlaybackSessionOnLaunch = false
  private var playbackOwnerToken = 0L
  private var wasInPipMode = false
  private var isAmbientPipMode by mutableStateOf(false)

  // The video layout's Liquid Glass samples this album art recording while audio plays there.
  private var presentationArtworkBackdrop by mutableStateOf<LayerBackdrop?>(null)

  // The layout last applied to the window; a change switches orientation and brightness with it.
  private var shownAudioLayout: Boolean? = null
  private val videoHiddenForGeneration = MutableStateFlow<Long?>(null)
  private var handledPipDismissal = false
  private var pendingPipExitResolution = false
  private var pendingBackgroundTransition = false
  private var pendingBackNavigationBackgroundTransition = false
  private var returnToBrowserAfterMinimize = false
  private var predictivePlayerSheetDrag: PlayerSheetDrag? = null
  private var predictivePlayerSheetRestoreJob: Job? = null

  // The controls' opacity when a back gesture started previewing the player leaving; NaN otherwise.
  private var predictiveBackControlsAlpha = Float.NaN

  // The player shrinks itself into the mini player before finishing; see PlayerSheetTransitions.
  private var sheetCollapse = SheetCollapse.NONE
  private var finishAfterSheetCollapse = false
  private var backPressHandlerInstalled = false
  private var noisyReceiverRegistered = false
  private var isInBackgroundPlayback = false // Track if we are currently in background playback mode

  // A long press on the background button plays this video in the background once, even with
  // the switch off, until the player is on screen again.
  private var backgroundPlaybackOnce = false
  private var screenStateReceiverRegistered = false
  private var mpvInitialized = false // Track MPV initialization state
  private var viewModelHostAttached = false
  private var torrentPickerHandoff = false
  private var savePlaybackStateJob: Job? = null // Track ongoing save job
  private var lastImmediatePlaybackStateSnapshot: PlaybackStateSnapshot? = null
  private var wasPlayingBeforePause = false // Track if video was playing before pause
  private var resumeAfterUnlockJob: Job? = null
  private var rendererAfterUnlockJob: Job? = null

  // On older Android versions, LifecycleRegistry publishes STARTED after onStart returns.
  private var playbackActivityStarted = false
  private var rendererRecoveryWakeLock: PowerManager.WakeLock? = null
  private var jellyfinSessionReporter: JellyfinSessionReporter? = null
  private var jellyfinProgressJob: Job? = null
  private val screenUnlockPlaybackController = ScreenUnlockPlaybackController()
  private var backgroundServiceSyncJob: Job? = null
  private var deferredFontSyncJob: Job? = null
  private var deferredMpvAssetSyncJob: Job? = null
  private var mpvAssetPreparationJob: Job? = null
  private var mpvCorePreparationJob: Deferred<String?>? = null
  private var playerCreationJob: Job? = null
  private var playerControlsReady by mutableStateOf(false)
  private var playerControlsComposed = false
  private var systemBarsAutoHideJob: Job? = null
  private var videoParamRefreshJob: Job? = null
  private var intentSubtitleJob: Job? = null
  private var subtitleAutoloadJob: Job? = null
  private var mediaLoadJob: Job? = null
  private var playbackLoadRetryJob: Job? = null
  private var playbackLoadWatchdogJob: Job? = null

  @Volatile private var pendingMediaLoadRecovery: PendingMediaLoadRecovery? = null

  @Volatile private var mediaRequestGeneration = 0L
  private var eofAdvanceJob: Job? = null

  @Volatile private var isAdvancingAtEof = false

  @Volatile private var playWhenFileLoaded = false
  private var pendingVideoParamRefreshRequiresShaderReload = false
  private var pendingBackgroundThumbnailKey: String? = null
  private var lastBackgroundThumbnailKey: String? = null
  private var lastBackgroundThumbnail: Bitmap? = null
  private var currentPlayableUri: String? = null // Store current URI for notification re-entry
  private val playbackRenderDispatcher = Dispatchers.Main
  private val mediaLoadDispatcher = Dispatchers.Default.limitedParallelism(1)

  // ==================== Background Playback ====================

  /**
   * Reference to the background playback service.
   */
  private var mediaPlaybackService: MediaPlaybackService? = null

  /**
   * Tracks whether we're currently bound to the background playback service.
   */
  private var serviceBound = false

  // ==================== Audio Focus ====================

  /**
   * Audio focus request for API 26+.
   */
  private var audioFocusRequest: AudioFocusRequest? = null

  private var audioFocusRequestActive = false
  private var holdsAudioFocus = false
  private var resumeOnAudioFocusGain = false
  private var playbackDelayedForAudioFocus = false
  private var volumeBeforeAudioFocusDuck: Double? = null

  // ==================== Broadcast Receivers ====================

  /**
   * Receiver for handling noisy audio events.
   */
  private val noisyReceiver =
    object : BroadcastReceiver() {
      override fun onReceive(
        context: Context?,
        intent: Intent?,
      ) {
        if (!ownsPlaybackSession()) return
        if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
          viewModel.pause()
          window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
      }
    }

  private val screenStateReceiver =
    object : BroadcastReceiver() {
      override fun onReceive(
        context: Context?,
        intent: Intent?,
      ) {
        if (!ownsPlaybackSession()) return
        when (intent?.action) {
          Intent.ACTION_SCREEN_OFF -> {
            screenUnlockPlaybackController.onScreenTurnedOff(
              autoplayAfterScreenUnlockEnabled = !isTelevision && playerPreferences.autoplayAfterScreenUnlock.get(),
              wasPlayingBeforePause = wasPlayingBeforePause,
              isCurrentlyPaused = viewModel.paused,
              backgroundPlaybackActive = isBackgroundPlaybackEnabled(),
              isUserFinishing = isUserFinishing,
              isFinishing = isFinishing,
            )
          }
          Intent.ACTION_USER_PRESENT -> {
            restoreForegroundVideoAndAmbientIfUnlocked()
            resumePlaybackAfterScreenUnlockIfNeeded()
          }
          Intent.ACTION_SCREEN_ON -> {
            restoreForegroundVideoAndAmbientIfUnlocked()
            resumePlaybackAfterScreenUnlockIfNeeded()
          }
        }
      }
    }

  /**
   * Listener for audio focus changes.
   */
  private val audioFocusChangeListener =
    AudioManager.OnAudioFocusChangeListener { focusChange ->
      if (audioPreferences.ignoreAudioFocus.get()) return@OnAudioFocusChangeListener
      PlaybackActivityOwner.runIfOwner(playbackOwnerToken, Unit) {
        when (focusChange) {
          AudioManager.AUDIOFOCUS_LOSS -> {
            audioFocusRequestActive = false
            holdsAudioFocus = false
            resumeOnAudioFocusGain = false
            playbackDelayedForAudioFocus = false
            restoreDuckedAudioVolume()
            // Ignore the loss caused by handing off playback to the detached
            // MediaPlaybackService so minimizing into the Mini Player does not pause.
            val handoff =
              isFinishing ||
                isDestroyed ||
                isBackgroundPlaybackSessionActive ||
                MediaPlaybackService.isActivityHandoffInProgress()
            if (!handoff) {
              // Focus callbacks must not use the ordinary pause action: it abandons focus and can
              // erase the resume intent while Android is still dispatching a transient focus cycle.
              PlaybackSession.setPropertyBoolean("pause", true)
              abandonAudioFocus()
            }
          }

          AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
            holdsAudioFocus = false
            val handoff =
              isFinishing ||
                isDestroyed ||
                isBackgroundPlaybackSessionActive ||
                MediaPlaybackService.isActivityHandoffInProgress()
            if (!handoff) {
              val wasPlaying = PlaybackSession.getPropertyBoolean("pause") == false
              // Android can dispatch the same transient loss more than once during a call. Once a
              // playing session has requested resume, a later callback must not overwrite it merely
              // because the first callback already paused mpv.
              resumeOnAudioFocusGain = resumeOnAudioFocusGain || wasPlaying
              PlaybackSession.setPropertyBoolean("pause", true)
            }
          }

          AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
            if (volumeBeforeAudioFocusDuck == null) {
              PlaybackSession.getPropertyDouble("volume")?.let { volume ->
                volumeBeforeAudioFocusDuck = volume
                PlaybackSession.setPropertyDouble("volume", volume * 0.5)
              }
            }
          }

          AudioManager.AUDIOFOCUS_GAIN -> {
            if (audioFocusRequestActive) {
              audioFocusRequestActive = true
              holdsAudioFocus = true
              restoreDuckedAudioVolume()
              val shouldResume = resumeOnAudioFocusGain || playbackDelayedForAudioFocus
              resumeOnAudioFocusGain = false
              playbackDelayedForAudioFocus = false
              if (shouldResume) PlaybackSession.setPropertyBoolean("pause", false)
            }
          }

          AudioManager.AUDIOFOCUS_REQUEST_FAILED -> {
            Log.d(TAG, "Audio focus request failed")
          }
        }
      }
    }

  @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
  override fun startActivityForResult(
    intent: Intent,
    requestCode: Int,
    options: Bundle?,
  ) =
    startForResultOrToast(intent, requestCode) { target -> super.startActivityForResult(target, requestCode, options) }

  override fun onCreate(savedInstanceState: Bundle?) {
    // A fresh launch drops the rotation picked for the previous session; re-entry keeps it.
    if (savedInstanceState == null && intent.action != MediaPlaybackService.ACTION_OPEN_PLAYER) {
      PlayerOrientationPolicy.manualOrientation = null
    }
    applyInitialVideoOrientation(intent)
    if (intent.action == MediaPlaybackService.ACTION_OPEN_PLAYER) {
      applyLiveSessionOrientation(isAudioHint = intent.getBooleanExtra("is_audio", false))
    }
    val initialAudio =
      isKnownAudioLaunch(intent) ||
        (intent.action == MediaPlaybackService.ACTION_OPEN_PLAYER && intent.getBooleanExtra("is_audio", false))
    val initialLightBars = initialAudio && !isAppDarkMode()
    applyEdgeToEdge(isDarkBars = !initialLightBars, isAudio = initialAudio)
    super.onCreate(savedInstanceState)
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
      applyLegacySystemBars(
        showStatus = initialAudio,
        showNavigation = initialAudio,
        isAudio = initialAudio,
        lightBars = initialLightBars,
      )
    }
    // Kick the multi-MB asset copy and the user mpv.conf SAF walk off the main thread first, so
    // they run concurrently with everything below instead of being joined inside setupMPV().
    startMpvAssetPreparation()
    // Derive every init option value up front on IO. Only the option writes themselves need the
    // core, so this overlaps with layout inflation and the Compose trees.
    player.prepareInitInputs()
    val animateSheet =
      intent.action == MediaPlaybackService.ACTION_OPEN_PLAYER &&
        PlayerSheetTransitions.motion?.destination == PlayerSheetDestination.FULL
    val launchSource = intent.getStringExtra("launch_source")
    val isMusicLibraryLaunch =
      launchSource == "music_library" ||
        launchSource == "music_play_all" ||
        launchSource == "music_shuffle"
    val enterAnimation =
      when {
        animateSheet || (launchSource == "mini_player" && PlayerSheetTransitions.reducedMotion) -> 0
        intent.action == MediaPlaybackService.ACTION_OPEN_PLAYER || isMusicLibraryLaunch -> R.anim.slide_in_up
        else -> android.R.anim.fade_in
      }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, enterAnimation, 0)
    } else {
      @Suppress("DEPRECATION")
      overridePendingTransition(enterAnimation, 0)
    }
    if (intent.action == MediaPlaybackService.ACTION_OPEN_PLAYER && player.userScriptsNeedReload()) {
      currentPlaybackIntentForScriptReload()?.let { playbackIntent ->
        setIntent(playbackIntent)
        applyInitialVideoOrientation(playbackIntent)
      }
    }
    if (redirectUnselectedTorrentToPicker(intent, finishCurrent = true)) return
    if (!acceptPreparedPlaybackLaunch(intent)) {
      finish()
      return
    }
    playbackOwnerToken = PlaybackActivityOwner.claim()
    pendingSavedPlaylistSelection =
      savedInstanceState
        ?.takeUnless { intent.getBooleanExtra(EXTRA_SCRIPT_RUNTIME_RESTART, false) }
        ?.toSavedPlaylistSelection()
    intent.removeExtra(EXTRA_SCRIPT_RUNTIME_RESTART)
    if (!beginMediaRequest()) {
      finish()
      return
    }
    // Read from the actual launch intent now that it's safe to (see isSecureFolderLaunch kdoc).
    isSecureFolderLaunch = intent.getStringExtra("launch_source") == "secure_folder"
    // Decide whether a live background core is being adopted before native initialization can
    // change session state, then overlap MPVLib.init() with the remaining Android window setup.
    releaseDetachedBackgroundPlaybackBeforeFreshLaunch()
    startMpvCorePreparation()
    if (isKnownAudioLaunch(intent)) coverVideoForAudioLoad()
    setContentView(binding.root)
    setupPipHelper()

    // Let Android create/draw the Surface while assets and libmpv initialize. A blocking join
    // here serializes those independent jobs, even though preparation itself runs on IO.
    if (animateSheet) setupPlayerControls(ready = false)
    setupBackPressHandler()
    playerCreationJob =
      lifecycleScope.launch {
        val initError = awaitMpvCorePreparation()
        lifecycle.withStarted {
          if (isFinishing || isDestroyed || !ownsPlaybackSession()) return@withStarted
          if (initError == null && reusingPlaybackSessionOnLaunch) {
            MediaPlaybackService.prepareForActivityHandoff()
          }
          completePlayerCreation(initError)
          if (!mpvInitialized || isFinishing) return@withStarted
          onPlaybackStarted()
          if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) onPlaybackResumed()
        }
      }
  }

  private fun completePlayerCreation(initError: String?) {
    // A detached background session belongs to PlaybackSession, not to the old Activity.
    // Notification re-entry attaches this new surface to that live core without reloading it.
    val setupResult = setupMPV(initError)
    if (setupResult != null) {
      isUserFinishing = true
      val title = getString(R.string.toast_playback_load_failed)
      val message = if (setupResult == title) title else "$title: $setupResult"
      Toast.makeText(this, message, Toast.LENGTH_LONG).show()
      finish()
      return
    }
    externalDisplayManager =
      if (isTelevision) {
        null
      } else {
        ExternalDisplayManager(this) { active ->
          onExternalDisplayStateChanged(active)
        }.also {
          it.enabled = playerPreferences.externalDisplayProjection.get()
          it.start()
        }
      }
    // Construct the Activity-scoped adapter only after the process-wide native core exists;
    // its StateFlow declarations register native properties during ViewModel initialization.
    viewModel.attachHost(this)
    viewModelHostAttached = true
    viewModel.onMpvCoreInitialized()
    // Insets and system-bar collectors read the ViewModel, which registers native properties.
    // Install them only after core initialization, including on a fully asynchronous cold open.
    setupSystemBarsAutoHide()
    // Audio focus and video transforms must be ready before loadfile can begin. The remaining UI,
    // media-session and notification plumbing is initialized after the load has been dispatched.
    setupAudio()
    setupVideoTransformObserver()
    // Note: screenStateReceiver is now registered in onStart() and
    // unregistered in onStop(), matching the noisyReceiver pattern.
    // Previously it was registered here in onCreate and stayed registered
    // for the entire Activity lifetime — including while paused/stopped —
    // which wasted battery (every ACTION_SCREEN_OFF / ACTION_USER_PRESENT
    // woke the Activity) and risked leaking the receiver if onDestroy was
    // skipped. See issue 2.3 in the leak audit.

    playlistId = intent.getIntExtra("playlist_id", -1).takeIf { it != -1 }
    playlistIndex = intent.getIntExtra("playlist_index", -1).takeIf { it >= 0 }
      ?: intent.getIntExtra("playlistIndex", 0)
    loadNetworkPlaylistMetadata(intent)

    // Load playlist from intent extras first (fast path - backward compatibility)
    playlist =
      if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
        intent.getParcelableArrayListExtra("playlist", Uri::class.java) ?: emptyList()
      } else {
        @Suppress("DEPRECATION")
        intent.getParcelableArrayListExtra("playlist") ?: emptyList()
      }

    val preparedPlaybackQueue =
      playlist.isEmpty() && restorePreparedPlaybackQueue(intent)

    var restoredSavedPlaylistItem = false
    if (playlist.isNotEmpty()) {
      playlistIndex = playlistIndex.coerceIn(0, playlist.lastIndex)
      restoredSavedPlaylistItem = applyPendingSavedSelection(playlist)
      playlistWindowOffset = 0
      playlistTotalCount = playlist.size
      viewModel.refreshPlaylistItems()
    }
    val hasReusableSavedPlaybackSession = hasValidSavedPlaybackSession()

    // If playlist is empty but playlist_id is provided, load asynchronously from database
    // Load all items - LazyColumn handles pagination/virtualization efficiently
    if (playlist.isEmpty() && playlistId != null && !hasReusableSavedPlaybackSession) {
      lifecycleScope.launch(Dispatchers.IO) {
        val pid = playlistId ?: return@launch
        try {
          loadPlaylistById(
            pid = pid,
            sourceIntent = intent,
            logPrefix = "Loaded",
          )
        } catch (e: Exception) {
          Log.e(TAG, "Failed to load playlist from database", e)
        }
      }
    }

    // Autoplay and visible navigation controls independently need a sibling queue.
    if (playlist.isEmpty() &&
      playlistId == null &&
      !intent.hasExtra(AudiobookPlayback.EXTRA_BOOK_ID) &&
      playerPreferences.shouldBuildAutomaticQueue(isKnownAudioLaunch(intent)) &&
      !hasReusableSavedPlaybackSession
    ) {
      val path = parsePathFromIntent(intent)
      if (path != null) {
        generatePlaylistFromFolder(path)
      }
    }

    // Extract fileName early so it's available when video loads
    fileName = getFileName(intent)
    if (fileName.isBlank()) {
      fileName = intent.data?.lastPathSegment ?: "Unknown Video"
    }
    legacyMediaIdentifier = getLegacyMediaIdentifier(intent, fileName)
    mediaIdentifier = getMediaIdentifier(intent, fileName)

    // A validated process-local session still owns its queue. Do not clear or republish it before
    // the saved-state attachment below has a chance to claim that exact current item.
    if (intent.action != MediaPlaybackService.ACTION_OPEN_PLAYER &&
      !preparedPlaybackQueue &&
      !hasReusableSavedPlaybackSession
    ) {
      if (playlist.isEmpty()) PlaybackSession.clearQueue() else publishPlaylistToSession()
    }

    // Set HTTP headers (including referer) BEFORE playing the file
    setHttpHeadersFromExtras(intent.extras)

    val attachedToCurrentSession =
      attachToCurrentPlaybackSessionIfRequested() || attachToSavedPlaybackSessionIfValid()
    if (attachedToCurrentSession && intent.getBooleanExtra(EXTRA_PLAYER_PRESENTATION_VIDEO, false)) {
      viewModel.setAudioPlayerPresentation(false)
      intent.removeExtra(EXTRA_PLAYER_PRESENTATION_VIDEO)
    } else if (
      attachedToCurrentSession &&
      intent.action == MediaPlaybackService.ACTION_OPEN_PLAYER &&
      intent.getBooleanExtra("is_audio", false) &&
      !isCurrentMediaKnownAudio()
    ) {
      viewModel.setAudioPlayerPresentation(true)
    }
    if (!attachedToCurrentSession && !restoredSavedPlaylistItem && playlist.isNotEmpty()) {
      pendingSavedPlaylistSelection = null
    }
    val awaitingRoomPlaylistRestore =
      !attachedToCurrentSession && pendingSavedPlaylistSelection != null && playlist.isEmpty() && playlistId != null
    if (!attachedToCurrentSession && restoredSavedPlaylistItem) {
      pendingSavedPlaylistSelection = null
      loadPlaylistItemInternal(playlistIndex, saveCurrentPlaybackState = false)
    } else if (!attachedToCurrentSession && !awaitingRoomPlaylistRestore) {
      getPlayableUri(intent)?.let { playableUri ->
        currentPlayableUri = playableUri
        isReady = false
        viewModel.onVideoLoadStarted()
        val originalUri = extractUriFromIntent(intent)
        val shouldExpandM3u =
          M3uPlaybackPolicy.shouldExpandInApp(
            playableUri = playableUri,
            originalUri = originalUri?.toString(),
            fileName = fileName,
            mimeType = intent.type,
            hasExistingPlaylist = playlist.isNotEmpty(),
            hasPlaylistId = playlistId != null,
          )
        if (shouldExpandM3u) {
          startMediaLoad(playableUri, originalUri?.toString(), expandM3u = true)
        } else {
          startMediaLoad(playableUri, originalUri?.toString())
        }
      }
    }

    // The local/network resolver now runs in parallel with this non-critical Android/UI setup.
    setupBackPressHandler()
    setupVideoAmbientBackground()
    setupPresentationArtwork()
    setupOsdLayer()
    setupPlayerControls()
    setupAudioPlayerViewObserver()
    setupMotionInterpolationObserver()
    setupLiveRendererSwitch()
    lifecycleScope.launch {
      thumbnailRepository.cacheRevision.drop(1).collect {
        backgroundServiceSyncJob?.cancel()
        lastBackgroundThumbnailKey = null
        lastBackgroundThumbnail = null
        pendingBackgroundThumbnailKey = null
        syncBackgroundPlaybackService(updateThumbnail = true)
      }
    }
    observePlaybackSessionQueue()
    observeTorrentStreamingState()
    setupCastPlayback()

    // Video mode waits for mpv geometry; every other preference is decidable now. Audio launches
    // always decide now. In the waiting case applyInitialVideoOrientation already ran before
    // super.onCreate() with the intent's geometry. A live session already has geometry, so
    // re-entry from the mini player refines its remembered orientation immediately.
    if (attachedToCurrentSession ||
      isKnownAudioLaunch(intent) ||
      playerPreferences.orientation.get() != PlayerOrientation.Video
    ) {
      setOrientation()
    }

    // Apply persisted shuffle state after playlist is loaded
    viewModel.applyPersistedShuffleState()

    lifecycleScope.launch {
      repeatOnLifecycle(Lifecycle.State.STARTED) {
        combine(
          advancedPreferences.selectedLuaScripts.changes(),
          advancedPreferences.enableLuaScripts.changes(),
          advancedPreferences.mpvConfStorageUri.changes(),
        ) { scripts, enabled, directory -> Triple(scripts, enabled, directory) }
          .collectLatest {
            delay(200)
            if (!mpvInitialized) return@collectLatest
            if (applyUserScriptChangesLive()) return@collectLatest
            if (!player.userScriptsNeedReload()) return@collectLatest
            PlaybackSession.state.first { state ->
              state.phase !in setOf(PlaybackPhase.INITIALIZING, PlaybackPhase.LOADING, PlaybackPhase.STOPPING)
            }
            restartForUserScriptChanges()
          }
      }
    }

    lifecycleScope.launch {
      audioPreferences.audioOrientation.changes().drop(1).collect {
        if (isAudioLayoutShown() ||
          (
            playerPreferences.orientation.get() == PlayerOrientation.Video &&
              (viewModel.isAudioOnly.value || isCurrentMediaKnownAudio())
          )
        ) {
          setOrientation()
        }
      }
    }

    lifecycleScope.launch {
      playerPreferences.orientation.changes().drop(1).collect {
        // A preference picked in settings replaces the rotation-button choice.
        PlayerOrientationPolicy.manualOrientation = null
        if (!isAudioLayoutShown()) setOrientation()
      }
    }

    lifecycleScope.launch {
      playerPreferences.keepScreenOnWhenPaused.changes().drop(1).collect {
        updateKeepScreenOn()
      }
    }

    lifecycleScope.launch {
      audioPreferences.ignoreAudioFocus.changes().distinctUntilChanged().collect { ignore ->
        if (!mpvInitialized || !ownsPlaybackSession()) return@collect
        if (ignore) {
          abandonAudioFocus()
        } else if (MediaPlaybackService.activityForeground &&
          !isBackgroundPlaybackSessionActive &&
          PlaybackSession.getPropertyBoolean("pause") == false &&
          !requestAudioFocus()
        ) {
          PlaybackSession.setPropertyBoolean("pause", true)
        }
      }
    }
  }

  override fun attachBaseContext(newBase: Context?) {
    if (newBase == null) {
      super.attachBaseContext(null)
      return
    }

    // An override configuration is re-merged by the framework on every configuration change.
    // createConfigurationContext() is not, so rotation would drop the scale on devices that
    // handle the rotation themselves instead of recreating the activity.
    applyOverrideConfiguration(appUiScaleOverrideConfiguration(newBase, appearancePreferences.appUiScale.get()))
    super.attachBaseContext(newBase)
  }

  private fun setupBackPressHandler() {
    if (backPressHandlerInstalled) return
    backPressHandlerInstalled = true
    // Always own Back inside PlayerActivity. Letting a plain video fall through to the
    // platform back implementation can defer finish() behind an Activity exit transition,
    // leaving libmpv audio audible after the player UI has already started disappearing.
    val callback =
      object : OnBackPressedCallback(true) {
        override fun handleOnBackStarted(backEvent: BackEventCompat) {
          if (sheetCollapse != SheetCollapse.NONE) return
          applyPredictiveBackProgress(backEvent)
        }

        override fun handleOnBackProgressed(backEvent: BackEventCompat) {
          if (sheetCollapse != SheetCollapse.NONE) return
          applyPredictiveBackProgress(backEvent)
        }

        override fun handleOnBackCancelled() {
          resetPredictiveBackProgress()
        }

        override fun handleOnBackPressed() {
          // Already shrinking into the mini player; a second Back must not restart the hand-off.
          if (sheetCollapse != SheetCollapse.NONE) return
          val sheetDrag = predictivePlayerSheetDrag
          predictivePlayerSheetDrag = null
          resetPredictiveBackProgress(animate = false)
          if (!mpvInitialized) {
            abandonPendingPlayerOpen()
            // Consumed by the collapse when it started; otherwise it must not outlive this window.
            sheetDrag?.let(PlayerSheetTransitions::cancelDrag)
            return
          }
          handleBackPress()
          if (sheetDrag != null && PlayerSheetTransitions.drag === sheetDrag) {
            predictivePlayerSheetRestoreJob =
              lifecycleScope.launch(PlayerMonotonicFrameClock) {
                if (pendingBackNavigationBackgroundTransition) delay(1_000L)
                if (PlayerSheetTransitions.drag === sheetDrag) {
                  PlayerSheetTransitions.restoreDrag(sheetDrag, PlayerSheetTransitions.reducedMotion)
                }
              }
          }
        }
      }

    onBackPressedDispatcher.addCallback(
      this,
      callback,
    )
  }

  private fun applyPredictiveBackProgress(backEvent: BackEventCompat) {
    val sheetGesture =
      if (mpvInitialized) {
        isReady &&
          isCurrentPlaybackAudio() &&
          isMiniPlayerEnabled() &&
          !viewModel.areControlsLocked.value &&
          viewModel.sheetShown.value == Sheets.None &&
          viewModel.panelShown.value == Panels.None &&
          !gesturePreferences.confirmBackToExit.get()
      } else {
        canReturnPendingOpenToMiniPlayer()
      }
    if (sheetGesture && !PlayerSheetTransitions.reducedMotion) {
      predictivePlayerSheetRestoreJob?.cancel()
      val active =
        predictivePlayerSheetDrag
          ?: PlayerSheetTransitions.startDrag(
            PlayerSheetDestination.FULL,
            PlaybackSession.state.value.currentItem
              ?.stableId,
          )
      if (active != null) {
        predictivePlayerSheetDrag = active
        active.expansion = 1f - backEvent.progress.coerceIn(0f, 1f)
        return
      }
    }
    // Only preview leaving when this Back leaves: not while it closes a panel, unlocks controls,
    // or only asks to be pressed again.
    if (predictiveBackControlsAlpha.isNaN() && !backLeavesPlayer()) return
    val root = binding.root
    val width = root.width
    val height = root.height
    if (width == 0 || height == 0) return

    val progress = backEvent.progress.coerceIn(0f, 1f)
    val fromRightEdge = backEvent.swipeEdge == BackEventCompat.EDGE_RIGHT
    val direction = if (fromRightEdge) -1f else 1f
    val scale = 1f - (0.045f * progress)

    root.animate().cancel()
    binding.controls.animate().cancel()
    if (predictiveBackControlsAlpha.isNaN()) predictiveBackControlsAlpha = binding.controls.alpha
    root.pivotX = if (fromRightEdge) width.toFloat() else 0f
    root.pivotY = backEvent.touchY.coerceIn(0f, height.toFloat())
    root.scaleX = scale
    root.scaleY = scale
    root.translationX = direction * width * 0.04f * progress
    binding.controls.alpha = predictiveBackControlsAlpha * (1f - (0.2f * progress))
  }

  /** Whether Back now leaves the player rather than changing something inside it. */
  private fun backLeavesPlayer(): Boolean {
    if (pendingBackNavigationBackgroundTransition) return false
    if (viewModel.sheetShown.value != Sheets.None || viewModel.panelShown.value != Panels.None) return false
    if (viewModel.areControlsLocked.value || (isTelevision && viewModel.controlsShown.value)) return false
    if (!isReady || !gesturePreferences.confirmBackToExit.get()) return true
    val previousPress = lastExitBackPressAtMs ?: return false
    return android.os.SystemClock.elapsedRealtime() - previousPress in 0L..2_000L
  }

  private fun resetPredictiveBackProgress(animate: Boolean = true) {
    predictivePlayerSheetRestoreJob?.cancel()
    predictivePlayerSheetDrag?.let { active ->
      predictivePlayerSheetDrag = null
      if (animate && !PlayerSheetTransitions.reducedMotion && ValueAnimator.areAnimatorsEnabled()) {
        predictivePlayerSheetRestoreJob =
          lifecycleScope.launch(PlayerMonotonicFrameClock) {
            PlayerSheetTransitions.restoreDrag(active, reduceMotion = false)
          }
      } else {
        PlayerSheetTransitions.cancelDrag(active)
      }
    }
    // Back presses without a preview (keys, TV remotes, Android 13 and older) leave the views alone.
    val controlsAlpha = predictiveBackControlsAlpha
    if (controlsAlpha.isNaN()) return
    predictiveBackControlsAlpha = Float.NaN
    binding.root.animate().cancel()
    binding.controls.animate().cancel()
    if (!animate || !ValueAnimator.areAnimatorsEnabled()) {
      binding.root.scaleX = 1f
      binding.root.scaleY = 1f
      binding.root.translationX = 0f
      binding.controls.alpha = controlsAlpha
      return
    }

    binding.root
      .animate()
      .scaleX(1f)
      .scaleY(1f)
      .translationX(0f)
      .setDuration(140L)
      .start()
    binding.controls
      .animate()
      .alpha(controlsAlpha)
      .setDuration(140L)
      .start()
  }

  override fun minimizeToMiniPlayer(): Boolean {
    if (pendingBackNavigationBackgroundTransition || viewModel.areControlsLocked.value) return false
    if (!mpvInitialized ||
      !ownsPlaybackSession() ||
      !isReady ||
      isFinishing ||
      isDestroyed ||
      !isMiniPlayerEnabled()
    ) {
      return false
    }
    if (viewModel.sheetShown.value != Sheets.None || viewModel.panelShown.value != Panels.None) return false
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      val _ =
        runCatching {
          setPictureInPictureParams(
            android.app.PictureInPictureParams
              .Builder()
              .setAutoEnterEnabled(false)
              .build(),
          )
        }
    }
    returnToBrowserAfterMinimize = true
    pendingBackNavigationBackgroundTransition = true
    startSheetCollapse()
    // The player hands its session to the mini player; onPause starts the service as it leaves.
    finishIntoBackgroundPlayback()
    return true
  }

  private fun handleBackPress() {
    // The service is already taking over; a second Back must not start or bind it again.
    if (pendingBackNavigationBackgroundTransition) return
    returnToBrowserAfterMinimize = false
    // Dismiss overlays first; touch devices keep the controls hidden after closing one.
    if (viewModel.sheetShown.value != Sheets.None) {
      lastExitBackPressAtMs = null
      viewModel.sheetShown.update { Sheets.None }
      if (isTelevision) viewModel.showControls()
      return
    }

    if (viewModel.panelShown.value != Panels.None) {
      lastExitBackPressAtMs = null
      viewModel.panelShown.update { Panels.None }
      if (isTelevision) viewModel.showControls()
      return
    }

    if (handleLockedControlsBackPress()) {
      lastExitBackPressAtMs = null
      return
    }

    if (isTelevision && viewModel.controlsShown.value) {
      lastExitBackPressAtMs = null
      viewModel.hideControls()
      return
    }

    // With auto-PiP and "Back enters picture-in-picture" on, Back shrinks a video into PiP instead
    // of closing it. It keeps playing, so it is not an exit and skips the "press again to exit" check.
    if (!isTelevision &&
      !isMiniPlayerEnabled() &&
      shouldEnterPipOnNavigation() &&
      playerPreferences.pipOnBack.get() &&
      enterPipModeSmoothly()
    ) {
      lastExitBackPressAtMs = null
      return
    }

    // With video background playback and "Back keeps the video playing" on, Back keeps the video
    // playing in the background and returns to the previous screen, like Home. That is not an exit
    // either. Android TV has no notification shade to stop it from, so Back still closes it there.
    val videoContinuesInBackground =
      !isTelevision &&
        !isMiniPlayerEnabled() &&
        isReady &&
        (playerPreferences.videoBackgroundPlayback.get() || isAudioPresentationActive()) &&
        playerPreferences.videoBackgroundOnBack.get()

    if (!videoContinuesInBackground && isReady && gesturePreferences.confirmBackToExit.get()) {
      val now = android.os.SystemClock.elapsedRealtime()
      val previousPress = lastExitBackPressAtMs
      if (previousPress == null || now - previousPress !in 0L..2_000L) {
        lastExitBackPressAtMs = now
        Toast.makeText(this, R.string.player_press_back_again_to_exit, Toast.LENGTH_SHORT).show()
        return
      }
    }
    lastExitBackPressAtMs = null

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      val _ =
        runCatching {
          setPictureInPictureParams(
            android.app.PictureInPictureParams
              .Builder()
              .setAutoEnterEnabled(false)
              .build(),
          )
        }
    }

    // Audio hands the live session to the mini player; a video with background playback on keeps
    // playing in the background. onPause starts the service as the player leaves, as in mpv-android.
    if ((isMiniPlayerEnabled() && isReady) || videoContinuesInBackground) {
      pendingBackNavigationBackgroundTransition = true
      startSheetCollapse()
      finishIntoBackgroundPlayback()
      return
    }

    // A screen-off handoff can outlive an unlock that restored the player through window focus.
    // Closing must end it; otherwise finish() treats the service as a live background session
    // and leaves the video playing after the player is gone.
    if (isBackgroundPlaybackSessionActive) endBackgroundPlayback()
    isUserFinishing = true
    finish()
  }

  private fun handleLockedControlsBackPress(): Boolean {
    if (!viewModel.areControlsLocked.value) {
      lastLockedControlsBackPressAtMs = 0L
      return false
    }

    val now = android.os.SystemClock.elapsedRealtime()
    val isSecondPress =
      lastLockedControlsBackPressAtMs != 0L &&
        now - lastLockedControlsBackPressAtMs <= LOCKED_CONTROLS_DOUBLE_BACK_TIMEOUT_MS

    if (isSecondPress) {
      lastLockedControlsBackPressAtMs = 0L
      viewModel.unlockControls()
    } else {
      lastLockedControlsBackPressAtMs = now
      viewModel.showControls()
      Toast
        .makeText(
          this,
          R.string.player_press_back_again_to_unlock,
          Toast.LENGTH_SHORT,
        ).show()
    }
    return true
  }

/**
   * Mounts the controls Compose tree.
   *
   * [PlayerControls] is a 2.7k-line composable with its own preference and MPV subscriptions, and
   * inflating it inline here made it the single largest item in `onCreate` — larger than the MPV
   * core bring-up it was blocking. Nothing in it is visible on arrival: the controls start hidden
   * and only appear on a tap or a key event. So the tree is mounted on the first frame after layout
   * rather than before it, which takes the whole composition off the open path while still landing
   * well before the user can plausibly interact.
   *
   * An input arriving inside that one-frame window is not lost: every tap and key path already sets
   * `viewModel.controlsShown`, which the tree reads when it mounts, so the controls still appear.
   */
  private fun setupPlayerControls(ready: Boolean = true) {
    if (ready && !playerControlsReady) {
      playerControlsReady = true
      lifecycleScope.launch {
        // HDR shader/color-space changes can invalidate the sample even when the same TextureView
        // remains attached. React to the mode separately from the surface selection.
        var previousHdrSignature: Pair<Boolean, HdrScreenMode>? = null
        combine(
          appearancePreferences.liquidGlassEnabled.changes(),
          decoderPreferences.hdrScreenOutput.changes(),
          decoderPreferences.hdrScreenMode.changes(),
          appearancePreferences.liquidGlassInHdr.changes(),
          decoderPreferences.mediaCodecEmbed.changes(),
        ) { glass, hdr, hdrMode, glassInHdr, mediaCodecEmbed ->
          Triple(
            shouldUseTextureRendering(
              liquidGlass = glass,
              hdrOutput = hdr,
              liquidGlassInHdr = glassInHdr,
              mediaCodecEmbed = mediaCodecEmbed,
            ),
            hdr,
            hdrMode,
          )
        }.distinctUntilChanged().collect { (useTexture, hdr, hdrMode) ->
          val hdrSignature = hdr to hdrMode
          if (previousHdrSignature != null && previousHdrSignature != hdrSignature) {
            player.invalidateTextureFrameReadiness()
          }
          previousHdrSignature = hdrSignature
          player.setTextureRendering(useTexture)
        }
      }
      lifecycleScope.launch {
        combine(
          decoderPreferences.dolbyVisionDirect.changes(),
          decoderPreferences.mediaCodecEmbed.changes(),
        ) { dolbyVisionDirect, mediaCodecEmbed ->
          DolbyVisionDirect.wantsDirectOutput(dolbyVisionDirect, mediaCodecEmbed)
        }.distinctUntilChanged().collect { player.setDolbyVisionDirectOutput(it) }
      }
      lifecycleScope.launch {
        repeatOnLifecycle(Lifecycle.State.STARTED) {
          PlaybackSession.propString[ANDROID_VIDEO_RECT].collect { player.setVideoRect(it) }
        }
      }
    }
    if (playerControlsComposed) return
    playerControlsComposed = true

    fun composeControls() {
      if (isDestroyed || isFinishing) return
      binding.controls.setContent {
        MpvrxTheme {
          Box(modifier = Modifier.fillMaxSize()) {
            if (playerControlsReady) {
              PlayerControls(
                viewModel = viewModel,
                onBackPress = ::handleBackPress,
                videoSurface = binding.player,
                modifier = Modifier,
                artworkView = binding.presentationArtwork,
                artworkBackdrop = presentationArtworkBackdrop,
              )
            }
            PlayerSheetTransitionOverlay(
              PlayerSheetDestination.FULL,
              contentReady = playerControlsReady,
              onMinimize = ::minimizeFromHandOff,
            )
            RemotePairingPrompt()
            YouTubeAuthenticationRecovery(onRetry = ::retryAfterYouTubeCookieImport)
          }
        }
      }
    }
    if (PlayerSheetTransitions.motion?.destination == PlayerSheetDestination.FULL) {
      composeControls()
    } else {
      binding.controls.postOnAnimation { composeControls() }
    }
  }

  private fun setupPresentationArtwork() {
    binding.presentationArtwork.setViewCompositionStrategy(
      ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed,
    )
    // Pre-Android 11 stops inset dispatch at a consuming sibling, which would starve the controls of IME insets.
    binding.presentationArtwork.consumeWindowInsets = false
    binding.presentationArtwork.setContent {
      MpvrxTheme {
        PresentationArtwork(viewModel) { presentationArtworkBackdrop = it }
      }
    }
  }

  /**
   * FongMi build: mpv draws subtitles, statistics and its OSD on a layer of their own, above YouTube
   * Ambient and the album art but below the controls, instead of into the video Surface under them.
   */
  private fun setupOsdLayer() {
    if (!DolbyVisionDirect.isBuildSupported) return
    binding.osdLayer.visibility = View.VISIBLE
    player.setOsdLayer(binding.osdLayer)
  }

  private fun setupVideoAmbientBackground() {
    binding.ambientBackground.setViewCompositionStrategy(
      ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed,
    )
    // Pre-Android 11 stops inset dispatch at a consuming sibling, which would starve the controls of IME insets.
    binding.ambientBackground.consumeWindowInsets = false

    // Don't mount the capture overlay until Ambient has been enabled at least once.
    if (viewModel.isAmbientEnabled.value) {
      setVideoAmbientBackgroundContent()
    } else {
      lifecycleScope.launch {
        // `first` unsubscribes once the preference turns on, so this costs one idle subscription
        // while the effect is off instead of a mounted composition.
        viewModel.isAmbientEnabled.first { it }
        setVideoAmbientBackgroundContent()
      }
    }
  }

  private fun setVideoAmbientBackgroundContent() {
    binding.ambientBackground.setContent {
      val enabled by viewModel.isAmbientEnabled.collectAsState()
      val style by viewModel.ambientStyle.collectAsState()
      val edgeBlend by viewModel.ambientYouTubeEdgeBlend.collectAsState()
      val lifecycleActive by viewModel.isAmbientLifecycleActive.collectAsState()
      val isAudioOnly by viewModel.isAudioOnly.collectAsState()
      val presentation by viewModel.playerPresentation.collectAsState()
      val playbackState by PlaybackSession.state.collectAsState()
      val osdDimensions by PlaybackSession.propNode["osd-dimensions"].collectAsState()
      val directRect by PlaybackSession.propString[ANDROID_VIDEO_RECT].collectAsState()
      val statisticsPage by PlaybackSession.visibleStatisticsPage.collectAsState()
      val osdLayer by PlaybackSession.osdOverlayAttached.collectAsState()
      val hdrScreenMode by viewModel.hdrScreenMode.collectAsState()
      val orientation = LocalConfiguration.current.orientation
      val followZoom by playerPreferences.overlaysFollowVideoZoom.collectPreferenceAsState()
      val zoom by viewModel.videoZoom.collectAsState()
      val panX by viewModel.videoPanX.collectAsState()
      val panY by viewModel.videoPanY.collectAsState()
      var viewport by remember { mutableStateOf(IntSize.Zero) }
      val picture =
        remember(osdDimensions, directRect) {
          MpvVideoRect.parse(directRect) ?: MpvVideoRect.fromOsdDimensions(osdDimensions)
        }
      val pictureBounds =
        picture?.let {
          youtubeAmbientPictureBounds(
            it,
            viewport,
            if (followZoom) videoZoomMultiplier(zoom) else 1f,
            if (followZoom) panX else 0f,
            if (followZoom) panY else 0f,
          )
        } ?: Rect.Zero
      val hasMargins =
        !pictureBounds.isEmpty &&
          (
            pictureBounds.left > 0f ||
              pictureBounds.top > 0f ||
              pictureBounds.right < viewport.width ||
              pictureBounds.bottom < viewport.height
          )
      val playbackReady =
        playbackState.phase == PlaybackPhase.READY || playbackState.phase == PlaybackPhase.BACKGROUND
      val canShowAmbient =
        lifecycleActive &&
          style == AmbientStyle.YouTube &&
          !MpvConfigOverridePolicy.ownsAny(MpvConfigControlledFeatures.AMBIENT) &&
          !isAudioOnly &&
          presentation != true &&
          !isAmbientPipMode &&
          playbackReady &&
          playbackState.surfaceAttached
      val active = enabled && canShowAmbient && hasMargins
      val fadeMillis = if (AppMotion.playerReducedMotion()) 0 else 200
      val ambientFrame =
        rememberVideoAmbientFrame(
          surfaceView = binding.player,
          active = active,
          playbackGeneration = playbackState.generation,
          hdrScreenMode = hdrScreenMode,
          orientation = orientation,
          isSurfaceReadyProvider = {
            val state = PlaybackSession.state.value
            state.surfaceAttached &&
              (state.phase == PlaybackPhase.READY || state.phase == PlaybackPhase.BACKGROUND) &&
              binding.player.isSurfaceReady &&
              !binding.player.isLayoutRequested
          },
          isPlayingProvider = {
            !PlaybackSession.state.value.paused
          },
          captureBoundsProvider = { picture?.let(binding.player::ambientCaptureBounds) },
          fadeOutMillis = fadeMillis.toLong(),
          fallbackFrameProvider = { dimension ->
            withContext(Dispatchers.IO) {
              runCatching { PlaybackSession.grabThumbnail(dimension) }.getOrNull()
            }
          },
        )
      MpvrxTheme {
        // FongMi's OSD layer draws statistics above Ambient. Elsewhere mpv draws them into the video
        // Surface under it, so Ambient only steps back while a page is open to keep them readable.
        val fullOpacity = if (statisticsPage != 0 && !osdLayer) AMBIENT_OPACITY_WITH_STATISTICS else 1f
        val opacity =
          animateFloatAsState(
            targetValue = if (active && ambientFrame.frame != null) fullOpacity else 0f,
            animationSpec = tween(fadeMillis),
            label = "youtubeAmbientOpacity",
          )
        val showOverlay = canShowAmbient && hasMargins && ambientFrame.frame != null && (active || opacity.value > 0f)
        Box(Modifier.fillMaxSize().onSizeChanged { viewport = it }) {
          if (showOverlay) {
            if (!osdLayer) {
              // mpv composites subtitles into the Surface. Keep text out of the painted margins.
              DisposableEffect(playbackState.generation) {
                val owner = playbackOwnerToken
                PlaybackSession.keepYouTubeAmbientSubtitlesInsidePicture(owner, true)
                onDispose { PlaybackSession.keepYouTubeAmbientSubtitlesInsidePicture(owner, false) }
              }
            }
            // Use mpv's rendered picture as the cutout; toggling Ambient must not resize its surface.
            VideoAmbientBackground(
              frame = ambientFrame.frame,
              baseColor = ambientFrame.base,
              accentColor = ambientFrame.accent,
              videoBounds = pictureBounds,
              edgeBlend = edgeBlend,
              modifier = Modifier.graphicsLayer { alpha = opacity.value },
            )
          }
        }
      }
    }
  }

  private fun youtubeAmbientPictureBounds(
    picture: MpvVideoRect,
    viewport: IntSize,
    scale: Float,
    panX: Float,
    panY: Float,
  ): Rect {
    if (viewport.width <= 0 || viewport.height <= 0) return Rect.Zero
    val bounds = picture.scaledTo(viewport.width, viewport.height)
    if (!bounds.intersect(0, 0, viewport.width, viewport.height)) return Rect.Zero
    val dx = (1f - scale) * viewport.width / 2f + panX
    val dy = (1f - scale) * viewport.height / 2f + panY
    return Rect(
      bounds.left * scale + dx,
      bounds.top * scale + dy,
      bounds.right * scale + dx,
      bounds.bottom * scale + dy,
    )
  }

  private var lastVideoTransformGeneration = -1L
  private var lastVideoTransformZoom: Float? = null
  private var lastVideoTransformPanX: Float? = null
  private var lastVideoTransformPanY: Float? = null
  private var lastVideoTransformFollowVideo: Boolean? = null
  private var lastZoomAspectKey: List<Any?>? = null
  private var lastZoomAspect = 0f

  private fun videoZoomPanAspect(): Float {
    val crop = PlaybackSession.propString["video-crop"].value
    val key =
      listOf(
        PlaybackSession.state.value.generation,
        crop,
        PlaybackSession.propDouble["video-aspect-override"].value,
        PlaybackSession.propDouble["video-out-params/aspect"].value,
        PlaybackSession.propDouble["video-params/aspect"].value,
      )
    if (key == lastZoomAspectKey) return lastZoomAspect
    lastZoomAspectKey = key
    val croppedAspect =
      crop
        ?.takeIf { it.isNotEmpty() }
        ?.let { VideoAspectGeometry.currentEffectiveDisplayAspect() }
    lastZoomAspect =
      (
        croppedAspect ?: PlaybackSession.propDouble["video-out-params/aspect"].value
          ?: PlaybackSession.propDouble["video-params/aspect"].value ?: 0.0
      ).toFloat()
    return lastZoomAspect
  }

  private fun setupVideoTransformObserver() {
    binding.player.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyVideoTransform() }
    lifecycleScope.launch {
      repeatOnLifecycle(Lifecycle.State.STARTED) {
        combine(
          viewModel.videoZoom,
          viewModel.videoPanX,
          viewModel.videoPanY,
          playerPreferences.overlaysFollowVideoZoom.changes(),
        ) { _, _, _, _ -> Unit }.collect { applyVideoTransform() }
      }
    }
  }

  private fun applyVideoTransform() {
    val zoom = viewModel.videoZoom.value
    val panX = viewModel.videoPanX.value
    val panY = viewModel.videoPanY.value
    // A SurfaceView transform zooms video, libass subtitles and mpv's OSD as one composited image;
    // mpv's video-zoom moves only the video plane and leaves overlays where they are.
    val followVideo = playerPreferences.overlaysFollowVideoZoom.get()
    val viewScale = if (followVideo) videoZoomMultiplier(zoom) else 1f
    // FongMi's OSD layer carries the subtitles and OSD outside the video view, so it zooms with it.
    for (view in arrayOf<View>(binding.player, binding.osdLayer)) {
      view.scaleX = viewScale
      view.scaleY = viewScale
      view.translationX = if (followVideo) panX else 0f
      view.translationY = if (followVideo) panY else 0f
    }
    if (!canIssueMpvCommands()) return
    val generation = PlaybackSession.state.value.generation
    if (generation == lastVideoTransformGeneration &&
      zoom == lastVideoTransformZoom &&
      panX == lastVideoTransformPanX &&
      panY == lastVideoTransformPanY &&
      followVideo == lastVideoTransformFollowVideo
    ) {
      return
    }
    lastVideoTransformGeneration = generation
    lastVideoTransformZoom = zoom
    lastVideoTransformPanX = panX
    lastVideoTransformPanY = panY
    lastVideoTransformFollowVideo = followVideo
    val (mpvPanX, mpvPanY) =
      if (followVideo) {
        0f to 0f
      } else {
        val aspect = videoZoomPanAspect()
        videoPanFractions(player.width.toFloat(), player.height.toFloat(), aspect, zoom, panX, panY)
      }
    PlaybackSession.setPropertyFloat("video-zoom", if (followVideo) 0f else zoom)
    PlaybackSession.setPropertyFloat("video-pan-x", mpvPanX)
    PlaybackSession.setPropertyFloat("video-pan-y", mpvPanY)
    viewModel.onAmbientGeometryChanged()
    applySubtitleBlendMode()
  }

  /**
   * FongMi build: gpu-next, Vulkan and Anime4K changes made while the player is open move the
   * playing video to the new renderer instead of waiting for the core to be recreated.
   */
  private fun setupLiveRendererSwitch() {
    if (!FongMiMpv.isBuildSupported) return
    lifecycleScope.launch {
      combine(
        decoderPreferences.mediaCodecEmbed.changes(),
        decoderPreferences.gpuNext.changes(),
        decoderPreferences.useVulkan.changes(),
        decoderPreferences.enableAnime4K.changes(),
        decoderPreferences.anime4kMode.changes(),
      ) { _, _, _, _, _ -> }
        .drop(1)
        .collect {
          if (!canIssueMpvCommands()) return@collect
          val switched = withContext(Dispatchers.IO) { player.switchRendererLive() } ?: return@collect
          if (!canIssueMpvCommands()) return@collect
          if (switched) {
            // Shaders, HDR output and the motion core each depend on the renderer.
            player.applyAnime4KShaders()
            viewModel.refreshHdrScreenOutputForCurrentVideo()
            viewModel.motionInterpolation.refresh()
            applyVideoTransform()
          } else if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            viewModel.showToast(getString(R.string.player_renderer_switch_failed))
          }
        }
    }
  }

  /** Motion interpolation changes the rate the display should run at, so renegotiate it. */
  private fun setupMotionInterpolationObserver() {
    if (!app.gyrolet.mpvrx.domain.motion.MotionInterpolation.isBuildSupported) return
    lifecycleScope.launch {
      repeatOnLifecycle(Lifecycle.State.STARTED) {
        viewModel.motionInterpolation.state.collect {
          if (mpvInitialized && !player.isExiting && !isFinishing) player.updateFrameRate()
        }
      }
    }
  }

  private fun setupAudioPlayerViewObserver() {
    lifecycleScope.launch {
      repeatOnLifecycle(Lifecycle.State.STARTED) {
        combine(
          combine(
            PlaybackSession.state.map { it.generation to it.phase }.distinctUntilChanged(),
            // Without FongMi's OSD layer, mpv draws statistics only into the video Surface.
            combine(PlaybackSession.visibleStatisticsPage, PlaybackSession.osdOverlayAttached) { page, osdLayer ->
              page != 0 && !osdLayer
            },
            ::Pair,
          ),
          viewModel.playerPresentation,
          viewModel.isAudioOnly,
          combine(PlaybackSession.propString["vid"], PlaybackSession.propBoolean["vo-configured"], ::Pair),
          videoHiddenForGeneration,
        ) { (state, statisticsOnSurface), presentation, audioOnly, (_, voConfigured), hiddenGeneration ->
          val (generation, phase) = state
          if (presentation == true || (phase != PlaybackPhase.READY && phase != PlaybackPhase.BACKGROUND)) {
            return@combine false
          }
          // A forced video layout can display mpv's OSD without a selected video track.
          if (presentation == false && statisticsOnSurface) return@combine true
          !audioOnly &&
            generation != hiddenGeneration &&
            voConfigured == true &&
            PlaybackSession.state.value.currentItem
              ?.isDefinitelyAudioOnly() == false &&
            PlaybackSession.readLoadedMedia(generation) { reader ->
              reader.int("current-tracks/video/id") != null &&
                reader.string("current-tracks/video/albumart") != "yes" &&
                (reader.string("current-tracks/video/image") != "yes" || reader.int("current-tracks/audio/id") == null)
            } == true
        }.distinctUntilChanged().collect { showPlayerOutput ->
          // Keep the native Surface available to initialize a real video. The cover is above
          // the Surface but below the player UI and its album art.
          binding.videoPresentationCover.visibility = if (showPlayerOutput) View.INVISIBLE else View.VISIBLE
        }
      }
    }
    lifecycleScope.launch {
      repeatOnLifecycle(Lifecycle.State.STARTED) {
        combine(viewModel.isAudioOnly, viewModel.playerPresentation) { isAudioOnly, presentation ->
          !isAudioOnly || presentation == false
        }.distinctUntilChanged().collect { showSurface ->
          // mpv uses this Surface for OSD even when there is no video track.
          binding.player.visibility = if (showSurface) View.VISIBLE else View.INVISIBLE
          if (showSurface) binding.player.clipToOutline = false
        }
      }
    }
    lifecycleScope.launch {
      repeatOnLifecycle(Lifecycle.State.STARTED) {
        // The music player and the video player differ in more than their controls. Follow the one
        // on screen, including a switch between them for the same media.
        combine(
          viewModel.playerPresentation,
          viewModel.isAudioOnly,
          PlaybackSession.queue.map { it.currentItem?.declaredMediaKind() },
          PlaybackSession.state.map { it.generation },
        ) { _, _, _, _ -> isAudioLayoutShown() }.distinctUntilChanged().collect { audioLayout ->
          val switched = shownAudioLayout != null && shownAudioLayout != audioLayout
          shownAudioLayout = audioLayout
          if (audioLayout) {
            // The music player never holds a video brightness override and keeps its controls up.
            applyPlaybackBrightnessPolicy(isAudio = true)
            viewModel.showControls()
          } else if (switched) {
            applyPlaybackBrightnessPolicy(isAudio = false)
          }
          applySystemBarsForPlayback()
          if (switched) setOrientation()
          // Picture-in-Picture belongs to the video layout.
          if (::pipHelper.isInitialized) pipHelper.updatePictureInPictureParams()
        }
      }
    }
  }

  /**
   * The music player layout is on screen, rather than the video player layout. The same rule as
   * PlayerControls, so the window matches the controls even before they are first composed.
   */
  private fun isAudioLayoutShown(): Boolean =
    viewModel.playerPresentation.value
      ?: when (
        PlaybackSession.queue.value.currentItem
          ?.declaredMediaKind()
      ) {
        null -> isCurrentMediaKnownAudio()
        DeclaredPlaybackMediaKind.VIDEO -> false
        DeclaredPlaybackMediaKind.AUDIO -> true
        DeclaredPlaybackMediaKind.UNKNOWN -> viewModel.isAudioOnly.value || isCurrentMediaKnownAudio()
      }

  private fun coverVideoForAudioLoad() {
    // Never uncover the outgoing file's last frame while an incoming audio file is being resolved.
    videoHiddenForGeneration.value = PlaybackSession.state.value.generation
    binding.videoPresentationCover.visibility = View.VISIBLE
  }

  /**
   * Initializes the Picture-in-Picture helper.
   */
  private fun setupPipHelper() {
    pipHelper =
      MPVPipHelper(
        activity = this,
        mpvView = player,
        isAudioPlayer = {
          (viewModelHostAttached && (viewModel.isAudioOnly.value || isAudioLayoutShown())) ||
            isCurrentMediaKnownAudio()
        },
        isVideoLoaded = { isReady },
      )
  }

  private fun setupCastPlayback() {
    // The Cast framework holds the session listener until release(); weak references keep a
    // late callback from pinning PlayerViewModel after onCleared().
    val vmRef = java.lang.ref.WeakReference(viewModel)
    castPlaybackController =
      CastPlaybackController(
        activity = this,
        currentMedia = ::currentCastMediaSnapshot,
        pauseLocal = { vmRef.get()?.pause() },
        restoreLocal = { positionMs, play ->
          if (!isFinishing && !isDestroyed) {
            vmRef.get()?.seekTo((positionMs / 1000L).toInt().coerceAtLeast(0))
            if (play) vmRef.get()?.unpause() else vmRef.get()?.pause()
          }
        },
        notifyUser = { msg -> vmRef.get()?.showToast(msg) },
      )
    castPlaybackController.start()
  }

  private fun currentCastMediaSnapshot(): CastMediaSnapshot? {
    if (!isReady || fileName.isBlank()) return null
    val source =
      sequenceOf(
        currentPlayableUri,
        runCatching { PlaybackSession.getPropertyString("path") }.getOrNull(),
        intent?.dataString,
      ).filterNotNull()
        .filter { it.isNotBlank() }
        .map { sourceText ->
          val parsed = Uri.parse(sourceText)
          if (parsed.scheme.isNullOrBlank()) Uri.fromFile(File(sourceText)) else parsed
        }.firstOrNull { uri ->
          when (uri.scheme?.lowercase()) {
            "content", "file" -> true
            "http", "https" -> uri.host !in setOf("127.0.0.1", "localhost", "0.0.0.0")
            else -> false
          }
        } ?: return null
    return CastMediaSnapshot(
      source = source,
      title = getPreferredCurrentTitle().ifBlank { fileName },
      mimeType = intent?.type ?: runCatching { contentResolver.getType(source) }.getOrNull(),
      durationMs = ((PlaybackSession.getPropertyDouble("duration") ?: 0.0) * 1000.0).toLong(),
      positionMs = ((PlaybackSession.getPropertyDouble("time-pos") ?: 0.0) * 1000.0).toLong(),
      isPlaying = PlaybackSession.getPropertyBoolean("pause") == false,
    )
  }

  private fun setupAudio() {
    audioPreferences.audioChannels.get().let {
      runCatching {
        if (it == AudioChannels.ReverseStereo) {
          PlaybackSession.setPropertyString(AudioChannels.AutoSafe.property, AudioChannels.AutoSafe.value)
        } else {
          PlaybackSession.setPropertyString(it.property, it.value)
        }
      }.onFailure { e ->
        Log.e(TAG, "Error setting audio channels: ${it.property}=${it.value}", e)
      }
    }

    if (audioFocusRequest == null) {
      audioFocusRequest =
        AudioFocusRequest
          .Builder(AudioManager.AUDIOFOCUS_GAIN)
          .setAudioAttributes(
            AudioAttributes
              .Builder()
              .setUsage(AudioAttributes.USAGE_MEDIA)
              .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
              .build(),
          ).setOnAudioFocusChangeListener(audioFocusChangeListener)
          .setAcceptsDelayedFocusGain(true)
          .setWillPauseWhenDucked(true)
          .build()
    }
    // Reopening an existing session: the detached service already owns focus and playback is
    // ongoing. Requesting focus here would steal it from the service and make it pause, so the
    // foreground Activity re-acquires focus from onStart() after the service is torn down.
    val reattachingSession = reusingPlaybackSessionOnLaunch
    if (!serviceBound && !reattachingSession) {
      requestAudioFocus()
    }
  }

  /**
   * @return true if audio focus was granted immediately, false otherwise
   */
  override fun requestAudioFocus(): Boolean {
    if (audioPreferences.ignoreAudioFocus.get()) {
      // Release any previous request as well, so other apps keep their focus while we mix.
      abandonAudioFocus()
      return true
    }
    if (holdsAudioFocus) return true
    // Every caller is about to play. Asking again also takes focus back from an app that only
    // borrowed it, so playing in mpvRx pauses the other app. A call still makes it fail or wait.
    val req = audioFocusRequest ?: return false
    val result = audioManager.requestAudioFocus(req)
    return when (result) {
      AudioManager.AUDIOFOCUS_REQUEST_GRANTED -> {
        audioFocusRequestActive = true
        holdsAudioFocus = true
        playbackDelayedForAudioFocus = false
        resumeOnAudioFocusGain = false
        true
      }

      AudioManager.AUDIOFOCUS_REQUEST_DELAYED -> {
        audioFocusRequestActive = true
        holdsAudioFocus = false
        playbackDelayedForAudioFocus = true
        false
      }

      else -> {
        audioFocusRequestActive = false
        holdsAudioFocus = false
        playbackDelayedForAudioFocus = false
        resumeOnAudioFocusGain = false
        false
      }
    }
  }

  override fun currentMediaLookupHint(): String? = currentPlayableUri ?: intent?.dataString

  override fun currentPlayerLookupHints(): PlayerLookupHints =
    PlayerLookupHints(
      canonicalTitle = intent?.getStringExtra("introdb_title"),
      imdbId = intent?.getStringExtra("introdb_imdb_id"),
      tmdbId =
        intent
          ?.getIntExtra("introdb_tmdb_id", -1)
          ?.takeIf { it > 0 },
      mediaType = intent?.getStringExtra("introdb_media_type"),
      season =
        intent
          ?.getIntExtra("introdb_season", -1)
          ?.takeIf { it > 0 },
      episode =
        intent
          ?.getIntExtra("introdb_episode", -1)
          ?.takeIf { it > 0 },
    )

  override fun onUserLeaveHint() {
    super.onUserLeaveHint()
    if (!mpvInitialized) return
    // Enter PiP when Home sends the Activity away. A failed request is intentionally left to
    // onStop(), which can still perform the configured background-playback fallback.
    if (shouldEnterPipOnNavigation()) {
      enterPipModeSmoothly()
    }
  }

  private fun shouldEnterPipOnNavigation(): Boolean =
    PlayerLifecyclePolicy.shouldEnterPipOnNavigation(
      autoPipEnabled =
        DeviceFormFactor.supportsPlaybackPictureInPicture(this) && playerPreferences.autoPiPOnNavigation.get(),
      mediaReady = isReady,
      // The music player covers the video; Picture-in-Picture belongs to the video layout.
      isAudioMedia = viewModel.isAudioOnly.value || isCurrentMediaKnownAudio() || isAudioLayoutShown(),
      isActivityUnavailable = isFinishing || isDestroyed || isUserFinishing,
      isAlreadyInPip = isInPictureInPictureMode,
    )

  override fun onWindowFocusChanged(hasFocus: Boolean) {
    super.onWindowFocusChanged(hasFocus)
    if (!mpvInitialized) return
    if (hasFocus && !isInPictureInPictureMode) completePipExpansion()
    if (!hasFocus) {
      cancelSystemBarsAutoHide()
      return
    }

    // Some keyguards report unlocked only after onStart/onResume and SCREEN_ON have returned.
    restoreForegroundVideoAndAmbientIfUnlocked()
    // Restore bars requested with controls after keyguard, dialogs and OEM immersive resets.
    applySystemBarsForPlayback()
    if (shouldAutoHideSystemBars()) {
      scheduleSystemBarsAutoHide(delayMs = 250L)
    }
  }

  override fun onSaveInstanceState(outState: Bundle) {
    if (!mpvInitialized || scriptRuntimeRestartPending || !ownsPlaybackSession()) {
      super.onSaveInstanceState(outState)
      return
    }
    val queueState = PlaybackSession.queue.value
    val currentItem = queueState.currentItem
    val index = queueState.currentIndex.takeIf { currentItem != null && it >= 0 } ?: playlistIndex
    val originalUri = currentItem?.originalUri ?: playlist.getOrNull(index)?.toString() ?: currentPlayableUri
    val stableId = currentItem?.stableId ?: mediaIdentifier.takeIf { it.isNotBlank() }
    if (index >= 0 && (!stableId.isNullOrBlank() || !originalUri.isNullOrBlank())) {
      outState.putInt(STATE_PLAYLIST_INDEX, index)
      outState.putString(STATE_PLAYLIST_STABLE_ID, stableId)
      outState.putString(STATE_PLAYLIST_ORIGINAL_URI, originalUri)
    }
    super.onSaveInstanceState(outState)
  }

  override fun onDestroy() {
    releaseRendererRecoveryWakeLock()
    Log.d(TAG, "PlayerActivity onDestroy")
    val ownsPlaybackSession = ownsPlaybackSession()
    val playbackWasInitialized = mpvInitialized
    if (ownsPlaybackSession && playbackWasInitialized && wasInPipMode && !isChangingConfigurations) {
      commitPipDismissal()
    }
    val pipDismissalCommitted = handledPipDismissal
    pendingPipExitResolution = false
    val pendingHandoffReturned = ownsPlaybackSession && restorePendingPlayerHandoff()
    val keepBackgroundPlaybackAlive =
      ownsPlaybackSession &&
        !scriptRuntimeRestartPending &&
        !pipDismissalCommitted &&
        (
          pendingHandoffReturned ||
            PlayerLifecyclePolicy.shouldKeepBackgroundPlaybackAliveOnDestroy(
              backgroundPlaybackEnabled = playbackWasInitialized && isBackgroundPlaybackEnabled(),
              backgroundPlaybackSessionActive = isBackgroundPlaybackSessionActive,
              isChangingConfigurations = isChangingConfigurations,
            )
        )

    runCatching {
      externalDisplayManager?.release()
      externalDisplayManager = null
      mediaLoadJob?.cancel()
      cancelPlaybackLoadRecovery()
      if (::castPlaybackController.isInitialized) castPlaybackController.release()
      cancelSystemBarsAutoHide()
      if (playbackWasInitialized &&
        ownsPlaybackSession &&
        !scriptRuntimeRestartPending
      ) {
        saveVideoPlaybackState(fileName, immediate = true)
      }
      if (playbackWasInitialized && ownsPlaybackSession && !keepBackgroundPlaybackAlive) {
        reportJellyfinStop()
      }

      // mpv-android's onDestroy takes the background service with it, unless this player handed its
      // playback to the mini player or the background.
      if ((isUserFinishing || isFinishing || scriptRuntimeRestartPending) && !keepBackgroundPlaybackAlive) {
        if (ownsPlaybackSession) MediaPlaybackService.stopBackground()
        unbindPlaybackService()
      } else if (keepBackgroundPlaybackAlive && serviceBound) {
        // Unbind but keep the service running for background audio
        unbindPlaybackService()
      } else {
        mediaPlaybackService?.detachPlayerActivity(this)
      }

      // Release the Activity's focus before the service requests it for detached playback.
      // Otherwise the Activity's focus listener would receive LOSS and pause playback just as
      // the user minimizes into the Mini Player.
      cleanupAudio()
      if (ownsPlaybackSession && keepBackgroundPlaybackAlive && !isChangingConfigurations) {
        MediaPlaybackService.takeAudioOwnershipForDetachedPlayback()
      }
      cleanupReceivers()
      if (ownsPlaybackSession && !keepBackgroundPlaybackAlive && !torrentPickerHandoff) {
        torrentStreamingEngine.stopStream()
      }
    }.onFailure { e ->
      Log.e(TAG, "Error during onDestroy", e)
    }

    super.onDestroy()

    // The core remains alive throughout Android/ViewModel/window cleanup. Only after super returns
    // do we detach the renderer and enqueue native destruction on the dedicated worker.
    runCatching { cleanupMPV(keepBackgroundPlaybackAlive, ownsPlaybackSession, pipDismissalCommitted) }
      .onFailure { e -> Log.e(TAG, "Error during MPV teardown", e) }
    if (viewModelHostAttached) {
      viewModel.detachHost(this)
      viewModelHostAttached = false
    }
    PlaybackActivityOwner.release(playbackOwnerToken)
  }

  private fun restorePendingPlayerHandoff(): Boolean {
    if (mpvInitialized ||
      playerCreationJob == null ||
      !reusingPlaybackSessionOnLaunch ||
      !PlaybackSession.isInitialized ||
      !MediaPlaybackService.isNotificationOwnerReady() ||
      PlaybackSession.state.value.currentItem == null
    ) {
      return false
    }
    MediaPlaybackService.activityForeground = false
    PlaybackSession.markBackground()
    if (!MediaPlaybackService.takeAudioOwnershipForDetachedPlayback()) {
      Log.w(TAG, "Could not return audio ownership after pending player handoff")
    }
    PlayerSheetTransitions.motion?.takeIf { it.destination == PlayerSheetDestination.FULL }?.let {
      PlayerSheetTransitions.finish(it.id)
    }
    return true
  }

  private fun cleanupMPV(
    keepBackgroundPlaybackAlive: Boolean,
    ownsPlaybackSession: Boolean,
    pipDismissalCommitted: Boolean,
  ) {
    if (!mpvInitialized) return

    player.isExiting = true
    mpvInitialized = false
    player.onSurfaceReady = null
    // Cancel seek and shader workers before the Android Surface disappears. Otherwise a pending
    // native command can restart MediaCodec after its output surface has already been detached.
    viewModel.prepareForPlayerTeardown()
    intentSubtitleJob?.cancel()
    subtitleAutoloadJob?.cancel()
    videoParamRefreshJob?.cancel()
    backgroundServiceSyncJob?.cancel()
    deferredFontSyncJob?.cancel()
    deferredMpvAssetSyncJob?.cancel()
    mpvAssetPreparationJob?.cancel()
    mpvCorePreparationJob?.cancel()
    mediaLoadJob?.cancel()
    cancelPlaybackLoadRecovery()
    eofAdvanceJob?.cancel()
    resumeAfterUnlockJob?.cancel()
    rendererAfterUnlockJob?.cancel()
    runCatching { PlaybackSession.removeObserver(playerObserver) }
      .onFailure { e -> Log.e(TAG, "Error removing MPV observer", e) }

    if (!ownsPlaybackSession) {
      runCatching { player.releaseSurface() }
        .onFailure { e -> Log.e(TAG, "Error releasing MPV surface", e) }
      Log.d(TAG, "Skipping shared MPV teardown from a superseded PlayerActivity")
      return
    }

    if (!keepBackgroundPlaybackAlive) {
      // Detach the Surface before stopping asynchronously so MediaCodec/demuxer teardown does
      // not block the main thread during Activity exit while the file browser resumes.
      viewModel.onMpvCoreStopping()
      MediaPlaybackService.prepareForMpvShutdown()
      runCatching { player.releaseSurface() }
        .onFailure { e -> Log.e(TAG, "Error releasing MPV surface", e) }
      if (!pipDismissalCommitted) {
        endBackgroundPlayback()
        PlaybackSession.stopAsync(clearQueue = true)
      }
    } else {
      PlaybackSession.markBackground()
      runCatching { player.releaseSurface() }
        .onFailure { e -> Log.e(TAG, "Error releasing MPV surface", e) }
    }
  }

  private fun observePlaybackSessionQueue() {
    lifecycleScope.launch {
      PlaybackSession.state.collect {
        finishStoppedBackgroundPlaybackIfNeeded()
      }
    }
    lifecycleScope.launch {
      repeatOnLifecycle(Lifecycle.State.STARTED) {
        PlaybackSession.queue
          .collect { queueState ->
            val index = queueState.currentIndex
            val item = queueState.currentItem
            val queueChanged =
              playlist.size != queueState.items.size ||
                playlist.indices.any { position ->
                  playlist[position].toString() !=
                    queueState.items[position].originalUri
                }
            if (queueChanged) {
              syncPlaylistFromSession(queueState)
              viewModel.refreshPlaylistItems()
            }
            if (item == null || index < 0 || index == playlistIndex) return@collect

            playlistIndex = index
            networkPlaylistConnectionId = item.networkSource?.connectionId ?: -1L
            fileName = item.title?.takeIf { it.isNotBlank() } ?: getFileNameFromUri(Uri.parse(item.originalUri))
            legacyMediaIdentifier = PlaybackIdentity.forUri(item.originalUri)
            mediaIdentifier = item.stableId
            currentPlayableUri = item.playableUri
            isReady = false
            viewModel.onVideoLoadStarted()
            viewModel.calculateVideoHash(Uri.parse(item.originalUri))
          }
      }
    }
  }

  private fun syncPlaylistFromSession(queueState: PlaybackQueueState = PlaybackSession.queue.value) {
    val queueItems = queueState.items
    playlist = queueItems.map { item -> Uri.parse(item.originalUri) }
    playlistWindowOffset = 0
    playlistTotalCount = playlist.size
    networkPlaylistPaths = queueItems.map { item -> item.networkSource?.relativePath.orEmpty() }
    networkPlaylistTitles = queueItems.map { item -> item.title.orEmpty() }
    networkPlaylistArtworkUrls = queueItems.map { item -> item.artworkUri.orEmpty() }
    networkPlaylistHeaders = queueItems.map(PlaybackItem::headers)
    networkPlaylistConnectionId = queueState.currentItem?.networkSource?.connectionId ?: -1L
    isM3uPlaylist = queueState.isM3u

    if (playlistItems.isNotEmpty()) {
      val databaseItemsStillAligned =
        playlistItems.size == queueItems.size &&
          playlistItems.indices.all { index -> playlistItems[index].id == queueItems[index].playlistItemId }
      if (!databaseItemsStillAligned) {
        playlistItems = emptyList()
        playlistEntity = null
        playlistId = null
      }
    }
  }

  /**
   * The torrent engine can only emit state for torrent-backed items, so an offline launch has
   * nothing to observe and skips the subscription entirely. A source that is not local may still be
   * a magnet/hash/http torrent, and a later queue item can be one, so anything else keeps observing.
   */
  private fun observeTorrentStreamingState() {
    if (isOfflineLocalLaunch(intent)) return
    lifecycleScope.launch {
      repeatOnLifecycle(Lifecycle.State.STARTED) {
        torrentStreamingEngine.state.collect { state ->
          viewModel.updateTorrentState(state)
        }
      }
    }
  }

  override fun abandonAudioFocus() {
    resumeOnAudioFocusGain = false
    playbackDelayedForAudioFocus = false
    restoreDuckedAudioVolume()
    if (audioFocusRequestActive) {
      audioFocusRequest?.let { req -> val _ = runCatching { audioManager.abandonAudioFocusRequest(req) } }
    }
    audioFocusRequestActive = false
    holdsAudioFocus = false
  }

  private fun restoreDuckedAudioVolume() {
    volumeBeforeAudioFocusDuck?.let { volume -> PlaybackSession.setPropertyDouble("volume", volume) }
    volumeBeforeAudioFocusDuck = null
  }

  private fun cleanupAudio() {
    abandonAudioFocus()
  }

  /**
   * Freeze playback and mute native audio at the moment a real player close is committed.
   *
   * A successful background/Mini Player handoff sets [isBackgroundPlaybackSessionActive]
   * before calling [finish], so that ownership state — not a preference toggle — is the
   * authoritative signal that audio is intentionally allowed to survive Activity teardown.
   * This also covers failed handoffs: if Mini Player/background playback was requested but
   * could not start, the session is not active and the close is silenced immediately.
   */
  private fun silenceAudioOnClose() {
    if (!mpvInitialized || isBackgroundPlaybackSessionActive) return
    // Pause synchronously to freeze the resume position at the close boundary. Muting as well
    // prevents Android AudioTrack/libmpv buffers from draining a short audible tail afterward.
    PlaybackSession.setPropertyBoolean("pause", true)
    PlaybackSession.muteForTeardown()
  }

  private fun cleanupReceivers() {
    if (noisyReceiverRegistered) {
      val _ =
        runCatching {
          unregisterReceiver(noisyReceiver)
          noisyReceiverRegistered = false
        }
    }

    if (screenStateReceiverRegistered) {
      val _ =
        runCatching {
          unregisterReceiver(screenStateReceiver)
          screenStateReceiverRegistered = false
        }
    }
  }

  private fun registerScreenStateReceiver() {
    if (screenStateReceiverRegistered) return

    runCatching {
      val filter =
        IntentFilter().apply {
          addAction(Intent.ACTION_SCREEN_OFF)
          addAction(Intent.ACTION_SCREEN_ON)
          addAction(Intent.ACTION_USER_PRESENT)
        }
      ContextCompat.registerReceiver(this, screenStateReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
      screenStateReceiverRegistered = true
    }.onFailure { e ->
      Log.e(TAG, "Error registering screen state receiver", e)
    }
  }

  override fun onPause() {
    lastExitBackPressAtMs = null
    if (scriptRuntimeRestartPending || !mpvInitialized || !ownsPlaybackSession()) {
      super.onPause()
      return
    }

    runCatching {
      // Permission/system dialogs and orientation changes pause the Activity without actually
      // backgrounding it. Playback ownership changes in onStop, where that distinction is known.
      if (isUserFinishing && !isInPictureInPictureMode && !isBackgroundPlaybackSessionActive) {
        restoreSystemUI()
      }

      saveVideoPlaybackState(fileName, immediate = true)
      startBackgroundOnPause()
    }.onFailure { e ->
      Log.e(TAG, "Error during onPause", e)
    }

    super.onPause()
  }

  override fun finish() {
    if (!mpvInitialized || !ownsPlaybackSession()) {
      super.finish()
      return
    }
    // finish() already ran and is only waiting for the sheet to reach the mini player.
    if (finishAfterSheetCollapse) return
    runCatching {
      if (wasInPipMode && !isChangingConfigurations) commitPipDismissal()

      // Don't restore UI during normal finish to prevent flickering
      // System will handle UI restoration automatically
      isReady = false

      if (!handledPipDismissal) {
        // Freeze and mute audio before Activity teardown. A completed background/Mini Player
        // handoff is preserved because silenceAudioOnClose() checks actual session ownership.
        silenceAudioOnClose()

        // Clean up service when finishing
        if (!isBackgroundPlaybackSessionActive) {
          player.isExiting = true
          endBackgroundPlayback()
        }
      }

      if (!isBackgroundPlaybackSessionActive) {
        reportJellyfinStop()
      }
      setReturnIntent()
    }.onFailure { e ->
      Log.e(TAG, "Error during finish", e)
    }

    val handsOffToMiniPlayer = isBackgroundPlaybackSessionActive && isMiniPlayerEnabled()
    when {
      sheetCollapse == SheetCollapse.RUNNING -> finishAfterSheetCollapse = true
      sheetCollapse == SheetCollapse.ARRIVED -> completeFinish(sheetArrived = true)
      handsOffToMiniPlayer && startSheetCollapse() -> finishAfterSheetCollapse = true
      else -> {
        // Keeps the mini player present even when this media uses the native window animation.
        if (handsOffToMiniPlayer) {
          PlayerSheetTransitions.holdCollapsed(
            PlaybackSession.state.value.currentItem
              ?.stableId,
          )
        }
        completeFinish(sheetArrived = false)
      }
    }
  }

  /**
   * Starts shrinking this player into the mini player while the playback service takes over.
   * The morph runs here, where everything is already drawn, so MainActivity only has to appear
   * once the sheet rests at the mini player; [finish] waits for that before closing the window.
   */
  private fun startSheetCollapse(): Boolean {
    if (sheetCollapse != SheetCollapse.NONE) return true
    if (!isMiniPlayerEnabled() || isTaskRoot || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return false
    val started =
      PlayerSheetTransitions.begin(
        PlayerSheetDestination.MINI,
        PlaybackSession.state.value.currentItem
          ?.stableId,
      ) { arrived ->
        sheetCollapse = if (arrived) SheetCollapse.ARRIVED else SheetCollapse.NONE
        if (finishAfterSheetCollapse) {
          finishAfterSheetCollapse = false
          completeFinish(sheetArrived = arrived)
        }
      }
    if (started) {
      predictivePlayerSheetRestoreJob?.cancel()
      predictivePlayerSheetDrag = null
      sheetCollapse = SheetCollapse.RUNNING
    }
    return started
  }

  /** Reopened from the mini player, still showing its hand-off sheet over the live session. */
  private fun canReturnPendingOpenToMiniPlayer(): Boolean =
    !mpvInitialized &&
      reusingPlaybackSessionOnLaunch &&
      playerControlsComposed &&
      MediaPlaybackService.isNotificationOwnerReady()

  /**
   * Back or swipe-down before the reopened player has attached to the live session. The service
   * still owns playback, so shrink straight back into the mini player instead of closing through
   * a window animation; onStop returns the session to it via [restorePendingPlayerHandoff].
   */
  private fun abandonPendingPlayerOpen(): Boolean {
    if (mpvInitialized || isFinishing || isDestroyed) return false
    if (sheetCollapse != SheetCollapse.NONE) return true
    val returnsToMiniPlayer = canReturnPendingOpenToMiniPlayer()
    val stillDetached = reusingPlaybackSessionOnLaunch && MediaPlaybackService.isNotificationOwnerReady()
    // The creation must never take the session over while the sheet is already leaving.
    playerCreationJob?.cancel()
    when {
      returnsToMiniPlayer && startSheetCollapse() -> finishAfterSheetCollapse = true
      stillDetached -> {
        PlayerSheetTransitions.holdCollapsed(
          PlaybackSession.state.value.currentItem
            ?.stableId,
        )
        completeFinish(sheetArrived = false)
      }
      else -> finish()
    }
    return true
  }

  /** Swipe-down on the hand-off sheet, before or while the live controls take over. */
  private fun minimizeFromHandOff(): Boolean =
    if (mpvInitialized) minimizeToMiniPlayer() else abandonPendingPlayerOpen()

  private fun completeFinish(sheetArrived: Boolean) {
    if (isFinishing) return
    if (sheetArrived) PlayerSheetTransitions.motion?.let { PlayerSheetTransitions.holdParked(it.id) }
    super.finish()

    if (isMiniPlayerEnabled()) {
      // The window already shows the browser and mini player, so it must vanish without motion.
      val exitAnimation = if (sheetArrived || PlayerSheetTransitions.reducedMotion) 0 else R.anim.slide_out_down
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, exitAnimation)
      } else {
        @Suppress("DEPRECATION")
        overridePendingTransition(0, exitAnimation)
      }
    }
  }

  override fun finishAndRemoveTask() {
    if (!mpvInitialized || !ownsPlaybackSession()) {
      super.finishAndRemoveTask()
      return
    }
    runCatching {
      if (wasInPipMode && !isChangingConfigurations) commitPipDismissal()

      // Don't restore UI during normal finish to prevent flickering
      // System will handle UI restoration automatically
      isReady = false
      isUserFinishing = true

      if (!handledPipDismissal) {
        // Freeze and mute audio before Activity teardown. A completed background/Mini Player
        // handoff is preserved because silenceAudioOnClose() checks actual session ownership.
        silenceAudioOnClose()

        // Clean up service when finishing
        if (!isBackgroundPlaybackSessionActive) {
          player.isExiting = true
          endBackgroundPlayback()
        }
      }

      reportJellyfinStop()
      setReturnIntent()
    }.onFailure { e ->
      Log.e(TAG, "Error during finishAndRemoveTask", e)
    }

    super.finishAndRemoveTask()
  }

  override fun onStop() {
    playbackActivityStarted = false
    rendererAfterUnlockJob?.cancel()
    releaseRendererRecoveryWakeLock()
    if (scriptRuntimeRestartPending) {
      super.onStop()
      return
    }
    if (viewModelHostAttached) viewModel.setAmbientLifecycleActive(false)
    if (!ownsPlaybackSession() || isChangingConfigurations) {
      cleanupReceivers()
      if (::pipHelper.isInitialized) {
        val _ = runCatching { pipHelper.onStop() }
      }
      super.onStop()
      return
    }
    MediaPlaybackService.activityForeground = false
    runCatching {
      pipHelper.onStop()
      if (!mpvInitialized) {
        restorePendingPlayerHandoff()
        return@runCatching
      }

      if (noisyReceiverRegistered) {
        unregisterReceiver(noisyReceiver)
        noisyReceiverRegistered = false
      }

      // Unregister the screen-state receiver while stopped so the Activity
      // is not woken by ACTION_SCREEN_OFF / ACTION_USER_PRESENT while in
      // the background. It is re-registered in onStart(). See issue 2.3.
      if (screenStateReceiverRegistered) {
        unregisterReceiver(screenStateReceiver)
        screenStateReceiverRegistered = false
      }

      if (
        PlayerLifecyclePolicy.shouldTreatStopAsPipDismissal(
          wasInPictureInPictureMode = wasInPipMode,
          isInPictureInPictureMode = isInPictureInPictureMode,
          isActivityFinishing = isFinishing,
          isChangingConfigurations = isChangingConfigurations,
          isScreenOffOrLocked = isDeviceScreenOffOrLocked(),
          alreadyHandled = handledPipDismissal,
        )
      ) {
        handlePipDismissed()
        return@runCatching
      }

      // onPause already started the service for playback that goes on in the background.
      val mayNotPlayDetached =
        (!isInPictureInPictureMode || isDeviceScreenOffOrLocked()) &&
          !isFinishing &&
          !isUserFinishing &&
          externalDisplayManager?.isActive != true &&
          !isBackgroundPlaybackEnabled()
      if (mayNotPlayDetached) {
        // mpv-android's "never": a video that may not play in the background pauses as the player
        // leaves the screen (Home, an app switch, Recents, screen-off). It used to keep playing
        // here with no service at all, so it was audible in the background with no notification.
        if (isDeviceScreenOffOrLocked()) rememberResumeAfterUnlockBeforeForcedPause()
        viewModel.pause()
      } else if (!isBackgroundPlaybackSessionActive && (isUserFinishing || isFinishing)) {
        viewModel.pause()
      } else if (isBackgroundPlaybackSessionActive && !isInBackgroundPlayback) {
        if (externalDisplayManager?.isActive != true) markPlaybackInBackground()
      }
    }.onFailure { e ->
      Log.e(TAG, "Error during onStop", e)
    }

    // SurfaceView receives surfaceDestroyed when Android reclaims its renderer. Keep a valid
    // paused native Surface across Recents instead of gratuitously resetting the decoder.
    // TextureView, screen-off, Activity finish, and active background audio still detach.
    val screenLocked = isDeviceScreenOffOrLocked()
    val releaseStoppedRenderer =
      player.isTextureSurface ||
        screenLocked ||
        isFinishing ||
        isUserFinishing ||
        (isBackgroundPlaybackSessionActive && viewModel.paused != true)
    if (mpvInitialized &&
      ownsPlaybackSession() &&
      (!isInPictureInPictureMode || screenLocked) &&
      releaseStoppedRenderer
    ) {
      runCatching { player.releaseSurface() }
        .onFailure { Log.e(TAG, "Could not release stopped playback surface", it) }
    }

    // A service retained during a foreground visit does not receive onStartCommand again.
    // Give it focus ownership on every departure, including ordinary Home/Recents navigation.
    if (isBackgroundPlaybackSessionActive) MediaPlaybackService.takeAudioOwnershipForDetachedPlayback()

    super.onStop()
  }

  private fun handlePipDismissed() {
    if (!commitPipDismissal()) return
    if (!isFinishing && !isDestroyed) {
      finish()
    }
  }

  private fun commitPipDismissal(): Boolean {
    if (handledPipDismissal || !mpvInitialized || !ownsPlaybackSession()) return false

    Log.d(TAG, "PiP dismissed; stopping terminal playback exactly once")
    pendingPipExitResolution = false
    handledPipDismissal = true
    isUserFinishing = true
    isBackgroundPlaybackSessionActive = false
    pendingBackgroundTransition = false
    silenceAudioOnClose()
    MediaPlaybackService.stopForTerminalDismissal()
    return true
  }

  private fun schedulePipExitResolution() {
    pendingPipExitResolution = true
    if (isFinishing) {
      handlePipDismissed()
      return
    }
    if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && hasWindowFocus()) {
      completePipExpansion()
      return
    }
    // PiP=false can arrive while the Activity is still stopped during fullscreen expansion.
    // Keep the exit pending until foreground focus confirms expansion or onDestroy confirms close.
  }

  private fun completePipExpansion() {
    if (!pendingPipExitResolution) return
    pendingPipExitResolution = false
    handledPipDismissal = false
    wasInPipMode = false

    binding.controls.animate().cancel()
    runCatching {
      exitPipUIMode()
      if (ValueAnimator.areAnimatorsEnabled()) {
        binding.controls.alpha = 0f
        binding.controls
          .animate()
          .alpha(1f)
          .setDuration(180L)
          .setInterpolator(PathInterpolator(0.25f, 1f, 0.5f, 1f))
          .start()
      } else {
        binding.controls.alpha = 1f
      }
    }.onFailure { error ->
      Log.e(TAG, "Error restoring the player after PiP expansion", error)
    }
    viewModel.restartPostProcessingIfActive()
    viewModel.restartAmbientIfActive()
  }

  private fun finishStoppedBackgroundPlaybackIfNeeded(): Boolean {
    if (!mpvInitialized ||
      !ownsPlaybackSession() ||
      !isBackgroundPlaybackSessionActive ||
      isFinishing ||
      isDestroyed ||
      scriptRuntimeRestartPending
    ) {
      return false
    }

    val playbackState = PlaybackSession.state.value
    if (playbackState.phase != PlaybackPhase.STOPPING &&
      (playbackState.phase != PlaybackPhase.IDLE || playbackState.currentItem != null)
    ) {
      return false
    }

    isBackgroundPlaybackSessionActive = false
    pendingBackgroundTransition = false
    pendingBackNavigationBackgroundTransition = false
    isReady = false
    isUserFinishing = true
    finish()
    return true
  }

  override fun onStart() {
    super.onStart()
    playbackActivityStarted = true
    if (::pipHelper.isInitialized && ownsPlaybackSession()) pipHelper.onStart()
    onPlaybackStarted()
  }

  private fun onPlaybackStarted() {
    if (!ownsPlaybackSession()) return
    if (coreRecoveryPending) {
      restartAfterCoreShutdown()
      return
    }
    if (!mpvInitialized) return
    if (finishStoppedBackgroundPlaybackIfNeeded()) return
    MediaPlaybackService.activityForeground = !isDeviceScreenOffOrLocked()

    runCatching {
      setupWindowFlags()
      setupSystemUI()

      if (restoreForegroundVideoAndAmbientIfUnlocked()) {
        // Foreground playback owns the session again after unlock or app return; its notification
        // goes shortly after, as in mpv-android's onResume.
        isBackgroundPlaybackSessionActive = false
        // The detached service released focus during the handoff; take it back over so a
        // future focus loss (e.g. a phone call) pauses the now-foreground playback.
        if (viewModel.paused != true) requestAudioFocus()
      }

      if (!noisyReceiverRegistered) {
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        ContextCompat.registerReceiver(this, noisyReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        noisyReceiverRegistered = true
      }

      // Re-register the screen-state receiver when returning to the
      // foreground. It is unregistered in onStop(). See issue 2.3.
      registerScreenStateReceiver()

      applyPlaybackBrightnessPolicy()

      if (!isInPictureInPictureMode) {
        if (!pendingPipExitResolution) wasInPipMode = false
      }
    }.onFailure { e ->
      Log.e(TAG, "Error during onStart", e)
    }
  }

  private fun setupWindowFlags() {
    pipHelper.updatePictureInPictureParams()
    // Keep a single edge-to-edge window for both media kinds. Compose controls already apply
    // safeDrawing insets; changing decor fitting here double-pads audio on older Android versions
    // and has no effect on Android 15+.
    updateKeepScreenOn()
  }

  private fun updateKeepScreenOn(isPaused: Boolean = viewModel.paused == true) {
    val shouldKeepScreenOn =
      externalDisplayManager?.isActive != true &&
        (!isPaused || playerPreferences.keepScreenOnWhenPaused.get())
    if (shouldKeepScreenOn) {
      window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    } else {
      window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
  }

  private fun onExternalDisplayStateChanged(active: Boolean) {
    player.surfaceBindingEnabled = !active
    binding.externalDisplayOverlay.visibility = if (active) View.VISIBLE else View.GONE
    if (active) {
      window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    } else {
      if (!isFinishing && !isDestroyed) {
        player.rebindCurrentSurface()
        if (!isDeviceScreenOffOrLocked()) setupWindowFlags()
      }
      // Background playback that only went on for the external display pauses with it; its
      // notification stays up, as for any paused background playback.
      if (!MediaPlaybackService.activityForeground &&
        isBackgroundPlaybackSessionActive &&
        !isBackgroundPlaybackEnabled()
      ) {
        viewModel.pause()
      }
    }
    MediaPlaybackService.setExternalDisplayActive(active)
  }

  fun setExternalDisplayProjectionEnabled(enabled: Boolean) {
    externalDisplayManager?.enabled = enabled && !isTelevision
  }

  private fun setupSystemBarsAutoHide() {
    ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
      handleSystemBarsVisibility(insets)
      updateStatusBarProtection(insets)
      binding.player.applyOsdSafeAreaMargins(insets)
      insets
    }
    lifecycleScope.launch {
      playerPreferences.safeAreaWindow.changes().drop(1).collect {
        binding.player.applyOsdSafeAreaMargins(ViewCompat.getRootWindowInsets(binding.root))
      }
    }
    // Treat the controls and both preferences as one source of truth. In particular, API 26-29
    // may clear legacy immersive flags on focus changes, so reapply to the Activity window rather
    // than relying on one-off changes made when a control is tapped.
    lifecycleScope.launch {
      repeatOnLifecycle(Lifecycle.State.STARTED) {
        combine(
          combine(
            viewModel.controlsShown,
            viewModel.isAudioOnly,
            viewModel.playerPresentation,
          ) { controlsShown, isAudio, presentation -> Triple(controlsShown, isAudio, presentation) },
          combine(
            playerPreferences.showSystemStatusBar.changes(),
            playerPreferences.showSystemNavigationBar.changes(),
            appearancePreferences.darkMode.changes(),
          ) { showStatus, showNavigation, darkMode -> Triple(showStatus, showNavigation, darkMode) },
        ) { playback, prefs -> playback to prefs }
          .distinctUntilChanged()
          .collect {
            applySystemBarsForPlayback()
          }
      }
    }
    binding.root.post { ViewCompat.requestApplyInsets(binding.root) }
  }

  private fun handleSystemBarsVisibility(insets: WindowInsetsCompat) {
    val isAudio = isAudioLayoutShown()
    if (isAudio) {
      val lightBars = !isAppDarkMode()
      cancelSystemBarsAutoHide()
      try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
          window.isNavigationBarContrastEnforced = true
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
          applyLegacySystemBars(showStatus = true, showNavigation = true, isAudio = true, lightBars = lightBars)
        } else {
          windowInsetsController.apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
            show(WindowInsetsCompat.Type.statusBars())
            show(WindowInsetsCompat.Type.navigationBars())
            isAppearanceLightStatusBars = lightBars
            isAppearanceLightNavigationBars = lightBars
          }
        }
      } catch (_: Exception) {
      }
      return
    }

    val systemBarsVisible =
      insets.isVisible(WindowInsetsCompat.Type.statusBars()) ||
        insets.isVisible(WindowInsetsCompat.Type.navigationBars())

    if (systemBarsVisible) {
      scheduleSystemBarsAutoHide()
    } else {
      cancelSystemBarsAutoHide()
    }
  }

  private fun shouldAutoHideSystemBars(): Boolean {
    val isAudio = isAudioLayoutShown()
    return !isInPictureInPictureMode &&
      !isAudio &&
      !viewModel.controlsShown.value &&
      viewModel.sheetShown.value == Sheets.None &&
      viewModel.panelShown.value == Panels.None
  }

  private fun scheduleSystemBarsAutoHide(delayMs: Long = 1500L) {
    if (!shouldAutoHideSystemBars()) {
      cancelSystemBarsAutoHide()
      return
    }

    systemBarsAutoHideJob?.cancel()
    systemBarsAutoHideJob =
      lifecycleScope.launch {
        delay(delayMs)
        if (shouldAutoHideSystemBars()) {
          applySystemBarsForPlayback()
        }
      }
  }

  private fun cancelSystemBarsAutoHide() {
    systemBarsAutoHideJob?.cancel()
    systemBarsAutoHideJob = null
  }

  private fun isAppDarkMode(): Boolean =
    when (appearancePreferences.darkMode.get()) {
      DarkMode.Dark -> true
      DarkMode.Light -> false
      DarkMode.System ->
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

  private fun applyEdgeToEdge(
    isDarkBars: Boolean,
    isAudio: Boolean,
  ) {
    enableEdgeToEdgeCompat(isDarkBars)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      window.isNavigationBarContrastEnforced = isAudio
    }
  }

  private fun applySystemBarsForPlayback() {
    cancelSystemBarsAutoHide()
    if (isInPictureInPictureMode) return

    val isAudio = isAudioLayoutShown()
    val lightBars = isAudio && !isAppDarkMode()
    val controlsVisible = viewModel.controlsShown.value
    val showStatus = isAudio || (controlsVisible && playerPreferences.showSystemStatusBar.get())
    val showNavigation = isAudio || (controlsVisible && playerPreferences.showSystemNavigationBar.get())

    try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        window.isNavigationBarContrastEnforced = isAudio
      }
      if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
        applyLegacySystemBars(showStatus, showNavigation, isAudio, lightBars)
      } else {
        windowInsetsController.apply {
          systemBarsBehavior =
            if (isAudio) {
              WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
            } else {
              WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }

          if (showStatus) {
            show(WindowInsetsCompat.Type.statusBars())
          } else {
            hide(WindowInsetsCompat.Type.statusBars())
          }

          if (showNavigation) {
            show(WindowInsetsCompat.Type.navigationBars())
          } else {
            hide(WindowInsetsCompat.Type.navigationBars())
          }

          isAppearanceLightStatusBars = lightBars
          isAppearanceLightNavigationBars = lightBars
        }
      }
    } catch (e: Exception) {
      Log.e(TAG, "Failed to update player system bars", e)
    }
    updateStatusBarProtection()
  }

  @Suppress("DEPRECATION")
  private fun applyLegacySystemBars(
    showStatus: Boolean,
    showNavigation: Boolean,
    isAudio: Boolean,
    lightBars: Boolean = false,
  ) {
    val layoutFlags =
      View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
        View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
    val managedFlags =
      layoutFlags or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
        View.SYSTEM_UI_FLAG_IMMERSIVE or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
        View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
    var requestedFlags = layoutFlags
    if (!showStatus) requestedFlags = requestedFlags or View.SYSTEM_UI_FLAG_FULLSCREEN
    if (!showNavigation) requestedFlags = requestedFlags or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
    if (!isAudio) requestedFlags = requestedFlags or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
    if (lightBars) {
      requestedFlags =
        requestedFlags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
    }
    window.decorView.apply {
      systemUiVisibility = (systemUiVisibility and managedFlags.inv()) or requestedFlags
    }
  }

  private fun setupSystemUI() {
    applySystemBarsForPlayback()
  }

  private fun updateStatusBarProtection(insets: WindowInsetsCompat? = ViewCompat.getRootWindowInsets(binding.root)) {
    val isAudio = isAudioLayoutShown()
    val scrimHeight =
      if (!isAudio &&
        !isInPictureInPictureMode &&
        playerPreferences.showSystemStatusBar.get() &&
        insets?.isVisible(WindowInsetsCompat.Type.statusBars()) == true
      ) {
        insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
      } else {
        0
      }
    binding.statusBarScrim.apply {
      if (layoutParams.height != scrimHeight) {
        layoutParams = layoutParams.apply { height = scrimHeight }
      }
      visibility = if (scrimHeight > 0) View.VISIBLE else View.GONE
    }
  }

  private fun restoreSystemUI() {
    cancelSystemBarsAutoHide()

    // Clear flags first for immediate effect
    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

    // Restore default behavior and show bars in one go
    try {
      windowInsetsController.apply {
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
        show(WindowInsetsCompat.Type.systemBars())
        show(WindowInsetsCompat.Type.navigationBars())
      }
    } catch (e: Exception) {
      Log.e(TAG, "Failed to restore system UI insets", e)
    }
  }

  private fun releaseDetachedBackgroundPlaybackBeforeFreshLaunch() {
    val phase = PlaybackSession.state.value.phase
    val preparation =
      PlayerLifecyclePolicy.launchPreparation(
        coreInitialized = PlaybackSession.isInitialized,
        phase = phase,
        attachCurrentMedia = hasAttachableNotificationSession() || hasValidSavedPlaybackSession(),
      )
    reusingPlaybackSessionOnLaunch =
      preparation in
      setOf(
        PlaybackLaunchPreparation.ATTACH_CURRENT_MEDIA,
        PlaybackLaunchPreparation.REPLACE_CURRENT_MEDIA,
        PlaybackLaunchPreparation.WAIT_FOR_STOP,
      )
    MediaPlaybackService.prepareForActivityHandoff()
    if (reusingPlaybackSessionOnLaunch) {
      if (preparation != PlaybackLaunchPreparation.WAIT_FOR_STOP) PlaybackSession.markForeground()
    }
  }

  private fun attachToCurrentPlaybackSessionIfRequested(sourceIntent: Intent = intent): Boolean {
    if (sourceIntent.action != MediaPlaybackService.ACTION_OPEN_PLAYER) return false
    return attachToPlaybackSession(sourceIntent)
  }

  private fun hasAttachableNotificationSession(): Boolean {
    if (intent.action != MediaPlaybackService.ACTION_OPEN_PLAYER) return false
    val state = PlaybackSession.state.value
    return state.currentItem != null &&
      state.phase in setOf(PlaybackPhase.LOADING, PlaybackPhase.READY, PlaybackPhase.BACKGROUND)
  }

  private fun attachToSavedPlaybackSessionIfValid(sourceIntent: Intent = intent): Boolean {
    if (!hasValidSavedPlaybackSession()) return false
    val attached = attachToPlaybackSession(sourceIntent)
    if (attached) pendingSavedPlaylistSelection = null
    return attached
  }

  private fun hasValidSavedPlaybackSession(): Boolean {
    val saved = pendingSavedPlaylistSelection ?: return false
    val state = PlaybackSession.state.value
    // A LOADING session has no verified timeline or decoder yet. Reattaching to it can preserve a
    // permanently stalled load across Activity recreation, which is exactly the black/00:00 state
    // this guard is meant to prevent. READY/BACKGROUND sessions have completed FILE_LOADED and are
    // safe to hand off without reloading.
    if (state.phase !in setOf(PlaybackPhase.READY, PlaybackPhase.BACKGROUND)) return false
    val queue = PlaybackSession.queue.value
    if (queue.currentIndex != saved.index) return false
    val item = queue.currentItem ?: return false
    return saved.stableId == item.stableId || saved.originalUri == item.originalUri
  }

  private fun attachToPlaybackSession(sourceIntent: Intent): Boolean {
    val sessionState = PlaybackSession.state.value
    val currentItem = sessionState.currentItem ?: PlaybackSession.queue.value.currentItem ?: return false
    if (sessionState.phase !in setOf(PlaybackPhase.LOADING, PlaybackPhase.READY, PlaybackPhase.BACKGROUND)) return false

    val queueState = PlaybackSession.queue.value
    playlist = queueState.items.map { item -> Uri.parse(item.originalUri) }
    playlistIndex = queueState.currentIndex.coerceAtLeast(0)
    playlistWindowOffset = 0
    playlistTotalCount = playlist.size
    networkPlaylistPaths = queueState.items.map { item -> item.networkSource?.relativePath.orEmpty() }
    networkPlaylistTitles = queueState.items.map { item -> item.title.orEmpty() }
    networkPlaylistHeaders = queueState.items.map(PlaybackItem::headers)
    networkPlaylistConnectionId = currentItem.networkSource?.connectionId ?: -1L

    fileName = currentItem.title?.takeIf { it.isNotBlank() } ?: getFileNameFromUri(Uri.parse(currentItem.originalUri))
    mediaIdentifier = currentItem.stableId
    currentPlayableUri = currentItem.playableUri
    isReady = sessionState.phase == PlaybackPhase.READY || sessionState.phase == PlaybackPhase.BACKGROUND
    player.isExiting = false
    PlaybackSession.markForeground()

    val mediaIntent =
      Intent(sourceIntent).apply {
        action = Intent.ACTION_VIEW
        data = Uri.parse(currentItem.originalUri)
        type = currentItem.mimeType
        putExtra("title", currentItem.title)
        putExtra("media_identifier", currentItem.stableId)
        putExtra("playlist_index", queueState.currentIndex)
        playlistId?.let { id -> putExtra("playlist_id", id) }
        if (sourceIntent.action == MediaPlaybackService.ACTION_OPEN_PLAYER) {
          putExtra("launch_source", "notification")
        }
        putExtra("internal_launch", true)
        val isAudio =
          sourceIntent.getBooleanExtra("is_audio", false) ||
            sourceIntent.getBooleanExtra("media_library_audio", false) ||
            currentItem.mimeType?.startsWith("audio/") == true
        putExtra("is_audio", isAudio)
        putExtra("media_library_audio", isAudio)
        currentItem.networkSource?.let { source ->
          putExtra("network_connection_id", source.connectionId)
          putExtra("network_file_path", source.relativePath)
        }
      }
    setIntent(mediaIntent)

    if (isReady) {
      viewModel.onVideoLoadCompleted()
    } else {
      viewModel.onVideoLoadStarted()
      // Notification re-entry can legitimately attach while mpv is still opening a remote file.
      // Transfer timeout ownership to this Activity so destroying the old screen cannot leave the
      // process-wide session stuck in LOADING forever without a retry or visible failure.
      armPlaybackLoadRecovery(
        PendingMediaLoadRecovery(
          item = currentItem,
          generation = sessionState.generation,
          attempt = 0,
          requestGeneration = mediaRequestGeneration,
        ),
      )
    }
    viewModel.refreshPlaylistItems()
    syncBackgroundPlaybackService(updateThumbnail = false)
    return true
  }

  /** Restores a process-local queue prepared by an internal browser without Binder-sized arrays. */
  private fun restorePreparedPlaybackQueue(sourceIntent: Intent): Boolean {
    if (!sourceIntent.getBooleanExtra(EXTRA_PREPARED_PLAYBACK_QUEUE, false) ||
      !sourceIntent.getBooleanExtra("internal_launch", false)
    ) {
      return false
    }

    val launch = acceptedPreparedPlaybackLaunch ?: return false
    acceptedPreparedPlaybackLaunch = null
    val requestedIndex = sourceIntent.getIntExtra("playlist_index", launch.currentIndex)
    val currentItem = launch.items.getOrNull(requestedIndex) ?: return false
    if (sourceIntent.data?.toString() != currentItem.originalUri) return false

    PlaybackSession.replaceQueue(
      items = launch.items,
      currentIndex = requestedIndex,
      isExplicitQueue = launch.isExplicitQueue,
      isM3u = launch.isM3u,
    )

    playlistId = null
    playlistItems = emptyList()
    playlistEntity = null
    isM3uPlaylist = launch.isM3u
    playlist = launch.items.map { item -> Uri.parse(item.originalUri) }
    playlistIndex = requestedIndex
    playlistWindowOffset = 0
    playlistTotalCount = playlist.size
    networkPlaylistPaths = launch.items.map { item -> item.networkSource?.relativePath.orEmpty() }
    networkPlaylistTitles = launch.items.map { item -> item.title.orEmpty() }
    networkPlaylistArtworkUrls = launch.items.map { item -> item.artworkUri.orEmpty() }
    networkPlaylistHeaders = launch.items.map(PlaybackItem::headers)
    networkPlaylistConnectionId = currentItem.networkSource?.connectionId ?: -1L
    return true
  }

  private fun acceptPreparedPlaybackLaunch(sourceIntent: Intent): Boolean {
    acceptedPreparedPlaybackLaunch = null
    if (!sourceIntent.getBooleanExtra(EXTRA_PREPARED_PLAYBACK_QUEUE, false)) return true

    return when (
      val result =
        PreparedPlaybackLaunchStore.consume(
          sourceIntent.getLongExtra(EXTRA_PREPARED_PLAYBACK_TOKEN, -1L),
        )
    ) {
      is PreparedPlaybackLaunchResult.Accepted -> {
        acceptedPreparedPlaybackLaunch = result.launch
        true
      }
      PreparedPlaybackLaunchResult.Missing -> true
      PreparedPlaybackLaunchResult.Stale -> {
        if (sourceIntent.getBooleanExtra("internal_launch", false) &&
          sourceIntent.getLongExtra(AudiobookPlayback.EXTRA_BOOK_ID, -1L) > 0
        ) {
          return true
        }
        Log.w(TAG, "Ignoring stale prepared playback launch")
        false
      }
    }
  }

  private fun ownsPlaybackSession(): Boolean = PlaybackActivityOwner.owns(playbackOwnerToken)

  internal fun isActivePlaybackOwner(): Boolean = ownsPlaybackSession()

  internal fun runIfActivePlaybackOwner(action: () -> Unit) {
    PlaybackActivityOwner.runIfOwner(playbackOwnerToken, Unit, action)
  }

  private fun beginMediaRequest(): Boolean =
    PlaybackActivityOwner.beginRequest(playbackOwnerToken) {
      lastExitBackPressAtMs = null
      subtitleAutoloadJob?.cancel()
      youtubeAuthenticationRecovery = null
      mediaRequestGeneration++
    }

  private fun isCurrentMediaRequest(requestGeneration: Long): Boolean =
    ownsPlaybackSession() && requestGeneration == mediaRequestGeneration

  private fun ensureCurrentMediaRequest(requestGeneration: Long) {
    if (!isCurrentMediaRequest(requestGeneration)) {
      throw CancellationException("Media request owner was replaced")
    }
  }

  private fun commitMediaRequest(
    requestGeneration: Long,
    action: () -> Unit,
  ) {
    val committed =
      PlaybackActivityOwner.runIfOwner(playbackOwnerToken, false) {
        if (requestGeneration != mediaRequestGeneration) {
          false
        } else {
          action()
          true
        }
      }
    if (!committed) throw CancellationException("Media request owner was replaced")
  }

  /**
   * Initializes the MPV player with the necessary paths and observers.
   * CRITICAL: Must copy config and scripts BEFORE initializing MPV, as MPV loads scripts during init.
   */
  private fun setupMPV(initError: String?): String? {
    if (initError != null) return initError
    player.onSurfaceReady = {
      releaseRendererRecoveryWakeLock()
      if (!isDeviceScreenOffOrLocked()) {
        enableVideoAfterBackground()
      }
      viewModel.restartPostProcessingIfActive()
      viewModel.restartAmbientIfActive()
    }

    // SurfaceHolder and View callbacks stay on the main thread even though the native core was
    // prepared in parallel.
    player.attachSessionSurface()
    val _ = runCatching { PlaybackSession.setThumbnailJavaVM(applicationContext) }
    mpvInitialized = true
    Log.d(TAG, "MPV initialized")

    // Add observer after initialization
    PlaybackSession.addObserver(playerObserver)

    scheduleDeferredSubtitleFontsSync()
    return null
  }

  private suspend fun awaitMpvCorePreparation(): String? {
    val waitStartedAt = android.os.SystemClock.elapsedRealtime()
    return try {
      val preparation = mpvCorePreparationJob
      if (preparation != null) preparation.await() else withContext(Dispatchers.IO) { initializeMpvCoreWithRetry() }
    } catch (error: CancellationException) {
      throw error
    } catch (error: Exception) {
      Log.e(TAG, "Could not initialize MPV", error)
      error.message ?: getString(R.string.toast_playback_load_failed)
    } finally {
      Log.d(TAG, "MPV core prepared in ${android.os.SystemClock.elapsedRealtime() - waitStartedAt} ms")
    }
  }

  /** Starts native initialization once the launch has been validated and session handoff decided. */
  private fun startMpvCorePreparation() {
    mpvCorePreparationJob?.cancel()
    mpvCorePreparationJob =
      lifecycleScope.async(Dispatchers.IO) {
        mpvAssetPreparationJob?.join()
        initializeMpvCoreWithRetry()
      }
  }

  private suspend fun initializeMpvCoreWithRetry(): String? {
    val preparationContext = kotlin.coroutines.coroutineContext
    val ownerIsActive = {
      preparationContext.isActive && ownsPlaybackSession() && !isFinishing && !isDestroyed
    }
    val deadline = SystemClock.elapsedRealtime() + MPV_CORE_RETRY_TIMEOUT_MS
    while (true) {
      preparationContext.ensureActive()
      if (!ownerIsActive()) throw CancellationException("Playback owner changed before initialization")
      val error = initializeMpvCore(ownerIsActive)
      if (!PlayerLifecyclePolicy.isShutdownInProgress(error)) return error
      if (SystemClock.elapsedRealtime() >= deadline) return getString(R.string.toast_playback_load_failed)
      delay(MPV_CORE_RETRY_INTERVAL_MS)
    }
  }

  private fun initializeMpvCore(ownerIsActive: () -> Boolean): String? =
    synchronized(USER_MPV_ASSET_LOCK) {
      if (!ownerIsActive()) throw CancellationException("Playback owner changed before initialization")
      val cleanupFailure = runCatching { removeDisabledCachedScripts() }.exceptionOrNull()
      if (cleanupFailure != null) {
        Log.e(TAG, "Could not remove disabled cached scripts", cleanupFailure)
        cleanupFailure.message ?: getString(R.string.toast_playback_load_failed)
      } else {
        initializePlayerWithRendererFallback(ownerIsActive)
      }
    }

  private fun restartAfterCoreShutdown() {
    if (!coreRecoveryPending || !ownsPlaybackSession() || isFinishing || isDestroyed) return
    coreRecoveryPending = false
    val now = SystemClock.elapsedRealtime()
    val previousRecovery = intent.getLongExtra(EXTRA_CORE_RECOVERY_AT, 0L)
    if (previousRecovery > 0L && now - previousRecovery in 0 until CORE_RECOVERY_WINDOW_MS) {
      viewModel.showToast(getString(R.string.toast_playback_load_failed))
      finish()
      return
    }
    val stableId =
      PlaybackSession.queue.value.currentItem
        ?.stableId
    val restore = PlaybackSession.consumeShutdownPositionRestore(stableId)
    val nextIntent =
      currentPlaybackIntentForScriptReload(restore) ?: run {
        finish()
        return
      }
    nextIntent.putExtra(EXTRA_CORE_RECOVERY_AT, now)
    scriptRuntimeRestartPending = true
    setIntent(nextIntent)
    MediaPlaybackService.prepareForActivityHandoff()
    recreate()
  }

  /**
   * Starts the multi-MB asset copy and the user mpv.conf SAF walk on IO. Called at the top of
   * onCreate so they overlap binding inflation and player setup instead of blocking them.
   */
  private fun startMpvAssetPreparation() {
    mpvAssetPreparationJob?.cancel()
    mpvAssetPreparationJob =
      lifecycleScope.launch(Dispatchers.IO) {
        val startedAt = android.os.SystemClock.elapsedRealtime()
        runCatching {
          syncBundledAssetsIfNeeded()
          prepareUserMpvAssetsForStartup()
        }.onFailure { e -> Log.e(TAG, "Error copying MPV config and assets", e) }
        Log.d(TAG, "MPV startup assets prepared in ${android.os.SystemClock.elapsedRealtime() - startedAt} ms")
      }
  }

  private fun prepareUserMpvAssetsForStartup() {
    synchronized(USER_MPV_ASSET_LOCK) {
      prepareUserMpvAssetsForStartupLocked()
    }
  }

  private fun prepareUserMpvAssetsForStartupLocked() {
    ensureConfigCacheForStartup()
    // Remove stale/unselected entry points (including old generated custom-button files) before
    // validating the inventory. Generated scripts now live outside mpv's autoload directory.
    removeDisabledCachedScripts()
    val syncPreferences = getSharedPreferences(MPV_ASSET_SYNC_PREFERENCES, MODE_PRIVATE)
    val currentSelection = currentUserMpvAssetSelection()
    val storedSelection = syncPreferences.getString(USER_MPV_ASSET_SELECTION, null)
    val cacheReady = hasLaunchReadyUserMpvAssetCache()
    val expectedScripts =
      if (storedSelection == currentSelection) syncPreferences.getStringSet(USER_MPV_ASSET_SCRIPTS, null) else null
    val scriptsReady = cachedScriptsMatchSelection(expectedScripts)
    val canAdoptExistingCache =
      storedSelection == null &&
        cacheReady &&
        cachedConfigsMatchPreferences() &&
        scriptsReady

    if (cacheReady && scriptsReady && (storedSelection == currentSelection || canAdoptExistingCache)) {
      if (canAdoptExistingCache) rememberUserMpvAssetSelection(syncPreferences)
      Log.d(TAG, "Using cached MPV user assets for startup")
      return
    }

    syncFromUserMpvDirectory()
    rememberUserMpvAssetSelection(syncPreferences)
    deferredUserMpvAssetRefreshStarted.set(true)
  }

  private fun ensureConfigCacheForStartup() {
    mpvConfigCache.ensureCurrent()
    writeTextFileIfChanged(File(filesDir, "input.conf"), advancedPreferences.inputConf.get())
  }

  private fun currentUserMpvAssetSelection(): String {
    val selectedScripts =
      advancedPreferences.selectedLuaScripts
        .get()
        .sorted()
        .joinToString("\u0000")
    val mpvConfig = advancedPreferences.mpvConf.get()
    val inputConfig = advancedPreferences.inputConf.get()
    return buildString {
      append("v1|uri=")
      append(advancedPreferences.mpvConfStorageUri.get())
      append("|lua=")
      append(advancedPreferences.enableLuaScripts.get())
      append("|scripts=")
      append(selectedScripts)
      append("|mpv=")
      append(mpvConfig.length)
      append(':')
      append(mpvConfig.hashCode())
      append("|input=")
      append(inputConfig.length)
      append(':')
      append(inputConfig.hashCode())
    }
  }

  private fun hasLaunchReadyUserMpvAssetCache(): Boolean =
    File(filesDir, "mpv.conf").isFile &&
      File(filesDir, "input.conf").isFile &&
      File(filesDir, "scripts").isDirectory &&
      File(filesDir, "script-modules").isDirectory &&
      File(filesDir, "shaders").isDirectory &&
      File(filesDir, "fonts").isDirectory

  private fun cachedConfigsMatchPreferences(): Boolean =
    cachedConfigMatchesPreference("mpv.conf", advancedPreferences.mpvConf.get()) &&
      cachedConfigMatchesPreference("input.conf", advancedPreferences.inputConf.get())

  private fun cachedConfigMatchesPreference(
    fileName: String,
    preferenceContent: String,
  ): Boolean = runCatching { File(filesDir, fileName).readText() == preferenceContent }.getOrDefault(false)

  private fun cachedScriptsMatchSelection(syncedScripts: Set<String>? = null): Boolean {
    val cachedScripts = MpvScriptAssets.userScriptNames(filesDir)
    return if (advancedPreferences.enableLuaScripts.get()) {
      val selectedScripts = advancedPreferences.selectedLuaScripts.get()
      // A selected file may be absent from the provider. Remember a successful sync's actual
      // inventory so that absence does not force the same SAF scan on every subsequent open.
      cachedScripts == (syncedScripts ?: selectedScripts) && cachedScripts.all { it in selectedScripts }
    } else {
      cachedScripts.isEmpty()
    }
  }

  private fun rememberUserMpvAssetSelection(syncPreferences: android.content.SharedPreferences) {
    syncPreferences
      .edit()
      .putString(USER_MPV_ASSET_SELECTION, currentUserMpvAssetSelection())
      .putStringSet(USER_MPV_ASSET_SCRIPTS, MpvScriptAssets.userScriptNames(filesDir))
      .apply()
  }

  private fun initializePlayerWithRendererFallback(ownerIsActive: () -> Boolean): String? {
    player.forceOpenGlFallback = false
    val firstAttempt = player.initializeCoreSession(filesDir.path, cacheDir.path, ownerIsActive)
    if (firstAttempt.isSuccess) return null

    val firstError = firstAttempt.exceptionOrNull()
    if (firstError is CancellationException) throw firstError
    PlayerLifecyclePolicy.shutdownInProgressMessage(firstError)?.let { return it }
    if (!decoderPreferences.useVulkan.get() || !VulkanCapabilities.isAvailable(this)) {
      Log.e(TAG, "Failed to initialize MPV", firstError)
      return firstError?.message ?: firstError?.toString() ?: "Unknown error"
    }

    Log.w(TAG, "MPV Vulkan init failed, retrying with OpenGL fallback for this session", firstError)
    player.forceOpenGlFallback = true
    val fallbackAttempt = player.initializeCoreSession(filesDir.path, cacheDir.path, ownerIsActive)
    val fallbackError = fallbackAttempt.exceptionOrNull()
    if (fallbackError is CancellationException) throw fallbackError
    PlayerLifecyclePolicy.shutdownInProgressMessage(fallbackError)?.let { return it }
    fallbackError?.let { error -> Log.e(TAG, "Failed to initialize MPV", error) }
    return if (fallbackAttempt.isSuccess) null else fallbackError?.message ?: "Unknown fallback error"
  }

  /**
   * Syncs MPV assets from the user's configured MPV directory to internal storage.
   * Handles: mpv.conf, input.conf, selected scripts/, script helper folders, script-opts/,
   * shaders/, and fonts/.
   */
  private fun syncFromUserMpvDirectory() {
    synchronized(USER_MPV_ASSET_LOCK) {
      val mpvConfStorageUri = advancedPreferences.mpvConfStorageUri.get()

      // Try to open the user's MPV directory
      val tree =
        if (mpvConfStorageUri.isNotBlank()) {
          openPersistedTreeDocument(this, mpvConfStorageUri)
        } else {
          null
        }

      if (tree != null) {
        Log.d(TAG, "Syncing from user MPV directory: ${tree.uri}")
        val rootChildren = listTreeFilesSafely(tree)
        syncConfigFiles(tree, rootChildren)
        syncScripts(tree, rootChildren)
        syncScriptOpts(tree, rootChildren)
        syncShaders(tree, rootChildren)
        syncFonts(tree, rootChildren)
        Log.d(TAG, "Full MPV directory sync completed")
      } else {
        // Fallback: use preferences-based config (no user directory set)
        Log.d(TAG, "No MPV directory configured, using preferences fallback")
        copyMPVConfigFromPreferences()
      }
      removeDisabledCachedScripts()
    }
  }

  // ==================== Config Files Sync ====================

  /**
   * Syncs mpv.conf and input.conf from the user's MPV directory.
   * Also caches the content in preferences for the config editor.
   */
  private fun syncConfigFiles(
    tree: DocumentFile,
    rootChildren: Array<DocumentFile>,
  ) {
    for (configName in listOf("mpv.conf", "input.conf")) {
      runCatching {
        val configFile = findFileCaseInsensitive(tree, configName, rootChildren)
        if (configFile != null && configFile.exists() && configFile.canRead()) {
          contentResolver.openInputStream(configFile.uri)?.use { input ->
            val content = input.bufferedReader().readText()
            when (configName) {
              "mpv.conf" -> mpvConfigCache.update(content)
              "input.conf" -> {
                writeTextFileIfChanged(File(filesDir, configName), content)
                advancedPreferences.inputConf.set(content)
              }
            }
            Log.d(TAG, "Synced config: $configName (${content.length} chars)")
          }
        } else {
          // Config not in directory, fall back to preferences
          val prefContent =
            when (configName) {
              "mpv.conf" -> advancedPreferences.mpvConf.get()
              "input.conf" -> advancedPreferences.inputConf.get()
              else -> ""
            }
          if (configName == MpvConfigCache.FILE_NAME) {
            mpvConfigCache.ensureCurrent()
          } else {
            writeTextFileIfChanged(File(filesDir, configName), prefContent)
          }
          Log.d(TAG, "Config not found in directory, used preferences: $configName")
        }
      }.onFailure { e ->
        Log.e(TAG, "Error syncing config: $configName", e)
      }
    }
  }

  // ==================== Scripts Sync ====================

  /**
   * Syncs all script files (.lua, .js) from the user's MPV directory.
   * Looks in scripts/ subfolder first (case-insensitive), falls back to root.
   */
  private fun syncScripts(
    tree: DocumentFile,
    rootChildren: Array<DocumentFile>,
  ) {
    val internalScriptsDir = File(filesDir, "scripts")
    internalScriptsDir.mkdirs()

    if (!advancedPreferences.enableLuaScripts.get()) {
      clearDirectoryContents(internalScriptsDir)
      Log.d(TAG, "Scripts disabled, skipping")
      return
    }

    val scriptsSubdir = findSubdirCaseInsensitive(tree, "scripts", rootChildren)
    val sourceDir = scriptsSubdir ?: tree
    val scriptExtensions = setOf("lua", "js")
    val selectedScripts = advancedPreferences.selectedLuaScripts.get()
    val count =
      syncFlatDocumentDirectory(
        sourceDir = sourceDir,
        destinationDir = internalScriptsDir,
        includeFile = { name -> name.substringAfterLast('.', "").lowercase() in scriptExtensions },
        allowedNames = selectedScripts,
        deleteMissing = true,
      )
    val supportCount = syncScriptSupportDirectories(scriptsSubdir)

    Log.d(
      TAG,
      "Scripts sync: $count file(s), $supportCount helper file(s) from ${if (scriptsSubdir != null) "scripts/" else "root"}",
    )
  }

  /**
   * Syncs helper folders from scripts/ and mirrors Lua modules into mpv's internal
   * script-modules path so require() works without exposing a separate user folder.
   */
  private fun syncScriptSupportDirectories(scriptsSubdir: DocumentFile?): Int {
    val internalScriptsDir = File(filesDir, "scripts")
    val internalModulesDir = File(filesDir, "script-modules")
    internalModulesDir.mkdirs()

    if (!advancedPreferences.enableLuaScripts.get()) {
      clearDirectoryContents(internalModulesDir)
      return 0
    }

    var copiedCount = 0
    val expectedDirectories = mutableSetOf<String>()

    if (scriptsSubdir != null) {
      listTreeFilesSafely(scriptsSubdir).forEach { document ->
        val name = document.name?.takeIf { isSafeDocumentFileName(it) } ?: return@forEach
        if (!document.isDirectory) return@forEach
        expectedDirectories += name

        copiedCount +=
          syncRecursiveDocumentDirectory(
            sourceDir = document,
            destinationDir = File(internalScriptsDir, name),
            includeFile = { true },
            deleteMissing = true,
          )
      }
    }

    copiedCount += MpvScriptAssets.syncLuaModules(internalScriptsDir, internalModulesDir, expectedDirectories)
    return copiedCount
  }

  // ==================== Script Options Sync ====================

  /**
   * Syncs all files from script-opts/ subfolder (case-insensitive).
   */
  private fun syncScriptOpts(
    tree: DocumentFile,
    rootChildren: Array<DocumentFile>,
  ) {
    val internalScriptOptsDir = File(filesDir, "script-opts")
    internalScriptOptsDir.mkdirs()

    val scriptOptsSubdir = findSubdirCaseInsensitive(tree, "script-opts", rootChildren)
    if (scriptOptsSubdir == null) {
      Log.d(TAG, "No script-opts/ subfolder found, skipping")
      return
    }

    val count =
      syncFlatDocumentDirectory(
        sourceDir = scriptOptsSubdir,
        destinationDir = internalScriptOptsDir,
        includeFile = { true },
        deleteMissing = true,
      )

    Log.d(TAG, "Script-opts sync: $count file(s)")
  }

  // ==================== Shaders Sync ====================

  /**
   * Syncs shader files (.glsl, .hook, .comp) from the user's MPV directory.
   * Looks in shaders/ subfolder first (case-insensitive), falls back to root.
   */
  private fun syncShaders(
    tree: DocumentFile,
    rootChildren: Array<DocumentFile>,
  ) {
    val shadersDir = File(filesDir, "shaders")
    shadersDir.mkdirs()

    val shadersSubdir = findSubdirCaseInsensitive(tree, "shaders", rootChildren)
    val sourceDir = shadersSubdir ?: tree
    val shaderExtensions = setOf("glsl", "hook", "comp")
    val count =
      syncFlatDocumentDirectory(
        sourceDir = sourceDir,
        destinationDir = shadersDir,
        includeFile = { name -> name.substringAfterLast('.', "").lowercase() in shaderExtensions },
        protectedNames = Anime4KManager.BUILT_IN_SHADER_FILES,
        deleteMissing = true,
      )

    Log.d(TAG, "Shaders sync: $count file(s)")
  }

  // ==================== Fonts Sync ====================

  /**
   * Syncs font files (.ttf, .otf, .ttc, .woff, .woff2) from the user's MPV directory.
   * Looks in fonts/ subfolder first (case-insensitive), falls back to root.
   */
  private fun syncFonts(
    tree: DocumentFile,
    rootChildren: Array<DocumentFile>,
  ) {
    val internalFontsDir = File(filesDir, "fonts")
    internalFontsDir.mkdirs()
    internalFontsDir.listFiles()?.filter { it.isDirectory }?.forEach { it.deleteRecursively() }

    val fontsSubdir = findSubdirCaseInsensitive(tree, "fonts", rootChildren)
    val sourceDir = fontsSubdir ?: tree
    val fontExtensions = setOf("ttf", "otf", "ttc", "woff", "woff2")
    val count =
      syncFlatDocumentDirectory(
        sourceDir = sourceDir,
        destinationDir = internalFontsDir,
        includeFile = { name -> name.substringAfterLast('.', "").lowercase() in fontExtensions },
        deleteMissing = false,
      )

    Log.d(TAG, "Fonts sync: $count file(s) from MPV directory")
  }

  private fun syncBundledAssetsIfNeeded() {
    removeLegacySubtitleFallbackFonts()
    val syncPrefs = getSharedPreferences("mpv_asset_sync", MODE_PRIVATE)
    val currentVersion =
      runCatching {
        PackageInfoCompat.getLongVersionCode(packageManager.getPackageInfo(packageName, 0))
      }.getOrDefault(-1L)

    // mpvlib writes fonts.conf while copying the assets; libass finds no system fonts without it.
    val assetsAlreadyPrepared =
      File(filesDir, "mpv.conf").exists() &&
        File(filesDir, "input.conf").exists() &&
        File(filesDir, "fonts.conf").exists() &&
        File(filesDir, "scripts").exists()

    if (assetsAlreadyPrepared && syncPrefs.getLong("bundled_assets_version", -1L) == currentVersion) {
      return
    }

    Utils.copyAssets(this@PlayerActivity)
    syncPrefs.edit().putLong("bundled_assets_version", currentVersion).apply()
  }

  /**
   * Older versions downloaded subtitle fallback fonts and wrote their own fonts.conf to search
   * them. mpvlib leaves a fonts.conf without its marker alone, so delete mpvRx's for mpvlib to
   * write its own. A fonts.conf the user took over by removing the marker line stays.
   */
  private fun removeLegacySubtitleFallbackFonts() {
    File(filesDir, LEGACY_FALLBACK_FONTS_DIRECTORY).takeIf(File::exists)?.deleteRecursively()
    val fontsConf = File(filesDir, "fonts.conf")
    if (fontsConf.isFile && fontsConf.bufferedReader().use { it.readLine() } == LEGACY_FONTS_CONF_MARKER) {
      fontsConf.delete()
    }
  }

  private fun scheduleDeferredSubtitleFontsSync() {
    deferredFontSyncJob?.cancel()
    deferredFontSyncJob =
      lifecycleScope.launch(Dispatchers.IO) {
        val readyState =
          PlaybackSession.state.first { state ->
            state.phase in setOf(PlaybackPhase.READY, PlaybackPhase.BACKGROUND, PlaybackPhase.ERROR)
          }
        if (readyState.phase == PlaybackPhase.ERROR) return@launch
        delay(POST_FIRST_FRAME_IO_DELAY_MS)
        runCatching {
          googleFontsRepository.syncMpvFonts()
          sanitizeInternalFontsDirectory()
          syncSubtitleFontsFromPreferenceFolder()
        }.onFailure { e -> Log.e(TAG, "Deferred subtitle font sync failed", e) }
      }
  }

  private fun scheduleDeferredUserMpvAssetRefresh() {
    if (advancedPreferences.mpvConfStorageUri.get().isBlank()) return
    if (!deferredUserMpvAssetRefreshStarted.compareAndSet(false, true)) return

    deferredMpvAssetSyncJob =
      lifecycleScope.launch(Dispatchers.IO) {
        var completed = false
        try {
          val readyState =
            PlaybackSession.state.first { state ->
              state.phase in setOf(PlaybackPhase.READY, PlaybackPhase.BACKGROUND, PlaybackPhase.ERROR)
            }
          if (readyState.phase == PlaybackPhase.ERROR) return@launch
          delay(DEFERRED_MPV_ASSET_SYNC_DELAY_MS)
          if (!ownsPlaybackSession() || isFinishing || isDestroyed) return@launch
          deferredFontSyncJob?.join()
          syncFromUserMpvDirectory()
          syncSubtitleFontsFromPreferenceFolder()
          rememberUserMpvAssetSelection(getSharedPreferences(MPV_ASSET_SYNC_PREFERENCES, MODE_PRIVATE))
          completed = true
          Log.d(TAG, "Refreshed cached MPV user assets after startup")
        } catch (cancellation: CancellationException) {
          throw cancellation
        } catch (error: Exception) {
          Log.e(TAG, "Deferred MPV asset refresh failed", error)
        } finally {
          if (!completed) deferredUserMpvAssetRefreshStarted.set(false)
        }
      }
  }

  private fun syncSubtitleFontsFromPreferenceFolder() {
    val sourceDir = resolveSubtitleFontSourceDirectory() ?: return

    val destinationDir = File(filesDir, "fonts")
    destinationDir.mkdirs()
    destinationDir.listFiles()?.filter { it.isDirectory }?.forEach { it.deleteRecursively() }
    syncFontDirectory(sourceDir, destinationDir)
  }

  private fun resolveSubtitleFontSourceDirectory(): DocumentFile? {
    val fontsFolderUri = subtitlesPreferences.fontsFolder.get()
    if (fontsFolderUri.isBlank()) return null

    val sourceDir = openPersistedTreeDocument(this, fontsFolderUri) ?: return null

    // Older builds auto-pointed the subtitle font folder at the whole storage/config root.
    // Use its fonts/ child instead so playback never recursively scans a large media folder.
    if (fontsFolderUri == advancedPreferences.mpvConfStorageUri.get()) {
      return findSubdirCaseInsensitive(sourceDir, "fonts")
    }

    return sourceDir
  }

  private fun syncFontDirectory(
    sourceDir: DocumentFile,
    destinationDir: File,
  ): Int {
    destinationDir.mkdirs()
    var copiedCount = 0

    listTreeFilesSafely(sourceDir).forEach { document ->
      val name = document.name ?: return@forEach
      when {
        document.isDirectory -> {
          copiedCount += syncFontDirectory(document, destinationDir)
        }
        document.isFile -> {
          val extension = name.substringAfterLast('.', "").lowercase()
          if (extension !in setOf("ttf", "otf", "ttc", "woff", "woff2")) {
            return@forEach
          }

          if (copyDocumentToFileIfNeeded(document, File(destinationDir, name))) {
            copiedCount++
          }
        }
      }
    }

    return copiedCount
  }

  private fun syncRecursiveDocumentDirectory(
    sourceDir: DocumentFile,
    destinationDir: File,
    includeFile: (name: String) -> Boolean,
    deleteMissing: Boolean,
  ): Int {
    destinationDir.mkdirs()
    val expectedFiles = mutableSetOf<String>()
    val expectedDirs = mutableSetOf<String>()
    var copiedCount = 0

    fun syncDirectory(
      currentSourceDir: DocumentFile,
      currentDestinationDir: File,
      relativeDir: String,
    ) {
      currentDestinationDir.mkdirs()
      listTreeFilesSafely(currentSourceDir).forEach { document ->
        val name = document.name?.takeIf { isSafeDocumentFileName(it) } ?: return@forEach
        val relativePath = if (relativeDir.isBlank()) name else "$relativeDir/$name"

        when {
          document.isDirectory -> {
            expectedDirs += relativePath
            syncDirectory(
              currentSourceDir = document,
              currentDestinationDir = File(currentDestinationDir, name),
              relativeDir = relativePath,
            )
          }
          document.isFile && includeFile(name) -> {
            expectedFiles += relativePath
            if (copyDocumentToFileIfNeeded(document, File(currentDestinationDir, name))) {
              copiedCount++
            }
          }
        }
      }
    }

    syncDirectory(sourceDir, destinationDir, relativeDir = "")

    if (deleteMissing) {
      pruneDirectoryToExpected(destinationDir, expectedFiles, expectedDirs, relativeDir = "")
    }

    return copiedCount
  }

  private fun pruneDirectoryToExpected(
    directory: File,
    expectedFiles: Set<String>,
    expectedDirs: Set<String>,
    relativeDir: String,
  ) {
    directory.listFiles()?.forEach { existingFile ->
      val relativePath =
        if (relativeDir.isBlank()) {
          existingFile.name
        } else {
          "$relativeDir/${existingFile.name}"
        }

      when {
        existingFile.isDirectory -> {
          pruneDirectoryToExpected(existingFile, expectedFiles, expectedDirs, relativePath)
          val isExpected = relativePath in expectedDirs
          val isEmpty = existingFile.listFiles()?.isEmpty() != false
          if (!isExpected || isEmpty) {
            existingFile.deleteRecursively()
          }
        }
        existingFile.isFile && relativePath !in expectedFiles -> existingFile.delete()
      }
    }
  }

  private fun syncFlatDocumentDirectory(
    sourceDir: DocumentFile,
    destinationDir: File,
    includeFile: (name: String) -> Boolean,
    allowedNames: Set<String>? = null,
    protectedNames: Set<String> = emptySet(),
    deleteMissing: Boolean,
  ): Int {
    destinationDir.mkdirs()
    val expectedNames = mutableSetOf<String>()
    var copiedCount = 0

    listTreeFilesSafely(sourceDir).forEach { document ->
      if (!document.isFile) return@forEach
      val name = document.name ?: return@forEach
      if (!includeFile(name)) return@forEach
      if (allowedNames != null && name !in allowedNames) return@forEach

      expectedNames += name
      if (copyDocumentToFileIfNeeded(document, File(destinationDir, name))) {
        copiedCount++
      }
    }

    if (deleteMissing) {
      destinationDir.listFiles()?.forEach { existingFile ->
        if (existingFile.isFile &&
          existingFile.name !in expectedNames &&
          existingFile.name !in protectedNames
        ) {
          existingFile.delete()
        }
      }
    }

    return copiedCount
  }

  private fun copyDocumentToFileIfNeeded(
    source: DocumentFile,
    target: File,
  ): Boolean {
    val sourceLength = source.length()
    val sourceLastModified = source.lastModified()

    if (target.exists() &&
      sourceLength >= 0L &&
      target.length() == sourceLength &&
      sourceLastModified > 0L &&
      target.lastModified() == sourceLastModified
    ) {
      return false
    }

    target.parentFile?.mkdirs()
    contentResolver.openInputStream(source.uri)?.use { input ->
      target.outputStream().use { output ->
        input.copyTo(output)
      }
    } ?: return false

    if (sourceLastModified > 0L) {
      target.setLastModified(sourceLastModified)
    }
    return true
  }

  private fun writeTextFileIfChanged(
    target: File,
    content: String,
  ) {
    if (target.exists() && runCatching { target.readText() }.getOrNull() == content) {
      return
    }

    target.parentFile?.mkdirs()
    target.writeText(content)
  }

  /**
   * Loads a specific Lua script at runtime without restarting the player.
   * Finds the script in the user's MPV directory, copies it to internal storage,
   * and commands MPV to load it.
   */
  private fun currentPlaybackIntentForScriptReload(restore: PlaybackPositionRestoreOverride? = null): Intent? {
    val session = PlaybackSession.state.value
    val queue = PlaybackSession.queue.value
    val items = queue.items.ifEmpty { listOfNotNull(session.currentItem) }
    if (items.isEmpty()) return null
    val index = queue.currentIndex.coerceIn(items.indices)
    val item = items[index]
    val position =
      restore?.positionSeconds ?: PlaybackSession.getPropertyDouble("time-pos")?.takeIf {
        it.isFinite() && it >= 0 && session.phase in setOf(PlaybackPhase.READY, PlaybackPhase.BACKGROUND)
      }
    val token = PreparedPlaybackLaunchStore.stage(items, index, queue.isExplicitQueue, queue.isM3u)
    return Intent(intent).apply {
      action = Intent.ACTION_VIEW
      setDataAndType(Uri.parse(item.originalUri), item.mimeType)
      removeExtra("playlist")
      putExtra("internal_launch", true)
      putExtra(EXTRA_PREPARED_PLAYBACK_QUEUE, true)
      putExtra(EXTRA_PREPARED_PLAYBACK_TOKEN, token)
      putExtra("playlist_index", index)
      putExtra("title", item.title)
      putExtra("is_audio", item.declaredMediaKind() == DeclaredPlaybackMediaKind.AUDIO)
      putExtra(EXTRA_SCRIPT_RUNTIME_RESTART, true)
      putExtra(EXTRA_SCRIPT_RESTORE_MEDIA_ID, item.stableId)
      putExtra(
        EXTRA_SCRIPT_RESTORE_PAUSED,
        restore?.paused ?: PlaybackSession.getPropertyBoolean("pause") ?: session.paused,
      )
      if (position != null) {
        putExtra(EXTRA_SCRIPT_RESTORE_POSITION, position)
      } else {
        removeExtra(EXTRA_SCRIPT_RESTORE_POSITION)
      }
    }
  }

  /**
   * FongMi build: syncs the selected scripts and loads or unloads them in the running core, which
   * keeps playing. False when mpvRx does not manage the core's scripts, e.g. mpv.conf auto-loads.
   */
  private suspend fun applyUserScriptChangesLive(): Boolean {
    if (!FongMiMpv.isBuildSupported || !PlaybackSession.managesUserScriptsLive) return false
    val userScriptsKey = advancedPreferences.userScriptsConfigurationKey()
    if (!PlaybackSession.userScriptsDiffer(userScriptsKey)) return true
    val entries =
      withContext(Dispatchers.IO) {
        synchronized(USER_MPV_ASSET_LOCK) {
          syncFromUserMpvDirectory()
          rememberUserMpvAssetSelection(getSharedPreferences(MPV_ASSET_SYNC_PREFERENCES, MODE_PRIVATE))
        }
        MpvScriptAssets.autoloadEntries(filesDir)
      }
    return PlaybackSession.syncManagedUserScripts(
      entries = entries,
      location = advancedPreferences.mpvConfStorageUri.get(),
      userScriptsKey = userScriptsKey,
    )
  }

  private fun restartForUserScriptChanges(replacementIntent: Intent? = null): Boolean {
    if (!mpvInitialized ||
      !ownsPlaybackSession() ||
      isFinishing ||
      scriptRuntimeRestartPending ||
      !player.userScriptsNeedReload()
    ) {
      return false
    }
    val nextIntent = replacementIntent?.let(::Intent) ?: currentPlaybackIntentForScriptReload() ?: return false
    saveVideoPlaybackState(fileName, immediate = true)
    if (!beginMediaRequest()) return false
    mediaLoadJob?.cancel()
    cancelPlaybackLoadRecovery()
    scriptRuntimeRestartPending = true
    nextIntent.putExtra(EXTRA_SCRIPT_RUNTIME_RESTART, true)
    setIntent(nextIntent)
    MediaPlaybackService.prepareForActivityHandoff()
    recreate()
    return true
  }

  private fun removeDisabledCachedScripts() {
    val enabled = advancedPreferences.enableLuaScripts.get()
    val selected = if (enabled) advancedPreferences.selectedLuaScripts.get() else emptySet()
    File(filesDir, "scripts").listFiles()?.forEach { file ->
      if (!enabled || file.isFile && file.extension.lowercase() in setOf("lua", "js") && file.name !in selected) {
        check(file.deleteRecursively()) { "Could not remove cached script ${file.name}" }
      }
    }
    if (!enabled) clearDirectoryContents(File(filesDir, "script-modules"))
  }

  // ==================== Helpers ====================

  /**
   * Fallback: copies config from preferences when no user MPV directory is set.
   */
  private fun copyMPVConfigFromPreferences() {
    runCatching {
      mpvConfigCache.ensureCurrent()
      writeTextFileIfChanged(File(filesDir, "input.conf"), advancedPreferences.inputConf.get())
      // Ensure scripts directory exists even without user dir
      File(filesDir, "scripts").mkdirs()
      File(filesDir, "script-modules").mkdirs()
      File(filesDir, "fonts").mkdirs()
      File(filesDir, "shaders").mkdirs()
    }.onFailure { e ->
      Log.e(TAG, "Error creating fallback config files", e)
    }
  }

  private fun sanitizeInternalFontsDirectory() {
    val fontsDir = File(filesDir, "fonts")
    if (!fontsDir.exists()) {
      return
    }

    fontsDir.listFiles()?.filter { it.isDirectory }?.forEach { nestedDir ->
      nestedDir.deleteRecursively()
    }
  }

  private fun clearDirectoryContents(directory: File) {
    directory.listFiles()?.forEach { child ->
      if (child.isDirectory) {
        child.deleteRecursively()
      } else {
        child.delete()
      }
    }
  }

  private fun isSafeDocumentFileName(name: String): Boolean =
    name.isNotBlank() && !name.contains('/') && !name.contains('\\')

  /**
   * Finds a subdirectory by name (case-insensitive) within a DocumentFile.
   */
  private fun findSubdirCaseInsensitive(
    parent: DocumentFile,
    name: String,
    children: Array<DocumentFile> = listTreeFilesSafely(parent),
  ): DocumentFile? =
    children.firstOrNull {
      it.isDirectory && it.name?.equals(name, ignoreCase = true) == true
    }

  /**
   * Finds a file by name (case-insensitive) within a DocumentFile.
   */
  private fun findFileCaseInsensitive(
    parent: DocumentFile,
    name: String,
    children: Array<DocumentFile> = listTreeFilesSafely(parent),
  ): DocumentFile? =
    children.firstOrNull {
      it.isFile && it.name?.equals(name, ignoreCase = true) == true
    }

  override fun onResume() {
    super.onResume()
    app.gyrolet.mpvrx.ui.preferences.LauncherIconManager
      .refreshTaskIcon(this)
    onPlaybackResumed()
  }

  private fun onPlaybackResumed() {
    if (!mpvInitialized || !ownsPlaybackSession()) return
    if (!isInPictureInPictureMode && hasWindowFocus()) completePipExpansion()
    restoreForegroundVideoAndAmbientIfUnlocked()
    updateVolume()
    resumePlaybackAfterScreenUnlockIfNeeded()
    if (!screenUnlockPlaybackController.hasPendingResume()) wasPlayingBeforePause = false
  }

  /**
   * Updates the volume level to match the system volume.
   *
   * This method updates the current volume level by getting the current system volume
   * and adjusting the MPV volume accordingly. It ensures that the MPV volume is set
   * to the maximum allowed value if the system volume is lower than the maximum.
   */
  private fun updateVolume() {
    val volume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
    viewModel.syncCurrentVolumeState()
    if (volume < viewModel.maxVolume) {
      viewModel.changeMPVVolumeTo(MAX_MPV_VOLUME)
    }
  }

  /** Only audio hands off to the browser's mini player. */
  private fun isMiniPlayerEnabled(): Boolean = isCurrentPlaybackAudio()

  /**
   * Every start of playback on this screen takes audio focus so other apps pause, including a new
   * file that starts on its own after an earlier pause released focus. If Android refuses (a
   * call), playback pauses and resumes when focus comes back. The service owns focus while
   * playback is detached from this screen.
   */
  private fun ensureAudioFocusWhilePlaying() {
    if (audioPreferences.ignoreAudioFocus.get() || holdsAudioFocus || audioFocusRequest == null) return
    if (!MediaPlaybackService.activityForeground || !ownsPlaybackSession() || isFinishing || isDestroyed) return
    if (!requestAudioFocus()) PlaybackSession.setPropertyBoolean("pause", true)
  }

  private fun isAudioPresentationActive(): Boolean = viewModelHostAttached && viewModel.playerPresentation.value == true

  /** Audio, audiobooks, and videos in Video-to-Audio mode always keep playing in the background. */
  private fun isAudioBackgroundPlayback(): Boolean =
    PlaybackSession.state.value.currentItem
      ?.audiobook != null ||
      isCurrentPlaybackAudio() ||
      isAudioPresentationActive()

  /** A video keeps playing after Home, an app switch or screen-off with the switch on, or once. */
  private fun isBackgroundPlaybackEnabled(): Boolean =
    isAudioBackgroundPlayback() || playerPreferences.videoBackgroundPlayback.get() || backgroundPlaybackOnce

  private fun isCurrentPlaybackAudio(): Boolean =
    when (currentDeclaredMediaKind()) {
      DeclaredPlaybackMediaKind.AUDIO -> true
      DeclaredPlaybackMediaKind.VIDEO -> false
      DeclaredPlaybackMediaKind.UNKNOWN -> viewModel.isAudioOnly.value
    }

  private fun currentDeclaredMediaKind(): DeclaredPlaybackMediaKind {
    val sessionKind =
      PlaybackSession.state.value.currentItem
        ?.declaredMediaKind()
    if (sessionKind != null && sessionKind != DeclaredPlaybackMediaKind.UNKNOWN) return sessionKind

    val source = intent.dataString ?: currentPlayableUri ?: fileName
    if (source.isBlank()) return sessionKind ?: DeclaredPlaybackMediaKind.UNKNOWN
    val intentKind =
      PlaybackItem
        .fromUri(
          uri = source,
          title = fileName,
          mimeType = intent.type,
        ).declaredMediaKind()
    return if (intentKind != DeclaredPlaybackMediaKind.UNKNOWN) intentKind else sessionKind ?: intentKind
  }

  private fun isDeviceScreenOffOrLocked(): Boolean {
    val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
    return keyguardManager.isDeviceLocked || !powerManager.isInteractive
  }

  /**
   * CPU stays awake only for bounded foreground renderer recovery. A partial wake lock cannot
   * preserve Android's Surface and must not run during long paused background playback.
   */
  private fun acquireRendererRecoveryWakeLock() {
    if (isDeviceScreenOffOrLocked() || isCurrentPlaybackAudio() || player.isSurfaceReady) return
    runCatching {
      val wakeLock =
        rendererRecoveryWakeLock ?: (getSystemService(POWER_SERVICE) as PowerManager)
          .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$TAG:foreground-renderer-recovery")
          .apply { setReferenceCounted(false) }
          .also { rendererRecoveryWakeLock = it }
      if (!wakeLock.isHeld) wakeLock.acquire(RENDERER_RECOVERY_WAKE_TIMEOUT_MS)
    }.onFailure { Log.w(TAG, "Unable to acquire renderer recovery wake lock", it) }
  }

  private fun releaseRendererRecoveryWakeLock() {
    runCatching { rendererRecoveryWakeLock?.let { if (it.isHeld) it.release() } }
      .onFailure { Log.w(TAG, "Unable to release renderer recovery wake lock", it) }
  }

  private fun restoreForegroundVideoAndAmbientIfUnlocked(): Boolean {
    if (
      !mpvInitialized || !ownsPlaybackSession() || isFinishing || isDestroyed || !playbackActivityStarted
    ) {
      return false
    }
    if (isDeviceScreenOffOrLocked()) {
      scheduleRendererRecoveryAfterUnlock()
      return false
    }
    // The player is on screen again, which ends a one-time background request.
    backgroundPlaybackOnce = false
    if (!MediaPlaybackService.activityForeground) {
      MediaPlaybackService.activityForeground = true
      if (viewModel.paused != true) requestAudioFocus()
    }
    // Every return path lands here, including unlocks that skip onStart. As in mpv-android's
    // onResume, the player owns playback on screen again and its notification goes after a short
    // delay. Picture-in-picture keeps no notification, as onPause starts none there.
    if (!isInPictureInPictureMode) {
      isBackgroundPlaybackSessionActive = false
      MediaPlaybackService.stopBackgroundDelayed()
    }
    bindPlaybackService()
    if (!player.isSurfaceReady) acquireRendererRecoveryWakeLock()
    player.attachSessionSurface()
    enableVideoAfterBackground()
    // If SurfaceView survived in Recents, no new creation callback will arrive.
    player.refreshPausedFrameAfterForegroundReturn()
    if (player.isSurfaceReady) releaseRendererRecoveryWakeLock()
    viewModel.setAmbientLifecycleActive(true)
    updateKeepScreenOn()
    return true
  }

  private fun scheduleRendererRecoveryAfterUnlock() {
    val powerManager = getSystemService(POWER_SERVICE) as PowerManager
    if (!powerManager.isInteractive || rendererAfterUnlockJob?.isActive == true) return
    // PiP returns to STARTED, without onResume or window focus. OEM unlock broadcasts can
    // precede the keyguard state change, so retry that transition independently of auto-resume.
    rendererAfterUnlockJob =
      lifecycleScope.launch {
        repeat(50) {
          delay(100)
          if (!mpvInitialized ||
            !ownsPlaybackSession() ||
            isFinishing ||
            isDestroyed ||
            !playbackActivityStarted ||
            !powerManager.isInteractive
          ) {
            return@launch
          }
          if (!isDeviceScreenOffOrLocked()) {
            restoreForegroundVideoAndAmbientIfUnlocked()
            resumePlaybackAfterScreenUnlockIfNeeded()
            return@launch
          }
        }
      }
  }

  private fun rememberResumeAfterUnlockBeforeForcedPause() {
    screenUnlockPlaybackController.onScreenTurnedOff(
      autoplayAfterScreenUnlockEnabled = !isTelevision && playerPreferences.autoplayAfterScreenUnlock.get(),
      wasPlayingBeforePause = wasPlayingBeforePause,
      isCurrentlyPaused = viewModel.paused,
      backgroundPlaybackActive = false,
      isUserFinishing = isUserFinishing,
      isFinishing = isFinishing,
    )
    wasPlayingBeforePause = viewModel.paused == false || wasPlayingBeforePause
  }

  private fun resumePlaybackAfterScreenUnlockIfNeeded() {
    resumeAfterUnlockJob?.cancel()
    if (!screenUnlockPlaybackController.hasPendingResume()) return

    resumeAfterUnlockJob =
      lifecycleScope.launch {
        repeat(50) {
          val deviceLocked = isDeviceScreenOffOrLocked()
          if (screenUnlockPlaybackController.consumeResumeAfterUnlockIfReady(deviceLocked)) {
            wasPlayingBeforePause = false
            if (viewModel.paused == true && !isFinishing && !isUserFinishing) {
              viewModel.unpause()
              updateKeepScreenOn(isPaused = false)
            }
            return@launch
          }
          if (!screenUnlockPlaybackController.hasPendingResume()) return@launch
          delay(100)
        }
      }
  }

  /**
   * Processes intent extras to set initial playback position, subtitles, and HTTP headers.
   *
   * This method checks the intent extras for the following keys:
   * - "position": The initial playback position in milliseconds.
   * - "subs": A list of subtitle URIs to add.
   * - "subs.enable": A list of subtitle URIs to enable.
   * - "headers": A list of HTTP headers to set for network playback.
   *
   * @param extras Bundle containing intent extras
   */
  private fun setIntentExtras(extras: Bundle?) {
    if (extras == null) return

    extras.getInt("position", POSITION_NOT_SET).takeIf { it != POSITION_NOT_SET }?.let {
      intent.removeExtra("position")
      PlaybackSession.setPropertyDouble("time-pos", it / MILLISECONDS_TO_SECONDS.toDouble())
    }

    addSubtitlesFromExtras(extras)
    setHttpHeadersFromExtras(extras)
  }

  /**
   * Adds subtitle tracks from intent extras.
   *
   * This method checks the intent extras for the "subs" key, which contains a list
   * of subtitle URIs to add. It also checks for the "subs.enable" key, which contains
   * a list of subtitle URIs to enable.
   *
   * @param extras Bundle containing subtitle URIs
   */
  private fun addSubtitlesFromExtras(extras: Bundle) {
    if (!extras.containsKey("subs") && !extras.containsKey("subs.enable")) return

    val subList = extractSubtitleUriList(extras, "subs")
    val subsToEnable = extractSubtitleUriList(extras, "subs.enable")
    val hasSubsToEnable = extras.containsKey("subs.enable")
    val subtitleTitles = extractSubtitleStringArray(extras, "subs.name", "subs.titles", "subs.filename")
    val subtitleLanguages = extractSubtitleStringArray(extras, "subs.langs", "subs.languages")
    val subtitleEntries =
      IntentSubtitleLoadPolicy.entriesToLoad(
        subtitles = subList,
        enabledSubtitles = subsToEnable,
        hasEnabledSubtitleExtra = hasSubsToEnable,
      )

    intentSubtitleJob?.cancel()
    intentSubtitleJob =
      lifecycleScope.launch(Dispatchers.IO) {
        for (entry in subtitleEntries) {
          if (!isActive || !canIssueMpvCommands()) break
          val suburi = entry.value
          val subfile = suburi.resolveUri(this@PlayerActivity) ?: continue
          val flag = if (entry.select) "select" else "auto"
          val title =
            if (entry.metadataIndex >= 0) {
              subtitleTitles
                .getOrNull(entry.metadataIndex)
                ?.trim()
                .orEmpty()
                .ifBlank { null }
            } else {
              null
            }
          val language =
            if (entry.metadataIndex >= 0) {
              subtitleLanguages
                .getOrNull(entry.metadataIndex)
                ?.trim()
                .orEmpty()
                .ifBlank { null }
            } else {
              null
            }
          val displayTitle = title ?: language

          withContext(Dispatchers.Main.immediate) {
            if (!canIssueMpvCommands()) return@withContext

            Log.v(TAG, "Adding subtitles from intent extras: $subfile")
            // track-list is read-only in mpv, so title/lang travel inside sub-add itself.
            runCatching {
              when {
                displayTitle != null && language != null ->
                  PlaybackSession.command("sub-add", subfile, flag, displayTitle, language)
                displayTitle != null -> PlaybackSession.command("sub-add", subfile, flag, displayTitle)
                else -> PlaybackSession.command("sub-add", subfile, flag)
              }
            }.onFailure { error ->
              Log.w(TAG, "Failed to add subtitle from intent extras: $subfile", error)
            }
          }
        }
      }
  }

  private fun extractSubtitleUriList(
    extras: Bundle,
    key: String,
  ): List<Uri> {
    val fromParcelableArray = runCatching { Utils.getParcelableArray<Uri>(extras, key).toList() }.getOrNull()
    if (!fromParcelableArray.isNullOrEmpty()) return fromParcelableArray

    val fromParcelableList =
      runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
          extras.getParcelableArrayList(key, Uri::class.java)
        } else {
          @Suppress("DEPRECATION")
          extras.getParcelableArrayList<Uri>(key)
        }
      }.getOrNull()
    if (!fromParcelableList.isNullOrEmpty()) return fromParcelableList

    val fromStringArray = extras.getStringArray(key)?.mapNotNull { runCatching { Uri.parse(it) }.getOrNull() }
    if (!fromStringArray.isNullOrEmpty()) return fromStringArray

    val fromStringList = extras.getStringArrayList(key)?.mapNotNull { runCatching { Uri.parse(it) }.getOrNull() }
    if (!fromStringList.isNullOrEmpty()) return fromStringList

    return emptyList()
  }

  private fun extractSubtitleStringArray(
    extras: Bundle,
    vararg keys: String,
  ): Array<String> {
    for (key in keys) {
      extras.getStringArray(key)?.let { return it }
      extras.getStringArrayList(key)?.let { return it.toTypedArray() }
    }
    return emptyArray()
  }

  /**
   * Sets HTTP headers from intent extras for network playback.
   *
   * This method checks the intent extras for the "headers" key, which contains a list
   * of HTTP headers to set. It sets the User-Agent header and any additional headers
   * specified in the list.
   *
   * Also automatically adds Referer header based on the URL origin if not already provided.
   *
   * @param extras Bundle containing HTTP headers
   */
  private fun setHttpHeadersFromExtras(extras: Bundle?) {
    val uri = extractUriFromIntent(intent)
    val headers = buildPlaybackHeaders(uri, PlaybackHttpHeaders.fromFlatPairs(extras?.getStringArray("headers")))
    applyHttpHeaders(headers)
  }

  /**
   * Sets HTTP headers for a specific URI (used for playlist items).
   * Automatically extracts and sets the Referer header based on the URI origin.
   *
   * @param uri The URI to extract referer from and set headers for
   */
  private fun setHttpHeadersForUri(uri: Uri) {
    if (!HttpUtils.isNetworkStream(uri)) {
      applyHttpHeaders(emptyMap())
      return
    }

    val playlistItem = getPlaylistItemByUri(uri)
    val itemHeaders =
      PlaybackSession.queue.value.items
        .getOrNull(playlistIndex)
        ?.headers
        .orEmpty()
    val storedHeaders =
      getEffectiveUserAgent(playlistItem)
        ?.let { userAgent -> mapOf("User-Agent" to userAgent) }
        .orEmpty()
    applyHttpHeaders(buildPlaybackHeaders(uri, itemHeaders, storedHeaders))
  }

  /**
   * Parses the file path from the intent.
   *
   * This method checks the intent action and data to determine the file path.
   * It supports the following actions:
   * - ACTION_VIEW: The file path is contained in the intent data.
   * - ACTION_SEND: The file path is contained in the intent extras.
   *
   * @param intent The intent containing the file URI
   * @return The resolved file path, or null if not found
   */
  private fun parsePathFromIntent(intent: Intent): String? =
    intent
      .getStringExtra("local_media_path")
      ?.takeIf { path -> File(path).canRead() }
      ?: when (intent.action) {
        // A value returned here is retained in PlaybackItem. Never detach an fd at this stage:
        // fd:// handles are consumed by their first mpv load and cannot survive replay/reopen.
        // PlaybackSession opens one fresh descriptor immediately before every actual load.
        Intent.ACTION_VIEW -> intent.data?.resolveUri(this, allowFdFallback = false)
        Intent.ACTION_SEND -> parsePathFromSendIntent(intent)
        else -> intent.getStringExtra("uri")
      }

  /**
   * Parses the file path from a SEND intent.
   *
   * This method checks the intent extras for the file path.
   *
   * @param intent The SEND intent
   * @return The resolved file path, or null if not found
   */
  private fun parsePathFromSendIntent(intent: Intent): String? =
    if (intent.hasExtra(Intent.EXTRA_STREAM)) {
      val uri =
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
          intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
          @Suppress("DEPRECATION")
          intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        }
      uri?.resolveUri(this@PlayerActivity, allowFdFallback = false)
    } else {
      extractSharedTextUri(intent)?.resolveUri(this, allowFdFallback = false)
    }

  private fun extractSharedTextUri(intent: Intent): Uri? =
    intent
      .getStringExtra(Intent.EXTRA_TEXT)
      ?.let(SharedUrlExtractor::normalizeInput)
      ?.takeIf(String::isNotBlank)
      ?.toUri()
      ?.takeIf { uri -> uri.isHierarchical && !uri.isRelative }

  /**
   * Extracts and resolves the file name from the intent.
   *
   * @param intent The intent containing the file URI
   * @return The display name of the file, or empty string if not found
   */
  private fun getFileName(intent: Intent): String {
    // First check if a custom title/filename was provided via intent extras
    intent.getStringExtra("title")?.let { return it }
    intent.getStringExtra("filename")?.let { return it }

    val uri = extractUriFromIntent(intent) ?: return ""

    // Try content resolver first for content:// URIs
    getDisplayNameFromUri(uri)?.let { return it }

    // Extract filename from URL/URI
    return extractFileNameFromUri(uri)
  }

  /**
   * Extracts filename from URI, handling URL encoding and network URLs properly.
   * For network streams, returns a temporary name that will be updated async via HTTP headers.
   *
   * @param uri The URI to extract filename from
   * @return The extracted filename
   */
  private fun extractFileNameFromUri(uri: Uri): String {
    // For HTTP/HTTPS URLs, extract from path (will be updated async via HTTP headers)
    if (HttpUtils.isNetworkStream(uri)) {
      // Get the last path segment and decode URL encoding
      val path = uri.path ?: return uri.host ?: "Network Stream"
      val lastSegment = path.substringAfterLast("/")

      if (lastSegment.isNotBlank()) {
        // Decode URL encoding (e.g., %20 -> space)
        return try {
          java.net.URLDecoder
            .decode(lastSegment, "UTF-8")
            .substringBefore("?") // Remove query parameters
            .substringBefore("#") // Remove fragments (only for network streams)
            .takeIf { it.isNotBlank() } ?: uri.host ?: "Network Stream"
        } catch (e: Exception) {
          lastSegment
            .substringBefore("?")
            .substringBefore("#")
        }
      }

      // If no filename in path, use hostname
      return uri.host ?: "Network Stream"
    }

    // For file:// and content:// URIs - preserve # characters as they're part of the filename
    val lastSegment = uri.lastPathSegment?.substringAfterLast("/") ?: uri.path ?: "Unknown Video"

    // For local files, only decode URL encoding but preserve # characters
    return try {
      java.net.URLDecoder.decode(lastSegment, "UTF-8")
    } catch (e: Exception) {
      lastSegment
    }
  }

  private fun getPlaylistItemByIndex(index: Int): PlaylistItemEntity? = playlistItems.getOrNull(index)

  private fun getPlaylistItemByUri(uri: Uri): PlaylistItemEntity? {
    val currentItem = getPlaylistItemByIndex(playlistIndex)
    if (currentItem != null && isSameUriOrLocalPath(currentItem.filePath, uri)) {
      return currentItem
    }
    return playlistItems.firstOrNull { isSameUriOrLocalPath(it.filePath, uri) }
  }

  private fun isSameUriOrLocalPath(
    filePath: String,
    uri: Uri,
  ): Boolean {
    if (filePath == uri.toString()) return true
    val path1 =
      if (filePath.startsWith("content://") || filePath.startsWith("file://")) {
        Uri.parse(filePath).extractLocalPath()
      } else {
        filePath
      }
    val path2 =
      if (uri.scheme == "content" || uri.scheme == "file") {
        uri.extractLocalPath()
      } else {
        uri.toString()
      }
    return path1 != null && path2 != null && path1 == path2
  }

  private fun getEffectiveUserAgent(item: PlaylistItemEntity?): String? =
    item?.userAgent?.takeIf { it.isNotBlank() }
      ?: playlistEntity?.userAgent?.takeIf { it.isNotBlank() }

  private fun buildPlaybackHeaders(
    uri: Uri?,
    vararg sources: Map<String, String>,
  ): Map<String, String> {
    if (!HttpUtils.isNetworkStream(uri)) return emptyMap()
    var headers = PlaybackSession.resolveHttpHeaders(uri.toString(), *sources)
    headers = PlaybackHttpHeaders.withDefault(headers, "Referer", HttpUtils.extractRefererDomain(uri))
    headers = PlaybackHttpHeaders.withDefault(headers, "User-Agent", NetworkUserAgent.resolve(this))
    return headers
  }

  /** Keep queue metadata explicit; resolve config defaults and inferred headers at request time. */
  private fun buildMediaHeaders(
    uri: Uri?,
    vararg sources: Map<String, String>,
  ): Map<String, String> = if (HttpUtils.isNetworkStream(uri)) PlaybackHttpHeaders.merge(*sources) else emptyMap()

  private fun applyHttpHeaders(headers: Map<String, String>) {
    PlaybackSession.setPropertyString("user-agent", PlaybackHttpHeaders.userAgent(headers).orEmpty())
    PlaybackSession.setPropertyString("http-header-fields", PlaybackHttpHeaders.toMpvHeaderFields(headers))

    if (headers.isNotEmpty()) {
      Log.d(TAG, "Applied HTTP headers (ua=${PlaybackHttpHeaders.userAgent(headers) != null}, count=${headers.size})")
    }
  }

  private fun getPreferredCurrentTitle(): String =
    PlaybackSession.queue.value.currentItem?.title?.takeIf {
      PlaybackSession.queue.value.isExplicitQueue && it.isNotBlank()
    }
      ?: getPlaylistItemByIndex(playlistIndex)?.fileName?.takeIf { it.isNotBlank() }
      ?: networkPlaylistTitles.getOrNull(playlistIndex)?.takeIf { it.isNotBlank() }
      ?: fileName

  private fun shouldForceCurrentMediaTitle(): Boolean =
    getPlaylistItemByIndex(playlistIndex)?.fileName?.isNotBlank() == true ||
      getExplicitIntentTitle() != null ||
      (!isCurrentStreamM3U() && !HttpUtils.shouldPreferResolvedMediaTitle(extractUriFromIntent(intent), fileName))

  private fun getExplicitIntentTitle(): String? =
    intent.getStringExtra("title")?.takeIf { !HttpUtils.isLikelyJunkTitle(it) }
      ?: intent.getStringExtra("filename")?.takeIf { !HttpUtils.isLikelyJunkTitle(it) }

  /**
   * Plays a playlist item by index.
   *
   * @param index The index of the playlist item to play
   */
  override fun playQueueItem(index: Int) {
    if (index in playlist.indices) {
      loadPlaylistItem(index)
    }
  }

  override fun reloadCurrentYtdlFormat(format: String): Boolean {
    if (MpvConfigOverridePolicy.isOwnedByMpvConf("ytdl-format")) return false
    return reloadCurrentYtdlPlayback(format)
  }

  override fun reloadCurrentYtdlSubtitles(): Boolean {
    // Cookie import must retry YouTube even when mpv.conf owns the yt-dlp option group.
    return reloadCurrentYtdlPlayback()
  }

  private fun reloadCurrentYtdlPlayback(format: String? = null): Boolean {
    val session = PlaybackSession.state.value
    val item = session.currentItem ?: return false
    if (session.phase !in setOf(PlaybackPhase.READY, PlaybackPhase.BACKGROUND) ||
      sequenceOf(item.originalUri, item.playableUri).none(YtdlpManager::requiresYtdlp)
    ) {
      return false
    }
    val selectedFormat = format ?: PlaybackSession.getPropertyString("ytdl-format")

    val duration =
      PlaybackSession.getPropertyDouble("duration")
    val position =
      if (duration != null && duration > 0.0) {
        PlaybackSession.getPropertyDouble("time-pos")
      } else {
        null
      }
    val restoreOverride =
      PlaybackPositionRestoreOverride(
        positionSeconds = position,
        paused = PlaybackSession.getPropertyBoolean("pause") ?: session.paused,
      )

    if (!beginMediaRequest()) return false
    val requestGeneration = mediaRequestGeneration
    mediaLoadJob?.cancel()
    cancelPlaybackLoadRecovery()
    isReady = false
    playWhenFileLoaded = true
    viewModel.onVideoLoadStarted()
    mediaLoadJob =
      lifecycleScope.launch(mediaLoadDispatcher) {
        try {
          issuePlaybackLoad(
            item = item,
            attempt = 0,
            requestGeneration = requestGeneration,
            legacyMediaIdentifier = legacyMediaIdentifier,
            ytdlFormat = selectedFormat,
            positionRestoreOverride = restoreOverride,
          )
        } catch (cancellation: CancellationException) {
          throw cancellation
        } catch (error: Exception) {
          Log.e(TAG, "Unable to reload yt-dlp playback options", error)
          withContext(Dispatchers.Main) {
            if (!isCurrentMediaRequest(requestGeneration)) return@withContext
            playWhenFileLoaded = false
            isReady = PlaybackSession.state.value.phase in setOf(PlaybackPhase.READY, PlaybackPhase.BACKGROUND)
            viewModel.onVideoLoadCompleted()
            viewModel.showToast(getString(R.string.toast_playback_load_failed))
          }
        }
      }
    return true
  }

  /**
   * Extracts the URI from the intent based on intent type.
   *
   * @param intent The intent to extract URI from
   * @return The extracted URI, or null if not found
   */
  private fun extractUriFromIntent(intent: Intent): Uri? {
    val streamUri =
      if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
        intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
      } else {
        @Suppress("DEPRECATION")
        intent.getParcelableExtra(Intent.EXTRA_STREAM)
      }

    return intent.data ?: streamUri ?: extractSharedTextUri(intent) ?: intent.getStringExtra("uri")?.toUri()
  }

  /**
   * Queries the content resolver to get the display name for a URI.
   *
   * @param uri The URI to query
   * @return The display name, or null if not found
   */
  private fun getDisplayNameFromUri(uri: Uri): String? =
    runCatching {
      contentResolver
        .query(
          uri,
          arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
          null,
          null,
          null,
        )?.use { cursor ->
          if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.onFailure { e ->
      Log.e(TAG, "Error getting display name from URI", e)
    }.getOrNull()

  /**
   * Converts the intent URI to a playable URI string for MPV.
   *
   * @param intent The intent containing the file URI
   * @return A playable URI string, or null if unable to resolve
   */
  private fun getPlayableUri(intent: Intent): String? {
    extractUriFromIntent(intent)
      ?.toString()
      ?.takeIf { source -> isTorrentSource(source, intent.type) }
      ?.let { return it }

    val uri = parsePathFromIntent(intent)
    if (uri == null) {
      Log.e(TAG, "Unable to resolve playable media URI: ${extractUriFromIntent(intent)}")
      viewModel.onVideoLoadCompleted()
      viewModel.showToast(getString(R.string.toast_playback_load_failed))
      return null
    }
    return if (uri.startsWith("content://")) {
      // Preserve a reusable queue URI; never store a one-shot file descriptor.
      uri.toUri().openContentFd(this, allowFdFallback = false) ?: uri
    } else {
      uri
    }
  }

  /**
   * Handles device configuration changes.
   *
   * @param newConfig The new configuration
   */
  override fun onConfigurationChanged(newConfig: Configuration) {
    super.onConfigurationChanged(newConfig)
    if (!mpvInitialized) return
    applySystemBarsForPlayback()
    updateOrientationForWindow()
    viewModel.onOrientationChanged()
    if (isReady) {
      handleConfigurationChange()
    }
  }

  override fun onMultiWindowModeChanged(
    isInMultiWindowMode: Boolean,
    newConfig: Configuration,
  ) {
    super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
    if (!mpvInitialized) return
    updateOrientationForWindow()
  }

  /**
   * Handles configuration changes by updating video aspect ratio.
   */
  private fun handleConfigurationChange() {
    if (!isInPictureInPictureMode) {
      // Configuration changes don't affect aspect ratio
    } else {
      viewModel.hideControls()
    }
  }

  // ==================== MPV Event Observers ====================

  /**
   * Observer callback for MPV property changes (Long values).
   * Handles video width and height changes.
   *
   * @param property The property name that changed
   * @param value The new Long value
   */
  @Suppress("UnusedParameter")
  internal fun onObserverEvent(
    property: String,
    value: Long,
  ) {
    when (property) {
      "video-params/w",
      "video-params/h",
      -> {
        // Safety check: don't access MPV during cleanup
        if (!mpvInitialized || player.isExiting || isFinishing) return
        scheduleVideoParamRefresh(reloadShaders = true)
      }
    }
  }

  /**
   * Observer callback for MPV property changes (Boolean values).
   * Handles pause state and end-of-file events.
   *
   * @param property The property name that changed
   * @param value The new Boolean value
   */
  internal fun onObserverEvent(
    property: String,
    value: Boolean,
  ) {
    when (property) {
      "pause" -> {
        handlePauseStateChange(value)
      }
      "eof-reached" -> handleEndOfFile(value)
    }
  }

  /**
   * Handles pause state changes: the screen-on flag, picture-in-picture actions and Jellyfin.
   * The playback service's MediaSession and notification follow the pause property themselves.
   *
   * @param isPaused true if playback is paused, false if playing
   */
  private fun handlePauseStateChange(isPaused: Boolean) {
    if (!isPaused) ensureAudioFocusWhilePlaying()
    updateKeepScreenOn(isPaused)
    runCatching {
      if (isInPictureInPictureMode) {
        pipHelper.updatePictureInPictureParams()
      }
    }.onFailure { /* Silently ignore PiP update failures */ }

    jellyfinSessionReporter?.let { reporter ->
      val currentPosMs = readMpvIntSeconds("time-pos", viewModel.pos ?: 0).toLong() * 1000L
      reporter.reportPlaybackProgress(
        positionMs = currentPosMs,
        isPaused = isPaused,
        eventName = if (isPaused) "Pause" else "Unpause",
      )
    }
  }

  /**
   * Handles end-of-file event by playing next in playlist if available, otherwise finishing activity if configured.
   *
   * @param isEof true if end of file reached
   */
  private fun handleEndOfFile(isEof: Boolean) {
    if (!isEof) {
      eofAdvanceJob?.cancel()
      eofAdvanceJob = null
      isAdvancingAtEof = false
      return
    }
    if (isAdvancingAtEof) return
    // Enabling background playback while watching does not transfer EOF ownership to the service.
    if (!MediaPlaybackService.activityForeground) return
    // The ViewModel copy of time-pos lags a seek that lands straight on EOF; eof-reached will not
    // fire again, so also read the session value mpv's event thread has already published.
    val durationSecs = viewModel.duration ?: 0
    val positionSecs = maxOf(viewModel.pos ?: 0, PlaybackSession.propInt["time-pos"].value ?: 0)
    if (!PlaybackSession.isAtFileEnd(durationSecs.toDouble(), positionSecs.toDouble())) return
    if (fileName.isNotBlank()) saveVideoPlaybackState(fileName, immediate = true)

    if (PlaybackSession.handleSleepTimerEndOfSong(PlaybackSession.state.value.generation)) return
    val isAudiobook =
      PlaybackSession.state.value.currentItem
        ?.audiobook != null
    if (AudiobookPlayback.handleEndOfFile()) return
    val repeatMode = if (isAudiobook) RepeatMode.OFF else PlaybackSession.queue.value.repeatMode
    if (repeatMode == RepeatMode.ONE) {
      restartCurrentAtEof()
      return
    }

    val isAudio = viewModel.isAudioOnly.value || isKnownAudioLaunch(intent) || isCurrentMediaKnownAudio()
    val autoplay =
      isAudiobook ||
        if (isAudio) playerPreferences.autoplayNextAudio.get() else playerPreferences.autoplayNextVideo.get()
    val repeatAll = repeatMode == RepeatMode.ALL

    if (playlist.size > 1 || PlaybackSession.queue.value.isExplicitQueue) {
      val hasNext = PlaybackSession.hasNext()
      if ((autoplay && hasNext) || repeatAll) {
        isAdvancingAtEof = true
        playNextQueueItem()
      } else {
        finishAtEofIfRequested()
      }
      return
    }

    if (autoplay || repeatAll) {
      val path = parsePathFromIntent(intent)
      if (path != null) {
        val requestGeneration = mediaRequestGeneration
        val playbackGeneration = PlaybackSession.state.value.generation
        isAdvancingAtEof = true
        eofAdvanceJob =
          lifecycleScope.launch(Dispatchers.IO) {
            generatePlaylistFromFolderInternal(path, requestGeneration)
            withContext(Dispatchers.Main) {
              if (!isCurrentMediaRequest(requestGeneration) ||
                !PlaybackSession.isCurrentGeneration(playbackGeneration)
              ) {
                return@withContext
              }
              val hasNext = PlaybackSession.hasNext()
              when {
                (autoplay && hasNext) || (repeatAll && playlist.isNotEmpty()) -> playNextQueueItem()
                repeatAll -> restartCurrentAtEof()
                else -> finishAtEofIfRequested()
              }
            }
          }
        return
      }
    }

    if (repeatAll) restartCurrentAtEof() else finishAtEofIfRequested()
  }

  private fun restartCurrentAtEof() {
    isAdvancingAtEof = false
    PlaybackSession.command("seek", "0", "absolute")
    viewModel.unpause()
  }

  private fun finishAtEofIfRequested() {
    isAdvancingAtEof = false
    if (playerPreferences.closeAfterReachingEndOfVideo.get()) {
      finishAndRemoveTask()
    }
  }

  /**
   * Observer callback for MPV property changes (String values).
   * Handles Lua script invocations.
   *
   * @param property The property name that changed
   * @param value The new String value
   */
  internal fun onObserverEvent(
    property: String,
    value: String,
  ) {
    when (property) {
      "sub-text" -> {
        if (isSecondarySubtitleActive()) {
          val primaryPosition = subtitlesPreferences.subPos.get()
          applySubtitlePositions(primaryPosition)
        }
      }
      else -> {
        when (property.substringBeforeLast("/")) {
          "user-data/mpvrx" -> viewModel.handleLuaInvocation(property, value)
        }
      }
    }
  }

  /**
   * Observer callback for MPV property changes (MPVNode values).
   *
   * This method is called when an MPV property (with MPVNode value) changes.
   * Extend this method to handle properties as needed.
   *
   * @param property The property name that changed
   * @param value The new MPVNode value
   */
  @Suppress("UnusedParameter")
  internal fun onObserverEvent(
    property: String,
    value: MPVNode,
  ) {
    // Currently no MPVNode properties are handled
  }

  /**
   * Observer callback for MPV property changes (Double values).
   *
   * This method is called when an MPV property (with Double value) changes.
   * Extend this method to handle properties as needed.
   *
   * @param property The property name that changed
   * @param value The new Double value
   */
  @Suppress("UnusedParameter")
  internal fun onObserverEvent(
    property: String,
    value: Double,
  ) {
    // Handle Double properties
    when (property) {
      "video-params/aspect" -> {
        // Safety check: don't access MPV during cleanup
        if (!mpvInitialized || player.isExiting || isFinishing) return
        scheduleVideoParamRefresh(reloadShaders = false)
      }
      "container-fps" -> {
        if (!mpvInitialized || player.isExiting || isFinishing) return
        // MPVView owns display-rate negotiation so a Surface callback and the property event cannot
        // submit the same frame-rate request twice.
        player.updateFrameRate(value)
      }
    }
  }

  @Synchronized
  private fun scheduleVideoParamRefresh(reloadShaders: Boolean) {
    pendingVideoParamRefreshRequiresShaderReload =
      pendingVideoParamRefreshRequiresShaderReload ||
      reloadShaders

    videoParamRefreshJob?.cancel()
    videoParamRefreshJob =
      lifecycleScope.launch {
        delay(100)
        if (!mpvInitialized || player.isExiting || isFinishing) return@launch

        val aspect =
          withContext(playbackRenderDispatcher) {
            player.getVideoOutAspect()
          }
        Log.d(TAG, "Coalesced video params refresh, aspect: $aspect")
        PlayerOrientationPolicy.rememberVideoAspect(
          PlaybackSession.state.value.currentItem
            ?.stableId,
          aspect,
        )
        pipHelper.updatePictureInPictureParams()

        setOrientation(aspect)

        if (pendingVideoParamRefreshRequiresShaderReload) {
          pendingVideoParamRefreshRequiresShaderReload = false
          withContext(playbackRenderDispatcher) {
            player.applyAnime4KShaders()
            viewModel.restartHdrScreenOutputAndAmbientIfActive()
          }
        }
      }
  }

  /**
   * Observer callback for MPV property changes (no value parameter).
   * Handles properties with no value parameter.
   *
   * @param property The property name that changed
   */
  internal fun onObserverEvent(property: String) {
    // Currently no properties use this signature
  }

  /**
   * Handles MPV core events such as file loaded and playback restart.
   *
   * Called by the player when critical playback events occur.
   *
   * @param eventId The MPV event ID
   */
  internal fun event(eventId: Int) {
    when (eventId) {
      MPVLib.MpvEvent.MPV_EVENT_SHUTDOWN -> {
        if (scriptRuntimeRestartPending || isFinishing || isDestroyed || !beginMediaRequest()) return
        mediaLoadJob?.cancel()
        cancelPlaybackLoadRecovery()
        isReady = false
        playWhenFileLoaded = false
        mpvInitialized = false
        player.isExiting = true
        player.onSurfaceReady = null
        player.releaseSurface()
        viewModel.onMpvCoreStopping()
        coreRecoveryPending = true
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) restartAfterCoreShutdown()
      }
      MPVLib.MpvEvent.MPV_EVENT_FILE_LOADED -> {
        youtubeAuthenticationRecovery = null
        val loadGeneration = PlaybackSession.state.value.activeGeneration
        if (!PlaybackSession.isCurrentGeneration(loadGeneration)) return
        val recovery = pendingMediaLoadRecovery
        if (recovery?.generation == loadGeneration) cancelPlaybackLoadRecovery()
        eofAdvanceJob?.cancel()
        eofAdvanceJob = null
        isAdvancingAtEof = false
        isReady = true
        if (playWhenFileLoaded) {
          playWhenFileLoaded = false
        }
        viewModel.onVideoLoadCompleted()
        // The renderer and GPU support are only known once a file has started.
        viewModel.motionInterpolation.refresh()
        handleFileLoaded(loadGeneration)
        scheduleDeferredUserMpvAssetRefresh()
        bindPlaybackService()
      }

      MPVLib.MpvEvent.MPV_EVENT_PLAYBACK_RESTART -> {
        if (PlaybackSession.state.value.phase !in setOf(PlaybackPhase.READY, PlaybackPhase.BACKGROUND)) return
        isAdvancingAtEof = false
        player.isExiting = false
        if (!isReady) {
          isReady = true
        }
      }

      MPVLib.MpvEvent.MPV_EVENT_END_FILE -> {
        val recovery = pendingMediaLoadRecovery ?: return
        val session = PlaybackSession.state.value
        if (session.generation == recovery.generation && session.phase == PlaybackPhase.ERROR) {
          // Some playlist/redirect paths emit END_FILE immediately before a new START_FILE for the
          // same app-level request. Give that ordered native transition a brief chance to continue;
          // only a generation that remains in ERROR is retried.
          playbackLoadWatchdogJob?.cancel()
          playbackLoadWatchdogJob =
            lifecycleScope.launch {
              delay(PLAYBACK_LOAD_ERROR_SETTLE_MS)
              val latest = PlaybackSession.state.value
              if (pendingMediaLoadRecovery != recovery || latest.generation != recovery.generation) {
                return@launch
              }
              when (latest.phase) {
                PlaybackPhase.ERROR -> retryOrFinishPlaybackLoad(recovery, latest.error)
                PlaybackPhase.READY,
                PlaybackPhase.BACKGROUND,
                -> cancelPlaybackLoadRecovery()
                else -> armPlaybackLoadRecovery(recovery)
              }
            }
        }
      }
    }
  }

  /** Adopt native-confirmed metadata even while the Activity's visible queue observer is stopped. */
  private fun syncLoadedPlaybackItem(loadGeneration: Long): PlaybackItem? {
    val session = PlaybackSession.state.value
    val item = session.currentItem ?: return null
    if (session.generation != loadGeneration || session.activeGeneration != loadGeneration) return null

    // The service can advance while the STARTED-only queue collector is suspended. FILE_LOADED
    // must adopt the confirmed session item before looking up any saved position or track state.
    val itemChanged = mediaIdentifier != item.stableId
    if (itemChanged || fileName.isBlank()) {
      fileName =
        item.title?.takeIf { it.isNotBlank() }
          ?: getFileNameFromUri(Uri.parse(item.originalUri)).ifBlank { "Unknown Video" }
    }
    if (itemChanged) {
      legacyMediaIdentifier = item.networkSource?.let { source ->
        "network_${source.connectionId}_${source.relativePath.hashCode()}"
      } ?: if (isRemotePlaybackUri(Uri.parse(item.originalUri))) {
        "${fileName}_${item.originalUri.hashCode()}"
      } else {
        PlaybackIdentity.forUri(item.originalUri)
      }
    }
    mediaIdentifier = item.stableId
    currentPlayableUri = item.playableUri
    val queue = PlaybackSession.queue.value
    syncPlaylistFromSession(queue)
    if (queue.currentItem?.queueEntryId == item.queueEntryId) playlistIndex = queue.currentIndex
    return item
  }

  /** Restore settings and metadata for the file confirmed by this generation's FILE_LOADED. */
  private fun handleFileLoaded(loadGeneration: Long) {
    val loadedPlaybackItem = syncLoadedPlaybackItem(loadGeneration) ?: return
    subtitleAutoloadJob?.cancel()
    val positionRestoreOverride = PlaybackSession.positionRestoreOverride(loadGeneration)
    val initialPositionApplied = PlaybackSession.wasInitialPositionApplied(loadGeneration)
    if (!initialPositionApplied) {
      positionRestoreOverride?.positionSeconds?.let { seconds ->
        PlaybackSession.setPropertyDouble("time-pos", seconds.coerceAtLeast(0.0))
      }
    }
    if (serviceBound || mediaPlaybackService != null) {
      syncBackgroundPlaybackService(updateThumbnail = true)
    }

    val currentUri = Uri.parse(loadedPlaybackItem.originalUri)
    val loadedFileName = fileName
    val loadedMediaIdentifier = loadedPlaybackItem.stableId
    val loadedLegacyIdentifier = legacyMediaIdentifier
    val loadedIntent =
      Intent(intent).apply {
        setDataAndType(currentUri, loadedPlaybackItem.mimeType)
      }
    val loadedPlaylistIndex = playlistIndex
    val loadedPlaylist = playlist.toList()
    if (loadedMediaIdentifier.isNotBlank()) {
      // MPV has confirmed that the incoming file is active, so subsequent lifecycle saves must
      // target it even while its database-backed resume position is still being restored.
      activeSaveMediaIdentifier = loadedMediaIdentifier
    }
    viewModel.calculateVideoHash(currentUri)

    reportJellyfinStop()
    // Only a remote server can hold a playback session. A local file has no token, no host and no
    // reachable Emby/Jellyfin endpoint, so building a reporter for it is dead work on this path.
    currentUri.takeIf { HttpUtils.isNetworkStream(it) }?.toString()?.let { url ->
      val tokenFromHeader =
        networkPlaylistHeaders.getOrNull(playlistIndex)?.get("X-Emby-Token")
          ?: intent.getStringArrayExtra("headers")?.let { PlaybackHttpHeaders.fromFlatPairs(it)["X-Emby-Token"] }
      jellyfinSessionReporter =
        JellyfinSessionReporter.create(
          url = url,
          httpClient = networkHttpClient,
          fallbackToken = tokenFromHeader,
        )
      val initialPosMs = readMpvIntSeconds("time-pos", viewModel.pos ?: 0).toLong() * 1000L
      jellyfinSessionReporter?.reportPlaybackStart(initialPosMs)
      startJellyfinProgressLoop()
    }

    // Reset AB loop values when video changes
    viewModel.clearABLoop()

    // Drop the old ambient shader file, but keep the user's ambient preference/style.
    viewModel.prepareAmbientForNewVideo()
    viewModel.preparePostProcessingForNewVideo()

    setIntentExtras(intent.extras)

    // Save to recently played when video actually loads and plays
    lifecycleScope.launch(Dispatchers.IO) {
      if (!PlaybackSession.isCurrentGeneration(loadGeneration)) return@launch
      if (loadedPlaylist.isNotEmpty()) {
        // For playlist items, save using the current URI
        // All items are loaded, so playlistIndex is the direct index
        if (loadedPlaylistIndex in loadedPlaylist.indices) {
          saveRecentlyPlayedForUri(loadedPlaylist[loadedPlaylistIndex], loadedFileName)
        } else {
          Log.w(
            TAG,
            "Cannot save recently played: invalid playlist index $loadedPlaylistIndex (playlist size: ${loadedPlaylist.size})",
          )
        }
      } else {
        // For non-playlist videos, use the original saveRecentlyPlayed
        saveRecentlyPlayed()
      }
    }

    // Video mode waits for geometry; every other preference is known now. Either way, re-apply once
    // the track list settles — audio track info only arrives after FILE_LOADED, so without this an
    // album-art video would be treated as a video. One deferred pass covers both reasons, and
    // setOrientation is a no-op when it would not change anything.
    if (playerPreferences.orientation.get() != PlayerOrientation.Video) {
      setOrientation()
    }
    lifecycleScope.launch {
      delay(100)
      if (PlaybackSession.isCurrentGeneration(loadGeneration) && mpvInitialized && !player.isExiting && !isFinishing) {
        setOrientation()
      }
    }

    applySubtitlePreferences()
    applyVideoFilterPreferences()
    viewModel.restoreSavedVideoAspect(showUpdate = false)

    if (shouldForceCurrentMediaTitle()) {
      val preferredTitle = getPreferredCurrentTitle()
      PlaybackSession.setPropertyString("force-media-title", preferredTitle)
      viewModel.setMediaTitle(preferredTitle)
    }

    lifecycleScope.launch {
      withContext(playbackRenderDispatcher) {
        if (!PlaybackSession.isCurrentGeneration(loadGeneration)) return@withContext
        player.applyAnime4KShaders()
        viewModel.restartHdrScreenOutputAndAmbientIfActive()
      }
    }

    if (
      subtitlesPreferences.autoEnableSubtitles.get() &&
      subtitlesPreferences.autoloadMatchingSubtitles.get()
    ) {
      subtitleAutoloadJob =
        lifecycleScope.launch(Dispatchers.IO) {
          if (!PlaybackSession.isCurrentGeneration(loadGeneration)) return@launch
          // For network files played via proxy (SMB/WebDAV/FTP), use the original network file path
          val networkFilePath = loadedPlaybackItem.networkSource?.relativePath
          val networkConnectionId = loadedPlaybackItem.networkSource?.connectionId ?: -1L

          if (networkFilePath != null && networkConnectionId != -1L) {
            // Pass network file path and connection ID for subtitle discovery
            SubtitleOps.autoloadSubtitles(
              videoFilePath = networkFilePath,
              videoFileName = loadedFileName,
              networkConnectionId = networkConnectionId,
              expectedGeneration = loadGeneration,
              selectFirst = false,
            )
          } else {
            // Regular file or direct network stream
            // The launch intent can still refer to the first episode after next/previous. Use
            // the item that actually loaded, and keep all URI/provider work off the UI thread.
            val filePath =
              loadedPlaybackItem.playableUri.let { path ->
                if (path.startsWith(
                    '/',
                  )
                ) {
                  path
                } else {
                  Uri.parse(path).resolveUri(this@PlayerActivity, allowFdFallback = false)
                }
              } ?: parsePathFromIntent(loadedIntent)
            if (filePath != null) {
              SubtitleOps.autoloadSubtitles(
                videoFilePath = filePath,
                videoFileName = loadedFileName,
                expectedGeneration = loadGeneration,
                selectFirst = false,
              )
            }
          }
        }
    }

    val autoloadJob = subtitleAutoloadJob
    lifecycleScope.launch(Dispatchers.IO) {
      val restored =
        try {
          loadVideoPlaybackState(
            identifier = loadedMediaIdentifier,
            legacyIdentifier = loadedLegacyIdentifier,
            loadGeneration = loadGeneration,
            positionRestoreOverride = positionRestoreOverride,
            initialPositionApplied = initialPositionApplied,
          )
        } finally {
          // Directory discovery must not hold the initial resume seek or paused-state restoration.
          PlaybackSession.completePositionRestore(loadGeneration)
          if (PlaybackSession.isCurrentGeneration(loadGeneration)) {
            val restoredPosMs = readMpvIntSeconds("time-pos", viewModel.pos ?: 0).toLong() * 1000L
            if (restoredPosMs > 0) {
              jellyfinSessionReporter?.reportPlaybackProgress(
                positionMs = restoredPosMs,
                isPaused = viewModel.paused ?: false,
                eventName = "TimeUpdate",
              )
            }
          }
        }
      if (!PlaybackSession.isCurrentGeneration(loadGeneration)) return@launch
      withContext(Dispatchers.Main) {
        if (!PlaybackSession.isCurrentGeneration(loadGeneration)) return@withContext
        if (!restored.hasState) viewModel.setVideoZoom(playerPreferences.defaultVideoZoom.get())
        applyVideoTransform()
      }
      if (!PlaybackSession.isCurrentGeneration(loadGeneration)) return@launch
      // Companion audio is looked up after the unpause: probing ~80 candidate filenames used to hold
      // every new video paused, and its audio-add is only accepted once the session is READY.
      try {
        ExternalAudioDiscovery.autoload(this@PlayerActivity, loadGeneration)
      } catch (error: CancellationException) {
        throw error
      } catch (error: Exception) {
        Log.e(TAG, "Companion audio discovery failed", error)
      }
      autoloadJob?.join()
      if (!PlaybackSession.isCurrentGeneration(loadGeneration)) return@launch
      trackSelector.onFileLoaded(
        hasState = restored.hasSavedTracks,
        expectedGeneration = loadGeneration,
        savedSubtitlesOff = restored.subtitlesOff,
        audioAlreadyDecided =
          restored.audioDecidedByRestore ||
            ManualAudioSelectionTracker.hasMarkForGeneration(loadedMediaIdentifier, loadGeneration),
      )
    }

    syncBackgroundPlaybackService(updateThumbnail = true)

    // Asynchronously fetch better filename from HTTP headers for network streams
    fetchNetworkStreamTitle(loadGeneration, loadedIntent, loadedFileName)
  }

  /**
   * Fetches a better title from HTTP headers for network streams asynchronously.
   * Updates the title in UI, MPV, and media session if a better name is found.
   */
  private fun fetchNetworkStreamTitle(
    loadGeneration: Long,
    sourceIntent: Intent,
    originalFileName: String,
  ) {
    lifecycleScope.launch(Dispatchers.IO) {
      try {
        if (!PlaybackSession.isCurrentGeneration(loadGeneration)) return@launch
        val uri = extractUriFromIntent(sourceIntent)
        if (uri == null || !HttpUtils.isNetworkStream(uri)) {
          return@launch
        }

        // Skip fetching for m3u/m3u8 streams - let MPV provide the title
        if (isCurrentStreamM3U()) {
          Log.d(TAG, "Skipping title fetch for m3u/m3u8 stream: $uri")
          return@launch
        }

        // Skip fetching if title was provided in intent extras (e.g. from Jellyfin or other external launchers)
        // This prevents overwriting the correct title with a generic filename from the URL (like "stream")
        if (sourceIntent.hasExtra("title") || sourceIntent.hasExtra("filename")) {
          Log.d(TAG, "Skipping title fetch because title was explicitly provided in intent")
          return@launch
        }

        // Skip fetching for local proxy URLs (SMB/WebDAV/FTP files)
        // These already have correct filename from intent extras
        val host = uri.host?.lowercase()
        if (host == "127.0.0.1" || host == "localhost" || host == "0.0.0.0") {
          Log.d(TAG, "Skipping title fetch for local proxy URL: $uri")
          return@launch
        }

        val url = uri.toString()
        Log.d(TAG, "Fetching title from network stream: $url")

        val betterFilename = HttpUtils.extractFilenameFromUrl(url)
        if (betterFilename != null &&
          betterFilename.isNotBlank() &&
          betterFilename != originalFileName &&
          betterFilename != uri.host &&
          betterFilename != "Network Stream" &&
          !HttpUtils.isLikelyJunkTitle(betterFilename)
        ) {
          Log.d(TAG, "Found better filename from HTTP headers: $betterFilename")

          if (!PlaybackSession.isCurrentGeneration(loadGeneration)) return@launch
          fileName = betterFilename

          // DO NOT update mediaIdentifier - keep the original identifier for playback state consistency
          // The URI hash in mediaIdentifier ensures position is saved/loaded correctly even if filename changes

          // Update MPV title
          withContext(Dispatchers.Main) {
            if (!PlaybackSession.isCurrentGeneration(loadGeneration)) return@withContext
            PlaybackSession.setPropertyString("force-media-title", betterFilename)
            viewModel.setMediaTitle(betterFilename)

            // Update media session
            syncBackgroundPlaybackService(updateThumbnail = true)
          }

          // Update recently played with the parsed video title, duration, and file size
          val filePath =
            filePathForUri(uri)

          // Get duration and file size from MPV on Main thread
          var updatedDuration = 0L
          var updatedFileSize = 0L
          var updatedWidth = 0
          var updatedHeight = 0
          withContext(Dispatchers.Main) {
            if (!PlaybackSession.isCurrentGeneration(loadGeneration)) return@withContext
            updatedDuration =
              runCatching {
                (PlaybackSession.getPropertyDouble("duration") ?: 0.0).times(1000).toLong()
              }.getOrDefault(0L)

            updatedFileSize =
              runCatching {
                PlaybackSession.getPropertyDouble("file-size")?.toLong()
                  ?: PlaybackSession.getPropertyDouble("stream-end")?.toLong()
                  ?: 0L
              }.getOrDefault(0L)

            updatedWidth =
              runCatching {
                PlaybackSession.getPropertyInt("width") ?: PlaybackSession.getPropertyInt("video-params/w") ?: 0
              }.getOrDefault(0)

            updatedHeight =
              runCatching {
                PlaybackSession.getPropertyInt("height") ?: PlaybackSession.getPropertyInt("video-params/h") ?: 0
              }.getOrDefault(0)
          }

          // Update metadata without thumbnail
          if (!PlaybackSession.isCurrentGeneration(loadGeneration)) return@launch
          runCatching {
            RecentlyPlayedOps.updateVideoMetadata(
              filePath,
              betterFilename,
              updatedDuration,
              updatedFileSize,
              updatedWidth,
              updatedHeight,
            )
            Log.d(
              TAG,
              "Updated recently played metadata for current network item",
            )
          }.onFailure { e ->
            Log.e(TAG, "Error updating video metadata in recently played", e)
          }

          if (!isJellyfinLaunchSource(sourceIntent)) {
            val _ =
              runCatching {
                networkStreamEntryRepository.saveNormalEntry(
                  canonicalSourceUri = url,
                  fileName = betterFilename,
                )
              }
          }
        }
      } catch (e: Exception) {
        Log.e(TAG, "Error fetching network stream title", e)
      }
    }
  }

  /**
   * Applies all saved subtitle preferences when a file is loaded.
   * This ensures subtitle customizations (font, colors, position, etc.) persist across videos.
   */
  private fun applySubtitlePreferences() {
    val font = resolveSubtitleFontFamily(subtitlesPreferences)
    val fontSize = subtitlesPreferences.fontSize.get()
    val bold = subtitlesPreferences.bold.get()
    val italic = subtitlesPreferences.italic.get()
    val justify = subtitlesPreferences.justification.get().value
    val borderStyle = subtitlesPreferences.borderStyle.get().value
    val borderSize = subtitlesPreferences.borderSize.get()
    val shadowOffset = subtitlesPreferences.shadowOffset.get()
    val backgroundRadius = subtitlesPreferences.backgroundRadius.get()

    // Color settings
    val textColor = subtitlesPreferences.textColor.get().toColorHexString()
    val borderColor = subtitlesPreferences.borderColor.get().toColorHexString()
    val backgroundColor = subtitlesPreferences.backgroundColor.get().toColorHexString()
    val shadowColor = subtitlesPreferences.shadowColor.get().toColorHexString()

    // Ambient Mode can change this property independently of subtitle preferences, so the helper
    // compares the effective mpv value instead of forcing a write on every preference refresh.
    applySubtitleBlendMode()

    PlaybackSession.setPropertyInt("sub-font-size", fontSize)
    // Official mpv only has secondary-sub-delay/scale/pos/ass-override; secondary inherits primary style.
    PlaybackSession.setPropertyString("sub-font", font)
    PlaybackSession.setPropertyBoolean("sub-bold", bold)
    PlaybackSession.setPropertyBoolean("sub-italic", italic)
    PlaybackSession.setPropertyString("sub-justify", justify)
    PlaybackSession.setPropertyString("sub-border-style", borderStyle)
    PlaybackSession.setPropertyInt("sub-border-size", borderSize)
    PlaybackSession.setPropertyInt("sub-outline-size", borderSize)
    PlaybackSession.setPropertyInt("sub-shadow-offset", shadowOffset)
    PlaybackSession.setPropertyInt("sub-back-radius", backgroundRadius)
    PlaybackSession.setPropertyString("sub-color", textColor)
    PlaybackSession.setPropertyString("sub-border-color", borderColor)
    PlaybackSession.setPropertyString("sub-back-color", backgroundColor)
    PlaybackSession.setPropertyString("sub-shadow-color", shadowColor)
    applySubtitleScales()

    applySubtitleLayout(
      primaryPosition = subtitlesPreferences.subPos.get(),
      forceAssOverride = subtitlesPreferences.overrideAssSubs.get(),
    )

    Log.d(TAG, "Applied subtitle preferences")
  }

  /**
   * Applies saved video filter preferences (brightness, contrast, etc.) when a file is loaded.
   */
  private fun applyVideoFilterPreferences() {
    if (viewModel.isAudioOnly.value || isCurrentMediaKnownAudio()) return
    VideoFilters.entries.forEach {
      PlaybackSession.setPropertyInt(it.mpvProperty, it.preference(decoderPreferences).get())
    }
    Log.d(TAG, "Applied video filter preferences")
  }

  /** Filesystem path for file:// and MediaStore content:// URIs, otherwise the URI string. */
  private fun filePathForUri(uri: Uri): String =
    when (uri.scheme) {
      "file" -> uri.path ?: uri.toString()
      "content" ->
        if (app.gyrolet.mpvrx.BuildConfig.SCOPED_STORAGE_ONLY) {
          // A provider grant authorizes the URI, not its potentially inaccessible _data path.
          uri.toString()
        } else {
          contentResolver
            .query(uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)
            ?.use { cursor ->
              if (cursor.moveToFirst()) {
                val columnIndex = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                if (columnIndex != -1) cursor.getString(columnIndex) else null
              } else {
                null
              }
            } ?: uri.toString()
        }
      else -> uri.toString()
    }

  private fun canIssueMpvCommands(): Boolean = mpvInitialized && !player.isExiting && !isDestroyed

  /**
   * Saves the current playback state to the database.
   *
   * Captures MPV state synchronously, then persists on a background dispatcher.
   * This avoids shutdown races with MPV destruction and collapses duplicate writes.
   *
   * @param mediaTitle The title of the media being played
   */
  @OptIn(DelicateCoroutinesApi::class)
  private fun saveVideoPlaybackState(
    mediaTitle: String,
    immediate: Boolean = false,
  ) {
    val snapshot = capturePlaybackStateSnapshot(mediaTitle) ?: return
    if (immediate && snapshot == lastImmediatePlaybackStateSnapshot) {
      Log.d(TAG, "Skipping duplicate immediate playback-state save for: ${snapshot.mediaTitle}")
      return
    }
    if (immediate) lastImmediatePlaybackStateSnapshot = snapshot

    // Cancel any previous pending save operation
    savePlaybackStateJob?.cancel()

    val saveBlock: suspend kotlinx.coroutines.CoroutineScope.() -> Unit = {
      runCatching {
        if (!immediate) {
          delay(250)
        }

        val oldState = playbackStateRepository.getVideoDataByTitle(snapshot.mediaIdentifier)
        Log.d(TAG, "Saving playback state for: ${snapshot.mediaTitle} (identifier: ${snapshot.mediaIdentifier})")

        val playbackState =
          PlaybackStatePersistence.buildEntity(
            oldState = oldState,
            snapshot = snapshot,
            savePositionOnQuit = playerPreferences.savePositionOnQuit.get(),
            watchedThreshold = browserPreferences.watchedThreshold.get(),
          )
        playbackStateRepository.upsert(playbackState)
        PlaybackStateEvents.notifyChanged(snapshot.mediaIdentifier)
      }.onFailure { e ->
        if (immediate && lastImmediatePlaybackStateSnapshot == snapshot) {
          lastImmediatePlaybackStateSnapshot = null
        }
        Log.e(TAG, "Error saving playback state", e)
      }
    }

    if (immediate) {
      lifecycleScope.launch(Dispatchers.IO + kotlinx.coroutines.NonCancellable, block = saveBlock)
    } else {
      // Launch new save job and track it
      savePlaybackStateJob = lifecycleScope.launch(Dispatchers.IO, block = saveBlock)
    }
  }

  private fun startJellyfinProgressLoop() {
    jellyfinProgressJob?.cancel()
    jellyfinProgressJob =
      lifecycleScope.launch {
        while (isActive) {
          delay(10000) // Report progress every 10 seconds
          val reporter = jellyfinSessionReporter ?: continue
          val currentPosMs = readMpvIntSeconds("time-pos", viewModel.pos ?: 0).toLong() * 1000L
          val isPaused = viewModel.paused ?: false
          reporter.reportPlaybackProgress(
            positionMs = currentPosMs,
            isPaused = isPaused,
            eventName = "TimeUpdate",
          )
        }
      }
  }

  private fun reportJellyfinStop() {
    jellyfinProgressJob?.cancel()
    jellyfinProgressJob = null
    jellyfinSessionReporter?.let { reporter ->
      val currentPosMs = readMpvIntSeconds("time-pos", viewModel.pos ?: 0).toLong() * 1000L
      reporter.reportPlaybackStop(currentPosMs)
      jellyfinSessionReporter = null
    }
  }

  private fun capturePlaybackStateSnapshot(mediaTitle: String): PlaybackStateSnapshot? {
    // Use the save-specific identifier so a save fired mid-transition (when mediaIdentifier
    // already points at the incoming item but MPV still reports the outgoing item's position)
    // is written under the correct video's record.
    val saveIdentifier = activeSaveMediaIdentifier.ifBlank { mediaIdentifier }
    if (saveIdentifier.isBlank()) return null

    return PlaybackSession.readLoadedPlaybackState(saveIdentifier) { position, duration, item ->
      PlaybackStateSnapshot(
        mediaIdentifier = saveIdentifier,
        mediaTitle = mediaTitle,
        currentPosition = position.toInt(),
        duration = duration.toInt(),
        isPositionRestorePending =
          PlaybackSession.isPositionRestorePending(PlaybackSession.state.value.activeGeneration),
        isLive = PlaybackSession.isLiveMedia(),
        isAudio =
          when (item.declaredMediaKind()) {
            DeclaredPlaybackMediaKind.AUDIO -> true
            DeclaredPlaybackMediaKind.VIDEO -> false
            DeclaredPlaybackMediaKind.UNKNOWN -> viewModel.isAudioOnly.value || isCurrentMediaKnownAudio()
          },
        playbackSpeed = PlaybackSession.getPropertyDouble("speed") ?: DEFAULT_PLAYBACK_SPEED,
        videoZoom = PlaybackSession.videoZoom.value,
        sid = player.sid,
        secondarySid = player.secondarySid,
        subDelayMs = ((PlaybackSession.getPropertyDouble("sub-delay") ?: 0.0) * MILLISECONDS_TO_SECONDS).toInt(),
        subSpeed = PlaybackSession.getPropertyDouble("sub-speed") ?: DEFAULT_SUB_SPEED,
        aid = player.aid,
        audioDelayMs = ((PlaybackSession.getPropertyDouble("audio-delay") ?: 0.0) * MILLISECONDS_TO_SECONDS).toInt(),
        externalSubtitles = viewModel.externalSubtitles.joinToString("|"),
        sessionManualAudioId = captureSessionManualAudioId(saveIdentifier),
        externalAudio = viewModel.externalAudioTracks.joinToString("|"),
      )
    }
  }

  /**
   * The manual audio decision to persist with this save, or null when this session holds
   * none. A decision exists only when the user picked a track by hand for this file and
   * the track current now is still that pick — an automatic change after the pick (for
   * example the audio track paired with a video-quality change) must not be stored as the
   * user's choice, and the previously stored record is then kept instead (see
   * PlaybackStatePersistence.buildEntity). While mpv.conf owns audio selection the app
   * does not record picks either: it does not intervene in that mode at all.
   */
  private fun captureSessionManualAudioId(identifier: String): Int? {
    if (MpvConfigOverridePolicy.ownsAny(MpvConfigControlledFeatures.AUDIO_TRACK_SELECTION)) return null
    val marked = ManualAudioSelectionTracker.markedTrackId(identifier) ?: return null
    return marked.takeIf { it == getTrackSelectionId("aid") }
  }

  private fun readMpvIntSeconds(
    property: String,
    fallback: Int,
  ): Int =
    runCatching {
      PlaybackSession.getPropertyDouble(property)?.toInt()
        ?: fallback
    }.getOrDefault(fallback)

  /**
   * Loads and applies saved playback state from the database.
   *
   * @param mediaTitle The title of the media being played
   * @return true if saved state was found and applied, false otherwise
   */
  private suspend fun resolvePlaybackState(
    identifier: String,
    legacyIdentifier: String?,
  ): PlaybackStateEntity? {
    var state = playbackStateRepository.getVideoDataByTitle(identifier)
    if (state != null) return state

    val legacyKey = legacyIdentifier?.takeIf { it.isNotBlank() && it != identifier }
    // Bare filenames from older versions are ambiguous; only migrate collision-resistant keys.
    val isCollisionResistant =
      legacyKey != null && (legacyKey.startsWith("media:v2:") || legacyKey.contains('_'))
    val legacyState =
      legacyKey
        ?.takeIf { isCollisionResistant }
        ?.let { playbackStateRepository.getVideoDataByTitle(it) }
    if (legacyState != null) {
      state = legacyState.copy(mediaTitle = identifier)
      playbackStateRepository.upsert(state)
      Log.d(TAG, "Migrated playback state to collision-resistant media identifier")
    }
    return state
  }

  private data class LoadedPlaybackState(
    val hasState: Boolean = false,
    val hasSavedTracks: Boolean = false,
    val subtitlesOff: Boolean = false,
    // True when the audio track for this load was already decided during the restore —
    // a saved manual selection applied, or a yt-dlp pick resolved after its reload — so
    // TrackSelector's automatic correction must not run for this load.
    val audioDecidedByRestore: Boolean = false,
  )

  private suspend fun loadVideoPlaybackState(
    identifier: String,
    legacyIdentifier: String?,
    loadGeneration: Long,
    positionRestoreOverride: PlaybackPositionRestoreOverride?,
    initialPositionApplied: Boolean,
  ): LoadedPlaybackState {
    if (identifier.isBlank() || !PlaybackSession.isCurrentGeneration(loadGeneration)) {
      return LoadedPlaybackState()
    }

    PlaybackSession.state.value.currentItem?.takeIf { it.audiobook != null }?.let { item ->
      AudiobookPlayback.applyBookSettings(item, loadGeneration)
      return LoadedPlaybackState(hasState = true)
    }

    return runCatching {
      val state = resolvePlaybackState(identifier, legacyIdentifier)

      if (!PlaybackSession.isCurrentGeneration(loadGeneration)) return@runCatching LoadedPlaybackState()

      if (positionRestoreOverride == null) {
        if (!initialPositionApplied) {
          restorePlaybackPosition(state, loadGeneration)
        } else if (
          state != null &&
          playerPreferences.resumePlaybackMode.get() == ResumePlaybackMode.Always &&
          state.lastPosition > 3 &&
          !viewModel.isAudioOnly.value &&
          !isCurrentMediaKnownAudio() &&
          playerPreferences.showResumeIndicatorOverlay.get()
        ) {
          withContext(Dispatchers.Main) {
            viewModel.playerUpdate.value = PlayerUpdates.ResumedFrom(state.lastPosition)
          }
        }
      }
      // A yt-dlp audio pick reloads the item (which is why this load can carry a position
      // override) and the reload renumbers the tracks; the pick was recorded as pending
      // and is resolved here to the track the reload actually selected. That track is the
      // user's choice, so this load's audio is decided and no automatic step may touch it.
      var audioDecided =
        ManualAudioSelectionTracker.resolveReloadPending(identifier, getTrackSelectionId("aid"))

      val manualAudioApplied = applyPlaybackState(state, loadGeneration = loadGeneration)
      audioDecided = audioDecided || manualAudioApplied

      if (!PlaybackSession.isCurrentGeneration(loadGeneration)) return@runCatching LoadedPlaybackState()

      withContext(Dispatchers.Main) {
        if (!PlaybackSession.isCurrentGeneration(loadGeneration)) return@withContext
        applyDefaultSettings(state)
      }

      LoadedPlaybackState(
        hasState = state != null || positionRestoreOverride != null,
        hasSavedTracks = state != null,
        subtitlesOff = state != null && state.sid <= 0,
        audioDecidedByRestore = audioDecided,
      )
    }.onFailure { e ->
      Log.e(TAG, "Error loading playback state", e)
    }.getOrDefault(LoadedPlaybackState())
  }

  /**
   * Applies saved playback state to MPV.
   *
   * Restores subtitle delay, audio delay, audio and track selections, and playback speed.
   *
   * @param state The saved playback state entity
   */
  private suspend fun applyPlaybackState(
    state: PlaybackStateEntity?,
    loadGeneration: Long,
  ): Boolean {
    if (state == null) return false

    val subDelay = state.subDelay / DELAY_DIVISOR
    val audioDelay = state.audioDelay / DELAY_DIVISOR

    // Restore external subtitles first
    if (state.externalSubtitles.isNotBlank()) {
      val externalSubUris = state.externalSubtitles.split("|").filter { it.isNotBlank() }
      Log.d(TAG, "Restoring ${externalSubUris.size} external subtitle(s)")

      for (subUri in externalSubUris) {
        if (!PlaybackSession.isCurrentGeneration(loadGeneration)) return false
        viewModel.addSubtitleSuspend(Uri.parse(subUri), select = false, silent = true)
      }
    }
    if (!PlaybackSession.isCurrentGeneration(loadGeneration)) return false

    // Restore external audio tracks next, before the saved selection: a saved manual
    // pick can point at one of these tracks, and it only exists again once re-added.
    // They are loaded unselected ("auto"); the manual restore below is what decides.
    if (state.externalAudio.isNotBlank()) {
      val externalAudioUris = state.externalAudio.split("|").filter { it.isNotBlank() }
      Log.d(TAG, "Restoring ${externalAudioUris.size} external audio track(s)")

      for (audioUri in externalAudioUris) {
        if (!PlaybackSession.isCurrentGeneration(loadGeneration)) return false
        viewModel.addAudioSuspend(Uri.parse(audioUri), silent = true, forRestore = true)
      }
    }
    if (!PlaybackSession.isCurrentGeneration(loadGeneration)) return false

    if (!MpvConfigOverridePolicy.ownsAny(MpvConfigControlledFeatures.SUBTITLE_TRACK_SELECTION)) {
      val restoredSid = state.sid.takeIf { it > 0 }?.toString() ?: "no"
      if (player.sid != (state.sid.takeIf { it > 0 } ?: -1)) {
        PlaybackSession.commandForGeneration(loadGeneration, "set", "sid", restoredSid)
      }
      val restoredSecondarySid = state.secondarySid.takeIf { it > 0 }?.toString() ?: "no"
      if (player.secondarySid != (state.secondarySid.takeIf { it > 0 } ?: -1)) {
        PlaybackSession.commandForGeneration(loadGeneration, "set", "secondary-sid", restoredSecondarySid)
      }
    }

    applySubtitleLayout(
      primaryPosition = subtitlesPreferences.subPos.get(),
      forceAssOverride = subtitlesPreferences.overrideAssSubs.get(),
    )

    // The saved manual audio selection is applied here, inside the restore — ahead of the
    // saved position taking effect and ahead of TrackSelector's automatic correction —
    // and it applies on every load, including loads that carry a starting position (the
    // old code skipped the audio restore exactly for those). A manual record that is not
    // usable for this load leaves the record stored and lets the automatic rules decide
    // this open; applySavedAudioSelection reports which of the two happened.
    val manualAudioApplied = trackSelector.applySavedAudioSelection(state, loadGeneration)

    PlaybackSession.setPropertyDouble("sub-delay", subDelay)
    // The secondary track has its own delay property and is otherwise left on the startup
    // value, so a saved sync would silently not apply to it.
    PlaybackSession.setPropertyDouble("secondary-sub-delay", subDelay)
    PlaybackSession.setPropertyDouble("speed", state.playbackSpeed)
    // Re-apply audio-pitch-correction after speed change, as mpv resets it to default
    PlaybackSession.setPropertyBoolean("audio-pitch-correction", audioPreferences.audioPitchCorrection.get())
    PlaybackSession.setPropertyDouble("audio-delay", audioDelay)
    PlaybackSession.setPropertyDouble("sub-speed", state.subSpeed)

    // Restore video zoom from saved state
    viewModel.setVideoZoom(state.videoZoom)

    return manualAudioApplied
  }

  private suspend fun restorePlaybackPosition(
    state: PlaybackStateEntity?,
    loadGeneration: Long,
  ) {
    if (state == null || viewModel.isAudioOnly.value || isCurrentMediaKnownAudio()) return

    val resumeMode = playerPreferences.resumePlaybackMode.get()
    val hasValidSavedPosition = state.lastPosition > 3
    val meetsMinimumDuration =
      resumeMode != ResumePlaybackMode.MinimumDuration ||
        PlaybackSession
          .getPropertyDouble("duration")
          ?.takeIf { it.isFinite() && it > 0.0 }
          ?.let { it >= playerPreferences.minimumResumeDurationSeconds.get().coerceAtLeast(0) } == true
    if (!playerPreferences.savePositionOnQuit.get() || !hasValidSavedPosition || !meetsMinimumDuration) {
      // A load without start=<seconds> already begins at zero. Seeking to zero after FILE_LOADED
      // flushes the decoder and briefly blacks out playback on affected files.
      return
    }

    when (resumeMode) {
      ResumePlaybackMode.Always, ResumePlaybackMode.MinimumDuration -> {
        if (!PlaybackSession.commandForGeneration(
            loadGeneration,
            "set",
            "time-pos",
            state.lastPosition.toString(),
          )
        ) {
          return
        }
        if (playerPreferences.showResumeIndicatorOverlay.get()) {
          withContext(Dispatchers.Main) {
            if (PlaybackSession.isCurrentGeneration(loadGeneration)) {
              viewModel.playerUpdate.value = PlayerUpdates.ResumedFrom(state.lastPosition)
            }
          }
        }
      }

      ResumePlaybackMode.Ask -> {
        withContext(Dispatchers.Main) {
          if (PlaybackSession.isCurrentGeneration(loadGeneration)) {
            viewModel.playerUpdate.value = PlayerUpdates.ResumeAvailable(state.lastPosition)
          }
        }
      }

      ResumePlaybackMode.Never -> {
        if (playerPreferences.showResumeIndicatorOverlay.get()) {
          withContext(Dispatchers.Main) {
            if (PlaybackSession.isCurrentGeneration(loadGeneration)) {
              viewModel.playerUpdate.value = PlayerUpdates.StartedAfresh
            }
          }
        }
      }
    }
  }

/**
   * Applies default settings when no saved state exists.
   *
   * Sets subtitle speed to user default if not present in saved state.
   *
   * @param state The saved playback state entity (null if no saved state)
   */
  private fun applyDefaultSettings(state: PlaybackStateEntity?) {
    if (state == null) {
      val defaultSubSpeed = subtitlesPreferences.defaultSubSpeed.get().toDouble()
      PlaybackSession.setPropertyDouble("sub-speed", defaultSubSpeed)
    }
  }

  /**
   * Saves the currently playing file to recently played history.
   *
   * Handles various URI schemes and infers launch source.
   */
  private suspend fun saveRecentlyPlayed() {
    runCatching {
      val uri = extractUriFromIntent(intent)

      if (uri == null) {
        Log.w(TAG, "Cannot save recently played: URI is null")
        return@runCatching
      }

      if (uri.scheme == null) {
        Log.w(TAG, "Cannot save recently played: URI has null scheme: $uri")
        return@runCatching
      }

      val filePath =
        filePathForUri(uri)

      val launchSource =
        when {
          intent.getStringExtra("launch_source") != null -> intent.getStringExtra("launch_source")
          intent.action == Intent.ACTION_SEND -> "share"
          else -> "normal"
        }

      // Prioritize explicit title from playlist or intent
      val resolvedExplicitTitle =
        getPlaylistItemByIndex(playlistIndex)?.fileName?.takeIf { it.isNotBlank() }
          ?: networkPlaylistTitles.getOrNull(playlistIndex)?.takeIf { it.isNotBlank() }
          ?: intent.getStringExtra("title")
          ?: intent.getStringExtra("torrent_media_title")

      val resolvedFileName =
        if (fileName.isBlank() ||
          fileName.equals("stream.mkv", ignoreCase = true) ||
          fileName.equals("stream", ignoreCase = true)
        ) {
          resolvedExplicitTitle ?: fileName
        } else {
          fileName
        }

      // Get parsed video title from MPV
      val mpvTitle =
        runCatching {
          PlaybackSession.getPropertyString("media-title")
        }.getOrNull()

      val videoTitle =
        when {
          !HttpUtils.isLikelyJunkTitle(resolvedExplicitTitle) -> resolvedExplicitTitle
          !HttpUtils.isLikelyJunkTitle(mpvTitle) && mpvTitle != resolvedFileName -> mpvTitle
          else -> null
        }

      // Get duration and file size from MPV
      val duration =
        runCatching {
          (PlaybackSession.getPropertyDouble("duration") ?: 0.0).times(1000).toLong()
        }.getOrDefault(0L)

      val fileSize =
        runCatching {
          // Try multiple properties to get file size
          PlaybackSession.getPropertyDouble("file-size")?.toLong()
            ?: PlaybackSession.getPropertyDouble("stream-end")?.toLong()
            ?: 0L
        }.getOrDefault(0L)

      // Get video resolution from MPV
      val width =
        runCatching {
          PlaybackSession.getPropertyInt("width") ?: PlaybackSession.getPropertyInt("video-params/w") ?: 0
        }.getOrDefault(0)

      val height =
        runCatching {
          PlaybackSession.getPropertyInt("height") ?: PlaybackSession.getPropertyInt("video-params/h") ?: 0
        }.getOrDefault(0)

      // Secure Folder playback should never surface in Recents/playback-history — that would
      // defeat the point of hiding the file in the first place.
      if (isSecureFolderLaunch) {
        Log.d(TAG, "Skipping recently-played save for secure_folder launch: $filePath")
        return@runCatching
      }

      val artworkUrl =
        if (HttpUtils.isMusicStreamingUrl(filePath) || HttpUtils.isYouTubeUrl(filePath)) {
          HttpUtils.fetchMusicStreamingArtwork(filePath)
        } else {
          null
        }

      RecentlyPlayedOps.addRecentlyPlayed(
        filePath = filePath,
        fileName = resolvedFileName,
        videoTitle = videoTitle,
        duration = duration,
        fileSize = fileSize,
        width = width,
        height = height,
        launchSource = launchSource,
        artworkUrl = artworkUrl,
      )

      Log.d(TAG, "Saved recently played: $filePath")
      Log.d(TAG, "  - fileName: $resolvedFileName")
      Log.d(TAG, "  - videoTitle: $videoTitle")
      Log.d(TAG, "  - duration: ${duration}ms")
      Log.d(TAG, "  - size: ${fileSize}B")
      Log.d(TAG, "  - resolution: ${width}x$height")
      Log.d(TAG, "  - source: $launchSource")
    }.onFailure { e ->
      Log.e(TAG, "Error saving recently played", e)
    }
  }

  // ==================== Intent and Result Management ====================

  /**
   * Sets the result intent with current playback position and duration.
   * Called when activity is finishing to return data to caller.
   */
  private fun setReturnIntent() {
    Log.d(TAG, "Setting return intent")

    val action =
      if ((callingPackage != null && callingPackage != packageName) ||
        intent.getBooleanExtra("return_result", false)
      ) {
        "is.xyz.mpv.MPVActivity.result"
      } else {
        RESULT_INTENT
      }

    val resultIntent =
      Intent(action).apply {
        viewModel.pos?.let { putExtra("position", it * MILLISECONDS_TO_SECONDS) }
        viewModel.duration?.let { putExtra("duration", it * MILLISECONDS_TO_SECONDS) }
      }

    setResult(RESULT_OK, resultIntent)
  }

  /**
   * Handles new intents to load a different file without recreating the activity.
   *
   * @param intent The new intent
   */
  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    if (isKnownAudioLaunch(intent)) coverVideoForAudioLoad()
    val creation = playerCreationJob
    if (creation?.isActive == true) {
      lifecycleScope.launch {
        creation.join()
        if (mpvInitialized && !isFinishing && !isDestroyed && ownsPlaybackSession()) {
          processNewIntent(intent)
        }
      }
      return
    }
    processNewIntent(intent)
  }

  private fun processNewIntent(intent: Intent) {
    if (scriptRuntimeRestartPending) {
      if (intent.action !in
        setOf(
          MediaPlaybackService.ACTION_OPEN_PLAYER,
          MediaPlaybackService.ACTION_NOTIFICATION_PREVIOUS,
          MediaPlaybackService.ACTION_NOTIFICATION_NEXT,
        )
      ) {
        setIntent(Intent(intent).putExtra(EXTRA_SCRIPT_RUNTIME_RESTART, true))
      }
      return
    }
    if (intent.action !in
      setOf(MediaPlaybackService.ACTION_NOTIFICATION_PREVIOUS, MediaPlaybackService.ACTION_NOTIFICATION_NEXT)
    ) {
      val replacement =
        intent.takeUnless {
          it.action == MediaPlaybackService.ACTION_OPEN_PLAYER && PlaybackSession.state.value.currentItem != null
        }
      if (restartForUserScriptChanges(replacement)) return
    }
    handleNewIntent(intent)
  }

  private fun handleNewIntent(sourceIntent: Intent) {
    if (!ownsPlaybackSession()) return

    var intent = sourceIntent

    // Transport intents control the existing session and must not replace its media/source intent.
    when (intent.action) {
      MediaPlaybackService.ACTION_NOTIFICATION_PREVIOUS -> {
        viewModel.handleMediaPrevious(useQueue = true)
        return
      }
      MediaPlaybackService.ACTION_NOTIFICATION_NEXT -> {
        viewModel.handleMediaNext(useQueue = true)
        return
      }
      MediaPlaybackService.ACTION_OPEN_PLAYER -> {
        isBackgroundPlaybackSessionActive = false
        pendingBackgroundTransition = false
        if (attachToCurrentPlaybackSessionIfRequested(intent)) {
          if (intent.getBooleanExtra(EXTRA_PLAYER_PRESENTATION_VIDEO, false)) {
            viewModel.setAudioPlayerPresentation(false)
            this.intent.removeExtra(EXTRA_PLAYER_PRESENTATION_VIDEO)
          }
          PlaybackSession.markForeground()
          isReady = PlaybackSession.state.value.phase == PlaybackPhase.READY
          if (isReady && viewModel.isOpeningMedia.value) viewModel.onVideoLoadCompleted()
          applyPlaybackBrightnessPolicy(isAudio = isCurrentMediaKnownAudio())
          applyLiveSessionOrientation(isAudioHint = isCurrentMediaKnownAudio())
          setOrientation()
          // Back on screen: the player's binding serves the session; the return to the screen
          // takes the notification down shortly after, as mpv-android's onResume does.
          bindPlaybackService()
          return
        }

        // A process may retain the singleTask Activity after its process-wide queue was cleared.
        // In that case the live-session attach cannot succeed. Convert the notification payload
        // into a normal media launch instead of returning to the stale video that this Activity
        // displayed previously.
        val fallbackUri = intent.getStringExtra("uri")?.takeIf { it.isNotBlank() }
        if (fallbackUri == null) {
          Log.w(TAG, "Notification re-entry had neither an attachable session nor a fallback URI")
          return
        }
        intent =
          Intent(intent).apply {
            action = Intent.ACTION_VIEW
            data = Uri.parse(fallbackUri)
            if (type.isNullOrBlank() && getBooleanExtra("is_audio", false)) type = "audio/*"
          }
      }
    }

    if (!acceptPreparedPlaybackLaunch(intent)) return

    if (redirectUnselectedTorrentToPicker(intent, finishCurrent = false)) return

    // A browser may replace the process queue before this singleTask Activity receives its Intent.
    // Snapshot what this Activity actually has loaded before installing any incoming metadata.
    val previouslyLoadedIdentifier = mediaIdentifier
    val previouslyLoadedUri =
      playlist.getOrNull(playlistIndex)?.toString()
        ?: extractUriFromIntent(this.intent)?.toString()
    val previouslyLoadedTorrentFileIndex = this.intent.getIntExtra("torrent_file_index", -1)
    val previousItemWasReady = isReady

    viewModel.resetPlayerPresentation()
    setIntent(intent)
    // A new media launch drops the rotation picked for the previous video.
    PlayerOrientationPolicy.manualOrientation = null
    applyInitialVideoOrientation(intent)
    applyPlaybackBrightnessPolicy(isAudio = isCurrentMediaKnownAudio())
    if (!beginMediaRequest()) return
    cancelPlaybackLoadRecovery()
    pendingSavedPlaylistSelection = null
    if (isCurrentMediaKnownAudio()) setOrientation()

    isBackgroundPlaybackSessionActive = false
    pendingBackgroundTransition = false
    handledPipDismissal = false

    // Recompute from the new intent — this activity is singleTask, so opening a different file
    // reuses this same instance via onNewIntent instead of a fresh onCreate. Doing this here
    // (after the notification prev/next and background-resume branches already returned above)
    // means it only changes when genuinely new media is being loaded, not on every onNewIntent
    // call, so a stale true/false from the previous file never leaks into the next one.
    isSecureFolderLaunch = intent.getStringExtra("launch_source") == "secure_folder"

    // Check if this intent has playlist information
    val hasPlaylistExtras =
      intent.hasExtra("playlist_id") ||
        intent.hasExtra("playlist")

    // Load playlist from intent extras first (fast path)
    val playlistFromIntent =
      if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
        intent.getParcelableArrayListExtra("playlist", Uri::class.java) ?: emptyList()
      } else {
        @Suppress("DEPRECATION")
        intent.getParcelableArrayListExtra("playlist") ?: emptyList()
      }

    val preparedPlaybackQueue =
      playlistFromIntent.isEmpty() && restorePreparedPlaybackQueue(intent)

    if (preparedPlaybackQueue) {
      viewModel.refreshPlaylistItems()
    } else if (hasPlaylistExtras || playlistFromIntent.isNotEmpty()) {
      val newPlaylistId = intent.getIntExtra("playlist_id", -1).takeIf { it != -1 }
      playlistId = newPlaylistId
      playlistIndex = intent.getIntExtra("playlist_index", -1).takeIf { it >= 0 }
        ?: intent.getIntExtra("playlistIndex", 0)
      playlistWindowOffset = 0
      playlistTotalCount = playlistFromIntent.size.takeIf { it > 0 } ?: -1
      playlist = playlistFromIntent
      playlistItems = emptyList()
      playlistEntity = null
      isM3uPlaylist = false
      loadNetworkPlaylistMetadata(intent)
      if (playlist.isNotEmpty()) {
        playlistIndex = playlistIndex.coerceIn(0, playlist.lastIndex)
        publishPlaylistToSession()
        viewModel.refreshPlaylistItems()
      }
    } else {
      // A genuine standalone media intent replaces the old queue. Notification actions returned
      // above, so they can never accidentally clear it.
      playlistId = null
      playlistIndex = 0
      playlistWindowOffset = 0
      playlistTotalCount = -1
      playlist = emptyList()
      playlistItems = emptyList()
      playlistEntity = null
      isM3uPlaylist = false
      networkPlaylistPaths = emptyList()
      networkPlaylistTitles = emptyList()
      networkPlaylistHeaders = emptyList()
      networkPlaylistConnectionId = -1L
      PlaybackSession.clearQueue()
    }

    // If playlist is empty but playlist_id is provided, load from database
    if (playlist.isEmpty() && playlistId != null) {
      lifecycleScope.launch(Dispatchers.IO) {
        val pid = playlistId ?: return@launch
        try {
          loadPlaylistById(
            pid = pid,
            sourceIntent = intent,
            logPrefix = "onNewIntent: Loaded",
          )
        } catch (e: Exception) {
          Log.e(TAG, "onNewIntent: Failed to load playlist from database", e)
        }
      }
    }

    // Prepare autoplay independently of the next/previous button preference.
    if (playlist.isEmpty() &&
      playlistId == null &&
      playerPreferences.shouldBuildAutomaticQueue(isKnownAudioLaunch(intent))
    ) {
      val path = parsePathFromIntent(intent)
      if (path != null) {
        generatePlaylistFromFolder(path)
      }
    }

    // Extract the new fileName before loading the file
    fileName = getFileName(intent)
    if (fileName.isBlank()) {
      fileName = intent.data?.lastPathSegment ?: "Unknown Video"
    }
    legacyMediaIdentifier = getLegacyMediaIdentifier(intent, fileName)
    mediaIdentifier = getMediaIdentifier(intent, fileName)

    // Set HTTP headers (including referer) BEFORE loading the new file
    setHttpHeadersFromExtras(intent.extras)

    // Load the new file — but skip reload if the same item is already playing
    getPlayableUri(intent)?.let { uri ->
      // If the requested song is the same URI that's already loaded (e.g. user tapped the
      // currently-playing song from the Songs tab), don't restart from position 0.
      val incomingOriginalUri = extractUriFromIntent(intent)?.toString()
      val incomingTorrentFileIndex = intent.getIntExtra("torrent_file_index", -1)
      val incomingIsTorrent = isTorrentSource(incomingOriginalUri ?: uri, intent.type)
      val alreadyPlayingThisItem =
        previousItemWasReady &&
          if (incomingIsTorrent) {
            incomingOriginalUri != null &&
              incomingOriginalUri == previouslyLoadedUri &&
              incomingTorrentFileIndex == previouslyLoadedTorrentFileIndex
          } else {
            previouslyLoadedIdentifier.isNotBlank() &&
              previouslyLoadedIdentifier == mediaIdentifier ||
              (incomingOriginalUri != null && incomingOriginalUri == previouslyLoadedUri)
          }

      if (alreadyPlayingThisItem) {
        Log.d(TAG, "onNewIntent: same item already playing, skipping reload")
        // Just ensure the player is visible
        if (isBackgroundPlaybackEnabled()) {
          syncBackgroundPlaybackService(updateThumbnail = false)
        }
        return@let
      }

      currentPlayableUri = uri
      isReady = false
      viewModel.onVideoLoadStarted()
      val originalUri = extractUriFromIntent(intent)
      val shouldExpandM3u =
        M3uPlaybackPolicy.shouldExpandInApp(
          playableUri = uri,
          originalUri = originalUri?.toString(),
          fileName = fileName,
          mimeType = intent.type,
          hasExistingPlaylist = playlist.isNotEmpty(),
          hasPlaylistId = playlistId != null,
        )
      if (shouldExpandM3u) {
        startMediaLoad(
          playableUri = uri,
          originalUri = originalUri?.toString(),
          expandM3u = true,
        )
      } else {
        startMediaLoad(uri, originalUri?.toString())
      }
    }
  }

  private fun startMediaLoad(
    playableUri: String,
    originalUri: String? = null,
    expandM3u: Boolean = false,
  ) {
    if (!ownsPlaybackSession()) return
    mediaLoadJob?.cancel()
    cancelPlaybackLoadRecovery()
    playWhenFileLoaded = true
    val sourceIntent = Intent(intent)
    val requestedFileName = fileName
    val requestedMediaIdentifier = mediaIdentifier
    val requestedLegacyMediaIdentifier = legacyMediaIdentifier
    val requestedPlaylistIndex = playlistIndex
    val requestedQueueItem =
      PlaybackSession.queue.value.items
        .getOrNull(requestedPlaylistIndex)
    val requestGeneration = mediaRequestGeneration
    val requestedSource = originalUri ?: extractUriFromIntent(sourceIntent)?.toString() ?: playableUri
    val requestedHeaders =
      buildMediaHeaders(
        Uri.parse(requestedSource),
        PlaybackHttpHeaders.fromFlatPairs(sourceIntent.extras?.getStringArray("headers")),
        requestedQueueItem?.headers.orEmpty(),
      )
    val requestedTorrentFileIndex = sourceIntent.getIntExtra("torrent_file_index", -1).takeIf { it >= 0 }
    val isTorrentRequest =
      isTorrentSource(requestedSource, sourceIntent.type) || isTorrentSource(playableUri, sourceIntent.type)
    mediaLoadJob =
      lifecycleScope.launch(mediaLoadDispatcher) {
        try {
          val bookId = sourceIntent.getLongExtra(AudiobookPlayback.EXTRA_BOOK_ID, -1L)
          if (sourceIntent.getBooleanExtra("internal_launch", false) &&
            bookId > 0 &&
            requestedQueueItem?.audiobook?.bookId != bookId
          ) {
            val recovered =
              AudiobookPlayback.prepareQueue(
                bookId,
                sourceIntent.getLongExtra(AudiobookPlayback.EXTRA_TRACK_ID, -1L).takeIf { it > 0 },
              )
            val bookItem = recovered.items[recovered.currentIndex]
            withContext(Dispatchers.Main) {
              ensureCurrentMediaRequest(requestGeneration)
              intent.setDataAndType(Uri.parse(bookItem.originalUri), "audio/*")
              intent
                .putExtra("internal_launch", true)
                .putExtra(EXTRA_PREPARED_PLAYBACK_QUEUE, true)
                .putExtra("playlist_index", recovered.currentIndex)
              acceptedPreparedPlaybackLaunch = recovered
              check(restorePreparedPlaybackQueue(intent))
              currentPlayableUri = bookItem.playableUri
              fileName = bookItem.title.orEmpty()
              mediaIdentifier = bookItem.stableId
              viewModel.refreshPlaylistItems()
            }
            issuePlaybackLoad(bookItem, attempt = 0, requestGeneration = requestGeneration)
            return@launch
          }
          if (!isTorrentRequest) torrentStreamingEngine.stopStream()
          if (isTorrentRequest && !advancedPreferences.enableP2pStreaming.get()) {
            torrentStreamingEngine.stopStream()
            playWhenFileLoaded = false
            withContext(Dispatchers.Main) {
              ensureCurrentMediaRequest(requestGeneration)
              viewModel.onVideoLoadCompleted()
              viewModel.showToast(getString(R.string.toast_torrent_streaming_disabled))
            }
            return@launch
          }

          if (expandM3u &&
            loadDynamicM3uPlaylist(
              uriString = originalUri ?: playableUri,
              sourceIntent = sourceIntent,
              requestGeneration = requestGeneration,
            )
          ) {
            withContext(Dispatchers.Main) {
              ensureCurrentMediaRequest(requestGeneration)
              if (playlist.isNotEmpty()) {
                loadPlaylistItem(playlistIndex.coerceIn(0, playlist.lastIndex))
              }
            }
            return@launch
          }

          var resolvedPlayableUri = playableUri
          var resolvedOriginalUri = requestedSource
          var resolvedFileName = requestedFileName
          var resolvedMediaIdentifier = requestedMediaIdentifier
          var resolvedMimeType = sourceIntent.type ?: "audio/*".takeIf { isKnownAudioLaunch(sourceIntent) }
          var torrentResult: TorrentStreamResult? = null

          if (isTorrentRequest) {
            val result =
              torrentStreamingEngine.startStream(
                TorrentStreamRequest(
                  source = requestedSource,
                  fileIndex = requestedTorrentFileIndex,
                  preparationId = sourceIntent.getStringExtra("torrent_preparation_id"),
                ),
              )
            coroutineContext.ensureActive()
            if (!isCurrentMediaRequest(requestGeneration)) {
              throw CancellationException("Torrent request was replaced")
            }
            torrentResult = result
            resolvedPlayableUri = result.localUrl
            resolvedOriginalUri = result.source
            resolvedFileName = result.selectedFile.name
            resolvedMimeType = result.selectedFile.mimeType
            resolvedMediaIdentifier = PlaybackIdentity.forTorrent(result.infoHash, result.selectedFile.index)

            try {
              networkStreamEntryRepository.replaceTorrentFiles(
                canonicalSourceUri = result.source,
                infoHash = result.infoHash,
                files =
                  result.playableFiles.map { file ->
                    NetworkStreamEntryRepository.TorrentFile(
                      index = file.index,
                      path = file.path,
                      name = file.name,
                      size = file.size,
                    )
                  },
              )
            } catch (cancellation: CancellationException) {
              throw cancellation
            } catch (error: Exception) {
              Log.e(TAG, "Failed to persist torrent file catalog", error)
            }
            coroutineContext.ensureActive()
            if (!isCurrentMediaRequest(requestGeneration)) {
              throw CancellationException("Torrent request was replaced")
            }

            withContext(Dispatchers.Main) {
              ensureCurrentMediaRequest(requestGeneration)
              fileName = resolvedFileName
              legacyMediaIdentifier = null
              mediaIdentifier = resolvedMediaIdentifier
              currentPlayableUri = resolvedPlayableUri
              intent.setDataAndType(Uri.parse(result.source), result.selectedFile.mimeType)
              intent.putExtra("title", result.selectedFile.name)
              intent.putExtra("torrent_file_index", result.selectedFile.index)
              intent.putExtra("is_audio", result.selectedFile.mimeType.startsWith("audio/"))
            }
          }

          val networkPath = sourceIntent.getStringExtra("network_file_path")
          val networkConnectionId = sourceIntent.getLongExtra("network_connection_id", -1L)
          val networkSource =
            if (!networkPath.isNullOrBlank() && networkConnectionId != -1L) {
              NetworkPlaybackSource(networkConnectionId, networkPath)
            } else {
              null
            }
          val item =
            if (!isTorrentRequest) {
              requestedQueueItem?.copy(playableUri = resolvedPlayableUri, headers = requestedHeaders)
            } else {
              null
            }
              ?: PlaybackItem(
                stableId = resolvedMediaIdentifier.ifBlank { PlaybackIdentity.forUri(resolvedOriginalUri) },
                originalUri = resolvedOriginalUri,
                playableUri = resolvedPlayableUri,
                title = resolvedFileName,
                mimeType = resolvedMimeType,
                headers = requestedHeaders,
                networkSource = networkSource,
                durationSeconds =
                  sourceIntent
                    .takeIf { it.getBooleanExtra("internal_launch", false) }
                    ?.getIntExtra("duration", 0)
                    ?.takeIf { it > 0 },
                torrentFileIndex = torrentResult?.selectedFile?.index,
              )

          // Prepare YouTube artwork and the cookie jar in load order, before invoking mpv.
          val itemWithArtwork =
            if (HttpUtils.isYouTubeUrl(resolvedOriginalUri)) {
              val metadata = HttpUtils.fetchYouTubeMetadata(resolvedOriginalUri)
              if (metadata != null) {
                item.copy(
                  title = if (HttpUtils.isLikelyJunkTitle(item.title)) metadata.title else item.title,
                  artist = item.artist?.takeIf { it.isNotBlank() } ?: metadata.author,
                  artworkUri = item.artworkUri?.takeIf { it.isNotBlank() } ?: metadata.thumbnailUrl,
                )
              } else {
                item
              }
            } else if (item.artworkUri.isNullOrBlank() && HttpUtils.isMusicStreamingUrl(resolvedOriginalUri)) {
              val artwork = HttpUtils.fetchMusicStreamingArtwork(resolvedOriginalUri)
              if (!artwork.isNullOrBlank()) item.copy(artworkUri = artwork) else item
            } else {
              item
            }
          val cookieSource =
            sequenceOf(resolvedPlayableUri, resolvedOriginalUri)
              .firstOrNull { value -> value.startsWith("http://", true) || value.startsWith("https://", true) }
          if (cookieSource != null) {
            androidCookieJar
              .exportForPlayback(cookieSource, AndroidCookieJar.playbackCookieFile(this@PlayerActivity))
              .onFailure { error -> Log.w(TAG, "Failed to prepare playback cookies", error) }
          }
          ensureCurrentMediaRequest(requestGeneration)
          if (requestedQueueItem == null || isTorrentRequest) {
            val torrentSeries = torrentResult?.takeIf { it.playableFiles.size > 1 }
            if (torrentSeries != null) {
              // A multi-file torrent is a series: expose every episode as its own queue entry so
              // the playlist sheet and next/previous can navigate between them.
              val orderedFiles =
                torrentSeries.playableFiles.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
              val seriesItems =
                orderedFiles.map { file ->
                  if (file.index == torrentSeries.selectedFile.index) {
                    item
                  } else {
                    PlaybackItem(
                      stableId = PlaybackIdentity.forTorrent(torrentSeries.infoHash, file.index),
                      originalUri = torrentSeries.source,
                      playableUri = torrentSeries.source,
                      title = file.name,
                      mimeType = file.mimeType,
                      headers = requestedHeaders,
                      torrentFileIndex = file.index,
                    )
                  }
                }
              val selectedPosition =
                orderedFiles.indexOfFirst { it.index == torrentSeries.selectedFile.index }.coerceAtLeast(0)
              commitMediaRequest(requestGeneration) {
                PlaybackSession.replaceQueue(seriesItems, selectedPosition, isExplicitQueue = true)
              }
              withContext(Dispatchers.Main) {
                ensureCurrentMediaRequest(requestGeneration)
                playlistId = null
                playlistItems = emptyList()
                playlistEntity = null
                isM3uPlaylist = false
                playlist = seriesItems.map { queued -> Uri.parse(queued.originalUri) }
                playlistIndex = selectedPosition
                playlistWindowOffset = 0
                playlistTotalCount = seriesItems.size
                networkPlaylistPaths = seriesItems.map { "" }
                networkPlaylistTitles = seriesItems.map { queued -> queued.title.orEmpty() }
                networkPlaylistHeaders = seriesItems.map(PlaybackItem::headers)
                networkPlaylistConnectionId = -1L
                viewModel.refreshPlaylistItems()
              }
            } else {
              commitMediaRequest(requestGeneration) { PlaybackSession.replaceQueue(listOf(itemWithArtwork), 0) }
            }
          }
          issuePlaybackLoad(
            item = itemWithArtwork,
            attempt = 0,
            requestGeneration = requestGeneration,
            legacyMediaIdentifier = requestedLegacyMediaIdentifier.takeUnless { isTorrentRequest },
          )
        } catch (error: CancellationException) {
          throw error
        } catch (error: Exception) {
          cancelPlaybackLoadRecovery()
          playWhenFileLoaded = false
          isAdvancingAtEof = false
          Log.e(TAG, "Failed to load media URL", error)
          withContext(Dispatchers.Main) {
            if (!isCurrentMediaRequest(requestGeneration)) return@withContext
            viewModel.onVideoLoadCompleted()
            val message =
              if (isTorrentRequest && error is TorrentStreamException) {
                error.message?.takeIf { it.isNotBlank() } ?: getString(R.string.toast_playback_load_failed)
              } else {
                getString(R.string.toast_playback_load_failed)
              }
            viewModel.showToast(message)
          }
        }
      }
  }

  private suspend fun issuePlaybackLoad(
    item: PlaybackItem,
    attempt: Int,
    requestGeneration: Long,
    legacyMediaIdentifier: String? = null,
    ytdlFormat: String? = null,
    positionRestoreOverride: PlaybackPositionRestoreOverride? = null,
  ) {
    ensureCurrentMediaRequest(requestGeneration)
    val scriptRestore =
      if (intent.getStringExtra(EXTRA_SCRIPT_RESTORE_MEDIA_ID) == item.stableId) {
        PlaybackPositionRestoreOverride(
          positionSeconds =
            intent.getDoubleExtra(EXTRA_SCRIPT_RESTORE_POSITION, Double.NaN).takeIf {
              it.isFinite() &&
                it >= 0
            },
          paused = intent.getBooleanExtra(EXTRA_SCRIPT_RESTORE_PAUSED, false),
        )
      } else {
        null
      }
    // A snapshot jump names an exact second to land on. Consumed once, so a later track change in
    // the same Activity does not drag every subsequent load back to the snapshot's timestamp.
    val snapshotJump =
      intent
        .getDoubleExtra(EXTRA_START_POSITION_SECONDS, Double.NaN)
        .takeIf { it.isFinite() && it >= 0 }
        ?.also { intent.removeExtra(EXTRA_START_POSITION_SECONDS) }
        ?.let { PlaybackPositionRestoreOverride(positionSeconds = it, paused = false) }
    val effectivePositionOverride =
      positionRestoreOverride ?: scriptRestore ?: snapshotJump ?: AudiobookPlayback.positionForLoad(item, intent)
    val restoreSavedPosition = playerPreferences.savePositionOnQuit.get()
    val resumeMode = playerPreferences.resumePlaybackMode.get()
    // A video that was never played has nothing to restore, so it must not start held paused
    // behind the restore work that runs after FILE_LOADED.
    val savedState =
      if (effectivePositionOverride == null && restoreSavedPosition && !item.isDefinitelyAudioOnly()) {
        resolvePlaybackState(item.stableId, legacyMediaIdentifier)
      } else {
        null
      }
    // Only Always Resume may use the fast load-local start option. Never starts at zero.
    val initialPositionSeconds =
      if (effectivePositionOverride != null) {
        effectivePositionOverride.positionSeconds?.takeIf { it.isFinite() && it > 0.0 }
      } else if (resumeMode == ResumePlaybackMode.Always) {
        savedState
          ?.lastPosition
          ?.takeIf { it > 3 }
          ?.toDouble()
      } else {
        null
      }
    ensureCurrentMediaRequest(requestGeneration)
    val ytdlpSource =
      sequenceOf(item.originalUri, item.playableUri)
        .firstOrNull(YtdlpManager::requiresYtdlp)
    val requiresYtdlp = ytdlpSource != null
    val ytdlpReady =
      if (ytdlpSource != null) {
        YtdlpManager.prepareForPlayback(this, ytdlpSource) { line ->
          line.trim().takeIf { it.isNotEmpty() }?.let { message -> Log.d(TAG, message) }
        }
      } else {
        true
      }
    if (!ytdlpReady) throw IllegalStateException("yt-dlp could not be prepared for web playback")
    ensureCurrentMediaRequest(requestGeneration)
    if (!PlaybackSession.awaitStopCompletion()) {
      throw IllegalStateException("Timed out waiting for previous playback to stop")
    }
    ensureCurrentMediaRequest(requestGeneration)
    if (requiresYtdlp) {
      player.setupYtdlpOptions()
    }
    // An incoming video needs its Surface before loadfile, even if music hid the player View.
    withContext(Dispatchers.Main.immediate) {
      ensureCurrentMediaRequest(requestGeneration)
      if (item.isDefinitelyAudioOnly()) {
        coverVideoForAudioLoad()
      } else if (binding.player.visibility != View.VISIBLE) {
        binding.videoPresentationCover.visibility = View.VISIBLE
        binding.player.visibility = View.VISIBLE
      }
    }
    // Keep the built-in hook loaded across media changes, as in 2.7.2. It ignores local
    // files and excluded direct URLs itself; toggling ytdl unloads/reloads the Lua script.
    // Attach the video Surface before loadfile so MediaCodec is created against it. A late
    // Surface (slow first frame, locked screen) must not fail playback: PlaybackSession then
    // defers video selection until bindSurface attaches it.
    if (item.videoSelection() == PlaybackVideoSelection.IMMEDIATE && player.surfaceBindingEnabled) {
      if (!player.awaitSurfaceReady()) {
        Log.w(TAG, "Video Surface not attached yet; loading with video selection deferred to attachment")
      }
      ensureCurrentMediaRequest(requestGeneration)
    }
    val generation =
      PlaybackSession.load(
        item = item,
        restoreSavedPosition = restoreSavedPosition && savedState != null,
        positionRestoreOverride = effectivePositionOverride,
        initialPositionSeconds = initialPositionSeconds,
        flattenEditions = requiresYtdlp && !MpvConfigOverridePolicy.isOwnedByMpvConf("flatten-editions"),
        commit = { nativeLoad ->
          PlaybackActivityOwner.runIfOwner(playbackOwnerToken, -1L) {
            if (requestGeneration != mediaRequestGeneration) {
              -1L
            } else {
              // A null per-video override means "use the user-selected yt-dlp settings";
              // don't erase the format already applied by setupYtdlpOptions().
              if (requiresYtdlp && ytdlFormat != null) {
                PlaybackSession.setPropertyString("ytdl-format", ytdlFormat)
              }
              nativeLoad()
            }
          }
        },
      )
    if (generation < 0L) {
      ensureCurrentMediaRequest(requestGeneration)
      throw IllegalStateException("libmpv core is unavailable")
    }
    player.applyStartupStatistics()
    if (item.audiobook != null) intent.removeExtra(AudiobookPlayback.EXTRA_POSITION_MS)
    if (scriptRestore != null) {
      intent.removeExtra(EXTRA_SCRIPT_RESTORE_MEDIA_ID)
      intent.removeExtra(EXTRA_SCRIPT_RESTORE_POSITION)
      intent.removeExtra(EXTRA_SCRIPT_RESTORE_PAUSED)
    }

    val request =
      PendingMediaLoadRecovery(
        item = item,
        generation = generation,
        attempt = attempt,
        requestGeneration = requestGeneration,
        legacyMediaIdentifier = legacyMediaIdentifier,
        ytdlFormat = ytdlFormat,
        positionRestoreOverride = effectivePositionOverride,
      )
    withContext(Dispatchers.Main) { armPlaybackLoadRecovery(request) }
  }

  private fun armPlaybackLoadRecovery(request: PendingMediaLoadRecovery) {
    if (!isCurrentMediaRequest(request.requestGeneration) ||
      !PlaybackSession.isCurrentGeneration(request.generation)
    ) {
      return
    }

    playbackLoadWatchdogJob?.cancel()
    pendingMediaLoadRecovery = request
    val phase = PlaybackSession.state.value.phase
    when (phase) {
      PlaybackPhase.READY,
      PlaybackPhase.BACKGROUND,
      -> {
        cancelPlaybackLoadRecovery()
        return
      }
      PlaybackPhase.ERROR -> {
        retryOrFinishPlaybackLoad(request, PlaybackSession.state.value.error)
        return
      }
      PlaybackPhase.LOADING -> Unit
      else -> {
        cancelPlaybackLoadRecovery()
        return
      }
    }

    playbackLoadWatchdogJob =
      lifecycleScope.launch {
        delay(playbackLoadTimeoutMs(request.item))
        val current = PlaybackSession.state.value
        if (pendingMediaLoadRecovery != request ||
          !isCurrentMediaRequest(request.requestGeneration) ||
          current.generation != request.generation ||
          current.phase in setOf(PlaybackPhase.READY, PlaybackPhase.BACKGROUND)
        ) {
          return@launch
        }
        if (current.phase !in setOf(PlaybackPhase.LOADING, PlaybackPhase.ERROR)) {
          cancelPlaybackLoadRecovery()
          return@launch
        }
        retryOrFinishPlaybackLoad(request, "Timed out while opening media")
      }
  }

  private fun retryOrFinishPlaybackLoad(
    request: PendingMediaLoadRecovery,
    error: String?,
  ) {
    if (pendingMediaLoadRecovery != request || !isCurrentMediaRequest(request.requestGeneration)) return

    playbackLoadWatchdogJob?.cancel()
    playbackLoadWatchdogJob = null
    pendingMediaLoadRecovery = null

    val session = PlaybackSession.state.value
    if (session.generation == request.generation && session.youtubeAuthenticationRequired) {
      finishPlaybackLoadFailure(request, error)
      return
    }
    if (request.attempt >= MAX_PLAYBACK_LOAD_RETRIES || isFinishing || isDestroyed || player.isExiting) {
      finishPlaybackLoadFailure(request, error)
      return
    }

    Log.w(
      TAG,
      "Retrying failed media load generation ${request.generation}: ${error ?: "unknown native error"}",
    )
    isReady = false
    playWhenFileLoaded = true
    viewModel.onVideoLoadStarted()
    playbackLoadRetryJob?.cancel()
    playbackLoadRetryJob =
      lifecycleScope.launch(mediaLoadDispatcher) {
        try {
          delay(PLAYBACK_LOAD_RETRY_DELAY_MS)
          if (!isCurrentMediaRequest(request.requestGeneration) ||
            !PlaybackSession.isCurrentGeneration(request.generation)
          ) {
            return@launch
          }
          issuePlaybackLoad(
            item = request.item,
            attempt = request.attempt + 1,
            requestGeneration = request.requestGeneration,
            legacyMediaIdentifier = request.legacyMediaIdentifier,
            ytdlFormat = request.ytdlFormat,
            positionRestoreOverride = request.positionRestoreOverride,
          )
        } catch (cancellation: CancellationException) {
          throw cancellation
        } catch (retryError: Exception) {
          Log.e(TAG, "Playback load retry could not be issued", retryError)
          withContext(Dispatchers.Main) {
            finishPlaybackLoadFailure(request, retryError.message ?: error)
          }
        }
      }
  }

  private fun finishPlaybackLoadFailure(
    request: PendingMediaLoadRecovery,
    error: String?,
  ) {
    if (!isCurrentMediaRequest(request.requestGeneration)) return
    playbackLoadWatchdogJob?.cancel()
    playbackLoadWatchdogJob = null
    pendingMediaLoadRecovery = null
    playWhenFileLoaded = false
    isAdvancingAtEof = false
    isReady = false
    val message = error?.takeIf { it.isNotBlank() } ?: "Media did not become ready"
    PlaybackSession.reportLoadTimeout(request.generation, message)
    viewModel.onVideoLoadCompleted()
    val session = PlaybackSession.state.value
    if (session.generation == request.generation && session.youtubeAuthenticationRequired) {
      youtubeAuthenticationRecovery = request
      viewModel.showControls()
    } else {
      viewModel.showToast(getString(R.string.toast_playback_load_failed))
    }
    Log.e(TAG, "Media load failed after recovery: $message")
  }

  private fun retryAfterYouTubeCookieImport(generation: Long): Boolean {
    val session = PlaybackSession.state.value
    val item = session.currentItem ?: return false
    if (session.generation != generation ||
      session.phase != PlaybackPhase.ERROR ||
      !session.youtubeAuthenticationRequired ||
      isFinishing ||
      isDestroyed
    ) {
      return false
    }
    val failed =
      youtubeAuthenticationRecovery?.takeIf { it.generation == generation }
        ?: pendingMediaLoadRecovery?.takeIf { it.generation == generation }
    if (!beginMediaRequest()) return false
    val requestGeneration = mediaRequestGeneration
    mediaLoadJob?.cancel()
    cancelPlaybackLoadRecovery()
    isReady = false
    playWhenFileLoaded = true
    viewModel.onVideoLoadStarted()
    mediaLoadJob =
      lifecycleScope.launch(mediaLoadDispatcher) {
        try {
          if (!isCurrentMediaRequest(requestGeneration) || !PlaybackSession.isCurrentGeneration(generation)) {
            return@launch
          }
          issuePlaybackLoad(
            item = item,
            attempt = MAX_PLAYBACK_LOAD_RETRIES,
            requestGeneration = requestGeneration,
            legacyMediaIdentifier = failed?.legacyMediaIdentifier ?: legacyMediaIdentifier,
            ytdlFormat = failed?.ytdlFormat,
            positionRestoreOverride = failed?.positionRestoreOverride,
          )
        } catch (cancelled: CancellationException) {
          throw cancelled
        } catch (error: Exception) {
          Log.e(TAG, "Could not retry YouTube playback after cookie import", error)
          withContext(Dispatchers.Main) {
            if (!isCurrentMediaRequest(requestGeneration)) return@withContext
            playWhenFileLoaded = false
            viewModel.onVideoLoadCompleted()
            viewModel.showToast(getString(R.string.toast_playback_load_failed))
          }
        }
      }
    return true
  }

  private fun cancelPlaybackLoadRecovery() {
    playbackLoadWatchdogJob?.cancel()
    playbackLoadWatchdogJob = null
    playbackLoadRetryJob?.cancel()
    playbackLoadRetryJob = null
    pendingMediaLoadRecovery = null
  }

  private fun playbackLoadTimeoutMs(item: PlaybackItem): Long {
    val sourceSchemes =
      sequenceOf(item.originalUri, item.playableUri)
        .mapNotNull { value -> runCatching { Uri.parse(value).scheme?.lowercase() }.getOrNull() }
        .toSet()
    val isRemote =
      item.networkSource != null ||
        sourceSchemes.any { scheme -> scheme in setOf("http", "https", "rtsp", "rtmp", "magnet", "torrent") }
    return if (isRemote) NETWORK_PLAYBACK_LOAD_TIMEOUT_MS else LOCAL_PLAYBACK_LOAD_TIMEOUT_MS
  }

  /**
   * Whether this launch is plain offline media: a `file://` or `content://` URI that is not itself
   * a `.torrent` payload.
   *
   * The torrent hand-off and the torrent engine observer only exist for magnet/hash/http sources,
   * plus the `content://`/`.torrent` case that the picker has to resolve. Recognising the ordinary
   * local file up front means an offline open never reaches [isTorrentSource]'s hash and magnet
   * parsing, and it still cannot swallow the one local form that genuinely is a torrent. Network
   * launches deliberately keep the existing checks, since a later queue item can be a torrent.
   */
  private fun isOfflineLocalLaunch(sourceIntent: Intent): Boolean {
    val data = sourceIntent.data ?: return false
    val scheme = data.scheme?.lowercase() ?: return false
    if (scheme != "file" && scheme != "content") return false
    return !data
      .toString()
      .substringBefore('?')
      .substringBefore('#')
      .endsWith(".torrent", ignoreCase = true)
  }

  private fun redirectUnselectedTorrentToPicker(
    sourceIntent: Intent,
    finishCurrent: Boolean,
  ): Boolean {
    if (
      sourceIntent.getIntExtra(MediaUtils.EXTRA_TORRENT_FILE_INDEX, -1) >= 0 ||
      !sourceIntent.getStringExtra(MediaUtils.EXTRA_TORRENT_PREPARATION_ID).isNullOrBlank()
    ) {
      return false
    }
    if (isOfflineLocalLaunch(sourceIntent)) return false
    val source = extractUriFromIntent(sourceIntent)?.toString()?.trim().orEmpty()
    if (!isTorrentSource(source, sourceIntent.type)) return false
    val pickerClass = torrentSelectionActivityClass() ?: return false

    val pickerIntent =
      Intent(sourceIntent).apply {
        setClass(this@PlayerActivity, pickerClass)
        putExtra(MediaUtils.EXTRA_TORRENT_SOURCE, source)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
      }
    torrentPickerHandoff = finishCurrent
    startActivity(pickerIntent)
    if (finishCurrent) finish()
    return true
  }

  // ==================== Picture-in-Picture Management ====================

  /**
   * Called when Picture-in-Picture mode changes.
   * Updates UI visibility and window configuration.
   *
   * @param isInPictureInPictureMode true if entering PiP, false if exiting
   * @param newConfig The new configuration
   */
  override fun onPictureInPictureModeChanged(
    isInPictureInPictureMode: Boolean,
    newConfig: Configuration,
  ) {
    super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
    if (!mpvInitialized) return

    isAmbientPipMode = isInPictureInPictureMode
    viewModel.setAmbientPipActive(isInPictureInPictureMode)
    pipHelper.onPictureInPictureModeChanged(isInPictureInPictureMode)
    if (isInPictureInPictureMode) {
      pendingPipExitResolution = false
      wasInPipMode = true
      handledPipDismissal = false
      // Android expands PiP into the requested orientation, so settle on the video's way round now.
      setOrientation()
    } else if (wasInPipMode) {
      // PiP showed the system bars; hide them before the expand animation draws the player.
      if (!isFinishing) setupSystemUI()
      // Android reports the same PiP exit callback for expansion and close. Resolve it after
      // lifecycle delivery confirms whether the Activity resumed or the PiP task was dismissed.
      schedulePipExitResolution()
    }

    if (isInPictureInPictureMode) {
      binding.controls.animate().cancel()
      binding.controls.alpha = 0f
      runCatching {
        enterPipUIMode()
      }.onFailure { error ->
        Log.e(TAG, "Error entering PiP UI mode", error)
      }
      viewModel.restartPostProcessingIfActive()
      viewModel.restartAmbientIfActive()
    }
  }

  /**
   * Configures window for Picture-in-Picture mode.
   * Shows system UI and navigation bars.
   */
  private fun enterPipUIMode() {
    cancelSystemBarsAutoHide()
    try {
      windowInsetsController.apply {
        show(WindowInsetsCompat.Type.systemBars())
        show(WindowInsetsCompat.Type.navigationBars())
      }
    } catch (e: Exception) {
      Log.e(TAG, "Failed to show system bars for PiP mode", e)
    }
  }

  /**
   * Restores window configuration when exiting Picture-in-Picture mode.
   * Hides system UI for immersive playback.
   */
  private fun exitPipUIMode() {
    setupWindowFlags()
    setupSystemUI()
  }

  /**
   * Enters Picture-in-Picture mode and hides all overlay controls.
   */
  fun enterPipModeHidingOverlay() {
    if (viewModel.isAudioOnly.value || isCurrentMediaKnownAudio() || isAudioLayoutShown()) return
    runCatching {
      enterPipUIMode()
    }.onFailure { e ->
      Log.e(TAG, "Error entering PiP mode with hidden overlay", e)
    }

    if (!enterPipModeSmoothly()) exitPipUIMode()
  }

  private fun enterPipModeSmoothly(): Boolean {
    if (viewModel.isAudioOnly.value ||
      isCurrentMediaKnownAudio() ||
      isAudioLayoutShown() ||
      !isReady ||
      isFinishing ||
      isDestroyed
    ) {
      return false
    }
    binding.root.animate().cancel()
    binding.controls.animate().cancel()
    binding.root.scaleX = 1f
    binding.root.scaleY = 1f
    binding.root.translationX = 0f
    binding.controls.alpha = 0f
    pipHelper.updatePictureInPictureParams()
    val entered = pipHelper.enterPipMode()
    if (!entered && !isInPictureInPictureMode) binding.controls.alpha = 1f
    return entered
  }

  // ==================== Orientation Management ====================

  /**
   * Only a split-screen or freeform window hands orientation to the system: it cannot rotate the
   * display, and a fixed request would letterbox the player inside it.
   *
   * Display size must never decide this (#959). Android 15 and earlier honor orientation requests on
   * tablets and foldables exactly as on phones. From Android 16 the platform itself ignores fixed
   * portrait/landscape requests on large screens, unless the user restores the app default in the
   * system aspect-ratio settings, while `sensor` ("Free") is always honored. Replacing requests with
   * unspecified on large screens made every mode follow the system rotation lock instead.
   *
   * PiP also reports multi-window but keeps the requested orientation, so Android expands straight
   * back into the video's orientation.
   */
  private fun usesAdaptiveOrientation(): Boolean = !isTelevision && isInMultiWindowMode && !isInPictureInPictureMode

  private fun updateOrientationForWindow() {
    // Entering split-screen or freeform hands orientation to the system; leaving it restores the
    // player's. Do not reapply a preference on ordinary rotation: the rotation button overrides it.
    if (usesAdaptiveOrientation()) {
      requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    } else if (requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) {
      setOrientation()
    }
  }

  override fun setRequestedOrientation(requestedOrientation: Int) {
    // Preference, launch and rotation-button requests all follow the window rule above.
    val target =
      if (usesAdaptiveOrientation()) ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED else requestedOrientation
    if (super.getRequestedOrientation() != target) super.setRequestedOrientation(target)
  }

  /**
   * Applies the orientation for the current media, per [PlayerOrientationPolicy].
   *
   * Preferences remain the single source of truth; a rotation-button choice
   * ([PlayerOrientationPolicy.manualOrientation]) outranks them for videos until the next launch
   * without changing them. Nothing is applied when the geometry needed to decide is not known yet,
   * so the launch orientation survives until mpv reports it.
   *
   * [sourceAspect] is for callers that already read mpv geometry; null makes PlayerOrientation.Video
   * read it here instead.
   */
  private fun setOrientation(sourceAspect: Double? = null) {
    if (isTelevision) {
      requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
      return
    }

    val manual = PlayerOrientationPolicy.manualOrientation
    val target =
      // The music player keeps the audio orientation, even for a video switched into it.
      if (isAudioLayoutShown()) {
        PlayerOrientationPolicy.forAudioPreference(audioPreferences.audioOrientation.get())
      } else if (manual != null) {
        manual
      } else if (playerPreferences.orientation.get() == PlayerOrientation.Video &&
        (viewModel.isAudioOnly.value || isCurrentMediaKnownAudio())
      ) {
        // Album artwork is not video geometry; follow the audio orientation instead of its shape.
        PlayerOrientationPolicy.forAudioPreference(audioPreferences.audioOrientation.get())
      } else {
        val preference = playerPreferences.orientation.get()
        // A saved custom ratio is re-applied to every file and is already part of mpv's reported
        // aspect, so it must not freeze "Video" orientation for all later videos.
        PlayerOrientationPolicy
          .forPreference(preference) {
            (sourceAspect ?: player.getVideoOutAspect())?.also { aspect ->
              PlayerOrientationPolicy.rememberVideoAspect(
                PlaybackSession.state.value.currentItem
                  ?.stableId,
                aspect,
              )
              orientationFromPlayback = true
            }
          }?.also(::reportLaunchOrientationFlip)
      } ?: return

    if (requestedOrientation != target) requestedOrientation = target
  }

  /** Logs, once per launch, when mpv's geometry turns the window away from how it opened. */
  private fun reportLaunchOrientationFlip(target: Int) {
    val opened = launchOrientationName ?: return
    launchOrientationName = null
    val corrected = orientationName(target)
    if (opened == corrected) return
    val detail =
      "opened=$opened corrected=$corrected afterMs=${"%.1f".format(
        ContainerGeometryProbe.elapsedMs(launchOrientationDecidedAtNs),
      )}"
    PlaybackPerformanceTrace.mark("ORIENTATION_FLIP", detail)
    Log.i(TAG, "Launch orientation flipped: $detail")
  }

  /**
   * Re-applies the selected orientation when returning from the mini player or notification.
   *
   * That re-entry attaches to the live session with an intent that carries neither media nor
   * geometry, so the launch-time lookup cannot decide and the new window would keep whatever the
   * browser used. Runs before super.onCreate() for the same reason as [applyInitialVideoOrientation];
   * [setOrientation] refines it once the attached core reports live geometry.
   */
  private fun applyLiveSessionOrientation(isAudioHint: Boolean) {
    if (isTelevision) {
      requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
      return
    }
    val item = PlaybackSession.state.value.currentItem ?: PlaybackSession.queue.value.currentItem
    val isAudio = isAudioHint || item?.declaredMediaKind() == DeclaredPlaybackMediaKind.AUDIO
    val target =
      if (isAudio) {
        PlayerOrientationPolicy.forAudioPreference(audioPreferences.audioOrientation.get())
      } else {
        PlayerOrientationPolicy.manualOrientation
          ?: PlayerOrientationPolicy.forPreference(playerPreferences.orientation.get()) {
            PlayerOrientationPolicy.rememberedVideoAspect(item?.stableId)
          }
      } ?: return
    if (requestedOrientation != target) requestedOrientation = target
  }

  /**
   * Orientation for "Video" mode before mpv exists, so the window opens the right way round.
   *
   * This must stay synchronous, before super.onCreate(), so the requested orientation is applied
   * while the window does not exist yet. Deferring it (even by one frame) makes the assignment land
   * after the window is added and after overrideActivityTransition() has begun, and the resulting
   * relayout drops the open animation — reproducible as a vertical video no longer sliding in.
   * PlayerActivity handles orientation|screenSize|screenLayout itself, so the late assignment does
   * not recreate the Activity; it relayouts the window mid-transition.
   *
   * Geometry comes from the launch intent, else from the container header the browser began reading
   * on tap (waited for briefly here, applied late if slower). Unknown geometry keeps the current
   * orientation: only the video's own geometry may turn the window. MediaMetadataRetriever is never
   * used; it can stall like thumbnail extraction.
   */
  private fun applyInitialVideoOrientation(sourceIntent: Intent) {
    launchOrientationName = null
    if (usesAdaptiveOrientation()) {
      requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
      return
    }
    if (isTelevision) {
      requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
      return
    }
    val manual = PlayerOrientationPolicy.manualOrientation
    if (manual != null && !isKnownAudioLaunch(sourceIntent)) {
      // A restored or re-entered player keeps the rotation picked for this session.
      requestedOrientation = manual
      return
    }
    if (playerPreferences.orientation.get() != PlayerOrientation.Video || isKnownAudioLaunch(sourceIntent)) return
    // Mini player and notification re-entry carry no media; applyLiveSessionOrientation decides those.
    if (sourceIntent.data == null) return

    val decisionId = ++launchOrientationDecisionId
    val decisionStartedAtNs = SystemClock.elapsedRealtimeNanos()
    orientationFromPlayback = false
    var width = sourceIntent.getIntExtra(EXTRA_VIDEO_WIDTH, 0)
    var height = sourceIntent.getIntExtra(EXTRA_VIDEO_HEIGHT, 0)
    var rotation = sourceIntent.getIntExtra(EXTRA_VIDEO_ROTATION, 0)
    var source = "intent"
    var probeState = "none"

    val path = localVideoPath(sourceIntent)
    val probe =
      if (ContainerGeometryProbe.needsProbe(width, height, rotation)) {
        val prefetched = ContainerGeometryProbe.isPrefetched(path)
        ContainerGeometryProbe.request(path, sourceIntent.data, contentResolver)?.let { future ->
          future to if (prefetched) PREFETCHED_GEOMETRY_WAIT_MS else UNPREFETCHED_GEOMETRY_WAIT_MS
        }
      } else {
        null
      }
    probe?.let { (future, waitMs) ->
      val geometry = runCatching { future.get(waitMs, TimeUnit.MILLISECONDS) }.getOrNull()
      probeState =
        when {
          geometry != null -> "%.1fms".format(geometry.probeNanos / 1_000_000.0)
          future.isDone -> "unreadable"
          else -> "pending"
        }
      if (geometry != null && geometry.width > 0 && geometry.height > 0) {
        if (width <= 0 || height <= 0) {
          width = geometry.width
          height = geometry.height
        }
        if (rotation == 0 && geometry.quarterTurned) rotation = 90
        source = "container"
      }
    }

    val target = PlayerOrientationPolicy.forSourceGeometry(width, height, rotation)
    if (target == null) {
      source = "unknown"
    } else if (requestedOrientation != target) {
      requestedOrientation = target
    }
    launchOrientationName = target?.let(::orientationName) ?: currentOrientationName()
    launchOrientationDecidedAtNs = decisionStartedAtNs

    val detail =
      "source=$source orientation=$launchOrientationName size=${width}x$height rotation=$rotation " +
        "probe=$probeState decideMs=${"%.1f".format(ContainerGeometryProbe.elapsedMs(decisionStartedAtNs))}"
    PlaybackPerformanceTrace.mark("ORIENTATION_DECIDED", detail)
    Log.d(TAG, "Launch orientation: $detail")

    if (probeState != "pending") return
    val pending = probe?.first ?: return
    lifecycleScope.launch {
      val geometry =
        withContext(Dispatchers.IO) {
          runCatching { pending.get(LATE_GEOMETRY_WAIT_MS, TimeUnit.MILLISECONDS) }.getOrNull()
        }
          ?: return@launch
      if (decisionId != launchOrientationDecisionId || orientationFromPlayback || isFinishing) return@launch
      if (PlayerOrientationPolicy.manualOrientation != null) return@launch
      val hasSize = width > 0 && height > 0
      val lateTarget =
        PlayerOrientationPolicy.forSourceGeometry(
          if (hasSize) width else geometry.width,
          if (hasSize) height else geometry.height,
          if (rotation == 0 && geometry.quarterTurned) 90 else rotation,
        ) ?: return@launch
      val opened = launchOrientationName
      launchOrientationName = orientationName(lateTarget)
      if (requestedOrientation != lateTarget) requestedOrientation = lateTarget
      val lateDetail =
        "orientation=$launchOrientationName changed=${opened != launchOrientationName} " +
          "probeMs=${"%.1f".format(geometry.probeNanos / 1_000_000.0)} " +
          "afterMs=${"%.1f".format(ContainerGeometryProbe.elapsedMs(decisionStartedAtNs))}"
      PlaybackPerformanceTrace.mark("ORIENTATION_LATE_PROBE", lateDetail)
      Log.d(TAG, "Late container geometry: $lateDetail")
    }
  }

  private fun currentOrientationName(): String =
    if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) "landscape" else "portrait"

  private fun orientationName(orientation: Int): String =
    when (orientation) {
      ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
      ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT,
      ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT,
      -> "portrait"
      ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,
      ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
      ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE,
      -> "landscape"
      else -> orientation.toString()
    }

  private fun localVideoPath(sourceIntent: Intent): String? =
    sourceIntent.getStringExtra("local_media_path")?.takeIf { it.isNotBlank() }
      ?: sourceIntent.data?.takeIf { it.scheme == "file" }?.path

  private fun isKnownAudioLaunch(sourceIntent: Intent): Boolean =
    sourceIntent.getBooleanExtra("is_audio", false) ||
      sourceIntent.type?.startsWith("audio/") == true ||
      HttpUtils.isDirectRadioUrl(sourceIntent.data) ||
      HttpUtils.isMusicStreamingUrl(sourceIntent.dataString) ||
      sequenceOf(sourceIntent.dataString, sourceIntent.getStringExtra("local_media_path"))
        .filterNotNull()
        .any { source -> source.fileExtension() in FileTypeUtils.AUDIO_EXTENSIONS }

  private fun applyPlaybackBrightnessPolicy(isAudio: Boolean = isAudioLayoutShown()) {
    if (isTelevision || isAudio || !playerPreferences.rememberBrightness.get()) {
      // Audio playback must never hold a per-window video brightness override. Resetting to
      // BRIGHTNESS_OVERRIDE_NONE also restores the system brightness slider immediately.
      viewModel.resetBrightnessToSystem()
      return
    }

    val brightness = playerPreferences.defaultBrightness.get()
    if (brightness == BRIGHTNESS_NOT_SET) {
      viewModel.resetBrightnessToSystem()
    } else {
      viewModel.changeBrightnessTo(brightness)
    }
  }

  // ==================== Key Event Handling ====================

  /**
   * Handles hardware key down events for player control.
   * Supports D-pad navigation, media keys, and volume controls.
   *
   * @param keyCode The key code
   * @param event The key event
   * @return true if event was handled, false otherwise
   */
  @Suppress("ReturnCount", "CyclomaticComplexMethod", "LongMethod")
  override fun onKeyDown(
    keyCode: Int,
    event: KeyEvent?,
  ): Boolean {
    if (!mpvInitialized) return super.onKeyDown(keyCode, event)
    val isTrackSheetOpen =
      viewModel.sheetShown.value == Sheets.SubtitleTracks ||
        viewModel.sheetShown.value == Sheets.AudioTracks
    val isNoSheetOpen = viewModel.sheetShown.value == Sheets.None

    // If any modifier keys are pressed, delegate to MPVView for proper modifier handling
    val modifierEvent =
      event?.takeIf {
        it.isShiftPressed || it.isCtrlPressed || it.isAltPressed || it.isMetaPressed
      }
    val hasModifiers = modifierEvent != null

    if (isTelevision && !hasModifiers) {
      val overlayVisible = viewModel.sheetShown.value != Sheets.None || viewModel.panelShown.value != Panels.None
      when (
        TvPlayerRemotePolicy.actionFor(
          keyCode = keyCode,
          controlsVisible = viewModel.controlsShown.value,
          overlayVisible = overlayVisible,
        )
      ) {
        TvPlayerRemoteAction.SHOW_CONTROLS -> {
          consumedTvRemoteKeys += keyCode
          viewModel.showControls()
          return true
        }
        TvPlayerRemoteAction.SEEK_BACKWARD -> {
          consumedTvRemoteKeys += keyCode
          viewModel.seekFromTvRemote(
            -tvScrubStepSeconds(event?.repeatCount ?: 0, gesturePreferences.tvSeekDuration.get()),
          )
          return true
        }
        TvPlayerRemoteAction.SEEK_FORWARD -> {
          consumedTvRemoteKeys += keyCode
          viewModel.seekFromTvRemote(
            tvScrubStepSeconds(event?.repeatCount ?: 0, gesturePreferences.tvSeekDuration.get()),
          )
          return true
        }
        TvPlayerRemoteAction.TOGGLE_PLAYBACK -> {
          consumedTvRemoteKeys += keyCode
          if ((event?.repeatCount ?: 0) == 0) {
            when (keyCode) {
              KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> viewModel.handleMediaPlayPause()
              else -> viewModel.pauseUnpause()
            }
          }
          viewModel.showControls()
          return true
        }
        TvPlayerRemoteAction.TOGGLE_MENU -> {
          consumedTvRemoteKeys += keyCode
          if ((event?.repeatCount ?: 0) == 0) toggleTvSheet(Sheets.More)
          return true
        }
        TvPlayerRemoteAction.TOGGLE_SUBTITLES -> {
          consumedTvRemoteKeys += keyCode
          if ((event?.repeatCount ?: 0) == 0 && !viewModel.isAudioOnly.value) toggleTvSheet(Sheets.SubtitleTracks)
          return true
        }
        TvPlayerRemoteAction.PLAY,
        TvPlayerRemoteAction.PAUSE,
        TvPlayerRemoteAction.PREVIOUS,
        TvPlayerRemoteAction.NEXT,
        -> {
          consumedTvRemoteKeys += keyCode
          if ((event?.repeatCount ?: 0) == 0) {
            when (keyCode) {
              KeyEvent.KEYCODE_MEDIA_PLAY -> viewModel.handleMediaPlayPause(shouldPlay = true)
              KeyEvent.KEYCODE_MEDIA_PAUSE -> viewModel.handleMediaPlayPause(shouldPlay = false)
              KeyEvent.KEYCODE_MEDIA_PREVIOUS -> viewModel.handleMediaPrevious(useQueue = true)
              KeyEvent.KEYCODE_MEDIA_NEXT -> viewModel.handleMediaNext(useQueue = true)
            }
          }
          return true
        }
        TvPlayerRemoteAction.DELEGATE -> {
          if (TvPlayerRemotePolicy.isNavigationKey(keyCode)) return super.onKeyDown(keyCode, event)
        }
      }
    }

    if (!viewModel.isAudioOnly.value &&
      event?.isShiftPressed == true &&
      (event.isCtrlPressed || event.isMetaPressed)
    ) {
      when (keyCode) {
        KeyEvent.KEYCODE_A -> {
          viewModel.toggleMediaScopes(app.gyrolet.mpvrx.ui.player.scopes.MediaScopeTab.Audio)
          return true
        }
        KeyEvent.KEYCODE_W -> {
          viewModel.toggleMediaScopes(app.gyrolet.mpvrx.ui.player.scopes.MediaScopeTab.Video)
          return true
        }
      }
    }

    when (keyCode) {
      KeyEvent.KEYCODE_DPAD_UP -> {
        if (hasModifiers) {
          player.onKey(modifierEvent)
          return true
        }
        return super.onKeyDown(keyCode, event)
      }

      KeyEvent.KEYCODE_DPAD_DOWN,
      KeyEvent.KEYCODE_DPAD_RIGHT,
      KeyEvent.KEYCODE_DPAD_LEFT,
      -> {
        // If modifiers are pressed, delegate to MPVView for proper handling (e.g. sub-step)
        if (hasModifiers) {
          player.onKey(modifierEvent)
          return true
        }

        if (isTrackSheetOpen) {
          return super.onKeyDown(keyCode, event)
        }

        if (isNoSheetOpen) {
          when (keyCode) {
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
              viewModel.handleRightTap()
              return true
            }

            KeyEvent.KEYCODE_DPAD_LEFT -> {
              viewModel.handleLeftTap()
              return true
            }
          }
        }
        return super.onKeyDown(keyCode, event)
      }

      KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
        if (hasModifiers) {
          player.onKey(modifierEvent)
          return true
        }
        if (isTrackSheetOpen) {
          return super.onKeyDown(keyCode, event)
        }
        return super.onKeyDown(keyCode, event)
      }

      KeyEvent.KEYCODE_SPACE -> {
        if (hasModifiers) {
          player.onKey(modifierEvent)
          return true
        }
        viewModel.pauseUnpause()
        return true
      }

      KeyEvent.KEYCODE_VOLUME_UP -> {
        if (isTelevision) consumedTvRemoteKeys += keyCode
        if (isAudioLayoutShown()) {
          viewModel.changeVolumeBy(1, showUi = true)
          return true
        }
        viewModel.changeVolumeBy(1)
        viewModel.displayVolumeSlider()
        return true
      }

      KeyEvent.KEYCODE_VOLUME_DOWN -> {
        if (isTelevision) consumedTvRemoteKeys += keyCode
        if (isAudioLayoutShown()) {
          viewModel.changeVolumeBy(-1, showUi = true)
          return true
        }
        viewModel.changeVolumeBy(-1)
        viewModel.displayVolumeSlider()
        return true
      }

      KeyEvent.KEYCODE_MEDIA_STOP -> {
        if (isTelevision) consumedTvRemoteKeys += keyCode
        finishAndRemoveTask()
        return true
      }

      KeyEvent.KEYCODE_MEDIA_REWIND -> {
        viewModel.handleLeftTap()
        return true
      }

      KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
        viewModel.handleRightTap()
        return true
      }

      KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
        viewModel.handleMediaPrevious()
        return true
      }

      KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
      KeyEvent.KEYCODE_HEADSETHOOK,
      -> {
        viewModel.handleMediaPlayPause()
        return true
      }

      KeyEvent.KEYCODE_MEDIA_NEXT -> {
        viewModel.handleMediaNext()
        return true
      }

      KeyEvent.KEYCODE_MEDIA_PLAY -> {
        viewModel.handleMediaPlayPause(shouldPlay = true)
        return true
      }

      KeyEvent.KEYCODE_MEDIA_PAUSE -> {
        viewModel.handleMediaPlayPause(shouldPlay = false)
        return true
      }

      else -> {
        event?.let { player.onKey(it) }
        return super.onKeyDown(keyCode, event)
      }
    }
  }

  private fun toggleTvSheet(sheet: Sheets) {
    if (viewModel.sheetShown.value == sheet) {
      viewModel.sheetShown.update { Sheets.None }
      viewModel.showControls()
    } else {
      viewModel.panelShown.update { Panels.None }
      viewModel.sheetShown.update { sheet }
      viewModel.hideControls()
    }
  }

  /**
   * Handles hardware key up events for player control.
   *
   * @param keyCode The key code
   * @param event The key event
   * @return true if event was handled, false otherwise
   */
  override fun onKeyUp(
    keyCode: Int,
    event: KeyEvent?,
  ): Boolean {
    if (!mpvInitialized) return super.onKeyUp(keyCode, event)
    if (isTelevision && consumedTvRemoteKeys.remove(keyCode)) return true
    if (isTelevision && TvPlayerRemotePolicy.isNavigationKey(keyCode)) {
      return super.onKeyUp(keyCode, event)
    }
    event?.let {
      if (player.onKey(it)) return true
    }
    return super.onKeyUp(keyCode, event)
  }

  // ==================== Background Playback Service ====================

  /**
   * Service connection for binding to background playback service. The player binds it while it
   * is on screen for the app's only MediaSession, as mpv-android keeps its session in the player.
   */
  private val serviceConnection: ServiceConnection =
    object : ServiceConnection {
      override fun onServiceConnected(
        name: ComponentName?,
        service: IBinder?,
      ) {
        val binder = service as? MediaPlaybackService.MediaPlaybackBinder ?: return
        if (!serviceBound || !ownsPlaybackSession()) {
          if (serviceBound) {
            val _ = runCatching { unbindService(this) }
          }
          serviceBound = false
          return
        }
        val playbackService = binder.getService()
        mediaPlaybackService = playbackService
        playbackService.attachPlayerActivity(this@PlayerActivity)
        Log.d(TAG, "Service connected")
        syncBackgroundPlaybackService(updateThumbnail = true)
      }

      override fun onServiceDisconnected(name: ComponentName?) {
        // The binding stays registered and reconnects if the service comes back.
        Log.d(TAG, "Service disconnected")
        mediaPlaybackService = null
      }
    }

  /** Binds the playback service, whose MediaSession also serves the system controls on screen. */
  private fun bindPlaybackService() {
    if (!ownsPlaybackSession()) return
    if (serviceBound) {
      mediaPlaybackService?.let { syncBackgroundPlaybackService(updateThumbnail = true) }
      return
    }
    serviceBound =
      runCatching { bindService(Intent(this, MediaPlaybackService::class.java), serviceConnection, BIND_AUTO_CREATE) }
        .onFailure { e -> Log.e(TAG, "Error binding the playback service", e) }
        .getOrDefault(false)
    if (!serviceBound) Log.e(TAG, "Playback service rejected the bind request")
  }

  /**
   * mpv-android's onPause, the one place the notification starts: playback that goes on off the
   * player screen (Home, an app switch, the screen turning off, or Back handing it to the mini
   * player) starts the service while the player is still visible. Picture-in-picture and split
   * screen keep the player on screen, as in mpv-android, unless it is closing into the background.
   */
  private fun startBackgroundOnPause() {
    if (!mpvInitialized || !ownsPlaybackSession() || isChangingConfigurations) return
    val handsOffOnFinish = isBackgroundPlaybackSessionActive && (isFinishing || isUserFinishing)
    if (!handsOffOnFinish && (isInPictureInPictureMode || isInMultiWindowMode)) return
    val keepsPlaying =
      handsOffOnFinish ||
        (
          !isFinishing &&
            !isUserFinishing &&
            (isBackgroundPlaybackEnabled() || externalDisplayManager?.isActive == true)
        )
    if (!keepsPlaying) return
    if (startBackgroundPlayback()) {
      isBackgroundPlaybackSessionActive = true
    } else {
      // mpv-android pauses when Android refuses to start the service.
      isBackgroundPlaybackSessionActive = false
      if (isDeviceScreenOffOrLocked()) rememberResumeAfterUnlockBeforeForcedPause()
      viewModel.pause()
    }
  }

  /** mpv-android's tryStartForegroundService(): the service it starts always posts its card. */
  private fun startBackgroundPlayback(): Boolean {
    val item = PlaybackSession.state.value.currentItem ?: PlaybackSession.queue.value.currentItem
    Log.d(TAG, "Starting background playback for: ${fileName.ifBlank { item?.title.orEmpty() }}")
    // The service only uses these while they describe its current item.
    val intent =
      Intent(this, MediaPlaybackService::class.java).apply {
        putExtra("media_title", FileTypeUtils.stripExtension(fileName.ifBlank { item?.title.orEmpty() }))
        putExtra("media_artist", item?.artist?.takeIf { it.isNotBlank() } ?: currentFileArtistTag())
        item?.let {
          putExtra("media_uri", it.originalUri)
          putExtra("media_identifier", it.stableId)
        }
        putExtra("audio_background_playback", isAudioBackgroundPlayback())
        putExtra(
          MediaPlaybackService.EXTRA_EXTERNAL_DISPLAY_ACTIVE,
          externalDisplayManager?.isActive == true,
        )
      }
    if (!MediaPlaybackService.startBackground(this, intent)) return false
    bindPlaybackService()
    return true
  }

  private fun currentFileArtistTag(): String =
    runCatching { PlaybackSession.getPropertyString("metadata/by-key/artist") }.getOrNull().orEmpty()

  private fun unbindPlaybackService() {
    mediaPlaybackService?.detachPlayerActivity(this)
    if (serviceBound) {
      runCatching { unbindService(serviceConnection) }
        .onFailure { e -> Log.e(TAG, "Error unbinding service", e) }
      serviceBound = false
    }
    mediaPlaybackService = null
  }

  /**
   * The player closes its playback: like mpv-android's stopServiceRunnable.run() on destroy, the
   * notification goes at once. The binding stays until onDestroy.
   */
  private fun endBackgroundPlayback() {
    isBackgroundPlaybackSessionActive = false
    pendingBackgroundTransition = false
    pendingBackNavigationBackgroundTransition = false
    MediaPlaybackService.stopBackground()
  }

  /** A stop from the media controls ended playback while this player was on screen. */
  internal fun onPlaybackClosedFromMediaControls() {
    if (isFinishing || isDestroyed || !ownsPlaybackSession()) return
    isBackgroundPlaybackSessionActive = false
    isUserFinishing = true
    // A picture-in-picture window lives in its own task, which goes away with it.
    if (isInPictureInPictureMode) finishAndRemoveTask() else finish()
  }

  /** The background button: turns video background playback on or off for every video. */
  fun toggleBackgroundPlayback() {
    val enabled = !playerPreferences.videoBackgroundPlayback.get()
    playerPreferences.videoBackgroundPlayback.set(enabled)
    viewModel.showToast(
      getString(if (enabled) R.string.toast_background_playback_on else R.string.toast_background_playback_off),
    )
  }

  /**
   * A long press on the background button: go Home and keep this video playing, even with the
   * switch off. Returning to the player ends the exception.
   */
  fun playInBackgroundOnce() {
    if (!mpvInitialized || !ownsPlaybackSession() || !isReady || isFinishing || isDestroyed) return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      val _ =
        runCatching {
          setPictureInPictureParams(
            android.app.PictureInPictureParams
              .Builder()
              .setAutoEnterEnabled(false)
              .build(),
          )
        }
    }
    backgroundPlaybackOnce = true
    if (!moveTaskToBack(true)) {
      backgroundPlaybackOnce = false
      if (::pipHelper.isInitialized) pipHelper.updatePictureInPictureParams()
    }
  }

  /**
   * True when this player's media keeps playing after the app leaves the screen: the service took
   * it over, including a reopened player that handed it back before it finished attaching.
   */
  fun continuesPlaybackInBackground(): Boolean =
    !ownsPlaybackSession() ||
      isBackgroundPlaybackSessionActive ||
      (!mpvInitialized && MediaPlaybackService.isForegroundActive())

  /** Back or a swipe hands playback to the mini player; onPause starts the service as it leaves. */
  private fun finishIntoBackgroundPlayback() {
    isBackgroundPlaybackSessionActive = true
    markPlaybackInBackground()
    if (returnToBrowserAfterMinimize && isTaskRoot) {
      startActivity(
        Intent(this, app.gyrolet.mpvrx.MainActivity::class.java)
          .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
      )
    }
    isUserFinishing = true
    finish()
  }

  // ==================== PlayerHost ====================
  override val context: Context
    get() = this
  override val windowInsetsController: WindowInsetsControllerCompat
    get() = WindowCompat.getInsetsController(window, window.decorView)
  override val hostWindow: android.view.Window
    get() = window
  override val hostWindowManager: WindowManager
    get() = windowManager
  override val hostContentResolver: android.content.ContentResolver
    get() = contentResolver
  override val audioManager: AudioManager
    get() = getSystemService(AUDIO_SERVICE) as AudioManager
  private val keyguardManager: KeyguardManager
    get() = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
  override var hostRequestedOrientation: Int
    get() = requestedOrientation
    set(value) {
      requestedOrientation = value
    }

  // ==================== Playlist Management ====================

  /**
   * Check if there's a next video in the playlist
   */
  override fun hasNextQueueItem(): Boolean = PlaybackSession.hasNext()

  /**
   * Check if there's a previous video in the playlist
   */
  override fun hasPreviousQueueItem(): Boolean = PlaybackSession.hasPrevious()

  /**
   * Called when shuffle is toggled on/off
   */
  override fun onQueueShuffleChanged(enabled: Boolean) {
    PlaybackSession.setShuffleEnabled(enabled)
  }

  override fun reorderQueueItem(
    from: Int,
    to: Int,
  ) {
    if (from == to) return
    if (from !in playlist.indices || to !in playlist.indices) return
    if (isM3uPlaylist) return

    val mutablePlaylist = playlist.toMutableList()
    val movedUri = mutablePlaylist.removeAt(from)
    mutablePlaylist.add(to, movedUri)
    playlist = mutablePlaylist

    if (networkPlaylistPaths.size == playlist.size) {
      networkPlaylistPaths = networkPlaylistPaths.toMutableList().apply { add(to, removeAt(from)) }
    }
    if (networkPlaylistTitles.size == playlist.size) {
      networkPlaylistTitles = networkPlaylistTitles.toMutableList().apply { add(to, removeAt(from)) }
    }
    if (networkPlaylistHeaders.size == playlist.size) {
      networkPlaylistHeaders = networkPlaylistHeaders.toMutableList().apply { add(to, removeAt(from)) }
    }

    if (playlistItems.isNotEmpty() && from in playlistItems.indices && to in playlistItems.indices) {
      val mutableItems = playlistItems.toMutableList()
      val movedItem = mutableItems.removeAt(from)
      mutableItems.add(to, movedItem)
      playlistItems = mutableItems

      playlistEntity?.let { entity ->
        if (!isM3uPlaylist) {
          val newOrder = playlistItems.map { it.id }
          lifecycleScope.launch(Dispatchers.IO) {
            playlistRepository.reorderPlaylistItems(entity.id, newOrder)
          }
        }
      }
    }

    playlistIndex =
      if (from == playlistIndex) {
        to
      } else {
        if (from < playlistIndex && to >= playlistIndex) {
          playlistIndex - 1
        } else if (from > playlistIndex && to <= playlistIndex) {
          playlistIndex + 1
        } else {
          playlistIndex
        }
      }

    if (!PlaybackSession.moveQueueItem(from, to)) publishPlaylistToSession()
    viewModel.refreshPlaylistItems()
  }

  /**
   * Removes the playlist item at [index] from the local playlist, the playback queue and, when it
   * belongs to a saved playlist, from the database.
   */
  override fun removeQueueItem(index: Int) {
    if (index !in playlist.indices) return
    if (isM3uPlaylist) return
    if (PlaybackSession.queue.value.currentItem
        ?.audiobook != null
    ) {
      return
    }

    val removedCurrent = index == playlistIndex
    val previousSize = playlist.size

    val mutablePlaylist = playlist.toMutableList()
    mutablePlaylist.removeAt(index)
    playlist = mutablePlaylist

    // Keep every index-aligned metadata list on the same row as its URI.
    if (networkPlaylistPaths.size == previousSize) {
      networkPlaylistPaths = networkPlaylistPaths.toMutableList().apply { removeAt(index) }
    }
    if (networkPlaylistTitles.size == previousSize) {
      networkPlaylistTitles = networkPlaylistTitles.toMutableList().apply { removeAt(index) }
    }
    if (networkPlaylistHeaders.size == previousSize) {
      networkPlaylistHeaders = networkPlaylistHeaders.toMutableList().apply { removeAt(index) }
    }
    if (networkPlaylistArtworkUrls.size == previousSize) {
      networkPlaylistArtworkUrls = networkPlaylistArtworkUrls.toMutableList().apply { removeAt(index) }
    }

    if (playlistItems.isNotEmpty() && index in playlistItems.indices) {
      val mutableItems = playlistItems.toMutableList()
      val removedItem = mutableItems.removeAt(index)
      playlistItems = mutableItems

      playlistEntity?.let { entity ->
        if (!isM3uPlaylist) {
          lifecycleScope.launch(Dispatchers.IO) {
            runCatching {
              playlistRepository.removeItemsFromPlaylist(listOf(removedItem))
              // Reorder from the rows that actually survived, so a concurrent removal cannot
              // leave a deleted item in the order being written back.
              val remainingOrder = playlistRepository.getPlaylistItems(entity.id).map { it.id }
              playlistRepository.reorderPlaylistItems(entity.id, remainingOrder)
            }.onFailure { e ->
              Log.e(TAG, "Error removing playlist item", e)
            }
          }
        }
      }
    }

    playlistIndex =
      when {
        playlist.isEmpty() -> 0
        removedCurrent -> index.coerceAtMost(playlist.lastIndex)
        index < playlistIndex -> playlistIndex - 1
        else -> playlistIndex
      }

    val queueUpdated = PlaybackSession.removeQueueItem(index)
    if (!queueUpdated) publishPlaylistToSession()
    when {
      playlist.isEmpty() -> closePlayerAfterQueueEmptied()
      // The queue now points at the next item, but nothing has loaded it yet.
      removedCurrent -> loadPlaylistItemInternal(playlistIndex, saveCurrentPlaybackState = false)
    }
    viewModel.refreshPlaylistItems()
  }

  private fun closePlayerAfterQueueEmptied() {
    // finish() mutes at once and the normal teardown stops the now-empty core; there is nothing
    // left to keep playing.
    isUserFinishing = true
    if (isInPictureInPictureMode) finishAndRemoveTask() else finish()
  }

  /**
   * Play the next video in the playlist
   */
  override fun playNextQueueItem() {
    if (!PlaybackSession.hasNext() || !beginMediaRequest()) return
    PlaybackSession.selectNext() ?: return
    syncPlaylistFromSession()
    loadPlaylistItemInternal(
      index = PlaybackSession.queue.value.currentIndex,
      requestAlreadyStarted = true,
    )
  }

  /**
   * Play the previous video in the playlist
   */
  override fun playPreviousQueueItem() {
    if (!PlaybackSession.hasPrevious() || !beginMediaRequest()) return
    PlaybackSession.selectPrevious() ?: return
    syncPlaylistFromSession()
    loadPlaylistItemInternal(
      index = PlaybackSession.queue.value.currentIndex,
      requestAlreadyStarted = true,
    )
  }

  /**
   * Load a playlist item by index
   */
  private fun loadPlaylistItem(index: Int) {
    // All items are loaded - just validate index and load directly
    if (index < 0 || index >= playlist.size) {
      Log.e(TAG, "Invalid playlist index: $index (playlist size: ${playlist.size})")
      return
    }
    loadPlaylistItemInternal(index)
  }

  /**
   * Internal method to load a playlist item
   */
  private fun loadPlaylistItemInternal(
    index: Int,
    saveCurrentPlaybackState: Boolean = true,
    requestAlreadyStarted: Boolean = false,
  ) {
    if (index < 0 || index >= playlist.size) {
      Log.e(TAG, "Invalid playlist index: $index (playlist size: ${playlist.size})")
      return
    }
    if (!requestAlreadyStarted && !beginMediaRequest()) return
    val requestGeneration = mediaRequestGeneration

    // Save current video's playback state before switching
    if (saveCurrentPlaybackState && fileName.isNotBlank()) {
      // A later lifecycle save for the incoming item must not cancel this outgoing-item write.
      saveVideoPlaybackState(fileName, immediate = true)
      reportJellyfinStop()
    }

    val uri = playlist[index]
    intent.removeExtra("position")
    val playableUri = uri.openContentFd(this, allowFdFallback = false) ?: uri.toString()
    currentPlayableUri = playableUri
    val persistedNetworkReference = NetworkPlaybackUri.parse(uri.toString())
    val networkFilePath =
      networkPlaylistPaths.getOrNull(index)?.takeIf { it.isNotBlank() }
        ?: persistedNetworkReference?.path?.value
    val resolvedNetworkConnectionId =
      networkPlaylistConnectionId.takeIf { it != -1L }
        ?: persistedNetworkReference?.connectionId
    val networkTitle = networkPlaylistTitles.getOrNull(index)?.takeIf { it.isNotBlank() }

    // Update playlist index
    playlistIndex = index
    PlaybackSession.selectQueueItem(index)
    // Torrent series entries carry their file index; the torrent branch of startMediaLoad reads
    // it from the intent to restart the stream on the right episode.
    val queueTorrentFileIndex =
      PlaybackSession.queue.value.items
        .getOrNull(index)
        ?.torrentFileIndex
    if (queueTorrentFileIndex != null) {
      intent.putExtra("torrent_file_index", queueTorrentFileIndex)
    } else {
      intent.removeExtra("torrent_file_index")
    }
    viewModel.calculateVideoHash(uri)

    // Extract and set the new file name
    fileName = getPlaylistItemByIndex(index)?.fileName?.takeIf { it.isNotBlank() }
      ?: networkTitle
      ?: getFileNameFromUri(uri)
    // Generate new media identifier for playback state
    legacyMediaIdentifier =
      if (networkFilePath != null && resolvedNetworkConnectionId != null) {
        "network_${resolvedNetworkConnectionId}_${networkFilePath.hashCode()}"
      } else if (isRemotePlaybackUri(uri)) {
        "${fileName}_${uri.toString().hashCode()}"
      } else {
        PlaybackIdentity.forUri(uri.toString())
      }
    mediaIdentifier =
      if (networkFilePath != null && resolvedNetworkConnectionId != null) {
        buildNetworkMediaIdentifier(resolvedNetworkConnectionId, networkFilePath)
      } else {
        getMediaIdentifierFromUri(uri, fileName)
      }

    // Set HTTP headers (including referer) for network streams
    setHttpHeadersForUri(uri)

    // Update playlist play history if this is a custom playlist
    playlistId?.takeUnless(::isAllVideosPlaylist)?.let { id ->
      lifecycleScope.launch(Dispatchers.IO) {
        val playlistItem = getPlaylistItemByUri(uri)
        val filePath =
          playlistItem?.filePath ?: filePathForUri(uri)

        runCatching {
          playlistRepository.updatePlayHistory(id, filePath)
          Log.d(TAG, "Updated playlist history for: $filePath in playlist $id")
        }.onFailure { e ->
          Log.e(TAG, "Error updating playlist history", e)
        }
      }
    }

    // Load the new video
    // Avoid blocking UI thread while mpv opens network streams (e.g., HLS).
    isAdvancingAtEof = true
    isReady = false
    viewModel.onVideoLoadStarted()

    startMediaLoad(playableUri, originalUri = uri.toString())

    // Update media title (this will trigger UI update)
    val shouldForceTitle =
      getPlaylistItemByIndex(index)?.fileName?.isNotBlank() == true ||
        !(uri.toString().lowercase().contains(".m3u8") || uri.toString().lowercase().contains(".m3u"))
    if (shouldForceTitle) {
      PlaybackSession.setPropertyString("force-media-title", fileName)
      viewModel.setMediaTitle(fileName)
    }

    // Update media session metadata and save recently played
    lifecycleScope.launch(Dispatchers.IO) {
      kotlinx.coroutines.delay(100) // Wait for MPV to load the file
      if (!isCurrentMediaRequest(requestGeneration)) return@launch
      withContext(Dispatchers.Main) {
        if (!isCurrentMediaRequest(requestGeneration)) return@withContext
        syncBackgroundPlaybackService(updateThumbnail = true)
        // Refresh playlist items to update the currently playing indicator
        viewModel.refreshPlaylistItems()
      }
      saveRecentlyPlayedForUri(uri, fileName)
    }
  }

  private fun syncBackgroundPlaybackService(updateThumbnail: Boolean) {
    if (!ownsPlaybackSession()) return
    val service = mediaPlaybackService ?: return
    val rawTitle = getPreferredCurrentTitle().ifBlank { fileName.ifBlank { getString(R.string.player_unknown_video) } }
    val title = FileTypeUtils.stripExtension(rawTitle)
    val currentQueueItem = PlaybackSession.queue.value.currentItem
    val notificationIdentifier = currentNotificationMediaIdentifier()
    val artist =
      currentQueueItem?.artist?.takeIf { it.isNotBlank() }
        ?: runCatching { PlaybackSession.getPropertyString("metadata/by-key/artist") }.getOrNull().orEmpty()
    val thumbnailKey = buildBackgroundThumbnailKey()
    val cachedThumbnail =
      if (thumbnailKey == lastBackgroundThumbnailKey) {
        lastBackgroundThumbnail
      } else {
        null
      }

    service.setMediaInfo(
      title = title,
      artist = artist,
      thumbnail = cachedThumbnail,
      uri = currentDurableMediaUri(),
      identifier = notificationIdentifier,
    )
    // Mirror playlist state into the service so the notification tap-intent can restore it
    service.setPlaylistInfo(isAudio = isAudioBackgroundPlayback())

    if (!updateThumbnail || !isReady || thumbnailKey.isBlank()) return
    if (thumbnailKey == lastBackgroundThumbnailKey || thumbnailKey == pendingBackgroundThumbnailKey) return

    backgroundServiceSyncJob?.cancel()
    pendingBackgroundThumbnailKey = thumbnailKey
    backgroundServiceSyncJob =
      lifecycleScope.launch {
        try {
          delay(150)
          val generatedThumbnail =
            withContext(Dispatchers.IO) {
              val source = currentQueueItem?.originalUri ?: currentPlayableUri
              if (isLocalArtworkSource(source)) {
                thumbnailRepository.getArtwork(source, isAudio = isCurrentPlaybackAudio(), widthPx = 480)
              } else {
                app.gyrolet.mpvrx.domain.thumbnail.EmbeddedArtworkResolver.decodeArtworkUri(
                  this@PlayerActivity,
                  currentQueueItem?.artworkUri,
                ) ?: runCatching { PlaybackSession.grabThumbnail(480) }.getOrNull()
              }
            }

          if (!ownsPlaybackSession() || !mpvInitialized || player.isExiting || isFinishing) return@launch
          if (thumbnailKey != buildBackgroundThumbnailKey()) return@launch

          lastBackgroundThumbnailKey = thumbnailKey
          lastBackgroundThumbnail = generatedThumbnail
          mediaPlaybackService?.setMediaInfo(
            title = title,
            artist = artist,
            thumbnail = generatedThumbnail,
            uri = currentDurableMediaUri(),
            identifier = notificationIdentifier,
          )
        } finally {
          if (pendingBackgroundThumbnailKey == thumbnailKey) pendingBackgroundThumbnailKey = null
        }
      }
  }

  private fun buildBackgroundThumbnailKey(): String {
    if (mediaIdentifier.isBlank()) return ""
    val artworkUri =
      PlaybackSession.queue.value.currentItem
        ?.artworkUri
        .orEmpty()
    val generator = browserPreferences.thumbnailGenerator.get()
    val cacheRevision = thumbnailRepository.cacheRevision.value
    return "$mediaIdentifier|$playlistIndex|$artworkUri|$generator|$cacheRevision"
  }

  /**
   * Get file name from URI (used for playlist items)
   */
  private fun getFileNameFromUri(uri: Uri): String {
    getDisplayNameFromUri(uri)?.let { return it }
    return extractFileNameFromUri(uri)
  }

  /**
   * Get the current video title for controls display.
   * Prefer an explicit intent title when one was supplied by the launcher.
   * For m3u/m3u8 streams, only uses MPV's media-title when it looks valid.
   */
  fun getTitleForControls(): String {
    PlaybackSession.queue.value.currentItem
      ?.title
      ?.takeIf {
        PlaybackSession.queue.value.isExplicitQueue && it.isNotBlank()
      }?.let { return it }

    getExplicitIntentTitle()?.let { return it }

    if (HttpUtils.shouldPreferResolvedMediaTitle(extractUriFromIntent(intent), fileName)) {
      PlaybackSession
        .getPropertyString("media-title")
        ?.takeIf { !HttpUtils.isLikelyJunkTitle(it) }
        ?.let { return it }
    }

    // For m3u/m3u8 streams, only trust MPV if it produced a real title.
    if (isCurrentStreamM3U()) {
      PlaybackSession
        .getPropertyString("media-title")
        ?.takeIf { !HttpUtils.isLikelyJunkTitle(it) }
        ?.let { return it }
    }
    return fileName.ifBlank { "Unknown Video" }
  }

  /**
   * Check if the currently playing media is an m3u or m3u8 stream.
   * Checks both the intent URI and the current playlist item if playing from a playlist.
   */
  private fun isCurrentStreamM3U(): Boolean {
    // First check the intent URI
    val uri = extractUriFromIntent(intent)
    if (uri != null && isUriM3U(uri)) {
      return true
    }

    // Also check the current playlist item if playing from a playlist
    if (playlist.isNotEmpty() && playlistIndex >= 0 && playlistIndex < playlist.size) {
      return isUriM3U(playlist[playlistIndex])
    }

    return false
  }

  /**
   * Check if a specific URI is an m3u or m3u8 file/stream.
   */
  private fun isUriM3U(uri: Uri): Boolean {
    val lowerUrl = uri.toString().lowercase()
    return lowerUrl.contains(".m3u8") ||
      lowerUrl.contains(".m3u") ||
      lowerUrl.endsWith(".m3u8") ||
      lowerUrl.endsWith(".m3u")
  }

  /**
   * Save recently played for a specific URI
   */
  private suspend fun saveRecentlyPlayedForUri(
    uri: Uri,
    name: String,
  ) {
    runCatching {
      val filePath =
        filePathForUri(uri)

      val isGenericStream =
        name.isBlank() ||
          name.equals("stream.mkv", ignoreCase = true) ||
          name.equals("stream", ignoreCase = true) ||
          name.equals("stream.mp4", ignoreCase = true) ||
          name.equals("stream.ts", ignoreCase = true)

      val resolvedName =
        if (isGenericStream) {
          getPlaylistItemByIndex(playlistIndex)?.fileName?.takeIf { it.isNotBlank() }
            ?: networkPlaylistTitles.getOrNull(playlistIndex)?.takeIf { it.isNotBlank() }
            ?: intent.getStringExtra("title")
            ?: name
        } else {
          name
        }

      // Get parsed video title from MPV
      val videoTitle =
        runCatching {
          PlaybackSession.getPropertyString("media-title")
        }.getOrNull()?.takeIf { it.isNotBlank() && it != resolvedName && !HttpUtils.isLikelyJunkTitle(it) }

      // Get duration and file size from MPV
      val duration =
        runCatching {
          (PlaybackSession.getPropertyDouble("duration") ?: 0.0).times(1000).toLong()
        }.getOrDefault(0L)

      val fileSize =
        runCatching {
          // Try multiple properties to get file size
          PlaybackSession.getPropertyDouble("file-size")?.toLong()
            ?: PlaybackSession.getPropertyDouble("stream-end")?.toLong()
            ?: 0L
        }.getOrDefault(0L)

      // Get video resolution from MPV
      val width =
        runCatching {
          PlaybackSession.getPropertyInt("width") ?: PlaybackSession.getPropertyInt("video-params/w") ?: 0
        }.getOrDefault(0)

      val height =
        runCatching {
          PlaybackSession.getPropertyInt("height") ?: PlaybackSession.getPropertyInt("video-params/h") ?: 0
        }.getOrDefault(0)

      val historyPlaylistId = playlistId?.takeUnless(::isAllVideosPlaylist)

      if (isSecureFolderLaunch) {
        Log.d(TAG, "Skipping recently-played save (playlist nav) for secure_folder launch: $filePath")
        return@runCatching
      }

      RecentlyPlayedOps.addRecentlyPlayed(
        filePath = filePath,
        fileName = resolvedName,
        videoTitle = videoTitle,
        duration = duration,
        fileSize = fileSize,
        width = width,
        height = height,
        launchSource = "playlist",
        playlistId = historyPlaylistId,
      )

      if (HttpUtils.isNetworkStream(uri) && !isJellyfinLaunchSource(intent)) {
        val streamTitle = videoTitle?.takeIf { !HttpUtils.isLikelyJunkTitle(it) } ?: resolvedName
        if (!HttpUtils.isLikelyJunkTitle(streamTitle)) {
          val _ =
            runCatching {
              networkStreamEntryRepository.saveNormalEntry(
                canonicalSourceUri = uri.toString(),
                fileName = streamTitle,
              )
            }
        }
      }

      Log.d(TAG, "Saved recently played (playlist): $filePath")
      Log.d(TAG, "  - fileName: $name")
      Log.d(TAG, "  - videoTitle: $videoTitle")
      Log.d(TAG, "  - duration: ${duration}ms")
      Log.d(TAG, "  - size: ${fileSize}B")
      Log.d(TAG, "  - resolution: ${width}x$height")
      Log.d(TAG, "  - playlistId: $historyPlaylistId")
    }.onFailure { e ->
      Log.e(TAG, "Error saving recently played for playlist item", e)
    }
  }

  private fun isJellyfinLaunchSource(sourceIntent: Intent): Boolean =
    sourceIntent.getStringExtra("launch_source") == "jellyfin_stream"

  /** Generates one collision-resistant identifier without including network credentials. */
  private fun getMediaIdentifier(
    intent: Intent,
    fileName: String,
  ): String {
    // Check if this is a network file played via proxy (SMB/WebDAV/FTP)
    // Use the stable network file path instead of the temporary proxy URL
    val networkFilePath = intent.getStringExtra("network_file_path")
    val networkConnectionId = intent.getLongExtra("network_connection_id", -1L)

    if (networkFilePath != null && networkConnectionId != -1L) {
      val identifier = buildNetworkMediaIdentifier(networkConnectionId, networkFilePath)
      return identifier
    }

    val sourceUri = extractUriFromIntent(intent)
    // SAF document URIs are canonical in the Play Store build: a provider path is not a
    // filesystem path and must use the identical playback key in the player and browser.
    if (app.gyrolet.mpvrx.BuildConfig.SCOPED_STORAGE_ONLY &&
      sourceUri?.scheme == "content" &&
      DocumentsContract.isDocumentUri(this, sourceUri)
    ) {
      return PlaybackIdentity.forUri(sourceUri.toString())
    }
    val localPath =
      intent.getStringExtra("local_media_path")?.takeIf { it.isNotBlank() }
        ?: sourceUri?.resolveLocalPath(this)
    localPath?.let {
      return PlaybackIdentity.forLocalPath(it)
    }

    intent.getStringExtra("media_identifier")?.takeIf { it.isNotBlank() }?.let { return it }

    val source = extractUriFromIntent(intent)?.toString() ?: parsePathFromIntent(intent) ?: fileName
    if (isTorrentSource(source, intent.type)) {
      val fileIndex = intent.getIntExtra("torrent_file_index", -1)
      return canonicalInfoHash(source)
        ?.let { infoHash -> PlaybackIdentity.forTorrent(infoHash, fileIndex) }
        ?: PlaybackIdentity.forUri("$source\u0000torrent-file:$fileIndex")
    }
    return NetworkPlaybackUri
      .parse(source)
      ?.let { reference -> PlaybackIdentity.forNetwork(reference.connectionId, reference.path.value) }
      ?: PlaybackIdentity.forUri(source)
  }

  private fun currentDurableMediaUri(): String? =
    PlaybackSession.queue.value.currentItem
      ?.originalUri ?: currentPlayableUri

  private fun currentNotificationMediaIdentifier(): String =
    PlaybackSession.queue.value.currentItem
      ?.stableId
      ?.takeIf { it.isNotBlank() } ?: mediaIdentifier

  /** Old keys remain readable once, then are copied to the v2 collision-resistant key. */
  private fun getLegacyMediaIdentifier(
    intent: Intent,
    fileName: String,
  ): String? {
    val explicitIdentifier = intent.getStringExtra("media_identifier")?.takeIf { it.isNotBlank() }
    val uri = extractUriFromIntent(intent)
    if (app.gyrolet.mpvrx.BuildConfig.SCOPED_STORAGE_ONLY &&
      uri?.scheme == "content" &&
      DocumentsContract.isDocumentUri(this, uri)
    ) {
      return PlaybackIdentity.forLocalPath(uri.toString())
    }
    val hasLocalPath =
      intent.getStringExtra("local_media_path")?.isNotBlank() == true ||
        uri?.resolveLocalPath(this) != null
    if (hasLocalPath) return uri?.toString()?.let(PlaybackIdentity::forUri) ?: explicitIdentifier
    if (explicitIdentifier?.startsWith("media:v2:") == true) return null
    val networkFilePath = intent.getStringExtra("network_file_path")
    val connectionId = intent.getLongExtra("network_connection_id", -1L)
    if (!networkFilePath.isNullOrBlank() && connectionId != -1L) {
      return "network_${connectionId}_${networkFilePath.hashCode()}"
    }
    if (uri != null && NetworkPlaybackUri.parse(uri.toString()) != null) return null
    // Local files must not use the bare filename as a legacy key — it is ambiguous when
    // multiple directories contain files with the same display name (issue #382).
    return if (uri != null && isRemotePlaybackUri(uri)) "${fileName}_${uri.toString().hashCode()}" else null
  }

  private fun loadNetworkPlaylistMetadata(intent: Intent) {
    networkPlaylistPaths = intent.getStringArrayListExtra("network_playlist_paths") ?: emptyList()
    networkPlaylistTitles =
      intent.getStringArrayListExtra("network_playlist_titles")
        ?: intent.getStringArrayListExtra("playlist_titles")
        ?: intent.getStringArrayListExtra("titles")
        ?: emptyList()
    networkPlaylistArtworkUrls =
      intent.getStringArrayListExtra("playlist_artwork_urls")
        ?: intent.getStringArrayListExtra("network_playlist_artwork_urls")
        ?: emptyList()
    networkPlaylistHeaders = emptyList()
    networkPlaylistConnectionId = intent.getLongExtra("network_playlist_connection_id", -1L)
  }

  private fun Bundle.toSavedPlaylistSelection(): SavedPlaylistSelection? {
    if (!containsKey(STATE_PLAYLIST_INDEX)) return null
    val index = getInt(STATE_PLAYLIST_INDEX, -1)
    val stableId = getString(STATE_PLAYLIST_STABLE_ID)?.takeIf { it.isNotBlank() }
    val originalUri = getString(STATE_PLAYLIST_ORIGINAL_URI)?.takeIf { it.isNotBlank() }
    return if (index >= 0 && (stableId != null || originalUri != null)) {
      SavedPlaylistSelection(index, stableId, originalUri)
    } else {
      null
    }
  }

  /** Resolves by identity first, with the saved numeric cursor as the final compatibility fallback. */
  private fun applyPendingSavedSelection(materializedPlaylist: List<Uri>): Boolean {
    val saved = pendingSavedPlaylistSelection ?: return false
    val matchingIndex =
      saved.index
        .takeIf { index -> materializedPlaylist.getOrNull(index)?.matches(saved) == true }
        ?: materializedPlaylist.indexOfFirst { uri -> uri.matches(saved) }.takeIf { it >= 0 }
        // A playlist can legitimately refresh URI spellings or stable-ID inputs between process
        // instances. The saved numeric cursor is the final fallback, never the stale launch index.
        ?: saved.index.takeIf { index -> index in materializedPlaylist.indices }
        ?: return false
    playlistIndex = matchingIndex
    Log.d(TAG, "Restored playlist item $matchingIndex from saved Activity state")
    return true
  }

  private fun Uri.matches(saved: SavedPlaylistSelection): Boolean {
    val uri = toString()
    return saved.originalUri == uri || saved.stableId == getMediaIdentifierFromUri(this, "")
  }

  private fun publishPlaylistToSession() {
    if (!ownsPlaybackSession()) return
    val existingQueueItems = PlaybackSession.queue.value.items
    val launchPosterUrl = intent.getStringExtra(MediaUtils.EXTRA_MEDIA_POSTER_URL)
    val launchMimeType = intent.type ?: "audio/*".takeIf { isKnownAudioLaunch(intent) }
    val items =
      playlist.mapIndexed { index, uri ->
        val databaseItem = playlistItems.getOrNull(index)
        val persistedNetworkReference = NetworkPlaybackUri.parse(uri.toString())
        val networkPath =
          networkPlaylistPaths.getOrNull(index)?.takeIf { it.isNotBlank() }
            ?: persistedNetworkReference?.path?.value
        val networkConnectionId =
          networkPlaylistConnectionId.takeIf { it != -1L }
            ?: persistedNetworkReference?.connectionId
        val networkSource =
          if (networkPath != null && networkConnectionId != null) {
            NetworkPlaybackSource(networkConnectionId, networkPath)
          } else {
            null
          }
        val title =
          databaseItem?.fileName?.takeIf { it.isNotBlank() }
            ?: networkPlaylistTitles.getOrNull(index)?.takeIf { it.isNotBlank() }
            ?: getFileNameFromUri(uri)
        val storedHeaders =
          databaseItem
            ?.userAgent
            ?.takeIf { it.isNotBlank() }
            ?.let { userAgent -> mapOf("User-Agent" to userAgent) }
            .orEmpty()
        val headers = buildMediaHeaders(uri, networkPlaylistHeaders.getOrNull(index).orEmpty(), storedHeaders)
        val existingItem =
          existingQueueItems.firstOrNull { it.originalUri == uri.toString() || it.playableUri == uri.toString() }

        PlaybackItem.fromUri(
          uri = uri.toString(),
          stableId =
            if (networkSource == null &&
              app.gyrolet.mpvrx.BuildConfig.SCOPED_STORAGE_ONLY &&
              uri.scheme == "content" &&
              DocumentsContract.isDocumentUri(this, uri)
            ) {
              PlaybackIdentity.forUri(uri.toString())
            } else if (networkSource == null) {
              uri.resolveLocalPath(this)?.let(PlaybackIdentity::forLocalPath)
            } else {
              null
            },
          title = title,
          artist = existingItem?.artist,
          mimeType =
            app.gyrolet.mpvrx.domain.archive.ZipArchiveMedia.entryPathOf(uri.toString())?.let { entry ->
              app.gyrolet.mpvrx.utils.storage.FileTypeUtils.getMimeTypeFromExtension(
                entry.substringAfterLast('.').lowercase(),
              )
            } ?: launchMimeType,
          headers = headers,
          networkSource = networkSource,
          playlistItemId = databaseItem?.id,
          artworkUri =
            databaseItem?.tvgLogo?.takeIf { it.isNotBlank() }
              ?: networkPlaylistArtworkUrls.getOrNull(index)?.takeIf { it.isNotBlank() }
              ?: existingItem?.artworkUri
              ?: (if (index == playlistIndex) launchPosterUrl else null),
          durationSeconds = existingItem?.durationSeconds,
          videoWidth = existingItem?.videoWidth ?: 0,
          videoHeight = existingItem?.videoHeight ?: 0,
        )
      }

    PlaybackSession.replaceQueue(
      items = items,
      currentIndex = playlistIndex,
      isExplicitQueue = true,
      isM3u = isM3uPlaylist,
    )
    PlaybackSession.setRepeatMode(viewModel.repeatMode.value)
    PlaybackSession.setShuffleEnabled(viewModel.shuffleEnabled.value)
  }

  private fun buildNetworkMediaIdentifier(
    connectionId: Long,
    filePath: String,
  ): String = PlaybackIdentity.forNetwork(connectionId, filePath)

  /**
   * Generate a unique identifier for this media from a URI and name.
   *
   * For local/offline files, uses fileName (display name or path).
   * For network URIs (http/https/rtmp/etc.), uses a hash of the URI string to distinguish different streams.
   */
  private fun getMediaIdentifierFromUri(
    uri: Uri,
    @Suppress("UNUSED_PARAMETER") fileName: String,
  ): String =
    (
      if (app.gyrolet.mpvrx.BuildConfig.SCOPED_STORAGE_ONLY &&
        uri.scheme == "content" &&
        DocumentsContract.isDocumentUri(this, uri)
      ) {
        PlaybackIdentity.forUri(uri.toString())
      } else {
        null
      }
    )
      ?: uri.resolveLocalPath(this)?.let(PlaybackIdentity::forLocalPath)
      ?: NetworkPlaybackUri
        .parse(uri.toString())
        ?.let { reference -> PlaybackIdentity.forNetwork(reference.connectionId, reference.path.value) }
      ?: PlaybackIdentity.forUri(uri.toString())

  private fun isRemotePlaybackUri(uri: Uri): Boolean =
    uri.scheme?.lowercase() in setOf("http", "https", "rtmp", "rtmps", "ftp", "rtsp", "mms")

  private fun isVideoListLaunchSource(launchSource: String): Boolean =
    launchSource == "video_list" ||
      launchSource == "recently_played_button" ||
      launchSource == "first_video_button"

  private fun normalizePlaylistFilePath(path: String): String = path.replace("\\", "/")

  private fun naturalSortFiles(files: List<File>): List<File> =
    files.sortedWith { first, second ->
      app.gyrolet.mpvrx.utils.sort.SortUtils.NaturalOrderComparator.DEFAULT
        .compare(first.name, second.name)
    }

  private suspend fun sortSiblingFilesForVideoList(files: List<File>): List<File> {
    val sortType = browserPreferences.videoSortType.get()
    val sortOrder = browserPreferences.videoSortOrder.get()

    val sortedFiles =
      when (sortType) {
        VideoSortType.Title -> naturalSortFiles(files)
        VideoSortType.Date -> files.sortedBy { it.lastModified() }
        VideoSortType.Size -> files.sortedBy { it.length() }
        VideoSortType.Duration -> {
          val fileByPath = files.associateBy { normalizePlaylistFilePath(it.absolutePath) }
          val sortedVideos =
            app.gyrolet.mpvrx.repository.MediaFileRepository
              .getVideosFromFiles(this@PlayerActivity, files)
              .let { videos ->
                app.gyrolet.mpvrx.utils.sort.SortUtils
                  .sortVideos(videos, sortType, sortOrder)
              }
          val resolvedFiles = sortedVideos.mapNotNull { video -> fileByPath[normalizePlaylistFilePath(video.path)] }
          if (resolvedFiles.isEmpty()) {
            naturalSortFiles(files)
          } else {
            val seenPaths = resolvedFiles.mapTo(mutableSetOf()) { normalizePlaylistFilePath(it.absolutePath) }
            resolvedFiles + naturalSortFiles(files.filter { normalizePlaylistFilePath(it.absolutePath) !in seenPaths })
          }
        }
      }

    return if (sortType == VideoSortType.Duration || sortOrder.isAscending) {
      sortedFiles
    } else {
      sortedFiles.reversed()
    }
  }

  private suspend fun resolveAutoPlaylistSiblingFiles(
    currentFile: File,
    launchSource: String,
  ): List<File> {
    val parentFolder = currentFile.parentFile ?: return emptyList()
    val isAudioTarget = isKnownAudioLaunch(intent) || FileTypeUtils.isAudioFile(currentFile)
    val includeAudio = browserPreferences.includeAudioBrowser.get()
    val minimumAudioDurationMs = browserPreferences.minimumAudioDurationSeconds.get() * 1000L
    val directMediaFiles =
      parentFolder
        .listFiles { file ->
          file.isFile &&
            !file.name.startsWith(".") &&
            (
              if (isAudioTarget) {
                FileTypeUtils.isAudioFile(file) &&
                  (
                    minimumAudioDurationMs == 0L ||
                      FileTypeUtils.getDurationMs(file) >= minimumAudioDurationMs
                  )
              } else {
                FileTypeUtils.isVideoFile(file)
              }
            )
        }?.toList()
        .orEmpty()

    if (!isVideoListLaunchSource(launchSource)) {
      return naturalSortFiles(directMediaFiles)
    }

    val currentFilePath = normalizePlaylistFilePath(currentFile.absolutePath)
    val fileByPath = directMediaFiles.associateBy { normalizePlaylistFilePath(it.absolutePath) }
    val sortedFromLibrary =
      app.gyrolet.mpvrx.repository.MediaFileRepository
        .getVideosInFolder(context, normalizePlaylistFilePath(parentFolder.absolutePath))
        .let { videos ->
          app.gyrolet.mpvrx.utils.sort.SortUtils.sortVideos(
            videos,
            browserPreferences.videoSortType.get(),
            browserPreferences.videoSortOrder.get(),
          )
        }.mapNotNull { video -> fileByPath[normalizePlaylistFilePath(video.path)] }

    return if (sortedFromLibrary.any { normalizePlaylistFilePath(it.absolutePath) == currentFilePath }) {
      sortedFromLibrary
    } else {
      sortSiblingFilesForVideoList(directMediaFiles)
    }
  }

  private suspend fun loadPlaylistById(
    pid: Int,
    sourceIntent: Intent,
    logPrefix: String,
    expectedGeneration: Long = mediaRequestGeneration,
  ) {
    if (isAllVideosPlaylist(pid)) {
      val isAudioTarget = sourceIntent.getBooleanExtra("media_library_audio", false) || isKnownAudioLaunch(sourceIntent)
      val mediaLibraryAudio = sourceIntent.getBooleanExtra("media_library_audio", false) || isAudioTarget
      val isMediaLibraryLaunch = sourceIntent.getStringExtra("launch_source") == "media_library" || isAudioTarget
      val allVideos =
        app.gyrolet.mpvrx.utils.sort.SortUtils.sortVideos(
          app.gyrolet.mpvrx.repository.MediaFileRepository
            .getAllVideos(
              context = this@PlayerActivity,
              includeAudioOverride = if (isMediaLibraryLaunch || isAudioTarget) true else null,
            ).let { media ->
              if (isMediaLibraryLaunch || isAudioTarget) {
                media.filter { it.isAudio == mediaLibraryAudio }
              } else {
                media.filter { !it.isAudio }
              }
            },
          browserPreferences.videoSortType.get(),
          browserPreferences.videoSortOrder.get(),
        )
      val playlistUris = allVideos.map { it.uri }
      val resolvedPath = parsePathFromIntent(sourceIntent)
      val resolvedUri = sourceIntent.dataString
      val derivedIndex =
        allVideos.indexOfFirst { video ->
          video.path == resolvedPath || video.uri.toString() == resolvedUri
        }
      val syntheticItems =
        allVideos.mapIndexed { index, video ->
          PlaylistItemEntity(
            id = index + 1,
            playlistId = ALL_VIDEOS_PLAYLIST_ID,
            filePath = video.path,
            fileName = video.displayName,
            position = index,
            addedAt = video.dateAdded * 1000L,
          )
        }
      val updatedAt =
        allVideos.maxOfOrNull { it.dateModified * 1000L } ?: System.currentTimeMillis()
      if (!isCurrentMediaRequest(expectedGeneration)) return

      withContext(Dispatchers.Main) {
        if (!isCurrentMediaRequest(expectedGeneration)) return@withContext
        playlistEntity = buildAllVideosPlaylistEntity(updatedAt = updatedAt)
        playlistItems = syntheticItems
        isM3uPlaylist = false
        playlist = playlistUris
        // Drop metadata synced from the temporary one-item launch queue (see auto-playlist path).
        networkPlaylistPaths = emptyList()
        networkPlaylistTitles = emptyList()
        networkPlaylistArtworkUrls = emptyList()
        networkPlaylistHeaders = emptyList()
        networkPlaylistConnectionId = -1L
        playlistWindowOffset = 0
        playlistTotalCount = playlistUris.size
        playlistIndex =
          derivedIndex.takeIf { it >= 0 }
            ?: playlistIndex.coerceIn(0, (playlistUris.lastIndex).coerceAtLeast(0))
        Log.d(TAG, "$logPrefix ${playlistUris.size} items from all-videos playlist")
        val restoringSavedSelection = pendingSavedPlaylistSelection != null
        if (restoringSavedSelection) {
          applyPendingSavedSelection(playlist)
          pendingSavedPlaylistSelection = null
        }
        publishPlaylistToSession()
        viewModel.refreshPlaylistItems()
        if (restoringSavedSelection && playlist.isNotEmpty()) {
          loadPlaylistItemInternal(playlistIndex, saveCurrentPlaybackState = false)
        }
      }
      return
    }

    val loadedPlaylist = playlistRepository.getPlaylistById(pid)
    val loadedItems = playlistRepository.getPlaylistItems(pid)
    val items =
      loadedItems.map {
        val path = M3UParser.normalizeLocalMediaReference(it.filePath)
        Uri.parse(path).takeIf { uri -> !uri.scheme.isNullOrBlank() } ?: Uri.fromFile(File(path))
      }
    val requestedPath = sourceIntent.getStringExtra("local_media_path")
    val requestedUri = sourceIntent.dataString
    // A selected item starts loading before this Room query finishes, temporarily creating a
    // one-item queue at index 0. Resolve from immutable launch identity so that temporary queue
    // observation cannot replace the actual selected position in the full playlist.
    val derivedIndex =
      loadedItems.indices.firstOrNull { index ->
        val storedPath = loadedItems[index].filePath
        storedPath == requestedPath || storedPath == requestedUri || items[index].toString() == requestedUri
      }
    val requestedIndex =
      derivedIndex
        ?: sourceIntent.getIntExtra("playlist_index", -1).takeIf { index -> index >= 0 }
    val totalCount = loadedItems.size
    if (!isCurrentMediaRequest(expectedGeneration)) return

    withContext(Dispatchers.Main) {
      if (!isCurrentMediaRequest(expectedGeneration)) return@withContext
      playlistEntity = loadedPlaylist
      playlistItems = loadedItems
      isM3uPlaylist = loadedPlaylist?.isM3uPlaylist == true
      playlist = items
      // Drop metadata synced from the temporary one-item launch queue (see auto-playlist path).
      networkPlaylistPaths = emptyList()
      networkPlaylistTitles = emptyList()
      networkPlaylistArtworkUrls = emptyList()
      networkPlaylistHeaders = emptyList()
      networkPlaylistConnectionId = -1L
      playlistIndex = if (items.isEmpty()) 0 else (requestedIndex ?: playlistIndex).coerceIn(items.indices)
      playlistWindowOffset = 0
      playlistTotalCount = totalCount
      Log.d(TAG, "$logPrefix all $totalCount items from playlist $pid (isM3U: $isM3uPlaylist)")
      val restoringSavedSelection = pendingSavedPlaylistSelection != null
      if (restoringSavedSelection) {
        applyPendingSavedSelection(playlist)
        pendingSavedPlaylistSelection = null
      }
      publishPlaylistToSession()
      viewModel.refreshPlaylistItems()
      if (restoringSavedSelection && playlist.isNotEmpty()) {
        loadPlaylistItemInternal(playlistIndex, saveCurrentPlaybackState = false)
      }
    }
  }

  private fun generatePlaylistFromFolder(currentPath: String) {
    if (intent.hasExtra(AudiobookPlayback.EXTRA_BOOK_ID)) return
    val expectedGeneration = mediaRequestGeneration
    lifecycleScope.launch(Dispatchers.IO) {
      generatePlaylistFromFolderInternal(currentPath, expectedGeneration)
    }
  }

  private suspend fun generatePlaylistFromFolderInternal(
    currentPath: String,
    expectedGeneration: Long = mediaRequestGeneration,
  ): Boolean =
    runCatching {
      val launchSource = intent.getStringExtra("launch_source") ?: ""
      val scopedUri =
        if (app.gyrolet.mpvrx.BuildConfig.SCOPED_STORAGE_ONLY) {
          Uri.parse(currentPath).takeIf { ScopedHiddenFolderScanner.isScopedFolder(it.toString()) }
            ?: intent.data?.takeIf { ScopedHiddenFolderScanner.isScopedFolder(it.toString()) }
        } else {
          null
        }
      val siblingUris =
        if (scopedUri != null) {
          val treeUri =
            DocumentsContract.buildTreeDocumentUri(
              scopedUri.authority,
              DocumentsContract.getTreeDocumentId(scopedUri),
            )
          val isAudioTarget = isKnownAudioLaunch(intent)
          val minimumAudioDurationMs = browserPreferences.minimumAudioDurationSeconds.get() * 1000L
          val videos =
            ScopedHiddenFolderScanner
              .getVideos(
                this,
                treeUri.toString(),
                includeAudio = isAudioTarget || browserPreferences.includeAudioBrowser.get(),
                grantedTreeUris = foldersPreferences.scopedHiddenFolderUris.get(),
              ).filter { video ->
                if (isAudioTarget) {
                  video.isAudio && (video.duration <= 0L || video.duration >= minimumAudioDurationMs)
                } else {
                  !video.isAudio || browserPreferences.includeAudioBrowser.get()
                }
              }
          app.gyrolet.mpvrx.utils.sort.SortUtils
            .sortVideos(
              videos,
              browserPreferences.videoSortType.get(),
              browserPreferences.videoSortOrder.get(),
            ).map { it.uri }
        } else {
          val currentFile = File(currentPath)
          if (!currentFile.exists()) return@runCatching false
          resolveAutoPlaylistSiblingFiles(currentFile, launchSource).map { it.toUri() }
        }
      if (siblingUris.size <= 1) return@runCatching false

      val newIndex =
        siblingUris.indexOfFirst {
          if (scopedUri != null) {
            it == scopedUri
          } else {
            normalizePlaylistFilePath(it.path.orEmpty()) == normalizePlaylistFilePath(File(currentPath).absolutePath)
          }
        }
      if (newIndex < 0) return@runCatching false
      if (!isCurrentMediaRequest(expectedGeneration)) return@runCatching false

      withContext(Dispatchers.Main) {
        if (!isCurrentMediaRequest(expectedGeneration)) return@withContext
        playlistEntity = null
        playlistItems = emptyList()
        isM3uPlaylist = false
        playlist = siblingUris
        // The temporary one-item queue already synced index-aligned metadata for the launched
        // file; clearing it stops its title/artwork from leaking onto the folder's first entry.
        networkPlaylistPaths = emptyList()
        networkPlaylistTitles = emptyList()
        networkPlaylistArtworkUrls = emptyList()
        networkPlaylistHeaders = emptyList()
        networkPlaylistConnectionId = -1L
        playlistIndex = newIndex
        val restoredSavedSelection = applyPendingSavedSelection(playlist)
        if (pendingSavedPlaylistSelection != null) pendingSavedPlaylistSelection = null
        publishPlaylistToSession()
        viewModel.refreshPlaylistItems()
        Log.d(TAG, "Auto-playlist generated: ${playlist.size} items")
        if (restoredSavedSelection) {
          loadPlaylistItemInternal(playlistIndex, saveCurrentPlaybackState = false)
        }
      }
      true
    }.onFailure { error ->
      if (error is CancellationException) throw error
      Log.e(TAG, "Failed to auto-generate playlist", error)
    }.getOrDefault(false)

  private suspend fun loadDynamicM3uPlaylist(
    uriString: String,
    sourceIntent: Intent,
    requestGeneration: Long,
  ): Boolean {
    val sourceHeaders =
      buildMediaHeaders(
        Uri.parse(uriString),
        PlaybackHttpHeaders.fromFlatPairs(sourceIntent.extras?.getStringArray("headers")),
      )
    val requestHeaders = buildPlaybackHeaders(Uri.parse(uriString), sourceHeaders)
    val userAgent = PlaybackHttpHeaders.userAgent(requestHeaders)
    val parseResult =
      when {
        uriString.startsWith("http://") || uriString.startsWith("https://") ->
          M3UParser.parseFromUrl(
            url = uriString,
            userAgent = userAgent,
            headers = requestHeaders,
            httpClient = networkHttpClient,
          )
        uriString.startsWith("content://") || uriString.startsWith("file://") ->
          M3UParser.parseFromUri(this, Uri.parse(uriString))
        else -> {
          val file = File(uriString)
          if (!file.isFile) return false
          M3UParser.parseFromStream(file.inputStream(), sourceUrl = file.toURI().toString())
        }
      }
    ensureCurrentMediaRequest(requestGeneration)

    if (M3UParser.shouldPlayHlsDirectly(parseResult)) {
      Log.d(TAG, "M3U source is an HLS media manifest; handing it directly to mpv")
      return false
    }

    if (parseResult is M3UParseResult.Success) {
      val items = parseResult.items
      if (items.isNotEmpty()) {
        withContext(Dispatchers.Main) {
          ensureCurrentMediaRequest(requestGeneration)
          isM3uPlaylist = true
          playlist = items.map { Uri.parse(it.url) }
          networkPlaylistTitles = items.map { it.title ?: extractFileNameFromUri(Uri.parse(it.url)) }
          networkPlaylistPaths = items.map { it.url }
          networkPlaylistHeaders =
            items.map { item ->
              buildMediaHeaders(
                Uri.parse(item.url),
                sourceHeaders,
                item.userAgent?.let { mapOf("User-Agent" to it) }.orEmpty(),
              )
            }
          playlistWindowOffset = 0
          playlistTotalCount = items.size

          Log.d(TAG, "Dynamically loaded M3U playlist with ${items.size} items")
          applyPendingSavedSelection(playlist)
          if (pendingSavedPlaylistSelection != null) pendingSavedPlaylistSelection = null
          publishPlaylistToSession()
          viewModel.refreshPlaylistItems()
        }
        return true
      }
    }
    return false
  }

  /**
   * Publish background ownership on Home too, so the service can take audio focus in onStartCommand.
   */
  private fun markPlaybackInBackground() {
    if (!isReady || fileName.isBlank()) return
    PlaybackSession.markBackground()
    isInBackgroundPlayback = true
    Log.d(TAG, "Background playback preserves the audio timeline while detached video is suspended")
  }

  /**
   * Restores video decoding when returning from background playback.
   */
  private fun enableVideoAfterBackground() {
    if (!player.isSurfaceReady) {
      Log.d(TAG, "Deferring video restoration until the playback surface is ready")
      return
    }

    // The session scopes the saved track to its media generation. An Activity-local track id can
    // belong to the previous file after screen-off autoplay and disable video in the new file.
    PlaybackSession.markForeground()
    isInBackgroundPlayback = false
  }

  companion object {
    private val USER_MPV_ASSET_LOCK = Any()

    /**
     * Intent action used to return playback result data to the calling activity.
     */
    private const val RESULT_INTENT = "app.gyrolet.mpvrx.ui.player.PlayerActivity.result"

    /**
     * Constant for "brightness not set".
     */
    private const val BRIGHTNESS_NOT_SET = -1f

    /**
     * Constant used when playback position is not set.
     */
    private const val POSITION_NOT_SET = 0

    /**
     * Maximum volume for MPV in percent.
     */
    private const val MAX_MPV_VOLUME = 100

    /**
     * Milliseconds-to-seconds conversion factor.
     */
    private const val MILLISECONDS_TO_SECONDS = 1000
    private const val RENDERER_RECOVERY_WAKE_TIMEOUT_MS = 20_000L

    // Without FongMi's OSD layer, mpv draws the statistics into the video Surface, under the YouTube
    // Ambient layer. While a page is open Ambient stays at this strength, so stats text in the
    // painted margins reads through.
    private const val AMBIENT_OPACITY_WITH_STATISTICS = 0.5f

    /**
     * Factor to divide subtitle and audio delays to convert from ms to seconds.
     */
    private const val DELAY_DIVISOR = 1000.0

    /**
     * Default playback speed (1.0 = normal).
     */
    private const val DEFAULT_PLAYBACK_SPEED = 1.0

    /**
     * Default subtitle speed (1.0 = normal).
     */
    private const val DEFAULT_SUB_SPEED = 1.0

    /** Local opens should finish quickly; this only catches a native load that stopped making progress. */
    private const val LOCAL_PLAYBACK_LOAD_TIMEOUT_MS = 20_000L

    /** Remote/proxied media gets enough time for authentication, connection and manifest resolution. */
    private const val NETWORK_PLAYBACK_LOAD_TIMEOUT_MS = 60_000L

    private const val PLAYBACK_LOAD_RETRY_DELAY_MS = 200L
    private const val MPV_CORE_RETRY_INTERVAL_MS = 250L
    private const val MPV_CORE_RETRY_TIMEOUT_MS = 10_000L
    private const val CORE_RECOVERY_WINDOW_MS = 30_000L
    private const val PLAYBACK_LOAD_ERROR_SETTLE_MS = 300L
    private const val MAX_PLAYBACK_LOAD_RETRIES = 1
    private const val POST_FIRST_FRAME_IO_DELAY_MS = 2_000L
    private const val DEFERRED_MPV_ASSET_SYNC_DELAY_MS = 5_000L
    private const val LOCKED_CONTROLS_DOUBLE_BACK_TIMEOUT_MS = 2_000L
    private const val MPV_ASSET_SYNC_PREFERENCES = "mpv_asset_sync"
    private const val LEGACY_FALLBACK_FONTS_DIRECTORY = "fallback-fonts"
    private const val LEGACY_FONTS_CONF_MARKER = "<!-- Written by mpvRx. Remove this line to keep your own changes. -->"
    private const val USER_MPV_ASSET_SELECTION = "user_mpv_asset_selection_v1"
    private const val USER_MPV_ASSET_SCRIPTS = "user_mpv_asset_scripts_v1"
    private val deferredUserMpvAssetRefreshStarted = AtomicBoolean(false)

    /**
     * General tag for logging from PlayerActivity.
     */
    const val TAG = "mpvrx"

    const val EXTRA_PREPARED_PLAYBACK_QUEUE = "prepared_playback_queue"
    const val EXTRA_PREPARED_PLAYBACK_TOKEN = "prepared_playback_token"
    const val EXTRA_PLAYER_PRESENTATION_VIDEO = "player_presentation_video"
    private const val EXTRA_SCRIPT_RUNTIME_RESTART = "script_runtime_restart"
    private const val EXTRA_CORE_RECOVERY_AT = "core_recovery_at"
    private const val EXTRA_SCRIPT_RESTORE_MEDIA_ID = "script_restore_media_id"
    private const val EXTRA_SCRIPT_RESTORE_POSITION = "script_restore_position"
    private const val EXTRA_SCRIPT_RESTORE_PAUSED = "script_restore_paused"
    const val EXTRA_VIDEO_WIDTH = "video_width"
    const val EXTRA_VIDEO_HEIGHT = "video_height"
    const val EXTRA_VIDEO_ROTATION = "video_rotation"

    // The browser starts the container probe on tap, so this mostly finds it finished already.
    private const val PREFETCHED_GEOMETRY_WAIT_MS = 200L
    private const val UNPREFETCHED_GEOMETRY_WAIT_MS = 80L
    private const val LATE_GEOMETRY_WAIT_MS = 2_000L

    /** Start playback at this many seconds in, overriding resume-from-history. Set by snapshot jumps. */
    const val EXTRA_START_POSITION_SECONDS = "start_position_seconds"
    private const val STATE_PLAYLIST_INDEX = "player_state_playlist_index"
    private const val STATE_PLAYLIST_STABLE_ID = "player_state_playlist_stable_id"
    private const val STATE_PLAYLIST_ORIGINAL_URI = "player_state_playlist_original_uri"
  }
}

/** Progress of the player shrinking itself into the mini player before it finishes. */
private enum class SheetCollapse { NONE, RUNNING, ARRIVED }
