/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.repository

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import app.gyrolet.mpvrx.BuildConfig
import app.gyrolet.mpvrx.database.MpvRxDatabase
import app.gyrolet.mpvrx.domain.browser.FileSystemItem
import app.gyrolet.mpvrx.domain.browser.PathComponent
import app.gyrolet.mpvrx.domain.media.model.Video
import app.gyrolet.mpvrx.domain.media.model.VideoFolder
import app.gyrolet.mpvrx.domain.playbackstate.repository.PlaybackStateRepository
import app.gyrolet.mpvrx.preferences.AppearancePreferences
import app.gyrolet.mpvrx.preferences.BrowserPreferences
import app.gyrolet.mpvrx.preferences.FoldersPreferences
import app.gyrolet.mpvrx.preferences.HiddenScanScope
import app.gyrolet.mpvrx.utils.logging.Log
import app.gyrolet.mpvrx.utils.media.MediaInfoOps
import app.gyrolet.mpvrx.utils.media.ScopedHiddenFolderScanner
import app.gyrolet.mpvrx.utils.storage.FileTypeUtils
import app.gyrolet.mpvrx.utils.storage.FolderViewScanner
import app.gyrolet.mpvrx.utils.storage.INTERNAL_STORAGE_LABEL
import app.gyrolet.mpvrx.utils.storage.MediaScanOptions
import app.gyrolet.mpvrx.utils.storage.StorageVolumeUtils
import app.gyrolet.mpvrx.utils.storage.TreeViewScanner
import app.gyrolet.mpvrx.utils.storage.VideoScanUtils
import app.gyrolet.mpvrx.utils.storage.isMediaPathInFolder
import app.gyrolet.mpvrx.utils.storage.leafStorageName
import app.gyrolet.mpvrx.utils.storage.mediaPathKey
import app.gyrolet.mpvrx.utils.storage.normalizeStoragePath
import app.gyrolet.mpvrx.utils.storage.parentStoragePath
import app.gyrolet.mpvrx.utils.storage.storagePathKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.io.File
import java.util.Locale

/**
 * Unified repository for ALL media file operations
 * Consolidates FileSystemRepository, VideoRepository functionality
 *
 * This repository handles:
 * - Video folder discovery (album view)
 * - File system browsing (tree view)
 * - Video file listing
 * - Metadata extraction
 * - Path operations
 * - Storage volume detection
 */
object MediaFileRepository : KoinComponent {
  private const val TAG = "MediaFileRepository"
  private val foldersPreferences: FoldersPreferences by inject()
  private val appearancePreferences: AppearancePreferences by inject()
  private val browserPreferences: BrowserPreferences by inject()
  private val playbackStateRepository: PlaybackStateRepository by inject()
  private val database: MpvRxDatabase by inject()

  internal fun currentScanOptions(
    includeAudioOverride: Boolean? = null,
    scope: HiddenScanScope = HiddenScanScope.FOLDERS,
    includeBlacklisted: Boolean = false,
  ): MediaScanOptions {
    // Library hides blacklisted rows itself, so changing the blacklist never has to rescan it.
    val applyBlacklist = !includeBlacklisted && scope != HiddenScanScope.LIBRARY
    return MediaScanOptions(
      // Scoped builds discover unindexed folders only through explicit user-granted SAF trees.
      includeNoMediaFolders =
        !BuildConfig.SCOPED_STORAGE_ONLY &&
          foldersPreferences.includeNoMediaFolders.get() &&
          foldersPreferences.isModeScanEnabled(scope) &&
          foldersPreferences.scanMarkedFolders(scope),
      includeDotFolders =
        !BuildConfig.SCOPED_STORAGE_ONLY &&
          foldersPreferences.includeNoMediaFolders.get() &&
          foldersPreferences.isModeScanEnabled(scope) &&
          foldersPreferences.scanDotFolders(scope),
      hiddenFolderMarkerNames = foldersPreferences.hiddenFolderMarkerNames.get(),
      ignoredHiddenMarkerNames = foldersPreferences.ignoredMarkers(scope),
      includeAudio = includeAudioOverride ?: browserPreferences.includeAudioBrowser.get(),
      minimumAudioDurationSeconds = browserPreferences.minimumAudioDurationSeconds.get(),
      minimumVideoDurationSeconds = foldersPreferences.minimumVideoDurationSeconds.get(),
      minimumMediaFileSizeBytes = foldersPreferences.minimumMediaFileSizeBytes.get(),
      whitelistEnabled = foldersPreferences.whitelistEnabled.get(),
      whitelistedPaths = foldersPreferences.whitelistedFolders.get(),
      includeTreeFolderDurations = scope != HiddenScanScope.TREE || browserPreferences.showTotalDurationChip.get(),
      videoBlacklist = if (applyBlacklist) foldersPreferences.blacklistedFolders.get() else emptySet(),
      audioBlacklist = if (applyBlacklist) foldersPreferences.blacklistedAudioFolders.get() else emptySet(),
    )
  }

  private data class TreeViewNewBadgeParams(
    val showNewLabels: Boolean,
    val thresholdDays: Int,
    val playedMediaTitles: Set<String>,
    val newLabelOverrides: Map<String, Boolean>,
  )

  private suspend fun getTreeViewNewBadgeParams(): TreeViewNewBadgeParams {
    val showNewLabels = appearancePreferences.showUnplayedOldVideoLabel.get()
    val thresholdDays = appearancePreferences.unplayedOldVideoDays.get()
    val states = if (showNewLabels) playbackStateRepository.getAllPlaybackStates() else emptyList()
    val playedMediaTitles = states.filter { it.hasBeenWatched }.mapTo(mutableSetOf()) { it.mediaTitle }
    val overrides = states.mapNotNull { state -> state.newLabelOverride?.let { state.mediaTitle to it } }.toMap()

    return TreeViewNewBadgeParams(showNewLabels, thresholdDays, playedMediaTitles, overrides)
  }

  /**
   * Clears all caches
   * Call this when media library changes are detected or when forcing a hard refresh
   */
  fun clearCache() {
    Log.d(TAG, "Clearing all caches (FolderViewScanner + TreeViewScanner)")
    FolderViewScanner.clearCache()
    TreeViewScanner.clearCache()
    ScopedHiddenFolderScanner.invalidateListings()
    scopedTreeFolders = null
  }

  /** A Play Store hidden folder from a SAF grant, at the real storage path Tree mode shows it under. */
  private data class ScopedTreeFolder(
    val path: String,
    val folder: VideoFolder,
  )

  private class ScopedTreeSnapshot(
    val key: String,
    folders: List<ScopedTreeFolder>,
    /** Files only a grant shows in folders MediaStore lists, by storagePathKey. */
    val grantOnly: Map<String, GrantOnlyMedia>,
  ) {
    val createdAt = android.os.SystemClock.elapsedRealtime()
    val byPath = folders.associateBy { storagePathKey(it.path) }
    val extraFolders =
      folders.map { scoped ->
        TreeViewScanner.ExtraFolder(
          path = scoped.path,
          videoCount = scoped.folder.videoCount,
          totalSize = scoped.folder.totalSize,
          totalDuration = scoped.folder.totalDuration,
          lastModified = scoped.folder.lastModified,
        )
      } +
        grantOnly.values.map { extra ->
          TreeViewScanner.ExtraFolder(
            path = extra.folderPath,
            videoCount = extra.media.size,
            totalSize = extra.media.sumOf { it.size },
            totalDuration = 0L,
            lastModified = extra.media.maxOf { it.dateModified },
          )
        }

    fun isHidden(path: String): Boolean {
      var key = storagePathKey(path) ?: return false
      while (key.isNotEmpty()) {
        if (key in byPath) return true
        key = key.substringBeforeLast('/', "")
      }
      return false
    }
  }

  // Walking the grants costs one provider query per directory; Tree asks on every folder it opens.
  @Volatile private var scopedTreeFolders: ScopedTreeSnapshot? = null
  private const val SCOPED_TREE_FOLDERS_TTL_MS = 30_000L

  /**
   * Play Store builds see hidden folders only through SAF grants, which MediaStore (and so the
   * Tree) never lists. Grants on local storage resolve to a real path, so Tree mode can place
   * them in the tree; other providers have no path and stay in Folder mode only.
   */
  private suspend fun scopedTreeFolders(
    context: Context,
    forceRefresh: Boolean = false,
  ): ScopedTreeSnapshot? {
    if (!BuildConfig.SCOPED_STORAGE_ONLY || !foldersPreferences.hiddenScanEnabled(HiddenScanScope.TREE)) {
      return null
    }
    val grants = ScopedHiddenFolderScanner.readableGrants(context, foldersPreferences.scopedHiddenFolderUris.get())
    if (grants.isEmpty()) return null
    val options = currentScanOptions(scope = HiddenScanScope.TREE)
    val key =
      listOf(
        grants.sorted(),
        options.cacheKey,
        foldersPreferences.scanMarkedFolders(HiddenScanScope.TREE),
        foldersPreferences.scanDotFolders(HiddenScanScope.TREE),
        foldersPreferences.ignoredMarkers(HiddenScanScope.TREE).sorted(),
      ).toString()
    val now = android.os.SystemClock.elapsedRealtime()
    scopedTreeFolders?.let { cached ->
      if (!forceRefresh && cached.key == key && now - cached.createdAt < SCOPED_TREE_FOLDERS_TTL_MS) {
        return cached
      }
    }
    // A grant may cover ordinary folders too (say all of Movies, for one .nomedia folder inside).
    // Those MediaStore already lists; only the folders it does not are hidden, as in Folder mode.
    // Their files MediaStore does not index are added to the listed folder instead.
    val mediaStoreFolders = FolderViewScanner.getAllVideoFolders(context, options)
    val scopedMedia = hashMapOf<String, List<Video>>()
    val grantedFolders =
      getScopedHiddenVideoFolders(
        context,
        scope = HiddenScanScope.TREE,
        forceRefresh = forceRefresh,
        onFolderMedia = { bucketId, media -> scopedMedia[bucketId] = media },
      )
    val folders =
      ScopedHiddenFolderScanner
        .withoutLocalDuplicates(mediaStoreFolders, grantedFolders)
        .mapNotNull { folder ->
          val path =
            ScopedHiddenFolderScanner
              .localPathOf(Uri.parse(folder.bucketId))
              ?.let(::normalizeStoragePath) ?: return@mapNotNull null
          ScopedTreeFolder(path, folder)
        }.distinctBy { storagePathKey(it.path) }
    val grantOnly = grantOnlyMedia(context, mediaStoreFolders, scopedMedia)
    // The scan itself may take longer than the TTL. Start the cache lifetime when it finishes.
    return ScopedTreeSnapshot(key, folders, grantOnly).also { scopedTreeFolders = it }
  }

  private fun storageRootKeys(context: Context): Set<String> =
    buildSet {
      storagePathKey(Environment.getExternalStorageDirectory().absolutePath)?.let(::add)
      StorageVolumeUtils.getExternalStorageVolumes(context).forEach { volume ->
        storagePathKey(StorageVolumeUtils.getVolumePath(volume))?.let(::add)
      }
    }

  /**
   * Whether a Tree folder is hidden: a dot folder or one holding a hidden marker (.nomedia by
   * default), or inside one, up to its storage root. [memo] shares ancestor answers across a listing.
   */
  private fun isHiddenStoragePath(
    path: String,
    markerNames: Set<String>,
    rootKeys: Set<String>,
    memo: MutableMap<String, Boolean>,
  ): Boolean {
    val normalized = normalizeStoragePath(path) ?: return false
    val key = storagePathKey(normalized) ?: return false
    if (key in rootKeys || normalized == "/") return false
    memo[key]?.let { return it }
    val directory = File(normalized)
    val hidden =
      directory.name.startsWith(".") ||
        markerNames.any { runCatching { File(directory, it).isFile }.getOrDefault(false) } ||
        parentStoragePath(normalized)?.let { isHiddenStoragePath(it, markerNames, rootKeys, memo) } == true
    memo[key] = hidden
    return hidden
  }

  /** Refreshes album and granted listings without clearing the filesystem indexes. */
  fun invalidateFolderCache() {
    FolderViewScanner.clearCache()
    ScopedHiddenFolderScanner.invalidateListings()
    scopedTreeFolders = null
  }

  fun invalidateTreeCache() {
    TreeViewScanner.clearCache()
    ScopedHiddenFolderScanner.invalidateListings()
    scopedTreeFolders = null
  }

  // =============================================================================
  // FOLDER OPERATIONS (Album View)
  // =============================================================================

  suspend fun getScopedHiddenVideoFolders(
    context: Context,
    includeAudioOverride: Boolean? = null,
    scope: HiddenScanScope = HiddenScanScope.FOLDERS,
    forceRefresh: Boolean = false,
    onFolderMedia: ((String, List<Video>) -> Unit)? = null,
  ): List<VideoFolder> =
    if (BuildConfig.SCOPED_STORAGE_ONLY && foldersPreferences.hiddenScanEnabled(scope)) {
      ScopedHiddenFolderScanner.getFolders(
        context,
        foldersPreferences.scopedHiddenFolderUris.get(),
        includeAudioOverride ?: browserPreferences.includeAudioBrowser.get(),
        includeMarkedFolders = foldersPreferences.scanMarkedFolders(scope),
        includeDotFolders = foldersPreferences.scanDotFolders(scope),
        markerNames = foldersPreferences.hiddenFolderMarkerNames.get(),
        ignoredMarkerNames = foldersPreferences.ignoredMarkers(scope),
        scanOptions = currentScanOptions(includeAudioOverride, scope),
        forceRefresh = forceRefresh,
        onFolderMedia = onFolderMedia,
      )
    } else {
      emptyList()
    }

  /** True when folder grants can add files to folders MediaStore lists, which its generation cannot vouch for. */
  fun hasFolderGrants(scope: HiddenScanScope = HiddenScanScope.FOLDERS): Boolean =
    BuildConfig.SCOPED_STORAGE_ONLY &&
      foldersPreferences.hiddenScanEnabled(scope) &&
      foldersPreferences.scopedHiddenFolderUris.get().isNotEmpty()

  /** Files a folder grant holds beyond MediaStore's rows for the same directory. */
  private class GrantOnlyMedia(
    val folderPath: String,
    val media: List<Video>,
  )

  /**
   * withoutLocalDuplicates drops a granted folder that MediaStore also lists, since MediaStore has
   * its files. Not all of them: dot files and formats it does not index exist only through the
   * grant. Returns those by local folder key. MediaStore's names are read unfiltered, so a file one
   * of its thresholds left out does not come back through the grant.
   */
  private fun grantOnlyMedia(
    context: Context,
    localFolders: List<VideoFolder>,
    scopedMedia: Map<String, List<Video>>,
  ): Map<String, GrantOnlyMedia> {
    if (scopedMedia.isEmpty()) return emptyMap()
    val localPaths = hashMapOf<String, String>()
    for (folder in localFolders) {
      if (ScopedHiddenFolderScanner.isScopedFolder(folder.path)) continue
      storagePathKey(folder.path)?.let { localPaths.putIfAbsent(it, folder.path) }
    }
    if (localPaths.isEmpty()) return emptyMap()
    val granted = linkedMapOf<String, MutableList<Video>>()
    for ((bucketId, media) in scopedMedia) {
      val key = ScopedHiddenFolderScanner.localPathOf(Uri.parse(bucketId))?.let(::storagePathKey) ?: continue
      if (key in localPaths) granted.getOrPut(key) { mutableListOf() } += media
    }
    if (granted.isEmpty()) return emptyMap()
    val indexedNames = mediaStoreNamesIn(context, granted.keys) ?: return emptyMap()
    return buildMap {
      for ((key, media) in granted) {
        val names = indexedNames[key].orEmpty()
        // The same directory can be reached through a parent grant and its own.
        val seen = hashSetOf<String>()
        val extra =
          media.filter {
            it.displayName.lowercase(Locale.ROOT).let { name ->
              name !in names && seen.add(name)
            }
          }
        if (extra.isNotEmpty()) put(key, GrantOnlyMedia(localPaths.getValue(key), extra))
      }
    }
  }

  /**
   * Lowercase names of the video and audio files MediaStore holds in each folder of [folderKeys],
   * or null when it could not be read. [singleFolder] narrows the query to that folder.
   */
  private fun mediaStoreNamesIn(
    context: Context,
    folderKeys: Set<String>,
    singleFolder: String? = null,
  ): Map<String, Set<String>>? {
    val names = hashMapOf<String, MutableSet<String>>()
    val selection = singleFolder?.let { "${MediaStore.MediaColumns.DATA} LIKE ?" }
    val selectionArgs = singleFolder?.let { arrayOf("${it.trimEnd('/')}/%") }
    for (uri in listOf(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI)) {
      try {
        context.contentResolver
          .query(uri, arrayOf(MediaStore.MediaColumns.DATA), selection, selectionArgs, null)
          ?.use { cursor ->
            val dataColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATA)
            while (cursor.moveToNext()) {
              val path = cursor.getString(dataColumn) ?: continue
              val separator = path.lastIndexOf('/')
              if (separator <= 0) continue
              val key = storagePathKey(path.substring(0, separator)) ?: continue
              if (key in folderKeys) {
                names.getOrPut(key) { hashSetOf() } += path.substring(separator + 1).lowercase(Locale.ROOT)
              }
            }
          } ?: return null
      } catch (e: Exception) {
        Log.w(TAG, "Could not read MediaStore names", e)
        return null
      }
    }
    return names
  }

  /** Adds [grantOnly] to the MediaStore folders it belongs to. */
  private fun withGrantOnlyMedia(
    folders: List<VideoFolder>,
    grantOnly: Map<String, GrantOnlyMedia>,
  ): List<VideoFolder> {
    if (grantOnly.isEmpty()) return folders
    return folders.map { folder ->
      val extra =
        if (ScopedHiddenFolderScanner.isScopedFolder(
            folder.path,
          )
        ) {
          null
        } else {
          storagePathKey(folder.path)?.let(grantOnly::get)
        }
      if (extra == null) {
        folder
      } else {
        folder.copy(
          videoCount = folder.videoCount + extra.media.size,
          totalSize = folder.totalSize + extra.media.sumOf { it.size },
          lastModified = maxOf(folder.lastModified, extra.media.maxOf { it.dateModified }),
        )
      }
    }
  }

  /** A MediaStore folder's files that only a folder grant shows, for that folder's own listing. */
  private suspend fun grantOnlyMediaIn(
    context: Context,
    folderPath: String,
    includeAudioOverride: Boolean?,
    scope: HiddenScanScope,
    options: MediaScanOptions,
  ): List<Video> {
    if (!BuildConfig.SCOPED_STORAGE_ONLY || !foldersPreferences.hiddenScanEnabled(scope)) return emptyList()
    val grants = foldersPreferences.scopedHiddenFolderUris.get()
    if (grants.none { isMediaPathInFolder(folderPath, it) }) return emptyList()
    val key = storagePathKey(folderPath) ?: return emptyList()
    // The index comes from the last walk of the grants; walk once if nothing has yet.
    val bucketId =
      ScopedHiddenFolderScanner.indexedFolderAt(key)
        ?: run {
          getScopedHiddenVideoFolders(context, includeAudioOverride, scope)
          ScopedHiddenFolderScanner.indexedFolderAt(key)
        } ?: return emptyList()
    val granted =
      ScopedHiddenFolderScanner
        .getVideos(
          context,
          bucketId,
          includeAudioOverride ?: browserPreferences.includeAudioBrowser.get(),
          grants,
          scanOptions = options,
        ).filter { foldersPreferences.scanDotFolders(scope) || !it.displayName.startsWith(".") }
    if (granted.isEmpty()) return emptyList()
    val indexed = mediaStoreNamesIn(context, setOf(key), folderPath) ?: return emptyList()
    val names = indexed[key].orEmpty()
    return granted.filter { it.displayName.lowercase(Locale.ROOT) !in names }
  }

  /**
   * Scans all storage volumes to find all folders containing videos
   */
  suspend fun getAllVideoFolders(
    context: Context,
    forceFileSystemCheck: Boolean = false,
    includeAudioOverride: Boolean? = null,
    scope: HiddenScanScope = HiddenScanScope.FOLDERS,
    onScopedFolderMedia: ((String, List<Video>) -> Unit)? = null,
    onGrantOnlyMedia: ((List<Video>) -> Unit)? = null,
  ): List<VideoFolder> =
    withContext(Dispatchers.IO) {
      try {
        val mediaStoreFolders =
          FolderViewScanner.getAllVideoFolders(
            context,
            currentScanOptions(includeAudioOverride, scope),
            forceFileSystemCheck,
          )
        val indexedFolders =
          FolderViewScanner.getIndexedNoMediaFolders(
            currentScanOptions(includeAudioOverride, scope),
            database.directoryScanDao(),
          )
        val localFolders = mediaStoreFolders + indexedFolders
        val scopedMedia = hashMapOf<String, List<Video>>()
        val grantedFolders =
          getScopedHiddenVideoFolders(
            context,
            includeAudioOverride,
            scope,
            forceFileSystemCheck,
            onFolderMedia = { bucketId, media ->
              scopedMedia[bucketId] = media
              onScopedFolderMedia?.invoke(bucketId, media)
            },
          )
        val scopedFolders = ScopedHiddenFolderScanner.withoutLocalDuplicates(localFolders, grantedFolders)
        val grantOnly = grantOnlyMedia(context, localFolders, scopedMedia)
        grantOnly.values.forEach { onGrantOnlyMedia?.invoke(it.media) }
        (withGrantOnlyMedia(localFolders, grantOnly) + scopedFolders)
          .distinctBy {
            if (ScopedHiddenFolderScanner.isScopedFolder(
                it.path,
              )
            ) {
              it.path
            } else {
              it.path.lowercase(Locale.ROOT)
            }
          }.sortedBy { it.name.lowercase(Locale.getDefault()) }
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (e: Exception) {
        Log.e(TAG, "Error scanning for video folders", e)
        emptyList()
      }
    }

  /** Fast phase: MediaStore folders plus any granted Play Store folders. Other hidden folders arrive through the incremental flow below. */
  suspend fun getAllVideoFoldersFast(
    context: Context,
    onProgress: ((Int) -> Unit)? = null,
    forceFileSystemCheck: Boolean = false,
    includeAudioOverride: Boolean? = null,
    scope: HiddenScanScope = HiddenScanScope.FOLDERS,
  ): List<VideoFolder> =
    withContext(Dispatchers.IO) {
      val options = currentScanOptions(includeAudioOverride, scope)
      val folders =
        FolderViewScanner
          .getAllVideoFolders(
            context = context,
            options = options,
            forceFileSystemCheck = forceFileSystemCheck,
          )
      val scopedMedia = hashMapOf<String, List<Video>>()
      val grantedFolders =
        getScopedHiddenVideoFolders(
          context,
          includeAudioOverride,
          scope,
          forceRefresh = forceFileSystemCheck,
          onFolderMedia = { bucketId, media -> scopedMedia[bucketId] = media },
        )
      val scopedFolders = ScopedHiddenFolderScanner.withoutLocalDuplicates(folders, grantedFolders)
      (withGrantOnlyMedia(folders, grantOnlyMedia(context, folders, scopedMedia)) + scopedFolders)
        .distinctBy {
          if (ScopedHiddenFolderScanner.isScopedFolder(
              it.path,
            )
          ) {
            it.path
          } else {
            it.path.lowercase(Locale.ROOT)
          }
        }.sortedBy { it.name.lowercase(Locale.getDefault()) }
        .also { onProgress?.invoke(it.size) }
    }

  suspend fun getIndexedNoMediaFolders(): List<VideoFolder> =
    FolderViewScanner.getIndexedNoMediaFolders(currentScanOptions(), database.directoryScanDao())

  /** True when [path] is a hidden folder the scan indexed in a standard build. Play Store folders are separate. */
  suspend fun isIndexedHiddenFolder(path: String): Boolean {
    if (ScopedHiddenFolderScanner.isScopedFolder(path)) return false
    val options = currentScanOptions()
    if (!options.scanHiddenFolders) return false
    val normalizedPath = normalizeStoragePath(path) ?: return false
    return database.directoryScanDao().containsMediaFolder(options.cacheKey, normalizedPath)
  }

  /** The hidden roots currently tracked by Folder mode, independent of the Library tab. */
  suspend fun getIndexedNoMediaRootPaths(): List<String> =
    database.directoryScanDao().getNoMediaRoots(currentScanOptions().cacheKey)

  /**
   * Scans MediaStore for all audio (music) files and groups them by parent folder.
   * Powers the dedicated Music tab so audio is kept separate from the video browser.
   */
  suspend fun getAllAudioFolders(
    context: Context,
    minimumAudioDurationSeconds: Int = 0,
  ): List<VideoFolder> =
    withContext(Dispatchers.IO) {
      val aggregates = linkedMapOf<String, AudioFolderAggregate>()
      val scanOptions =
        currentScanOptions(includeAudioOverride = true).copy(minimumAudioDurationSeconds = minimumAudioDurationSeconds)
      try {
        val projection =
          arrayOf(
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATE_MODIFIED,
          )
        context.contentResolver
          .query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            projection,
            null,
            null,
            null,
          )?.use { cursor ->
            val dataColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
            val sizeColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
            val durationColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val dateColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
            while (cursor.moveToNext()) {
              val path = cursor.getString(dataColumn)
              if (path == null) continue
              val file = File(path)
              // On Android 10+ the file may not be directly accessible via the file system
              // even though it exists in MediaStore. Only skip if the path is invalid.
              val parentPath = file.parent ?: continue
              if (app.gyrolet.mpvrx.domain.audiobook.AudiobookMarkerUtils
                  .isAudiobookDirectoryPath(parentPath)
              ) {
                continue
              }
              val durationMs = cursor.getLong(durationColumn)
              if (!scanOptions.includesPath(parentPath, isAudio = true) ||
                !scanOptions.includesMedia(cursor.getLong(sizeColumn), durationMs, isAudio = true)
              ) {
                continue
              }
              val key = normalizeAudioFolderKey(parentPath)
              val aggregate = aggregates.getOrPut(key) { AudioFolderAggregate(path = parentPath) }
              aggregate.size += cursor.getLong(sizeColumn)
              aggregate.duration += durationMs
              aggregate.lastModified = maxOf(aggregate.lastModified, cursor.getLong(dateColumn))
              aggregate.count += 1
            }
          }
      } catch (e: Exception) {
        Log.e(TAG, "Error scanning for audio folders", e)
      }
      val indexedFolders =
        aggregates.values
          .map { agg ->
            VideoFolder(
              bucketId = agg.path,
              name = leafName(agg.path),
              path = agg.path,
              videoCount = agg.count,
              totalSize = agg.size,
              totalDuration = agg.duration,
              lastModified = agg.lastModified,
            )
          }
      val audioMedia = hashMapOf<String, List<Video>>()
      val selectedFolders =
        if (BuildConfig.SCOPED_STORAGE_ONLY && foldersPreferences.includeNoMediaFolders.get()) {
          ScopedHiddenFolderScanner.getFolders(
            context,
            foldersPreferences.scopedHiddenFolderUris.get(),
            includeAudio = true,
            audioOnly = true,
            scanOptions = scanOptions,
            onFolderMedia = { bucketId, media -> audioMedia[bucketId] = media },
          )
        } else {
          emptyList()
        }
      val grantOnly = grantOnlyMedia(context, indexedFolders, audioMedia)
      (
        withGrantOnlyMedia(indexedFolders, grantOnly) +
          ScopedHiddenFolderScanner.withoutLocalDuplicates(indexedFolders, selectedFolders)
      ).sortedBy { it.name.lowercase(Locale.getDefault()) }
    }

  /**
   * Searches MediaStore audio by title/artist/album/display name for the Music tab search.
   */
  suspend fun searchAudio(
    context: Context,
    query: String,
    limit: Int = 50,
  ): List<Video> =
    withContext(Dispatchers.IO) {
      val results = mutableListOf<Video>()
      try {
        val like = "%${query.trim()}%"
        val selection =
          "${MediaStore.Audio.Media.TITLE} LIKE ? OR " +
            "${MediaStore.Audio.Media.ARTIST} LIKE ? OR " +
            "${MediaStore.Audio.Media.ALBUM} LIKE ? OR " +
            "${MediaStore.Audio.Media.DISPLAY_NAME} LIKE ?"
        val projection =
          arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATE_MODIFIED,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
          )
        context.contentResolver
          .query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            arrayOf(like, like, like, like),
            "${MediaStore.Audio.Media.TITLE} ASC",
          )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val dataColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
            val titleColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val displayColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            val sizeColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
            val durationColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val dateColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
            var guard = 0
            while (cursor.moveToNext() && guard < limit) {
              guard++
              val path = cursor.getString(dataColumn)?.takeIf { it.isNotBlank() } ?: continue
              val file = File(path)
              if (!BuildConfig.SCOPED_STORAGE_ONLY && !file.exists()) continue
              if (app.gyrolet.mpvrx.domain.audiobook.AudiobookMarkerUtils
                  .isAudiobookMediaFile(path)
              ) {
                continue
              }
              val durationMs = cursor.getLong(durationColumn)
              val title = cursor.getString(titleColumn) ?: file.nameWithoutExtension
              val displayName = cursor.getString(displayColumn) ?: file.name
              val folderPath = file.parent ?: ""
              val folderName = file.parentFile?.name ?: ""
              results +=
                Video(
                  id = path.hashCode().toLong(),
                  title = title,
                  displayName = displayName,
                  path = path,
                  uri =
                    if (BuildConfig.SCOPED_STORAGE_ONLY) {
                      Uri.withAppendedPath(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        cursor.getLong(idColumn).toString(),
                      )
                    } else {
                      Uri.fromFile(file)
                    },
                  duration = durationMs,
                  durationFormatted = VideoScanUtils.formatDuration(durationMs),
                  size = cursor.getLong(sizeColumn),
                  sizeFormatted = VideoScanUtils.formatFileSize(cursor.getLong(sizeColumn)),
                  dateModified = cursor.getLong(dateColumn),
                  dateAdded = cursor.getLong(dateColumn),
                  mimeType = FileTypeUtils.getMimeTypeFromExtension(file.extension.lowercase()),
                  bucketId = folderPath,
                  bucketDisplayName = folderName,
                  width = 0,
                  height = 0,
                  fps = 0f,
                  resolution = "",
                  isAudio = true,
                )
            }
          }
      } catch (e: Exception) {
        Log.e(TAG, "Error searching audio", e)
      }
      results
    }

  private data class AudioFolderAggregate(
    val path: String,
    var size: Long = 0L,
    var duration: Long = 0L,
    var lastModified: Long = 0L,
    var count: Int = 0,
  )

  private fun normalizeAudioFolderKey(path: String): String =
    path.replace('\\', '/').trimEnd('/').lowercase(Locale.ROOT)

  private fun leafName(path: String): String = leafStorageName(path)

  fun scanNoMediaFoldersIncrementally(
    context: Context,
    forceDiscovery: Boolean = false,
  ): Flow<List<VideoFolder>> =
    FolderViewScanner.scanNoMediaFoldersIncrementally(
      context = context,
      options = currentScanOptions(),
      dao = database.directoryScanDao(),
      forceDiscovery = forceDiscovery,
    )

  /**
   * Library reads hidden folders from an index kept under its own scan options (its mode switch,
   * and audio always included). Folder mode only fills the index under its own options, and only
   * while it runs, so Library has to keep this one itself. Root discovery is shared, so after the
   * first run this only revisits stale directories. Returns true when the indexed folders changed.
   */
  suspend fun refreshLibraryHiddenFolders(
    context: Context,
    includeAudioOverride: Boolean? = null,
  ): Boolean =
    withContext(Dispatchers.IO) {
      if (BuildConfig.SCOPED_STORAGE_ONLY) return@withContext false
      val options = currentScanOptions(includeAudioOverride, HiddenScanScope.LIBRARY)
      if (!options.scanHiddenFolders) return@withContext false
      val dao = database.directoryScanDao()
      val before = FolderViewScanner.getIndexedNoMediaFolders(options, dao)
      FolderViewScanner.scanNoMediaFoldersIncrementally(context, options, dao).collect()
      FolderViewScanner.getIndexedNoMediaFolders(options, dao) != before
    }

  // =============================================================================
  // VIDEO FILE OPERATIONS
  // =============================================================================

  /**
   * Gets all videos in a specific folder
   * @param bucketId Folder path
   * @param includeBlacklisted Also return media the browser blacklists hide, e.g. to check that a
   * playlist entry still exists.
   */
  suspend fun getVideosInFolder(
    context: Context,
    bucketId: String,
    forceFileSystemCheck: Boolean = false,
    includeAudioOverride: Boolean? = null,
    scope: HiddenScanScope = HiddenScanScope.FOLDERS,
    deferFileMetadata: Boolean = false,
    includeBlacklisted: Boolean = false,
  ): List<Video> =
    withContext(Dispatchers.IO) {
      try {
        if (BuildConfig.SCOPED_STORAGE_ONLY &&
          foldersPreferences.hiddenScanEnabled(scope) &&
          ScopedHiddenFolderScanner.isGrantedFolder(bucketId, foldersPreferences.scopedHiddenFolderUris.get())
        ) {
          ScopedHiddenFolderScanner
            .getVideos(
              context,
              bucketId,
              includeAudioOverride ?: browserPreferences.includeAudioBrowser.get(),
              foldersPreferences.scopedHiddenFolderUris.get(),
              scanOptions = currentScanOptions(includeAudioOverride, scope, includeBlacklisted),
            ).filter { video ->
              // SAF exposes files invisible to MediaStore, including dot-prefixed media.
              // Apply the same per-view filename policy after reading the selected grant.
              foldersPreferences.scanDotFolders(scope) || !video.displayName.startsWith(".")
            }
        } else if (ScopedHiddenFolderScanner.isScopedFolder(bucketId)) {
          emptyList()
        } else {
          val options = currentScanOptions(includeAudioOverride, scope, includeBlacklisted)
          VideoScanUtils.getVideosInFolder(
            context,
            bucketId,
            options,
            forceFileSystemCheck,
            deferFileMetadata,
          ) + grantOnlyMediaIn(context, bucketId, includeAudioOverride, scope, options)
        }
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (e: Exception) {
        Log.e(TAG, "Error getting videos for bucket $bucketId", e)
        emptyList()
      }
    }

  /**
   * Gets videos from multiple folders
   * Shows all videos including hidden ones.
   */
  suspend fun getVideosForBuckets(
    context: Context,
    bucketIds: Set<String>,
    includeAudioOverride: Boolean? = null,
    scope: HiddenScanScope = HiddenScanScope.FOLDERS,
    includeBlacklisted: Boolean = false,
  ): List<Video> =
    withContext(Dispatchers.IO) {
      val result = linkedMapOf<String, Video>()
      for (id in bucketIds) {
        try {
          getVideosInFolder(
            context,
            id,
            includeAudioOverride = includeAudioOverride,
            scope = scope,
            includeBlacklisted = includeBlacklisted,
          ).forEach { media ->
            addUniqueMedia(result, media)
          }
        } catch (cancelled: CancellationException) {
          throw cancelled
        } catch (error: Exception) {
          Log.w(TAG, "Skipping failed media bucket", error)
        }
      }
      result.values.toList()
    }

  private fun addUniqueMedia(
    result: MutableMap<String, Video>,
    media: Video,
  ) {
    // A granted document and its MediaStore row are the same file; key both by real path.
    val key =
      if (BuildConfig.SCOPED_STORAGE_ONLY && ScopedHiddenFolderScanner.isScopedFolder(media.path)) {
        ScopedHiddenFolderScanner.localPathOf(media.uri)?.let(::mediaPathKey)
          ?: ScopedHiddenFolderScanner.documentKey(media.uri)
      } else {
        mediaPathKey(media.path) ?: media.path
      }
    val existing = result[key]
    if (existing == null || shouldReplaceMedia(existing, media)) result[key] = media
  }

  private fun shouldReplaceMedia(
    existing: Video,
    candidate: Video,
  ): Boolean {
    val extensionIsAudio = FileTypeUtils.isAudioFile(File(candidate.path))
    val existingClassificationIsCorrect = existing.isAudio == extensionIsAudio
    val candidateClassificationIsCorrect = candidate.isAudio == extensionIsAudio
    if (existingClassificationIsCorrect != candidateClassificationIsCorrect) {
      return candidateClassificationIsCorrect
    }
    if ((existing.duration > 0L) != (candidate.duration > 0L)) return candidate.duration > 0L
    if ((existing.size > 0L) != (candidate.size > 0L)) return candidate.size > 0L
    return candidate.dateModified > existing.dateModified
  }

  /**
   * Creates Video objects from a list of files
   */
  suspend fun getVideosFromFiles(
    context: Context,
    files: List<File>,
  ): List<Video> =
    withContext(Dispatchers.IO) {
      files.mapNotNull { file ->
        try {
          val folderPath = file.parent ?: ""
          val folderName = file.parentFile?.name ?: ""
          createVideoFromFile(context, file, folderPath, folderName)
        } catch (e: Exception) {
          Log.w(TAG, "Error creating video from file: ${file.absolutePath}", e)
          null
        }
      }
    }

  /**
   * Creates a Video object from a file with full metadata extraction
   */
  private suspend fun createVideoFromFile(
    context: Context,
    file: File,
    bucketId: String,
    bucketDisplayName: String,
  ): Video {
    val path = file.absolutePath
    val displayName = file.name
    val title = file.nameWithoutExtension
    val dateModified = file.lastModified() / 1000

    val extension = file.extension.lowercase()
    val mimeType = FileTypeUtils.getMimeTypeFromExtension(extension)
    val uri = Uri.fromFile(file)

    // Extract metadata directly (no cache)
    var size = file.length()
    var duration = 0L
    var width = 0
    var height = 0
    var fps = 0f
    var hasEmbeddedSubtitles = false
    var subtitleCodec = ""

    // Extract metadata using MediaInfo
    MediaInfoOps.extractBasicMetadata(context, uri, displayName).onSuccess { metadata ->
      if (metadata.sizeBytes > 0) size = metadata.sizeBytes
      duration = metadata.durationMs
      width = metadata.width
      height = metadata.height
      fps = metadata.fps
      hasEmbeddedSubtitles = metadata.hasEmbeddedSubtitles
      subtitleCodec = metadata.subtitleCodec
    }

    return Video(
      id = path.hashCode().toLong(),
      title = title,
      displayName = displayName,
      path = path,
      uri = uri,
      duration = duration,
      durationFormatted = VideoScanUtils.formatDuration(duration),
      size = size,
      sizeFormatted = VideoScanUtils.formatFileSize(size),
      dateModified = dateModified,
      dateAdded = dateModified,
      mimeType = mimeType,
      bucketId = bucketId,
      bucketDisplayName = bucketDisplayName,
      width = width,
      height = height,
      fps = fps,
      resolution = VideoScanUtils.formatResolutionWithFps(width, height, fps),
      hasEmbeddedSubtitles = hasEmbeddedSubtitles,
      subtitleCodec = subtitleCodec,
    )
  }

  suspend fun getAllVideos(
    context: Context,
    includeAudioOverride: Boolean? = null,
    deferFileMetadata: Boolean = false,
  ): List<Video> =
    withContext(Dispatchers.IO) {
      val scopedMedia = hashMapOf<String, List<Video>>()
      val grantOnlyMedia = mutableListOf<Video>()
      val folders =
        getAllVideoFolders(
          context,
          includeAudioOverride = includeAudioOverride,
          scope = HiddenScanScope.LIBRARY,
          onScopedFolderMedia = { bucketId, media -> scopedMedia[bucketId] = media },
          onGrantOnlyMedia = { media -> grantOnlyMedia += media },
        )
      val (scoped, local) = folders.map { it.bucketId }.partition(ScopedHiddenFolderScanner::isScopedFolder)
      val localVideos =
        VideoScanUtils.getVideosInFolders(
          context,
          local,
          currentScanOptions(includeAudioOverride, HiddenScanScope.LIBRARY),
          deferFileMetadata = deferFileMetadata,
        )
      val result = linkedMapOf<String, Video>()
      localVideos.forEach { addUniqueMedia(result, it) }
      for (bucketId in scoped) {
        scopedMedia[bucketId].orEmpty().forEach { addUniqueMedia(result, it) }
      }
      grantOnlyMedia.forEach { addUniqueMedia(result, it) }
      result.values.toList()
    }

  // =============================================================================
  // FILE SYSTEM BROWSING (Tree View)
  // =============================================================================

  /**
   * Parses a path into breadcrumb components
   */
  fun getPathComponents(path: String): List<PathComponent> {
    if (path.isBlank()) return emptyList()

    val components = mutableListOf<PathComponent>()
    val normalizedPath = path.trimEnd('/')
    val parts = normalizedPath.split("/").filter { it.isNotEmpty() }

    components.add(PathComponent("Root", "/"))

    var currentPath = ""
    for (part in parts) {
      currentPath += "/$part"
      components.add(PathComponent(leafStorageName(currentPath), currentPath))
    }

    return components
  }

  /**
   * Scans a directory and returns its contents (folders and video files)
   * OPTIMIZED: Uses UnifiedMediaScanner for fast, consistent results
   * @param showAllFileTypes If true, shows all files. If false, shows only videos.
   * @param useFastCount If true, uses fast shallow counting (immediate children only). If false, uses deep recursive counting.
   */
  suspend fun scanDirectory(
    context: Context,
    path: String,
    showAllFileTypes: Boolean = false,
    useFastCount: Boolean = false,
    forceFileSystemCheck: Boolean = false,
    deferFileMetadata: Boolean = false,
  ): Result<List<FileSystemItem>> =
    withContext(Dispatchers.IO) {
      try {
        val scanOptions = currentScanOptions(scope = HiddenScanScope.TREE)
        val scopedFolders = scopedTreeFolders(context, forceRefresh = forceFileSystemCheck)
        val extraFolders = scopedFolders?.extraFolders.orEmpty()
        val directory = File(path)
        val isDirectory = directory.isDirectory
        val (showNewLabels, thresholdDays, playedMediaTitles, newLabelOverrides) = getTreeViewNewBadgeParams()
        val indexedDirectory =
          if (BuildConfig.SCOPED_STORAGE_ONLY && !isDirectory) {
            TreeViewScanner.getFolderDataRecursive(
              context = context,
              folderPath = path,
              options = scanOptions,
              forceFileSystemCheck = forceFileSystemCheck,
              playedMediaTitles = playedMediaTitles,
              showNewLabels = showNewLabels,
              thresholdDays = thresholdDays,
              newLabelOverrides = newLabelOverrides,
              extraFolders = extraFolders,
            )
          } else {
            null
          }

        // Validation checks
        if (!isDirectory && !directory.exists() && indexedDirectory == null) {
          return@withContext Result.failure(Exception("Directory does not exist: $path"))
        }

        if (!BuildConfig.SCOPED_STORAGE_ONLY && !directory.canRead()) {
          return@withContext Result.failure(Exception("Cannot read directory: $path"))
        }

        if (!isDirectory && indexedDirectory == null) {
          return@withContext Result.failure(Exception("Path is not a directory: $path"))
        }

        val items = mutableListOf<FileSystemItem>()

        // Get folders using TreeViewScanner (instant from cache)
        val folders =
          TreeViewScanner.getFoldersInDirectory(
            context = context,
            parentPath = path,
            options = scanOptions,
            forceFileSystemCheck = forceFileSystemCheck && indexedDirectory == null,
            playedMediaTitles = playedMediaTitles,
            showNewLabels = showNewLabels,
            thresholdDays = thresholdDays,
            maxAutoFlattenLevels = browserPreferences.treeFlattenDepth.get().maxLevels,
            newLabelOverrides = newLabelOverrides,
            extraFolders = extraFolders,
          )
        val rootKeys = storageRootKeys(context)
        val hiddenMemo = hashMapOf<String, Boolean>()

        fun isHiddenFolder(folderPath: String): Boolean =
          if (BuildConfig.SCOPED_STORAGE_ONLY) {
            // Scoped storage cannot see .nomedia files; a granted hidden folder marks its subtree.
            scopedFolders?.isHidden(folderPath) == true
          } else {
            isHiddenStoragePath(folderPath, scanOptions.normalizedHiddenFolderMarkerNames, rootKeys, hiddenMemo)
          }
        folders.forEach { folderData ->
          items.add(
            FileSystemItem.Folder(
              name = folderData.name,
              path = folderData.path,
              lastModified = File(folderData.path).lastModified(),
              videoCount = folderData.videoCount,
              totalSize = folderData.totalSize,
              totalDuration = folderData.totalDuration,
              hasSubfolders = folderData.hasSubfolders,
              newCount = folderData.newCount,
              isHidden = isHiddenFolder(folderData.path),
            ),
          )
        }

        // Get videos in current directory
        val videos =
          VideoScanUtils.getVideosInFolder(
            context,
            path,
            scanOptions,
            forceFileSystemCheck,
            deferFileMetadata,
          )
        // MediaStore has nothing for a granted hidden folder; its items come through its grant. A
        // folder MediaStore lists can still hold files only its grant shows.
        val pathKey = storagePathKey(path)
        val listed = videos.mapTo(hashSetOf()) { it.displayName.lowercase(Locale.ROOT) }
        val grantedVideos =
          (
            scopedFolders?.byPath?.get(pathKey)?.let { scoped ->
              getVideosInFolder(context, scoped.folder.bucketId, scope = HiddenScanScope.TREE)
            } ?: pathKey?.let { key -> scopedFolders?.grantOnly?.get(key)?.media }
          ).orEmpty()
            .filterNot { it.displayName.lowercase(Locale.ROOT) in listed }
        (videos + grantedVideos).forEach { video ->
          items.add(
            FileSystemItem.VideoFile(
              name = video.displayName,
              path = video.path,
              lastModified =
                if (video.path.startsWith(
                    "content://",
                  )
                ) {
                  video.dateModified * 1000L
                } else {
                  File(video.path).lastModified()
                },
              video = video,
            ),
          )
        }

        Result.success(items)
      } catch (error: kotlinx.coroutines.CancellationException) {
        throw error
      } catch (e: SecurityException) {
        Log.e(TAG, "Security exception scanning directory: $path", e)
        Result.failure(Exception("Permission denied: ${e.message}"))
      } catch (e: Exception) {
        Log.e(TAG, "Error scanning directory: $path", e)
        Result.failure(e)
      }
    }

  /**
   * Gets all storage volume roots with recursive video counts
   */
  suspend fun getStorageRoots(
    context: Context,
    forceFileSystemCheck: Boolean = false,
  ): List<FileSystemItem.Folder> =
    withContext(Dispatchers.IO) {
      val roots = mutableListOf<FileSystemItem.Folder>()

      try {
        val (showNewLabels, thresholdDays, playedMediaTitles, newLabelOverrides) = getTreeViewNewBadgeParams()
        val extraFolders = scopedTreeFolders(context, forceRefresh = forceFileSystemCheck)?.extraFolders.orEmpty()
        // Every root is read from the same tree, so one forced rebuild serves them all.
        var forceRebuild = forceFileSystemCheck

        // Primary storage (internal)
        val primaryStorage = Environment.getExternalStorageDirectory()
        if (BuildConfig.SCOPED_STORAGE_ONLY || (primaryStorage.exists() && primaryStorage.canRead())) {
          val primaryPath = primaryStorage.absolutePath

          // Get recursive count for this storage root
          val folderData =
            TreeViewScanner.getFolderDataRecursive(
              context,
              primaryPath,
              currentScanOptions(scope = HiddenScanScope.TREE),
              forceRebuild,
              playedMediaTitles,
              showNewLabels,
              thresholdDays,
              newLabelOverrides,
              extraFolders,
            )
          forceRebuild = false

          roots.add(
            FileSystemItem.Folder(
              name = INTERNAL_STORAGE_LABEL,
              path = primaryPath,
              lastModified = primaryStorage.lastModified(),
              videoCount = folderData?.videoCount ?: 0,
              totalSize = folderData?.totalSize ?: 0L,
              totalDuration = folderData?.totalDuration ?: 0L,
              hasSubfolders = true,
              newCount = folderData?.newCount ?: 0,
            ),
          )
        }

        // External volumes (SD cards, USB OTG)
        val externalVolumes = StorageVolumeUtils.getExternalStorageVolumes(context)
        for (volume in externalVolumes) {
          val volumePath = StorageVolumeUtils.getVolumePath(volume)
          if (volumePath != null) {
            val volumeDir = File(volumePath)
            if (BuildConfig.SCOPED_STORAGE_ONLY || (volumeDir.exists() && volumeDir.canRead())) {
              val volumeName = volume.getDescription(context)

              // Get recursive count for this storage root
              val folderData =
                TreeViewScanner.getFolderDataRecursive(
                  context,
                  volumePath,
                  currentScanOptions(scope = HiddenScanScope.TREE),
                  forceRebuild,
                  playedMediaTitles,
                  showNewLabels,
                  thresholdDays,
                  newLabelOverrides,
                  extraFolders,
                )
              forceRebuild = false

              roots.add(
                FileSystemItem.Folder(
                  name = volumeName,
                  path = volumeDir.absolutePath,
                  lastModified = volumeDir.lastModified(),
                  videoCount = folderData?.videoCount ?: 0,
                  totalSize = folderData?.totalSize ?: 0L,
                  totalDuration = folderData?.totalDuration ?: 0L,
                  hasSubfolders = true,
                  newCount = folderData?.newCount ?: 0,
                ),
              )
            }
          }
        }
      } catch (e: Exception) {
        Log.e(TAG, "Error getting storage roots", e)
      }

      roots
    }
}
