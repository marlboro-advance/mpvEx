/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.ui.browser

import android.annotation.SuppressLint
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.gyrolet.mpvrx.R
import app.gyrolet.mpvrx.preferences.AppearancePreferences
import app.gyrolet.mpvrx.preferences.MediaServerPreferences
import app.gyrolet.mpvrx.preferences.MusicSourceProvider
import app.gyrolet.mpvrx.preferences.PlayerPreferences
import app.gyrolet.mpvrx.preferences.preference.collectAsState
import app.gyrolet.mpvrx.presentation.Screen
import app.gyrolet.mpvrx.presentation.components.ProvideLiquidGlassBackdrop
import app.gyrolet.mpvrx.ui.browser.fab.LocalFabTrailingInset
import app.gyrolet.mpvrx.ui.browser.folderlist.FolderListScreen
import app.gyrolet.mpvrx.ui.browser.music.MusicLibraryContent
import app.gyrolet.mpvrx.ui.browser.music.MusicLibraryViewModel
import app.gyrolet.mpvrx.ui.browser.music.MusicTab
import app.gyrolet.mpvrx.ui.browser.networkstreaming.NetworkStreamingScreen
import app.gyrolet.mpvrx.ui.icons.Icon
import app.gyrolet.mpvrx.ui.icons.Icons
import app.gyrolet.mpvrx.ui.liquidglass.drawShapeTint
import app.gyrolet.mpvrx.ui.liquidglass.liquidGlassEffects
import app.gyrolet.mpvrx.ui.liquidglass.rememberLiquidGlassSettings
import app.gyrolet.mpvrx.ui.player.BackAnimationStyle
import app.gyrolet.mpvrx.ui.player.controls.components.rememberTvInitialFocusRequester
import app.gyrolet.mpvrx.ui.player.controls.components.tvFocusHighlight
import app.gyrolet.mpvrx.ui.player.controls.components.tvInitialFocus
import app.gyrolet.mpvrx.ui.theme.AppMotion
import app.gyrolet.mpvrx.ui.theme.LocalAppBackgroundBackdrop
import app.gyrolet.mpvrx.ui.theme.wallpaperAwareBackgroundColor
import app.gyrolet.mpvrx.ui.tv.RegisterTvContentFocus
import app.gyrolet.mpvrx.ui.tv.TvEdgeToEdgeScreen
import app.gyrolet.mpvrx.ui.tv.TvFocusMemory
import app.gyrolet.mpvrx.ui.tv.TvSafeArea
import app.gyrolet.mpvrx.ui.tv.tryRequestFocus
import app.gyrolet.mpvrx.ui.utils.LocalBackStack
import app.gyrolet.mpvrx.ui.utils.NavigationPageRetention
import app.gyrolet.mpvrx.ui.utils.NavigationPager
import app.gyrolet.mpvrx.ui.utils.NavigationPredictiveBackHandler
import app.gyrolet.mpvrx.ui.utils.WindowBounds
import app.gyrolet.mpvrx.ui.utils.applyTabRevealMotion
import app.gyrolet.mpvrx.ui.utils.backDirection
import app.gyrolet.mpvrx.ui.utils.clipToDisplayCorners
import app.gyrolet.mpvrx.ui.utils.navigateTo
import app.gyrolet.mpvrx.ui.utils.navigationDurationMillis
import app.gyrolet.mpvrx.ui.utils.navigationTabAnimationSpec
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import org.koin.compose.koinInject
import kotlin.math.abs
import kotlin.math.roundToInt
import app.gyrolet.mpvrx.ui.utils.NavigationBackHandler as BackHandler

@Serializable
object MainScreen : Screen, TvEdgeToEdgeScreen {
  internal enum class MainTab {
    HOME,
    MUSIC,
    NETWORK,
    JELLYFIN,
    PROFILE,
  }

  /**
   * Update selection state and navigation bar visibility
   * This method should be called whenever selection changes
   */
  fun updateSelectionState(
    isInSelectionMode: Boolean,
    isOnlyVideosSelected: Boolean,
    selectionManager: Any?,
  ) {
    NavigationBarState.updateSelectionState(
      inSelectionMode = isInSelectionMode,
      onlyVideos = isOnlyVideosSelected,
    )
  }

  /**
   * Update permission state to control FAB visibility
   */
  fun updatePermissionState(isDenied: Boolean) {
    NavigationBarState.updatePermissionState(isDenied)
  }

  /**
   * Get current permission denied state
   */
  fun getPermissionDeniedState(): Boolean = NavigationBarState.isPermissionDenied

  /**
   * Update bottom navigation bar visibility based on floating bottom bar state
   */
  fun updateBottomBarVisibility(shouldShow: Boolean) {
    NavigationBarState.updateBottomBarVisibility(shouldShow)
  }

  @SuppressLint("ComposableNaming")
  @Composable
  override fun Content() {
    val backStack = LocalBackStack.current
    val appearancePreferences = koinInject<AppearancePreferences>()
    val playerPreferences = koinInject<PlayerPreferences>()
    val navStyle by playerPreferences.appBackStyle.collectAsState()
    val animSpeed by playerPreferences.animationSpeed.collectAsState()
    val duration = navigationDurationMillis(animSpeed)
    val reduceMotion = AppMotion.shouldReduceMotion()
    var persistentSelectedTab by rememberSaveable { mutableStateOf(MainTab.HOME) }
    val mediaServerPreferences = koinInject<MediaServerPreferences>()
    val musicSourceProvider by mediaServerPreferences.musicSourceProvider.collectAsState()
    val musicLibraryViewModel: MusicLibraryViewModel =
      androidx.lifecycle.viewmodel.compose
        .viewModel()
    val localMusicTabs by musicLibraryViewModel.visibleTabs.collectAsStateWithLifecycle()
    val showMusicTab by appearancePreferences.showMusicTab.collectAsState()
    val showProfileTab by appearancePreferences.showProfileTab.collectAsState()
    val showNetworkTab by appearancePreferences.showNetworkTab.collectAsState()
    val showJellyfinTab by appearancePreferences.showJellyfinTab.collectAsState()
    val liquidGlassEnabled by appearancePreferences.liquidGlassEnabled.collectAsState()
    val legacyNavigationBar by appearancePreferences.legacyNavigationBar.collectAsState()
    val progressiveNavigationBlur by appearancePreferences.progressiveNavigationBlur.collectAsState()
    val appBackgroundBackdrop = LocalAppBackgroundBackdrop.current
    val backdropBackgroundColor = MaterialTheme.colorScheme.background
    val liquidLayerBackdrop =
      rememberLayerBackdrop {
        // Previews or other hosts without a background capture still need an opaque source.
        if (appBackgroundBackdrop == null) drawRect(backdropBackgroundColor)
        drawContent()
      }
    // Transparent pages contain text without the wallpaper behind it. Composite the real
    // background before blur/refraction so the original sharp text cannot show through.
    val liquidNavigationBackdrop =
      if (appBackgroundBackdrop != null) {
        rememberCombinedBackdrop(appBackgroundBackdrop, liquidLayerBackdrop)
      } else {
        liquidLayerBackdrop
      }
    val hideNavigationBar = NavigationBarState.shouldHideNavigationBar
    val isPermissionDenied = NavigationBarState.isPermissionDenied
    val isDualPaneFolderSelected = NavigationBarState.isDualPaneFolderSelected
    val isMiniPlayerVisible = NavigationBarState.isMiniPlayerVisible

    val bottomNavigationOrder by appearancePreferences.bottomNavigationOrder.collectAsState()
    val visibleTabs =
      remember(showMusicTab, showProfileTab, showNetworkTab, showJellyfinTab, bottomNavigationOrder) {
        mainNavigationTabs(
          showMusic = showMusicTab,
          showProfile = showProfileTab,
          showNetwork = showNetworkTab,
          showJellyfin = showJellyfinTab,
          order = bottomNavigationOrder,
        )
      }
    val navigationTabs = visibleTabs.takeIf { it.size > 1 }.orEmpty()
    val isTelevision =
      app.gyrolet.mpvrx.utils.device.DeviceFormFactor.isTelevision(
        androidx.compose.ui.platform.LocalContext.current,
      )
    // The legacy bar spans the bottom edge, so it would ride on top of the keyboard while typing.
    // It leaves as soon as the keyboard starts to open and returns once it has fully closed.
    val density = LocalDensity.current
    val imeInsets = WindowInsets.ime
    val isImeOpen by remember(imeInsets, density) { derivedStateOf { imeInsets.getBottom(density) > 0 } }
    val showBottomNavigation =
      !isTelevision &&
        !hideNavigationBar &&
        navigationTabs.isNotEmpty() &&
        !isPermissionDenied &&
        !(legacyNavigationBar && isImeOpen)
    val showTvRail = isTelevision && visibleTabs.isNotEmpty() && !isPermissionDenied
    val tvRailFocusRequester =
      remember {
        androidx.compose.ui.focus
          .FocusRequester()
      }
    // TV: follows the settled tab page, so the rail and the screen host can send focus into it.
    val tvContentFocusRequester =
      remember {
        androidx.compose.ui.focus
          .FocusRequester()
      }
    var isTvRailFocused by remember { mutableStateOf(false) }
    var isTvScreenFocused by remember { mutableStateOf(false) }
    RegisterTvContentFocus(tvContentFocusRequester)
    // The exact card that was left when focus went to the rail, else the current tab's first item.
    val focusTvContent: () -> Boolean = {
      TvFocusMemory.restore(MainScreen) || tvContentFocusRequester.tryRequestFocus()
    }

    // Track whether the floating pill nav bar is on screen so the mini player can
    // sit at the very bottom when navigating to screens without it.
    DisposableEffect(Unit) {
      onDispose {
        NavigationBarState.isNavBarVisible = false
        NavigationBarState.isDualPaneLayout = false
        NavigationBarState.dockBackdrop = null
      }
    }
    SideEffect {
      NavigationBarState.isNavBarVisible = backStack.lastOrNull() == MainScreen && showBottomNavigation
      NavigationBarState.dockBackdrop = liquidLayerBackdrop
      NavigationBarState.navigationBarBottomSpacing =
        if (legacyNavigationBar) 0.dp else NavigationBarState.floatingBarSpacing
    }

    val coroutineScope = rememberCoroutineScope()

    val initialPageIndex =
      remember(visibleTabs) {
        visibleTabs.indexOf(persistentSelectedTab).coerceAtLeast(0)
      }

    // The page count and key provider must belong to the same tab snapshot. Reusing the old
    // PagerState while tabs are removed lets its key-index map request an already-removed page.
    val pagerState =
      key(visibleTabs) {
        rememberPagerState(
          initialPage = initialPageIndex,
          pageCount = { visibleTabs.size },
        )
      }
    var tabNavigationJob by remember { mutableStateOf<Job?>(null) }
    val tabContentAlpha = remember { Animatable(1f) }
    val tabBackPreview = remember { Animatable(0f) }
    val tabPagerBounds = remember { WindowBounds() }
    val view = LocalView.current
    var tabBackDirection by remember { mutableIntStateOf(1) }
    var tabJumpDirection by remember { mutableIntStateOf(1) }
    val readingDirection = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    var isDirectTabJumpInProgress by remember { mutableStateOf(false) }
    // The tab a navigation-bar tap is heading to, shown as selected before the pager gets there.
    var pendingTab by remember { mutableStateOf<MainTab?>(null) }

    // Tabs stay composed once they have been shown, so returning to one never rebuilds it.
    val pageRetention = remember(visibleTabs) { NavigationPageRetention() }
    // Neighbouring tabs are composed ahead of a swipe, but only while the user is idle: composing
    // them in the same frame as a swipe or tab change stalled it on slower devices. Startup waits
    // longer, because composing Music beside Home doubled first-frame work and started its library
    // scan and cover decoding while Home was being scrolled.
    var startupTabWarmupDone by rememberSaveable { mutableStateOf(false) }
    var composeNeighbourTabs by remember { mutableStateOf(false) }
    LaunchedEffect(pagerState, pageRetention, isTelevision) {
      if (isTelevision) return@LaunchedEffect
      if (!startupTabWarmupDone) {
        delay(ADJACENT_TAB_WARMUP_DELAY_MS)
        startupTabWarmupDone = true
      }
      snapshotFlow { pagerState.settledPage }.collectLatest { page ->
        val neighbours = listOf(page - 1, page + 1).mapNotNull { visibleTabs.getOrNull(it)?.name }
        delay(ADJACENT_TAB_IDLE_MS)
        while (!neighbours.all(pageRetention::isRetained)) {
          while (true) {
            tabNavigationJob?.join()
            snapshotFlow { pagerState.isScrollInProgress }.first { !it }
            val idleFor = android.os.SystemClock.uptimeMillis() - NavigationBarState.lastContentScrollUptimeMs
            if (idleFor >= ADJACENT_TAB_IDLE_MS && tabNavigationJob?.isActive != true) break
            delay((ADJACENT_TAB_IDLE_MS - idleFor).coerceAtLeast(1L))
          }
          composeNeighbourTabs = true
          try {
            // Composed tabs pin themselves; after that the pager window can shrink back. A tab
            // change clears the flag first, and the neighbours are then retried once idle again.
            snapshotFlow { !composeNeighbourTabs || neighbours.all(pageRetention::isRetained) }.first { it }
          } finally {
            composeNeighbourTabs = false
          }
        }
      }
    }

    LaunchedEffect(pagerState, visibleTabs) {
      tabNavigationJob?.cancelAndJoin()
      tabNavigationJob = null
      tabContentAlpha.snapTo(1f)
      isDirectTabJumpInProgress = false
      if (visibleTabs.isEmpty()) {
        persistentSelectedTab = MainTab.HOME
        return@LaunchedEffect
      }

      val restorePage = visibleTabs.indexOf(persistentSelectedTab).takeIf { it >= 0 } ?: 0
      val isRestorePageSettled =
        pagerState.settledPage == restorePage &&
          pagerState.currentPage == restorePage &&
          pagerState.currentPageOffsetFraction == 0f
      if (!isRestorePageSettled) {
        pagerState.scrollToPage(restorePage)
      }

      snapshotFlow { pagerState.settledPage }
        .collect { page ->
          visibleTabs.getOrNull(page)?.let { settledTab ->
            // Returning from a child route can recompose Music without switching main tabs.
            if (settledTab == MainTab.MUSIC && persistentSelectedTab != settledTab) {
              musicLibraryViewModel.setTab(localMusicTabs.firstOrNull() ?: MusicTab.SONGS)
            }
            persistentSelectedTab = settledTab
            if (settledTab != MainTab.HOME) {
              NavigationBarState.isDualPaneFolderSelected = false
            }
          }
        }
    }

    val targetPage = pagerState.targetPage.coerceIn(0, (visibleTabs.size - 1).coerceAtLeast(0))
    val selectedTab = visibleTabs.getOrNull(targetPage) ?: visibleTabs.firstOrNull() ?: MainTab.HOME
    // Navigation bars highlight a tapped tab at once; layout still follows the pager.
    val navigationSelectedTab = pendingTab?.takeIf { it in visibleTabs } ?: selectedTab

    val onTabSelected: (MainScreen.MainTab) -> Unit = { tab ->
      val targetIndex = visibleTabs.indexOf(tab)
      val isAlreadySettled =
        targetIndex >= 0 &&
          pagerState.settledPage == targetIndex &&
          !pagerState.isScrollInProgress &&
          pagerState.currentPageOffsetFraction == 0f
      if (isAlreadySettled) {
        // Tapping the shown tab again abandons a tab change that has not moved the pager yet.
        tabNavigationJob?.cancel()
      } else if (targetIndex >= 0) {
        pendingTab = tab
        // Only the destination is composed during the change; its neighbours wait until idle.
        composeNeighbourTabs = false
        // Bottom-nav taps are destination changes, not a request to visibly traverse every
        // intermediate tab. Keep the native pager animation for adjacent destinations, but
        // fade through long jumps so heavyweight Music/Network pages are never animated across.
        val previousJob = tabNavigationJob
        previousJob?.cancel()
        tabNavigationJob =
          coroutineScope.launch {
            try {
              previousJob?.join()

              val currentIndex = pagerState.currentPage.coerceIn(0, (visibleTabs.size - 1).coerceAtLeast(0))
              val isLongJump = abs(targetIndex - currentIndex) > 1

              tabContentAlpha.stop()
              tabContentAlpha.snapTo(1f)

              if (reduceMotion) {
                isDirectTabJumpInProgress = true
                try {
                  pagerState.scrollToPage(targetIndex)
                } finally {
                  tabContentAlpha.snapTo(1f)
                  isDirectTabJumpInProgress = false
                }
              } else if (!isLongJump) {
                pagerState.animateScrollToPage(
                  page = targetIndex,
                  animationSpec = navigationTabAnimationSpec(navStyle, animSpeed),
                )
              } else {
                isDirectTabJumpInProgress = true
                tabJumpDirection =
                  when {
                    tab == MainTab.HOME && tabBackPreview.value > 0f -> tabBackDirection
                    targetIndex > currentIndex -> -readingDirection
                    else -> readingDirection
                  }
                try {
                  if (pageRetention.isRetained(tab.name)) {
                    // Fade the current destination out first. The pager jump happens while
                    // content is hidden, then the already composed destination fades in.
                    tabContentAlpha.animateTo(
                      targetValue = 0f,
                      animationSpec =
                        tween(
                          durationMillis = navigationDurationMillis(animSpeed, 85),
                          easing = FastOutSlowInEasing,
                        ),
                    )
                  } else {
                    // A tab that was never composed is built during the jump. Fading out first
                    // only delayed that and then left a blank screen while it was built, so jump
                    // right after the frame that shows the new selection.
                    withFrameNanos { }
                    tabContentAlpha.snapTo(0f)
                  }
                  pagerState.scrollToPage(targetIndex)
                  tabJumpDirection = -tabJumpDirection
                  withFrameNanos { }
                  tabContentAlpha.animateTo(
                    targetValue = 1f,
                    animationSpec =
                      tween(
                        durationMillis = navigationDurationMillis(animSpeed, 145),
                        easing = FastOutSlowInEasing,
                      ),
                  )
                } finally {
                  tabContentAlpha.snapTo(1f)
                  isDirectTabJumpInProgress = false
                }
              }
            } finally {
              if (tabNavigationJob === coroutineContext.job) pendingTab = null
            }
          }
      }
    }

    val shouldReturnHome by remember(pagerState) {
      derivedStateOf {
        pagerState.settledPage != 0 || pagerState.currentPage != 0 || pagerState.isScrollInProgress
      }
    }

    fun settleTabBack() {
      coroutineScope.launch {
        tabBackPreview.animateTo(0f, spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow))
      }
    }
    // Register before page content: selection, search and nested navigation handle Back first.
    NavigationPredictiveBackHandler(
      enabled = backStack.lastOrNull() == MainScreen && shouldReturnHome,
      onProgress = { event ->
        if (!reduceMotion) {
          tabBackDirection = backDirection(event.swipeEdge, readingDirection)
          tabBackPreview.snapTo(event.progress)
        }
      },
      onCancel = { settleTabBack() },
      onBack = {
        settleTabBack()
        onTabSelected(MainTab.HOME)
      },
    )
    // TV: Back from page content first moves focus to the side rail (NuvioTV behaviour); once the
    // rail owns focus, Back falls through to the return-home handler above and then exits.
    BackHandler(enabled = showTvRail && backStack.lastOrNull() == MainScreen && !isTvRailFocused) {
      val _ = runCatching { tvRailFocusRequester.requestFocus() }
    }
    val onTvTabSelected: (MainTab) -> Unit = { tab ->
      onTabSelected(tab)
      val pendingJob = tabNavigationJob
      coroutineScope.launch {
        pendingJob?.join()
        // The new tab may still be loading. Retry briefly; if it never gets anything focusable,
        // or the user moves on first, focus simply stays where it is.
        repeat(TV_TAB_FOCUS_ATTEMPTS) {
          withFrameNanos { }
          if (!isTvRailFocused || tvContentFocusRequester.tryRequestFocus()) return@launch
          delay(TV_TAB_FOCUS_RETRY_MS)
        }
      }
    }
    // Focus must never be left on nothing: if a tab change took the focused item with it, move
    // into the tab that is now showing. Opening the screen is left to the screen host.
    LaunchedEffect(isTelevision, pagerState) {
      if (!isTelevision) return@LaunchedEffect
      snapshotFlow { pagerState.settledPage }
        .drop(1)
        .collect {
          withFrameNanos { }
          if (!isTvScreenFocused && !isTvRailFocused && backStack.lastOrNull() == MainScreen) {
            val _ = focusTvContent()
          }
        }
    }

    // Progressive blur still needs its Haze source when Liquid Glass captures a Kyant backdrop.
    val navigationBackdrop = rememberHazeState()

    val mainNavBar = @Composable { modifier: Modifier ->
      if (legacyNavigationBar) {
        LegacyMaterialNavigationBar(
          visibleTabs = navigationTabs,
          selectedTab = navigationSelectedTab,
          onTabSelected = onTabSelected,
          modifier = modifier,
        )
      } else {
        ExpressivePillNavigationBar(
          visibleTabs = navigationTabs,
          selectedTab = navigationSelectedTab,
          onTabSelected = onTabSelected,
          pagerState = pagerState,
          hazeBackdrop = navigationBackdrop,
          kyantBackdrop = liquidNavigationBackdrop,
          liquidGlassEnabled = liquidGlassEnabled,
          modifier = modifier,
        )
      }
    }

    val isDualPaneLayout =
      !legacyNavigationBar &&
        !isPermissionDenied &&
        isDualPaneFolderSelected &&
        selectedTab == MainTab.HOME
    SideEffect {
      NavigationBarState.isDualPaneLayout = backStack.lastOrNull() == MainScreen && isDualPaneLayout
    }
    val contentBottomPadding =
      when {
        // Lists still scroll to the screen edge, but their last row rests above the overscan
        // margin, the selection bar and the mini player card.
        isTelevision -> TvSafeArea.Vertical + NavigationBarState.bottomOverlayClearance
        isDualPaneLayout -> NavigationBarState.bottomBarClearance
        else -> NavigationBarState.bottomOverlayClearance
      }
    // TV: reserve the rail on the start edge, but avoid wasting a full overscan gutter on
    // the trailing edge. TV lists reserve their own clearance for scaled focus highlights.
    val tvTrailingPadding = 12.dp
    val fabTrailingInset = if (isTelevision) TvSafeArea.Horizontal - tvTrailingPadding else 0.dp
    val tvContentPadding =
      if (isTelevision) {
        PaddingValues(
          start = if (showTvRail) TvSideNavigationDefaults.CollapsedWidth else TvSafeArea.Horizontal,
          top = TvSafeArea.Vertical,
          end = tvTrailingPadding,
        )
      } else {
        PaddingValues(0.dp)
      }
    val context = androidx.compose.ui.platform.LocalContext.current
    val jellyfinViewModel: app.gyrolet.mpvrx.ui.browser.jellyfin.JellyfinViewModel =
      androidx.lifecycle.viewmodel.compose.viewModel(
        factory =
          app.gyrolet.mpvrx.ui.browser.jellyfin.JellyfinViewModel.factory(
            context.applicationContext as android.app.Application,
          ),
      )
    val navidromeViewModel: app.gyrolet.mpvrx.ui.browser.navidrome.NavidromeViewModel =
      androidx.lifecycle.viewmodel.compose.viewModel(
        factory =
          app.gyrolet.mpvrx.ui.browser.navidrome.NavidromeViewModel.factory(
            context.applicationContext as android.app.Application,
          ),
      )
    // Scaffold with bottom navigation bar
    Scaffold(
      modifier = Modifier.fillMaxSize(),
      containerColor = wallpaperAwareBackgroundColor(),
    ) { paddingValues ->
      Box(
        modifier =
          Modifier
            .fillMaxSize()
            .onFocusChanged { isTvScreenFocused = it.hasFocus },
      ) {
        if (visibleTabs.isEmpty()) {
          Box(
            modifier =
              Modifier
                .fillMaxSize()
                .padding(tvContentPadding)
                .then(if (liquidGlassEnabled) Modifier.layerBackdrop(liquidLayerBackdrop) else Modifier)
                .then(
                  if (!legacyNavigationBar && (!liquidGlassEnabled || progressiveNavigationBlur)) {
                    Modifier.hazeSource(navigationBackdrop)
                  } else {
                    Modifier
                  },
                ),
          ) {
            CompositionLocalProvider(
              LocalNavigationBarHeight provides contentBottomPadding,
              LocalFabTrailingInset provides fabTrailingInset,
              LocalMainNavigationBar provides mainNavBar,
              LocalIsMainTabPage provides true,
            ) {
              FolderListScreen.Content()
            }
          }
        } else {
          CompositionLocalProvider(
            LocalNavigationBarHeight provides contentBottomPadding,
            LocalFabTrailingInset provides fabTrailingInset,
            LocalMainNavigationBar provides mainNavBar,
            LocalIsMainTabPage provides true,
          ) {
            NavigationPager(
              state = pagerState,
              modifier =
                Modifier
                  .fillMaxSize()
                  .padding(tvContentPadding)
                  .clipToBounds()
                  .onGloballyPositioned { tabPagerBounds.rect = it.boundsInWindow() }
                  .graphicsLayer {
                    alpha = tabContentAlpha.value
                    val backPreview = tabBackPreview.value
                    if (!reduceMotion) {
                      if (navStyle == BackAnimationStyle.Peek) {
                        if (backPreview > 0f) {
                          applyTabRevealMotion(backPreview, tabBackDirection)
                          clipToDisplayCorners(view, tabPagerBounds.rect)
                        } else if (alpha < 1f) {
                          applyTabRevealMotion(1f - alpha, tabJumpDirection)
                        }
                      } else if (backPreview > 0f) {
                        val scale = 1f - 0.08f * backPreview
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = TransformOrigin(if (tabBackDirection > 0) 0.9f else 0.1f, 0.5f)
                        shape = RoundedCornerShape(24.dp.toPx() * backPreview)
                        clip = true
                      }
                    }
                  }.nestedScroll(NavigationBarState.navScrollConnection)
                  .then(if (liquidGlassEnabled) Modifier.layerBackdrop(liquidLayerBackdrop) else Modifier)
                  .then(
                    if (!legacyNavigationBar && (!liquidGlassEnabled || progressiveNavigationBlur)) {
                      Modifier.hazeSource(navigationBackdrop)
                    } else {
                      Modifier
                    },
                  ),
              key = { page -> visibleTabs.getOrNull(page)?.name ?: "removed-tab-$page" },
              beyondViewportPageCount = if (composeNeighbourTabs) 1 else 0,
              userScrollEnabled = !isTelevision && !isPermissionDenied && !isDirectTabJumpInProgress,
              isMainNavigation = true,
              activePageFocusRequester = tvContentFocusRequester.takeIf { isTelevision },
              retention = pageRetention,
            ) { page ->
              val tab = visibleTabs.getOrNull(page) ?: return@NavigationPager
              when (tab) {
                MainTab.HOME -> FolderListScreen.Content()
                MainTab.MUSIC -> {
                  if (musicSourceProvider == MusicSourceProvider.JELLYFIN) {
                    val jellyfinUiState by jellyfinViewModel.uiState.collectAsStateWithLifecycle()
                    if (jellyfinUiState.activeServer == null) {
                      Box(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        contentAlignment = Alignment.Center,
                      ) {
                        androidx.compose.material3.Card(
                          shape = MaterialTheme.shapes.extraLarge,
                          colors =
                            androidx.compose.material3.CardDefaults.cardColors(
                              containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            ),
                        ) {
                          Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                          ) {
                            androidx.compose.material3.Icon(
                              painter = painterResource(R.drawable.ic_jellyfin),
                              contentDescription = null,
                              modifier = Modifier.size(56.dp),
                              tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                              text = stringResource(R.string.music_source_jellyfin),
                              style = MaterialTheme.typography.titleLarge,
                              fontWeight = FontWeight.Bold,
                            )
                            Text(
                              text = stringResource(R.string.pref_jellyfin_no_server),
                              style = MaterialTheme.typography.bodyMedium,
                              color = MaterialTheme.colorScheme.onSurfaceVariant,
                              textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            )
                            androidx.compose.material3.FilledTonalButton(
                              onClick = {
                                backStack.navigateTo(app.gyrolet.mpvrx.ui.preferences.MediaServersPreferencesScreen)
                              },
                            ) {
                              Text(stringResource(R.string.generic_configure))
                            }
                            androidx.compose.material3.TextButton(
                              onClick = {
                                mediaServerPreferences.musicSourceProvider.set(MusicSourceProvider.LOCAL)
                              },
                            ) {
                              Text(stringResource(R.string.music_source_local))
                            }
                          }
                        }
                      }
                    } else if (!jellyfinUiState.isLoading &&
                      !jellyfinUiState.hasMusicLibrary &&
                      jellyfinUiState.libraries.isNotEmpty()
                    ) {
                      Box(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        contentAlignment = Alignment.Center,
                      ) {
                        androidx.compose.material3.Card(
                          shape = MaterialTheme.shapes.extraLarge,
                          colors =
                            androidx.compose.material3.CardDefaults.cardColors(
                              containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            ),
                        ) {
                          Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                          ) {
                            androidx.compose.material3.Icon(
                              painter = painterResource(R.drawable.ic_jellyfin),
                              contentDescription = null,
                              modifier = Modifier.size(56.dp),
                              tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                              text = stringResource(R.string.music_source_jellyfin),
                              style = MaterialTheme.typography.titleLarge,
                              fontWeight = FontWeight.Bold,
                            )
                            Text(
                              text = stringResource(R.string.jellyfin_no_music_library),
                              style = MaterialTheme.typography.bodyMedium,
                              color = MaterialTheme.colorScheme.onSurfaceVariant,
                              textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            )
                            androidx.compose.material3.FilledTonalButton(
                              onClick = {
                                mediaServerPreferences.musicSourceProvider.set(MusicSourceProvider.LOCAL)
                              },
                            ) {
                              Text(stringResource(R.string.music_source_local))
                            }
                            androidx.compose.material3.TextButton(
                              onClick = {
                                backStack.navigateTo(app.gyrolet.mpvrx.ui.preferences.MediaServersPreferencesScreen)
                              },
                            ) {
                              Text(stringResource(R.string.generic_configure))
                            }
                          }
                        }
                      }
                    } else {
                      LaunchedEffect(jellyfinUiState.libraries) {
                        jellyfinViewModel.ensureMusicDataLoaded()
                      }
                      app.gyrolet.mpvrx.ui.browser.jellyfin.JellyfinContent(
                        viewModel = jellyfinViewModel,
                        isMusicOnlyMode = true,
                      )
                    }
                  } else if (musicSourceProvider == MusicSourceProvider.NAVIDROME) {
                    val navidromeUiState by navidromeViewModel.uiState.collectAsStateWithLifecycle()
                    if (navidromeUiState.activeServer == null) {
                      Box(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        contentAlignment = Alignment.Center,
                      ) {
                        androidx.compose.material3.Card(
                          shape = MaterialTheme.shapes.extraLarge,
                          colors =
                            androidx.compose.material3.CardDefaults.cardColors(
                              containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            ),
                        ) {
                          Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                          ) {
                            androidx.compose.material3.Icon(
                              painter = painterResource(R.drawable.ic_navidrome),
                              contentDescription = null,
                              modifier = Modifier.size(56.dp),
                              tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                              text = stringResource(R.string.music_source_navidrome),
                              style = MaterialTheme.typography.titleLarge,
                              fontWeight = FontWeight.Bold,
                            )
                            Text(
                              text = stringResource(R.string.pref_navidrome_no_server),
                              style = MaterialTheme.typography.bodyMedium,
                              color = MaterialTheme.colorScheme.onSurfaceVariant,
                              textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            )
                            androidx.compose.material3.FilledTonalButton(
                              onClick = {
                                backStack.navigateTo(app.gyrolet.mpvrx.ui.preferences.MediaServersPreferencesScreen)
                              },
                            ) {
                              Text(stringResource(R.string.generic_configure))
                            }
                            androidx.compose.material3.TextButton(
                              onClick = {
                                mediaServerPreferences.musicSourceProvider.set(MusicSourceProvider.LOCAL)
                              },
                            ) {
                              Text(stringResource(R.string.music_source_local))
                            }
                          }
                        }
                      }
                    } else {
                      app.gyrolet.mpvrx.ui.browser.navidrome.NavidromeContent(
                        viewModel = navidromeViewModel,
                        isMusicOnlyMode = true,
                      )
                    }
                  } else if (musicSourceProvider == MusicSourceProvider.AUDIOBOOKS) {
                    app.gyrolet.mpvrx.ui.browser.audiobooks.AudiobookLibraryContent(
                      isMusicTabMode = true,
                    )
                  } else {
                    MusicLibraryContent(
                      musicViewModel = musicLibraryViewModel,
                      jellyfinViewModel = jellyfinViewModel,
                      navidromeViewModel = navidromeViewModel,
                    )
                  }
                }
                MainTab.NETWORK -> NetworkStreamingScreen.Content()
                MainTab.JELLYFIN ->
                  app.gyrolet.mpvrx.ui.browser.jellyfin
                    .JellyfinContent(viewModel = jellyfinViewModel)
                MainTab.PROFILE ->
                  app.gyrolet.mpvrx.ui.browser.profile.ProfileScreen
                    .Content()
              }
            }
          }
        }

        if (showTvRail) {
          TvSideNavigation(
            tabs = visibleTabs,
            selectedTab = navigationSelectedTab,
            onTabSelected = onTvTabSelected,
            onOpenSettings = { backStack.navigateTo(app.gyrolet.mpvrx.ui.preferences.PreferencesScreen) },
            selectedItemFocusRequester = tvRailFocusRequester,
            onRailFocusChanged = { isTvRailFocused = it },
            onFocusContent = focusTvContent,
            modifier = Modifier.align(Alignment.CenterStart),
          )
        }

        // Animated bottom navigation bar with slide animations
        ProvideLiquidGlassBackdrop(
          backdrop = liquidLayerBackdrop,
          enabled = liquidGlassEnabled,
        ) {
          AnimatedVisibility(
            visible = showBottomNavigation,
            enter =
              slideInVertically(
                animationSpec = tween(duration, easing = FastOutSlowInEasing),
                initialOffsetY = { fullHeight -> fullHeight / 2 },
              ) + fadeIn(tween((duration * 0.82f).roundToInt())),
            exit =
              slideOutVertically(
                animationSpec = tween((duration * 0.78f).roundToInt(), easing = FastOutSlowInEasing),
                targetOffsetY = { fullHeight -> fullHeight / 2 },
              ) + fadeOut(tween((duration * 0.62f).roundToInt())),
            modifier =
              Modifier
                .fillMaxWidth()
                .align(Alignment.BottomStart),
          ) {
            Box(Modifier.fillMaxWidth()) {
              Box(Modifier.matchParentSize()) {
                // Haze only runs while its navigation surface is visible.
                if (progressiveNavigationBlur && !legacyNavigationBar) {
                  ProgressiveNavigationBackdrop(
                    state = navigationBackdrop,
                    modifier =
                      Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(if (isDualPaneFolderSelected && selectedTab == MainTab.HOME) 0.4f else 1f)
                        .align(Alignment.BottomStart),
                  )
                }
              }
              BoxWithConstraints(
                modifier =
                  Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(
                      if (legacyNavigationBar) {
                        WindowInsets(0)
                      } else {
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
                      },
                    ).padding(
                      top = 24.dp,
                      bottom = if (legacyNavigationBar) 0.dp else NavigationBarState.floatingBarSpacing,
                    ),
              ) {
                if (legacyNavigationBar) {
                  LegacyMaterialNavigationBar(
                    visibleTabs = navigationTabs,
                    selectedTab = navigationSelectedTab,
                    onTabSelected = onTabSelected,
                    modifier = Modifier.fillMaxWidth(),
                  )
                } else {
                  val horizontalMargin by animateDpAsState(
                    targetValue =
                      if (NavigationBarState.isMiniPlayerDocked) {
                        NavigationBarState.floatingBarSpacing
                      } else {
                        NavigationBarState.navigationPillMaxMargin - 30.dp * NavigationBarState.navLabelVisibility
                      },
                    animationSpec = tween(300, easing = NavigationBarEasing),
                    label = "navigation_margin",
                  )
                  val centerFraction =
                    animateFloatAsState(
                      targetValue =
                        when {
                          isDualPaneFolderSelected && selectedTab == MainTab.HOME -> 0.2f
                          NavigationBarState.isMiniPlayerDocked -> 0.5f
                          isMiniPlayerVisible && NavigationBarState.canPlaceMiniPlayerBesideNavigation(maxWidth) -> 0f
                          else -> 0.5f
                        },
                      animationSpec = tween(duration, easing = FastOutSlowInEasing),
                      label = "pill_alignment",
                    )

                  val navModifier =
                    Modifier
                      .layout { measurable, constraints ->
                        val margin = horizontalMargin.roundToPx()
                        val paneWidth =
                          if (isDualPaneFolderSelected && selectedTab == MainTab.HOME) {
                            (constraints.maxWidth * 0.4f).roundToInt()
                          } else {
                            constraints.maxWidth
                          }
                        val availableWidth = (paneWidth - margin * 2).coerceAtLeast(0)
                        val maxNuvioWidth = minOf(NavigationBarState.navigationPillMaxWidth.roundToPx(), availableWidth)
                        val placeable =
                          measurable.measure(
                            constraints.copy(minWidth = 0, maxWidth = maxNuvioWidth),
                          )
                        layout(constraints.maxWidth, placeable.height) {
                          val desired =
                            (constraints.maxWidth * centerFraction.value - placeable.width / 2f)
                              .roundToInt()
                          val maxStart = (paneWidth - margin - placeable.width).coerceAtLeast(margin)
                          val start = desired.coerceIn(margin, maxStart)
                          placeable.placeRelative(start, 0)
                        }
                      }

                  ExpressivePillNavigationBar(
                    visibleTabs = navigationTabs,
                    selectedTab = navigationSelectedTab,
                    onTabSelected = onTabSelected,
                    pagerState = pagerState,
                    hazeBackdrop = navigationBackdrop,
                    kyantBackdrop = liquidNavigationBackdrop,
                    liquidGlassEnabled = liquidGlassEnabled,
                    modifier = navModifier,
                  )
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ProgressiveNavigationBackdrop(
  state: HazeState,
  modifier: Modifier = Modifier,
) {
  val surfaceColor = MaterialTheme.colorScheme.surface
  BoxWithConstraints(modifier = modifier) {
    val heightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
    val blurStyle =
      remember(surfaceColor, heightPx) {
        HazeBlurStyle {
          blurRadius(28.dp)
          noiseFactor(0f)
          backgroundColor(surfaceColor)
          colorEffects(listOf(HazeColorEffect.tint(surfaceColor.copy(alpha = 0.16f))))
          fallbackColorEffect(HazeColorEffect.tint(surfaceColor.copy(alpha = 0.85f)))
          progressive(HazeProgressive.verticalGradient(endY = heightPx * 0.75f))
          mask(
            Brush.verticalGradient(
              0f to Color.Transparent,
              0.5f to Color.Black,
              1f to Color.Black,
            ),
          )
        }
      }
    Box(Modifier.fillMaxSize().hazeBlur(input = HazeInput.Sources(state), style = blurStyle))
  }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ExpressivePillNavigationBar(
  visibleTabs: List<MainScreen.MainTab>,
  selectedTab: MainScreen.MainTab,
  onTabSelected: (MainScreen.MainTab) -> Unit,
  modifier: Modifier = Modifier,
  pagerState: PagerState? = null,
  hazeBackdrop: HazeState? = null,
  kyantBackdrop: Backdrop? = null,
  liquidGlassEnabled: Boolean = false,
) {
  if (visibleTabs.isEmpty()) return

  val glassSettings = rememberLiquidGlassSettings()
  val initialFocusRequester = rememberTvInitialFocusRequester(visibleTabs.isNotEmpty())
  val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
  val selectedIndex =
    pagerState?.targetPage?.takeIf { it in visibleTabs.indices }
      ?: visibleTabs.indexOf(selectedTab).coerceAtLeast(0)
  val labels = visibleTabs.map { tab -> mainNavigationLabel(tab) }

  fun visualIndex(index: Int) = if (isRtl) visibleTabs.lastIndex - index else index
  val motion = remember(visibleTabs, isRtl) { NavigationJellyMotion(visualIndex(selectedIndex), visibleTabs.size) }
  val reducedMotion = AppMotion.shouldReduceMotion()
  val density = LocalDensity.current
  val currentSelectedTab by rememberUpdatedState(selectedTab)
  val currentOnTabSelected by rememberUpdatedState(onTabSelected)
  val appearancePreferences = koinInject<AppearancePreferences>()
  val navigationHaptics =
    app.gyrolet.mpvrx.ui.utils
      .rememberAppHaptics()
  val glowEnabled by appearancePreferences.navigationBarGlow.collectAsState()
  val glowStrength by animateFloatAsState(
    targetValue = if (glowEnabled) 1f else 0f,
    animationSpec = if (reducedMotion) snap() else tween(420, easing = NavigationBarEasing),
    label = "navigation_glow",
  )
  val compactIcons = androidx.compose.ui.platform.LocalConfiguration.current.smallestScreenWidthDp >= 600
  val iconSize = if (compactIcons) 24.dp else MainNavigationIconSize
  val labelStyle = if (compactIcons) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium
  val activeLabelStyle =
    if (compactIcons) MaterialTheme.typography.labelSmallEmphasized else MaterialTheme.typography.labelMediumEmphasized
  val labelLineCount = if (density.fontScale > 1f) 2 else 1
  val labelHeight = with(density) { labelStyle.lineHeight.toDp() } * labelLineCount
  val labelFraction by animateFloatAsState(
    targetValue = NavigationBarState.navLabelVisibility,
    animationSpec = if (reducedMotion) snap() else tween(300, easing = NavigationBarEasing),
    label = "navigation_labels",
  )
  val dockProgress = NavigationBarState.dockProgress
  // Labels animate on every scroll reversal, so their fraction is read while measuring and drawing.
  // The shape needs it only part way through docking, which keeps scrolling from recomposing the bar.
  val navigationShape =
    remember(labelHeight) {
      derivedStateOf {
        val dock = NavigationBarState.dockProgress
        if (dock <= 0f) {
          CircleShape
        } else {
          val standaloneCorner = (48.dp + labelHeight * labelFraction) / 2f
          val joiningCorner = standaloneCorner * (1f - dock) + NavigationBarState.connectedDockCorner * dock
          val outsideCorner = standaloneCorner * (1f - dock) + 20.dp * dock
          RoundedCornerShape(
            topStart = joiningCorner,
            topEnd = joiningCorner,
            bottomEnd = outsideCorner,
            bottomStart = outsideCorner,
          )
        }
      }
    }.value
  LaunchedEffect(selectedTab) { NavigationBarState.expandNavLabels() }
  LaunchedEffect(selectedIndex, motion, reducedMotion) {
    if (reducedMotion) motion.snapTo(visualIndex(selectedIndex)) else motion.select(visualIndex(selectedIndex))
  }
  LaunchedEffect(motion.running, reducedMotion) {
    if (!motion.running || reducedMotion) return@LaunchedEffect
    var previousFrame = withFrameNanos { it }
    while (motion.running) {
      withFrameNanos { now ->
        motion.advance((now - previousFrame) / 1_000_000_000.0)
        previousFrame = now
      }
    }
  }

  val surfaceColor = MaterialTheme.colorScheme.surfaceContainerHigh
  val accentColor = MaterialTheme.colorScheme.primary
  val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
  val selectedSurface = MaterialTheme.colorScheme.secondaryContainer
  val selectedContent = MaterialTheme.colorScheme.onSecondaryContainer

  val tabRow: @Composable (Boolean) -> Unit = { active ->
    Row(
      modifier = Modifier.fillMaxSize().padding(4.dp).clearAndSetSemantics {},
      verticalAlignment = Alignment.CenterVertically,
    ) {
      visibleTabs.forEachIndexed { index, tab ->
        key(tab) {
          val label = labels[index]
          val contentColor = if (active) selectedContent else mutedColor

          Box(
            modifier =
              Modifier
                .weight(1f)
                .fillMaxHeight()
                .graphicsLayer {
                  val contentScale = if (active) motion.frame.contentScale else 1f
                  scaleX = contentScale
                  scaleY = contentScale
                },
            contentAlignment = Alignment.Center,
          ) {
            Column(
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.Center,
            ) {
              Box(Modifier.size(iconSize).graphicsLayer { translationY = 2.dp.toPx() * labelFraction }) {
                MainTabIcon(tab, contentColor, null, iconSize)
              }
              Box(
                Modifier.animatedHeight { labelHeight * labelFraction }.fillMaxWidth().clipToBounds().graphicsLayer {
                  alpha =
                    labelFraction
                },
              ) {
                Text(
                  text = label,
                  style = if (active) activeLabelStyle else labelStyle,
                  color = contentColor,
                  maxLines = labelLineCount,
                  softWrap = true,
                  overflow = TextOverflow.Ellipsis,
                  textAlign = TextAlign.Center,
                  modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                )
              }
            }
          }
        }
      }
    }
  }

  val baseModifier =
    modifier
      .widthIn(max = NavigationBarState.navigationPillMaxWidth)
      .fillMaxWidth()
      .animatedHeight { 48.dp + labelHeight * labelFraction }
      .onSizeChanged { motion.resize(it.width / density.density, it.height / density.density) }
      .onGloballyPositioned { coordinates ->
        // The outer layout fills the screen; measure the real pill for mini-player clearance.
        NavigationBarState.navbarWidth = with(density) { coordinates.size.width.toDp() }
        NavigationBarState.navigationPillHeight = with(density) { coordinates.size.height.toDp() }
        NavigationBarState.navbarLeftOffset = with(density) { coordinates.positionInRoot().x.toDp() }
      }.then(
        if (reducedMotion) {
          Modifier
        } else {
          Modifier.pointerInput(motion, density, isRtl, navigationHaptics) {
            awaitEachGesture {
              val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
              motion.begin(down.position.x / density.density, down.position.y / density.density)
              var claimed = false
              var finished = false
              try {
                while (true) {
                  val event = awaitPointerEvent(PointerEventPass.Initial)
                  if (!motion.dragging) {
                    finished = true
                    break
                  }
                  val change = event.changes.firstOrNull { it.id == down.id } ?: break
                  if (event.changes.count { it.pressed } > 1) break
                  val delta = change.position - down.position
                  if (maxOf(kotlin.math.abs(delta.x), kotlin.math.abs(delta.y)) >
                    viewConfiguration.touchSlop
                  ) {
                    claimed = true
                  }
                  if (claimed) change.consume()
                  awaitPointerEvent(PointerEventPass.Main)
                  if (!motion.dragging) {
                    finished = true
                    break
                  }
                  if (change.isConsumed && !claimed) break
                  motion.drag(delta.x / density.density, delta.y / density.density)
                  if (!change.pressed) {
                    val target = motion.finish()
                    finished = true
                    val targetTab = visibleTabs[if (isRtl) visibleTabs.lastIndex - target else target]
                    if (targetTab != currentSelectedTab) navigationHaptics.selection(true)
                    currentOnTabSelected(targetTab)
                    change.consume()
                    break
                  }
                }
              } finally {
                if (!finished) {
                  val restoreIndex = visualIndex(visibleTabs.indexOf(currentSelectedTab).coerceAtLeast(0))
                  if (reducedMotion) motion.snapTo(restoreIndex) else motion.select(restoreIndex)
                }
              }
            }
          }
        },
      )

  val renderLiquidGlass = liquidGlassEnabled && kyantBackdrop != null
  val pixelsPerDp = density.density
  val navigationMotionLayer: GraphicsLayerScope.() -> Unit = {
    val frame = motion.frame
    val scale = frame.trackScale
    val stretch = frame.trackScaleX
    val origin = frame.originX * pixelsPerDp
    transformOrigin = TransformOrigin.Center
    scaleX = scale * stretch
    scaleY = scale
    translationX = scale * (stretch * frame.panelOffset * pixelsPerDp + (1f - stretch) * (origin - size.width / 2f))
    translationY = scale * frame.trackOffsetY * pixelsPerDp
  }
  val navigationMotionModifier = Modifier.graphicsLayer(block = navigationMotionLayer)

  Box(baseModifier) {
    Box(
      Modifier.matchParentSize().then(if (renderLiquidGlass) Modifier else navigationMotionModifier),
    ) {
      if (renderLiquidGlass) {
        Box(
          modifier =
            Modifier
              .matchParentSize()
              .drawBackdrop(
                backdrop = checkNotNull(kyantBackdrop),
                shape = { navigationShape },
                effects = {
                  liquidGlassEffects(
                    glassSettings,
                    8.dp.toPx(),
                    24.dp.toPx(),
                    24.dp.toPx(),
                    vibrant = true,
                  )
                },
                layerBlock = navigationMotionLayer,
                highlight = {
                  glassSettings.highlight(Highlight.Ambient.copy(alpha = 0.58f * glowStrength * (1f - dockProgress)))
                },
                shadow = {
                  Shadow(
                    radius = 8.dp,
                    color = Color.Black.copy(alpha = 0.14f * glowStrength * (1f - dockProgress)),
                  )
                },
                onDrawSurface = {
                  drawShapeTint(navigationShape, glassSettings.surfaceColor(surfaceColor.copy(alpha = 0.34f)))
                },
              ).navigationGlassRim(
                glowStrength * glassSettings.highlightStrength.coerceAtMost(1f),
                navigationShape,
                dockProgress,
              ).drawWithContent {
                drawContent()
                drawNavigationJellyGlow(motion.frame, accentColor.copy(alpha = glowStrength))
              },
        )
      } else {
        Box(
          modifier =
            Modifier
              .matchParentSize()
              .clip(navigationShape)
              .drawWithContent {
                drawContent()
                drawNavigationJellyGlow(motion.frame, accentColor.copy(alpha = glowStrength))
              },
        ) {
          NavigationGlassSurface(
            hazeBackdrop,
            surfaceColor,
            glowStrength,
            Modifier.matchParentSize(),
            navigationShape,
            dockProgress,
          )
        }
      }
      Box(Modifier.matchParentSize().then(if (renderLiquidGlass) navigationMotionModifier else Modifier)) {
        Box(
          Modifier.matchParentSize().drawWithContent {
            clipPath(navigationJellyPath(motion.frame, visibleTabs.size), ClipOp.Difference) {
              this@drawWithContent.drawContent()
            }
          },
        ) { tabRow(false) }
        Box(
          Modifier.matchParentSize().drawWithContent {
            val pillPath = navigationJellyPath(motion.frame, visibleTabs.size)
            drawPath(pillPath, selectedSurface)
            clipPath(pillPath) {
              drawNavigationJellyGlow(motion.frame, accentColor.copy(alpha = glowStrength))
              this@drawWithContent.drawContent()
            }
          },
        ) { tabRow(true) }
        Row(Modifier.matchParentSize().padding(horizontal = 4.dp).selectableGroup()) {
          visibleTabs.forEachIndexed { index, tab ->
            Box(
              Modifier
                .weight(1f)
                .fillMaxHeight()
                .then(if (tab == selectedTab) Modifier.tvInitialFocus(initialFocusRequester) else Modifier)
                .tvFocusHighlight(CircleShape, focusedScale = 1.04f)
                .clip(CircleShape)
                .selectable(
                  selected = tab == selectedTab,
                  role = Role.Tab,
                  interactionSource = remember { MutableInteractionSource() },
                  indication = null,
                ) {
                  if (tab != selectedTab) navigationHaptics.selection(true)
                  if (reducedMotion) motion.snapTo(visualIndex(index)) else motion.select(visualIndex(index))
                  onTabSelected(tab)
                }.semantics { contentDescription = labels[index] },
            )
          }
        }
      }
    }
  }
}

/** An exact height that may change every frame: [height] is read while measuring, not composing. */
private fun Modifier.animatedHeight(height: () -> Dp): Modifier =
  layout { measurable, constraints ->
    val heightPx = constraints.constrainHeight(height().roundToPx())
    val placeable = measurable.measure(constraints.copy(minHeight = heightPx, maxHeight = heightPx))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
  }

@Composable
internal fun mainNavigationLabel(tab: MainScreen.MainTab): String =
  stringResource(
    when (tab) {
      MainScreen.MainTab.HOME -> R.string.ui_home
      MainScreen.MainTab.MUSIC -> R.string.ui_music
      MainScreen.MainTab.NETWORK -> R.string.ui_network
      MainScreen.MainTab.JELLYFIN -> R.string.ui_jellyfin
      MainScreen.MainTab.PROFILE -> R.string.ui_profile
    },
  )

@Composable
private fun LegacyMaterialNavigationBar(
  visibleTabs: List<MainScreen.MainTab>,
  selectedTab: MainScreen.MainTab,
  onTabSelected: (MainScreen.MainTab) -> Unit,
  modifier: Modifier = Modifier,
) {
  val density = LocalDensity.current
  val containerColor = NavigationBarDefaults.containerColor
  val barInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
  // Draw one full-width surface behind the controls and system navigation inset.
  Box(
    modifier =
      modifier
        .fillMaxWidth()
        .background(containerColor, LegacyNavigationBarShape)
        .windowInsetsPadding(barInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
  ) {
    NavigationBar(
      containerColor = Color.Transparent,
      contentColor = contentColorFor(containerColor),
      windowInsets = WindowInsets(0),
      modifier =
        Modifier.onGloballyPositioned { coordinates ->
          NavigationBarState.navbarWidth = with(density) { coordinates.size.width.toDp() }
          NavigationBarState.navigationPillHeight = with(density) { coordinates.size.height.toDp() }
          NavigationBarState.navbarLeftOffset = with(density) { coordinates.positionInRoot().x.toDp() }
        },
    ) {
      visibleTabs.forEach { tab ->
        NavigationBarItem(
          selected = tab == selectedTab,
          onClick = { onTabSelected(tab) },
          icon = {
            MainTabIcon(
              tab = tab,
              tint = LocalContentColor.current,
              contentDescription = null,
            )
          },
          label = { Text(mainNavigationLabel(tab)) },
        )
      }
    }
  }
}

@Composable
internal fun MainTabIcon(
  tab: MainScreen.MainTab,
  tint: Color,
  contentDescription: String?,
  iconSize: androidx.compose.ui.unit.Dp = MainNavigationIconSize,
) {
  if (tab == MainScreen.MainTab.PROFILE) {
    app.gyrolet.mpvrx.ui.browser.profile.ProfileAvatar(
      size = iconSize,
      tint = tint,
      contentDescription = contentDescription,
    )
    return
  }
  val icon =
    when (tab) {
      MainScreen.MainTab.HOME -> Icons.RoundedFilled.Home
      MainScreen.MainTab.MUSIC -> Icons.RoundedFilled.Audiotrack
      MainScreen.MainTab.NETWORK -> Icons.RoundedFilled.BringYourOwnIp
      MainScreen.MainTab.JELLYFIN -> null
      MainScreen.MainTab.PROFILE -> Icons.RoundedFilled.AccountCircle
    }
  if (icon == null) {
    androidx.compose.material3.Icon(
      painter = painterResource(R.drawable.ic_jellyfin),
      contentDescription = contentDescription,
      tint = tint,
      modifier = Modifier.size(iconSize),
    )
  } else {
    Icon(
      icon,
      contentDescription = contentDescription,
      tint = tint,
      modifier = Modifier.size(iconSize),
    )
  }
}

private val MainNavigationIconSize = 28.dp
private val LegacyNavigationBarShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
private val NavigationBarEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
private const val ADJACENT_TAB_WARMUP_DELAY_MS = 2_500L
private const val ADJACENT_TAB_IDLE_MS = 1_200L
private const val TV_TAB_FOCUS_ATTEMPTS = 6
private const val TV_TAB_FOCUS_RETRY_MS = 100L

/**
 * Bottom-navigation tab order. Home is the permanent root so Back never exits directly from another
 * tab. The Profile tab absorbs Recents, Playlists and Snapshots, which stay reachable from inside it.
 */
internal fun mainNavigationTabs(
  showMusic: Boolean,
  showProfile: Boolean,
  showNetwork: Boolean,
  showJellyfin: Boolean,
  order: List<String> = emptyList(),
): List<MainScreen.MainTab> {
  val available =
    buildList {
      add(MainScreen.MainTab.HOME)
      if (showMusic) add(MainScreen.MainTab.MUSIC)
      if (showNetwork) add(MainScreen.MainTab.NETWORK)
      if (showJellyfin) add(MainScreen.MainTab.JELLYFIN)
      if (showProfile) add(MainScreen.MainTab.PROFILE)
    }
  val byName = available.associateBy { it.name }
  return listOf(MainScreen.MainTab.HOME) +
    (order.mapNotNull(byName::get) + available)
      .distinct()
      .filterNot { it == MainScreen.MainTab.HOME }
}

// Content clearance above the visible app bars, excluding system insets.
val LocalNavigationBarHeight = compositionLocalOf { 0.dp }

// True for a screen hosted as a bottom-navigation page; false when the same screen is pushed on the back stack.
val LocalIsMainTabPage = compositionLocalOf { false }

// CompositionLocal for main navigation bar
val LocalMainNavigationBar =
  compositionLocalOf<@Composable (Modifier) -> Unit> {
    { }
  }
