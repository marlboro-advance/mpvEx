/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.ui.preferences

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import app.gyrolet.mpvrx.R
import app.gyrolet.mpvrx.preferences.AdvancedPreferences
import app.gyrolet.mpvrx.preferences.preference.collectAsState
import app.gyrolet.mpvrx.presentation.Screen
import app.gyrolet.mpvrx.ui.editor.MpvHelpScreen
import app.gyrolet.mpvrx.ui.editor.MpvScriptEditor
import app.gyrolet.mpvrx.ui.icons.Icon
import app.gyrolet.mpvrx.ui.icons.Icons
import app.gyrolet.mpvrx.ui.player.MpvConfigCache
import app.gyrolet.mpvrx.ui.tv.tvContentFocus
import app.gyrolet.mpvrx.ui.utils.LocalBackStack
import app.gyrolet.mpvrx.ui.utils.navigateTo
import app.gyrolet.mpvrx.ui.utils.popSafely
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.koin.compose.koinInject
import java.io.File
import app.gyrolet.mpvrx.presentation.components.AppAlertDialog as AlertDialog
import app.gyrolet.mpvrx.presentation.components.AppDialogTextButton as TextButton
import app.gyrolet.mpvrx.ui.components.AppToast as Toast

@Serializable
data class ConfigEditorScreen(
  val configType: ConfigType,
) : Screen {
  enum class ConfigType {
    MPV_CONF,
    INPUT_CONF,
  }

  @OptIn(ExperimentalMaterial3Api::class)
  @Composable
  override fun Content() {
    val context = LocalContext.current
    val backStack = LocalBackStack.current
    val preferences = koinInject<AdvancedPreferences>()
    val mpvConfigCache = koinInject<MpvConfigCache>()
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    fun dismissKeyboard() {
      focusManager.clearFocus(force = true)
      keyboardController?.hide()
    }

    val (fileName, initialValue) =
      when (configType) {
        ConfigType.MPV_CONF -> "mpv.conf" to preferences.mpvConf.get()
        ConfigType.INPUT_CONF -> "input.conf" to preferences.inputConf.get()
      }
    val screenTitle =
      when (configType) {
        ConfigType.MPV_CONF -> "Edit mpv.conf"
        ConfigType.INPUT_CONF -> "Edit input.conf"
      }
    val editorLanguage =
      when (configType) {
        ConfigType.MPV_CONF -> "mpv.conf"
        ConfigType.INPUT_CONF -> "input.conf"
      }

    val drafts = remember { context.getSharedPreferences("sora_editor_drafts", android.content.Context.MODE_PRIVATE) }
    val draftKey = "config:$fileName"
    val initialDraft = remember(fileName) { drafts.getString(draftKey, null) }
    var configText by remember(fileName) { mutableStateOf(initialDraft ?: initialValue) }
    var hasUnsavedChanges by remember(fileName) { mutableStateOf(initialDraft != null) }
    var showDiscardPrompt by remember { mutableStateOf(false) }

    fun requestClose() {
      if (hasUnsavedChanges) {
        showDiscardPrompt = true
      } else {
        dismissKeyboard()
        backStack.popSafely()
      }
    }

    // Without unsaved changes, leaving is the navigation host's Back, which the gesture previews.
    BackHandler(enabled = hasUnsavedChanges) { requestClose() }

    LaunchedEffect(configText, hasUnsavedChanges) {
      if (hasUnsavedChanges) {
        delay(800)
        drafts.edit().putString(draftKey, configText).apply()
      }
    }

    if (showDiscardPrompt) {
      AlertDialog(
        onDismissRequest = { showDiscardPrompt = false },
        title = { Text("Discard unsaved changes?") },
        text = { Text("Your edits have not been saved to $fileName.") },
        confirmButton = {
          TextButton(onClick = {
            drafts.edit().remove(draftKey).apply()
            showDiscardPrompt = false
            dismissKeyboard()
            backStack.popSafely()
          }) { Text("Discard") }
        },
        dismissButton = {
          TextButton(onClick = { showDiscardPrompt = false }) { Text("Keep editing") }
        },
      )
    }
    val mpvConfStorageLocation by preferences.mpvConfStorageUri.collectAsState()

    // Load from external storage if a folder is configured
    LaunchedEffect(mpvConfStorageLocation) {
      if (mpvConfStorageLocation.isBlank()) return@LaunchedEffect
      withContext(Dispatchers.IO) {
        val _ =
          runCatching {
            val tree = DocumentFile.fromTreeUri(context, mpvConfStorageLocation.toUri())
            val configFile = tree?.findFile(fileName)
            if (configFile != null && configFile.exists()) {
              val content =
                context.contentResolver.openInputStream(configFile.uri)?.bufferedReader()?.use { reader ->
                  reader.readText()
                }
              if (content != null) {
                withContext(Dispatchers.Main) {
                  // Never let a slow SAF read overwrite edits made while it was loading.
                  if (!hasUnsavedChanges) configText = content
                }
              }
            }
          }
      }
    }

    fun saveConfig() {
      dismissKeyboard()
      val contentToSave = configText
      scope.launch(Dispatchers.IO) {
        try {
          if (mpvConfStorageLocation.isNotBlank()) {
            val tree = DocumentFile.fromTreeUri(context, mpvConfStorageLocation.toUri())
            if (tree == null) {
              withContext(Dispatchers.Main) {
                Toast
                  .makeText(
                    context,
                    context.getString(app.gyrolet.mpvrx.R.string.ui_no_storage_location_set),
                    Toast.LENGTH_LONG,
                  ).show()
              }
              return@launch
            }
            val existing = tree.findFile(fileName)
            val confFile = existing ?: tree.createFile("text/plain", fileName)?.also { it.renameTo(fileName) }
            val uri =
              confFile?.uri ?: run {
                withContext(Dispatchers.Main) {
                  Toast
                    .makeText(
                      context,
                      context.getString(app.gyrolet.mpvrx.R.string.ui_failed_to_create_file),
                      Toast.LENGTH_LONG,
                    ).show()
                }
                return@launch
              }
            val output =
              checkNotNull(context.contentResolver.openOutputStream(uri, "wt")) {
                context.getString(R.string.ui_failed_to_open_output_stream)
              }
            output.use { out ->
              out.write(contentToSave.toByteArray(Charsets.UTF_8))
              out.flush()
            }
          }

          when (configType) {
            ConfigType.MPV_CONF -> mpvConfigCache.update(contentToSave)
            ConfigType.INPUT_CONF -> {
              preferences.inputConf.set(contentToSave)
              File(context.filesDir, fileName).writeText(contentToSave)
            }
          }

          withContext(Dispatchers.Main) {
            if (configText == contentToSave) {
              hasUnsavedChanges = false
              drafts.edit().remove(draftKey).apply()
              Toast.makeText(context, "$fileName saved", Toast.LENGTH_SHORT).show()
              backStack.popSafely()
            } else {
              // User kept editing during asynchronous storage save: preserve new edits.
              Toast.makeText(context, "$fileName saved; newer edits remain unsaved", Toast.LENGTH_SHORT).show()
            }
          }
        } catch (e: Exception) {
          withContext(Dispatchers.Main) {
            Toast
              .makeText(
                context,
                context.getString(
                  R.string.toast_failed_to_save_reason,
                  e.message ?: context.getString(R.string.generic_unknown_error),
                ),
                Toast.LENGTH_LONG,
              ).show()
          }
        }
      }
    }

    Column(
      modifier = Modifier.fillMaxSize(),
    ) {
      // Fixed TopAppBar
      TopAppBar(
        title = {
          Column {
            Text(
              text = screenTitle,
              style = MaterialTheme.typography.titleLarge,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.primary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            if (hasUnsavedChanges) {
              Text(
                text =
                  androidx.compose.ui.res
                    .stringResource(app.gyrolet.mpvrx.R.string.ui_unsaved_changes),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.secondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        },
        navigationIcon = {
          IconButton(
            onClick = {
              requestClose()
            },
          ) {
            Icon(
              Icons.RoundedFilled.ArrowBack,
              contentDescription =
                androidx.compose.ui.res
                  .stringResource(app.gyrolet.mpvrx.R.string.back),
              tint = MaterialTheme.colorScheme.secondary,
            )
          }
        },
        actions = {
          IconButton(
            onClick = {
              backStack.navigateTo(
                MpvHelpScreen(
                  initialFilter =
                    if (configType == ConfigEditorScreen.ConfigType.MPV_CONF) {
                      app.gyrolet.mpvrx.ui.editor.HelpEntryKind.OPTION
                    } else {
                      app.gyrolet.mpvrx.ui.editor.HelpEntryKind.COMMAND
                    },
                ),
              )
            },
            modifier = Modifier.padding(end = 4.dp).size(40.dp),
            colors =
              IconButtonDefaults.iconButtonColors(
                contentColor = MaterialTheme.colorScheme.secondary,
              ),
          ) {
            Icon(
              imageVector = Icons.RoundedFilled.Info,
              contentDescription =
                androidx.compose.ui.res
                  .stringResource(app.gyrolet.mpvrx.R.string.ui_help),
            )
          }
          IconButton(
            onClick = { saveConfig() },
            enabled = hasUnsavedChanges,
            modifier = Modifier.padding(horizontal = 6.dp).size(40.dp),
            colors =
              IconButtonDefaults.iconButtonColors(
                containerColor =
                  if (hasUnsavedChanges) {
                    MaterialTheme.colorScheme.primaryContainer
                  } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f)
                  },
                contentColor =
                  if (hasUnsavedChanges) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                  } else {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                  },
                disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f),
                disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
              ),
            shape = RoundedCornerShape(8.dp),
          ) {
            Icon(
              imageVector = Icons.RoundedFilled.Check,
              contentDescription =
                androidx.compose.ui.res
                  .stringResource(app.gyrolet.mpvrx.R.string.ui_save),
            )
          }
        },
      )

      // Editor content with IME padding
      Box(
        modifier =
          Modifier
            .fillMaxSize()
            .tvContentFocus()
            .weight(1f)
            .imePadding(),
      ) {
        MpvScriptEditor(
          content = configText,
          onContentChange = {
            configText = it
            hasUnsavedChanges = true
          },
          language = editorLanguage,
          modifier = Modifier.fillMaxSize(),
        )
      }
    }
  }
}
