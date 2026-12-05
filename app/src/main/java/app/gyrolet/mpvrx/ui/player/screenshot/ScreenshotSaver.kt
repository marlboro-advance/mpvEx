/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.ui.player.screenshot

import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import app.gyrolet.mpvrx.preferences.PlayerPreferences
import app.gyrolet.mpvrx.ui.player.MediaCodecEmbed
import app.gyrolet.mpvrx.ui.player.PlaybackSession
import app.gyrolet.mpvrx.ui.player.PlayerActivity
import app.gyrolet.mpvrx.utils.storage.FileTypeUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class ScreenshotFormat(
  val title: String,
  val mpvValue: String,
  val extension: String,
  val mimeType: String,
  val androidFallback: Boolean,
) {
  PNG("PNG", "png", "png", "image/png", true),
  JPG("JPG", "jpg", "jpg", "image/jpeg", true),
  JPEG("JPEG", "jpeg", "jpeg", "image/jpeg", true),
  WEBP("WebP", "webp", "webp", "image/webp", true),
}

data class ScreenshotSettings(
  val format: ScreenshotFormat = ScreenshotFormat.PNG,
  val template: String = "mpv_snapshot_%Y%m%d_%H%M%S",
  val quality: Int = 90,
  val pngCompression: Int = 7,
  val webpLossless: Boolean = false,
) {
  companion object {
    fun fromPreferences(preferences: PlayerPreferences): ScreenshotSettings =
      ScreenshotSettings(
        format = preferences.screenshotFormat.get(),
        template = preferences.screenshotTemplate.get(),
        quality = preferences.screenshotQuality.get(),
        pngCompression = preferences.screenshotPngCompression.get(),
        webpLossless = preferences.screenshotWebpLossless.get(),
      )
  }
}

data class ScreenshotSaveResult(
  val displayName: String,
  val uri: Uri?,
  val file: File?,
)

/** mpv produced no frame — normally because the video has not finished loading yet (§6). */
class FrameCaptureUnavailableException : IllegalStateException("mpv could not capture a frame")

object ScreenshotSaver {
  private const val SNAPSHOT_FOLDER = "mpvSnaps"

  /** Snapshots carry a `mpv_snap_` prefix so the gallery keeps them distinguishable from plain screenshots. */
  private const val LOSSLESS_TEMPLATE = "mpv_snap_%Y%m%d_%H%M%S"

  private const val SCREENSHOT_WRITE_POLL_MS = 25L
  private const val SCREENSHOT_WRITE_TIMEOUT_MS = 3_000L

  suspend fun save(
    context: Context,
    settings: ScreenshotSettings,
    includeSubtitles: Boolean,
  ): Result<ScreenshotSaveResult> =
    withContext(Dispatchers.IO) {
      runCatching {
        applyMpvScreenshotOptions(settings)
        val displayName =
          ScreenshotTemplate.buildFileName(
            template = settings.template,
            extension = settings.format.extension,
            filename = PlaybackSession.getPropertyString("filename"),
            filenameNoExt = PlaybackSession.getPropertyString("filename/no-ext"),
            mediaTitle = PlaybackSession.getPropertyString("media-title"),
            sessionTitle =
              PlaybackSession.state.value.currentItem
                ?.title,
            path = PlaybackSession.getPropertyString("path"),
            positionSeconds = PlaybackSession.getPropertyDouble("time-pos") ?: 0.0,
          )
        val tempFile =
          if (isDirectOutputActive()) {
            captureDirectOutput(
              context = context,
              extension = settings.format.extension,
              compressFormat = settings.compressFormat(),
              quality = settings.compressQuality(),
              includeSubtitles = includeSubtitles,
            ) ?: throw FrameCaptureUnavailableException()
          } else {
            captureNative(context, settings, includeSubtitles)
              ?: captureWithAndroidFallback(context, settings, includeSubtitles)
              ?: error("mpv does not support ${settings.format.title} format on this device")
          }

        saveToPictures(context, tempFile, displayName, settings.format).also {
          tempFile.delete()
        }
      }
    }

  /**
   * Captures the current frame as a lossless PNG into the system gallery, independent of the user's
   * configured screenshot format — a frame capture must keep the original quality (FR-02), and the
   * user's screenshot preferences must survive the call untouched.
   *
   * Returns the gallery location so the caller can record it; the image is not kept in app storage.
   */
  suspend fun saveLosslessToGallery(
    context: Context,
    includeSubtitles: Boolean,
  ): Result<ScreenshotSaveResult> =
    withContext(Dispatchers.IO) {
      runCatching {
        val displayName =
          ScreenshotTemplate.buildFileName(
            template = LOSSLESS_TEMPLATE,
            extension = ScreenshotFormat.PNG.extension,
            filename = PlaybackSession.getPropertyString("filename"),
            filenameNoExt = PlaybackSession.getPropertyString("filename/no-ext"),
            mediaTitle = PlaybackSession.getPropertyString("media-title"),
            sessionTitle =
              PlaybackSession.state.value.currentItem
                ?.title,
            path = PlaybackSession.getPropertyString("path"),
            positionSeconds = PlaybackSession.getPropertyDouble("time-pos") ?: 0.0,
          )
        val tempFile =
          if (isDirectOutputActive()) {
            captureDirectOutput(
              context = context,
              extension = ScreenshotFormat.PNG.extension,
              compressFormat = Bitmap.CompressFormat.PNG,
              quality = 100,
              includeSubtitles = includeSubtitles,
            )
          } else {
            captureLosslessPng(context, includeSubtitles)
          } ?: throw FrameCaptureUnavailableException()

        saveToPictures(context, tempFile, displayName, ScreenshotFormat.PNG).also {
          tempFile.delete()
        }
      }
    }

  /**
   * Native `screenshot-to-file` with PNG forced. Unlike [captureWithAndroidFallback] this never
   * re-encodes through Bitmap.compress, so the frame is bit-exact.
   */
  private suspend fun captureLosslessPng(
    context: Context,
    includeSubtitles: Boolean,
  ): File? {
    val tempFile = File(context.cacheDir, "mpvrx_frame_capture.png")
    tempFile.delete()
    // screenshot-to-file infers PNG from the .png extension (mpv ignores screenshot-format here).
    PlaybackSession.command("screenshot-to-file", tempFile.absolutePath, if (includeSubtitles) "subtitles" else "video")
    return awaitScreenshotFile(tempFile)
  }

  /**
   * mpv encodes the screenshot on its own playloop, so the command returning says nothing about the
   * file. Waiting for the size to stop growing is the earliest point the PNG is known complete: a
   * fixed sleep either wastes time on a small frame or hands back a half-written image if shortened.
   */
  private suspend fun awaitScreenshotFile(file: File): File? {
    val deadline = System.currentTimeMillis() + SCREENSHOT_WRITE_TIMEOUT_MS
    var previousLength = -1L
    while (System.currentTimeMillis() < deadline) {
      val length = if (file.exists()) file.length() else -1L
      if (length > 0L && length == previousLength) return file
      previousLength = length
      delay(SCREENSHOT_WRITE_POLL_MS)
    }
    return file.takeIf { it.exists() && it.length() > 0L }
  }

  fun applyMpvScreenshotOptions(settings: ScreenshotSettings) {
    PlaybackSession.setOptionString("screenshot-format", settings.format.mpvValue)
    PlaybackSession.setOptionString("screenshot-template", settings.template)
    PlaybackSession.setOptionString("screenshot-jpeg-quality", settings.quality.coerceIn(0, 100).toString())
    PlaybackSession.setOptionString("screenshot-webp-quality", settings.quality.coerceIn(0, 100).toString())
    PlaybackSession.setOptionString("screenshot-png-compression", settings.pngCompression.coerceIn(0, 9).toString())
    PlaybackSession.setOptionString("screenshot-webp-lossless", if (settings.webpLossless) "yes" else "no")
  }

  private suspend fun captureNative(
    context: Context,
    settings: ScreenshotSettings,
    includeSubtitles: Boolean,
  ): File? {
    val tempFile = File(context.cacheDir, "mpvrx_snapshot_native.${settings.format.extension}")
    tempFile.delete()
    PlaybackSession.command("screenshot-to-file", tempFile.absolutePath, if (includeSubtitles) "subtitles" else "video")
    return awaitScreenshotFile(tempFile)
  }

  private suspend fun captureWithAndroidFallback(
    context: Context,
    settings: ScreenshotSettings,
    includeSubtitles: Boolean,
  ): File? {
    if (!settings.format.androidFallback) return null

    val sourcePng = File(context.cacheDir, "mpvrx_snapshot_fallback_source.png")
    sourcePng.delete()
    PlaybackSession.command(
      "screenshot-to-file",
      sourcePng.absolutePath,
      if (includeSubtitles) "subtitles" else "video",
    )
    if (awaitScreenshotFile(sourcePng) == null) return null

    if (settings.format == ScreenshotFormat.PNG) {
      return sourcePng
    }

    val bitmap = BitmapFactory.decodeFile(sourcePng.absolutePath) ?: return null
    val output = File(context.cacheDir, "mpvrx_snapshot_fallback.${settings.format.extension}")
    output.delete()
    output.outputStream().use { stream ->
      if (!bitmap.compress(settings.compressFormat(), settings.compressQuality(), stream)) {
        error("Android encoder failed for ${settings.format.title}")
      }
    }
    bitmap.recycle()
    sourcePng.delete()
    applyMpvScreenshotOptions(settings)
    return output.takeIf { it.exists() && it.length() > 0L }
  }

  /**
   * vo=mediacodec_embed (MediaCodec embed setting, Dolby Vision passthrough) has no mpv screenshot
   * support, so the frame is copied from the video Surface at the video's native size instead.
   */
  private suspend fun captureDirectOutput(
    context: Context,
    extension: String,
    compressFormat: Bitmap.CompressFormat,
    quality: Int,
    includeSubtitles: Boolean,
  ): File? {
    val host = context.findPlayerActivity()?.player ?: return null
    val (width, height) = nativeVideoSize() ?: (host.width to host.height)
    val bitmap =
      host.captureDirectVideoFrame(width, height, includeSubtitles, isHdr = isHdrVideo())
        ?: return null
    val output = File(context.cacheDir, "mpvrx_snapshot_direct.$extension")
    output.delete()
    try {
      output.outputStream().use { stream ->
        if (!bitmap.compress(compressFormat, quality, stream)) return null
      }
    } finally {
      bitmap.recycle()
    }
    return output.takeIf { it.exists() && it.length() > 0L }
  }

  private fun isDirectOutputActive(): Boolean {
    val currentVo = PlaybackSession.getPropertyString("current-vo")
    if (!currentVo.isNullOrBlank()) {
      return currentVo == "mediacodec_embed"
    }
    return MediaCodecEmbed.isActive()
  }

  private fun isHdrVideo(): Boolean {
    val gamma =
      (
        PlaybackSession.getPropertyString("video-params/gamma")
          ?: PlaybackSession.getPropertyString("video-out-params/gamma")
      )?.lowercase(Locale.US)
    if (gamma == "pq" || gamma == "hlg" || gamma == "st2084" || gamma == "arib-std-b67") {
      return true
    }
    val matrix = PlaybackSession.getPropertyString("video-params/colormatrix")?.lowercase(Locale.US)
    if (matrix == "dolbyvision") return true
    val sigPeak = PlaybackSession.getPropertyDouble("video-params/sig-peak")
    return sigPeak != null && sigPeak > 1.0
  }

  private fun nativeVideoSize(): Pair<Int, Int>? {
    val width =
      PlaybackSession.getPropertyInt("video-params/dw")?.takeIf { it > 0 }
        ?: PlaybackSession.getPropertyInt("width")?.takeIf { it > 0 }
        ?: return null
    val height =
      PlaybackSession.getPropertyInt("video-params/dh")?.takeIf { it > 0 }
        ?: PlaybackSession.getPropertyInt("height")?.takeIf { it > 0 }
        ?: return null
    val rotate = PlaybackSession.getPropertyInt("video-params/rotate") ?: 0
    return if (rotate % 180 != 0) height to width else width to height
  }

  private tailrec fun Context.findPlayerActivity(): PlayerActivity? =
    when (this) {
      is PlayerActivity -> this
      is ContextWrapper -> baseContext.findPlayerActivity()
      else -> null
    }

  @Suppress("DEPRECATION")
  private fun ScreenshotSettings.compressFormat(): Bitmap.CompressFormat =
    when (format) {
      ScreenshotFormat.JPG,
      ScreenshotFormat.JPEG,
      -> Bitmap.CompressFormat.JPEG
      ScreenshotFormat.WEBP ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && webpLossless) {
          Bitmap.CompressFormat.WEBP_LOSSLESS
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
          Bitmap.CompressFormat.WEBP_LOSSY
        } else {
          Bitmap.CompressFormat.WEBP
        }
      ScreenshotFormat.PNG -> Bitmap.CompressFormat.PNG
    }

  private fun ScreenshotSettings.compressQuality(): Int =
    when (format) {
      ScreenshotFormat.PNG -> 100 // Bitmap.compress ignores quality for PNG; mpv has its own compression option.
      ScreenshotFormat.WEBP ->
        if (webpLossless &&
          Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        ) {
          100
        } else {
          quality.coerceIn(0, 100)
        }
      else -> quality.coerceIn(0, 100)
    }

  private fun saveToPictures(
    context: Context,
    tempFile: File,
    displayName: String,
    format: ScreenshotFormat,
  ): ScreenshotSaveResult {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      val values =
        ContentValues().apply {
          put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
          put(MediaStore.Images.Media.MIME_TYPE, format.mimeType)
          put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$SNAPSHOT_FOLDER")
          put(MediaStore.Images.Media.IS_PENDING, 1)
        }
      val resolver = context.contentResolver
      val uri =
        resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
          ?: error("Failed to create MediaStore entry")
      resolver.openOutputStream(uri)?.use { output ->
        tempFile.inputStream().use { input -> input.copyTo(output) }
      } ?: error("Failed to open MediaStore output")
      values.clear()
      values.put(MediaStore.Images.Media.IS_PENDING, 0)
      resolver.update(uri, values, null, null)
      return ScreenshotSaveResult(displayName = displayName, uri = uri, file = null)
    }

    val picturesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
    val snapshotsDir =
      File(picturesDir, SNAPSHOT_FOLDER).apply {
        if (!exists()) mkdirs()
      }
    val destFile = uniqueFile(snapshotsDir, displayName)
    tempFile.copyTo(destFile, overwrite = false)
    MediaScannerConnection.scanFile(
      context,
      arrayOf(destFile.absolutePath),
      arrayOf(format.mimeType),
      null,
    )
    return ScreenshotSaveResult(displayName = destFile.name, uri = null, file = destFile)
  }

  private fun uniqueFile(
    directory: File,
    displayName: String,
  ): File {
    val baseName = displayName.substringBeforeLast('.', displayName)
    val extension = displayName.substringAfterLast('.', "")
    var candidate = File(directory, displayName)
    var index = 1
    while (candidate.exists()) {
      val suffix = if (extension.isBlank()) "_$index" else "_$index.$extension"
      candidate = File(directory, "$baseName$suffix")
      index++
    }
    return candidate
  }
}

object ScreenshotTemplate {
  private val invalidFileChars = Regex("""[\u0000-\u001F\\/:*?"<>|]""")
  private val whitespace = Regex("""\s+""")

  fun buildFileName(
    template: String,
    extension: String,
    now: LocalDateTime = LocalDateTime.now(),
    filename: String? = null,
    filenameNoExt: String? = null,
    mediaTitle: String? = null,
    sessionTitle: String? = null,
    path: String? = null,
    positionSeconds: Double = 0.0,
  ): String {
    val isNetworkStream =
      path?.let(FileTypeUtils::isNetworkStreamUri) == true ||
        filename?.let { it.contains('?') || it.contains('&') || FileTypeUtils.isNetworkStreamUri(it) } == true
    val cleanProvidedTitle =
      sequenceOf(sessionTitle, mediaTitle)
        .mapNotNull { candidate ->
          candidate?.trim()?.takeIf { it.isNotBlank() && !FileTypeUtils.isNetworkStreamUri(it) }
        }.firstOrNull()
    val sanitizedStreamSegment =
      (
        filename?.substringBefore('?')?.ifBlank { null }
          ?: path?.substringBefore('?')?.substringAfterLast('/')?.ifBlank { null }
      )?.let { runCatching { Uri.decode(it) }.getOrDefault(it) }
        ?.takeUnless { segment ->
          segment.equals("stream", ignoreCase = true) ||
            segment.equals("play", ignoreCase = true) ||
            segment.equals("videoplayback", ignoreCase = true) ||
            segment.equals("manifest", ignoreCase = true) ||
            segment.startsWith("master.", ignoreCase = true) ||
            segment.startsWith("index.", ignoreCase = true)
        }

    val resolvedFilename =
      if (isNetworkStream) {
        cleanProvidedTitle ?: sanitizedStreamSegment ?: "video"
      } else {
        filename?.ifBlank { null }
          ?: path?.substringAfterLast('/')?.ifBlank { null }
          ?: cleanProvidedTitle
          ?: "video"
      }

    val resolvedFilenameNoExt =
      if (isNetworkStream) {
        FileTypeUtils.stripExtension(resolvedFilename)
      } else {
        filenameNoExt?.ifBlank { null }
          ?: resolvedFilename.substringBeforeLast('.')
      }

    val posSec = positionSeconds.coerceAtLeast(0.0)
    val totalMs = (posSec * 1000.0).toLong()
    val hours = totalMs / 3600000
    val minutes = (totalMs % 3600000) / 60000
    val seconds = (totalMs % 60000) / 1000
    val milliseconds = totalMs % 1000

    val wHStr = String.format(Locale.US, "%02d", hours)
    val wMStr = String.format(Locale.US, "%02d", minutes)
    val wSStr = String.format(Locale.US, "%02d", seconds)
    val wTStr = String.format(Locale.US, "%03d", milliseconds)

    val rendered =
      template
        .ifBlank { "mpv_snapshot_%Y%m%d_%H%M%S" }
        .replace("%wH", wHStr)
        .replace("%wM", wMStr)
        .replace("%wS", wSStr)
        .replace("%wT", wTStr)
        .replace("%Y", now.format(DateTimeFormatter.ofPattern("yyyy")))
        .replace("%m", now.format(DateTimeFormatter.ofPattern("MM")))
        .replace("%d", now.format(DateTimeFormatter.ofPattern("dd")))
        .replace("%H", now.format(DateTimeFormatter.ofPattern("HH")))
        .replace("%M", now.format(DateTimeFormatter.ofPattern("mm")))
        .replace("%S", now.format(DateTimeFormatter.ofPattern("ss")))
        .replace("%f", resolvedFilename)
        .replace("%F", resolvedFilenameNoExt)
        .replace("%P", "$wHStr:$wMStr:$wSStr.$wTStr")
        .replace("%p", "$wHStr:$wMStr:$wSStr")

    val sanitized =
      rendered
        .replace(invalidFileChars, "_")
        .replace(whitespace, " ")
        .trim()
        .trim('.', ' ')
        .ifBlank { "mpv_snapshot" }
        .take(120)
        .trimEnd('.', ' ', '_')
        .ifBlank { "mpv_snapshot" }
    return "${sanitized.lowercaseExtension(extension)}.${extension.lowercase(Locale.US)}"
  }

  private fun String.lowercaseExtension(extension: String): String =
    removeSuffix(".${extension.lowercase(Locale.US)}")
      .removeSuffix(".${extension.uppercase(Locale.US)}")
}
