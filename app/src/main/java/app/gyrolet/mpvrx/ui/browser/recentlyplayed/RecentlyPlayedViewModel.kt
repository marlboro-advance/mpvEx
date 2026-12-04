/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.ui.browser.recentlyplayed

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.gyrolet.mpvrx.database.entities.RecentlyPlayedEntity
import app.gyrolet.mpvrx.database.repository.VideoMetadataCacheRepository
import app.gyrolet.mpvrx.domain.media.model.Video
import app.gyrolet.mpvrx.domain.recentlyplayed.repository.RecentlyPlayedRepository
import app.gyrolet.mpvrx.utils.logging.Log
import app.gyrolet.mpvrx.utils.media.HttpUtils
import app.gyrolet.mpvrx.utils.media.MetadataRetrieval
import app.gyrolet.mpvrx.utils.media.ScopedHiddenFolderScanner
import app.gyrolet.mpvrx.utils.permission.PermissionUtils
import app.gyrolet.mpvrx.utils.storage.FileTypeUtils
import app.gyrolet.mpvrx.utils.storage.VideoScanUtils
import app.gyrolet.mpvrx.utils.storage.leafStorageName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.java.KoinJavaComponent.inject
import java.io.File

class RecentlyPlayedViewModel(
  application: Application,
) : AndroidViewModel(application) {
  private val recentlyPlayedRepository by inject<RecentlyPlayedRepository>(RecentlyPlayedRepository::class.java)
  private val metadataCache by inject<VideoMetadataCacheRepository>(VideoMetadataCacheRepository::class.java)

  private val _recentItems = MutableStateFlow<List<RecentlyPlayedItem>>(emptyList())
  val recentItems: StateFlow<List<RecentlyPlayedItem>> = _recentItems.asStateFlow()

  private val _isLoading = MutableStateFlow(true)
  val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()
  private val refreshRevision = MutableStateFlow(0L)
  private val completedRefreshRevision = MutableStateFlow(0L)

  init {
    // Recently Played is a media history, not a playlist history. Observe only played media rows:
    // items launched from a playlist remain visible as their actual audio/video, never as a
    // playlist container card.
    viewModelScope.launch {
      kotlinx.coroutines.flow
        .combine(
          recentlyPlayedRepository.observeRecentlyPlayed(limit = DEFAULT_HISTORY_LIMIT),
          refreshRevision,
        ) { entities, revision ->
          entities to revision
        }.collect { (entities, revision) ->
          loadRecentVideosFromEntities(entities)
          completedRefreshRevision.value = revision
        }
    }
  }

  suspend fun refresh() {
    val revision = refreshRevision.updateAndGet { it + 1L }
    completedRefreshRevision.first { it >= revision }
  }

  private suspend fun loadRecentVideosFromEntities(allRecentEntities: List<RecentlyPlayedEntity>) {
    try {
      val items = mutableListOf<RecentlyPlayedItem>()

      // The DAO is newest-first. Collapse legacy duplicate rows by path while preserving the
      // newest play timestamp, then expose every entry strictly as the media that was played.
      val distinctRecentEntities = allRecentEntities.distinctBy { it.filePath }

      for (entity in distinctRecentEntities) {
        val filePath = entity.filePath

        // A playlist/manifest URL itself is never a playable-history card.
        if (isStreamingPlaylist(filePath)) continue

        val isNetworkUri =
          filePath.startsWith("http://", ignoreCase = true) ||
            filePath.startsWith("https://", ignoreCase = true) ||
            filePath.startsWith("rtmp://", ignoreCase = true) ||
            filePath.startsWith("rtsp://", ignoreCase = true)

        val uri = Uri.parse(filePath)
        val video =
          when {
            isNetworkUri -> createNetworkVideoFromUrl(filePath, entity.videoTitle, entity)
            uri.scheme.equals("content", ignoreCase = true) ->
              withContext(Dispatchers.IO) { createVideoFromContentUri(uri, entity) }
            else -> {
              val localPath = uri.path.takeIf { uri.scheme.equals("file", ignoreCase = true) } ?: filePath
              val file = File(localPath)
              if (file.exists()) {
                createVideoFromFilePath(localPath, file, entity.videoTitle)
              } else {
                recentlyPlayedRepository.deleteByFilePath(filePath)
                null
              }
            }
          }

        if (video != null) {
          items.add(RecentlyPlayedItem.VideoItem(video, entity.timestamp))
        }
      }

      _recentItems.value = items.sortedByDescending { it.timestamp }
    } catch (cancellation: CancellationException) {
      throw cancellation
    } catch (e: Exception) {
      Log.e("RecentlyPlayedViewModel", "Error loading recent videos", e)
      _recentItems.value = emptyList()
    } finally {
      _isLoading.value = false
    }
  }

  private suspend fun createVideoFromFilePath(
    filePath: String,
    file: File,
    parsedVideoTitle: String? = null,
  ): Video? =
    try {
      val context = getApplication<Application>()

      // Extract metadata directly from file using metadata cache
      val uri = Uri.fromFile(file)
      val displayName = file.name
      val title = file.nameWithoutExtension

      // Get metadata from cache or extract it
      val metadata = metadataCache.getOrExtractMetadata(file, uri, displayName)

      val duration = metadata?.durationMs ?: 0L
      val width = metadata?.width ?: 0
      val height = metadata?.height ?: 0
      val fps = metadata?.fps ?: 0f
      val size =
        if (metadata?.sizeBytes != null && metadata.sizeBytes > 0) {
          metadata.sizeBytes
        } else {
          file.length()
        }

      val dateModified = file.lastModified() / 1000
      val dateAdded = dateModified
      val parent = file.parent ?: ""
      val bucketId = parent.hashCode().toString()
      val bucketDisplayName = leafStorageName(parent)

      val extension = file.extension.lowercase()
      val isAudio = extension in FileTypeUtils.AUDIO_EXTENSIONS

      // Determine mime type from extension
      val mimeType =
        when (extension) {
          "mp3" -> "audio/mpeg"
          "m4a" -> "audio/mp4"
          "aac" -> "audio/aac"
          "flac" -> "audio/flac"
          "wav" -> "audio/wav"
          "ogg" -> "audio/ogg"
          "opus" -> "audio/opus"
          "wma" -> "audio/x-ms-wma"
          "mp4" -> "video/mp4"
          "mkv" -> "video/x-matroska"
          "webm" -> "video/webm"
          "avi" -> "video/x-msvideo"
          "mov" -> "video/quicktime"
          "flv" -> "video/x-flv"
          "wmv" -> "video/x-ms-wmv"
          "m4v" -> "video/x-m4v"
          "3gp" -> "video/3gpp"
          "ts" -> "video/mp2t"
          else -> "video/*"
        }

      Video(
        id = file.absolutePath.hashCode().toLong(),
        title = title,
        displayName = displayName,
        path = filePath,
        uri = uri,
        duration = duration,
        durationFormatted = formatDuration(duration),
        size = size,
        sizeFormatted = formatFileSize(size),
        dateModified = dateModified,
        dateAdded = dateAdded,
        mimeType = mimeType,
        bucketId = bucketId,
        bucketDisplayName = bucketDisplayName,
        width = width,
        height = height,
        fps = fps,
        resolution = if (isAudio) "--" else VideoScanUtils.formatResolution(width, height),
        hasEmbeddedSubtitles = metadata?.hasEmbeddedSubtitles == true,
        subtitleCodec = metadata?.subtitleCodec.orEmpty(),
        isAudio = isAudio,
      )
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (e: Exception) {
      Log.e("RecentlyPlayedViewModel", "Error creating video from path: $filePath", e)
      null
    }

  /**
   * Builds recent items from MediaStore and SAF content URIs without treating them as filesystem
   * paths. Play Store Tree and Library entries, including `.nomedia` files, are provider-backed.
   */
  private suspend fun createVideoFromContentUri(
    uri: Uri,
    entity: RecentlyPlayedEntity,
  ): Video? =
    try {
      val context = getApplication<Application>()
      val metadata =
        context.contentResolver
          .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
          ?.use { cursor ->
            if (!cursor.moveToFirst()) return null
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
            val name = if (nameIndex >= 0) cursor.getString(nameIndex) else null
            val size = if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) cursor.getLong(sizeIndex) else null
            name to size
          } ?: run {
          Log.w("RecentlyPlayedViewModel", "Cannot query recent content URI: $uri")
          return null
        }

      val displayName =
        metadata.first?.takeIf(String::isNotBlank)
          ?: entity.fileName.takeIf(String::isNotBlank)
          ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf(String::isNotBlank)
          ?: return null
      val file = File(displayName)
      val providerMimeType = context.contentResolver.getType(uri).orEmpty()
      val isAudio = providerMimeType.startsWith("audio/") || FileTypeUtils.isAudioFile(file)
      val isVideo = providerMimeType.startsWith("video/") || FileTypeUtils.isVideoFile(file)
      if (!isAudio && !isVideo) return null

      val mimeType =
        providerMimeType.takeIf(String::isNotBlank)
          ?: if (isAudio) "audio/*" else "video/*"
      val localPath = ScopedHiddenFolderScanner.localPathOf(uri)
      val parentPath = localPath?.let { File(it).parent }.orEmpty()
      val bucketName =
        parentPath.takeIf(String::isNotBlank)?.let(::File)?.name
          ?: uri.authority
          ?: "Recent"
      val duration = entity.duration
      val size = metadata.second?.takeIf { it > 0L } ?: entity.fileSize

      val video =
        Video(
          id = uri.toString().hashCode().toLong(),
          title = entity.videoTitle?.takeIf(String::isNotBlank) ?: FileTypeUtils.stripExtension(displayName),
          displayName = displayName,
          path = uri.toString(),
          uri = uri,
          duration = duration,
          durationFormatted = formatDuration(duration),
          size = size,
          sizeFormatted = formatFileSize(size),
          dateModified = entity.timestamp / 1_000L,
          dateAdded = entity.timestamp / 1_000L,
          mimeType = mimeType,
          bucketId = parentPath.ifBlank { ScopedHiddenFolderScanner.documentKey(uri) },
          bucketDisplayName = bucketName,
          width = entity.width,
          height = entity.height,
          fps = 0f,
          resolution = if (isAudio) "--" else VideoScanUtils.formatResolution(entity.width, entity.height),
          isAudio = isAudio,
          artworkUrl = entity.artworkUrl,
        )
      metadataCache.getOrExtractContentMetadata(video)?.let { MetadataRetrieval.withMetadata(video, it) } ?: video
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (error: Exception) {
      Log.w("RecentlyPlayedViewModel", "Cannot restore recent content URI: $uri", error)
      null
    }

  /**
   * Creates a Video object from a network URL
   */
  private fun createNetworkVideoFromUrl(
    url: String,
    parsedVideoTitle: String?,
    entity: RecentlyPlayedEntity?,
  ): Video {
    // Extract URI components
    val uri = Uri.parse(url)

    // Prefer non-generic title saved with the recent item so network streams keep their resolved name.
    val resolvedTitle =
      parsedVideoTitle?.takeIf { !isGenericStreamName(it) }
        ?: entity?.videoTitle?.takeIf { !isGenericStreamName(it) }
        ?: entity?.fileName?.takeIf { !isGenericStreamName(it) }
        ?: uri.lastPathSegment?.takeIf { !isGenericStreamName(it) }
        ?: parsedVideoTitle?.takeIf { it.isNotBlank() }
        ?: entity?.fileName?.takeIf { it.isNotBlank() }
        ?: "Stream"
    val displayName = resolvedTitle

    // Use metadata from entity if available
    val duration = entity?.duration ?: 0L
    val size = entity?.fileSize ?: 0L
    val width = entity?.width ?: 0
    val height = entity?.height ?: 0

    // Current timestamp for dates (network streams don't have file dates)
    val dateModified = System.currentTimeMillis() / 1000
    val dateAdded = dateModified

    // Use host as bucket ID (grouping by domain)
    val bucketId = (uri.host ?: "network").hashCode().toString()
    val bucketDisplayName = uri.host ?: "Network Streams"

    // Determine mime type based on URL extension, default to generic video
    val extension = uri.lastPathSegment?.substringAfterLast('.', "")?.lowercase() ?: ""
    val mimeType =
      when (extension) {
        "mp4" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "m3u8" -> "application/x-mpegURL"
        "m3u" -> "application/x-mpegURL"
        "mpd" -> "application/dash+xml"
        else -> "video/*"
      }
    val isAudio = HttpUtils.isMusicStreamingUrl(uri)

    return Video(
      id = url.hashCode().toLong(),
      title = resolvedTitle,
      displayName = displayName,
      path = url,
      uri = uri,
      duration = duration,
      durationFormatted = formatDuration(duration),
      size = size,
      sizeFormatted = formatFileSize(size),
      dateModified = dateModified,
      dateAdded = dateAdded,
      mimeType = mimeType,
      bucketId = bucketId,
      bucketDisplayName = bucketDisplayName,
      width = width,
      height = height,
      fps = 0f, // Network videos typically don't have fps metadata stored
      resolution = if (isAudio) "--" else VideoScanUtils.formatResolution(width, height),
      isAudio = isAudio,
      artworkUrl = entity?.artworkUrl,
    )
  }

  // Basic video creation function removed as it's no longer used

  suspend fun deleteVideosFromHistory(
    videos: List<Video>,
    deleteFiles: Boolean = false,
  ): Pair<Int, Int> =
    try {
      var successCount = 0
      var failCount = 0

      videos.forEach { video ->
        try {
          // Delete from history database
          recentlyPlayedRepository.deleteByFilePath(video.path)

          // If deleteFiles is true and it's a local file, delete the actual file
          if (deleteFiles) {
            // Check if it's a local file (not a network URL)
            val isNetworkUri =
              video.path.startsWith("http://", ignoreCase = true) ||
                video.path.startsWith("https://", ignoreCase = true) ||
                video.path.startsWith("rtmp://", ignoreCase = true) ||
                video.path.startsWith("rtsp://", ignoreCase = true)

            if (!isNetworkUri) {
              val (deleted, failed) =
                PermissionUtils.StorageOps.deleteVideos(
                  getApplication(),
                  listOf(video),
                )
              if (deleted <= 0 || failed > 0) {
                Log.w("RecentlyPlayedViewModel", "Failed to delete file: ${video.path}")
                failCount++
              } else {
                Log.d("RecentlyPlayedViewModel", "Deleted file: ${video.path}")
              }
            }
          }

          successCount++
        } catch (e: Exception) {
          Log.e("RecentlyPlayedViewModel", "Error deleting video from history: ${video.path}", e)
          failCount++
        }
      }

      Pair(successCount, failCount)
    } catch (e: Exception) {
      Log.e("RecentlyPlayedViewModel", "Error deleting videos from history", e)
      Pair(0, videos.size)
    }

  suspend fun deletePlaylistsFromHistory(playlistIds: List<Int>): Pair<Int, Int> =
    try {
      var successCount = 0
      var failCount = 0

      playlistIds.forEach { playlistId ->
        try {
          recentlyPlayedRepository.deleteByPlaylistId(playlistId)
          successCount++
        } catch (e: Exception) {
          Log.e("RecentlyPlayedViewModel", "Error deleting playlist from history: $playlistId", e)
          failCount++
        }
      }

      Pair(successCount, failCount)
    } catch (e: Exception) {
      Log.e("RecentlyPlayedViewModel", "Error deleting playlists from history", e)
      Pair(0, playlistIds.size)
    }

  suspend fun resolvePlayableRecentVideo(video: Video): Video? =
    withContext(Dispatchers.IO) {
      val path = video.path.takeIf { it.isNotBlank() } ?: video.uri.toString()
      if (path.isBlank()) return@withContext null

      if (isNetworkUri(path)) {
        return@withContext video
      }
      val scheme = runCatching { Uri.parse(path).scheme?.lowercase() }.getOrNull()
      if (scheme != null && scheme != "file") {
        return@withContext video
      }

      val filePath =
        when {
          path.startsWith("file://", ignoreCase = true) -> path.removePrefix("file://")
          video.uri.scheme.equals("file", ignoreCase = true) -> video.uri.path.orEmpty()
          else -> path
        }

      val file = File(filePath)
      if (file.exists() && file.canRead()) {
        video
      } else {
        val _ = runCatching { recentlyPlayedRepository.deleteByFilePath(video.path) }
        null
      }
    }

  private fun formatDuration(durationMs: Long): String {
    if (durationMs <= 0) return "--"
    val seconds = durationMs / 1000
    val hours = seconds / 3600
    val minutes = (seconds % 3600) / 60
    val secs = seconds % 60

    return when {
      hours > 0 -> "${hours}h ${minutes}m ${secs}s"
      minutes > 0 -> "${minutes}m ${secs}s"
      else -> "${secs}s"
    }
  }

  private fun formatFileSize(bytes: Long): String =
    app.gyrolet.mpvrx.utils.storage.VideoScanUtils
      .formatFileSize(bytes)

  private fun isNetworkUri(path: String): Boolean =
    app.gyrolet.mpvrx.utils.storage.FileTypeUtils
      .isNetworkStreamUri(path)

  /**
   * Checks if a URL is likely a streaming playlist (M3U, HLS, DASH, etc.)
   *
   * @param url The URL to check
   * @return True if the URL appears to be a streaming playlist
   */
  private fun isStreamingPlaylist(url: String): Boolean {
    val lowerCaseUrl = url.lowercase()

    // Direct extensions
    if (lowerCaseUrl.endsWith(".m3u") ||
      lowerCaseUrl.endsWith(".m3u8") ||
      lowerCaseUrl.endsWith(".mpd")
    ) {
      return true
    }

    // Common playlist keywords
    if (lowerCaseUrl.contains("playlist") ||
      lowerCaseUrl.contains("manifest")
    ) {
      return true
    }

    // Index files with streaming format indicators
    if (lowerCaseUrl.contains("index") &&
      (
        lowerCaseUrl.contains(".m3u") ||
          lowerCaseUrl.contains("hls") ||
          lowerCaseUrl.contains("dash") ||
          lowerCaseUrl.contains("mpd")
      )
    ) {
      return true
    }

    // IPTV and streaming service patterns
    if (lowerCaseUrl.contains("iptv") ||
      lowerCaseUrl.contains("channel") &&
      lowerCaseUrl.contains("stream")
    ) {
      return true
    }

    return false
  }

  companion object {
    private val GENERIC_STREAM_NAMES =
      setOf(
        "stream",
        "stream.mkv",
        "stream.mp4",
        "stream.ts",
        "stream.webm",
        "stream.avi",
      )

    fun isGenericStreamName(name: String?): Boolean =
      name.isNullOrBlank() || name.trim().lowercase() in GENERIC_STREAM_NAMES

    const val DEFAULT_HISTORY_LIMIT = 50

    fun factory(application: Application): ViewModelProvider.Factory =
      viewModelFactory {
        initializer {
          RecentlyPlayedViewModel(application)
        }
      }
  }
}
