package app.marlboroadvance.mpvex.ui.browser.home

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.marlboroadvance.mpvex.domain.media.model.Video
import app.marlboroadvance.mpvex.presentation.Screen
import app.marlboroadvance.mpvex.repository.MediaFileRepository
import app.marlboroadvance.mpvex.repository.tmdb.TmdbEpisode
import app.marlboroadvance.mpvex.repository.tmdb.TmdbRepository
import app.marlboroadvance.mpvex.repository.tmdb.TmdbTitleDetails
import app.marlboroadvance.mpvex.ui.utils.LocalBackStack
import app.marlboroadvance.mpvex.utils.media.MediaUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.koin.compose.koinInject

@Serializable
data class VideoDetailScreen(val videoPath: String, val bucketId: String) : Screen {
  @OptIn(ExperimentalMaterial3Api::class)
  @Composable
  override fun Content() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val backStack = LocalBackStack.current
    val tmdb = koinInject<TmdbRepository>()
    var videos by remember { mutableStateOf<List<Video>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var details by remember { mutableStateOf<TmdbTitleDetails?>(null) }
    var metadataLoading by remember { mutableStateOf(false) }
    var selectedSeason by remember { mutableIntStateOf(1) }
    var seasonMenuExpanded by remember { mutableStateOf(false) }
    var episodes by remember { mutableStateOf<List<TmdbEpisode>>(emptyList()) }
    var episodesLoading by remember { mutableStateOf(false) }
    val selectedVideo = videos.firstOrNull { it.path == videoPath }
    val parsedSelectedEpisode = selectedVideo?.let(::parseEpisode)

    LaunchedEffect(videoPath, bucketId) {
      loading = true
      videos = withContext(Dispatchers.IO) { MediaFileRepository.getVideosInFolder(context, bucketId) }
      loading = false
    }
    LaunchedEffect(selectedVideo?.path) {
      details = null
      val video = selectedVideo ?: return@LaunchedEffect
      metadataLoading = true
      val isTv = parseEpisode(video) != null
      val query = if (isTv) displayTitle(video) else displayTitle(video)
      tmdb.findTitle(query, isTv, extractYear(video.displayName)).onSuccess { details = it }
      metadataLoading = false
    }
    val localSeasons = remember(videos) { videos.mapNotNull { parseEpisode(it)?.season }.distinct().sorted() }
    val seasons = remember(details, localSeasons) {
      (details?.seasons?.map { it.number }.orEmpty() + localSeasons).filter { it > 0 }.distinct().sorted()
    }
    LaunchedEffect(seasons, parsedSelectedEpisode?.season) {
      selectedSeason = parsedSelectedEpisode?.season?.takeIf { it in seasons } ?: seasons.firstOrNull() ?: 1
    }
    LaunchedEffect(details?.id, selectedSeason) {
      val id = details?.takeIf { it.isTv }?.id ?: return@LaunchedEffect
      episodesLoading = true
      episodes = tmdb.getSeasonEpisodes(id, selectedSeason).getOrDefault(emptyList())
      episodesLoading = false
    }
    BackHandler { backStack.removeLastOrNull() }

    Scaffold(
      topBar = {
        TopAppBar(
          title = { Text(details?.title ?: selectedVideo?.let(::displayTitle) ?: "Title details", maxLines = 1, overflow = TextOverflow.Ellipsis) },
          navigationIcon = {
            androidx.compose.material3.IconButton(onClick = { backStack.removeLastOrNull() }) {
              Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
          },
        )
      },
    ) { padding ->
      when {
        loading -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        selectedVideo == null -> Box(Modifier.fillMaxSize().padding(padding).padding(24.dp), contentAlignment = Alignment.Center) { Text("This video is no longer available.") }
        else -> LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 32.dp)) {
          item {
            val heroImage = details?.backdropUrl ?: details?.posterUrl
            Box(Modifier.fillMaxWidth().height(360.dp)) {
              TmdbArtwork(tmdb, heroImage, selectedVideo, Modifier.fillMaxSize(), 960, 540)
              Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .94f)))))
              Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 22.dp, vertical = 22.dp)) {
                Text(if (details?.isTv == true || parsedSelectedEpisode != null) "SERIES" else "MOVIE", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = .82f), fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(details?.title ?: displayTitle(selectedVideo), style = MaterialTheme.typography.headlineMedium, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                  (details?.releaseDate?.take(4) ?: extractYear(selectedVideo.displayName))?.let { Text(it, color = Color.White) }
                  Text(selectedVideo.resolution.takeUnless { it == "--" } ?: "Quality unavailable", color = Color.White)
                  if (details?.isTv != true) Text(selectedVideo.durationFormatted, color = Color.White)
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
                RatingBadge("TMDB", details?.rating?.let { "%.1f / 10".format(it) } ?: if (metadataLoading) "Loading…" else "Not rated")
                RatingBadge("IMDb", "Not provided by TMDB")
                RatingBadge("Rotten Tomatoes", "Not provided by TMDB")
              }
              Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Synopsis", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(details?.overview ?: if (metadataLoading) "Loading title information…" else "No synopsis found. Check Connections to add a TMDB API key.", color = MaterialTheme.colorScheme.onSurfaceVariant)
              }
              Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Details", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                DetailLine("Quality", selectedVideo.resolution.takeUnless { it == "--" } ?: "Unavailable")
                DetailLine("File", selectedVideo.displayName)
                details?.cast?.takeIf { it.isNotEmpty() }?.let { DetailLine("Cast", it.joinToString(", ")) }
                details?.studios?.takeIf { it.isNotEmpty() }?.let { DetailLine("Studio", it.joinToString(", ")) }
                if (metadataLoading) Text("Fetching details from TMDB…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (details == null && !metadataLoading) Text("Metadata unavailable. Add or check your key under Settings → Connections.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              }
            }
          }
          if (seasons.isNotEmpty()) {
            item {
              Column(Modifier.padding(top = 4.dp)) {
                Text("Episodes", Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Box {
                  TextButton(onClick = { seasonMenuExpanded = true }) { Text("Season $selectedSeason  ▾", style = MaterialTheme.typography.titleMedium) }
                  DropdownMenu(expanded = seasonMenuExpanded, onDismissRequest = { seasonMenuExpanded = false }) {
                    seasons.forEach { season -> DropdownMenuItem(text = { Text("Season $season") }, onClick = { selectedSeason = season; seasonMenuExpanded = false }) }
                  }
                }
              }
            }
            if (episodesLoading) item { Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
            val localEpisodes = videos.mapNotNull { video -> parseEpisode(video)?.takeIf { it.season == selectedSeason } }
            if (episodes.isNotEmpty()) {
              items(episodes, key = { "tmdb_${it.number}" }) { episode ->
                val localVideo = localEpisodes.firstOrNull { it.number == episode.number }?.video
                EpisodeRow(
                  episodeNumber = episode.number,
                  title = episode.name,
                  synopsis = episode.overview,
                  rating = episode.rating,
                  artworkUrl = episode.stillUrl,
                  fallback = localVideo ?: selectedVideo,
                  tmdb = tmdb,
                  onClick = { localVideo?.let { MediaUtils.playFile(it, context, "episode_detail") } },
                  canPlay = localVideo != null,
                )
              }
            } else {
              items(localEpisodes, key = { "local_${it.video.path}" }) { episode ->
                EpisodeRow(
                  episodeNumber = episode.number,
                  title = episode.episodeTitle,
                  synopsis = "Episode details will appear when available from TMDB.",
                  rating = null,
                  artworkUrl = null,
                  fallback = episode.video,
                  tmdb = tmdb,
                  onClick = { MediaUtils.playFile(episode.video, context, "episode_detail") },
                  canPlay = true,
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun TmdbArtwork(tmdb: TmdbRepository, url: String?, fallback: Video, modifier: Modifier, widthPx: Int, heightPx: Int) {
  var bitmap by remember(url, fallback.path) { mutableStateOf<android.graphics.Bitmap?>(null) }
  LaunchedEffect(url, fallback.path) {
    bitmap = if (url != null) tmdb.loadArtwork(url) else null
  }
  Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
    val artwork = bitmap
    if (artwork != null) {
      androidx.compose.foundation.Image(artwork.asImageBitmap(), contentDescription = "TMDB artwork", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    } else {
      LocalPoster(fallback, Modifier.fillMaxSize(), widthPx, heightPx)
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
    Text(value, modifier = Modifier.weight(1f), maxLines = 3, overflow = TextOverflow.Ellipsis)
  }
}

private data class EpisodeMatch(val season: Int, val number: Int, val video: Video, val episodeTitle: String)

private fun parseEpisode(video: Video): EpisodeMatch? {
  val match = Regex("(?i)S(\\d{1,2})[ ._-]*E(\\d{1,2})").find(video.displayName) ?: return null
  val season = match.groupValues[1].toIntOrNull() ?: return null
  val number = match.groupValues[2].toIntOrNull() ?: return null
  val raw = video.displayName.substringAfter(match.value).substringBeforeLast('.', "")
  val title = raw.replace(Regex("^[ ._-]+"), "").replace(Regex("[._]+"), " ").trim().ifBlank { "Episode $number" }
  return EpisodeMatch(season, number, video, title)
}

@Composable
private fun EpisodeRow(
  episodeNumber: Int,
  title: String,
  synopsis: String,
  rating: Double?,
  artworkUrl: String?,
  fallback: Video,
  tmdb: TmdbRepository,
  onClick: () -> Unit,
  canPlay: Boolean,
) {
  Row(
    Modifier.fillMaxWidth().clickable(enabled = canPlay, onClick = onClick).padding(horizontal = 18.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Box(Modifier.width(142.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp))) {
      TmdbArtwork(tmdb, artworkUrl, fallback, Modifier.fillMaxSize(), 360, 203)
      if (canPlay) Icon(Icons.Default.PlayArrow, contentDescription = "Play episode", modifier = Modifier.align(Alignment.Center), tint = Color.White)
    }
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Text("$episodeNumber. $title", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
      Text("${fallback.durationFormatted}${rating?.let { "  •  TMDB %.1f".format(it) }.orEmpty()}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      Text(synopsis.ifBlank { "No episode synopsis available." }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
  }
}

private fun extractYear(filename: String): String? = Regex("(?<!\\d)(19\\d{2}|20\\d{2})(?!\\d)").find(filename)?.value
