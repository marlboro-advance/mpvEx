// SPDX-License-Identifier: AGPL-3.0-or-later
package app.gyrolet.mpvrx.ui.player.controls.components.sheets

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.gyrolet.mpvrx.R
import app.gyrolet.mpvrx.ui.components.AppToast
import app.gyrolet.mpvrx.ui.icons.Icon
import app.gyrolet.mpvrx.ui.icons.Icons
import app.gyrolet.mpvrx.ui.player.AudioAnalysisInput
import app.gyrolet.mpvrx.ui.player.AudioInfoFact
import app.gyrolet.mpvrx.ui.player.audioInfoKhz
import app.gyrolet.mpvrx.ui.player.audioInfoNumber
import app.gyrolet.mpvrx.ui.player.controls.components.tvFocusHighlight
import app.gyrolet.mpvrx.ui.player.scopes.AudioFileAnalysis
import app.gyrolet.mpvrx.ui.player.scopes.AudioScanAccumulator.Companion.SPECTRUM_FLOOR_DB
import app.gyrolet.mpvrx.ui.player.scopes.AudioScanAccumulator.Companion.SPECTRUM_ROWS
import app.gyrolet.mpvrx.ui.player.scopes.analyzeAudioFile
import app.gyrolet.mpvrx.ui.player.scopes.encodingLabel
import app.gyrolet.mpvrx.ui.theme.AppShapeScale
import app.gyrolet.mpvrx.utils.logging.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.math.abs

private const val TAG = "AudioInfoAnalysis"

@Composable
internal fun AudioInfoAnalysis(
  input: AudioAnalysisInput,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  var result by remember { mutableStateOf<AudioFileAnalysis?>(null) }
  var comparison by remember { mutableStateOf<AudioFileAnalysis?>(null) }
  var errorMessage by remember { mutableIntStateOf(0) }
  var analysisJob by remember { mutableStateOf<Job?>(null) }
  var comparing by remember { mutableStateOf(false) }
  var showHighResolution by remember { mutableStateOf(false) }

  fun scan(other: Uri? = null) {
    if (analysisJob != null) return
    val isComparison = other != null
    comparing = isComparison
    errorMessage = 0
    if (!isComparison) {
      comparison = null
    }
    analysisJob =
      scope.launch {
        try {
          val source =
            if (other != null) {
              AudioAnalysisInput(
                source = other.toString(),
                trackOrdinal = 0,
                durationSeconds = null,
                checkHighResolution = false,
              )
            } else {
              input
            }
          val analyzed = analyzeAudioFile(context, source)
          if (isComparison) comparison = analyzed else result = analyzed
        } catch (cancelled: CancellationException) {
          throw cancelled
        } catch (error: IOException) {
          Log.w(TAG, "Could not read audio for analysis", error)
          errorMessage = R.string.audio_info_scan_error
        } catch (error: RuntimeException) {
          Log.w(TAG, "Could not decode audio for analysis", error)
          errorMessage = R.string.audio_info_scan_error
        } finally {
          analysisJob = null
          comparing = false
        }
      }
  }

  val comparePicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) {
        if (uri.toString() == input.source) {
          errorMessage = R.string.audio_info_compare_same
        } else {
          scan(uri)
        }
      }
    }

  Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Surface(shape = AppShapeScale.largeIncreased, color = playerSheetSelectionColor(false)) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(stringResource(R.string.audio_info_scan_title), style = MaterialTheme.typography.titleMedium)
        Text(
          stringResource(R.string.audio_info_scan_description),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (analysisJob != null) {
          Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            Text(
              text =
                stringResource(
                  if (comparing) R.string.audio_info_compare_loading else R.string.audio_info_scanning,
                ),
              modifier = Modifier.weight(1f),
              style = MaterialTheme.typography.bodyMedium,
            )
            TextButton(onClick = { analysisJob?.cancel() }) {
              Text(stringResource(R.string.generic_cancel))
            }
          }
        } else {
          FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(
              onClick = { scan() },
              modifier = Modifier.tvFocusHighlight(AppShapeScale.large),
              shape = AppShapeScale.large,
            ) {
              val label = if (result == null) R.string.audio_info_scan else R.string.audio_info_rescan
              Text(stringResource(label))
            }
            if (result != null) {
              TextButton(
                onClick = { comparePicker.launch(arrayOf("audio/*", "application/ogg")) },
                modifier = Modifier.tvFocusHighlight(AppShapeScale.large),
              ) {
                Text(stringResource(R.string.audio_info_compare))
              }
            }
          }
        }
        if (errorMessage != 0) {
          Text(
            stringResource(errorMessage),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
          )
        }
      }
    }
    val analyzed = result
    if (analyzed != null) {
      AudioScanFacts(analyzed)
      AudioSpectrogramCard(analyzed)
      comparison?.let { AudioComparisonCard(analyzed, it) }
    }
    if (input.checkHighResolution) {
      Surface(shape = AppShapeScale.largeIncreased, color = playerSheetSelectionColor(false)) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Text(stringResource(R.string.audio_info_hires_check), style = MaterialTheme.typography.titleMedium)
          Text(
            stringResource(R.string.audio_info_hires_description),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          if (analyzed != null && showHighResolution) {
            val energy = analyzed.highFrequencyDb
            Text(
              text =
                when {
                  energy == null -> stringResource(R.string.audio_info_hires_unavailable)
                  !energy.isFinite() -> stringResource(R.string.audio_info_hires_none)
                  else -> stringResource(R.string.audio_info_hires_energy, context.audioInfoNumber(energy, 1))
                },
              style = MaterialTheme.typography.bodyMedium,
            )
          }
          Button(
            onClick = {
              showHighResolution = true
              if (analyzed == null) scan()
            },
            enabled = analysisJob == null,
            modifier = Modifier.tvFocusHighlight(AppShapeScale.large, enabled = analysisJob == null),
            shape = AppShapeScale.large,
          ) {
            Text(stringResource(R.string.audio_info_hires_run))
          }
        }
      }
    }
  }
}

@Composable
private fun AudioScanFacts(result: AudioFileAnalysis) {
  val context = LocalContext.current
  val analyzedFacts =
    listOfNotNull(
      AudioInfoFact(R.string.media_info_stat_sample_rate, context.audioInfoKhz(result.format.sampleRate.toDouble())),
      AudioInfoFact(R.string.audio_info_decoded_format, stringResource(result.format.encodingLabel())),
      AudioInfoFact(
        R.string.media_info_stat_channels,
        context.resources.getQuantityString(
          R.plurals.audio_info_channel_count,
          result.format.channelCount,
          result.format.channelCount,
        ),
      ),
      AudioInfoFact(R.string.audio_info_sample_peak, context.formatDbfs(result.peakDb)),
      AudioInfoFact(R.string.audio_info_rms, context.formatDbfs(result.rmsDb)),
      result.crestDb?.let {
        AudioInfoFact(R.string.audio_info_crest, stringResource(R.string.audio_info_db, context.audioInfoNumber(it, 2)))
      },
      AudioInfoFact(R.string.audio_info_full_scale_samples, context.audioInfoNumber(result.fullScaleSamples)),
      AudioInfoFact(R.string.audio_info_samples, context.audioInfoNumber(result.samples)),
    )
  SelectionContainer {
    AudioInfoRows(analyzedFacts)
  }
}

@Composable
private fun AudioSpectrogramCard(result: AudioFileAnalysis) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  var channel by remember(result) { mutableIntStateOf(0) }
  var saving by remember { mutableStateOf(false) }
  val colors = MaterialTheme.colorScheme
  val bitmap =
    remember(result, channel, colors.primary, colors.tertiary) {
      spectrogramBitmap(result.spectrogram[channel], result.spectrumWidth, colors.primary, colors.tertiary)
    }
  val image = remember(bitmap) { bitmap.asImageBitmap() }
  val savePicture =
    rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
      if (uri != null) {
        saving = true
        scope.launch {
          try {
            withContext(Dispatchers.IO) {
              val output = context.contentResolver.openOutputStream(uri) ?: throw IOException("No document stream")
              output.use {
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) throw IOException("PNG encoding failed")
              }
            }
            AppToast.success(context, context.getString(R.string.audio_info_spectrogram_saved))
          } catch (error: IOException) {
            Log.w(TAG, "Could not save spectrogram", error)
            AppToast.error(context, context.getString(R.string.audio_info_spectrogram_save_failed))
          } catch (error: SecurityException) {
            Log.w(TAG, "No permission to write spectrogram", error)
            AppToast.error(context, context.getString(R.string.audio_info_spectrogram_save_failed))
          } finally {
            saving = false
          }
        }
      }
    }
  Surface(shape = AppShapeScale.largeIncreased, color = playerSheetSelectionColor(false)) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Text(stringResource(R.string.audio_info_spectrogram), style = MaterialTheme.typography.titleMedium)
      if (result.spectrogram.size > 1) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          result.spectrogram.indices.forEach { index ->
            FilterChip(
              selected = channel == index,
              onClick = { channel = index },
              label = { Text(stringResource(R.string.audio_info_channel_index, index + 1)) },
            )
          }
        }
      }
      Text(
        text = context.audioInfoKhz(result.format.sampleRate / 2.0),
        color = colors.onSurfaceVariant,
        style = MaterialTheme.typography.labelSmall,
      )
      Image(
        bitmap = image,
        contentDescription = stringResource(R.string.audio_info_spectrogram),
        modifier = Modifier.fillMaxWidth().height(146.dp),
        contentScale = ContentScale.FillBounds,
      )
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(stringResource(R.string.audio_info_zero_hz), style = MaterialTheme.typography.labelSmall)
        Text(DateUtils.formatElapsedTime(result.durationSeconds.toLong()), style = MaterialTheme.typography.labelSmall)
      }
      TextButton(
        onClick = { savePicture.launch("mpvRx-spectrogram.png") },
        enabled = !saving,
        modifier = Modifier.tvFocusHighlight(AppShapeScale.large, enabled = !saving),
      ) {
        Icon(Icons.RoundedFilled.Download, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
        Text(stringResource(R.string.audio_info_save_spectrogram))
      }
    }
  }
}

@Composable
private fun AudioComparisonCard(
  first: AudioFileAnalysis,
  other: AudioFileAnalysis,
) {
  val context = LocalContext.current
  Surface(shape = AppShapeScale.largeIncreased, color = playerSheetSelectionColor(false)) {
    Column(Modifier.fillMaxWidth()) {
      Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.audio_info_compare_title), style = MaterialTheme.typography.titleMedium)
        Text(
          stringResource(R.string.audio_info_compare_description),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      HorizontalDivider()
      AudioInfoRows(
        listOf(
          AudioInfoFact(
            R.string.media_info_stat_sample_rate,
            context.formatComparison(
              context.audioInfoKhz(first.format.sampleRate.toDouble()),
              context.audioInfoKhz(other.format.sampleRate.toDouble()),
            ),
          ),
          AudioInfoFact(
            R.string.media_info_stat_channels,
            context.formatComparison(
              context.audioInfoNumber(first.format.channelCount),
              context.audioInfoNumber(other.format.channelCount),
            ),
          ),
          AudioInfoFact(
            R.string.ui_duration,
            context.formatComparison(
              DateUtils.formatElapsedTime(first.durationSeconds.toLong()),
              DateUtils.formatElapsedTime(other.durationSeconds.toLong()),
            ),
          ),
          AudioInfoFact(
            R.string.audio_info_sample_peak,
            context.formatComparison(context.formatDbfs(first.peakDb), context.formatDbfs(other.peakDb)),
          ),
          AudioInfoFact(
            R.string.audio_info_rms,
            context.formatComparison(context.formatDbfs(first.rmsDb), context.formatDbfs(other.rmsDb)),
          ),
        ),
      )
    }
  }
}

private fun Context.formatComparison(
  first: String,
  other: String,
): String = getString(R.string.audio_info_compare_value, first, other)

private fun Context.formatDbfs(value: Double): String =
  if (value.isFinite()) {
    getString(R.string.audio_info_dbfs, audioInfoNumber(value, 2))
  } else {
    getString(R.string.audio_info_silence)
  }

private fun spectrogramBitmap(
  spectrum: FloatArray,
  width: Int,
  primary: Color,
  highlight: Color,
): Bitmap {
  val palette =
    IntArray(256) { index ->
      val strength = index / 255f
      if (strength < 0.65f) {
        lerp(Color(0xFF111019), primary, strength / 0.65f).toArgb()
      } else {
        lerp(primary, highlight, (strength - 0.65f) / 0.35f).toArgb()
      }
    }
  val colors =
    IntArray(width * SPECTRUM_ROWS) { index ->
      val y = SPECTRUM_ROWS - 1 - index / width
      val x = index % width
      val db = spectrum[x * SPECTRUM_ROWS + y]
      val color = ((db - SPECTRUM_FLOOR_DB) / abs(SPECTRUM_FLOOR_DB) * palette.lastIndex).toInt()
      palette[color.coerceIn(palette.indices)]
    }
  return Bitmap.createBitmap(colors, width, SPECTRUM_ROWS, Bitmap.Config.ARGB_8888)
}
