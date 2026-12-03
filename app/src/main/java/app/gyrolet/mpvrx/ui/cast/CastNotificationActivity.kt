/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.ui.cast

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * What the Cast notification and media controls open. The Cast SDK starts the notification target through a
 * TaskStackBuilder, which clears every activity in the target's task; aimed at the remote controller, it closed the
 * player and the rest of the app. This activity has a task of its own, so only it is cleared, and it hands over to the
 * remote controller in the app's task. An existing remote controller moves to the front without closing a player
 * that was opened above it.
 */
class CastNotificationActivity : Activity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    startActivity(
      Intent(this, CastRemoteControllerActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
    )
    finish()
  }
}
