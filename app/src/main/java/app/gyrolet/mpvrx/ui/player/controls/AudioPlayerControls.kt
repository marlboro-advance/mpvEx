/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.ui.player.controls

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.palette.graphics.Palette
import app.gyrolet.mpvrx.R
import app.gyrolet.mpvrx.data.artwork.MotionArtworkQuery
import app.gyrolet.mpvrx.database.repository.PlaylistRepository
import app.gyrolet.mpvrx.domain.media.model.Video
import app.gyrolet.mpvrx.domain.thumbnail.EmbeddedArtworkResolver
import app.gyrolet.mpvrx.domain.thumbnail.getArtwork
import app.gyrolet.mpvrx.domain.thumbnail.isLocalArtworkSource
import app.gyrolet.mpvrx.preferences.AppearancePreferences
import app.gyrolet.mpvrx.preferences.AudioPreferences
import app.gyrolet.mpvrx.preferences.AudioVisualizerStyle
import app.gyrolet.mpvrx.preferences.BrowserPreferences
import app.gyrolet.mpvrx.preferences.LyricsTranslationDisplayMode
import app.gyrolet.mpvrx.preferences.PlayerButton
import app.gyrolet.mpvrx.preferences.PlayerPreferences
import app.gyrolet.mpvrx.preferences.preference.collectAsState
import app.gyrolet.mpvrx.presentation.components.AudioFormatArtworkBadge
import app.gyrolet.mpvrx.presentation.components.RemoteImage
import app.gyrolet.mpvrx.repository.JellyfinRepository
import app.gyrolet.mpvrx.repository.NavidromeRepository
import app.gyrolet.mpvrx.ui.browser.dialogs.AddToPlaylistDialog
import app.gyrolet.mpvrx.ui.browser.dialogs.toPlaylistCandidates
import app.gyrolet.mpvrx.ui.icons.AnimatedIcon
import app.gyrolet.mpvrx.ui.icons.Icon
import app.gyrolet.mpvrx.ui.icons.Icons
import app.gyrolet.mpvrx.ui.liquidglass.LocalKyantPlayerBackdrop
import app.gyrolet.mpvrx.ui.liquidglass.outsideShadow
import app.gyrolet.mpvrx.ui.player.AudioQuality
import app.gyrolet.mpvrx.ui.player.BEST_PART_MIN_DURATION_MS
import app.gyrolet.mpvrx.ui.player.DeclaredPlaybackMediaKind
import app.gyrolet.mpvrx.ui.player.EmbeddedMotionArtwork
import app.gyrolet.mpvrx.ui.player.InAppMusicSheetState
import app.gyrolet.mpvrx.ui.player.MotionArtworkImage
import app.gyrolet.mpvrx.ui.player.Panels
import app.gyrolet.mpvrx.ui.player.PlaybackPhase
import app.gyrolet.mpvrx.ui.player.PlaybackQueueReducer
import app.gyrolet.mpvrx.ui.player.PlaybackSession
import app.gyrolet.mpvrx.ui.player.PlayerSheetDestination
import app.gyrolet.mpvrx.ui.player.PlayerViewModel
import app.gyrolet.mpvrx.ui.player.RepeatMode
import app.gyrolet.mpvrx.ui.player.Sheets
import app.gyrolet.mpvrx.ui.player.controls.components.AbLoopIcon
import app.gyrolet.mpvrx.ui.player.controls.components.BestPartButton
import app.gyrolet.mpvrx.ui.player.controls.components.FormatBadge
import app.gyrolet.mpvrx.ui.player.controls.components.MiniAudioVisualizer
import app.gyrolet.mpvrx.ui.player.controls.components.SeekbarWithTimers
import app.gyrolet.mpvrx.ui.player.controls.components.SweepingLyricText
import app.gyrolet.mpvrx.ui.player.controls.components.hasRtlDirection
import app.gyrolet.mpvrx.ui.player.controls.components.lyricCharacterPosition
import app.gyrolet.mpvrx.ui.player.controls.components.lyricSweepX
import app.gyrolet.mpvrx.ui.player.controls.components.lyricWordEndTime
import app.gyrolet.mpvrx.ui.player.controls.components.lyricWordSpans
import app.gyrolet.mpvrx.ui.player.controls.components.rememberSmoothedPositionMs
import app.gyrolet.mpvrx.ui.player.controls.components.rememberTvInitialFocusRequester
import app.gyrolet.mpvrx.ui.player.controls.components.sheets.AudioOutputGlyph
import app.gyrolet.mpvrx.ui.player.controls.components.sheets.PlaylistItem
import app.gyrolet.mpvrx.ui.player.controls.components.stableNumericWidth
import app.gyrolet.mpvrx.ui.player.controls.components.tvFocusHighlight
import app.gyrolet.mpvrx.ui.player.controls.components.tvInitialFocus
import app.gyrolet.mpvrx.ui.player.controls.components.withTabularDigits
import app.gyrolet.mpvrx.ui.player.declaredMediaKind
import app.gyrolet.mpvrx.ui.player.inAppMusicSheetDrag
import app.gyrolet.mpvrx.ui.player.playerSheetAnchor
import app.gyrolet.mpvrx.ui.player.rememberMotionArtworkDrawable
import app.gyrolet.mpvrx.ui.player.resolveAudioFormatInfo
import app.gyrolet.mpvrx.ui.player.resolveUri
import app.gyrolet.mpvrx.ui.player.swipeDownToMiniPlayer
import app.gyrolet.mpvrx.ui.player.visualizer.AudioFeatures
import app.gyrolet.mpvrx.ui.player.visualizer.AudioSpectrumAnalyzer
import app.gyrolet.mpvrx.ui.player.visualizer.BlobOverlay
import app.gyrolet.mpvrx.ui.player.visualizer.CuboidOverlay
import app.gyrolet.mpvrx.ui.player.visualizer.GalaxyOverlay
import app.gyrolet.mpvrx.ui.player.visualizer.MpvPcmCapture
import app.gyrolet.mpvrx.ui.player.visualizer.ParticleOverlay
import app.gyrolet.mpvrx.ui.player.visualizer.VisualizerPalette
import app.gyrolet.mpvrx.ui.player.visualizer.rememberAudioVisualizerFeatures
import app.gyrolet.mpvrx.ui.theme.AppMotion
import app.gyrolet.mpvrx.ui.theme.DarkMode
import app.gyrolet.mpvrx.ui.theme.appPressFeedback
import app.gyrolet.mpvrx.ui.theme.fontFamilyForText
import app.gyrolet.mpvrx.ui.utils.ReorderFeedback
import app.gyrolet.mpvrx.ui.utils.dragElevation
import app.gyrolet.mpvrx.ui.utils.isMpvOptionOwnedByConfig
import app.gyrolet.mpvrx.ui.utils.rememberAppHaptics
import app.gyrolet.mpvrx.ui.utils.rememberReorderFeedback
import app.gyrolet.mpvrx.utils.device.DeviceFormFactor
import app.gyrolet.mpvrx.utils.media.HttpUtils
import com.kyant.backdrop.Backdrop
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import sh.calvin.reorderable.ReorderableCollectionItemScope
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.roundToInt

internal data class AudioPresentationMetadata(
  val artwork: Bitmap?,
  val artist: String?,
  val motionArtwork: ByteArray? = null,
  val folderMotionArtworkUri: String? = null,
)

/**
 * One bounded native-metadata pipeline for the current song, swipe previews, and queue rows.
 *
 * Previously each consumer created its own MediaMetadataRetriever (and the current track created a
 * second retriever just for artist fallback), so entering Now Playing could parse the same file
 * several times and hold several native retrievers concurrently. The cache is byte-sized by
 * artwork memory, metadata-only/missing-art entries still consume a small fixed weight, and the
 * mutex intentionally serializes cache misses to cap native decoder/retriever pressure.
 */
private object AudioPresentationMetadataCache {
  private const val MAX_CACHE_KB = 16 * 1024
  private const val METADATA_ONLY_WEIGHT_KB = 64

  @Volatile private var loadMutex = Mutex()
  private var activeRevision = -1L

  fun invalidate(revision: Long) =
    synchronized(cache) {
      if (activeRevision != revision) {
        activeRevision = revision
        cache.evictAll()
        loadMutex = Mutex()
      }
    }

  private val cache =
    object : LruCache<String, AudioPresentationMetadata>(MAX_CACHE_KB) {
      override fun sizeOf(
        key: String,
        value: AudioPresentationMetadata,
      ): Int =
        maxOf(
          METADATA_ONLY_WEIGHT_KB,
          ((value.artwork?.byteCount ?: 0) + (value.motionArtwork?.size ?: 0)) / 1024,
        )
    }

  private fun cacheKey(
    pathOrUri: String,
    artworkUri: String?,
  ): String = "$pathOrUri\u0000${artworkUri.orEmpty()}"

  suspend fun resolve(
    context: android.content.Context,
    pathOrUri: String,
    artworkUri: String?,
    repository: app.gyrolet.mpvrx.domain.thumbnail.ThumbnailRepository,
    generator: app.gyrolet.mpvrx.preferences.ThumbnailGenerator,
    revision: Long,
  ): AudioPresentationMetadata =
    withContext(Dispatchers.IO) {
      val key = "${cacheKey(pathOrUri, artworkUri)}|$generator|$revision"
      synchronized(cache) { cache.get(key) }?.let { return@withContext it }

      val networkSource =
        app.gyrolet.mpvrx.domain.network.NetworkPlaybackUri
          .parse(pathOrUri)
      if (networkSource != null) {
        val loaded =
          AudioPresentationMetadata(
            artwork =
              EmbeddedArtworkResolver.decodeArtworkUri(context, artworkUri)
                ?: repository.getThumbnailForNetworkSource(
                  networkSource.connectionId,
                  networkSource.path.value,
                  512,
                  512,
                ),
            artist = null,
          )
        synchronized(cache) { if (activeRevision == revision) cache.put(key, loaded) }
        return@withContext loaded
      }

      // An old native retriever may still be unwinding; Android artwork must not wait for it.
      val localFolderMotion =
        app.gyrolet.mpvrx.domain.thumbnail.EmbeddedArtworkCandidates
          .audioFolderMotionPath(pathOrUri)
      if (
        isLocalArtworkSource(pathOrUri) &&
        generator != app.gyrolet.mpvrx.preferences.ThumbnailGenerator.Native &&
        generator != app.gyrolet.mpvrx.preferences.ThumbnailGenerator.MediaStore &&
        !pathOrUri.startsWith("content://", ignoreCase = true) &&
        localFolderMotion == null
      ) {
        return@withContext AudioPresentationMetadata(
          artwork = repository.getArtwork(pathOrUri),
          artist = null,
        )
      }
      loadMutex.withLock {
        synchronized(cache) { cache.get(key) }?.let { return@withLock it }
        val cleanPath =
          when {
            pathOrUri.startsWith("file://") -> Uri.parse(pathOrUri).path ?: pathOrUri.removePrefix("file://")
            pathOrUri.startsWith("content://") -> {
              val uri = Uri.parse(pathOrUri)
              uri.resolveUri(context, allowFdFallback = false)
            }
            else -> pathOrUri
          }
        val nativeArtworkUri =
          artworkUri?.takeUnless {
            isLocalArtworkSource(pathOrUri) && Uri.parse(it).authority == android.provider.MediaStore.AUTHORITY
          }
        val explicitArtwork = EmbeddedArtworkResolver.decodeArtworkUri(context, nativeArtworkUri)
        val isNetworkStream =
          pathOrUri.startsWith("http://", ignoreCase = true) || pathOrUri.startsWith("https://", ignoreCase = true)
        val retriever = if (!isNetworkStream) MediaMetadataRetriever() else null
        val loaded =
          try {
            if (retriever != null) {
              if (cleanPath != null && java.io.File(cleanPath).canRead()) {
                retriever.setDataSource(cleanPath)
              } else if (pathOrUri.startsWith("content://")) {
                val uri = Uri.parse(pathOrUri)
                try {
                  context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                    retriever.setDataSource(pfd.fileDescriptor)
                  }
                } catch (_: Exception) {
                  retriever.setDataSource(context, uri)
                }
              } else {
                retriever.setDataSource(context, Uri.parse(pathOrUri))
              }
            }

            // Priority: embedded artwork, folder cover.jpg, then animated folder cover.mp4.
            val pictureBytes = retriever?.embeddedPicture
            val embeddedArtwork =
              retriever?.let {
                EmbeddedArtworkResolver.decodeRetrieverArtwork(it, pictureBytes)
              }
                ?: if (isLocalArtworkSource(pathOrUri) &&
                  generator != app.gyrolet.mpvrx.preferences.ThumbnailGenerator.MediaStore
                ) {
                  repository.getArtwork(pathOrUri)
                } else {
                  null
                }
            val sidecarArtwork =
              if (embeddedArtwork == null) {
                EmbeddedArtworkResolver.decodeAudioSidecar(cleanPath ?: pathOrUri)
              } else {
                null
              }
            // Keep a still image underneath while a selected motion cover buffers.
            val folderMotion =
              if (embeddedArtwork == null && sidecarArtwork == null) {
                app.gyrolet.mpvrx.domain.thumbnail.EmbeddedArtworkCandidates
                  .audioFolderMotionPath(cleanPath ?: pathOrUri)
              } else {
                null
              }
            AudioPresentationMetadata(
              artwork = embeddedArtwork ?: sidecarArtwork ?: explicitArtwork,
              artist =
                retriever?.let {
                  it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    ?: it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
                    ?: it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_AUTHOR)
                    ?: it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COMPOSER)
                } ?: if (!isNetworkStream &&
                  app.gyrolet.mpvrx.ui.browser.music.MatroskaAudioTagReader
                    .isMatroska(cleanPath ?: pathOrUri)
                ) {
                  app.gyrolet.mpvrx.ui.browser.music.MatroskaAudioTagReader
                    .read(context, Uri.parse(pathOrUri), cleanPath ?: pathOrUri)
                    ?.artist
                } else {
                  null
                },
              motionArtwork = EmbeddedMotionArtwork.animatedBytes(pictureBytes),
              folderMotionArtworkUri = folderMotion,
            )
          } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
          } catch (error: Exception) {
            app.gyrolet.mpvrx.utils.logging.Log
              .w("AudioPresentation", "Could not read audio metadata", error)
            val fallbackArtwork =
              (
                if (isLocalArtworkSource(pathOrUri) &&
                  generator != app.gyrolet.mpvrx.preferences.ThumbnailGenerator.MediaStore
                ) {
                  repository.getArtwork(pathOrUri)
                } else {
                  null
                }
              ) ?: explicitArtwork ?: if (cleanPath != null && !isNetworkStream) {
                EmbeddedArtworkResolver.decodeSidecar(cleanPath)
              } else {
                null
              }
            AudioPresentationMetadata(
              artwork = fallbackArtwork,
              artist = null,
              folderMotionArtworkUri =
                if (fallbackArtwork == null) {
                  localFolderMotion
                    ?: app.gyrolet.mpvrx.domain.thumbnail.EmbeddedArtworkCandidates.audioFolderMotionPath(
                      cleanPath ?: pathOrUri,
                    )
                } else {
                  null
                },
            )
          } finally {
            val _ = runCatching { retriever?.release() }
          }

        synchronized(cache) { if (activeRevision == revision) cache.put(key, loaded) }
        loaded
      }
    }
}

@Composable
internal fun rememberAudioPresentationMetadata(
  pathOrUri: String?,
  artworkUri: String? = null,
): AudioPresentationMetadata? {
  val context = LocalContext.current
  val repository = koinInject<app.gyrolet.mpvrx.domain.thumbnail.ThumbnailRepository>()
  val revision by repository.cacheRevision.collectAsState()
  val generator by koinInject<BrowserPreferences>().thumbnailGenerator.collectAsState()
  AudioPresentationMetadataCache.invalidate(revision)
  var metadata by remember(pathOrUri, artworkUri, generator, revision) {
    mutableStateOf<AudioPresentationMetadata?>(null)
  }
  LaunchedEffect(pathOrUri, artworkUri, generator, revision) {
    metadata =
      if (pathOrUri.isNullOrBlank()) {
        null
      } else {
        AudioPresentationMetadataCache.resolve(context, pathOrUri, artworkUri, repository, generator, revision)
      }
  }
  return metadata
}

/** FongMi build: decodes the cover mpv parsed from the playing file, once per [key]. */
@Composable
internal fun rememberMpvAlbumArt(
  enabled: Boolean,
  key: Any?,
): Bitmap? {
  val active = enabled && app.gyrolet.mpvrx.ui.player.FongMiMpv.isBuildSupported
  val artwork by androidx.compose.runtime.produceState<Bitmap?>(null, active, key) {
    value =
      if (!active) {
        null
      } else {
        withContext(Dispatchers.IO) {
          PlaybackSession.albumArtBytes()?.let { bytes ->
            runCatching { android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
          }
        }
      }
  }
  return artwork
}

@Composable
internal fun rememberAudioAlbumArt(
  pathOrUri: String?,
  artworkUri: String? = null,
): Bitmap? = rememberAudioPresentationMetadata(pathOrUri, artworkUri)?.artwork

private val QueueRowArtworkSize = 44.dp

/**
 * Cover for an up-next row. Local tracks load at the row's size through the shared thumbnail
 * cache: the now-playing loader decodes 960 px covers, about 16 times the memory a row needs,
 * and a screenful of those pushed the music library's thumbnails out of that cache.
 */
@Composable
private fun rememberQueueRowArtwork(
  pathOrUri: String,
  artworkUri: String,
): Bitmap? {
  if (!isLocalArtworkSource(pathOrUri)) return rememberAudioAlbumArt(pathOrUri, artworkUri)
  val context = LocalContext.current
  val repository = koinInject<app.gyrolet.mpvrx.domain.thumbnail.ThumbnailRepository>()
  val revision by repository.cacheRevision.collectAsState()
  val generator by koinInject<BrowserPreferences>().thumbnailGenerator.collectAsState()
  val sizePx = with(LocalDensity.current) { QueueRowArtworkSize.roundToPx() }
  val artwork by produceState<Bitmap?>(null, pathOrUri, artworkUri, sizePx, generator, revision) {
    value = repository.getArtwork(pathOrUri, widthPx = sizePx)
    // The now-playing loader's last resort: the item's own local cover. MediaStore album art is
    // what the thumbnail already shows, and the row draws web covers itself.
    val explicitCover =
      artworkUri.takeIf {
        value == null &&
          it.isNotBlank() &&
          !it.startsWith("http://", ignoreCase = true) &&
          !it.startsWith("https://", ignoreCase = true) &&
          Uri.parse(it).authority != android.provider.MediaStore.AUTHORITY
      }
    if (explicitCover != null) {
      value = withContext(Dispatchers.IO) { EmbeddedArtworkResolver.decodeArtworkUri(context, explicitCover) }
    }
  }
  return artwork
}

private fun contrastingVisualizerTone(
  colorArgb: Int,
  backgrounds: List<Int>,
): Int {
  val hsl = FloatArray(3)
  ColorUtils.colorToHSL(colorArgb, hsl)
  if (hsl[1] >= 0.12f) hsl[1] = hsl[1].coerceIn(0.45f, 0.85f)
  val originalLightness = hsl[2].coerceIn(0.18f, 0.82f)
  val candidates =
    (0..32).map { step ->
      val lightness = 0.18f + step * 0.02f
      hsl[2] = lightness
      val color = ColorUtils.HSLToColor(hsl)
      val contrast =
        backgrounds.minOf { background ->
          ColorUtils.calculateContrast(
            ColorUtils.compositeColors(ColorUtils.setAlphaComponent(color, 220), background),
            background,
          )
        }
      Triple(color, contrast, abs(lightness - originalLightness))
    }
  return candidates.filter { it.second >= 3.0 }.minByOrNull { it.third }?.first
    ?: candidates.maxBy { it.second }.first
}

private fun VisualizerPalette.withThemeContrast(backgrounds: List<Int>): VisualizerPalette =
  copy(
    primary = contrastingVisualizerTone(primary, backgrounds),
    secondary = contrastingVisualizerTone(secondary, backgrounds),
    tertiary = contrastingVisualizerTone(tertiary, backgrounds),
  )

private fun artworkVisualizerPalette(
  bitmap: Bitmap,
  materialPalette: VisualizerPalette,
): VisualizerPalette {
  val extracted =
    Palette
      .from(bitmap)
      .maximumColorCount(20)
      .clearFilters()
      .generate()
  val maximumPopulation = extracted.swatches.maxOfOrNull { it.population }?.coerceAtLeast(1) ?: 1
  val rankedSwatches =
    extracted.swatches
      .filter { it.hsl[1] >= 0.18f && it.hsl[2] in 0.12f..0.88f }
      .ifEmpty { extracted.swatches.filter { it.hsl[2] in 0.08f..0.92f }.ifEmpty { extracted.swatches } }
      .sortedByDescending { swatch ->
        val population = swatch.population.toFloat() / maximumPopulation
        val centeredLightness = 1f - abs(swatch.hsl[2] - 0.52f)
        swatch.hsl[1] * 0.58f + population * 0.27f + centeredLightness * 0.15f
      }
  val accents = mutableListOf<Palette.Swatch>()
  for (swatch in rankedSwatches) {
    val similar =
      accents.any { existing ->
        val hueDistance = abs(existing.hsl[0] - swatch.hsl[0])
        minOf(hueDistance, 360f - hueDistance) < 30f &&
          abs(existing.hsl[1] - swatch.hsl[1]) < 0.25f &&
          abs(existing.hsl[2] - swatch.hsl[2]) < 0.18f
      }
    if (!similar) accents += swatch
    if (accents.size == 3) break
  }
  val primary = accents.firstOrNull()?.rgb ?: materialPalette.primary
  val secondary = accents.getOrNull(1)?.rgb ?: primary
  return materialPalette.copy(
    primary = primary,
    secondary = secondary,
    tertiary = accents.getOrNull(2)?.rgb ?: secondary,
  )
}

@Composable
private fun Modifier.audioPlaybackGestures(
  viewModel: PlayerViewModel,
  onTap: () -> Unit,
  onHold: () -> Unit,
  enablePlaybackDoubleTap: Boolean = true,
): Modifier {
  val tap by rememberUpdatedState(onTap)
  val hold by rememberUpdatedState(onHold)
  return this
    .semantics {
      onClick {
        tap()
        true
      }
      onLongClick {
        hold()
        true
      }
    }.pointerInput(viewModel, enablePlaybackDoubleTap) {
      detectTapGestures(
        onTap = { tap() },
        onLongPress = { hold() },
        onDoubleTap =
          if (enablePlaybackDoubleTap) {
            { position: Offset ->
              when {
                position.x < size.width / 3f -> viewModel.handleLeftTap()
                position.x > size.width * 2f / 3f -> viewModel.handleRightTap()
                else -> viewModel.handleCenterTap()
              }
            }
          } else {
            null
          },
      )
    }
}

@Composable
private fun AudioVisualizerViewport(
  viewModel: PlayerViewModel,
  style: AudioVisualizerStyle,
  palette: VisualizerPalette,
  isPlaying: Boolean,
  isSheetOpen: Boolean,
  features: AudioFeatures,
  onClick: () -> Unit,
  onLongClick: () -> Unit,
  modifier: Modifier = Modifier,
  landscape: Boolean = false,
) {
  Box(
    modifier =
      modifier.audioPlaybackGestures(viewModel, onClick, onLongClick),
    contentAlignment = Alignment.Center,
  ) {
    val rendererModifier =
      Modifier
        .fillMaxSize()
        .then(
          if (landscape || style == AudioVisualizerStyle.Cuboid) {
            Modifier
              .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
              .drawWithCache {
                // Landscape melts into the controls beside it, portrait into the controls below.
                val edgeFade =
                  if (landscape) {
                    val rtl = layoutDirection == LayoutDirection.Rtl
                    Brush.horizontalGradient(
                      0f to Color.White,
                      0.72f to Color.White,
                      1f to Color.Transparent,
                      startX = if (rtl) size.width else 0f,
                      endX = if (rtl) 0f else size.width,
                    )
                  } else {
                    Brush.verticalGradient(
                      0f to Color.White,
                      0.78f to Color.White,
                      1f to Color.Transparent,
                      startY = 0f,
                      endY = size.height,
                    )
                  }
                onDrawWithContent {
                  drawContent()
                  drawRect(brush = edgeFade, blendMode = BlendMode.DstIn)
                }
              }
          } else {
            Modifier
          },
        )

    when (style) {
      AudioVisualizerStyle.Galaxy ->
        GalaxyOverlay(
          palette = palette,
          isSheetOpen = isSheetOpen,
          features = features,
          modifier = rendererModifier,
        )
      AudioVisualizerStyle.Blob ->
        BlobOverlay(
          palette = palette,
          isSheetOpen = isSheetOpen,
          features = features,
          modifier = rendererModifier,
        )
      AudioVisualizerStyle.Cuboid ->
        CuboidOverlay(
          isPlaying = isPlaying,
          palette = palette,
          isSheetOpen = isSheetOpen,
          features = features,
          modifier = rendererModifier,
        )
      AudioVisualizerStyle.Particle ->
        ParticleOverlay(
          palette = palette,
          isSheetOpen = isSheetOpen,
          features = features,
          modifier = rendererModifier,
        )
    }
  }
}

/** One capture owner feeds the main visualizer and seekbar ribbon. */
@Composable
private fun AudioSpectrumCaptureEffect(
  enabled: Boolean,
  visualizerOn: Boolean,
  features: AudioFeatures,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val analyzerActive = remember(features) { AtomicBoolean(false) }
  // FongMi's mpv hands its decoded audio to the visualizers, which then need no microphone access.
  val readsMpvAudio = MpvPcmCapture.isSupported
  var hasRecordPermission by remember(context) {
    mutableStateOf(
      ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED,
    )
  }
  val recordPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      hasRecordPermission = granted
    }

  androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
    hasRecordPermission = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
      PackageManager.PERMISSION_GRANTED
  }

  // Opening the player never asks. Only turning the visualizer on asks, once per tap, and only when
  // it records the output; without the permission the visualizer simply stays still.
  var visualizerWasOn by remember { mutableStateOf(visualizerOn) }
  LaunchedEffect(visualizerOn) {
    hasRecordPermission = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
      PackageManager.PERMISSION_GRANTED
    if (visualizerOn && !visualizerWasOn && !hasRecordPermission && !readsMpvAudio) {
      recordPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }
    visualizerWasOn = visualizerOn
  }

  var isLifecycleStarted by remember {
    mutableStateOf(true)
  }
  val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
  DisposableEffect(lifecycleOwner) {
    isLifecycleStarted =
      lifecycleOwner.lifecycle.currentState
        .isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
    val observer =
      androidx.lifecycle.LifecycleEventObserver { _, _ ->
        isLifecycleStarted =
          lifecycleOwner.lifecycle.currentState
            .isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
      }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  DisposableEffect(enabled, hasRecordPermission, features, isLifecycleStarted) {
    val canCapture = readsMpvAudio || hasRecordPermission
    val analyzer = if (enabled && canCapture && isLifecycleStarted) AudioSpectrumAnalyzer(features) else null
    val job =
      scope.launch(Dispatchers.Default) {
        while (isActive && analyzer != null) {
          val captureFresh = features.active && features.hasRecentCapture(1_500_000_000L)
          if (!analyzerActive.get() || !captureFresh) {
            analyzerActive.set(analyzer.start(0).isSuccess)
          }
          kotlinx.coroutines.delay(if (analyzerActive.get()) 1_500L else 400L)
        }
      }
    onDispose {
      job.cancel()
      analyzerActive.set(false)
      analyzer?.close()
    }
  }
}

@Composable
private fun CoverArtCardImage(
  bitmap: Bitmap?,
  artworkUrl: String? = null,
  contentScale: ContentScale = ContentScale.Crop,
  motionArtwork: ByteArray? = null,
  localMotionArtworkUri: String? = null,
  isPlaying: Boolean = false,
  remoteMotionQuery: MotionArtworkQuery? = null,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val client = org.koin.compose.koinInject<okhttp3.OkHttpClient>()
  var remoteBitmap by remember(artworkUrl) {
    mutableStateOf<Bitmap?>(
      artworkUrl?.let {
        app.gyrolet.mpvrx.presentation.components.RemoteImageLoader
          .getFromMemory(it)
      },
    )
  }

  LaunchedEffect(artworkUrl) {
    if (artworkUrl.isNullOrBlank() ||
      (!artworkUrl.startsWith("http://", ignoreCase = true) && !artworkUrl.startsWith("https://", ignoreCase = true))
    ) {
      remoteBitmap = null
      return@LaunchedEffect
    }
    if (remoteBitmap == null) {
      remoteBitmap =
        withContext(Dispatchers.IO) {
          app.gyrolet.mpvrx.presentation.components.RemoteImageLoader
            .load(context, client, artworkUrl)
            ?: app.gyrolet.mpvrx.domain.thumbnail.EmbeddedArtworkResolver
              .decodeArtworkUri(context, artworkUrl)
        }
    }
  }

  val finalBitmap = bitmap ?: remoteBitmap
  val imageBitmap = remember(finalBitmap) { finalBitmap?.asImageBitmap() }
  val animatedDrawable = rememberMotionArtworkDrawable(motionArtwork)

  Box(modifier.fillMaxSize()) {
    if (imageBitmap != null) {
      Image(
        bitmap = imageBitmap,
        contentDescription = null,
        contentScale = contentScale,
        modifier = Modifier.fillMaxSize(),
      )
    } else if (animatedDrawable == null && localMotionArtworkUri == null) {
      Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = Icons.RoundedFilled.Audiotrack,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(64.dp),
        )
      }
    }
    // Motion layers sit above the still cover; until the first decoded frame, the
    // embedded/folder artwork underneath remains visible.
    if (animatedDrawable != null) {
      MotionArtworkImage(
        drawable = animatedDrawable,
        isPlaying = isPlaying,
        fit = contentScale == ContentScale.Fit,
        modifier = Modifier.fillMaxSize(),
      )
    } else if (localMotionArtworkUri != null) {
      LocalFolderMotionArtworkVideo(
        uri = localMotionArtworkUri,
        isPlaying = isPlaying,
        modifier = Modifier.fillMaxSize(),
      )
    }
    if (remoteMotionQuery != null && animatedDrawable == null) {
      RemoteMotionArtwork(
        query = remoteMotionQuery,
        isPlaying = isPlaying,
        modifier = Modifier.fillMaxSize(),
      )
    }
  }
}

private fun Modifier.artworkHeaderVignette(
  surfaceColor: () -> Color,
  height: Dp,
): Modifier =
  drawWithCache {
    val color = surfaceColor()
    val shade =
      Brush.verticalGradient(
        0f to color.copy(alpha = 0.26f),
        0.25f to color.copy(alpha = 0.22f),
        0.5f to color.copy(alpha = 0.13f),
        0.75f to color.copy(alpha = 0.04f),
        1f to color.copy(alpha = 0f),
        endY = height.toPx().coerceAtMost(size.height),
      )
    onDrawWithContent {
      drawContent()
      drawRect(shade)
    }
  }

@Composable
private fun ImmersiveArtworkBackground(
  bitmap: Bitmap?,
  artworkUrl: String?,
  motionArtwork: ByteArray?,
  localMotionArtworkUri: String?,
  remoteMotionQuery: MotionArtworkQuery?,
  isPlaying: Boolean,
  landscape: Boolean,
  swipeOffset: androidx.compose.runtime.State<Float>,
  previousBitmap: Bitmap?,
  previousArtworkUrl: String?,
  nextBitmap: Bitmap?,
  nextArtworkUrl: String?,
  hasPrevious: Boolean,
  hasNext: Boolean,
) {
  val reducedMotion = AppMotion.playerReducedMotion()
  val direction by remember(swipeOffset) {
    derivedStateOf {
      when {
        swipeOffset.value > 0f -> 1
        swipeOffset.value < 0f -> -1
        else -> 0
      }
    }
  }
  BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
    val artworkHeight = if (landscape) maxHeight else minOf(maxHeight * 0.64f, maxWidth * 1.7f)
    val viewportWidth = constraints.maxWidth.toFloat()
    Box(
      Modifier
        .fillMaxWidth()
        .height(artworkHeight)
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithCache {
          val artworkMask =
            if (landscape) {
              val rtl = layoutDirection == LayoutDirection.Rtl
              Brush.horizontalGradient(
                0f to Color.White,
                0.22f to Color.White,
                0.50f to Color.White.copy(alpha = 0.12f),
                1f to Color.Transparent,
                startX = if (rtl) size.width else 0f,
                endX = if (rtl) 0f else size.width,
              )
            } else {
              Brush.verticalGradient(
                0f to Color.White,
                0.48f to Color.White,
                1f to Color.Transparent,
              )
            }
          onDrawWithContent {
            drawContent()
            drawRect(artworkMask, blendMode = BlendMode.DstIn)
          }
        },
    ) {
      if (direction > 0 && hasPrevious) {
        Box(
          Modifier.fillMaxSize().graphicsLayer {
            translationX = -viewportWidth + swipeOffset.value.coerceIn(0f, viewportWidth)
          },
        ) {
          CoverArtCardImage(bitmap = previousBitmap, artworkUrl = previousArtworkUrl)
        }
      }
      if (direction < 0 && hasNext) {
        Box(
          Modifier.fillMaxSize().graphicsLayer {
            translationX = viewportWidth + swipeOffset.value.coerceIn(-viewportWidth, 0f)
          },
        ) {
          CoverArtCardImage(bitmap = nextBitmap, artworkUrl = nextArtworkUrl)
        }
      }
      Box(
        Modifier.fillMaxSize().graphicsLayer {
          translationX =
            swipeOffset.value.coerceIn(
              if (hasNext) -viewportWidth else 0f,
              if (hasPrevious) viewportWidth else 0f,
            )
        },
      ) {
        CoverArtCardImage(
          bitmap = bitmap,
          artworkUrl = artworkUrl,
          motionArtwork = motionArtwork.takeUnless { reducedMotion },
          localMotionArtworkUri = localMotionArtworkUri.takeUnless { reducedMotion },
          // The square cut, centre-cropped to fill the background. Providers' tall cuts often
          // inset the square cover on a plain backdrop, which left a small clip in a blank area.
          remoteMotionQuery = remoteMotionQuery.takeUnless { reducedMotion },
          isPlaying = isPlaying && !reducedMotion,
        )
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun AudioPlayerControls(
  viewModel: PlayerViewModel,
  mediaTitle: String?,
  onBackPress: () -> Unit,
  onOpenSheet: (Sheets) -> Unit,
  onOpenPanel: (Panels) -> Unit,
  onSwitchToVideo: () -> Unit,
  modifier: Modifier = Modifier,
  sheetBackdrop: Backdrop? = null,
  inAppSheet: InAppMusicSheetState? = null,
) {
  // The queue can move on while the app is in the background; catch the lyrics up on return.
  val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
  androidx.compose.runtime.DisposableEffect(lifecycleOwner, viewModel) {
    val observer =
      androidx.lifecycle.LifecycleEventObserver { _, event ->
        if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) viewModel.syncLyricsWithPlayback()
      }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }
  val speedConfigOwned = isMpvOptionOwnedByConfig("speed")
  val audioFiltersConfigOwned = isMpvOptionOwnedByConfig("af")
  val paused by PlaybackSession.propBoolean["pause"].collectAsState()
  val duration by PlaybackSession.propInt["duration"].collectAsState()
  val preciseDuration by viewModel.preciseDuration.collectAsState()
  val playbackState by PlaybackSession.state.collectAsStateWithLifecycle()
  val queueState by PlaybackSession.queue.collectAsStateWithLifecycle()
  val currentItem = playbackState.currentItem ?: queueState.currentItem
  val activeBook by app.gyrolet.mpvrx.ui.player.AudiobookPlayback.book
    .collectAsStateWithLifecycle()
  val audiobook = activeBook?.takeIf { it.book.id == currentItem?.audiobook?.bookId }
  val isAudiobook = currentItem?.audiobook != null
  val filePosition = viewModel.precisePosition.collectAsStateWithLifecycle()
  val playlistItems by viewModel.playlistItems.collectAsState()
  val isAudioOnly by viewModel.isAudioOnly.collectAsState()
  val playerPresentation by viewModel.playerPresentation.collectAsState()
  val switchedToAudio = playerPresentation == true
  val filteredPlaylist =
    remember(playlistItems, isAudioOnly, switchedToAudio) {
      if (isAudioOnly || switchedToAudio) playlistItems else playlistItems.filter { it.isAudio }
    }

  var showInPlaceLyrics by rememberSaveable { mutableStateOf(false) }
  var restoreInPlaceLyrics by rememberSaveable { mutableStateOf(false) }
  var tabletDualPaneTab by rememberSaveable { mutableIntStateOf(0) }
  var isLyricsFullscreen by remember { mutableStateOf(false) }
  var lastUserInteractionTime by remember { mutableLongStateOf(System.currentTimeMillis()) }

  val resetInactivityTimer = {
    lastUserInteractionTime = System.currentTimeMillis()
    if (isLyricsFullscreen) {
      isLyricsFullscreen = false
    }
  }

  BackHandler(enabled = isLyricsFullscreen || showInPlaceLyrics) {
    if (isLyricsFullscreen) {
      resetInactivityTimer()
    } else if (showInPlaceLyrics) {
      showInPlaceLyrics = false
    }
  }

  val currentPath by PlaybackSession.propString["path"].collectAsState()
  val currentStreamFilename by PlaybackSession.propString["stream-open-filename"].collectAsState()
  val mediaPath = currentPath?.takeIf { it.isNotBlank() } ?: currentStreamFilename
  val currentMediaSource =
    currentItem?.originalUri?.takeIf { it.isNotBlank() }
      ?: currentItem?.playableUri?.takeIf { it.isNotBlank() }
      ?: mediaPath

  val playbackSpeed by PlaybackSession.propFloat["speed"].collectAsState()

  // Use the active decoder's metadata; the indicator must never start an artwork/file probe.
  val audioCodec by PlaybackSession.propString["current-tracks/audio/codec"].collectAsState()
  val audioCodecProfile by PlaybackSession.propString["current-tracks/audio/codec-profile"].collectAsState()
  val sampleRate by PlaybackSession.propInt["audio-params/samplerate"].collectAsState()
  val bitsPerSample by PlaybackSession.propString["metadata/by-key/BITS_PER_SAMPLE"].collectAsState()
  val bitsPerSampleAlt by PlaybackSession.propString["metadata/by-key/bits_per_sample"].collectAsState()
  val audioTracks by viewModel.audioTracks.collectAsStateWithLifecycle()
  val selectedAudioTrack = audioTracks.firstOrNull { it.isSelected }
  val audioFormatInfo =
    remember(
      playbackState.generation,
      playbackState.phase,
      audioCodec,
      audioCodecProfile,
      sampleRate,
      bitsPerSample,
      bitsPerSampleAlt,
      selectedAudioTrack,
      audioTracks.size,
    ) {
      if (playbackState.phase != PlaybackPhase.READY && playbackState.phase != PlaybackPhase.BACKGROUND) {
        null
      } else {
        resolveAudioFormatInfo(
          codec = audioCodec?.takeIf(String::isNotBlank) ?: selectedAudioTrack?.codec,
          profile = audioCodecProfile?.takeIf(String::isNotBlank) ?: selectedAudioTrack?.codecProfile,
          sampleRate = selectedAudioTrack?.demuxSampleRate?.toInt()?.takeIf { it > 0 } ?: sampleRate,
          bitsPerSample =
            if (audioTracks.size <=
              1
            ) {
              bitsPerSample?.takeIf(String::isNotBlank) ?: bitsPerSampleAlt
            } else {
              null
            },
          bitrate = selectedAudioTrack?.effectiveBitrate,
          trackMetadata = selectedAudioTrack?.metadata,
        )
      }
    }
  val qualityLabel = stringResource((audioFormatInfo?.quality ?: AudioQuality.Unknown).labelRes)
  var showAudioFormatDetails by remember(currentItem?.stableId, mediaPath, selectedAudioTrack?.id) {
    mutableStateOf(false)
  }

  val currentArtworkUri =
    audiobook?.book?.coverUri?.takeIf(String::isNotBlank)
      ?: currentItem?.artworkUri?.takeIf { it.isNotBlank() }
      ?: filteredPlaylist
        .firstOrNull {
          it.isPlaying || it.path == mediaPath || it.uri.toString() == mediaPath
        }?.tvgLogo
        ?.takeIf { it.isNotBlank() }

  val currentAudioPresentation =
    rememberAudioPresentationMetadata(
      pathOrUri =
        currentMediaSource?.takeIf {
          isAudiobook ||
            isLocalArtworkSource(it) ||
            app.gyrolet.mpvrx.domain.network.NetworkPlaybackUri
              .parse(it) != null
        } ?: mediaPath?.takeIf { it.isNotBlank() } ?: currentMediaSource,
      artworkUri = currentArtworkUri,
    )
  // Android's retriever cannot read covers from streams; FongMi's mpv already parsed the file's own.
  val hasMpvAlbumArt by viewModel.hasAlbumArt.collectAsState()
  val mpvAlbumArt =
    rememberMpvAlbumArt(
      enabled = currentAudioPresentation != null && currentAudioPresentation.artwork == null && hasMpvAlbumArt,
      key = currentItem?.stableId,
    )
  val embeddedAlbumArt = currentAudioPresentation?.artwork ?: mpvAlbumArt

  val isYouTubeSource = HttpUtils.isYouTubeUrl(currentItem?.originalUri)
  val itemTitle =
    currentItem?.title?.takeIf {
      it.isNotBlank() && (!isYouTubeSource || !HttpUtils.isLikelyJunkTitle(it))
    }
  val controlsTitle =
    mediaTitle?.takeIf {
      it.isNotBlank() && (!isYouTubeSource || !HttpUtils.isLikelyJunkTitle(it))
    }
  var lastValidTitle by remember(currentItem?.stableId) {
    mutableStateOf(
      itemTitle?.stripAudioExtension()
        ?: controlsTitle?.stripAudioExtension()
        ?: "Audio Track",
    )
  }
  LaunchedEffect(currentItem?.stableId, itemTitle, controlsTitle) {
    val updatedTitle = itemTitle ?: controlsTitle
    if (!updatedTitle.isNullOrBlank()) {
      lastValidTitle = updatedTitle.stripAudioExtension()
    }
  }

  val context = LocalContext.current
  val rawArtist by PlaybackSession.propString["metadata/by-key/Artist"].collectAsState()
  val rawArtistAlt by PlaybackSession.propString["metadata/artist"].collectAsState()
  val rawAlbumArtist by PlaybackSession.propString["metadata/by-key/album_artist"].collectAsState()
  val rawPerformer by PlaybackSession.propString["metadata/by-key/PERFORMER"].collectAsState()
  val retrievedArtist = currentAudioPresentation?.artist

  val displayArtist =
    remember(
      audiobook?.book?.author,
      currentItem?.artist,
      rawArtist,
      rawArtistAlt,
      rawAlbumArtist,
      rawPerformer,
      retrievedArtist,
    ) {
      sequenceOf(
        audiobook?.book?.author,
        currentItem?.artist,
        rawArtist,
        rawArtistAlt,
        rawAlbumArtist,
        rawPerformer,
        retrievedArtist,
      ).filterNotNull()
        .firstOrNull { it.isNotBlank() } ?: "Unknown Artist"
    }

  val audioPreferences = koinInject<AudioPreferences>()
  val immersiveArtworkEnabled by audioPreferences.immersiveArtwork.collectAsState()
  val animatedAlbumArtwork by audioPreferences.animatedAlbumArtwork.collectAsState()
  val highQualityArtwork by audioPreferences.highQualityArtwork.collectAsState()
  val artworkQuery =
    rememberArtworkQuery(
      enabled = (animatedAlbumArtwork || highQualityArtwork) && !isAudiobook,
      phase = playbackState.phase,
      generation = playbackState.generation,
      itemTitle = currentItem?.title,
      mediaTitle = mediaTitle,
      artistFallback = displayArtist,
    )
  val motionQuery = artworkQuery?.takeIf { animatedAlbumArtwork }
  // The catalogue's own cover replaces the embedded one whatever its resolution; until it is
  // cached the embedded art shows, and it stays when no catalogue knows the song.
  val highQualityCover = rememberHighQualityArtwork(artworkQuery?.takeIf { highQualityArtwork })
  val albumArtBitmap = highQualityCover ?: embeddedAlbumArt
  val appearancePreferences = koinInject<AppearancePreferences>()
  val audioVisualizerStyle by audioPreferences.audioVisualizerStyle.collectAsState()
  val audioWavySeekbar by audioPreferences.audioWavySeekbar.collectAsState()
  val colorScheme = MaterialTheme.colorScheme
  val palette =
    remember(colorScheme) {
      VisualizerPalette(
        background = colorScheme.surface.toArgb(),
        primary = colorScheme.primary.toArgb(),
        secondary = colorScheme.secondary.toArgb(),
        tertiary = colorScheme.tertiary.toArgb(),
      )
    }
  val artworkPalette by produceState(
    initialValue = palette,
    key1 = albumArtBitmap,
    key2 = palette,
  ) {
    val artwork = albumArtBitmap
    value = palette
    value =
      if (artwork == null) {
        palette
      } else {
        withContext(Dispatchers.Default) {
          runCatching { artworkVisualizerPalette(artwork, palette) }.getOrDefault(palette)
        }
      }
  }

  val isPlaying = paused == false
  val currentDurSec =
    if (preciseDuration > 0f) {
      preciseDuration
    } else if ((duration ?: 0) > 0) {
      duration!!.toFloat()
    } else {
      currentItem?.durationSeconds?.takeIf { it > 0 }?.toFloat() ?: 0f
    }
  val currentVolumePercent by viewModel.currentVolumePercent.collectAsState()
  val volumeScale = currentVolumePercent / 100f
  val visualizerFeatures = rememberAudioVisualizerFeatures(isPlaying, volumeScale)

  // Hardware buttons, Bluetooth devices and system panels can change STREAM_MUSIC without
  // going through the player's volume callbacks. Keep the visualizer's gain synchronized while
  // the player is on screen; nothing draws that gain during background playback.
  LaunchedEffect(viewModel, isPlaying, lifecycleOwner) {
    lifecycleOwner.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
      viewModel.syncCurrentVolumeState()
      while (isPlaying && isActive) {
        kotlinx.coroutines.delay(200L)
        viewModel.syncCurrentVolumeState()
      }
    }
  }

  val repeatMode = queueState.repeatMode
  val shuffleEnabled = queueState.shuffleEnabled
  val playlistModeEnabled = queueState.isExplicitQueue
  val showVisualizer by viewModel.showVisualizerInAudioPlayer.collectAsState()
  var addToPlaylistDialogOpen by rememberSaveable { mutableStateOf(false) }
  val sheetShown by viewModel.sheetShown.collectAsState()
  val isSheetOpen = sheetShown != Sheets.None || (addToPlaylistDialogOpen && !mediaPath.isNullOrBlank())
  val tvPlayFocusRequester = rememberTvInitialFocusRequester(enabled = !isSheetOpen, requestKey = isSheetOpen)

  AudioSpectrumCaptureEffect(
    enabled =
      isPlaying &&
        inAppSheet?.isVisible != false &&
        !isSheetOpen &&
        (
          (showVisualizer && !showInPlaceLyrics) ||
            (audioWavySeekbar && !isLyricsFullscreen)
        ),
    visualizerOn = showVisualizer,
    features = visualizerFeatures,
  )

  val abLoop by viewModel.abLoopState.collectAsState()
  val abLoopA = abLoop.a
  val abLoopB = abLoop.b

  val playerPreferences = koinInject<PlayerPreferences>()
  val actionHaptics =
    app.gyrolet.mpvrx.ui.utils
      .rememberAppHaptics()
  val playlistRepository = koinInject<PlaylistRepository>()
  val jellyfinRepository = koinInject<JellyfinRepository>()
  val jellyfinServers by jellyfinRepository.allServers.collectAsState(initial = emptyList())
  val navidromeRepository = koinInject<NavidromeRepository>()
  val navidromeServers by navidromeRepository.allServers.collectAsState(initial = emptyList())
  val coroutineScope = rememberCoroutineScope()
  val activeTrackPath = mediaPath?.takeIf { it.isNotBlank() } ?: currentMediaSource

  val jellyfinInfo =
    remember(activeTrackPath, mediaPath) {
      val path = mediaPath?.takeIf { it.isNotBlank() } ?: activeTrackPath
      if (path.isNullOrBlank()) {
        null
      } else {
        val uri = runCatching { Uri.parse(path) }.getOrNull()
        if (uri == null) {
          null
        } else {
          val pathSegments = uri.pathSegments
          val mediaIndex =
            pathSegments.indexOfFirst {
              it.equals("Videos", ignoreCase = true) ||
                it.equals("Audio", ignoreCase = true) ||
                it.equals("Items", ignoreCase = true)
            }
          if (mediaIndex != -1 && mediaIndex + 1 < pathSegments.size) {
            val itemId = pathSegments[mediaIndex + 1]
            val apiKey = uri.getQueryParameter("api_key") ?: uri.getQueryParameter("ApiKey")
            val scheme = uri.scheme ?: "http"
            val authority = uri.encodedAuthority
            val subPathSegments = pathSegments.subList(0, mediaIndex)
            val baseUrl =
              if (authority != null) {
                if (subPathSegments.isEmpty()) {
                  "$scheme://$authority"
                } else {
                  "$scheme://$authority/" + subPathSegments.joinToString("/")
                }
              } else {
                null
              }
            if (itemId.isNotBlank() && baseUrl != null) {
              Triple(baseUrl, itemId, apiKey)
            } else {
              null
            }
          } else {
            null
          }
        }
      }
    }

  val activeJellyfinServer =
    remember(jellyfinServers, jellyfinInfo) {
      if (jellyfinInfo == null) {
        null
      } else {
        jellyfinServers.firstOrNull { s ->
          s.serverUrl.contains(runCatching { Uri.parse(jellyfinInfo.first).host.orEmpty() }.getOrDefault("")) ||
            (!jellyfinInfo.third.isNullOrBlank() && s.accessToken == jellyfinInfo.third)
        } ?: jellyfinServers.firstOrNull()
      }
    }

  var jellyfinFavoriteOverride by remember(activeTrackPath, mediaPath) { mutableStateOf<Boolean?>(null) }

  LaunchedEffect(activeJellyfinServer, jellyfinInfo?.second) {
    val server = activeJellyfinServer
    val itemId = jellyfinInfo?.second
    if (server != null && !itemId.isNullOrBlank()) {
      val item =
        withContext(Dispatchers.IO) {
          jellyfinRepository.getItem(server, itemId).getOrNull()
        }
      if (item != null) {
        jellyfinFavoriteOverride = item.isFavorite
      }
    }
  }

  val navidromeInfo =
    remember(activeTrackPath, mediaPath, currentMediaSource) {
      val path = mediaPath?.takeIf { it.isNotBlank() } ?: activeTrackPath ?: currentMediaSource
      if (path.isNullOrBlank()) {
        null
      } else {
        val uri = runCatching { Uri.parse(path) }.getOrNull()
        if (uri == null) {
          null
        } else {
          if (uri.path?.contains("/rest/stream", ignoreCase = true) == true ||
            uri.path?.contains("stream.view", ignoreCase = true) == true ||
            uri.query?.contains("stream.view", ignoreCase = true) == true
          ) {
            val songId = uri.getQueryParameter("id")
            val username = uri.getQueryParameter("u")
            val scheme = uri.scheme ?: "http"
            val authority = uri.encodedAuthority
            val baseUrl = if (authority != null) "$scheme://$authority" else null
            if (!songId.isNullOrBlank()) {
              Triple(baseUrl, songId, username)
            } else {
              null
            }
          } else {
            null
          }
        }
      }
    }

  val activeNavidromeServer =
    remember(navidromeServers, navidromeInfo) {
      if (navidromeInfo == null) {
        null
      } else {
        navidromeServers.firstOrNull { s ->
          s.serverUrl.contains(
            runCatching { Uri.parse(navidromeInfo.first.orEmpty()).host.orEmpty() }.getOrDefault(""),
          ) ||
            (!navidromeInfo.third.isNullOrBlank() && s.username == navidromeInfo.third)
        } ?: navidromeServers.firstOrNull()
      }
    }

  var navidromeFavoriteOverride by remember(activeTrackPath, mediaPath) { mutableStateOf<Boolean?>(null) }

  LaunchedEffect(activeNavidromeServer, navidromeInfo?.second) {
    val server = activeNavidromeServer
    val songId = navidromeInfo?.second
    if (server != null && !songId.isNullOrBlank()) {
      val song =
        withContext(Dispatchers.IO) {
          navidromeRepository.getSong(server, songId).getOrNull()
        }
      if (song != null) {
        navidromeFavoriteOverride = song.isFavorite
      }
    }
  }

  val isCurrentTrackFavoriteLocal by remember(activeTrackPath, mediaPath) {
    playlistRepository.observeIsFavorite(
      (
        mediaPath?.takeIf {
          it.isNotBlank()
        } ?: activeTrackPath
      ).orEmpty(),
      isAudio = true,
    )
  }.collectAsState(initial = false)

  val isCurrentTrackFavorite = jellyfinFavoriteOverride ?: navidromeFavoriteOverride ?: isCurrentTrackFavoriteLocal

  val seekbarStyle by appearancePreferences.seekbarStyle.collectAsState()
  val invertDuration by playerPreferences.invertDuration.collectAsState()
  val showChapterIndicators by playerPreferences.showChapterIndicators.collectAsState()
  val chapters by viewModel.playbackChapters.collectAsState()
  val pendingChapterSeekState = viewModel.pendingChapterSeek.collectAsStateWithLifecycle()
  val bookChapterIndex by remember(currentItem?.audiobook, chapters, audiobook?.tracks) {
    derivedStateOf {
      val seconds =
        currentItem?.audiobook?.let { info ->
          audiobook?.positionInBook(info.trackId, (filePosition.value * 1000).toLong())?.div(1000f)
        }
          ?: filePosition.value
      viewModel.resolveChapterIndex(chapters, seconds, pendingChapterSeekState.value)
    }
  }
  val seekbarChapters =
    remember(chapters, showChapterIndicators) {
      if (showChapterIndicators) chapters.toImmutableList() else persistentListOf()
    }

  LaunchedEffect(audiobook?.book?.id, audiobook?.tracks) {
    viewModel.refreshPlaylistItems(forceMetadata = !isAudiobook)
  }

  val configuration = LocalConfiguration.current
  val isPortrait = configuration.orientation == Configuration.ORIENTATION_PORTRAIT
  // Orientation-independent, as sw600dp and every other tablet check in the app are: screenWidthDp
  // is the width of the current rotation, so it makes any phone held sideways a tablet.
  val dualPaneForTablet by audioPreferences.dualPaneForTablet.collectAsState()
  val useDualPane =
    configuration.smallestScreenWidthDp >= 600 &&
      (dualPaneForTablet || isAudiobook || DeviceFormFactor.isTelevision(context))
  val dualPaneLandscape = !isPortrait && useDualPane
  val dualPanePortrait = isPortrait && useDualPane

  LaunchedEffect(useDualPane) {
    if (useDualPane) {
      if (showInPlaceLyrics || restoreInPlaceLyrics) {
        tabletDualPaneTab = 1
        restoreInPlaceLyrics = true
        showInPlaceLyrics = false
      }
    } else {
      if (restoreInPlaceLyrics || tabletDualPaneTab == 1) {
        showInPlaceLyrics = true
        restoreInPlaceLyrics = false
      }
    }
  }

  LaunchedEffect(showInPlaceLyrics, isPlaying, useDualPane, lastUserInteractionTime) {
    if (showInPlaceLyrics && !useDualPane && isPlaying) {
      kotlinx.coroutines.delay(5000L)
      isLyricsFullscreen = true
    } else {
      isLyricsFullscreen = false
    }
  }

  val ambientModeEnabled by audioPreferences.audioAmbientMode.collectAsState()

  val ambientColors by produceState<Pair<Color, Color>?>(
    initialValue = null,
    key1 = albumArtBitmap,
    key2 = ambientModeEnabled,
  ) {
    if (!ambientModeEnabled || albumArtBitmap == null) {
      value = null
      return@produceState
    }
    withContext(Dispatchers.Default) {
      runCatching {
        val palette = Palette.from(albumArtBitmap).maximumColorCount(16).generate()
        val vibrant =
          palette.getVibrantColor(
            palette.getDominantColor(
              palette.getMutedColor(0),
            ),
          )
        val darkVibrant =
          palette.getDarkVibrantColor(
            palette.getDarkMutedColor(vibrant),
          )
        if (vibrant == 0 && darkVibrant == 0) return@runCatching null

        val topColor = Color(if (vibrant != 0) vibrant else darkVibrant).copy(alpha = 0.50f)
        val bottomColor = Color(if (darkVibrant != 0) darkVibrant else vibrant).copy(alpha = 0.30f)
        Pair(topColor, bottomColor)
      }.onSuccess { colors ->
        value = colors
      }.onFailure {
        value = null
      }
    }
  }

  val targetTopColor = if (ambientModeEnabled) (ambientColors?.first ?: Color.Transparent) else Color.Transparent
  val targetBottomColor = if (ambientModeEnabled) (ambientColors?.second ?: Color.Transparent) else Color.Transparent

  val animatedAmbientTop: Color by animateColorAsState(
    targetValue = targetTopColor,
    animationSpec = tween(durationMillis = if (AppMotion.playerReducedMotion()) 0 else 800),
    label = "ambient_top_color",
  )

  val animatedAmbientBottom: Color by animateColorAsState(
    targetValue = targetBottomColor,
    animationSpec = tween(durationMillis = if (AppMotion.playerReducedMotion()) 0 else 800),
    label = "ambient_bottom_color",
  )
  val visualizerPalette =
    remember(artworkPalette, targetTopColor, targetBottomColor) {
      val surface = artworkPalette.background
      val topBackdrop =
        ColorUtils.compositeColors(
          targetTopColor.copy(alpha = targetTopColor.alpha * 0.65f).toArgb(),
          ColorUtils.compositeColors(targetTopColor.toArgb(), surface),
        )
      val bottomBackdrop =
        ColorUtils.compositeColors(
          targetBottomColor.copy(alpha = targetBottomColor.alpha * 0.35f).toArgb(),
          ColorUtils.compositeColors(targetBottomColor.toArgb(), surface),
        )
      artworkPalette.withThemeContrast(
        listOf(surface, topBackdrop, bottomBackdrop, ColorUtils.blendARGB(topBackdrop, bottomBackdrop, 0.5f)),
      )
    }
  val edgeToEdgeVisualizer = showVisualizer && (!showInPlaceLyrics || useDualPane)
  // In-place lyrics run flush against the screen edges, so the root padding moves onto
  // the header and the footer instead of boxing the lyrics in.
  val flushInPlaceLyrics = showInPlaceLyrics && isPortrait && !useDualPane
  val controlsSidePadding = if (edgeToEdgeVisualizer || flushInPlaceLyrics) 16.dp else 0.dp
  // The header keeps the side and top padding the root gives up while the lyrics are flush.
  val headerContentPadding =
    if (flushInPlaceLyrics) Modifier.padding(start = 16.dp, top = 6.dp, end = 16.dp) else Modifier
  // Visibility-independent insets keep the layout still while bars re-dispatch on resume.
  val stableInsets = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout)
  val showImmersiveArtwork =
    !useDualPane &&
      immersiveArtworkEnabled &&
      !showVisualizer &&
      !showInPlaceLyrics &&
      (
        albumArtBitmap != null ||
          !currentArtworkUri.isNullOrBlank() ||
          currentAudioPresentation?.motionArtwork != null ||
          currentAudioPresentation?.folderMotionArtworkUri != null ||
          motionQuery != null
      )
  val darkMode by appearancePreferences.darkMode.collectAsState()
  val systemDark = isSystemInDarkTheme()
  val useLightImmersiveHeaderContent =
    !showImmersiveArtwork ||
      darkMode == DarkMode.Dark ||
      (darkMode == DarkMode.System && systemDark)
  val immersiveHeaderContentColor = if (useLightImmersiveHeaderContent) Color.White else Color.Black
  val immersiveSurfaceTarget =
    if (showImmersiveArtwork) {
      Color(ColorUtils.blendARGB(colorScheme.surface.toArgb(), artworkPalette.primary, 0.10f))
    } else {
      colorScheme.surface
    }
  // Read only while drawing so the fade on each track change does not recompose the whole player.
  val immersiveSurface =
    animateColorAsState(
      targetValue = immersiveSurfaceTarget,
      animationSpec = tween(durationMillis = if (AppMotion.playerReducedMotion()) 0 else 380),
      label = "immersive_artwork_surface",
    )
  val immersiveSurfaceColor = { immersiveSurface.value }
  val artworkRevision by koinInject<app.gyrolet.mpvrx.domain.thumbnail.ThumbnailRepository>()
    .cacheRevision
    .collectAsState()
  var activeCoverOverride by remember(artworkRevision) { mutableStateOf<Bitmap?>(null) }
  // A swipe changes the track on release and its card then slides home. Until the new track's
  // own art arrives, that card keeps showing the cover it was dragged in with.
  val swipeHandoff = remember { ArtworkSwipeHandoff() }
  LaunchedEffect(queueState.currentItem?.queueEntryId, albumArtBitmap) {
    if (swipeHandoff.inFlight && (albumArtBitmap == null || albumArtBitmap === swipeHandoff.outgoingArtwork)) {
      return@LaunchedEffect
    }
    activeCoverOverride = null
  }
  val animatableOffsetX = remember { Animatable(0f) }
  val haptic = rememberAppHaptics()
  LaunchedEffect(queueState.currentItem?.queueEntryId, showImmersiveArtwork, isPortrait) {
    if (!swipeHandoff.inFlight) animatableOffsetX.snapTo(0f)
  }
  val nextItem = remember(queueState) { PlaybackQueueReducer.peekNext(queueState) }
  val prevItem = remember(queueState) { PlaybackQueueReducer.peekPrevious(queueState) }
  // Read by the swipe gesture, which must not restart (and drop a drag in progress) whenever the
  // queue is republished, as it is several times while a new track's metadata and artwork load.
  val latestNextItem by rememberUpdatedState(nextItem)
  val latestPrevItem by rememberUpdatedState(prevItem)
  val latestAlbumArt by rememberUpdatedState(albumArtBitmap)
  val nextCoverBitmap = rememberAudioAlbumArt(nextItem?.originalUri, nextItem?.artworkUri)
  val prevCoverBitmap = rememberAudioAlbumArt(prevItem?.originalUri, prevItem?.artworkUri)
  val swipeNextCoverBitmap by rememberUpdatedState(nextCoverBitmap ?: albumArtBitmap)
  val swipePrevCoverBitmap by rememberUpdatedState(prevCoverBitmap ?: albumArtBitmap)
  BoxWithConstraints(
    Modifier
      .fillMaxSize()
      .then(
        if (inAppSheet == null) {
          Modifier.playerSheetAnchor(
            destination = PlayerSheetDestination.FULL,
            mediaId = currentItem?.stableId,
            backgroundColor = immersiveSurfaceTarget,
          )
        } else {
          Modifier
        },
      ).then(modifier)
      .drawBehind { drawRect(immersiveSurface.value) }
      .drawWithCache {
        if (ambientModeEnabled &&
          (animatedAmbientTop != Color.Transparent || animatedAmbientBottom != Color.Transparent)
        ) {
          val topColor = animatedAmbientTop
          val bottomColor = animatedAmbientBottom
          val radialGradient =
            Brush.radialGradient(
              colors = listOf(topColor, bottomColor, Color.Transparent),
              center = Offset(size.width * 0.5f, size.height * if (showImmersiveArtwork) 0.55f else 0.25f),
              radius = size.width * 1.3f,
            )
          val linearGradient =
            Brush.verticalGradient(
              colors =
                listOf(
                  topColor.copy(alpha = topColor.alpha * 0.65f),
                  bottomColor.copy(alpha = bottomColor.alpha * 0.35f),
                  Color.Transparent,
                ),
              startY = if (showImmersiveArtwork) size.height * 0.35f else 0f,
              endY = size.height * if (showImmersiveArtwork) 1f else 0.80f,
            )
          onDrawBehind {
            drawRect(radialGradient)
            drawRect(linearGradient)
          }
        } else {
          onDrawBehind {}
        }
      },
  ) {
    val immersiveViewportWidthPx = constraints.maxWidth.toFloat()
    if (showImmersiveArtwork) {
      ImmersiveArtworkBackground(
        bitmap = activeCoverOverride ?: albumArtBitmap,
        artworkUrl = currentArtworkUri?.takeUnless { isLocalArtworkSource(currentMediaSource) },
        motionArtwork = currentAudioPresentation?.motionArtwork?.takeIf { activeCoverOverride == null },
        localMotionArtworkUri =
          currentAudioPresentation?.folderMotionArtworkUri?.takeIf {
            activeCoverOverride == null
          },
        remoteMotionQuery = motionQuery?.takeIf { activeCoverOverride == null },
        isPlaying = isPlaying,
        landscape = !isPortrait,
        swipeOffset = animatableOffsetX.asState(),
        previousBitmap = swipePrevCoverBitmap,
        previousArtworkUrl =
          prevItem?.artworkUri?.takeIf {
            it.isNotBlank() && !isLocalArtworkSource(prevItem.originalUri)
          },
        nextBitmap = swipeNextCoverBitmap,
        nextArtworkUrl =
          nextItem?.artworkUri?.takeIf {
            it.isNotBlank() && !isLocalArtworkSource(nextItem.originalUri)
          },
        hasPrevious = prevItem != null,
        hasNext = nextItem != null,
      )
    }
    if (showImmersiveArtwork) {
      val topInset = with(LocalDensity.current) { stableInsets.getTop(this).toDp() }
      val protectedHeight = topInset + 54.dp
      val vignetteHeight = protectedHeight + if (isPortrait) 112.dp else 72.dp
      val fadeStart = protectedHeight / vignetteHeight
      val shadeColor = if (useLightImmersiveHeaderContent) Color.Black else Color.White
      val vignette =
        remember(shadeColor, fadeStart) {
          Brush.verticalGradient(
            0f to shadeColor.copy(alpha = 0.78f),
            fadeStart to shadeColor.copy(alpha = 0.68f),
            (fadeStart + (1f - fadeStart) * 0.5f) to shadeColor.copy(alpha = 0.24f),
            1f to shadeColor.copy(alpha = 0f),
          )
        }
      Box(Modifier.fillMaxWidth().height(vignetteHeight).background(vignette))
    } else if (!showVisualizer && !showInPlaceLyrics) {
      val headerFadeHeight = with(LocalDensity.current) { stableInsets.getTop(this).toDp() } + 144.dp
      Box(
        Modifier
          .fillMaxWidth()
          .height(headerFadeHeight)
          .artworkHeaderVignette(immersiveSurfaceColor, headerFadeHeight),
      )
    }
    BoxWithConstraints(
      modifier =
        Modifier
          .then(
            if (inAppSheet != null) {
              // The live sheet moves with the finger, so it tracks the drag itself in window space.
              Modifier.inAppMusicSheetDrag(
                state = inAppSheet,
                collapsing = true,
                enabled = !isSheetOpen && !showInPlaceLyrics && !isLyricsFullscreen,
              )
            } else {
              Modifier.swipeDownToMiniPlayer(
                mediaId = currentItem?.stableId,
                enabled = !isSheetOpen && !showInPlaceLyrics && !isLyricsFullscreen,
                onMinimize = viewModel::minimizeToMiniPlayer,
              )
            },
          ).fillMaxSize()
          .windowInsetsPadding(
            if (!isPortrait && !useDualPane) {
              WindowInsets(0, 0, 0, 0)
            } else if (edgeToEdgeVisualizer) {
              stableInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
            } else {
              stableInsets
            },
          ).padding(
            horizontal =
              if ((!isPortrait && !useDualPane) || edgeToEdgeVisualizer || flushInPlaceLyrics) {
                0.dp
              } else if (useDualPane) {
                if (dualPaneLandscape) 24.dp else 16.dp
              } else {
                16.dp
              },
          ).padding(
            top = if ((!isPortrait && !useDualPane) || edgeToEdgeVisualizer || flushInPlaceLyrics) 0.dp else 6.dp,
            bottom = if (isPortrait || useDualPane) 12.dp else 0.dp,
          ),
    ) {
      val availableHeight =
        maxHeight -
          with(LocalDensity.current) {
            (stableInsets.getTop(this) + stableInsets.getBottom(this)).toDp()
          }
      val isCompactLandscape = !isPortrait && availableHeight < 480.dp
      val isShortLandscape = !isPortrait && availableHeight < 320.dp
      val audioHeaderSize =
        if (isShortLandscape) {
          28.dp
        } else if (isCompactLandscape) {
          36.dp
        } else {
          48.dp
        }
      val musicSeekable by PlaybackSession.propBoolean["seekable"].collectAsStateWithLifecycle()
      val isLiveMedia by viewModel.isLiveMedia.collectAsStateWithLifecycle()
      val bestPartDurationMs = if (currentDurSec.isFinite()) (currentDurSec * 1_000.0).toLong() else 0L
      val showBestPart =
        audioFormatInfo != null && currentItem != null && !isAudiobook && !isLiveMedia &&
          musicSeekable == true && bestPartDurationMs >= BEST_PART_MIN_DURATION_MS &&
          (playbackState.phase == PlaybackPhase.READY || playbackState.phase == PlaybackPhase.BACKGROUND) &&
          (abLoopA == null || abLoopB == null)
      val bestPartAction = @Composable {
        BestPartButton(viewModel, playbackState.generation, bestPartDurationMs)
      }
      val headerBar = @Composable {
        Box(modifier = Modifier.fillMaxWidth()) {
          ReactiveIconButton(
            onClick = {
              if (isLyricsFullscreen) {
                isLyricsFullscreen = false
              } else if (showInPlaceLyrics) {
                showInPlaceLyrics = false
              } else {
                onBackPress()
              }
            },
            modifier = Modifier.align(Alignment.CenterStart).size(audioHeaderSize),
          ) {
            Icon(
              imageVector =
                if (showInPlaceLyrics ||
                  isLyricsFullscreen
                ) {
                  Icons.RoundedFilled.ArrowBack
                } else {
                  Icons.RoundedFilled.ExpandMore
                },
              contentDescription =
                stringResource(
                  if (showInPlaceLyrics ||
                    isLyricsFullscreen
                  ) {
                    R.string.back
                  } else {
                    R.string.ui_close
                  },
                ),
              tint = if (showImmersiveArtwork) immersiveHeaderContentColor else MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.size(if (showInPlaceLyrics || isLyricsFullscreen) 28.dp else 32.dp),
            )
          }

          val headerTextColor =
            if (showImmersiveArtwork) {
              immersiveHeaderContentColor.copy(alpha = 0.92f)
            } else {
              MaterialTheme.colorScheme.onSurfaceVariant
            }
          Column(
            modifier = Modifier.align(Alignment.Center).padding(horizontal = audioHeaderSize + 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
          ) {
            if (isCompactLandscape && !isShortLandscape && showBestPart) bestPartAction()
            if (isCompactLandscape && audioFormatInfo != null && audioFormatInfo.codecBadge.asset != null) {
              Row(
                modifier = Modifier.clickable { onOpenSheet(Sheets.AudioProperties) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
              ) {
                FormatBadge(
                  badge = audioFormatInfo.codecBadge,
                  logoHeight = 14.dp,
                  foreground = headerTextColor,
                  darkBackground =
                    if (showImmersiveArtwork) {
                      immersiveHeaderContentColor.luminance() >= 0.45f
                    } else {
                      MaterialTheme.colorScheme.surface.luminance() < 0.45f
                    },
                )
                if (audioFormatInfo.quality != AudioQuality.Unknown) {
                  Text(
                    text = "· $qualityLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = headerTextColor,
                    letterSpacing = 1.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
              }
            } else {
              Text(
                text =
                  if (isCompactLandscape && audioFormatInfo != null) {
                    "${audioFormatInfo.codecLabel} · $qualityLabel"
                  } else {
                    stringResource(R.string.ui_now_playing)
                  },
                style = MaterialTheme.typography.labelSmall,
                color = headerTextColor,
                letterSpacing = 2.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier =
                  Modifier.clickable(enabled = isCompactLandscape && audioFormatInfo != null) {
                    onOpenSheet(Sheets.AudioProperties)
                  },
              )
            }
          }

          Row(
            modifier = Modifier.align(Alignment.CenterEnd),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            ReactiveIconButton(
              onClick = { onOpenSheet(Sheets.MediaInfo) },
              onLongClick = if (isShortLandscape) null else ({ onOpenSheet(Sheets.AudioProperties) }),
              onLongClickLabel = stringResource(R.string.audio_information_title),
              modifier = Modifier.size(audioHeaderSize),
            ) {
              Icon(
                imageVector = Icons.RoundedFilled.Info,
                contentDescription = stringResource(R.string.ui_media_info),
                tint = if (showImmersiveArtwork) immersiveHeaderContentColor else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(28.dp),
              )
            }
          }
        }
      }

      @OptIn(ExperimentalFoundationApi::class)
      val centerVisualizerView = @Composable { visualizerModifier: Modifier ->
        BoxWithConstraints(
          modifier =
            visualizerModifier
              .then(if (showVisualizer) Modifier else Modifier.clipToBounds())
              .then(
                if (showVisualizer || showInPlaceLyrics) {
                  Modifier
                } else {
                  Modifier.audioPlaybackGestures(
                    viewModel,
                    onTap = resetInactivityTimer,
                    onHold = { onOpenSheet(Sheets.VisualizerStyle) },
                    enablePlaybackDoubleTap = false,
                  )
                },
              ),
          contentAlignment = Alignment.Center,
        ) {
          val containerWidthPx = constraints.maxWidth.toFloat()
          // The drag offset moves every frame; composition only needs which neighbour is showing.
          val swipeDirection by remember {
            derivedStateOf {
              val offset = animatableOffsetX.value
              when {
                offset > 0f -> 1
                offset < 0f -> -1
                else -> 0
              }
            }
          }

          if (showInPlaceLyrics && !useDualPane) {
            app.gyrolet.mpvrx.ui.player.controls.components.LyricsView(
              viewModel = viewModel,
              modifier = Modifier.fillMaxSize(),
              isLyricsFullscreen = isLyricsFullscreen,
              onTap = resetInactivityTimer,
              onOpenTranslateSheet = { onOpenSheet(Sheets.LyricsTranslate) },
            )
          } else {
            AnimatedContent(
              targetState = showVisualizer,
              contentAlignment = Alignment.Center,
              transitionSpec = {
                val contentTransform =
                  if (targetState) {
                    (
                      fadeIn(animationSpec = tween(350, easing = FastOutSlowInEasing)) +
                        scaleIn(animationSpec = tween(350, easing = FastOutSlowInEasing), initialScale = 0.90f)
                    ).togetherWith(
                      fadeOut(animationSpec = tween(280)) +
                        scaleOut(animationSpec = tween(280), targetScale = 1.06f),
                    )
                  } else {
                    (
                      fadeIn(animationSpec = tween(350, easing = FastOutSlowInEasing)) +
                        scaleIn(animationSpec = spring(dampingRatio = 0.72f, stiffness = 400f), initialScale = 0.88f)
                    ).togetherWith(
                      fadeOut(animationSpec = tween(280)) +
                        scaleOut(animationSpec = tween(280), targetScale = 1.06f),
                    )
                  }
                contentTransform.using(SizeTransform(clip = false))
              },
              label = "visualizer_toggle",
              modifier = Modifier.fillMaxSize(),
            ) { isVisualizerActive ->
              if (isVisualizerActive) {
                AudioVisualizerViewport(
                  viewModel = viewModel,
                  style = audioVisualizerStyle,
                  palette = visualizerPalette,
                  isPlaying = isPlaying,
                  isSheetOpen = isSheetOpen,
                  features = visualizerFeatures,
                  onClick = viewModel::toggleAudioVisualizer,
                  onLongClick = { onOpenSheet(Sheets.VisualizerStyle) },
                  modifier = Modifier.fillMaxSize(),
                  landscape = !isPortrait && !useDualPane,
                )
              } else {
                val coverShape =
                  if (isPortrait ||
                    useDualPane
                  ) {
                    RoundedCornerShape(32.dp)
                  } else {
                    androidx.compose.ui.graphics.RectangleShape
                  }
                val coverSize =
                  if (isPortrait || useDualPane) {
                    Modifier.aspectRatio(1f, matchHeightConstraintsFirst = dualPaneLandscape)
                  } else {
                    Modifier.fillMaxSize()
                  }
                val density = LocalDensity.current
                val gap = with(density) { 24.dp.toPx() }
                val swipeWidth = if (showImmersiveArtwork) immersiveViewportWidthPx else containerWidthPx
                val stride = if (showImmersiveArtwork) swipeWidth else swipeWidth + gap
                val swipeAnimationSpec: androidx.compose.animation.core.AnimationSpec<Float> =
                  if (AppMotion.playerReducedMotion()) {
                    tween(durationMillis = 0)
                  } else {
                    spring(
                      stiffness = Spring.StiffnessMediumLow,
                      dampingRatio = if (showImmersiveArtwork) 1f else 0.85f,
                    )
                  }

                Box(
                  modifier =
                    Modifier
                      .fillMaxHeight()
                      .fillMaxWidth(
                        if (useDualPane) {
                          (if (dualPanePortrait) 0.92f else 0.88f)
                        } else if (isPortrait) {
                          0.88f
                        } else {
                          1f
                        },
                      ).pointerInput(
                        viewModel,
                        showVisualizer,
                        stride,
                        showImmersiveArtwork,
                        isAudiobook,
                        isPortrait,
                        containerWidthPx,
                      ) {
                        if (showVisualizer || isAudiobook || swipeWidth <= 0f) return@pointerInput
                        detectHorizontalDragGestures(
                          onDragStart = {
                            coroutineScope.launch { animatableOffsetX.stop() }
                          },
                          onDragEnd = {
                            val threshold =
                              (if (showImmersiveArtwork && !isPortrait) containerWidthPx else swipeWidth) * 0.25f
                            val dragVal = animatableOffsetX.value
                            // +1 next, -1 previous, 0 back to rest.
                            val direction =
                              when {
                                dragVal < -threshold && latestNextItem != null -> 1
                                dragVal > threshold && latestPrevItem != null -> -1
                                else -> 0
                              }
                            if (direction == 0) {
                              coroutineScope.launch {
                                animatableOffsetX.animateTo(targetValue = 0f, animationSpec = swipeAnimationSpec)
                              }
                            } else {
                              haptic.pickup()
                              // The track changes the moment the card is let go. It used to change only
                              // once the slide had settled, and the next swipe stopped that slide and
                              // with it the change, leaving the player stuck on the old track.
                              val token = swipeHandoff.begin(latestAlbumArt)
                              activeCoverOverride = if (direction > 0) swipeNextCoverBitmap else swipePrevCoverBitmap
                              coroutineScope.launch {
                                try {
                                  // The card that came in is the current one now; it slides home from
                                  // where it was let go instead of jumping.
                                  animatableOffsetX.snapTo(dragVal + direction * stride)
                                  if (direction > 0) {
                                    if (viewModel.hasPlaylistSupport()) {
                                      viewModel.playNext()
                                    } else {
                                      val _ = runCatching { PlaybackSession.command("playlist-next") }
                                    }
                                  } else {
                                    if (viewModel.hasPlaylistSupport()) {
                                      viewModel.playPrevious()
                                    } else {
                                      val _ = runCatching { PlaybackSession.command("playlist-prev") }
                                    }
                                  }
                                  animatableOffsetX.animateTo(targetValue = 0f, animationSpec = swipeAnimationSpec)
                                } finally {
                                  if (swipeHandoff.end(token)) activeCoverOverride = null
                                }
                              }
                            }
                          },
                          onDragCancel = {
                            coroutineScope.launch {
                              animatableOffsetX.animateTo(0f, swipeAnimationSpec)
                            }
                          },
                          onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            coroutineScope.launch {
                              val target = animatableOffsetX.value + dragAmount
                              animatableOffsetX.snapTo(
                                if (showImmersiveArtwork) {
                                  target.coerceIn(
                                    if (latestNextItem !=
                                      null
                                    ) {
                                      -stride
                                    } else {
                                      0f
                                    },
                                    if (latestPrevItem != null) stride else 0f,
                                  )
                                } else {
                                  target
                                },
                              )
                            }
                          },
                        )
                      },
                  contentAlignment = Alignment.Center,
                ) {
                  // 1. Previous Cover Art Card (Visible when dragging right -> swipeDirection > 0)
                  if (!showImmersiveArtwork && swipeDirection > 0) {
                    Surface(
                      modifier =
                        Modifier
                          .then(coverSize)
                          .offset { IntOffset((-stride + animatableOffsetX.value).roundToInt(), 0) }
                          .clip(coverShape),
                      shape = coverShape,
                      color = Color.Transparent,
                    ) {
                      CoverArtCardImage(
                        bitmap = prevCoverBitmap,
                        artworkUrl =
                          prevItem?.artworkUri?.takeIf {
                            it.isNotBlank() && !isLocalArtworkSource(prevItem.originalUri)
                          },
                        contentScale = if (isAudiobook) ContentScale.Fit else ContentScale.Crop,
                        modifier = Modifier.artworkHeaderVignette(immersiveSurfaceColor, 120.dp),
                      )
                    }
                  }

                  // 2. Next Cover Art Card (Visible when dragging left -> swipeDirection < 0)
                  if (!showImmersiveArtwork && swipeDirection < 0) {
                    Surface(
                      modifier =
                        Modifier
                          .then(coverSize)
                          .offset { IntOffset((stride + animatableOffsetX.value).roundToInt(), 0) }
                          .clip(coverShape),
                      shape = coverShape,
                      color = Color.Transparent,
                    ) {
                      CoverArtCardImage(
                        bitmap = nextCoverBitmap,
                        artworkUrl =
                          nextItem?.artworkUri?.takeIf {
                            it.isNotBlank() && !isLocalArtworkSource(nextItem.originalUri)
                          },
                        contentScale = if (isAudiobook) ContentScale.Fit else ContentScale.Crop,
                        modifier = Modifier.artworkHeaderVignette(immersiveSurfaceColor, 120.dp),
                      )
                    }
                  }

                  // 3. Current Cover Art Card
                  Surface(
                    modifier =
                      Modifier
                        .then(coverSize)
                        .offset { IntOffset(animatableOffsetX.value.roundToInt(), 0) }
                        .clip(coverShape),
                    shape = coverShape,
                    color = Color.Transparent,
                  ) {
                    Box(Modifier.fillMaxSize()) {
                      if (!showImmersiveArtwork) {
                        CoverArtCardImage(
                          bitmap = activeCoverOverride ?: albumArtBitmap,
                          artworkUrl = currentArtworkUri?.takeUnless { isLocalArtworkSource(currentMediaSource) },
                          contentScale = if (isAudiobook) ContentScale.Fit else ContentScale.Crop,
                          motionArtwork =
                            currentAudioPresentation?.motionArtwork?.takeIf {
                              activeCoverOverride == null
                            },
                          localMotionArtworkUri =
                            currentAudioPresentation?.folderMotionArtworkUri?.takeIf {
                              activeCoverOverride ==
                                null
                            },
                          isPlaying = isPlaying,
                          remoteMotionQuery =
                            motionQuery?.takeIf {
                              activeCoverOverride == null && !showVisualizer && !showInPlaceLyrics
                            },
                          modifier = Modifier.artworkHeaderVignette(immersiveSurfaceColor, 120.dp),
                        )
                      }

                      if (isAudioOnly && !isAudiobook && activeCoverOverride == null) {
                        AudioFormatArtworkBadge(
                          format = audioFormatInfo,
                          modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp),
                        )
                      }
                    }
                  }
                }
              }
            }
          }
        }
      }

      @OptIn(ExperimentalFoundationApi::class)
      val trackMetadataView = @Composable {
        Column(
          modifier = Modifier.fillMaxWidth(),
          horizontalAlignment = Alignment.Start,
        ) {
          val displayTitle =
            remember(audiobook?.book?.title, lastValidTitle, displayArtist) {
              audiobook?.book?.title ?: cleanSongTitle(lastValidTitle, displayArtist)
            }

          // 1. Song Title Only
          Text(
            text = displayTitle,
            style =
              (if (isCompactLandscape) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium)
                .copy(
                  fontWeight = FontWeight.ExtraBold,
                  fontSize =
                    if (isShortLandscape) {
                      18.sp
                    } else if (isCompactLandscape) {
                      22.sp
                    } else {
                      MaterialTheme.typography.headlineMedium.fontSize
                    },
                  lineHeight =
                    if (isShortLandscape) {
                      22.sp
                    } else if (isCompactLandscape) {
                      26.sp
                    } else {
                      MaterialTheme.typography.headlineMedium.lineHeight
                    },
                ),
            fontFamily = fontFamilyForText(displayTitle),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            minLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE),
          )
          Spacer(modifier = Modifier.height(2.dp))

          // 2. Singer / Artist Name
          Text(
            text = displayArtist,
            style =
              (if (isCompactLandscape) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleMedium)
                .copy(fontWeight = FontWeight.Medium),
            fontFamily = fontFamilyForText(displayArtist),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            minLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE),
          )
          Spacer(modifier = Modifier.height(2.dp))

          // 3. Track Info | A-B Loop Control
          audiobook?.book?.narrator?.takeIf(String::isNotBlank)?.let { narrator ->
            Text(
              text = "${stringResource(R.string.audiobook_narrator)}: $narrator",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
          }
          val playlistInfo = viewModel.getPlaylistInfo()
          val trackText =
            if (isAudiobook && bookChapterIndex >= 0) {
              "${stringResource(R.string.audiobook_chapter_number, bookChapterIndex + 1)} / ${chapters.size}"
            } else if (playlistInfo != null) {
              "Track $playlistInfo"
            } else {
              "Audio Media"
            }

          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Row(
              modifier =
                Modifier
                  .weight(
                    1f,
                  ).horizontalScroll(rememberScrollState()),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Text(
                text = trackText,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier =
                  Modifier.combinedClickable(
                    onClick = { onOpenSheet(Sheets.Chapters) },
                    onLongClick = {
                      if (viewModel.preparePlaybackBookmark()) onOpenSheet(Sheets.BookmarkEditor)
                    },
                  ),
              )
              Text(
                text = "|",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
              )

              // 4. Playback Speed (left of A-B Loop)
              Surface(
                shape = CircleShape,
                color = Color.Transparent,
                modifier =
                  Modifier
                    .height(30.dp)
                    .clip(CircleShape)
                    .clickable(enabled = !speedConfigOwned, onClick = { onOpenSheet(Sheets.PlaybackSpeed) }),
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(4.dp),
                  modifier = Modifier.padding(horizontal = 10.dp),
                ) {
                  Icon(
                    imageVector = Icons.RoundedFilled.Speed,
                    contentDescription = stringResource(R.string.ui_playback_speed),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (speedConfigOwned) 0.38f else 1f),
                    modifier = Modifier.size(16.dp),
                  )
                  val speedText = String.format("%.2fx", playbackSpeed ?: 1f)
                  Text(
                    text = speedText,
                    style =
                      MaterialTheme.typography.titleSmall
                        .copy(fontWeight = FontWeight.Bold)
                        .withTabularDigits(),
                    color =
                      MaterialTheme.colorScheme.onSurfaceVariant.copy(
                        alpha = if (speedConfigOwned) 0.38f else 1f,
                      ),
                    modifier = Modifier.stableNumericWidth(speedText),
                  )
                }
              }

              AnimatedContent(
                targetState = abLoop.isExpanded,
                transitionSpec = {
                  (fadeIn(animationSpec = tween(200)) + expandHorizontally(animationSpec = tween(250)))
                    .togetherWith(fadeOut(animationSpec = tween(200)) + shrinkHorizontally(animationSpec = tween(250)))
                },
                label = "AudioABLoopExpand",
              ) { expanded ->
                if (expanded) {
                  Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Surface(
                      shape = CircleShape,
                      color =
                        if (abLoopA !=
                          null
                        ) {
                          MaterialTheme.colorScheme.primaryContainer
                        } else {
                          MaterialTheme.colorScheme.surfaceVariant
                        },
                      modifier = Modifier.height(30.dp).clip(CircleShape).clickable(onClick = { viewModel.setLoopA() }),
                    ) {
                      Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp)) {
                        Text(
                          text = if (abLoopA != null) formatSec(abLoopA.toLong()) else "A",
                          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                          color =
                            if (abLoopA !=
                              null
                            ) {
                              MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                              MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                      }
                    }
                    Surface(
                      shape = CircleShape,
                      color = MaterialTheme.colorScheme.surfaceVariant,
                      modifier =
                        Modifier.size(30.dp).clip(CircleShape).clickable(onClick = {
                          viewModel.clearABLoop()
                          viewModel.toggleABLoopExpanded()
                        }),
                    ) {
                      Box(contentAlignment = Alignment.Center) {
                        Icon(
                          imageVector = Icons.RoundedFilled.Close,
                          contentDescription = "Clear A-B Loop",
                          tint = MaterialTheme.colorScheme.onSurfaceVariant,
                          modifier = Modifier.size(16.dp),
                        )
                      }
                    }
                    Surface(
                      shape = CircleShape,
                      color =
                        if (abLoopB !=
                          null
                        ) {
                          MaterialTheme.colorScheme.primaryContainer
                        } else {
                          MaterialTheme.colorScheme.surfaceVariant
                        },
                      modifier = Modifier.height(30.dp).clip(CircleShape).clickable(onClick = { viewModel.setLoopB() }),
                    ) {
                      Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp)) {
                        Text(
                          text = if (abLoopB != null) formatSec(abLoopB.toLong()) else "B",
                          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                          color =
                            if (abLoopB !=
                              null
                            ) {
                              MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                              MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                      }
                    }
                  }
                } else {
                  Surface(
                    shape = CircleShape,
                    color = Color.Transparent,
                    modifier = Modifier.clip(CircleShape).clickable(onClick = viewModel::toggleABLoopExpanded),
                  ) {
                    AbLoopIcon(
                      modifier = Modifier.size(30.dp),
                      tint =
                        if (abLoopA != null ||
                          abLoopB != null
                        ) {
                          MaterialTheme.colorScheme.primary
                        } else {
                          MaterialTheme.colorScheme.onSurfaceVariant
                        },
                      isASet = abLoopA != null,
                      isBSet = abLoopB != null,
                    )
                  }
                }
              }
            }

            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              ReactiveIconButton(
                onClick = onSwitchToVideo,
                modifier = Modifier.size(if (isCompactLandscape) 32.dp else 40.dp),
              ) {
                Icon(
                  imageVector = PlayerButton.SWITCH_PLAYER_LAYOUT.icon,
                  contentDescription = stringResource(R.string.player_switch_to_video),
                  tint = MaterialTheme.colorScheme.onSurface,
                  modifier = Modifier.size(24.dp),
                )
              }
              // Favorite Button (right before Add to Playlist)
              ReactiveIconButton(
                onClick = {
                  val path = mediaPath?.takeIf { it.isNotBlank() } ?: activeTrackPath ?: return@ReactiveIconButton
                  val server = activeJellyfinServer
                  val itemId = jellyfinInfo?.second
                  val navServer = activeNavidromeServer
                  val navSongId = navidromeInfo?.second
                  val newFavState = !isCurrentTrackFavorite

                  coroutineScope.launch {
                    // Toggle local Room favorite state
                    playlistRepository.toggleFavorite(
                      filePath = path,
                      fileName = displayTitle,
                      isAudio =
                        when (currentItem?.declaredMediaKind()) {
                          DeclaredPlaybackMediaKind.AUDIO -> true
                          DeclaredPlaybackMediaKind.VIDEO -> false
                          else -> isAudioOnly || !switchedToAudio
                        },
                    )
                    actionHaptics.selection(newFavState)
                    // Toggle Jellyfin server favorite status via API if playing from Jellyfin
                    if (server != null && !itemId.isNullOrBlank()) {
                      jellyfinFavoriteOverride = newFavState
                      withContext(Dispatchers.IO) {
                        jellyfinRepository.toggleFavorite(server = server, itemId = itemId, isFavorite = newFavState)
                      }
                    }
                    // Toggle Navidrome server favorite status via API if playing from Navidrome
                    if (navServer != null && !navSongId.isNullOrBlank()) {
                      navidromeFavoriteOverride = newFavState
                      withContext(Dispatchers.IO) {
                        navidromeRepository.toggleFavorite(
                          server = navServer,
                          songId = navSongId,
                          isFavorite = newFavState,
                        )
                      }
                    }
                  }
                },
                modifier = Modifier.size(if (isCompactLandscape) 32.dp else 40.dp),
              ) {
                AnimatedIcon(
                  imageVector =
                    if (isCurrentTrackFavorite) {
                      Icons.RoundedFilled.Favorite
                    } else {
                      Icons.RoundedFilled.FavoriteBorder
                    },
                  contentDescription =
                    stringResource(
                      if (isCurrentTrackFavorite) {
                        R.string.generic_remove_from_favorites
                      } else {
                        R.string.notification_add_to_favorites
                      },
                    ),
                  tint = if (isCurrentTrackFavorite) Color.White else MaterialTheme.colorScheme.onSurface,
                  modifier = Modifier.size(28.dp),
                  reduceMotion = AppMotion.playerReducedMotion(),
                )
              }

              ReactiveIconButton(
                onClick = { addToPlaylistDialogOpen = true },
                modifier = Modifier.size(40.dp),
              ) {
                Icon(
                  imageVector = Icons.RoundedFilled.PlaylistAdd,
                  contentDescription = stringResource(R.string.ui_add_to_playlist),
                  tint = MaterialTheme.colorScheme.onSurface,
                  modifier = Modifier.size(32.dp),
                )
              }
            }
          }
        }
      }

      val lyricsSourceLineView = @Composable {
        val lyricsState by viewModel.lyricsUiState.collectAsState()
        app.gyrolet.mpvrx.ui.player.controls.components.LyricsSourceLine(
          preferredProvider = lyricsState.preferredProvider,
          onlineProvider = lyricsState.onlineProvider,
          isLoading = lyricsState.isLoading,
          hasSavedEdits =
            lyricsState.hasSavedEdits &&
              lyricsState.selectedSource == app.gyrolet.mpvrx.domain.lyrics.LyricsSourceType.LOCAL,
          onOpenSheet = {
            onOpenSheet(Sheets.LyricsProvider)
            resetInactivityTimer()
          },
        )
      }

      val currentLyricStripView = @Composable {
        val lyricsState by viewModel.lyricsUiState.collectAsState()
        val translationDisplayMode by audioPreferences.lyricsTranslationDisplayMode.collectAsState()
        val activeLyrics = lyricsState.lyrics
        val syncedLines = activeLyrics?.synced
        val activeIndex = lyricsState.activeLineIndex
        val precisePosition = viewModel.precisePosition.collectAsStateWithLifecycle()
        val paused by PlaybackSession.propBoolean["pause"].collectAsState()
        val playbackSpeed by PlaybackSession.propFloat["speed"].collectAsState()

        val syncOffsetMs = lyricsState.syncOffsetMs
        val smoothPositionMs =
          rememberSmoothedPositionMs(
            rawPositionMs = { (precisePosition.value * 1000).toLong() + syncOffsetMs },
            isPlaying = paused == false,
            speed = playbackSpeed ?: 1f,
          )

        val currentLine = syncedLines?.getOrNull(activeIndex)
        val hasSyncedLyrics = !syncedLines.isNullOrEmpty()
        val isInstrumentalGap =
          hasSyncedLyrics &&
            (
              currentLine == null ||
                currentLine.line.isBlank() ||
                currentLine.line.trim().equals("[instrumental]", ignoreCase = true) ||
                currentLine.line.trim().equals("instrumental", ignoreCase = true)
            )

        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.Start,
          modifier =
            Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(8.dp))
              .clickable {
                if (useDualPane) {
                  tabletDualPaneTab = 1
                } else {
                  showInPlaceLyrics = true
                }
                resetInactivityTimer()
              }.padding(horizontal = 4.dp, vertical = 4.dp),
        ) {
          Box(
            modifier = Modifier.weight(1f, fill = false),
            contentAlignment = Alignment.CenterStart,
          ) {
            if (lyricsState.isLoading) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Start,
              ) {
                CircularProgressIndicator(
                  modifier = Modifier.size(14.dp),
                  strokeWidth = 2.dp,
                  color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(8.dp))
                val loadingLine =
                  app.gyrolet.mpvrx.ui.player.controls.components.rememberPlaceholderLine(
                    app.gyrolet.mpvrx.ui.player.controls.components.LyricsPlaceholders.LOADING,
                    app.gyrolet.mpvrx.ui.player.controls.components.PLACEHOLDER_ROTATE_MS,
                  )
                Text(
                  text = loadingLine,
                  style =
                    MaterialTheme.typography.titleMedium.copy(
                      fontSize = 18.sp,
                      fontWeight = FontWeight.Bold,
                      fontFamily = fontFamilyForText(loadingLine),
                    ),
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  textAlign = TextAlign.Start,
                )
              }
            } else if (hasSyncedLyrics) {
              if (isInstrumentalGap) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.Start,
                ) {
                  Icon(
                    imageVector = Icons.RoundedFilled.Audiotrack,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                  )
                  Spacer(Modifier.width(6.dp))
                  // Before the first line it is the intro, which deserves more than a label.
                  val gapLabel =
                    if (activeIndex <= 0) {
                      app.gyrolet.mpvrx.ui.player.controls.components.rememberPlaceholderLine(
                        app.gyrolet.mpvrx.ui.player.controls.components.LyricsPlaceholders.INTRO,
                      )
                    } else {
                      stringResource(R.string.instrumental)
                    }
                  Text(
                    text = gapLabel,
                    style =
                      MaterialTheme.typography.titleMedium.copy(
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Medium,
                        fontFamily = fontFamilyForText(gapLabel),
                      ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Start,
                  )
                }
              } else {
                val rawTrans = currentLine?.translation?.trim()
                val displayText =
                  if (translationDisplayMode == LyricsTranslationDisplayMode.Replace &&
                    !rawTrans.isNullOrBlank()
                  ) {
                    rawTrans
                  } else {
                    currentLine?.line?.trim() ?: ""
                  }

                AnimatedContent(
                  targetState = Triple(currentLine, syncedLines.getOrNull(activeIndex + 1)?.time, displayText),
                  transitionSpec = {
                    (
                      fadeIn(animationSpec = tween(300, easing = FastOutSlowInEasing)) +
                        slideInVertically(animationSpec = tween(300, easing = FastOutSlowInEasing)) { height ->
                          (
                            height *
                              0.4f
                          ).toInt()
                        }
                    ).togetherWith(
                      fadeOut(animationSpec = tween(280, easing = FastOutSlowInEasing)) +
                        slideOutVertically(animationSpec = tween(280, easing = FastOutSlowInEasing)) { height ->
                          -(
                            height *
                              0.4f
                          ).toInt()
                        },
                    ).using(
                      SizeTransform(clip = false),
                    )
                  },
                  label = "currentLyricTransition",
                  contentAlignment = Alignment.CenterStart,
                  modifier = Modifier.fillMaxWidth(),
                ) { (line, nextLineTime, text) ->
                  val words = if (line != null && text == line.line.trim()) line.words else null
                  val scrollState = rememberScrollState()
                  val lyricLayout = remember(line, text) { mutableStateOf<TextLayoutResult?>(null) }
                  val isRtl = text.hasRtlDirection()
                  val lineStartMs = line?.time?.toLong() ?: 0L
                  val lineEndMs = nextLineTime?.toLong()?.takeIf { it > lineStartMs } ?: (lineStartMs + 8_000L)
                  val sweepEndMs =
                    if (!words.isNullOrEmpty()) {
                      lyricWordEndTime(
                        words,
                        words.lastIndex,
                        line?.endTime?.toLong(),
                        nextLineTime?.toLong()?.coerceAtMost(lineStartMs + 8_000L),
                      )
                    } else {
                      lineEndMs
                    }
                  val spans =
                    remember(text, words, sweepEndMs) {
                      lyricWordSpans(text, words.orEmpty(), sweepEndMs)
                    }

                  LaunchedEffect(line, nextLineTime, text, scrollState, spans, isRtl) {
                    snapshotFlow {
                      val maxScroll = scrollState.maxValue
                      val viewportWidth = scrollState.viewportSize
                      if (maxScroll <= 0 || maxScroll == Int.MAX_VALUE || viewportWidth <= 0) {
                        0
                      } else {
                        val positionMs = smoothPositionMs.value
                        val highlightPosition =
                          if (!words.isNullOrEmpty()) {
                            val layout = lyricLayout.value
                            if (layout == null || spans.isEmpty()) {
                              0f
                            } else {
                              val head = lyricCharacterPosition(text.length, spans, positionMs)
                              val x = lyricSweepX(layout, head, isRtl)
                              if (isRtl) layout.size.width - x else x
                            }
                          } else {
                            val progress =
                              ((positionMs - lineStartMs).toFloat() / (lineEndMs - lineStartMs))
                                .coerceIn(0f, 1f)
                            (maxScroll.toFloat() + viewportWidth) * progress
                          }
                        (highlightPosition - viewportWidth * 0.65f).roundToInt().coerceIn(0, maxScroll)
                      }
                    }.collect { offset ->
                      scrollState.scrollTo(offset)
                    }
                  }

                  if (!words.isNullOrEmpty()) {
                    val activeColor = MaterialTheme.colorScheme.onSurface
                    val inactiveColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.42f)
                    CompositionLocalProvider(
                      LocalLayoutDirection provides if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                    ) {
                      SweepingLyricText(
                        text = text,
                        words = words,
                        endTimeMs = sweepEndMs,
                        positionMs = smoothPositionMs,
                        activeColor = activeColor,
                        inactiveColor = inactiveColor,
                        fontSize = 19.sp,
                        textAlign = TextAlign.Start,
                        modifier =
                          Modifier
                            .fillMaxWidth()
                            .horizontalScroll(scrollState, enabled = false),
                        maxLines = 1,
                        softWrap = false,
                        onTextLayout = { lyricLayout.value = it },
                      )
                    }
                  } else {
                    Text(
                      text = text,
                      modifier = Modifier.fillMaxWidth().horizontalScroll(scrollState, enabled = false),
                      style =
                        MaterialTheme.typography.titleMedium.copy(
                          fontSize = 19.sp,
                          fontWeight = FontWeight.ExtraBold,
                          fontFamily = fontFamilyForText(text),
                        ),
                      color = MaterialTheme.colorScheme.onSurface,
                      maxLines = 1,
                      softWrap = false,
                      overflow = TextOverflow.Clip,
                      textAlign = TextAlign.Start,
                    )
                  }
                }
              }
            } else if (!activeLyrics?.plain.isNullOrEmpty()) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Start,
              ) {
                Icon(
                  imageVector = Icons.RoundedFilled.Audiotrack,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                  text = stringResource(R.string.player_lyrics_title),
                  style =
                    MaterialTheme.typography.titleMedium.copy(
                      fontSize = 18.sp,
                      fontWeight = FontWeight.Bold,
                      fontFamily = fontFamilyForText(stringResource(R.string.player_lyrics_title)),
                    ),
                  color = MaterialTheme.colorScheme.onSurface,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  textAlign = TextAlign.Start,
                )
              }
            } else {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Start,
              ) {
                Icon(
                  imageVector = Icons.RoundedFilled.Lyrics,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                  modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                val emptyLine =
                  if (isAudiobook) {
                    stringResource(R.string.audiobook_no_text)
                  } else {
                    app.gyrolet.mpvrx.ui.player.controls.components.rememberPlaceholderLine(
                      app.gyrolet.mpvrx.ui.player.controls.components.LyricsPlaceholders.EMPTY,
                    )
                  }
                Text(
                  text = emptyLine,
                  style =
                    MaterialTheme.typography.titleMedium.copy(
                      fontSize = 18.sp,
                      fontWeight = FontWeight.Normal,
                      fontFamily = fontFamilyForText(emptyLine),
                    ),
                  color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  textAlign = TextAlign.Start,
                )
              }
            }
          }

          Spacer(Modifier.width(6.dp))
          Icon(
            imageVector = Icons.RoundedFilled.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.size(18.dp),
          )
        }
      }

      val seekbarView = @Composable {
        val position by PlaybackSession.propInt["time-pos"].collectAsStateWithLifecycle()
        val remaining by PlaybackSession.propFloat["playtime-remaining"].collectAsState()
        val precisePosition by viewModel.precisePosition.collectAsStateWithLifecycle()
        val currentPosSec = if (precisePosition > 0f) precisePosition else position?.toFloat() ?: 0f
        val isPaused = paused ?: false
        val bookOffset = currentItem?.audiobook?.let { audiobook?.positionInBook(it.trackId, 0) }?.div(1000f) ?: 0f
        val timelinePosition =
          if (audiobook !=
            null
          ) {
            (bookOffset + currentPosSec).coerceIn(0f, audiobook.durationMs / 1000f)
          } else {
            currentPosSec
          }
        val timelineDuration = audiobook?.durationMs?.div(1000f) ?: currentDurSec
        val effectiveRemaining =
          if (audiobook !=
            null
          ) {
            (timelineDuration - timelinePosition).coerceAtLeast(0f) / (playbackSpeed ?: 1f).coerceAtLeast(0.1f)
          } else {
            (remaining ?: 0f).takeIf { it > 0f }
              ?: (currentDurSec - currentPosSec).coerceAtLeast(0f)
          }

        androidx.compose.runtime.key(audiobook?.book?.id ?: currentItem?.stableId) {
          SeekbarWithTimers(
            isLive = isLiveMedia,
            position = timelinePosition,
            committedPosition = timelinePosition,
            duration = timelineDuration.coerceAtLeast(1f),
            remaining = effectiveRemaining,
            onValueChange = { value -> if (!isAudiobook) viewModel.scrubTo(value) },
            onValueChangeFinished = viewModel::seekAudioTo,
            timersInverted = Pair(false, invertDuration),
            durationTimerOnCLick = { playerPreferences.invertDuration.set(!invertDuration) },
            positionTimerOnClick = {},
            chapters = seekbarChapters,
            skipSegments = persistentListOf(),
            paused = isPaused,
            seekbarStyle = seekbarStyle,
            showWavyVisualizer = audioWavySeekbar,
            waveFeatures = if (audioWavySeekbar) visualizerFeatures else null,
            wavePalette = visualizerPalette,
            waveSheetOpen = isSheetOpen,
            loopStart = abLoopA?.toFloat()?.plus(bookOffset),
            loopEnd = abLoopB?.toFloat()?.plus(bookOffset),
            isPortrait = !isCompactLandscape,
            applyHorizontalPadding = false,
            aboveTimers = bestPartAction.takeIf { showBestPart && !isCompactLandscape },
            centerContent = {
              Box(Modifier.height(28.dp).widthIn(max = 200.dp), contentAlignment = Alignment.Center) {
                audioFormatInfo?.let { format ->
                  val pillBg = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
                  val pillFg = MaterialTheme.colorScheme.onSecondaryContainer
                  val codecBadge = format.codecBadge
                  Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = pillBg,
                    modifier =
                      Modifier.combinedClickable(
                        onClick = { onOpenSheet(Sheets.AudioProperties) },
                        onClickLabel = stringResource(R.string.audio_information_title),
                        onLongClick = { showAudioFormatDetails = !showAudioFormatDetails },
                        onLongClickLabel = stringResource(R.string.audio_info_toggle_chip_details),
                      ),
                  ) {
                    if (!showAudioFormatDetails && codecBadge.asset != null) {
                      Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                      ) {
                        FormatBadge(
                          badge = codecBadge,
                          logoHeight = 14.dp,
                          foreground = pillFg,
                          darkBackground = MaterialTheme.colorScheme.secondaryContainer.luminance() < 0.45f,
                        )
                        if (format.quality != AudioQuality.Unknown) {
                          Text(
                            text = "· $qualityLabel",
                            style =
                              MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                letterSpacing = 0.8.sp,
                              ),
                            color = pillFg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                          )
                        }
                      }
                    } else {
                      Text(
                        text =
                          when {
                            showAudioFormatDetails -> format.details(qualityLabel)
                            format.quality == AudioQuality.Unknown -> format.codecLabel
                            else -> "${format.codecLabel} · $qualityLabel"
                          },
                        style =
                          MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            letterSpacing = 0.8.sp,
                          ),
                        color = pillFg,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                      )
                    }
                  }
                }
              }
            },
            modifier = Modifier.fillMaxWidth(),
          )
        }
      }

      val playbackControlsRow = @Composable {
        val seekable by PlaybackSession.propBoolean["seekable"].collectAsStateWithLifecycle()
        val canSeek = seekable == true && playbackState.phase in setOf(PlaybackPhase.READY, PlaybackPhase.BACKGROUND)
        // The first track has no previous and the last no next, unless Repeat All wraps the queue
        // (in shuffle, first and last follow the shuffle order). Matches the artwork swipe and the
        // video player, which already stop at the ends.
        val prevEnabled = if (isAudiobook) bookChapterIndex >= 0 else playlistModeEnabled && prevItem != null
        val nextEnabled =
          if (isAudiobook) {
            bookChapterIndex >= 0 && bookChapterIndex < chapters.lastIndex
          } else {
            playlistModeEnabled && nextItem != null
          }
        val sideSize =
          when {
            isShortLandscape -> 42.dp
            isCompactLandscape -> 48.dp
            isAudiobook -> 48.dp
            isPortrait || useDualPane -> 64.dp
            else -> 56.dp
          }
        val playHeight =
          when {
            isShortLandscape -> 44.dp
            isCompactLandscape -> 52.dp
            isPortrait || useDualPane -> 72.dp
            else -> 60.dp
          }
        val sideIconSize = if (isCompactLandscape || isAudiobook) 24.dp else 28.dp
        val controlSpacing = if (isCompactLandscape || isAudiobook) 10.dp else 18.dp
        val controlPadding = if (isPortrait || useDualPane) 8.dp else 0.dp
        val halfWidth = !isPortrait && !isAudiobook
        Row(
          modifier =
            Modifier
              .then(
                // Preserve usable touch targets when a narrow pane cannot fit the half-width row.
                if (halfWidth) {
                  Modifier.widthIn(min = maxOf(sideSize, 48.dp) * 2 + 48.dp + controlSpacing * 2 + controlPadding * 2)
                } else {
                  Modifier
                },
              ).fillMaxWidth(if (halfWidth) 0.5f else 1f)
              .padding(horizontal = controlPadding),
          horizontalArrangement = Arrangement.spacedBy(controlSpacing),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          ExpressiveTransportSideButton(
            onClick = {
              if (isAudiobook) viewModel.stepPlaybackChapter(-1) else viewModel.playPrevious()
              actionHaptics.confirm()
            },
            enabled = prevEnabled,
            size = sideSize,
          ) {
            Icon(
              imageVector = Icons.RoundedFilled.SkipPrevious,
              contentDescription = if (isAudiobook) stringResource(R.string.audiobook_previous_chapter) else null,
              tint =
                MaterialTheme.colorScheme.onSecondaryContainer.copy(
                  alpha = if (prevEnabled) 1f else 0.38f,
                ),
              modifier = Modifier.size(sideIconSize),
            )
          }
          if (isAudiobook) {
            AudioSeekButton(forward = false, seconds = 30, enabled = canSeek, modifier = Modifier.size(sideSize)) {
              viewModel.seekBy(-30)
              actionHaptics.confirm()
            }
          }
          ExpressivePlayPauseButton(
            isPlaying = isPlaying,
            height = playHeight,
            compact = isCompactLandscape || isShortLandscape,
            onClick = {
              viewModel.pauseUnpause()
              actionHaptics.confirm()
            },
            modifier = Modifier.weight(1f).tvInitialFocus(tvPlayFocusRequester),
          ) {
            AnimatedIcon(
              imageVector = if (isPlaying) Icons.RoundedFilled.Pause else Icons.RoundedFilled.PlayArrow,
              contentDescription = stringResource(if (isPlaying) R.string.audiobook_pause else R.string.ui_play),
              tint = MaterialTheme.colorScheme.onPrimary,
              modifier = Modifier.size(if (isPortrait || useDualPane) 34.dp else 28.dp),
              reduceMotion = AppMotion.playerReducedMotion(),
            )
          }
          if (isAudiobook) {
            AudioSeekButton(forward = true, seconds = 30, enabled = canSeek, modifier = Modifier.size(sideSize)) {
              viewModel.seekBy(30)
              actionHaptics.confirm()
            }
          }
          ExpressiveTransportSideButton(
            onClick = {
              if (isAudiobook) viewModel.stepPlaybackChapter(1) else viewModel.playNext()
              actionHaptics.confirm()
            },
            enabled = nextEnabled,
            size = sideSize,
          ) {
            Icon(
              imageVector = Icons.RoundedFilled.SkipNext,
              contentDescription = if (isAudiobook) stringResource(R.string.audiobook_next_chapter) else null,
              tint =
                MaterialTheme.colorScheme.onSecondaryContainer.copy(
                  alpha = if (nextEnabled) 1f else 0.38f,
                ),
              modifier = Modifier.size(sideIconSize),
            )
          }
        }
      }

      val bottomActionRow = @Composable {
        val timer by app.gyrolet.mpvrx.ui.player.AudiobookPlayback.timer
          .collectAsStateWithLifecycle()
        val equalizerEnabled by audioPreferences.equalizerEnabled.collectAsState()
        val showPlaylistButton = !useDualPane
        val isQueueActive = showPlaylistButton && sheetShown == Sheets.Playlist
        val barHeight =
          if (isShortLandscape) {
            38.dp
          } else if (isCompactLandscape) {
            42.dp
          } else {
            50.dp
          }
        val centerCount = if (isAudiobook) 3 else 4
        BoxWithConstraints(Modifier.fillMaxWidth()) {
          val endCount = if (showPlaylistButton) 2 else 1
          val endWidth = minOf(barHeight, maxWidth * 0.15f)
          val outerSpacing = if (maxWidth < 280.dp) 4.dp else 8.dp
          val centerSpacing = if (maxWidth < 320.dp) 2.dp else 4.dp
          val centerWidth = (maxWidth - (endWidth + outerSpacing) * endCount.toFloat()).coerceAtLeast(0.dp)
          val centerCellWidth =
            ((centerWidth - centerSpacing * (centerCount - 1).toFloat()) / centerCount.toFloat()).coerceAtLeast(0.dp)
          val iconSize = minOf(if (isCompactLandscape) 20.dp else 22.dp, centerCellWidth * 0.72f)
          val endIconSize = minOf(if (isCompactLandscape) 20.dp else 22.dp, endWidth * 0.72f)
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(outerSpacing),
          ) {
            ExpressiveTransportSideButton(
              onClick = {
                onOpenSheet(Sheets.Equalizer)
                actionHaptics.confirm()
              },
              size = barHeight,
              modifier = Modifier.width(endWidth),
              enabled = !audioFiltersConfigOwned,
              active = equalizerEnabled && !audioFiltersConfigOwned,
            ) {
              Icon(
                imageVector = Icons.RoundedFilled.Equalizer,
                contentDescription = stringResource(R.string.btn_label_equalizer),
                tint =
                  when {
                    audioFiltersConfigOwned -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                    equalizerEnabled -> MaterialTheme.colorScheme.onPrimaryContainer
                    else -> MaterialTheme.colorScheme.onSecondaryContainer
                  },
                modifier = Modifier.size(endIconSize),
              )
            }
            Row(
              modifier = Modifier.weight(1f).height(barHeight),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(centerSpacing),
            ) {
              if (isAudiobook) {
                ExpressiveConnectedBarButton(
                  index = 0,
                  itemCount = centerCount,
                  height = barHeight,
                  selected = false,
                  onClick = {
                    onOpenSheet(Sheets.AudiobookRewind)
                    actionHaptics.confirm()
                  },
                ) { tint ->
                  Icon(
                    Icons.RoundedFilled.Replay,
                    contentDescription = stringResource(R.string.audiobook_smart_rewind),
                    tint = tint,
                    modifier = Modifier.size(iconSize),
                  )
                }
                ExpressiveConnectedBarButton(
                  index = 1,
                  itemCount = centerCount,
                  height = barHeight,
                  selected = timer != null,
                  onClick = {
                    onOpenSheet(Sheets.AudiobookSleepTimer)
                    actionHaptics.confirm()
                  },
                ) { tint ->
                  Icon(
                    Icons.RoundedFilled.Timer,
                    contentDescription = stringResource(R.string.audiobook_sleep_timer),
                    tint = tint,
                    modifier = Modifier.size(iconSize),
                  )
                }
              } else {
                ExpressiveConnectedBarButton(
                  index = 0,
                  itemCount = centerCount,
                  height = barHeight,
                  selected = shuffleEnabled,
                  enabled = playlistModeEnabled,
                  onClick = {
                    viewModel.toggleShuffle()
                    actionHaptics.selection(!shuffleEnabled)
                  },
                ) { tint ->
                  AnimatedIcon(
                    imageVector = if (shuffleEnabled) Icons.RoundedFilled.ShuffleOn else Icons.RoundedFilled.Shuffle,
                    contentDescription = stringResource(R.string.btn_label_shuffle),
                    tint = tint,
                    modifier = Modifier.size(iconSize),
                    reduceMotion = AppMotion.playerReducedMotion(),
                  )
                }
                ExpressiveConnectedBarButton(
                  index = 1,
                  itemCount = centerCount,
                  height = barHeight,
                  selected = repeatMode != RepeatMode.OFF,
                  onClick = {
                    viewModel.cycleRepeatMode()
                    actionHaptics.confirm()
                  },
                ) { tint ->
                  AnimatedIcon(
                    imageVector =
                      when (repeatMode) {
                        RepeatMode.OFF -> Icons.RoundedFilled.Repeat
                        RepeatMode.ONE -> Icons.RoundedFilled.RepeatOne
                        RepeatMode.ALL -> Icons.RoundedFilled.RepeatOn
                      },
                    contentDescription = stringResource(R.string.btn_label_repeat_mode),
                    tint = tint,
                    modifier = Modifier.size(iconSize),
                    reduceMotion = AppMotion.playerReducedMotion(),
                  )
                }
              }
              ExpressiveConnectedBarButton(
                index = 2,
                itemCount = centerCount,
                height = barHeight,
                selected = showVisualizer,
                onClick = {
                  if (viewModel.toggleAudioVisualizer()) actionHaptics.selection(!showVisualizer)
                },
                onLongClick = { onOpenSheet(Sheets.VisualizerStyle) },
                onLongClickLabel = stringResource(R.string.pref_audio_visualizer_style_title),
              ) { tint ->
                AnimatedIcon(
                  imageVector = if (showVisualizer) Icons.RoundedFilled.AutoAwesome else Icons.RoundedFilled.Audiotrack,
                  contentDescription =
                    stringResource(
                      if (showVisualizer) R.string.audio_footer_show_artwork else R.string.audio_footer_show_visualizer,
                    ),
                  tint = tint,
                  modifier = Modifier.size(iconSize),
                  reduceMotion = AppMotion.playerReducedMotion(),
                )
              }
              if (!isAudiobook) {
                ExpressiveConnectedBarButton(
                  index = 3,
                  itemCount = centerCount,
                  height = barHeight,
                  selected = sheetShown == Sheets.AudioOutput,
                  onClick = {
                    onOpenSheet(Sheets.AudioOutput)
                    actionHaptics.confirm()
                  },
                ) { tint ->
                  AudioOutputGlyph(
                    label = stringResource(R.string.pref_audio_output_title),
                    tint = tint,
                    modifier = Modifier.size(iconSize),
                  )
                }
              }
            }
            if (showPlaylistButton) {
              ExpressiveTransportSideButton(
                size = barHeight,
                modifier = Modifier.width(endWidth),
                active = isQueueActive,
                onClick = {
                  onOpenSheet(Sheets.Playlist)
                  actionHaptics.confirm()
                },
              ) {
                Icon(
                  Icons.RoundedFilled.QueueMusic,
                  contentDescription =
                    stringResource(
                      if (isAudiobook) R.string.audiobook_chapters else R.string.player_up_next_title,
                    ),
                  tint =
                    if (isQueueActive) {
                      MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                      MaterialTheme.colorScheme.onSecondaryContainer
                    },
                  modifier = Modifier.size(endIconSize),
                )
              }
            }
          }
        }
      }

      if (useDualPane) {
        Row(
          modifier = Modifier.fillMaxSize(),
          horizontalArrangement = Arrangement.spacedBy(if (dualPaneLandscape) 24.dp else 16.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(
            modifier =
              Modifier
                .weight(1f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally,
          ) {
            if (edgeToEdgeVisualizer) {
              Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                centerVisualizerView(Modifier.fillMaxSize())
                Column(
                  modifier =
                    Modifier
                      .fillMaxWidth()
                      .windowInsetsPadding(stableInsets.only(WindowInsetsSides.Top))
                      .padding(horizontal = controlsSidePadding)
                      .padding(top = 6.dp),
                  horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                  headerBar()
                }
              }
            } else {
              Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = controlsSidePadding),
                horizontalAlignment = Alignment.CenterHorizontally,
              ) {
                headerBar()
                Spacer(modifier = Modifier.height(6.dp))
              }
              centerVisualizerView(
                Modifier
                  .weight(1f)
                  .fillMaxWidth()
                  .padding(
                    vertical = if (dualPanePortrait) 16.dp else 8.dp,
                    horizontal = if (dualPanePortrait) 8.dp else 16.dp,
                  ),
              )
            }
            Column(
              modifier = Modifier.padding(horizontal = controlsSidePadding),
              horizontalAlignment = Alignment.CenterHorizontally,
            ) {
              Spacer(modifier = Modifier.height(4.dp))
              trackMetadataView()
              if (tabletDualPaneTab != 1) {
                Spacer(modifier = Modifier.height(4.dp))
                currentLyricStripView()
                Spacer(modifier = Modifier.height(4.dp))
              } else {
                Spacer(modifier = Modifier.height(4.dp))
                lyricsSourceLineView()
                Spacer(modifier = Modifier.height(4.dp))
              }
              seekbarView()
              Spacer(modifier = Modifier.height(if (dualPanePortrait) 18.dp else 12.dp))
              playbackControlsRow()
              Spacer(modifier = Modifier.height(if (dualPanePortrait) 18.dp else 14.dp))
              bottomActionRow()
            }
          }

          val sidePanelShape = RoundedCornerShape(24.dp)
          Surface(
            modifier =
              Modifier
                .weight(if (dualPaneLandscape) 1.1f else 1f)
                .fillMaxHeight()
                .padding(end = if (dualPaneLandscape) 16.dp else 12.dp)
                .then(
                  if (edgeToEdgeVisualizer) {
                    Modifier.windowInsetsPadding(stableInsets.only(WindowInsetsSides.Top)).padding(top = 6.dp)
                  } else {
                    Modifier
                  },
                ).clip(sidePanelShape),
            color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.45f),
            shape = sidePanelShape,
          ) {
            DualPaneSidePanel(
              viewModel = viewModel,
              playlist = filteredPlaylist,
              selectedTab = tabletDualPaneTab,
              onTabSelected = { tabletDualPaneTab = it },
              onOpenSleepTimer = {
                onOpenSheet(Sheets.MusicSleepTimer)
                actionHaptics.confirm()
              },
              onOpenTranslateSheet = { onOpenSheet(Sheets.LyricsTranslate) },
            )
          }
        }
      } else if (isPortrait) {
        Column(
          modifier =
            Modifier
              .fillMaxSize()
              .clickable(
                enabled = showInPlaceLyrics,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
              ) { resetInactivityTimer() },
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          if (edgeToEdgeVisualizer) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
              centerVisualizerView(Modifier.fillMaxSize())
              Column(
                modifier =
                  Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(stableInsets.only(WindowInsetsSides.Top))
                    .padding(horizontal = controlsSidePadding)
                    .padding(top = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
              ) {
                headerBar()
              }
            }
          } else {
            androidx.compose.animation.AnimatedVisibility(
              visible = !isLyricsFullscreen,
              enter =
                fadeIn(animationSpec = tween(300)) +
                  androidx.compose.animation.expandVertically(animationSpec = tween(300)),
              exit =
                fadeOut(animationSpec = tween(300)) +
                  androidx.compose.animation.shrinkVertically(animationSpec = tween(300)),
            ) {
              Column(
                modifier = Modifier.fillMaxWidth().then(headerContentPadding),
                horizontalAlignment = Alignment.CenterHorizontally,
              ) {
                headerBar()
                if (!showInPlaceLyrics) Spacer(modifier = Modifier.height(16.dp))
              }
            }

            centerVisualizerView(Modifier.weight(1f).fillMaxWidth())
          }

          androidx.compose.animation.AnimatedVisibility(
            visible = !isLyricsFullscreen,
            enter =
              fadeIn(animationSpec = tween(300)) +
                androidx.compose.animation.expandVertically(animationSpec = tween(300)),
            exit =
              fadeOut(animationSpec = tween(300)) +
                androidx.compose.animation.shrinkVertically(animationSpec = tween(300)),
          ) {
            Column(
              modifier = Modifier.padding(horizontal = controlsSidePadding),
              horizontalAlignment = Alignment.CenterHorizontally,
            ) {
              Spacer(modifier = Modifier.height(4.dp))
              trackMetadataView()
              if (!showInPlaceLyrics) {
                Spacer(modifier = Modifier.height(6.dp))
                currentLyricStripView()
                Spacer(modifier = Modifier.height(4.dp))
              } else {
                Spacer(modifier = Modifier.height(6.dp))
                lyricsSourceLineView()
                Spacer(modifier = Modifier.height(4.dp))
              }
              seekbarView()
              Spacer(modifier = Modifier.height(22.dp))
              playbackControlsRow()
              Spacer(modifier = Modifier.height(18.dp))
              bottomActionRow()
            }
          }
        }
      } else {
        Row(
          modifier = Modifier.fillMaxSize(),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          centerVisualizerView(
            Modifier
              .weight(0.42f)
              .fillMaxHeight(),
          )
          Column(
            modifier =
              Modifier
                .weight(0.58f)
                .fillMaxHeight()
                // The art pane owns the start edge, so this pane only insets its own edges.
                .windowInsetsPadding(stableInsets.only(WindowInsetsSides.Vertical + WindowInsetsSides.End))
                .padding(
                  horizontal = if (isCompactLandscape) 12.dp else 24.dp,
                  vertical = if (isCompactLandscape) 4.dp else 8.dp,
                ),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally,
          ) {
            // Rows keep their natural, content-independent heights and share the spare height evenly;
            // only the text rows may shrink when the window is too short.
            Box(Modifier.fillMaxWidth().heightIn(min = audioHeaderSize), contentAlignment = Alignment.Center) {
              headerBar()
            }
            Box(Modifier.weight(1f, fill = false).fillMaxWidth()) { trackMetadataView() }
            if (!isShortLandscape) {
              Box(
                Modifier
                  .weight(0.4f, fill = false)
                  .fillMaxWidth()
                  .height(with(LocalDensity.current) { 36.sp.toDp() }),
                contentAlignment = Alignment.CenterStart,
              ) { currentLyricStripView() }
            }
            seekbarView()
            playbackControlsRow()
            bottomActionRow()
          }
        }
      }
    }
  }

  // A sibling of the captured controls: the sheet must never sample its own glass surface.
  if (addToPlaylistDialogOpen && !mediaPath.isNullOrBlank()) {
    val displayTitle =
      remember(lastValidTitle, displayArtist) {
        cleanSongTitle(lastValidTitle, displayArtist)
      }
    val videoForPlaylist =
      remember(mediaPath, displayTitle) {
        Video(
          id = mediaPath.hashCode().toLong(),
          title = displayTitle,
          displayName = displayTitle,
          path = mediaPath,
          uri = Uri.parse(mediaPath),
          duration = duration?.toLong() ?: currentItem?.durationSeconds?.toLong() ?: 0L,
          durationFormatted = "",
          size = 0L,
          sizeFormatted = "",
          dateModified = 0L,
          dateAdded = 0L,
          mimeType = "audio/*",
          bucketId = "",
          bucketDisplayName = "",
          width = 0,
          height = 0,
          fps = 0f,
          resolution = "",
          isAudio = true,
        )
      }

    val isJellyfinMedia =
      remember(mediaPath) {
        !mediaPath.isNullOrBlank() &&
          (
            mediaPath.contains("api_key=", ignoreCase = true) ||
              mediaPath.contains("/Items/", ignoreCase = true) ||
              mediaPath.contains("/Audio/", ignoreCase = true) ||
              mediaPath.contains("jellyfin", ignoreCase = true) ||
              mediaPath.contains("/rest/stream", ignoreCase = true)
          )
      }

    CompositionLocalProvider(LocalKyantPlayerBackdrop provides sheetBackdrop) {
      AddToPlaylistDialog(
        isOpen = true,
        candidates = listOf(videoForPlaylist).toPlaylistCandidates(),
        onDismiss = { addToPlaylistDialogOpen = false },
        onSuccess = { addToPlaylistDialogOpen = false },
        isJellyfin = isJellyfinMedia,
        usePlayerSheet = true,
      )
    }
  }
}

@Composable
private fun DualPaneSidePanel(
  viewModel: PlayerViewModel,
  playlist: List<PlaylistItem>,
  onOpenSleepTimer: () -> Unit,
  selectedTab: Int = 0,
  onTabSelected: (Int) -> Unit = {},
  onOpenTranslateSheet: (() -> Unit)? = null,
) {
  val playbackState by PlaybackSession.state.collectAsStateWithLifecycle()
  val isAudiobook = playbackState.currentItem?.audiobook != null

  Column(
    modifier =
      Modifier
        .fillMaxSize()
        .padding(16.dp),
  ) {
    Row(
      modifier =
        Modifier
          .fillMaxWidth()
          .padding(bottom = 12.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      androidx.compose.material3.FilterChip(
        selected = selectedTab == 0,
        onClick = { onTabSelected(0) },
        label = {
          Text(
            text =
              if (isAudiobook) {
                stringResource(
                  R.string.audiobook_chapters,
                )
              } else {
                stringResource(R.string.player_up_next_title)
              },
            fontWeight = FontWeight.Bold,
          )
        },
        border = null,
        shape = RoundedCornerShape(12.dp),
        colors =
          androidx.compose.material3.FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.5f),
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
          ),
      )
      androidx.compose.material3.FilterChip(
        selected = selectedTab == 1,
        onClick = { onTabSelected(1) },
        label = { Text(stringResource(R.string.player_lyrics_title), fontWeight = FontWeight.Bold) },
        border = null,
        shape = RoundedCornerShape(12.dp),
        colors =
          androidx.compose.material3.FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.5f),
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
          ),
      )
    }

    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
      if (selectedTab == 0) {
        UpNextPlaylistContent(
          viewModel = viewModel,
          playlist = playlist,
          onOpenSleepTimer = onOpenSleepTimer,
        )
      } else {
        app.gyrolet.mpvrx.ui.player.controls.components.LyricsView(
          viewModel = viewModel,
          showTitleHeader = false,
          onOpenTranslateSheet = onOpenTranslateSheet,
        )
      }
    }
  }
}

@Composable
private fun UpNextPlaylistContent(
  viewModel: PlayerViewModel,
  playlist: List<PlaylistItem>,
  onOpenSleepTimer: () -> Unit,
) {
  val lazyListState = rememberLazyListState()
  val isM3U = viewModel.isPlaylistM3U()
  val playbackState by PlaybackSession.state.collectAsStateWithLifecycle()

  if (playbackState.currentItem?.audiobook != null) {
    val chapters by viewModel.playbackChapters.collectAsStateWithLifecycle()
    val filePosition = viewModel.precisePosition.collectAsStateWithLifecycle()
    val activeBook by app.gyrolet.mpvrx.ui.player.AudiobookPlayback.book
      .collectAsStateWithLifecycle()
    val currentItem = playbackState.currentItem
    val audiobook = activeBook?.takeIf { it.book.id == currentItem?.audiobook?.bookId }
    val currentChapterIndex by remember(currentItem?.audiobook, chapters, audiobook?.tracks) {
      derivedStateOf {
        val positionSeconds = filePosition.value
        val seconds =
          currentItem?.audiobook?.let { info ->
            audiobook?.positionInBook(info.trackId, (positionSeconds * 1000).toLong())?.div(1000f)
          }
            ?: positionSeconds
        chapters.indexOfLast { it.start <= seconds }
      }
    }

    LaunchedEffect(currentChapterIndex) {
      if (currentChapterIndex >= 0) {
        lazyListState.scrollToItem(currentChapterIndex)
      }
    }

    Column(modifier = Modifier.fillMaxSize()) {
      Row(
        modifier =
          Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp, start = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = stringResource(R.string.audiobook_chapters),
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Surface(
          shape = RoundedCornerShape(50),
          color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
        ) {
          Text(
            text = "${chapters.size} chapters",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
          )
        }
      }

      if (chapters.isEmpty()) {
        Box(
          modifier = Modifier.fillMaxSize(),
          contentAlignment = Alignment.Center,
        ) {
          Text(
            text = stringResource(R.string.playback_bookmarks_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      } else {
        LazyColumn(
          state = lazyListState,
          modifier = Modifier.fillMaxSize(),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          items(chapters.size, key = { index -> "${chapters[index].name}_${chapters[index].start}" }) { index ->
            val chapter = chapters[index]
            val isSelected = currentChapterIndex == index
            val bgColor =
              if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
              } else {
                MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.4f)
              }
            Surface(
              modifier =
                Modifier
                  .fillMaxWidth()
                  .clip(RoundedCornerShape(12.dp))
                  .clickable { viewModel.seekToPlaybackChapter(chapter) },
              shape = RoundedCornerShape(12.dp),
              color = bgColor,
            ) {
              Row(
                modifier =
                  Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  text = "${index + 1}. ${chapter.name}",
                  style = MaterialTheme.typography.bodyMedium,
                  fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                  color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                  maxLines = 2,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1f),
                )
                Text(
                  text =
                    `is`.xyz.mpv.Utils
                      .prettyTime(chapter.start.toInt()),
                  style = MaterialTheme.typography.labelMedium,
                  color =
                    if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.padding(start = 12.dp),
                )
              }
            }
          }
        }
      }
    }
    return
  }

  var displayPlaylist by remember(playlist) { mutableStateOf(playlist) }
  LaunchedEffect(playlist) {
    displayPlaylist = playlist
  }

  val showDragHandle = !isM3U && playbackState.currentItem?.audiobook == null && displayPlaylist.size > 1

  val playingItemIndex by remember(displayPlaylist) {
    derivedStateOf { displayPlaylist.indexOfFirst { it.isPlaying } }
  }
  val playingItemKey = displayPlaylist.getOrNull(playingItemIndex)?.queueEntryId

  LaunchedEffect(playingItemKey) {
    if (playingItemIndex >= 0) {
      lazyListState.animateScrollToItem(playingItemIndex)
    }
  }

  var dragStartIndex by remember { mutableIntStateOf(-1) }
  var dragEndIndex by remember { mutableIntStateOf(-1) }
  val reorderFeedback = rememberReorderFeedback()

  val reorderableLazyListState =
    rememberReorderableLazyListState(lazyListState) { from, to ->
      if (showDragHandle) {
        if (dragStartIndex == -1) {
          dragStartIndex = from.index
        }
        dragEndIndex = to.index
        displayPlaylist =
          displayPlaylist.toMutableList().apply {
            add(to.index, removeAt(from.index))
          }
        reorderFeedback.move(from.index, to.index)
      }
    }

  Column(modifier = Modifier.fillMaxSize()) {
    Row(
      modifier =
        Modifier
          .fillMaxWidth()
          .padding(bottom = 12.dp, start = 4.dp, end = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Text(
        text = "Coming up next",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.weight(1f),
      )
      Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
      ) {
        Text(
          text = "${displayPlaylist.size} tracks",
          style = MaterialTheme.typography.labelSmall,
          fontWeight = FontWeight.SemiBold,
          color = MaterialTheme.colorScheme.onSecondaryContainer,
          modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
      }
      IconButton(onClick = onOpenSleepTimer) {
        Icon(Icons.RoundedFilled.Timer, contentDescription = stringResource(R.string.timer_title))
      }
    }

    if (displayPlaylist.isEmpty()) {
      Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
      ) {
        Text(
          text = "No songs in queue",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    } else {
      LazyColumn(
        state = lazyListState,
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        // Queue entry IDs stay with rows when positions change, including duplicate URIs.
        items(displayPlaylist.size, key = { index -> displayPlaylist[index].queueEntryId }) { index ->
          val item = displayPlaylist[index]
          if (showDragHandle) {
            ReorderableItem(
              reorderableLazyListState,
              key = item.queueEntryId,
              animateItemModifier = Modifier,
            ) { isDragging ->
              val isDraggingPrev = remember { mutableStateOf(false) }
              LaunchedEffect(isDragging) {
                if (isDraggingPrev.value && !isDragging) {
                  if (dragStartIndex != -1 && dragEndIndex != -1 && dragStartIndex != dragEndIndex) {
                    viewModel.reorderPlaylistItem(dragStartIndex, dragEndIndex)
                  }
                  dragStartIndex = -1
                  dragEndIndex = -1
                }
                isDraggingPrev.value = isDragging
              }

              UpNextPlaylistItemRow(
                item = item,
                isPlaying = item.isPlaying,
                onClick = { viewModel.playPlaylistItem(index) },
                scope = this,
                isDragging = isDragging,
                reorderFeedback = reorderFeedback,
              )
            }
          } else {
            UpNextPlaylistItemRow(
              item = item,
              isPlaying = item.isPlaying,
              onClick = { viewModel.playPlaylistItem(index) },
              scope = null,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun UpNextPlaylistItemRow(
  item: PlaylistItem,
  isPlaying: Boolean,
  onClick: () -> Unit,
  scope: ReorderableCollectionItemScope?,
  isDragging: Boolean = false,
  reorderFeedback: ReorderFeedback? = null,
) {
  val bgColor =
    if (isPlaying) {
      MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
    } else {
      MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.4f)
    }

  val itemCoverArt =
    rememberQueueRowArtwork(
      pathOrUri = item.path.ifBlank { item.uri.toString() },
      artworkUri = item.tvgLogo,
    )

  Surface(
    onClick = onClick,
    modifier =
      Modifier
        .fillMaxWidth()
        .outsideShadow(
          RoundedCornerShape(16.dp),
          radius =
            dragElevation(
              isDragging,
              app.gyrolet.mpvrx.ui.theme.AppMotion
                .playerReducedMotion(),
            ),
        ),
    shape = RoundedCornerShape(16.dp),
    color = bgColor,
  ) {
    Row(
      modifier =
        Modifier
          .fillMaxWidth()
          .padding(horizontal = 12.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      if (scope != null) {
        Icon(
          imageVector = Icons.RoundedFilled.DragHandle,
          contentDescription = "Reorder",
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier =
            with(scope) {
              Modifier
                .size(24.dp)
                .draggableHandle(
                  interactionSource = reorderFeedback?.interactions,
                  onDragStarted = { reorderFeedback?.start() },
                )
            },
        )
        Spacer(modifier = Modifier.width(8.dp))
      }

      Surface(
        modifier = Modifier.size(QueueRowArtworkSize),
        shape = RoundedCornerShape(10.dp),
        color = if (isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
      ) {
        val itemImageBitmap = remember(itemCoverArt) { itemCoverArt?.asImageBitmap() }
        val hasRemoteImage =
          item.tvgLogo.isNotBlank() &&
            (
              item.tvgLogo.startsWith("http://", ignoreCase = true) ||
                item.tvgLogo.startsWith("https://", ignoreCase = true)
            )
        if (itemImageBitmap != null || hasRemoteImage) {
          if (itemImageBitmap != null) {
            Image(
              bitmap = itemImageBitmap,
              contentDescription = null,
              contentScale = ContentScale.Crop,
              modifier = Modifier.fillMaxSize(),
            )
          } else {
            RemoteImage(
              url = item.tvgLogo,
              contentDescription = null,
              contentScale = ContentScale.Crop,
              modifier = Modifier.fillMaxSize(),
            )
          }
          if (isPlaying) {
            val paused by PlaybackSession.propBoolean["pause"].collectAsState()
            val isPlaybackActive = paused != true
            Box(
              modifier =
                Modifier
                  .fillMaxSize()
                  .background(Color.Black.copy(alpha = 0.45f)),
              contentAlignment = Alignment.Center,
            ) {
              MiniAudioVisualizer(
                isPlaying = isPlaybackActive,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(width = 18.dp, height = 16.dp),
              )
            }
          }
        } else {
          if (isPlaying) {
            val paused by PlaybackSession.propBoolean["pause"].collectAsState()
            val isPlaybackActive = paused != true
            Box(
              modifier = Modifier.fillMaxSize(),
              contentAlignment = Alignment.Center,
            ) {
              MiniAudioVisualizer(
                isPlaying = isPlaybackActive,
                color = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(width = 18.dp, height = 16.dp),
              )
            }
          } else {
            Icon(
              imageVector = Icons.RoundedFilled.Audiotrack,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(20.dp),
            )
          }
        }
      }

      Spacer(modifier = Modifier.width(12.dp))

      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = item.title.stripAudioExtension(),
          style = MaterialTheme.typography.bodyMedium,
          fontWeight = if (isPlaying) FontWeight.Bold else FontWeight.SemiBold,
          color = if (isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        if (item.duration.isNotBlank()) {
          Text(
            text = item.duration,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
}

private fun formatSec(totalSeconds: Long): String {
  val secs = totalSeconds.coerceAtLeast(0L)
  val hours = secs / 3600
  val minutes = (secs % 3600) / 60
  val remainingSecs = secs % 60
  return if (hours > 0) {
    String.format(Locale.US, "%d:%02d:%02d", hours, minutes, remainingSecs)
  } else {
    String.format(Locale.US, "%d:%02d", minutes, remainingSecs)
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AudioSeekButton(
  forward: Boolean,
  seconds: Int,
  enabled: Boolean,
  modifier: Modifier = Modifier.size(48.dp),
  onClick: () -> Unit,
) {
  val duration = pluralStringResource(R.plurals.seconds, seconds, seconds)
  val label = stringResource(if (forward) R.string.player_seek_forward else R.string.player_seek_backward, duration)
  val tint =
    if (enabled) {
      MaterialTheme.colorScheme.onSurface
    } else {
      MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    }
  TooltipBox(
    positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
    tooltip = { PlainTooltip { Text(label) } },
    state = rememberTooltipState(),
  ) {
    ReactiveIconButton(onClick = onClick, enabled = enabled, modifier = modifier) {
      Icon(
        imageVector = if (forward) Icons.RoundedFilled.FastForward else Icons.RoundedFilled.FastRewind,
        contentDescription = label,
        tint = tint,
        modifier = Modifier.size(28.dp),
      )
    }
  }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ReactiveIconButton(
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  onLongClick: (() -> Unit)? = null,
  enabled: Boolean = true,
  onLongClickLabel: String? = null,
  content: @Composable () -> Unit,
) {
  val interactionSource = remember { MutableInteractionSource() }
  val reducedMotion =
    app.gyrolet.mpvrx.ui.theme.AppMotion
      .playerReducedMotion()

  if (onLongClick != null) {
    Box(
      modifier =
        modifier
          .tvFocusHighlight(CircleShape, enabled = enabled, focusedScale = 1.08f)
          .appPressFeedback(interactionSource, enabled, pressedScale = 0.96f, reduceMotion = reducedMotion)
          .clip(CircleShape)
          .combinedClickable(
            interactionSource = interactionSource,
            indication = ripple(bounded = false, radius = 24.dp),
            enabled = enabled,
            onClick = onClick,
            onLongClick = onLongClick,
            onLongClickLabel = onLongClickLabel,
          ).padding(8.dp),
      contentAlignment = Alignment.Center,
    ) {
      content()
    }
  } else {
    IconButton(
      onClick = onClick,
      enabled = enabled,
      interactionSource = interactionSource,
      modifier =
        modifier
          .tvFocusHighlight(CircleShape, enabled = enabled, focusedScale = 1.08f)
          .appPressFeedback(interactionSource, enabled, pressedScale = 0.96f, reduceMotion = reducedMotion),
    ) {
      content()
    }
  }
}

@Composable
private fun ExpressiveTransportSideButton(
  onClick: () -> Unit,
  size: Dp,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  active: Boolean = false,
  content: @Composable () -> Unit,
) {
  val interactionSource = remember { MutableInteractionSource() }
  val pressed by interactionSource.collectIsPressedAsState()
  val reducedMotion = AppMotion.playerReducedMotion()
  val cornerSpec = if (reducedMotion) AppMotion.ReducedDp else AppMotion.Spatial.SnappyDp
  val cornerRadius by animateDpAsState(
    targetValue = if (pressed || active) 16.dp else size / 2,
    animationSpec = cornerSpec,
    label = "transportSideCorner",
  )
  val containerColor by animateColorAsState(
    targetValue =
      when {
        // A disabled button dims as a whole, not just its icon.
        !enabled -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.38f)
        active -> MaterialTheme.colorScheme.primaryContainer
        pressed -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f)
      },
    animationSpec =
      if (reducedMotion) {
        androidx.compose.animation.core
          .snap()
      } else {
        AppMotion.Effect.Color
      },
    label = "transportSideColor",
  )
  val shape = RoundedCornerShape(cornerRadius)

  Surface(
    onClick = onClick,
    shape = shape,
    color = containerColor,
    enabled = enabled,
    interactionSource = interactionSource,
    modifier =
      modifier
        .size(size)
        .tvFocusHighlight(shape, enabled = enabled, focusedScale = 1.08f)
        .appPressFeedback(interactionSource, enabled, pressedScale = 0.90f, reduceMotion = reducedMotion),
  ) {
    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
      content()
    }
  }
}

@Composable
private fun ExpressivePlayPauseButton(
  isPlaying: Boolean,
  height: Dp,
  compact: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  content: @Composable () -> Unit,
) {
  val interactionSource = remember { MutableInteractionSource() }
  val pressed by interactionSource.collectIsPressedAsState()
  val reducedMotion = AppMotion.playerReducedMotion()
  val cornerSpec = if (reducedMotion) AppMotion.ReducedDp else AppMotion.Spatial.SnappyDp
  val cornerRadius by animateDpAsState(
    targetValue =
      when {
        pressed -> 14.dp
        isPlaying -> if (compact) 18.dp else 22.dp
        else -> height / 2
      },
    animationSpec = cornerSpec,
    label = "playPauseCorner",
  )
  val shape = RoundedCornerShape(cornerRadius)

  Surface(
    onClick = onClick,
    shape = shape,
    color = MaterialTheme.colorScheme.primary,
    shadowElevation = 6.dp,
    interactionSource = interactionSource,
    modifier =
      modifier
        .height(height)
        .tvFocusHighlight(shape, enabled = true, focusedScale = 1.05f)
        .appPressFeedback(interactionSource, enabled = true, pressedScale = 0.94f, reduceMotion = reducedMotion),
  ) {
    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
      content()
    }
  }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RowScope.ExpressiveConnectedBarButton(
  index: Int,
  itemCount: Int,
  height: Dp,
  selected: Boolean,
  onClick: () -> Unit,
  enabled: Boolean = true,
  onLongClick: (() -> Unit)? = null,
  onLongClickLabel: String? = null,
  content: @Composable (Color) -> Unit,
) {
  val interactionSource = remember { MutableInteractionSource() }
  val pressed by interactionSource.collectIsPressedAsState()
  val reducedMotion = AppMotion.playerReducedMotion()
  val cornerSpec = if (reducedMotion) AppMotion.ReducedDp else AppMotion.Spatial.SnappyDp
  val weightSpec = if (reducedMotion) AppMotion.ReducedAlpha else AppMotion.Spatial.ExpressiveFast
  val startCorner by animateDpAsState(
    targetValue =
      when {
        index == 0 -> if (pressed) 16.dp else height / 2
        pressed || selected -> 14.dp
        else -> 6.dp
      },
    animationSpec = cornerSpec,
    label = "connectedStartCorner",
  )
  val endCorner by animateDpAsState(
    targetValue =
      when {
        index == itemCount - 1 -> if (pressed) 16.dp else height / 2
        pressed || selected -> 14.dp
        else -> 6.dp
      },
    animationSpec = cornerSpec,
    label = "connectedEndCorner",
  )
  val weight by animateFloatAsState(
    targetValue =
      when {
        pressed -> 1.15f
        selected -> 1.06f
        else -> 1f
      },
    animationSpec = weightSpec,
    label = "connectedWeight",
  )
  val containerColor by animateColorAsState(
    targetValue =
      if (selected) {
        MaterialTheme.colorScheme.secondaryContainer
      } else {
        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f)
      },
    animationSpec =
      if (reducedMotion) {
        androidx.compose.animation.core
          .snap()
      } else {
        AppMotion.Effect.Color
      },
    label = "connectedContainerColor",
  )
  val contentColor by animateColorAsState(
    targetValue =
      when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
        selected -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
      },
    animationSpec =
      if (reducedMotion) {
        androidx.compose.animation.core
          .snap()
      } else {
        AppMotion.Effect.Color
      },
    label = "connectedContentColor",
  )
  val shape =
    RoundedCornerShape(
      topStart = startCorner,
      bottomStart = startCorner,
      topEnd = endCorner,
      bottomEnd = endCorner,
    )

  Box(
    modifier =
      Modifier
        .weight(weight)
        .height(height)
        .tvFocusHighlight(shape, enabled = enabled, focusedScale = 1.06f)
        .appPressFeedback(interactionSource, enabled, pressedScale = 0.92f, reduceMotion = reducedMotion)
        .clip(shape)
        .background(containerColor)
        .then(
          if (onLongClick != null) {
            Modifier.combinedClickable(
              interactionSource = interactionSource,
              indication = ripple(bounded = true),
              enabled = enabled,
              onClick = onClick,
              onLongClick = onLongClick,
              onLongClickLabel = onLongClickLabel,
            )
          } else {
            Modifier.clickable(
              interactionSource = interactionSource,
              indication = ripple(bounded = true),
              enabled = enabled,
              onClick = onClick,
            )
          },
        ),
    contentAlignment = Alignment.Center,
  ) {
    content(contentColor)
  }
}

internal fun cleanSongTitle(
  title: String,
  artist: String?,
): String {
  val titleWithoutExt = title.stripAudioExtension()
  if (!artist.isNullOrBlank() && artist != "Unknown Artist") {
    val prefixes = listOf("$artist - ", "$artist – ", "$artist — ", "$artist- ", "$artist : ")
    for (prefix in prefixes) {
      if (titleWithoutExt.startsWith(prefix, ignoreCase = true)) {
        return titleWithoutExt.substring(prefix.length).trim()
      }
    }
    val suffixes = listOf(" - $artist", " – $artist", " — $artist", " -$artist")
    for (suffix in suffixes) {
      if (titleWithoutExt.endsWith(suffix, ignoreCase = true)) {
        return titleWithoutExt.substring(0, titleWithoutExt.length - suffix.length).trim()
      }
    }
  }
  return titleWithoutExt
}

private fun String.stripAudioExtension(): String {
  val dotIndex = lastIndexOf('.')
  if (dotIndex <= 0) return this
  val ext = substring(dotIndex + 1)
  return if (ext.length in 2..5 && ext.none { it.isWhitespace() }) substring(0, dotIndex) else this
}

/** The latest artwork swipe that has changed the track while its card still slides home. */
private class ArtworkSwipeHandoff {
  var inFlight = false
    private set

  /** The cover shown before the swipe; the track's art still being this means it has not loaded yet. */
  var outgoingArtwork: Bitmap? = null
    private set

  private var token = 0

  fun begin(outgoing: Bitmap?): Int {
    inFlight = true
    outgoingArtwork = outgoing
    return ++token
  }

  /** Ends the swipe [token] started; false when a later swipe has taken over. */
  fun end(token: Int): Boolean {
    if (token != this.token) return false
    inFlight = false
    outgoingArtwork = null
    return true
  }
}
