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

/**
 * Smooth voice motion for the visualizers.
 *
 * The analyzer reports the voice about 20 times a second and marks each syllable for a single
 * capture, so drawing those values directly steps and flickers. This eases the level, confidence,
 * and tone through every frame instead, and turns each syllable into a word ripple that swells in
 * over a few frames and fades out on its own. Up to [SLOTS] ripples are in flight at once, so a
 * new word never cuts an earlier one short.
 *
 * [volumeScaled] applies the shared output volume, like the renderers' other scaled features.
 */
internal class VoiceMotion(
  private val volumeScaled: Boolean = true,
) {
  /** Seconds since each ripple's syllable. Ripples travel outward with age at a renderer's speed. */
  val ages = FloatArray(SLOTS) { RIPPLE_SECONDS }

  /** Each ripple's strength this frame: 0 at its syllable, swelling, then fading back to 0. */
  val amplitudes = FloatArray(SLOTS)

  private val strengths = FloatArray(SLOTS)

  /** Eased vocal level, 0..1. */
  var level = 0f
    private set

  /** Eased confidence that someone is singing or speaking, 0..1. */
  var presence = 0f
    private set

  /** Eased vowel brightness, 0..1: dark vowels low, bright vowels high. Held while no one sings. */
  var tone = 0.5f
    private set

  /** The ripples' combined swell, 0..1, for glow and size. */
  var pulse = 0f
    private set

  private var levelLead = 0f
  private var wasRaised = false

  /**
   * Moves the voice on by [deltaSeconds]. While [active] is false no new ripple starts and the
   * level and confidence ease back to zero; ripples already in flight still finish.
   */
  fun advance(
    features: AudioFeatures,
    deltaSeconds: Float,
    active: Boolean = true,
  ) {
    val dt = deltaSeconds.coerceIn(0f, MAX_STEP_SECONDS)
    val gain = if (volumeScaled) features.volumeScale else 1f

    // The analyzer raises the flag for one capture; renderers draw several frames during it.
    val raised = active && features.syllable >= 0.5f
    if (raised && !wasRaised) startRipple((0.55f + 0.45f * features.voice) * gain)
    wasRaised = raised

    var swell = 0f
    for (slot in 0 until SLOTS) {
      val age = (ages[slot] + dt).coerceAtMost(RIPPLE_SECONDS)
      ages[slot] = age
      val amplitude = strengths[slot] * envelope(age)
      amplitudes[slot] = amplitude
      swell += amplitude
    }
    pulse = 1f - exp(-PULSE_GAIN * swell)

    // Two easing stages: the first follows the voice, the second rounds off its corners, so the
    // level never steps between captures and starts and stops without a jolt.
    val target = if (active) (features.vocal * gain).coerceIn(0f, 1f) else 0f
    val leadSeconds = if (target > levelLead) LEVEL_ATTACK_SECONDS else LEVEL_RELEASE_SECONDS
    levelLead += (target - levelLead) * ease(dt, leadSeconds)
    level += (levelLead - level) * ease(dt, LEVEL_FOLLOW_SECONDS)

    val presenceTarget = if (active) features.voice.coerceIn(0f, 1f) else 0f
    presence += (presenceTarget - presence) * ease(dt, PRESENCE_SECONDS)
    // Vowel brightness drifts only while someone sings or speaks, so silence keeps the last color.
    tone += (features.vocalTone.coerceIn(0f, 1f) - tone) * ease(dt, TONE_SECONDS) * presence
  }

  /** The ripples' combined height [distance] from where they start, running out at [speed], [width] wide. */
  fun ripplesAt(
    distance: Float,
    speed: Float,
    width: Float,
  ): Float {
    var sum = 0f
    for (slot in 0 until SLOTS) {
      val amplitude = amplitudes[slot]
      if (amplitude <= 0f) continue
      val offset = (distance - ages[slot] * speed) / width
      sum += amplitude * exp(-offset * offset)
    }
    return sum
  }

  fun reset() {
    ages.fill(RIPPLE_SECONDS)
    amplitudes.fill(0f)
    strengths.fill(0f)
    level = 0f
    levelLead = 0f
    presence = 0f
    tone = 0.5f
    pulse = 0f
    wasRaised = false
  }

  private fun startRipple(strength: Float) {
    // The oldest ripple is the faintest; with eight slots it has almost always finished.
    var slot = 0
    for (i in 1 until SLOTS) {
      if (ages[i] > ages[slot]) slot = i
    }
    ages[slot] = 0f
    strengths[slot] = strength.coerceIn(0f, 1f)
  }

  companion object {
    /** Ripples in flight at once; shaders receive them as two vec4s. */
    const val SLOTS = 8

    /** A ripple's whole life. Shaders size their travel so ripples fade out as they arrive. */
    const val RIPPLE_SECONDS = 1.3f

    private const val RISE_SECONDS = 0.14f
    private const val FADE_SECONDS = 0.40f
    private const val TAIL_START_SECONDS = 0.75f
    private const val PULSE_GAIN = 1.4f
    private const val LEVEL_ATTACK_SECONDS = 0.06f
    private const val LEVEL_RELEASE_SECONDS = 0.30f
    private const val LEVEL_FOLLOW_SECONDS = 0.09f
    private const val PRESENCE_SECONDS = 0.25f
    private const val TONE_SECONDS = 0.45f
    private const val MAX_STEP_SECONDS = 0.1f
    private const val PEAK_SAMPLES = 400

    private fun ease(
      dt: Float,
      seconds: Float,
    ): Float = 1f - exp(-dt / seconds)

    private fun smoothstep(
      edge0: Float,
      edge1: Float,
      x: Float,
    ): Float {
      val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
      return t * t * (3f - 2f * t)
    }

    /** Eases in from zero, decays, and reaches zero with zero slope at [RIPPLE_SECONDS]. */
    private fun rawEnvelope(age: Float): Float =
      smoothstep(0f, RISE_SECONDS, age) * exp(-age / FADE_SECONDS) *
        (1f - smoothstep(TAIL_START_SECONDS, RIPPLE_SECONDS, age))

    private val PEAK_SCALE = 1f / (0..PEAK_SAMPLES).maxOf { rawEnvelope(it * RIPPLE_SECONDS / PEAK_SAMPLES) }

    /** A ripple's strength [age] seconds after its syllable, peaking at 1 about 0.13 s in. */
    fun envelope(age: Float): Float = if (age >= RIPPLE_SECONDS) 0f else PEAK_SCALE * rawEnvelope(age)
  }
}
