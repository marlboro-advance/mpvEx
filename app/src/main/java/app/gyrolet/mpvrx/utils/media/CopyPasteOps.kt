/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.utils.media

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.activity.result.contract.ActivityResultContract
import androidx.documentfile.provider.DocumentFile
import app.gyrolet.mpvrx.domain.media.model.Video
import app.gyrolet.mpvrx.utils.history.RecentlyPlayedOps
import app.gyrolet.mpvrx.utils.logging.Log
import app.gyrolet.mpvrx.utils.permission.PermissionUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Handles copy and move operations for video files with progress tracking.
 * Uses direct File API when available, otherwise scoped storage via MediaStore.
 */
object CopyPasteOps {
  private const val TAG = "CopyPasteOps"
  private const val BUFFER_SIZE = 8 * 1024 // 8KB buffer for file operations
  private const val PROGRESS_PUBLISH_INTERVAL_NANOS = 50_000_000L
  private const val MAX_FILENAME_ATTEMPTS = 1000

  // ============================================================================
  // Data Classes
  // ============================================================================

  data class FileOperationProgress(
    val currentFile: String = "",
    val currentFileIndex: Int = 0,
    val totalFiles: Int = 0,
    val currentFileProgress: Float = 0f,
    val overallProgress: Float = 0f,
    val bytesProcessed: Long = 0L,
    val totalBytes: Long = 0L,
    val isComplete: Boolean = false,
    val isCancelled: Boolean = false,
    val error: String? = null,
  )

  sealed class OperationType {
    object Copy : OperationType()

    object Move : OperationType()
  }

  /** Bytes a copy or move writes at its destination, and what that volume has free. */
  data class SpaceRequirement(
    val requiredBytes: Long,
    /** Null when the destination volume cannot report its free space. */
    val availableBytes: Long?,
  ) {
    val fits: Boolean get() = availableBytes == null || availableBytes >= requiredBytes
  }

  // ============================================================================
  // State Management
  // ============================================================================

  private val _operationProgress = MutableStateFlow(FileOperationProgress())
  val operationProgress: StateFlow<FileOperationProgress> = _operationProgress.asStateFlow()

  @Volatile private var lastProgressPublishNanos = 0L

  private val isCancelled = AtomicBoolean(false)

  // ============================================================================
  // Permission Check
  // ============================================================================

  /**
   * Check if MANAGE_EXTERNAL_STORAGE permission is granted
   */
  fun hasManageStoragePermission(): Boolean =
    if (app.gyrolet.mpvrx.BuildConfig.SCOPED_STORAGE_ONLY && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      false
    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      Environment.isExternalStorageManager()
    } else {
      true // Pre-Android 11 devices don't need this permission
    }

  /**
   * Check if we can use direct file operations
   * Play Store flavor uses scoped/SAF path; other flavors keep classic direct file behavior.
   */
  fun canUseDirectFileOperations(): Boolean = hasManageStoragePermission()

  // ============================================================================
  // Operation Control
  // ============================================================================

  /**
   * Cancel the current operation
   */
  fun cancelOperation() {
    isCancelled.set(true)
  }

  /**
   * Reset the cancellation flag and progress
   */
  fun resetOperation() {
    isCancelled.set(false)
    _operationProgress.value = FileOperationProgress()
  }

  // ============================================================================
  // Public API - Copy Files
  // ============================================================================

  /**
   * Copy files to a destination folder
   */
  suspend fun copyFiles(
    context: Context,
    videos: List<Video>,
    destinationPath: String,
  ): Result<Unit> =
    withContext(Dispatchers.IO) {
      try {
        // Validate inputs
        if (videos.isEmpty()) {
          return@withContext Result.failure(IllegalArgumentException("No files to copy"))
        }
        val space = spaceRequirement(videos, destinationPath, OperationType.Copy)
        if (!space.fits) return@withContext notEnoughSpace(context, space)

        val copiedFilePaths =
          if (canUseDirectFileOperations()) {
            resetOperation()

            // Validate and prepare destination
            val destDir =
              prepareDestinationDirectory(destinationPath)
                ?: return@withContext Result.failure(
                  IOException("Failed to create destination directory: $destinationPath"),
                )

            // Filter valid source files
            val validVideos =
              videos.filter { video ->
                val sourceFile = File(video.path)
                if (!sourceFile.exists()) {
                  Log.w(TAG, "Source file does not exist, skipping: ${video.path}")
                  false
                } else if (sourceFile.parent == destDir.absolutePath) {
                  Log.w(TAG, "Source and destination are the same, skipping: ${video.displayName}")
                  false
                } else {
                  true
                }
              }

            if (validVideos.isEmpty()) {
              return@withContext Result.failure(
                IllegalArgumentException("No valid files to copy"),
              )
            }

            val totalBytes = validVideos.sumOf { it.size }
            performCopyOperation(validVideos, destDir, totalBytes)
          } else {
            performScopedCopyOperation(context, videos, destinationPath)
          }

        MediaLibraryEvents.notifyChanged()
        triggerMediaScan(context, copiedFilePaths)
        Log.d(TAG, "Copy operation completed successfully. Copied ${copiedFilePaths.size} files")
        Result.success(Unit)
      } catch (e: Exception) {
        Log.e(TAG, "Copy operation failed: ${e.message}", e)
        _operationProgress.value =
          _operationProgress.value.copy(
            error = e.message ?: "Unknown error occurred",
          )
        Result.failure(e)
      }
    }

  // ============================================================================
  // Public API - Move Files
  // ============================================================================

  /**
   * Move files to a destination folder
   */
  suspend fun moveFiles(
    context: Context,
    videos: List<Video>,
    destinationPath: String,
    onMoved: (Video) -> Unit = {},
  ): Result<Unit> =
    withContext(Dispatchers.IO) {
      val completedDirectPaths = mutableListOf<String>()
      try {
        // Validate inputs
        if (videos.isEmpty()) {
          return@withContext Result.failure(IllegalArgumentException("No files to move"))
        }
        val space = spaceRequirement(videos, destinationPath, OperationType.Move)
        if (!space.fits) return@withContext notEnoughSpace(context, space)

        val movedFilePaths =
          if (canUseDirectFileOperations()) {
            resetOperation()

            // Validate and prepare destination
            val destDir =
              prepareDestinationDirectory(destinationPath)
                ?: return@withContext Result.failure(
                  IOException("Failed to create destination directory: $destinationPath"),
                )

            // Filter valid source files
            val validVideos =
              videos.filter { video ->
                val sourceFile = File(video.path)
                if (!sourceFile.exists()) {
                  Log.w(TAG, "Source file does not exist, skipping: ${video.path}")
                  false
                } else if (sourceFile.parent == destDir.absolutePath) {
                  Log.w(TAG, "Source and destination are the same, skipping: ${video.displayName}")
                  false
                } else {
                  true
                }
              }

            if (validVideos.isEmpty()) {
              return@withContext Result.failure(
                IllegalArgumentException("No valid files to move"),
              )
            }

            val totalBytes = validVideos.sumOf { it.size }

            // Perform move operation
            performMoveOperation(validVideos, destDir, totalBytes) { video, newPath ->
              completedDirectPaths += newPath
              withContext(NonCancellable) {
                RecentlyPlayedOps.onVideoRenamed(video.path, newPath)
                PlaybackStateOps.onVideoRenamed(video.path, newPath)
              }
              onMoved(video)
            }
          } else {
            performScopedMoveOperation(context, videos, destinationPath, onMoved)
          }

        MediaLibraryEvents.notifyChanged()
        triggerMediaScan(context, movedFilePaths)
        Log.d(TAG, "Move operation completed successfully. Moved ${movedFilePaths.size} files")
        Result.success(Unit)
      } catch (e: Exception) {
        if (completedDirectPaths.isNotEmpty()) {
          MediaLibraryEvents.notifyChanged()
          triggerMediaScan(context, completedDirectPaths)
        }
        Log.e(TAG, "Move operation failed: ${e.message}", e)
        _operationProgress.value =
          _operationProgress.value.copy(
            error = e.message ?: "Unknown error occurred",
          )
        Result.failure(e)
      }
    }

  /**
   * Copy files to a SAF tree Uri (Play Store-safe, supports arbitrary user-picked folders).
   */
  suspend fun copyFilesToTreeUri(
    context: Context,
    videos: List<Video>,
    destinationTreeUri: Uri,
  ): Result<Unit> =
    withContext(Dispatchers.IO) {
      try {
        if (videos.isEmpty()) {
          return@withContext Result.failure(IllegalArgumentException("No files to copy"))
        }
        val space = spaceRequirement(context, videos, destinationTreeUri)
        if (!space.fits) return@withContext notEnoughSpace(context, space)

        resetOperation()
        val copiedUris = performTreeCopyOperation(context, videos, destinationTreeUri)
        MediaLibraryEvents.notifyChanged()
        Log.d(TAG, "Copy (tree) completed successfully. Copied ${copiedUris.size} files")
        Result.success(Unit)
      } catch (e: Exception) {
        Log.e(TAG, "Copy (tree) failed: ${e.message}", e)
        _operationProgress.value =
          _operationProgress.value.copy(
            error = e.message ?: "Unknown error occurred",
          )
        Result.failure(e)
      }
    }

  /**
   * Move files to a SAF tree Uri (copy + delete source).
   */
  suspend fun moveFilesToTreeUri(
    context: Context,
    videos: List<Video>,
    destinationTreeUri: Uri,
    onMoved: (Video) -> Unit = {},
  ): Result<Unit> =
    withContext(Dispatchers.IO) {
      try {
        if (videos.isEmpty()) {
          return@withContext Result.failure(IllegalArgumentException("No files to move"))
        }
        val space = spaceRequirement(context, videos, destinationTreeUri)
        if (!space.fits) return@withContext notEnoughSpace(context, space)

        resetOperation()
        val copiedUris =
          performTreeCopyOperation(
            context,
            videos,
            destinationTreeUri,
            completeOnCopy = !app.gyrolet.mpvrx.BuildConfig.SCOPED_STORAGE_ONLY,
          )

        // Delete all source files in a single batch to show one permission dialog
        checkCancellation()
        val moved = mutableListOf<Video>()
        val (deleted, failed) =
          if (app.gyrolet.mpvrx.BuildConfig.SCOPED_STORAGE_ONLY) {
            PermissionUtils.StorageOps.deleteScopedVideosForMove(context, videos) {
              moved += it
              onMoved(it)
            }
          } else {
            PermissionUtils.StorageOps.deleteVideos(context, videos, onMoved)
          }
        if (app.gyrolet.mpvrx.BuildConfig.SCOPED_STORAGE_ONLY) {
          moved.forEach { video ->
            val newUri = copiedUris[videos.indexOf(video)]
            val newName = DocumentFile.fromSingleUri(context, newUri)?.name ?: video.displayName
            PlaybackStateOps.onScopedVideoRenamed(video, newUri.toString(), newUri, newName)
          }
          MediaLibraryEvents.notifyChanged()
        }
        if (deleted != videos.size || failed > 0) {
          throw IOException("Failed to delete source files after move: deleted=$deleted, failed=$failed")
        }

        val historyUpdates = mutableListOf<Pair<String, String>>()
        videos.forEachIndexed { index, video ->
          val newPath = copiedUris.getOrNull(index)?.toString() ?: video.path
          historyUpdates.add(video.path to newPath)
        }

        if (!app.gyrolet.mpvrx.BuildConfig.SCOPED_STORAGE_ONLY) {
          historyUpdates.forEach { (oldPath, newPath) ->
            RecentlyPlayedOps.onVideoRenamed(oldPath, newPath)
            PlaybackStateOps.onVideoRenamed(oldPath, newPath)
          }
        }

        MediaLibraryEvents.notifyChanged()
        if (app.gyrolet.mpvrx.BuildConfig.SCOPED_STORAGE_ONLY) {
          _operationProgress.value = _operationProgress.value.copy(isComplete = true)
        }
        Log.d(TAG, "Move (tree) completed successfully. Moved ${videos.size} files")
        Result.success(Unit)
      } catch (e: Exception) {
        Log.e(TAG, "Move (tree) failed: ${e.message}", e)
        _operationProgress.value =
          _operationProgress.value.copy(
            error = e.message ?: "Unknown error occurred",
          )
        Result.failure(e)
      }
    }

  // ============================================================================
  // Private Helper - Directory Operations
  // ============================================================================

  private fun uniqueDocumentName(
    parent: DocumentFile,
    baseName: String,
  ): String {
    if (parent.findFile(baseName) == null) return baseName

    val name = baseName.substringBeforeLast('.', baseName)
    val extension = baseName.substringAfterLast('.', "")

    for (counter in 1..MAX_FILENAME_ATTEMPTS) {
      val candidate =
        if (extension.isNotEmpty() && name != baseName) {
          "${name}_$counter.$extension"
        } else {
          "${baseName}_$counter"
        }
      if (parent.findFile(candidate) == null) {
        return candidate
      }
    }
    throw IOException("Could not generate unique filename after $MAX_FILENAME_ATTEMPTS attempts")
  }

  private fun performTreeCopyOperation(
    context: Context,
    videos: List<Video>,
    destinationTreeUri: Uri,
    completeOnCopy: Boolean = true,
  ): List<Uri> {
    val destinationRoot =
      DocumentFile.fromTreeUri(context, destinationTreeUri)
        ?: throw IOException("Unable to access destination folder")

    val totalBytes = videos.sumOf { it.size.coerceAtLeast(0L) }
    val copiedUris = mutableListOf<Uri>()
    var processedBytes = 0L

    _operationProgress.value =
      FileOperationProgress(
        totalFiles = videos.size,
        totalBytes = totalBytes,
      )

    videos.forEachIndexed { index, video ->
      checkCancellation()
      val uniqueName = uniqueDocumentName(destinationRoot, video.displayName)
      val mime = video.mimeType.ifBlank { "video/*" }
      val destFile =
        destinationRoot.createFile(mime, uniqueName)
          ?: throw IOException("Failed to create destination file for ${video.displayName}")

      updateProgress(
        currentFile = video.displayName,
        currentFileIndex = index + 1,
        totalFiles = videos.size,
        currentFileProgress = 0f,
        bytesProcessed = processedBytes,
        totalBytes = totalBytes,
      )

      try {
        context.contentResolver.openInputStream(video.uri).use { input ->
          if (input == null) {
            throw IOException("Could not open source stream for ${video.displayName}")
          }
          context.contentResolver.openOutputStream(destFile.uri, "w").use { output ->
            if (output == null) {
              throw IOException("Could not open destination stream for ${video.displayName}")
            }

            val buffer = ByteArray(BUFFER_SIZE)
            var copiedForFile = 0L
            var read: Int
            while (input.read(buffer).also { read = it } != -1) {
              checkCancellation()
              output.write(buffer, 0, read)
              copiedForFile += read
              val progress = if (video.size > 0) copiedForFile.toFloat() / video.size else 0f
              updateProgress(
                currentFile = video.displayName,
                currentFileIndex = index + 1,
                totalFiles = videos.size,
                currentFileProgress = progress.coerceIn(0f, 1f),
                bytesProcessed = processedBytes + copiedForFile,
                totalBytes = totalBytes,
              )
            }
            output.flush()
          }
        }
      } catch (e: Exception) {
        destFile.delete()
        throw e
      }

      copiedUris.add(destFile.uri)
      processedBytes += video.size.coerceAtLeast(0L)
      Log.d(TAG, "✓ Copied (tree): ${video.displayName} -> $uniqueName")
    }

    _operationProgress.value =
      _operationProgress.value.copy(
        isComplete = completeOnCopy,
        overallProgress = 1f,
        bytesProcessed = totalBytes,
      )

    return copiedUris
  }

  private fun toMediaStoreRelativePath(destinationPath: String): String? {
    val primaryRoot = Environment.getExternalStorageDirectory().absolutePath
    if (!destinationPath.startsWith(primaryRoot)) return null
    val relative = destinationPath.removePrefix(primaryRoot).trimStart(File.separatorChar)
    if (relative.isBlank()) return null
    return if (relative.endsWith("/")) relative else "$relative/"
  }

  private fun resolveOutputPath(
    relativePath: String,
    displayName: String,
  ): String = File(Environment.getExternalStorageDirectory(), relativePath + displayName).absolutePath

  private fun uniqueDisplayNameForRelativePath(
    context: Context,
    baseDisplayName: String,
    relativePath: String,
  ): String {
    val name = baseDisplayName.substringBeforeLast('.', baseDisplayName)
    val extension = baseDisplayName.substringAfterLast('.', "")

    fun candidateName(index: Int): String {
      if (index == 0) return baseDisplayName
      return if (extension.isNotEmpty() && name != baseDisplayName) {
        "${name}_$index.$extension"
      } else {
        "${baseDisplayName}_$index"
      }
    }

    for (index in 0..MAX_FILENAME_ATTEMPTS) {
      val candidate = candidateName(index)
      val projection = arrayOf(MediaStore.MediaColumns._ID)
      val selection =
        "${MediaStore.MediaColumns.RELATIVE_PATH}=? AND ${MediaStore.MediaColumns.DISPLAY_NAME}=?"
      val selectionArgs = arrayOf(relativePath, candidate)

      val exists =
        context.contentResolver
          .query(
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            projection,
            selection,
            selectionArgs,
            null,
          )?.use { it.moveToFirst() } == true

      if (!exists) return candidate
    }

    throw IOException("Could not generate unique filename after $MAX_FILENAME_ATTEMPTS attempts")
  }

  private fun performScopedCopyOperation(
    context: Context,
    videos: List<Video>,
    destinationPath: String,
  ): List<String> {
    resetOperation()

    val relativePath =
      toMediaStoreRelativePath(destinationPath)
        ?: throw IOException("Destination must be in primary shared storage for scoped copy")

    val validVideos =
      videos.filter { video ->
        val sameDir = File(video.path).parent == destinationPath
        if (sameDir) {
          Log.w(TAG, "Source and destination are the same, skipping: ${video.displayName}")
          false
        } else {
          true
        }
      }

    if (validVideos.isEmpty()) {
      throw IllegalArgumentException("No valid files to copy")
    }

    val totalBytes = validVideos.sumOf { it.size.coerceAtLeast(0L) }
    val copiedFilePaths = mutableListOf<String>()
    var processedBytes = 0L

    _operationProgress.value =
      FileOperationProgress(
        totalFiles = validVideos.size,
        totalBytes = totalBytes,
      )

    validVideos.forEachIndexed { index, video ->
      checkCancellation()

      val uniqueName = uniqueDisplayNameForRelativePath(context, video.displayName, relativePath)
      val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
      val values =
        ContentValues().apply {
          put(MediaStore.MediaColumns.DISPLAY_NAME, uniqueName)
          put(MediaStore.MediaColumns.MIME_TYPE, video.mimeType.ifBlank { "video/*" })
          put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
          put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

      updateProgress(
        currentFile = video.displayName,
        currentFileIndex = index + 1,
        totalFiles = validVideos.size,
        currentFileProgress = 0f,
        bytesProcessed = processedBytes,
        totalBytes = totalBytes,
      )

      val insertedUri =
        context.contentResolver.insert(collection, values)
          ?: throw IOException("Failed to create destination item for ${video.displayName}")

      try {
        context.contentResolver.openInputStream(video.uri).use { input ->
          if (input == null) {
            throw IOException("Could not open source stream for ${video.displayName}")
          }
          context.contentResolver.openOutputStream(insertedUri, "w").use { output ->
            if (output == null) {
              throw IOException("Could not open destination stream for ${video.displayName}")
            }

            val buffer = ByteArray(BUFFER_SIZE)
            var copiedForFile = 0L
            var read: Int
            while (input.read(buffer).also { read = it } != -1) {
              checkCancellation()
              output.write(buffer, 0, read)
              copiedForFile += read
              val progress = if (video.size > 0) copiedForFile.toFloat() / video.size else 0f
              updateProgress(
                currentFile = video.displayName,
                currentFileIndex = index + 1,
                totalFiles = validVideos.size,
                currentFileProgress = progress.coerceIn(0f, 1f),
                bytesProcessed = processedBytes + copiedForFile,
                totalBytes = totalBytes,
              )
            }
            output.flush()
          }
        }

        ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }.also {
          context.contentResolver.update(insertedUri, it, null, null)
        }

        val newPath = resolveOutputPath(relativePath, uniqueName)
        copiedFilePaths.add(newPath)
        processedBytes += video.size.coerceAtLeast(0L)
        Log.d(TAG, "✓ Copied (scoped): ${video.displayName} -> $uniqueName")
      } catch (e: Exception) {
        context.contentResolver.delete(insertedUri, null, null)
        throw e
      }
    }

    _operationProgress.value =
      _operationProgress.value.copy(
        isComplete = true,
        overallProgress = 1f,
        bytesProcessed = totalBytes,
      )

    return copiedFilePaths
  }

  private suspend fun performScopedMoveOperation(
    context: Context,
    videos: List<Video>,
    destinationPath: String,
    onMoved: (Video) -> Unit,
  ): List<String> {
    val movedPaths = performScopedCopyOperation(context, videos, destinationPath)

    val contentUrisToDelete =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        videos
          .filter { it.uri.scheme == "content" }
          .map { it.uri }
      } else {
        emptyList()
      }

    if (contentUrisToDelete.isNotEmpty()) {
      val granted = PermissionUtils.requestScopedDeleteAccess(context, contentUrisToDelete)
      if (!granted) {
        throw IOException("Move cancelled: source delete permission denied")
      }
    }

    videos.forEachIndexed { index, video ->
      val deleted =
        if (video.uri.scheme == "content") {
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            true
          } else {
            context.contentResolver.delete(video.uri, null, null) > 0
          }
        } else {
          val sourceFile = File(video.path)
          !sourceFile.exists() || sourceFile.delete()
        }

      if (!deleted) {
        throw IOException("Failed to delete source after move: ${video.displayName}")
      }
      onMoved(video)

      val newPath = movedPaths.getOrNull(index)
      if (newPath != null) {
        RecentlyPlayedOps.onVideoRenamed(video.path, newPath)
        PlaybackStateOps.onVideoRenamed(video.path, newPath)
      }
    }

    return movedPaths
  }

  private fun prepareDestinationDirectory(path: String): File? {
    return try {
      val dir = File(path)

      if (dir.exists()) {
        if (!dir.isDirectory) {
          Log.e(TAG, "Destination exists but is not a directory: $path")
          return null
        }
        if (!dir.canWrite()) {
          Log.e(TAG, "Destination directory is not writable: $path")
          return null
        }
      } else {
        val created = dir.mkdirs()
        Log.d(TAG, "Created destination directory: $created at $path")
        if (!created) {
          return null
        }
      }

      dir
    } catch (e: Exception) {
      Log.e(TAG, "Error preparing destination directory: ${e.message}", e)
      null
    }
  }

  // ============================================================================
  // Space Check
  // ============================================================================

  /**
   * A direct move within one storage volume is a rename and writes nothing. Every other copy or
   * move writes full copies first; scoped and system-picker moves delete their sources afterwards.
   */
  fun spaceRequirement(
    videos: List<Video>,
    destinationPath: String,
    operationType: OperationType,
  ): SpaceRequirement {
    val destination = nearestExistingDirectory(File(destinationPath))
    val renameDevice =
      if (operationType is OperationType.Move && canUseDirectFileOperations()) destination?.let(::deviceId) else null
    val requiredBytes =
      videos.sumOf { video ->
        val source = File(video.path)
        when {
          source.parent == destinationPath -> 0L
          renameDevice != null && deviceId(source) == renameDevice -> 0L
          else -> video.size.coerceAtLeast(0L)
        }
      }
    return SpaceRequirement(requiredBytes, destination?.let(::availableBytes))
  }

  /** Space needed to write [videos] into a folder chosen with the system folder picker. */
  fun spaceRequirement(
    context: Context,
    videos: List<Video>,
    destinationTreeUri: Uri,
  ): SpaceRequirement =
    SpaceRequirement(videos.sumOf { it.size.coerceAtLeast(0L) }, availableBytes(context, destinationTreeUri))

  private fun nearestExistingDirectory(file: File): File? {
    var current: File? = file.absoluteFile
    while (current != null && !current.isDirectory) current = current.parentFile
    return current
  }

  private fun deviceId(file: File): Long? =
    runCatching {
      android.system.Os
        .stat(file.absolutePath)
        .st_dev
    }.getOrNull()

  private fun availableBytes(directory: File): Long? =
    runCatching { StatFs(directory.absolutePath).availableBytes }.getOrNull()

  private fun availableBytes(
    context: Context,
    treeUri: Uri,
  ): Long? {
    val authority = treeUri.authority ?: return null
    val rootId =
      runCatching { DocumentsContract.getTreeDocumentId(treeUri).substringBefore(':') }.getOrNull() ?: return null
    val reported =
      runCatching {
        context.contentResolver
          .query(
            DocumentsContract.buildRootsUri(authority),
            arrayOf(DocumentsContract.Root.COLUMN_ROOT_ID, DocumentsContract.Root.COLUMN_AVAILABLE_BYTES),
            null,
            null,
            null,
          )?.use { cursor ->
            var bytes: Long? = null
            while (bytes == null && cursor.moveToNext()) {
              if (cursor.getString(0) == rootId && !cursor.isNull(1)) bytes = cursor.getLong(1)
            }
            bytes
          }
      }.getOrNull()
    if (reported != null && reported >= 0L) return reported
    // Providers that omit the column still expose a real volume for path-based storage.
    if (!isPathBasedDocumentAuthority(authority)) return null
    val volumeRoot = if (rootId == "primary") Environment.getExternalStorageDirectory() else File("/storage", rootId)
    return availableBytes(volumeRoot)
  }

  private fun notEnoughSpace(
    context: Context,
    space: SpaceRequirement,
  ): Result<Unit> {
    val message =
      context.getString(
        app.gyrolet.mpvrx.R.string.file_op_not_enough_space,
        formatBytes(space.requiredBytes),
        formatBytes(space.availableBytes ?: 0L),
      )
    Log.w(TAG, message)
    isCancelled.set(false)
    _operationProgress.value = FileOperationProgress(error = message)
    return Result.failure(IOException(message))
  }

  // ============================================================================
  // Private Helper - Copy Operation
  // ============================================================================

  private fun performCopyOperation(
    videos: List<Video>,
    destDir: File,
    totalBytes: Long,
  ): List<String> {
    val copiedFilePaths = mutableListOf<String>()
    var processedBytes = 0L

    _operationProgress.value =
      FileOperationProgress(
        totalFiles = videos.size,
        totalBytes = totalBytes,
      )

    videos.forEachIndexed { index, video ->
      checkCancellation()

      val sourceFile = File(video.path)
      val finalDestFile = getUniqueFileName(File(destDir, video.displayName))

      updateProgress(
        currentFile = video.displayName,
        currentFileIndex = index + 1,
        totalFiles = videos.size,
        currentFileProgress = 0f,
        bytesProcessed = processedBytes,
        totalBytes = totalBytes,
      )

      // Copy the file with progress tracking
      copyFileWithProgress(sourceFile, finalDestFile, video.size) { progress ->
        updateProgress(
          currentFile = video.displayName,
          currentFileIndex = index + 1,
          totalFiles = videos.size,
          currentFileProgress = progress,
          bytesProcessed = processedBytes + (video.size * progress).toLong(),
          totalBytes = totalBytes,
        )
      }

      copiedFilePaths.add(finalDestFile.absolutePath)
      processedBytes += video.size

      Log.d(TAG, "✓ Copied: ${video.displayName} -> ${finalDestFile.name}")
    }

    _operationProgress.value =
      _operationProgress.value.copy(
        isComplete = true,
        overallProgress = 1f,
        bytesProcessed = totalBytes,
      )

    return copiedFilePaths
  }

  // ============================================================================
  // Private Helper - Move Operation
  // ============================================================================

  private suspend fun performMoveOperation(
    videos: List<Video>,
    destDir: File,
    totalBytes: Long,
    onMoved: suspend (Video, String) -> Unit,
  ): List<String> {
    val movedFilePaths = mutableListOf<String>()
    var processedBytes = 0L

    _operationProgress.value =
      FileOperationProgress(
        totalFiles = videos.size,
        totalBytes = totalBytes,
      )

    videos.forEachIndexed { index, video ->
      checkCancellation()

      val sourceFile = File(video.path)
      val finalDestFile = getUniqueFileName(File(destDir, video.displayName))

      updateProgress(
        currentFile = video.displayName,
        currentFileIndex = index + 1,
        totalFiles = videos.size,
        currentFileProgress = 0f,
        bytesProcessed = processedBytes,
        totalBytes = totalBytes,
      )

      // Try direct move first (faster if same filesystem)
      val moved = tryDirectMove(sourceFile, finalDestFile)

      if (!moved) {
        // Fall back to copy + delete
        moveViaCopyAndDelete(
          sourceFile,
          finalDestFile,
          video.size,
          processedBytes,
          totalBytes,
          video.displayName,
          index + 1,
          videos.size,
        )
      }

      // Verify move success
      if (!finalDestFile.exists()) {
        throw IOException("Move failed: destination file not found for ${video.displayName}")
      }
      onMoved(video, finalDestFile.absolutePath)

      movedFilePaths.add(finalDestFile.absolutePath)
      processedBytes += video.size

      updateProgress(
        currentFile = video.displayName,
        currentFileIndex = index + 1,
        totalFiles = videos.size,
        currentFileProgress = 1f,
        bytesProcessed = processedBytes,
        totalBytes = totalBytes,
      )

      Log.d(TAG, "✓ Moved: ${video.displayName} -> ${finalDestFile.name}")
    }

    _operationProgress.value =
      _operationProgress.value.copy(
        isComplete = true,
        overallProgress = 1f,
        bytesProcessed = totalBytes,
      )

    return movedFilePaths
  }

  private fun tryDirectMove(
    source: File,
    destination: File,
  ): Boolean =
    try {
      val success = source.renameTo(destination)
      if (success && destination.exists()) {
        Log.d(TAG, "✓ Direct move successful: ${source.name}")
        true
      } else {
        Log.d(TAG, "Direct move failed, will use copy+delete: ${source.name}")
        false
      }
    } catch (e: Exception) {
      Log.w(TAG, "Direct move threw exception: ${e.message}")
      false
    }

  private fun moveViaCopyAndDelete(
    source: File,
    destination: File,
    fileSize: Long,
    processedBytes: Long,
    totalBytes: Long,
    fileName: String,
    currentIndex: Int,
    totalFiles: Int,
  ) {
    // Copy with progress
    copyFileWithProgress(source, destination, fileSize) { progress ->
      updateProgress(
        currentFile = fileName,
        currentFileIndex = currentIndex,
        totalFiles = totalFiles,
        currentFileProgress = progress,
        bytesProcessed = processedBytes + (fileSize * progress).toLong(),
        totalBytes = totalBytes,
      )
    }

    // Verify copy
    if (!destination.exists() || destination.length() != source.length()) {
      destination.delete() // Clean up partial copy
      throw IOException("Copy verification failed for: $fileName")
    }

    // Delete source
    if (!source.delete() && source.exists()) {
      if (!destination.delete()) Log.w(TAG, "Could not roll back copied file: ${destination.absolutePath}")
      throw IOException("Could not remove original after copy: ${source.name}; move was not completed")
    }
  }

  // ============================================================================
  // Private Helper - File Operations
  // ============================================================================

  private fun copyFileWithProgress(
    source: File,
    destination: File,
    fileSize: Long,
    onProgress: (Float) -> Unit,
  ) {
    if (!source.exists()) {
      throw IOException("Source file does not exist: ${source.path}")
    }

    if (!source.canRead()) {
      throw IOException("Source file is not readable: ${source.path}")
    }

    try {
      FileInputStream(source).use { input ->
        FileOutputStream(destination).use { output ->
          val buffer = ByteArray(BUFFER_SIZE)
          var bytesCopied = 0L
          var bytesRead: Int

          while (input.read(buffer).also { bytesRead = it } != -1) {
            checkCancellation()

            output.write(buffer, 0, bytesRead)
            bytesCopied += bytesRead

            val progress = if (fileSize > 0) bytesCopied.toFloat() / fileSize else 1f
            onProgress(progress.coerceIn(0f, 1f))
          }

          output.flush()
        }
      }

      // Preserve file timestamp
      destination.setLastModified(source.lastModified())
    } catch (e: Exception) {
      destination.delete() // Clean up on error
      throw e
    }
  }

  private fun getUniqueFileName(file: File): File {
    if (!file.exists()) return file

    val name = file.nameWithoutExtension
    val extension = file.extension
    val parent = file.parentFile ?: return file

    for (counter in 1..MAX_FILENAME_ATTEMPTS) {
      val newName =
        if (extension.isNotEmpty()) {
          "${name}_$counter.$extension"
        } else {
          "${name}_$counter"
        }
      val newFile = File(parent, newName)
      if (!newFile.exists()) {
        return newFile
      }
    }

    throw IOException("Could not generate unique filename after $MAX_FILENAME_ATTEMPTS attempts")
  }

  // ============================================================================
  // Private Helper - Progress & State
  // ============================================================================

  private fun updateProgress(
    currentFile: String,
    currentFileIndex: Int,
    totalFiles: Int,
    currentFileProgress: Float,
    bytesProcessed: Long,
    totalBytes: Long,
  ) {
    // Copies report every buffer. Publishing each one allocated a snapshot per 8 KB and recomposed
    // the screens observing it every frame; a new or finished file still shows at once.
    val published = _operationProgress.value
    val now = System.nanoTime()
    if (currentFileIndex == published.currentFileIndex &&
      (currentFileProgress < 1f || published.currentFileProgress >= 1f) &&
      now - lastProgressPublishNanos < PROGRESS_PUBLISH_INTERVAL_NANOS
    ) {
      return
    }
    lastProgressPublishNanos = now
    val overallProgress = if (totalBytes > 0) bytesProcessed.toFloat() / totalBytes else 0f

    _operationProgress.value =
      published.copy(
        currentFile = currentFile,
        currentFileIndex = currentFileIndex,
        totalFiles = totalFiles,
        currentFileProgress = currentFileProgress.coerceIn(0f, 1f),
        overallProgress = overallProgress.coerceIn(0f, 1f),
        bytesProcessed = bytesProcessed,
        totalBytes = totalBytes,
      )
  }

  private fun checkCancellation() {
    if (isCancelled.get()) {
      _operationProgress.value =
        _operationProgress.value.copy(
          isCancelled = true,
          error = "Operation cancelled by user",
        )
      throw IOException("Operation cancelled by user")
    }
  }

  // ============================================================================
  // Private Helper - Media Scanning
  // ============================================================================

  private fun triggerMediaScan(
    context: Context,
    filePaths: List<String>,
  ) {
    if (filePaths.isEmpty()) return

    try {
      Log.d(TAG, "Triggering media scan for ${filePaths.size} files...")
      android.media.MediaScannerConnection.scanFile(
        context,
        filePaths.toTypedArray(),
        null,
        null,
      )
    } catch (e: Exception) {
      Log.w(TAG, "Media scan failed: ${e.message}")
      // Don't throw - the file operation succeeded
    }
  }

  // ============================================================================
  // Utility Functions
  // ============================================================================

  /**
   * Format bytes to human-readable string
   */
  fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return "%.2f KB".format(kb)
    val mb = kb / 1024.0
    if (mb < 1024) return "%.2f MB".format(mb)
    val gb = mb / 1024.0
    return "%.2f GB".format(gb)
  }
}

/**
 * Custom ActivityResultContract for opening document tree picker.
 *
 * Behavior:
 * - Always starts at the primary external storage root location by explicitly
 *   setting EXTRA_INITIAL_URI to the root URI. This ensures the picker doesn't
 *   remember the last position, providing a consistent user experience.
 *
 * Usage:
 * ```
 * val launcher = rememberLauncherForActivityResult(OpenDocumentTreeContract()) { uri ->
 *   // Handle selected URI
 * }
 * launcher.launch(null) // Always pass null
 * ```
 */
class OpenDocumentTreeContract : ActivityResultContract<Uri?, Uri?>() {
  override fun createIntent(
    context: Context,
    input: Uri?,
  ): Intent {
    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)

    // Always start at root by setting EXTRA_INITIAL_URI to the primary external storage root
    // This prevents the picker from remembering the last location
    // Use the primary external storage root URI to force starting at root
    val rootUri =
      DocumentsContract.buildRootUri(
        "com.android.externalstorage.documents",
        "primary",
      )
    intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, rootUri)

    return intent
  }

  override fun parseResult(
    resultCode: Int,
    intent: Intent?,
  ): Uri? = intent?.data
}
