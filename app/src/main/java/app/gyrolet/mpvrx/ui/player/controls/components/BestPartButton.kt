// SPDX-License-Identifier: AGPL-3.0-or-later
package app.gyrolet.mpvrx.ui.player.controls.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import app.gyrolet.mpvrx.R
import app.gyrolet.mpvrx.ui.components.AppToast
import app.gyrolet.mpvrx.ui.icons.Icon
import app.gyrolet.mpvrx.ui.icons.Icons
import app.gyrolet.mpvrx.ui.player.BestPartSource
import app.gyrolet.mpvrx.ui.player.MusicBestPart
import app.gyrolet.mpvrx.ui.player.PlaybackSession
import app.gyrolet.mpvrx.ui.player.PlayerViewModel
import app.gyrolet.mpvrx.ui.theme.spacing
import app.gyrolet.mpvrx.ui.utils.rememberAppHaptics
import kotlinx.coroutines.launch

@Composable
internal fun BestPartMetadataStack(
  bestPart: @Composable () -> Unit,
  modifier: Modifier = Modifier,
  lyricsPreview: (@Composable () -> Unit)? = null,
  metadata: @Composable () -> Unit,
) {
  val buttonSpacing = MaterialTheme.spacing.extraSmall
  Layout(
    modifier = modifier.fillMaxWidth(),
    content = {
      Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { bestPart() }
      Box { metadata() }
      if (lyricsPreview != null) Box { lyricsPreview() }
    },
  ) { measurables, constraints ->
    // Measure the metadata first so a short landscape window never loses the title or track actions.
    val (buttonSlot, metadataSlot) = measurables
    val details = metadataSlot.measure(constraints.copy(minHeight = 0))
    val loose = constraints.copy(minWidth = 0, minHeight = 0, maxHeight = Constraints.Infinity)
    val gap = buttonSpacing.roundToPx()
    val spareHeight = constraints.maxHeight - details.height
    val button = buttonSlot.measure(loose).takeIf { it.height + gap <= spareHeight }
    val detailsTop = button?.let { it.height + gap } ?: 0
    val lyrics = measurables.getOrNull(2)?.measure(loose)?.takeIf { it.height <= spareHeight - detailsTop }
    val height = constraints.constrainHeight(detailsTop + details.height + (lyrics?.height ?: 0))
    layout(details.width, height) {
      button?.placeRelative(0, 0)
      details.placeRelative(0, detailsTop)
      lyrics?.placeRelative(0, detailsTop + details.height)
    }
  }
}

@Composable
internal fun BestPartButton(
  viewModel: PlayerViewModel,
  generation: Long,
  durationMs: Long,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val haptics = rememberAppHaptics()
  var resolving by remember(generation) { mutableStateOf(false) }
  var replay by remember(generation) { mutableStateOf<MusicBestPart?>(null) }

  Surface(
    onClick = {
      if (!resolving) {
        resolving = true
        scope.launch {
          try {
            val part = replay ?: viewModel.resolveMusicBestPart(generation, durationMs)
            if (PlaybackSession.state.value.generation != generation) return@launch
            if (part == null || !viewModel.jumpToBestPart(generation, part)) {
              AppToast.warning(context, context.getString(R.string.music_best_part_unavailable))
              return@launch
            }
            if (part.source == BestPartSource.REPLAY) replay = part
            val message =
              when (part.source) {
                BestPartSource.REPLAY -> R.string.music_best_part_replay
                BestPartSource.CHORUS -> R.string.music_best_part_chorus
                BestPartSource.ESTIMATE -> R.string.music_best_part_estimate
              }
            haptics.confirm()
            AppToast.success(context, context.getString(message, viewModel.formatTimestamp(part.timeMs / 1_000.0)))
          } finally {
            resolving = false
          }
        }
      }
    },
    modifier = Modifier.tvFocusHighlight(CircleShape, enabled = !resolving, clipToShape = false),
    enabled = !resolving,
    shape = CircleShape,
    color = MaterialTheme.colorScheme.secondaryContainer,
    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
  ) {
    Row(
      modifier = Modifier.heightIn(min = 32.dp).padding(horizontal = 12.dp, vertical = 4.dp),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      if (resolving) {
        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
      } else {
        Icon(Icons.RoundedFilled.AutoAwesome, contentDescription = null, modifier = Modifier.size(14.dp))
      }
      Text(stringResource(R.string.music_best_part), style = MaterialTheme.typography.labelMedium)
    }
  }
}
