/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.ui.preferences

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.gyrolet.mpvrx.R
import app.gyrolet.mpvrx.preferences.NotificationButton
import app.gyrolet.mpvrx.preferences.NotificationButtonChoice
import app.gyrolet.mpvrx.preferences.NotificationButtonProfile
import app.gyrolet.mpvrx.preferences.NotificationSeekSteps
import app.gyrolet.mpvrx.preferences.PlaybackNotificationMode
import app.gyrolet.mpvrx.preferences.PlayerPreferences
import app.gyrolet.mpvrx.preferences.notificationSeekStep
import app.gyrolet.mpvrx.preferences.preference.collectAsState
import app.gyrolet.mpvrx.presentation.components.AppPickerSheet
import app.gyrolet.mpvrx.ui.components.themedSegmentedButtonColors
import app.gyrolet.mpvrx.ui.icons.AppIcon
import app.gyrolet.mpvrx.ui.icons.Icon
import app.gyrolet.mpvrx.ui.icons.Icons
import app.gyrolet.mpvrx.ui.player.MediaPlaybackService
import app.gyrolet.mpvrx.ui.player.labelRes
import app.gyrolet.mpvrx.ui.player.previewIcon
import app.gyrolet.mpvrx.ui.theme.AppConnectedShapeTokens
import app.gyrolet.mpvrx.ui.theme.ConnectedLayout
import app.gyrolet.mpvrx.ui.theme.rememberConnectedShape
import app.gyrolet.mpvrx.ui.utils.LocalBackStack
import app.gyrolet.mpvrx.ui.utils.popSafely
import app.gyrolet.mpvrx.ui.utils.rememberAppHaptics
import kotlinx.serialization.Serializable
import org.koin.compose.koinInject

/** Which media shows the playback notification, and its buttons beside the playback controls per kind of media. */
@Serializable
object PlaybackNotificationPreferencesScreen : ScrollableSettingsScreen {
  @OptIn(ExperimentalMaterial3Api::class)
  @Composable
  override fun Content() {
    val preferences = koinInject<PlayerPreferences>()
    val backStack = LocalBackStack.current
    val context = LocalContext.current
    val haptics = rememberAppHaptics()
    val mode by preferences.playbackNotificationMode.collectAsState()
    var profile by rememberSaveable { mutableStateOf(NotificationButtonProfile.Music) }
    val slots = preferences.notificationButtons(profile)
    val left by slots.left.collectAsState()
    val right by slots.right.collectAsState()
    val storedSeekSeconds by preferences.notificationSeekSeconds.collectAsState()
    val seekSeconds = notificationSeekStep(storedSeekSeconds)
    val customButtonsJson by preferences.customButtons.collectAsState()
    val customButtons =
      remember(customButtonsJson) { savedCustomButtons(customButtonsJson).filter { it.canBePressed } }
    // The side whose picker is open: true for the left button, false for the right one.
    var choosingLeft by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var choosingCustomLeft by rememberSaveable { mutableStateOf<Boolean?>(null) }

    fun customButtonTitle(choice: NotificationButtonChoice): String? =
      customButtons.firstOrNull { it.id == choice.customButtonId }?.title

    Scaffold(
      contentWindowInsets = settingsContentWindowInsets(),
      topBar = {
        SettingsTopAppBar(
          title = stringResource(R.string.pref_playback_notification_title),
          onBack = { backStack.popSafely() },
        )
      },
    ) { padding ->
      val (listState, highlight) =
        rememberSettingsSearchList(PlaybackNotificationPreferencesScreen, MaterialTheme.colorScheme.primary)
      LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().padding(padding).then(highlight),
        contentPadding = settingsContentPadding(PaddingValues(horizontal = 16.dp, vertical = 12.dp)),
        verticalArrangement = Arrangement.spacedBy(AppConnectedShapeTokens.spacing),
      ) {
        item(key = "visibility") {
          SettingsCard(index = 0, count = 1, modifier = Modifier.padding(bottom = 16.dp)) {
            Column(
              Modifier
                .settingsSearchTarget(R.string.pref_notification_visibility_title)
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            ) {
              Text(
                stringResource(R.string.pref_notification_visibility_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
              )
              Column(Modifier.selectableGroup()) {
                PlaybackNotificationMode.entries.forEach { entry ->
                  ModeRow(
                    selected = mode == entry,
                    label = stringResource(entry.titleRes),
                    supporting = stringResource(entry.summaryRes),
                    onClick = {
                      if (mode != entry) {
                        preferences.playbackNotificationMode.set(entry)
                        haptics.selection(true)
                      }
                    },
                  )
                }
              }
              if (mode != PlaybackNotificationMode.All) {
                Text(
                  stringResource(R.string.pref_notification_visibility_hint),
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
                TextButton(
                  onClick = { MediaPlaybackService.openQuietNotificationSettings(context) },
                  modifier = Modifier.padding(horizontal = 8.dp),
                ) {
                  Icon(Icons.RoundedFilled.Settings, null, modifier = Modifier.size(18.dp))
                  Spacer(Modifier.width(6.dp))
                  Text(stringResource(R.string.pref_notification_visibility_open_settings))
                }
              }
            }
          }
        }
        item(key = "profile") {
          SettingsCard(index = 0) {
            Column(
              Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
              verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Text(
                stringResource(R.string.pref_notification_buttons_summary),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                NotificationButtonProfile.entries.forEachIndexed { index, entry ->
                  SegmentedButton(
                    selected = profile == entry,
                    onClick = {
                      if (profile != entry) {
                        profile = entry
                        haptics.selection(true)
                      }
                    },
                    shape =
                      SegmentedButtonDefaults.itemShape(
                        index = index,
                        count = NotificationButtonProfile.entries.size,
                      ),
                    colors = themedSegmentedButtonColors(),
                    icon = { Icon(entry.icon, null, modifier = Modifier.size(16.dp)) },
                  ) {
                    Text(stringResource(entry.titleRes), maxLines = 1, overflow = TextOverflow.Ellipsis)
                  }
                }
              }
            }
          }
        }
        item(key = "preview") {
          SettingsCard(index = 1) {
            NotificationPreview(profile, left.button, right.button, seekSeconds, hidden = !mode.shows(profile))
          }
        }
        item(key = "left") {
          SettingsCard(index = 2) {
            SideButtonRow(
              title = stringResource(R.string.pref_notification_buttons_left),
              choice = left,
              customButtonTitle = customButtonTitle(left),
              seekSeconds = seekSeconds,
              onChange = { choosingLeft = true },
              modifier = Modifier.settingsSearchTarget(R.string.pref_notification_buttons_left),
            )
          }
        }
        item(key = "right") {
          SettingsCard(index = 3) {
            SideButtonRow(
              title = stringResource(R.string.pref_notification_buttons_right),
              choice = right,
              customButtonTitle = customButtonTitle(right),
              seekSeconds = seekSeconds,
              onChange = { choosingLeft = false },
              modifier = Modifier.settingsSearchTarget(R.string.pref_notification_buttons_right),
            )
          }
        }
        item(key = "seek-step") {
          SettingsCard(index = 4) {
            Column(
              Modifier
                .settingsSearchTarget(R.string.pref_notification_buttons_seek_step)
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
              verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Text(
                stringResource(R.string.pref_notification_buttons_seek_step),
                style = MaterialTheme.typography.titleMedium,
              )
              SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                NotificationSeekSteps.forEachIndexed { index, seconds ->
                  SegmentedButton(
                    selected = seekSeconds == seconds,
                    onClick = {
                      if (seekSeconds != seconds) {
                        preferences.notificationSeekSeconds.set(seconds)
                        haptics.selection(true)
                      }
                    },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = NotificationSeekSteps.size),
                    colors = themedSegmentedButtonColors(),
                  ) {
                    Text(stringResource(R.string.pref_notification_buttons_seconds, seconds), maxLines = 1)
                  }
                }
              }
            }
          }
        }
        item(key = "hint") {
          Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            if (left.button != NotificationButton.Close && right.button != NotificationButton.Close) {
              Text(
                stringResource(R.string.pref_notification_buttons_no_close),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Text(
              stringResource(R.string.pref_notification_buttons_hidden),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }

    choosingLeft?.let { isLeft ->
      val preference = if (isLeft) slots.left else slots.right
      val current = if (isLeft) left else right
      AppPickerSheet(
        onDismissRequest = { choosingLeft = null },
        title =
          stringResource(
            if (isLeft) {
              R.string.pref_notification_buttons_choose_left
            } else {
              R.string.pref_notification_buttons_choose_right
            },
          ),
        actions = {
          TextButton(onClick = { choosingLeft = null }) {
            Text(stringResource(R.string.generic_cancel))
          }
        },
      ) {
        Column(Modifier.selectableGroup()) {
          profile.buttons.forEach { button ->
            val custom = button == NotificationButton.CustomButton
            PickerRow(
              selected = button == current.button,
              enabled = !custom || customButtons.isNotEmpty(),
              icon = button.previewIcon(seekSeconds),
              label = stringResource(button.labelRes),
              supporting =
                when {
                  !custom -> null
                  customButtons.isEmpty() -> stringResource(R.string.pref_notification_buttons_no_custom)
                  current.button == NotificationButton.CustomButton -> customButtonTitle(current)
                  else -> null
                },
              onClick = {
                choosingLeft = null
                if (custom) {
                  choosingCustomLeft = isLeft
                } else if (button != current.button) {
                  preference.set(NotificationButtonChoice(button))
                  haptics.selection(true)
                }
              },
            )
          }
        }
      }
    }

    choosingCustomLeft?.let { isLeft ->
      val preference = if (isLeft) slots.left else slots.right
      val current = if (isLeft) left else right
      AppPickerSheet(
        onDismissRequest = { choosingCustomLeft = null },
        title = stringResource(R.string.pref_notification_buttons_choose_custom),
        actions = {
          TextButton(onClick = { choosingCustomLeft = null }) {
            Text(stringResource(R.string.generic_cancel))
          }
        },
      ) {
        Column(Modifier.selectableGroup()) {
          customButtons.forEach { button ->
            val selected = current.button == NotificationButton.CustomButton && current.customButtonId == button.id
            PickerRow(
              selected = selected,
              enabled = true,
              icon = Icons.Platform.CustomButton,
              label = button.title,
              supporting = null,
              onClick = {
                choosingCustomLeft = null
                if (!selected) {
                  preference.set(NotificationButtonChoice(NotificationButton.CustomButton, button.id))
                  haptics.selection(true)
                }
              },
            )
          }
        }
      }
    }
  }
}

// The button settings below the visibility card.
private const val BUTTON_CARD_COUNT = 5

@Composable
private fun SettingsCard(
  index: Int,
  count: Int = BUTTON_CARD_COUNT,
  modifier: Modifier = Modifier,
  content: @Composable () -> Unit,
) {
  Surface(
    modifier = modifier,
    shape = rememberConnectedShape(index, count, ConnectedLayout.Vertical),
    color = MaterialTheme.colorScheme.surfaceContainerLow,
    content = content,
  )
}

@Composable
private fun ModeRow(
  selected: Boolean,
  label: String,
  supporting: String,
  onClick: () -> Unit,
) {
  Row(
    Modifier
      .fillMaxWidth()
      .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
      .heightIn(min = 56.dp)
      .padding(horizontal = 20.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    RadioButton(selected = selected, onClick = null)
    Column(Modifier.weight(1f)) {
      Text(label, style = MaterialTheme.typography.bodyLarge)
      Text(
        supporting,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

/**
 * A media card shaped like the notification's, with the chosen buttons beside the transport
 * controls. It fades when the notification is off for the media.
 */
@Composable
private fun NotificationPreview(
  profile: NotificationButtonProfile,
  left: NotificationButton,
  right: NotificationButton,
  seekSeconds: Int,
  hidden: Boolean,
) {
  val colors = MaterialTheme.colorScheme
  Column(Modifier.fillMaxWidth().padding(16.dp)) {
    Column(
      Modifier
        .fillMaxWidth()
        .alpha(if (hidden) HIDDEN_PREVIEW_ALPHA else 1f)
        .background(colors.surfaceContainerHighest, RoundedCornerShape(20.dp))
        .padding(16.dp)
        .clearAndSetSemantics { },
    ) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
          Modifier.size(40.dp).background(colors.surfaceContainerHigh, RoundedCornerShape(8.dp)),
          contentAlignment = Alignment.Center,
        ) {
          Icon(profile.icon, null, tint = colors.onSurfaceVariant, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Box(Modifier.fillMaxWidth(0.7f).height(8.dp).background(colors.outlineVariant, CircleShape))
          Box(
            Modifier
              .fillMaxWidth(0.45f)
              .height(6.dp)
              .background(colors.outlineVariant.copy(alpha = 0.6f), CircleShape),
          )
        }
      }
      Spacer(Modifier.height(16.dp))
      Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        SideButtonBadge(left.previewIcon(seekSeconds))
        PlatformIcon(Icons.Platform.Previous, colors.onSurface)
        Box(Modifier.size(48.dp).background(colors.primary, CircleShape), contentAlignment = Alignment.Center) {
          PlatformIcon(Icons.Platform.Play, colors.onPrimary)
        }
        PlatformIcon(Icons.Platform.Next, colors.onSurface)
        SideButtonBadge(right.previewIcon(seekSeconds))
      }
    }
    if (hidden) {
      Text(
        stringResource(R.string.pref_notification_buttons_profile_hidden),
        style = MaterialTheme.typography.bodySmall,
        color = colors.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 12.dp),
      )
    }
  }
}

private const val HIDDEN_PREVIEW_ALPHA = 0.38f

@Composable
private fun SideButtonRow(
  title: String,
  choice: NotificationButtonChoice,
  customButtonTitle: String?,
  seekSeconds: Int,
  onChange: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val value =
    if (choice.button == NotificationButton.CustomButton) {
      customButtonTitle ?: stringResource(R.string.pref_notification_buttons_choose_custom)
    } else {
      stringResource(choice.button.labelRes)
    }
  Row(
    modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    SideButtonBadge(choice.button.previewIcon(seekSeconds))
    Column(Modifier.weight(1f)) {
      Text(title, style = MaterialTheme.typography.titleMedium)
      Text(
        value,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
    }
    TextButton(onClick = onChange) {
      Icon(Icons.RoundedFilled.Edit, null, modifier = Modifier.size(18.dp))
      Spacer(Modifier.width(6.dp))
      Text(stringResource(R.string.pref_video_swipe_change))
    }
  }
}

/** A filled circle with the button's icon; an empty side is an outline. */
@Composable
private fun SideButtonBadge(
  @DrawableRes icon: Int?,
) {
  val colors = MaterialTheme.colorScheme
  Box(
    Modifier
      .size(40.dp)
      .then(
        if (icon != null) {
          Modifier.background(colors.primaryContainer, CircleShape)
        } else {
          Modifier.border(1.dp, colors.outlineVariant, CircleShape)
        },
      ),
    contentAlignment = Alignment.Center,
  ) {
    if (icon != null) PlatformIcon(icon, colors.onPrimaryContainer)
  }
}

@Composable
private fun PickerRow(
  selected: Boolean,
  enabled: Boolean,
  @DrawableRes icon: Int?,
  label: String,
  supporting: String?,
  onClick: () -> Unit,
) {
  val contentColor =
    if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
  Row(
    modifier =
      Modifier
        .fillMaxWidth()
        .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
        .heightIn(min = 56.dp)
        .padding(vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    RadioButton(selected = selected, onClick = null, enabled = enabled)
    Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
      if (icon != null) PlatformIcon(icon, contentColor)
    }
    Column(Modifier.weight(1f)) {
      Text(label, color = contentColor)
      if (supporting != null) {
        Text(
          supporting,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}

@Composable
private fun PlatformIcon(
  @DrawableRes icon: Int,
  tint: Color,
) {
  Icon(remember(icon) { AppIcon(icon) }, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
}

@get:StringRes
private val PlaybackNotificationMode.titleRes: Int
  get() =
    when (this) {
      PlaybackNotificationMode.All -> R.string.pref_notification_visibility_all
      PlaybackNotificationMode.AudioOnly -> R.string.pref_notification_visibility_audio
      PlaybackNotificationMode.VideoOnly -> R.string.pref_notification_visibility_video
      PlaybackNotificationMode.None -> R.string.pref_notification_visibility_none
    }

@get:StringRes
private val PlaybackNotificationMode.summaryRes: Int
  get() =
    when (this) {
      PlaybackNotificationMode.All -> R.string.pref_notification_visibility_all_summary
      PlaybackNotificationMode.AudioOnly -> R.string.pref_notification_visibility_audio_summary
      PlaybackNotificationMode.VideoOnly -> R.string.pref_notification_visibility_video_summary
      PlaybackNotificationMode.None -> R.string.pref_notification_visibility_none_summary
    }

@get:StringRes
private val NotificationButtonProfile.titleRes: Int
  get() =
    when (this) {
      NotificationButtonProfile.Music -> R.string.ui_music
      NotificationButtonProfile.Video -> R.string.ui_videos
      NotificationButtonProfile.Audiobook -> R.string.audiobooks_title
    }

private val NotificationButtonProfile.icon: AppIcon
  get() =
    when (this) {
      NotificationButtonProfile.Music -> Icons.RoundedFilled.Audiotrack
      NotificationButtonProfile.Video -> Icons.RoundedFilled.Movie
      NotificationButtonProfile.Audiobook -> Icons.RoundedFilled.MenuBook
    }
