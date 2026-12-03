/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.ui.cast

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import app.gyrolet.mpvrx.ui.theme.MpvrxTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class CastRemoteControllerActivity : ComponentActivity() {
  private var sessionSeen = false

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    // The session belongs to the process, not to the player that started it: this keeps working after that
    // player has closed or Android has recreated mpvRx.
    CastRemote.attach(this)
    // Runs while stopped too, so a remote left behind in the app's task closes once its session is over.
    lifecycleScope.launch {
      CastRemote.state
        .map { it.isConnected to it.isConnecting }
        .distinctUntilChanged()
        .collectLatest { (connected, connecting) ->
          when {
            connected -> sessionSeen = true
            connecting -> Unit
            else -> {
              // After a restart, Cast can take a moment to report the session it is resuming.
              if (!sessionSeen) delay(SESSION_LOOKUP_GRACE_MS)
              finish()
            }
          }
        }
    }

    setContent {
      MpvrxTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
          val castState by CastRemote.state.collectAsState()

          CastRemoteControllerScreen(
            castState = castState,
            controller = CastRemote,
            onBackClick = { finish() },
            onStopCasting = {
              CastRemote.disconnect()
              finish()
            },
          )
        }
      }
    }
  }

  private companion object {
    const val SESSION_LOOKUP_GRACE_MS = 3_000L
  }
}
