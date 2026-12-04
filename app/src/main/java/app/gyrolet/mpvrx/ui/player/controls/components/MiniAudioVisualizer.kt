package app.gyrolet.mpvrx.ui.player.controls.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.gyrolet.mpvrx.ui.utils.LocalNavigationPageActive
import kotlinx.coroutines.flow.collectLatest

/**
 * A sleek mini audio visualizer bar indicator that animates when playing
 * and pauses smoothly at resting height when playback is paused. Bars on a navigation page that
 * is not being shown rest as well.
 */
@Composable
fun MiniAudioVisualizer(
  isPlaying: Boolean,
  modifier: Modifier = Modifier,
  color: Color = MaterialTheme.colorScheme.primary,
  barCount: Int = 3,
  barWidth: Dp = 2.5.dp,
  barSpacing: Dp = 2.dp,
) {
  val infiniteTransition = rememberInfiniteTransition(label = "mini_visualizer_bars")
  val isAnimating = isPlaying && LocalNavigationPageActive.current

  val bar1Target =
    if (isAnimating) {
      infiniteTransition.animateFloat(
        initialValue = 0.2f,
        targetValue = 0.95f,
        animationSpec =
          infiniteRepeatable(
            animation = tween(durationMillis = 480, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
          ),
        label = "bar_1",
      )
    } else {
      remember { mutableFloatStateOf(0.3f) }
    }

  val bar2Target =
    if (isAnimating) {
      infiniteTransition.animateFloat(
        initialValue = 0.4f,
        targetValue = 1.0f,
        animationSpec =
          infiniteRepeatable(
            animation = tween(durationMillis = 620, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
          ),
        label = "bar_2",
      )
    } else {
      remember { mutableFloatStateOf(0.65f) }
    }

  val bar3Target =
    if (isAnimating) {
      infiniteTransition.animateFloat(
        initialValue = 0.2f,
        targetValue = 0.85f,
        animationSpec =
          infiniteRepeatable(
            animation = tween(durationMillis = 400, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
          ),
        label = "bar_3",
      )
    } else {
      remember { mutableFloatStateOf(0.25f) }
    }

  val bar4Target =
    if (isAnimating) {
      infiniteTransition.animateFloat(
        initialValue = 0.3f,
        targetValue = 0.75f,
        animationSpec =
          infiniteRepeatable(
            animation = tween(durationMillis = 540, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
          ),
        label = "bar_4",
      )
    } else {
      remember { mutableFloatStateOf(0.45f) }
    }

  // The bars move every frame while playing; reading them only while drawing redraws this
  // indicator without recomposing it.
  val anims =
    listOf(
      rememberSmoothedLevel(bar1Target),
      rememberSmoothedLevel(bar2Target),
      rememberSmoothedLevel(bar3Target),
      rememberSmoothedLevel(bar4Target),
    )

  Canvas(modifier = modifier) {
    val count = barCount.coerceIn(2, 4)
    val widthPx = barWidth.toPx()
    val spacingPx = barSpacing.toPx()
    val totalWidth = count * widthPx + (count - 1) * spacingPx
    val startX = (size.width - totalWidth) / 2f
    val cornerRadius = CornerRadius(widthPx / 2f, widthPx / 2f)

    for (i in 0 until count) {
      val barHeightFraction = anims[i % anims.size].value.coerceIn(0.15f, 1f)
      val barHeight = size.height * barHeightFraction
      val x = startX + i * (widthPx + spacingPx)
      val y = size.height - barHeight

      drawRoundRect(
        color = color,
        topLeft = Offset(x, y),
        size = Size(widthPx, barHeight),
        cornerRadius = cornerRadius,
      )
    }
  }
}

/**
 * Follows [target] with the same default spring animateFloatAsState uses, but observes it outside
 * composition so a target that changes every frame does not recompose the caller.
 */
@Composable
private fun rememberSmoothedLevel(target: State<Float>): State<Float> {
  val level = remember { Animatable(Snapshot.withoutReadObservation { target.value }) }
  LaunchedEffect(target) {
    snapshotFlow { target.value }.collectLatest { level.animateTo(it) }
  }
  return level.asState()
}
