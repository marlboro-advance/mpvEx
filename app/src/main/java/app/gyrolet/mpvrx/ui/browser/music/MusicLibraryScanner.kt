/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */

package app.gyrolet.mpvrx.ui.browser.music

import android.content.ContentUris
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import app.gyrolet.mpvrx.utils.device.runAtLowThreadPriority
import app.gyrolet.mpvrx.utils.logging.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap

object MusicLibraryScanner {
  private const val TAG = "MusicLibraryScanner"
  private val ALBUM_ART_BASE_URI = Uri.parse("content://media/external/audio/albumart")
  private const val TAG_CACHE_FILE = "music_audio_tags_v2.bin"
  private const val TAG_CACHE_VERSION = 2
  private const val TAG_SAVE_INTERVAL = 64
  private const val TAG_MAX_STORED_LENGTH = 4096

  // File tags read directly when MediaStore omits artist/album (such as .mka) or matches the
  // parent folder name. Keys include file size and mtime so edited files are re-read.
  private val fileTagCache = ConcurrentHashMap<String, CachedFileTags>()
  private val fileTagCacheLock = Any()

  @Volatile private var fileTagCacheLoaded = false

  private data class CachedFileTags(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val trackNumber: Int = 0,
    val year: Int = 0,
  )

  private data class PendingFileTags(
    val songIndex: Int,
    val indexedTitle: String?,
    val indexedArtist: String?,
    val indexedAlbum: String?,
    val mediaStoreAlbumId: Long,
    val isMatroska: Boolean,
    val needsAlbumVerification: Boolean,
  )

  suspend fun scanSongs(
    context: Context,
    onSongsIndexed: (suspend (List<MusicSong>) -> Unit)? = null,
  ): List<MusicSong> =
    withContext(Dispatchers.IO) {
      val songs = mutableListOf<MusicSong>()
      val pendingFileTags = mutableListOf<PendingFileTags>()
      ensureFileTagCacheLoaded(context)
      val usedTagKeys = HashSet<String>()
      var libraryQueryCompleted = false
      val projection =
        arrayOf(
          MediaStore.Audio.Media._ID,
          MediaStore.Audio.Media.TITLE,
          MediaStore.Audio.Media.ARTIST,
          MediaStore.Audio.Media.ALBUM,
          MediaStore.Audio.Media.ALBUM_ID,
          MediaStore.Audio.Media.DURATION,
          MediaStore.Audio.Media.DATA,
          MediaStore.Audio.Media.DATE_ADDED,
          MediaStore.Audio.Media.DATE_MODIFIED,
          MediaStore.Audio.Media.TRACK,
          MediaStore.Audio.Media.YEAR,
          MediaStore.Audio.Media.SIZE,
          MediaStore.Audio.Media.MIME_TYPE,
        ).let { columns ->
          if (Build.VERSION.SDK_INT >=
            Build.VERSION_CODES.Q
          ) {
            columns + MediaStore.MediaColumns.RELATIVE_PATH
          } else {
            columns
          }
        }

      val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 OR ${MediaStore.Audio.Media.DURATION} > 1000"
      val sortOrder = "${MediaStore.Audio.Media.TITLE} ASC"

      try {
        context.contentResolver
          .query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            null,
            sortOrder,
          )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
            val dateAddedCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
            val dateModifiedCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
            val relativePathCol =
              if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
              } else {
                -1
              }
            val trackCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
            val yearCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
            val mimeTypeCol = cursor.getColumnIndex(MediaStore.Audio.Media.MIME_TYPE)

            while (cursor.moveToNext()) {
              currentCoroutineContext().ensureActive()
              val id = cursor.getLong(idCol)
              val path = cursor.getString(dataCol)
              val size = cursor.getLong(sizeCol)
              val duration = cursor.getLong(durationCol)
              val dateModified = cursor.getLong(dateModifiedCol)

              // On Android 10+ the DATA column may be null or stale; use content URI as fallback.
              val contentUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
              val effectivePath = path ?: contentUri.toString()
              val file = path?.let { File(it) }
              if (size <= 0L && duration <= 0L) {
                val fileExists =
                  try {
                    file?.exists() == true
                  } catch (_: Exception) {
                    false
                  }
                if (!fileExists) continue
              }
              if (app.gyrolet.mpvrx.domain.audiobook.AudiobookMarkerUtils.isAudiobookMediaFile(
                  path ?: effectivePath,
                )
              ) {
                continue
              }

              val indexedTitle = cursor.getString(titleCol)?.trim()?.takeIf { it.isNotBlank() }
              val baseTitle = indexedTitle ?: (file?.nameWithoutExtension ?: id.toString())
              val indexedArtist =
                cursor.getString(artistCol)?.trim()?.takeIf { it.isNotBlank() && it != "<unknown>" }
              val indexedAlbum = cursor.getString(albumCol)?.trim()?.takeIf { it.isNotBlank() && it != "<unknown>" }
              val mimeType = mimeTypeCol.takeIf { it >= 0 }?.let(cursor::getString)
              val isMatroska = MatroskaAudioTagReader.isMatroska(effectivePath, mimeType)
              val folderName =
                file?.parentFile?.name ?: relativePathCol.takeIf { it >= 0 }?.let { column ->
                  cursor.getString(column)?.let { File(it).name }
                }
              val needsAlbumVerification =
                indexedAlbum == null || folderName == null || indexedAlbum.equals(folderName, ignoreCase = true)
              val needsTagProbe =
                indexedArtist == null || needsAlbumVerification || isMatroska
              val cachedTags =
                if (needsTagProbe) {
                  val tagKey = fileTagCacheKey(contentUri, indexedArtist, indexedAlbum, dateModified, size)
                  usedTagKeys.add(tagKey)
                  fileTagCache[tagKey]
                } else {
                  null
                }
              val title =
                cachedTags?.title?.takeIf { it.isNotBlank() && (isMatroska || indexedTitle == null) }
                  ?: baseTitle
              val artist =
                indexedArtist ?: cachedTags?.artist?.takeIf(String::isNotBlank) ?: "Unknown Artist"
              val album =
                if (needsAlbumVerification) cachedTags?.album?.takeIf(String::isNotBlank) else indexedAlbum
              val mediaStoreAlbumId = cursor.getLong(albumIdCol)
              val albumId = if (album?.equals(indexedAlbum, ignoreCase = true) == true) mediaStoreAlbumId else 0L
              val dateAdded = cursor.getLong(dateAddedCol)
              val rawTrack = cursor.getInt(trackCol)
              val track = if (rawTrack > 0) rawTrack else (cachedTags?.trackNumber ?: 0)
              val rawYear = cursor.getInt(yearCol)
              val year = if (rawYear > 0) rawYear else (cachedTags?.year ?: 0)

              if (needsTagProbe && cachedTags == null) {
                pendingFileTags.add(
                  PendingFileTags(
                    songIndex = songs.size,
                    indexedTitle = indexedTitle,
                    indexedArtist = indexedArtist,
                    indexedAlbum = indexedAlbum,
                    mediaStoreAlbumId = mediaStoreAlbumId,
                    isMatroska = isMatroska,
                    needsAlbumVerification = needsAlbumVerification,
                  ),
                )
              }

              // Keep MediaStore's artwork identity even when we intentionally avoid its album ID for
              // grouping because the embedded album tag disagrees with the index. Dropping the raw ID
              // here made otherwise valid cover art disappear for those songs.
              val albumArtUri =
                if (mediaStoreAlbumId > 0) ContentUris.withAppendedId(ALBUM_ART_BASE_URI, mediaStoreAlbumId) else null

              songs.add(
                MusicSong(
                  id = id,
                  title = title,
                  artist = artist,
                  album = album ?: "Unknown Album",
                  albumId = albumId,
                  durationMs = duration,
                  path = effectivePath,
                  uri = contentUri,
                  dateAdded = dateAdded,
                  trackNumber = track,
                  year = year,
                  albumArtUri = albumArtUri,
                  size = size,
                  hasAlbumTag = album != null,
                  dateModified = dateModified,
                  mimeType = mimeType,
                ),
              )
            }
            libraryQueryCompleted = true
          }
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        Log.e(TAG, "Error scanning songs from MediaStore", e)
      }

      if (pendingFileTags.isNotEmpty()) {
        currentCoroutineContext().ensureActive()
        onSongsIndexed?.invoke(SongMetadataAutofill.applySaved(context, songs.toList()))
        var probedSinceSave = 0
        for (pending in pendingFileTags) {
          currentCoroutineContext().ensureActive()
          val song = songs[pending.songIndex]
          // Opening every untagged file is the heaviest part of a scan; keep it below the UI threads.
          val resolved =
            runAtLowThreadPriority {
              resolveFileTags(
                context = context,
                song = song,
                indexedArtist = pending.indexedArtist,
                indexedAlbum = pending.indexedAlbum,
                isMatroska = pending.isMatroska,
              )
            }
          val album =
            if (pending.needsAlbumVerification) {
              resolved.album.takeIf(String::isNotBlank)
            } else {
              pending.indexedAlbum
            }
          songs[pending.songIndex] =
            song.copy(
              title =
                resolved.title.takeIf {
                  it.isNotBlank() && (pending.isMatroska || pending.indexedTitle == null)
                } ?: song.title,
              artist = pending.indexedArtist ?: resolved.artist.takeIf(String::isNotBlank) ?: "Unknown Artist",
              album = album ?: "Unknown Album",
              albumId =
                if (album?.equals(pending.indexedAlbum, ignoreCase = true) == true) {
                  pending.mediaStoreAlbumId
                } else {
                  0L
                },
              hasAlbumTag = album != null,
              trackNumber = if (song.trackNumber > 0) song.trackNumber else resolved.trackNumber,
              year = if (song.year > 0) song.year else resolved.year,
            )
          // Save progress so an interrupted first scan is not repeated from scratch.
          if (++probedSinceSave >= TAG_SAVE_INTERVAL) {
            saveFileTagCache(context)
            probedSinceSave = 0
          }
        }
      }

      // Only a complete library listing may prune entries for changed or removed files; a failed
      // query just keeps what was read so far.
      if (libraryQueryCompleted) {
        val hasStaleEntries = fileTagCache.keys.any { it !in usedTagKeys }
        if (pendingFileTags.isNotEmpty() || hasStaleEntries) {
          fileTagCache.keys.retainAll(usedTagKeys)
          saveFileTagCache(context)
        }
      } else if (pendingFileTags.isNotEmpty()) {
        saveFileTagCache(context)
      }

      SongMetadataAutofill.applySaved(context, songs)
    }

  private fun ensureFileTagCacheLoaded(context: Context) {
    if (fileTagCacheLoaded) return
    synchronized(fileTagCacheLock) {
      if (fileTagCacheLoaded) return
      runCatching {
        val file = File(context.applicationContext.noBackupFilesDir, TAG_CACHE_FILE)
        if (file.isFile) {
          DataInputStream(BufferedInputStream(FileInputStream(file))).use { input ->
            if (input.readInt() == TAG_CACHE_VERSION) {
              repeat(input.readInt()) {
                val key = input.readUTF()
                val title = input.readUTF()
                val artist = input.readUTF()
                val album = input.readUTF()
                val trackNumber = input.readInt()
                val year = input.readInt()
                fileTagCache.putIfAbsent(
                  key,
                  CachedFileTags(
                    title = title,
                    artist = artist,
                    album = album,
                    trackNumber = trackNumber,
                    year = year,
                  ),
                )
              }
            }
          }
        }
      }.onFailure { error -> Log.w(TAG, "Ignoring unreadable audio tag cache", error) }
      fileTagCacheLoaded = true
    }
  }

  private fun saveFileTagCache(context: Context) {
    synchronized(fileTagCacheLock) {
      runCatching {
        val entries =
          fileTagCache.entries
            .map { it.key to it.value }
            .filter { (key, tags) ->
              key.length <= TAG_MAX_STORED_LENGTH &&
                tags.title.length <= TAG_MAX_STORED_LENGTH &&
                tags.artist.length <= TAG_MAX_STORED_LENGTH &&
                tags.album.length <= TAG_MAX_STORED_LENGTH
            }
        val directory = context.applicationContext.noBackupFilesDir
        val target = File(directory, TAG_CACHE_FILE)
        val temporary = File(directory, "$TAG_CACHE_FILE.tmp")
        DataOutputStream(BufferedOutputStream(FileOutputStream(temporary))).use { output ->
          output.writeInt(TAG_CACHE_VERSION)
          output.writeInt(entries.size)
          entries.forEach { (key, tags) ->
            output.writeUTF(key)
            output.writeUTF(tags.title)
            output.writeUTF(tags.artist)
            output.writeUTF(tags.album)
            output.writeInt(tags.trackNumber)
            output.writeInt(tags.year)
          }
        }
        if (!temporary.renameTo(target)) {
          target.delete()
          check(temporary.renameTo(target)) { "Could not replace $target" }
        }
      }.onFailure { error -> Log.w(TAG, "Could not persist audio tag cache", error) }
    }
  }

  private fun fileTagCacheKey(
    uri: Uri,
    indexedArtist: String?,
    indexedAlbum: String?,
    dateModified: Long,
    size: Long,
  ): String = "$uri:$dateModified:$size:${indexedArtist.orEmpty()}:${indexedAlbum.orEmpty()}"

  private fun resolveFileTags(
    context: Context,
    song: MusicSong,
    indexedArtist: String?,
    indexedAlbum: String?,
    isMatroska: Boolean,
  ): CachedFileTags {
    val cacheKey = fileTagCacheKey(song.uri, indexedArtist, indexedAlbum, song.dateModified, song.size)
    fileTagCache[cacheKey]?.let { return it }

    if (isMatroska) {
      val mkvTags = MatroskaAudioTagReader.read(context, song.uri, song.path, song.mimeType)
      if (mkvTags != null) {
        val cached =
          CachedFileTags(
            title = mkvTags.title.orEmpty(),
            artist = mkvTags.artist.orEmpty(),
            album = mkvTags.album.orEmpty(),
            trackNumber = mkvTags.trackNumber,
            year = mkvTags.year,
          )
        fileTagCache[cacheKey] = cached
        return cached
      }
    }

    val retriever = MediaMetadataRetriever()
    return try {
      retriever.setDataSource(context, song.uri)

      fun clean(key: Int): String? =
        retriever
          .extractMetadata(key)
          ?.trim()
          ?.takeIf { it.isNotBlank() && it != "<unknown>" }
      val title = clean(MediaMetadataRetriever.METADATA_KEY_TITLE).orEmpty()
      val artist =
        (
          clean(MediaMetadataRetriever.METADATA_KEY_ARTIST)
            ?: clean(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
            ?: clean(MediaMetadataRetriever.METADATA_KEY_AUTHOR)
            ?: clean(MediaMetadataRetriever.METADATA_KEY_COMPOSER)
        ).orEmpty()
      val album = clean(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty()
      val trackNumber =
        clean(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)
          ?.substringBefore('/')
          ?.trim()
          ?.toIntOrNull()
          ?.coerceAtLeast(0)
          ?: 0
      val year =
        clean(MediaMetadataRetriever.METADATA_KEY_YEAR)
          ?.take(4)
          ?.toIntOrNull()
          ?.takeIf { it in 1000..2999 }
          ?: 0
      val cached =
        CachedFileTags(
          title = title,
          artist = artist,
          album = album,
          trackNumber = trackNumber,
          year = year,
        )
      fileTagCache[cacheKey] = cached
      cached
    } catch (error: CancellationException) {
      throw error
    } catch (_: Exception) {
      CachedFileTags()
    } finally {
      retriever.release()
    }
  }
}
