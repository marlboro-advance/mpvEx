package app.marlboroadvance.mpvex.ui.browser.home

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.lifecycle.viewmodel.compose.viewModel
import app.marlboroadvance.mpvex.domain.media.model.Video
import app.marlboroadvance.mpvex.domain.playbackstate.repository.PlaybackStateRepository
import app.marlboroadvance.mpvex.presentation.Screen
import app.marlboroadvance.mpvex.repository.MediaFileRepository
import app.marlboroadvance.mpvex.ui.browser.folderlist.FolderListViewModel
import app.marlboroadvance.mpvex.ui.utils.LocalBackStack
import app.marlboroadvance.mpvex.utils.permission.PermissionUtils
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.PermissionStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.koin.compose.koinInject

private data class HomeVideo(val video: Video, val progress: Float?)

@Serializable
object HomePosterScreen : Screen {
  @OptIn(ExperimentalMaterial3Api::class, ExperimentalPermissionsApi::class)
  @Composable
  override fun Content() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val backStack = LocalBackStack.current
    val foldersViewModel: FolderListViewModel = viewModel(
      factory = FolderListViewModel.factory(context.applicationContext as Application),
    )
    val folders by foldersViewModel.videoFolders.collectAsState()
    val isLoading by foldersViewModel.isLoading.collectAsState()
    val loadComplete by foldersViewModel.hasCompletedInitialLoad.collectAsState()
    val playbackRepository = koinInject<PlaybackStateRepository>()
    var library by remember { mutableStateOf<List<HomeVideo>>(emptyList()) }
    var libraryLoading by remember { mutableStateOf(true) }
    val permission = PermissionUtils.handleStoragePermission { foldersViewModel.refresh() }

    LaunchedEffect(folders, loadComplete, permission.status) {
      if (permission.status != PermissionStatus.Granted) return@LaunchedEffect
      libraryLoading = true
      library = withContext(Dispatchers.IO) {
        val videos = MediaFileRepository.getVideosForBuckets(
          context,
          folders.map { it.bucketId }.toSet(),
        ).distinctBy { it.path }
        videos.map { video ->
          val state = runCatching { playbackRepository.getVideoDataByTitle(video.displayName) }.getOrNull()
          val progress = if (state != null && video.duration > 0) {
            ((video.duration / 1000f - state.timeRemaining) / (video.duration / 1000f)).coerceIn(0f, 1f)
          } else null
          HomeVideo(video, progress?.takeIf { it in 0.01f..0.99f })
        }.sortedByDescending { it.video.dateModified }
      }
      libraryLoading = false
    }

    Scaffold(
      topBar = { TopAppBar(title = { Text("mpvEx", fontWeight = FontWeight.Bold) }) },
    ) { padding ->
      when {
        permission.status != PermissionStatus.Granted -> Box(
          Modifier.fillMaxSize().padding(padding),
          contentAlignment = Alignment.Center,
        ) {
          Button(onClick = { permission.launchPermissionRequest() }) { Text("Allow video access") }
        }
        libraryLoading && library.isEmpty() -> Box(
          Modifier.fillMaxSize().padding(padding),
          contentAlignment = Alignment.Center,
        ) { CircularProgressIndicator() }
        library.isEmpty() -> Box(
          Modifier.fillMaxSize().padding(padding).padding(24.dp),
          contentAlignment = Alignment.Center,
        ) {
          Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.Movie, contentDescription = null, modifier = Modifier.size(48.dp))
            Spacer(Modifier.height(12.dp))
            Text("Your library is empty", style = MaterialTheme.typography.titleLarge)
            Text("Downloaded videos will appear here as posters.", color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
        }
        else -> {
          val continueWatching = remember(library) { library.filter { it.progress != null }.take(12) }
          val latest = remember(library) { library.take(20) }
          val featured = continueWatching.firstOrNull() ?: latest.firstOrNull()
          LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
          ) {
            if (featured != null) {
              item(key = "featured") {
                FeaturedTitle(
                  item = featured,
                  onClick = {
                    backStack.add(VideoDetailScreen(featured.video.path, featured.video.bucketId))
                  },
                )
              }
            }
            if (continueWatching.isNotEmpty()) {
              item(key = "continue-heading") { ShelfHeading("Continue watching") }
              item(key = "continue-row") {
                PosterShelf(continueWatching, onVideoClick = { item ->
                  backStack.add(VideoDetailScreen(item.video.path, item.video.bucketId))
                })
              }
            }
            item(key = "recent-heading") { ShelfHeading("Recently added") }
            item(key = "recent-row") {
              PosterShelf(latest, onVideoClick = { item ->
                backStack.add(VideoDetailScreen(item.video.path, item.video.bucketId))
              })
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ShelfHeading(title: String) {
  Text(
    title,
    modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 4.dp),
    style = MaterialTheme.typography.titleLarge,
    fontWeight = FontWeight.Bold,
  )
}

@Composable
private fun PosterShelf(items: List<HomeVideo>, onVideoClick: (HomeVideo) -> Unit) {
  Row(
    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    contentPadding = PaddingValues(horizontal = 18.dp),
  ) {
    items.forEach { item ->
      Column(
        modifier = Modifier.width(132.dp).clickable { onVideoClick(item) },
      ) {
        Box(
          Modifier.fillMaxWidth().aspectRatio(0.68f).clip(RoundedCornerShape(12.dp)),
        ) {
          LocalPoster(item.video, Modifier.fillMaxSize())
          item.progress?.let { progress ->
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(4.dp).background(Color.Black.copy(alpha = .7f)))
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(progress).height(4.dp).background(MaterialTheme.colorScheme.primary))
          }
        }
        Spacer(Modifier.height(7.dp))
        Text(
          displayTitle(item.video),
          style = MaterialTheme.typography.titleSmall,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}

@Composable
private fun FeaturedTitle(item: HomeVideo, onClick: () -> Unit) {
  Box(
    Modifier.fillMaxWidth().height(390.dp).clickable(onClick = onClick),
  ) {
    LocalPoster(item.video, Modifier.fillMaxSize(), widthPx = 900, heightPx = 520)
    Box(
      Modifier.fillMaxSize().background(
        Brush.verticalGradient(
          0f to Color.Black.copy(alpha = .05f),
          .42f to Color.Black.copy(alpha = .22f),
          1f to Color.Black.copy(alpha = .94f),
        ),
      ),
    )
    Column(
      Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 22.dp, vertical = 26.dp),
    ) {
      Text("${if (item.progress != null) "CONTINUE WATCHING" else "IN YOUR LIBRARY"}", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = .8f), fontWeight = FontWeight.Bold)
      Spacer(Modifier.height(6.dp))
      Text(displayTitle(item.video), style = MaterialTheme.typography.headlineMedium, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
      Spacer(Modifier.height(6.dp))
      Text("${item.video.resolution.takeUnless { it == "--" } ?: "Video"}  •  ${item.video.durationFormatted}", style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = .82f))
      Spacer(Modifier.height(12.dp))
      Button(onClick = onClick) {
        Icon(Icons.Default.PlayArrow, contentDescription = null)
        Text("  Details")
      }
    }
  }
}

@Composable
private fun LocalPoster(video: Video, modifier: Modifier = Modifier, widthPx: Int = 420, heightPx: Int = 620) {
  val repository = koinInject<app.marlboroadvance.mpvex.domain.thumbnail.ThumbnailRepository>()
  var bitmap by remember(video.path, widthPx, heightPx) {
    mutableStateOf(repository.getThumbnailFromMemory(video, widthPx, heightPx))
  }
  LaunchedEffect(video.path, widthPx, heightPx) {
    if (bitmap == null) bitmap = withContext(Dispatchers.IO) { repository.getThumbnail(video, widthPx, heightPx) }
  }
  Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
    bitmap?.let {
      androidx.compose.foundation.Image(
        bitmap = it.asImageBitmap(),
        contentDescription = "Video poster for ${displayTitle(video)}",
        modifier = Modifier.fillMaxSize(),
        contentScale = ContentScale.Crop,
      )
    } ?: Icon(Icons.Default.Movie, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(36.dp))
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .15f)))))
  }
}

internal fun displayTitle(video: Video): String =
  video.displayName.substringBeforeLast('.', video.displayName)
    .replace(Regex("(?i)[._]+"), " ")
    .replace(Regex("(?i)\\s*\\bS\\d{1,2}E\\d{1,2}\\b.*$"), "")
    .replace(Regex("\\s+"), " ")
    .trim()
