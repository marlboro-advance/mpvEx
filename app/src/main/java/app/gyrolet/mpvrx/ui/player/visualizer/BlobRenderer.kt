/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.ui.player.visualizer

import android.content.Context
import android.opengl.GLES30
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

internal class BlobRenderer(
  private val context: Context,
  private val sourceAudio: AudioFeatures,
  initialPalette: VisualizerPalette,
  reducedMotion: Boolean,
  private val interaction: VisualizerInteraction,
) : VsyncRenderer {
  private val audio = AudioFeatures()
  private val audioSmoother = AudioReactiveSmoother()
  private val wordRipple = WordRipple()

  private var blobProgram = 0
  private var brightProgram = 0
  private var blurProgram = 0
  private var compositeProgram = 0

  @Suppress("LocalVariableName")
  private var uBlobMvp = -1

  @Suppress("LocalVariableName")
  private var uBlobTime = -1

  @Suppress("LocalVariableName")
  private var uBlobAudio = -1

  @Suppress("LocalVariableName")
  private var uBlobSubBass = -1

  @Suppress("LocalVariableName")
  private var uBlobBass = -1

  @Suppress("LocalVariableName")
  private var uBlobLowMid = -1

  @Suppress("LocalVariableName")
  private var uBlobMid = -1

  @Suppress("LocalVariableName")
  private var uBlobHighMid = -1

  @Suppress("LocalVariableName")
  private var uBlobTreble = -1

  @Suppress("LocalVariableName")
  private var uBlobBeat = -1

  @Suppress("LocalVariableName")
  private var uBlobFlux = -1

  @Suppress("LocalVariableName")
  private var uBlobVocal = -1

  @Suppress("LocalVariableName")
  private var uBlobSyllable = -1

  @Suppress("LocalVariableName")
  private var uBlobVocalTone = -1

  @Suppress("LocalVariableName")
  private var uBlobWordAge = -1

  @Suppress("LocalVariableName")
  private var uBlobWordStrength = -1

  @Suppress("LocalVariableName")
  private var uBlobColor = -1

  @Suppress("LocalVariableName")
  private var uBlobIntensity = -1

  @Suppress("LocalVariableName")
  private var uBrightScene = -1

  @Suppress("LocalVariableName")
  private var uBrightThreshold = -1

  @Suppress("LocalVariableName")
  private var uBlurImage = -1

  @Suppress("LocalVariableName")
  private var uBlurDirection = -1

  @Suppress("LocalVariableName")
  private var uCompositeScene = -1

  @Suppress("LocalVariableName")
  private var uCompositeBloom = -1

  @Suppress("LocalVariableName")
  private var uCompositeBloomStrength = -1

  @Suppress("LocalVariableName")
  private var uCompositeExposure = -1

  @Suppress("LocalVariableName")
  private var uSpectrum = -1

  private var meshVao = 0
  private var meshVbo = 0
  private var meshEbo = 0
  private var lineIndexCount = 0

  private var quadVao = 0
  private var quadVbo = 0

  private var sceneTarget = RenderTarget.EMPTY
  private var bloomA = RenderTarget.EMPTY
  private var bloomB = RenderTarget.EMPTY

  private var spectrumTexture = 0
  private val spectrumUploadBuffer =
    ByteBuffer
      .allocateDirect(512 * Float.SIZE_BYTES)
      .order(ByteOrder.nativeOrder())
      .asFloatBuffer()

  private var surfaceWidth = 1
  private var surfaceHeight = 1
  private var renderScale = 0.82f
  private var targetsDirty = true

  private val projection = FloatArray(16)
  private val view = FloatArray(16)
  private val model = FloatArray(16)
  private val viewModel = FloatArray(16)
  private val mvp = FloatArray(16)

  @Volatile private var palette = initialPalette

  @Volatile private var reducedMotionEnabled = reducedMotion
  private var appliedPalette: VisualizerPalette? = null
  private var primaryRgb = initialPalette.primaryRgb()
  private var secondaryRgb = initialPalette.secondaryRgb()
  private var tertiaryRgb = initialPalette.tertiaryRgb()
  private var smoothR = primaryRgb[0]
  private var smoothG = primaryRgb[1]
  private var smoothB = primaryRgb[2]

  // Drags tumble the blob a full 360 degrees in every direction.
  private val trackball = TrackballRotation(degreesPerWidth = 150f, degreesPerHeight = 100f)

  @Volatile private var pinchScale = 1f
  private var zoomDistance = 7.0f

  fun setPinchScale(scale: Float) {
    pinchScale = scale.coerceIn(0.60f, 1.30f)
  }

  fun getPinchScale(): Float = pinchScale

  fun updatePalette(value: VisualizerPalette) {
    palette = value
  }

  fun setReducedMotion(value: Boolean) {
    reducedMotionEnabled = value
  }

  private var elapsedSeconds = 0f
  private var previousFrameNanos = 0L
  private var frameTimeEmaMs = 16.6f
  private var qualityFrameCounter = 0

  fun addTouchRotation(
    normalizedDx: Float,
    normalizedDy: Float,
  ) {
    trackball.drag(normalizedDx, normalizedDy)
  }

  override fun onSurfaceCreated(
    gl: GL10?,
    config: EGLConfig?,
  ) {
    GLES30.glClearColor(0f, 0f, 0f, 0f)
    GLES30.glDisable(GLES30.GL_CULL_FACE)
    GLES30.glDisable(GLES30.GL_DEPTH_TEST)

    blobProgram =
      GlUtils.createProgram(
        GlUtils.readAssetText(context, "shaders/visualizer/blob/blob_vertex.glsl"),
        GlUtils.readAssetText(context, "shaders/visualizer/blob/blob_fragment.glsl"),
      )
    brightProgram =
      GlUtils.createProgram(
        GlUtils.readAssetText(context, "shaders/visualizer/blob/quad_vertex.glsl"),
        GlUtils.readAssetText(context, "shaders/visualizer/blob/bright_fragment.glsl"),
      )
    blurProgram =
      GlUtils.createProgram(
        GlUtils.readAssetText(context, "shaders/visualizer/blob/quad_vertex.glsl"),
        GlUtils.readAssetText(context, "shaders/visualizer/blob/blur_fragment.glsl"),
      )
    compositeProgram =
      GlUtils.createProgram(
        GlUtils.readAssetText(context, "shaders/visualizer/blob/quad_vertex.glsl"),
        GlUtils.readAssetText(context, "shaders/visualizer/blob/composite_fragment.glsl"),
      )

    cacheUniformLocations()
    createMesh()
    createQuad()
    createSpectrumTexture()
    elapsedSeconds = 0f
    previousFrameNanos = 0L
    targetsDirty = true
  }

  override fun onSurfaceChanged(
    gl: GL10?,
    width: Int,
    height: Int,
  ) {
    surfaceWidth = max(1, width)
    surfaceHeight = max(1, height)
    renderScale =
      when {
        width.toLong() * height.toLong() >= 3_000_000L -> 0.68f
        width.toLong() * height.toLong() >= 2_000_000L -> 0.76f
        else -> 0.86f
      }
    targetsDirty = true

    val aspect = surfaceWidth.toFloat() / surfaceHeight.toFloat()
    Matrix.perspectiveM(projection, 0, 45f, aspect, 0.1f, 30f)
    Matrix.setLookAtM(view, 0, 0f, -0.18f, zoomDistance, 0f, 0f, 0f, 0f, 1f, 0f)
  }

  override fun onFrame(frameTimeNanos: Long) {
    val frameSeconds =
      if (previousFrameNanos == 0L || frameTimeNanos - previousFrameNanos > 250_000_000L) {
        1f / 60f
      } else {
        ((frameTimeNanos - previousFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
      }
    previousFrameNanos = frameTimeNanos
    elapsedSeconds += frameSeconds
    frameTimeEmaMs += (frameSeconds * 1_000f - frameTimeEmaMs) * (1f - 0.975f.pow(frameSeconds * 60f))
    updateSmoothedAudio(frameSeconds)
    interaction.advance(frameSeconds)
    updatePaletteIfNeeded()

    if (targetsDirty) recreateTargets()
    updateAdaptiveQuality()
    val visualTime = if (reducedMotionEnabled) 0f else elapsedSeconds
    updateMatrices(visualTime, frameSeconds)
    updateColor(visualTime, frameSeconds)

    renderBlob(visualTime)
    extractBrightPass()
    blurBloom(horizontal = true)
    blurBloom(horizontal = false)
    compositeToScreen()
  }

  private fun updateSmoothedAudio(deltaSeconds: Float) {
    val smoothed = audioSmoother.update(sourceAudio.scaledFrame(), deltaSeconds)
    wordRipple.advance(sourceAudio, deltaSeconds)
    audio.energy = smoothed.energy
    audio.subBass = smoothed.subBass
    audio.bass = smoothed.bass
    audio.lowMid = smoothed.lowMid
    audio.mid = smoothed.mid
    audio.highMid = smoothed.highMid
    audio.treble = smoothed.treble
    audio.centroid = smoothed.centroid
    audio.beat = smoothed.beat
    audio.spectralFlux = smoothed.spectralFlux
    audio.voice = smoothed.voice
    audio.vocal = smoothed.vocal
    audio.syllable = smoothed.syllable
    audio.vocalTone = smoothed.vocalTone
    audio.active = sourceAudio.active
  }

  private fun createMesh() {
    val mesh = Icosphere.create(subdivisions = 5)
    val vertices: FloatBuffer = GlUtils.floatBuffer(mesh.positions)
    val indices: IntBuffer = GlUtils.intBuffer(mesh.lineIndices)
    lineIndexCount = mesh.lineIndices.size

    val vaos = IntArray(1)
    val buffers = IntArray(2)
    GLES30.glGenVertexArrays(1, vaos, 0)
    GLES30.glGenBuffers(2, buffers, 0)
    meshVao = vaos[0]
    meshVbo = buffers[0]
    meshEbo = buffers[1]

    GLES30.glBindVertexArray(meshVao)
    GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, meshVbo)
    GLES30.glBufferData(
      GLES30.GL_ARRAY_BUFFER,
      mesh.positions.size * Float.SIZE_BYTES,
      vertices,
      GLES30.GL_STATIC_DRAW,
    )
    GLES30.glEnableVertexAttribArray(0)
    GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 3 * Float.SIZE_BYTES, 0)

    GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, meshEbo)
    GLES30.glBufferData(
      GLES30.GL_ELEMENT_ARRAY_BUFFER,
      mesh.lineIndices.size * Int.SIZE_BYTES,
      indices,
      GLES30.GL_STATIC_DRAW,
    )
    GLES30.glBindVertexArray(0)
  }

  private fun createQuad() {
    val vertices =
      floatArrayOf(
        -1f,
        -1f,
        0f,
        0f,
        1f,
        -1f,
        1f,
        0f,
        -1f,
        1f,
        0f,
        1f,
        1f,
        1f,
        1f,
        1f,
      )
    val buffer = GlUtils.floatBuffer(vertices)
    val vaos = IntArray(1)
    val vbos = IntArray(1)
    GLES30.glGenVertexArrays(1, vaos, 0)
    GLES30.glGenBuffers(1, vbos, 0)
    quadVao = vaos[0]
    quadVbo = vbos[0]

    GLES30.glBindVertexArray(quadVao)
    GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadVbo)
    GLES30.glBufferData(
      GLES30.GL_ARRAY_BUFFER,
      vertices.size * Float.SIZE_BYTES,
      buffer,
      GLES30.GL_STATIC_DRAW,
    )
    GLES30.glEnableVertexAttribArray(0)
    GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 4 * Float.SIZE_BYTES, 0)
    GLES30.glEnableVertexAttribArray(1)
    GLES30.glVertexAttribPointer(
      1,
      2,
      GLES30.GL_FLOAT,
      false,
      4 * Float.SIZE_BYTES,
      2 * Float.SIZE_BYTES,
    )
    GLES30.glBindVertexArray(0)
  }

  private fun createSpectrumTexture() {
    val tex = IntArray(1)
    GLES30.glGenTextures(1, tex, 0)
    spectrumTexture = tex[0]
    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, spectrumTexture)
    GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
    GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
    GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
    GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
    GLES30.glTexImage2D(
      GLES30.GL_TEXTURE_2D,
      0,
      GLES30.GL_R32F,
      512,
      1,
      0,
      GLES30.GL_RED,
      GLES30.GL_FLOAT,
      null,
    )
    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
  }

  private fun updateSpectrumTexture(
    spectrum: FloatArray,
    volumeScale: Float,
  ) {
    spectrumUploadBuffer.clear()
    val active = sourceAudio.active
    val scale = if (active) volumeScale else 0f
    val populatedBins = min(spectrum.size, 512)
    for (index in 0 until populatedBins) {
      spectrumUploadBuffer.put(spectrum[index] * scale)
    }
    for (index in populatedBins until 512) {
      spectrumUploadBuffer.put(0f)
    }
    spectrumUploadBuffer.flip()
    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, spectrumTexture)
    GLES30.glTexSubImage2D(
      GLES30.GL_TEXTURE_2D,
      0,
      0,
      0,
      512,
      1,
      GLES30.GL_RED,
      GLES30.GL_FLOAT,
      spectrumUploadBuffer,
    )
    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
  }

  @Suppress("LocalVariableName")
  private fun updateMatrices(
    time: Float,
    deltaSeconds: Float,
  ) {
    trackball.advance(1f - 0.935f.pow(deltaSeconds * 60f))

    Matrix.setIdentityM(model, 0)
    val pointerMotion = if (reducedMotionEnabled) 0.2f else 1f
    Matrix.translateM(
      model,
      0,
      interaction.x * 0.35f * pointerMotion,
      interaction.y * 0.25f * pointerMotion,
      0f,
    )
    // The pointer lean follows the screen; the idle spin turns the blob about its own axes. A drag
    // still turns it under reduced motion, which only stops the motion nobody asked for.
    if (!reducedMotionEnabled) {
      Matrix.rotateM(model, 0, interaction.x * 14f, 0f, 1f, 0f)
      Matrix.rotateM(model, 0, -interaction.y * 10f, 1f, 0f, 0f)
    }
    trackball.applyTo(model)
    if (!reducedMotionEnabled) {
      Matrix.rotateM(model, 0, time * (4.5f + audio.mid * 5f), 0f, 1f, 0f)
      Matrix.rotateM(model, 0, time * 1.7f, 1f, 0f, 0f)
    }
    val reactiveScale =
      if (reducedMotionEnabled) {
        1.20f + audio.energy * 0.025f + audio.vocal * 0.008f
      } else {
        1.15f + audio.energy * 0.12f + audio.bass * 0.09f + audio.subBass * 0.06f + audio.beat * 0.06f +
          audio.vocal * 0.04f
      }
    val scale = pinchScale * reactiveScale
    Matrix.scaleM(model, 0, scale, scale, scale)
    Matrix.multiplyMM(viewModel, 0, view, 0, model, 0)
    Matrix.multiplyMM(mvp, 0, projection, 0, viewModel, 0)
  }

  private fun updateColor(
    time: Float,
    deltaSeconds: Float,
  ) {
    val drift = if (reducedMotionEnabled) 0f else (kotlin.math.sin(time * 0.24f) + 1f) * 0.08f
    val spectralMix = (audio.centroid * 0.72f + audio.treble * 0.18f + drift).coerceIn(0f, 1f)
    val beatMix = (audio.beat * 0.68f + audio.spectralFlux * 0.32f).coerceIn(0f, 1f)
    // The voice tints the blob between the secondary and tertiary colors, by vowel brightness.
    val voiceMix = (audio.vocal * 0.55f + audio.syllable * 0.30f).coerceIn(0f, 0.75f)
    val toneR = lerp(secondaryRgb[0], tertiaryRgb[0], audio.vocalTone)
    val toneG = lerp(secondaryRgb[1], tertiaryRgb[1], audio.vocalTone)
    val toneB = lerp(secondaryRgb[2], tertiaryRgb[2], audio.vocalTone)
    val musicR = lerp(lerp(primaryRgb[0], secondaryRgb[0], spectralMix), tertiaryRgb[0], beatMix)
    val musicG = lerp(lerp(primaryRgb[1], secondaryRgb[1], spectralMix), tertiaryRgb[1], beatMix)
    val musicB = lerp(lerp(primaryRgb[2], secondaryRgb[2], spectralMix), tertiaryRgb[2], beatMix)
    val targetR = lerp(musicR, toneR, voiceMix)
    val targetG = lerp(musicG, toneG, voiceMix)
    val targetB = lerp(musicB, toneB, voiceMix)

    val colorSpeed =
      1f - (1f - (0.055f + audio.energy * 0.08f + audio.beat * 0.12f + audio.syllable * 0.10f)).pow(deltaSeconds * 60f)
    smoothR += (targetR - smoothR) * colorSpeed
    smoothG += (targetG - smoothG) * colorSpeed
    smoothB += (targetB - smoothB) * colorSpeed
  }

  @Suppress("LocalVariableName")
  private fun renderBlob(time: Float) {
    GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, sceneTarget.fbo)
    GLES30.glViewport(0, 0, sceneTarget.width, sceneTarget.height)
    GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
    GLES30.glEnable(GLES30.GL_BLEND)
    GLES30.glBlendFuncSeparate(
      GLES30.GL_SRC_ALPHA,
      GLES30.GL_ONE,
      GLES30.GL_ONE,
      GLES30.GL_ONE_MINUS_SRC_ALPHA,
    )

    GLES30.glUseProgram(blobProgram)
    GLES30.glUniformMatrix4fv(uBlobMvp, 1, false, mvp, 0)
    GLES30.glUniform1f(uBlobTime, time)
    GLES30.glUniform1f(uBlobAudio, max(audio.energy, 0.035f))
    GLES30.glUniform1f(uBlobSubBass, audio.subBass)
    GLES30.glUniform1f(uBlobBass, audio.bass)
    GLES30.glUniform1f(uBlobLowMid, audio.lowMid)
    GLES30.glUniform1f(uBlobMid, audio.mid)
    GLES30.glUniform1f(uBlobHighMid, audio.highMid)
    GLES30.glUniform1f(uBlobTreble, audio.treble)
    GLES30.glUniform1f(uBlobBeat, audio.beat)
    GLES30.glUniform1f(uBlobFlux, audio.spectralFlux)
    GLES30.glUniform1f(uBlobVocal, audio.vocal)
    GLES30.glUniform1f(uBlobSyllable, audio.syllable)
    GLES30.glUniform1f(uBlobVocalTone, audio.vocalTone)
    // Reduced motion keeps the voice's color and glow but not its traveling ripple.
    GLES30.glUniform1f(uBlobWordAge, if (reducedMotionEnabled) WordRipple.IDLE_SECONDS else wordRipple.age)
    GLES30.glUniform1f(uBlobWordStrength, wordRipple.strength)
    GLES30.glUniform3f(uBlobColor, smoothR, smoothG, smoothB)
    GLES30.glUniform1f(
      uBlobIntensity,
      0.38f + audio.energy * 0.28f + audio.beat * 0.22f + audio.vocal * 0.16f + audio.syllable * 0.10f,
    )

    updateSpectrumTexture(sourceAudio.spectrum, sourceAudio.volumeScale)
    bindTexture(0, spectrumTexture, uSpectrum)

    GLES30.glLineWidth(1.4f)
    GLES30.glBindVertexArray(meshVao)
    GLES30.glDrawElements(GLES30.GL_LINES, lineIndexCount, GLES30.GL_UNSIGNED_INT, 0)
    GLES30.glBindVertexArray(0)
    GLES30.glDisable(GLES30.GL_BLEND)
  }

  @Suppress("LocalVariableName")
  private fun extractBrightPass() {
    GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, bloomA.fbo)
    GLES30.glViewport(0, 0, bloomA.width, bloomA.height)
    GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
    GLES30.glUseProgram(brightProgram)
    bindTexture(0, sceneTarget.texture, uBrightScene)
    GLES30.glUniform1f(
      uBrightThreshold,
      (0.52f - audio.energy * 0.04f).coerceAtLeast(0.42f),
    )
    drawQuad()
  }

  @Suppress("LocalVariableName")
  private fun blurBloom(horizontal: Boolean) {
    val source = if (horizontal) bloomA else bloomB
    val target = if (horizontal) bloomB else bloomA
    GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, target.fbo)
    GLES30.glViewport(0, 0, target.width, target.height)
    GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
    GLES30.glUseProgram(blurProgram)
    bindTexture(0, source.texture, uBlurImage)
    val dx = if (horizontal) 1f / source.width.toFloat() else 0f
    val dy = if (horizontal) 0f else 1f / source.height.toFloat()
    GLES30.glUniform2f(uBlurDirection, dx, dy)
    drawQuad()
  }

  @Suppress("LocalVariableName")
  private fun compositeToScreen() {
    GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    GLES30.glViewport(0, 0, surfaceWidth, surfaceHeight)
    GLES30.glClearColor(0f, 0f, 0f, 0f)
    GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
    GLES30.glUseProgram(compositeProgram)
    bindTexture(0, sceneTarget.texture, uCompositeScene)
    bindTexture(1, bloomA.texture, uCompositeBloom)
    GLES30.glUniform1f(
      uCompositeBloomStrength,
      0.34f + audio.energy * 0.24f + audio.beat * 0.12f + audio.vocal * 0.10f,
    )
    GLES30.glUniform1f(uCompositeExposure, 0.82f)
    drawQuad()
  }

  private fun drawQuad() {
    GLES30.glBindVertexArray(quadVao)
    GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
    GLES30.glBindVertexArray(0)
  }

  @Suppress("LocalVariableName")
  private fun bindTexture(
    unit: Int,
    texture: Int,
    samplerLocation: Int,
  ) {
    GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
    GLES30.glUniform1i(samplerLocation, unit)
  }

  private fun recreateTargets() {
    deleteTarget(sceneTarget)
    deleteTarget(bloomA)
    deleteTarget(bloomB)

    val sceneWidth = max(1, (surfaceWidth * renderScale).toInt())
    val sceneHeight = max(1, (surfaceHeight * renderScale).toInt())
    val bloomWidth = max(1, sceneWidth / 2)
    val bloomHeight = max(1, sceneHeight / 2)

    sceneTarget = createTarget(sceneWidth, sceneHeight, "scene")
    bloomA = createTarget(bloomWidth, bloomHeight, "bloom-a")
    bloomB = createTarget(bloomWidth, bloomHeight, "bloom-b")
    targetsDirty = false
  }

  private fun createTarget(
    width: Int,
    height: Int,
    label: String,
  ): RenderTarget {
    val textures = IntArray(1)
    val framebuffers = IntArray(1)
    GLES30.glGenTextures(1, textures, 0)
    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures[0])
    GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
    GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
    GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
    GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
    GLES30.glTexImage2D(
      GLES30.GL_TEXTURE_2D,
      0,
      GLES30.GL_RGBA,
      width,
      height,
      0,
      GLES30.GL_RGBA,
      GLES30.GL_UNSIGNED_BYTE,
      null,
    )

    GLES30.glGenFramebuffers(1, framebuffers, 0)
    GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, framebuffers[0])
    GLES30.glFramebufferTexture2D(
      GLES30.GL_FRAMEBUFFER,
      GLES30.GL_COLOR_ATTACHMENT0,
      GLES30.GL_TEXTURE_2D,
      textures[0],
      0,
    )
    GlUtils.checkFramebuffer(label)
    GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    return RenderTarget(framebuffers[0], textures[0], width, height)
  }

  private fun deleteTarget(target: RenderTarget) {
    if (target.fbo != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(target.fbo), 0)
    if (target.texture != 0) GLES30.glDeleteTextures(1, intArrayOf(target.texture), 0)
  }

  private fun updateAdaptiveQuality() {
    qualityFrameCounter++
    if (qualityFrameCounter < 180) return
    qualityFrameCounter = 0

    val previous = renderScale
    renderScale =
      when {
        frameTimeEmaMs > 20.5f -> max(0.55f, renderScale - 0.07f)
        frameTimeEmaMs < 14.2f -> min(0.90f, renderScale + 0.04f)
        else -> renderScale
      }
    if (kotlin.math.abs(previous - renderScale) > 0.001f) targetsDirty = true
  }

  @Suppress("LocalVariableName")
  private fun cacheUniformLocations() {
    uBlobMvp = GLES30.glGetUniformLocation(blobProgram, "uMvp")
    uBlobTime = GLES30.glGetUniformLocation(blobProgram, "uTime")
    uBlobAudio = GLES30.glGetUniformLocation(blobProgram, "uAudio")
    uBlobSubBass = GLES30.glGetUniformLocation(blobProgram, "uSubBass")
    uBlobBass = GLES30.glGetUniformLocation(blobProgram, "uBass")
    uBlobLowMid = GLES30.glGetUniformLocation(blobProgram, "uLowMid")
    uBlobMid = GLES30.glGetUniformLocation(blobProgram, "uMid")
    uBlobHighMid = GLES30.glGetUniformLocation(blobProgram, "uHighMid")
    uBlobTreble = GLES30.glGetUniformLocation(blobProgram, "uTreble")
    uBlobBeat = GLES30.glGetUniformLocation(blobProgram, "uBeat")
    uBlobFlux = GLES30.glGetUniformLocation(blobProgram, "uFlux")
    uBlobVocal = GLES30.glGetUniformLocation(blobProgram, "uVocal")
    uBlobSyllable = GLES30.glGetUniformLocation(blobProgram, "uSyllable")
    uBlobVocalTone = GLES30.glGetUniformLocation(blobProgram, "uVocalTone")
    uBlobWordAge = GLES30.glGetUniformLocation(blobProgram, "uWordAge")
    uBlobWordStrength = GLES30.glGetUniformLocation(blobProgram, "uWordStrength")
    uBlobColor = GLES30.glGetUniformLocation(blobProgram, "uColor")
    uBlobIntensity = GLES30.glGetUniformLocation(blobProgram, "uIntensity")
    uSpectrum = GLES30.glGetUniformLocation(blobProgram, "uSpectrum")
    uBrightScene = GLES30.glGetUniformLocation(brightProgram, "uScene")
    uBrightThreshold = GLES30.glGetUniformLocation(brightProgram, "uThreshold")
    uBlurImage = GLES30.glGetUniformLocation(blurProgram, "uImage")
    uBlurDirection = GLES30.glGetUniformLocation(blurProgram, "uDirection")
    uCompositeScene = GLES30.glGetUniformLocation(compositeProgram, "uScene")
    uCompositeBloom = GLES30.glGetUniformLocation(compositeProgram, "uBloom")
    uCompositeBloomStrength = GLES30.glGetUniformLocation(compositeProgram, "uBloomStrength")
    uCompositeExposure = GLES30.glGetUniformLocation(compositeProgram, "uExposure")
  }

  private fun updatePaletteIfNeeded() {
    val next = palette
    if (next == appliedPalette) return
    primaryRgb = next.primaryRgb()
    secondaryRgb = next.secondaryRgb()
    tertiaryRgb = next.tertiaryRgb()
    GLES30.glClearColor(0f, 0f, 0f, 0f)
    if (appliedPalette == null) {
      smoothR = primaryRgb[0]
      smoothG = primaryRgb[1]
      smoothB = primaryRgb[2]
    }
    appliedPalette = next
  }

  private fun lerp(
    start: Float,
    end: Float,
    amount: Float,
  ): Float = start + (end - start) * amount

  private data class RenderTarget(
    val fbo: Int,
    val texture: Int,
    val width: Int,
    val height: Int,
  ) {
    companion object {
      val EMPTY = RenderTarget(0, 0, 1, 1)
    }
  }
}
