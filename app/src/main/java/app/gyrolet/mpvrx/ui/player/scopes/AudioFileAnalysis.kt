// SPDX-License-Identifier: AGPL-3.0-or-later
package app.gyrolet.mpvrx.ui.player.scopes

import android.content.Context
import android.media.AudioFormat
import androidx.annotation.StringRes
import app.gyrolet.mpvrx.R
import app.gyrolet.mpvrx.ui.player.AudioAnalysisInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10

internal data class AudioFileAnalysis(
  val format: DecodedAudioFormat,
  val samples: Long,
  val peakDb: Double,
  val rmsDb: Double,
  val crestDb: Double?,
  val fullScaleSamples: Long,
  val spectrumWidth: Int,
  val spectrogram: List<FloatArray>,
  val highFrequencyDb: Double?,
) {
  val durationSeconds: Double get() = samples.toDouble() / format.channelCount / format.sampleRate
}

@StringRes
internal fun DecodedAudioFormat.encodingLabel(): Int =
  when (encoding) {
    AudioFormat.ENCODING_PCM_8BIT -> R.string.audio_info_pcm_8
    AudioFormat.ENCODING_PCM_16BIT -> R.string.audio_info_pcm_16
    AudioFormat.ENCODING_PCM_24BIT_PACKED -> R.string.audio_info_pcm_24
    AudioFormat.ENCODING_PCM_32BIT -> R.string.audio_info_pcm_32
    else -> R.string.audio_info_pcm_float
  }

internal suspend fun analyzeAudioFile(
  context: Context,
  input: AudioAnalysisInput,
): AudioFileAnalysis =
  withContext(Dispatchers.IO) {
    var scan: AudioScanAccumulator? = null
    AudioWaveformDecoder.decodeAudioPcm(
      context,
      input.source,
      input.trackOrdinal,
      input.durationSeconds,
    ) { samples, _, format ->
      val accumulator = scan ?: AudioScanAccumulator(format).also { scan = it }
      check(accumulator.format == format) { "Audio format changed during analysis" }
      accumulator.consume(samples.size) { samples[it] }
    }
    checkNotNull(scan) { "No audio samples for analysis" }.result()
  }

internal class AudioScanAccumulator(
  val format: DecodedAudioFormat,
) {
  private val columns =
    format.durationUs
      ?.let { (it / 1_000_000.0 * format.sampleRate / FFT_SIZE).toInt() }
      ?.coerceIn(1, MAX_COLUMNS) ?: MAX_COLUMNS
  private val columnStride =
    format.durationUs
      ?.let { (it / 1_000_000.0 * format.sampleRate / columns).toLong() }
      ?.coerceAtLeast(FFT_SIZE.toLong()) ?: format.sampleRate.toLong()
  private val plottedChannels = minOf(2, format.channelCount)
  private val spectra = List(plottedChannels) { FloatArray(columns * SPECTRUM_ROWS) { SPECTRUM_FLOOR_DB } }
  private val fft = PcmFft(FFT_SIZE)
  private val frames = Array(plottedChannels) { FloatArray(FFT_SIZE) }
  private val real = FloatArray(FFT_SIZE)
  private val imaginary = FloatArray(FFT_SIZE)
  private val window = FloatArray(FFT_SIZE) { index -> (0.5 - 0.5 * cos(2 * PI * index / FFT_SIZE)).toFloat() }
  private val fullScale =
    when (format.encoding) {
      AudioFormat.ENCODING_PCM_8BIT -> 127.0 / 128
      AudioFormat.ENCODING_PCM_16BIT -> 32_767.0 / 32_768
      AudioFormat.ENCODING_PCM_24BIT_PACKED -> 8_388_607.0 / 8_388_608
      else -> 1.0
    }
  private var samples = 0L
  private var squareSum = 0.0
  private var peak = 0.0
  private var fullScaleSamples = 0L
  private var pending = 0
  private var column = 0
  private var nextWindow = 0L
  private var bandPower = 0.0
  private var ultrasonicPower = 0.0

  fun consume(
    sampleCount: Int,
    sample: (Int) -> Float,
  ) {
    val channels = format.channelCount
    check(sampleCount % channels == 0) { "Incomplete PCM frame" }
    for (index in 0 until sampleCount step channels) {
      val capture = column < columns && samples / channels >= nextWindow
      for (channel in 0 until channels) {
        val value = sample(index + channel)
        val magnitude = abs(value.toDouble())
        squareSum += magnitude * magnitude
        peak = maxOf(peak, magnitude)
        if (magnitude >= fullScale) fullScaleSamples++
        if (capture && channel < plottedChannels) frames[channel][pending] = value
      }
      samples += channels
      if (capture && ++pending == FFT_SIZE) finishColumn()
    }
  }

  private fun finishColumn() {
    val binsPerRow = FFT_SIZE / 2 / SPECTRUM_ROWS
    for (channel in 0 until plottedChannels) {
      for (i in 0 until FFT_SIZE) real[i] = frames[channel][i] * window[i]
      imaginary.fill(0f)
      fft.transform(real, imaginary)
      for (row in 0 until SPECTRUM_ROWS) {
        var rowPower = 0f
        for (bin in row * binsPerRow + 1..(row + 1) * binsPerRow) {
          val power = real[bin] * real[bin] + imaginary[bin] * imaginary[bin]
          rowPower = maxOf(rowPower, power)
          val frequency = bin.toDouble() * format.sampleRate / FFT_SIZE
          if (frequency >= 20) bandPower += power
          if (frequency >= 22_000) ultrasonicPower += power
        }
        val db = 10 * log10(rowPower / SPECTRUM_NORMALIZATION)
        spectra[channel][column * SPECTRUM_ROWS + row] = db.coerceAtLeast(SPECTRUM_FLOOR_DB)
      }
    }
    pending = 0
    column++
    nextWindow += columnStride
  }

  fun result(): AudioFileAnalysis {
    check(samples > 0L) { "No audio samples for analysis" }
    if (pending > 0) {
      frames.forEach { it.fill(0f, fromIndex = pending) }
      finishColumn()
    }
    val peakDb = 20 * log10(peak)
    val rmsDb = 10 * log10(squareSum / samples)
    return AudioFileAnalysis(
      format = format,
      samples = samples,
      peakDb = peakDb,
      rmsDb = rmsDb,
      crestDb = (peakDb - rmsDb).takeIf(Double::isFinite),
      fullScaleSamples = fullScaleSamples,
      spectrumWidth = column,
      spectrogram = spectra.map { it.copyOf(column * SPECTRUM_ROWS) },
      highFrequencyDb =
        if (format.sampleRate > 44_000 && bandPower > 0) 10 * log10(ultrasonicPower / bandPower) else null,
    )
  }

  companion object {
    const val SPECTRUM_ROWS = 128
    const val SPECTRUM_FLOOR_DB = -96f
    private const val FFT_SIZE = 2_048
    private const val MAX_COLUMNS = 480
    private const val SPECTRUM_NORMALIZATION = FFT_SIZE * FFT_SIZE / 16f
  }
}
