// SPDX-License-Identifier: AGPL-3.0-or-later
package app.gyrolet.mpvrx.ui.player.scopes

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** In-place radix-2 transform for real PCM frames; each caller owns its sample buffers. */
internal class PcmFft(
  private val size: Int,
) {
  init {
    require(size >= 2 && Integer.bitCount(size) == 1)
  }

  private val bits = Integer.numberOfTrailingZeros(size)
  private val reversed = IntArray(size) { Integer.reverse(it) ushr (Int.SIZE_BITS - bits) }
  private val cosines = FloatArray(size / 2) { cos(2.0 * PI * it / size).toFloat() }
  private val sines = FloatArray(size / 2) { -sin(2.0 * PI * it / size).toFloat() }

  fun transform(
    real: FloatArray,
    imaginary: FloatArray,
  ) {
    for (i in 0 until size) {
      val other = reversed[i]
      if (other <= i) continue
      val realValue = real[i]
      real[i] = real[other]
      real[other] = realValue
      val imaginaryValue = imaginary[i]
      imaginary[i] = imaginary[other]
      imaginary[other] = imaginaryValue
    }
    var span = 2
    while (span <= size) {
      val half = span / 2
      val step = size / span
      for (start in 0 until size step span) {
        for (offset in 0 until half) {
          val cosine = cosines[offset * step]
          val sine = sines[offset * step]
          val a = start + offset
          val b = a + half
          val productReal = real[b] * cosine - imaginary[b] * sine
          val productImaginary = real[b] * sine + imaginary[b] * cosine
          real[b] = real[a] - productReal
          imaginary[b] = imaginary[a] - productImaginary
          real[a] += productReal
          imaginary[a] += productImaginary
        }
      }
      span *= 2
    }
  }
}
