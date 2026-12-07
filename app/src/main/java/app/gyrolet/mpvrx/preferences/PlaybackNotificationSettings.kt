/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.preferences

import app.gyrolet.mpvrx.preferences.preference.Preference
import app.gyrolet.mpvrx.preferences.preference.PreferenceStore
import app.gyrolet.mpvrx.preferences.preference.getEnum

/**
 * The media that shows the playback notification. Android still needs a notification while the
 * rest plays in the background, so that media gets a silent one without player controls.
 */
enum class PlaybackNotificationMode {
  All,
  AudioOnly,
  VideoOnly,
  None,
  ;

  /** Audiobooks count as audio. */
  fun shows(profile: NotificationButtonProfile): Boolean =
    when (this) {
      All -> true
      AudioOnly -> profile != NotificationButtonProfile.Video
      VideoOnly -> profile == NotificationButtonProfile.Video
      None -> false
    }
}

/** A button the media notification can show on either side of its playback controls. */
enum class NotificationButton {
  None,
  Close,
  RepeatShuffle,
  Favorite,
  Rewind,
  Forward,
  PreviousChapter,
  NextChapter,
  Speed,
}

/** The kinds of media that keep their own pair of notification buttons. */
enum class NotificationButtonProfile {
  Music,
  Video,
  Audiobook,
  ;

  /** Audiobooks never repeat or shuffle. */
  val buttons: List<NotificationButton>
    get() = NotificationButton.entries.filter { this != Audiobook || it != NotificationButton.RepeatShuffle }
}

class NotificationButtonSlots internal constructor(
  val left: Preference<NotificationButton>,
  val right: Preference<NotificationButton>,
)

// A button saved that no longer exists, such as the former custom button, reads as the default.
internal fun PreferenceStore.getNotificationButtonSlots(
  profile: String,
  left: NotificationButton,
  right: NotificationButton,
) = NotificationButtonSlots(
  left = getEnum("notification_buttons_${profile}_left", left),
  right = getEnum("notification_buttons_${profile}_right", right),
)

/** The steps the notification's rewind and forward buttons offer, in seconds. */
val NotificationSeekSteps = listOf(5, 10, 15, 30)

const val DEFAULT_NOTIFICATION_SEEK_SECONDS = 10

/** A stored step that is not one of [NotificationSeekSteps] falls back to the default. */
fun notificationSeekStep(stored: Int): Int =
  if (stored in NotificationSeekSteps) stored else DEFAULT_NOTIFICATION_SEEK_SECONDS
