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
import app.gyrolet.mpvrx.database.repository.VideoMetadataCacheRepository
import app.gyrolet.mpvrx.ui.player.PlaybackIdentity
import app.gyrolet.mpvrx.utils.logging.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.io.File
import java.nio.file.Files
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Tree View Scanner - Optimized for tree/browser view.
 *
 * Includes parent folders, recursive counts, smart single-child flattening,
 * and recursive NEW badge counts for folders.
 */
object TreeViewScanner : KoinComponent {
  private const val TAG = "TreeViewScanner"
  private val metadataCache: VideoMetadataCacheRepository by inject()

  @Volatile private var cachedTree: TreeSnapshot? = null
  private const val CACHE_TTL_MS = 10_000L

  // Revalidates a stale snapshot off the UI path; each exact key is refreshed by one job at a time.
  private val treeRefreshScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val refreshingKeys = ConcurrentHashMap.newKeySet<String>()

  fun clearCache() {
    cachedTree = null
  }

  data class FolderData(
    val path: String,
    val name: String,
    val videoCount: Int,
    val totalSize: Long,
    val totalDuration: Long,
    val lastModified: Long,
    val hasSubfolders: Boolean = false,
    val newCount: Int = 0,
  )

  /** A folder MediaStore does not index (a Play Store SAF grant), placed into the tree at its real path. */
  data class ExtraFolder(
    val path: String,
    val videoCount: Int,
    val totalSize: Long,
    val totalDuration: Long,
    val lastModified: Long,
  )

  private data class VideoInfo(
    val displayName: String,
    val filePath: String,
    val size: Long,
    val duration: Long,
    val dateModified: Long,
  )

  private data class FolderAggregate(
    var path: String,
    val videos: MutableList<VideoInfo> = mutableListOf(),
  )

  private data class FolderNode(
    var path: String,
    var name: String,
    var directVideoCount: Int = 0,
    var directSize: Long = 0L,
    var directDuration: Long = 0L,
    var directLastModified: Long = 0L,
    var directNewCount: Int = 0,
    var hasDirectSubfolders: Boolean = false,
    var isFlattened: Boolean = false,
    var recursiveVideoCount: Int = 0,
    var recursiveSize: Long = 0L,
    var recursiveDuration: Long = 0L,
    var recursiveLastModified: Long = 0L,
    var recursiveNewCount: Int = 0,
  )

  private data class NewBadgeConfig(
    val enabled: Boolean,
    val thresholdMillis: Long,
    val playedMediaTitles: Set<String>,
    val newLabelOverrides: Map<String, Boolean>,
  )

  private class TreeSnapshot(
    val key: String,
    val folders: Map<String, FolderNode>,
  ) {
    val createdAt = System.currentTimeMillis()
    val children by lazy { indexDirectChildren(folders) }

    @Volatile private var grantedTree: GrantedTree? = null

    fun withGrants(
      context: Context,
      extras: List<ExtraFolder>,
    ): TreeSnapshot {
      if (extras.isEmpty()) return this
      grantedTree?.let { if (extras == it.extras) return it.tree }
      val tree = TreeSnapshot(key, withExtraFolders(context, folders, extras))
      grantedTree = GrantedTree(extras, tree)
      return tree
    }
  }

  private data class GrantedTree(
    val extras: List<ExtraFolder>,
    val tree: TreeSnapshot,
  )

  suspend fun getFoldersInDirectory(
    context: Context,
    parentPath: String,
    options: MediaScanOptions = MediaScanOptions(),
    forceFileSystemCheck: Boolean = false,
    playedMediaTitles: Set<String> = emptySet(),
    showNewLabels: Boolean = false,
    thresholdDays: Int = 7,
    maxAutoFlattenLevels: Int = -1,
    newLabelOverrides: Map<String, Boolean> = emptyMap(),
    extraFolders: List<ExtraFolder> = emptyList(),
  ): List<FolderData> =
    withContext(Dispatchers.IO) {
      // Blacklisted media is left out by the scan itself (per media type, see MediaScanOptions),
      // so parent counts never include it and no branch needs pruning here.
      val tree =
        getOrBuildTreeViewData(
          context = context,
          options = options,
          forceFileSystemCheck = forceFileSystemCheck,
          playedMediaTitles = playedMediaTitles,
          showNewLabels = showNewLabels,
          thresholdDays = thresholdDays,
          newLabelOverrides = newLabelOverrides,
        ).withGrants(context, extraFolders)

      getEffectiveChildren(parentPath, tree.children, maxAutoFlattenLevels)
        .map(::toFolderData)
        .sortedBy { it.name.lowercase(Locale.getDefault()) }
    }

  suspend fun getFolderDataRecursive(
    context: Context,
    folderPath: String,
    options: MediaScanOptions = MediaScanOptions(),
    forceFileSystemCheck: Boolean = false,
    playedMediaTitles: Set<String> = emptySet(),
    showNewLabels: Boolean = false,
    thresholdDays: Int = 7,
    newLabelOverrides: Map<String, Boolean> = emptyMap(),
    extraFolders: List<ExtraFolder> = emptyList(),
  ): FolderData? =
    withContext(Dispatchers.IO) {
      val tree =
        getOrBuildTreeViewData(
          context = context,
          options = options,
          forceFileSystemCheck = forceFileSystemCheck,
          playedMediaTitles = playedMediaTitles,
          showNewLabels = showNewLabels,
          thresholdDays = thresholdDays,
          newLabelOverrides = newLabelOverrides,
        ).withGrants(context, extraFolders)
      val normalizedFolderPath = normalizeStoragePath(folderPath) ?: return@withContext null
      val folderKey = storagePathKey(normalizedFolderPath) ?: return@withContext null

      tree.folders[folderKey]?.let { return@withContext toFolderData(it) }

      val children = getEffectiveChildren(normalizedFolderPath, tree.children)
      if (children.isEmpty()) {
        return@withContext null
      }

      FolderData(
        path = normalizedFolderPath,
        name = leafStorageName(normalizedFolderPath),
        videoCount = children.sumOf { it.recursiveVideoCount },
        totalSize = children.sumOf { it.recursiveSize },
        totalDuration = children.sumOf { it.recursiveDuration },
        lastModified = children.maxOfOrNull { it.recursiveLastModified } ?: 0L,
        hasSubfolders = true,
        newCount = children.sumOf { it.recursiveNewCount },
      )
    }

  private suspend fun getOrBuildTreeViewData(
    context: Context,
    options: MediaScanOptions,
    forceFileSystemCheck: Boolean,
    playedMediaTitles: Set<String>,
    showNewLabels: Boolean,
    thresholdDays: Int,
    newLabelOverrides: Map<String, Boolean>,
  ): TreeSnapshot =
    withContext(Dispatchers.IO) {
      val now = System.currentTimeMillis()
      val cacheKey =
        buildCacheKey(
          options = options,
          showNewLabels = showNewLabels,
          thresholdDays = thresholdDays,
          playedMediaTitles = playedMediaTitles,
          newLabelOverrides = newLabelOverrides,
        )

      cachedTree?.let { cached ->
        if (!forceFileSystemCheck && now - cached.createdAt < CACHE_TTL_MS && cached.key == cacheKey) {
          return@withContext cached
        }
      }

      // The process-local cache is empty after a cold boot. The persisted snapshot is still exact while
      // MediaStore matches the generation it was built from, so restore it instead of walking again.
      if (!forceFileSystemCheck) {
        restoreTreeViewData(context, cacheKey)?.let { restored ->
          return@withContext TreeSnapshot(cacheKey, restored).also { cachedTree = it }
        }
        // Played titles and overrides change the exact key without changing the scan. Show the last
        // tree built with these scan options now and rebuild the exact one in the background, so
        // reopening stays instant and the NEW badges catch up shortly after.
        restoreTreeViewData(context, baseCacheKey(options, showNewLabels, thresholdDays))?.let { stale ->
          val snapshot = TreeSnapshot(cacheKey, stale).also { cachedTree = it }
          if (refreshingKeys.add(cacheKey)) {
            treeRefreshScope.launch {
              try {
                buildAndPersist(
                  context = context,
                  options = options,
                  forceFileSystemCheck = false,
                  cacheKey = cacheKey,
                  playedMediaTitles = playedMediaTitles,
                  showNewLabels = showNewLabels,
                  thresholdDays = thresholdDays,
                  newLabelOverrides = newLabelOverrides,
                )
              } catch (error: Exception) {
                Log.w(TAG, "Could not refresh tree snapshot", error)
              } finally {
                refreshingKeys.remove(cacheKey)
              }
            }
          }
          return@withContext snapshot
        }
      }

      buildAndPersist(
        context = context,
        options = options,
        forceFileSystemCheck = forceFileSystemCheck,
        cacheKey = cacheKey,
        playedMediaTitles = playedMediaTitles,
        showNewLabels = showNewLabels,
        thresholdDays = thresholdDays,
        newLabelOverrides = newLabelOverrides,
      )
    }

  /** Builds a tree from the current library and persists it under both the exact and the base key. */
  private suspend fun buildAndPersist(
    context: Context,
    options: MediaScanOptions,
    forceFileSystemCheck: Boolean,
    cacheKey: String,
    playedMediaTitles: Set<String>,
    showNewLabels: Boolean,
    thresholdDays: Int,
    newLabelOverrides: Map<String, Boolean>,
  ): TreeSnapshot {
    // Read before building: recording the generation afterwards would bless a MediaStore newer
    // than the data, and the next cold boot would keep a stale tree.
    val observedGeneration =
      if (forceFileSystemCheck) null else MediaStoreGenerationGuard.currentToken(context)

    val data =
      buildTreeViewData(
        context = context,
        options = options,
        forceFileSystemCheck = forceFileSystemCheck,
        playedMediaTitles = playedMediaTitles,
        showNewLabels = showNewLabels,
        thresholdDays = thresholdDays,
        newLabelOverrides = newLabelOverrides,
      )

    val snapshot = TreeSnapshot(cacheKey, data).also { cachedTree = it }
    // The snapshot is only trustworthy while MediaStore still matches, so the generation that
    // describes it travels inside the payload. Both are dropped together when the library changes.
    val payload = MediaStoreGenerationGuard.withGeneration(encodeTreeViewData(data), observedGeneration)
    if (payload != null) {
      TreeViewCache.save(context, cacheKey, payload)
      TreeViewCache.save(context, baseCacheKey(options, showNewLabels, thresholdDays), payload)
    } else {
      // No generation to prove it fresh, so there is nothing worth keeping.
      TreeViewCache.clear(context)
    }
    return snapshot
  }

  /**
   * Restores a previously persisted tree, but only while MediaStore still matches the generation the
   * snapshot was built from.
   *
   * The check lives here rather than at the call site so the persisted copy can never be trusted on
   * its own.
   */
  private suspend fun restoreTreeViewData(
    context: Context,
    cacheKey: String,
  ): Map<String, FolderNode>? {
    val payload = TreeViewCache.load(context, cacheKey) ?: return null
    if (!MediaStoreGenerationGuard.isSnapshotCurrent(context, payload)) return null
    return decodeTreeViewData(payload)
  }

  // ASCII unit/record separators, escaped rather than embedded as literal control characters so the
  // source stays readable. Both are pathological in a path or folder name.
  private const val FIELD_SEPARATOR = "\u001F"
  private const val RECORD_SEPARATOR = "\u001E"
  private const val NODE_FIELD_COUNT = 15

  /**
   * Serialises every [FolderNode] field.
   *
   * The whole node is stored rather than the rendered [FolderData], because the tree is re-read
   * through [getEffectiveChildren] and [getFolderDataRecursive], which need the hierarchy and the
   * recursive aggregates, not just one directory's children.
   */
  private fun encodeTreeViewData(folders: Map<String, FolderNode>): String =
    folders.entries.joinToString(RECORD_SEPARATOR) { (key, node) ->
      listOf(
        key,
        node.path,
        node.name,
        node.directVideoCount.toString(),
        node.directSize.toString(),
        node.directDuration.toString(),
        node.directLastModified.toString(),
        node.directNewCount.toString(),
        node.hasDirectSubfolders.toString(),
        node.isFlattened.toString(),
        node.recursiveVideoCount.toString(),
        node.recursiveSize.toString(),
        node.recursiveDuration.toString(),
        node.recursiveLastModified.toString(),
        node.recursiveNewCount.toString(),
      ).joinToString(FIELD_SEPARATOR) { sanitizeField(it) }
    }

  /** Returns null when the payload is unreadable, so the caller rebuilds rather than showing junk. */
  private fun decodeTreeViewData(payload: String): Map<String, FolderNode>? {
    // The leading line is the embedded generation, added by MediaStoreGenerationGuard.withGeneration.
    val body = payload.substringAfter('\n')
    if (body.isBlank()) return null
    val folders = linkedMapOf<String, FolderNode>()
    for (record in body.split(RECORD_SEPARATOR)) {
      val node = decodeTreeNode(record) ?: return null
      folders[node.first] = node.second
    }
    return folders.takeIf { it.isNotEmpty() }
  }

  private fun decodeTreeNode(record: String): Pair<String, FolderNode>? {
    val parts = record.split(FIELD_SEPARATOR)
    if (parts.size != NODE_FIELD_COUNT) return null
    val directVideoCount = parts[3].toIntOrNull() ?: return null
    val directSize = parts[4].toLongOrNull() ?: return null
    val directDuration = parts[5].toLongOrNull() ?: return null
    val directLastModified = parts[6].toLongOrNull() ?: return null
    val directNewCount = parts[7].toIntOrNull() ?: return null
    val hasDirectSubfolders = parts[8].toBooleanStrictOrNull() ?: return null
    val isFlattened = parts[9].toBooleanStrictOrNull() ?: return null
    val recursiveVideoCount = parts[10].toIntOrNull() ?: return null
    val recursiveSize = parts[11].toLongOrNull() ?: return null
    val recursiveDuration = parts[12].toLongOrNull() ?: return null
    val recursiveLastModified = parts[13].toLongOrNull() ?: return null
    val recursiveNewCount = parts[14].toIntOrNull() ?: return null

    return parts[0] to
      FolderNode(
        path = parts[1],
        name = parts[2],
        directVideoCount = directVideoCount,
        directSize = directSize,
        directDuration = directDuration,
        directLastModified = directLastModified,
        directNewCount = directNewCount,
        hasDirectSubfolders = hasDirectSubfolders,
        isFlattened = isFlattened,
        recursiveVideoCount = recursiveVideoCount,
        recursiveSize = recursiveSize,
        recursiveDuration = recursiveDuration,
        recursiveLastModified = recursiveLastModified,
        recursiveNewCount = recursiveNewCount,
      )
  }

  private fun sanitizeField(value: String): String =
    value
      .replace(FIELD_SEPARATOR, " ")
      .replace(RECORD_SEPARATOR, " ")
      .replace('\n', ' ')
      .replace('\r', ' ')

  private fun baseCacheKey(
    options: MediaScanOptions,
    showNewLabels: Boolean,
    thresholdDays: Int,
  ): String =
    "${options.cacheKey}|durations=${options.includeTreeFolderDurations}|new=$showNewLabels|days=$thresholdDays|base"

  private fun buildCacheKey(
    options: MediaScanOptions,
    showNewLabels: Boolean,
    thresholdDays: Int,
    playedMediaTitles: Set<String>,
    newLabelOverrides: Map<String, Boolean>,
  ): String {
    val playedTitlesHash =
      if (showNewLabels) {
        playedMediaTitles.toList().sorted().hashCode()
      } else {
        0
      }

    return "${options.cacheKey}|durations=${options.includeTreeFolderDurations}" +
      "|new=$showNewLabels|days=$thresholdDays|played=$playedTitlesHash" +
      "|marks=${newLabelOverrides.hashCode()}"
  }

  private suspend fun buildTreeViewData(
    context: Context,
    options: MediaScanOptions,
    forceFileSystemCheck: Boolean,
    playedMediaTitles: Set<String>,
    showNewLabels: Boolean,
    thresholdDays: Int,
    newLabelOverrides: Map<String, Boolean>,
  ): Map<String, FolderNode> =
    withContext(Dispatchers.IO) {
      val allFolders = mutableMapOf<String, FolderNode>()
      val noMediaPathFilter = NoMediaPathFilter(options)
      val storageRootKeys = getStorageRootKeys(context)
      val newBadgeConfig =
        NewBadgeConfig(
          enabled = showNewLabels,
          thresholdMillis = thresholdDays.toLong() * 24L * 60L * 60L * 1000L,
          playedMediaTitles = playedMediaTitles,
          newLabelOverrides = newLabelOverrides,
        )
      val currentTimeMs = System.currentTimeMillis()
      // Scoped builds neither walk the filesystem nor see unindexed files, so nothing needs dedupe.
      val counted = if (app.gyrolet.mpvrx.BuildConfig.SCOPED_STORAGE_ONLY) null else CountedFiles()

      scanMediaStoreRecursive(context, allFolders, noMediaPathFilter, newBadgeConfig, currentTimeMs, options, counted)
      if (options.includeAudio) {
        scanAudioMediaStoreRecursive(
          context,
          allFolders,
          noMediaPathFilter,
          newBadgeConfig,
          currentTimeMs,
          options,
          counted,
        )
      }
      if (counted != null) {
        addUnindexedVideos(allFolders, options, newBadgeConfig, currentTimeMs, counted)
        scanFileSystemRoots(
          context = context,
          folders = allFolders,
          options = options,
          noMediaPathFilter = noMediaPathFilter,
          forceFileSystemCheck = forceFileSystemCheck,
          newBadgeConfig = newBadgeConfig,
          currentTimeMs = currentTimeMs,
          counted = counted,
        )
        addCachedDurations(allFolders, counted.pendingDurations)
      }
      buildParentHierarchy(allFolders)
      markFlattenedFolders(allFolders, storageRootKeys)

      allFolders.entries.removeIf { it.value.recursiveVideoCount <= 0 && !it.value.isFlattened }
      allFolders
    }

  /**
   * Media already counted by one build. MediaStore rows are recorded whether or not a filter kept
   * them, so a filesystem pass never re-adds a file MediaStore already decided on.
   */
  private class CountedFiles {
    private val keys = hashSetOf<String>()
    private val resolver = MediaPathKeyResolver()

    /** Files counted without a known duration, with the folder they were counted in. */
    val pendingDurations = mutableListOf<Pair<String, VideoMetadataCacheRepository.FileStamp>>()

    /** Records [path]; false when it was counted before. */
    fun add(path: String): Boolean = resolver.key(normalizeStoragePath(path) ?: path)?.let(keys::add) ?: true
  }

  private fun FolderNode.addDirect(other: FolderNode) {
    directVideoCount += other.directVideoCount
    directSize += other.directSize
    directDuration += other.directDuration
    directLastModified = maxOf(directLastModified, other.directLastModified)
    directNewCount += other.directNewCount
    hasDirectSubfolders = hasDirectSubfolders || other.hasDirectSubfolders
  }

  /** Videos written without a MediaStore entry (an extraction, a copy) count until it indexes them. */
  private fun addUnindexedVideos(
    folders: MutableMap<String, FolderNode>,
    options: MediaScanOptions,
    newBadgeConfig: NewBadgeConfig,
    currentTimeMs: Long,
    counted: CountedFiles,
  ) {
    val byFolder = linkedMapOf<String, FolderAggregate>()
    for (video in UnindexedVideoDiscovery.videos(options)) {
      if (!counted.add(video.path)) continue
      val folderPath = normalizeStoragePath(video.bucketId) ?: continue
      val folderKey = storagePathKey(folderPath) ?: continue
      byFolder.getOrPut(folderKey) { FolderAggregate(folderPath) }.videos +=
        VideoInfo(video.displayName, video.path, video.size, video.duration, video.dateModified)
      if (video.duration <= 0L && options.includeTreeFolderDurations) {
        counted.pendingDurations +=
          folderKey to VideoMetadataCacheRepository.FileStamp(video.path, video.size, video.dateModified)
      }
    }
    for ((folderKey, aggregate) in byFolder) {
      val node = createDirectNode(aggregate.path, aggregate.videos, newBadgeConfig, currentTimeMs)
      val existing = folders[folderKey]
      if (existing == null) folders[folderKey] = node else existing.addDirect(node)
    }
  }

  /** Durations of filesystem-only media that were probed before (e.g. when its folder was opened). */
  private suspend fun addCachedDurations(
    folders: Map<String, FolderNode>,
    pending: List<Pair<String, VideoMetadataCacheRepository.FileStamp>>,
  ) {
    if (pending.isEmpty()) return
    val durations =
      try {
        metadataCache.getCachedDurations(pending.map { it.second })
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (error: Exception) {
        Log.w(TAG, "Could not read cached durations", error)
        return
      }
    for ((folderKey, stamp) in pending) {
      val duration = durations[stamp.path] ?: continue
      folders[folderKey]?.let { it.directDuration += duration }
    }
  }

  private fun scanMediaStoreRecursive(
    context: Context,
    folders: MutableMap<String, FolderNode>,
    noMediaPathFilter: NoMediaPathFilter,
    newBadgeConfig: NewBadgeConfig,
    currentTimeMs: Long,
    options: MediaScanOptions,
    counted: CountedFiles?,
  ) {
    val projection =
      arrayOf(
        MediaStore.Video.Media.DATA,
        MediaStore.Video.Media.DISPLAY_NAME,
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
          val displayNameColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
          val sizeColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
          val durationColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
          val dateColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_MODIFIED)

          val videosByFolder = mutableMapOf<String, FolderAggregate>()
          val folderResolver = MediaFolderResolver(noMediaPathFilter)
          val existenceCache = FolderListingExistenceCache()

          while (cursor.moveToNext()) {
            val videoPath = cursor.getString(dataColumn)?.takeIf { it.isNotBlank() } ?: continue
            val file = File(videoPath)

            if (!FileTypeUtils.isVideoFile(file)) continue
            counted?.add(videoPath)
            val folder = folderResolver.resolve(file.parent) ?: continue
            if (folder.excluded || !options.includesPath(folder.path)) continue
            if (!app.gyrolet.mpvrx.BuildConfig.SCOPED_STORAGE_ONLY && !existenceCache.exists(file)) continue
            if (!options.includesMedia(cursor.getLong(sizeColumn), cursor.getLong(durationColumn))) continue

            val folderPath = folder.path
            val aggregate = videosByFolder.getOrPut(folder.key) { FolderAggregate(path = folderPath) }
            if (aggregate.path != folderPath) {
              aggregate.path = choosePreferredStoragePath(aggregate.path, folderPath)
            }
            aggregate.videos.add(
              VideoInfo(
                displayName = cursor.getString(displayNameColumn) ?: file.name,
                filePath = file.absolutePath,
                size = cursor.getLong(sizeColumn),
                duration = cursor.getLong(durationColumn),
                dateModified = cursor.getLong(dateColumn),
              ),
            )
          }

          for ((folderKey, aggregate) in videosByFolder) {
            folders[folderKey] =
              createDirectNode(
                folderPath = aggregate.path,
                videos = aggregate.videos,
                newBadgeConfig = newBadgeConfig,
                currentTimeMs = currentTimeMs,
              )
          }
        }
    } catch (e: Exception) {
      Log.e(TAG, "MediaStore scan error", e)
    }
  }

  private fun createDirectNode(
    folderPath: String,
    videos: List<VideoInfo>,
    newBadgeConfig: NewBadgeConfig,
    currentTimeMs: Long,
  ): FolderNode {
    val newCount =
      if (newBadgeConfig.enabled) {
        videos.count { video ->
          isVideoNew(
            displayName = video.displayName,
            filePath = video.filePath,
            dateModifiedSeconds = video.dateModified,
            currentTimeMs = currentTimeMs,
            newBadgeConfig = newBadgeConfig,
          )
        }
      } else {
        0
      }

    return FolderNode(
      path = folderPath,
      name = leafStorageName(folderPath),
      directVideoCount = videos.size,
      directSize = videos.sumOf { it.size },
      directDuration = videos.sumOf { it.duration },
      directLastModified = videos.maxOfOrNull { it.dateModified } ?: 0L,
      directNewCount = newCount,
    )
  }

  private fun scanAudioMediaStoreRecursive(
    context: Context,
    folders: MutableMap<String, FolderNode>,
    noMediaPathFilter: NoMediaPathFilter,
    newBadgeConfig: NewBadgeConfig,
    currentTimeMs: Long,
    options: MediaScanOptions,
    counted: CountedFiles?,
  ) {
    val projection =
      arrayOf(
        MediaStore.Audio.Media.DATA,
        MediaStore.Audio.Media.DISPLAY_NAME,
        MediaStore.Audio.Media.SIZE,
        MediaStore.Audio.Media.DURATION,
        MediaStore.Audio.Media.DATE_MODIFIED,
      )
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
          val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
          val sizeColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
          val durationColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
          val dateColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
          val audioByFolder = mutableMapOf<String, FolderAggregate>()
          val folderResolver = MediaFolderResolver(noMediaPathFilter)
          val existenceCache = FolderListingExistenceCache()

          while (cursor.moveToNext()) {
            val path = cursor.getString(dataColumn)?.takeIf { it.isNotBlank() } ?: continue
            val file = File(path)
            if (!FileTypeUtils.isAudioFile(file)) continue
            counted?.add(path)
            val folder = folderResolver.resolve(file.parent) ?: continue
            if (folder.excluded) continue
            if (!app.gyrolet.mpvrx.BuildConfig.SCOPED_STORAGE_ONLY && !existenceCache.exists(file)) continue
            val duration = cursor.getLong(durationColumn)
            if (!options.includesPath(folder.path, isAudio = true) ||
              !options.includesMedia(cursor.getLong(sizeColumn), duration, isAudio = true)
            ) {
              continue
            }
            audioByFolder.getOrPut(folder.key) { FolderAggregate(folder.path) }.videos +=
              VideoInfo(
                displayName = cursor.getString(nameColumn) ?: file.name,
                filePath = file.absolutePath,
                size = cursor.getLong(sizeColumn),
                duration = duration,
                dateModified = cursor.getLong(dateColumn),
              )
          }

          for ((folderKey, aggregate) in audioByFolder) {
            val audioNode = createDirectNode(aggregate.path, aggregate.videos, newBadgeConfig, currentTimeMs)
            val existing = folders[folderKey]
            folders[folderKey] =
              if (existing == null) {
                audioNode
              } else {
                existing.apply {
                  directVideoCount += audioNode.directVideoCount
                  directSize += audioNode.directSize
                  directDuration += audioNode.directDuration
                  directLastModified = maxOf(directLastModified, audioNode.directLastModified)
                  directNewCount += audioNode.directNewCount
                }
              }
          }
        }
    } catch (e: Exception) {
      Log.e(TAG, "MediaStore audio tree scan error", e)
    }
  }

  private fun isVideoNew(
    displayName: String,
    filePath: String,
    dateModifiedSeconds: Long,
    currentTimeMs: Long,
    newBadgeConfig: NewBadgeConfig,
  ): Boolean {
    if (!newBadgeConfig.enabled) {
      return false
    }

    val videoAgeMs = currentTimeMs - (dateModifiedSeconds * 1000L)
    val withinNewWindow = newBadgeConfig.thresholdMillis == 0L || videoAgeMs <= newBadgeConfig.thresholdMillis
    if (displayName in newBadgeConfig.playedMediaTitles) return false
    val needsIdentity = withinNewWindow && newBadgeConfig.playedMediaTitles.isNotEmpty()
    if (!needsIdentity && newBadgeConfig.newLabelOverrides.isEmpty()) {
      return withinNewWindow
    }

    val identifier = PlaybackIdentity.forLocalPath(filePath)
    if (identifier in newBadgeConfig.playedMediaTitles) return false
    return newBadgeConfig.newLabelOverrides[identifier] ?: withinNewWindow
  }

  private suspend fun scanFileSystemRoots(
    context: Context,
    folders: MutableMap<String, FolderNode>,
    options: MediaScanOptions,
    noMediaPathFilter: NoMediaPathFilter,
    forceFileSystemCheck: Boolean,
    newBadgeConfig: NewBadgeConfig,
    currentTimeMs: Long,
    counted: CountedFiles,
  ) {
    if (app.gyrolet.mpvrx.BuildConfig.SCOPED_STORAGE_ONLY) return
    try {
      val rootsToScan = linkedSetOf<File>()
      val primaryStorageRoot = Environment.getExternalStorageDirectory()

      if (shouldIncludePrimaryStorageInFilesystemFolderScan(options, forceFileSystemCheck)) {
        rootsToScan += primaryStorageRoot
      }

      rootsToScan += getPrimaryStorageSupplementalScanRoots(primaryStorageRoot)

      for (volume in StorageVolumeUtils.getExternalStorageVolumes(context)) {
        val volumePath = StorageVolumeUtils.getVolumePath(volume) ?: continue
        rootsToScan += File(volumePath)
      }

      for (root in rootsToScan) {
        if (!root.exists() || !root.canRead() || !root.isDirectory) {
          continue
        }

        val pending = ArrayDeque<File>()
        pending.add(root)
        while (pending.isNotEmpty()) {
          currentCoroutineContext().ensureActive()
          val children =
            scanFileSystemDirectory(
              directory = pending.removeLast(),
              folders = folders,
              options = options,
              noMediaPathFilter = noMediaPathFilter,
              newBadgeConfig = newBadgeConfig,
              currentTimeMs = currentTimeMs,
              counted = counted,
            )
          pending.addAll(children.asReversed())
        }
      }
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (e: Exception) {
      Log.e(TAG, "Filesystem tree scan error", e)
    }
  }

  /**
   * Adds this directory's media that MediaStore and earlier passes have not counted. Those files are
   * skipped, so a folder MediaStore lists still gains what only the filesystem holds, and the roots
   * that overlap (the primary root and its Android/data and Android/media) never count a file twice.
   */
  private suspend fun scanFileSystemDirectory(
    directory: File,
    folders: MutableMap<String, FolderNode>,
    options: MediaScanOptions,
    noMediaPathFilter: NoMediaPathFilter,
    newBadgeConfig: NewBadgeConfig,
    currentTimeMs: Long,
    counted: CountedFiles,
  ): List<File> {
    if (FileFilterUtils.shouldSkipFolder(directory, options, noMediaPathFilter)) return emptyList()

    try {
      val files = directory.listFiles() ?: return emptyList()
      val folderPath = normalizeStoragePath(directory.absolutePath) ?: return emptyList()
      val folderKey = storagePathKey(folderPath) ?: return emptyList()
      val mediaFiles = mutableListOf<File>()
      val mediaStats = HashMap<File, FileEntryStat>()
      // Decoding a duration is the most expensive step, so it happens at most once per file.
      val durations = HashMap<File, Long>()
      val subdirectories = mutableListOf<File>()

      for (file in files) {
        currentCoroutineContext().ensureActive()
        try {
          val stat = readFileEntryStat(file) ?: continue
          when {
            stat.isDirectory -> {
              // Never follow directory links in the unbounded-depth walk.
              if (!Files.isSymbolicLink(file.toPath()) &&
                !FileFilterUtils.shouldSkipFolder(file, options, noMediaPathFilter)
              ) {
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
                if (!counted.add(file.absolutePath)) continue
                val duration =
                  if (options.filtersDuration(isAudio) || (isAudio && options.includeTreeFolderDurations)) {
                    FileTypeUtils.getDurationMs(file)
                  } else {
                    0L
                  }
                if (options.includesMedia(stat.size, duration, isAudio)) {
                  mediaFiles.add(file)
                  mediaStats[file] = stat
                  durations[file] = duration
                  if (duration <= 0L && options.includeTreeFolderDurations) {
                    val stamp =
                      VideoMetadataCacheRepository.FileStamp(file.absolutePath, stat.size, stat.lastModifiedMs / 1000L)
                    counted.pendingDurations += folderKey to stamp
                  }
                }
              }
            }
          }
        } catch (_: SecurityException) {
        }
      }

      val existingNode = folders[folderKey]
      if (existingNode != null) {
        existingNode.path = choosePreferredStoragePath(existingNode.path, folderPath)
        existingNode.name = leafStorageName(existingNode.path)
        if (subdirectories.isNotEmpty()) existingNode.hasDirectSubfolders = true
      }

      if (mediaFiles.isNotEmpty()) {
        val directNewCount =
          if (newBadgeConfig.enabled) {
            mediaFiles.count { file ->
              isVideoNew(
                displayName = file.name,
                filePath = file.absolutePath,
                dateModifiedSeconds = mediaStats.getValue(file).lastModifiedMs / 1000L,
                currentTimeMs = currentTimeMs,
                newBadgeConfig = newBadgeConfig,
              )
            }
          } else {
            0
          }

        val node =
          FolderNode(
            path = folderPath,
            name = leafStorageName(folderPath),
            directVideoCount = mediaFiles.size,
            directSize = mediaFiles.sumOf { mediaStats.getValue(it).size },
            directDuration = durations.values.sum(),
            directLastModified = (mediaFiles.maxOfOrNull { mediaStats.getValue(it).lastModifiedMs } ?: 0L) / 1000L,
            directNewCount = directNewCount,
            hasDirectSubfolders = subdirectories.isNotEmpty(),
          )
        if (existingNode == null) folders[folderKey] = node else existingNode.addDirect(node)
      }

      return subdirectories
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (e: Exception) {
      Log.w(TAG, "Error scanning: ${directory.absolutePath}", e)
      return emptyList()
    }
  }

  /**
   * Places [extraFolders] into a copy of the tree, never touching the cached one. An extra for a
   * folder the tree already lists carries only the media the tree is missing, so it adds to it.
   */
  private fun withExtraFolders(
    context: Context,
    allFolders: Map<String, FolderNode>,
    extraFolders: List<ExtraFolder>,
  ): Map<String, FolderNode> {
    if (extraFolders.isEmpty()) return allFolders
    val merged = linkedMapOf<String, FolderNode>()
    for ((key, node) in allFolders) {
      merged[key] = node.copy(isFlattened = false, hasDirectSubfolders = false)
    }
    for (extra in extraFolders) {
      val path = normalizeStoragePath(extra.path) ?: continue
      val key = storagePathKey(path) ?: continue
      val node = merged.getOrPut(key) { FolderNode(path = path, name = leafStorageName(path)) }
      node.directVideoCount += extra.videoCount
      node.directSize += extra.totalSize
      node.directDuration += extra.totalDuration
      node.directLastModified = maxOf(node.directLastModified, extra.lastModified)
    }
    buildParentHierarchy(merged)
    markFlattenedFolders(merged, getStorageRootKeys(context))
    merged.entries.removeIf { it.value.recursiveVideoCount <= 0 && !it.value.isFlattened }
    return merged
  }

  private fun buildParentHierarchy(folders: MutableMap<String, FolderNode>) {
    val seenParents = hashSetOf<String>()
    for (folderData in folders.values.toList()) {
      var currentPath = parentStoragePath(folderData.path)
      while (currentPath != null && currentPath != "/" && currentPath.length > 1) {
        val parentPath = currentPath
        val currentKey = storagePathKey(parentPath) ?: break
        if (!seenParents.add(currentKey)) break
        val _ =
          folders.getOrPut(currentKey) {
            FolderNode(
              path = parentPath,
              name = leafStorageName(parentPath),
            )
          }
        currentPath = parentStoragePath(parentPath)
      }
    }

    folders.values.forEach { node ->
      node.recursiveVideoCount = node.directVideoCount
      node.recursiveSize = node.directSize
      node.recursiveDuration = node.directDuration
      node.recursiveLastModified = node.directLastModified
      node.recursiveNewCount = node.directNewCount
    }

    val sortedPaths =
      folders.values
        .sortedByDescending { normalizeStoragePath(it.path)?.count { c -> c == '/' } ?: 0 }
        .mapNotNull { storagePathKey(it.path) }
        .distinct()

    for (pathKey in sortedPaths) {
      val childData = folders[pathKey] ?: continue
      val parentPath = parentStoragePath(childData.path) ?: continue
      val parentKey = storagePathKey(parentPath) ?: continue
      val parentData = folders[parentKey] ?: continue

      parentData.path = choosePreferredStoragePath(parentData.path, parentPath)
      parentData.name = leafStorageName(parentData.path)
      parentData.recursiveVideoCount += childData.recursiveVideoCount
      parentData.recursiveSize += childData.recursiveSize
      parentData.recursiveDuration += childData.recursiveDuration
      parentData.recursiveLastModified =
        maxOf(parentData.recursiveLastModified, childData.recursiveLastModified)
      parentData.recursiveNewCount += childData.recursiveNewCount
      parentData.hasDirectSubfolders = true
    }
  }

  private fun markFlattenedFolders(
    folders: MutableMap<String, FolderNode>,
    storageRootKeys: Set<String>,
  ) {
    val sortedPaths =
      folders.values
        .sortedBy { normalizeStoragePath(it.path)?.count { c -> c == '/' } ?: 0 }
        .mapNotNull { storagePathKey(it.path) }
        .distinct()
    val childIndex = indexDirectChildren(folders)

    for (pathKey in sortedPaths) {
      val node = folders[pathKey] ?: continue
      if (node.directVideoCount > 0) {
        continue
      }

      val childrenWithMedia =
        getDirectChildren(node.path, childIndex)
          .filter { it.recursiveVideoCount > 0 }

      if (childrenWithMedia.size == 1 && pathKey !in storageRootKeys) {
        node.isFlattened = true
      }
    }
  }

  /**
   * Parent key -> direct children, in map order. Replaces a full scan of every node per lookup,
   * which made flattening and tree navigation O(N^2) on large libraries.
   */
  private fun indexDirectChildren(allNodes: Map<String, FolderNode>): Map<String, List<FolderNode>> {
    val index = HashMap<String, MutableList<FolderNode>>()
    for ((key, node) in allNodes) {
      val childKey = storagePathKey(node.path) ?: continue
      val parentKey = childKey.substringBeforeLast('/', "")
      if (parentKey.isEmpty() || !key.startsWith("$parentKey/")) continue
      index.getOrPut(parentKey) { mutableListOf() }.add(node)
    }
    return index
  }

  private fun getDirectChildren(
    parentPath: String,
    childIndex: Map<String, List<FolderNode>>,
  ): List<FolderNode> {
    val parentKey = storagePathKey(parentPath) ?: return emptyList()
    return childIndex[parentKey].orEmpty()
  }

  private fun getEffectiveChildren(
    parentPath: String,
    childIndex: Map<String, List<FolderNode>>,
    remainingLevels: Int = -1,
  ): List<FolderNode> {
    val pending = ArrayDeque<Pair<FolderNode, Int>>()
    getDirectChildren(parentPath, childIndex).asReversed().forEach { pending.addLast(it to remainingLevels) }
    val result = mutableListOf<FolderNode>()

    while (pending.isNotEmpty()) {
      val (child, levels) = pending.removeLast()
      if (child.isFlattened && levels != 0) {
        val nextLevel = if (levels < 0) -1 else levels - 1
        getDirectChildren(child.path, childIndex).asReversed().forEach { pending.addLast(it to nextLevel) }
      } else {
        result += child
      }
    }

    return result
  }

  private fun toFolderData(node: FolderNode): FolderData =
    FolderData(
      path = node.path,
      name = node.name,
      videoCount = node.recursiveVideoCount,
      totalSize = node.recursiveSize,
      totalDuration = node.recursiveDuration,
      lastModified = node.recursiveLastModified,
      hasSubfolders = node.hasDirectSubfolders,
      newCount = node.recursiveNewCount,
    )

  private fun getStorageRootKeys(context: Context): Set<String> {
    val rootKeys = mutableSetOf<String>()
    storagePathKey(Environment.getExternalStorageDirectory().absolutePath)?.let(rootKeys::add)

    for (volume in StorageVolumeUtils.getExternalStorageVolumes(context)) {
      storagePathKey(StorageVolumeUtils.getVolumePath(volume))?.let(rootKeys::add)
    }

    return rootKeys
  }
}
