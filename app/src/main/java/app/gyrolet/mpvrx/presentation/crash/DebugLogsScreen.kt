/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.presentation.crash

import android.content.Context
import android.content.Intent
import android.os.Process
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import app.gyrolet.mpvrx.R
import app.gyrolet.mpvrx.preferences.AdvancedPreferences
import app.gyrolet.mpvrx.preferences.preference.collectAsState
import app.gyrolet.mpvrx.ui.browser.fab.FabPlacement
import app.gyrolet.mpvrx.ui.icons.Icon
import app.gyrolet.mpvrx.ui.icons.Icons
import app.gyrolet.mpvrx.utils.clipboard.SafeClipboard
import app.gyrolet.mpvrx.utils.logging.Log
import app.gyrolet.mpvrx.utils.media.findChildIgnoreCase
import app.gyrolet.mpvrx.utils.media.listTreeFilesSafely
import app.gyrolet.mpvrx.utils.media.openPersistedTreeDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import java.io.File
import app.gyrolet.mpvrx.presentation.components.AppDropdownMenu as DropdownMenu
import app.gyrolet.mpvrx.presentation.components.AppDropdownMenuItem as DropdownMenuItem
import app.gyrolet.mpvrx.presentation.components.AppTextField as OutlinedTextField
import app.gyrolet.mpvrx.ui.components.AppToast as Toast

private const val DEBUG_LOG_REFRESH_MS = 500L
private const val DEBUG_LOG_TAG = "MpvRxDebugLogs"
private const val DEBUG_LOG_FILE_PREFIX = "mpvrx-debug-"
private const val DEBUG_LOG_KEEP = 5
private const val SHARE_DIR_NAME = "shared_logs"

private const val CONFIG_LOG_DIR_NAME = "logs"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DebugLogsScreen(onNavigateBack: () -> Unit) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val listState = rememberLazyListState()
  val preferences = koinInject<AdvancedPreferences>()
  val logSizeMb by preferences.debugLogSizeMb.collectAsState()

  var query by remember { mutableStateOf("") }
  var selectedLevels by remember { mutableStateOf(DebugLogLevel.entries.toSet()) }
  var liveEntries by remember { mutableStateOf(AppLogBuffer.snapshot()) }
  var pausedEntries by remember { mutableStateOf<List<DebugLogEntry>?>(null) }
  var expandedEntryIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
  var isPaused by remember { mutableStateOf(false) }
  var autoScrollEnabled by remember { mutableStateOf(true) }
  var menuExpanded by remember { mutableStateOf(false) }

  LaunchedEffect(Unit) {
    Log.i(DEBUG_LOG_TAG, "Debug log viewer opened for pid=${Process.myPid()}")
  }

  // The buffer is filled as lines are logged, so nothing here can come back empty or stale. Pause
  // freezes the visible snapshot, not collection, so resuming shows everything logged meanwhile.
  // The wait after each read caps list rebuilds while mpv or a scan logs heavily.
  LaunchedEffect(Unit) {
    AppLogBuffer.revision.collect {
      liveEntries = withContext(Dispatchers.Default) { AppLogBuffer.snapshot() }
      delay(DEBUG_LOG_REFRESH_MS)
    }
  }

  val sourceEntries = pausedEntries ?: liveEntries
  val levelCounts =
    remember(sourceEntries) {
      DebugLogLevel.entries.associateWith { level -> sourceEntries.count { it.level == level } }
    }
  val filteredEntries =
    remember(sourceEntries, query, selectedLevels) {
      val needle = query.trim()
      sourceEntries.filter { entry ->
        entry.level in selectedLevels &&
          (
            needle.isEmpty() ||
              entry.level.label.contains(needle, ignoreCase = true) ||
              entry.tag.contains(needle, ignoreCase = true) ||
              entry.message.contains(needle, ignoreCase = true)
          )
      }
    }

  val isAtLatest = filteredEntries.isEmpty() || !listState.canScrollForward
  val showJumpToLatest = filteredEntries.isNotEmpty() && (!autoScrollEnabled || !isAtLatest)

  // If the user scrolls away from the bottom, stop forcing them back down on every log update.
  LaunchedEffect(listState) {
    snapshotFlow { listState.isScrollInProgress to listState.canScrollForward }
      .collectLatest { (scrolling, canScrollForward) ->
        if (scrolling && canScrollForward) {
          autoScrollEnabled = false
        } else if (!canScrollForward) {
          autoScrollEnabled = true
        }
      }
  }

  LaunchedEffect(filteredEntries.size, autoScrollEnabled, isPaused) {
    if (!isPaused && autoScrollEnabled && filteredEntries.isNotEmpty()) {
      listState.scrollToItem(filteredEntries.lastIndex)
    }
  }

  fun allCapturedText(includeDeviceInfo: Boolean = false): String =
    buildDebugLogText(
      entries = AppLogBuffer.snapshot(),
      includeDeviceInfo = includeDeviceInfo,
      maxBytes = logSizeMb.coerceIn(1, 10) * 1024 * 1024,
    )

  fun togglePause() {
    if (isPaused) {
      isPaused = false
      pausedEntries = null
    } else {
      pausedEntries = liveEntries
      isPaused = true
    }
  }

  fun clearCapturedLogs() {
    AppLogBuffer.clear()
    liveEntries = emptyList()
    pausedEntries = if (isPaused) emptyList() else null
    expandedEntryIds = emptySet()
    autoScrollEnabled = true
  }

  Scaffold(
    contentWindowInsets = FabPlacement.scaffoldInsets(),
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text(
              text = "Debug Logs",
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text =
                buildString {
                  append(if (isPaused) "Paused" else "Live")
                  append(" • ")
                  if (filteredEntries.size == sourceEntries.size) {
                    append(sourceEntries.size)
                    append(" logs")
                  } else {
                    append(filteredEntries.size)
                    append(" of ")
                    append(sourceEntries.size)
                  }
                },
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        },
        navigationIcon = {
          IconButton(onClick = onNavigateBack) {
            Icon(Icons.RoundedFilled.ArrowBack, contentDescription = "Back")
          }
        },
        actions = {
          IconButton(onClick = ::togglePause) {
            Icon(
              imageVector = if (isPaused) Icons.RoundedFilled.PlayArrow else Icons.RoundedFilled.Pause,
              contentDescription = if (isPaused) "Resume logs" else "Pause logs",
            )
          }
          Box {
            IconButton(onClick = { menuExpanded = true }) {
              Icon(Icons.RoundedFilled.MoreVert, contentDescription = "Log options")
            }
            DropdownMenu(
              expanded = menuExpanded,
              onDismissRequest = { menuExpanded = false },
            ) {
              DropdownMenuItem(
                text = { Text("Share Logs File") },
                index = 0,
                itemCount = 4,
                leadingIcon = { Icon(Icons.RoundedFilled.Share, contentDescription = null) },
                enabled = liveEntries.isNotEmpty(),
                onClick = {
                  menuExpanded = false
                  val text = allCapturedText(includeDeviceInfo = true)
                  scope.launch {
                    val file =
                      withContext(Dispatchers.IO) {
                        createDebugLogsShareFile(context, text)
                      }
                    if (file != null) {
                      shareDebugLogsFile(context, file, chooserTitle = "Share logs file")
                    } else {
                      Toast.makeText(context, "Could not prepare logs file", Toast.LENGTH_LONG).show()
                    }
                  }
                },
              )
              DropdownMenuItem(
                text = { Text(stringResource(R.string.debug_logs_save_to_config)) },
                index = 1,
                itemCount = 4,
                leadingIcon = { Icon(Icons.RoundedFilled.Download, contentDescription = null) },
                enabled = liveEntries.isNotEmpty(),
                onClick = {
                  menuExpanded = false
                  val text = allCapturedText(includeDeviceInfo = true)
                  scope.launch {
                    val configUri = preferences.mpvConfStorageUri.get()
                    if (configUri.isBlank()) {
                      Toast.makeText(context, R.string.debug_logs_config_required, Toast.LENGTH_LONG).show()
                      return@launch
                    }
                    val saved = withContext(Dispatchers.IO) { saveDebugLogsToConfigDir(context, configUri, text) }
                    val message =
                      if (saved != null) {
                        context.getString(R.string.debug_logs_config_saved, "$CONFIG_LOG_DIR_NAME/${saved.name}")
                      } else {
                        context.getString(R.string.debug_logs_config_save_failed)
                      }
                    withContext(Dispatchers.Main) {
                      Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                    }
                  }
                },
              )
              DropdownMenuItem(
                text = { Text("Copy All Logs") },
                index = 2,
                itemCount = 4,
                leadingIcon = { Icon(Icons.RoundedFilled.ContentCopy, contentDescription = null) },
                enabled = liveEntries.isNotEmpty(),
                onClick = {
                  menuExpanded = false
                  SafeClipboard.copyPlainText(
                    context = context,
                    label = "mpvrx_debug_logs",
                    text = allCapturedText(),
                  )
                },
              )
              DropdownMenuItem(
                text = { Text("Clear captured logs") },
                index = 3,
                itemCount = 4,
                leadingIcon = { Icon(Icons.RoundedFilled.Clear, contentDescription = null) },
                enabled = sourceEntries.isNotEmpty(),
                onClick = {
                  menuExpanded = false
                  clearCapturedLogs()
                },
              )
            }
          }
        },
      )
    },
    floatingActionButton = {
      AnimatedVisibility(
        visible = showJumpToLatest,
        modifier = FabPlacement.scaffoldButton(),
      ) {
        SmallFloatingActionButton(
          onClick = {
            autoScrollEnabled = true
            scope.launch {
              if (filteredEntries.isNotEmpty()) {
                listState.animateScrollToItem(filteredEntries.lastIndex)
              }
            }
          },
        ) {
          Icon(Icons.RoundedFilled.KeyboardArrowDown, contentDescription = "Jump to latest log")
        }
      }
    },
  ) { innerPadding ->
    Column(
      modifier =
        Modifier
          .fillMaxSize()
          .padding(innerPadding),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Column(
        modifier =
          Modifier
            .widthIn(max = 900.dp)
            .fillMaxSize()
            .padding(horizontal = 16.dp),
      ) {
        OutlinedTextField(
          value = query,
          onValueChange = { query = it },
          modifier = Modifier.fillMaxWidth(),
          singleLine = true,
          placeholder = { Text("Search tag or message") },
          leadingIcon = { Icon(Icons.RoundedFilled.Search, contentDescription = null) },
          trailingIcon = {
            if (query.isNotEmpty()) {
              IconButton(onClick = { query = "" }) {
                Icon(Icons.RoundedFilled.Close, contentDescription = "Clear search")
              }
            }
          },
        )

        Spacer(Modifier.height(8.dp))

        Row(
          modifier =
            Modifier
              .fillMaxWidth()
              .horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          FilterChip(
            selected = selectedLevels.size == DebugLogLevel.entries.size,
            onClick = { selectedLevels = DebugLogLevel.entries.toSet() },
            label = { Text("All ${sourceEntries.size}") },
          )
          DebugLogLevel.entries.forEach { level ->
            FilterChip(
              selected = level in selectedLevels,
              onClick = {
                selectedLevels =
                  if (level in selectedLevels) {
                    selectedLevels - level
                  } else {
                    selectedLevels + level
                  }
              },
              label = { Text("${level.label} ${levelCounts[level] ?: 0}") },
              leadingIcon = { DebugLogLevelBadge(level, compact = true) },
            )
          }
        }

        when {
          filteredEntries.isEmpty() -> {
            val hasActiveFilter = query.isNotBlank() || selectedLevels.size != DebugLogLevel.entries.size
            DebugLogMessageState(
              title =
                if (hasActiveFilter) {
                  "No matching logs"
                } else if (isPaused) {
                  "Logs paused"
                } else {
                  "Waiting for logs…"
                },
              message =
                if (hasActiveFilter) {
                  "Try clearing the search or enabling more log levels."
                } else if (isPaused) {
                  "Resume to see the latest captured entries."
                } else {
                  "Use mpvRx normally and new app logs will appear here."
                },
            )
          }
          else -> {
            LazyColumn(
              state = listState,
              modifier = Modifier.fillMaxSize(),
              contentPadding = PaddingValues(top = 10.dp, bottom = 88.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              items(
                items = filteredEntries,
                key = { entry -> entry.id },
                contentType = { entry -> entry.level },
              ) { entry ->
                DebugLogEntryCard(
                  entry = entry,
                  expanded = entry.id in expandedEntryIds,
                  onToggleExpanded = {
                    expandedEntryIds =
                      if (entry.id in expandedEntryIds) {
                        expandedEntryIds - entry.id
                      } else {
                        expandedEntryIds + entry.id
                      }
                  },
                  onCopy = {
                    SafeClipboard.copyPlainText(
                      context = context,
                      label = "mpvrx_log_entry",
                      text = formatDebugLogEntry(entry),
                    )
                  },
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun DebugLogMessageState(
  title: String,
  message: String,
) {
  Box(
    modifier = Modifier.fillMaxSize(),
    contentAlignment = Alignment.Center,
  ) {
    Column(
      modifier = Modifier.padding(32.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Text(
        text = message,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DebugLogEntryCard(
  entry: DebugLogEntry,
  expanded: Boolean,
  onToggleExpanded: () -> Unit,
  onCopy: () -> Unit,
) {
  val levelColor = debugLogLevelColor(entry.level)
  Surface(
    modifier =
      Modifier
        .fillMaxWidth()
        .animateContentSize()
        .clip(RoundedCornerShape(18.dp))
        .combinedClickable(
          onClick = onToggleExpanded,
          onLongClick = onCopy,
        ),
    shape = RoundedCornerShape(18.dp),
    color = MaterialTheme.colorScheme.surfaceContainerLow,
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        DebugLogLevelBadge(entry.level)
        Text(
          text = entry.timestamp,
          style = MaterialTheme.typography.labelMedium,
          fontFamily = FontFamily.Monospace,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (entry.tag.isNotBlank()) {
          Text(
            text = entry.tag,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = levelColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }

      Text(
        text = entry.message,
        style = MaterialTheme.typography.bodyMedium,
        fontFamily = FontFamily.Monospace,
        color = levelColor,
        maxLines = if (expanded) Int.MAX_VALUE else 4,
        overflow = TextOverflow.Ellipsis,
      )

      if (expanded) {
        Text(
          text = "pid ${entry.pid} • tid ${entry.tid} • long-press to copy",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}

@Composable
private fun DebugLogLevelBadge(
  level: DebugLogLevel,
  compact: Boolean = false,
) {
  val size = if (compact) 22.dp else 28.dp
  Surface(
    modifier = Modifier.size(size),
    shape = RoundedCornerShape(if (compact) 6.dp else 8.dp),
    color = debugLogLevelColor(level),
  ) {
    Box(contentAlignment = Alignment.Center) {
      Text(
        text = level.code,
        style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.surface,
      )
    }
  }
}

@Composable
private fun debugLogLevelColor(level: DebugLogLevel) =
  when (level) {
    DebugLogLevel.Verbose -> MaterialTheme.colorScheme.onSurfaceVariant
    DebugLogLevel.Debug -> MaterialTheme.colorScheme.secondary
    DebugLogLevel.Info -> MaterialTheme.colorScheme.primary
    DebugLogLevel.Warn -> MaterialTheme.colorScheme.tertiary
    DebugLogLevel.Error -> MaterialTheme.colorScheme.error
  }

private fun formatDebugLogEntry(entry: DebugLogEntry): String = entry.toLogLine()

private fun buildDebugLogText(
  entries: List<DebugLogEntry>,
  includeDeviceInfo: Boolean,
  maxBytes: Int,
): String {
  if (entries.isEmpty()) return ""
  val prefix =
    if (includeDeviceInfo) {
      "${CrashActivity.collectDeviceInfo()}\n\nApp log:\n"
    } else {
      ""
    }
  val logBudget = (maxBytes - prefix.toByteArray(Charsets.UTF_8).size).coerceAtLeast(0)
  return (prefix + AppLogBuffer.text(entries, logBudget)).trimEnd()
}

private fun createDebugLogsShareFile(
  context: Context,
  text: String,
): File? {
  if (text.isBlank()) return null

  return runCatching {
    val shareDirectory = File(context.cacheDir, SHARE_DIR_NAME).apply { mkdirs() }
    val file = File(shareDirectory, "$DEBUG_LOG_FILE_PREFIX${System.currentTimeMillis()}.txt")
    file.writeText(text)

    shareDirectory
      .listFiles { candidate -> candidate.isFile && candidate.name.startsWith(DEBUG_LOG_FILE_PREFIX) }
      ?.sortedByDescending(File::lastModified)
      ?.drop(DEBUG_LOG_KEEP)
      ?.forEach { candidate -> candidate.delete() }

    file
  }.getOrNull()
}

private fun shareDebugLogsFile(
  context: Context,
  file: File,
  chooserTitle: String = "Share logs file",
) {
  if (!file.isFile) return

  val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
  context.startActivity(
    Intent.createChooser(
      Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        clipData = android.content.ClipData.newRawUri(file.name, uri)
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
      },
      chooserTitle,
    ),
  )
}

/**
 * Writes the log text to a `logs` subfolder of the user-selected configuration folder.
 * Returns the written file, or null when the text was blank or could not be written.
 */
private fun saveDebugLogsToConfigDir(
  context: Context,
  configUri: String,
  text: String,
): DocumentFile? {
  if (text.isBlank()) return null

  return runCatching {
    val root =
      openPersistedTreeDocument(context, configUri, requireWrite = true)
        ?: error("Configuration folder is not writable")
    val logDirectory =
      root.findChildIgnoreCase(CONFIG_LOG_DIR_NAME) ?: root.createDirectory(CONFIG_LOG_DIR_NAME)
        ?: error("Could not create configuration logs folder")
    check(logDirectory.isDirectory && logDirectory.canWrite()) { "Configuration logs folder is not writable" }
    val file =
      logDirectory.createFile("text/plain", "$DEBUG_LOG_FILE_PREFIX${System.currentTimeMillis()}.txt")
        ?: error("Could not create debug log file")
    try {
      val output =
        context.contentResolver.openOutputStream(file.uri, "wt")
          ?: error("Could not open debug log file")
      output.bufferedWriter(Charsets.UTF_8).use { it.write(text) }
    } catch (error: Exception) {
      val _ = runCatching { file.delete() }
      throw error
    }

    listTreeFilesSafely(logDirectory)
      .filter { candidate -> candidate.isFile && candidate.name?.startsWith(DEBUG_LOG_FILE_PREFIX) == true }
      .sortedByDescending { it.name }
      .drop(DEBUG_LOG_KEEP)
      .forEach { candidate -> val _ = runCatching { candidate.delete() } }

    file
  }.onFailure { error -> Log.w(DEBUG_LOG_TAG, "Could not save debug logs to selected configuration folder", error) }
    .getOrNull()
}
