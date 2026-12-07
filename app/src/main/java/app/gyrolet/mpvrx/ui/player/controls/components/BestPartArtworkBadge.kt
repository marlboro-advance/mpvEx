// SPDX-License-Identifier: AGPL-3.0-or-later
package app.gyrolet.mpvrx.ui.player.controls.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.gyrolet.mpvrx.R
import app.gyrolet.mpvrx.presentation.components.AudioFormatArtworkBadge
import app.gyrolet.mpvrx.ui.components.AppToast
import app.gyrolet.mpvrx.ui.player.AudioFormatInfo
import app.gyrolet.mpvrx.ui.player.BestPartSource
import app.gyrolet.mpvrx.ui.player.MusicBestPart
import app.gyrolet.mpvrx.ui.player.PlaybackSession
import app.gyrolet.mpvrx.ui.player.PlayerViewModel
import app.gyrolet.mpvrx.ui.utils.rememberAppHaptics
import kotlinx.coroutines.launch

@Composable
internal fun BestPartArtworkBadge(
  format: AudioFormatInfo?,
  viewModel: PlayerViewModel,
  generation: Long,
  durationMs: Long,
  enabled: Boolean,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val haptics = rememberAppHaptics()
  var resolving by remember(generation) { mutableStateOf(false) }
  var replay by remember(generation) { mutableStateOf<MusicBestPart?>(null) }

  fun jump() {
    if (resolving) return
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

  AudioFormatArtworkBadge(
    format = format,
    modifier = modifier,
    onClick = if (enabled) ::jump else null,
    onClickLabel = stringResource(R.string.music_best_part),
    isLoading = enabled && resolving,
  )
}
