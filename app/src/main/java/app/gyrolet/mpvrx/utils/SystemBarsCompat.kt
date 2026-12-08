// SPDX-License-Identifier: AGPL-3.0-or-later
package app.gyrolet.mpvrx.utils

import android.app.Activity
import androidx.core.view.WindowCompat

/**
 * Edge-to-edge with transparent system bars, replacing the deprecated
 * `ComponentActivity.enableEdgeToEdge(statusBarStyle, navigationBarStyle)` / `SystemBarStyle` API.
 *
 * [darkBars] selects the icon appearance the old `SystemBarStyle.auto(..., detectDarkMode)` picked:
 * a dark theme gets light icons, a light theme gets dark icons. Callers that need a navigation-bar
 * contrast scrim (three-button navigation) still set `window.isNavigationBarContrastEnforced`
 * themselves, as before.
 */
fun Activity.enableEdgeToEdgeCompat(darkBars: Boolean) {
  WindowCompat.enableEdgeToEdge(window)
  val controller = WindowCompat.getInsetsController(window, window.decorView)
  controller.setAppearanceLightStatusBars(!darkBars)
  controller.setAppearanceLightNavigationBars(!darkBars)
}
