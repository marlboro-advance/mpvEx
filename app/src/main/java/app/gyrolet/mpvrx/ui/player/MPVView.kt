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
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.os.Environment
import android.os.SystemClock
import android.util.AttributeSet
import android.view.Display
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.Surface
import androidx.core.view.WindowInsetsCompat
import app.gyrolet.mpvrx.BuildConfig
import app.gyrolet.mpvrx.domain.anime4k.Anime4KManager
import app.gyrolet.mpvrx.domain.hdr.HdrToysManager
import app.gyrolet.mpvrx.domain.motion.MotionAvailability
import app.gyrolet.mpvrx.domain.motion.MotionConfig
import app.gyrolet.mpvrx.domain.motion.MotionInterpolation
import app.gyrolet.mpvrx.preferences.AdvancedPreferences
import app.gyrolet.mpvrx.preferences.AppearancePreferences
import app.gyrolet.mpvrx.preferences.AudioPreferences
import app.gyrolet.mpvrx.preferences.DecoderPreferences
import app.gyrolet.mpvrx.preferences.MpvConfigControlledFeatures
import app.gyrolet.mpvrx.preferences.MpvConfigOverridePolicy
import app.gyrolet.mpvrx.preferences.PlayerPreferences
import app.gyrolet.mpvrx.preferences.SubtitlesPreferences
import app.gyrolet.mpvrx.preferences.YtdlPreferences
import app.gyrolet.mpvrx.ui.player.PlayerActivity.Companion.TAG
import app.gyrolet.mpvrx.ui.player.anime4k.applyAnime4KShaderChain
import app.gyrolet.mpvrx.ui.player.anime4k.applyAnime4KStabilityOptions
import app.gyrolet.mpvrx.ui.player.anime4k.clearAnime4KShaders
import app.gyrolet.mpvrx.ui.player.anime4k.selectRuntimeStableAnime4K
import app.gyrolet.mpvrx.ui.player.controls.components.panels.toColorHexString
import app.gyrolet.mpvrx.ui.player.ytdlp.YtdlpManager
import app.gyrolet.mpvrx.utils.device.VulkanCapabilities
import app.gyrolet.mpvrx.utils.logging.Log
import app.gyrolet.mpvrx.utils.media.VideoCodecSupportInspector
import `is`.xyz.mpv.KeyMapping
import `is`.xyz.mpv.MPVLib
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.reflect.KProperty

private fun String.toMpvLanguageList(): String =
  split(',').map(String::trim).filter(String::isNotEmpty).joinToString(",")

class MPVView(
  context: Context,
  attributes: AttributeSet,
) : MpvSurfaceHost(context, attributes),
  KoinComponent {
  private val audioPreferences: AudioPreferences by inject()
  private val appearancePreferences: AppearancePreferences by inject()
  private val playerPreferences: PlayerPreferences by inject()
  private val decoderPreferences: DecoderPreferences by inject()
  private val advancedPreferences: AdvancedPreferences by inject()
  private val mpvConfigCache: MpvConfigCache by inject()
  private val subtitlesPreferences: SubtitlesPreferences by inject()
  private val ytdlPreferences: YtdlPreferences by inject()
  private val anime4kManager: Anime4KManager by inject()
  private val hdrToysManager: HdrToysManager by inject()

  var isExiting = false
  private var lastRequestedFrameRate = Float.NaN
  var forceOpenGlFallback = false

  // Android may create the Surface while the core is still initializing on IO. Do not let its
  // main-thread callbacks wait on the native lock; attachSessionSurface enables them afterwards.
  private var renderCallbacksEnabled = false

  // FongMi build: Dolby Vision direct output or MediaCodec embed is on. mpv applies it to Dolby
  // Vision tracks while the OSD layer is attached.
  private var dolbyVisionDirectOutput =
    DolbyVisionDirect.wantsDirectOutput(
      decoderPreferences.dolbyVisionDirect.get(),
      decoderPreferences.mediaCodecEmbed.get(),
    )
  private var surfaceRecovery: Runnable? = null
  private var pausedFrameRedraw: Runnable? = null
  private val surfaceReadiness = MutableStateFlow(false)

  /** Prevent glass from sampling a new renderer before the native video output is ready. */
  internal val surfaceReady: StateFlow<Boolean> = surfaceReadiness.asStateFlow()
  var isSurfaceReady: Boolean
    get() = surfaceReadiness.value
    private set(value) {
      surfaceReadiness.value = value
    }
  var surfaceAttachmentGeneration = 0L
    private set
  var onSurfaceReady: (() -> Unit)? = null

  @Volatile
  var surfaceBindingEnabled = true
    set(value) {
      field = value
      if (!value) {
        isSurfaceReady = false
        // mpv draws subtitles only on an attached overlay, which another owner (an external
        // display) cannot show. rebindCurrentSurface() attaches it again.
        PlaybackSession.unbindOsdSurface(this)
      }
    }

  init {
    val mediaCodecEmbed = decoderPreferences.mediaCodecEmbed.get()
    setTextureRendering(
      shouldUseTextureRendering(
        liquidGlass = appearancePreferences.liquidGlassEnabled.get(),
        hdrOutput = decoderPreferences.hdrScreenOutput.get(),
        liquidGlassInHdr = appearancePreferences.liquidGlassInHdr.get(),
        mediaCodecEmbed = mediaCodecEmbed,
      ),
    )
  }

  /** A slow Surface must not prevent the media load and its watchdog from starting. */
  internal suspend fun awaitSurfaceReady(): Boolean {
    val deadline = SystemClock.elapsedRealtime() + SURFACE_READY_TIMEOUT_MS
    while (SystemClock.elapsedRealtime() < deadline) {
      val attached =
        withContext(Dispatchers.Main.immediate) {
          when {
            ensureSurfaceAttached() -> true
            // A hidden window (backgrounded/locked) will not create a Surface until it returns.
            isExiting ||
              !surfaceBindingEnabled ||
              !renderCallbacksEnabled ||
              (isAttachedToWindow && windowVisibility != VISIBLE) -> false
            else -> null
          }
        }
      if (attached != null) return attached
      withTimeoutOrNull(SURFACE_RETRY_MS) { surfaceReadiness.first { it } }
    }
    return false
  }

  /**
   * Binds this view's valid Surface unless it is already the attached one. Covers a failed bind, a
   * rebuilt core and another owner (mini player/PiP) holding the session. Main thread only.
   */
  internal fun ensureSurfaceAttached(): Boolean {
    ensureOsdSurfaceAttached()
    val surface = renderSurface ?: return false
    if (isExiting || !surfaceBindingEnabled || !renderCallbacksEnabled || !surface.isValid) return false
    // A Surface can be JNI-attached while mpv is still processing its nonzero wid.
    // Do not reattach it during that window: JNI replacement briefly resets wid=0.
    if (PlaybackSession.isSurfaceAttachedTo(this)) {
      if (PlaybackSession.isRendererReadyFor(this)) notifyRendererReady()
      return isSurfaceReady
    }
    onRenderSurfaceAvailable(surface, width, height)
    return isSurfaceReady
  }

  /**
   * Configures the process-wide native core without touching Android view state.
   *
   * Keeping the Surface handoff out of this method lets [PlayerActivity] overlap the expensive
   * `MPVLib.init()` call with window attachment and system-UI setup on the main thread. The
   * caller must invoke [attachSessionSurface] on the main thread after this succeeds.
   */
  internal fun initializeCoreSession(
    configDir: String,
    cacheDir: String,
    ownerIsActive: () -> Boolean = { true },
  ): Result<Boolean> {
    // The libmpv core is process-wide, so returning to the player can reuse a core created with
    // older renderer preferences. Keep fallbacks stable for the lifetime of that preference
    // selection, but recreate the core when gpu-next/Vulkan selection actually changes.
    val inputs = awaitInitInputs()
    MpvConfigOverridePolicy.configure(advancedPreferences.mpvConfOverrides.get())
    // The core key deliberately ignores forceOpenGlFallback so a failed Vulkan attempt does not
    // invalidate the very key it is retrying under.
    val requestedBackend =
      selectRenderBackend(inputs.mediaCodecEmbed, inputs.anime4kEnabled, inputs.gpuNextEnabled, inputs.vulkanCapable)
    val scriptsKey = advancedPreferences.userScriptsConfigurationKey()
    // The audio output and passthrough are init options too; a reused core would keep the old ones.
    val audioKey = "${audioPreferences.audioOutput.get().name},${audioPreferences.audioPassthrough.get().name}"
    val coreConfigurationKey =
      "${requestedBackend.configurationKey}|conf=${MpvConfigOverridePolicy.configurationKey()}" +
        "|mpv=${mpvConfigCache.configurationKey()}|scripts=$scriptsKey|audio=$audioKey"
    return PlaybackSession.initialize(
      context = context.applicationContext,
      configDir = configDir,
      cacheDir = cacheDir,
      coreConfigurationKey = coreConfigurationKey,
      initOptions = ::initOptions,
      postInitOptions = ::postInitOptions,
      observeProperties = ::observeProperties,
      userScriptsKey = scriptsKey,
      ownerIsActive = ownerIsActive,
    )
  }

  /** Binds this Android view to an initialized core. Must be called on the main thread. */
  internal fun attachSessionSurface() {
    renderCallbacksEnabled = true
    ensureSurfaceAttached()
  }

  /**
   * Whether the live core was built for a different user-script selection than the current
   * preference. Answered without touching libmpv while scripts are disabled, which is the state
   * for the ordinary video open, so the check costs one preference read and no lock.
   */
  internal fun userScriptsNeedReload(): Boolean {
    if (!advancedPreferences.enableLuaScripts.get()) return false
    return PlaybackSession.userScriptsNeedReload(advancedPreferences.userScriptsConfigurationKey())
  }

  fun releaseSurface() {
    PlaybackSession.unbindOsdSurface(this)
    renderCallbacksEnabled = false
    cancelSurfaceRecovery()
    cancelPausedFrameRedraw()
    surfaceAttachmentGeneration++
    lastRequestedFrameRate = Float.NaN
    if (isSurfaceReady || PlaybackSession.state.value.surfaceAttached) {
      isSurfaceReady = false
      PlaybackSession.unbindSurface(this, teardown = isExiting)
    }
  }

  fun rebindCurrentSurface() {
    if (!surfaceBindingEnabled || renderSurface?.isValid != true) return
    isSurfaceReady = false
    PlaybackSession.unbindSurface(this)
    ensureSurfaceAttached()
  }

  private fun cancelSurfaceRecovery() {
    surfaceRecovery?.let(::removeCallbacks)
    surfaceRecovery = null
  }

  private fun notifyRendererReady() {
    if (isSurfaceReady) return
    isSurfaceReady = true
    applyFrameRate()
    // Restore BACKGROUND -> READY and the video's saved track before asking mpv to draw.
    onSurfaceReady?.invoke()
    refreshPausedFrameAfterForegroundReturn()
  }

  private fun cancelPausedFrameRedraw() {
    pausedFrameRedraw?.let(::removeCallbacks)
    pausedFrameRedraw = null
  }

  /** Coalesces renderer-ready and Activity start/resume callbacks into a paused-frame redraw. */
  internal fun refreshPausedFrameAfterForegroundReturn() {
    if (isExiting || !isSurfaceReady) return
    cancelPausedFrameRedraw()
    val generation = surfaceAttachmentGeneration
    val redraw =
      Runnable {
        pausedFrameRedraw = null
        if (generation == surfaceAttachmentGeneration &&
          isAttachedToWindow &&
          windowVisibility == VISIBLE
        ) {
          redrawPausedFrame()
        }
      }
    pausedFrameRedraw = redraw
    postDelayed(redraw, 150L)
  }

  private data class StartupShaderSelection(
    val backend: RenderBackendSelection,
    val requestedHdrMode: HdrScreenMode,
    val hdrMode: HdrScreenMode,
  )

  private var pendingStartupShaders: StartupShaderSelection? = null

  private data class RenderBackendSelection(
    val vo: String,
    val gpuApi: String,
    val gpuContext: String,
    val reason: String,
  ) {
    val configurationKey: String
      get() = "$vo|$gpuApi|$gpuContext"
  }

  /**
   * Everything [initOptions] needs that does not require a live core: preference reads, the
   * MediaCodecList query, the renderer selection *ingredients* and the Pictures directory.
   *
   * Only the `PlaybackSession.setOptionString` calls actually need the core, so deriving these
   * values off the main thread removes ~15 DataStore reads, a MediaCodecList query and an mkdirs
   * from the open path without touching the MPVLib.create -> option writes -> MPVLib.init order.
   *
   * The subtitle and audio blocks are held as ready-to-write option pairs for the same reason:
   * they were the two largest preference-read groups in the whole init (about 24 and 4 reads plus
   * a font resolution and five colour conversions), and every one of those values is known well
   * before a core exists. Deriving them here leaves `setupSubtitlesOptions`/`setupAudioOptions` as
   * pure option writes, matching the cost of the other blocks instead of dominating them.
   */
  private class InitInputs(
    val profile: String,
    val mediaCodecEmbed: Boolean,
    val anime4kEnabled: Boolean,
    val gpuNextEnabled: Boolean,
    val vulkanCapable: Boolean,
    val hdrScreenOutputEnabled: Boolean,
    val hdrScreenModePreference: HdrScreenMode,
    val boostSdrToHdr: Boolean,
    val hardwareDecoderCodecs: List<String>,
    val useYuv420p: Boolean,
    val logLevel: String,
    val screenshotDirectoryPath: String,
    val filterValues: List<Pair<String, String>>,
    val defaultSpeed: String,
    val preciseSeek: Boolean,
    val subtitleOptionValues: List<Pair<String, String>>,
    val audioOptionValues: List<Pair<String, String>>,
    val motionInterpolation: MotionConfig,
    val statisticsScriptPath: String,
  )

  @Volatile
  private var preparedInitInputs: InitInputs? = null
  private var initInputsJob: Job? = null

  /** Kicks off the derivation. Safe to call more than once; only the first call starts work. */
  fun prepareInitInputs() {
    if (initInputsJob != null) return
    initInputsJob =
      CoroutineScope(Dispatchers.IO).launch {
        preparedInitInputs = runCatching(::computeInitInputs).getOrNull()
      }
  }

  /** Joins the derivation, computing it inline if it is not ready or failed. */
  private fun awaitInitInputs(): InitInputs {
    preparedInitInputs?.let { return it }
    initInputsJob?.let { job -> runBlocking { job.join() } }
    return preparedInitInputs ?: computeInitInputs().also { preparedInitInputs = it }
  }

  private fun computeInitInputs(): InitInputs {
    val screenshotDirectory = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
    screenshotDirectory.mkdirs()
    return InitInputs(
      statisticsScriptPath = MpvScriptAssets.installStatisticsScript(context).absolutePath,
      profile = decoderPreferences.profile.get(),
      mediaCodecEmbed = decoderPreferences.mediaCodecEmbed.get(),
      // These three are the inputs to the renderer choice. The choice itself is not precomputed
      // because it also depends on forceOpenGlFallback, which differs on the Vulkan retry attempt.
      anime4kEnabled = decoderPreferences.enableAnime4K.get() && decoderPreferences.anime4kMode.get() != "OFF",
      gpuNextEnabled = decoderPreferences.gpuNext.get(),
      vulkanCapable =
        RendererBackendPolicy.canUseVulkan(
          buildIncludesVulkan = BuildConfig.MPV_SUPPORTS_VULKAN,
          deviceSupportsVulkan = VulkanCapabilities.isDeviceSupported(context),
          userEnabledVulkan = decoderPreferences.useVulkan.get(),
          forceOpenGlFallback = false,
        ),
      hdrScreenOutputEnabled = decoderPreferences.hdrScreenOutput.get(),
      hdrScreenModePreference = decoderPreferences.hdrScreenMode.get(),
      boostSdrToHdr = decoderPreferences.boostSdrToHdr.get(),
      hardwareDecoderCodecs = VideoCodecSupportInspector.hardwareDecoderCodecIds(),
      useYuv420p = decoderPreferences.useYUV420P.get(),
      logLevel = if (advancedPreferences.verboseLogging.get()) "v" else "warn",
      screenshotDirectoryPath = screenshotDirectory.path,
      filterValues = VideoFilters.entries.map { it.mpvProperty to it.preference(decoderPreferences).get().toString() },
      defaultSpeed = playerPreferences.defaultSpeed.get().toString(),
      preciseSeek = playerPreferences.usePreciseSeeking.get(),
      subtitleOptionValues = computeSubtitleOptionValues(),
      audioOptionValues = computeAudioOptionValues(),
      motionInterpolation = MotionInterpolation.config(decoderPreferences),
    )
  }

  fun getVideoOutAspect(): Double? {
    // Try to get aspect from video-params/aspect first
    val rawAspect = PlaybackSession.getPropertyDouble("video-params/aspect")
    // Before the first decoded frame video-params is absent and width/height below are the
    // container's unrotated size, so use the container's rotation instead of assuming 0.
    val rotate = PlaybackSession.getPropertyInt("video-params/rotate") ?: rotationBeforeDecode()

    // If aspect is not available or 0, calculate from width and height
    val finalAspect =
      if (rawAspect == null || rawAspect < 0.001) {
        val width =
          runCatching {
            PlaybackSession.getPropertyInt("width") ?: PlaybackSession.getPropertyInt("video-params/w") ?: 0
          }.getOrDefault(0)

        val height =
          runCatching {
            PlaybackSession.getPropertyInt("height") ?: PlaybackSession.getPropertyInt("video-params/h") ?: 0
          }.getOrDefault(0)

        if (width > 0 && height > 0) {
          width.toDouble() / height.toDouble()
        } else {
          null
        }
      } else {
        rawAspect
      }

    return finalAspect?.let { aspect ->
      if (aspect <= 0.001) {
        return null
      }
      val normalizedRotate = ((rotate % 360) + 360) % 360
      val isRotated = normalizedRotate == 90 || normalizedRotate == 270
      val correctedAspect = if (isRotated) 1.0 / aspect else aspect
      correctedAspect
    }
  }

  /** Mirrors mpv's decoder: `video-rotate=no` drops container rotation, otherwise it is added. */
  private fun rotationBeforeDecode(): Int {
    val option = runCatching { PlaybackSession.getPropertyString("video-rotate") }.getOrNull()?.trim()
    if (option.equals("no", ignoreCase = true)) return 0
    val container =
      runCatching { PlaybackSession.getPropertyInt("current-tracks/video/demux-rotation") }.getOrNull() ?: 0
    return container + (option?.toIntOrNull() ?: 0)
  }

  class TrackDelegate(
    private val name: String,
  ) {
    operator fun getValue(
      thisRef: Any?,
      property: KProperty<*>,
    ): Int {
      val v = PlaybackSession.getPropertyString(name)
      // we can get null here for "no" or other invalid value
      return v?.toIntOrNull() ?: -1
    }

    operator fun setValue(
      thisRef: Any?,
      property: KProperty<*>,
      value: Int,
    ) {
      if (value == -1) {
        PlaybackSession.setPropertyString(name, "no")
      } else {
        PlaybackSession.setPropertyString(name, value.toString())
      }
    }
  }

  var sid: Int by TrackDelegate("sid")
  var secondarySid: Int by TrackDelegate("secondary-sid")
  var aid: Int by TrackDelegate("aid")

  private fun initOptions() {
    val inputs = awaitInitInputs()
    PlaybackSession.setIntegrationOptionString("load-stats-overlay", "no")
    PlaybackSession.setOptionString("profile", inputs.profile)
    val backend =
      selectRenderBackend(
        inputs.mediaCodecEmbed,
        inputs.anime4kEnabled,
        inputs.gpuNextEnabled,
        inputs.vulkanCapable && !forceOpenGlFallback,
      )
    val mediaCodecEmbed = backend.vo == MediaCodecEmbed.VO
    val useVulkan = backend.gpuApi == "vulkan"
    // MediaCodec embed accepts only MediaCodec's own buffers: no copy-back, no software decoding.
    val hwdecMode = if (mediaCodecEmbed) Decoder.HWPlus.value else preferredHwdecMode(useVulkan)
    PlaybackSession.setVideoOutput(backend.vo)
    PlaybackSession.setOptionString("gpu-api", backend.gpuApi)
    PlaybackSession.setOptionString("gpu-context", backend.gpuContext)

    val requestedHdrMode = if (inputs.hdrScreenOutputEnabled) inputs.hdrScreenModePreference else HdrScreenMode.OFF
    val hdrScreenMode = requestedHdrMode.resolveForRenderer(backend.vo, backend.gpuApi)
    if (!MpvConfigOverridePolicy.ownsAny(MpvConfigControlledFeatures.HDR_OUTPUT)) {
      applyHdrScreenOutputOptions(
        mode = hdrScreenMode,
        displayPeakNits = hdrToysDisplayPeakNits(context),
        boostSdrToHdr = inputs.boostSdrToHdr,
      )
    }

    // Fongmi can map direct MediaCodec frames into Vulkan; other Vulkan builds start with copy mode.
    if (!MpvConfigOverridePolicy.ownsAny(MpvConfigControlledFeatures.HARDWARE_DECODER)) {
      val hardwareDecoderCodecs = inputs.hardwareDecoderCodecs
      PlaybackSession.setOptionString(
        "hwdec",
        if (hardwareDecoderCodecs.isEmpty() && !mediaCodecEmbed) "no" else hwdecMode,
      )
      if (hardwareDecoderCodecs.isNotEmpty()) {
        PlaybackSession.setOptionString("hwdec-codecs", hardwareDecoderCodecs.joinToString(","))
      }
    }

    // These were forced on between the last known-good build (e3b1de8) and the first build
    // reproducing the HEVC/Main10 frame-drop regression (84f21fc). Keep mpv's normal direct-
    // rendering heuristic, matching mpv's defaults.
    PlaybackSession.setOptionString("vd-lavc-dr", "auto")

    // mpv.conf is parsed during init, after these, so its own values still win.
    if (FongMiMpv.isBuildSupported) {
      PlaybackSession.setOptionString(
        "android-vulkan-aimagereader-backend",
        decoderPreferences.vulkanFrameImport.get().mpvValue,
      )
      PlaybackSession.setOptionString(
        "demuxer-dovi-profile7",
        decoderPreferences.doviProfile7.get().mpvValueFor(directOutput = false),
      )
      // postInitOptions loads the user scripts itself, so they can be unloaded again live.
      PlaybackSession.setOptionString("load-scripts", "no")
    }

    // Video filters cannot touch MediaCodec embed's buffers and would stop the video.
    if (inputs.useYuv420p && !mediaCodecEmbed) {
      PlaybackSession.setOptionString("vf", "format=yuv420p")
    }
    inputs.filterValues.forEach { (property, value) ->
      PlaybackSession.setOptionString(property, value)
    }

    PlaybackSession.setOptionString("speed", inputs.defaultSpeed)
    // Avoid forcing CPU-side film-grain synthesis globally; this can spike thermals on mobile SoCs.
    // Let mpv choose the safest path for the active decoder/backend.
    PlaybackSession.setOptionString("vd-lavc-film-grain", "auto")

    // Cache, TLS, cookie and reconnect settings are applied by PlaybackSession on the first
    // item that actually opens over the network, so a local file never pays for them.
    // Drop only video-output-bound late frames when rendering cannot keep up.
    // This prevents long-term jitter buildup without aggressively sacrificing smoothness.
    PlaybackSession.setOptionString("framedrop", "vo")

    // Use audio-based video sync for better frame pacing with 4K HDR content.
    // This prevents timing jitter when the display refresh rate doesn't perfectly
    // match the video frame rate (e.g., 24fps content on 60Hz display).
    PlaybackSession.setOptionString("video-sync", "audio")

    // FongMi's GPU motion core renders through gpu-next on Vulkan and needs display sync; on every
    // other renderer playback keeps the defaults above. Changes after startup come from
    // MotionInterpolationController.
    val motion = inputs.motionInterpolation
    val motionStarts =
      motion.enabled &&
        MotionInterpolation.barrier(context, decoderPreferences) == MotionAvailability.READY &&
        backend.vo == "gpu-next" &&
        useVulkan
    // A new core starts without mpvRx's motion settings; mpv.conf may still enable it.
    MotionInterpolation.appApplied =
      motionStarts &&
      !MpvConfigOverridePolicy.isOwnedByMpvConf(MotionInterpolation.OPTION)
    if (motionStarts) {
      MotionInterpolation.displayFpsOverride(context)?.let {
        PlaybackSession.setOptionString("display-fps-override", it)
      }
      PlaybackSession.setOptionString("video-sync", "display-resample")
      PlaybackSession.setOptionString(
        MotionInterpolation.OPTION,
        MotionInterpolation.mpvTargetFps(motion, context).toString(),
      )
    }

    // These are native property/command operations (shader list changes), not mpv options.
    // Running them before MPVLib.init() fails with "mpv_command: core not initialized".
    // Save the selection and apply it in postInitOptions(), before the first loadfile.
    pendingStartupShaders = StartupShaderSelection(backend, requestedHdrMode, hdrScreenMode)

    setupSubtitlesOptions()
    setupAudioOptions()
    // The built-in hook reads script-opts when MPVLib.init() creates it.
    YtdlpManager.configureMpvHookBeforeInit(context)
    // Restore 2.7.2's bridge environment and extractor options before the first load.
    // This only configures paths/options; installation is still deferred to web playback.
    setupYtdlpOptions()
    applyStartupOptions()
  }

  /**
   * Configures the bundled bridge at core startup and refreshes preferences for web playback.
   */
  fun setupYtdlpOptions() {
    YtdlpManager.setupMpvOptions(context, ytdlPreferences, subtitlesPreferences)
  }

  /**
   * Apply these before loadfile: keep-open and seek policy also affect the first file.
   */
  private fun applyStartupOptions() {
    val inputs = awaitInitInputs()
    PlaybackSession.setOptionString("msg-level", "all=${inputs.logLevel}")
    PlaybackSession.setOptionString("keep-open", "yes")
    PlaybackSession.setOptionString("input-default-bindings", "yes")
    PlaybackSession.setOptionString("screenshot-directory", inputs.screenshotDirectoryPath)
    PlaybackSession.setOptionString("hr-seek", if (inputs.preciseSeek) "yes" else "no")
    PlaybackSession.setOptionString("hr-seek-framedrop", if (inputs.preciseSeek) "no" else "yes")
  }

  fun applyStartupStatistics() {
    PlaybackSession.restoreStatisticsPage()
  }

  private fun observeProperties() {
    for ((name, format) in observedProps) PlaybackSession.observeProperty(name, format)
  }

  private fun postInitOptions() {
    // Also disable a stock copy enabled by mpv.conf. Only the managed renderer owns stats.
    PlaybackSession.setIntegrationOptionString("load-stats-overlay", "no")
    PlaybackSession.updateStatisticsLanguage(context)
    PlaybackSession.command("load-script", awaitInitInputs().statisticsScriptPath)
    // Native initialization can run off the main thread. Start with a safe baseline and let the
    // Activity's WindowInsets listener apply the real cutout margins when the view is attached.
    PlaybackSession.setOptionString("osd-margin-x", DEFAULT_OSD_SAFE_MARGIN.toString())
    PlaybackSession.setOptionString("osd-margin-y", DEFAULT_OSD_SAFE_MARGIN.toString())

    // libmpv is initialized here, but no file has been loaded yet. Unlike initOptions(),
    // it is safe to run change-list and shader property commands here.
    pendingStartupShaders?.let { selection ->
      if (selection.backend.vo != MediaCodecEmbed.VO &&
        !MpvConfigOverridePolicy.ownsAny(MpvConfigControlledFeatures.ANIME4K)
      ) {
        applyAnime4KShaders(selection.backend.vo, selection.backend.gpuApi)
      }
      // HDR Toys must be appended after Anime4K.
      if (!MpvConfigOverridePolicy.ownsAny(MpvConfigControlledFeatures.HDR_OUTPUT)) {
        // mpv.conf has now been read. A real VO override takes precedence over the predicted one.
        val output = PlaybackSession.getPropertyString("vo")?.takeUnless { it.isBlank() || it == "null" }
        val gpuApi = PlaybackSession.getPropertyString("gpu-api") ?: selection.backend.gpuApi
        val hdrMode = selection.requestedHdrMode.resolveForRenderer(output ?: selection.backend.vo, gpuApi)
        if (hdrMode != selection.hdrMode) {
          applyHdrScreenOutputProperties(
            mode = hdrMode,
            displayPeakNits = hdrToysDisplayPeakNits(context),
            boostSdrToHdr = awaitInitInputs().boostSdrToHdr,
          )
        }
        applyHdrToysMode(hdrMode)
      }
    }
    pendingStartupShaders = null

    if (FongMiMpv.isBuildSupported) {
      PlaybackSession.loadManagedUserScripts(
        MpvScriptAssets.autoloadEntries(context.filesDir),
        advancedPreferences.mpvConfStorageUri.get(),
      )
    }

    when (decoderPreferences.debanding.get().takeUnless { MediaCodecEmbed.isActive() }) {
      null, Debanding.None -> {}
      Debanding.CPU -> PlaybackSession.command("vf", "add", "@deband:gradfun=radius=12")
      Debanding.GPU -> PlaybackSession.setOptionString("deband", "yes")
    }
  }

  /**
   * The stats pages and the console are mpv OSD text placed by osd-margin-x/y. The sides always
   * clear the camera cutout and the navigation bar (even while hidden, so the text holds still);
   * the top clears the cutout with Safe area window, matching the player controls.
   */
  fun applyOsdSafeAreaMargins(insets: WindowInsetsCompat? = null) {
    val resolvedInsets =
      insets ?: androidx.core.view.ViewCompat
        .getRootWindowInsets(this)
    val cutout = resolvedInsets?.getInsets(WindowInsetsCompat.Type.displayCutout())
    val navigationBars = resolvedInsets?.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars())
    val sideInset =
      maxOf(cutout?.left ?: 0, cutout?.right ?: 0, navigationBars?.left ?: 0, navigationBars?.right ?: 0)
    val topInset = if (playerPreferences.safeAreaWindow.get()) cutout?.top ?: 0 else 0
    PlaybackSession.setOptionString("osd-margin-x", (DEFAULT_OSD_SAFE_MARGIN + toOsdUnits(sideInset)).toString())
    PlaybackSession.setOptionString("osd-margin-y", (DEFAULT_OSD_SAFE_MARGIN + toOsdUnits(topInset)).toString())
  }

  /** osd-margin-x/y are in pixels of a 720-line OSD while it scales with the window (mpv's default). */
  private fun toOsdUnits(pixels: Int): Int {
    if (pixels <= 0) return 0
    val scaledByWindow = PlaybackSession.getPropertyBoolean("osd-scale-by-window") ?: true
    if (!scaledByWindow || height <= 0) return pixels
    return ceil(pixels * OSD_REFERENCE_HEIGHT / height).toInt()
  }

  private companion object {
    const val DEFAULT_OSD_SAFE_MARGIN = 16
    const val OSD_REFERENCE_HEIGHT = 720.0
    const val SURFACE_RETRY_MS = 250L
    const val SURFACE_READY_TIMEOUT_MS = 5_000L
  }

  @Suppress("ReturnCount", "DEPRECATION")
  fun onKey(event: KeyEvent): Boolean {
    if (event.action == KeyEvent.ACTION_MULTIPLE || KeyEvent.isModifierKey(event.keyCode)) {
      return false
    }

    var mapped = KeyMapping[event.keyCode]
    if (mapped == null) {
      // Fallback to produced glyph
      if (!event.isPrintingKey) {
        return false
      }

      val ch = event.unicodeChar
      if (ch.and(KeyCharacterMap.COMBINING_ACCENT) != 0) {
        return false // dead key
      }
      mapped = ch.toChar().toString()
    }

    if (event.repeatCount > 0) {
      return true
    }

    val mod: MutableList<String> = mutableListOf()
    event.isShiftPressed && mod.add("shift")
    event.isCtrlPressed && mod.add("ctrl")
    event.isAltPressed && mod.add("alt")
    event.isMetaPressed && mod.add("meta")

    val action = if (event.action == KeyEvent.ACTION_DOWN) "keydown" else "keyup"
    mod.add(mapped)
    PlaybackSession.command(action, mod.joinToString("+"))

    return true
  }

  override fun onRenderSurfaceSizeChanged(
    width: Int,
    height: Int,
  ) {
    if (!renderCallbacksEnabled || isExiting) return
    // The OSD margins are relative to the player height, which rotation and resizing change.
    applyOsdSafeAreaMargins()
    if (!PlaybackSession.resizeSurface(width, height, owner = this)) ensureSurfaceAttached()
    applyFrameRate()
    redrawPausedFrame()
  }

  /**
   * Repaint the retained video output onto a replacement presentation window while paused.
   */
  private fun redrawPausedFrame() {
    if (isExiting || !isSurfaceReady) return
    val state = PlaybackSession.state.value
    if (!state.paused || state.phase != PlaybackPhase.READY || !PlaybackSession.isSurfaceAttachedTo(this)) return
    PlaybackSession.redrawVideoFrame()
  }

  override fun onRenderSurfaceAvailable(
    surface: Surface,
    width: Int,
    height: Int,
  ) {
    attachRenderSurface(surface, width, height, retriesRemaining = 2)
  }

  private fun attachRenderSurface(
    surface: Surface,
    width: Int,
    height: Int,
    retriesRemaining: Int,
  ) {
    if (isExiting || !surfaceBindingEnabled || !renderCallbacksEnabled || renderSurface !== surface) return
    if (PlaybackSession.isSurfaceAttachedTo(this)) return
    // A replaced video Surface took mpv's OSD layer with it; restore the layer before the video.
    ensureOsdSurfaceAttached()
    cancelSurfaceRecovery()
    isSurfaceReady = false
    surfaceAttachmentGeneration++
    val attachedGeneration = surfaceAttachmentGeneration

    fun isCurrentSurface(): Boolean =
      !isExiting &&
        surfaceBindingEnabled &&
        renderCallbacksEnabled &&
        surface.isValid &&
        renderSurface === surface &&
        surfaceAttachmentGeneration == attachedGeneration

    PlaybackSession.bindSurface(
      surface,
      width,
      height,
      this,
      ownerIsActive = ::isCurrentSurface,
      // This view lays out android-video-rect and carries FongMi's subtitle overlay.
      hostsDirectOutput = true,
      onRendererReady = {
        if (isCurrentSurface() && PlaybackSession.isRendererReadyFor(this)) notifyRendererReady()
      },
      onRendererFailed = {
        if (isCurrentSurface() && retriesRemaining > 0 && windowVisibility == VISIBLE) {
          val retry =
            Runnable {
              surfaceRecovery = null
              if (isCurrentSurface() &&
                windowVisibility == VISIBLE &&
                !PlaybackSession.state.value.surfaceAttached
              ) {
                Log.w(TAG, "Retrying playback Surface after native window activation failed")
                attachRenderSurface(surface, this.width, this.height, retriesRemaining - 1)
              }
            }
          surfaceRecovery = retry
          postDelayed(retry, SURFACE_RETRY_MS)
        }
      },
    )
  }

  private fun ensureOsdSurfaceAttached() {
    val surface = osdSurface ?: return
    if (isExiting ||
      !surfaceBindingEnabled ||
      !renderCallbacksEnabled ||
      !surface.isValid ||
      PlaybackSession.isOsdSurfaceAttachedTo(this)
    ) {
      return
    }
    PlaybackSession.bindOsdSurface(
      surface,
      osdSurfaceWidth,
      osdSurfaceHeight,
      owner = this,
      dolbyVisionDirect = dolbyVisionDirectOutput,
    )
  }

  /** Dolby Vision direct output and MediaCodec embed follow their settings while the layer stays. */
  internal fun setDolbyVisionDirectOutput(enabled: Boolean) {
    if (dolbyVisionDirectOutput == enabled) return
    dolbyVisionDirectOutput = enabled
    if (renderCallbacksEnabled && !isExiting) PlaybackSession.setOsdDolbyVisionDirect(owner = this, direct = enabled)
  }

  override fun onOsdSurfaceAvailable(
    surface: Surface,
    width: Int,
    height: Int,
  ) {
    ensureOsdSurfaceAttached()
  }

  override fun onOsdSurfaceSizeChanged(
    width: Int,
    height: Int,
  ) {
    if (!renderCallbacksEnabled || isExiting) return
    if (!PlaybackSession.resizeOsdSurface(width, height, owner = this)) ensureOsdSurfaceAttached()
  }

  override fun onOsdSurfaceDestroyed() {
    if (renderCallbacksEnabled) PlaybackSession.unbindOsdSurface(this)
  }

  override fun onRenderSurfaceDestroyed() {
    cancelSurfaceRecovery()
    cancelPausedFrameRedraw()
    surfaceAttachmentGeneration++
    isSurfaceReady = false
    lastRequestedFrameRate = Float.NaN
    if (renderCallbacksEnabled) PlaybackSession.unbindSurface(this, teardown = isExiting)
  }

  /**
   * Applies the content FPS once per effective value. Both Surface callbacks and mpv's
   * container-fps observer converge here, avoiding duplicate vendor display-mode requests.
   * While motion interpolation runs, the display follows its target instead.
   */
  internal fun updateFrameRate(fps: Double? = null) {
    if (
      android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R ||
      isExiting ||
      !surfaceBindingEnabled ||
      !isSurfaceReady ||
      !PlaybackSession.state.value.surfaceAttached
    ) {
      return
    }
    val content =
      (fps ?: PlaybackSession.getPropertyDouble("container-fps"))
        ?.takeIf { it.isFinite() && it > 0.0 && it <= 1000.0 }
    val requested =
      if (isMotionInterpolationRunning()) {
        val config = MotionInterpolation.config(decoderPreferences)
        when {
          // A target at or below the video's rate generates nothing; keep the video's own rate.
          content != null && MotionInterpolation.mpvTargetFps(config, context) <= content * 1.01 ->
            content.toFloat()
          // The target rate, so the display can show every synthesized frame; 0 withdraws the
          // content-rate vote when the display's rates are unknown.
          else -> MotionInterpolation.surfaceFrameRate(config, context) ?: 0f
        }
      } else {
        content?.toFloat() ?: return
      }

    val surface = renderSurface ?: return
    if (!surface.isValid) return

    if (lastRequestedFrameRate.isFinite() && abs(lastRequestedFrameRate - requested) < 0.01f) return

    try {
      surface.setFrameRate(
        requested,
        android.view.Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
      )
      lastRequestedFrameRate = requested
      Log.d(TAG, "Requested content frame rate ${"%.3f".format(requested)} Hz")
    } catch (e: Exception) {
      Log.e(TAG, "Failed to set frame rate on surface", e)
    }
  }

  private fun applyFrameRate() = updateFrameRate()

  private fun isMotionInterpolationRunning(): Boolean =
    MotionInterpolation.isBuildSupported && (PlaybackSession.getPropertyInt(MotionInterpolation.OPTION) ?: 0) > 0

  /** mpv cannot query Android's refresh rate; keep display sync in step with mode switches. */
  private val displayListener =
    object : DisplayManager.DisplayListener {
      override fun onDisplayAdded(displayId: Int) = Unit

      override fun onDisplayRemoved(displayId: Int) = Unit

      override fun onDisplayChanged(displayId: Int) {
        if (displayId != Display.DEFAULT_DISPLAY || isExiting || !isMotionInterpolationRunning()) return
        MotionInterpolation.displayFpsOverride(context)?.let {
          PlaybackSession.setOptionString("display-fps-override", it)
        }
      }
    }

  override fun onAttachedToWindow() {
    super.onAttachedToWindow()
    if (MotionInterpolation.isBuildSupported) {
      context.getSystemService(DisplayManager::class.java)?.registerDisplayListener(displayListener, handler)
    }
  }

  override fun onDetachedFromWindow() {
    if (MotionInterpolation.isBuildSupported) {
      context.getSystemService(DisplayManager::class.java)?.unregisterDisplayListener(displayListener)
    }
    super.onDetachedFromWindow()
  }

  private val observedProps =
    mapOf(
      "pause" to MPVLib.MpvFormat.MPV_FORMAT_FLAG,
      "paused-for-cache" to MPVLib.MpvFormat.MPV_FORMAT_FLAG,
      // Network seeks wait for data too; the buffering indicator reacts to both.
      "seeking" to MPVLib.MpvFormat.MPV_FORMAT_FLAG,
      "cache-buffering-state" to MPVLib.MpvFormat.MPV_FORMAT_INT64,
      "demuxer-cache-duration" to MPVLib.MpvFormat.MPV_FORMAT_DOUBLE,
      "demuxer-cache-time" to MPVLib.MpvFormat.MPV_FORMAT_DOUBLE,
      "demuxer-via-network" to MPVLib.MpvFormat.MPV_FORMAT_FLAG,
      "video-params/aspect" to MPVLib.MpvFormat.MPV_FORMAT_DOUBLE,
      "video-params/w" to MPVLib.MpvFormat.MPV_FORMAT_INT64,
      "video-params/h" to MPVLib.MpvFormat.MPV_FORMAT_INT64,
      "video-params/rotate" to MPVLib.MpvFormat.MPV_FORMAT_INT64,
      "container-fps" to MPVLib.MpvFormat.MPV_FORMAT_DOUBLE,
      "eof-reached" to MPVLib.MpvFormat.MPV_FORMAT_FLAG,
      "user-data/mpvrx/show_text" to MPVLib.MpvFormat.MPV_FORMAT_STRING,
      "user-data/mpvrx/toggle_ui" to MPVLib.MpvFormat.MPV_FORMAT_STRING,
      "user-data/mpvrx/show_panel" to MPVLib.MpvFormat.MPV_FORMAT_STRING,
      "user-data/mpvrx/set_button_title" to MPVLib.MpvFormat.MPV_FORMAT_STRING,
      "user-data/mpvrx/reset_button_title" to MPVLib.MpvFormat.MPV_FORMAT_STRING,
      "user-data/mpvrx/toggle_button" to MPVLib.MpvFormat.MPV_FORMAT_STRING,
      "user-data/mpvrx/seek_by" to MPVLib.MpvFormat.MPV_FORMAT_STRING,
      "user-data/mpvrx/seek_to" to MPVLib.MpvFormat.MPV_FORMAT_STRING,
      "user-data/mpvrx/seek_by_with_text" to MPVLib.MpvFormat.MPV_FORMAT_STRING,
      "user-data/mpvrx/seek_to_with_text" to MPVLib.MpvFormat.MPV_FORMAT_STRING,
      "user-data/mpvrx/software_keyboard" to MPVLib.MpvFormat.MPV_FORMAT_STRING,
      // Curl bridge: scripts write a JSON request here; response is written to curl_response
      "user-data/mpvrx/curl_request" to MPVLib.MpvFormat.MPV_FORMAT_STRING,
      // curl_response is written by the bridge; scripts observe this property for results
      "user-data/mpvrx/curl_response" to MPVLib.MpvFormat.MPV_FORMAT_STRING,
      "sub-text" to MPVLib.MpvFormat.MPV_FORMAT_STRING,
    )

  /**
   * Derives every `sub-*` option from preferences, off the main thread.
   *
   * The values are written to the core verbatim by [setupSubtitlesOptions]; the option *names* and
   * their order are kept identical to the previous inline block so libmpv still receives the same
   * configuration in the same sequence before `MPVLib.init()`.
   */
  private fun computeSubtitleOptionValues(): List<Pair<String, String>> {
    // Resolve preferred languages before packet reads begin, but preserve the global subtitle-off
    // preference. TrackSelector remains responsible for title/forced/hearing-impaired filtering.
    val preferredSubtitleLanguages =
      subtitlesPreferences.preferredLanguages
        .get()
        .toMpvLanguageList()
        .takeIf { subtitlesPreferences.autoEnableSubtitles.get() }
        .orEmpty()

    val fontsDirPath = "${context.filesDir.path}/fonts/"

    // Both primary and secondary use the same font; blank/default choices use mpv's sans-serif.
    val preferredFont = resolveSubtitleFontFamily(subtitlesPreferences)
    val overrideAssSubs = subtitlesPreferences.overrideAssSubs.get()
    val subAssOverride = if (overrideAssSubs) "force" else "scale"

    // Note: there is no secondary-sub-speed in official mpv — sub-speed covers text subs.
    val subDelay = (subtitlesPreferences.defaultSubDelay.get() / 1000.0).toString()
    val subSpeed = subtitlesPreferences.defaultSubSpeed.get().toString()

    val blendMode = subtitleBlendMode()

    return buildList {
      add("slang" to preferredSubtitleLanguages)
      add("sub-auto" to "no")
      add("sub-file-paths" to "")
      add("subs-fallback" to "no")

      add("sub-fonts-dir" to fontsDirPath)
      // Auto-detect subtitle encoding
      add("sub-codepage" to "auto")
      // Allow embedded fonts from MKV/MP4 containers
      add("embeddedfonts" to "yes")
      // Auto-detect font provider (system fonts, embedded fonts, etc.)
      add("sub-font-provider" to "auto")
      add("sub-vsfilter-bidi-compat" to if (subtitlesPreferences.forceRtlSubtitles.get()) "yes" else "no")

      // Delay for both primary and secondary (secondary-sub-delay exists in official mpv).
      add("sub-delay" to subDelay)
      add("sub-speed" to subSpeed)
      add("secondary-sub-delay" to subDelay)

      add("sub-font" to preferredFont)
      add("sub-ass-override" to subAssOverride)
      // Left at mpv's default (not written) unless ASS rendering is forced on.
      if (overrideAssSubs) add("sub-ass-justify" to "yes")
      add("secondary-sub-ass-override" to subAssOverride)

      add("blend-subtitles" to blendMode)

      add("sub-font-size" to subtitlesPreferences.fontSize.get().toString())
      // Primary style. Official mpv only has secondary-sub-delay/scale/pos/ass-override —
      // secondary inherits font/bold/italic/justify/colors/border/shadow/windowing from primary.
      add("sub-bold" to if (subtitlesPreferences.bold.get()) "yes" else "no")
      add("sub-italic" to if (subtitlesPreferences.italic.get()) "yes" else "no")
      add("sub-justify" to subtitlesPreferences.justification.get().value)
      add("sub-color" to subtitlesPreferences.textColor.get().toColorHexString())
      add("sub-back-color" to subtitlesPreferences.backgroundColor.get().toColorHexString())
      add("sub-border-color" to subtitlesPreferences.borderColor.get().toColorHexString())
      add("sub-shadow-color" to subtitlesPreferences.shadowColor.get().toColorHexString())
      add("sub-border-size" to subtitlesPreferences.borderSize.get().toString())
      add("sub-border-style" to subtitlesPreferences.borderStyle.get().value)
      add("sub-shadow-offset" to subtitlesPreferences.shadowOffset.get().toString())
      add("sub-back-radius" to subtitlesPreferences.backgroundRadius.get().toString())
      add("sub-scale" to subtitlesPreferences.subScale.get().toString())
      add("sub-pos" to clampSubtitlePosition(subtitlesPreferences.subPos.get()).toString())
      // Secondary has its own position/scale only.
      add("secondary-sub-scale" to subtitlesPreferences.secondarySubScale.get().toString())
      add(
        "secondary-sub-pos" to
          clampSubtitlePosition(subtitlesPreferences.secondarySubPos.get()).toString(),
      )
      if (FongMiMpv.isBuildSupported) {
        add("sub-offset-y" to subtitlesPreferences.subOffsetY.get().toString())
        add("secondary-sub-offset-y" to subtitlesPreferences.secondarySubOffsetY.get().toString())
        add("image-subs-brightness" to subtitlesPreferences.imageSubsBrightness.get().toString())
        add("image-subs-override" to if (subtitlesPreferences.imageSubsOverride.get()) "yes" else "no")
        add("image-subs-color" to subtitlesPreferences.imageSubsColor.get().toColorHexString())
      }
    }
  }

  private fun computeAudioOptionValues(): List<Pair<String, String>> =
    buildList {
      // Let mpv resolve the common case during demuxer initialization. TrackSelector still applies
      // title-based commentary/description filtering after load when mpv's choice needs correction.
      add("alang" to audioPreferences.preferredLanguages.get().toMpvLanguageList())
      // Together with sub-auto=no, these skip mpv's full-folder scan on every load.
      // Companion audio uses exact filename checks; the app resolves artwork separately.
      add("audio-file-auto" to "no")
      add("cover-art-auto" to "no")
      add("audio-display" to "embedded-first")
      add("audio-delay" to (audioPreferences.defaultAudioDelay.get() / 1000.0).toString())
      add("audio-pitch-correction" to audioPreferences.audioPitchCorrection.get().toString())
      add("volume-max" to (audioPreferences.volumeBoostCap.get() + 100).toString())
      // Prevent automatic volume normalization when downmixing multi-channel audio
      add("audio-normalize-downmix" to "no")
      audioPreferences.mpvAudioOutput().takeIf { it.isNotEmpty() }?.let { add("ao" to it) }
      audioPreferences.audioPassthrough
        .get()
        .codecs
        .takeIf { it.isNotEmpty() }
        ?.let { add("audio-spdif" to it) }
    }

  private fun setupSubtitlesOptions() {
    awaitInitInputs().subtitleOptionValues.forEach { (property, value) ->
      PlaybackSession.setOptionString(property, value)
    }
  }

  private fun setupAudioOptions() {
    awaitInitInputs().audioOptionValues.forEach { (property, value) ->
      PlaybackSession.setOptionString(property, value)
    }
  }

  fun applyAnime4KShaders() {
    if (MpvConfigOverridePolicy.ownsAny(MpvConfigControlledFeatures.ANIME4K)) return
    applyAnime4KShaders(
      activeVo = PlaybackSession.getPropertyString("vo") ?: "",
      activeGpuApi = PlaybackSession.getPropertyString("gpu-api") ?: "",
    )
  }

  /**
   * Copies bundled hdr-toys GLSL shaders to filesDir on first use, then appends
   * the chosen profile's shader chain to mpv's glsl-shaders list.
   * Safe to call on every init — clears previous hdr-toys shaders before re-applying.
   */
  private fun applyHdrToysMode(mode: HdrScreenMode) {
    val profile = mode.hdrToysProfile
    if (profile == null) {
      // A newly initialized core has no app HDR shaders to remove. Avoid a burst of
      // redundant change-list commands (and native work) on every normal video open.
      if (hasHdrToysShaders()) hdrToysManager.clear()
      return
    }
    if (!hdrToysManager.apply(profile)) {
      Log.w(TAG, "Skipping HDR Toys mode — bundled shaders unavailable: ${mode.name}")
    }
  }

  private fun hasHdrToysShaders(): Boolean =
    PlaybackSession.getPropertyString("glsl-shaders")?.contains("hdr-toys", ignoreCase = true) == true

  private fun applyAnime4KShaders(
    activeVo: String,
    activeGpuApi: String,
  ) {
    runCatching {
      // MediaCodec embed bypasses mpv's renderer; shaders would never reach the picture.
      if (activeVo == MediaCodecEmbed.VO) return
      val isGpuNext = activeVo == "gpu-next"
      val useVulkan = activeGpuApi == "vulkan"

      // ── Standard Anime4K (requires master switch) ─────────────────────────
      val enabled = decoderPreferences.enableAnime4K.get()
      if (!enabled) {
        clearAnime4KShaders()
        return
      }

      // Standard mode needs legacy gpu OR gpu-next+Vulkan
      if (isGpuNext && !useVulkan) {
        Log.w(TAG, "Skipping standard Anime4K — gpu-next without Vulkan")
        return
      }

      val modeStr = decoderPreferences.anime4kMode.get()
      if (modeStr == "OFF") {
        clearAnime4KShaders()
        return
      }

      // Parse user's selected mode
      val mode =
        try {
          Anime4KManager.Mode.valueOf(modeStr)
        } catch (e: IllegalArgumentException) {
          Anime4KManager.Mode.OFF
        }

      val selection =
        selectRuntimeStableAnime4K(
          mode = mode,
          quality = decoderPreferences.anime4kQuality.get(),
          context = context,
          enableIn4k = decoderPreferences.anime4kIn4k.get(),
        )
      selection.reason?.let { reason ->
        Log.i(TAG, "Anime4K thermal guard: $reason")
      }
      if (selection.mode == Anime4KManager.Mode.OFF) {
        clearAnime4KShaders()
        return
      }

      anime4kManager.setPostFilters(
        darken = decoderPreferences.anime4kDarken.get(),
        thin = decoderPreferences.anime4kThin.get(),
        deblur = decoderPreferences.anime4kDeblur.get(),
      )
      if (applyAnime4KShaderChain(anime4kManager, selection.mode, selection.quality)) {
        applyAnime4KStabilityOptions(useVulkan = useVulkan)
      } else {
        Log.w(
          TAG,
          "Anime4K shader chain is empty for mode=${selection.mode} quality=${selection.quality}",
        )
      }
    }.onFailure {
      Log.w(TAG, "Failed to apply Anime4K shaders", it)
    }
  }

  private fun preferredHwdecMode(usesVulkan: Boolean): String =
    RendererBackendPolicy.preferredHwdecMode(
      hardwareDecodingEnabled = decoderPreferences.tryHWDecoding.get(),
      usesVulkan = usesVulkan,
      buildSupportsMediaCodecVulkan = BuildConfig.MPV_SUPPORTS_MEDIACODEC_VULKAN,
    )

  /**
   * FongMi build: moves the playing video to the renderer the gpu-next, Vulkan and Anime4K settings
   * now select, without recreating the core. Null when the renderer already matches, else whether
   * mpv switched. Blocks while mpv rebuilds the output, so call it off the main thread.
   */
  internal fun switchRendererLive(): Boolean? {
    // An OpenGL retry after a failed Vulkan start keeps the renderer it could open, and mpv.conf
    // keeps a renderer it chose itself.
    if (!FongMiMpv.isBuildSupported ||
      forceOpenGlFallback ||
      MpvConfigOverridePolicy.isOwnedByMpvConf("gpu-api") ||
      MpvConfigOverridePolicy.isOwnedByMpvConf("gpu-context")
    ) {
      return null
    }
    val target =
      selectRenderBackend(
        mediaCodecEmbed = decoderPreferences.mediaCodecEmbed.get(),
        anime4kEnabled = decoderPreferences.enableAnime4K.get() && decoderPreferences.anime4kMode.get() != "OFF",
        gpuNextEnabled = decoderPreferences.gpuNext.get(),
        vulkanEnabled =
          RendererBackendPolicy.canUseVulkan(
            buildIncludesVulkan = BuildConfig.MPV_SUPPORTS_VULKAN,
            deviceSupportsVulkan = VulkanCapabilities.isDeviceSupported(context),
            userEnabledVulkan = decoderPreferences.useVulkan.get(),
            forceOpenGlFallback = false,
          ),
      )
    return PlaybackSession.withVideoOutput<Boolean?>(false) { videoOutput ->
      val current =
        RenderBackendSelection(
          vo = videoOutput,
          gpuApi = PlaybackSession.getPropertyString("gpu-api").orEmpty(),
          gpuContext = PlaybackSession.getPropertyString("gpu-context").orEmpty(),
          reason = "running",
        )
      if (target.configurationKey == current.configurationKey) return@withVideoOutput null
      // android-set-gpu-output moves only between GPU renderers; MediaCodec embed needs a new core.
      if (target.vo == MediaCodecEmbed.VO || current.vo == MediaCodecEmbed.VO) return@withVideoOutput false
      val clearHdrBeforeSwitch =
        current.vo == "gpu-next" &&
          target.vo == "gpu" &&
          !MpvConfigOverridePolicy.ownsAny(MpvConfigControlledFeatures.HDR_OUTPUT) &&
          hasHdrToysShaders()
      if (clearHdrBeforeSwitch) hdrToysManager.clear()
      val switched =
        PlaybackSession.switchGpuOutput(
          gpuNext = target.vo == "gpu-next",
          vulkan = target.gpuApi == "vulkan",
          fromBackendKey = current.configurationKey,
          toBackendKey = target.configurationKey,
        )
      // Cached init inputs hold the previous renderer selection.
      if (switched) {
        preparedInitInputs = null
      } else if (clearHdrBeforeSwitch && decoderPreferences.hdrScreenOutput.get()) {
        applyHdrToysMode(decoderPreferences.hdrScreenMode.get().resolveForRenderer(current.vo, current.gpuApi))
      }
      switched
    }
  }

  /**
   * Pure decision over already-resolved ingredients. [initOptions] passes the precomputed values;
   * [initializeCoreSession] resolves them itself because it needs the selection for the core key and
   * must ignore [forceOpenGlFallback] there.
   */
  private fun selectRenderBackend(
    mediaCodecEmbed: Boolean,
    anime4kEnabled: Boolean,
    gpuNextEnabled: Boolean,
    vulkanEnabled: Boolean,
  ): RenderBackendSelection {
    if (mediaCodecEmbed) {
      return RenderBackendSelection(
        vo = MediaCodecEmbed.VO,
        gpuApi = "opengl",
        gpuContext = "android",
        reason = "MediaCodec embed enabled: the decoder draws straight to the Surface",
      )
    }

    if (anime4kEnabled && gpuNextEnabled && !vulkanEnabled) {
      return RenderBackendSelection(
        vo = "gpu",
        gpuApi = "opengl",
        gpuContext = "android",
        reason = "Anime4K with gpu-next but without Vulkan is unsupported: fallback to legacy gpu/opengl",
      )
    }

    if (gpuNextEnabled && vulkanEnabled) {
      return RenderBackendSelection(
        vo = "gpu-next",
        gpuApi = "vulkan",
        gpuContext = "androidvk",
        reason =
          if (anime4kEnabled) {
            "Anime4K active with gpu-next and Vulkan enabled: keep gpu-next/vulkan path"
          } else {
            "gpu-next and Vulkan enabled: use gpu-next/vulkan"
          },
      )
    }

    if (gpuNextEnabled) {
      return RenderBackendSelection(
        vo = "gpu-next",
        gpuApi = "opengl",
        gpuContext = "android",
        reason = "gpu-next enabled without Vulkan: use gpu-next/opengl",
      )
    }

    if (vulkanEnabled) {
      return RenderBackendSelection(
        vo = "gpu",
        gpuApi = "vulkan",
        gpuContext = "androidvk",
        reason =
          if (anime4kEnabled) {
            "Anime4K active with legacy gpu and Vulkan enabled: use gpu/vulkan"
          } else {
            "Vulkan enabled with legacy gpu selected: use gpu/vulkan"
          },
      )
    }

    return RenderBackendSelection(
      vo = "gpu",
      gpuApi = "opengl",
      gpuContext = "android",
      reason =
        if (anime4kEnabled) {
          "Anime4K active with legacy gpu selected: use gpu/opengl"
        } else {
          "gpu-next and Vulkan disabled: use gpu/opengl"
        },
    )
  }
}
