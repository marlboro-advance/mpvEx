package app.gyrolet.mpvrx.presentation.crash

import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import app.gyrolet.mpvrx.ui.theme.MpvrxTheme
import app.gyrolet.mpvrx.utils.enableEdgeToEdgeCompat

class DebugLogsActivity : AppCompatActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    val darkBars =
      (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    enableEdgeToEdgeCompat(darkBars)
    setContent {
      MpvrxTheme {
        DebugLogsScreen(onNavigateBack = ::finish)
      }
    }
  }
}
