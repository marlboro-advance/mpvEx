/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */

package app.gyrolet.mpvrx.ui.utils

import android.os.Build
import android.view.RoundedCorner
import android.view.View
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.unveilIn
import androidx.compose.animation.veilOut
import androidx.compose.foundation.shape.AbsoluteRoundedCornerShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEvent
import app.gyrolet.mpvrx.ui.player.BackAnimationStyle
import kotlin.math.min
import kotlin.math.roundToInt

/** Android's back gesture reports full progress after about this distance on wide windows. */
internal val PeekMaxTravel = 412.dp

internal val NavigationEnterEasing = CubicBezierEasing(0.05f, 0.70f, 0.10f, 1.00f)
internal val NavigationExitEasing = CubicBezierEasing(0.30f, 0.00f, 0.80f, 0.15f)
private val EmphasizedEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

// Barely moves while a back gesture is held, then accelerates the screen away once Back commits.
private val AccelerateCubicEasing = Easing { fraction -> fraction * fraction * fraction }

// Telegram's swipe-back scrim: black at 80% of 120/255 where the previous screen starts uncovering.
private val PeekScrim = Color.Black.copy(alpha = 0.38f)
private val PeekOpenScrim = Color.Black.copy(alpha = 0.12f)
private val CardScrim = Color.Black.copy(alpha = 0.32f)
private const val CARD_PREVIEW_SCALE = 0.78f
private const val CARD_EXIT_SCALE = 0.70f
private const val BACK_SPRING_STIFFNESS = 520f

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

private fun navigationSpeedMultiplier(speed: Float): Float = (speed.takeIf { it.isFinite() } ?: 1f).coerceIn(0.25f, 2.5f)

/** Native pager settling for tab taps: cancellable and independent of screen composition. */
internal fun navigationTabAnimationSpec(
  style: BackAnimationStyle,
  speed: Float,
): FiniteAnimationSpec<Float> =
  when (style) {
    BackAnimationStyle.Expressive -> tween(navigationDurationMillis(speed, 380), easing = EmphasizedEasing)
    BackAnimationStyle.Peek -> spring(dampingRatio = 0.90f, stiffness = navigationSpringStiffness(760f, speed))
    BackAnimationStyle.Card -> spring(dampingRatio = 0.92f, stiffness = navigationSpringStiffness(560f, speed))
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
    BackAnimationStyle.Card -> applyTabCardMotion(distance)
    BackAnimationStyle.SoftFade -> alpha = 1f - 0.10f * distance
  }
}

/** Preview a return to Home or a direct tab jump without paging through intermediate tabs. */
internal fun GraphicsLayerScope.applyTabRevealMotion(
  style: BackAnimationStyle,
  progress: Float,
  direction: Int,
) {
  when (style) {
    BackAnimationStyle.Peek -> translationX = direction * min(size.width, PeekMaxTravel.toPx()) * 0.32f * progress
    BackAnimationStyle.Card -> applyTabCardMotion(progress)
    BackAnimationStyle.Expressive, BackAnimationStyle.SoftFade -> Unit
  }
}

private fun GraphicsLayerScope.applyTabCardMotion(progress: Float) {
  if (progress <= 0f) return
  scaleX = 1f - (1f - CARD_PREVIEW_SCALE) * progress
  scaleY = scaleX
  shape = RoundedCornerShape(24.dp * progress)
  clip = true
}

/** The fade used for every style when reduced motion is on, and by [BackAnimationStyle.SoftFade]. */
internal fun softFadeTransition(speed: Float): ContentTransform =
  fadeIn(tween(navigationDurationMillis(speed, 150), easing = NavigationEnterEasing)) togetherWith
    fadeOut(tween(navigationDurationMillis(speed, 120), easing = NavigationExitEasing))

/**
 * The screen moves toward the edge a back gesture travels to. Back presses without an edge leave
 * toward the back side of the reading direction ([readingDirection] is 1 for LTR, -1 for RTL).
 */
internal fun backDirection(
  @NavigationEvent.SwipeEdge edge: Int,
  readingDirection: Int,
): Int =
  when (edge) {
    NavigationEvent.EDGE_LEFT -> 1
    NavigationEvent.EDGE_RIGHT -> -1
    else -> readingDirection
  }

/** Opening a screen; [direction] is 1 when screens open from the right. */
internal fun forwardNavigationTransition(
  style: BackAnimationStyle,
  direction: Int,
  speed: Float,
): ContentTransform =
  when (style) {
    BackAnimationStyle.Expressive -> expressiveForward(direction, speed)
    BackAnimationStyle.Peek -> peekForward(direction, speed)
    BackAnimationStyle.Card -> cardForward(speed)
    BackAnimationStyle.SoftFade -> softFadeTransition(speed)
  }

/**
 * Leaving a screen toward [direction]. With [gesture] this is the transform Navigation 3 drives
 * with a back gesture's progress; otherwise it is the motion that finishes the pop, starting from
 * wherever a gesture left both screens.
 */
internal fun backNavigationTransition(
  style: BackAnimationStyle,
  direction: Int,
  speed: Float,
  gesture: Boolean,
  peekTravelPx: Int,
): ContentTransform =
  when (style) {
    BackAnimationStyle.Expressive -> expressiveBack(direction, speed)
    BackAnimationStyle.Peek -> if (gesture) peekGesture(direction, peekTravelPx) else peekFinish(direction, speed)
    BackAnimationStyle.Card -> if (gesture) cardGesture() else cardFinish(speed)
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
  direction: Int,
  speed: Float,
): ContentTransform {
  val duration = navigationDurationMillis(speed, 350)
  return (
    slideInHorizontally(tween(duration, easing = EmphasizedEasing)) { width -> -direction * width / 3 } +
      fadeIn(tween(duration, easing = EmphasizedEasing))
  ) togetherWith
    (
      slideOutHorizontally(tween(duration, easing = AccelerateCubicEasing)) { width -> direction * width } +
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

/** Telegram: the screen follows the finger and uncovers the dimmed previous screen. */
private fun peekGesture(
  direction: Int,
  travelPx: Int,
): ContentTransform =
  unveilIn(tween(GESTURE_SPAN_MILLIS, easing = LinearEasing), initialColor = PeekScrim) togetherWith
    slideOutHorizontally(tween(GESTURE_SPAN_MILLIS, easing = LinearEasing)) { width ->
      direction * min(width, travelPx)
    }

// Springs carry the release velocity, so a flick keeps its speed instead of restarting a curve.
private fun peekFinish(
  direction: Int,
  speed: Float,
): ContentTransform {
  val stiffness = navigationSpringStiffness(BACK_SPRING_STIFFNESS, speed)
  return unveilIn(spring(dampingRatio = 1f, stiffness = stiffness), initialColor = PeekScrim) togetherWith
    slideOutHorizontally(
      spring(dampingRatio = 1f, stiffness = stiffness, visibilityThreshold = IntOffset.VisibilityThreshold),
    ) { width -> direction * width }
}

// Only the new card moves; the underlying screen stays in place.
private fun cardForward(speed: Float): ContentTransform {
  val duration = navigationDurationMillis(speed, 300)
  return (
    scaleIn(tween(duration, easing = NavigationEnterEasing), initialScale = CARD_PREVIEW_SCALE) +
      fadeIn(tween(duration * 2 / 3, easing = NavigationEnterEasing))
  ) togetherWith veilOut(tween(duration, easing = LinearEasing), targetColor = CardScrim)
}

private fun cardGesture(): ContentTransform =
  unveilIn(tween(GESTURE_SPAN_MILLIS, easing = LinearEasing), initialColor = CardScrim) togetherWith
    scaleOut(
      tween(GESTURE_SPAN_MILLIS, easing = LinearOutSlowInEasing),
      targetScale = CARD_PREVIEW_SCALE,
      transformOrigin = TransformOrigin.Center,
    )

private fun cardFinish(speed: Float): ContentTransform {
  val duration = navigationDurationMillis(speed, 280)
  return unveilIn(tween(duration, easing = LinearOutSlowInEasing), initialColor = CardScrim) togetherWith
    (
      scaleOut(
        tween(duration, easing = NavigationEnterEasing),
        targetScale = CARD_EXIT_SCALE,
        transformOrigin = TransformOrigin.Center,
      ) +
        fadeOut(tween(duration / 2, delayMillis = duration / 2, easing = LinearOutSlowInEasing))
    )
}

/**
 * Navigation 3 previews a back gesture with the predictive spec but finishes it with the pop spec,
 * which is not told the gesture's edge. The pop spec looks the gesture up here, so the screen keeps
 * moving the same way and both specs agree on the scenes' transparency.
 */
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

/**
 * Rounds and lifts a leaving screen. [fraction] fades the treatment in and out so the page
 * remains unchanged at rest.
 */
internal fun Modifier.backNavigationCard(
  view: View,
  fraction: () -> Float,
  fallbackRadiusPx: Float,
  elevationPx: Float,
  matchDisplayCorners: Boolean,
): Modifier =
  graphicsLayer {
    val amount = fraction()
    if (amount <= 0f) return@graphicsLayer
    val insets = if (matchDisplayCorners && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) view.rootWindowInsets else null

    fun radius(position: Int): Float {
      val corner =
        if (insets != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) insets.getRoundedCorner(position) else null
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
