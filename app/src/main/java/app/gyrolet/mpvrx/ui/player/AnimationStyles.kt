/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.ui.player

import android.os.SystemClock
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import app.gyrolet.mpvrx.ui.theme.AppMotion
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

  /** A light tint fades off the picture. */
  FadeDark("Fade"),

  /** Letterbox bars clear the edges of the picture. */
  CinemaBars("Cinematic"),

  /** A soft-edged circle opens from the centre. */
  Iris("Iris"),

  /** A black curtain rises off the picture. */
  SlideUp("Curtain"),
}

/**
 * How screens open, close and switch tabs. A back gesture previews the same motion a Back press
 * plays, so this is also the predictive back animation.
 */
enum class BackAnimationStyle(
  val displayName: String,
) {
  /** The leaving screen shrinks away while the next one slides in and fades up (PixelPlayer). */
  Expressive("Expressive"),

  /** Back slides the screen away to uncover the dimmed previous one (Telegram). */
  Peek("Peek"),

  /** Screens cross-fade in place. */
  SoftFade("Soft fade"),
}

// ────────────────────────────────────────────────────────────────────────────
// Controls enter / exit helpers
// ────────────────────────────────────────────────────────────────────────────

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
  enterMs: Int,
  slide: (FiniteAnimationSpec<IntOffset>) -> EnterTransition,
): EnterTransition {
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
  exitMs: Int,
  slide: (FiniteAnimationSpec<IntOffset>) -> ExitTransition,
): ExitTransition {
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

internal class PlayerControlsMotion(
  private val style: ControlsAnimationStyle,
  speedMultiplier: Float,
) {
  class Transition(
    val enter: EnterTransition,
    val exit: ExitTransition,
  )

  private val speed = animationSpeedMultiplier(speedMultiplier)
  val enterMs = (CONTROLS_ENTER_BASE_MS * speed).toInt().coerceAtLeast(30)
  val exitMs = (CONTROLS_EXIT_BASE_MS * speed).toInt().coerceAtLeast(50)

  val left by lazy(LazyThreadSafetyMode.NONE) { horizontal { -it } }
  val right by lazy(LazyThreadSafetyMode.NONE) { horizontal { it } }
  val top by lazy(LazyThreadSafetyMode.NONE) { vertical { -it } }
  val bottom by lazy(LazyThreadSafetyMode.NONE) { vertical { it } }
  val center by lazy(LazyThreadSafetyMode.NONE) { vertical { 0 } }

  private fun horizontal(offset: (Int) -> Int): Transition =
    if (style == ControlsAnimationStyle.None) {
      NoMotion
    } else {
      Transition(
        controlsEnter(style, enterMs) { slideInHorizontally(it, offset) },
        controlsExit(style, exitMs) { slideOutHorizontally(it, offset) },
      )
    }

  private fun vertical(offset: (Int) -> Int): Transition =
    if (style == ControlsAnimationStyle.None) {
      NoMotion
    } else {
      Transition(
        controlsEnter(style, enterMs) { slideInVertically(it, offset) },
        controlsExit(style, exitMs) { slideOutVertically(it, offset) },
      )
    }

  private companion object {
    val NoMotion = Transition(EnterTransition.None, ExitTransition.None)
  }
}

// ────────────────────────────────────────────────────────────────────────────
// Video-open animation overlay
// ────────────────────────────────────────────────────────────────────────────

private val RevealEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
private const val MAX_OPENING_EFFECT_MS = 320

private fun animationSpeedMultiplier(speed: Float): Float =
  speed.takeIf { it.isFinite() }?.coerceIn(0.25f, 2.5f) ?: 1f

internal fun VideoOpenAnimation.revealDurationMillis(speedMultiplier: Float): Int {
  val duration =
    when (this) {
      VideoOpenAnimation.FadeDark -> 160
      VideoOpenAnimation.CinemaBars -> 260
      VideoOpenAnimation.Iris -> 240
      VideoOpenAnimation.SlideUp -> 200
      VideoOpenAnimation.None -> 0
    }
  return (duration * animationSpeedMultiplier(speedMultiplier)).roundToInt().coerceAtMost(MAX_OPENING_EFFECT_MS)
}

internal fun videoOpenRevealProgress(
  playbackStartedAtMs: Long,
  nowMs: Long,
  durationMs: Int,
): Float =
  if (durationMs <= 0) 1f else ((nowMs - playbackStartedAtMs).toFloat() / durationMs).coerceIn(0f, 1f)

/**
 * Adds a short effect over a visible picture, never a cover while mpv is loading. Measuring from
 * the native restart also prevents late composition or a window reattach from replaying the effect.
 */
@Composable
internal fun VideoOpenAnimationOverlay(
  style: VideoOpenAnimation,
  speedMultiplier: Float,
  playbackStartedAtMs: Long?,
) {
  if (style == VideoOpenAnimation.None || playbackStartedAtMs == null || AppMotion.playerReducedMotion()) return
  val duration = style.revealDurationMillis(speedMultiplier)
  val reveal =
    remember(playbackStartedAtMs, duration) {
      mutableFloatStateOf(videoOpenRevealProgress(playbackStartedAtMs, SystemClock.elapsedRealtime(), duration))
    }
  val visible by remember(reveal) { derivedStateOf { reveal.floatValue < 1f } }
  if (!visible) return

  LaunchedEffect(reveal) {
    while (reveal.floatValue < 1f) {
      withFrameNanos {
        reveal.floatValue = videoOpenRevealProgress(playbackStartedAtMs, SystemClock.elapsedRealtime(), duration)
      }
    }
  }
  Canvas(Modifier.fillMaxSize()) {
    val progress = RevealEasing.transform(reveal.floatValue)
    if (progress < 1f && size.width > 0f && size.height > 0f) {
      when (style) {
        VideoOpenAnimation.FadeDark -> drawRect(Color.Black.copy(alpha = 0.35f * (1f - progress)))

        VideoOpenAnimation.CinemaBars -> {
          val barHeight = size.height * 0.14f * (1f - progress)
          drawRect(Color.Black, size = Size(size.width, barHeight))
          drawRect(Color.Black, topLeft = Offset(0f, size.height - barHeight), size = Size(size.width, barHeight))
        }

        VideoOpenAnimation.Iris -> {
          val diagonal = hypot(size.width / 2f, size.height / 2f)
          val feather = minOf(32.dp.toPx(), diagonal * 0.2f)
          val radius = lerp(diagonal * 0.6f, diagonal + feather, progress)
          drawRect(
            Brush.radialGradient(
              0f to Color.Transparent,
              (radius - feather) / radius to Color.Transparent,
              1f to Color.Black.copy(alpha = 0.65f),
              center = center,
              radius = radius,
            ),
          )
        }

        VideoOpenAnimation.SlideUp -> {
          val edge = minOf(40.dp.toPx(), size.height * 0.08f)
          val bottom = lerp(size.height * 0.22f, -edge, progress)
          if (bottom > 0f) drawRect(Color.Black, size = Size(size.width, bottom))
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
