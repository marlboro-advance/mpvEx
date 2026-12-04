/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.ui.player

import app.gyrolet.mpvrx.BuildConfig
import `is`.xyz.mpv.MPVLib
import java.lang.reflect.Method
import java.nio.ByteBuffer

/**
 * Options, properties and commands that only FongMi's mpv provides. The other builds link mpvlib
 * variants without them, so every caller checks [isBuildSupported], and the extra JNI call is
 * looked up at runtime instead of being compiled against.
 */
internal object FongMiMpv {
  val isBuildSupported: Boolean
    get() = BuildConfig.MPV_SUPPORTS_FONGMI_EXTENSIONS

  const val MEDIA_LIVE = "media-live"
  const val AUDIO_PASSTHROUGH_FAILED = "audio-passthrough-failed"

  private const val MPV_ERROR_NOT_IMPLEMENTED = -19

  private val byteArrayGetter: Method? by lazy {
    if (!isBuildSupported) {
      null
    } else {
      runCatching { MPVLib::class.java.getMethod("getPropertyByteArray", String::class.java) }.getOrNull()
    }
  }

  /** Bytes of a byte-array property such as `albumart-data`. Callers hold the native lock. */
  fun getPropertyByteArray(property: String): ByteArray? =
    byteArrayGetter?.let { method -> runCatching { method.invoke(MPVLib, property) as? ByteArray }.getOrNull() }

  private val audioPcmSupport: Method? by lazy { lookup("supportsAudioPcm") }
  private val audioPcmCapture: Method? by lazy { lookup("setAudioPcmCapture", java.lang.Boolean.TYPE) }
  private val audioPcmReader: Method? by lazy {
    lookup("readAudioPcm", ByteBuffer::class.java, LongArray::class.java)
  }

  /** Whether this build's mpvlib can hand decoded audio to the app. Resolved without loading libmpv. */
  val hasAudioPcm: Boolean
    get() = audioPcmSupport != null && audioPcmCapture != null && audioPcmReader != null

  /** Whether the loaded libmpv delivers the decoded audio that [hasAudioPcm] promises. */
  fun supportsAudioPcm(): Boolean = callMpvLib(audioPcmSupport) == true

  /**
   * Starts or stops copying mpv's decoded audio into the queue [readAudioPcm] empties. Starting
   * empties the queue too. The registration belongs to the current libmpv core and ends with it.
   * Returns an mpv error code.
   */
  fun setAudioPcmCapture(enabled: Boolean): Int =
    callMpvLib(audioPcmCapture, enabled) as? Int ?: MPV_ERROR_NOT_IMPLEMENTED

  /**
   * Moves the oldest queued chunk of decoded audio into the direct [buffer], which holds at least
   * 64 KiB, and its eight describing values into [frame]. Returns the chunk's size in bytes, 0 when
   * the queue is empty, or a negative mpv error code. Needs no native lock.
   */
  fun readAudioPcm(
    buffer: ByteBuffer,
    frame: LongArray,
  ): Int = callMpvLib(audioPcmReader, buffer, frame) as? Int ?: MPV_ERROR_NOT_IMPLEMENTED

  private fun callMpvLib(
    method: Method?,
    vararg args: Any?,
  ): Any? = method?.let { runCatching { it.invoke(MPVLib, *args) }.getOrNull() }

  private fun lookup(
    name: String,
    vararg parameterTypes: Class<*>,
  ): Method? =
    if (!isBuildSupported) {
      null
    } else {
      runCatching { MPVLib::class.java.getMethod(name, *parameterTypes) }.getOrNull()
    }
}
