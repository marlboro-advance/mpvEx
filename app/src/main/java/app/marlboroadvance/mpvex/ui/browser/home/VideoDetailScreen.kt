package app.marlboroadvance.mpvex.ui.browser.home

import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.marlboroadvance.mpvex.domain.media.model.Video
import app.marlboroadvance.mpvex.presentation.Screen
import app.marlboroadvance.mpvex.repository.MediaFileRepository
import app.marlboroadvance.mpvex.ui.utils.LocalBackStack
import app.marlboroadvance.mpvex.utils.media.MediaUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

@Serializable
data class VideoDetailScreen(val videoPath: String, val bucketId: String) : Screen {
  @OptIn(ExperimentalMaterial3Api::class)
  @Composable
  override fun Content() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val backStack = LocalBackStack.current
    var videos by remember { mutableStateOf<List<Video>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var selectedSeason by remember { mutableIntStateOf(1) }
    var seasonMenuExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(videoPath, bucketId) {
      loading = true
      videos = withContext(Dispatchers.IO) {
        MediaFileRepository.getVideosInFolder(context, bucketId)
      }
      loading = false
    }

    val selectedVideo = videos.firstOrNull { it.path == videoPath }
    val seasons = remember(videos) {
      videos.mapNotNull { parseEpisode(it) }.map { it.season }.distinct().sorted()
    }
    val isSeries = seasons.isNotEmpty()
    val episodeGroups = remember(videos) {
      videos.mapNotNull { video -> parseEpisode(video)?.let { it.copy(video = video) } }
        .groupBy { it.season }
    }
    LaunchedEffect(seasons) {
      if (seasons.isNotEmpty() && selectedSeason !in seasons) selectedSeason = seasons.first()
    }
    BackHandler { backStack.removeLastOrNull() }

    Scaffold(
      topBar = {
        TopAppBar(
          title = { Text(selectedVideo?.let(::displayTitle) ?: "Title details", maxLines = 1, overflow = TextOverflow.Ellipsis) },
          navigationIcon = {
            TextButton(onClick = { backStack.removeLastOrNull() }) {
              Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
          },
        )
      },
    ) { padding ->
      when {
        loading -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
          androidx.compose.material3.CircularProgressIndicator()
        }
        selectedVideo == null -> Box(Modifier.fillMaxSize().padding(padding).padding(24.dp), contentAlignment = Alignment.Center) {
          Text("This video is no longer available.")
        }
        else -> LazyColumn(
          modifier = Modifier.fillMaxSize().padding(padding),
          contentPadding = PaddingValues(bottom = 32.dp),
        ) {
          item {
            Box(Modifier.fillMaxWidth().height(330.dp)) {
              LocalPoster(selectedVideo, Modifier.fillMaxSize(), widthPx = 960, heightPx = 540)
              Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .95f)))))
              Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 22.dp, vertical = 22.dp)) {
                Text(if (isSeries) "SERIES" else "MOVIE", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = .8f), fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(displayTitle(selectedVideo), style = MaterialTheme.typography.headlineMedium, color = Color.White, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                  val year = extractYear(selectedVideo.displayName)
                  if (year != null) Text(year, color = Color.White)
                  Text(if (selectedVideo.resolution == "--") "Quality unavailable" else selectedVideo.resolution, color = Color.White)
                  Text(selectedVideo.durationFormatted, color = Color.White)
                }
                Spacer(Modifier.height(12.dp))
                Button(onClick = { MediaUtils.playFile(selectedVideo, context, "detail_page") }) {
                  Icon(Icons.Default.PlayArrow, contentDescription = null)
                  Text("  Play")
                }
              }
            }
          }
          item {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
              Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                RatingBadge("IMDb", "Not rated")
                RatingBadge("Rotten Tomatoes", "Not rated")
              }
              Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Synopsis", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("Synopsis will appear here when online title metadata is connected.", color = MaterialTheme.colorScheme.onSurfaceVariant)
              }
              Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Details", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                DetailLine("Quality", selectedVideo.resolution.takeUnless { it == "--" } ?: "Unavailable")
                DetailLine("File", selectedVideo.displayName)
                DetailLine("Cast", "Not available yet")
                DetailLine("Studio", "Not available yet")
              }
            }
          }
          if (isSeries) {
            item {
              Column(Modifier.padding(top = 4.dp)) {
                Text("Episodes", Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Box {
                  TextButton(onClick = { seasonMenuExpanded = true }) {
                    Text("Season $selectedSeason  ▾", style = MaterialTheme.typography.titleMedium)
                  }
                  DropdownMenu(expanded = seasonMenuExpanded, onDismissRequest = { seasonMenuExpanded = false }) {
                    seasons.forEach { season ->
                      DropdownMenuItem(
                        text = { Text("Season $season") },
                        onClick = { selectedSeason = season; seasonMenuExpanded = false },
                      )
                    }
                  }
                }
              }
            }
            items(episodeGroups[selectedSeason].orEmpty(), key = { it.video.path }) { episode ->
              EpisodeRow(episode, onClick = { MediaUtils.playFile(episode.video, context, "episode_detail") })
            }
          }
        }
      }
    }
  }
}

@Composable
private fun RatingBadge(label: String, value: String) {
  Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
    Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      Icon(Icons.Default.Star, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
      Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
      }
    }
  }
}

@Composable
private fun DetailLine(label: String, value: String) {
  Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Text(label, modifier = Modifier.width(76.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
  }
}

private data class Episode(val season: Int, val number: Int, val video: Video, val episodeTitle: String)

private fun parseEpisode(video: Video): Episode? {
  val match = Regex("(?i)S(\\d{1,2})[ ._-]*E(\\d{1,2})").find(video.displayName) ?: return null
  val season = match.groupValues[1].toIntOrNull() ?: return null
  val number = match.groupValues[2].toIntOrNull() ?: return null
  val raw = video.displayName.substringAfter(match.value).substringBeforeLast('.', "")
  val title = raw.replace(Regex("^[ ._-]+"), "").replace(Regex("[._]+"), " ").trim()
    .ifBlank { "Episode $number" }
  return Episode(season, number, video, title)
}

@Composable
private fun EpisodeRow(episode: Episode, onClick: () -> Unit) {
  Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Box(Modifier.width(142.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp))) {
      LocalPoster(episode.video, Modifier.fillMaxSize(), widthPx = 360, heightPx = 203)
      Icon(Icons.Default.PlayArrow, contentDescription = "Play episode", modifier = Modifier.align(Alignment.Center), tint = Color.White)
    }
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Text("${episode.number}. ${episode.episodeTitle}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
      Text(episode.video.durationFormatted, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      Text("Episode synopsis and IMDb rating will appear when show metadata is connected.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
  }
}

private fun extractYear(filename: String): String? =
  Regex("(?<!\\d)(19\\d{2}|20\\d{2})(?!\\d)").find(filename)?.value
