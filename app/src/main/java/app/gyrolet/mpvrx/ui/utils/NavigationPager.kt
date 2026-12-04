/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */

package app.gyrolet.mpvrx.ui.utils

import androidx.activity.BackEventCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerScope
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import app.gyrolet.mpvrx.preferences.GesturePreferences
import app.gyrolet.mpvrx.preferences.PlayerPreferences
import app.gyrolet.mpvrx.preferences.preference.collectAsState
import app.gyrolet.mpvrx.ui.player.BackAnimationStyle
import app.gyrolet.mpvrx.ui.player.LocalInAppMusicSheet
import app.gyrolet.mpvrx.ui.theme.AppMotion
import app.gyrolet.mpvrx.ui.tv.isTelevision
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs

/** Page interaction is separate from the host lifecycle: swiping must not resume/rescan a library. */
internal val LocalNavigationPageActive = compositionLocalOf { true }

// A full-page horizontal gesture has one owner. Nested category tabs remain tappable.
private val LocalNavigationPagerPresent = staticCompositionLocalOf { false }
private val PassThroughPageScrollConnection = object : NestedScrollConnection {}

@Composable
internal fun NavigationBackHandler(
  enabled: Boolean = true,
  onBack: () -> Unit,
) {
  // The live music sheet shares this window. Covered browser pages must not consume its Back
  // gesture or change tabs, even if a lazy page registered its callback after the player.
  val musicSheet = LocalInAppMusicSheet.current
  BackHandler(
    enabled = enabled && LocalNavigationPageActive.current && musicSheet?.isVisible != true,
    onBack = {
      // Also cover a Back event arriving before the disabled state reaches the dispatcher.
      if (musicSheet?.isVisible == true) musicSheet.collapse() else onBack()
    },
  )
}

/**
 * [NavigationBackHandler] that also reports a back gesture's progress, for Back that changes the
 * page in place. [onCancel] runs when the gesture is abandoned or the music sheet takes it.
 */
@Composable
internal fun NavigationPredictiveBackHandler(
  enabled: Boolean = true,
  onProgress: suspend (BackEventCompat) -> Unit,
  onCancel: () -> Unit,
  onBack: () -> Unit,
) {
  val musicSheet = LocalInAppMusicSheet.current
  val currentOnProgress by rememberUpdatedState(onProgress)
  val currentOnCancel by rememberUpdatedState(onCancel)
  val currentOnBack by rememberUpdatedState(onBack)
  PredictiveBackHandler(
    enabled = enabled && LocalNavigationPageActive.current && musicSheet?.isVisible != true,
  ) { events ->
    try {
      events.collect { event -> currentOnProgress(event) }
    } catch (cancelled: CancellationException) {
      currentOnCancel()
      throw cancelled
    }
    if (musicSheet?.isVisible == true) {
      currentOnCancel()
      musicSheet.collapse()
    } else {
      currentOnBack()
    }
  }
}

/**
 * Keeps the pages of a main-navigation pager composed once they have been composed, so returning
 * to a tab reuses it instead of rebuilding its library screen. Pages are identified by the pager's
 * page key, or by their index when it has none.
 */
@Stable
internal class NavigationPageRetention {
  private val retainedPages = mutableStateSetOf<Any>()

  /** Whether the page is composed and kept composed. Snapshot-observable. */
  fun isRetained(pageKey: Any): Boolean = pageKey in retainedPages

  fun retain(pageKey: Any) {
    retainedPages += pageKey
  }

  fun release(pageKey: Any) {
    retainedPages -= pageKey
  }
}

/**
 * Native finger-following page scrolling. Visual treatment is applied in a graphics layer so
 * swipes do not trigger relayout/recomposition of expensive media-library screens.
 *
 * On TV pages change only through tabs or the side rail: there is nothing to swipe with, and
 * pages composed beside the visible one would only be offscreen focus targets.
 * [activePageFocusRequester] follows the settled page so a host can send D-pad focus into it.
 * [retention] keeps every composed page alive outside the viewport window; it is ignored for
 * nested pagers and on TV.
 */
@Composable
internal fun NavigationPager(
  state: PagerState,
  modifier: Modifier = Modifier,
  beyondViewportPageCount: Int = 1,
  userScrollEnabled: Boolean = true,
  key: ((Int) -> Any)? = null,
  allowNestedSwipes: Boolean = false,
  isMainNavigation: Boolean = false,
  activePageFocusRequester: FocusRequester? = null,
  retention: NavigationPageRetention? = null,
  content: @Composable PagerScope.(Int) -> Unit,
) {
  val gesturePreferences = koinInject<GesturePreferences>()
  val playerPreferences = koinInject<PlayerPreferences>()
  val nestedTabSwipesEnabled by gesturePreferences.nestedTabSwipesEnabled.collectAsState()
  val mainPageSwipesEnabled by gesturePreferences.mainPageSwipesEnabled.collectAsState()
  val style by playerPreferences.appBackStyle.collectAsState()
  val reduceMotion = AppMotion.shouldReduceMotion()
  val isTelevision = isTelevision()
  val isNestedPager = LocalNavigationPagerPresent.current
  val ownsHorizontalSwipes =
    !isTelevision &&
      userScrollEnabled &&
      (!isMainNavigation || mainPageSwipesEnabled) &&
      (!isNestedPager || (allowNestedSwipes && nestedTabSwipesEnabled))
  val nestedScrollConnection =
    if (ownsHorizontalSwipes) {
      PagerDefaults.pageNestedScrollConnection(state, Orientation.Horizontal)
    } else {
      // Disabling drag alone does not disable a pager's nested-scroll/fling consumption.
      PassThroughPageScrollConnection
    }
  val pageRetention = retention.takeUnless { isNestedPager || isTelevision }

  CompositionLocalProvider(LocalNavigationPagerPresent provides true) {
    HorizontalPager(
      state = state,
      modifier = modifier.clipToBounds(),
      // Do not multiply offscreen library composition across outer and inner pagers.
      beyondViewportPageCount = if (isNestedPager || isTelevision) 0 else beyondViewportPageCount,
      userScrollEnabled = ownsHorizontalSwipes,
      pageNestedScrollConnection = nestedScrollConnection,
      overscrollEffect = null,
      key = key,
      // Keep HorizontalPager's velocity-aware fling and settling defaults in both directions.
    ) { page ->
      BrowserTabPage(
        pagerState = state,
        page = page,
        style = style,
        reduceMotion = reduceMotion,
        activePageFocusRequester = activePageFocusRequester,
        retention = pageRetention,
        pageKey = key?.invoke(page) ?: page,
      ) {
        content(page)
      }
    }
  }
}

/** A new tab request cancels the previous one instead of launching competing scrolls. */
@Composable
internal fun rememberTabNavigation(state: PagerState): (Int) -> Unit {
  val preferences = koinInject<PlayerPreferences>()
  val style by preferences.appBackStyle.collectAsState()
  val speed by preferences.animationSpeed.collectAsState()
  val reduceMotion = AppMotion.shouldReduceMotion()
  val scope = rememberCoroutineScope()
  var job by remember(state) { mutableStateOf<Job?>(null) }

  return { page ->
    if (page in 0 until state.pageCount) {
      val isAlreadySettled =
        state.currentPage == page &&
          state.currentPageOffsetFraction == 0f &&
          !state.isScrollInProgress
      job?.cancel()
      if (!isAlreadySettled) {
        job =
          scope.launch {
            if (reduceMotion) {
              state.scrollToPage(page)
            } else {
              state.animateScrollToPage(
                page = page,
                animationSpec = navigationTabAnimationSpec(style, speed),
              )
            }
          }
      }
    }
  }
}

@Composable
private fun BrowserTabPage(
  pagerState: PagerState,
  page: Int,
  style: BackAnimationStyle,
  reduceMotion: Boolean,
  activePageFocusRequester: FocusRequester?,
  retention: NavigationPageRetention?,
  pageKey: Any,
  content: @Composable () -> Unit,
) {
  val parentActive = LocalNavigationPageActive.current
  val isActive by remember(pagerState, page, parentActive) {
    derivedStateOf { parentActive && pagerState.settledPage == page }
  }

  if (retention != null) {
    val pinnableContainer = LocalPinnableContainer.current
    DisposableEffect(retention, pinnableContainer, pageKey) {
      // A pinned page stays composed, measured and placed offscreen while outside the viewport
      // window, until it leaves the pager.
      val handle = pinnableContainer?.pin()
      if (handle != null) retention.retain(pageKey)
      onDispose {
        if (handle != null) {
          retention.release(pageKey)
          handle.release()
        }
      }
    }
  }

  // State is read from the layer block so a drag invalidates only the render layer, not the
  // media-library composition. All effects are alpha/scale transforms and remain GPU-friendly.
  val motionModifier =
    if (reduceMotion) {
      Modifier
    } else {
      Modifier.graphicsLayer {
        val signedOffset =
          ((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction)
            .coerceIn(-1f, 1f)
        applyTabPageMotion(style, abs(signedOffset))
      }
    }

  // Keep data collection and resume observers on the real screen lifecycle. A synthetic
  // CREATED -> RESUMED transition here used to restart them at the end of every swipe.
  val pageFocusRequester = remember { FocusRequester() }
  val television = isTelevision()
  val focusModifier =
    if (television) {
      // A boundary for the whole TV page: a plain Box cannot keep D-pad focus out of its children.
      Modifier
        .focusRequester(if (isActive) activePageFocusRequester ?: pageFocusRequester else pageFocusRequester)
        .focusProperties { onEnter = { if (!isActive) cancelFocusChange() } }
        .focusGroup()
    } else {
      Modifier.focusProperties { canFocus = isActive }
    }
  CompositionLocalProvider(LocalNavigationPageActive provides isActive) {
    Box(
      Modifier
        .fillMaxSize()
        .then(motionModifier)
        .then(focusModifier)
        .semantics { if (!isActive) hideFromAccessibility() },
    ) {
      content()
    }
  }
}
