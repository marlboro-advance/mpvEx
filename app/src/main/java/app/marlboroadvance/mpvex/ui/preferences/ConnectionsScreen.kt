package app.marlboroadvance.mpvex.ui.preferences

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.marlboroadvance.mpvex.preferences.TmdbPreferences
import app.marlboroadvance.mpvex.presentation.Screen
import app.marlboroadvance.mpvex.repository.tmdb.TmdbRepository
import app.marlboroadvance.mpvex.ui.utils.LocalBackStack
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import org.koin.compose.koinInject

@Serializable
object ConnectionsScreen : Screen {
  @OptIn(ExperimentalMaterial3Api::class)
  @Composable
  override fun Content() {
    val backStack = LocalBackStack.current
    val preferences = koinInject<TmdbPreferences>()
    val tmdbRepository = koinInject<TmdbRepository>()
    val scope = rememberCoroutineScope()
    var apiKey by remember { mutableStateOf(preferences.getApiKey()) }
    var revealKey by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    BackHandler { backStack.removeLastOrNull() }

    Scaffold(
      topBar = {
        TopAppBar(
          title = { Text("Connections", fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary) },
          navigationIcon = {
            IconButton(onClick = backStack::removeLastOrNull) {
              Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = MaterialTheme.colorScheme.secondary)
            }
          },
        )
      },
    ) { padding ->
      Column(
        Modifier.fillMaxSize().padding(padding).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Text("Metadata providers", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("Connect services to enrich your local library. Your TMDB key is encrypted with Android Keystore on this device.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        OutlinedTextField(
          value = apiKey,
          onValueChange = { apiKey = it; status = null },
          modifier = Modifier.fillMaxWidth(),
          label = { Text("TMDB API key") },
          placeholder = { Text("Paste your TMDB v3 API key") },
          leadingIcon = { Icon(Icons.Outlined.Key, contentDescription = null) },
          trailingIcon = {
            IconButton(onClick = { revealKey = !revealKey }) {
              Icon(if (revealKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, contentDescription = if (revealKey) "Hide key" else "Show key")
            }
          },
          singleLine = true,
          shape = RoundedCornerShape(16.dp),
          visualTransformation = if (revealKey) VisualTransformation.None else PasswordVisualTransformation(),
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        )
        Text("Find an API key in your TMDB account settings. TMDB supplies artwork, synopsis, credits, release dates, seasons, episodes, and its own vote average.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("TMDB does not provide IMDb or Rotten Tomatoes ratings. Those ratings require a separate provider.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(
          modifier = Modifier.fillMaxWidth(),
          enabled = !working,
          onClick = {
            working = true
            status = null
            scope.launch {
              if (apiKey.isBlank()) {
                preferences.setApiKey("").fold(
                  onSuccess = { status = "TMDB key removed." },
                  onFailure = { status = "Could not clear the key: ${it.message}" },
                )
                working = false
              } else {
                tmdbRepository.validateApiKey(apiKey).fold(
                  onSuccess = {
                    preferences.setApiKey(apiKey).fold(
                      onSuccess = { status = "TMDB connected. Metadata will load on title pages." },
                      onFailure = { status = "Could not securely save the key: ${it.message}" },
                    )
                  },
                  onFailure = { status = "Connection failed: ${it.message}" },
                )
                working = false
              }
            }
          },
        ) {
          if (working) CircularProgressIndicator(Modifier.height(20.dp), strokeWidth = 2.dp)
          else Text(if (apiKey.isBlank()) "Remove TMDB key" else "Save and test connection")
        }
        status?.let { Text(it, color = if (it.startsWith("Connection failed") || it.startsWith("Could not")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
      }
    }
  }
}
