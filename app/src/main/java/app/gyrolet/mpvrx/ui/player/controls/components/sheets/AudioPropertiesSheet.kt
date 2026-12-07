// SPDX-License-Identifier: AGPL-3.0-or-later
package app.gyrolet.mpvrx.ui.player.controls.components.sheets

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.gyrolet.mpvrx.R
import app.gyrolet.mpvrx.presentation.components.PlayerSheet
import app.gyrolet.mpvrx.presentation.components.PlayerSheetAction
import app.gyrolet.mpvrx.presentation.components.PlayerSheetSectionHeader
import app.gyrolet.mpvrx.ui.components.AppToast
import app.gyrolet.mpvrx.ui.icons.Icon
import app.gyrolet.mpvrx.ui.icons.Icons
import app.gyrolet.mpvrx.ui.player.AudioInfoFact
import app.gyrolet.mpvrx.ui.player.AudioInfoReport
import app.gyrolet.mpvrx.ui.player.AudioInfoSection
import app.gyrolet.mpvrx.ui.player.AudioQuality
import app.gyrolet.mpvrx.ui.player.PlaybackPhase
import app.gyrolet.mpvrx.ui.player.PlaybackSession
import app.gyrolet.mpvrx.ui.player.addFact
import app.gyrolet.mpvrx.ui.player.audioInfoKhz
import app.gyrolet.mpvrx.ui.player.audioInfoNumber
import app.gyrolet.mpvrx.ui.player.controls.components.tvFocusHighlight
import app.gyrolet.mpvrx.ui.player.readAudioInfoReport
import app.gyrolet.mpvrx.ui.theme.AppConnectedControlShapeTokens
import app.gyrolet.mpvrx.ui.theme.AppConnectedShapeTokens
import app.gyrolet.mpvrx.ui.theme.ConnectedLayout
import app.gyrolet.mpvrx.ui.theme.fontFamilyForText
import app.gyrolet.mpvrx.ui.theme.rememberConnectedShape
import app.gyrolet.mpvrx.ui.theme.spacing
import app.gyrolet.mpvrx.utils.clipboard.SafeClipboard
import app.gyrolet.mpvrx.utils.logging.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val TAG = "AudioPropertiesSheet"

@Composable
internal fun AudioPropertiesSheet(
  onDismissRequest: () -> Unit,
  onOpenOutput: () -> Unit,
) {
  val context = LocalContext.current
  val lifecycle = LocalLifecycleOwner.current.lifecycle
  val playback by PlaybackSession.state.collectAsStateWithLifecycle()
  val selectedTrackId by PlaybackSession.propInt["current-tracks/audio/id"].collectAsStateWithLifecycle()
  val phase = playback.phase
  val loaded = phase == PlaybackPhase.READY || phase == PlaybackPhase.BACKGROUND
  var report by remember(playback.generation, selectedTrackId) { mutableStateOf<AudioInfoReport?>(null) }
  var isLoading by remember(playback.generation, selectedTrackId, phase) { mutableStateOf(loaded) }
  var outputFacts by remember { mutableStateOf(emptyList<AudioInfoFact>()) }
  val session = playback
  LaunchedEffect(context, lifecycle, session.generation, selectedTrackId, phase) {
    if (!loaded) {
      report = null
      return@LaunchedEffect
    }
    lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
      while (true) {
        val latest = readAudioInfoReport(context, session)
        if (latest != null) {
          outputFacts = withContext(Dispatchers.IO) { readAndroidOutputFacts(context) }
        }
        report = latest
        isLoading = false
        delay(2_000)
      }
    }
  }

  val visibleReport = report.takeIf { loaded }
  val subtitle =
    visibleReport
      ?.quality
      ?.takeUnless { it == AudioQuality.Unknown }
      ?.let { stringResource(it.labelRes) }
  val sections =
    visibleReport
      ?.let {
        val output = AudioInfoSection(R.string.pref_audio_output_title, outputFacts + it.output)
        it.sections + listOf(output) + listOfNotNull(it.metadata)
      }.orEmpty()
  var copyCount by remember(playback.generation, selectedTrackId) { mutableIntStateOf(0) }
  LaunchedEffect(copyCount) {
    if (copyCount > 0) {
      delay(2_000)
      copyCount = 0
    }
  }

  val sheetTitle = stringResource(R.string.audio_information_title)
  val copied = copyCount > 0
  val copyLabel = stringResource(if (copied) R.string.audio_info_report_copied else R.string.audio_info_copy_report)
  PlayerSheet(
    onDismissRequest = onDismissRequest,
    title = sheetTitle,
    subtitle = subtitle,
    actions = {
      if (sections.isNotEmpty()) {
        PlayerSheetAction(
          icon = if (copied) Icons.RoundedFilled.Check else Icons.RoundedFilled.ContentCopy,
          label = copyLabel,
          onClick = {
            val text =
              buildString {
                appendLine(sheetTitle)
                subtitle?.let { appendLine(it) }
                for (section in sections) {
                  appendLine()
                  appendLine(context.getString(section.title))
                  section.facts.forEach { appendLine("${context.getString(it.label)}: ${it.value}") }
                }
              }.trimEnd()
            try {
              SafeClipboard.copyPlainText(context, sheetTitle, text, showToast = false)
              copyCount++
            } catch (error: RuntimeException) {
              Log.w(TAG, "Could not copy audio report", error)
              AppToast.error(context, context.getString(R.string.audio_info_copy_failed))
            }
          },
        )
      }
      PlayerSheetAction(Icons.RoundedFilled.Close, stringResource(R.string.ui_close), onDismissRequest)
    },
  ) {
    val analysisInput = visibleReport?.analysisInput
    val sectionCount = sections.size + if (analysisInput != null) 1 else 0
    val cardColor = playerSheetSelectionColor(false)
    Column(
      modifier =
        Modifier
          .fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .padding(
            start = MaterialTheme.spacing.medium,
            top = MaterialTheme.spacing.smaller,
            end = MaterialTheme.spacing.medium,
            bottom = MaterialTheme.spacing.large,
          ),
      verticalArrangement = Arrangement.spacedBy(AppConnectedShapeTokens.spacing),
    ) {
      if (sections.isEmpty()) {
        Surface(
          modifier = Modifier.fillMaxWidth(),
          shape = rememberConnectedShape(0, 1, ConnectedLayout.Vertical),
          color = cardColor,
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            if (isLoading) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            Text(
              stringResource(if (isLoading) R.string.audio_info_loading else R.string.audio_info_unavailable),
              style = MaterialTheme.typography.bodyMedium,
            )
          }
        }
      } else {
        sections.forEachIndexed { index, section ->
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = rememberConnectedShape(index, sectionCount, ConnectedLayout.Vertical),
            color = cardColor,
          ) {
            AudioInfoGroup(
              section = section,
              onOpenOutput = onOpenOutput.takeIf { section.title == R.string.pref_audio_output_title },
            )
          }
        }
        analysisInput?.let { input ->
          key(playback.generation, selectedTrackId, input.source, input.trackOrdinal) {
            Surface(
              modifier = Modifier.fillMaxWidth(),
              shape = rememberConnectedShape(sections.size, sectionCount, ConnectedLayout.Vertical),
              color = cardColor,
            ) {
              Column {
                PlayerSheetSectionHeader(stringResource(R.string.audio_info_analysis))
                AudioInfoAnalysis(input)
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun AudioInfoGroup(
  section: AudioInfoSection,
  onOpenOutput: (() -> Unit)?,
) {
  Column {
    PlayerSheetSectionHeader(stringResource(section.title))
    if (section.facts.isNotEmpty()) {
      AudioInfoDivider()
      SelectionContainer {
        AudioInfoRows(section.facts)
      }
    }
    if (onOpenOutput != null) {
      AudioInfoDivider()
      val shape = rememberConnectedShape(1, 2, ConnectedLayout.Vertical, tokens = AppConnectedControlShapeTokens)
      Surface(
        onClick = onOpenOutput,
        modifier = Modifier.fillMaxWidth().tvFocusHighlight(shape),
        shape = shape,
        color = Color.Transparent,
      ) {
        Row(
          modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 10.dp),
          horizontalArrangement = Arrangement.spacedBy(12.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          AudioOutputGlyph(Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
          Text(
            stringResource(R.string.audio_output_change_device),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
          )
          Icon(Icons.RoundedFilled.ChevronRight, contentDescription = null, modifier = Modifier.size(18.dp))
        }
      }
    }
  }
}

@Composable
internal fun AudioInfoRows(facts: List<AudioInfoFact>) {
  Column(Modifier.fillMaxWidth()) {
    facts.forEachIndexed { index, fact ->
      if (index > 0) AudioInfoDivider()
      Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(stringResource(fact.label), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(
          text = fact.value,
          modifier = Modifier.weight(1.15f),
          style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
          fontFamily = fontFamilyForText(fact.value),
          fontWeight = if (fact.emphasized) FontWeight.SemiBold else null,
          color =
            if (fact.emphasized) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
          textAlign = TextAlign.End,
        )
      }
    }
  }
}

@Composable
internal fun AudioInfoDivider() {
  HorizontalDivider(
    modifier = Modifier.padding(horizontal = MaterialTheme.spacing.medium),
    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
  )
}

private fun readAndroidOutputFacts(context: Context): List<AudioInfoFact> {
  val manager = context.getSystemService(AudioManager::class.java) ?: return emptyList()
  val devices = manager.readMediaOutputDevices().orEmpty()
  return buildList {
    val deviceNames =
      devices
        .mapNotNull { device ->
          if (device.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER ||
            device.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE
          ) {
            context.getString(R.string.audio_output_device_speakers)
          } else {
            device.productName
              .toString()
              .trim()
              .takeIf(String::isNotEmpty)
          }
        }.distinct()
    addFact(
      R.string.audio_info_output_device,
      if (deviceNames.isEmpty()) {
        context.getString(
          R.string.audio_output_system_managed,
        )
      } else {
        deviceNames.joinToString()
      },
    )
    if (devices.any { it.isBluetoothOutput() }) {
      addFact(R.string.audio_info_bluetooth_codec, context.getString(R.string.audio_info_android_not_reported))
    }
    val defaultRate =
      manager
        .getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)
        ?.toIntOrNull()
        ?.takeIf { it > 0 }
    val defaultFrames = manager.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)?.toIntOrNull()
    addFact(R.string.audio_info_default_rate, defaultRate?.let { context.audioInfoKhz(it.toDouble()) })
    if (defaultRate != null && defaultFrames != null && defaultFrames > 0) {
      addFact(
        R.string.audio_info_default_buffer,
        context.getString(
          R.string.audio_info_output_buffer,
          context.audioInfoNumber(defaultFrames * 1000.0 / defaultRate, 1),
          defaultFrames,
        ),
      )
    }
    val supportedRates =
      devices
        .singleOrNull()
        ?.sampleRates
        ?.filter { it > 0 }
        ?.distinct()
        ?.sorted()
    addFact(R.string.audio_info_device_rates, supportedRates?.joinToString { context.audioInfoKhz(it.toDouble()) })
    val maxVolume = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    val volume = manager.getStreamVolume(AudioManager.STREAM_MUSIC)
    addFact(
      R.string.audio_info_output_volume,
      if (manager.isVolumeFixed) {
        context.getString(R.string.audio_output_volume_fixed)
      } else {
        context.getString(R.string.audio_info_volume_step, volume, maxVolume)
      },
    )
  }
}

private fun AudioDeviceInfo.isBluetoothOutput(): Boolean =
  when (type) {
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> true
    AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER ->
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    AudioDeviceInfo.TYPE_BLE_BROADCAST -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    else -> false
  }
