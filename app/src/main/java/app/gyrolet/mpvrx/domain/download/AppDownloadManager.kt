/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.domain.download

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.gyrolet.mpvrx.BuildConfig
import app.gyrolet.mpvrx.R
import app.gyrolet.mpvrx.database.dao.DownloadItemDao
import app.gyrolet.mpvrx.database.entities.DownloadItemEntity
import app.gyrolet.mpvrx.domain.torrent.TorrentStreamingEngine
import app.gyrolet.mpvrx.domain.torrent.magnetWithoutFileSelection
import app.gyrolet.mpvrx.domain.torrent.parseMagnet
import app.gyrolet.mpvrx.network.SharedHttpClient
import app.gyrolet.mpvrx.network.awaitResponse
import app.gyrolet.mpvrx.utils.logging.Log
import app.gyrolet.mpvrx.utils.media.PlaybackSubtitleTrack
import app.gyrolet.mpvrx.utils.storage.FileTypeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.util.Collections
import java.util.concurrent.TimeUnit
import app.gyrolet.mpvrx.ui.components.AppToast as Toast

/**
 * In-app direct-file download engine: streams with OkHttp straight into the selected
 * download folder (an ID-owned partial file, published without replacement), resumes interrupted
 * transfers with Range requests, and reports live progress/speed. Runs inside
 * [DirectDownloadService] so transfers survive backgrounding, with the same
 * notification treatment as the yt-dlp engine.
 *
 * Subtitle sidecars are fetched eagerly and non-fatally next to the video with the same
 * basename, so the player's sibling-subtitle autoload picks them up for local playback.
 */
class AppDownloadManager(
  private val context: Context,
  private val dao: DownloadItemDao,
  val locations: DownloadLocations,
  private val outputReservations: DownloadOutputReservations,
) {
  /** Live notification/UI info for the transfer currently on the wire. */
  data class ActiveSnapshot(
    val id: Long,
    val title: String,
    val progress: Int,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long,
  )

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val mainHandler = Handler(Looper.getMainLooper())
  private val sidecarOwnership by lazy {
    context.getSharedPreferences("download_sidecar_ownership", Context.MODE_PRIVATE)
  }

  private val httpClient =
    SharedHttpClient.derive {
      connectTimeout(30, TimeUnit.SECONDS)
      readTimeout(60, TimeUnit.SECONDS)
    }

  private val cancelledIds: MutableSet<Long> = Collections.synchronizedSet(mutableSetOf<Long>())
  private val torrentEnqueueMutex = Mutex()

  private val _activeSnapshot = MutableStateFlow<ActiveSnapshot?>(null)

  /** Snapshot of the currently transferring item (speed for the Downloads screen). */
  val activeSnapshot: StateFlow<ActiveSnapshot?> = _activeSnapshot.asStateFlow()

  /** All registry rows, newest first. */
  val downloads: StateFlow<List<AppDownload>> =
    dao
      .observeAll()
      .map { entities -> entities.map(::AppDownload) }
      .stateIn(scope, SharingStarted.Eagerly, emptyList())

  init {
    // Rows left QUEUED/RUNNING by a killed process resume from their .part files.
    scope.launch {
      val unfinished =
        dao.getAll().filter {
          AppDownloadStatus.from(it.status).let { s -> s == AppDownloadStatus.QUEUED || s == AppDownloadStatus.RUNNING }
        }
      if (unfinished.isNotEmpty()) {
        unfinished.forEach { dao.update(it.copy(status = AppDownloadStatus.QUEUED.name)) }
        DirectDownloadService.start(context)
      }
    }
  }

  fun enqueueVideo(
    url: String,
    directory: File,
    fileName: String,
    meta: DownloadMetadata,
    headers: Map<String, String> = emptyMap(),
    subtitles: List<PlaybackSubtitleTrack> = emptyList(),
  ) {
    scope.launch {
      runCatching {
        val reservation = outputReservations.reserve(directory, fileName)
        try {
          val queuedAt = System.currentTimeMillis()
          val id =
            dao.insert(
              DownloadItemEntity(
                url = url,
                dirPath = directory.absolutePath,
                fileName = reservation.fileName,
                // Auth headers ride along for the worker, encoded as simple lines.
                stagingPath = encodeHeaders(headers),
                status = AppDownloadStatus.QUEUED.name,
                source = meta.source,
                title = meta.title,
                posterUrl = meta.posterUrl,
                sourceUrl = meta.sourceUrl,
                jellyfinServerId = meta.jellyfinServerId,
                jellyfinItemId = meta.jellyfinItemId,
                jellyfinSeriesName = meta.jellyfinSeriesName,
                seasonNumber = meta.seasonNumber,
                episodeNumber = meta.episodeNumber,
                isAudio = meta.isAudio,
                timeQueued = queuedAt,
              ),
            )
          enqueueSubtitleSidecars(directory, reservation.fileName, subtitles, id, queuedAt)
        } finally {
          withContext(NonCancellable) { outputReservations.release(reservation) }
        }
        DirectDownloadService.start(context)
      }.onFailure { error ->
        if (error is CancellationException) throw error
        Log.e(TAG, "Failed to enqueue download for $url", error)
        mainHandler.post {
          Toast
            .makeText(
              context,
              context.getString(R.string.downloads_failed) + ": " + (error.message ?: error.javaClass.simpleName),
              Toast.LENGTH_LONG,
            ).show()
        }
      }
    }
  }

  fun enqueueTorrent(
    source: String,
    fileIndex: Int,
    fileName: String,
    size: Long,
    title: String,
    posterUrl: String?,
  ) {
    scope.launch {
      try {
        val magnet = parseMagnet(source)
        check(BuildConfig.ENABLE_TORRENT && magnet != null && fileIndex >= 0 && size > 0L) {
          context.getString(R.string.torrent_picker_download_unavailable)
        }
        val key = torrentDownloadKey(magnet.infoHash, fileIndex)
        val queued =
          torrentEnqueueMutex.withLock {
            val existing =
              dao.getAll().map(::AppDownload).firstOrNull {
                it.entity.source == DownloadSources.TORRENT &&
                  it.entity.sourceUrl == key &&
                  (it.isActive || it.isPlayable)
              }
            if (existing != null) return@withLock false
            val directory = locations.torrentsDir(title)
            val reservation = outputReservations.reserve(directory, fileName)
            try {
              dao.insert(
                DownloadItemEntity(
                  url = "${magnetWithoutFileSelection(magnet.cleanMagnetUri)}&so=$fileIndex",
                  dirPath = directory.absolutePath,
                  fileName = reservation.fileName,
                  totalBytes = size,
                  source = DownloadSources.TORRENT,
                  sourceUrl = key,
                  title = fileName,
                  posterUrl = posterUrl,
                  isAudio = fileName.substringAfterLast('.', "").lowercase() in FileTypeUtils.AUDIO_EXTENSIONS,
                ),
              )
            } finally {
              withContext(NonCancellable) { outputReservations.release(reservation) }
            }
            true
          }
        if (queued) DirectDownloadService.start(context)
        val message = if (queued) R.string.downloads_started else R.string.downloads_already_downloaded
        mainHandler.post { Toast.makeText(context, context.getString(message), Toast.LENGTH_SHORT).show() }
      } catch (error: CancellationException) {
        throw error
      } catch (error: Exception) {
        Log.e(TAG, "Could not queue torrent file", error)
        mainHandler.post {
          Toast.makeText(context, context.getString(R.string.downloads_failed), Toast.LENGTH_LONG).show()
        }
      }
    }
  }

  /** Runs queued rows sequentially until the queue drains. Called from the service. */
  suspend fun drainQueue(onUpdate: (ActiveSnapshot) -> Unit) {
    try {
      while (true) {
        currentCoroutineContext().ensureActive()
        val next =
          dao
            .getAll()
            .filter { it.status == AppDownloadStatus.QUEUED.name }
            .minByOrNull { it.timeQueued } ?: break
        runDownload(next, onUpdate)
      }
    } finally {
      _activeSnapshot.value = null
    }
  }

  fun queuedCount(): Int = downloads.value.count { it.status == AppDownloadStatus.QUEUED }

  /** Cancels whatever transfer the service is currently running. */
  fun cancelActive() {
    _activeSnapshot.value?.let { cancel(it.id) }
  }

  private suspend fun runDownload(
    entity: DownloadItemEntity,
    onUpdate: (ActiveSnapshot) -> Unit,
  ) {
    val id = entity.id
    cancelledIds.remove(id)
    dao.update(entity.copy(status = AppDownloadStatus.RUNNING.name))

    val directory = File(entity.dirPath)
    val finalFile = File(directory, entity.fileName)
    val partFile = partialFile(entity)

    val result =
      runCatching {
        if (!directory.exists()) directory.mkdirs()
        if (entity.source == DownloadSources.TORRENT) {
          val total = transferTorrent(entity, partFile, onUpdate)
          if (id in cancelledIds || dao.findById(id) == null) throw CancelledDownloadException()
          DownloadOutputReservations.publish(partFile, finalFile)
          return@runCatching total
        }
        val legacyPart = File(directory, entity.fileName + PART_SUFFIX)
        if (!partFile.exists() && legacyPart.isFile) {
          val owners =
            dao.getAll().count {
              File(it.dirPath).canonicalPath == directory.canonicalPath &&
                it.fileName.equals(entity.fileName, ignoreCase = true)
            }
          if (owners == 1 && !finalFile.exists()) {
            java.nio.file.Files
              .move(legacyPart.toPath(), partFile.toPath())
          } else {
            Log.w(TAG, "Leaving ambiguous legacy partial download untouched for item $id")
          }
        }
        var resumeFrom = if (partFile.isFile) partFile.length() else 0L

        val requestBuilder = Request.Builder().url(entity.url).get()
        decodeHeaders(entity.stagingPath).forEach { (key, value) -> requestBuilder.header(key, value) }
        if (resumeFrom > 0) requestBuilder.header("Range", "bytes=$resumeFrom-")

        httpClient.newCall(requestBuilder.build()).awaitResponse().use { response ->
          if (resumeFrom > 0 && response.code != 206) {
            // Server ignored the range; start over.
            partFile.delete()
            resumeFrom = 0
          }
          check(response.isSuccessful) { "HTTP ${response.code}" }
          if (resumeFrom > 0) {
            val rangeStart =
              response
                .header("Content-Range")
                ?.substringAfter("bytes ", "")
                ?.substringBefore('-')
                ?.toLongOrNull()
            check(rangeStart == resumeFrom) { "Server returned an incorrect download resume range" }
          }
          val body = response.body
          val totalBytes =
            body.contentLength().takeIf { it > 0 }?.plus(resumeFrom) ?: 0L

          var downloaded = resumeFrom
          var windowBytes = 0L
          var windowStart = System.currentTimeMillis()
          var lastDbWrite = 0L

          body.byteStream().use { input ->
            FileOutputStream(partFile, resumeFrom > 0).use { output ->
              val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
              while (true) {
                currentCoroutineContext().ensureActive()
                if (id in cancelledIds) throw CancelledDownloadException()
                val read = input.read(buffer)
                if (read < 0) break
                output.write(buffer, 0, read)
                downloaded += read
                windowBytes += read

                val now = System.currentTimeMillis()
                if (now - windowStart >= PROGRESS_INTERVAL_MS) {
                  val speed = windowBytes * 1000 / (now - windowStart).coerceAtLeast(1)
                  windowBytes = 0
                  windowStart = now
                  val progress =
                    if (totalBytes > 0) ((downloaded * 100) / totalBytes).toInt().coerceIn(0, 100) else 0
                  val snapshot =
                    ActiveSnapshot(
                      id = id,
                      title = entity.title.ifBlank { entity.fileName },
                      progress = progress,
                      downloadedBytes = downloaded,
                      totalBytes = totalBytes,
                      speedBytesPerSec = speed,
                    )
                  _activeSnapshot.value = snapshot
                  onUpdate(snapshot)
                  if (now - lastDbWrite >= DB_WRITE_INTERVAL_MS) {
                    lastDbWrite = now
                    dao.findById(id)?.let {
                      dao.update(it.copy(progress = progress, totalBytes = totalBytes))
                    }
                  }
                }
              }
            }
          }

          if (id in cancelledIds || dao.findById(id) == null) throw CancelledDownloadException()
          DownloadOutputReservations.publish(partFile, finalFile)
          totalBytes.takeIf { it > 0 } ?: finalFile.length()
        }
      }

    result
      .onSuccess { total ->
        dao.findById(id)?.let {
          dao.update(
            it.copy(
              status = AppDownloadStatus.SUCCESS.name,
              progress = 100,
              totalBytes = total,
              failureReason = null,
              stagingPath = null,
            ),
          )
        }
        notifyCompletedMedia(context, finalFile)
      }.onFailure { error ->
        if (error is CancellationException) throw error
        when {
          error is CancelledDownloadException || id in cancelledIds -> {
            val _ = runCatching { partFile.delete() }
            dao.findById(id)?.let { dao.update(it.copy(status = AppDownloadStatus.CANCELLED.name)) }
          }
          else -> {
            Log.e(TAG, "Download failed for item $id (${entity.source})", error)
            // Keep the .part file so retry resumes from where it stopped.
            dao.findById(id)?.let {
              dao.update(
                it.copy(
                  status = AppDownloadStatus.FAILED.name,
                  failureReason = error.message ?: error.javaClass.simpleName,
                ),
              )
            }
          }
        }
      }
    cancelledIds.remove(id)
  }

  private suspend fun transferTorrent(
    entity: DownloadItemEntity,
    partFile: File,
    onUpdate: (ActiveSnapshot) -> Unit,
  ): Long =
    coroutineScope {
      val request = requireNotNull(parseMagnet(entity.url))
      val index = requireNotNull(request.fileIdx)
      val title = entity.title.ifBlank { entity.fileName }
      val initial = ActiveSnapshot(entity.id, title, 0, 0, entity.totalBytes, 0)
      _activeSnapshot.value = initial
      onUpdate(initial)
      var lastProgress = -1
      val transfer =
        async {
          TorrentStreamingEngine(context).downloadFile(request.cleanMagnetUri, index, partFile) { bytes, total, speed ->
            val progress = (bytes.toDouble() / total * 100).toInt().coerceIn(0, 99)
            val snapshot = ActiveSnapshot(entity.id, title, progress, bytes, total, speed)
            _activeSnapshot.value = snapshot
            onUpdate(snapshot)
            if (progress != lastProgress) {
              lastProgress = progress
              dao.findById(entity.id)?.let { dao.update(it.copy(progress = progress, totalBytes = total)) }
            }
          }
        }
      while (!transfer.isCompleted) {
        if (entity.id in cancelledIds) throw CancelledDownloadException()
        delay(400L)
      }
      transfer.await()
    }

  /**
   * Fetches external subtitle tracks as sidecar files named `<videoBaseName>.<label>.<ext>`.
   * Failures are logged and skipped: subtitles must never block a video download.
   */
  private fun enqueueSubtitleSidecars(
    directory: File,
    videoFileName: String,
    tracks: List<PlaybackSubtitleTrack>,
    downloadId: Long,
    queuedAt: Long,
  ) {
    if (tracks.isEmpty()) return
    val baseName = videoFileName.substringBeforeLast('.')
    scope.launch {
      tracks.forEachIndexed { index, track ->
        runCatching {
          val extension = subtitleExtension(track.url)
          val label =
            DownloadLocations
              .sanitizeName(track.languageCode ?: track.label.ifBlank { "sub${index + 1}" })
              .replace(' ', '_')
              .take(24)
          val target = File(directory, "$baseName.$label.$extension")
          if (target.isFile && target.length() > 0) return@forEachIndexed
          val request =
            Request
              .Builder()
              .url(track.url)
              .get()
              .build()
          httpClient.newCall(request).awaitResponse().use { response ->
            check(response.isSuccessful) { "HTTP ${response.code}" }
            val body = response.body.bytes()
            check(body.isNotEmpty()) { "Empty subtitle body" }
            if (dao.findById(downloadId) == null) return@forEachIndexed
            if (!directory.exists()) directory.mkdirs()
            Files.write(target.toPath(), body, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
            val owner = "$downloadId:$queuedAt"
            synchronized(sidecarOwnership) {
              val names = sidecarOwnership.getStringSet(owner, emptySet()).orEmpty() + target.name
              check(
                sidecarOwnership.edit().putStringSet(owner, names).commit(),
              ) { "Could not record subtitle ownership" }
            }
            if (dao.findById(downloadId) == null) {
              if (!target.delete()) Log.w(TAG, "Could not remove subtitle from deleted download $downloadId")
              sidecarOwnership.edit().remove(owner).apply()
              return@forEachIndexed
            }
          }
          Log.d(TAG, "Saved subtitle sidecar: ${target.name}")
        }.onFailure { error ->
          if (error is CancellationException) throw error
          Log.w(TAG, "Subtitle sidecar failed for ${track.url}: ${error.message}")
        }
      }
    }
  }

  /** Sidecar subtitle files saved next to a completed download. */
  fun sidecarSubtitles(download: AppDownload): List<File> {
    val owned = ownedSidecars(download).filter(File::isFile)
    val baseName = download.entity.fileName.substringBeforeLast('.')
    val siblings =
      download.file.parentFile
        ?.listFiles()
        .orEmpty()
    val mediaFiles =
      siblings.filter {
        it.isFile && it.extension.lowercase() in (FileTypeUtils.VIDEO_EXTENSIONS + FileTypeUtils.AUDIO_EXTENSIONS)
      }
    if (mediaFiles.any {
        it.name != download.entity.fileName &&
          it.nameWithoutExtension.equals(baseName, ignoreCase = true)
      }
    ) {
      Log.w(TAG, "Subtitle ownership is ambiguous for download ${download.entity.id}")
      return owned
    }
    val longerBases =
      mediaFiles.map { it.nameWithoutExtension }.filter {
        it.startsWith(
          "$baseName.",
          ignoreCase = true,
        )
      }
    val inferred =
      siblings.filter { file ->
        file.isFile &&
          file.name != download.entity.fileName &&
          !file.name.endsWith(PART_SUFFIX) &&
          (
            file.nameWithoutExtension.equals(baseName, ignoreCase = true) ||
              file.nameWithoutExtension.startsWith("$baseName.", ignoreCase = true)
          ) &&
          longerBases.none {
            file.nameWithoutExtension.equals(it, ignoreCase = true) ||
              file.nameWithoutExtension.startsWith("$it.", ignoreCase = true)
          } &&
          file.extension.lowercase() in SUBTITLE_EXTENSIONS
      }
    return (owned + inferred).distinctBy(File::getAbsolutePath)
  }

  private fun ownedSidecars(download: AppDownload): List<File> {
    val directory = download.file.parentFile ?: return emptyList()
    val owner = "${download.id}:${download.entity.timeQueued}"
    return sidecarOwnership.getStringSet(owner, emptySet()).orEmpty().mapNotNull { name ->
      if (File(name).name != name) {
        Log.w(TAG, "Ignoring invalid subtitle ownership record for download ${download.id}")
        null
      } else {
        File(directory, name)
      }
    }
  }

  fun cancel(id: Long) {
    cancelledIds.add(id)
    scope.launch {
      val entity = dao.findById(id) ?: return@launch
      // The worker handles rows it is streaming; queued rows are finalized here.
      if (entity.status == AppDownloadStatus.QUEUED.name) {
        dao.update(entity.copy(status = AppDownloadStatus.CANCELLED.name))
      }
    }
  }

  fun retry(id: Long) {
    scope.launch {
      val entity = dao.findById(id) ?: return@launch
      dao.update(
        entity.copy(
          status = AppDownloadStatus.QUEUED.name,
          failureReason = null,
        ),
      )
      DirectDownloadService.start(context)
    }
  }

  /** Removes the registry entry; optionally deletes the file and its subtitle sidecars. */
  fun remove(
    download: AppDownload,
    deleteFile: Boolean,
  ) {
    scope.launch {
      val entity = download.entity
      if (download.isActive) cancelledIds.add(entity.id)
      dao.delete(entity.id)
      val _ = runCatching { partialFile(entity).delete() }
      if (deleteFile) {
        ownedSidecars(download).forEach {
          runCatching {
            if (it.exists() && !it.delete()) Log.w(TAG, "Could not delete owned subtitle ${it.name}")
          }.onFailure { error -> Log.w(TAG, "Could not delete owned subtitle ${it.name}", error) }
        }
        val _ = runCatching { download.file.delete() }
      }
      sidecarOwnership.edit().remove("${download.id}:${entity.timeQueued}").apply()
    }
  }

  private fun partialFile(entity: DownloadItemEntity): File =
    File(entity.dirPath, ".mpvrx-download-${entity.id}-${entity.timeQueued}$PART_SUFFIX")

  /** Completed, still-on-disk download for a Jellyfin item, if any. */
  fun playableForJellyfinItem(itemId: String): AppDownload? =
    downloads.value.firstOrNull { it.entity.jellyfinItemId == itemId && it.isPlayable }

  /** Any live or completed entry for a Jellyfin item, used to avoid duplicates. */
  fun entryForJellyfinItem(itemId: String): AppDownload? =
    downloads.value.firstOrNull {
      it.entity.jellyfinItemId == itemId && (it.isActive || it.isPlayable)
    }

  private class CancelledDownloadException : IOException("Cancelled")

  companion object {
    private const val TAG = "AppDownloadManager"

    internal fun torrentDownloadKey(
      infoHash: String,
      fileIndex: Int,
    ): String = "magnet:?xt=urn:btih:${infoHash.lowercase()}&so=$fileIndex"

    internal fun notifyCompletedMedia(
      context: Context,
      file: File,
    ) {
      fun notifyLibraryChanged() {
        app.gyrolet.mpvrx.repository.MediaFileRepository
          .clearCache()
        app.gyrolet.mpvrx.utils.media.MediaLibraryEvents
          .notifyChanged()
      }

      runCatching {
        android.media.MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), null) { _, _ ->
          notifyLibraryChanged()
        }
      }.onFailure { error ->
        Log.w(TAG, "Could not index downloaded media", error)
        notifyLibraryChanged()
      }
    }

    private const val PART_SUFFIX = ".part"
    private const val PROGRESS_INTERVAL_MS = 750L
    private const val DB_WRITE_INTERVAL_MS = 1_500L

    val SUBTITLE_EXTENSIONS = setOf("srt", "ass", "ssa", "vtt", "sub", "sup", "idx", "txt")

    fun subtitleExtension(url: String): String {
      val path = url.substringBefore('?').substringBefore('#')
      val ext = path.substringAfterLast('.', "").lowercase()
      return if (ext in SUBTITLE_EXTENSIONS) ext else "srt"
    }

    /** Headers are stored one per line as `name: value` in the registry row. */
    fun encodeHeaders(headers: Map<String, String>): String? =
      headers.takeIf { it.isNotEmpty() }?.entries?.joinToString("\n") { "${it.key}: ${it.value}" }

    fun decodeHeaders(encoded: String?): Map<String, String> =
      encoded
        ?.lineSequence()
        ?.mapNotNull { line ->
          val separator = line.indexOf(": ")
          if (separator <= 0) null else line.substring(0, separator) to line.substring(separator + 2)
        }?.toMap()
        .orEmpty()
  }
}
