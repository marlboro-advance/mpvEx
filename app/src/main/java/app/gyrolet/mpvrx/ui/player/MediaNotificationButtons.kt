/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.ui.player

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import app.gyrolet.mpvrx.R
import app.gyrolet.mpvrx.preferences.NotificationButton
import app.gyrolet.mpvrx.ui.icons.Icons
import java.text.DecimalFormat
import kotlin.math.abs

/** A side button as the notification shows it right now. A tap sends [action] back to the playback service. */
internal data class MediaNotificationButton(
  val action: String,
  val label: String,
  @DrawableRes val icon: Int,
  val requestCode: Int,
)

/** The buttons left and right of the playback controls; null leaves that side empty. */
internal data class NotificationSideButtons(
  val left: MediaNotificationButton?,
  val right: MediaNotificationButton?,
)

@get:StringRes
internal val NotificationButton.labelRes: Int
  get() =
    when (this) {
      NotificationButton.None -> R.string.pref_gesture_double_tap_none
      NotificationButton.Close -> R.string.notification_close
      NotificationButton.RepeatShuffle -> R.string.notification_button_repeat_shuffle
      NotificationButton.Favorite -> R.string.notification_button_favorite
      NotificationButton.Rewind -> R.string.notification_button_rewind
      NotificationButton.Forward -> R.string.notification_button_forward
      NotificationButton.PreviousChapter -> R.string.audiobook_previous_chapter
      NotificationButton.NextChapter -> R.string.audiobook_next_chapter
      NotificationButton.Speed -> R.string.notification_button_speed
      NotificationButton.CustomButton -> R.string.notification_button_custom
    }

/** The icon a button rests on, for previews. The notification itself shows the current state. */
@DrawableRes
internal fun NotificationButton.previewIcon(seekSeconds: Int): Int? =
  when (this) {
    NotificationButton.None -> null
    NotificationButton.Close -> Icons.Platform.Close
    NotificationButton.RepeatShuffle -> Icons.Platform.Repeat
    NotificationButton.Favorite -> Icons.Platform.FavoriteBorder
    NotificationButton.Rewind -> rewindIcon(seekSeconds)
    NotificationButton.Forward -> forwardIcon(seekSeconds)
    NotificationButton.PreviousChapter -> Icons.Platform.PreviousChapter
    NotificationButton.NextChapter -> Icons.Platform.NextChapter
    NotificationButton.Speed -> Icons.Platform.Speed1x
    NotificationButton.CustomButton -> Icons.Platform.CustomButton
  }

@DrawableRes
internal fun rewindIcon(seconds: Int): Int =
  when (seconds) {
    5 -> Icons.Platform.Replay5
    15 -> Icons.Platform.Replay15
    30 -> Icons.Platform.Replay30
    else -> Icons.Platform.Replay10
  }

@DrawableRes
internal fun forwardIcon(seconds: Int): Int =
  when (seconds) {
    5 -> Icons.Platform.Forward5
    15 -> Icons.Platform.Forward15
    30 -> Icons.Platform.Forward30
    else -> Icons.Platform.Forward10
  }

private val NotificationSpeeds = floatArrayOf(0.75f, 1f, 1.25f, 1.5f, 2f)
private const val SPEED_TOLERANCE = 0.01f

/** Steps up through the notification's speeds, wrapping from the fastest back to the slowest. */
internal fun nextNotificationSpeed(current: Float): Float =
  NotificationSpeeds.firstOrNull { it > current + SPEED_TOLERANCE } ?: NotificationSpeeds.first()

/** The current speed's own icon where one exists, else a plain speedometer. */
@DrawableRes
internal fun speedIcon(speed: Float): Int {
  fun isAt(value: Float) = abs(speed - value) < SPEED_TOLERANCE
  return when {
    isAt(0.25f) -> Icons.Platform.Speed025
    isAt(0.5f) -> Icons.Platform.Speed05
    isAt(0.75f) -> Icons.Platform.Speed075
    isAt(1f) -> Icons.Platform.Speed1x
    isAt(1.25f) -> Icons.Platform.Speed125
    isAt(1.5f) -> Icons.Platform.Speed15
    isAt(1.75f) -> Icons.Platform.Speed175
    isAt(2f) -> Icons.Platform.Speed2x
    else -> Icons.Platform.Speed
  }
}

/** "1.25", "1.5" or "2", with the locale's decimal separator. */
internal fun formatNotificationSpeed(speed: Float): String = DecimalFormat("0.##").format(speed.toDouble())
