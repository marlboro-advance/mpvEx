/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.ui.player.visualizer

import java.util.Arrays
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Follows a voice, sung or spoken, in the Visualizer's capture so visualizers can react to words
 * and not only to drums.
 *
 * Android offers only a mono 8-bit mix about 20 times a second, normalised to the peak of each
 * mixer buffer, so a voice cannot be isolated by panning or by level. It is recognised by what is
 * new in each capture instead. The log spectrum is compared with the per-bin median of the last
 * captures after removing the capture's overall gain change, measured as the median change across
 * bins that already carried sound. Held chords and bass fold into that median, and a drum hit
 * lifts every bin at once, so it mostly cancels with the gain. A voice leaves new energy that is
 * concentrated between 250 Hz and 3.5 kHz and spaced as harmonics, with a fresh burst on every
 * syllable.
 *
 * Not thread-safe: call [process] and [reset] from the capture callback thread only.
 */
class VocalTracker {
  /** 0..1 confidence that a voice is present, held through the short gaps between words. */
  var presence = 0f
    private set

  /** 0..1 vocal activity that jumps with each syllable and fades within a few frames. */
  var level = 0f
    private set

  /** True for the capture in which a new syllable or word starts. */
  var syllable = false
    private set

  /** 0..1 brightness of the latest syllable: dark vowels low, bright vowels and sibilants high. */
  var tone = 0.5f
    private set

  private var fftSize = 0
  private var sampleRate = 0
  private var binHz = 1f
  private var window = FloatArray(0)
  private var cosTable = FloatArray(0)
  private var sinTable = FloatArray(0)
  private var bitReverse = IntArray(0)
  private var real = FloatArray(0)
  private var imaginary = FloatArray(0)
  private var power = FloatArray(0)
  private var logPower = FloatArray(0)
  private var newPower = FloatArray(0)
  private var amplitude = FloatArray(0)
  private var background = FloatArray(0)
  private var gainScratch = FloatArray(0)
  private val medianScratch = FloatArray(HISTORY)
  private var history = Array(HISTORY) { FloatArray(0) }
  private var historyCount = 0
  private var historyNext = 0

  private var bandStart = 0
  private var bandEnd = 0
  private var vocalStart = 0
  private var vocalEnd = 0

  // Harmonic comb per candidate fundamental, flattened: bin and interpolation fraction per sample.
  private var candidateCount = 0
  private var peakOffsets = IntArray(0)
  private var midOffsets = IntArray(0)
  private var peakBins = IntArray(0)
  private var peakFractions = FloatArray(0)
  private var midBins = IntArray(0)
  private var midFractions = FloatArray(0)

  private var evidenceAverage = 0f
  private var onsetMean = 0.02f
  private var onsetDeviation = 0.02f
  private var previousEvidence = 0f
  private var levelEnvelope = 0f
  private var lastSyllableNanos = Long.MIN_VALUE
  private var lastProcessNanos = Long.MIN_VALUE

  fun reset() {
    presence = 0f
    level = 0f
    syllable = false
    tone = 0.5f
    historyCount = 0
    historyNext = 0
    evidenceAverage = 0f
    onsetMean = 0.02f
    onsetDeviation = 0.02f
    previousEvidence = 0f
    levelEnvelope = 0f
    lastSyllableNanos = Long.MIN_VALUE
    lastProcessNanos = Long.MIN_VALUE
  }

  /**
   * Analyses the newest [count] samples of [samples] (mono, -1..1) captured at [sampleRate] Hz.
   * [timeNanos] is a monotonic timestamp of the capture, used for frame-rate independent smoothing.
   */
  fun process(
    samples: FloatArray,
    count: Int,
    sampleRate: Int,
    timeNanos: Long,
  ) {
    val available = min(count, samples.size)
    if (available < MIN_FFT_SIZE || sampleRate < 8_000) return
    val size = min(MAX_FFT_SIZE, Integer.highestOneBit(available))
    if (size != fftSize || sampleRate != this.sampleRate) configure(size, sampleRate)

    val deltaSeconds =
      if (lastProcessNanos == Long.MIN_VALUE) {
        DEFAULT_FRAME_SECONDS
      } else {
        ((timeNanos - lastProcessNanos) / 1_000_000_000f).coerceIn(MIN_FRAME_SECONDS, MAX_FRAME_SECONDS)
      }
    lastProcessNanos = timeNanos

    val total = computePowerSpectrum(samples, available)
    var evidence = 0f
    var vocalNovelty = 0f
    if (total > SILENCE_POWER) {
      if (historyCount >= 2) {
        vocalNovelty = measureNovelty(total)
        evidence = harmonicEvidence(total, vocalNovelty)
      }
      pushHistory()
    }

    updatePresence(evidence, deltaSeconds)
    updateSyllable(evidence, timeNanos, deltaSeconds)

    val levelTarget = (vocalNovelty / LEVEL_NOVELTY_SPAN).coerceIn(0f, 1f)
    levelEnvelope =
      ease(
        levelEnvelope,
        levelTarget,
        deltaSeconds,
        if (levelTarget > levelEnvelope) LEVEL_ATTACK_SECONDS else LEVEL_RELEASE_SECONDS,
      )
    level = levelEnvelope * presence

    if (evidence > TONE_EVIDENCE && vocalNovelty > 0f) {
      tone = ease(tone, vocalBrightness(), deltaSeconds, TONE_SECONDS)
    }
  }

  private fun configure(
    size: Int,
    rate: Int,
  ) {
    fftSize = size
    sampleRate = rate
    binHz = rate.toFloat() / size
    val half = size / 2
    window = FloatArray(size) { index -> (0.5 - 0.5 * cos(2.0 * PI * index / (size - 1))).toFloat() }
    cosTable = FloatArray(half) { index -> cos(2.0 * PI * index / size).toFloat() }
    sinTable = FloatArray(half) { index -> sin(2.0 * PI * index / size).toFloat() }
    val bits = Integer.numberOfTrailingZeros(size)
    bitReverse = IntArray(size) { index -> Integer.reverse(index) ushr (Int.SIZE_BITS - bits) }
    real = FloatArray(size)
    imaginary = FloatArray(size)
    power = FloatArray(half + 1)
    logPower = FloatArray(half + 1)
    newPower = FloatArray(half + 1)
    amplitude = FloatArray(half + 1)
    background = FloatArray(half + 1)

    bandStart = bin(TOTAL_LOW_HZ)
    bandEnd = bin(min(TOTAL_HIGH_HZ, rate * 0.45f))
    vocalStart = bin(VOCAL_LOW_HZ)
    vocalEnd = bin(VOCAL_HIGH_HZ).coerceAtMost(bandEnd)
    gainScratch = FloatArray(bandEnd - bandStart + 1)
    history = Array(HISTORY) { FloatArray(half + 1) }
    buildCombTables()
    reset()
  }

  private fun bin(hz: Float): Int = (hz / binHz).roundToInt().coerceIn(1, fftSize / 2)

  private fun buildCombTables() {
    val offsetsPeak = ArrayList<Int>()
    val offsetsMid = ArrayList<Int>()
    val binsPeak = ArrayList<Int>()
    val fractionsPeak = ArrayList<Float>()
    val binsMid = ArrayList<Int>()
    val fractionsMid = ArrayList<Float>()
    val semitone = 2.0.pow(1.0 / 12.0)
    var fundamental = F0_MIN_HZ.toDouble()
    while (fundamental <= F0_MAX_HZ * 1.0001) {
      val peakStart = binsPeak.size
      val midStart = binsMid.size
      var harmonic = 1
      while (harmonic <= MAX_HARMONICS && harmonic * fundamental <= VOCAL_HIGH_HZ) {
        addCombSample(harmonic * fundamental / binHz, binsPeak, fractionsPeak)
        addCombSample((harmonic - 0.5) * fundamental / binHz, binsMid, fractionsMid)
        harmonic++
      }
      if (binsPeak.size - peakStart >= 3 && binsMid.size > midStart) {
        offsetsPeak.add(peakStart)
        offsetsMid.add(midStart)
      } else {
        while (binsPeak.size > peakStart) {
          binsPeak.removeAt(binsPeak.lastIndex)
          fractionsPeak.removeAt(fractionsPeak.lastIndex)
        }
        while (binsMid.size > midStart) {
          binsMid.removeAt(binsMid.lastIndex)
          fractionsMid.removeAt(fractionsMid.lastIndex)
        }
      }
      fundamental *= semitone
    }
    candidateCount = offsetsPeak.size
    // One trailing offset closes the last candidate's range.
    peakOffsets = (offsetsPeak + binsPeak.size).toIntArray()
    midOffsets = (offsetsMid + binsMid.size).toIntArray()
    peakBins = binsPeak.toIntArray()
    peakFractions = fractionsPeak.toFloatArray()
    midBins = binsMid.toIntArray()
    midFractions = fractionsMid.toFloatArray()
  }

  private fun addCombSample(
    position: Double,
    bins: MutableList<Int>,
    fractions: MutableList<Float>,
  ) {
    val index = position.toInt()
    if (index < vocalStart || index + 1 > vocalEnd) return
    bins.add(index)
    fractions.add((position - index).toFloat())
  }

  /** Windowed FFT of the newest samples into [power]; returns the power in the analysed band. */
  private fun computePowerSpectrum(
    samples: FloatArray,
    available: Int,
  ): Float {
    val size = fftSize
    val start = available - size
    var mean = 0f
    for (index in 0 until size) mean += samples[start + index]
    mean /= size
    for (index in 0 until size) {
      real[index] = (samples[start + index] - mean) * window[index]
      imaginary[index] = 0f
    }
    fft()
    val scale = 4f / size
    var total = 0f
    for (index in bandStart..bandEnd) {
      val magnitude = sqrt(real[index] * real[index] + imaginary[index] * imaginary[index]) * scale
      val binPower = magnitude * magnitude
      power[index] = binPower
      logPower[index] = ln(binPower + POWER_FLOOR)
      total += binPower
    }
    return total
  }

  private fun fft() {
    val size = fftSize
    for (index in 0 until size) {
      val reversed = bitReverse[index]
      if (reversed > index) {
        val swapReal = real[index]
        real[index] = real[reversed]
        real[reversed] = swapReal
        val swapImaginary = imaginary[index]
        imaginary[index] = imaginary[reversed]
        imaginary[reversed] = swapImaginary
      }
    }
    var span = 2
    while (span <= size) {
      val half = span / 2
      val tableStep = size / span
      var blockStart = 0
      while (blockStart < size) {
        var table = 0
        for (offset in 0 until half) {
          val twiddleReal = cosTable[table]
          val twiddleImaginary = -sinTable[table]
          val top = blockStart + offset
          val bottom = top + half
          val productReal = real[bottom] * twiddleReal - imaginary[bottom] * twiddleImaginary
          val productImaginary = real[bottom] * twiddleImaginary + imaginary[bottom] * twiddleReal
          real[bottom] = real[top] - productReal
          imaginary[bottom] = imaginary[top] - productImaginary
          real[top] += productReal
          imaginary[top] += productImaginary
          table += tableStep
        }
        blockStart += span
      }
      span *= 2
    }
  }

  /**
   * Fills [newPower] with the energy each bin gained over the recent background and returns the
   * share of the capture's power that is new and inside the vocal band.
   */
  private fun measureNovelty(total: Float): Float {
    var active = 0
    for (index in bandStart..bandEnd) {
      val median = historyMedian(index)
      background[index] = median
      if (median > ACTIVE_LOG_POWER) gainScratch[active++] = logPower[index] - median
    }
    val gain = if (active >= MIN_ACTIVE_BINS) sortedMedian(gainScratch, active) else 0f

    var vocalNew = 0f
    for (index in bandStart..bandEnd) {
      val rise = logPower[index] - background[index] - gain - NOVELTY_MARGIN
      val fresh = if (rise > 0f) power[index] * (1f - exp(-rise)) else 0f
      newPower[index] = fresh
      if (index in vocalStart..vocalEnd) vocalNew += fresh
    }
    return vocalNew / total
  }

  /** 0..1 evidence that the new energy is a voice: harmonic, inside the vocal band, and substantial. */
  private fun harmonicEvidence(
    total: Float,
    vocalNovelty: Float,
  ): Float {
    var allNew = 0f
    for (index in bandStart..bandEnd) allNew += newPower[index]
    val concentration = (vocalNovelty * total) / (allNew + 1e-12f)

    var amplitudeSum = 0f
    for (index in vocalStart..vocalEnd) {
      val value = sqrt(newPower[index])
      amplitude[index] = value
      amplitudeSum += value
    }
    val meanAmplitude = amplitudeSum / (vocalEnd - vocalStart + 1) + 1e-12f
    var harmonicity = 0f
    for (candidate in 0 until candidateCount) {
      val peaks = combMean(peakBins, peakFractions, peakOffsets[candidate], peakOffsets[candidate + 1])
      val mids = combMean(midBins, midFractions, midOffsets[candidate], midOffsets[candidate + 1])
      harmonicity = max(harmonicity, (peaks - mids) / meanAmplitude)
    }

    return score(harmonicity, HARMONIC_OFFSET, HARMONIC_SPAN) *
      score(concentration, CONCENTRATION_OFFSET, CONCENTRATION_SPAN) *
      score(vocalNovelty, NOVELTY_OFFSET, NOVELTY_SPAN)
  }

  private fun combMean(
    bins: IntArray,
    fractions: FloatArray,
    from: Int,
    until: Int,
  ): Float {
    var sum = 0f
    for (sample in from until until) {
      val bin = bins[sample]
      sum += amplitude[bin] + (amplitude[bin + 1] - amplitude[bin]) * fractions[sample]
    }
    return sum / (until - from)
  }

  private fun vocalBrightness(): Float {
    var weighted = 0f
    var weight = 0f
    for (index in vocalStart..vocalEnd) {
      weighted += newPower[index] * index * binHz
      weight += newPower[index]
    }
    if (weight <= 0f) return tone
    val centroid = max(weighted / weight, VOCAL_LOW_HZ)
    return (ln(centroid / VOCAL_LOW_HZ) / ln(VOCAL_HIGH_HZ / VOCAL_LOW_HZ)).coerceIn(0f, 1f)
  }

  private fun updatePresence(
    evidence: Float,
    deltaSeconds: Float,
  ) {
    evidenceAverage = ease(evidenceAverage, evidence, deltaSeconds, EVIDENCE_SECONDS)
    val ramp = ((evidenceAverage - PRESENCE_LOW) / PRESENCE_SPAN).coerceIn(0f, 1f)
    val target = ramp * ramp * (3f - 2f * ramp)
    presence =
      ease(
        presence,
        target,
        deltaSeconds,
        if (target > presence) PRESENCE_ATTACK_SECONDS else PRESENCE_RELEASE_SECONDS,
      )
  }

  private fun updateSyllable(
    evidence: Float,
    timeNanos: Long,
    deltaSeconds: Float,
  ) {
    val threshold = max(onsetMean + ONSET_DEVIATIONS * onsetDeviation + ONSET_FLOOR, ONSET_MINIMUM)
    val sinceLast =
      if (lastSyllableNanos == Long.MIN_VALUE) Long.MAX_VALUE else timeNanos - lastSyllableNanos
    syllable =
      evidence > threshold &&
      evidence > previousEvidence &&
      sinceLast >= SYLLABLE_REFRACTORY_NANOS &&
      presence > SYLLABLE_PRESENCE_GATE
    if (syllable) lastSyllableNanos = timeNanos
    onsetMean = ease(onsetMean, evidence, deltaSeconds, ONSET_STATISTICS_SECONDS)
    onsetDeviation = ease(onsetDeviation, abs(evidence - onsetMean), deltaSeconds, ONSET_STATISTICS_SECONDS)
    previousEvidence = evidence
  }

  private fun pushHistory() {
    logPower.copyInto(history[historyNext], bandStart, bandStart, bandEnd + 1)
    historyNext = (historyNext + 1) % HISTORY
    if (historyCount < HISTORY) historyCount++
  }

  private fun historyMedian(index: Int): Float {
    for (frame in 0 until historyCount) {
      val value = history[frame][index]
      var position = frame
      while (position > 0 && medianScratch[position - 1] > value) {
        medianScratch[position] = medianScratch[position - 1]
        position--
      }
      medianScratch[position] = value
    }
    return middle(medianScratch, historyCount)
  }

  private companion object {
    const val MIN_FFT_SIZE = 256
    const val MAX_FFT_SIZE = 2048
    const val HISTORY = 5
    const val DEFAULT_FRAME_SECONDS = 0.05f
    const val MIN_FRAME_SECONDS = 0.01f
    const val MAX_FRAME_SECONDS = 0.25f

    const val TOTAL_LOW_HZ = 40f
    const val TOTAL_HIGH_HZ = 10_000f
    const val VOCAL_LOW_HZ = 250f
    const val VOCAL_HIGH_HZ = 3_500f
    const val F0_MIN_HZ = 85f
    const val F0_MAX_HZ = 900f
    const val MAX_HARMONICS = 12

    const val POWER_FLOOR = 1e-7f
    const val SILENCE_POWER = 1e-9f
    const val MIN_ACTIVE_BINS = 8

    // ln(POWER_FLOOR) + 12 dB: bins that carried real sound in the background.
    val ACTIVE_LOG_POWER = ln(POWER_FLOOR) + 12f * ln(10f) / 10f

    // A bin must rise 9 dB beyond the shared gain change to count as new sound.
    val NOVELTY_MARGIN = 9f * ln(10f) / 10f

    const val HARMONIC_OFFSET = 0.5f
    const val HARMONIC_SPAN = 1.5f
    const val CONCENTRATION_OFFSET = 0.2f
    const val CONCENTRATION_SPAN = 0.45f
    const val NOVELTY_OFFSET = 0.01f
    const val NOVELTY_SPAN = 0.1f

    const val EVIDENCE_SECONDS = 0.6f
    const val PRESENCE_LOW = 0.05f
    const val PRESENCE_SPAN = 0.15f
    const val PRESENCE_ATTACK_SECONDS = 0.14f
    const val PRESENCE_RELEASE_SECONDS = 1.2f

    const val ONSET_DEVIATIONS = 0.6f
    const val ONSET_FLOOR = 0.05f
    const val ONSET_MINIMUM = 0.1f
    const val ONSET_STATISTICS_SECONDS = 1.6f
    const val SYLLABLE_REFRACTORY_NANOS = 140_000_000L
    const val SYLLABLE_PRESENCE_GATE = 0.4f

    const val LEVEL_NOVELTY_SPAN = 0.12f
    const val LEVEL_ATTACK_SECONDS = 0.03f
    const val LEVEL_RELEASE_SECONDS = 0.16f
    const val TONE_EVIDENCE = 0.15f
    const val TONE_SECONDS = 0.12f

    fun score(
      value: Float,
      offset: Float,
      span: Float,
    ): Float = ((value - offset) / span).coerceIn(0f, 1f)

    fun ease(
      current: Float,
      target: Float,
      deltaSeconds: Float,
      timeConstantSeconds: Float,
    ): Float = current + (target - current) * (1f - exp(-deltaSeconds / timeConstantSeconds))

    /** Median of the first [count] values; sorts them in place. Matches numpy for even counts. */
    fun sortedMedian(
      values: FloatArray,
      count: Int,
    ): Float {
      Arrays.sort(values, 0, count)
      return middle(values, count)
    }

    fun middle(
      sorted: FloatArray,
      count: Int,
    ): Float =
      if (count % 2 == 1) {
        sorted[count / 2]
      } else {
        (sorted[count / 2 - 1] + sorted[count / 2]) * 0.5f
      }
  }
}
