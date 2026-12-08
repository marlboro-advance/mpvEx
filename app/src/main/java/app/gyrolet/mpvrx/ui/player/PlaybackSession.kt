/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.ui.player

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import app.gyrolet.mpvrx.BuildConfig
import app.gyrolet.mpvrx.R
import app.gyrolet.mpvrx.data.network.proxy.IcyCompatibilityProxy
import app.gyrolet.mpvrx.data.network.proxy.NetworkStreamingProxy
import app.gyrolet.mpvrx.data.network.proxy.XtreamStreamingProxy
import app.gyrolet.mpvrx.domain.network.NetworkPlaybackUri
import app.gyrolet.mpvrx.domain.network.XtreamPlaybackUri
import app.gyrolet.mpvrx.network.AndroidCookieJar
import app.gyrolet.mpvrx.preferences.AdvancedPreferences
import app.gyrolet.mpvrx.preferences.AudioChannels
import app.gyrolet.mpvrx.preferences.AudioPreferences
import app.gyrolet.mpvrx.preferences.DecoderPreferences
import app.gyrolet.mpvrx.preferences.MpvConfigControlledFeatures
import app.gyrolet.mpvrx.preferences.MpvConfigOverridePolicy
import app.gyrolet.mpvrx.preferences.PlayerPreferences
import app.gyrolet.mpvrx.presentation.crash.AppLogging
import app.gyrolet.mpvrx.ui.components.AppToast
import app.gyrolet.mpvrx.ui.player.ytdlp.YtdlpCookies
import app.gyrolet.mpvrx.utils.logging.Log
import app.gyrolet.mpvrx.utils.media.HttpUtils
import `is`.xyz.mpv.MPVLib
import `is`.xyz.mpv.MPVNode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

data class PlaybackSessionState(
  val phase: PlaybackPhase = PlaybackPhase.UNINITIALIZED,
  val generation: Long = 0L,
  val activeGeneration: Long = 0L,
  val surfaceAttached: Boolean = false,
  val paused: Boolean = true,
  val currentItem: PlaybackItem? = null,
  val error: String? = null,
  val youtubeAuthenticationRequired: Boolean = false,
  /** Why the current network media is waiting for data, or null while it plays (or is local). */
  val bufferingReason: BufferingReason? = null,
  /** Elapsed realtime of the first native PLAYBACK_RESTART for this load, not subsequent seeks. */
  val playbackStartedAtMs: Long? = null,
) {
  val isBuffering: Boolean
    get() = bufferingReason != null
}

/** What a playing network stream is waiting for. File opening is reported by the player screen. */
enum class BufferingReason {
  /** mpv paused playback until enough media is cached. */
  CACHE,

  /** A seek is waiting for the stream to deliver data at the new position. */
  SEEKING,
}

data class PlaybackPositionRestoreOverride(
  val positionSeconds: Double?,
  val paused: Boolean,
)

/** A native-backed property that remains safe to access before the libmpv core exists. */
class PlaybackProperty<T> internal constructor(
  internal val format: Int,
  private val reader: (String) -> T?,
) {
  private val states = ConcurrentHashMap<String, MutableStateFlow<T?>>()

  // One read-only view per property. Compose keys collection on the flow instance, so handing out a
  // new wrapper on every read restarted the collector each time the reading composable recomposed.
  private val views = ConcurrentHashMap<String, StateFlow<T?>>()

  operator fun get(property: String): StateFlow<T?> {
    views[property]?.let { return it }
    val candidate = MutableStateFlow<T?>(null)
    val existing = states.putIfAbsent(property, candidate)
    val state = existing ?: candidate
    if (existing == null) {
      PlaybackSession.observeProperty(property, format)
      state.value = reader(property)
    }
    return views.getOrPut(property) { state.asStateFlow() }
  }

  internal fun emit(
    property: String,
    value: T?,
  ) {
    states[property]?.value = value
  }

  internal fun cachedValue(property: String): T? = states[property]?.value

  internal fun reobserve() {
    states.forEach { (property, state) ->
      PlaybackSession.observeProperty(property, format)
      state.value = reader(property)
    }
  }
}

/**
 * The one process-wide owner of libmpv playback state.
 *
 * Android screens and the playback service may observe or control this object, but none of them
 * owns the native core. This makes rotation, PiP, background playback, and notification re-entry
 * attachment changes instead of competing create/destroy cycles.
 */
@Suppress("TooManyFunctions")
object PlaybackSession : MPVLib.EventObserver {
  private const val TAG = "PlaybackSession"
  private const val MAIN_THREAD_READ_TIMEOUT_MS = 2_000L
  private const val SPATIAL_AUDIO_LABEL = "mpvrx-spatial"

  // Increase side/mid ratio without adding peak gain: each row's absolute weights sum to 1.
  private const val SPATIAL_AUDIO_FILTER =
    "@mpvrx-spatial:lavfi=[pan=stereo|c0=0.85*c0-0.15*c1|c1=0.85*c1-0.15*c0]"
  private const val SKIP_SILENCE_LABEL = "mpvrx-skipsilence"

  // mpvlib's skipsilence filter shortens silence the way ExoPlayer's skip silence does.
  private const val SKIP_SILENCE_NAME = "skipsilence"
  private const val SKIP_SILENCE_FILTER = "@$SKIP_SILENCE_LABEL:$SKIP_SILENCE_NAME"
  private const val CROSSFADE_OPTION = "audio-crossfade"
  private const val CROSSFADE_NEXT_OPTION = "audio-crossfade-next"

  // How long before its duration eof-reached may come at the real end of a file.
  private const val END_OF_FILE_SLACK_SECONDS = 2.0
  private var spatialAudioObserverStarted = false
  private var appliedSpatialFilter: String? = null

  // Whether mpv holds the end of the playing song back to crossfade it into the song that load()
  // starts next (--audio-crossfade-next), and the crossfade's length.
  @Volatile private var crossfadeIntoNextLoad = false
  @Volatile private var crossfadeSeconds = 0.0
  private var selectedAutoEqProfile: AutoEqProfile? = null
  private var appliedAutoEqFilter: String? = null
  private var failedAutoEqGeneration: Long? = null
  private val autoEqUnavailableState = MutableStateFlow(false)
  internal val autoEqUnavailable: StateFlow<Boolean> = autoEqUnavailableState.asStateFlow()
  private val nativeEvents = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
  private var nativeObserver: NativeEventObserver? = null

  private class NativeEventObserver :
    MPVLib.EventObserver,
    MPVLib.LogObserver {
    @Volatile private var fileGeneration: Long? = null

    private fun enqueue(
      eventId: Int? = null,
      coreEvent: Boolean = false,
      action: () -> Unit,
    ) {
      val expectedGeneration = fileGeneration
      nativeEvents.launch {
        nativeLock.withLock {
          val completingStop =
            eventId == MPVLib.MpvEvent.MPV_EVENT_END_FILE &&
              (_state.value.phase == PlaybackPhase.STOPPING || supersededStopGeneration != 0L)
          if (nativeObserver === this@NativeEventObserver &&
            (
              coreEvent ||
                expectedGeneration == null ||
                expectedGeneration == _state.value.generation ||
                completingStop ||
                eventId == MPVLib.MpvEvent.MPV_EVENT_SHUTDOWN
            )
          ) {
            action()
          }
        }
      }
    }

    override fun eventProperty(property: String) = enqueue { PlaybackSession.eventProperty(property) }

    override fun eventProperty(
      property: String,
      value: Long,
    ) = enqueue { PlaybackSession.eventProperty(property, value) }

    override fun eventProperty(
      property: String,
      value: Boolean,
    ) = enqueue {
      PlaybackSession.eventProperty(property, value)
    }

    override fun eventProperty(
      property: String,
      value: String,
    ) = enqueue { PlaybackSession.eventProperty(property, value) }

    override fun eventProperty(
      property: String,
      value: Double,
    ) = enqueue { PlaybackSession.eventProperty(property, value) }

    override fun eventProperty(
      property: String,
      value: MPVNode,
    ) = enqueue(coreEvent = property == STATISTICS_STATE_PROPERTY) { PlaybackSession.eventProperty(property, value) }

    override fun logMessage(
      prefix: String,
      level: Int,
      text: String,
    ) {
      AppLogging.recordMpvMessage(prefix, level, text)
      if (prefix != "ytdl_hook" ||
        level > MPVLib.MpvLogLevel.MPV_LOG_LEVEL_ERROR ||
        !YtdlpCookies.isAuthenticationError(text)
      ) {
        return
      }
      val generation = fileGeneration ?: return
      enqueue {
        val current = _state.value
        if (current.generation == generation &&
          current.phase in setOf(PlaybackPhase.LOADING, PlaybackPhase.ERROR) &&
          current.currentItem?.let { item ->
            sequenceOf(item.originalUri, item.playableUri).any(YtdlpCookies::isYouTubeSource)
          } == true
        ) {
          updateState { it.copy(youtubeAuthenticationRequired = true) }
        }
      }
    }

    override fun event(
      eventId: Int,
      data: MPVNode,
    ) {
      if (eventId == MPVLib.MpvEvent.MPV_EVENT_START_FILE) fileGeneration = _state.value.generation
      enqueue(eventId) { PlaybackSession.event(eventId, data) }
      if (eventId == MPVLib.MpvEvent.MPV_EVENT_END_FILE) fileGeneration = null
    }
  }

  private fun unregisterNativeObserver() {
    val observer = nativeObserver ?: return
    nativeObserver = null
    MPVLib.removeObserver(observer)
    MPVLib.removeLogObserver(observer)
  }

  private val BUFFERING_STATUS_PROPERTIES =
    setOf("pause", "paused-for-cache", "seeking", "demuxer-via-network", "eof-reached")

  /** The current seek's target is already cached; see [seekTargetIsCachedLocked]. */
  @Volatile private var seekWaitsOnlyForDecoder = false
  private const val PLAYBACK_TRANSITION_AUDIO_RESTORE_DELAY_MS = 180L
  private const val PLAYBACK_TRANSITION_START_HOLD_FAILSAFE_MS = 1500L
  private const val AMBIENT_SHADER_PREFIX = "ambient_"
  private const val AMBIENT_SHADER_SUFFIX = ".glsl"
  private const val STATISTICS_REQUEST_PROPERTY = "user-data/mpvrx/statistics-request"
  private const val STATISTICS_STATE_PROPERTY = "user-data/mpvrx/statistics-state"
  private const val STATISTICS_ANDROID_PROPERTY = "user-data/mpvrx/statistics-android"
  private const val STATISTICS_LANGUAGE_PROPERTY = "user-data/mpvrx/statistics-language"

  @Volatile private var statisticsLocalizedContext: Context? = null
  private val statisticsErrorHandler =
    CoroutineExceptionHandler { _, error ->
      Log.e(TAG, "Statistics update failed", error)
    }
  private val statisticsCommands =
    CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1) + statisticsErrorHandler)
  private val statisticsDiagnostics = CoroutineScope(SupervisorJob() + Dispatchers.IO + statisticsErrorHandler)
  private var statisticsDiagnosticsJob: Job? = null
  private var sessionBatteryGeneration = 0L
  private var sessionBatteryBaseline: SessionBatteryReading? = null
  private var sessionBatteryBaselineJob: Job? = null
  internal val scrollableStatisticsPages = setOf(2, 4, 5, 7, 8, 9)
  private val statisticsStateLock = Any()
  private var statisticsRevision = 0L
  private var statisticsSelectionRequested = false
  private val visibleStatisticsPageState = MutableStateFlow(0)
  internal val visibleStatisticsPage: StateFlow<Int> = visibleStatisticsPageState.asStateFlow()
  private val TIMELINE_PROPERTIES =
    setOf(
      "time-pos",
      "duration",
      "playback-time",
      "playtime-remaining",
      "time-remaining",
      "percent-pos",
    )
  private val AUDIO_SUBTITLE_TRACK_PROPERTIES = setOf("aid", "sid", "secondary-sid")

  /**
   * Stronger libavformat probing only for local audio/video items whose library duration is
   * missing. This check never reads files or metadata and is therefore safe on the load path.
   * Network streams, archive entries, torrents and audiobooks keep their normal startup settings.
   */
  private fun shouldProbeMissingDuration(
    item: PlaybackItem,
    playableUri: String,
  ): Boolean {
    if ((item.durationSeconds ?: 0) > 0 || item.audiobook != null || item.torrentFileIndex != null) return false
    if (item.networkSource != null || item.declaredMediaKind() == DeclaredPlaybackMediaKind.UNKNOWN) return false
    if (app.gyrolet.mpvrx.domain.archive.ZipArchiveMedia
        .isPlaybackUri(item.originalUri)
    ) {
      return false
    }
    return playableUri.startsWith("/") ||
      playableUri.startsWith("file://", ignoreCase = true) ||
      playableUri.startsWith("content://", ignoreCase = true) ||
      playableUri.startsWith("fd://", ignoreCase = true)
  }

  /** URI schemes whose playback goes through a network protocol in libmpv. */
  private val STREAMING_OPTION_SCHEMES =
    setOf(
      "http",
      "https",
      "smb",
      "nfs",
      "ftp",
      "ftps",
      "sftp",
      "rtmp",
      "rtmps",
      "rtsp",
      "rtsps",
      "mms",
      "mmsh",
      "sctp",
      "gopher",
    )

  private enum class EndFileReason {
    EOF,
    STOP,
    QUIT,
    ERROR,
    REDIRECT,
    UNKNOWN,
  }

  private data class NetworkStreamRegistration(
    val proxy: NetworkStreamingProxy? = null,
    val xtreamProxy: XtreamStreamingProxy? = null,
    val icyProxy: IcyCompatibilityProxy? = null,
    val streamId: String,
    val archiveDescriptor: android.os.ParcelFileDescriptor? = null,
  )

  private data class ResolvedPlayable(
    val uri: String,
    val registration: NetworkStreamRegistration? = null,
  )

  /** The detach-time hwdec and vd-lavc-skipframe values, restored with the next renderer. */
  private data class DetachedDecoderOptions(
    val hwdec: String,
    val skipFrame: String,
  )

  /** A video selection belongs to one file, not to the Activity or its replacement Surface. */
  private data class SuspendedVideoTrack(
    val id: Int,
    val generation: Long,
  )

  private val nativeLock = ReentrantLock()

  // mpv_get_property waits for the core thread, which can sit behind a stuck AudioTrack binder
  // call for seconds. Main-thread reads go through one worker with a bounded wait instead of
  // freezing input until Android reports an ANR.
  private val mainThreadReadExecutor =
    Executors.newSingleThreadExecutor { runnable ->
      Thread(runnable, "mpv-main-read").apply { isDaemon = true }
    }
  private val stalledMainThreadRead = AtomicReference<Future<*>?>(null)
  private val advancedPreferences by lazy {
    org.koin.java.KoinJavaComponent
      .get<AdvancedPreferences>(AdvancedPreferences::class.java)
  }
  private val audioPreferences by lazy {
    org.koin.java.KoinJavaComponent
      .get<AudioPreferences>(AudioPreferences::class.java)
  }
  private val decoderPreferences by lazy {
    org.koin.java.KoinJavaComponent
      .get<DecoderPreferences>(DecoderPreferences::class.java)
  }
  private val playerPreferences by lazy {
    org.koin.java.KoinJavaComponent
      .get<PlayerPreferences>(PlayerPreferences::class.java)
  }
  private val observers = CopyOnWriteArraySet<MPVLib.EventObserver>()
  private val _state = MutableStateFlow(PlaybackSessionState())
  private val sleepTimerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

  @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
  private val teardownScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

  @Volatile private var pendingAsyncStopJob: Job? = null
  private var sleepTimerJob: Job? = null
  private val _sleepTimerRemaining = MutableStateFlow(0)
  val sleepTimerRemaining = _sleepTimerRemaining.asStateFlow()
  private val _sleepAtSongEnd = MutableStateFlow(false)
  val sleepAtSongEnd = _sleepAtSongEnd.asStateFlow()
  private var sleepTimerEofGeneration: Long? = null
  private val _queue = MutableStateFlow(PlaybackQueueState())
  private val _videoZoom = MutableStateFlow(0f)
  private val _videoPanX = MutableStateFlow(0f)
  private val _videoPanY = MutableStateFlow(0f)
  private val streamSequence = AtomicLong()
  private val observedProperties = mutableSetOf<Pair<String, Int>>()
  private val playbackTransitionAudioGuardHandler = Handler(Looper.getMainLooper())

  val state: StateFlow<PlaybackSessionState> = _state.asStateFlow()
  val queue: StateFlow<PlaybackQueueState> = _queue.asStateFlow()
  val videoZoom: StateFlow<Float> = _videoZoom.asStateFlow()
  val videoPanX: StateFlow<Float> = _videoPanX.asStateFlow()
  val videoPanY: StateFlow<Float> = _videoPanY.asStateFlow()

  fun setVideoTransformZoom(zoom: Float) {
    _videoZoom.value = zoom
  }

  fun setVideoTransformPan(
    x: Float,
    y: Float,
  ) {
    _videoPanX.value = x
    _videoPanY.value = y
  }

  @Volatile
  private var initialized = false
  private var nativeCoreReady = false

  private var pendingEofSeekGeneration: Long? = null
  private var applicationContext: Context? = null
  private var desiredVideoOutput = "gpu"
  private var activeCoreConfigurationKey: String? = null
  private var activeUserScriptsKey: String? = null

  // FongMi build: user scripts mpvRx loaded itself, by entry name, with their mpv client ids.
  private var managesUserScripts = false
  private val loadedUserScripts = linkedMapOf<String, Long>()
  private var loadedUserScriptsLocation: String? = null
  private var attachedSurfaceOwner: Any? = null
  private var attachedSurfaceWidth = 0
  private var attachedSurfaceHeight = 0
  private var surfaceAttachmentToken = 0L
  private var rendererOutputReady = false
  private val surfaceCallbackHandler = Handler(Looper.getMainLooper())
  private var activeNetworkStream: NetworkStreamRegistration? = null
  private val auxiliaryNetworkStreams = linkedMapOf<String, NetworkStreamRegistration>()
  private var suspendedVideoTrack: SuspendedVideoTrack? = null

  /** Decoder options replaced while a kept video track has no renderer; restored with the next one. */
  private var detachedDecoderRestore: DetachedDecoderOptions? = null
  private var deferredVideoSelectionGeneration: Long? = null
  private var pendingStopClearQueue = false
  private var supersededStopGeneration = 0L
  private var desiredPaused = true
  private var loadedGeneration = 0L
  private var loadedPlaybackItem: PlaybackItem? = null
  private var loadedAudiobookDurationMs = 0L
  private var loadedAudiobookEnded = false
  private var speedBeforeAudiobook: Float? = null
  private var attachedOsdOwner: Any? = null
  private val osdOverlayAttachedState = MutableStateFlow(false)

  /**
   * FongMi build: mpv draws subtitles, statistics and OSD on the player's own layer above YouTube
   * Ambient and the album art, instead of into the video Surface underneath them.
   */
  internal val osdOverlayAttached: StateFlow<Boolean> = osdOverlayAttachedState.asStateFlow()
  private var appliedDolbyVisionOutput: String? = null
  private var defaultUserAgent: String? = null
  private var pendingPositionRestoreGeneration = 0L
  private var pendingPositionRestoreOverride: Pair<Long, PlaybackPositionRestoreOverride>? = null
  private var shutdownPositionRestore: Pair<String, PlaybackPositionRestoreOverride>? = null
  private var initialPositionGeneration = 0L
  private var playbackTransitionAudioGuardToken = 0L
  private var playbackTransitionAudioGuardPreviousMute: Boolean? = null
  private var playbackTransitionAudioGuardCanRestore = false
  private var playbackTransitionStartHold = false
  private val activeAmbientShaderPaths = linkedSetOf<String>()
  private var desiredAmbientScaleX = 1.0
  private var desiredAmbientScaleY = 1.0

  // Logical video transforms remain available to gestures while Ambient owns the OUTPUT canvas.
  private var ambientVideoTransform: MutableMap<String, Double>? = null

  @Volatile var isAmbientShaderActive: Boolean = false
    private set
  private var youTubeAmbientSubtitleMargins: Pair<Long, String>? = null
  private val ambientTransformProperties = setOf("video-zoom", "video-pan-x", "video-pan-y")
  private var streamingOptionsApplied = false
  private var appliedUserAgent: String? = null
  private var defaultHttpHeaderFields: String? = null
  private var appliedHttpHeaderFields: String? = null
  private var defaultRequestHeaders: Map<String, String> = emptyMap()

  val isInitialized: Boolean
    get() = initialized

  fun invalidateCoreConfiguration() {
    nativeLock.withLock { activeCoreConfigurationKey = null }
  }

/**
   * Whether a core built for [currentKey] must be recreated for a changed user-script selection.
   *
   * [AdvancedPreferences.USER_SCRIPTS_DISABLED] can never mismatch: [initialize] stores that exact
   * key for a core created with scripts off, so this answers `false` without taking [nativeLock].
   * The open path calls this on the main thread before the core exists, where acquiring the lock
   * would contend with the MPV event thread for a decision that is already known.
   */
  internal fun userScriptsNeedReload(currentKey: String): Boolean {
    if (currentKey == AdvancedPreferences.USER_SCRIPTS_DISABLED) return false
    return nativeLock.withLock { initialized && activeUserScriptsKey != currentKey }
  }

  /**
   * FongMi build, right after init with `load-scripts=no`: loads the user scripts mpv would have
   * auto-loaded, keeping their client ids so a selection change can unload them. mpv.conf can turn
   * auto-loading back on; mpv has then loaded them itself and changes keep restarting the core.
   */
  internal fun loadManagedUserScripts(
    entries: List<java.io.File>,
    location: String,
  ) {
    withReadyCore(Unit) {
      managesUserScripts = FongMiMpv.isBuildSupported && MPVLib.getPropertyString("load-scripts") == "no"
      if (managesUserScripts) syncManagedUserScriptsLocked(entries, location)
    }
  }

  /** Whether user-script changes can be applied to the running core. */
  internal val managesUserScriptsLive: Boolean
    get() = nativeLock.withLock { initialized && managesUserScripts }

  /** Unlike [userScriptsNeedReload], also reports switching scripts off. */
  internal fun userScriptsDiffer(currentKey: String): Boolean =
    nativeLock.withLock { initialized && activeUserScriptsKey != currentKey }

  /**
   * Unloads scripts that left [entries] and loads the new ones, then records [userScriptsKey] as
   * the running selection. A changed scripts [location] reloads every script, since equal names
   * may now hold different files.
   */
  internal fun syncManagedUserScripts(
    entries: List<java.io.File>,
    location: String,
    userScriptsKey: String,
  ): Boolean =
    withReadyCore(false) {
      if (!initialized || !managesUserScripts) return@withReadyCore false
      syncManagedUserScriptsLocked(entries, location)
      val previous = activeUserScriptsKey
      activeUserScriptsKey = userScriptsKey
      // The core key embeds the selection (MPVView.initializeCoreSession); keep its other parts.
      activeCoreConfigurationKey =
        activeCoreConfigurationKey?.let { key ->
          val segment = "|scripts=$previous|"
          if (previous != null && segment in key) key.replace(segment, "|scripts=$userScriptsKey|") else null
        }
      true
    }

  private fun syncManagedUserScriptsLocked(
    entries: List<java.io.File>,
    location: String,
  ) {
    val wanted = entries.associateBy { it.name }
    val reloadAll = loadedUserScriptsLocation != null && loadedUserScriptsLocation != location
    val iterator = loadedUserScripts.entries.iterator()
    while (iterator.hasNext()) {
      val (name, clientId) = iterator.next()
      if (reloadAll || name !in wanted) {
        // Shutdown is queued; mpv drops the script's bindings and overlays as its client ends.
        runCatching { MPVLib.command("unload-script", clientId.toString()) }
          .onFailure { Log.w(TAG, "Could not unload script $name", it) }
        iterator.remove()
      }
    }
    wanted.forEach { (name, file) ->
      if (name in loadedUserScripts) return@forEach
      val clientId =
        runCatching { MPVLib.commandNode("load-script", file.absolutePath)?.get("client_id")?.asInt() }.getOrNull()
      if (clientId != null && clientId > 0) {
        loadedUserScripts[name] = clientId
      } else {
        Log.w(TAG, "Could not load script $name")
      }
    }
    loadedUserScriptsLocation = location
  }

  fun reloadMpvConfig(configPath: String): Boolean =
    nativeLock.withLock {
      activeCoreConfigurationKey = null
      if (!initialized) return@withLock false
      runCatching {
        // A live core may still carry the previous item's credentials. Clear the header/referrer
        // options before reloading, so removed config values and per-item credentials cannot linger.
        MPVLib.setPropertyString("user-agent", defaultUserAgent.orEmpty())
        MPVLib.setPropertyString("http-header-fields", "")
        MPVLib.setPropertyString("referrer", "")
        MPVLib.command("load-config-file", configPath)
        captureHttpDefaultsLocked()
        true
      }.onFailure { error ->
        Log.e(TAG, "Failed to reload mpv.conf", error)
      }.getOrDefault(false)
    }

  /** Config defaults first, explicit per-media headers next, generated fallbacks last. */
  internal fun resolveHttpHeaders(
    playableUri: String,
    vararg sources: Map<String, String>,
  ): Map<String, String> =
    nativeLock.withLock {
      val uri = Uri.parse(playableUri)
      // Radio mounts bypass yt-dlp, so its browser UA (the sideload default) must not reach them.
      val userAgent = if (HttpUtils.isDirectRadioUrl(uri)) HttpUtils.DIRECT_RADIO_USER_AGENT else defaultUserAgent
      val headers =
        PlaybackHttpHeaders.withDefault(
          PlaybackHttpHeaders.merge(defaultRequestHeaders, *sources),
          "User-Agent",
          userAgent,
        )
      if (playableUri.startsWith("http://", ignoreCase = true) ||
        playableUri.startsWith("https://", ignoreCase = true)
      ) {
        PlaybackHttpHeaders.withDefault(headers, "Referer", HttpUtils.extractRefererDomain(uri))
      } else {
        headers
      }
    }

  private fun captureHttpDefaultsLocked() {
    defaultUserAgent = MPVLib.getPropertyString("user-agent")
    appliedUserAgent = defaultUserAgent
    defaultHttpHeaderFields = MPVLib.getPropertyString("http-header-fields").orEmpty()
    appliedHttpHeaderFields = defaultHttpHeaderFields
    // Read the native list rather than splitting its string representation: header values may
    // contain commas, and mpv has already handled config quoting, includes and list operations.
    val headers =
      PlaybackHttpHeaders.fromHeaderFields(
        MPVLib.getPropertyNode("http-header-fields")?.toObject<List<String>>(Json).orEmpty(),
      )
    defaultRequestHeaders = PlaybackHttpHeaders.withDefault(headers, "Referer", MPVLib.getPropertyString("referrer"))
  }

  val propInt = PlaybackProperty(MPVLib.MpvFormat.MPV_FORMAT_INT64, ::getPropertyInt)
  val propLong = PlaybackProperty(MPVLib.MpvFormat.MPV_FORMAT_INT64, ::getPropertyLong)
  val propBoolean = PlaybackProperty(MPVLib.MpvFormat.MPV_FORMAT_FLAG, ::getPropertyBoolean)
  val propDouble = PlaybackProperty(MPVLib.MpvFormat.MPV_FORMAT_DOUBLE, ::getPropertyDouble)
  val propFloat = PlaybackProperty(MPVLib.MpvFormat.MPV_FORMAT_DOUBLE, ::getPropertyFloat)
  val propString = PlaybackProperty(MPVLib.MpvFormat.MPV_FORMAT_STRING, ::getPropertyString)
  val propNode = PlaybackProperty(MPVLib.MpvFormat.MPV_FORMAT_NODE, ::getPropertyNode)

  private fun <T> cachedPropertyOnMain(
    cache: PlaybackProperty<T>,
    property: String,
  ): T? = if (Looper.myLooper() === Looper.getMainLooper()) cache.cachedValue(property) else null

  /** Returns true when this call created the core, false when it was already alive. */
  fun initialize(
    context: Context,
    configDir: String,
    cacheDir: String,
    coreConfigurationKey: String,
    initOptions: () -> Unit,
    postInitOptions: () -> Unit,
    observeProperties: () -> Unit,
    userScriptsKey: String? = null,
    ownerIsActive: () -> Boolean = { true },
  ): Result<Boolean> =
    runCatching {
      pendingAsyncStopJob?.let { job ->
        if (job.isActive) runBlocking { withTimeoutOrNull(3_000L) { job.join() } }
      }
      nativeLock.withLock {
        if (!ownerIsActive()) throw CancellationException("Playback owner changed before initialization")
        if (initialized && activeCoreConfigurationKey == coreConfigurationKey) {
          return@withLock false
        }
        if (initialized) {
          Log.i(TAG, "Playback core configuration changed; recreating the libmpv core")
          destroyLocked()
        }

        applicationContext = context.applicationContext
        appliedSpatialFilter = null
        appliedAutoEqFilter = null
        failedAutoEqGeneration = null
        autoEqUnavailableState.value = false
        nativeCoreReady = false
        resetStatisticsState()
        observedProperties.clear()
        suspendedVideoTrack = null
        detachedDecoderRestore = null
        rendererOutputReady = false
        deferredVideoSelectionGeneration = null
        pendingStopClearQueue = false
        supersededStopGeneration = 0L
        desiredPaused = true
        loadedGeneration = 0L
        defaultUserAgent = null
        defaultRequestHeaders = emptyMap()
        appliedUserAgent = null
        defaultHttpHeaderFields = null
        appliedHttpHeaderFields = null
        pendingPositionRestoreGeneration = 0L
        pendingPositionRestoreOverride = null
        initialPositionGeneration = 0L
        clearPlaybackTransitionAudioGuardLocked(restoreMute = false)
        resetAmbientShaderTrackingLocked()
        updateState { it.copy(phase = PlaybackPhase.INITIALIZING, error = null) }
        var coreCreated = false
        try {
          MPVLib.create(context.applicationContext)
          coreCreated = true
          // Logging first: mpv starts delivering messages inside init(), including mpv.conf and
          // script errors, and drops them when no log observer is attached yet.
          val observer = NativeEventObserver().also { nativeObserver = it }
          MPVLib.addLogObserver(observer)
          MPVLib.setOptionString("config", "yes")
          MPVLib.setOptionString("config-dir", configDir)
          MPVLib.setOptionString("gpu-shader-cache-dir", cacheDir)
          MPVLib.setOptionString("icc-cache-dir", cacheDir)
          // Keep app defaults before initialization. libmpv then parses the native mpv.conf once
          // during init, preserving its profiles, includes and quoting without runtime replay.
          initOptions()
          MPVLib.init()
          // Runtime properties do not exist between MPVLib.create() and MPVLib.init(). Keep option
          // writes available in that window, but permit property reads only from this point on.
          nativeCoreReady = true
          // Preserve the effective default after mpv.conf has been parsed. Per-media request
          // headers may temporarily override it, but must not leak into the next item.
          captureHttpDefaultsLocked()
          postInitOptions()
          MPVLib
            .getPropertyString("vo")
            ?.takeIf { it.isNotBlank() && it != "null" }
            ?.let { desiredVideoOutput = it }
          MPVLib.setPropertyString("vo", "null")
          MPVLib.setPropertyString("force-window", "no")
          MPVLib.setPropertyString("idle", "yes")
          MPVLib.addObserver(observer)
          reobserveTrackedProperties()
          observeProperties()
          initialized = true
          observeProperty(STATISTICS_STATE_PROPERTY, MPVLib.MpvFormat.MPV_FORMAT_NODE)
          observeProperty("audio-params", MPVLib.MpvFormat.MPV_FORMAT_NODE)
          observeProperty("audio-out-params", MPVLib.MpvFormat.MPV_FORMAT_NODE)
          startSpatialAudioObserverLocked()
          activeCoreConfigurationKey = coreConfigurationKey
          activeUserScriptsKey = userScriptsKey
          updateState { it.copy(phase = PlaybackPhase.IDLE, paused = true, error = null) }
          true
        } catch (error: Throwable) {
          val _ = runCatching { unregisterNativeObserver() }
          if (coreCreated) {
            val _ = runCatching { MPVLib.destroy() }
          }
          initialized = false
          nativeCoreReady = false
          resetStatisticsState()
          activeCoreConfigurationKey = null
          activeUserScriptsKey = null
          suspendedVideoTrack = null
          deferredVideoSelectionGeneration = null
          pendingStopClearQueue = false
          supersededStopGeneration = 0L
          desiredPaused = true
          loadedGeneration = 0L
          defaultUserAgent = null
          defaultRequestHeaders = emptyMap()
          appliedUserAgent = null
          pendingPositionRestoreGeneration = 0L
          pendingPositionRestoreOverride = null
          initialPositionGeneration = 0L
          clearPlaybackTransitionAudioGuardLocked(restoreMute = false)
          resetAmbientShaderTrackingLocked()
          updateState {
            it.copy(
              phase = PlaybackPhase.ERROR,
              error = error.message ?: error.javaClass.simpleName,
            )
          }
          throw error
        }
      }
    }

  fun bindSurface(
    surface: Surface,
    width: Int? = null,
    height: Int? = null,
    owner: Any,
    ownerIsActive: () -> Boolean = { true },
    onRendererReady: (() -> Unit)? = null,
    onRendererFailed: (() -> Unit)? = null,
    hostsDirectOutput: Boolean = false,
  ): Boolean =
    withCore(default = false) {
      if (!ownerIsActive() || !surface.isValid) {
        Log.w(TAG, "Skipping stale/invalid Android Surface attachment: valid=${surface.isValid}")
        return@withCore false
      }

      val targetWidth = width?.takeIf { it > 0 } ?: return@withCore false
      val targetHeight = height?.takeIf { it > 0 } ?: return@withCore false
      // Only the full player lays out MediaCodec embed's Surface and, on FongMi, gives it the
      // subtitle overlay it waits for. Other Surfaces (mini player, external display) use gpu.
      val videoOutput =
        if (desiredVideoOutput == MediaCodecEmbed.VO && !hostsDirectOutput) "gpu" else desiredVideoOutput
      // Both vo and wid changes seek the whole file when a video track is selected. Finish
      // deselecting video before either changes, including direct fullscreen/mini-player handoffs.
      // AudioTrack and its clock stay running while the video decoder/output are replaced.
      // With no Surface attached there is no handoff: a track kept across the Surface loss stays
      // selected so its read-ahead cache is still there when this output comes up.
      detachRendererSurfaceLocked(surfaceLost = !_state.value.surfaceAttached)
      val token = ++surfaceAttachmentToken
      MPVLib.attachSurface(surface)
      MPVLib.setPropertyString("android-surface-size", "${targetWidth}x$targetHeight")
      attachedSurfaceWidth = targetWidth
      attachedSurfaceHeight = targetHeight
      attachedSurfaceOwner = owner
      updateState { it.copy(surfaceAttached = true) }

      // The initial JNI attachSurface() queues wid through mpv_set_option. The
      // playback thread can run before mpv has consumed that option, producing
      // "Missing surface pointer", dropping the video track and a permanent black screen.
      // Never request gpu-next or select a video decoder until wid is observable.
      nativeEvents.launch {
        var activated = false
        try {
          // Waking a suspended process/driver can take longer than a second. Readiness has one
          // owner here; a separate View timer must not give up before this job finishes.
          repeat(300) { attempt ->
            // A ready native window should take the direct attach/load path. Yield only after
            // an unsuccessful check; retain bounded retries for slow drivers and handoffs.
            if (attempt > 0) delay(16)
            val ready =
              nativeLock.withLock {
                if (token != surfaceAttachmentToken ||
                  attachedSurfaceOwner !== owner ||
                  !_state.value.surfaceAttached ||
                  !surface.isValid ||
                  !initialized
                ) {
                  return@withLock null
                }
                if (_state.value.phase == PlaybackPhase.STOPPING) return@withLock false
                // The JNI Int accessor truncates int64 values. wid is a native reference,
                // so its low 32 bits must never decide whether the Surface is attached.
                val windowId = MPVLib.getPropertyString("wid")?.toLongOrNull() ?: 0L
                if (windowId == 0L || windowId == -1L) return@withLock false
                // FongMi's direct MediaCodec output fails to start without its OSD Surface. The OSD
                // layer is a TextureView, which gets its Surface in the same frame's draw pass, just
                // after a SurfaceView video Surface.
                if (videoOutput == MediaCodecEmbed.VO &&
                  DolbyVisionDirect.isBuildSupported &&
                  attachedOsdOwner == null
                ) {
                  return@withLock false
                }

                val activated =
                  runCatching {
                    // wid is observable: a kept track may use the hardware decoder and decode every
                    // frame again. Before vo, which mediacodec_embed cannot initialize without it.
                    restoreAttachedVideoDecoderLocked()
                    MPVLib.setPropertyString("vo", videoOutput)
                    MPVLib.setPropertyString("force-window", "yes")
                    // Readiness is "Surface bound and wid applied", not "a video output object
                    // exists". mpv creates the output itself once a load or a video-track
                    // selection gives it something to configure. When the previous output was
                    // destroyed (video_out == null), no idle event creates one, and re-setting
                    // the same vo / force-window values is a no-op in mpv's option layer, so a
                    // current-vo readback gate could only pass after a load — while the load
                    // path waits for this flag. That circular wait was the 5 s reopen stall.
                    // Video selection stays the final step, after JNI's window is observable
                    // and the output is requested; the selection is what makes mpv build the
                    // output. current-vo is logged only as a diagnostic for that distinction.
                    rendererOutputReady = true
                    restoreSuspendedVideoTrackLocked()
                    applyDeferredVideoSelectionLocked()
                    Log.d(
                      TAG,
                      "Android renderer ready: generation=${_state.value.generation}, wid=$windowId, " +
                        "current-vo=${MPVLib.getPropertyString("current-vo")}",
                    )
                  }.onFailure {
                    rendererOutputReady = false
                    Log.e(TAG, "Could not activate video output after Surface attachment", it)
                  }
                activated.isSuccess
              }
            if (ready == null) return@launch
            if (ready) {
              activated = true
              onRendererReady?.let { callback ->
                surfaceCallbackHandler.post {
                  val stillCurrent =
                    nativeLock.withLock {
                      token == surfaceAttachmentToken && attachedSurfaceOwner === owner && rendererOutputReady
                    }
                  if (stillCurrent) callback()
                }
              }
              return@launch
            }
          }
        } finally {
          if (!activated) {
            val detached =
              nativeLock.withLock {
                if (token != surfaceAttachmentToken || attachedSurfaceOwner !== owner || !initialized) {
                  false
                } else {
                  // A failed bind must be retryable. Leaving surfaceAttached=true strands every
                  // later ensureSurfaceAttached() call behind an attachment that never became ready.
                  detachRendererSurfaceLocked(surfaceLost = true)
                  true
                }
              }
            if (detached) {
              Log.e(TAG, "Native Android renderer did not become ready; released failed attachment")
              onRendererFailed?.let { callback -> surfaceCallbackHandler.post { callback() } }
            }
          }
        }
      }
      Log.d(
        TAG,
        "Android Surface attached; waiting for native window: generation=${_state.value.generation}, " +
          "phase=${_state.value.phase}, size=${attachedSurfaceWidth}x$attachedSurfaceHeight",
      )
      true
    }

  fun resizeSurface(
    width: Int,
    height: Int,
    owner: Any,
  ): Boolean =
    withCore(default = false) {
      if (width <= 0 || height <= 0 || attachedSurfaceOwner !== owner || !_state.value.surfaceAttached) {
        return@withCore false
      }
      if (width == attachedSurfaceWidth && height == attachedSurfaceHeight) return@withCore true
      MPVLib.setPropertyString("android-surface-size", "${width}x$height")
      attachedSurfaceWidth = width
      attachedSurfaceHeight = height
      if (_state.value.paused) {
        val token = surfaceAttachmentToken
        // EGL can finish a resize after the first paused redraw has already been submitted.
        // Redraw once after the window settles so its old-sized buffer is not left scaled/cropped.
        // This also covers the mini player; a detached/replaced window cancels the work by token.
        surfaceCallbackHandler.postDelayed({
          nativeLock.withLock {
            if (nativeCoreReady &&
              rendererOutputReady &&
              surfaceAttachmentToken == token &&
              attachedSurfaceOwner === owner &&
              attachedSurfaceWidth == width &&
              attachedSurfaceHeight == height &&
              _state.value.paused
            ) {
              redrawVideoFrame()
            }
          }
        }, 150L)
      }
      true
    }

  fun isSurfaceAttachedTo(owner: Any): Boolean =
    nativeLock.withLock { _state.value.surfaceAttached && attachedSurfaceOwner === owner }

  /**
   * Attaches the transparent layer that carries subtitles, statistics and OSD (FongMi build). mpv
   * then stops drawing them into the video Surface. With [dolbyVisionDirect], Dolby Vision tracks
   * go straight to MediaCodec on the video Surface; mpv keeps other tracks on the GPU.
   */
  fun bindOsdSurface(
    surface: Surface,
    width: Int,
    height: Int,
    owner: Any,
    dolbyVisionDirect: Boolean,
  ): Boolean =
    withCore(default = false) {
      if (!DolbyVisionDirect.isBuildSupported || !surface.isValid || width <= 0 || height <= 0) {
        return@withCore false
      }
      if (attachedOsdOwner != null) detachOsdSurfaceLocked()
      runCatching {
        DolbyVisionDirect.attachOsdSurface(surface)
        MPVLib.setPropertyString("android-osd-surface-size", "${width}x$height")
        attachedOsdOwner = owner
        osdOverlayAttachedState.value = true
        setDolbyVisionDirectLocked(dolbyVisionDirect)
      }.onFailure { error ->
        Log.e(TAG, "Could not attach the OSD layer Surface", error)
        detachOsdSurfaceLocked()
      }.isSuccess
    }

  /** Dolby Vision direct output for the attached OSD layer's [owner]. */
  fun setOsdDolbyVisionDirect(
    owner: Any,
    direct: Boolean,
  ) = withCore(Unit) {
    if (attachedOsdOwner === owner) setDolbyVisionDirectLocked(direct)
  }

  private fun setDolbyVisionDirectLocked(direct: Boolean) {
    // Direct output makes FongMi's FFmpeg insist on a native Dolby Vision MediaCodec decoder
    // and fail the whole video track when the device has none (for example HDR10-only phones
    // playing profile 8.1 through MediaCodec embed end up with audio and no picture). Only
    // request it when a DV decoder actually exists; "configured" keeps the embed output and lets
    // the decoder fall back to the base layer.
    setDolbyVisionOutputLocked(if (direct && DolbyVisionDirect.hasDolbyVisionDecoder) "direct" else "configured")
  }

  fun resizeOsdSurface(
    width: Int,
    height: Int,
    owner: Any,
  ): Boolean =
    withCore(default = false) {
      if (attachedOsdOwner !== owner || width <= 0 || height <= 0) return@withCore false
      MPVLib.setPropertyString("android-osd-surface-size", "${width}x$height")
      true
    }

  fun isOsdSurfaceAttachedTo(owner: Any): Boolean = nativeLock.withLock { attachedOsdOwner === owner }

  /**
   * FongMi build: the cover picture mpv found in the playing file. Audio plays without a selected
   * video track, so every track is checked rather than current-tracks/video.
   */
  fun albumArtBytes(): ByteArray? =
    withReadyCore(null) {
      if (!FongMiMpv.isBuildSupported) return@withReadyCore null
      val count = MPVLib.getPropertyInt("track-list/count") ?: return@withReadyCore null
      (0 until count).firstNotNullOfOrNull { index ->
        FongMiMpv.getPropertyByteArray("track-list/$index/albumart-data")
      }
    }

  /** FongMi build: whether mpv reports the current media as a live broadcast. */
  fun isLiveMedia(): Boolean = FongMiMpv.isBuildSupported && getPropertyBoolean(FongMiMpv.MEDIA_LIVE) == true

  fun unbindOsdSurface(owner: Any): Boolean =
    withCore(default = false) {
      if (attachedOsdOwner !== owner) return@withCore false
      detachOsdSurfaceLocked()
      true
    }

  private fun detachOsdSurfaceLocked() {
    // Move a direct Dolby Vision track back to the GPU output before its overlay disappears.
    val _ = runCatching { setDolbyVisionOutputLocked("configured") }
    runCatching { DolbyVisionDirect.detachOsdSurface() }
      .onFailure { error -> Log.w(TAG, "Could not detach the OSD layer Surface", error) }
    attachedOsdOwner = null
    osdOverlayAttachedState.value = false
  }

  private fun setDolbyVisionOutputLocked(output: String) {
    if (appliedDolbyVisionOutput == output) return
    if (!MpvConfigOverridePolicy.isOwnedByMpvConf("android-dolby-vision-output")) {
      MPVLib.setPropertyString("android-dolby-vision-output", output)
    }
    appliedDolbyVisionOutput = output
    applyDolbyVisionProfile7Locked()
  }

  /** Profile 7 handling follows the output; the demuxer reads it when the next file opens. */
  fun applyDolbyVisionProfile7() {
    withCore(Unit) { if (DolbyVisionDirect.isBuildSupported) applyDolbyVisionProfile7Locked() }
  }

  private fun applyDolbyVisionProfile7Locked() {
    if (MpvConfigOverridePolicy.isOwnedByMpvConf("demuxer-dovi-profile7")) return
    val direct = appliedDolbyVisionOutput == "direct"
    MPVLib.setPropertyString("demuxer-dovi-profile7", decoderPreferences.doviProfile7.get().mpvValueFor(direct))
  }

  fun isRendererReadyFor(owner: Any): Boolean =
    nativeLock.withLock { rendererOutputReady && _state.value.surfaceAttached && attachedSurfaceOwner === owner }

  fun unbindSurface(
    owner: Any,
    teardown: Boolean = false,
  ): Boolean =
    withCore(default = false) {
      if (attachedSurfaceOwner !== owner || !_state.value.surfaceAttached) return@withCore false
      detachRendererSurfaceLocked(overlayOwner = owner, surfaceLost = true, teardown = teardown)
      true
    }

  /**
   * Stops video before changing vo/wid, unless [keepsVideoTrackAcrossDetachLocked] keeps the track
   * selected for its cache. These operations must stay under the same native lock; restoring vid
   * before the replacement output is ready would reintroduce a whole-file seek.
   * [overlayOwner]'s subtitle overlay leaves with the video Surface. [surfaceLost] is true when no
   * replacement Surface is taking over (Home, Recents, a destroyed SurfaceView).
   */
  private fun detachRendererSurfaceLocked(
    overlayOwner: Any? = null,
    surfaceLost: Boolean = false,
    teardown: Boolean = false,
  ) {
    ++surfaceAttachmentToken
    val keepVideoTrack = !teardown && keepsVideoTrackAcrossDetachLocked(surfaceLost)
    if (keepVideoTrack) {
      Log.d(
        TAG,
        "Video track kept across Surface loss to preserve the demuxer cache: " +
          "generation=${_state.value.generation}, phase=${_state.value.phase}",
      )
    } else if (!teardown || !BuildConfig.MPV_SUPPORTS_IN_PLACE_SURFACE) {
      suspendVideoTrackLocked()
    }
    rendererOutputReady = false
    // Release a GPU output's overlay while mpv is idle: once wid=0 lets mpv retire that output,
    // every synchronous call, including the overlay's own surfaceDestroyed, waits for the GPU
    // teardown. The direct Dolby Vision output (mediacodec_embed) keeps the old order: mpv drops
    // it within wid=0, while detaching its overlay first would rebuild the output right here.
    if (overlayOwner != null &&
      attachedOsdOwner === overlayOwner &&
      MPVLib.getPropertyString("current-vo") != "mediacodec_embed"
    ) {
      detachOsdSurfaceLocked()
    }
    // FongMi's mpv only drops the swapchain for wid=0, and detachSurface() returns once the
    // Surface is unused; its core thread then retires the idle output. vo=null or
    // force-window=no would instead destroy the whole Vulkan device on this (UI) thread, which
    // Mali drivers can stall on while the window is being hidden (ANR). A kept video track is not
    // idle, though: it must not decode into an output whose swapchain is gone, so it always moves
    // to the null output first.
    if (!BuildConfig.MPV_SUPPORTS_IN_PLACE_SURFACE || keepVideoTrack) {
      MPVLib.setPropertyString("vo", "null")
      MPVLib.setPropertyString("force-window", "no")
    }
    // After vo (mediacodec_embed fails without a hardware decoder, dropping the track) and before
    // the window goes, so the hardware decoder is torn down while its Surface is still valid.
    if (keepVideoTrack) useDetachedVideoDecoderLocked()
    MPVLib.detachSurface()
    attachedSurfaceOwner = null
    attachedSurfaceWidth = 0
    attachedSurfaceHeight = 0
    updateState { it.copy(surfaceAttached = false) }
  }

  /** A retained VO can redraw its current frame without seeking or touching audio buffers. */
  fun redrawVideoFrame() {
    withCore(Unit) {
      if (rendererOutputReady) MPVLib.command("osd-overlay", "2147483647", "ass-events", "")
    }
  }

  fun setVideoOutput(videoOutput: String) {
    desiredVideoOutput = videoOutput
    withCore(Unit, allowInitializing = true) {
      // Track selection does not require an Android Surface, but a GPU video output does.
      // bindSurface() performs the real null -> configured output transition later.
      setNativeOptionLocked("vo", if (rendererOutputReady) videoOutput else "null")
    }
  }

  /** The configured video output, even while background playback has swapped mpv to `null`. */
  val videoOutput: String
    get() = desiredVideoOutput

  /** Keeps a renderer change from interleaving with its shader updates. */
  internal fun <T> withVideoOutput(
    default: T,
    block: (String) -> T,
  ): T = withReadyCore(default) { block(desiredVideoOutput) }

  /**
   * FongMi build: rebuilds only the playing video's output on another GPU renderer, keeping the
   * file, position and audio (`android-set-gpu-output`). mpv rolls back to the previous output on
   * failure. False when it cannot switch now, e.g. without a playing video track. Blocks while
   * the output is rebuilt, so callers stay off the main thread.
   */
  fun switchGpuOutput(
    gpuNext: Boolean,
    vulkan: Boolean,
    fromBackendKey: String,
    toBackendKey: String,
  ): Boolean =
    withReadyCore(false) {
      if (!FongMiMpv.isBuildSupported || !rendererOutputReady) return@withReadyCore false
      val switched =
        runCatching {
          MPVLib.commandNode("android-set-gpu-output", if (gpuNext) "yes" else "no", if (vulkan) "yes" else "no")
        }.getOrNull() != null
      if (switched) {
        desiredVideoOutput = if (gpuNext) "gpu-next" else "gpu"
        // The core now matches the new renderer selection; anything unexpected rebuilds it on reopen.
        activeCoreConfigurationKey =
          activeCoreConfigurationKey
            ?.takeIf { it.startsWith("$fromBackendKey|") }
            ?.let { toBackendKey + it.removePrefix(fromBackendKey) }
      }
      switched
    }

  fun markBackground() {
    updateState { current ->
      if (current.phase == PlaybackPhase.READY) current.copy(phase = PlaybackPhase.BACKGROUND) else current
    }
  }

  fun markForeground() {
    withCore(Unit) {
      updateState { current ->
        if (current.phase == PlaybackPhase.BACKGROUND) current.copy(phase = PlaybackPhase.READY) else current
      }
      restoreSuspendedVideoTrackLocked()
      applyDeferredVideoSelectionLocked()
    }
  }

  /** Stop playback while keeping the app-scoped core ready for a later screen attachment. */
  internal fun stopIfDetached(
    expectedGeneration: Long,
    ownerIsActive: () -> Boolean,
    beforeStop: () -> Unit,
  ): Boolean =
    nativeLock.withLock {
      val current = _state.value
      if (!initialized || current.generation != expectedGeneration || current.surfaceAttached || !ownerIsActive()) {
        return@withLock false
      }
      beforeStop()
      stop(clearQueue = false)
      true
    }

  fun stopAsync(clearQueue: Boolean = true) {
    val expectedGeneration = _state.value.generation
    if (!initialized || _state.value.phase == PlaybackPhase.UNINITIALIZED) return
    pendingAsyncStopJob =
      teardownScope.launch {
        withCore(Unit) {
          if (_state.value.generation == expectedGeneration) {
            stopLocked(clearQueue)
          }
        }
      }
  }

  fun stop(clearQueue: Boolean = true) {
    withCore(Unit) {
      stopLocked(clearQueue)
    }
  }

  private fun stopLocked(clearQueue: Boolean) {
    clearSleepTimerLocked()
    clearSessionBatteryMeasurementLocked()
    AudiobookPlayback.capture()
    loadedPlaybackItem = null
    AudiobookPlayback.clearTimer()
    val previousPhase = _state.value.phase
    if (previousPhase == PlaybackPhase.STOPPING) {
      pendingStopClearQueue = pendingStopClearQueue || clearQueue
      return
    }

    val nextGeneration = _state.value.generation + 1L
    supersededStopGeneration = 0L
    suspendedVideoTrack = null
    deferredVideoSelectionGeneration = null
    desiredPaused = true
    loadedGeneration = 0L
    pendingPositionRestoreGeneration = 0L
    pendingPositionRestoreOverride = null
    initialPositionGeneration = 0L

    // Ambient shaders contain dimensions and scale baked for one video. Never leave them attached
    // to the process-wide core after playback ends, even if the Activity/ViewModel that created
    // them has already gone away.
    clearAmbientShadersLocked(resetDesired = true)

    // Stop/quit must silence the native audio output before its decoder/output queues are torn
    // down, so no buffered tail escapes after the Activity has already disappeared.
    beginPlaybackTransitionAudioGuardLocked(canRestore = false)
    val _ = runCatching { MPVLib.setPropertyBoolean("pause", true) }
    pendingStopClearQueue = clearQueue
    updateState {
      it.copy(
        phase = PlaybackPhase.STOPPING,
        generation = nextGeneration,
        activeGeneration = nextGeneration,
        paused = true,
        error = null,
        playbackStartedAtMs = null,
      )
    }
    propBoolean.emit("pause", true)
    clearTimelinePropertiesLocked()
    PlaybackPerformanceTrace.mark("MPV_STOP_SENT", "generation=$nextGeneration")

    if (previousPhase !in setOf(PlaybackPhase.LOADING, PlaybackPhase.READY, PlaybackPhase.BACKGROUND)) {
      finalizeStopLocked()
    } else {
      runCatching { MPVLib.command("stop") }
        .onFailure { error ->
          Log.e(TAG, "Failed to stop libmpv playback", error)
          finalizeStopLocked()
        }
    }
  }

  /**
   * Resolves the stop/load race for an incoming media request.
   *
   * A genuine session stop still enters [PlaybackPhase.STOPPING] and waits for libmpv to finish.
   * When a newer direct/local request arrives before that END_FILE, however, there is no app-owned
   * proxy lifetime that requires the Activity to wait for the event round-trip. In that case the
   * new generation may supersede the stop and enqueue `loadfile replace` immediately. App-owned
   * network/HLS/sidecar registrations deliberately retain the conservative wait until their
   * lifetime can be transferred with equivalent guarantees.
   */
  suspend fun awaitStopCompletion(timeoutMillis: Long = 3_000L): Boolean {
    pendingAsyncStopJob?.let { job ->
      if (job.isActive) withTimeoutOrNull(timeoutMillis) { job.join() }
    }
    if (_state.value.phase != PlaybackPhase.STOPPING) return true
    if (trySupersedeStopForReplacement()) return true

    val startedAt = android.os.SystemClock.elapsedRealtime()
    PlaybackPerformanceTrace.mark("WAIT_FOR_STOP_START")
    val completed =
      withTimeoutOrNull(timeoutMillis) {
        state.first { it.phase != PlaybackPhase.STOPPING }
      } != null
    PlaybackPerformanceTrace.mark(
      "WAIT_FOR_STOP_END",
      "durationMs=${android.os.SystemClock.elapsedRealtime() - startedAt},completed=$completed",
    )
    return completed
  }

  private fun trySupersedeStopForReplacement(): Boolean =
    nativeLock.withLock {
      val current = _state.value
      if (current.phase != PlaybackPhase.STOPPING) return@withLock true
      if (!initialized || activeNetworkStream != null || auxiliaryNetworkStreams.isNotEmpty()) {
        return@withLock false
      }

      pendingStopClearQueue = false
      supersededStopGeneration = current.generation
      updateState {
        it.copy(
          phase = PlaybackPhase.IDLE,
          activeGeneration = 0L,
          paused = true,
          error = null,
        )
      }
      PlaybackPerformanceTrace.mark("WAIT_FOR_STOP_SUPERSEDED", "generation=${current.generation}")
      true
    }

  private fun finalizeStopLocked() {
    if (pendingStopClearQueue) _queue.value = PlaybackQueueState()
    pendingStopClearQueue = false
    supersededStopGeneration = 0L
    releaseActiveNetworkStreamLocked()
    releaseAuxiliaryNetworkStreamsLocked()
    updateState {
      it.copy(
        phase = PlaybackPhase.IDLE,
        activeGeneration = 0L,
        paused = true,
        currentItem = _queue.value.currentItem,
        error = null,
      )
    }
    propBoolean.emit("pause", true)
    clearTimelinePropertiesLocked()
  }

  /**
   * Destroys a core that must not be reused, including process shutdown and an unrecoverable
   * initialization reset. Normal Activity launches reuse the process-wide core.
   */
  fun destroy() {
    nativeLock.withLock {
      if (!initialized) return
      destroyLocked()
    }
  }

  fun destroyIfIdle(): Boolean =
    nativeLock.withLock {
      val current = _state.value
      if (!initialized ||
        current.phase != PlaybackPhase.IDLE ||
        current.currentItem != null ||
        _queue.value.currentItem != null ||
        current.surfaceAttached ||
        PlaybackActivityOwner.hasOwner.value
      ) {
        return@withLock false
      }
      destroyLocked()
      true
    }

  /**
   * Silence the audio output immediately without pausing/stopping playback or altering the
   * playback position.
   *
   * The deferred [onDestroy]/[cleanupMPV] teardown ([stop]) already mutes via the playback
   * transition audio guard, but it only runs after the Android Activity is actually destroyed —
   * leaving a window where the native audio buffer keeps playing after the user closes the player.
   * Calling this the instant the user initiates a close mutes the output synchronously so no
   * buffered tail escapes. It does not change `time-pos`, so the resume position captured in
   * `onDestroy` stays accurate. The guard armed here is never restored on this teardown path
   * ([stop] does not schedule a restore, and SHUTDOWN clears it with `restoreMute = false`),
   * so the output remains muted through destruction.
   */
  fun muteForTeardown() {
    PlaybackPerformanceTrace.mark("CLOSE_AUDIO_SILENCE")
    withCore(Unit) { beginPlaybackTransitionAudioGuardLocked(canRestore = false) }
  }

  private fun destroyLocked(nativeShutdown: Boolean = false) {
    clearSleepTimerLocked()
    clearSessionBatteryMeasurementLocked()
    resetStatisticsState()
    val nextGeneration = _state.value.generation + 1L
    if (!nativeShutdown) AudiobookPlayback.capture()
    loadedPlaybackItem = null
    speedBeforeAudiobook = null
    AudiobookPlayback.clearTimer()
    updateState {
      if (nativeShutdown) {
        it.copy(
          phase = PlaybackPhase.UNINITIALIZED,
          generation = nextGeneration,
          activeGeneration = 0L,
          surfaceAttached = false,
          paused = true,
          playbackStartedAtMs = null,
        )
      } else {
        it.copy(phase = PlaybackPhase.STOPPING)
      }
    }
    desiredPaused = true
    loadedGeneration = 0L
    defaultUserAgent = null
    defaultRequestHeaders = emptyMap()
    appliedUserAgent = null
    pendingPositionRestoreGeneration = 0L
    pendingPositionRestoreOverride = null
    initialPositionGeneration = 0L
    suspendedVideoTrack = null
    deferredVideoSelectionGeneration = null
    pendingStopClearQueue = false
    supersededStopGeneration = 0L
    clearPlaybackTransitionAudioGuardLocked(restoreMute = false)
    if (!nativeShutdown) {
      val _ = runCatching { MPVLib.setPropertyBoolean("mute", true) }
      val _ = runCatching { MPVLib.setPropertyBoolean("pause", true) }
      val _ = runCatching { MPVLib.setPropertyString("vo", "null") }
      val _ = runCatching { MPVLib.detachSurface() }
      if (attachedOsdOwner != null) {
        val _ = runCatching { DolbyVisionDirect.detachOsdSurface() }
      }
    }
    rendererOutputReady = false
    attachedSurfaceOwner = null
    attachedOsdOwner = null
    osdOverlayAttachedState.value = false
    appliedDolbyVisionOutput = null
    managesUserScripts = false
    loadedUserScripts.clear()
    loadedUserScriptsLocation = null
    attachedSurfaceWidth = 0
    attachedSurfaceHeight = 0
    val _ = runCatching { unregisterNativeObserver() }
    runCatching { MPVLib.destroy() }
      .onFailure { error -> Log.e(TAG, "Failed to destroy libmpv", error) }
    releaseActiveNetworkStreamLocked()
    releaseAuxiliaryNetworkStreamsLocked()
    observers.clear()
    observedProperties.clear()
    resetAmbientShaderTrackingLocked()
    _videoZoom.value = 0f
    _videoPanX.value = 0f
    _videoPanY.value = 0f
    initialized = false
    nativeCoreReady = false
    streamingOptionsApplied = false
    activeCoreConfigurationKey = null
    activeUserScriptsKey = null
    clearTimelinePropertiesLocked()
    updateState {
      PlaybackSessionState(
        phase = PlaybackPhase.UNINITIALIZED,
        generation = nextGeneration,
        currentItem = _queue.value.currentItem,
      )
    }
  }

  internal fun consumeShutdownPositionRestore(stableId: String?): PlaybackPositionRestoreOverride? =
    nativeLock.withLock {
      shutdownPositionRestore?.takeIf { it.first == stableId }?.second.also { shutdownPositionRestore = null }
    }

  fun replaceQueue(
    items: List<PlaybackItem>,
    currentIndex: Int,
    isExplicitQueue: Boolean = false,
    isM3u: Boolean = false,
  ) {
    nativeLock.withLock {
      if (items.isNotEmpty() && _state.value.phase == PlaybackPhase.STOPPING) {
        // A newly accepted launch supersedes the old Activity's pending clear-queue request.
        pendingStopClearQueue = false
      }
      _queue.value = PlaybackQueueReducer.replace(_queue.value, items, currentIndex, isExplicitQueue, isM3u)
      if (_queue.value.currentItem?.audiobook != null) {
        _queue.value =
          PlaybackQueueReducer.setRepeatMode(
            PlaybackQueueReducer.setShuffleEnabled(_queue.value, false),
            RepeatMode.OFF,
          )
      }
      updateState { it.copy(currentItem = _queue.value.currentItem) }
    }
  }

  fun clearQueue() {
    replaceQueue(emptyList(), -1)
  }

  fun moveQueueItem(
    from: Int,
    to: Int,
  ): Boolean =
    nativeLock.withLock {
      if (_queue.value.items.any { it.audiobook != null }) return@withLock false
      val next = PlaybackQueueReducer.move(_queue.value, from, to) ?: return@withLock false
      _queue.value = next
      updateState { it.copy(currentItem = next.currentItem) }
      true
    }

  fun removeQueueItem(index: Int): Boolean =
    nativeLock.withLock {
      if (_queue.value.items.any { it.audiobook != null }) return@withLock false
      val next = PlaybackQueueReducer.remove(_queue.value, index) ?: return@withLock false
      _queue.value = next
      updateState { it.copy(currentItem = _queue.value.currentItem) }
      true
    }

  fun insertQueueItemsNext(items: List<PlaybackItem>): Boolean =
    nativeLock.withLock {
      if (_queue.value.items.any { it.audiobook != null } || items.any { it.audiobook != null }) return@withLock false
      val next = PlaybackQueueReducer.insertNext(_queue.value, items) ?: return@withLock false
      _queue.value = next
      updateState { it.copy(currentItem = next.currentItem) }
      true
    }

  fun appendQueueItems(items: List<PlaybackItem>): Boolean =
    nativeLock.withLock {
      if (_queue.value.items.any { it.audiobook != null } || items.any { it.audiobook != null }) return@withLock false
      val next = PlaybackQueueReducer.append(_queue.value, items) ?: return@withLock false
      _queue.value = next
      updateState { it.copy(currentItem = next.currentItem) }
      true
    }

  fun selectQueueItem(index: Int): PlaybackItem? =
    nativeLock.withLock {
      val next = PlaybackQueueReducer.select(_queue.value, index) ?: return@withLock null
      _queue.value = next
      updateState { it.copy(currentItem = next.currentItem) }
      next.currentItem
    }

  fun setRepeatMode(repeatMode: RepeatMode) {
    nativeLock.withLock {
      _queue.value =
        PlaybackQueueReducer.setRepeatMode(
          _queue.value,
          if (_queue.value.currentItem?.audiobook !=
            null
          ) {
            RepeatMode.OFF
          } else {
            repeatMode
          },
        )
    }
  }

  fun setShuffleEnabled(enabled: Boolean) {
    nativeLock.withLock {
      _queue.value =
        PlaybackQueueReducer.setShuffleEnabled(_queue.value, enabled && _queue.value.currentItem?.audiobook == null)
    }
  }

  internal fun cycleQueuePlaybackMode(): PlaybackQueueState? =
    nativeLock.withLock {
      val next = PlaybackQueueReducer.cyclePlaybackMode(_queue.value) ?: return@withLock null
      _queue.value = next
      next
    }

  // These are UI/MediaSession read-only queries. StateFlow publishes an immutable, coherent
  // snapshot of the queue; the reducer only examines that snapshot. Taking nativeLock here
  // can ANR the main thread during a slow network/disc open (see #928).
  // Mutations and queue selection remain serialized under nativeLock.
  fun hasNext(): Boolean = PlaybackQueueReducer.hasNext(_queue.value)

  fun hasPrevious(): Boolean = PlaybackQueueReducer.hasPrevious(_queue.value)

  fun selectNext(): PlaybackItem? =
    nativeLock.withLock {
      val next = PlaybackQueueReducer.next(_queue.value) ?: return@withLock null
      _queue.value = next
      updateState { it.copy(currentItem = next.currentItem) }
      next.currentItem
    }

  fun selectPrevious(): PlaybackItem? =
    nativeLock.withLock {
      val next = PlaybackQueueReducer.previous(_queue.value) ?: return@withLock null
      _queue.value = next
      updateState { it.copy(currentItem = next.currentItem) }
      next.currentItem
    }

  internal fun seekAudiobookTrack(
    bookId: Long,
    trackId: Long,
    positionMs: Long,
    expectedGeneration: Long,
    resumePlayback: Boolean = false,
  ): Boolean =
    nativeLock.withLock {
      val current = _state.value
      if (current.generation != expectedGeneration ||
        current.currentItem?.audiobook?.bookId != bookId ||
        current.phase !in setOf(PlaybackPhase.READY, PlaybackPhase.BACKGROUND)
      ) {
        return@withLock false
      }
      val index = _queue.value.items.indexOfFirst { it.audiobook == AudiobookPlaybackInfo(bookId, trackId) }
      if (index < 0) return@withLock false
      val paused = !resumePlayback && (MPVLib.getPropertyBoolean("pause") ?: current.paused)
      val item = selectQueueItem(index) ?: return@withLock false
      if (load(item, initialPositionSeconds = positionMs.coerceAtLeast(0) / 1000.0) < 0) return@withLock false
      setPropertyBoolean("pause", paused)
      true
    }

  fun playQueueItem(index: Int): PlaybackItem? =
    nativeLock.withLock {
      // Unresolved torrent episodes need the player screen's streaming engine; loading the raw
      // magnet/torrent source into mpv would fail and desync the queue.
      if (_queue.value.items
          .getOrNull(index)
          ?.requiresTorrentResolution() == true
      ) {
        return@withLock null
      }
      val item = selectQueueItem(index) ?: return@withLock null
      load(item)
      item
    }

  fun playNext(): PlaybackItem? =
    nativeLock.withLock {
      if (PlaybackQueueReducer.peekNext(_queue.value)?.requiresTorrentResolution() == true) return@withLock null
      val item = selectNext() ?: return@withLock null
      load(item)
      item
    }

  fun playPrevious(): PlaybackItem? =
    nativeLock.withLock {
      if (PlaybackQueueReducer.peekPrevious(_queue.value)?.requiresTorrentResolution() == true) return@withLock null
      val item = selectPrevious() ?: return@withLock null
      load(item)
      item
    }

  fun load(
    item: PlaybackItem,
    restoreSavedPosition: Boolean = false,
    positionRestoreOverride: PlaybackPositionRestoreOverride? = null,
    initialPositionSeconds: Double? = null,
    flattenEditions: Boolean = false,
    commit: ((() -> Long) -> Long)? = null,
  ): Long {
    val preparationStartedAt = android.os.SystemClock.elapsedRealtime()
    PlaybackPerformanceTrace.mark("MEDIA_PREPARATION_START")
    val resolved =
      try {
        resolvePlayableUri(item)
      } finally {
        PlaybackPerformanceTrace.mark(
          "MEDIA_PREPARATION_END",
          "durationMs=${android.os.SystemClock.elapsedRealtime() - preparationStartedAt}",
        )
      }
    return try {
      var previous: NetworkStreamRegistration? = null
      var previousAuxiliary = emptyList<NetworkStreamRegistration>()
      val performCommit = {
        nativeLock.withLock {
          val generation =
            load(
              playableUri = resolved.uri,
              item = item,
              restoreSavedPosition = restoreSavedPosition,
              positionRestoreOverride = positionRestoreOverride,
              initialPositionSeconds = initialPositionSeconds,
              flattenEditions = flattenEditions,
            )
          if (generation >= 0L) {
            previous = activeNetworkStream
            activeNetworkStream = resolved.registration
            previousAuxiliary = auxiliaryNetworkStreams.values.toList()
            auxiliaryNetworkStreams.clear()
          }
          generation
        }
      }
      val generation = commit?.invoke(performCommit) ?: performCommit()
      if (generation < 0L) {
        resolved.registration?.let(::releaseNetworkStream)
        generation
      } else {
        val previousRegistration = previous
        if (previousRegistration != null && previousRegistration != resolved.registration) {
          releaseNetworkStream(previousRegistration)
        }
        previousAuxiliary.forEach(::releaseNetworkStream)
        generation
      }
    } catch (error: Throwable) {
      resolved.registration?.let(::releaseNetworkStream)
      throw error
    }
  }

  private fun load(
    playableUri: String,
    item: PlaybackItem? = null,
    restoreSavedPosition: Boolean = false,
    positionRestoreOverride: PlaybackPositionRestoreOverride? = null,
    initialPositionSeconds: Double? = null,
    flattenEditions: Boolean = false,
  ): Long {
    val smbPath =
      item?.networkSource?.let { source ->
        try {
          val conn =
            kotlinx.coroutines.runBlocking {
              org.koin.java.KoinJavaComponent
                .get<app.gyrolet.mpvrx.repository.NetworkRepository>(
                  app.gyrolet.mpvrx.repository.NetworkRepository::class.java,
                ).getConnectionById(source.connectionId)
            }
          if (conn != null && conn.protocol != app.gyrolet.mpvrx.domain.network.NetworkProtocol.DLNA) {
            val host = conn.host
            val filePath = source.relativePath.removePrefix("/")
            "smb://$host/${conn.path.trim('/')}/$filePath"
          } else {
            null
          }
        } catch (_: Exception) {
          null
        }
      }
    return withCore(default = -1L) {
      if (_state.value.phase == PlaybackPhase.STOPPING) return@withCore -1L
      applyStreamingOptionsLocked(playableUri)
      AudiobookPlayback.capture()
      val resolvedItem = item ?: PlaybackItem.fromUri(playableUri)
      loadedPlaybackItem = null
      if (resolvedItem.audiobook != null) AudiobookPlayback.ensureStarted()
      if (resolvedItem.audiobook == null && speedBeforeAudiobook != null) {
        if (!MpvConfigOverridePolicy.isOwnedByMpvConf(
            "speed",
          )
        ) {
          MPVLib.setPropertyDouble("speed", speedBeforeAudiobook!!.toDouble())
        }
        speedBeforeAudiobook = null
      }
      val videoSelection = resolvedItem.videoSelection()
      // MediaCodec needs a valid native window when the video decoder is created. The optimized
      // startup path can issue loadfile before SurfaceView.surfaceCreated, so defer video-track
      // selection until bindSurface has activated the native window and video output.
      val selectVideoForNewFile = videoSelection == PlaybackVideoSelection.IMMEDIATE
      val deferVideoSelectionUntilSurface =
        selectVideoForNewFile && !rendererOutputReady
      // MPV's ytdl_hook checks options/vid during extraction. Passing vid=no while the
      // Surface is pending makes yt-dlp request bestaudio only; restoring vid later cannot
      // recover the video formats that were never extracted. Preserve video selection for
      // yt-dlp URLs, but keep decoder/surface deferral for ordinary local and direct streams.
      val ytdlVideoRequiresSelection =
        selectVideoForNewFile &&
          app.gyrolet.mpvrx.ui.player.ytdlp.YtdlpManager
            .requiresYtdlp(playableUri)

      // An OUTPUT Ambient shader bakes the previous video's aspect ratio into its GLSL. Because the
      // libmpv core outlives PlayerActivity, a late/cancelled Ambient job can otherwise poison the
      // next file even when the UI preference is OFF. Start every replacement load from a clean,
      // identity-scaled shader state; an enabled Ambient mode will re-append after FILE_LOADED.
      clearAmbientShadersLocked(resetDesired = true)

      // A saved video-track id belongs to the outgoing file only. Never carry it into a new load.
      suspendedVideoTrack = null
      desiredPaused = positionRestoreOverride?.paused ?: false
      val initialPosition = initialPositionSeconds?.takeIf { it.isFinite() && it > 0.0 }

      // The end of the song that just ended still plays: mpv held it back for --audio-crossfade-next
      // and crossfades it into this song, so this transition is neither muted nor paused. (Once
      // that end has played out, keep-open pauses.)
      val continuesCrossfade =
        crossfadeIntoNextLoad &&
          resolvedItem.audiobook == null &&
          resolvedItem.isDefinitelyAudioOnly() &&
          positionRestoreOverride == null &&
          initialPosition == null &&
          MPVLib.getPropertyBoolean("eof-reached") == true &&
          MPVLib.getPropertyBoolean("pause") == false

      // Keep replacement/startup audio muted until mpv has restarted cleanly. FILE_LOADED can be
      // followed by saved-position and audio-track restoration; without this guard tiny fragments
      // from the pre-restore timeline can reach AudioTrack and sound like a glitch/warble.
      if (!continuesCrossfade) beginPlaybackTransitionAudioGuardLocked(canRestore = true)

      val generation = _state.value.generation + 1L
      _sleepAtSongEnd.value = false
      sleepTimerEofGeneration = null
      pendingPositionRestoreGeneration =
        generation.takeIf {
          positionRestoreOverride != null || (restoreSavedPosition && !resolvedItem.isDefinitelyAudioOnly())
        } ?: 0L
      pendingPositionRestoreOverride = positionRestoreOverride?.let { generation to it }
      initialPositionGeneration = generation.takeIf { initialPosition != null } ?: 0L
      val holdForPositionRestore = pendingPositionRestoreGeneration == generation
      deferredVideoSelectionGeneration =
        generation.takeIf { deferVideoSelectionUntilSurface }
      updateState {
        it.copy(
          phase = PlaybackPhase.LOADING,
          generation = generation,
          paused = holdForPositionRestore || desiredPaused,
          currentItem = resolvedItem,
          error = null,
          youtubeAuthenticationRequired = false,
          playbackStartedAtMs = null,
        )
      }
      clearTimelinePropertiesLocked()
      // URL-specific headers are request metadata, not a global mpv preference. Always apply the
      // media UA, then restore the post-mpv.conf default for a headerless item. Both writes are
      // skipped when the value already matches what is applied, so a local file after another
      // local file costs nothing while a headerless item still gets the default back.
      val requestHeaders = resolveHttpHeaders(resolvedItem.playableUri, resolvedItem.headers)
      val userAgent = PlaybackHttpHeaders.userAgent(requestHeaders) ?: defaultUserAgent.orEmpty()
      if (userAgent != appliedUserAgent) {
        MPVLib.setPropertyString("user-agent", userAgent)
        appliedUserAgent = userAgent
      }
      // http-header-fields is a core-wide mpv property. Reset it to the mpv.conf default
      // when the incoming item has no headers; otherwise a previous stream's Referer,
      // Authorization, or Cookie can leak into an unrelated media request.
      val nextHttpHeaders =
        if (resolvedItem.headers.isEmpty() && !HttpUtils.isNetworkStream(Uri.parse(resolvedItem.playableUri))) {
          defaultHttpHeaderFields.orEmpty()
        } else {
          PlaybackHttpHeaders.toMpvHeaderFields(requestHeaders)
        }
      if (nextHttpHeaders != appliedHttpHeaderFields) {
        MPVLib.setPropertyString("http-header-fields", nextHttpHeaders)
        appliedHttpHeaderFields = nextHttpHeaders
      }
      MPVLib.setPropertyString("force-media-title", "")
      MPVLib.setPropertyString("user-data/mpvrx/original-path", smbPath ?: resolvedItem.originalUri)

      if (!rendererOutputReady) {
        MPVLib.setPropertyString("vo", "null")
        MPVLib.setPropertyString("force-window", "no")
      }

      // The outgoing picture stays on the Surface until the next file's first frame. An audio or
      // unidentified item may never deliver one, so it gets the normal blank reset instead.
      if (FongMiMpv.isBuildSupported && !MpvConfigOverridePolicy.isOwnedByMpvConf("android-keep-video-frame")) {
        val keepFrame =
          playerPreferences.keepVideoFrameBetweenFiles.get() &&
            resolvedItem.declaredMediaKind() == DeclaredPlaybackMediaKind.VIDEO
        MPVLib.setPropertyString("android-keep-video-frame", if (keepFrame) "yes" else "no")
      }

      // Disable the outgoing track only once this replacement request owns the native lock. Doing
      // it during asynchronous URI preparation can blank playback even when that work is cancelled.
      MPVLib.setPropertyString("vid", "no")

      val loadOptions =
        buildList {
          if (!continuesCrossfade) add("pause=yes")
          add(
            if (selectVideoForNewFile &&
              (!deferVideoSelectionUntilSurface || ytdlVideoRequiresSelection)
            ) {
              "vid=auto"
            } else {
              "vid=no"
            },
          )
          initialPosition?.let { add("start=$it") }
          // Keep ordinary files on mpv's fast path. Only files with no indexed duration need
          // bounded stream probing; loadfile scopes these options to the current file.
          if (shouldProbeMissingDuration(resolvedItem, playableUri)) {
            add("demuxer-lavf-probe-info=yes")
            add("demuxer-lavf-probesize=4MiB")
            add("demuxer-lavf-analyzeduration=5")
          }
          if (flattenEditions && !MpvConfigOverridePolicy.isOwnedByMpvConf("flatten-editions")) {
            add("flatten-editions=yes")
          }
          // mpv only recognises disc images by a URI ending in .iso.
          if (FongMiMpv.isBuildSupported && resolvedItem.isIsoWithoutIsoUri(playableUri)) add("force-iso=yes")
        }.joinToString(",")
      PlaybackPerformanceTrace.mark("LOADFILE_SENT", "generation=$generation")
      MPVLib.command("loadfile", playableUri, "replace", "-1", loadOptions)
      propBoolean.emit("pause", holdForPositionRestore || desiredPaused)
      generation
    }
  }

  /** Publishes a terminal UI state when a load never produces a native completion event. */
  fun reportLoadTimeout(
    expectedGeneration: Long,
    message: String,
  ): Boolean =
    nativeLock.withLock {
      val current = _state.value
      if (!initialized ||
        current.generation != expectedGeneration ||
        current.phase !in setOf(PlaybackPhase.LOADING, PlaybackPhase.ERROR)
      ) {
        return@withLock false
      }
      desiredPaused = true
      updateState { it.copy(phase = PlaybackPhase.ERROR, paused = true, error = message) }
      propBoolean.emit("pause", true)
      clearTimelinePropertiesLocked()
      true
    }

  fun isCurrentGeneration(generation: Long): Boolean = generation > 0L && _state.value.generation == generation

  fun isPositionRestorePending(generation: Long): Boolean =
    nativeLock.withLock {
      generation > 0L && pendingPositionRestoreGeneration == generation
    }

  fun positionRestoreOverride(generation: Long): PlaybackPositionRestoreOverride? =
    nativeLock.withLock {
      pendingPositionRestoreOverride?.takeIf { it.first == generation }?.second
    }

  fun wasInitialPositionApplied(generation: Long): Boolean =
    nativeLock.withLock {
      generation > 0L && initialPositionGeneration == generation
    }

  fun completePositionRestore(generation: Long) {
    nativeLock.withLock {
      if (pendingPositionRestoreGeneration != generation) return@withLock
      pendingPositionRestoreGeneration = 0L
      if (pendingPositionRestoreOverride?.first == generation) pendingPositionRestoreOverride = null
      if (initialPositionGeneration == generation) initialPositionGeneration = 0L
      val current = _state.value
      if (current.generation != generation ||
        loadedGeneration != generation ||
        current.phase != PlaybackPhase.LOADING
      ) {
        return@withLock
      }

      MPVLib.setPropertyBoolean("pause", desiredPaused)
      updateState {
        it.copy(
          phase = if (it.phase == PlaybackPhase.BACKGROUND) PlaybackPhase.BACKGROUND else PlaybackPhase.READY,
          paused = desiredPaused,
          error = null,
        )
      }
      // A Surface can return while the saved position is still restoring. Its ready callback
      // cannot restore a suspended track in LOADING; retry once this generation is READY.
      restoreSuspendedVideoTrackLocked()
      applyDeferredVideoSelectionLocked()
      applySpatialAudioLocked()
      publishTimelinePropertiesLocked()
      propBoolean.emit("pause", desiredPaused)
      refreshBufferingState()
    }
  }

  fun addObserver(observer: MPVLib.EventObserver) {
    observers += observer
  }

  fun removeObserver(observer: MPVLib.EventObserver) {
    observers -= observer
  }

  fun command(vararg command: String) {
    if (MpvConfigOverridePolicy.shouldSuppress(command)) return
    withCore(Unit) {
      val preparedCommand = prepareSeekCommandLocked(command)
      if (handleAmbientShaderCommandLocked(preparedCommand)) return@withCore
      MPVLib.command(*preparedCommand)
    }
  }

  /** Executes a media-specific command only while its load generation is still current. */
  fun commandForGeneration(
    expectedGeneration: Long,
    vararg command: String,
  ): Boolean = commandForGenerationIf(expectedGeneration, { true }, *command)

  /**
   * [commandForGeneration] for a request that a newer one can replace. [isCurrent] runs under the
   * native lock, so a command another thread issues after replacing the request always lands last.
   */
  fun commandForGenerationIf(
    expectedGeneration: Long,
    isCurrent: () -> Boolean,
    vararg command: String,
  ): Boolean =
    nativeLock.withLock {
      if (!initialized || _state.value.generation != expectedGeneration || !isCurrent()) return@withLock false
      if (MpvConfigOverridePolicy.shouldSuppress(command)) return@withLock true
      val preparedCommand = prepareSeekCommandLocked(command)
      if (!handleAmbientShaderCommandLocked(preparedCommand)) MPVLib.command(*preparedCommand)
      true
    }

  /** Restored/discovered audio is deduplicated and attached under the same native lock. */
  internal fun addExternalAudioForGeneration(
    expectedGeneration: Long,
    path: String,
    title: String?,
    matchesExisting: (String) -> Boolean,
  ): Boolean =
    withReadyCore(false) {
      val current = _state.value
      val loadedItem = loadedPlaybackItem ?: return@withReadyCore false
      // FILE_LOADED has run for this generation; a pending saved-position restore only keeps the
      // phase at LOADING while the Activity re-adds the file's saved external audio.
      val restoringLoadedFile =
        current.phase == PlaybackPhase.LOADING && pendingPositionRestoreGeneration == expectedGeneration
      if (expectedGeneration <= 0L ||
        loadedGeneration != expectedGeneration ||
        current.generation != expectedGeneration ||
        current.currentItem?.queueEntryId != loadedItem.queueEntryId ||
        (current.phase !in setOf(PlaybackPhase.READY, PlaybackPhase.BACKGROUND) && !restoringLoadedFile)
      ) {
        return@withReadyCore false
      }
      for (index in 0 until (MPVLib.getPropertyInt("track-list/count") ?: 0)) {
        if (MPVLib.getPropertyString("track-list/$index/type") != "audio") continue
        val existing = MPVLib.getPropertyString("track-list/$index/external-filename") ?: continue
        if (matchesExisting(existing)) return@withReadyCore true
      }
      if (title == null) {
        MPVLib.command("audio-add", path, "auto")
      } else {
        MPVLib.command("audio-add", path, "auto", title)
      }
      true
    }

  fun commandNode(vararg command: String): MPVNode? {
    val prepared =
      withCore(null) {
        if (MpvConfigOverridePolicy.shouldSuppress(command)) return@withCore null
        val preparedCommand = prepareSeekCommandLocked(command)
        if (handleAmbientShaderCommandLocked(preparedCommand)) return@withCore null
        preparedCommand
      } ?: return null
    return MPVLib.commandNode(*prepared)
  }

  /** 0 = Off, 1..7 = stats.lua pages, 8 = Console, 9 = mpv's keyboard-only page 0. */
  fun setStatisticsPage(page: Int) {
    require(page in 0..9) { "Invalid statistics page: $page" }
    val revision =
      synchronized(statisticsStateLock) {
        statisticsSelectionRequested = true
        statisticsRevision += 1
        advancedPreferences.enabledStatisticsPage.set(page)
        statisticsRevision
      }
    // Native property writes can wait for mpv, but the tap and Off feedback must not.
    statisticsCommands.launch {
      withReadyCore(Unit) {
        val current = synchronized(statisticsStateLock) { revision == statisticsRevision }
        if (current) MPVLib.setPropertyString(STATISTICS_REQUEST_PROPERTY, "$revision:$page")
      }
    }
  }

  /** Restore once per core; media changes and Activity re-entry must not reopen an overlay. */
  fun restoreStatisticsPage() =
    synchronized(statisticsStateLock) {
      if (!statisticsSelectionRequested) {
        val saved = advancedPreferences.enabledStatisticsPage.get()
        if (saved !in 0..9) Log.w(TAG, "Discarding invalid saved statistics page: $saved")
        setStatisticsPage(if (saved in 1..7 || saved == 9) saved else 0)
      }
    }

  private fun resetStatisticsState() =
    synchronized(statisticsStateLock) {
      statisticsLocalizedContext = null
      statisticsDiagnosticsJob?.cancel()
      statisticsDiagnosticsJob = null
      statisticsRevision += 1
      statisticsSelectionRequested = false
      visibleStatisticsPageState.value = 0
    }

  private fun beginSessionBatteryMeasurementLocked(generation: Long) {
    if (sessionBatteryGeneration == generation) return
    clearSessionBatteryMeasurementLocked()
    sessionBatteryGeneration = generation
    val context = checkNotNull(applicationContext) { "Battery measurement requires an initialized application context" }
    val core = nativeObserver
    sessionBatteryBaselineJob =
      statisticsDiagnostics.launch {
        val reading =
          try {
            readSessionBatteryReading(context)
          } catch (error: SecurityException) {
            Log.w(TAG, "Battery measurement access was denied", error)
            SessionBatteryReading(null, null, null)
          }
        nativeLock.withLock {
          if (isActive &&
            nativeObserver === core &&
            _state.value.generation == generation &&
            _state.value.phase != PlaybackPhase.STOPPING
          ) {
            sessionBatteryBaseline = reading
          }
        }
      }
  }

  private fun clearSessionBatteryMeasurementLocked() {
    sessionBatteryBaselineJob?.cancel()
    sessionBatteryBaselineJob = null
    sessionBatteryBaseline = null
    sessionBatteryGeneration = 0L
  }

  internal fun readSessionBatteryBaseline(generation: Long): SessionBatteryReading? =
    nativeLock.withLock {
      sessionBatteryBaseline.takeIf {
        generation == sessionBatteryGeneration && generation == _state.value.generation
      }
    }

  private fun onStatisticsState(value: String) {
    val parts = value.split(':', limit = 2)
    val revision = parts.getOrNull(0)?.toLongOrNull()
    val page = parts.getOrNull(1)?.toIntOrNull()
    if (revision == null || page == null || page !in 0..9) {
      Log.w(TAG, "Invalid statistics state from mpv: $value")
      return
    }
    synchronized(statisticsStateLock) {
      if (!statisticsSelectionRequested || revision != statisticsRevision) return
      visibleStatisticsPageState.value = page
      advancedPreferences.enabledStatisticsPage.set(page)
      updateStatisticsDiagnostics(page)
    }
  }

  fun scrollStatisticsPage(lines: Int) {
    if (lines == 0) return
    val revision = synchronized(statisticsStateLock) { statisticsRevision }
    statisticsCommands.launch {
      withReadyCore(Unit) {
        val current = synchronized(statisticsStateLock) { revision == statisticsRevision }
        val page = visibleStatisticsPageState.value
        if (current && page in scrollableStatisticsPages && advancedPreferences.enabledStatisticsPage.get() == page) {
          MPVLib.command("script-message", "mpvrx-stats-scroll", lines.coerceIn(-100, 100).toString())
        }
      }
    }
  }

  internal fun updateStatisticsLanguage(
    context: Context,
    locales: LocaleListCompat = AppCompatDelegate.getApplicationLocales(),
  ) = withReadyCore(Unit) {
    val localized = StatisticsTranslations.localizedContext(context, locales)
    if (localized.resources.configuration.locales == statisticsLocalizedContext?.resources?.configuration?.locales) {
      return@withReadyCore
    }
    MPVLib.setPropertyString(STATISTICS_LANGUAGE_PROPERTY, StatisticsTranslations.payload(localized))
    statisticsLocalizedContext = localized
  }

  private fun updateStatisticsDiagnostics(page: Int) {
    if (page != 7) {
      statisticsDiagnosticsJob?.cancel()
      statisticsDiagnosticsJob = null
    } else if (statisticsDiagnosticsJob?.isActive != true) {
      val context = checkNotNull(applicationContext) { "Statistics require an initialized application context" }
      val core = nativeObserver
      statisticsDiagnosticsJob =
        statisticsDiagnostics.launch {
          val diagnostics = StatisticsDiagnostics(playerPreferences, decoderPreferences)
          while (isActive &&
            visibleStatisticsPageState.value == 7 &&
            advancedPreferences.enabledStatisticsPage.get() == 7
          ) {
            val state = _state.value
            val sample = diagnostics.sample(state, statisticsLocalizedContext ?: context).toString()
            withReadyCore(Unit) {
              if (isActive &&
                nativeObserver === core &&
                _state.value.generation == state.generation &&
                visibleStatisticsPageState.value == 7 &&
                advancedPreferences.enabledStatisticsPage.get() == 7
              ) {
                MPVLib.setPropertyString(STATISTICS_ANDROID_PROPERTY, sample)
              }
            }
            delay(if (state.paused) 2_000L else 1_000L)
          }
        }
    }
  }

  internal fun removeVideoFilter(label: String) {
    val removal = arrayOf("vf", "remove", "@$label")
    if (MpvConfigOverridePolicy.shouldSuppress(removal)) return
    withCore(Unit) {
      val filters = MPVLib.getPropertyNode("vf")?.toObject<List<JsonObject>>(Json).orEmpty()
      if (filters.any { (it["label"] as? JsonPrimitive)?.content == label }) {
        MPVLib.command(*removal)
      }
    }
  }

  /** Shared runtime path for the real Decoder preferences page and the existing debanding controls. */
  internal fun applyDebanding(mode: Debanding) =
    withReadyCore(Unit) {
      setOptionString("deband", if (mode == Debanding.GPU) "yes" else "no")
      removeVideoFilter("deband")
      if (mode == Debanding.CPU) command("vf", "add", "@deband:gradfun=radius=12")
    }

  fun observeProperty(
    property: String,
    format: Int,
  ) {
    withCore(Unit, allowInitializing = true) {
      if (observedProperties.add(property to format)) MPVLib.observeProperty(property, format)
    }
  }

  fun setOptionString(
    name: String,
    value: String,
  ): Int {
    if (MpvConfigOverridePolicy.isOwnedByMpvConf(name)) return 0
    return withCore(-1, allowInitializing = true) {
      val result = setNativeOptionLocked(name, value)
      if (nativeCoreReady && name == "user-agent" && result >= 0) {
        // A refreshed yt-dlp preference is the new default. Per-item headers in load()
        // must restore that value, not the preference captured at the first core startup.
        defaultUserAgent = value
        appliedUserAgent = value
      }
      result
    }
  }

  /**
   * Applies an app-owned integration prerequisite even when a broad mpv.conf ownership group is
   * selected. Use this only for infrastructure required to connect a bundled component to libmpv,
   * never for a user-facing playback preference.
   */
  fun setIntegrationOptionString(
    name: String,
    value: String,
  ): Int = withCore(-1, allowInitializing = true) { setNativeOptionLocked(name, value) }

  private fun setNativeOptionLocked(
    name: String,
    value: String,
  ): Int {
    if (!nativeCoreReady) return MPVLib.setOptionString(name, value)
    // List-operation suffixes are option syntax, not property names. In particular,
    // ytdl_hook must receive its bundled executable path when refreshing a live core.
    if (name == "script-opts-append") {
      MPVLib.command("change-list", "script-opts", "append", value)
    } else {
      MPVLib.setPropertyString(name, value)
    }
    return 0
  }

  fun getPropertyInt(property: String): Int? {
    cachedPropertyOnMain(propInt, property)?.let { return it }
    return readProperty(property) { MPVLib.getPropertyInt(property) }
  }

  // mpvlib's getPropertyLong delegates through Int; string conversion preserves all 64 bits.
  fun getPropertyLong(property: String): Long? {
    cachedPropertyOnMain(propLong, property)?.let { return it }
    return readProperty(property) { MPVLib.getPropertyString(property)?.toLongOrNull() }
  }

  fun setPropertyInt(
    property: String,
    value: Int,
  ) {
    if (MpvConfigOverridePolicy.isOwnedByMpvConf(property)) return
    withCore(Unit) {
      if (property in AUDIO_SUBTITLE_TRACK_PROPERTIES && MPVLib.getPropertyString(property)?.toIntOrNull() == value) {
        return@withCore
      }
      if (property == "vid") {
        suspendedVideoTrack = null
        deferredVideoSelectionGeneration = null
        if (value > 0 && !rendererOutputReady && loadedGeneration == _state.value.generation) {
          suspendedVideoTrack = SuspendedVideoTrack(value, _state.value.generation)
          return@withCore
        }
      }
      MPVLib.setPropertyInt(property, value)
    }
  }

  internal fun selectVideoTracks(
    expectedGeneration: Long,
    videoTrackId: Int,
    audioTrackId: Int?,
  ) {
    nativeLock.withLock {
      val current = _state.value
      if (!initialized ||
        current.generation != expectedGeneration ||
        loadedGeneration != expectedGeneration ||
        current.phase !in setOf(PlaybackPhase.READY, PlaybackPhase.BACKGROUND) ||
        MpvConfigOverridePolicy.isOwnedByMpvConf("vid")
      ) {
        return@withLock
      }

      val audioEnabled = MPVLib.getPropertyString("aid") != "no"
      setPropertyInt("vid", videoTrackId)
      if (audioEnabled && audioTrackId != null) setPropertyInt("aid", audioTrackId)
    }
  }

  /**
   * Switches the active HLS variant / MPEG-TS program on mpv 0.42+, where variants are exposed as
   * editions instead of video tracks. mpv restarts the demuxer at the current playback position for
   * live inputs, so this is the supported way to change adaptive quality without reloading the URL.
   */
  internal fun selectEdition(
    expectedGeneration: Long,
    editionIndex: Int,
  ) {
    nativeLock.withLock {
      val current = _state.value
      if (!initialized ||
        current.generation != expectedGeneration ||
        loadedGeneration != expectedGeneration ||
        current.phase !in setOf(PlaybackPhase.READY, PlaybackPhase.BACKGROUND) ||
        MpvConfigOverridePolicy.isOwnedByMpvConf("edition")
      ) {
        return@withLock
      }
      MPVLib.setPropertyInt("edition", editionIndex)
    }
  }

  fun getPropertyDouble(property: String): Double? {
    if (property !in ambientTransformProperties) {
      cachedPropertyOnMain(propDouble, property)?.let { return it }
    }
    return readProperty(property) {
      ambientVideoTransform?.get(property) ?: MPVLib.getPropertyDouble(property)
    }
  }

  fun setPropertyDouble(
    property: String,
    value: Double,
  ) {
    if (MpvConfigOverridePolicy.isOwnedByMpvConf(property)) return
    withCore(Unit) {
      if (property in ambientTransformProperties && ambientVideoTransform != null) {
        ambientVideoTransform!![property] = value
        return@withCore
      }
      when (property) {
        "time-pos" -> {
          rememberEofSeekLocked(value, listOf("absolute"))
          MPVLib.setPropertyDouble(property, value)
        }
        else -> MPVLib.setPropertyDouble(property, value)
      }
    }
  }

  fun getPropertyFloat(property: String): Float? {
    if (property !in ambientTransformProperties) {
      cachedPropertyOnMain(propFloat, property)?.let { return it }
    }
    return readProperty(property) {
      ambientVideoTransform?.get(property)?.toFloat() ?: MPVLib.getPropertyFloat(property)
    }
  }

  fun setPropertyFloat(
    property: String,
    value: Float,
  ) {
    if (MpvConfigOverridePolicy.isOwnedByMpvConf(property)) return
    withCore(Unit) {
      if (property in ambientTransformProperties && ambientVideoTransform != null) {
        ambientVideoTransform!![property] = value.toDouble()
      } else {
        MPVLib.setPropertyFloat(property, value)
      }
    }
  }

  internal fun setPlaybackSpeedForGeneration(
    expectedGeneration: Long,
    speed: Float,
    canApply: () -> Boolean,
  ): Boolean =
    withReadyCore(false) {
      val current = _state.value
      if (!canApply() ||
        current.generation != expectedGeneration ||
        loadedGeneration != expectedGeneration ||
        current.phase !in setOf(PlaybackPhase.READY, PlaybackPhase.BACKGROUND) ||
        MpvConfigOverridePolicy.isOwnedByMpvConf("speed")
      ) {
        return@withReadyCore false
      }
      MPVLib.setPropertyFloat("speed", speed)
      true
    }

  fun getPropertyBoolean(property: String): Boolean? {
    cachedPropertyOnMain(propBoolean, property)?.let { return it }
    return readProperty(property) { MPVLib.getPropertyBoolean(property) }
  }

  internal fun audiobookProgress(reachedEnd: Boolean = false): AudiobookProgress? =
    withCore(null) {
      val book = loadedPlaybackItem?.audiobook ?: return@withCore null
      val current = _state.value
      if (loadedGeneration != current.generation || current.phase == PlaybackPhase.STOPPING) return@withCore null
      if (!reachedEnd && current.phase !in setOf(PlaybackPhase.READY, PlaybackPhase.BACKGROUND)) return@withCore null
      if (reachedEnd) loadedAudiobookEnded = true
      val position =
        if (reachedEnd) {
          loadedAudiobookDurationMs
        } else {
          val seconds = MPVLib.getPropertyDouble("time-pos")?.takeIf { it.isFinite() } ?: return@withCore null
          (seconds * 1000).toLong().coerceAtLeast(0)
        }
      AudiobookProgress(
        book,
        position,
        loadedAudiobookEnded || MPVLib.getPropertyBoolean("eof-reached") == true,
        android.os.SystemClock.elapsedRealtimeNanos(),
      )
    }

  internal fun bookmarkSnapshot(): Pair<PlaybackItem, Long>? =
    withReadyCore(null) {
      val state = _state.value
      val item = loadedPlaybackItem ?: return@withReadyCore null
      if (state.phase !in setOf(PlaybackPhase.READY, PlaybackPhase.BACKGROUND) ||
        loadedGeneration != state.generation ||
        state.currentItem?.stableId != item.stableId ||
        state.currentItem.audiobook != item.audiobook ||
        MPVLib.getPropertyBoolean("seekable") == false
      ) {
        return@withReadyCore null
      }
      val position =
        MPVLib.getPropertyDouble("time-pos")?.takeIf { it.isFinite() && it >= 0 } ?: return@withReadyCore null
      item to (position * 1000).toLong()
    }

  internal fun <T> readLoadedPlaybackState(
    mediaIdentifier: String,
    capture: (positionSeconds: Double, durationSeconds: Double, item: PlaybackItem) -> T,
  ): T? =
    withReadyCore(null) {
      val current = _state.value
      val item = loadedPlaybackItem ?: return@withReadyCore null
      if (item.stableId != mediaIdentifier ||
        loadedGeneration != current.generation ||
        current.phase !in setOf(PlaybackPhase.READY, PlaybackPhase.BACKGROUND)
      ) {
        return@withReadyCore null
      }
      val position =
        MPVLib.getPropertyDouble("time-pos")?.takeIf { it.isFinite() && it >= 0.0 }
          ?: return@withReadyCore null
      val duration = MPVLib.getPropertyDouble("duration")?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
      capture(position, duration, item)
    }

  internal fun applyAudiobookSpeed(
    generation: Long,
    speed: Float,
  ) = withCore(Unit) {
    if (_state.value.generation != generation ||
      _state.value.currentItem?.audiobook == null ||
      MpvConfigOverridePolicy.isOwnedByMpvConf("speed")
    ) {
      return@withCore
    }
    if (speedBeforeAudiobook == null) speedBeforeAudiobook = MPVLib.getPropertyDouble("speed")?.toFloat() ?: 1f
    MPVLib.setPropertyDouble("speed", speed.coerceIn(0.1f, 4f).toDouble())
  }

  fun startSleepTimer(seconds: Int) =
    withCore(Unit) {
      clearSleepTimerLocked()
      if (seconds <= 0 || _state.value.currentItem == null) return@withCore
      _sleepTimerRemaining.value = seconds
      val deadline = SystemClock.elapsedRealtime() + seconds * 1_000L
      sleepTimerJob =
        sleepTimerScope.launch {
          while (true) {
            val remaining = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
            val expired =
              withCore(true) {
                if (sleepTimerJob !== coroutineContext[Job]) return@withCore true
                _sleepTimerRemaining.value = ((remaining + 999L) / 1_000L).toInt()
                if (remaining == 0L) {
                  sleepTimerJob = null
                  finishSleepTimerLocked()
                }
                remaining == 0L
              }
            if (expired) break
            delay((remaining - 1L) % 1_000L + 1L)
          }
        }
    }

  fun startSleepTimerAtSongEnd() =
    withCore(Unit) {
      val current = _state.value
      if (current.currentItem == null ||
        current.currentItem.audiobook != null ||
        current.phase !in setOf(PlaybackPhase.LOADING, PlaybackPhase.READY, PlaybackPhase.BACKGROUND)
      ) {
        return@withCore
      }
      clearSleepTimerLocked()
      if (current.phase != PlaybackPhase.LOADING &&
        MPVLib.getPropertyBoolean("eof-reached") == true &&
        MPVLib.getPropertyDouble("duration")?.let { duration ->
          duration > 0 && isAtFileEnd(duration, MPVLib.getPropertyDouble("time-pos") ?: 0.0)
        } == true
      ) {
        sleepTimerEofGeneration = current.generation
        finishSleepTimerLocked()
      } else {
        _sleepAtSongEnd.value = true
      }
    }

  /** Runs before repeat or queue advance, whichever playback owner receives EOF. */
  internal fun handleSleepTimerEndOfSong(generation: Long): Boolean =
    withCore(false) {
      if (!isCurrentGeneration(generation)) return@withCore false
      // keep-open and END_FILE can both report the same EOF, including across an owner handoff.
      if (sleepTimerEofGeneration == generation) return@withCore true
      if (!_sleepAtSongEnd.value) return@withCore false
      _sleepAtSongEnd.value = false
      sleepTimerEofGeneration = generation
      finishSleepTimerLocked()
      true
    }

  private fun clearSleepTimerLocked() {
    sleepTimerJob?.cancel()
    sleepTimerJob = null
    _sleepTimerRemaining.value = 0
    _sleepAtSongEnd.value = false
  }

  private fun finishSleepTimerLocked() {
    setPropertyBoolean("pause", true)
    applicationContext?.let { context ->
      AppToast.makeText(context, R.string.toast_sleep_timer_ended, AppToast.LENGTH_SHORT).show()
    }
  }

  fun setPropertyBoolean(
    property: String,
    value: Boolean,
  ) {
    if (MpvConfigOverridePolicy.isOwnedByMpvConf(property)) return
    withCore(Unit) {
      if (property == "pause") {
        AudiobookPlayback.onPauseRequested(value)
        if (!value && _state.value.phase != PlaybackPhase.LOADING) prepareResumeFromEofLocked()
        desiredPaused = value
        // Loading may include an asynchronous saved-position restore. Record user/service intent
        // now, then apply it once the load owner publishes READY.
        if (_state.value.phase != PlaybackPhase.LOADING) {
          MPVLib.setPropertyBoolean(property, value)
        }
        updateState { it.copy(paused = value) }
        propBoolean.emit(property, value)
        refreshBufferingState()
      } else if (property == "mute" && playbackTransitionAudioGuardPreviousMute != null) {
        // A user mute/unmute action while the transition guard is active should update the value that
        // will be restored, but must not open the guard and leak transition audio immediately.
        playbackTransitionAudioGuardPreviousMute = value
        MPVLib.setPropertyBoolean("mute", true)
      } else {
        MPVLib.setPropertyBoolean(property, value)
      }
    }
  }

  private fun rememberEofSeekLocked(
    target: Double,
    flags: List<String>,
  ): Boolean {
    val current = _state.value
    if (!target.isFinite() ||
      current.currentItem == null ||
      current.currentItem.audiobook != null ||
      loadedGeneration != current.generation ||
      (current.phase != PlaybackPhase.READY && current.phase != PlaybackPhase.BACKGROUND) ||
      MPVLib.getPropertyBoolean("eof-reached") != true ||
      MPVLib.getPropertyBoolean("seekable") == false
    ) {
      return false
    }

    val seeksBackwards =
      when {
        "absolute-percent" in flags -> target < 100.0
        "absolute" in flags -> target < (MPVLib.getPropertyDouble("duration") ?: Double.POSITIVE_INFINITY)
        else -> target < 0.0
      }
    if (!seeksBackwards) return false
    if (pendingEofSeekGeneration != current.generation) {
      desiredPaused = MPVLib.getPropertyBoolean("pause") ?: current.paused
    }
    pendingEofSeekGeneration = current.generation
    return true
  }

  private fun prepareSeekCommandLocked(command: Array<out String>): Array<out String> {
    if (command.firstOrNull() != "seek") return command
    loadedAudiobookEnded = false
    val target = command.getOrNull(1)?.toDoubleOrNull() ?: return command
    val flags = command.getOrNull(2)?.split('+') ?: listOf("relative")
    val fromEof = rememberEofSeekLocked(target, flags)
    if (!fromEof ||
      target != 0.0 ||
      "exact" in flags ||
      ("absolute" !in flags && "absolute-percent" !in flags)
    ) {
      return command
    }

    return command
      .toMutableList()
      .apply {
        this[2] = (flags.filterNot { it == "keyframes" } + "exact").joinToString("+")
      }.toTypedArray()
  }

  private fun prepareResumeFromEofLocked() {
    val current = _state.value
    if (current.currentItem == null ||
      current.currentItem.audiobook != null ||
      loadedGeneration != current.generation ||
      pendingEofSeekGeneration == current.generation ||
      (current.phase != PlaybackPhase.READY && current.phase != PlaybackPhase.BACKGROUND) ||
      MPVLib.getPropertyBoolean("eof-reached") != true ||
      MPVLib.getPropertyBoolean("seeking") == true ||
      MPVLib.getPropertyBoolean("seekable") == false
    ) {
      return
    }

    val duration = MPVLib.getPropertyDouble("duration")?.takeIf { it.isFinite() && it > 0.0 } ?: return
    val position = MPVLib.getPropertyDouble("time-pos")?.takeIf { it.isFinite() } ?: return
    if (!isAtFileEnd(duration, position)) return
    MPVLib.command(*prepareSeekCommandLocked(arrayOf("seek", "0", "absolute+exact")))
  }

  /** Atomically toggles pause so rapid UI/media-button taps cannot race separate reads and writes. */
  fun togglePause(): Boolean? =
    withCore(default = null) {
      val currentPaused =
        if (_state.value.phase == PlaybackPhase.LOADING) {
          desiredPaused
        } else {
          MPVLib.getPropertyBoolean("pause") ?: desiredPaused
        }
      val nextPaused = !currentPaused
      AudiobookPlayback.onPauseRequested(nextPaused)
      if (!nextPaused && _state.value.phase != PlaybackPhase.LOADING) prepareResumeFromEofLocked()
      desiredPaused = nextPaused
      if (_state.value.phase != PlaybackPhase.LOADING) {
        MPVLib.setPropertyBoolean("pause", nextPaused)
      }
      updateState { it.copy(paused = nextPaused) }
      propBoolean.emit("pause", nextPaused)
      refreshBufferingState()
      nextPaused
    }

  fun getPropertyString(property: String): String? {
    cachedPropertyOnMain(propString, property)?.let { return it }
    return readProperty(property) { MPVLib.getPropertyString(property) }
  }

  /**
   * The current item's source in a form that still resolves after this session ends.
   *
   * For SMB/FTP/WebDAV media mpv reports the *loopback proxy URL* through `path` — a random port plus
   * a one-shot capability token — so anything persisted from it is dead by the next launch. The queue
   * item keeps the durable reference the proxy was built from, and is preferred whenever the live path
   * points back at our own proxy. Local and `content://` media are passed through untouched.
   */
  fun persistableSourceUri(): String {
    val livePath = getPropertyString("path").orEmpty()
    if (!isLoopbackProxyUrl(livePath)) return livePath
    return state.value.currentItem
      ?.originalUri
      ?.takeIf { it.isNotBlank() } ?: livePath
  }

  private fun isLoopbackProxyUrl(raw: String): Boolean {
    if (!raw.startsWith("http://", ignoreCase = true)) return false
    val authority = raw.substringAfter("://").substringBefore('/')
    val host = authority.substringBeforeLast(':', authority).removeSurrounding("[", "]").lowercase()
    return host == "127.0.0.1" || host == "localhost" || host == "0.0.0.0" || host == "::1"
  }

  fun getPropertyNode(property: String): MPVNode? = readProperty(property) { MPVLib.getPropertyNode(property) }

  /**
   * Runs [block] atomically against [generation]'s loaded file.
   *
   * The native lock serializes this with load/stop, so a geometry read can never combine the
   * previous file's properties with the next request. Returns null once [generation] is superseded.
   */
  internal fun <T> readLoadedMedia(
    generation: Long,
    block: (PropertyReader) -> T?,
  ): T? =
    withReadyCore(null) {
      if (generation <= 0L || loadedGeneration != generation || _state.value.generation != generation) {
        return@withReadyCore null
      }
      runCatching { block(LockedPropertyReader) }.getOrNull()
    }

  /** The queue item [generation] loaded, or null once that load is superseded. */
  internal fun loadedItem(generation: Long): PlaybackItem? =
    withReadyCore(null) {
      loadedPlaybackItem.takeIf {
        generation > 0L && loadedGeneration == generation && _state.value.generation == generation
      }
    }

  internal interface PropertyReader {
    fun int(property: String): Int?

    fun double(property: String): Double?

    fun string(property: String): String?

    fun node(property: String): MPVNode?
  }

  private object LockedPropertyReader : PropertyReader {
    override fun int(property: String): Int? = runCatching { MPVLib.getPropertyInt(property) }.getOrNull()

    override fun double(property: String): Double? = runCatching { MPVLib.getPropertyDouble(property) }.getOrNull()

    override fun string(property: String): String? = runCatching { MPVLib.getPropertyString(property) }.getOrNull()

    override fun node(property: String): MPVNode? = MPVLib.getPropertyNode(property)
  }

  /** The session owns this filter so toggles and track changes also work without a player screen. */
  private fun startSpatialAudioObserverLocked() {
    if (spatialAudioObserverStarted) return
    spatialAudioObserverStarted = true
    nativeEvents.launch {
      combine(
        audioPreferences.spatialAudio.changes(),
        audioPreferences.audioChannels.changes(),
        combine(audioPreferences.autoEqProfile.changes(), audioPreferences.autoEqEnabled.changes()) { saved, active ->
          if (active) saved else ""
        },
        audioPreferences.equalizerEnabled.changes(),
      ) { _, _, savedAutoEq, _ -> savedAutoEq }
        .collect { savedAutoEq ->
          val profile = AutoEq.restore(savedAutoEq)
          nativeLock.withLock {
            selectedAutoEqProfile = profile
            failedAutoEqGeneration = null
            appliedAutoEqFilter = null
            autoEqUnavailableState.value = savedAutoEq.isNotBlank() && profile == null
            applySpatialAudioLocked()
          }
        }
    }
    nativeEvents.launch {
      audioPreferences.skipSilence.changes().collect {
        nativeLock.withLock { applySkipSilenceLocked() }
      }
    }
    nativeEvents.launch {
      combine(
        audioPreferences.crossfadeSeconds.changes(),
        playerPreferences.autoplayNextAudio.changes(),
        _queue,
        _sleepAtSongEnd,
      ) { _, _, _, _ -> }
        .collect { nativeLock.withLock { applyCrossfadeLocked() } }
    }
  }

  /**
   * mpvlib crossfades into the file mpv plays next by itself, but this app replaces the playing file
   * instead (loadfile replace with keep-open). --audio-crossfade-next tells mpv that load() starts
   * another song once this one ends, so mpv holds the end of it back to play over that song.
   */
  private fun applyCrossfadeLocked() {
    if (!nativeCoreReady) return
    runCatching {
      // The queue moves on before load() replaces a song whose crossfade already started.
      if (crossfadeIntoNextLoad && MPVLib.getPropertyBoolean("eof-reached") == true) return
      val seconds =
        if (MpvConfigOverridePolicy.isOwnedByMpvConf(CROSSFADE_OPTION)) {
          MPVLib.getPropertyDouble(CROSSFADE_OPTION) ?: 0.0
        } else {
          audioPreferences.crossfadeSeconds
            .get()
            .coerceIn(0, AudioPreferences.MAX_CROSSFADE_SECONDS)
            .toDouble()
            .also { MPVLib.setPropertyDouble(CROSSFADE_OPTION, it) }
        }
      val intoNext = seconds > 0.0 && loadsNextSongAtEndLocked()
      MPVLib.setPropertyBoolean(CROSSFADE_NEXT_OPTION, intoNext)
      crossfadeSeconds = seconds
      crossfadeIntoNextLoad = intoNext
    }.onFailure { error ->
      Log.w(TAG, "Unable to update crossfade", error)
    }
  }

  /** Whether the end-of-file handlers load() a different song once the playing song ends. */
  private fun loadsNextSongAtEndLocked(): Boolean {
    val current = _state.value.currentItem ?: return false
    val queue = _queue.value
    if (_sleepAtSongEnd.value ||
      current.audiobook != null ||
      !current.isDefinitelyAudioOnly() ||
      queue.items.size < 2 ||
      queue.repeatMode == RepeatMode.ONE ||
      (!playerPreferences.autoplayNextAudio.get() && queue.repeatMode != RepeatMode.ALL)
    ) {
      return false
    }
    val next = PlaybackQueueReducer.peekNext(queue) ?: return false
    return next.audiobook == null && next.isDefinitelyAudioOnly() && !next.requiresTorrentResolution()
  }

  internal fun isAtFileEnd(
    duration: Double,
    position: Double,
  ): Boolean {
    val crossfadeSlack = if (crossfadeIntoNextLoad) minOf(crossfadeSeconds, duration / 2) else 0.0
    val endThreshold = duration - END_OF_FILE_SLACK_SECONDS - crossfadeSlack
    if (duration <= 0.0 || position >= endThreshold) return true

    return withReadyCore(false) {
      if (MPVLib.getPropertyBoolean("eof-reached") != true) return@withReadyCore false
      val filters = MPVLib.getPropertyNode("af")?.asArray()
      val skippingSilence =
        filters?.any { it["name"]?.asString() == SKIP_SILENCE_NAME && it["enabled"]?.asBoolean() == true } == true
      if (!skippingSilence) return@withReadyCore false

      // The demuxer may have finished while the audible clock is still before a skipped
      // stretch. For streams, still require that the reader made it to the end of the track.
      val cache = MPVLib.getPropertyNode("demuxer-cache-state") ?: return@withReadyCore false
      if (cache["eof"]?.asBoolean() != true) return@withReadyCore false
      val readerPosition = cache["reader-pts"]?.asDouble()
      readerPosition?.let { it >= endThreshold } ?: !activeFileUsesNetworkLocked()
    }
  }

  /** Keeps mpvlib's skipsilence filter first in the chain while skip silence is on. */
  private fun applySkipSilenceLocked() {
    if (!nativeCoreReady || MpvConfigOverridePolicy.isOwnedByMpvConf("af")) return
    runCatching {
      // Encoded passthrough must reach the receiver unchanged.
      val desired =
        audioPreferences.skipSilence.get() &&
          MPVLib.getPropertyString("audio-params/format")?.startsWith("spdif") != true &&
          MPVLib.getPropertyString("audio-out-params/format")?.startsWith("spdif") != true
      val filters = MPVLib.getPropertyNode("af")?.toObject<List<JsonObject>>(Json).orEmpty()
      val present = filters.any { (it["label"] as? JsonPrimitive)?.content == SKIP_SILENCE_LABEL }
      if (present && !desired) MPVLib.command("af", "remove", "@$SKIP_SILENCE_LABEL")
      // First in the chain, so the filters after it do not change what counts as silence.
      if (!present && desired) MPVLib.command("af", "pre", SKIP_SILENCE_FILTER)
    }.onFailure { error ->
      Log.w(TAG, "Unable to update skip silence", error)
    }
  }

  private fun shouldApplySpatialAudioLocked(): Boolean {
    if (!nativeCoreReady ||
      !audioPreferences.spatialAudio.get() ||
      audioPreferences.audioChannels.get() == AudioChannels.Mono ||
      MpvConfigOverridePolicy.isOwnedByMpvConf("af")
    ) {
      return false
    }
    val current = _state.value
    if (current.currentItem == null ||
      loadedGeneration != current.generation ||
      current.phase !in setOf(PlaybackPhase.READY, PlaybackPhase.BACKGROUND)
    ) {
      return false
    }
    val channels = MPVLib.getPropertyInt("audio-params/channel-count") ?: return false
    if (channels != 2) return false
    if (MPVLib.getPropertyString("audio-channels") == "mono") return false
    // Encoded passthrough must reach the receiver unchanged.
    return MPVLib.getPropertyString("audio-params/format")?.startsWith("spdif") != true &&
      MPVLib.getPropertyString("audio-out-params/format")?.startsWith("spdif") != true
  }

  private fun desiredSpatialFilterLocked(): String? = SPATIAL_AUDIO_FILTER.takeIf { shouldApplySpatialAudioLocked() }

  private fun applySpatialAudioLocked() {
    if (!nativeCoreReady || MpvConfigOverridePolicy.isOwnedByMpvConf("af")) return
    // Track changes and channel settings can replace or rebuild the filter chain.
    applySkipSilenceLocked()
    var changed = false
    runCatching {
      val desired = desiredSpatialFilterLocked()
      val filters = MPVLib.getPropertyNode("af")?.toObject<List<JsonObject>>(Json).orEmpty()
      val present = filters.any { (it["label"] as? JsonPrimitive)?.content == SPATIAL_AUDIO_LABEL }
      if (desired == null && present) {
        MPVLib.command("af", "remove", "@$SPATIAL_AUDIO_LABEL")
      }
      if (desired != null && (!present || appliedSpatialFilter != desired)) {
        MPVLib.command("af", "add", desired)
        changed = true
        val applied = MPVLib.getPropertyNode("af")?.toObject<List<JsonObject>>(Json).orEmpty()
        check(applied.any { (it["label"] as? JsonPrimitive)?.content == SPATIAL_AUDIO_LABEL })
      }
      appliedSpatialFilter = desired
    }.onFailure { error ->
      appliedSpatialFilter = null
      Log.w(TAG, "Unable to update spatial audio", error)
    }
    applyAutoEqLocked(moveToEnd = changed)
  }

  private fun desiredAutoEqFilterLocked(): String? {
    if (!nativeCoreReady ||
      !audioPreferences.equalizerEnabled.get() ||
      !audioPreferences.autoEqEnabled.get() ||
      MpvConfigOverridePolicy.isOwnedByMpvConf("af") ||
      failedAutoEqGeneration == _state.value.generation
    ) {
      return null
    }
    val state = _state.value
    val item = state.currentItem ?: return null
    if (loadedGeneration != state.generation ||
      state.phase !in setOf(PlaybackPhase.READY, PlaybackPhase.BACKGROUND) ||
      !item.isDefinitelyAudioOnly() ||
      item.audiobook != null ||
      MPVLib.getPropertyString("audio-params/format")?.startsWith("spdif") == true ||
      MPVLib.getPropertyString("audio-out-params/format")?.startsWith("spdif") == true
    ) {
      return null
    }
    return selectedAutoEqProfile?.mpvFilter()
  }

  private fun applyAutoEqLocked(moveToEnd: Boolean = false) {
    if (!nativeCoreReady || MpvConfigOverridePolicy.isOwnedByMpvConf("af")) return
    runCatching {
      val desired = desiredAutoEqFilterLocked()
      val filters = MPVLib.getPropertyNode("af")?.toObject<List<JsonObject>>(Json).orEmpty()
      var present = filters.any { (it["label"] as? JsonPrimitive)?.content == AutoEq.FILTER_LABEL }
      if (present && (desired == null || moveToEnd)) {
        MPVLib.command("af", "remove", "@${AutoEq.FILTER_LABEL}")
        present = false
      }
      if (desired != null && (!present || appliedAutoEqFilter != desired)) {
        MPVLib.command("af", "add", desired)
        val applied = MPVLib.getPropertyNode("af")?.toObject<List<JsonObject>>(Json).orEmpty()
        check(applied.any { (it["label"] as? JsonPrimitive)?.content == AutoEq.FILTER_LABEL })
      }
      appliedAutoEqFilter = desired
      autoEqUnavailableState.value = failedAutoEqGeneration == _state.value.generation ||
        (
          audioPreferences.autoEqEnabled.get() &&
            audioPreferences.autoEqProfile.get().isNotBlank() &&
            selectedAutoEqProfile == null
        )
    }.onFailure { error ->
      failedAutoEqGeneration = _state.value.generation
      autoEqUnavailableState.value = true
      appliedAutoEqFilter = null
      val _ =
        runCatching {
          val filters = MPVLib.getPropertyNode("af")?.toObject<List<JsonObject>>(Json).orEmpty()
          if (filters.any { (it["label"] as? JsonPrimitive)?.content == AutoEq.FILTER_LABEL }) {
            MPVLib.command("af", "remove", "@${AutoEq.FILTER_LABEL}")
          }
        }
      Log.w(TAG, "Unable to update AutoEq", error)
    }
  }

  fun setPropertyString(
    property: String,
    value: String,
  ) {
    if (MpvConfigOverridePolicy.isOwnedByMpvConf(property)) return
    withCore(Unit) {
      if (property in AUDIO_SUBTITLE_TRACK_PROPERTIES && MPVLib.getPropertyString(property) == value) {
        return@withCore
      }
      val detachedDecoder = detachedDecoderRestore
      if (property == "hwdec" && detachedDecoder != null) {
        // The detached software decoder stays until a renderer returns; that is when this applies.
        detachedDecoderRestore = detachedDecoder.copy(hwdec = value)
        return@withCore
      }
      if (property == "vid") {
        // Explicit selections supersede a lifecycle suspension. In particular, a user choosing
        // no video must not have the previously suspended track silently restored on return.
        suspendedVideoTrack = null
        deferredVideoSelectionGeneration = null
        if (!rendererOutputReady) {
          val selected = value.toIntOrNull()
          if (selected != null && selected > 0 && loadedGeneration == _state.value.generation) {
            suspendedVideoTrack = SuspendedVideoTrack(selected, _state.value.generation)
            return@withCore
          }
          if (value == "auto") {
            deferredVideoSelectionGeneration = _state.value.generation
            return@withCore
          }
        }
      }

      // Some shader-stack managers replace the whole list instead of using change-list/remove.
      // If that replacement drops Ambient, restore the base video scale before the next frame.
      if (property == "glsl-shaders" &&
        activeAmbientShaderPaths.isNotEmpty() &&
        !value.contains(AMBIENT_SHADER_PREFIX)
      ) {
        applyAmbientRenderStateLocked(listOf("glsl-shaders" to value))
        activeAmbientShaderPaths.clear()
        return@withCore
      }
      // A preference update can race with a shader install. Enforce the composition boundary
      // under the same native lock, rather than trusting a blend value calculated before it.
      val spatialFilter = if (property == "af") desiredSpatialFilterLocked() else null
      val spatialLabel = spatialFilter?.substringBefore(':')
      val valueWithSpatial =
        when {
          property == "blend-subtitles" && isAmbientShaderActive -> "no"
          property == "sub-use-margins" && youTubeAmbientSubtitleMargins != null -> {
            youTubeAmbientSubtitleMargins = youTubeAmbientSubtitleMargins?.first?.let { it to value }
            "no"
          }
          spatialFilter != null && !value.contains("$spatialLabel:") ->
            listOf(value, spatialFilter).filter { it.isNotBlank() }.joinToString(",")
          else -> value
        }
      val autoEqFilter = if (property == "af") desiredAutoEqFilterLocked() else null
      val effectiveValue =
        if (autoEqFilter != null && !valueWithSpatial.contains("@${AutoEq.FILTER_LABEL}:")) {
          listOf(valueWithSpatial, autoEqFilter).filter { it.isNotBlank() }.joinToString(",")
        } else {
          valueWithSpatial
        }
      MPVLib.setPropertyString(property, effectiveValue)
      if (property == "af") {
        appliedSpatialFilter = spatialFilter
        appliedAutoEqFilter = autoEqFilter
        applySpatialAudioLocked()
      }
      when (property) {
        "user-agent" -> appliedUserAgent = value
        "http-header-fields" -> appliedHttpHeaderFields = value
      }
    }
  }

  fun grabThumbnail(dimension: Int): Bitmap? = withCore(null) { MPVLib.grabThumbnail(dimension) }

  fun grabThumbnailFast(
    path: String,
    position: Double = 0.0,
    dimension: Int,
    useHwDec: Boolean = true,
  ): Bitmap? {
    // Fast thumbnails use their own native player. Holding nativeLock while they decode a
    // network/keyframe-heavy source blocks every command sent to the active player, including
    // seek, pause and surface updates. Only snapshot core availability under the lock.
    if (!nativeLock.withLock { initialized }) return null
    return MPVLib.grabThumbnailFast(path, position, dimension, useHwDec)
  }

  fun setThumbnailJavaVM(context: Context) {
    withCore(Unit) { MPVLib.setThumbnailJavaVM(context.applicationContext) }
  }

  /**
   * Registers a network sidecar (for example an external subtitle) under this media generation.
   * Sidecars are released automatically on the next load, stop, shutdown, or core destruction.
   */
  fun registerAuxiliaryNetworkStream(
    connectionId: Long,
    filePath: String,
    fileSize: Long = -1L,
    mimeType: String = "application/octet-stream",
    expectedGeneration: Long? = null,
  ): String? =
    nativeLock.withLock {
      if (!initialized || (expectedGeneration != null && _state.value.generation != expectedGeneration)) {
        return@withLock null
      }

      val proxy = NetworkStreamingProxy.getInstance()
      val streamId = "sidecar-${streamSequence.incrementAndGet()}"
      val uri =
        proxy.registerStream(
          streamId = streamId,
          connectionId = connectionId,
          filePath = filePath,
          fileSize = fileSize,
          mimeType = mimeType,
        )
      auxiliaryNetworkStreams[uri] = NetworkStreamRegistration(proxy = proxy, streamId = streamId)
      uri
    }

  fun unregisterAuxiliaryNetworkStream(uri: String) {
    val registration = nativeLock.withLock { auxiliaryNetworkStreams.remove(uri) }
    registration?.let(::releaseNetworkStream)
  }

  override fun eventProperty(property: String) {
    propBoolean.emit(property, null)
    propString.emit(property, null)
    propDouble.emit(property, null)
    propFloat.emit(property, null)
    propLong.emit(property, null)
    propInt.emit(property, null)
    propNode.emit(property, null)
    if (property == "audio-params" || property == "audio-out-params") applySpatialAudioLocked()
    if (property in BUFFERING_STATUS_PROPERTIES) refreshBufferingState()
    observerSnapshot().forEach { observer -> val _ = runCatching { observer.eventProperty(property) } }
  }

  override fun eventProperty(
    property: String,
    value: Long,
  ) {
    // The player observes time-pos in whole seconds; see the Double overload.
    if (property == "time-pos" && seekWaitsOnlyForDecoder) refreshBufferingState()
    if (shouldSuppressTimelineUpdate(property)) {
      propLong.emit(property, null)
      propInt.emit(property, null)
      return
    }
    propLong.emit(property, value)
    propInt.emit(property, value.toInt())
    observerSnapshot().forEach { observer -> val _ = runCatching { observer.eventProperty(property, value) } }
  }

  override fun eventProperty(
    property: String,
    value: Boolean,
  ) {
    val effectiveValue =
      if (property == "pause" && _state.value.phase == PlaybackPhase.LOADING) _state.value.paused else value
    if (property == "pause") updateState { it.copy(paused = effectiveValue) }
    if (property == "eof-reached" && !value) sleepTimerEofGeneration = null
    propBoolean.emit(property, effectiveValue)
    if (property in BUFFERING_STATUS_PROPERTIES) refreshBufferingState()
    observerSnapshot().forEach { observer -> val _ = runCatching { observer.eventProperty(property, effectiveValue) } }
  }

  override fun eventProperty(
    property: String,
    value: String,
  ) {
    propString.emit(property, value)
    observerSnapshot().forEach { observer -> val _ = runCatching { observer.eventProperty(property, value) } }
  }

  override fun eventProperty(
    property: String,
    value: Double,
  ) {
    // mpv keeps `seeking` set while it works through queued seeks, so only the new target shows
    // when a seek that started inside the cache moves outside it.
    if (property == "time-pos" && seekWaitsOnlyForDecoder) refreshBufferingState()
    if (shouldSuppressTimelineUpdate(property)) {
      propDouble.emit(property, null)
      propFloat.emit(property, null)
      return
    }
    propDouble.emit(property, value)
    propFloat.emit(property, value.toFloat())
    observerSnapshot().forEach { observer -> val _ = runCatching { observer.eventProperty(property, value) } }
  }

  override fun eventProperty(
    property: String,
    value: MPVNode,
  ) {
    if (property == STATISTICS_STATE_PROPERTY) {
      val state = value.asString()
      if (state != null) {
        onStatisticsState(state)
      } else if (value !== MPVNode.None) {
        Log.w(TAG, "Invalid statistics state node from mpv")
      }
    }
    propNode.emit(property, value)
    if (property == "audio-params" || property == "audio-out-params") applySpatialAudioLocked()
    observerSnapshot().forEach { observer -> val _ = runCatching { observer.eventProperty(property, value) } }
  }

  override fun event(
    eventId: Int,
    data: MPVNode,
  ) {
    val shutdownObservers = if (eventId == MPVLib.MpvEvent.MPV_EVENT_SHUTDOWN) observerSnapshot() else null
    val shouldForward =
      nativeLock.withLock {
        when (eventId) {
          MPVLib.MpvEvent.MPV_EVENT_START_FILE -> {
            // loadfile 'replace' commands can coalesce inside one mpv dispatch batch, in which case
            // mpv only ever starts the newest target and emits a single START_FILE for it. Any
            // per-load FIFO desyncs permanently on that skip, so the started file is always
            // attributed to the latest requested generation.
            if (_state.value.phase != PlaybackPhase.STOPPING) {
              updateState { it.copy(phase = PlaybackPhase.LOADING, activeGeneration = it.generation) }
              beginSessionBatteryMeasurementLocked(_state.value.generation)
              applySpatialAudioLocked()
              applyCrossfadeLocked()
            }
            if (supersededStopGeneration != 0L && _state.value.generation > supersededStopGeneration) {
              // libmpv normally delivers the old STOP END_FILE before START_FILE for the replacement.
              // Once the new file has started, do not let this marker affect a later genuine stop.
              supersededStopGeneration = 0L
            }
            true
          }
          MPVLib.MpvEvent.MPV_EVENT_FILE_LOADED -> {
            val current = _state.value
            if (current.phase == PlaybackPhase.STOPPING) {
              val _ = runCatching { MPVLib.command("stop") }
              return@withLock true
            }
            supersededStopGeneration = 0L
            loadedGeneration = current.generation
            pendingEofSeekGeneration = null
            loadedPlaybackItem = current.currentItem
            loadedAudiobookEnded = false
            loadedAudiobookDurationMs = ((MPVLib.getPropertyDouble("duration") ?: 0.0) * 1000).toLong().coerceAtLeast(0)
            current.currentItem?.let { AudiobookPlayback.onFileLoaded(it, current.generation) }
            val restoringPosition = pendingPositionRestoreGeneration == current.generation
            val appliedPaused = restoringPosition || desiredPaused
            // Track/decoder replacement is now complete. Apply the latest user/service intent
            // once instead of allowing pause writes to race the load operation. Saved-position
            // loads stay paused until PlayerActivity finishes the database lookup and seek.
            // A fresh, audible load stays paused inside mpv until PLAYBACK_RESTART. There the
            // transition mute is released first and playback starts after, so no audio is flowing
            // while the mute is lifted.
            val holdForTransitionMute =
              !restoringPosition &&
                !desiredPaused &&
                playbackTransitionAudioGuardCanRestore &&
                playbackTransitionAudioGuardPreviousMute != null
            playbackTransitionStartHold = holdForTransitionMute
            MPVLib.setPropertyBoolean("pause", appliedPaused || holdForTransitionMute)
            if (holdForTransitionMute) scheduleTransitionStartHoldFailsafeLocked()
            // A Surface can disappear while loadfile/yt-dlp is still selecting tracks. Keep the
            // new file audio-only until a renderer exists; never reuse the outgoing file's id.
            if (!rendererOutputReady || !current.surfaceAttached) suspendVideoTrackLocked()
            // FILE_LOADED and native renderer activation can arrive in either order. JNI surface
            // attachment alone is not readiness: selecting video before wid is applied and the
            // output is requested can make MediaCodec drop the track. Also cover a Surface lost
            // during an in-flight load.
            if (current.currentItem?.videoSelection() == PlaybackVideoSelection.IMMEDIATE &&
              suspendedVideoTrack == null
            ) {
              val selectedVideoTrack = MPVLib.getPropertyString("vid")?.toIntOrNull()
              if (selectedVideoTrack == null || selectedVideoTrack <= 0) {
                deferredVideoSelectionGeneration = current.generation
              }
            }
            updateState {
              it.copy(
                phase =
                  if (restoringPosition) {
                    PlaybackPhase.LOADING
                  } else if (it.phase == PlaybackPhase.BACKGROUND) {
                    PlaybackPhase.BACKGROUND
                  } else {
                    PlaybackPhase.READY
                  },
                activeGeneration = it.generation,
                paused = appliedPaused,
                error = null,
                youtubeAuthenticationRequired = false,
              )
            }
            propBoolean.emit("pause", appliedPaused)
            restoreSuspendedVideoTrackLocked()
            applyDeferredVideoSelectionLocked()
            applySpatialAudioLocked()
            refreshBufferingState()
            true
          }
          MPVLib.MpvEvent.MPV_EVENT_PLAYBACK_RESTART -> {
            val current = _state.value
            if (current.playbackStartedAtMs == null &&
              current.activeGeneration == current.generation &&
              loadedGeneration == current.generation &&
              current.phase in setOf(PlaybackPhase.LOADING, PlaybackPhase.READY, PlaybackPhase.BACKGROUND)
            ) {
              updateState { it.copy(playbackStartedAtMs = SystemClock.elapsedRealtime()) }
            }
            if (pendingEofSeekGeneration == current.generation &&
              loadedGeneration == current.generation &&
              (current.phase == PlaybackPhase.READY || current.phase == PlaybackPhase.BACKGROUND)
            ) {
              MPVLib.setPropertyBoolean("pause", desiredPaused)
              updateState { it.copy(paused = desiredPaused) }
              propBoolean.emit("pause", desiredPaused)
            }
            pendingEofSeekGeneration = null
            applySpatialAudioLocked()
            if (_state.value.phase != PlaybackPhase.STOPPING) {
              val releaseHold = playbackTransitionStartHold
              if (releaseHold ||
                (playbackTransitionAudioGuardCanRestore && MPVLib.getPropertyBoolean("pause") == true)
              ) {
                // mpv is paused here, so no audio is flowing: safe to unmute now, then start.
                clearPlaybackTransitionAudioGuardLocked(restoreMute = true)
                if (releaseHold) {
                  val _ = runCatching { MPVLib.setPropertyBoolean("pause", desiredPaused) }
                }
              } else {
                schedulePlaybackTransitionAudioGuardRestoreLocked(PLAYBACK_TRANSITION_AUDIO_RESTORE_DELAY_MS)
              }
            }
            refreshBufferingState()
            true
          }
          MPVLib.MpvEvent.MPV_EVENT_END_FILE -> {
            pendingEofSeekGeneration = null
            val current = _state.value
            val reason = parseEndFileReason(data)
            if (
              supersededStopGeneration != 0L &&
              current.activeGeneration == 0L &&
              reason in setOf(EndFileReason.STOP, EndFileReason.QUIT)
            ) {
              PlaybackPerformanceTrace.mark(
                "SUPERSEDED_STOP_END_FILE",
                "generation=$supersededStopGeneration,reason=${reason.name}",
              )
              supersededStopGeneration = 0L
              return@withLock false
            }
            if (current.phase == PlaybackPhase.STOPPING) {
              if (reason == EndFileReason.REDIRECT) {
                val _ = runCatching { MPVLib.command("stop") }
              } else {
                finalizeStopLocked()
              }
              return@withLock true
            }
            if (current.activeGeneration == current.generation) {
              if (reason == EndFileReason.EOF) AudiobookPlayback.capture(reachedEnd = true)
              if (reason == EndFileReason.REDIRECT && loadedGeneration != current.generation) {
                // Redirects emit END_FILE before mpv starts the resolved target. Preserve LOADING;
                // the following START_FILE belongs to the same app-level generation.
                updateState { it.copy(activeGeneration = 0L) }
              } else {
                val failedBeforeReady = loadedGeneration != current.generation
                val isFailure =
                  reason == EndFileReason.ERROR ||
                    (failedBeforeReady && reason !in setOf(EndFileReason.STOP, EndFileReason.QUIT))
                val error =
                  if (isFailure) {
                    parseEndFileError(data)
                      ?: "Playback ended before the media became ready (${reason.name.lowercase()})"
                  } else {
                    null
                  }
                if (isFailure) {
                  Log.w(
                    TAG,
                    "Load generation ${current.generation} failed before FILE_LOADED: $error; " +
                      "event=${runCatching { data.toJson() }.getOrDefault("unavailable")}",
                  )
                }
                updateState {
                  it.copy(
                    phase = if (isFailure) PlaybackPhase.ERROR else PlaybackPhase.IDLE,
                    activeGeneration = 0L,
                    paused = true,
                    error = error,
                    playbackStartedAtMs = null,
                  )
                }
                propBoolean.emit("pause", true)
                clearTimelinePropertiesLocked()
              }
            }
            true
          }
          MPVLib.MpvEvent.MPV_EVENT_SHUTDOWN -> {
            val current = _state.value
            shutdownPositionRestore =
              current.currentItem?.let { item ->
                val position =
                  propDouble.cachedValue("time-pos")?.takeIf {
                    it.isFinite() &&
                      it >= 0.0 &&
                      loadedGeneration == current.generation &&
                      loadedPlaybackItem?.stableId == item.stableId
                  }
                item.stableId to PlaybackPositionRestoreOverride(position, desiredPaused)
              }
            destroyLocked(nativeShutdown = true)
            true
          }
          else -> true
        }
      }

    if (shouldForward) {
      (shutdownObservers ?: observerSnapshot()).forEach { observer ->
        val _ = runCatching { observer.event(eventId, data) }
      }
    }
  }

  /**
   * Sample the active native file under the session lock instead of combining cached properties
   * from different loads in Compose. core-idle/seeking also cover decoder and renderer restarts;
   * only paused-for-cache establishes that playback is actually waiting for buffered media.
   */
  private fun refreshBufferingState() {
    nativeLock.withLock {
      val current = _state.value
      val loadedItem = loadedPlaybackItem
      val canBuffer =
        initialized &&
          current.phase in setOf(PlaybackPhase.READY, PlaybackPhase.BACKGROUND) &&
          current.activeGeneration == current.generation &&
          loadedGeneration == current.generation &&
          loadedItem != null &&
          loadedItem.stableId == current.currentItem?.stableId &&
          loadedItem.playableUri == current.currentItem.playableUri &&
          !current.paused
      // Cheap flag reads first; the network check only runs while something is actually waiting.
      var seekInCache = false
      val waiting =
        when {
          !canBuffer -> null
          MPVLib.getPropertyBoolean("paused-for-cache") == true -> BufferingReason.CACHE
          MPVLib.getPropertyBoolean("seeking") == true ->
            if (seekTargetIsCachedLocked()) {
              seekInCache = true
              null
            } else {
              BufferingReason.SEEKING
            }
          else -> null
        }
      seekWaitsOnlyForDecoder = seekInCache
      val reason =
        waiting?.takeIf { MPVLib.getPropertyBoolean("eof-reached") != true && activeFileUsesNetworkLocked() }
      if (reason == BufferingReason.CACHE) {
        // Never label a new stall with a previous file's cached fill values.
        propInt.emit("cache-buffering-state", MPVLib.getPropertyInt("cache-buffering-state"))
        propDouble.emit("demuxer-cache-duration", MPVLib.getPropertyDouble("demuxer-cache-duration"))
      }
      updateState { it.copy(bufferingReason = reason) }
    }
  }

  /**
   * Whether mpv's current seek lands inside its demuxer cache, so it waits only for the decoder:
   * an absolute seek (a swipe or seekbar scrub) decodes from the previous keyframe, and a swipe
   * queues one after another. That is not buffering. While mpv seeks, time-pos is the seek target.
   */
  private fun seekTargetIsCachedLocked(): Boolean {
    val target = MPVLib.getPropertyDouble("time-pos")?.takeIf { it.isFinite() } ?: return false
    val ranges = MPVLib.getPropertyNode("demuxer-cache-state")?.get("seekable-ranges")?.asArray() ?: return false
    return ranges.any { range ->
      val start = range["start"]?.asDouble() ?: return@any false
      val end = range["end"]?.asDouble() ?: return@any false
      target in start..end
    }
  }

  private fun activeFileUsesNetworkLocked(): Boolean {
    // Inspect the source mpv is actually playing: a downloaded URL is local, while SMB, HLS and
    // torrent streams can arrive through an HTTP loopback proxy. Do not infer this from the
    // original URL, the torrent engine's global state, or an external network subtitle/audio track.
    val path = MPVLib.getPropertyString("path") ?: return false
    val scheme = path.substringBefore("://", missingDelimiterValue = "").lowercase()
    if (scheme.isEmpty() || scheme in setOf("file", "content", "fd", "archive", "memory", "hex")) return false
    return path.requiresStreamingOptions() || MPVLib.getPropertyBoolean("demuxer-via-network") == true
  }

  private fun shouldSuppressTimelineUpdate(property: String): Boolean =
    property in TIMELINE_PROPERTIES && _state.value.phase == PlaybackPhase.LOADING

  private fun clearTimelinePropertiesLocked() {
    TIMELINE_PROPERTIES.forEach { property ->
      propInt.emit(property, null)
      propLong.emit(property, null)
      propDouble.emit(property, null)
      propFloat.emit(property, null)
    }
  }

  private fun publishTimelinePropertiesLocked() {
    TIMELINE_PROPERTIES.forEach { property ->
      val value = MPVLib.getPropertyDouble(property)
      propInt.emit(property, value?.toInt())
      propLong.emit(property, value?.toLong())
      propDouble.emit(property, value)
      propFloat.emit(property, value?.toFloat())
      observerSnapshot().forEach { observer ->
        val _ =
          runCatching {
            if (value == null) observer.eventProperty(property) else observer.eventProperty(property, value)
          }
      }
    }
  }

  private fun parseEndFileReason(data: MPVNode): EndFileReason {
    val reasonNode = data["reason"]
    return reasonNode?.asString()?.lowercase()?.let { reason ->
      when (reason) {
        "eof" -> EndFileReason.EOF
        "stop" -> EndFileReason.STOP
        "quit" -> EndFileReason.QUIT
        "error" -> EndFileReason.ERROR
        "redirect" -> EndFileReason.REDIRECT
        else -> EndFileReason.UNKNOWN
      }
    } ?: when (reasonNode?.asInt()?.toInt()) {
      0 -> EndFileReason.EOF
      2 -> EndFileReason.STOP
      3 -> EndFileReason.QUIT
      4 -> EndFileReason.ERROR
      5 -> EndFileReason.REDIRECT
      else -> EndFileReason.UNKNOWN
    }
  }

  /** Only a matching END_FILE reason=eof may drive repeat, queue advance, or close-after-end. */
  internal fun isNaturalEndFile(data: MPVNode): Boolean = parseEndFileReason(data) == EndFileReason.EOF

  private fun parseEndFileError(data: MPVNode): String? =
    sequenceOf(data["error"], data["file_error"])
      .mapNotNull { node -> node?.asString() ?: node?.asInt()?.toString() }
      .firstOrNull { value -> value.isNotBlank() && value != "0" }

  /**
   * Mutes only decoder/output transitions. This can span stop -> next load, which guarantees
   * that an Android AudioTrack cannot drain a stale tail after quit and that the
   * first audible samples of a new file are from its settled timeline/track state.
   */
  private fun beginPlaybackTransitionAudioGuardLocked(canRestore: Boolean) {
    if (playbackTransitionAudioGuardPreviousMute == null) {
      playbackTransitionAudioGuardPreviousMute = MPVLib.getPropertyBoolean("mute") ?: false
    }
    val _ = runCatching { MPVLib.setPropertyBoolean("mute", true) }
    playbackTransitionAudioGuardCanRestore = canRestore
    playbackTransitionStartHold = false
    playbackTransitionAudioGuardToken++
  }

  private fun schedulePlaybackTransitionAudioGuardRestoreLocked(delayMs: Long) {
    if (playbackTransitionAudioGuardPreviousMute == null || !playbackTransitionAudioGuardCanRestore) return
    val token = ++playbackTransitionAudioGuardToken
    playbackTransitionAudioGuardHandler.postDelayed(
      {
        nativeLock.withLock {
          if (!initialized || token != playbackTransitionAudioGuardToken) return@withLock
          clearPlaybackTransitionAudioGuardLocked(restoreMute = true)
        }
      },
      delayMs,
    )
  }

  private fun clearPlaybackTransitionAudioGuardLocked(restoreMute: Boolean) {
    val previousMute = playbackTransitionAudioGuardPreviousMute
    playbackTransitionAudioGuardPreviousMute = null
    playbackTransitionAudioGuardCanRestore = false
    playbackTransitionStartHold = false
    playbackTransitionAudioGuardToken++
    if (restoreMute && initialized && previousMute != null) {
      val _ = runCatching { MPVLib.setPropertyBoolean("mute", previousMute) }
    }
  }

  private fun scheduleTransitionStartHoldFailsafeLocked() {
    val token = ++playbackTransitionAudioGuardToken
    playbackTransitionAudioGuardHandler.postDelayed(
      {
        nativeLock.withLock {
          if (!initialized || !playbackTransitionStartHold || token != playbackTransitionAudioGuardToken) {
            return@withLock
          }
          clearPlaybackTransitionAudioGuardLocked(restoreMute = true)
          if (_state.value.phase != PlaybackPhase.STOPPING) {
            val _ = runCatching { MPVLib.setPropertyBoolean("pause", desiredPaused) }
          }
        }
      },
      PLAYBACK_TRANSITION_START_HOLD_FAILSAFE_MS,
    )
  }

  internal fun keepYouTubeAmbientSubtitlesInsidePicture(
    owner: Long,
    active: Boolean,
  ) = withCore(Unit) {
    val saved = youTubeAmbientSubtitleMargins
    if (active) {
      val original = saved?.second ?: MPVLib.getPropertyString("sub-use-margins") ?: return@withCore
      youTubeAmbientSubtitleMargins = owner to original
      if (saved == null && original != "no") MPVLib.setPropertyString("sub-use-margins", "no")
    } else if (saved != null && saved.first == owner) {
      youTubeAmbientSubtitleMargins = null
      if (MPVLib.getPropertyString("sub-use-margins") == "no" && saved.second != "no") {
        MPVLib.setPropertyString("sub-use-margins", saved.second)
      }
    }
  }

  /** Read one coherent geometry snapshot; never guess a 16:9 frame during a file transition. */
  internal fun ambientGeometry(): AmbientGeometry? =
    withReadyCore(null) {
      if ((MPVLib.getPropertyInt("video-params/w") ?: 0) <= 0) return@withReadyCore null
      val aspect = VideoAspectGeometry.currentEffectiveDisplayAspect() ?: return@withReadyCore null
      AmbientGeometry.calculate(
        width = MPVLib.getPropertyInt("osd-width") ?: 0,
        height = MPVLib.getPropertyInt("osd-height") ?: 0,
        aspect = aspect,
        panscan = MPVLib.getPropertyDouble("panscan") ?: 0.0,
        zoom = getPropertyDouble("video-zoom") ?: 0.0,
        panX = getPropertyDouble("video-pan-x") ?: 0.0,
        panY = getPropertyDouble("video-pan-y") ?: 0.0,
        alignX = MPVLib.getPropertyDouble("video-align-x") ?: 0.0,
        alignY = MPVLib.getPropertyDouble("video-align-y") ?: 0.0,
        recenter = MPVLib.getPropertyBoolean("video-recenter") ?: false,
      )
    }

  /** Shader, canvas and subtitle policy change together, without an intermediate stretched frame. */
  internal fun installAmbientShader(
    path: String,
    geometry: AmbientGeometry,
    generation: Long,
  ): Boolean =
    withReadyCore(false) {
      if (_state.value.generation != generation ||
        !geometry.hasBars ||
        MpvConfigOverridePolicy.ownsAny(MpvConfigControlledFeatures.AMBIENT) ||
        ambientGeometry() != geometry
      ) {
        return@withReadyCore false
      }
      val shaderOptions =
        activeAmbientShaderPaths.map { "glsl-shaders-remove" to it } +
          ("glsl-shaders-append" to path)
      applyAmbientRenderStateLocked(shaderOptions, geometry.canvasScaleX, geometry.canvasScaleY, true)
      desiredAmbientScaleX = geometry.canvasScaleX
      desiredAmbientScaleY = geometry.canvasScaleY
      activeAmbientShaderPaths.clear()
      activeAmbientShaderPaths += path
      true
    }

  internal fun clearAmbientShader(): Boolean =
    withCore(true) {
      clearAmbientShadersLocked(resetDesired = true)
    }

  private fun handleAmbientShaderCommandLocked(command: Array<out String>): Boolean {
    if (command.size < 3 || command[0] != "change-list" || command[1] != "glsl-shaders") return false

    val action = command[2]
    if (action == "clr") {
      if (activeAmbientShaderPaths.isEmpty()) {
        MPVLib.command(*command)
      } else {
        applyAmbientRenderStateLocked(listOf("glsl-shaders-clr" to ""))
      }
      activeAmbientShaderPaths.clear()
      return true
    }

    val path = command.getOrNull(3) ?: return false
    val isAmbient = isAmbientShaderPath(path)

    if (action == "set" && !isAmbient && activeAmbientShaderPaths.isNotEmpty()) {
      applyAmbientRenderStateLocked(listOf("glsl-shaders" to path))
      activeAmbientShaderPaths.clear()
      return true
    }
    if (!isAmbient) return false

    when (action) {
      "remove" -> {
        if (path !in activeAmbientShaderPaths) {
          MPVLib.command(*command)
          return true
        }
        applyAmbientRenderStateLocked(listOf("glsl-shaders-remove" to path))
        activeAmbientShaderPaths.remove(path)
      }
      "append", "add", "pre", "set" -> {
        // New installs use installAmbientShader with a media generation and geometry snapshot.
        // Generic stack reordering may only move the currently installed program.
        if (path !in activeAmbientShaderPaths) return true

        val shaderOptions =
          buildList {
            activeAmbientShaderPaths.forEach { oldPath -> add("glsl-shaders-remove" to oldPath) }
            add((if (action == "set") "glsl-shaders" else "glsl-shaders-$action") to path)
          }
        applyAmbientRenderStateLocked(shaderOptions, desiredAmbientScaleX, desiredAmbientScaleY, true)
        activeAmbientShaderPaths.clear()
        activeAmbientShaderPaths += path
      }
      else -> return false
    }
    return true
  }

  private fun isAmbientShaderPath(path: String): Boolean {
    val fileName = path.substringAfterLast('/').substringAfterLast('\\')
    return fileName.startsWith(AMBIENT_SHADER_PREFIX) && fileName.endsWith(AMBIENT_SHADER_SUFFIX)
  }

  private fun clearAmbientShadersLocked(resetDesired: Boolean): Boolean {
    if (activeAmbientShaderPaths.isNotEmpty() || isAmbientShaderActive) {
      try {
        applyAmbientRenderStateLocked(activeAmbientShaderPaths.map { path -> "glsl-shaders-remove" to path })
      } catch (error: Exception) {
        Log.w(TAG, "Failed to clear Ambient render state", error)
        return false
      }
    }
    activeAmbientShaderPaths.clear()
    if (resetDesired) {
      desiredAmbientScaleX = 1.0
      desiredAmbientScaleY = 1.0
    }
    return true
  }

  private fun applyAmbientRenderStateLocked(
    shaderOptions: List<Pair<String, String>>,
    scaleX: Double = 1.0,
    scaleY: Double = 1.0,
    ambientActive: Boolean = false,
  ) {
    val transform =
      ambientVideoTransform ?: if (ambientActive) {
        ambientTransformProperties.associateWith { MPVLib.getPropertyDouble(it) ?: 0.0 }.toMutableMap()
      } else {
        null
      }
    val options =
      buildList {
        if (!MpvConfigOverridePolicy.isOwnedByMpvConf("glsl-shaders")) addAll(shaderOptions)
        if (!MpvConfigOverridePolicy.isOwnedByMpvConf("video-scale-x")) add("video-scale-x" to scaleX.toString())
        if (!MpvConfigOverridePolicy.isOwnedByMpvConf("video-scale-y")) add("video-scale-y" to scaleY.toString())
        transform?.forEach { (name, value) ->
          if (!MpvConfigOverridePolicy.isOwnedByMpvConf(name)) {
            add(name to if (ambientActive) "0" else value.toString())
          }
        }
        if (!MpvConfigOverridePolicy.isOwnedByMpvConf("blend-subtitles")) {
          add("blend-subtitles" to subtitleBlendMode(ambientActive))
        }
      }
    if (options.isEmpty()) return
    val config =
      options.joinToString("\n") { (name, value) ->
        require(value.none { it == '\n' || it == '\r' || it == '\u0000' })
        "$name=%${value.toByteArray(Charsets.UTF_8).size}%$value"
      }
    MPVLib.command("load-config-file", "memory://$config")
    ambientVideoTransform = transform.takeIf { ambientActive }
    isAmbientShaderActive = ambientActive
  }

  private fun resetAmbientShaderTrackingLocked() {
    youTubeAmbientSubtitleMargins = null
    ambientVideoTransform = null
    isAmbientShaderActive = false
    activeAmbientShaderPaths.clear()
    desiredAmbientScaleX = 1.0
    desiredAmbientScaleY = 1.0
  }

  /**
   * Selects video for a load that started before its Surface existed, once the file has loaded and
   * the renderer is ready. These can arrive in either order, including while a saved-position
   * restore keeps the phase at LOADING; missing one leaves audio playing over a black screen.
   */
  private fun applyDeferredVideoSelectionLocked() {
    val current = _state.value
    if (deferredVideoSelectionGeneration != current.generation) return
    if (!rendererOutputReady || !current.surfaceAttached || loadedGeneration != current.generation) return
    MPVLib.setPropertyString("vid", "auto")
    deferredVideoSelectionGeneration = null
  }

  /**
   * Whether the selected video track survives a renderer detach. mpv's demuxer frees every cached
   * packet of a stream the moment it is deselected, so `vid=no` on each Surface loss (Home, Recents,
   * screen lock with background playback) threw away the whole read-ahead cache and re-downloaded
   * it on return. A lost Surface therefore keeps the track, playing or paused, and decodes it
   * cheaply with no output ([useDetachedVideoDecoderLocked]). A handoff between two Surfaces while
   * playing still deselects, so the outgoing output's teardown cannot seek the running audio.
   */
  private fun keepsVideoTrackAcrossDetachLocked(surfaceLost: Boolean): Boolean {
    val current = _state.value
    if (loadedGeneration != current.generation ||
      current.phase !in setOf(PlaybackPhase.READY, PlaybackPhase.BACKGROUND)
    ) {
      return false
    }
    val selected = MPVLib.getPropertyString("vid")?.toIntOrNull()
    if (selected == null || selected <= 0) return false
    return surfaceLost || (MPVLib.getPropertyBoolean("pause") ?: desiredPaused)
  }

  /**
   * A kept track with no renderer still has its packets decoded, so it moves to the software
   * decoder, which never touches the Android window (MediaCodec would be configured with a null
   * Surface), and decodes keyframes only: background audio of a 4K video then costs a picture every
   * few seconds. The previous values come back with the next renderer.
   */
  private fun useDetachedVideoDecoderLocked() {
    if (detachedDecoderRestore != null) return
    val saved =
      DetachedDecoderOptions(
        hwdec = MPVLib.getPropertyString("hwdec") ?: "no",
        skipFrame = MPVLib.getPropertyString("vd-lavc-skipframe") ?: "default",
      )
    runCatching {
      MPVLib.setPropertyString("hwdec", "no")
      MPVLib.setPropertyString("vd-lavc-skipframe", "nonkey")
    }.onSuccess {
      detachedDecoderRestore = saved
    }.onFailure { error ->
      Log.w(TAG, "Could not switch the detached video track to light decoding", error)
      val _ =
        runCatching {
          MPVLib.setPropertyString("hwdec", saved.hwdec)
          MPVLib.setPropertyString("vd-lavc-skipframe", saved.skipFrame)
        }
    }
  }

  private fun restoreAttachedVideoDecoderLocked() {
    val saved = detachedDecoderRestore ?: return
    detachedDecoderRestore = null
    runCatching {
      MPVLib.setPropertyString("vd-lavc-skipframe", saved.skipFrame)
      MPVLib.setPropertyString("hwdec", saved.hwdec)
    }.onFailure { Log.w(TAG, "Could not restore the video decoder after Surface reattachment", it) }
  }

  /** Synchronous property writes plus readback confirm deselection before any vo/wid update. */
  private fun suspendVideoTrackLocked() {
    val current = _state.value
    val selected = MPVLib.getPropertyString("vid")?.toIntOrNull()
    if (selected != null && selected > 0) {
      if (loadedGeneration == current.generation) {
        suspendedVideoTrack = SuspendedVideoTrack(selected, current.generation)
      } else if (current.currentItem?.videoSelection() == PlaybackVideoSelection.IMMEDIATE) {
        deferredVideoSelectionGeneration = current.generation
      }
    }
    MPVLib.setPropertyString("vid", "no")
    check(MPVLib.getPropertyString("vid") == "no") {
      "Video must be disabled before changing the Android output"
    }
    Log.d(
      TAG,
      "Video suspended before Surface change: generation=${current.generation}, " +
        "savedVid=${suspendedVideoTrack?.id}, vid=no",
    )
  }

  private fun restoreSuspendedVideoTrackLocked() {
    val suspended = suspendedVideoTrack ?: return
    val current = _state.value
    if (suspended.generation != current.generation) {
      suspendedVideoTrack = null
      return
    }
    if (!rendererOutputReady ||
      !current.surfaceAttached ||
      loadedGeneration != current.generation ||
      current.phase !in setOf(PlaybackPhase.READY, PlaybackPhase.BACKGROUND)
    ) {
      return
    }

    runCatching {
      MPVLib.setPropertyInt("vid", suspended.id)
      // The JNI setter logs native failures rather than throwing; do not discard the saved
      // selection until the core confirms it. A later renderer/foreground callback can retry.
      check(MPVLib.getPropertyString("vid")?.toIntOrNull() == suspended.id)
    }.onSuccess {
      suspendedVideoTrack = null
      deferredVideoSelectionGeneration = null
      Log.d(TAG, "Restored video track ${suspended.id} after Surface reattachment")
    }.onFailure { error ->
      Log.w(TAG, "Failed to restore video track ${suspended.id} after Surface reattachment", error)
    }
  }

  /**
   * Cookie, TLS, cache and reconnect settings. Only libmpv's network protocols read them, and they
   * are all runtime properties, so they are applied on the first item that actually opens over the
   * network instead of on every core init. A local file never pays for them.
   */
  private fun applyStreamingOptionsLocked(playableUri: String) {
    if (streamingOptionsApplied) return
    if (!playableUri.requiresStreamingOptions()) return
    val context = applicationContext ?: return
    streamingOptionsApplied = true

    // Prefer the highest-bitrate rendition of an HLS master playlist by default. This is mpv's own
    // default (`max`); `no` means "don't select by bitrate" and makes mpv pick the first variant,
    // which is almost always the lowest quality one. Users can still switch renditions from the
    // video quality sheet, and an explicit `hls-bitrate` in mpv.conf takes precedence.
    setPropertyString("hls-bitrate", "max")
    setPropertyString("cookies", "yes")
    setPropertyString("cookies-file", AndroidCookieJar.playbackCookieFile(context).absolutePath)
    setPropertyString("cache", "auto")
    setPropertyString("cache-pause", "yes")
    setPropertyString("demuxer-max-bytes", "64MiB")
    setPropertyString("tls-verify", "yes")
    setPropertyString("tls-ca-file", "${context.filesDir.path}/cacert.pem")
    // Recover boundedly from transient HTTP/TLS disconnects, including non-seekable live inputs.
    // Do not use reconnect_at_eof globally: a legitimate VOD EOF must still finish normally.
    setPropertyString(
      "demuxer-lavf-o",
      "http_persistent=0,reconnect=1,reconnect_on_network_error=1,reconnect_streamed=1," +
        "reconnect_delay_max=5,reconnect_max_retries=5,reconnect_delay_total_max=20",
    )
    // demuxer-lavf-o only reaches demuxer-internal opens (HLS/DASH segments). The primary http(s)
    // URL is opened by stream_lavf, which reads stream-lavf-o; without it a dropped connection or
    // one failed seek-reopen permanently stalls network playback (endless buffering). Persistent
    // connections are pointless against the loopback proxies, which close every response.
    val viaLoopbackProxy = playableUri.startsWith("http://127.0.0.1:")
    setPropertyString(
      "stream-lavf-o",
      (if (viaLoopbackProxy) "http_persistent=0," else "") +
        "reconnect=1,reconnect_on_network_error=1,reconnect_on_http_error=5xx," +
        "reconnect_streamed=1,reconnect_delay_max=5,reconnect_max_retries=5,reconnect_delay_total_max=20",
    )
    Log.d(TAG, "Applied streaming options for the first network item of this core")
  }

  private fun String.requiresStreamingOptions(): Boolean {
    val scheme = substringBefore("://", missingDelimiterValue = "").lowercase()
    if (scheme.isEmpty()) return false
    return scheme in STREAMING_OPTION_SCHEMES
  }

  private fun resolvePlayableUri(item: PlaybackItem): ResolvedPlayable {
    if (app.gyrolet.mpvrx.domain.archive.ZipArchiveMedia
        .isPlaybackUri(item.originalUri)
    ) {
      val context = applicationContext ?: error("Application context is unavailable for ZIP playback")
      val archive =
        app.gyrolet.mpvrx.domain.archive.ZipArchiveMedia
          .openPlayback(context, item.originalUri)
      return ResolvedPlayable(
        archive.uri,
        archive.descriptor?.let { descriptor ->
          NetworkStreamRegistration(
            streamId = "archive-${streamSequence.incrementAndGet()}",
            archiveDescriptor = descriptor,
          )
        },
      )
    }
    val xtreamReference = XtreamPlaybackUri.parse(item.playableUri)
    if (xtreamReference != null) {
      val proxy = XtreamStreamingProxy.getInstance()
      val streamId = "xtream-${streamSequence.incrementAndGet()}"
      val uri =
        proxy.registerStream(
          streamId = streamId,
          reference = xtreamReference,
          headers = item.headers,
          mimeType = item.mimeType ?: "application/octet-stream",
        )
      return ResolvedPlayable(uri, NetworkStreamRegistration(xtreamProxy = proxy, streamId = streamId))
    }

    val reference =
      NetworkPlaybackUri.parse(item.playableUri)
        ?: item.networkSource?.let { source ->
          NetworkPlaybackUri.parse(NetworkPlaybackUri.create(source.connectionId, source.relativePath))
        }
    if (reference != null) {
      val proxy = NetworkStreamingProxy.getInstance()
      val streamId = "playback-${streamSequence.incrementAndGet()}"
      val listedSource =
        item.networkSource?.takeIf {
          it.connectionId == reference.connectionId && it.relativePath == reference.path.value
        }
      val uri =
        proxy.registerStream(
          streamId = streamId,
          connectionId = reference.connectionId,
          filePath = reference.path.value,
          fileSize = listedSource?.fileSize ?: -1L,
          mimeType = item.mimeType ?: "application/octet-stream",
        )
      return ResolvedPlayable(uri, NetworkStreamRegistration(proxy = proxy, streamId = streamId))
    }

    // FFmpeg 9 refuses SHOUTcast v1's "ICY 200 OK" status line, so such radio mounts are played
    // through a loopback relay that presents it as HTTP/1.0. mpv's headers still reach the origin.
    if (HttpUtils.requiresIcyRelay(Uri.parse(item.playableUri))) {
      val streamId = "icy-${streamSequence.incrementAndGet()}"
      IcyCompatibilityProxy.register(streamId, item.playableUri)?.let { uri ->
        return ResolvedPlayable(uri, NetworkStreamRegistration(icyProxy = IcyCompatibilityProxy, streamId = streamId))
      }
    }

    // fd:// descriptors are single-use: mpv consumes and closes them on their first load. Replays
    // of queue items or persisted sessions must re-open a fresh descriptor from the content URI.
    if (item.playableUri.startsWith("fd://") && item.originalUri.startsWith("content://")) {
      val context = applicationContext ?: error("Application context is unavailable for content URI playback")
      val refreshedUri =
        Uri.parse(item.originalUri).openContentFd(context)
          ?: error("Unable to reopen content URI for playback")
      return ResolvedPlayable(refreshedUri)
    }

    if (!item.playableUri.startsWith("content://")) return ResolvedPlayable(item.playableUri)
    val context = applicationContext ?: return ResolvedPlayable(item.playableUri)
    return ResolvedPlayable(Uri.parse(item.playableUri).openContentFd(context) ?: item.playableUri)
  }

  private fun releaseActiveNetworkStreamLocked() {
    val registration = activeNetworkStream
    activeNetworkStream = null
    registration?.let(::releaseNetworkStream)
  }

  private fun releaseAuxiliaryNetworkStreamsLocked() {
    val registrations = auxiliaryNetworkStreams.values.toList()
    auxiliaryNetworkStreams.clear()
    registrations.forEach(::releaseNetworkStream)
  }

  private fun releaseNetworkStream(registration: NetworkStreamRegistration) {
    runCatching {
      registration.archiveDescriptor?.close()
      registration.proxy?.unregisterStream(registration.streamId)
      registration.xtreamProxy?.unregisterStream(registration.streamId)
      registration.icyProxy?.unregister(registration.streamId)
    }.onFailure { error -> Log.w(TAG, "Failed to release network stream", error) }
  }

  private fun observerSnapshot(): List<MPVLib.EventObserver> = observers.toList()

  /** Re-register property flows when a previously destroyed native core is recreated. */
  private fun reobserveTrackedProperties() {
    propBoolean.reobserve()
    propString.reobserve()
    propDouble.reobserve()
    propFloat.reobserve()
    propLong.reobserve()
    propInt.reobserve()
    propNode.reobserve()
  }

  private inline fun <T> withCore(
    default: T,
    allowInitializing: Boolean = false,
    block: () -> T,
  ): T =
    nativeLock.withLock {
      if (!nativeCoreReady && !(allowInitializing && _state.value.phase == PlaybackPhase.INITIALIZING)) {
        return@withLock default
      }
      block()
    }

  private inline fun <T> withReadyCore(
    default: T,
    block: () -> T,
  ): T =
    nativeLock.withLock {
      if (!nativeCoreReady) return@withLock default
      block()
    }

  private fun <T> readProperty(
    property: String,
    read: () -> T?,
  ): T? {
    if (Looper.myLooper() != Looper.getMainLooper() || nativeLock.isHeldByCurrentThread) {
      return withReadyCore(null, read)
    }
    stalledMainThreadRead.get()?.let { stalled ->
      if (!stalled.isDone) return null
      stalledMainThreadRead.compareAndSet(stalled, null)
    }
    val future = mainThreadReadExecutor.submit(Callable { withReadyCore(null, read) })
    return try {
      future.get(MAIN_THREAD_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
    } catch (_: TimeoutException) {
      stalledMainThreadRead.set(future)
      Log.w(TAG, "mpv did not answer '$property' within ${MAIN_THREAD_READ_TIMEOUT_MS}ms; skipping main-thread read")
      null
    } catch (e: ExecutionException) {
      throw e.cause ?: e
    }
  }

  private inline fun updateState(transform: (PlaybackSessionState) -> PlaybackSessionState) {
    _state.update { previous ->
      val next = transform(previous)
      // Every pause, stop, error, shutdown and source/generation change invalidates the old stall
      // synchronously, including transitions that do not produce another cache-property event.
      if (next.isBuffering &&
        (
          next.paused ||
            next.phase !in setOf(PlaybackPhase.READY, PlaybackPhase.BACKGROUND) ||
            next.activeGeneration != next.generation ||
            next.generation != previous.generation ||
            next.currentItem?.stableId != previous.currentItem?.stableId ||
            next.currentItem?.playableUri != previous.currentItem?.playableUri
        )
      ) {
        next.copy(bufferingReason = null)
      } else {
        next
      }
    }
  }
}
