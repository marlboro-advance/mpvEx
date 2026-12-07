/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.rememberNavBackStack
import app.gyrolet.mpvrx.preferences.AppearancePreferences
import app.gyrolet.mpvrx.preferences.BrowserPreferences
import app.gyrolet.mpvrx.preferences.GesturePreferences
import app.gyrolet.mpvrx.preferences.preference.collectAsState
import app.gyrolet.mpvrx.presentation.Screen
import app.gyrolet.mpvrx.presentation.components.ProvideLiquidGlassBackdrop
import app.gyrolet.mpvrx.presentation.components.captureLiquidGlassBackdrop
import app.gyrolet.mpvrx.presentation.components.rememberLiquidGlassBackdrop
import app.gyrolet.mpvrx.ui.browser.LocalNavigationBarHeight
import app.gyrolet.mpvrx.ui.browser.MainScreen
import app.gyrolet.mpvrx.ui.browser.NavigationBarState
import app.gyrolet.mpvrx.ui.browser.TvSideNavigationDefaults
import app.gyrolet.mpvrx.ui.browser.components.MiniPlayer
import app.gyrolet.mpvrx.ui.browser.recentlyplayed.RecentlyPlayedScreen
import app.gyrolet.mpvrx.ui.browser.rememberMiniPlayerShape
import app.gyrolet.mpvrx.ui.browser.states.PlayStoreWelcomeDialog
import app.gyrolet.mpvrx.ui.player.InAppMusicPlayerSheet
import app.gyrolet.mpvrx.ui.player.LocalInAppMusicSheet
import app.gyrolet.mpvrx.ui.player.PlayerSheetDestination
import app.gyrolet.mpvrx.ui.player.PlayerSheetTransitionOverlay
import app.gyrolet.mpvrx.ui.player.PlayerSheetTransitions
import app.gyrolet.mpvrx.ui.player.coveredByInAppMusicSheet
import app.gyrolet.mpvrx.ui.player.inAppMusicSheetMiniSource
import app.gyrolet.mpvrx.ui.player.playerSheetBackdrop
import app.gyrolet.mpvrx.ui.player.playerSheetMiniPlacement
import app.gyrolet.mpvrx.ui.player.rememberInAppMusicSheetState
import app.gyrolet.mpvrx.ui.remote.RemotePairingPrompt
import app.gyrolet.mpvrx.ui.theme.AppMotion
import app.gyrolet.mpvrx.ui.theme.AppWallpaperHost
import app.gyrolet.mpvrx.ui.theme.DarkMode
import app.gyrolet.mpvrx.ui.theme.MpvrxTheme
import app.gyrolet.mpvrx.ui.theme.rememberThemeTransitionState
import app.gyrolet.mpvrx.ui.tv.TvSafeArea
import app.gyrolet.mpvrx.ui.tv.startForResultOrToast
import app.gyrolet.mpvrx.ui.update.UpdateSheet
import app.gyrolet.mpvrx.ui.update.UpdateUiState
import app.gyrolet.mpvrx.ui.update.UpdateViewModel
import app.gyrolet.mpvrx.ui.utils.LocalBackStack
import app.gyrolet.mpvrx.ui.utils.LocalRootBackStack
import app.gyrolet.mpvrx.ui.utils.ScreenNavDisplay
import app.gyrolet.mpvrx.ui.utils.popSafely
import app.gyrolet.mpvrx.utils.device.DeviceFormFactor
import app.gyrolet.mpvrx.utils.device.VulkanCapabilities
import app.gyrolet.mpvrx.utils.device.appUiScaleOverrideConfiguration
import app.gyrolet.mpvrx.utils.logging.Log
import app.gyrolet.mpvrx.utils.permission.PermissionRecovery
import app.gyrolet.mpvrx.utils.permission.PermissionUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import app.gyrolet.mpvrx.presentation.components.AppAlertDialog as AlertDialog
import app.gyrolet.mpvrx.presentation.components.AppDialogTextButton as TextButton
import app.gyrolet.mpvrx.ui.components.AppToast as Toast

private const val RENDERER_NOTICE_PREFERENCES = "renderer_build_notice"
private const val NON_VULKAN_NOTICE_SHOWN = "non_vulkan_notice_shown"

/**
 * Main entry point for the application
 */
open class MainActivity : AppCompatActivity() {
  private val appearancePreferences by inject<AppearancePreferences>()
  private val browserPreferences by inject<BrowserPreferences>()
  private val gesturePreferences by inject<GesturePreferences>()
  private var appliedEdgeToEdgeDarkMode: Boolean? = null
  private var openUpdateSheet by mutableStateOf(false)
  private var mediaDiscoveryJob: Job? = null
  private var lastExitBackPressAt = 0L

  /**
   * Registered before setContent, so it only receives Back once no screen, rail, sheet or
   * navigation entry wants it, which is exactly when Android would leave the app.
   */
  private val tvExitBackCallback =
    object : OnBackPressedCallback(true) {
      override fun handleOnBackPressed() {
        val now = SystemClock.elapsedRealtime()
        val confirmed = lastExitBackPressAt != 0L && now - lastExitBackPressAt <= TV_EXIT_BACK_WINDOW_MS
        if (gesturePreferences.confirmBackToExit.get() && !confirmed) {
          lastExitBackPressAt = now
          Toast.makeText(this@MainActivity, R.string.toast_press_back_again_to_exit, Toast.LENGTH_SHORT).show()
          return
        }
        lastExitBackPressAt = 0L
        // Hand the press back to Android so the usual exit (or move to background) still happens.
        isEnabled = false
        onBackPressedDispatcher.onBackPressed()
        isEnabled = true
      }
    }

  // Register the ActivityResultLauncher at class level
  private val mediaAccessLauncher =
    registerForActivityResult(
      ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
      PermissionUtils.handleMediaAccessResult(result.resultCode)
    }

  // Re-asks for revoked runtime grants; the outcome is read back on the next resume.
  private val runtimePermissionLauncher =
    registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

  @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
  override fun startActivityForResult(
    intent: Intent,
    requestCode: Int,
    options: Bundle?,
  ) =
    startForResultOrToast(intent, requestCode) { target -> super.startActivityForResult(target, requestCode, options) }

  override fun onCreate(savedInstanceState: Bundle?) {
    // Match REX Player's splash handoff: use only Android's system SplashScreen and hand
    // directly into the real UI. Do not draw a second Compose logo/title layer afterwards.
    installSplashScreen()
    super.onCreate(savedInstanceState)
    openUpdateSheet = intent.getBooleanExtra("open_update_sheet", false)
    intent.removeExtra("open_update_sheet")

    if (DeviceFormFactor.isTelevision(this)) {
      requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
      onBackPressedDispatcher.addCallback(this, tvExitBackCallback)
    }

    PermissionUtils.setMediaAccessLauncher(mediaAccessLauncher)

    applyEdgeToEdge(
      isDarkMode =
        resolveIsDarkMode(
          darkMode = appearancePreferences.darkMode.get(),
          isSystemInDarkTheme = isSystemInDarkThemeFromResources(),
        ),
    )

    setContent {
      // Set up theme and edge-to-edge display
      val dark by appearancePreferences.darkMode.collectAsState()
      val networkStreamingEnabled by appearancePreferences.showNetworkTab.collectAsState()
      val rendererNoticePreferences =
        remember { getSharedPreferences(RENDERER_NOTICE_PREFERENCES, MODE_PRIVATE) }
      var showRendererBuildNotice by remember {
        mutableStateOf(
          !BuildConfig.MPV_SUPPORTS_VULKAN &&
            !rendererNoticePreferences.getBoolean(NON_VULKAN_NOTICE_SHOWN, false),
        )
      }
      val deviceSupportsVulkan = remember { VulkanCapabilities.isDeviceSupported(this@MainActivity) }

      val isSystemInDarkTheme = isSystemInDarkTheme()
      val isDarkMode =
        remember(dark, isSystemInDarkTheme) {
          dark == DarkMode.Dark || (dark == DarkMode.System && isSystemInDarkTheme)
        }
      val themeTransitionState = rememberThemeTransitionState()

      LaunchedEffect(isDarkMode) {
        if (themeTransitionState.isAnimating) {
          snapshotFlow {
            themeTransitionState.animationProgress.value to themeTransitionState.isAnimating
          }.first { (progress, isAnimating) ->
            !isAnimating || progress >= SYSTEM_BAR_THEME_SWITCH_PROGRESS
          }
        }
        applyEdgeToEdge(isDarkMode)
      }

      // Auto-connect to saved network connections.
      // Gated behind both the user setting and a per-process flag so we only
      // run SMB/FTP/WebDAV handshakes once per cold start, and only after the
      // first frame has drawn (post-delay(500)). Previously this fired on every
      // MainActivity recreation (config change, process restart, etc.) and
      // re-handshaked every auto-connect entry, wasting battery and bandwidth
      // even if the user never opened the Network tab.
      // See issue 1.6 in the startup audit.
      LaunchedEffect(networkStreamingEnabled) {
        if (networkStreamingEnabled) {
          (application as? App)?.autoConnectNetworksOnce()
        }
      }

      MpvrxTheme(transitionState = themeTransitionState) {
        AppWallpaperHost {
          val musicSheet = rememberInAppMusicSheetState()
          // Reserve the system button area once for every destination and overlay.
          // Consuming it here lets nested Scaffolds/sheets avoid adding it twice.
          CompositionLocalProvider(LocalInAppMusicSheet provides musicSheet) {
            Surface(
              modifier =
                Modifier.fillMaxSize().windowInsetsPadding(
                  WindowInsets.tappableElement.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                ),
              color = Color.Transparent,
            ) {
              Navigator()
            }
          }
          // Above the browser and outside its inset padding: the music player fills the window.
          InAppMusicPlayerSheet(musicSheet)
          RemotePairingPrompt()
          if (showRendererBuildNotice) {
            val acknowledgeNotice = {
              rendererNoticePreferences.edit().putBoolean(NON_VULKAN_NOTICE_SHOWN, true).apply()
              showRendererBuildNotice = false
            }
            AlertDialog(
              onDismissRequest = acknowledgeNotice,
              title = { Text(getString(R.string.renderer_build_notice_title)) },
              text = {
                Text(
                  getString(
                    if (deviceSupportsVulkan) {
                      R.string.renderer_build_notice_supported_device
                    } else {
                      R.string.renderer_build_notice_unsupported_device
                    },
                  ),
                )
              },
              confirmButton = {
                TextButton(onClick = acknowledgeNotice) {
                  Text(getString(R.string.generic_ok))
                }
              },
            )
          }
        }
      }
    }
  }

  override fun attachBaseContext(newBase: android.content.Context?) {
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

  override fun onResume() {
    super.onResume()
    PermissionRecovery.requestRevoked(this, runtimePermissionLauncher)
    refreshLauncherIcon()
    // The browser is visible again; drop the frozen copy kept for in-player gestures.
    PlayerSheetTransitions.clearBrowserCache()
    // Interactive again without the player having taken over, so its expansion is void.
    PlayerSheetTransitions.abandonExpansion()
    mediaDiscoveryJob?.cancel()
    mediaDiscoveryJob =
      lifecycleScope.launch(Dispatchers.IO) {
        // Let the cached browser draw first. A second bounded pass catches extraction that was
        // still finishing when the user switched back; there is no continuous storage polling.
        delay(350L)
        app.gyrolet.mpvrx.utils.storage.UnindexedVideoDiscovery
          .refresh(applicationContext)
        delay(2_000L)
        app.gyrolet.mpvrx.utils.storage.UnindexedVideoDiscovery
          .refresh(applicationContext)
      }
  }

  override fun onPause() {
    mediaDiscoveryJob?.cancel()
    mediaDiscoveryJob = null
    // Still on screen here, so this is the last point where the browser layer can be frozen
    // for the player's swipe-down and predictive-back previews.
    PlayerSheetTransitions.captureBrowser()
    super.onPause()
  }

  override fun onStop() {
    super.onStop()
    // The fullscreen window now covers the browser; its source mini player can leave composition.
    PlayerSheetTransitions.releaseExpansionHold()
  }

  override fun onDestroy() {
    try {
      super.onDestroy()
    } catch (e: Exception) {
      Log.e("MainActivity", "Error during onDestroy", e)
    }
  }

  private fun resolveIsDarkMode(
    darkMode: DarkMode,
    isSystemInDarkTheme: Boolean,
  ): Boolean = darkMode == DarkMode.Dark || (darkMode == DarkMode.System && isSystemInDarkTheme)

  private fun isSystemInDarkThemeFromResources(): Boolean =
    (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

  private fun applyEdgeToEdge(isDarkMode: Boolean) {
    if (appliedEdgeToEdgeDarkMode == isDarkMode) return

    val synchronizedBarStyle =
      SystemBarStyle.auto(
        // Fully transparent so the wallpaper is visible behind the status/navigation bars.
        lightScrim = android.graphics.Color.TRANSPARENT,
        darkScrim = android.graphics.Color.TRANSPARENT,
      ) { isDarkMode }
    enableEdgeToEdge(
      statusBarStyle = synchronizedBarStyle,
      navigationBarStyle = synchronizedBarStyle,
    )
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      // In three-button navigation Android applies a contrast scrim behind the
      // system buttons. Gesture navigation remains transparent where supported.
      // Disabling enforcement unconditionally makes three-button controls hard
      // to see against arbitrary artwork, wallpapers and expressive surfaces.
      window.isNavigationBarContrastEnforced = true
    }
    // enableEdgeToEdge selects the supported cutout mode for this Android version.
    // Overriding it with SHORT_EDGES conflicts with Android 15's edge-to-edge policy.
    appliedEdgeToEdgeDarkMode = isDarkMode
  }

  private companion object {
    const val SYSTEM_BAR_THEME_SWITCH_PROGRESS = 0.55f
    const val TV_EXIT_BACK_WINDOW_MS = 2_000L

    // Per process: alias states only change through LauncherIconManager or the repair receiver.
    val launcherIconsReconciled =
      java.util.concurrent.atomic
        .AtomicBoolean(false)
  }

  /**
   * Repairing launcher aliases reads the state of every alias, one PackageManager binder call each,
   * so it runs once per process off the main thread instead of on every return to the browser.
   */
  private fun refreshLauncherIcon() {
    if (!launcherIconsReconciled.compareAndSet(false, true)) {
      app.gyrolet.mpvrx.ui.preferences.LauncherIconManager
        .refreshTaskIcon(this)
      return
    }
    lifecycleScope.launch {
      kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        runCatching {
          app.gyrolet.mpvrx.ui.preferences.LauncherIconManager
            .reconcile(applicationContext)
        }.onFailure { Log.w("LauncherIcon", "Unable to reconcile launcher aliases", it) }
      }
      app.gyrolet.mpvrx.ui.preferences.LauncherIconManager
        .refreshTaskIcon(this@MainActivity)
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    if (intent.getBooleanExtra("open_update_sheet", false)) {
      openUpdateSheet = true
      intent.removeExtra("open_update_sheet")
    }
  }

  /** Navigator that handles screen transitions and provides shared states. */
  @Composable
  fun Navigator() {
    val backstack = rememberNavBackStack(MainScreen)

    @Suppress("UNCHECKED_CAST")
    val typedBackstack = backstack as NavBackStack<Screen>

    val context = LocalContext.current
    val currentVersion = BuildConfig.VERSION_NAME.substringBefore('-')

    // Conditionally initialize update feature based on build config
    val updateViewModel: UpdateViewModel? =
      if (BuildConfig.ENABLE_UPDATE_FEATURE) {
        viewModel(context as ComponentActivity)
      } else {
        null
      }

    val fallbackUpdateState = remember { MutableStateFlow(UpdateUiState()) }
    val updateState by (updateViewModel?.uiState ?: fallbackUpdateState).collectAsState()
    if (updateViewModel != null) {
      val usesCiUpdates by updateViewModel.usesCiUpdates.collectAsState()
      LaunchedEffect(updateViewModel, usesCiUpdates) {
        if (usesCiUpdates) {
          this@MainActivity.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            updateViewModel.watchCiUpdates()
          }
        }
      }
    }
    LaunchedEffect(openUpdateSheet, updateViewModel) {
      if (openUpdateSheet && updateViewModel != null) {
        updateViewModel.showPendingUpdate()
        openUpdateSheet = false
      }
    }
    val liquidGlassEnabled by appearancePreferences.liquidGlassEnabled.collectAsState()
    val legacyNavigationBar by appearancePreferences.legacyNavigationBar.collectAsState()
    val connectedMiniPlayerNavigation by appearancePreferences.connectedMiniPlayerNavigation.collectAsState()
    val musicSheet = LocalInAppMusicSheet.current

    // Provide both LocalBackStack and the LazyList/Grid states to all screens
    CompositionLocalProvider(
      LocalBackStack provides typedBackstack,
      LocalRootBackStack provides typedBackstack,
    ) {
      val hasNavEntries = typedBackstack.isNotEmpty()

      LaunchedEffect(hasNavEntries) {
        if (!hasNavEntries) {
          typedBackstack.add(MainScreen)
        }
      }

      if (hasNavEntries) {
        val miniPlayerBackdrop = rememberLiquidGlassBackdrop()
        var browserRootLeft by remember { mutableStateOf(0f) }
        BoxWithConstraints(
          modifier =
            Modifier.fillMaxSize().onGloballyPositioned {
              browserRootLeft =
                it.positionInRoot().x
            },
        ) {
          val density = LocalDensity.current
          val layoutDirection = LocalLayoutDirection.current
          val safeInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
          val leftInset = with(density) { safeInsets.getLeft(density, layoutDirection).toDp() }
          val rightInset = with(density) { safeInsets.getRight(density, layoutDirection).toDp() }
          val isMainScreen = typedBackstack.lastOrNull() == MainScreen
          val isDualPane = isMainScreen && !legacyNavigationBar && NavigationBarState.isDualPaneLayout
          val isNavBarVisible = isMainScreen && NavigationBarState.isNavBarVisible
          val spacing = NavigationBarState.floatingBarSpacing
          val dockedPlayer =
            connectedMiniPlayerNavigation &&
              isNavBarVisible &&
              !legacyNavigationBar &&
              !isDualPane &&
              !DeviceFormFactor.isTelevision(context) &&
              NavigationBarState.isMiniPlayerVisible &&
              NavigationBarState.miniPlayerConnectionEnabled
          val reducedMotion = AppMotion.shouldReduceMotion()
          val dockFraction by animateFloatAsState(
            targetValue = if (dockedPlayer) 1f else 0f,
            animationSpec = if (reducedMotion) snap() else tween(320, easing = FastOutSlowInEasing),
            label = "mini_player_dock_placement",
          )
          val navigationStart =
            if (layoutDirection == LayoutDirection.Ltr) {
              NavigationBarState.navbarLeftOffset - leftInset
            } else {
              maxWidth - NavigationBarState.navbarLeftOffset - NavigationBarState.navbarWidth - rightInset
            }
          val dockLeft = NavigationBarState.navbarLeftOffset - with(density) { browserRootLeft.toDp() }
          val dockStart =
            if (layoutDirection == LayoutDirection.Ltr) {
              dockLeft
            } else {
              maxWidth - dockLeft - NavigationBarState.navbarWidth
            }
          val besideStartSpacing = (navigationStart + NavigationBarState.navbarWidth + spacing).coerceAtLeast(spacing)
          val besideNavigation =
            !dockedPlayer &&
              isNavBarVisible &&
              !legacyNavigationBar &&
              !isDualPane &&
              NavigationBarState.canPlaceMiniPlayerBesideNavigation(maxWidth - leftInset - rightInset) &&
              maxWidth - leftInset - rightInset - besideStartSpacing - spacing >= NavigationBarState.miniPlayerMinWidth
          SideEffect {
            NavigationBarState.isMiniPlayerBesideNavigation = besideNavigation
            NavigationBarState.isMiniPlayerDocked = dockedPlayer
            NavigationBarState.dockProgress = dockFraction
          }
          val miniPlayerShape = rememberMiniPlayerShape()

          CompositionLocalProvider(
            LocalNavigationBarHeight provides NavigationBarState.bottomOverlayClearance,
          ) {
            ScreenNavDisplay(
              modifier =
                Modifier
                  .fillMaxSize()
                  .coveredByInAppMusicSheet(musicSheet)
                  .playerSheetBackdrop()
                  .captureLiquidGlassBackdrop(miniPlayerBackdrop, liquidGlassEnabled),
              backStack = typedBackstack,
              opaqueFrom = app.gyrolet.mpvrx.ui.preferences.PreferencesScreen,
              tvSafeArea = true,
              bottomOverlayClearance = NavigationBarState.miniPlayerClearance,
              bottomOverlayExempt = setOf(MainScreen, RecentlyPlayedScreen),
              onBack = {
                if (typedBackstack.size <= 1 || !typedBackstack.popSafely()) {
                  this@MainActivity.finish()
                }
              },
            )
          }

          val playerHandoff =
            PlayerSheetTransitions.motion != null ||
              PlayerSheetTransitions.collapsedMediaId != null ||
              PlayerSheetTransitions.expandingMediaId != null
          val placementAnimation =
            if (reducedMotion || playerHandoff) {
              snap()
            } else {
              tween<Float>(
                durationMillis = 320,
                easing = FastOutSlowInEasing,
              )
            }
          val targetLift =
            when {
              NavigationBarState.isInSelectionMode -> NavigationBarState.selectionBarClearance - spacing
              isNavBarVisible && !besideNavigation && !isDualPane ->
                NavigationBarState.navigationBarClearance - spacing -
                  (spacing - NavigationBarState.connectedDockSpacing) * dockFraction
              else -> 0.dp
            }
          var lastLift by remember { mutableStateOf(targetLift) }
          SideEffect {
            if (targetLift > 0.dp) lastLift = targetLift
          }
          val liftFraction by animateFloatAsState(
            targetValue = if (targetLift > 0.dp) 1f else 0f,
            animationSpec = placementAnimation,
            label = "mini_player_bottom_clearance",
          )
          // Animate visibility changes, not heights that the navigation is already animating.
          val miniPlayerLift = (if (targetLift > 0.dp) targetLift else lastLift) * liftFraction
          // Follow the measured navigation edge directly, including its alignment animation.
          val startInset =
            if (isDualPane) {
              0.dp
            } else if (layoutDirection ==
              LayoutDirection.Ltr
            ) {
              leftInset
            } else {
              rightInset
            }
          val endInset =
            if (isDualPane) {
              0.dp
            } else if (layoutDirection == LayoutDirection.Ltr) {
              rightInset
            } else {
              leftInset
            }
          val standaloneStart = startInset + if (besideNavigation) besideStartSpacing else spacing
          val standaloneEnd = endInset + spacing
          val dockEnd = (maxWidth - dockStart - NavigationBarState.navbarWidth).coerceAtLeast(0.dp)
          val startSpacing = standaloneStart * (1f - dockFraction) + dockStart.coerceAtLeast(0.dp) * dockFraction
          val endSpacing = standaloneEnd * (1f - dockFraction) + dockEnd * dockFraction

          val miniPlayerModifier =
            if (DeviceFormFactor.isTelevision(context)) {
              // TV: a compact card in the bottom-end corner, inside the overscan-safe area and clear
              // of the side rail, instead of a full-width bar covering the rail's Settings item.
              Modifier
                .align(Alignment.BottomEnd)
                .padding(
                  start = TvSideNavigationDefaults.CollapsedWidth + spacing,
                  end = TvSafeArea.Horizontal,
                  bottom = TvSafeArea.Vertical,
                ).widthIn(max = 480.dp)
                .fillMaxWidth()
                .offset(y = -miniPlayerLift)
            } else {
              Modifier
                .align(if (isDualPane) Alignment.BottomEnd else Alignment.BottomStart)
                .fillMaxWidth(if (isDualPane) 0.6f else 1f)
                .windowInsetsPadding(
                  if (isDualPane) {
                    safeInsets.only(WindowInsetsSides.End + WindowInsetsSides.Bottom)
                  } else {
                    safeInsets.only(WindowInsetsSides.Bottom)
                  },
                ).padding(start = startSpacing, end = endSpacing, bottom = spacing)
                .offset(y = -miniPlayerLift)
            }

          Box(
            modifier =
              miniPlayerModifier
                .height(NavigationBarState.miniPlayerHeight)
                .playerSheetMiniPlacement(
                  miniPlayerShape,
                  androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerHigh
                    .copy(alpha = 0.96f),
                ),
          )
          ProvideLiquidGlassBackdrop(
            backdrop = NavigationBarState.dockBackdrop?.takeIf { dockFraction > 0f } ?: miniPlayerBackdrop,
            enabled = liquidGlassEnabled,
          ) {
            MiniPlayer(
              modifier = miniPlayerModifier.inAppMusicSheetMiniSource(musicSheet, miniPlayerShape),
            )
          }
          PlayerSheetTransitionOverlay(PlayerSheetDestination.MINI, Modifier.matchParentSize())
        }
      }

      if (BuildConfig.IS_PLAY_STORE_BUILD) {
        val onboardingCompleted by browserPreferences.onboardingCompleted.collectAsState()
        // Only show the welcome when setup finishes during this navigation session.
        var showWelcomeAfterSetup by rememberSaveable { mutableStateOf(!onboardingCompleted) }
        if (onboardingCompleted && showWelcomeAfterSetup && typedBackstack.lastOrNull() == MainScreen) {
          PlayStoreWelcomeDialog(onDismiss = { showWelcomeAfterSetup = false })
        }
      }

      // One call site preserves sheet state across loading, selection, errors and completion.
      if (BuildConfig.ENABLE_UPDATE_FEATURE && updateViewModel != null && updateState.visible) {
        UpdateSheet(
          state = updateState,
          currentVersion = currentVersion,
          onDismiss = updateViewModel::dismiss,
          onDownload = updateViewModel::downloadUpdate,
          onCancelDownload = updateViewModel::cancelDownload,
          onInstall = updateViewModel::installUpdate,
          onIgnore = updateViewModel::ignoreVersion,
          onRetryCheck = updateViewModel::retryCheck,
        )
      }
    }
  }
}
