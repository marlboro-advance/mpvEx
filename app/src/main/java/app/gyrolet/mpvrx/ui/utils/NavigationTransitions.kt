/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */

package app.gyrolet.mpvrx.ui.utils

import android.os.Build
import android.view.RoundedCorner
import android.view.View
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.unveilIn
import androidx.compose.animation.veilOut
import androidx.compose.foundation.shape.AbsoluteRoundedCornerShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEvent
import app.gyrolet.mpvrx.ui.player.BackAnimationStyle
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/** Android's back gesture reports full progress after about this distance on wide windows. */
internal val PeekMaxTravel = 412.dp

internal val NavigationEnterEasing = CubicBezierEasing(0.05f, 0.70f, 0.10f, 1.00f)
internal val NavigationExitEasing = CubicBezierEasing(0.30f, 0.00f, 0.80f, 0.15f)
private val EmphasizedEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

// Telegram's swipe-back scrim: black at 80% of 120/255 where the previous screen starts uncovering.
private val PeekScrim = Color.Black.copy(alpha = 0.38f)
private val PeekOpenScrim = Color.Black.copy(alpha = 0.12f)

// Navigation 3 maps gesture progress through each tween's easing; the duration is not used.
private const val GESTURE_SPAN_MILLIS = 1_000

/** The Appearance slider is a duration multiplier: smaller values finish sooner. */
internal fun navigationDurationMillis(
  speed: Float,
  baseMillis: Int = 260,
): Int = (baseMillis * navigationSpeedMultiplier(speed)).roundToInt()

internal fun navigationSpringStiffness(
  base: Float,
  speed: Float,
): Float {
  val multiplier = navigationSpeedMultiplier(speed)
  return (base / (multiplier * multiplier)).coerceIn(110f, 2400f)
}

private fun navigationSpeedMultiplier(speed: Float): Float =
  (
    speed.takeIf {
      it.isFinite()
    } ?: 1f
  ).coerceIn(0.25f, 2.5f)

/** Native pager settling for tab taps: cancellable and independent of screen composition. */
internal fun navigationTabAnimationSpec(
  style: BackAnimationStyle,
  speed: Float,
): FiniteAnimationSpec<Float> =
  when (style) {
    BackAnimationStyle.Expressive -> tween(navigationDurationMillis(speed, 380), easing = EmphasizedEasing)
    BackAnimationStyle.Peek -> spring(dampingRatio = 0.90f, stiffness = navigationSpringStiffness(760f, speed))
    BackAnimationStyle.SoftFade -> tween(navigationDurationMillis(speed, 170), easing = NavigationEnterEasing)
  }

/** How a tab page [distance] pages away from the centre looks while the pager moves. */
internal fun GraphicsLayerScope.applyTabPageMotion(
  style: BackAnimationStyle,
  distance: Float,
) {
  when (style) {
    BackAnimationStyle.Expressive -> {
      alpha = 1f - 0.20f * distance
      scaleX = 1f - 0.040f * distance
      scaleY = scaleX
    }
    BackAnimationStyle.Peek -> Unit // The pager supplies the edge-to-edge slide.
    BackAnimationStyle.SoftFade -> alpha = 1f - 0.10f * distance
  }
}

/** Preview a return to Home or a direct tab jump without paging through intermediate tabs. */
internal fun GraphicsLayerScope.applyTabRevealMotion(
  progress: Float,
  direction: Int,
) {
  translationX = direction * min(size.width, PeekMaxTravel.toPx()) * 0.32f * progress
}

/** The fade used for every style when reduced motion is on, and by [BackAnimationStyle.SoftFade]. */
internal fun softFadeTransition(speed: Float): ContentTransform =
  fadeIn(tween(navigationDurationMillis(speed, 150), easing = NavigationEnterEasing)) togetherWith
    fadeOut(tween(navigationDurationMillis(speed, 120), easing = NavigationExitEasing))

/** In-place tab previews move in the direction the finger travels. */
internal fun backDirection(
  @NavigationEvent.SwipeEdge edge: Int,
  readingDirection: Int,
): Int =
  when (edge) {
    NavigationEvent.EDGE_LEFT -> 1
    NavigationEvent.EDGE_RIGHT -> -1
    else -> readingDirection
  }

/** A stacked page leaves through the edge where the swipe started. A Back press exits right. */
internal fun screenBackExitDirection(
  @NavigationEvent.SwipeEdge edge: Int,
): Int = if (edge == NavigationEvent.EDGE_LEFT) -1 else 1

/** Opening a screen; [direction] is 1 when screens open from the right. */
internal fun forwardNavigationTransition(
  style: BackAnimationStyle,
  direction: Int,
  speed: Float,
): ContentTransform =
  when (style) {
    BackAnimationStyle.Expressive -> expressiveForward(direction, speed)
    BackAnimationStyle.Peek -> peekForward(direction, speed)
    BackAnimationStyle.SoftFade -> softFadeTransition(speed)
  }

/**
 * Leaving a screen toward [exitDirection]. With [gesture] this is the transform Navigation 3 drives
 * with a back gesture's progress; otherwise it is the motion that finishes the pop, starting from
 * wherever a gesture left both screens.
 */
internal fun backNavigationTransition(
  style: BackAnimationStyle,
  exitDirection: Int,
  speed: Float,
  gesture: Boolean,
  peekTravelPx: Int,
): ContentTransform =
  when (style) {
    BackAnimationStyle.Expressive -> expressiveBack(exitDirection, speed, gesture, peekTravelPx)
    BackAnimationStyle.Peek -> peekBack(exitDirection, speed, gesture, peekTravelPx)
    BackAnimationStyle.SoftFade -> softFadeTransition(speed)
  }

// PixelPlayer (AOSP shared axis): the new screen slides in a third of the way and fades up over
// the old one, which recedes.
private fun expressiveForward(
  direction: Int,
  speed: Float,
): ContentTransform {
  val duration = navigationDurationMillis(speed, 350)
  return (
    slideInHorizontally(tween(duration, easing = EmphasizedEasing)) { width -> direction * width / 3 } +
      fadeIn(tween(duration, easing = EmphasizedEasing))
  ) togetherWith
    (
      slideOutHorizontally(tween(duration, easing = EmphasizedEasing)) { width -> -direction * width / 3 } +
        scaleOut(tween(duration, easing = EmphasizedEasing), targetScale = 0.92f)
    )
}

private fun expressiveBack(
  exitDirection: Int,
  speed: Float,
  gesture: Boolean,
  travelPx: Int,
): ContentTransform {
  val duration = if (gesture) GESTURE_SPAN_MILLIS else navigationDurationMillis(speed, 350)
  return (
    slideInHorizontally(tween(duration, easing = EmphasizedEasing)) { width -> -exitDirection * width / 3 } +
      fadeIn(tween(duration, easing = EmphasizedEasing))
  ) togetherWith
    (
      slideBackOut(exitDirection, duration, gesture, travelPx) +
        scaleOut(tween(duration, easing = EmphasizedEasing), targetScale = 0.85f)
    )
}

// The new page covers the old one edge-first, without shrinking or fading through it.
private fun peekForward(
  direction: Int,
  speed: Float,
): ContentTransform {
  val duration = navigationDurationMillis(speed, 280)
  return slideInHorizontally(tween(duration, easing = NavigationEnterEasing)) { width ->
    direction * width
  } togetherWith veilOut(tween(duration, easing = LinearEasing), targetColor = PeekOpenScrim)
}

/** The screen slides aside to uncover the dimmed previous screen. */
private fun peekBack(
  exitDirection: Int,
  speed: Float,
  gesture: Boolean,
  travelPx: Int,
): ContentTransform {
  val duration = if (gesture) GESTURE_SPAN_MILLIS else navigationDurationMillis(speed, 280)
  val easing = if (gesture) LinearEasing else FastOutSlowInEasing
  return unveilIn(tween(duration, easing = easing), initialColor = PeekScrim) togetherWith
    slideBackOut(exitDirection, duration, gesture, travelPx)
}

// Keep the preview on screen even at full progress. A tween finishes from that position without
// carrying the swipe velocity into the rest of the slide.
private fun slideBackOut(
  exitDirection: Int,
  duration: Int,
  gesture: Boolean,
  travelPx: Int,
) = slideOutHorizontally(tween(duration, easing = if (gesture) LinearEasing else FastOutSlowInEasing)) { width ->
  val distance = if (gesture) min(width, travelPx) / 3 else width
  exitDirection * distance
}

/** The pop spec looks up the preview's swipe edge, transparency, and music-sheet ownership. */
internal class BackGestureMemory {
  private var from: Any? = null
  private var to: Any? = null

  @NavigationEvent.SwipeEdge
  var edge = NavigationEvent.EDGE_NONE
    private set
  var seeThrough = false
    private set

  /** A Back that the music sheet owns: nothing beneath it is previewed. */
  var suppressed = false
    private set

  fun record(
    from: Any,
    to: Any,
    @NavigationEvent.SwipeEdge edge: Int,
    seeThrough: Boolean,
    suppressed: Boolean,
  ) {
    this.from = from
    this.to = to
    this.edge = edge
    this.seeThrough = seeThrough
    this.suppressed = suppressed
  }

  fun matches(
    from: Any,
    to: Any,
  ): Boolean = this.from == from && this.to == to

  fun forget() {
    from = null
    to = null
  }
}

/** The entry a back gesture is previewing beneath the top of the stack, if any. */
internal class BackPreviewState {
  var previewed by mutableStateOf<Any?>(null)
}

/** The entries the latest back stack change added: a pushed page, not one a pop uncovers. */
internal class PushedEntries {
  private var stack: List<Any> = emptyList()
  var added: Set<Any> = emptySet()
    private set

  fun observe(current: List<Any>) {
    if (current == stack) return
    val before = stack.toHashSet()
    added = current.filterNotTo(hashSetOf()) { it in before }
    stack = current.toList()
  }
}

/** Where a page host sits in its window, in window coordinates; empty until it is placed. */
internal class WindowBounds {
  var rect: Rect = Rect.Zero
}

// Window coordinates of a full-window host and of the display corner can differ by rounding.
private const val DISPLAY_CORNER_SLOP_PX = 2f

/**
 * The display's corner radius at [position] when [bounds] (window coordinates) reach that rounded
 * screen corner; zero otherwise. A pane inside the window keeps square inner corners, as do displays
 * without rounded corners and Android versions before 12, which do not report them.
 */
internal fun displayCornerRadius(
  view: View,
  position: Int,
  bounds: Rect,
): Float {
  if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || bounds.isEmpty) return 0f
  val corner = view.rootWindowInsets?.getRoundedCorner(position) ?: return 0f
  val radius = corner.radius.toFloat()
  if (radius <= 0f) return 0f
  val left = position == RoundedCorner.POSITION_TOP_LEFT || position == RoundedCorner.POSITION_BOTTOM_LEFT
  val top = position == RoundedCorner.POSITION_TOP_LEFT || position == RoundedCorner.POSITION_TOP_RIGHT
  // The center is in window coordinates; the screen corner lies one radius out along both axes.
  val cornerX = corner.center.x + if (left) -radius else radius
  val cornerY = corner.center.y + if (top) -radius else radius
  val pageX = if (left) bounds.left else bounds.right
  val pageY = if (top) bounds.top else bounds.bottom
  val meetsCorner = abs(pageX - cornerX) <= DISPLAY_CORNER_SLOP_PX && abs(pageY - cornerY) <= DISPLAY_CORNER_SLOP_PX
  return if (meetsCorner) radius else 0f
}

/** Rounds a moving page with the screen corners it covers at rest, so it peels off the display's edge. */
internal fun GraphicsLayerScope.clipToDisplayCorners(
  view: View,
  bounds: Rect,
) {
  val topLeft = displayCornerRadius(view, RoundedCorner.POSITION_TOP_LEFT, bounds)
  val topRight = displayCornerRadius(view, RoundedCorner.POSITION_TOP_RIGHT, bounds)
  val bottomRight = displayCornerRadius(view, RoundedCorner.POSITION_BOTTOM_RIGHT, bounds)
  val bottomLeft = displayCornerRadius(view, RoundedCorner.POSITION_BOTTOM_LEFT, bounds)
  if (topLeft <= 0f && topRight <= 0f && bottomRight <= 0f && bottomLeft <= 0f) return
  shape =
    AbsoluteRoundedCornerShape(
      topLeft = CornerSize(topLeft),
      topRight = CornerSize(topRight),
      bottomRight = CornerSize(bottomRight),
      bottomLeft = CornerSize(bottomLeft),
    )
  clip = true
}

/**
 * Rounds and lifts a leaving screen. [fraction] fades the treatment in and out so the page
 * remains unchanged at rest. A [peek] page slides over or off another one instead: while it moves it
 * wears the display corners of [host] (see [clipToDisplayCorners]), which match the screen at rest.
 */
internal fun Modifier.backNavigationCard(
  view: View,
  host: WindowBounds,
  peek: () -> Boolean,
  fraction: () -> Float,
  fallbackRadiusPx: Float,
  elevationPx: Float,
  matchDisplayCorners: Boolean,
): Modifier =
  graphicsLayer {
    if (peek()) {
      clipToDisplayCorners(view, host.rect)
      return@graphicsLayer
    }
    val amount = fraction()
    if (amount <= 0f) return@graphicsLayer
    val insets =
      if (matchDisplayCorners &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
      ) {
        view.rootWindowInsets
      } else {
        null
      }

    fun radius(position: Int): Float {
      val corner =
        if (insets != null &&
          Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        ) {
          insets.getRoundedCorner(position)
        } else {
          null
        }
      return (corner?.radius?.toFloat() ?: fallbackRadiusPx) * amount
    }
    shape =
      AbsoluteRoundedCornerShape(
        topLeft = CornerSize(radius(RoundedCorner.POSITION_TOP_LEFT)),
        topRight = CornerSize(radius(RoundedCorner.POSITION_TOP_RIGHT)),
        bottomRight = CornerSize(radius(RoundedCorner.POSITION_BOTTOM_RIGHT)),
        bottomLeft = CornerSize(radius(RoundedCorner.POSITION_BOTTOM_LEFT)),
      )
    clip = true
    shadowElevation = elevationPx * amount
  }
