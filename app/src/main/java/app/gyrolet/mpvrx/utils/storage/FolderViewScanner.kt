/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.utils.storage

import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import app.gyrolet.mpvrx.database.dao.DirectoryScanDao
import app.gyrolet.mpvrx.database.entities.DirectoryScanEntity
import app.gyrolet.mpvrx.domain.media.model.VideoFolder
import app.gyrolet.mpvrx.utils.logging.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.PriorityQueue
import java.util.concurrent.atomic.AtomicLong

/**
 * Folder View Scanner - Optimized for folder list view
 *
 * Only shows folders with immediate video children (not recursive)
 * Fast scanning using MediaStore + filesystem fallback
 */
object FolderViewScanner {
  private const val TAG = "FolderViewScanner"

  private data class FolderCache(
    val folders: List<VideoFolder>,
    val createdAt: Long,
    val optionsKey: String,
    val revision: Long,
  )

  // MediaStore is already invalidated by library events; keep it warm between screen visits.
  @Volatile
  private var folderCache: FolderCache? = null
  private val cacheRevision = AtomicLong()
  private const val CACHE_TTL_MS = 5 * 60_000L

  /**
   * Clear cache (call when media library changes)
   */
  fun clearCache() {
    cacheRevision.incrementAndGet()
    folderCache = null
  }

  /**
   * Folder metadata
   */
  data class FolderData(
    val path: String,
    val name: String,
    val videoCount: Int,
    val totalSize: Long,
    val totalDuration: Long,
    val lastModified: Long,
    val hasSubfolders: Boolean = false,
  )

  /**
   * Helper data class for video info during scanning
   */
  private data class VideoInfo(
    val size: Long,
    val duration: Long,
    val dateModified: Long,
  )

  private data class FolderAggregate(
    var path: String,
    val videos: MutableList<VideoInfo> = mutableListOf(),
  )

  private data class DirectoryWork(
    val file: File,
    val rootPath: String,
    val isNoMediaRoot: Boolean,
    val lastScanned: Long,
  ) {
    val key = scanEntryKey(file.absolutePath)
    val depth = key.removePrefix(scanEntryKey(rootPath)).count { it == '/' }
  }

  private data class IndexedDirectorySnapshot(
    val entity: DirectoryScanEntity,
    val subdirectories: List<File>,
    val contentChanged: Boolean,
  )

  private data class IndexedMediaFile(
    val file: File,
    val isAudio: Boolean,
    val stat: FileEntryStat,
  )

  /**
   * Get all video folders for folder list view
   * Only shows folders with immediate video children (not recursive)
   */
  suspend fun getAllVideoFolders(
    context: Context,
    options: MediaScanOptions = MediaScanOptions(),
    forceFileSystemCheck: Boolean = false,
  ): List<VideoFolder> =
    withContext(Dispatchers.IO) {
      val now = System.currentTimeMillis()
      val revision = cacheRevision.get()

      // Return cached data if still valid
      folderCache?.let { cached ->
        if (!forceFileSystemCheck &&
          cached.revision == revision &&
          now - cached.createdAt < CACHE_TTL_MS &&
          cached.optionsKey == options.cacheKey
        ) {
          return@withContext cached.folders
        }
      }

      // Build fresh data
      val allFolders = mutableMapOf<String, FolderData>()
      val noMediaPathFilter = NoMediaPathFilter(options)
      val unindexedVideos = UnindexedVideoDiscovery.videos(options)
      // Media this pass already decided on. MediaStore rows are recorded before any filter, so
      // neither the unindexed merge nor a forced walk adds back a file MediaStore holds.
      val countedKeys = if (unindexedVideos.isEmpty() && !forceFileSystemCheck) null else hashSetOf<String>()
      val keyResolver = MediaPathKeyResolver()

      // Step 1: Scan MediaStore (fast, covers most cases)
      scanMediaStoreImmediateChildren(context, allFolders, noMediaPathFilter, options, countedKeys, keyResolver)
      if (options.includeAudio) {
        scanAudioMediaStoreImmediateChildren(context, allFolders, noMediaPathFilter, options, countedKeys, keyResolver)
      }
      // Merge only files absent from this exact MediaStore read. A scanner callback can arrive
      // between discovery and this query; adding an already indexed file would double its count.
      for (video in unindexedVideos) {
        if (!options.includesVideo(video)) continue
        val videoKey = keyResolver.key(video.path) ?: continue
        if (countedKeys?.add(videoKey) == false) continue
        val key = storagePathKey(video.bucketId) ?: continue
        val existing = allFolders[key]
        allFolders[key] =
          FolderData(
            path = existing?.path ?: video.bucketId,
            name = existing?.name ?: video.bucketDisplayName,
            videoCount = (existing?.videoCount ?: 0) + 1,
            totalSize = (existing?.totalSize ?: 0L) + video.size,
            totalDuration = existing?.totalDuration ?: 0L,
            lastModified = maxOf(existing?.lastModified ?: 0L, video.dateModified),
            hasSubfolders = existing?.hasSubfolders ?: false,
          )
      }
      // MediaStore already covers indexed primary/removable media. Recursively walking every
      // filesystem root on each normal refresh defeats the cache and can block for minutes.
      // Keep the filesystem fallback for an empty/unindexed library and explicit forced checks;
      // hidden .nomedia folders are discovered through their separate incremental index.
      if (forceFileSystemCheck || allFolders.isEmpty()) {
        scanFileSystemRoots(
          context,
          allFolders,
          options,
          noMediaPathFilter,
          forceFileSystemCheck,
          countedKeys,
          keyResolver,
        )
      } else {
        // Keep unindexed USB/SD videos discoverable without rescanning the entire
        // primary storage whenever the normal MediaStore-backed library is refreshed.
        scanUnindexedExternalVolumes(context, allFolders, options, noMediaPathFilter)
      }

      // Convert to VideoFolder list
      val result =
        allFolders.values
          .map { data ->
            VideoFolder(
              bucketId = data.path,
              name = data.name,
              path = data.path,
              videoCount = data.videoCount,
              totalSize = data.totalSize,
              totalDuration = data.totalDuration,
              lastModified = data.lastModified,
            )
          }.sortedBy { it.name.lowercase(Locale.getDefault()) }

      // Update cache
      folderCache = FolderCache(result, now, options.cacheKey, revision)

      result
    }

  suspend fun getIndexedNoMediaFolders(
    options: MediaScanOptions,
    dao: DirectoryScanDao,
  ): List<VideoFolder> =
    withContext(Dispatchers.IO) {
      if (!options.scanHiddenFolders) return@withContext emptyList()
      dao
        .getMediaFolders(options.cacheKey)
        .mapNotNull(::toVideoFolder)
        .sortedBy { it.name.lowercase(Locale.getDefault()) }
    }

  /**
   * Scans only hidden MediaStore gaps. Cached folders are available separately and this flow
   * emits small batches as filesystem results become available.
   */
  fun scanNoMediaFoldersIncrementally(
    context: Context,
    options: MediaScanOptions,
    dao: DirectoryScanDao,
    forceDiscovery: Boolean = false,
  ): Flow<List<VideoFolder>> =
    flow {
      if (!options.scanHiddenFolders) return@flow

      val scanKey = options.cacheKey
      val cached =
        dao
          .getEntries(scanKey)
          .associateByTo(mutableMapOf()) { scanEntryKey(it.path) }
      val knownRoots = dao.getNoMediaRoots(scanKey).map(::File)
      val roots = linkedMapOf<String, File>()
      val checkedRoots = hashMapOf<String, Boolean>()

      fun isReadableHiddenRoot(root: File): Boolean =
        checkedRoots.getOrPut(scanEntryKey(root.absolutePath)) {
          root.isDirectory && root.canRead() && isHiddenMediaRoot(root, options)
        }

      knownRoots.forEach { root ->
        val rootPath = normalizeStoragePath(root.absolutePath) ?: root.absolutePath
        if (isReadableHiddenRoot(root)) {
          roots[scanEntryKey(rootPath)] = root
        } else {
          dao.deleteRoot(scanKey, rootPath)
          removeCachedRoot(cached, rootPath)
        }
      }

      discoverNoMediaRootsIncrementally(
        context = context,
        options = options,
        dao = dao,
        forceDiscovery = forceDiscovery,
        isReadableHiddenRoot = ::isReadableHiddenRoot,
      ).forEach { root ->
        roots[scanEntryKey(root.absolutePath)] = root
      }

      val staleBefore = System.currentTimeMillis() - HIDDEN_DIRECTORY_RESCAN_INTERVAL_MS
      val cachedByRoot = cached.values.groupBy { scanEntryKey(it.rootPath) }
      for ((rootKey, root) in roots) {
        currentCoroutineContext().ensureActive()
        val rootPath = normalizeStoragePath(root.absolutePath) ?: continue
        val queue = newDirectoryQueue()
        val queued = hashSetOf<String>()
        val indexUpdates = linkedMapOf<String, DirectoryScanEntity>()
        val cachedEntries = cachedByRoot[rootKey].orEmpty()
        val childrenByParent = indexChildrenByParent(cachedEntries)

        fun enqueue(work: DirectoryWork) {
          if (queued.add(work.key)) queue += work
        }

        fun enqueueNewDirectory(
          directory: File,
          isNoMediaRoot: Boolean,
        ) {
          val path = normalizeStoragePath(directory.absolutePath) ?: return
          val key = scanEntryKey(path)
          if (key !in cached) {
            pendingDirectoryEntry(scanKey, path, rootPath, isNoMediaRoot).also { entry ->
              cached[key] = entry
              indexUpdates[key] = entry
            }
          }
          val entry = cached[key] ?: return
          enqueue(DirectoryWork(directory, rootPath, isNoMediaRoot, entry.lastScanned))
        }

        cachedEntries.forEach { entry ->
          currentCoroutineContext().ensureActive()
          val directory = File(entry.path)
          if (forceDiscovery || entry.needsDirectoryCheck(directory, staleBefore)) {
            enqueue(
              DirectoryWork(
                file = directory,
                rootPath = rootPath,
                isNoMediaRoot = scanEntryKey(entry.path) == rootKey,
                lastScanned = entry.lastScanned,
              ),
            )
          }
        }

        val existingRoot = cached[rootKey]
        if (existingRoot == null) {
          enqueueNewDirectory(root, isNoMediaRoot = true)
        } else if (!existingRoot.isNoMediaRoot || scanEntryKey(existingRoot.rootPath) != rootKey) {
          existingRoot
            .copy(
              rootPath = rootPath,
              isNoMediaRoot = true,
              lastScanned = 0L,
            ).also { promoted ->
              cached[rootKey] = promoted
              indexUpdates[rootKey] = promoted
              enqueue(DirectoryWork(root, rootPath, isNoMediaRoot = true, lastScanned = 0L))
            }
        }

        val folderUpdates = mutableListOf<VideoFolder>()
        val invalidRootKeys = hashSetOf<String>()
        var processed = 0
        try {
          while (queue.isNotEmpty() && processed < MAX_INDEXED_DIRECTORIES_PER_ROOT) {
            currentCoroutineContext().ensureActive()
            val work = queue.remove()
            val workRootKey = scanEntryKey(work.rootPath)
            if (workRootKey in invalidRootKeys) continue
            val directory = work.file
            val path = normalizeStoragePath(directory.absolutePath) ?: continue
            val pathKey = work.key
            processed++

            if (!directory.isDirectory || !directory.canRead()) {
              deleteIndexedSubtree(dao, scanKey, path, cached, indexUpdates)
              continue
            }

            val files = runCatching { directory.listFiles()?.toList() }.getOrNull() ?: continue
            if (work.isNoMediaRoot && !isHiddenMediaRoot(directory, options, files)) {
              invalidRootKeys += workRootKey
              dao.deleteRoot(scanKey, work.rootPath)
              removeCachedRoot(cached, work.rootPath)
              removeCachedRoot(indexUpdates, work.rootPath)
              continue
            }
            val snapshot =
              inspectIndexedDirectory(
                directory = directory,
                files = files,
                rootPath = rootPath,
                scanKey = scanKey,
                options = options,
                previous = cached[pathKey],
                isNoMediaRoot = work.isNoMediaRoot,
              )
            cached[pathKey] = snapshot.entity
            indexUpdates[pathKey] = snapshot.entity

            val currentChildKeys =
              snapshot.subdirectories.mapTo(
                hashSetOf(),
              ) { child -> scanEntryKey(child.absolutePath) }
            childrenByParent[pathKey]
              .orEmpty()
              .filterNot(currentChildKeys::contains)
              .forEach { missingChildKey ->
                val missingPath = cached[missingChildKey]?.path ?: return@forEach
                deleteIndexedSubtree(dao, scanKey, missingPath, cached, indexUpdates)
              }
            childrenByParent[pathKey] = currentChildKeys

            if (snapshot.contentChanged) {
              toVideoFolder(snapshot.entity)?.let(folderUpdates::add)
              if (folderUpdates.size >= EMIT_BATCH_SIZE) {
                emit(folderUpdates.toList())
                folderUpdates.clear()
              }
            }

            snapshot.subdirectories.forEach { child ->
              val childKey = scanEntryKey(child.absolutePath)
              if (childKey !in cached) {
                enqueueNewDirectory(child, isNoMediaRoot = false)
                childrenByParent.getOrPut(pathKey, ::hashSetOf) += childKey
              }
            }

            if (indexUpdates.size >= INDEX_WRITE_BATCH_SIZE) {
              flushIndexUpdates(dao, indexUpdates)
            }
          }
        } finally {
          flushIndexUpdates(dao, indexUpdates)
        }

        if (folderUpdates.isNotEmpty()) emit(folderUpdates.toList())

        if (queue.isNotEmpty()) {
          Log.d(TAG, "Paused hidden-folder indexing with ${queue.size} directories queued: $rootPath")
        }
      }
    }

  private suspend fun inspectIndexedDirectory(
    directory: File,
    files: List<File>,
    rootPath: String,
    scanKey: String,
    options: MediaScanOptions,
    previous: DirectoryScanEntity?,
    isNoMediaRoot: Boolean,
  ): IndexedDirectorySnapshot {
    val path = normalizeStoragePath(directory.absolutePath) ?: directory.absolutePath
    val subdirectories = mutableListOf<File>()
    val media = mutableListOf<IndexedMediaFile>()
    var xor = 0L
    var sum = 0L
    for (file in files) {
      currentCoroutineContext().ensureActive()
      val isAudio = options.includeAudio && FileTypeUtils.isAudioFile(file)
      val supported = isAudio || FileTypeUtils.isVideoFile(file)
      val stat = if (supported) readFileEntryStat(file) else null
      if ((stat?.isDirectory ?: (!supported && file.isDirectory)) && shouldVisitDuringNoMediaScan(file, options)) {
        subdirectories += file
      }

      var entryHash = 31 * 17L + file.name.hashCode()
      if (stat?.isFile == true) {
        entryHash = 31 * entryHash + stat.size
        entryHash = 31 * entryHash + stat.lastModifiedMs
        if (options.includesPath(path, isAudio) &&
          (options.includeDotFolders || !file.name.startsWith('.')) &&
          options.includesSize(stat.size)
        ) {
          media += IndexedMediaFile(file, isAudio, stat)
        }
      }
      val mixed = mixFingerprint(entryHash)
      xor = xor xor mixed
      sum += mixed
    }
    val fingerprint =
      buildString {
        append(directoryTimestamp(directory))
        append(':')
        append(files.size.toString(16))
        append(':')
        append(java.lang.Long.toUnsignedString(xor, 16))
        append(':')
        append(java.lang.Long.toUnsignedString(sum, 16))
      }
    val unchangedEntity = previous?.takeIf { it.fingerprint == fingerprint }
    val contentChanged = unchangedEntity == null

    val entity =
      if (unchangedEntity != null) {
        unchangedEntity.copy(
          rootPath = rootPath,
          isNoMediaRoot = isNoMediaRoot,
          hasSubfolders = subdirectories.isNotEmpty(),
          lastScanned = System.currentTimeMillis(),
        )
      } else {
        var count = 0
        var size = 0L
        var duration = 0L
        var modified = 0L
        // Durations are read only when a minimum length has to be checked. Otherwise they are
        // filled in afterwards, in the background, the same way Play Store folders get them.
        for ((file, isAudio, stat) in media) {
          currentCoroutineContext().ensureActive()
          val mediaDuration = if (options.filtersDuration(isAudio)) FileTypeUtils.getDurationMs(file) else 0L
          if (!options.includesMedia(stat.size, mediaDuration, isAudio)) continue
          count++
          size += stat.size
          duration += mediaDuration
          modified = maxOf(modified, stat.lastModifiedMs / 1000)
        }
        DirectoryScanEntity(
          scanKey = scanKey,
          path = path,
          rootPath = rootPath,
          fingerprint = fingerprint,
          isNoMediaRoot = isNoMediaRoot,
          videoCount = count,
          totalSize = size,
          totalDuration = duration,
          lastModified = modified,
          hasSubfolders = subdirectories.isNotEmpty(),
          lastScanned = System.currentTimeMillis(),
        )
      }

    return IndexedDirectorySnapshot(entity, subdirectories, contentChanged)
  }

  private suspend fun discoverNoMediaRootsIncrementally(
    context: Context,
    options: MediaScanOptions,
    dao: DirectoryScanDao,
    forceDiscovery: Boolean,
    isReadableHiddenRoot: (File) -> Boolean,
  ): List<File> {
    val discoveryScanKey = options.rootDiscoveryCacheKey
    if (forceDiscovery) dao.deleteScan(discoveryScanKey)

    val cached =
      dao
        .getEntries(discoveryScanKey)
        .associateByTo(mutableMapOf()) { scanEntryKey(it.path) }
    val primary = Environment.getExternalStorageDirectory()
    val searchRoots = linkedSetOf(primary)
    searchRoots += getPrimaryStorageSupplementalScanRoots(primary)
    StorageVolumeUtils.getExternalStorageVolumes(context).mapNotNullTo(searchRoots) { volume ->
      StorageVolumeUtils.getVolumePath(volume)?.let(::File)
    }

    val queue = newDirectoryQueue()
    val queued = hashSetOf<String>()
    val indexUpdates = linkedMapOf<String, DirectoryScanEntity>()
    val staleBefore = System.currentTimeMillis() - ROOT_DISCOVERY_RESCAN_INTERVAL_MS
    val found = linkedMapOf<String, File>()

    cached.values
      .asSequence()
      .filter(DirectoryScanEntity::isNoMediaRoot)
      .map { entry -> File(entry.path) }
      .filter(isReadableHiddenRoot)
      .forEach { root -> found[scanEntryKey(root.absolutePath)] = root }

    fun enqueue(work: DirectoryWork) {
      if (queued.add(work.key)) queue += work
    }

    fun enqueueNewDirectory(
      directory: File,
      rootPath: String,
    ) {
      val path = normalizeStoragePath(directory.absolutePath) ?: return
      val key = scanEntryKey(path)
      if (key !in cached) {
        pendingDirectoryEntry(discoveryScanKey, path, rootPath, isNoMediaRoot = false).also { entry ->
          cached[key] = entry
          indexUpdates[key] = entry
        }
      }
      val entry = cached[key] ?: return
      enqueue(DirectoryWork(directory, rootPath, isNoMediaRoot = false, entry.lastScanned))
    }

    cached.values.forEach { entry ->
      currentCoroutineContext().ensureActive()
      val directory = File(entry.path)
      if (entry.needsDirectoryCheck(directory, staleBefore)) {
        enqueue(DirectoryWork(directory, entry.rootPath, isNoMediaRoot = false, entry.lastScanned))
      }
    }
    searchRoots.forEach { root ->
      val rootPath = normalizeStoragePath(root.absolutePath) ?: return@forEach
      if (scanEntryKey(rootPath) !in cached) enqueueNewDirectory(root, rootPath)
    }

    var processed = 0
    try {
      while (queue.isNotEmpty() && processed < MAX_DISCOVERY_DIRECTORIES) {
        currentCoroutineContext().ensureActive()
        val work = queue.remove()
        val directory = work.file
        val path = normalizeStoragePath(directory.absolutePath) ?: continue
        val pathKey = work.key
        processed++

        if (!directory.isDirectory || !directory.canRead()) {
          deleteIndexedSubtree(dao, discoveryScanKey, path, cached, indexUpdates)
          continue
        }

        val files = runCatching { directory.listFiles()?.toList() }.getOrNull() ?: continue
        val isHiddenRoot = isHiddenMediaRoot(directory, options, files)
        DirectoryScanEntity(
          scanKey = discoveryScanKey,
          path = path,
          rootPath = work.rootPath,
          fingerprint = directoryTimestamp(directory),
          isNoMediaRoot = isHiddenRoot,
          videoCount = 0,
          totalSize = 0L,
          totalDuration = 0L,
          lastModified = 0L,
          hasSubfolders = false,
          lastScanned = System.currentTimeMillis(),
        ).also { entry ->
          cached[pathKey] = entry
          indexUpdates[pathKey] = entry
        }

        if (isHiddenRoot) {
          found[pathKey] = directory
        } else {
          files
            .asSequence()
            .filter { file -> file.isDirectory && shouldVisitDuringNoMediaScan(file, options) }
            .forEach { child ->
              if (scanEntryKey(child.absolutePath) !in cached) {
                enqueueNewDirectory(child, work.rootPath)
              }
            }
        }

        if (indexUpdates.size >= INDEX_WRITE_BATCH_SIZE) {
          flushIndexUpdates(dao, indexUpdates)
        }
      }
    } finally {
      flushIndexUpdates(dao, indexUpdates)
    }

    if (queue.isNotEmpty()) {
      Log.d(TAG, "Paused hidden-folder discovery with ${queue.size} directories queued")
    }
    return found.values.toList()
  }

  /** Adds, deletes and renames can change the directory without moving MediaStore's generation. */
  private fun DirectoryScanEntity.needsDirectoryCheck(
    directory: File,
    staleBefore: Long,
  ): Boolean = lastScanned <= staleBefore || fingerprint.substringBefore(':') != directoryTimestamp(directory)

  private fun directoryTimestamp(directory: File): String =
    java.lang.Long.toUnsignedString(directory.lastModified(), 16)

  private fun pendingDirectoryEntry(
    scanKey: String,
    path: String,
    rootPath: String,
    isNoMediaRoot: Boolean,
  ): DirectoryScanEntity =
    DirectoryScanEntity(
      scanKey = scanKey,
      path = path,
      rootPath = rootPath,
      fingerprint = "",
      isNoMediaRoot = isNoMediaRoot,
      videoCount = 0,
      totalSize = 0L,
      totalDuration = 0L,
      lastModified = 0L,
      hasSubfolders = false,
      lastScanned = 0L,
    )

  private fun newDirectoryQueue(): PriorityQueue<DirectoryWork> =
    PriorityQueue(
      compareBy<DirectoryWork> { work -> work.lastScanned }
        .thenBy { work -> work.depth }
        .thenBy { work -> work.key },
    )

  private fun indexChildrenByParent(entries: List<DirectoryScanEntity>): MutableMap<String, MutableSet<String>> {
    val result = mutableMapOf<String, MutableSet<String>>()
    entries.forEach { entry ->
      val parent = parentStoragePath(entry.path) ?: return@forEach
      result.getOrPut(scanEntryKey(parent), ::hashSetOf) += scanEntryKey(entry.path)
    }
    return result
  }

  private suspend fun deleteIndexedSubtree(
    dao: DirectoryScanDao,
    scanKey: String,
    path: String,
    cached: MutableMap<String, DirectoryScanEntity>,
    pendingUpdates: MutableMap<String, DirectoryScanEntity>,
  ) {
    dao.deleteSubtree(scanKey, path, "$path/")
    val key = scanEntryKey(path)
    cached.keys.removeAll { candidate -> candidate == key || candidate.startsWith("$key/") }
    pendingUpdates.keys.removeAll { candidate -> candidate == key || candidate.startsWith("$key/") }
  }

  private suspend fun flushIndexUpdates(
    dao: DirectoryScanDao,
    pendingUpdates: MutableMap<String, DirectoryScanEntity>,
  ) {
    if (pendingUpdates.isEmpty()) return
    val updates = pendingUpdates.values.toList()
    withContext(NonCancellable) { dao.upsert(updates) }
    pendingUpdates.clear()
  }

  private fun removeCachedRoot(
    cached: MutableMap<String, DirectoryScanEntity>,
    rootPath: String,
  ) {
    val rootKey = scanEntryKey(rootPath)
    cached.entries.removeAll { (_, entry) -> scanEntryKey(entry.rootPath) == rootKey }
  }

  private fun scanEntryKey(path: String): String =
    storagePathKey(path) ?: path.replace('\\', '/').trimEnd('/').lowercase(Locale.ROOT)

  private fun shouldVisitDuringNoMediaScan(
    directory: File,
    options: MediaScanOptions,
  ): Boolean {
    val name = directory.name.lowercase(Locale.ROOT)
    return name !in NO_MEDIA_SCAN_SKIP_FOLDERS &&
      directory.canRead() &&
      !options.pathFilter.shouldExcludeDirectory(directory)
  }

  private fun isHiddenMediaRoot(
    directory: File,
    options: MediaScanOptions,
    files: List<File>? = null,
  ): Boolean {
    // A disabled marker wins even when the same directory is dot-prefixed.
    if (options.pathFilter.shouldExcludeDirectory(directory)) return false
    return (options.includeDotFolders && directory.name.startsWith(".")) ||
      (
        options.activeHiddenMarkerNames.isNotEmpty() &&
          if (files == null) {
            options.activeHiddenMarkerNames.any { File(directory, it).isFile }
          } else {
            files.any { file -> file.name in options.activeHiddenMarkerNames && file.isFile }
          }
      )
  }

  private fun mixFingerprint(value: Long): Long {
    var mixed = value
    mixed = (mixed xor (mixed ushr 30)) * -4658895280553007687L
    mixed = (mixed xor (mixed ushr 27)) * -7723592293110705685L
    return mixed xor (mixed ushr 31)
  }

  private fun toVideoFolder(entity: DirectoryScanEntity): VideoFolder? {
    if (entity.videoCount <= 0) return null
    return VideoFolder(
      bucketId = entity.path,
      name = leafStorageName(entity.path),
      path = entity.path,
      videoCount = entity.videoCount,
      totalSize = entity.totalSize,
      totalDuration = entity.totalDuration,
      lastModified = entity.lastModified,
      // The index only holds hidden roots and the folders inside them.
      isHidden = true,
    )
  }

  private const val EMIT_BATCH_SIZE = 64
  private const val INDEX_WRITE_BATCH_SIZE = 256
  private const val MAX_DISCOVERY_DIRECTORIES = 6_000
  private const val MAX_INDEXED_DIRECTORIES_PER_ROOT = 8_000
  private const val HIDDEN_DIRECTORY_RESCAN_INTERVAL_MS = 15 * 60_000L
  private const val ROOT_DISCOVERY_RESCAN_INTERVAL_MS = 30 * 60_000L
  private val NO_MEDIA_SCAN_SKIP_FOLDERS =
    setOf(
      ".thumbnails",
      "thumbnails",
      "cache",
      ".cache",
      "tmp",
      "temp",
      "lost.dir",
      "system",
      ".trash",
      "trash",
      "recycler",
    )

  /**
   * Scan MediaStore for all videos and build folder map (immediate children only)
   */
  private fun scanMediaStoreImmediateChildren(
    context: Context,
    folders: MutableMap<String, FolderData>,
    noMediaPathFilter: NoMediaPathFilter,
    options: MediaScanOptions,
    countedKeys: MutableSet<String>?,
    keyResolver: MediaPathKeyResolver,
  ) {
    val projection =
      arrayOf(
        MediaStore.Video.Media.DATA,
        MediaStore.Video.Media.SIZE,
        MediaStore.Video.Media.DURATION,
        MediaStore.Video.Media.DATE_MODIFIED,
      )

    try {
      context.contentResolver
        .query(
          MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
          projection,
          null,
          null,
          null,
        )?.use { cursor ->
          val dataColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATA)
          val sizeColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
          val durationColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
          val dateColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_MODIFIED)

          // Collect videos by folder
          val videosByFolder = mutableMapOf<String, FolderAggregate>()
          val folderResolver = MediaFolderResolver(noMediaPathFilter)
          val existenceCache = FolderListingExistenceCache()

          while (cursor.moveToNext()) {
            val videoPath = cursor.getString(dataColumn)?.takeIf { it.isNotBlank() } ?: continue
            val file = File(videoPath)

            if (!FileTypeUtils.isVideoFile(file)) continue
            if (countedKeys != null) keyResolver.key(videoPath)?.let(countedKeys::add)
            val folder = folderResolver.resolve(file.parent) ?: continue
            if (folder.excluded || !options.includesPath(folder.path)) continue
            if (!app.gyrolet.mpvrx.BuildConfig.SCOPED_STORAGE_ONLY && !existenceCache.exists(file)) continue
            if (!options.includesMedia(cursor.getLong(sizeColumn), cursor.getLong(durationColumn))) continue

            val folderPath = folder.path
            val folderKey = folder.key
            val size = cursor.getLong(sizeColumn)
            val duration = cursor.getLong(durationColumn)
            val dateModified = cursor.getLong(dateColumn)

            val aggregate =
              videosByFolder.getOrPut(folderKey) {
                FolderAggregate(path = folderPath)
              }
            if (aggregate.path != folderPath) {
              aggregate.path = choosePreferredStoragePath(aggregate.path, folderPath)
            }
            aggregate.videos.add(
              VideoInfo(size, duration, dateModified),
            )
          }

          // Build parent -> direct children index for O(1) subfolder lookups
          val parentToChildKeys = mutableMapOf<String, MutableSet<String>>()
          for ((folderKey, aggregate) in videosByFolder) {
            val parentPath = aggregate.path.substringBeforeLast('/')
            val parentKey = storagePathKey(parentPath)
            if (parentKey != null) {
              parentToChildKeys.getOrPut(parentKey) { mutableSetOf() }.add(folderKey)
            }
          }

          // Build folder data - only count immediate children videos
          for ((folderKey, aggregate) in videosByFolder) {
            val folderPath = aggregate.path
            val videos = aggregate.videos
            var totalSize = 0L
            var totalDuration = 0L
            var lastModified = 0L

            for (video in videos) {
              totalSize += video.size
              totalDuration += video.duration
              if (video.dateModified > lastModified) {
                lastModified = video.dateModified
              }
            }

            // O(1) subfolder check using pre-built index
            val hasSubfolders = parentToChildKeys[folderKey]?.isNotEmpty() == true

            folders[folderKey] =
              FolderData(
                path = folderPath,
                name = leafStorageName(folderPath),
                videoCount = videos.size,
                totalSize = totalSize,
                totalDuration = totalDuration,
                lastModified = lastModified,
                hasSubfolders = hasSubfolders,
              )
          }
        }
    } catch (e: Exception) {
      Log.e(TAG, "MediaStore scan error", e)
    }
  }

  private fun scanAudioMediaStoreImmediateChildren(
    context: Context,
    folders: MutableMap<String, FolderData>,
    noMediaPathFilter: NoMediaPathFilter,
    options: MediaScanOptions,
    countedKeys: MutableSet<String>?,
    keyResolver: MediaPathKeyResolver,
  ) {
    val projection =
      arrayOf(
        MediaStore.Audio.Media.DATA,
        MediaStore.Audio.Media.SIZE,
        MediaStore.Audio.Media.DURATION,
        MediaStore.Audio.Media.DATE_MODIFIED,
      )
    val audioByFolder = mutableMapOf<String, FolderAggregate>()
    try {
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
          val folderResolver = MediaFolderResolver(noMediaPathFilter)
          val existenceCache = FolderListingExistenceCache()
          while (cursor.moveToNext()) {
            val path = cursor.getString(dataColumn)?.takeIf { it.isNotBlank() } ?: continue
            val file = File(path)
            if (!FileTypeUtils.isAudioFile(file)) continue
            if (countedKeys != null) keyResolver.key(path)?.let(countedKeys::add)
            val folder = folderResolver.resolve(file.parent) ?: continue
            if (folder.excluded || !options.includesPath(folder.path, isAudio = true)) continue
            if (!app.gyrolet.mpvrx.BuildConfig.SCOPED_STORAGE_ONLY && !existenceCache.exists(file)) continue
            val duration = cursor.getLong(durationColumn)
            if (!options.includesMedia(cursor.getLong(sizeColumn), duration, isAudio = true)) continue
            val aggregate = audioByFolder.getOrPut(folder.key) { FolderAggregate(folder.path) }
            aggregate.videos += VideoInfo(cursor.getLong(sizeColumn), duration, cursor.getLong(dateColumn))
          }
        }

      // One pass instead of comparing every folder against every other folder.
      val audioParentKeys =
        audioByFolder.values.mapNotNullTo(HashSet()) { storagePathKey(it.path.substringBeforeLast('/')) }

      for ((folderKey, aggregate) in audioByFolder) {
        val existing = folders[folderKey]
        val audioSize = aggregate.videos.sumOf { it.size }
        val audioDuration = aggregate.videos.sumOf { it.duration }
        val audioModified = aggregate.videos.maxOfOrNull { it.dateModified } ?: 0L
        val hasAudioSubfolders = storagePathKey(aggregate.path) in audioParentKeys
        folders[folderKey] =
          if (existing == null) {
            FolderData(
              path = aggregate.path,
              name = leafStorageName(aggregate.path),
              videoCount = aggregate.videos.size,
              totalSize = audioSize,
              totalDuration = audioDuration,
              lastModified = audioModified,
              hasSubfolders = hasAudioSubfolders,
            )
          } else {
            existing.copy(
              videoCount = existing.videoCount + aggregate.videos.size,
              totalSize = existing.totalSize + audioSize,
              totalDuration = existing.totalDuration + audioDuration,
              lastModified = maxOf(existing.lastModified, audioModified),
              hasSubfolders = existing.hasSubfolders || hasAudioSubfolders,
            )
          }
      }
    } catch (e: Exception) {
      Log.e(TAG, "MediaStore audio folder scan error", e)
    }
  }

  /**
   * Scan external volumes (USB OTG, SD cards) via filesystem
   */
  private suspend fun scanFileSystemRoots(
    context: Context,
    folders: MutableMap<String, FolderData>,
    options: MediaScanOptions,
    noMediaPathFilter: NoMediaPathFilter,
    forceFileSystemCheck: Boolean,
    countedKeys: MutableSet<String>?,
    keyResolver: MediaPathKeyResolver,
  ) {
    if (app.gyrolet.mpvrx.BuildConfig.SCOPED_STORAGE_ONLY) return
    try {
      val rootsToScan = linkedSetOf<File>()
      val primaryStorageRoot = Environment.getExternalStorageDirectory()

      if (shouldIncludePrimaryStorageInFilesystemFolderScan(options, forceFileSystemCheck)) {
        rootsToScan += primaryStorageRoot
      } else {
        rootsToScan += File(primaryStorageRoot, Environment.DIRECTORY_MOVIES)
      }
      rootsToScan += getPrimaryStorageSupplementalScanRoots(primaryStorageRoot)

      for (volume in StorageVolumeUtils.getExternalStorageVolumes(context)) {
        val volumePath = StorageVolumeUtils.getVolumePath(volume)
        if (volumePath == null) {
          continue
        }

        rootsToScan += File(volumePath)
      }

      val visitedDirectories = mutableSetOf<String>()
      for (root in rootsToScan) {
        currentCoroutineContext().ensureActive()
        if (!root.exists() || !root.canRead() || !root.isDirectory) {
          continue
        }

        scanDirectoryRecursive(
          root,
          folders,
          maxDepth = 20,
          options = options,
          noMediaPathFilter = noMediaPathFilter,
          visitedDirectories = visitedDirectories,
          countedKeys = countedKeys,
          keyResolver = keyResolver,
        )
      }
    } catch (cancellation: CancellationException) {
      throw cancellation
    } catch (e: Exception) {
      Log.e(TAG, "Filesystem folder scan error", e)
    }
  }

  /**
   * USB/SD volumes may not be registered with MediaStore on every Android device.
   * Only fall back to a filesystem walk for removable volumes with no indexed media.
   */
  private suspend fun scanUnindexedExternalVolumes(
    context: Context,
    folders: MutableMap<String, FolderData>,
    options: MediaScanOptions,
    noMediaPathFilter: NoMediaPathFilter,
  ) {
    if (app.gyrolet.mpvrx.BuildConfig.SCOPED_STORAGE_ONLY) return
    val visitedDirectories = mutableSetOf<String>()
    for (volume in StorageVolumeUtils.getExternalStorageVolumes(context)) {
      currentCoroutineContext().ensureActive()
      val path = StorageVolumeUtils.getVolumePath(volume) ?: continue
      val normalizedPath = normalizeStoragePath(path) ?: continue
      if (folders.values.any { it.path == normalizedPath || it.path.startsWith("$normalizedPath/") }) {
        continue
      }
      val root = File(path)
      if (!root.isDirectory || !root.canRead()) continue
      scanDirectoryRecursive(
        root,
        folders,
        maxDepth = 20,
        options = options,
        noMediaPathFilter = noMediaPathFilter,
        visitedDirectories = visitedDirectories,
      )
    }
  }

  /**
   * Recursively scan directory for videos. With [countedKeys], files already counted are skipped and
   * the rest are added to folders MediaStore lists too; without, those folders keep MediaStore's counts.
   */
  private suspend fun scanDirectoryRecursive(
    directory: File,
    folders: MutableMap<String, FolderData>,
    maxDepth: Int,
    currentDepth: Int = 0,
    options: MediaScanOptions,
    noMediaPathFilter: NoMediaPathFilter,
    visitedDirectories: MutableSet<String>,
    countedKeys: MutableSet<String>? = null,
    keyResolver: MediaPathKeyResolver? = null,
  ) {
    currentCoroutineContext().ensureActive()
    if (currentDepth >= maxDepth) return
    if (!directory.isDirectory || !directory.canRead()) return
    if (FileFilterUtils.shouldSkipFolder(directory, options, noMediaPathFilter)) return

    try {
      if (!visitedDirectories.add(directory.canonicalPath)) return
      val files = directory.listFiles() ?: return

      val mediaFiles = mutableListOf<File>()
      val mediaStats = HashMap<File, FileEntryStat>()
      val audioDurations = mutableMapOf<File, Long>()
      val subdirectories = mutableListOf<File>()
      var hasMedia = false

      for (file in files) {
        currentCoroutineContext().ensureActive()
        try {
          val stat = readFileEntryStat(file) ?: continue
          when {
            stat.isDirectory -> {
              if (!FileFilterUtils.shouldSkipFolder(file, options, noMediaPathFilter)) {
                subdirectories.add(file)
              }
            }
            stat.isFile -> {
              if (FileFilterUtils.shouldSkipFile(file, options, noMediaPathFilter)) {
                continue
              }
              if (FileTypeUtils.isSupportedMediaFile(file, options)) {
                val isAudio = FileTypeUtils.isAudioFile(file)
                if (!options.includesPath(directory.absolutePath, isAudio) || !options.includesSize(stat.size)) continue
                hasMedia = true
                if (countedKeys != null && keyResolver?.key(file.absolutePath)?.let(countedKeys::add) == false) continue
                val readsDuration = options.filtersDuration(isAudio)
                val duration = if (readsDuration) FileTypeUtils.getDurationMs(file) else 0L
                if (!options.includesMedia(stat.size, duration, isAudio)) continue
                // An unread duration must stay absent so the folder total still decodes it below.
                if (isAudio && readsDuration) audioDurations[file] = duration
                mediaFiles.add(file)
                mediaStats[file] = stat
              }
            }
          }
        } catch (e: SecurityException) {
          continue
        }
      }

      if (hasMedia) {
        val folderPath = normalizeStoragePath(directory.absolutePath) ?: return
        val folderKey = storagePathKey(folderPath) ?: return
        val existing = folders[folderKey]
        // Without counted keys, a listed folder's files are the ones MediaStore already counted.
        val added = if (existing == null || countedKeys != null) mediaFiles else emptyList()

        var totalSize = 0L
        var lastModified = 0L
        var totalDuration = 0L
        for (media in added) {
          val stat = mediaStats.getValue(media)
          totalSize += stat.size
          if (FileTypeUtils.isAudioFile(media)) {
            totalDuration += audioDurations[media] ?: FileTypeUtils.getDurationMs(media)
          }
          val modified = stat.lastModifiedMs
          if (modified > lastModified) {
            lastModified = modified
          }
        }

        if (existing == null) {
          if (added.isNotEmpty()) {
            folders[folderKey] =
              FolderData(
                path = folderPath,
                name = leafStorageName(folderPath),
                videoCount = added.size,
                totalSize = totalSize,
                totalDuration = totalDuration,
                lastModified = lastModified / 1000,
                hasSubfolders = subdirectories.isNotEmpty(),
              )
          }
        } else {
          val preferredPath = choosePreferredStoragePath(existing.path, folderPath)
          folders[folderKey] =
            existing.copy(
              path = preferredPath,
              name = leafStorageName(preferredPath),
              videoCount = existing.videoCount + added.size,
              totalSize = existing.totalSize + totalSize,
              totalDuration = existing.totalDuration + totalDuration,
              lastModified = maxOf(existing.lastModified, lastModified / 1000),
              hasSubfolders = existing.hasSubfolders || subdirectories.isNotEmpty(),
            )
        }
      }

      // Recurse into subdirectories
      for (subdir in subdirectories) {
        scanDirectoryRecursive(
          subdir,
          folders,
          maxDepth,
          currentDepth + 1,
          options,
          noMediaPathFilter,
          visitedDirectories,
          countedKeys,
          keyResolver,
        )
      }
    } catch (cancellation: CancellationException) {
      throw cancellation
    } catch (e: Exception) {
      Log.w(TAG, "Error scanning: ${directory.absolutePath}", e)
    }
  }
}
