package app.gyrolet.mpvrx.presentation.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import app.gyrolet.mpvrx.preferences.AppearancePreferences
import app.gyrolet.mpvrx.preferences.preference.collectAsState
import app.gyrolet.mpvrx.ui.player.AudioFormatInfo
import app.gyrolet.mpvrx.ui.player.controls.components.tvFocusHighlight
import org.koin.compose.koinInject

private val audioLogoGold = Color(0xFFFFD166)
private val audioLogoSilver = Color(0xFFDCEBFF)

@Composable
internal fun AudioFormatArtworkBadge(
  format: AudioFormatInfo?,
  modifier: Modifier = Modifier,
  onClick: (() -> Unit)? = null,
  onClickLabel: String? = null,
  isLoading: Boolean = false,
) {
  val logo = format?.artworkLogo ?: return
  val colorize by koinInject<AppearancePreferences>().colorizeMediaFormatBadges.collectAsState()
  val logoPainter = rememberAssetLogoPainter("audio_format_logos/${logo.asset}") ?: return
  val aspectRatio = logoPainter.intrinsicSize.width / logoPainter.intrinsicSize.height
  val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
  val animateSheen = colorize && lifecycleState.isAtLeast(Lifecycle.State.STARTED)
  val sheenProgress: State<Float>? =
    if (animateSheen) {
      val transition = rememberInfiniteTransition(label = "audioFormatSheen")
      transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec =
          infiniteRepeatable(
            animation = tween(durationMillis = 2_000, delayMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
          ),
        label = "audioFormatSilverSweep",
      )
    } else {
      null
    }
  val ink = if (colorize) audioLogoGold else MaterialTheme.colorScheme.onSurface
  val inkFilter = remember(ink) { ColorFilter.tint(ink) }
  val actionModifier =
    if (onClick != null) {
      Modifier
        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
        .tvFocusHighlight(MaterialTheme.shapes.small, enabled = !isLoading)
        .clickable(enabled = !isLoading, onClickLabel = onClickLabel, role = Role.Button, onClick = onClick)
    } else {
      Modifier
    }
  Box(modifier.then(actionModifier), contentAlignment = Alignment.BottomEnd) {
    Box(Modifier.padding(12.dp), contentAlignment = Alignment.Center) {
      Image(
        painter = logoPainter,
        contentDescription = format.details(stringResource(format.quality.labelRes)),
        contentScale = ContentScale.Fit,
        alpha = if (isLoading) 0.35f else 1f,
        colorFilter =
          when {
            logo.isMonochrome -> inkFilter
            !colorize -> GrayscaleLogoFilter
            else -> null
          },
        modifier =
          Modifier
            .size(MediaBadgeLogoHeight * aspectRatio, MediaBadgeLogoHeight)
            .then(if (sheenProgress != null) Modifier.silverLogoSweep(sheenProgress) else Modifier),
      )
      if (isLoading) {
        CircularProgressIndicator(modifier = Modifier.size(14.dp), color = ink, strokeWidth = 2.dp)
      }
    }
  }
}

private fun Modifier.silverLogoSweep(progress: State<Float>): Modifier =
  graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithCache {
      val width = maxOf(10.dp.toPx(), size.width * 0.46f)
      val tilt = 0.4f
      // Include the diagonal's overhang so both edges of the moving band are transparent.
      val bandSize = Size(width * (1f + tilt * tilt) + size.height * tilt, size.height)
      val sheen =
        Brush.linearGradient(
          0f to Color.Transparent,
          0.25f to audioLogoSilver.copy(alpha = 0.25f),
          0.43f to audioLogoSilver.copy(alpha = 0.48f),
          0.5f to Color.White.copy(alpha = 0.64f),
          0.58f to audioLogoSilver.copy(alpha = 0.48f),
          0.78f to audioLogoSilver.copy(alpha = 0.25f),
          1f to Color.Transparent,
          start = Offset.Zero,
          end = Offset(width, -width * tilt),
        )
      onDrawWithContent {
        drawContent()
        val fraction = progress.value
        if (fraction > 0f && fraction < 1f) {
          translate(left = fraction * (size.width + bandSize.width) - bandSize.width) {
            drawRect(sheen, size = bandSize, blendMode = BlendMode.SrcAtop)
          }
        }
      }
    }
