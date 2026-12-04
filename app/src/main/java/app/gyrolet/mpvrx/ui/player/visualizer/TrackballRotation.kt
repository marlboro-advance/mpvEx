/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.ui.player.visualizer

import android.opengl.Matrix
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Free 360-degree rotation driven by drags.
 *
 * Every drag turns the model about the screen's own axes, so it can tumble in any direction for as
 * long as the finger moves. Yaw and pitch angles cannot do this: they need a pitch limit, and past
 * the poles a horizontal drag would turn the model the wrong way.
 *
 * [drag] runs on the UI thread and [advance]/[applyTo] on the GL thread; only the UI thread writes
 * the drag totals, which the GL thread eases toward.
 */
internal class TrackballRotation(
  private val degreesPerWidth: Float,
  private val degreesPerHeight: Float,
) {
  @Volatile private var targetYaw = 0.0

  @Volatile private var targetPitch = 0.0
  private var appliedYaw = 0.0
  private var appliedPitch = 0.0
  private val orientation = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
  private val step = FloatArray(16)
  private val scratch = FloatArray(16)
  private var stepsSinceNormalize = 0

  /** Queues a drag of the given fraction of the view's width and height. */
  fun drag(
    normalizedDx: Float,
    normalizedDy: Float,
  ) {
    targetYaw += normalizedDx * degreesPerWidth
    targetPitch += normalizedDy * degreesPerHeight
  }

  /** Turns the model by [follow] (0..1) of the drag it has not followed yet. */
  fun advance(follow: Float) {
    val yawStep = ((targetYaw - appliedYaw) * follow).toFloat()
    val pitchStep = ((targetPitch - appliedPitch) * follow).toFloat()
    appliedYaw += yawStep
    appliedPitch += pitchStep
    if (abs(yawStep) < MIN_STEP_DEGREES && abs(pitchStep) < MIN_STEP_DEGREES) return
    Matrix.setRotateM(step, 0, yawStep, 0f, 1f, 0f)
    Matrix.rotateM(step, 0, pitchStep, 1f, 0f, 0f)
    // Pre-multiplying rotates about the fixed screen axes rather than the model's own.
    Matrix.multiplyMM(scratch, 0, step, 0, orientation, 0)
    scratch.copyInto(orientation)
    if (++stepsSinceNormalize >= NORMALIZE_INTERVAL) {
      stepsSinceNormalize = 0
      orthonormalize()
    }
  }

  /** Right-multiplies [model] by the current orientation. */
  fun applyTo(model: FloatArray) {
    Matrix.multiplyMM(scratch, 0, model, 0, orientation, 0)
    scratch.copyInto(model)
  }

  /** Rounding drifts a long chain of small rotations; restore an exact rotation matrix. */
  private fun orthonormalize() {
    val m = orientation
    var length = sqrt(m[0] * m[0] + m[1] * m[1] + m[2] * m[2])
    m[0] /= length
    m[1] /= length
    m[2] /= length
    val dot = m[0] * m[4] + m[1] * m[5] + m[2] * m[6]
    m[4] -= dot * m[0]
    m[5] -= dot * m[1]
    m[6] -= dot * m[2]
    length = sqrt(m[4] * m[4] + m[5] * m[5] + m[6] * m[6])
    m[4] /= length
    m[5] /= length
    m[6] /= length
    m[8] = m[1] * m[6] - m[2] * m[5]
    m[9] = m[2] * m[4] - m[0] * m[6]
    m[10] = m[0] * m[5] - m[1] * m[4]
  }

  private companion object {
    const val MIN_STEP_DEGREES = 1e-4f
    const val NORMALIZE_INTERVAL = 120
  }
}
