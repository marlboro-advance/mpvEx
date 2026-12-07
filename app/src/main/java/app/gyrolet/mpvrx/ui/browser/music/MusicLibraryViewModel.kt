/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */

package app.gyrolet.mpvrx.ui.browser.music

import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.gyrolet.mpvrx.database.entities.PlaylistEntity
import app.gyrolet.mpvrx.database.repository.PlaylistRepository
import app.gyrolet.mpvrx.ui.player.PlaybackItem
import app.gyrolet.mpvrx.ui.player.PlaybackSession
import app.gyrolet.mpvrx.ui.player.PlayerActivity
import app.gyrolet.mpvrx.ui.player.PreparedPlaybackLaunchStore
import app.gyrolet.mpvrx.utils.history.RecentlyPlayedOps
import app.gyrolet.mpvrx.utils.media.MediaLibraryEvents
import app.gyrolet.mpvrx.utils.media.MediaUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

class MusicLibraryViewModel :
  ViewModel(),
  KoinComponent {
  private val context: Context by inject()
  private val playlistRepository: PlaylistRepository by inject()
  private val browserPreferences: app.gyrolet.mpvrx.preferences.BrowserPreferences by inject()
  private val audioPreferences: app.gyrolet.mpvrx.preferences.AudioPreferences by inject()
  private val foldersPreferences: app.gyrolet.mpvrx.preferences.FoldersPreferences by inject()
  private val audiobookDao: app.gyrolet.mpvrx.database.dao.AudiobookDao by inject()

  val visibleTabs: StateFlow<List<MusicTab>> =
    combine(
      audioPreferences.musicTabOrder.changes(),
      audioPreferences.enabledMusicTabs.changes(),
    ) { orderList, enabledSet ->
      val tabMap = MusicTab.entries.associateBy { it.name }
      val orderedTabs =
        (
          orderList.mapNotNull { tabMap[it] } +
            (MusicTab.entries - orderList.mapNotNull { tabMap[it] }.toSet())
        ).distinct()
      val filtered = orderedTabs.filter { it.name in enabledSet }
      if (filtered.isEmpty()) listOf(MusicTab.SONGS) else filtered
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), MusicTab.entries.toList())

  // Keep the unfiltered MediaStore result so changing the minimum-duration preference can update
  // Songs, Albums and Artists immediately without rescanning storage on every slider movement.
  private val allSongsState = MutableStateFlow<List<MusicSong>>(emptyList())
  private val filterMutex = Mutex()
  private val refreshMutex = Mutex()

  private val _songs = MutableStateFlow<List<MusicSong>>(emptyList())
  val songs: StateFlow<List<MusicSong>> = _songs.asStateFlow()

  private val _albums = MutableStateFlow<List<MusicAlbum>>(emptyList())
  val albums: StateFlow<List<MusicAlbum>> = _albums.asStateFlow()

  private val _artists = MutableStateFlow<List<MusicArtist>>(emptyList())
  val artists: StateFlow<List<MusicArtist>> = _artists.asStateFlow()

  private val _selectedTab = MutableStateFlow(MusicTab.SONGS)
  val selectedTab: StateFlow<MusicTab> = _selectedTab.asStateFlow()

  private val _searchQuery = MutableStateFlow("")
  val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

  val sortField: StateFlow<MusicSortField> =
    combine(
      browserPreferences.musicSortField.changes(),
      selectedTab,
    ) { field, tab ->
      field.takeIf { it in tab.availableSortFields } ?: MusicSortField.TITLE
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), MusicSortField.TITLE)
  val sortOrder: StateFlow<MusicSortOrder> = browserPreferences.musicSortOrder.stateIn(viewModelScope)

  val playlists: StateFlow<List<PlaylistEntity>> =
    combine(
      playlistRepository.observeAllPlaylists(isAudio = true),
      sortOrder,
    ) { items, order ->
      val sorted = items.sortedByLowercase { it.name }
      if (order == MusicSortOrder.DESCENDING) sorted.reversed() else sorted
    }.flowOn(Dispatchers.Default)
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  val viewMode: StateFlow<MusicViewMode> = browserPreferences.musicViewMode.stateIn(viewModelScope)

  private val _selectedAlbum = MutableStateFlow<MusicAlbum?>(null)
  val selectedAlbum: StateFlow<MusicAlbum?> = _selectedAlbum.asStateFlow()

  private val _selectedArtist = MutableStateFlow<MusicArtist?>(null)
  val selectedArtist: StateFlow<MusicArtist?> = _selectedArtist.asStateFlow()

  // Starts true: the library is only read once the Music page shows it, and until then that page
  // must show its loading state rather than an empty library.
  private val _isLoading = MutableStateFlow(true)
  val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

  // MainScreen creates this ViewModel on every launch, also for users who never open Music, so the
  // first MediaStore scan (and album-tag probing) waits until the library is actually requested.
  private val libraryLoadRequested = AtomicBoolean(false)

  val recentlyPlayedFilePath: StateFlow<String?> =
    RecentlyPlayedOps
      .observeLastPlayedPath()
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

  val isPlaybackActive: StateFlow<Boolean> =
    PlaybackSession.state
      .map { session -> session.currentItem != null }
      .distinctUntilChanged()
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

  init {
    viewModelScope.launch {
      playlistRepository.getOrCreateFavoritesPlaylist(isAudio = true)
    }
    viewModelScope.launch {
      combine(
        browserPreferences.minimumAudioDurationSeconds.changes(),
        foldersPreferences.blacklistedAudioFolders.changes(),
      ) { minimumSeconds, blacklist ->
        Pair(minimumSeconds, blacklist)
      }.distinctUntilChanged()
        .collect { applyFilters() }
    }
    viewModelScope.launch {
      MediaLibraryEvents.changes.collectLatest {
        // An unread library has nothing stale to refresh; it is read in full when first shown.
        if (libraryLoadRequested.get()) refreshLibrary(context)
      }
    }
  }

  /** Reads the library the first time a screen needs it. Later calls are no-ops. */
  fun ensureLibraryLoaded() {
    if (!libraryLoadRequested.compareAndSet(false, true)) return
    viewModelScope.launch { refreshLibrary(context) }
  }

  val filteredSongs: StateFlow<List<MusicSong>> =
    combine(
      _songs,
      _searchQuery,
      sortField,
      sortOrder,
    ) { songList, query, field, order ->
      var result = songList
      if (query.isNotBlank()) {
        val q = query.trim().lowercase()
        result =
          result.filter {
            it.title.lowercase().contains(q) ||
              it.artist.lowercase().contains(q) ||
              it.album.lowercase().contains(q)
          }
      }
      val sorted =
        when (field) {
          MusicSortField.TITLE -> result.sortedByLowercase { it.title }
          MusicSortField.ARTIST -> result.sortedByLowercase { it.artist }
          MusicSortField.ALBUM -> result.sortedByLowercase { it.album }
          MusicSortField.DURATION -> result.sortedBy { it.durationMs }
          MusicSortField.DATE_ADDED -> result.sortedBy { it.dateAdded }
          MusicSortField.YEAR -> result.sortedBy { it.year }
          MusicSortField.TRACK_COUNT -> result.sortedByLowercase { it.title }
        }
      if (order == MusicSortOrder.DESCENDING) sorted.reversed() else sorted
    }.flowOn(Dispatchers.Default)
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  val filteredAlbums: StateFlow<List<MusicAlbum>> =
    combine(
      _albums,
      _searchQuery,
      sortField,
      sortOrder,
    ) { albumList, query, field, order ->
      var result = albumList
      if (query.isNotBlank()) {
        val q = query.trim().lowercase()
        result =
          result.filter {
            it.title.lowercase().contains(q) || it.artist.lowercase().contains(q)
          }
      }
      val sorted =
        when (field) {
          MusicSortField.TITLE, MusicSortField.ALBUM -> result.sortedByLowercase { it.title }
          MusicSortField.ARTIST -> result.sortedByLowercase { it.artist }
          MusicSortField.TRACK_COUNT -> result.sortedBy { it.songCount }
          MusicSortField.YEAR -> result.sortedBy { it.year }
          else -> result.sortedByLowercase { it.title }
        }
      if (order == MusicSortOrder.DESCENDING) sorted.reversed() else sorted
    }.flowOn(Dispatchers.Default)
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  val filteredArtists: StateFlow<List<MusicArtist>> =
    combine(
      _artists,
      _searchQuery,
      sortField,
      sortOrder,
    ) { artistList, query, field, order ->
      var result = artistList
      if (query.isNotBlank()) {
        val q = query.trim().lowercase()
        result = result.filter { it.name.lowercase().contains(q) }
      }
      val sorted =
        when (field) {
          MusicSortField.TRACK_COUNT -> result.sortedBy { it.songCount }
          else -> result.sortedByLowercase { it.name }
        }
      if (order == MusicSortOrder.DESCENDING) sorted.reversed() else sorted
    }.flowOn(Dispatchers.Default)
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  suspend fun refreshLibrary(context: Context) {
    libraryLoadRequested.set(true)
    refreshMutex.withLock { refreshLibraryLocked(context) }
  }

  private suspend fun refreshLibraryLocked(context: Context) {
    _isLoading.value = true
    try {
      withContext(Dispatchers.IO) {
        app.gyrolet.mpvrx.domain.audiobook.AudiobookMarkerUtils
          .syncKnownAudiobooks(context, audiobookDao)
      }
      allSongsState.value =
        MusicLibraryScanner.scanSongs(context) { indexedSongs ->
          if (allSongsState.value.isEmpty()) {
            allSongsState.value = indexedSongs
            applyFilters()
          }
          _isLoading.value = false
        }
      applyFilters()
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      e.printStackTrace()
    } finally {
      _isLoading.value = false
    }
  }

  /**
   * Minimum duration is a lower bound only. There is intentionally no upper bound: if the user
   * selects 30 seconds, every 30s, 3min, 30min, or multi-hour audio file remains in the library.
   * Also filters out songs whose path starts with any blacklisted audio folder path.
   */
  private suspend fun applyFilters() =
    filterMutex.withLock {
      // A scan and a preference change can arrive together. Serialize publication and take the
      // latest inputs inside the lock so an older background calculation cannot win the race.
      val allSongs = allSongsState.value
      val minimumSeconds = browserPreferences.minimumAudioDurationSeconds.get()
      val blacklist = foldersPreferences.blacklistedAudioFolders.get()
      val (visibleSongs, albums, artists) =
        withContext(Dispatchers.Default) {
          val minimumMs = minimumSeconds.coerceAtLeast(0).toLong() * 1000L
          val visible =
            allSongs.filter { song ->
              val meetsDuration = (song.durationMs <= 0L || minimumMs == 0L || song.durationMs >= minimumMs)
              val isNotBlacklisted =
                blacklist.none { folderPath ->
                  song.path.equals(folderPath, ignoreCase = true) ||
                    song.path.startsWith(
                      if (folderPath.endsWith("/")) folderPath else "$folderPath/",
                      ignoreCase = true,
                    )
                }
              val isNotAudiobook =
                !app.gyrolet.mpvrx.domain.audiobook.AudiobookMarkerUtils
                  .isAudiobookMediaFile(song.path)
              meetsDuration && isNotBlacklisted && isNotAudiobook
            }
          Triple(visible, buildAlbums(visible), buildArtists(visible))
        }

      _songs.value = visibleSongs
      _albums.value = albums
      _artists.value = artists

      // Never leave the detail screen pointing at an album/artist that was completely filtered out.
      _selectedAlbum.value = _selectedAlbum.value?.takeIf { selected -> _albums.value.any { it.id == selected.id } }
      _selectedArtist.value = _selectedArtist.value?.takeIf { selected -> _artists.value.any { it.id == selected.id } }
    }

  private fun buildAlbums(songs: List<MusicSong>): List<MusicAlbum> =
    songs
      .filter { it.hasAlbumTag }
      .groupBy { requireNotNull(it.albumKey) }
      .map { (albumId, albumSongs) ->
        val firstSong = albumSongs.first()
        MusicAlbum(
          id = albumId,
          title = firstSong.album,
          artist = firstSong.artist,
          songCount = albumSongs.size,
          year = albumSongs.maxOfOrNull { it.year } ?: 0,
          albumArtUri = firstSong.albumArtUri,
          artworkSong = firstSong,
        )
      }.sortedByLowercase { it.title }

  private fun buildArtists(songs: List<MusicSong>): List<MusicArtist> =
    songs
      .groupBy { it.artist.lowercase().trim() }
      .map { (_, artistSongs) ->
        val firstSong = artistSongs.first()
        MusicArtist(
          id = firstSong.artist.hashCode().toLong(),
          name = firstSong.artist,
          songCount = artistSongs.size,
          albumCount = artistSongs.mapNotNull { it.albumKey }.distinct().size,
        )
      }.sortedByLowercase { it.name }

  fun scanLibrary(context: Context? = null) {
    viewModelScope.launch {
      refreshLibrary(context ?: this@MusicLibraryViewModel.context)
    }
  }

  internal suspend fun saveSongMetadata(
    song: MusicSong,
    match: SongMetadataMatch,
  ) {
    refreshMutex.withLock {
      val songs = allSongsState.value
      val current =
        songs.firstOrNull { it.uri == song.uri && it.size == song.size && it.dateModified == song.dateModified }
          ?: throw IOException("The selected song changed")
      val filled = match.fillMissing(current)
      if (filled == current) throw IOException("The selected song has no remaining fields to fill")
      withContext(Dispatchers.IO) { SongMetadataAutofill.save(context, filled) }
      allSongsState.value = songs.map { if (it.uri == current.uri) filled else it }
      applyFilters()
    }
  }

  fun setTab(tab: MusicTab) {
    _selectedTab.value = tab
  }

  fun setSearchQuery(query: String) {
    _searchQuery.value = query
  }

  fun setSortField(field: MusicSortField) {
    browserPreferences.musicSortField.set(field)
  }

  fun setSortOrder(order: MusicSortOrder) {
    browserPreferences.musicSortOrder.set(order)
  }

  fun setViewMode(mode: MusicViewMode) {
    browserPreferences.musicViewMode.set(mode)
  }

  fun selectAlbum(album: MusicAlbum?) {
    _selectedAlbum.value = album
  }

  fun selectArtist(artist: MusicArtist?) {
    _selectedArtist.value = artist
  }

  fun playSong(
    context: Context,
    song: MusicSong,
    songList: List<MusicSong> = _songs.value,
  ) {
    if (songList.isEmpty()) return
    val index = songList.indexOfFirst { it.id == song.id }.coerceAtLeast(0)

    val queueItems =
      songList.map { item ->
        PlaybackItem.fromUri(
          uri = item.uri.toString(),
          title = item.title,
          artist = item.artist,
          mimeType = "audio/*",
          artworkUri = item.albumArtUri?.toString(),
          durationSeconds = (item.durationMs / 1000L).toInt().takeIf { it > 0 },
        )
      }
    if (MediaUtils.shouldPlayInMiniPlayerOnly(isAudio = true)) {
      MediaUtils.playInMiniPlayer(context, queueItems, index)
      return
    }

    val launchToken =
      PreparedPlaybackLaunchStore.stage(
        items = queueItems,
        currentIndex = index,
        isExplicitQueue = true,
      )

    val intent =
      Intent(Intent.ACTION_VIEW, song.uri).apply {
        setClass(context, PlayerActivity::class.java)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        putExtra("internal_launch", true)
        putExtra(PlayerActivity.EXTRA_PREPARED_PLAYBACK_QUEUE, true)
        putExtra(PlayerActivity.EXTRA_PREPARED_PLAYBACK_TOKEN, launchToken)
        putExtra("playlist_index", index)
        putExtra("launch_source", "music_library")
        putExtra("media_library_audio", true)
        putExtra("is_audio", true)
        putExtra("title", song.title)
      }
    MediaUtils.startPlayer(context, intent)
  }

  fun playAllSongs(
    context: Context,
    songsToPlay: List<MusicSong>,
    shuffle: Boolean = false,
  ) {
    if (songsToPlay.isEmpty()) return
    val list = if (shuffle) songsToPlay.shuffled() else songsToPlay
    val firstSong = list.first()

    val queueItems =
      list.map { item ->
        PlaybackItem.fromUri(
          uri = item.uri.toString(),
          title = item.title,
          artist = item.artist,
          mimeType = "audio/*",
          artworkUri = item.albumArtUri?.toString(),
          durationSeconds = (item.durationMs / 1000L).toInt().takeIf { it > 0 },
        )
      }
    if (MediaUtils.shouldPlayInMiniPlayerOnly(isAudio = true)) {
      MediaUtils.playInMiniPlayer(context, queueItems, 0)
      return
    }

    val launchToken =
      PreparedPlaybackLaunchStore.stage(
        items = queueItems,
        currentIndex = 0,
        isExplicitQueue = true,
      )

    val intent =
      Intent(Intent.ACTION_VIEW, firstSong.uri).apply {
        setClass(context, PlayerActivity::class.java)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        putExtra("internal_launch", true)
        putExtra(PlayerActivity.EXTRA_PREPARED_PLAYBACK_QUEUE, true)
        putExtra(PlayerActivity.EXTRA_PREPARED_PLAYBACK_TOKEN, launchToken)
        putExtra("playlist_index", 0)
        putExtra("launch_source", if (shuffle) "music_shuffle" else "music_play_all")
        putExtra("media_library_audio", true)
        putExtra("is_audio", true)
        putExtra("title", firstSong.title)
      }
    MediaUtils.startPlayer(context, intent)
  }

  fun createPlaylist(name: String) {
    viewModelScope.launch {
      if (name.isNotBlank()) {
        playlistRepository.createPlaylist(name.trim(), isAudio = true)
      }
    }
  }

  fun deletePlaylist(playlist: PlaylistEntity) {
    if (playlist.name.equals(PlaylistRepository.FAVORITES_PLAYLIST_NAME, ignoreCase = true)) return
    viewModelScope.launch {
      playlistRepository.deletePlaylist(playlist)
    }
  }

  suspend fun deleteSongs(
    context: Context,
    songsToDelete: List<MusicSong>,
  ): Pair<Int, Int> {
    val videos =
      songsToDelete.map { song ->
        app.gyrolet.mpvrx.domain.media.model.Video(
          id = song.id,
          title = song.title,
          displayName = song.title,
          path = song.path,
          uri = song.uri,
          duration = song.durationMs,
          durationFormatted =
            android.text.format.DateUtils
              .formatElapsedTime(song.durationMs / 1000),
          size = 0L,
          sizeFormatted = "",
          dateModified = song.dateAdded,
          dateAdded = song.dateAdded,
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
    val result =
      app.gyrolet.mpvrx.utils.permission.PermissionUtils.StorageOps.deleteVideos(
        context.applicationContext as android.app.Application,
        videos,
      )
    refreshLibrary(context)
    return result
  }
}

/**
 * [sortedBy] a lowercase key, computing each key once. Lowercasing inside the comparator allocated
 * two strings per comparison, about 2 n log n of them on every search keystroke or library refresh.
 * Both sorts are stable, so the order is the same.
 */
private inline fun <T> List<T>.sortedByLowercase(crossinline key: (T) -> String): List<T> =
  map { it to key(it).lowercase() }.sortedBy { it.second }.map { it.first }
