/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */

package app.gyrolet.mpvrx.ui.utils

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.scene.Scene
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import androidx.navigation3.ui.NavDisplay
import androidx.navigationevent.NavigationEvent
import app.gyrolet.mpvrx.preferences.PlayerPreferences
import app.gyrolet.mpvrx.preferences.preference.collectAsState
import app.gyrolet.mpvrx.presentation.Screen
import app.gyrolet.mpvrx.ui.browser.LocalNavigationBarHeight
import app.gyrolet.mpvrx.ui.browser.NavigationBarState
import app.gyrolet.mpvrx.ui.player.BackAnimationStyle
import app.gyrolet.mpvrx.ui.player.LocalInAppMusicSheet
import app.gyrolet.mpvrx.ui.player.PlayerSheetTransitions
import app.gyrolet.mpvrx.ui.preferences.ScrollableSettingsScreen
import app.gyrolet.mpvrx.ui.theme.AppMotion
import app.gyrolet.mpvrx.ui.theme.LocalAppWallpaperActive
import app.gyrolet.mpvrx.ui.theme.wallpaperAwareBackgroundColor
import app.gyrolet.mpvrx.ui.tv.TvEdgeToEdgeScreen
import app.gyrolet.mpvrx.ui.tv.TvScreenFocusHost
import kotlinx.coroutines.delay
import org.koin.compose.koinInject
import kotlin.math.roundToInt

internal val LocalCurrentScreen = staticCompositionLocalOf<Screen?> { null }

/** Keeps the viewport full height and accounts for [LocalNavigationBarHeight] in its content and controls. */
interface BottomOverlayAwareScreen : Screen

private val BackCardFallbackRadius = 24.dp
private val BackCardElevation = 10.dp
private const val OPAQUE_ROOT_KEY = "mpvRx.opaqueRoot"

private val Scene<Screen>.isOpaqueRoot: Boolean
  get() = entries.any { it.metadata[OPAQUE_ROOT_KEY] == true }

/** One host for full screens and nested panes, including system/predictive Back and saved state. */
@Composable
internal fun ScreenNavDisplay(
  backStack: NavBackStack<Screen>,
  modifier: Modifier = Modifier,
  opaqueBackground: Boolean = false,
  /**
   * Entries at or above this screen in the stack draw an opaque surface; entries below it keep the
   * wallpaper-aware one. Decided once per entry, so pushing/popping the screen never flips the
   * colour of an entry that is already on screen (which used to hard-cut the wallpaper to a solid
   * colour for one frame before the slide started).
   */
  opaqueFrom: Screen? = null,
  /**
   * TV: inset every entry by the overscan-safe margins, except screens that are full-bleed media
   * or lay out their own safe area ([TvEdgeToEdgeScreen]). Set only by the top-level host.
   */
  tvSafeArea: Boolean = false,
  tvAutoFocus: Boolean = true,
  tvFocusRequestKey: Any? = Unit,
  bottomOverlayClearance: Dp = 0.dp,
  bottomOverlayExempt: Set<Screen> = emptySet(),
  onBack: () -> Unit = { backStack.popSafely() },
  content: @Composable (Screen) -> Unit = { it.Content() },
) {
  val preferences = koinInject<PlayerPreferences>()
  val style by preferences.appBackStyle.collectAsState()
  val speed by preferences.animationSpeed.collectAsState()
  val reduceMotion = AppMotion.shouldReduceMotion()
  val layoutDirection = LocalLayoutDirection.current
  val musicSheet = LocalInAppMusicSheet.current
  val direction = if (layoutDirection == LayoutDirection.Ltr) 1 else -1
  val density = LocalDensity.current
  val peekTravelPx = with(density) { PeekMaxTravel.roundToPx() }
  val cardRadiusPx = with(density) { BackCardFallbackRadius.toPx() }
  val cardElevationPx = with(density) { BackCardElevation.toPx() }
  val view = LocalView.current
  val backGesture = remember { BackGestureMemory() }
  val backPreview = remember { BackPreviewState() }
  val hostBounds = remember { WindowBounds() }
  val pushedEntries = remember { PushedEntries() }
  pushedEntries.observe(backStack.toList())
  val wallpaperActive = LocalAppWallpaperActive.current
  val wallpaperSeeThrough = wallpaperActive && !opaqueBackground
  // Peek shows both pages, so give them the same wallpaper backing instead of fading through.
  val backsMovingPages = wallpaperSeeThrough && !reduceMotion && style == BackAnimationStyle.Peek
  val wallpaperNeedsFadeThrough = wallpaperSeeThrough && !backsMovingPages
  val surfaceBackground = MaterialTheme.colorScheme.background

  // Screens at/above [opaqueFrom] (Preferences, Appearance, Wallpaper editor...) draw an opaque
  // surface. Between two such screens the fade-through used for wallpaper mode fades one opaque
  // surface out before the next fades in, which exposes the full app wallpaper for a few frames
  // (the flicker seen when going back from the wallpaper editor). So when both ends of a
  // transition are opaque we use the normal overlapping transition on a solid host background.
  val opaqueFromIndex = opaqueFrom?.let { backStack.indexOf(it) } ?: -1
  val topOpaque = opaqueBackground || (opaqueFromIndex >= 0 && backStack.lastIndex >= opaqueFromIndex)
  // What the top of the stack was before the current transition began; only catches up once the
  // transition has finished, so a transition into the first opaque screen is not treated as opaque.
  var settledTopOpaque by remember { mutableStateOf(topOpaque) }
  val settleMillis = navigationDurationMillis(speed, 440) + 80
  LaunchedEffect(topOpaque, settleMillis) {
    if (topOpaque != settledTopOpaque) {
      delay(settleMillis.toLong())
      settledTopOpaque = topOpaque
    }
  }
  val solidHost = opaqueBackground || (topOpaque && settledTopOpaque)
  val backgroundColor by rememberUpdatedState(
    if (solidHost) surfaceBackground else wallpaperAwareBackgroundColor(),
  )

  /** True when the screen being navigated to, and the one being left, are both opaque. */
  fun opaqueToOpaque(targetIndex: Int): Boolean =
    opaqueBackground || (settledTopOpaque && opaqueFromIndex >= 0 && targetIndex >= opaqueFromIndex)

  val slidesPages = !reduceMotion && style != BackAnimationStyle.SoftFade

  fun backTransition(
    @NavigationEvent.SwipeEdge edge: Int,
    gesture: Boolean,
    seeThrough: Boolean,
    leavingOpaqueRoot: Boolean,
  ): ContentTransform {
    val exitDirection = screenBackExitDirection(edge)
    return when {
      slidesPages && leavingOpaqueRoot ->
        backNavigationTransition(BackAnimationStyle.Peek, exitDirection, speed, gesture, peekTravelPx)
      seeThrough -> fadeThroughTransition(forward = false, speed, direction = exitDirection, slide = slidesPages)
      reduceMotion -> softFadeTransition(speed)
      else -> backNavigationTransition(style, exitDirection, speed, gesture, peekTravelPx)
    }
  }

  NavDisplay(
    backStack = backStack,
    modifier =
      modifier
        .clipToBounds()
        .background(backgroundColor)
        .onGloballyPositioned { hostBounds.rect = it.boundsInWindow() },
    onBack = {
      // Navigation entries remain composed behind the music sheet. If their dispatcher wins,
      // collapse the overlay without popping a folder or leaving the selected music tab.
      if (musicSheet?.isVisible == true) musicSheet.collapse() else onBack()
    },
    sizeTransform = null,
    transitionSpec = {
      // Opening a screen, or a back gesture that was cancelled: no gesture is being finished.
      if (initialState.key != targetState.key) backGesture.forget()
      // Push: the new screen is already the top of the stack. It must sit strictly above
      // [opaqueFrom], otherwise the screen being left is the transparent one.
      val bothOpaque = opaqueToOpaque(backStack.lastIndex) && backStack.lastIndex > opaqueFromIndex
      when {
        // Settings is an opaque cover over the browser, so the page underneath can stay in place
        // instead of fading through, even when it is transparent for wallpaper.
        slidesPages && targetState.isOpaqueRoot ->
          forwardNavigationTransition(BackAnimationStyle.Peek, direction = 1, speed)
        wallpaperNeedsFadeThrough && !bothOpaque ->
          fadeThroughTransition(
            forward = true,
            speed,
            direction,
            slide = slidesPages,
          )
        reduceMotion -> softFadeTransition(speed)
        else -> forwardNavigationTransition(style, direction, speed)
      }
    },
    popTransitionSpec = {
      // Also asked while a gesture is held, for the screen it previews; the pop then continues
      // the gesture's motion from wherever it left both screens.
      val held = backGesture.takeIf { it.matches(initialState.key, targetState.key) }
      if (held?.suppressed == true) {
        EnterTransition.None togetherWith ExitTransition.None
      } else {
        backTransition(
          edge = held?.edge ?: NavigationEvent.EDGE_NONE,
          gesture = false,
          // On a committed pop the stack has already lost the screen being left.
          seeThrough = held?.seeThrough ?: (wallpaperNeedsFadeThrough && !opaqueToOpaque(backStack.lastIndex)),
          leavingOpaqueRoot = initialState.isOpaqueRoot,
        )
      }
    },
    predictivePopTransitionSpec = { edge ->
      // Predictive back: the pop has not been committed yet, so the destination is one below the top.
      val seeThrough = wallpaperNeedsFadeThrough && !opaqueToOpaque(backStack.lastIndex - 1)
      // The music sheet owns this Back; it collapses without previewing the screen beneath.
      val suppressed = musicSheet?.isVisible == true
      backGesture.record(initialState.key, targetState.key, edge, seeThrough, suppressed)
      if (suppressed) {
        EnterTransition.None togetherWith ExitTransition.None
      } else {
        backTransition(edge, gesture = true, seeThrough, leavingOpaqueRoot = initialState.isOpaqueRoot)
      }
    },
    entryProvider = { route ->
      NavEntry(route, metadata = if (route == opaqueFrom) mapOf(OPAQUE_ROOT_KEY to true) else emptyMap()) {
        val entryOpaque =
          remember(route) {
            opaqueBackground ||
              route is app.gyrolet.mpvrx.ui.preferences.LuaScriptEditorScreen ||
              (opaqueFrom != null && backStack.indexOf(opaqueFrom).let { it >= 0 && it <= backStack.indexOf(route) })
          }
        val entryColor =
          if (entryOpaque) MaterialTheme.colorScheme.background else wallpaperAwareBackgroundColor()
        // Inset-aware lists reserve clearance in their scroll content so the page can continue
        // behind the floating mini-player instead of exposing an empty host-background strip.
        val scrollHandlesOverlay =
          route is BottomOverlayAwareScreen ||
            route is ScrollableSettingsScreen ||
            route is app.gyrolet.mpvrx.ui.preferences.LuaScriptEditorScreen
        val insetByHost =
          bottomOverlayClearance > 0.dp &&
            route !in bottomOverlayExempt &&
            !NavigationBarState.isInSelectionMode &&
            !scrollHandlesOverlay
        val inheritedClearance = LocalNavigationBarHeight.current
        // While a back gesture is held, the screen it would return to waits in PreEnter.
        val enterExit = LocalNavAnimatedContentScope.current.transition
        if (enterExit.currentState == EnterExitState.PreEnter && enterExit.targetState == EnterExitState.PreEnter) {
          DisposableEffect(backPreview, route) {
            backPreview.previewed = route
            onDispose {
              if (backPreview.previewed == route) {
                backPreview.previewed = null
                // A cancelled gesture leaves the previewed page below the top of the stack.
                if (backStack.lastOrNull() != route) backGesture.forget()
              }
            }
          }
        }
        val previewed = backPreview.previewed
        // A held back gesture defers the pop: both pages keep their enter/exit states and the
        // gesture's target is exposed as pendingTargetState from the gesture's first composition.
        // [previewed] is only published by the effect above, one frame later; that first frame drew
        // the leaving page without its backing, so the page beneath flashed through it.
        val backGestureHeld = enterExit.pendingTargetState != null
        val transitionInProgress =
          previewed != null ||
            backGestureHeld ||
            enterExit.isRunning ||
            enterExit.currentState != enterExit.targetState
        // A see-through entry lets the page beneath show through its transparent background for
        // the whole transition, not only where the leaving page has moved away: the previous
        // page flashes through it (worst on the first frame of a Back preview). Back every
        // transitioning see-through entry with the wallpaper, for every back style; fading it
        // out with the page keeps fade-through transitions unchanged.
        val wallpaperBacking =
          if (wallpaperSeeThrough && !entryOpaque && transitionInProgress) {
            Modifier.drawBehind { PlayerSheetTransitions.drawAppWallpaper(this, view, surfaceBackground) }
          } else {
            Modifier
          }
        // An entering page is composed before NavDisplay applies its enter transform (offset /
        // alpha) to it, drawing one frame at identity over the page beneath (the entering page
        // flashing in on top). Hold still-entering pages transparent through that first frame;
        // the effect below lifts it from the next frame, when the transform is in place. A held
        // Back gesture stays in PreEnter, so the preview still runs from that next frame on.
        var enteringFirstFrame by remember(route) { mutableStateOf(true) }
        LaunchedEffect(route) { enteringFirstFrame = false }
        val hideEnteringFirstFrame =
          enteringFirstFrame && enterExit.currentState == EnterExitState.PreEnter
        // The screen Back is taking away, from the first frame of a gesture until it has left.
        val leaving =
          route !in backStack ||
            (
              route == backStack.lastOrNull() &&
                (
                  (previewed != null && previewed != route) ||
                    enterExit.pendingTargetState == EnterExitState.PostExit
                )
            )
        val liftsOff =
          leaving && !reduceMotion && style == BackAnimationStyle.Expressive && (entryOpaque || !wallpaperActive)
        val cardFraction by animateFloatAsState(
          targetValue = if (liftsOff) 1f else 0f,
          animationSpec = tween(if (liftsOff) 90 else 240),
          label = "backCard",
        )
        // Peek moves one page over or off another: the pushed page, or the one Back takes away. It
        // wears the display's corners while it moves; the page it uncovers stays put underneath.
        val peekMotion = !reduceMotion && (style == BackAnimationStyle.Peek || (slidesPages && route == opaqueFrom))
        val pushedIn =
          route in pushedEntries.added &&
            route == backStack.lastOrNull() &&
            enterExit.targetState == EnterExitState.Visible &&
            enterExit.currentState != EnterExitState.Visible
        val peekMoving by rememberUpdatedState(peekMotion && !liftsOff && (leaving || pushedIn))
        CompositionLocalProvider(
          LocalCurrentScreen provides route,
          LocalNavigationBarHeight provides if (insetByHost) 0.dp else inheritedClearance,
        ) {
          Surface(
            Modifier
              .fillMaxSize()
              .graphicsLayer { alpha = if (hideEnteringFirstFrame) 0f else 1f }
              .backNavigationCard(
                view = view,
                host = hostBounds,
                peek = { peekMoving },
                fraction = { cardFraction },
                fallbackRadiusPx = cardRadiusPx,
                elevationPx = cardElevationPx,
                matchDisplayCorners = style == BackAnimationStyle.Expressive,
              ).then(wallpaperBacking),
            color = androidx.compose.ui.graphics.Color.Transparent,
            contentColor = androidx.compose.material3.contentColorFor(entryColor),
          ) {
            Box(
              Modifier
                .fillMaxSize()
                .padding(bottom = if (insetByHost) bottomOverlayClearance else 0.dp),
            ) {
              Surface(Modifier.fillMaxSize(), color = entryColor) {
                // TV: predictable initial focus, focus restored on Back, and overscan-safe content.
                TvScreenFocusHost(
                  scope = route,
                  safeArea = tvSafeArea && route !is TvEdgeToEdgeScreen,
                  active = route == backStack.lastOrNull(),
                  autoFocus = tvAutoFocus,
                  focusRequestKey = tvFocusRequestKey,
                ) {
                  content(route)
                }
              }
            }
          }
        }
      }
    },
  )
}

/** Transparent screens must not overlap: the old one is gone before the new one appears. */
private fun fadeThroughTransition(
  forward: Boolean,
  speed: Float,
  direction: Int,
  slide: Boolean,
): ContentTransform {
  val duration = navigationDurationMillis(speed)
  val exitDuration = (duration * 0.30f).roundToInt().coerceAtLeast(1)
  val enterDuration = (duration - exitDuration).coerceAtLeast(1)
  val enterSpec =
    tween<Float>(durationMillis = enterDuration, delayMillis = exitDuration, easing = NavigationEnterEasing)
  val enter = fadeIn(enterSpec)
  val exit = fadeOut(tween(durationMillis = exitDuration, easing = NavigationExitEasing))
  if (!slide) return enter togetherWith exit
  val sign = if (forward) direction else -direction
  return (
    enter +
      slideInHorizontally(
        tween(durationMillis = enterDuration, delayMillis = exitDuration, easing = NavigationEnterEasing),
      ) { fullWidth -> fullWidth * sign / 16 }
  ) togetherWith exit
}
