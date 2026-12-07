// SPDX-License-Identifier: AGPL-3.0-or-later
package app.gyrolet.mpvrx.ui.browser.music

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.gyrolet.mpvrx.R
import app.gyrolet.mpvrx.data.artwork.MotionArtworkMatching
import app.gyrolet.mpvrx.presentation.components.AppTextField
import app.gyrolet.mpvrx.presentation.components.ResponsiveBottomSheet
import app.gyrolet.mpvrx.ui.components.AppToast
import app.gyrolet.mpvrx.ui.icons.Icons
import app.gyrolet.mpvrx.ui.player.controls.components.tvFocusHighlight
import app.gyrolet.mpvrx.ui.theme.AppConnectedShapeTokens
import app.gyrolet.mpvrx.ui.theme.AppShapeScale
import app.gyrolet.mpvrx.ui.theme.ConnectedLayout
import app.gyrolet.mpvrx.ui.theme.fontFamilyForText
import app.gyrolet.mpvrx.ui.theme.rememberConnectedShape
import app.gyrolet.mpvrx.ui.theme.spacing
import app.gyrolet.mpvrx.utils.logging.Log
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import java.io.IOException

private const val TAG = "SongMetadataAutofillSheet"

@Composable
internal fun SongMetadataAutofillSheet(
  song: MusicSong,
  onDismissRequest: () -> Unit,
  onApply: suspend (SongMetadataMatch) -> Unit,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val applyMatch by rememberUpdatedState(onApply)
  val dismiss by rememberUpdatedState(onDismissRequest)
  val (suggestedTitle, suggestedArtist) = remember(song) { song.metadataSearchTerms() }
  var title by remember(song) { mutableStateOf(suggestedTitle) }
  var artist by remember(song) { mutableStateOf(suggestedArtist) }
  var results by remember(song) { mutableStateOf<List<SongMetadataMatch>?>(null) }
  var selected by remember(song) { mutableStateOf<SongMetadataMatch?>(null) }
  var searching by remember { mutableStateOf(false) }
  var saving by remember { mutableStateOf(false) }
  var error by remember { mutableIntStateOf(0) }

  fun resetResults() {
    results = null
    selected = null
    error = 0
  }

  ResponsiveBottomSheet(
    title = stringResource(R.string.music_metadata_autofill),
    subtitle = song.title,
    leadingIcon = Icons.RoundedFilled.AutoFixHigh,
    onDismissRequest = onDismissRequest,
    dismissEnabled = !saving,
  ) {
    Column(
      modifier =
        Modifier
          .fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .padding(
            start = MaterialTheme.spacing.medium,
            top = MaterialTheme.spacing.smaller,
            end = MaterialTheme.spacing.medium,
            bottom = MaterialTheme.spacing.large,
          ),
      verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
    ) {
      Text(
        text = stringResource(R.string.music_metadata_autofill_explanation),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      AppTextField(
        value = title,
        onValueChange = {
          title = it.take(256)
          resetResults()
        },
        label = { Text(stringResource(R.string.audio_info_track_title)) },
        singleLine = true,
        enabled = !searching && !saving,
        modifier = Modifier.fillMaxWidth(),
      )
      AppTextField(
        value = artist,
        onValueChange = {
          artist = it.take(256)
          resetResults()
        },
        label = { Text(stringResource(R.string.audio_info_artist)) },
        singleLine = true,
        enabled = !searching && !saving,
        modifier = Modifier.fillMaxWidth(),
      )
      FilledTonalButton(
        enabled = MotionArtworkMatching.cleanTitle(title).isNotBlank() && !searching && !saving,
        onClick = {
          resetResults()
          searching = true
          scope.launch {
            try {
              results = SongMetadataAutofill.search(song, title, artist)
            } catch (failure: IOException) {
              Log.w(TAG, "Could not search song catalogue", failure)
              error = R.string.music_metadata_search_failed
            } catch (failure: SerializationException) {
              Log.w(TAG, "Invalid song catalogue response", failure)
              error = R.string.music_metadata_search_failed
            } finally {
              searching = false
            }
          }
        },
      ) {
        if (searching) {
          CircularProgressIndicator(Modifier.padding(end = 8.dp).size(16.dp), strokeWidth = 2.dp)
        }
        Text(stringResource(if (searching) R.string.music_metadata_searching else R.string.music_metadata_find))
      }
      if (error != 0) {
        Text(stringResource(error), color = MaterialTheme.colorScheme.error)
      }
      results?.let { matches ->
        if (matches.isEmpty()) {
          Text(stringResource(R.string.music_metadata_no_matches), style = MaterialTheme.typography.bodyMedium)
        } else {
          Column(
            modifier = Modifier.selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(AppConnectedShapeTokens.spacing),
          ) {
            matches.forEachIndexed { index, match ->
              val shape = rememberConnectedShape(index, matches.size, ConnectedLayout.Vertical)
              val chosen = selected == match
              Surface(
                modifier =
                  Modifier
                    .fillMaxWidth()
                    .tvFocusHighlight(shape, enabled = !saving)
                    .selectable(chosen, enabled = !saving, role = Role.RadioButton) { selected = match },
                shape = shape,
                color =
                  if (chosen) {
                    MaterialTheme.colorScheme.secondaryContainer
                  } else {
                    MaterialTheme.colorScheme.surfaceContainer
                  },
              ) {
                Row(
                  modifier = Modifier.padding(12.dp),
                  horizontalArrangement = Arrangement.spacedBy(12.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  RadioButton(selected = chosen, onClick = null, enabled = !saving)
                  Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                      match.title,
                      style = MaterialTheme.typography.titleSmall,
                      fontFamily = fontFamilyForText(match.title),
                    )
                    val detail =
                      listOfNotNull(
                        match.artist.takeIf(String::isNotBlank),
                        match.album.takeIf(String::isNotBlank),
                        match.durationMs.takeIf { it > 0 }?.let { DateUtils.formatElapsedTime(it / 1000) },
                      ).joinToString(" · ")
                    Text(detail, style = MaterialTheme.typography.bodySmall, fontFamily = fontFamilyForText(detail))
                  }
                }
              }
            }
          }
        }
      }
      selected?.let { match ->
        val updated = match.fillMissing(song)
        val additions =
          listOfNotNull(
            updated.title.takeUnless { it == song.title }?.let { R.string.audio_info_track_title to it },
            updated.artist.takeUnless { it == song.artist }?.let { R.string.audio_info_artist to it },
            updated.album.takeUnless { it == song.album }?.let { R.string.audio_info_album to it },
            updated.trackNumber
              .takeUnless { it == song.trackNumber }
              ?.let { R.string.audio_info_track_number to (it % 1000).toString() },
            (updated.trackNumber / 1000)
              .takeIf { song.trackNumber <= 0 && it > 1 }
              ?.let { R.string.audio_info_disc_number to it.toString() },
            updated.year.takeUnless { it == song.year }?.let { R.string.audio_info_date to it.toString() },
          )
        Text(stringResource(R.string.music_metadata_preview), style = MaterialTheme.typography.titleSmall)
        Surface(shape = AppShapeScale.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
          Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            additions.forEach { (label, value) ->
              Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                Text(value, Modifier.weight(1.4f), style = MaterialTheme.typography.bodyMedium)
              }
            }
          }
        }
        Button(
          onClick = {
            saving = true
            error = 0
            scope.launch {
              try {
                applyMatch(match)
                AppToast.success(context, context.getString(R.string.music_metadata_saved))
                dismiss()
              } catch (failure: IOException) {
                Log.w(TAG, "Could not save song metadata", failure)
                error = R.string.music_metadata_save_failed
              } finally {
                saving = false
              }
            }
          },
          enabled = !saving,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(stringResource(R.string.music_metadata_apply))
        }
      }
    }
  }
}
