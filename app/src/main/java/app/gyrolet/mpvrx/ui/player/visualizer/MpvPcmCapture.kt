/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.ui.player.visualizer

import app.gyrolet.mpvrx.ui.player.FongMiMpv
import app.gyrolet.mpvrx.ui.player.PlaybackPhase
import app.gyrolet.mpvrx.ui.player.PlaybackSession
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin

/**
 * Captures the audio FongMi's mpv decodes instead of the device's output mix. Unlike
 * [android.media.audiofx.Visualizer] it needs no RECORD_AUDIO permission and hears only this player.
 *
 * mpv hands each chunk over when it queues it for the audio output, ahead of the speaker, with
 * timestamps on the `time-pos` timeline. Every capture is cut from that audio at `audio-pts`, the
 * position the output is playing, so the visualizers keep time with what is heard.
 *
 * Captures keep the Visualizer's format, which [AudioSpectrumAnalyzer] is tuned for: the last
 * [CAPTURE_SIZE] samples mixed to mono, scaled to their peak as SCALING_MODE_NORMALIZED does and
 * stored as unsigned 8-bit values, with their FFT computed, scaled and packed as Visualizer::doFft
 * does, at the Visualizer's capture rate. While nothing is heard the captures are silent, as the
 * Visualizer's are.
 */
internal class MpvPcmCapture : AudioCaptureSource {
  private var run: Run? = null

  @Synchronized
  override fun start(
    onWaveform: (ByteArray) -> Unit,
    onFFT: (ByteArray) -> Unit,
    onSamplingRate: ((Int) -> Unit)?,
  ) {
    release()
    check(isSupported) { "libmpv does not deliver decoded audio" }
    run = Run(onWaveform, onFFT, onSamplingRate).also { it.start() }
  }

  @Synchronized
  override fun release() {
    run?.release()
    run = null
  }

  /** [count] mono samples from absolute index [start], heard from [startUs] to [endUs] at [rate] Hz. */
  private class Span(
    val start: Long,
    val count: Int,
    val startUs: Long,
    val endUs: Long,
    val rate: Int,
  )

  /**
   * One capture from start to release. A restart makes a new one, so late work of the old one only
   * touches its own state.
   */
  private class Run(
    private val onWaveform: (ByteArray) -> Unit,
    private val onFFT: (ByteArray) -> Unit,
    private val onSamplingRate: ((Int) -> Unit)?,
  ) {
    private val chunk = ByteBuffer.allocateDirect(MAX_CHUNK_BYTES).order(ByteOrder.nativeOrder())
    private val frame = LongArray(FRAME_VALUES)

    // Mono samples by absolute index, and the spans that place them on the time-pos timeline.
    private val ring = FloatArray(RING_SIZE)
    private val spans = ArrayDeque<Span>()
    private var written = 0L
    private var validFrom = 0L
    private var generation = Long.MIN_VALUE

    private val window = FloatArray(CAPTURE_SIZE)
    private val real = FloatArray(CAPTURE_SIZE)
    private val imaginary = FloatArray(CAPTURE_SIZE)

    private var lastPositionUs = Long.MIN_VALUE
    private var stillCaptures = STILL_CAPTURES + 1
    private var registered = false
    private var registeredAtNanos = 0L
    private var lastChunkNanos = 0L
    private var retryDelayNanos = MIN_RETRY_NANOS

    private val deliveryLock = Any()

    @Volatile private var running = false

    @Volatile private var released = false

    private val executor =
      Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "mpv-pcm-capture").apply { isDaemon = true }
      }

    fun start() {
      register(System.nanoTime())
      running = true
      val _ = executor.scheduleWithFixedDelay(::capture, 0L, CAPTURE_INTERVAL_MS, TimeUnit.MILLISECONDS)
    }

    fun release() {
      released = true
      // Waits out a capture being delivered, so none arrives once the analyzer has stopped.
      synchronized(deliveryLock) { running = false }
      synchronized(ownerLock) {
        if (owner === this) {
          owner = null
          val _ = FongMiMpv.setAudioPcmCapture(false)
        }
      }
      val _ = executor.shutdownNow()
    }

    private fun capture() {
      if (!running) return
      // A failure costs only this capture; an exception would end the schedule.
      val _ = runCatching { captureOnce() }
    }

    private fun captureOnce() {
      val now = System.nanoTime()
      drain(now)
      val positionUs = heardPositionUs()
      val advancing = positionUs != null && positionUs != lastPositionUs
      lastPositionUs = positionUs ?: Long.MIN_VALUE
      stillCaptures = if (advancing) 0 else minOf(stillCaptures + 1, STILL_CAPTURES + 1)
      keepRegistered(now, advancing)
      // A position that stopped moving is a stall the session did not report: nothing is heard.
      val rate = if (positionUs != null && stillCaptures <= STILL_CAPTURES && audible()) cut(positionUs) else 0
      deliver(rate)
    }

    /**
     * mpv applies its volume and mute to the audio only after handing it over, so the output mix the
     * Visualizer reads is silent while either silences it, even as playback goes on.
     */
    private fun audible(): Boolean =
      PlaybackSession.propBoolean["mute"].value != true && (PlaybackSession.propInt["volume"].value ?: 1) > 0

    /** The `audio-pts` being heard, or null while nothing plays; mpv is only asked while audio plays. */
    private fun heardPositionUs(): Long? {
      val state = PlaybackSession.state.value
      val playing =
        !state.paused &&
          !state.isBuffering &&
          (state.phase == PlaybackPhase.READY || state.phase == PlaybackPhase.BACKGROUND)
      if (!playing) return null
      val seconds = PlaybackSession.getPropertyDouble("audio-pts") ?: return null
      return if (seconds.isFinite()) (seconds * 1_000_000.0).roundToLong() else null
    }

    /** Moves the chunks mpv queued since the last capture into the ring. */
    private fun drain(now: Long) {
      synchronized(ownerLock) {
        // Once a newer run owns the queue, its chunks are not ours to take.
        if (owner !== this) return
        repeat(MAX_READS_PER_CAPTURE) {
          val size = FongMiMpv.readAudioPcm(chunk, frame)
          if (size <= 0) return
          append(size)
          lastChunkNanos = now
          retryDelayNanos = MIN_RETRY_NANOS
        }
      }
    }

    /** Mixes one chunk to mono into the ring. mpvlib's audio_pcm_queue.h defines its layout. */
    private fun append(size: Int) {
      val startUs = frame[FRAME_START_US]
      val endUs = frame[FRAME_END_US]
      // Gapless playback of the next file sends no reset, but its timestamps start over.
      val restarted = spans.lastOrNull()?.let { startUs < it.endUs - MAX_LAG_US } == true
      if (frame[FRAME_GENERATION] != generation || restarted) {
        // A seek, track change or output reset: the audio queued before it is never heard.
        generation = frame[FRAME_GENERATION]
        spans.clear()
        validFrom = written
      }
      val rate = frame[FRAME_RATE].toInt()
      val channels = frame[FRAME_CHANNELS].toInt()
      val format = frame[FRAME_FORMAT].toInt()
      val planes = frame[FRAME_PLANES].toInt()
      val count = frame[FRAME_SAMPLES].toInt()
      val sampleBytes = sampleBytes(format)
      val valid = sampleBytes > 0 && channels > 0 && count > 0 && rate > 0 && endUs > startUs
      if (!valid || (planes != 1 && planes != channels) || size < count.toLong() * channels * sampleBytes) return
      // Packed audio interleaves the channels; planar audio stores one channel after another.
      val frameStride = if (planes == 1) channels * sampleBytes else sampleBytes
      val channelStride = if (planes == 1) sampleBytes else count * sampleBytes
      for (i in 0 until count) {
        var sum = 0f
        for (channel in 0 until channels) {
          sum += sample(format, i * frameStride + channel * channelStride)
        }
        ring[((written + i) and RING_MASK).toInt()] = sum / channels
      }
      spans.addLast(Span(written, count, startUs, endUs, rate))
      written += count
      while (spans.isNotEmpty() && spans.first().let { it.start + it.count } <= written - RING_SIZE) {
        val _ = spans.removeFirst()
      }
    }

    private fun sample(
      format: Int,
      offset: Int,
    ): Float =
      when (format) {
        FORMAT_U8 -> ((chunk.get(offset).toInt() and 0xFF) - 128) / 128f
        FORMAT_S16 -> chunk.getShort(offset) / 32768f
        FORMAT_S32 -> chunk.getInt(offset) / 2147483648f
        FORMAT_S64 -> (chunk.getLong(offset) / 9.223372036854775807E18).toFloat()
        FORMAT_F32 -> chunk.getFloat(offset)
        FORMAT_F64 -> chunk.getDouble(offset).toFloat()
        else -> 0f
      }

    /**
     * mpv forgets the observer with its core, and audio passed through undecoded never arrives.
     * While audio plays and none comes, register again, backing off in case none can.
     */
    private fun keepRegistered(
      now: Long,
      advancing: Boolean,
    ) {
      if (now - registeredAtNanos < retryDelayNanos) return
      if (registered && !(advancing && now - lastChunkNanos > retryDelayNanos)) return
      register(now)
      retryDelayNanos = (retryDelayNanos * 2).coerceAtMost(MAX_RETRY_NANOS)
    }

    private fun register(now: Long) {
      registeredAtNanos = now
      lastChunkNanos = now
      registered =
        synchronized(ownerLock) {
          if (released) {
            false
          } else {
            owner = this
            FongMiMpv.setAudioPcmCapture(true) >= 0
          }
        }
    }

    /** Fills [window] with the audio that ends at [positionUs]; returns its rate, or 0 if none was decoded. */
    private fun cut(positionUs: Long): Int {
      // Decoding runs ahead of the output, so the newest spans usually lie past the position.
      for (index in spans.lastIndex downTo 0) {
        val span = spans[index]
        if (positionUs < span.startUs) continue
        val end =
          when {
            positionUs < span.endUs ->
              span.start + (positionUs - span.startUs) * span.count / (span.endUs - span.startUs)
            index == spans.lastIndex && positionUs - span.endUs > MAX_LAG_US -> return 0
            else -> span.start + span.count
          }
        val first = maxOf(validFrom, written - RING_SIZE)
        for (i in 0 until CAPTURE_SIZE) {
          val sample = end - CAPTURE_SIZE + i
          window[i] = if (sample >= first) ring[(sample and RING_MASK).toInt()] else 0f
        }
        return span.rate
      }
      return 0
    }

    private fun deliver(rate: Int) {
      val waveform = ByteArray(CAPTURE_SIZE)
      val fft = ByteArray(CAPTURE_SIZE)
      var peak = 0f
      if (rate > 0) {
        for (sample in window) peak = maxOf(peak, abs(sample))
      }
      if (peak > SILENCE_PEAK && peak.isFinite()) {
        val gain = NORMALIZED_PEAK / peak
        for (i in 0 until CAPTURE_SIZE) {
          val value = ((window[i] * gain * 128f).roundToInt() + 128).coerceIn(0, 255)
          waveform[i] = value.toByte()
          real[i] = (value - 128) / 128f
          imaginary[i] = 0f
        }
        transform()
        fft[0] = fftByte(real[0])
        fft[1] = fftByte(real[CAPTURE_SIZE / 2])
        for (k in 1 until CAPTURE_SIZE / 2) {
          fft[2 * k] = fftByte(real[k])
          fft[2 * k + 1] = fftByte(imaginary[k])
        }
      } else {
        waveform.fill(SILENT_SAMPLE)
      }
      synchronized(deliveryLock) {
        if (!running) return
        if (rate > 0) onSamplingRate?.invoke(rate * 1000)
        onWaveform(waveform)
        onFFT(fft)
      }
    }

    /** In-place radix-2 FFT of [real] and [imaginary]: X[k] is the sum of x[n] e^(-2πikn/N). */
    private fun transform() {
      for (i in 0 until CAPTURE_SIZE) {
        val j = BIT_REVERSED[i]
        if (j > i) {
          val realValue = real[i]
          real[i] = real[j]
          real[j] = realValue
          val imaginaryValue = imaginary[i]
          imaginary[i] = imaginary[j]
          imaginary[j] = imaginaryValue
        }
      }
      var size = 2
      while (size <= CAPTURE_SIZE) {
        val half = size / 2
        val step = CAPTURE_SIZE / size
        for (start in 0 until CAPTURE_SIZE step size) {
          for (k in 0 until half) {
            val cosine = COSINES[k * step]
            val sine = SINES[k * step]
            val a = start + k
            val b = a + half
            val productReal = real[b] * cosine + imaginary[b] * sine
            val productImaginary = imaginary[b] * cosine - real[b] * sine
            real[b] = real[a] - productReal
            imaginary[b] = imaginary[a] - productImaginary
            real[a] += productReal
            imaginary[a] += productImaginary
          }
        }
        size *= 2
      }
    }
  }

  companion object {
    /**
     * Whether visualizers in this build read mpv's decoded audio, so they never need RECORD_AUDIO.
     * Loads no native code.
     */
    val isBuildSupported: Boolean
      get() = FongMiMpv.hasAudioPcm

    /** [isBuildSupported], confirmed by the loaded libmpv. */
    val isSupported: Boolean by lazy { isBuildSupported && FongMiMpv.supportsAudioPcm() }

    // Visualizer.getCaptureSizeRange()[1] and Visualizer.getMaxCaptureRate(), 20 Hz.
    private const val CAPTURE_SIZE = 1024
    private const val CAPTURE_BITS = 10
    private const val CAPTURE_INTERVAL_MS = 50L

    // Visualizer::doFft returns the FFT at the scale of a 1024-sample capture.
    private const val FFT_SCALE = 1024f / CAPTURE_SIZE

    // SCALING_MODE_NORMALIZED raises every capture's loudest sample to this level.
    private const val NORMALIZED_PEAK = 0.99f

    // Below the least significant bit of 16-bit audio: digital silence.
    private const val SILENCE_PEAK = 1f / 32768f
    private const val SILENT_SAMPLE: Byte = -128

    // About 5.5 s of 48 kHz audio, far more than the audio output buffers.
    private const val RING_SIZE = 1 shl 18
    private const val RING_MASK = RING_SIZE - 1L

    // mpvlib's audio_pcm_queue.h: 32 queued chunks of at most 64 KiB, each described by eight values.
    private const val MAX_CHUNK_BYTES = 64 * 1024
    private const val MAX_READS_PER_CAPTURE = 64
    private const val FRAME_VALUES = 8
    private const val FRAME_START_US = 0
    private const val FRAME_END_US = 1
    private const val FRAME_RATE = 2
    private const val FRAME_CHANNELS = 3
    private const val FRAME_FORMAT = 4
    private const val FRAME_PLANES = 5
    private const val FRAME_SAMPLES = 6
    private const val FRAME_GENERATION = 7

    // mpv_audio_pcm_format in FongMi's mpv/client.h.
    private const val FORMAT_U8 = 1
    private const val FORMAT_S16 = 2
    private const val FORMAT_S32 = 3
    private const val FORMAT_S64 = 4
    private const val FORMAT_F32 = 5
    private const val FORMAT_F64 = 6

    // Captures in a row with an unchanged position before playback counts as stalled.
    private const val STILL_CAPTURES = 3

    // How far the output may run past the newest decoded audio before that audio counts as missing,
    // and how far a chunk may start before the previous one ends before it counts as a new timeline.
    private const val MAX_LAG_US = 100_000L
    private const val MIN_RETRY_NANOS = 1_000_000_000L
    private const val MAX_RETRY_NANOS = 16_000_000_000L

    private val BIT_REVERSED = IntArray(CAPTURE_SIZE) { Integer.reverse(it) ushr (Int.SIZE_BITS - CAPTURE_BITS) }
    private val COSINES = FloatArray(CAPTURE_SIZE / 2) { cos(2.0 * PI * it / CAPTURE_SIZE).toFloat() }
    private val SINES = FloatArray(CAPTURE_SIZE / 2) { sin(2.0 * PI * it / CAPTURE_SIZE).toFloat() }

    // mpv keeps one decoded-audio observer per core and mpvlib one queue, so only the newest run uses them.
    private val ownerLock = Any()
    private var owner: Any? = null

    private fun sampleBytes(format: Int): Int =
      when (format) {
        FORMAT_U8 -> 1
        FORMAT_S16 -> 2
        FORMAT_S32, FORMAT_F32 -> 4
        FORMAT_S64, FORMAT_F64 -> 8
        else -> 0
      }

    /** Rounds down, then halves until the value fits a byte, exactly as Visualizer::doFft does. */
    private fun fftByte(value: Float): Byte {
      var result = floor(value * FFT_SCALE).toInt()
      while (result > Byte.MAX_VALUE || result < Byte.MIN_VALUE) result = result shr 1
      return result.toByte()
    }
  }
}
