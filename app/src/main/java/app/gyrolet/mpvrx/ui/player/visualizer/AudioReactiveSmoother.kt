/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.ui.player.visualizer

import kotlin.math.exp

internal data class AudioFeatureFrame(
  val energy: Float,
  val subBass: Float,
  val bass: Float,
  val lowMid: Float,
  val mid: Float,
  val highMid: Float,
  val treble: Float,
  val centroid: Float,
  val beat: Float,
  val spectralFlux: Float,
  val voice: Float = 0f,
  val vocal: Float = 0f,
  val syllable: Float = 0f,
  val vocalTone: Float = 0.5f,
) {
  companion object {
    val Silence = AudioFeatureFrame(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0.35f, 0f, 0f)
  }
}

/** The volume-scaled features renderers feed to [AudioReactiveSmoother]. */
internal fun AudioFeatures.scaledFrame(): AudioFeatureFrame =
  AudioFeatureFrame(
    energy = scaledEnergy(),
    subBass = scaledSubBass(),
    bass = scaledBass(),
    lowMid = scaledLowMid(),
    mid = scaledMid(),
    highMid = scaledHighMid(),
    treble = scaledTreble(),
    centroid = scaledCentroid(),
    beat = scaledBeat(),
    spectralFlux = scaledSpectralFlux(),
    voice = voice,
    vocal = scaledVocal(),
    syllable = scaledSyllable(),
    vocalTone = vocalTone,
  )

/**
 * Converts lower-rate Audio Visualizer callbacks into continuous, frame-rate-independent
 * motion. Fast attacks retain musical transients while slower releases avoid twitchy geometry.
 */
internal class AudioReactiveSmoother {
  private var current = AudioFeatureFrame.Silence

  fun update(
    target: AudioFeatureFrame,
    deltaSeconds: Float,
  ): AudioFeatureFrame {
    val dt = deltaSeconds.coerceIn(0f, 1f / 20f)
    current =
      AudioFeatureFrame(
        energy = approach(current.energy, target.energy, dt, 0.050f, 0.22f),
        subBass = approach(current.subBass, target.subBass, dt, 0.040f, 0.20f),
        bass = approach(current.bass, target.bass, dt, 0.045f, 0.20f),
        lowMid = approach(current.lowMid, target.lowMid, dt, 0.055f, 0.22f),
        mid = approach(current.mid, target.mid, dt, 0.065f, 0.24f),
        highMid = approach(current.highMid, target.highMid, dt, 0.080f, 0.26f),
        treble = approach(current.treble, target.treble, dt, 0.090f, 0.28f),
        centroid = approach(current.centroid, target.centroid, dt, 0.250f, 0.38f),
        beat = approach(current.beat, target.beat, dt, 0.020f, 0.14f),
        spectralFlux = approach(current.spectralFlux, target.spectralFlux, dt, 0.025f, 0.16f),
        voice = approach(current.voice, target.voice, dt, 0.150f, 0.60f),
        vocal = approach(current.vocal, target.vocal, dt, 0.025f, 0.16f),
        syllable = approach(current.syllable, target.syllable, dt, 0.015f, 0.16f),
        vocalTone = approach(current.vocalTone, target.vocalTone, dt, 0.120f, 0.12f),
      )
    return current
  }

  private fun approach(
    current: Float,
    target: Float,
    dt: Float,
    attackSeconds: Float,
    releaseSeconds: Float,
  ): Float {
    val timeConstant = if (target > current) attackSeconds else releaseSeconds
    val amount = 1f - exp(-dt / timeConstant)
    return (current + (target - current) * amount).coerceIn(0f, 1f)
  }
}

/**
 * Time since the latest syllable, so every word can send a ripple through a visualizer. The
 * ripple's [strength] is fixed when the syllable starts, from the voice confidence and the volume.
 */
internal class WordRipple {
  var age = IDLE_SECONDS
    private set
  var strength = 0f
    private set
  private var wasRaised = false

  fun advance(
    features: AudioFeatures,
    deltaSeconds: Float,
  ) {
    // The analyzer raises the flag for one capture; renderers draw several frames during it.
    val raised = features.syllable >= 0.5f
    if (raised && !wasRaised) {
      age = 0f
      strength = ((0.55f + 0.45f * features.voice) * features.volumeScale).coerceIn(0f, 1f)
    } else {
      age = (age + deltaSeconds.coerceAtLeast(0f)).coerceAtMost(IDLE_SECONDS)
    }
    wasRaised = raised
  }

  companion object {
    /** Long enough for every ripple to have faded out. */
    const val IDLE_SECONDS = 10f
  }
}
