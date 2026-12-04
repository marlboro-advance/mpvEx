/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.ComponentCallbacks2
import android.content.ComponentName
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.StrictMode
import android.os.SystemClock
import androidx.compose.ui.AndroidComposeUiFlags
import androidx.compose.ui.ExperimentalComposeUiApi
import app.gyrolet.mpvrx.database.repository.VideoMetadataCacheRepository
import app.gyrolet.mpvrx.di.DatabaseModule
import app.gyrolet.mpvrx.di.FileManagerModule
import app.gyrolet.mpvrx.di.PreferencesModule
import app.gyrolet.mpvrx.domain.network.NetworkImageRepository
import app.gyrolet.mpvrx.preferences.AdvancedPreferences
import app.gyrolet.mpvrx.preferences.AppearancePreferences
import app.gyrolet.mpvrx.preferences.DecoderPreferences
import app.gyrolet.mpvrx.preferences.PlayerPreferences
import app.gyrolet.mpvrx.preferences.SettingsRestoreGuard
import app.gyrolet.mpvrx.presentation.crash.AppLogBuffer
import app.gyrolet.mpvrx.presentation.crash.AppLogFile
import app.gyrolet.mpvrx.presentation.crash.AppLogging
import app.gyrolet.mpvrx.presentation.crash.CrashMonitor
import app.gyrolet.mpvrx.presentation.crash.LogcatTap
import app.gyrolet.mpvrx.remote.TvInputDispatcher
import app.gyrolet.mpvrx.remote.TvRemoteServer
import app.gyrolet.mpvrx.repository.NetworkRepository
import app.gyrolet.mpvrx.ui.player.MediaPlayerWidget
import app.gyrolet.mpvrx.ui.player.PlaybackActivityOwner
import app.gyrolet.mpvrx.ui.player.PlaybackPerformanceTrace
import app.gyrolet.mpvrx.ui.player.PlaybackPhase
import app.gyrolet.mpvrx.ui.player.PlaybackSession
import app.gyrolet.mpvrx.ui.player.PlayerActivity
import app.gyrolet.mpvrx.ui.theme.AppTheme
import app.gyrolet.mpvrx.ui.theme.DarkMode
import app.gyrolet.mpvrx.utils.logging.Log
import app.gyrolet.mpvrx.utils.memory.BitmapMemoryCaches
import `is`.xyz.mpv.FastThumbnails
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.koin.androidContext
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin
import java.util.concurrent.atomic.AtomicBoolean

@OptIn(KoinExperimentalAPI::class)
class App :
  Application(),
  androidx.work.Configuration.Provider,
  Application.ActivityLifecycleCallbacks {
  override val workManagerConfiguration: androidx.work.Configuration
    get() =
      androidx.work.Configuration
        .Builder()
        .setMinimumLoggingLevel(Log.WARN)
        .build()
  private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  private val networkAutoConnectStarted = AtomicBoolean(false)
  private val metadataMaintenanceStarted = AtomicBoolean(false)
  private val fastThumbnailsStarted = AtomicBoolean(false)
  private val imageCacheCleanupStarted = AtomicBoolean(false)
  private val settingsAutoBackupRunning = AtomicBoolean(false)
  private var startedActivityCount = 0
  private val mediaStoreLiveMonitor by lazy {
    app.gyrolet.mpvrx.utils.media
      .MediaStoreLiveMonitor(this, applicationScope)
  }

  private data class WidgetAppearanceState(
    val darkMode: DarkMode,
    val appTheme: AppTheme,
    val customTheme: String,
    val selectedCustomThemeName: String,
    val amoledMode: Boolean,
  )

  private data class WatchTrackingState(
    val item: app.gyrolet.mpvrx.ui.player.PlaybackItem?,
    val generation: Long,
    val phase: PlaybackPhase,
    val paused: Boolean,
    val stalled: Boolean,
    val resetVersion: Long,
  )

  companion object {
    private val _foregroundState = MutableStateFlow(false)
    val foregroundState = _foregroundState.asStateFlow()

    @Volatile var isInForeground: Boolean = false
      private set(value) {
        field = value
        _foregroundState.value = value
      }
    private const val TAG = "App"
    private const val POST_START_MAINTENANCE_DELAY_MS = 10_000L
    private const val THUMBNAIL_WARMUP_DELAY_MS = 1_500L

    // Was 3 minutes, shorter than a normal folder browse-through. Every open inside that window
    // paid a full core rebuild: initOptions() plus MPVLib.init() (mpv.conf + Lua scripts).
    private const val IDLE_MPV_CORE_GRACE_MS = 20L * 60L * 1000L
    private const val WATCH_STATS_INTERVAL_MS = 15_000L
  }

  override fun attachBaseContext(base: android.content.Context) {
    super.attachBaseContext(base)
    AppLogging.ensureInstalled()
    // Before content providers and onCreate run, so no startup crash escapes the handler. The
    // crash screen's own process keeps the platform handler, so a failing recovery cannot loop.
    if (CrashMonitor.currentProcessName() != "$packageName:crash") CrashMonitor.install(this)
  }

  @OptIn(ExperimentalComposeUiApi::class)
  override fun onCreate() {
    super.onCreate()
    app.gyrolet.mpvrx.utils.device.DevicePerformance
      .init(this)

    // Material3 alpha29 brings Compose UI 1.13.0-alpha01, which re-enables out-of-frame
    // IME dispatch. Batch StopInput/StartInput on the next frame so focus transfers don't
    // briefly hide/reopen the keyboard (AndroidX b/530704636). Applies to every form/sheet.
    AndroidComposeUiFlags.isOutOfFrameSchedulerForTextInputEventsEnabled = false

    val processName =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        Application.getProcessName()
      } else {
        getSystemService(ActivityManager::class.java)
          .runningAppProcesses
          ?.firstOrNull { it.pid == Process.myPid() }
          ?.processName
      }
    if (processName == "$packageName:crash") {
      AppLogFile.disable()
      startKoin {
        androidContext(this@App)
        modules(PreferencesModule)
      }
      return
    }

    // Before anything reads the previous session's log (CrashMonitor.recordPreviousExits).
    AppLogFile.start(this)
    configureDebugStrictMode()

    // Imports no longer revert later; drop any rollback an older version left behind.
    applicationScope.launch(Dispatchers.IO) {
      val _ = runCatching { SettingsRestoreGuard.discardLegacyRollback(this@App) }
    }

    // Initialize Koin
    startKoin {
      androidContext(this@App)
      modules(
        PreferencesModule,
        DatabaseModule,
        FileManagerModule,
        app.gyrolet.mpvrx.di.domainModule,
        app.gyrolet.mpvrx.di.DownloadModule,
      )
    }
    if (!BuildConfig.MPV_SUPPORTS_VULKAN) {
      getKoin().get<DecoderPreferences>().useVulkan.set(false)
    }
    val advancedPreferences = getKoin().get<AdvancedPreferences>()
    applicationScope.launch {
      advancedPreferences.debugLogSizeMb
        .changes()
        .distinctUntilChanged()
        .collect { AppLogBuffer.setCapacityMb(it) }
    }
    // Verbose logging is for debugging, where decoder, GPU driver and library lines matter too.
    applicationScope.launch {
      advancedPreferences.verboseLogging
        .changes()
        .distinctUntilChanged()
        .collect { LogcatTap.setEnabled(it) }
    }
    registerActivityLifecycleCallbacks(this)
    if (BuildConfig.ENABLE_UPDATE_FEATURE) {
      applicationScope.launch(Dispatchers.IO) {
        delay(1_500L)
        runCatching {
          app.gyrolet.mpvrx.domain.update.UpdateWork
            .monitor(this@App)
        }.onFailure { Log.w(TAG, "Update work monitoring stopped", it) }
      }
    }
    PlaybackSession.addObserver(PlaybackPerformanceTrace)
    startPlaybackPerformanceTracing()
    // A library initialized during startup may have replaced the handler; keep ours on top.
    CrashMonitor.ensureInstalled(this)
    CrashMonitor.recordPreviousExits(this)
    startIdleMpvCoreReaper()
    startWidgetUpdates()
    startWatchStatsTracking()
    applicationScope.launch(Dispatchers.IO) {
      delay(2_000L)
      runCatching {
        getKoin().get<app.gyrolet.mpvrx.domain.jellyfin.JellyfinOfflineSyncManager>().ensureStarted()
      }.onFailure { Log.w(TAG, "Failed to start Jellyfin offline sync manager", it) }
    }

    applicationScope.launch {
      runCatching {
        val preferences: PlayerPreferences = getKoin().get()
        val enableMediaInfo = preferences.enableMediaInfoIntent.get()
        val componentName = ComponentName(this@App, "app.gyrolet.mpvrx.ui.mediainfo.MediaInfoActivityAlias")
        val newState =
          if (enableMediaInfo) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
          } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
          }
        if (packageManager.getComponentEnabledSetting(componentName) != newState) {
          packageManager.setComponentEnabledSetting(
            componentName,
            newState,
            PackageManager.DONT_KILL_APP,
          )
        }
      }.onFailure { error ->
        Log.e(TAG, "Failed to initialize MediaInfoActivityAlias setting on launch", error)
      }
      runCatching {
        val preferences: PlayerPreferences = getKoin().get()
        val enableWebLinks = preferences.enableWebStreamLinkIntents.get()
        if (!BuildConfig.ENABLE_YTDLP) return@runCatching
        val componentName = ComponentName(this@App, "app.gyrolet.mpvrx.ui.player.WebStreamLinksActivityAlias")
        val newState =
          if (enableWebLinks) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
          } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
          }
        if (packageManager.getComponentEnabledSetting(componentName) != newState) {
          packageManager.setComponentEnabledSetting(
            componentName,
            newState,
            PackageManager.DONT_KILL_APP,
          )
        }
      }.onFailure { error ->
        Log.e(TAG, "Failed to initialize WebStreamLinksActivityAlias setting on launch", error)
      }
    }

    // TextMate grammar/theme assets for the script editor are initialized lazily on first use.
    // Metadata cache maintenance and native thumbnail startup are intentionally kept out of the
    // Application cold-start path so they cannot compete with first composition / first frame.

    // MediaStore is Android's source of truth for the normal library. Do not trigger a recursive
    // scan of the entire external-storage root from process startup: on large libraries that can
    // wake storage for minutes and duplicate work the platform already performs when media changes.
    // Explicit library refreshes and normal MediaStore notifications still invalidate app caches.
  }

  override fun onTrimMemory(level: Int) {
    super.onTrimMemory(level)
    BitmapMemoryCaches.trimMemory(level)
  }

  @Suppress("DEPRECATION")
  override fun onLowMemory() {
    super.onLowMemory()
    BitmapMemoryCaches.trimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
  }

  override fun onConfigurationChanged(newConfig: Configuration) {
    super.onConfigurationChanged(newConfig)
    PlaybackSession.updateStatisticsLanguage(this)
    MediaPlayerWidget.requestUpdate(this)
  }

  private fun startWidgetUpdates() {
    val appearancePreferences: AppearancePreferences = getKoin().get()
    applicationScope.launch {
      combine(
        appearancePreferences.darkMode.changes(),
        appearancePreferences.appTheme.changes(),
        appearancePreferences.customTheme.changes(),
        appearancePreferences.selectedCustomThemeName.changes(),
        appearancePreferences.amoledMode.changes(),
      ) { darkMode, appTheme, customTheme, selectedCustomThemeName, amoledMode ->
        WidgetAppearanceState(darkMode, appTheme, customTheme, selectedCustomThemeName, amoledMode)
      }.distinctUntilChanged().collect {
        MediaPlayerWidget.requestUpdate(this@App)
      }
    }
    applicationScope.launch {
      combine(PlaybackSession.state, PlaybackSession.queue) { state, queue -> state to queue }
        .distinctUntilChanged()
        .collect { MediaPlayerWidget.requestUpdate(this@App) }
    }
  }

  private fun startWatchStatsTracking() {
    applicationScope.launch {
      val repository = getKoin().get<app.gyrolet.mpvrx.repository.WatchStatsRepository>()
      var lastSessionKey: Triple<Long, Long, String>? = null
      combine(
        PlaybackSession.state,
        PlaybackSession.propBoolean["core-idle"],
        PlaybackSession.propBoolean["paused-for-cache"],
        repository.resetVersion,
      ) { state, coreIdle, pausedForCache, resetVersion ->
        WatchTrackingState(
          item = state.currentItem,
          generation = state.generation,
          phase = state.phase,
          paused = state.paused,
          stalled = coreIdle == true || pausedForCache == true,
          resetVersion = resetVersion,
        )
      }.distinctUntilChanged()
        .collectLatest { (item, generation, phase, paused, stalled, resetVersion) ->
          if (item == null || paused || stalled || phase !in setOf(PlaybackPhase.READY, PlaybackPhase.BACKGROUND)) {
            return@collectLatest
          }
          val sessionKey = Triple(resetVersion, generation, item.stableId)
          if (lastSessionKey != sessionKey) {
            repository.recordSession(item)
            lastSessionKey = sessionKey
          }
          var recordedAt = SystemClock.elapsedRealtime()
          try {
            while (true) {
              delay(WATCH_STATS_INTERVAL_MS)
              val now = SystemClock.elapsedRealtime()
              val elapsedSeconds = (now - recordedAt) / 1_000L
              recordedAt = now
              repository.recordPlayback(item, elapsedSeconds)
            }
          } finally {
            val remainder = (SystemClock.elapsedRealtime() - recordedAt) / 1_000L
            if (remainder > 0) {
              withContext(NonCancellable) { repository.recordPlayback(item, remainder) }
            }
          }
        }
    }
  }

  override fun onActivityStarted(activity: Activity) {
    isInForeground = true
    if (activity is PlayerActivity) PlaybackPerformanceTrace.mark("PLAYER_ACTIVITY_STARTED")
    if (startedActivityCount++ == 0) {
      mediaStoreLiveMonitor.start()
      getKoin().get<app.gyrolet.mpvrx.domain.syncplay.SyncplayManager>().onAppForegrounded()
      TvRemoteServer.onAppForeground(this)
      scheduleFastThumbnailWarmupOnce()
      scheduleMetadataMaintenanceOnce()
      scheduleImageCacheCleanupOnce()
    }
  }

  override fun onActivityStopped(activity: Activity) {
    if (activity is PlayerActivity) PlaybackPerformanceTrace.mark("PLAYER_ACTIVITY_STOPPED")
    startedActivityCount = (startedActivityCount - 1).coerceAtLeast(0)
    if (startedActivityCount == 0 && !activity.isChangingConfigurations) {
      isInForeground = false
      mediaStoreLiveMonitor.stop()
      TvRemoteServer.onAppBackground(this)
      pauseVideoWhenBackgroundPlaybackDisabled(activity)
      getKoin().get<app.gyrolet.mpvrx.domain.syncplay.SyncplayManager>().onAppBackgrounded()
      scheduleSettingsAutoBackup()
    }
  }

  private fun scheduleSettingsAutoBackup() {
    val preferences = getKoin().get<AdvancedPreferences>()
    val folderUri = preferences.mpvConfStorageUri.get().takeIf(String::isNotBlank) ?: return
    if (!preferences.autoBackupEnabled.get() || !settingsAutoBackupRunning.compareAndSet(false, true)) return
    applicationScope.launch(Dispatchers.IO) {
      try {
        getKoin()
          .get<app.gyrolet.mpvrx.preferences.SettingsManager>()
          .autoBackupIfChanged(folderUri)
          .onFailure { error -> Log.e(TAG, "Automatic settings backup failed", error) }
      } finally {
        settingsAutoBackupRunning.set(false)
      }
    }
  }

  private fun pauseVideoWhenBackgroundPlaybackDisabled(activity: Activity) {
    val playerActivity = activity as? PlayerActivity ?: return
    if (playerActivity.isCurrentMediaKnownAudio()) return

    val isInPictureInPicture =
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && playerActivity.isInPictureInPictureMode
    if (isInPictureInPicture) return

    // The service already took the video over: the background switch is on, or a one-time request.
    if (playerActivity.continuesPlaybackInBackground()) return

    val state = PlaybackSession.state.value
    if (state.currentItem == null ||
      state.phase == PlaybackPhase.IDLE ||
      state.phase == PlaybackPhase.UNINITIALIZED
    ) {
      return
    }

    PlaybackSession.setPropertyBoolean("pause", true)
    playerActivity.abandonAudioFocus()
    Log.d(TAG, "Paused video because video background playback is disabled")
  }

  override fun onActivityPreCreated(
    activity: Activity,
    savedInstanceState: Bundle?,
  ) {
    if (activity is PlayerActivity) PlaybackPerformanceTrace.mark("PLAYER_ACTIVITY_CREATE_START")
  }

  override fun onActivityCreated(
    activity: Activity,
    savedInstanceState: Bundle?,
  ) {
    if (activity is PlayerActivity) PlaybackPerformanceTrace.mark("PLAYER_ACTIVITY_CREATE_END")
  }

  override fun onActivityResumed(activity: Activity) {
    TvInputDispatcher.onActivityResumed(activity)
    if (BuildConfig.ENABLE_UPDATE_FEATURE) {
      applicationScope.launch(Dispatchers.IO) {
        runCatching {
          app.gyrolet.mpvrx.domain.update.UpdateInstaller
            .onForeground(this@App)
        }.onFailure { Log.w(TAG, "Could not resume update installation", it) }
      }
    }
    when (activity) {
      is PlayerActivity -> {
        PlaybackPerformanceTrace.mark("PLAYER_ACTIVITY_RESUMED")
        activity.window.decorView.postOnAnimation {
          PlaybackPerformanceTrace.mark("PLAYER_FIRST_FRAME")
        }
      }
      is MainActivity -> {
        PlaybackPerformanceTrace.mark("MAIN_ACTIVITY_RESUMED")
        activity.window.decorView.postOnAnimation {
          PlaybackPerformanceTrace.mark("BROWSER_FIRST_FRAME")
        }
        // A crash the user never saw (background crash, native crash, ANR) is shown here once.
        CrashMonitor.presentPendingReport(activity)
      }
    }
  }

  override fun onActivityPrePaused(activity: Activity) {
    if (activity is PlayerActivity) PlaybackPerformanceTrace.begin("ON_PAUSE")
  }

  override fun onActivityPaused(activity: Activity) {
    TvInputDispatcher.onActivityPaused(activity)
  }

  override fun onActivityPostPaused(activity: Activity) {
    if (activity is PlayerActivity) PlaybackPerformanceTrace.end("ON_PAUSE")
  }

  override fun onActivityPreStopped(activity: Activity) {
    if (activity is PlayerActivity) PlaybackPerformanceTrace.begin("ON_STOP")
  }

  override fun onActivityPostStopped(activity: Activity) {
    if (activity is PlayerActivity) PlaybackPerformanceTrace.end("ON_STOP")
  }

  override fun onActivitySaveInstanceState(
    activity: Activity,
    outState: Bundle,
  ) = Unit

  override fun onActivityPreDestroyed(activity: Activity) {
    if (activity is PlayerActivity) PlaybackPerformanceTrace.begin("ON_DESTROY")
  }

  override fun onActivityDestroyed(activity: Activity) = Unit

  override fun onActivityPostDestroyed(activity: Activity) {
    if (activity is PlayerActivity) PlaybackPerformanceTrace.end("ON_DESTROY")
  }

  private fun startIdleMpvCoreReaper() {
    applicationScope.launch {
      combine(PlaybackSession.state, PlaybackActivityOwner.hasOwner) { state, hasOwner ->
        !hasOwner &&
          state.phase == PlaybackPhase.IDLE &&
          state.currentItem == null &&
          !state.surfaceAttached &&
          PlaybackSession.isInitialized
      }.distinctUntilChanged().collectLatest { isFullyIdle ->
        if (!isFullyIdle) return@collectLatest

        delay(IDLE_MPV_CORE_GRACE_MS)

        if (PlaybackSession.destroyIfIdle()) {
          Log.d(TAG, "Destroying libmpv after idle grace period")
        }
      }
    }
  }

  private fun startPlaybackPerformanceTracing() {
    applicationScope.launch {
      var previousPhase: PlaybackPhase? = null
      var previousSurfaceAttached: Boolean? = null
      var previousGeneration = -1L
      PlaybackSession.state.collect { state ->
        if (state.phase != previousPhase) {
          PlaybackPerformanceTrace.mark("SESSION_PHASE", state.phase.name)
          previousPhase = state.phase
        }
        if (state.surfaceAttached != previousSurfaceAttached) {
          PlaybackPerformanceTrace.mark(
            if (state.surfaceAttached) "SURFACE_BOUND" else "SURFACE_UNBOUND",
            "generation=${state.generation}",
          )
          previousSurfaceAttached = state.surfaceAttached
        }
        if (state.generation != previousGeneration) {
          PlaybackPerformanceTrace.mark("SESSION_GENERATION", state.generation.toString())
          previousGeneration = state.generation
        }
      }
    }
  }

  private fun configureDebugStrictMode() {
    if (!BuildConfig.DEBUG) return

    StrictMode.setThreadPolicy(
      StrictMode.ThreadPolicy
        .Builder()
        .detectAll()
        .penaltyLog()
        .build(),
    )
    StrictMode.setVmPolicy(
      StrictMode.VmPolicy
        .Builder()
        .detectAll()
        .penaltyLog()
        .build(),
    )
  }

  private fun scheduleFastThumbnailWarmupOnce() {
    if (!fastThumbnailsStarted.compareAndSet(false, true)) return
    applicationScope.launch(Dispatchers.Default) {
      try {
        delay(THUMBNAIL_WARMUP_DELAY_MS)
        FastThumbnails.initialize(this@App)
      } catch (cancellation: CancellationException) {
        fastThumbnailsStarted.set(false)
        throw cancellation
      } catch (error: Exception) {
        fastThumbnailsStarted.set(false)
        Log.w(TAG, "Deferred FastThumbnails initialization failed", error)
      }
    }
  }

  private fun scheduleMetadataMaintenanceOnce() {
    if (!metadataMaintenanceStarted.compareAndSet(false, true)) return
    applicationScope.launch(Dispatchers.IO) {
      try {
        delay(POST_START_MAINTENANCE_DELAY_MS)
        val metadataCache: VideoMetadataCacheRepository = getKoin().get()
        metadataCache.performMaintenance()
      } catch (cancellation: CancellationException) {
        metadataMaintenanceStarted.set(false)
        throw cancellation
      } catch (error: Exception) {
        metadataMaintenanceStarted.set(false)
        Log.w(TAG, "Deferred metadata maintenance failed", error)
      }
    }
  }

  private fun scheduleImageCacheCleanupOnce() {
    if (!imageCacheCleanupStarted.compareAndSet(false, true)) return
    applicationScope.launch(Dispatchers.IO) {
      try {
        delay(POST_START_MAINTENANCE_DELAY_MS)
        app.gyrolet.mpvrx.domain.archive.ZipArchiveMedia.clearLegacyCache(
          this@App,
          PlaybackSession.state.value.currentItem
            ?.originalUri,
        )
        val imageRepository: NetworkImageRepository = getKoin().get()
        imageRepository.evictStaleImageCaches()
        app.gyrolet.mpvrx.presentation.components.RemoteImageLoader
          .trimDiskCache(this@App)
        Log.d(TAG, "Network image cache cleanup completed")
      } catch (cancellation: CancellationException) {
        imageCacheCleanupStarted.set(false)
        throw cancellation
      } catch (error: Exception) {
        imageCacheCleanupStarted.set(false)
        Log.w(TAG, "Network image cache cleanup failed", error)
      }
    }
  }

  /** Starts saved-share auto-connect in process scope so Activity recreation cannot cancel it. */
  internal fun autoConnectNetworksOnce() {
    if (!networkAutoConnectStarted.compareAndSet(false, true)) return

    applicationScope.launch {
      try {
        delay(500)
        val repository = getKoin().get<NetworkRepository>()
        repository.getAutoConnectConnections().forEach { connection ->
          Log.d(TAG, "Auto-connecting to network share: ${connection.name}")
          repository
            .connect(connection)
            .onFailure { error ->
              Log.e(TAG, "Auto-connect failed for ${connection.name}: ${error.message}")
            }
        }
      } catch (cancellation: CancellationException) {
        networkAutoConnectStarted.set(false)
        throw cancellation
      } catch (error: Exception) {
        networkAutoConnectStarted.set(false)
        Log.e(TAG, "Failed to auto-connect saved network shares", error)
      }
    }
  }

  /**
   * Resolves [org.koin.core.Koin] from the global context. Safe to call only
   * after [startKoin] has completed (which it has, synchronously, at the top
   * of [onCreate]).
   */
  private fun getKoin() = GlobalContext.get()
}
