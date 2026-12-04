/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.ui.player.visualizer

/**
 * Delivers audio captures in the format of [android.media.audiofx.Visualizer]: unsigned 8-bit
 * waveforms, their FFT packed as Visualizer.getFft() returns it, and the sampling rate in
 * milliHertz. [AudioSpectrumAnalyzer] reads every source alike.
 */
interface AudioCaptureSource {
  /** Starts delivering captures, replacing an earlier start. Throws when the source cannot capture. */
  fun start(
    onWaveform: (ByteArray) -> Unit,
    onFFT: (ByteArray) -> Unit,
    onSamplingRate: ((Int) -> Unit)? = null,
  )

  /** Stops delivering captures and frees what the source holds. */
  fun release()
}
