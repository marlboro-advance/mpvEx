/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.utils.history

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.widget.Toast
import app.gyrolet.mpvrx.R
import app.gyrolet.mpvrx.database.entities.RecentlyPlayedEntity
import app.gyrolet.mpvrx.domain.media.model.Video
import app.gyrolet.mpvrx.domain.media.model.VideoFolder
import app.gyrolet.mpvrx.domain.recentlyplayed.repository.RecentlyPlayedRepository
import app.gyrolet.mpvrx.preferences.AdvancedPreferences
import app.gyrolet.mpvrx.utils.media.ScopedHiddenFolderScanner
import app.gyrolet.mpvrx.utils.media.fileExtension
import app.gyrolet.mpvrx.utils.storage.FileTypeUtils
import app.gyrolet.mpvrx.utils.storage.storagePathKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import org.koin.java.KoinJavaComponent.inject
import java.io.File

object RecentlyPlayedOps {
  private val repository: RecentlyPlayedRepository by inject(RecentlyPlayedRepository::class.java)
  private val preferences: AdvancedPreferences by inject(AdvancedPreferences::class.java)
  private val context: Context by inject(Context::class.java)

  private const val HISTORY_SCAN_LIMIT = 1000
  private val MEDIA_STORE_PREFIX = "content://${MediaStore.AUTHORITY}/"
  private const val LISTING_HISTORY_LIMIT = 100

  private class MediaStoreRow(
    val exists: Boolean,
    val path: String?,
  )

  suspend fun addRecentlyPlayed(
    filePath: String,
    fileName: String,
    videoTitle: String? = null,
    duration: Long = 0,
    fileSize: Long = 0,
    width: Int = 0,
    height: Int = 0,
    launchSource: String? = null,
    playlistId: Int? = null,
    artworkUrl: String? = null,
  ) {
    // Check if recently played feature is enabled
    if (!preferences.enableRecentlyPlayed.get()) return

    val uri = Uri.parse(filePath)

    if (uri.scheme in listOf("smb", "ftp", "ftps", "webdav", "webdavs")) return
    if (uri.host?.lowercase() in listOf("127.0.0.1", "localhost", "0.0.0.0")) return

    repository.addRecentlyPlayed(
      filePath,
      fileName,
      videoTitle,
      duration,
      fileSize,
      width,
      height,
      launchSource,
      playlistId,
      artworkUrl,
    )
  }

  suspend fun clearAll() {
    repository.clearAll()
  }

  suspend fun updateVideoTitle(
    filePath: String,
    videoTitle: String,
  ) {
    repository.updateVideoTitle(filePath, videoTitle)
  }

  suspend fun updateVideoMetadata(
    filePath: String,
    videoTitle: String?,
    duration: Long,
    fileSize: Long,
    width: Int,
    height: Int,
  ) {
    repository.updateVideoMetadata(filePath, videoTitle, duration, fileSize, width, height)
  }

  suspend fun getLastPlayed(): String? = getLastPlayedEntity()?.filePath

  /**
   * Whether [entity] is audio (true), video (false) or cannot be told (null). History rows carry no
   * media type, so the signals are tried in order: the extension of the stored path (the real
   * file), a MediaStore audio/video URI, the provider's MIME type, and last the stored name, which
   * can be a free-form title. Streams and providers that reveal nothing stay unknown, so they
   * never resume from either section. May query a content provider; call off the main thread.
   */
  private fun isAudioEntity(entity: RecentlyPlayedEntity): Boolean? {
    fun byExtension(source: String): Boolean? {
      val ext = source.fileExtension().lowercase()
      return when (ext) {
        in FileTypeUtils.VIDEO_EXTENSIONS -> false
        in FileTypeUtils.AUDIO_EXTENSIONS -> true
        else -> null
      }
    }

    val path = entity.filePath
    byExtension(path)?.let { return it }
    if (path.startsWith(MEDIA_STORE_PREFIX)) {
      if ("/audio/" in path) return true
      if ("/video/" in path) return false
    }
    if (path.startsWith("content://")) {
      val mime = kotlin.runCatching { context.contentResolver.getType(Uri.parse(path)) }.getOrNull()
      when {
        mime == null -> Unit
        mime.startsWith("audio/") -> return true
        mime.startsWith("video/") -> return false
      }
    }
    return byExtension(entity.fileName)
  }

  /** Tells the user that the section has nothing to resume yet. Call from the main thread. */
  fun showNothingToResume(audio: Boolean) {
    Toast
      .makeText(
        context,
        if (audio) R.string.ui_no_recent_audio else R.string.ui_no_recent_video,
        Toast.LENGTH_SHORT,
      ).show()
  }

  /**
   * The most recent playable history entry. With [audio] set, only audio (true) or only video
   * (false) entries are considered, so each section resumes only its own last played item.
   * Returns null when that section has no history yet.
   */
  suspend fun getLastPlayedEntity(audio: Boolean? = null): RecentlyPlayedEntity? {
    return withContext(Dispatchers.IO) {
      // The whole history is walked lazily, so a long run of the other type cannot hide an older
      // entry of this section.
      val history = kotlin.runCatching { repository.getRecentlyPlayed(limit = HISTORY_SCAN_LIMIT) }.getOrDefault(emptyList())
      for (entity in history) {
        if (audio != null && isAudioEntity(entity) != audio) continue
        val path = entity.filePath
        val mediaStoreRow = mediaStoreRow(path)
        if (mediaStoreRow != null) {
          // Kept when missing: partial media access also hides videos that still exist.
          if (mediaStoreRow.exists) return@withContext entity
          continue
        }
        if (isNonFileUri(path)) {
          return@withContext entity
        }
        if (fileExists(path)) {
          return@withContext entity
        } else {
          val _ = kotlin.runCatching { repository.deleteByFilePath(path) }
        }
      }
      null
    }
  }

  suspend fun getRecentlyPlayed(limit: Int = 50): List<RecentlyPlayedEntity> = repository.getRecentlyPlayed(limit)

  /**
   * The most recently played of [videos]. History is walked back, so when the last played video
   * was deleted or is not among [videos], the one played before it is chosen.
   */
  suspend fun lastPlayedOf(
    videos: List<Video>,
    limit: Int = HISTORY_SCAN_LIMIT,
  ): Video? =
    withContext(Dispatchers.IO) {
      if (videos.isEmpty()) return@withContext null
      lastPlayedVideo(repository.getRecentlyPlayed(limit), videos)
    }

  /**
   * Matches history against the current listing using both URI and local-file identities.
   * SAF can return the same document under different tree grants, so raw URI equality alone is
   * not sufficient for Tree, Library, and hidden-folder listings.
   */
  fun lastPlayedVideo(
    history: List<RecentlyPlayedEntity>,
    videos: List<Video>,
  ): Video? = lastPlayedMatch(history, videos, Video::path, Video::uri)

  fun observeLastPlayedVideoPath(videos: Flow<List<Video>>): Flow<String?> =
    observeLastPlayedPath(videos, Video::path, Video::uri)

  internal fun <T> observeLastPlayedPath(
    items: Flow<List<T>>,
    path: (T) -> String,
    uri: (T) -> Uri,
  ): Flow<String?> =
    combine(items, repository.observeRecentlyPlayed(LISTING_HISTORY_LIMIT)) { listing, history ->
      lastPlayedMatch(history, listing, path, uri)?.let(path)
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

  private fun <T> lastPlayedMatch(
    history: List<RecentlyPlayedEntity>,
    items: List<T>,
    path: (T) -> String,
    uri: (T) -> Uri,
  ): T? {
    if (history.isEmpty() || items.isEmpty()) return null

    val itemsByKey = HashMap<String, T>(items.size)
    items.forEach { item ->
      (mediaIdentityKeys(path(item)) + mediaIdentityKeys(uri(item).toString())).forEach { key ->
        itemsByKey.putIfAbsent(key, item)
      }
    }
    return history.firstNotNullOfOrNull { entity ->
      historyIdentityKeys(entity.filePath).firstNotNullOfOrNull(itemsByKey::get)
    }
  }

  internal fun observeLastPlayedFolderPath(
    folders: Flow<List<VideoFolder>>,
    includeAudio: Flow<Boolean>,
    audioOnly: Boolean,
  ): Flow<String?> =
    combine(folders, includeAudio, repository.observeRecentlyPlayed(LISTING_HISTORY_LIMIT)) { listing, allowAudio, history ->
      val folderKeys =
        listing.mapNotNullTo(hashSetOf()) { folder ->
          storagePathKey(ScopedHiddenFolderScanner.localPathOf(Uri.parse(folder.path)) ?: folder.path)
        }
      if (folderKeys.isEmpty()) {
        null
      } else {
        history.firstNotNullOfOrNull { entity ->
          val isAudio = FileTypeUtils.isAudioFile(File(entity.fileName))
          if ((audioOnly && !isAudio) || (isAudio && !audioOnly && !allowAudio)) {
            return@firstNotNullOfOrNull null
          }
          historyIdentityKeys(entity.filePath).firstOrNull { key ->
            key.startsWith('/') && storagePathKey(File(key).parent) in folderKeys
          }
        }
      }
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

  fun matchesVideoPath(
    historyPath: String?,
    video: Video,
  ): Boolean = matchesMediaPath(historyPath, video.path, video.uri)

  internal fun matchesMediaPath(
    source: String?,
    path: String,
    uri: Uri,
  ): Boolean {
    if (source.isNullOrBlank()) return false
    val uriString = uri.toString()
    if (source == path || source == uriString) return true
    val mediaKeys = mediaIdentityKeys(path) + mediaIdentityKeys(uriString)
    return mediaIdentityKeys(source).any(mediaKeys::contains)
  }

  private fun historyIdentityKeys(path: String): Set<String> =
    buildSet {
      addAll(mediaIdentityKeys(path))
      localPathForKey(path).takeIf { it != path }?.let { addAll(mediaIdentityKeys(it)) }
    }

  private fun mediaIdentityKeys(path: String): Set<String> =
    buildSet {
      if (path.isBlank()) return@buildSet
      add(path)
      val uri = Uri.parse(path)
      when (uri.scheme?.lowercase()) {
        "file" -> uri.path?.let(::add)
        "content" -> {
          add(ScopedHiddenFolderScanner.documentKey(uri))
          ScopedHiddenFolderScanner.localPathOf(uri)?.let(::add)
        }
      }
    }

  /**
   * The Play Store build records MediaStore videos by their content:// URI, while the browsers
   * identify videos by path. Returns the path behind such a key, otherwise the key itself.
   * Queries MediaStore, so call it off the main thread.
   */
  fun localPathForKey(key: String): String = mediaStoreRow(key)?.path ?: key

  suspend fun getRecentlyPlayedCount(): Int = repository.getRecentlyPlayedCount()

  suspend fun removeVideoHistory(video: Video) =
    withContext(Dispatchers.IO) {
      setOf(video.path, video.uri.toString(), Uri.fromFile(File(video.path)).toString()).forEach { path ->
        repository.deleteByFilePath(path)
      }
    }

  suspend fun markLastPlayed(videos: List<Video>): Boolean =
    withContext(Dispatchers.IO) {
      if (!preferences.enableRecentlyPlayed.get() || videos.isEmpty()) return@withContext false
      videos.asReversed().forEach { video ->
        addRecentlyPlayed(
          filePath = video.path,
          fileName = video.displayName,
          videoTitle = video.title,
          duration = video.duration,
          fileSize = video.size,
          width = video.width,
          height = video.height,
          launchSource = "normal",
        )
        repository.markLastPlayed(video.path, System.currentTimeMillis())
      }
      true
    }

  suspend fun onVideoDeleted(filePath: String) {
    if (filePath.isBlank()) return
    withContext(Dispatchers.IO) {
      kotlin.runCatching { repository.deleteByFilePath(filePath) }
    }
  }

  suspend fun onVideoRenamed(
    oldPath: String,
    newPath: String,
    displayName: String? = null,
  ) {
    if (oldPath.isBlank() || newPath.isBlank()) return

    val newFileName = displayName ?: java.io.File(newPath).name
    kotlin
      .runCatching {
        repository.updateFilePath(oldPath, newPath, newFileName)
        app.gyrolet.mpvrx.utils.logging.Log
          .d("RecentlyPlayedOps", "Updated history: $oldPath -> $newPath")
      }.onFailure { e ->
        app.gyrolet.mpvrx.utils.logging.Log
          .w("RecentlyPlayedOps", "Failed to update history path: ${e.message}")
      }
  }

  /** Looks up a MediaStore history key. Null when [key] is not one or the lookup fails. */
  private fun mediaStoreRow(key: String): MediaStoreRow? {
    if (!key.startsWith(MEDIA_STORE_PREFIX)) return null
    return kotlin
      .runCatching {
        context.contentResolver
          .query(Uri.parse(key), arrayOf(MediaStore.MediaColumns.DATA), null, null, null)
          ?.use { cursor ->
            if (cursor.moveToFirst()) {
              MediaStoreRow(exists = true, path = cursor.getString(0)?.takeIf { it.startsWith("/") })
            } else {
              MediaStoreRow(exists = false, path = null)
            }
          }
      }.getOrNull()
  }

  @SuppressLint("UseKtx")
  private fun fileExists(path: String): Boolean =
    kotlin
      .runCatching {
        // For file paths, don't use Uri.parse as it treats # as fragment separator
        // Instead, check if it looks like a file path directly
        if (path.startsWith("/") || path.startsWith("file://")) {
          // It's a local file path - use it directly
          val filePath =
            if (path.startsWith("file://")) {
              path.removePrefix("file://")
            } else {
              path
            }
          java.io.File(filePath).exists()
        } else {
          // It's likely a network URI - parse it normally
          val uri = Uri.parse(path)
          val scheme = uri.scheme
          if (scheme == null || scheme.equals("file", ignoreCase = true)) {
            java.io.File(path).exists()
          } else {
            true
          }
        }
      }.getOrDefault(false)

  @SuppressLint("UseKtx")
  private fun isNonFileUri(path: String): Boolean =
    kotlin
      .runCatching {
        // For file paths starting with / or file://, don't parse as URI
        if (path.startsWith("/") || path.startsWith("file://")) {
          false
        } else {
          // For other paths, check if they have a non-file scheme
          val scheme = Uri.parse(path).scheme
          scheme != null && !scheme.equals("file", ignoreCase = true)
        }
      }.getOrDefault(false)
}
