/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.ui.player

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import app.gyrolet.mpvrx.ui.theme.AppMotion
import kotlinx.coroutines.delay
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.roundToInt

/** How the player controls appear and disappear. */
enum class ControlsAnimationStyle(
  val displayName: String,
) {
  /** Controls slide in from their edges while fading. */
  Default("Slide"),

  /** Controls fade in place. */
  Minimal("Fade"),

  /** Controls grow out of a slight zoom on a soft spring. */
  Cinematic("Cinematic"),

  /** Controls slide in from their edges and settle with a light overshoot. */
  SpringBounce("Bounce"),

  /** Controls appear and disappear at once. */
  None("Off"),
}

/** How a video is revealed once it starts. */
enum class VideoOpenAnimation(
  val displayName: String,
) {
  None("Off"),

  /** The picture fades up from black. */
  FadeDark("Fade"),

  /** Black bars part from the centre to a widescreen letterbox, hold, then leave. */
  CinemaBars("Cinematic"),

  /** A soft-edged circle opens from the centre. */
  Iris("Iris"),

  /** A black curtain rises off the picture. */
  SlideUp("Curtain"),
}

/** Whether the selected open animation should still cover the player for the current load. */
data class VideoOpenAnimationState(
  val loadToken: Long = 0L,
  val isWaitingForVideo: Boolean = true,
  /** mpv started playback, so the first frame is on screen. */
  val firstFrameShown: Boolean = false,
)

/**
 * How screens open, close and switch tabs. A back gesture previews the same motion a Back press
 * plays, so this is also the predictive back animation.
 */
enum class BackAnimationStyle(
  val displayName: String,
) {
  /** The leaving screen shrinks away while the next one slides in and fades up (PixelPlayer). */
  Expressive("Expressive"),

  /** Back drags the screen away with the finger to uncover the dimmed previous one (Telegram). */
  Peek("Peek"),

  /** Back shrinks the screen into a centered card, then fades it away. */
  Card("Card"),

  /** Screens cross-fade in place. */
  SoftFade("Soft fade"),
}

// ────────────────────────────────────────────────────────────────────────────
// Controls enter / exit helpers
// ────────────────────────────────────────────────────────────────────────────

// Callers pass these durations scaled by the Animation speed setting.
private const val CONTROLS_ENTER_BASE_MS = 100f
private const val CONTROLS_EXIT_BASE_MS = 300f

// Springs follow Animation speed like the tweens: half the duration needs four times the stiffness.
private fun controlsStiffness(
  base: Float,
  durationMs: Int,
  baseMs: Float,
): Float {
  val scale = (durationMs / baseMs).coerceIn(0.25f, 2.5f)
  return base / (scale * scale)
}

private fun controlsEnter(
  style: ControlsAnimationStyle,
  reduceMotion: Boolean,
  enterMs: Int,
  slide: (FiniteAnimationSpec<IntOffset>) -> EnterTransition,
): EnterTransition {
  if (reduceMotion) return EnterTransition.None
  val fade = tween<Float>(durationMillis = enterMs, easing = LinearOutSlowInEasing)
  return when (style) {
    ControlsAnimationStyle.Default ->
      slide(tween(durationMillis = enterMs, easing = LinearOutSlowInEasing)) + fadeIn(fade)

    ControlsAnimationStyle.Minimal -> fadeIn(fade)

    ControlsAnimationStyle.Cinematic -> {
      val stiffness = controlsStiffness(AppMotion.Spatial.Expressive.stiffness, enterMs, CONTROLS_ENTER_BASE_MS)
      scaleIn(
        spring(dampingRatio = AppMotion.Spatial.Expressive.dampingRatio, stiffness = stiffness),
        initialScale = 0.94f,
      ) + fadeIn(spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = stiffness))
    }

    ControlsAnimationStyle.SpringBounce ->
      slide(
        spring(
          dampingRatio = Spring.DampingRatioLowBouncy,
          stiffness = controlsStiffness(380f, enterMs, CONTROLS_ENTER_BASE_MS),
          visibilityThreshold = IntOffset.VisibilityThreshold,
        ),
      ) +
        fadeIn(
          spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = controlsStiffness(AppMotion.Spatial.Snappy.stiffness, enterMs, CONTROLS_ENTER_BASE_MS),
          ),
        )

    ControlsAnimationStyle.None -> EnterTransition.None
  }
}

private fun controlsExit(
  style: ControlsAnimationStyle,
  reduceMotion: Boolean,
  exitMs: Int,
  slide: (FiniteAnimationSpec<IntOffset>) -> ExitTransition,
): ExitTransition {
  if (reduceMotion) return ExitTransition.None
  val fade = tween<Float>(durationMillis = exitMs, easing = FastOutSlowInEasing)
  return when (style) {
    ControlsAnimationStyle.Default ->
      slide(tween(durationMillis = exitMs, easing = FastOutSlowInEasing)) + fadeOut(fade)

    ControlsAnimationStyle.Minimal -> fadeOut(fade)

    ControlsAnimationStyle.Cinematic -> {
      val stiffness = controlsStiffness(AppMotion.Spatial.Expressive.stiffness, exitMs, CONTROLS_EXIT_BASE_MS)
      scaleOut(
        spring(dampingRatio = AppMotion.Spatial.Expressive.dampingRatio, stiffness = stiffness),
        targetScale = 0.94f,
      ) + fadeOut(spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = stiffness))
    }

    ControlsAnimationStyle.SpringBounce -> {
      val stiffness = controlsStiffness(AppMotion.Spatial.Standard.stiffness, exitMs, CONTROLS_EXIT_BASE_MS)
      slide(
        spring(
          dampingRatio = AppMotion.Spatial.Standard.dampingRatio,
          stiffness = stiffness,
          visibilityThreshold = IntOffset.VisibilityThreshold,
        ),
      ) + fadeOut(spring(dampingRatio = AppMotion.Spatial.Standard.dampingRatio, stiffness = stiffness))
    }

    ControlsAnimationStyle.None -> ExitTransition.None
  }
}

/**
 * Build an [EnterTransition] for controls that have a *horizontal* natural direction.
 *
 * @param offsetX  lambda that returns the initial horizontal pixel offset (same convention as
 *                 [slideInHorizontally]).  Ignored for styles that don't slide horizontally.
 */
fun buildControlsEnterH(
  style: ControlsAnimationStyle,
  reduceMotion: Boolean,
  enterMs: Int,
  offsetX: (fullWidth: Int) -> Int,
): EnterTransition = controlsEnter(style, reduceMotion, enterMs) { spec -> slideInHorizontally(spec, offsetX) }

fun buildControlsExitH(
  style: ControlsAnimationStyle,
  reduceMotion: Boolean,
  exitMs: Int,
  offsetX: (fullWidth: Int) -> Int,
): ExitTransition = controlsExit(style, reduceMotion, exitMs) { spec -> slideOutHorizontally(spec, offsetX) }

/**
 * Build an [EnterTransition] for controls that have a *vertical* natural direction.
 *
 * @param offsetY  lambda returning the initial vertical pixel offset.
 */
fun buildControlsEnterV(
  style: ControlsAnimationStyle,
  reduceMotion: Boolean,
  enterMs: Int,
  offsetY: (fullHeight: Int) -> Int,
): EnterTransition = controlsEnter(style, reduceMotion, enterMs) { spec -> slideInVertically(spec, offsetY) }

fun buildControlsExitV(
  style: ControlsAnimationStyle,
  reduceMotion: Boolean,
  exitMs: Int,
  offsetY: (fullHeight: Int) -> Int,
): ExitTransition = controlsExit(style, reduceMotion, exitMs) { spec -> slideOutVertically(spec, offsetY) }

// ────────────────────────────────────────────────────────────────────────────
// Video-open animation overlay
// ────────────────────────────────────────────────────────────────────────────

private val RevealEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
private val CurtainEasing = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)
private const val REVEAL_HOLD_MS = 90L

// A load that never shows a frame (an error, or audio without cover art) must not stay covered.
private const val FIRST_FRAME_TIMEOUT_MS = 1_500L
private const val CINEMA_LETTERBOX = 0.12f

private fun VideoOpenAnimation.revealMillis(): Int =
  when (this) {
    VideoOpenAnimation.FadeDark -> 450
    VideoOpenAnimation.CinemaBars -> 1_400
    VideoOpenAnimation.Iris -> 800
    VideoOpenAnimation.SlideUp -> 750
    VideoOpenAnimation.None -> 0
  }

/**
 * Covers the player in black while media loads, then reveals the picture with the selected
 * [VideoOpenAnimation] once mpv shows the first frame. Draws nothing for [VideoOpenAnimation.None]
 * or with reduced motion.
 */
@Composable
fun VideoOpenAnimationOverlay(
  style: VideoOpenAnimation,
  speedMultiplier: Float,
  animationState: VideoOpenAnimationState,
) {
  if (style == VideoOpenAnimation.None || AppMotion.playerReducedMotion()) return
  val speed = speedMultiplier.takeIf { it.isFinite() }?.coerceIn(0.25f, 2.5f) ?: 1f

  key(animationState.loadToken) {
    // 0 covers the player; 1 has revealed it.
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(animationState.isWaitingForVideo, animationState.firstFrameShown) {
      if (animationState.isWaitingForVideo) return@LaunchedEffect
      delay(if (animationState.firstFrameShown) REVEAL_HOLD_MS else FIRST_FRAME_TIMEOUT_MS)
      reveal.animateTo(
        targetValue = 1f,
        animationSpec =
          tween(
            durationMillis = (style.revealMillis() * speed).roundToInt(),
            // The cinematic bars run their own phases over a linear timeline.
            easing = if (style == VideoOpenAnimation.CinemaBars) LinearEasing else RevealEasing,
          ),
      )
    }
    val revealed by remember { derivedStateOf { reveal.value >= 1f } }
    // A labeled return from this inline key can leave an invalid method in R8's input.
    if (!revealed) {
      Canvas(Modifier.fillMaxSize()) {
        val progress = reveal.value
        when (style) {
          VideoOpenAnimation.FadeDark -> drawRect(Color.Black.copy(alpha = 1f - progress))

          VideoOpenAnimation.CinemaBars -> {
            val barFraction =
              when {
                progress < 0.55f -> lerp(0.5f, CINEMA_LETTERBOX, RevealEasing.transform(progress / 0.55f))
                progress < 0.7f -> CINEMA_LETTERBOX
                else -> lerp(CINEMA_LETTERBOX, 0f, FastOutSlowInEasing.transform((progress - 0.7f) / 0.3f))
              }
            // Round outward so the two bars never leave a hairline between them while closed.
            val barHeight = ceil(size.height * barFraction)
            drawRect(Color.Black, size = Size(size.width, barHeight))
            drawRect(Color.Black, topLeft = Offset(0f, size.height - barHeight), size = Size(size.width, barHeight))
          }

          VideoOpenAnimation.Iris -> {
            val radius = progress * hypot(size.width / 2f, size.height / 2f)
            val feather = 32.dp.toPx()
            if (radius < 1f) {
              drawRect(Color.Black)
            } else {
              val clearUntil = ((radius - feather) / radius).coerceAtLeast(0f)
              drawRect(
                Brush.radialGradient(
                  0f to Color.Transparent,
                  clearUntil to Color.Transparent,
                  1f to Color.Black,
                  center = center,
                  radius = radius,
                ),
              )
            }
          }

          VideoOpenAnimation.SlideUp -> {
            val edge = 40.dp.toPx()
            val lift = CurtainEasing.transform(progress) * (size.height + edge)
            val bottom = size.height - lift
            if (bottom > 0f) drawRect(Color.Black, size = Size(size.width, bottom))
            // A soft hem keeps the rising edge from looking like a hard wipe.
            drawRect(
              Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = bottom, endY = bottom + edge),
              topLeft = Offset(0f, bottom),
              size = Size(size.width, edge),
            )
          }

          VideoOpenAnimation.None -> Unit
        }
      }
    }
  }
}
