/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.ui.browser.jellyfin

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.gyrolet.mpvrx.data.jellyfin.JellyfinClient
import app.gyrolet.mpvrx.database.entities.PlaybackStateEntity
import app.gyrolet.mpvrx.domain.download.AppDownloadManager
import app.gyrolet.mpvrx.domain.download.DownloadLocations
import app.gyrolet.mpvrx.domain.download.DownloadMetadata
import app.gyrolet.mpvrx.domain.download.DownloadSources
import app.gyrolet.mpvrx.domain.jellyfin.JellyfinAuthMode
import app.gyrolet.mpvrx.domain.jellyfin.JellyfinDynamicSection
import app.gyrolet.mpvrx.domain.jellyfin.JellyfinDynamicSectionType
import app.gyrolet.mpvrx.domain.jellyfin.JellyfinItem
import app.gyrolet.mpvrx.domain.jellyfin.JellyfinPerson
import app.gyrolet.mpvrx.domain.jellyfin.JellyfinSearchCategory
import app.gyrolet.mpvrx.domain.jellyfin.JellyfinServer
import app.gyrolet.mpvrx.domain.jellyfin.JellyfinSortBy
import app.gyrolet.mpvrx.domain.jellyfin.JellyfinSortOrder
import app.gyrolet.mpvrx.domain.playbackstate.repository.PlaybackStateRepository
import app.gyrolet.mpvrx.preferences.AppearancePreferences
import app.gyrolet.mpvrx.preferences.AudioPreferences
import app.gyrolet.mpvrx.preferences.BrowserPreferences
import app.gyrolet.mpvrx.preferences.SubtitlesPreferences
import app.gyrolet.mpvrx.repository.JellyfinRepository
import app.gyrolet.mpvrx.ui.browser.music.MusicSortField
import app.gyrolet.mpvrx.ui.browser.music.MusicSortOrder
import app.gyrolet.mpvrx.ui.browser.music.MusicViewMode
import app.gyrolet.mpvrx.ui.player.PlaybackIdentity
import app.gyrolet.mpvrx.utils.logging.Log
import app.gyrolet.mpvrx.utils.media.MediaUtils
import app.gyrolet.mpvrx.utils.media.PlaybackStateEvents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

enum class JellyfinMusicTab(
  val title: String,
) {
  HOME("Home"),
  TRACKS("Songs"),
  ALBUMS("Albums"),
  ARTISTS("Artists"),
  PLAYLISTS("Playlists"),
}

data class JellyfinLibraryView(
  val id: String,
  val title: String,
  /** Jellyfin IncludeItemTypes requested recursively for this view. */
  val itemTypes: String,
  val collectionType: String? = null,
  val isMusic: Boolean = false,
  val studioId: String? = null,
)

data class JellyfinHomeSection(
  val library: JellyfinItem,
  val title: String,
  val subtitle: String? = null,
  val items: List<JellyfinItem> = emptyList(),
  val isShows: Boolean = false,
)

data class JellyfinDynamicDescriptor(
  val key: String,
  val type: JellyfinDynamicSectionType,
  val title: String,
  val subtitle: String? = null,
  val referenceItem: JellyfinItem? = null,
  val person: JellyfinPerson? = null,
  val genre: String? = null,
  val isSpotlight: Boolean = false,
  val isRanked: Boolean = false,
) {
  fun toPending(): JellyfinDynamicSection.Pending =
    JellyfinDynamicSection.Pending(
      key = key,
      title = title,
      subtitle = subtitle,
      type = type,
      isSpotlight = isSpotlight,
      isRanked = isRanked,
    )
}

data class JellyfinUiState(
  val servers: List<JellyfinServer> = emptyList(),
  val activeServer: JellyfinServer? = null,
  val libraries: List<JellyfinItem> = emptyList(),
  val librarySections: List<JellyfinHomeSection> = emptyList(),
  val criticsChoice: List<JellyfinItem> = emptyList(),
  val popularStudios: List<JellyfinItem> = emptyList(),
  val dynamicSections: List<JellyfinDynamicSection> = emptyList(),
  val heroItems: List<JellyfinItem> = emptyList(),
  val resumeItems: List<JellyfinItem> = emptyList(),
  val latestMovies: List<JellyfinItem> = emptyList(),
  val latestShows: List<JellyfinItem> = emptyList(),
  val latestMusic: List<JellyfinItem> = emptyList(),
  val recommendations: List<JellyfinItem> = emptyList(),
  val currentItems: List<JellyfinItem> = emptyList(),
  val openLibrary: JellyfinLibraryView? = null,
  val selectedLibraryId: String? = null,
  val availableGenres: List<String> = emptyList(),
  val selectedGenreFilter: String? = null,
  val sortBy: JellyfinSortBy = JellyfinSortBy.NAME,
  val sortOrder: JellyfinSortOrder = JellyfinSortOrder.ASCENDING,
  val isUnplayedOnly: Boolean = false,
  val totalRecordCount: Int = 0,
  val startIndex: Int = 0,
  val isLoading: Boolean = false,
  val isLoadingMore: Boolean = false,
  val hasMore: Boolean = false,
  val isAuthenticating: Boolean = false,
  val error: String? = null,
  val authError: String? = null,
  val searchQuery: String = "",
  val searchCategory: JellyfinSearchCategory = JellyfinSearchCategory.ALL,
  // Jellyfin Music Tab State (AFinity style)
  val musicActiveTab: JellyfinMusicTab = JellyfinMusicTab.HOME,
  val musicViewMode: MusicViewMode = MusicViewMode.GRID,
  val musicSortField: MusicSortField = MusicSortField.TITLE,
  val musicSortOrder: MusicSortOrder = MusicSortOrder.ASCENDING,
  val musicFavorites: List<JellyfinItem> = emptyList(),
  val musicJumpBackIn: List<JellyfinItem> = emptyList(),
  val musicRecentlyPlayedAlbums: List<JellyfinItem> = emptyList(),
  val musicArtistsToExplore: List<JellyfinItem> = emptyList(),
  val musicPlaylists: List<JellyfinItem> = emptyList(),
  val musicArtists: List<JellyfinItem> = emptyList(),
  val musicAlbums: List<JellyfinItem> = emptyList(),
  val musicTracks: List<JellyfinItem> = emptyList(),
  val musicGenres: List<JellyfinItem> = emptyList(),
  val isMusicLoading: Boolean = false,
  // Detail Sheet State
  val detailItem: JellyfinItem? = null,
  val detailSeasons: List<JellyfinItem> = emptyList(),
  val selectedDetailSeasonId: String? = null,
  val detailEpisodes: List<JellyfinItem> = emptyList(),
  val detailSimilarItems: List<JellyfinItem> = emptyList(),
  val isDetailLoading: Boolean = false,
  val isDetailEpisodesLoading: Boolean = false,
  // Person Sheet State
  val personDetail: JellyfinPerson? = null,
  val personOverview: String? = null,
  val personMedia: List<JellyfinItem> = emptyList(),
  val isPersonLoading: Boolean = false,
) {
  val hasMusicLibrary: Boolean
    get() = activeServer != null && libraries.any { JellyfinViewModel.isMusicLibrary(it) }
}

class JellyfinViewModel(
  application: Application,
) : AndroidViewModel(application),
  KoinComponent {
  private val jellyfinRepository: JellyfinRepository by inject()
  private val playbackStateRepository: PlaybackStateRepository by inject()
  private val subtitlesPreferences: SubtitlesPreferences by inject()
  private val audioPreferences: AudioPreferences by inject()
  private val browserPreferences: BrowserPreferences by inject()
  private val appearancePreferences: AppearancePreferences by inject()
  private val downloadManager: AppDownloadManager by inject()
  private val offlineSyncManager: app.gyrolet.mpvrx.domain.jellyfin.JellyfinOfflineSyncManager by inject()

  private var loadDashboardJob: Job? = null
  private var loadItemsJob: Job? = null
  private var searchJob: Job? = null
  private var detailJob: Job? = null
  private var seasonEpisodesJob: Job? = null
  private var personJob: Job? = null
  private var musicLoadJob: Job? = null
  private var dynamicHydrationJob: Job? = null

  // Dynamic Home Sections (AFinity-style)
  private val dynamicDescriptors = mutableListOf<JellyfinDynamicDescriptor>()
  private val hydratedDynamicSections = mutableMapOf<String, JellyfinDynamicSection.Loaded>()
  private val hydratingSectionKeys = mutableSetOf<String>()
  private val renderedDynamicItemIds = mutableSetOf<String>()
  private var loadedMusicHomeLibraryId: String? = null

  private val _uiState =
    MutableStateFlow(
      JellyfinUiState(
        musicViewMode = browserPreferences.jellyfinMusicViewMode.get(),
        musicSortField = browserPreferences.jellyfinMusicSortField.get(),
        musicSortOrder = browserPreferences.jellyfinMusicSortOrder.get(),
      ),
    )
  val uiState: StateFlow<JellyfinUiState> = _uiState.asStateFlow()

  init {
    offlineSyncManager.ensureStarted()
    loadServers()
    viewModelScope.launch(Dispatchers.IO) {
      var lastServerPlaybackAt = 0L
      PlaybackStateEvents.changes.collectLatest { mediaIdentifier ->
        // Every playback saves its position every few seconds. Only this server's items (or
        // downloaded Jellyfin copies) can move its rows, so unrelated local playback stays quiet.
        val now = android.os.SystemClock.elapsedRealtime()
        if (isServerItemPlaying()) lastServerPlaybackAt = now
        val serverPlaybackRecent =
          lastServerPlaybackAt > 0L && now - lastServerPlaybackAt < SERVER_PLAYBACK_REFRESH_WINDOW_MS
        val isDownloadedJellyfin =
          mediaIdentifier.isNotBlank() && offlineSyncManager.isDownloadedJellyfinIdentifier(mediaIdentifier)
        if (mediaIdentifier.isBlank() || serverPlaybackRecent || isDownloadedJellyfin) {
          refreshPlaybackStateSilently()
        }
      }
    }
  }

  private fun isServerItemPlaying(): Boolean {
    val serverUrl =
      _uiState.value.activeServer
        ?.serverUrl
        ?.trimEnd('/')
        ?.takeIf { it.isNotBlank() } ?: return false
    val item =
      app.gyrolet.mpvrx.ui.player.PlaybackSession.queue.value.currentItem
        ?: app.gyrolet.mpvrx.ui.player.PlaybackSession.state.value.currentItem
        ?: return false
    return item.originalUri.startsWith(serverUrl, ignoreCase = true) ||
      item.playableUri.startsWith(serverUrl, ignoreCase = true)
  }

  fun refreshPlaybackStateSilently() {
    val server = _uiState.value.activeServer ?: return
    viewModelScope.launch(Dispatchers.IO) {
      delay(400) // Brief delay to ensure Jellyfin server has committed the stop/progress session data
      offlineSyncManager.syncPending()
      val resumeResult = jellyfinRepository.getResumeItems(server, limit = 16).getOrNull()
      if (resumeResult != null) {
        val overlaidResume = offlineSyncManager.applyLocalStateOverlays(server.id, resumeResult)
        _uiState.update { it.copy(resumeItems = deduplicateContinueWatching(overlaidResume, limit = 16)) }
      }

      val detail = _uiState.value.detailItem
      if (detail != null) {
        val updatedDetail =
          jellyfinRepository.getItem(server, detail.id).getOrNull()?.let { fetched ->
            offlineSyncManager.applyLocalStateOverlays(server.id, listOf(fetched)).first()
          }
        if (updatedDetail != null) {
          _uiState.update { it.copy(detailItem = updatedDetail) }
        } else {
          val overlaidCurrent = offlineSyncManager.applyLocalStateOverlays(server.id, listOf(detail)).first()
          _uiState.update { it.copy(detailItem = overlaidCurrent) }
        }
        val seasonId = _uiState.value.selectedDetailSeasonId
        if (seasonId != null) {
          val episodes = jellyfinRepository.getEpisodes(server, detail.id, seasonId).getOrNull()
          val sourceEpisodes = episodes ?: _uiState.value.detailEpisodes
          if (sourceEpisodes.isNotEmpty()) {
            val overlaidEpisodes = offlineSyncManager.applyLocalStateOverlays(server.id, sourceEpisodes)
            _uiState.update { it.copy(detailEpisodes = overlaidEpisodes) }
          }
        }
      }

      val openLib = _uiState.value.openLibrary
      if (openLib != null && _uiState.value.currentItems.isNotEmpty()) {
        val updatedItems =
          jellyfinRepository
            .getItems(
              server = server,
              parentId = openLib.id,
              limit =
                _uiState.value.currentItems.size
                  .coerceAtLeast(50),
              sortBy = _uiState.value.sortBy,
              sortOrder = _uiState.value.sortOrder,
            ).getOrNull()
        val sourceItems = updatedItems?.items?.takeIf { it.isNotEmpty() } ?: _uiState.value.currentItems
        val overlaidItems = offlineSyncManager.applyLocalStateOverlays(server.id, sourceItems)
        _uiState.update { it.copy(currentItems = overlaidItems) }
      }
    }
  }

  fun loadServers() {
    viewModelScope.launch {
      jellyfinRepository.allServers.collect { servers ->
        _uiState.update { state ->
          val active = state.activeServer?.let { cur -> servers.find { it.id == cur.id } } ?: servers.firstOrNull()
          state.copy(
            servers = servers,
            activeServer = active,
          )
        }
        val currentActive = _uiState.value.activeServer
        if (currentActive != null && _uiState.value.libraries.isEmpty() && _uiState.value.heroItems.isEmpty()) {
          loadHomeDashboard(currentActive)
        }
      }
    }
  }

  fun selectServer(server: JellyfinServer) {
    _uiState.update {
      it.copy(
        activeServer = server,
        openLibrary = null,
        currentItems = emptyList(),
        resumeItems = emptyList(),
        heroItems = emptyList(),
        latestMovies = emptyList(),
        latestShows = emptyList(),
        librarySections = emptyList(),
        recommendations = emptyList(),
        searchQuery = "",
        detailItem = null,
        error = null,
      )
    }
    loadHomeDashboard(server)
  }

  fun refresh() {
    val active = _uiState.value.activeServer ?: return
    val library = _uiState.value.openLibrary
    if (library == null) {
      loadHomeDashboard(active)
    } else {
      loadLibraryItems(active, library, resetPagination = true)
    }
  }

  suspend fun refreshSuspend() {
    val active = _uiState.value.activeServer ?: return
    val library = _uiState.value.openLibrary
    if (library == null) {
      loadHomeDashboard(active)
      loadDashboardJob?.join()
    } else {
      loadLibraryItems(active, library, resetPagination = true)
      loadItemsJob?.join()
    }
  }

  fun loadHomeDashboard(server: JellyfinServer) {
    loadDashboardJob?.cancel()
    loadItemsJob?.cancel()
    musicLoadJob?.cancel()
    dynamicHydrationJob?.cancel()
    loadDashboardJob =
      viewModelScope.launch {
        _uiState.update { it.copy(isLoading = true, error = null) }
        offlineSyncManager.syncPending()

        val libsDeferred = async { jellyfinRepository.getLibraries(server) }
        val resumeDeferred = async { jellyfinRepository.getResumeItems(server, limit = 16) }
        val latestDeferred = async { jellyfinRepository.getLatestMedia(server, limit = 32) }
        val suggestionsDeferred = async { jellyfinRepository.getSuggestions(server, limit = 36) }
        val topMoviesDeferred =
          async {
            jellyfinRepository.getItems(
              server = server,
              includeItemTypes = "Movie",
              sortBy = app.gyrolet.mpvrx.domain.jellyfin.JellyfinSortBy.RATING,
              sortOrder = app.gyrolet.mpvrx.domain.jellyfin.JellyfinSortOrder.DESCENDING,
              limit = 25,
            )
          }
        val topShowsDeferred =
          async {
            jellyfinRepository.getItems(
              server = server,
              includeItemTypes = "Series",
              sortBy = app.gyrolet.mpvrx.domain.jellyfin.JellyfinSortBy.RATING,
              sortOrder = app.gyrolet.mpvrx.domain.jellyfin.JellyfinSortOrder.DESCENDING,
              limit = 25,
            )
          }
        val musicDeferred =
          async {
            jellyfinRepository.getItems(
              server = server,
              includeItemTypes = "Audio,MusicAlbum",
              sortBy = app.gyrolet.mpvrx.domain.jellyfin.JellyfinSortBy.DATE_ADDED,
              sortOrder = app.gyrolet.mpvrx.domain.jellyfin.JellyfinSortOrder.DESCENDING,
              limit = 20,
            )
          }
        val heroDeferred =
          async {
            jellyfinRepository.getItems(
              server = server,
              includeItemTypes = "Movie,Series",
              isPlayed = false,
              sortBy = app.gyrolet.mpvrx.domain.jellyfin.JellyfinSortBy.RANDOM,
              limit = 15,
            )
          }
        val recentlyPlayedDeferred =
          async {
            jellyfinRepository.getItems(
              server = server,
              includeItemTypes = "Movie,Series",
              isPlayed = true,
              sortBy = app.gyrolet.mpvrx.domain.jellyfin.JellyfinSortBy.DATE_PLAYED,
              sortOrder = app.gyrolet.mpvrx.domain.jellyfin.JellyfinSortOrder.DESCENDING,
              limit = 20,
            )
          }
        val favoritesDeferred =
          async {
            jellyfinRepository.getItems(
              server = server,
              includeItemTypes = "Movie,Series",
              isFavorite = true,
              limit = 15,
            )
          }
        val studiosDeferred =
          async {
            jellyfinRepository.getStudios(server, limit = 100)
          }

        val libsResult = libsDeferred.await()
        val resumeResult = resumeDeferred.await()
        val latestResult = latestDeferred.await()
        val suggestionsResult = suggestionsDeferred.await()
        val topMoviesResult = topMoviesDeferred.await()
        val topShowsResult = topShowsDeferred.await()
        val musicResult = musicDeferred.await()
        val heroResult = heroDeferred.await()
        val recentlyPlayedResult = recentlyPlayedDeferred.await()
        val favoritesResult = favoritesDeferred.await()
        val studiosResult = studiosDeferred.await()

        val libs = sortJellyfinLibraries(libsResult.getOrDefault(emptyList()))
        val resumeRaw = resumeResult.getOrDefault(emptyList())
        val latestRaw = latestResult.getOrDefault(emptyList())
        val suggestionsRaw = suggestionsResult.getOrDefault(emptyList())
        val topMoviesRaw = topMoviesResult.getOrNull()?.items ?: emptyList()
        val topShowsRaw = topShowsResult.getOrNull()?.items ?: emptyList()
        val topRatedRaw = (topMoviesRaw + topShowsRaw).distinctBy { it.id }
        val musicRaw = musicResult.getOrNull()?.items ?: emptyList()
        val recentlyPlayedRaw = recentlyPlayedResult.getOrNull()?.items ?: emptyList()
        val favoritesRaw = favoritesResult.getOrNull()?.items ?: emptyList()
        val rawStudios = studiosResult.getOrNull().orEmpty().filter { !it.name.isNullOrBlank() }
        val popularStudios =
          rawStudios
            .filter { studio ->
              (studio.thumbImageTag != null || studio.primaryImageTag != null) &&
                (studio.childCount ?: 0) >= 3
            }.ifEmpty {
              rawStudios.filter { it.thumbImageTag != null || it.primaryImageTag != null }
            }.sortedByDescending { it.childCount ?: 0 }
            .take(15)

        val criticsChoice =
          topRatedRaw
            .filter { isVideoMedia(it) && (it.communityRating ?: 0.0) >= 6.5 }
            .ifEmpty {
              topRatedRaw.filter { isVideoMedia(it) && (it.communityRating ?: 0.0) > 0.0 }
            }.distinctBy { it.id }
            .sortedByDescending { it.communityRating ?: 0.0 }
            .take(10)

        val resume =
          deduplicateContinueWatching(
            offlineSyncManager.applyLocalStateOverlays(server.id, resumeRaw.filter { isVideoMedia(it) }),
            limit = 16,
          )

        // Fetch latest media for each non-music, non-book library concurrently
        val videoLibs = libs.filter { !isMusicLibrary(it) && !isBookLibrary(it) }
        val librarySectionsDeferred =
          videoLibs.map { lib ->
            async {
              val isShowLib = isSeriesLibrary(lib)
              val latestItemsResult =
                jellyfinRepository.getLatestMedia(
                  server = server,
                  parentId = lib.id,
                  limit = 16,
                  groupItems = true,
                )
              var rawItems = latestItemsResult.getOrDefault(emptyList()).filter { isVideoMedia(it) }

              // Fallback: If getLatestMedia with ParentId returned empty, fetch latest items sorted by DateCreated
              if (rawItems.isEmpty()) {
                val fallbackItemsResult =
                  jellyfinRepository.getItems(
                    server = server,
                    parentId = lib.id,
                    sortBy = JellyfinSortBy.DATE_ADDED,
                    sortOrder = JellyfinSortOrder.DESCENDING,
                    limit = 16,
                  )
                rawItems =
                  fallbackItemsResult
                    .getOrNull()
                    ?.items
                    .orEmpty()
                    .filter { isVideoMedia(it) }
              }

              val containsShows =
                rawItems.any {
                  it.isSeries ||
                    it.type == "Series" ||
                    it.type == "Episode" ||
                    it.seriesName != null
                }
              val isShows = isShowLib || containsShows

              val processedItems =
                if (isShows) {
                  resolveShowsAsSeries(server, rawItems)
                } else {
                  rawItems
                }

              if (processedItems.isNotEmpty()) {
                val title =
                  if (lib.name.startsWith("Latest", ignoreCase = true)) {
                    lib.name
                  } else {
                    "Latest ${lib.name}"
                  }
                val subtitle = if (isShows) "Newly updated series" else "Newly added to ${lib.name}"
                JellyfinHomeSection(
                  library = lib,
                  title = title,
                  subtitle = subtitle,
                  items = processedItems,
                  isShows = isShows,
                )
              } else {
                null
              }
            }
          }
        val librarySections = librarySectionsDeferred.awaitAll().filterNotNull()

        val legacyLatestMovies =
          latestRaw.filter {
            isVideoMedia(it) &&
              (it.type == "Movie" || it.collectionType?.equals("movies", ignoreCase = true) == true)
          }
        val legacyLatestShows =
          resolveShowsAsSeries(
            server,
            latestRaw.filter {
              isVideoMedia(it) &&
                (
                  it.type == "Series" ||
                    it.type == "Episode" ||
                    it.collectionType?.equals("tvshows", ignoreCase = true) == true
                )
            },
          )

        val latestMovies = librarySections.filter { !it.isShows }.flatMap { it.items }.ifEmpty { legacyLatestMovies }
        val latestShows = librarySections.filter { it.isShows }.flatMap { it.items }.ifEmpty { legacyLatestShows }

        // Top Picks For You: Combined API suggestions + top community-rated items + library sections + latest
        val rawRecommendationCandidates =
          (
            suggestionsRaw + topRatedRaw + librarySections.flatMap { it.items } +
              latestRaw
          ).filter { isVideoMedia(it) && (!it.backdropImageTag.isNullOrBlank() || !it.primaryImageTag.isNullOrBlank()) }

        val recommendations =
          resolveShowsAsSeries(server, rawRecommendationCandidates)
            .sortedWith(
              compareByDescending<JellyfinItem> { it.isSeries || it.type == "Series" }
                .thenByDescending { it.childCount ?: 0 }
                .thenByDescending { it.communityRating ?: 0.0 },
            ).distinctBy { mediaDeduplicationKey(it) }
            .take(36)

        val latestMusic =
          (musicRaw + latestRaw.filter { it.isAudio || it.type == "MusicAlbum" || it.type == "Audio" })
            .distinctBy { it.id }
            .take(16)

        // Hero Items: 15 unplayed random Movies & TV Series
        val fetchedHero =
          heroResult.getOrNull()?.items?.filter {
            !it.isPlayed &&
              isVideoMedia(it) &&
              (!it.backdropImageTag.isNullOrBlank() || !it.primaryImageTag.isNullOrBlank())
          } ?: emptyList()

        val finalHero =
          if (fetchedHero.isNotEmpty()) {
            resolveShowsAsSeries(server, fetchedHero)
              .distinctBy { mediaDeduplicationKey(it) }
              .take(15)
          } else {
            resolveShowsAsSeries(
              server,
              (librarySections.flatMap { it.items } + recommendations)
                .filter {
                  !it.isPlayed &&
                    isVideoMedia(it) &&
                    (!it.backdropImageTag.isNullOrBlank() || !it.primaryImageTag.isNullOrBlank())
                },
            ).distinctBy { mediaDeduplicationKey(it) }
              .take(15)
          }

        _uiState.update {
          it.copy(
            libraries = libs,
            librarySections = librarySections,
            criticsChoice = criticsChoice,
            popularStudios = popularStudios,
            resumeItems = resume,
            latestMovies = latestMovies,
            latestShows = latestShows,
            latestMusic = latestMusic,
            recommendations = recommendations,
            heroItems = finalHero,
            isLoading = false,
            error =
              if (libs.isEmpty() &&
                latestRaw.isEmpty() &&
                resumeRaw.isEmpty() &&
                librarySections.isEmpty()
              ) {
                libsResult.exceptionOrNull()?.message
              } else {
                null
              },
          )
        }

        buildAndPublishDynamicSections(
          server = server,
          resumeItems = resume,
          recentlyPlayedRaw = recentlyPlayedRaw,
          favoritesRaw = favoritesRaw,
          latestRaw = latestRaw,
          topRatedRaw = topRatedRaw,
          heroItems = finalHero,
        )
      }
  }

  private fun isVideoMedia(item: JellyfinItem): Boolean {
    if (item.isAudio ||
      item.type == "Folder" ||
      item.type == "MusicAlbum" ||
      item.type == "Audio" ||
      item.type == "MusicArtist" ||
      item.type == "CollectionFolder"
    ) {
      return false
    }
    if (item.type == "Book" ||
      item.type == "AudioBook" ||
      item.collectionType?.equals("books", ignoreCase = true) == true ||
      item.collectionType?.equals("audiobooks", ignoreCase = true) == true
    ) {
      return false
    }
    if (item.isFolder &&
      !item.isSeries &&
      !item.isSeason &&
      item.type != "Series" &&
      item.type != "Season"
    ) {
      return false
    }
    return true
  }

  private fun buildAndPublishDynamicSections(
    server: JellyfinServer,
    resumeItems: List<JellyfinItem>,
    recentlyPlayedRaw: List<JellyfinItem>,
    favoritesRaw: List<JellyfinItem>,
    latestRaw: List<JellyfinItem>,
    topRatedRaw: List<JellyfinItem>,
    heroItems: List<JellyfinItem>,
  ) {
    val recommendations = mutableListOf<JellyfinDynamicDescriptor>()
    val spotlights = mutableListOf<JellyfinDynamicDescriptor>()
    val curated = mutableListOf<JellyfinDynamicDescriptor>()

    renderedDynamicItemIds.clear()
    renderedDynamicItemIds.addAll(resumeItems.map { it.id })
    renderedDynamicItemIds.addAll(heroItems.map { it.id })

    // 1. "Because You Watched" - from played/resume items
    val watchedCandidates =
      (recentlyPlayedRaw + resumeItems)
        .filter { isVideoMedia(it) && !it.isFolder }
        .distinctBy { it.id }
        .take(2)

    val usedWatchedIds = mutableSetOf<String>()
    watchedCandidates.forEach { ref ->
      usedWatchedIds.add(ref.id)
      recommendations.add(
        JellyfinDynamicDescriptor(
          key = "byw_${ref.id}",
          type = JellyfinDynamicSectionType.BECAUSE_YOU_WATCHED,
          title = "Because you watched ${ref.name}",
          subtitle = "Similar movies and series in your library",
          referenceItem = ref,
        ),
      )
    }

    // 2. "Because You Liked" - from favorite items
    val favoriteCandidate =
      favoritesRaw
        .filter { isVideoMedia(it) && it.id !in usedWatchedIds }
        .randomOrNull()

    if (favoriteCandidate != null) {
      recommendations.add(
        JellyfinDynamicDescriptor(
          key = "byl_${favoriteCandidate.id}",
          type = JellyfinDynamicSectionType.BECAUSE_YOU_LIKED,
          title = "Because you liked ${favoriteCandidate.name}",
          subtitle = "More like this from your favorites",
          referenceItem = favoriteCandidate,
        ),
      )
    }

    // 3. People-Centric Rows: Actors and Directors
    val allPeopleItems = (recentlyPlayedRaw + latestRaw + topRatedRaw + resumeItems).distinctBy { it.id }
    val actorFrequency = mutableMapOf<String, Pair<JellyfinPerson, Int>>()
    val directorFrequency = mutableMapOf<String, Pair<JellyfinPerson, Int>>()

    allPeopleItems.forEach { item ->
      item.actors.forEach { actor ->
        if (actor.name.isNotBlank()) {
          val cur = actorFrequency[actor.id] ?: (actor to 0)
          actorFrequency[actor.id] = cur.first to (cur.second + 1)
        }
      }
      item.directors.forEach { director ->
        if (director.name.isNotBlank()) {
          val cur = directorFrequency[director.id] ?: (director to 0)
          directorFrequency[director.id] = cur.first to (cur.second + 1)
        }
      }
    }

    val topActors =
      actorFrequency.values
        .filter { it.second >= 2 }
        .sortedByDescending { it.second }
        .take(2)
        .map { it.first }

    val usedPersonIds = mutableSetOf<String>()
    topActors.forEach { actor ->
      usedPersonIds.add(actor.id)
      recommendations.add(
        JellyfinDynamicDescriptor(
          key = "starring_${actor.id}",
          type = JellyfinDynamicSectionType.STARRING,
          title = "Starring ${actor.name}",
          subtitle = "Explore their films and series in your library",
          person = actor,
        ),
      )
    }

    val topDirector =
      directorFrequency.values
        .filter { it.second >= 2 }
        .sortedByDescending { it.second }
        .firstOrNull()
        ?.first

    if (topDirector != null && topDirector.id !in usedPersonIds) {
      usedPersonIds.add(topDirector.id)
      recommendations.add(
        JellyfinDynamicDescriptor(
          key = "director_${topDirector.id}",
          type = JellyfinDynamicSectionType.DIRECTED_BY,
          title = "Directed by ${topDirector.name}",
          subtitle = "Masterpieces and vision from your collection",
          person = topDirector,
        ),
      )
    }

    // 4. Actor from watched movie
    val primaryWatched = watchedCandidates.firstOrNull()
    val actorFromMovie =
      primaryWatched
        ?.actors
        ?.filterNot { it.id in usedPersonIds }
        ?.take(3)
        ?.randomOrNull()

    if (actorFromMovie != null) {
      usedPersonIds.add(actorFromMovie.id)
      recommendations.add(
        JellyfinDynamicDescriptor(
          key = "actor_from_${actorFromMovie.id}_${primaryWatched.id}",
          type = JellyfinDynamicSectionType.ACTOR_FROM_WATCHED,
          title = "Starring ${actorFromMovie.name} from ${primaryWatched.name}",
          subtitle = "More featuring ${actorFromMovie.name}",
          person = actorFromMovie,
          referenceItem = primaryWatched,
        ),
      )
    }

    // 6. "Watch Again"
    if (recentlyPlayedRaw.size >= 4) {
      curated.add(
        JellyfinDynamicDescriptor(
          key = "watch_again",
          type = JellyfinDynamicSectionType.WATCH_AGAIN,
          title = "Watch Again",
          subtitle = "Rediscover your past favorites",
        ),
      )
    }

    // 7. Genre Spotlight
    val genres =
      allPeopleItems
        .flatMap { it.genres }
        .filter { it.isNotBlank() }
        .distinct()
        .shuffled()
        .take(2)

    genres.forEach { genre ->
      spotlights.add(
        JellyfinDynamicDescriptor(
          key = "genre_spotlight_${genre.lowercase()}",
          type = JellyfinDynamicSectionType.GENRE_SPOTLIGHT,
          title = "Spotlight: $genre",
          subtitle = "Top $genre picks in your library",
          genre = genre,
          isSpotlight = true,
        ),
      )
    }

    val interleaved =
      interleaveDynamicDescriptors(
        recommendations.shuffled(),
        spotlights.shuffled(),
        curated.shuffled(),
      )

    dynamicDescriptors.clear()
    dynamicDescriptors.addAll(interleaved)
    hydratedDynamicSections.clear()
    hydratingSectionKeys.clear()

    _uiState.update { it.copy(dynamicSections = interleaved.map { d -> d.toPending() }) }

    interleaved.take(2).forEach { desc ->
      hydrateDynamicSection(server, desc.key)
    }
  }

  fun onDynamicSectionVisible(key: String) {
    val server = _uiState.value.activeServer ?: return
    hydrateDynamicSection(server, key)
    val index = dynamicDescriptors.indexOfFirst { it.key == key }
    if (index >= 0 && index + 1 < dynamicDescriptors.size) {
      hydrateDynamicSection(server, dynamicDescriptors[index + 1].key)
    }
  }

  private fun hydrateDynamicSection(
    server: JellyfinServer,
    key: String,
  ) {
    if (hydratedDynamicSections.containsKey(key) || !hydratingSectionKeys.add(key)) return
    viewModelScope.launch(Dispatchers.IO) {
      val descriptor = dynamicDescriptors.firstOrNull { it.key == key }
      if (descriptor == null) {
        hydratingSectionKeys.remove(key)
        return@launch
      }

      val rawItems: List<JellyfinItem> =
        when (descriptor.type) {
          JellyfinDynamicSectionType.BECAUSE_YOU_WATCHED,
          JellyfinDynamicSectionType.BECAUSE_YOU_LIKED,
          -> {
            val refId = descriptor.referenceItem?.id.orEmpty()
            if (refId.isNotBlank()) {
              jellyfinRepository
                .getSimilarItems(server, refId, limit = 16)
                .getOrDefault(emptyList())
                .filter { isVideoMedia(it) }
            } else {
              emptyList()
            }
          }
          JellyfinDynamicSectionType.STARRING,
          JellyfinDynamicSectionType.ACTOR_FROM_WATCHED,
          -> {
            val person = descriptor.person
            if (person != null) {
              jellyfinRepository
                .getPersonMedia(
                  server,
                  personId = person.id,
                  personName = person.name,
                  limit = 16,
                  personTypes = "Actor",
                ).getOrDefault(emptyList())
                .filter { isVideoMedia(it) }
            } else {
              emptyList()
            }
          }
          JellyfinDynamicSectionType.DIRECTED_BY -> {
            val person = descriptor.person
            if (person != null) {
              jellyfinRepository
                .getPersonMedia(
                  server,
                  personId = person.id,
                  personName = person.name,
                  limit = 16,
                  personTypes = "Director",
                ).getOrDefault(emptyList())
                .filter { isVideoMedia(it) }
            } else {
              emptyList()
            }
          }
          JellyfinDynamicSectionType.CRITICS_CHOICE -> {
            jellyfinRepository
              .getItems(
                server = server,
                includeItemTypes = "Movie,Series",
                sortBy = JellyfinSortBy.RATING,
                sortOrder = JellyfinSortOrder.DESCENDING,
                limit = 16,
              ).getOrNull()
              ?.items
              .orEmpty()
              .filter { isVideoMedia(it) }
          }
          JellyfinDynamicSectionType.WATCH_AGAIN -> {
            jellyfinRepository
              .getItems(
                server = server,
                includeItemTypes = "Movie,Series",
                isPlayed = true,
                sortBy = JellyfinSortBy.DATE_PLAYED,
                sortOrder = JellyfinSortOrder.DESCENDING,
                limit = 24,
              ).getOrNull()
              ?.items
              .orEmpty()
              .filter { isVideoMedia(it) }
              .drop(3)
              .take(16)
          }
          JellyfinDynamicSectionType.GENRE_SPOTLIGHT -> {
            val genre = descriptor.genre
            if (!genre.isNullOrBlank()) {
              jellyfinRepository
                .getItems(
                  server = server,
                  includeItemTypes = "Movie,Series",
                  genres = genre,
                  sortBy = JellyfinSortBy.RATING,
                  sortOrder = JellyfinSortOrder.DESCENDING,
                  limit = 16,
                ).getOrNull()
                ?.items
                .orEmpty()
                .filter { isVideoMedia(it) }
            } else {
              emptyList()
            }
          }
          else -> emptyList()
        }

      val processed = resolveShowsAsSeries(server, rawItems)
      val deduplicated = processed.filterNot { it.id in renderedDynamicItemIds }

      if (deduplicated.size >= 2) {
        renderedDynamicItemIds.addAll(deduplicated.map { it.id })
        val loaded =
          JellyfinDynamicSection.Loaded(
            key = descriptor.key,
            title = descriptor.title,
            subtitle = descriptor.subtitle,
            type = descriptor.type,
            items = deduplicated,
            person = descriptor.person,
            referenceItem = descriptor.referenceItem,
            isSpotlight = descriptor.isSpotlight,
            isRanked = descriptor.isRanked,
          )
        hydratedDynamicSections[key] = loaded
      } else {
        dynamicDescriptors.removeAll { it.key == key }
      }

      hydratingSectionKeys.remove(key)

      val updated =
        dynamicDescriptors.map { desc ->
          hydratedDynamicSections[desc.key] ?: desc.toPending()
        }
      _uiState.update { it.copy(dynamicSections = updated) }
    }
  }

  private fun interleaveDynamicDescriptors(
    recs: List<JellyfinDynamicDescriptor>,
    spots: List<JellyfinDynamicDescriptor>,
    cur: List<JellyfinDynamicDescriptor>,
  ): List<JellyfinDynamicDescriptor> {
    val result = mutableListOf<JellyfinDynamicDescriptor>()
    val rList = recs.toMutableList()
    val sList = spots.toMutableList()
    val cList = cur.toMutableList()

    var turn = 0
    while (rList.isNotEmpty() || sList.isNotEmpty() || cList.isNotEmpty()) {
      when (turn % 3) {
        0 -> {
          if (rList.isNotEmpty()) {
            result.add(rList.removeAt(0))
          } else if (sList.isNotEmpty()) {
            result.add(sList.removeAt(0))
          } else if (cList.isNotEmpty()) {
            result.add(cList.removeAt(0))
          }
        }
        1 -> {
          if (cList.isNotEmpty()) {
            result.add(cList.removeAt(0))
          } else if (rList.isNotEmpty()) {
            result.add(rList.removeAt(0))
          } else if (sList.isNotEmpty()) {
            result.add(sList.removeAt(0))
          }
        }
        2 -> {
          if (sList.isNotEmpty()) {
            result.add(sList.removeAt(0))
          } else if (rList.isNotEmpty()) {
            result.add(rList.removeAt(0))
          } else if (cList.isNotEmpty()) {
            result.add(cList.removeAt(0))
          }
        }
      }
      turn++
    }
    return result
  }

  private fun deduplicateContinueWatching(
    items: List<JellyfinItem>,
    limit: Int = 16,
  ): List<JellyfinItem> {
    if (items.isEmpty()) return emptyList()

    val eligible =
      items.filter { item ->
        !item.isAudio &&
          !item.isSeason &&
          item.type != "Season" &&
          item.type != "Audio" &&
          item.type != "MusicAlbum" &&
          item.type != "MusicArtist" &&
          item.type != "Folder" &&
          item.type != "CollectionFolder" &&
          (!item.isFolder || item.isSeries || item.type == "Series")
      }
    if (eligible.isEmpty()) return emptyList()

    fun seriesGroupKey(item: JellyfinItem): String? {
      val isShowItem =
        item.type == "Episode" ||
          item.isSeries ||
          item.type == "Series" ||
          !item.seriesId.isNullOrBlank() ||
          !item.seriesName.isNullOrBlank()
      if (!isShowItem) return null
      val resolvedSeriesId =
        (if (item.isSeries || item.type == "Series") item.id else item.seriesId)
          ?.trim()
          ?.takeIf { it.isNotBlank() }
      if (resolvedSeriesId != null) return "series_id:$resolvedSeriesId"
      val resolvedName =
        (if (item.isSeries || item.type == "Series") item.name else (item.seriesName ?: item.name))
          .trim()
          .lowercase()
      return "series_name:$resolvedName"
    }

    fun candidatePriority(
      item: JellyfinItem,
      originalIndex: Int,
    ): Comparable<*> =
      when {
        // Prefer an in-progress Episode over any Series/Season container or finished item
        item.type == "Episode" && item.progressPercent > 0f && !item.isPlayed -> 0
        item.type == "Episode" && !item.isPlayed -> 1
        item.type == "Episode" -> 2
        else -> 3
      }.let { tier ->
        // Lower tier wins; ties keep the item Jellyfin ranked most recent (lowest originalIndex)
        tier * 10_000 + originalIndex
      }

    data class IndexedEntry(
      val firstIndex: Int,
      val bestRank: Int,
      val item: JellyfinItem,
    )

    val byGroupKey = LinkedHashMap<String, IndexedEntry>()
    eligible.forEachIndexed { index, item ->
      val key = seriesGroupKey(item) ?: "item:${item.id}"
      val rank = candidatePriority(item, index) as Int
      val existing = byGroupKey[key]
      if (existing == null) {
        byGroupKey[key] = IndexedEntry(firstIndex = index, bestRank = rank, item = item)
      } else if (rank < existing.bestRank) {
        byGroupKey[key] = existing.copy(bestRank = rank, item = item)
      }
    }

    return byGroupKey.values
      .sortedBy { it.firstIndex }
      .map { it.item }
      .take(limit)
  }

  private fun mediaDeduplicationKey(item: JellyfinItem): String {
    if (item.isSeries || item.type == "Series" || item.type == "Episode" || !item.seriesName.isNullOrBlank()) {
      val showName = (item.seriesName ?: item.name).trim().lowercase()
      return "series_$showName"
    }
    val movieName = item.name.trim().lowercase()
    return "movie_$movieName"
  }

  private suspend fun resolveShowsAsSeries(
    server: JellyfinServer,
    items: List<JellyfinItem>,
  ): List<JellyfinItem> {
    if (items.isEmpty()) return emptyList()

    val episodeItems = items.filter { it.type == "Episode" && !it.seriesId.isNullOrBlank() }
    val seriesMap =
      if (episodeItems.isNotEmpty()) {
        val distinctSeriesIds = episodeItems.mapNotNull { it.seriesId }.distinct()
        distinctSeriesIds
          .map { seriesId ->
            viewModelScope.async(Dispatchers.IO) {
              seriesId to jellyfinRepository.getItem(server, seriesId).getOrNull()
            }
          }.awaitAll()
          .toMap()
      } else {
        emptyMap()
      }

    return items
      .map { item ->
        if (item.type == "Episode") {
          val series = item.seriesId?.let { seriesMap[it] }
          series ?: item.copy(
            id = item.seriesId ?: item.id,
            name = item.seriesName ?: item.name,
            type = "Series",
            primaryImageTag = item.seriesPrimaryImageTag ?: item.primaryImageTag,
          )
        } else {
          item
        }
      }.distinctBy { mediaDeduplicationKey(it) }
  }

  private fun isSeriesLibrary(lib: JellyfinItem): Boolean {
    val col = lib.collectionType?.lowercase()?.trim() ?: ""
    val type = lib.type.lowercase().trim()
    val name = lib.name.lowercase().trim()
    return col == "tvshows" ||
      col == "series" ||
      type == "series" ||
      name.contains("show") ||
      name.contains("series") ||
      name.contains("tv") ||
      name.contains("anime") ||
      name.contains("drama")
  }

  private fun isMusicLibrary(item: JellyfinItem): Boolean {
    val col = item.collectionType?.lowercase()?.trim() ?: ""
    val type = item.type.lowercase().trim()
    val name = item.name.lowercase().trim()
    return col == "music" || type == "music" || type == "audio" || (name.contains("music") && !name.contains("video"))
  }

  private fun sortJellyfinLibraries(libs: List<JellyfinItem>): List<JellyfinItem> {
    fun libraryRank(item: JellyfinItem): Int {
      val name = item.name.lowercase().trim()
      val colType = item.collectionType?.lowercase()?.trim() ?: ""
      val type = item.type.lowercase().trim()

      val isAnime = name.contains("anime") || colType.contains("anime")
      val isMovie =
        !isAnime && (colType == "movies" || type == "movie" || name.contains("movie") || name.contains("film"))
      val isMusic =
        colType == "music" ||
          type == "audio" ||
          type == "music" ||
          name.contains("music") ||
          name.contains("song") ||
          name.contains("audio")
      val isSeries =
        !isAnime &&
          (
            colType == "tvshows" ||
              type == "series" ||
              name.contains("show") ||
              name.contains("series") ||
              name.contains("tv")
          )

      return when {
        isMovie -> 0
        isMusic -> 1
        isSeries -> 2
        isAnime -> 3
        else -> 4
      }
    }

    return libs.sortedWith(compareBy({ libraryRank(it) }, { it.name.lowercase() }))
  }

  fun setSort(
    sortBy: JellyfinSortBy,
    sortOrder: JellyfinSortOrder,
  ) {
    _uiState.update { it.copy(sortBy = sortBy, sortOrder = sortOrder) }
    val active = _uiState.value.activeServer ?: return
    val library = _uiState.value.openLibrary ?: return
    loadLibraryItems(active, library, resetPagination = true)
  }

  fun toggleUnplayedOnly() {
    val newFilter = !_uiState.value.isUnplayedOnly
    _uiState.update { it.copy(isUnplayedOnly = newFilter) }
    val active = _uiState.value.activeServer ?: return
    val library = _uiState.value.openLibrary ?: return
    loadLibraryItems(active, library, resetPagination = true)
  }

  fun navigateToItem(item: JellyfinItem) {
    val active = _uiState.value.activeServer ?: return
    val isMusic =
      item.collectionType?.equals("music", ignoreCase = true) == true ||
        item.type == "MusicAlbum" ||
        item.type == "MusicArtist"
    val types =
      when {
        item.type == "MusicAlbum" || item.type == "MusicArtist" -> "Audio"
        item.type == "CollectionFolder" -> libraryItemTypes(item.collectionType)
        item.isFolder && !item.isSeries && !item.isSeason -> libraryItemTypes(item.collectionType)
        else -> null
      }
    if (types == null) {
      openDetail(item)
    } else {
      openLibrary(
        active,
        JellyfinLibraryView(
          id = item.id,
          title = item.name,
          itemTypes = types,
          collectionType = item.collectionType,
          isMusic = isMusic,
        ),
      )
    }
  }

  private fun openLibrary(
    server: JellyfinServer,
    library: JellyfinLibraryView,
  ) {
    _uiState.update {
      it.copy(
        openLibrary = library,
        selectedLibraryId = library.id,
        selectedGenreFilter = null,
        availableGenres = emptyList(),
        searchQuery = "",
        musicActiveTab = JellyfinMusicTab.HOME,
      )
    }
    if (library.isMusic) {
      loadMusicHomeDashboard(server, library)
    } else {
      loadLibraryItems(server, library, resetPagination = true)
      viewModelScope.launch {
        jellyfinRepository.getGenres(server, library.id).onSuccess { genres ->
          if (_uiState.value.openLibrary?.id == library.id) {
            _uiState.update { it.copy(availableGenres = genres) }
          }
        }
      }
    }
  }

  fun getMusicLibraryView(): JellyfinLibraryView? {
    val musicItem = _uiState.value.libraries.firstOrNull { isMusicLibrary(it) } ?: return null
    return JellyfinLibraryView(
      id = musicItem.id,
      title = musicItem.name,
      itemTypes = "Audio",
      collectionType = musicItem.collectionType,
      isMusic = true,
    )
  }

  fun ensureMusicDataLoaded() {
    val active = _uiState.value.activeServer ?: return
    val musicLib = getMusicLibraryView() ?: return
    if (loadedMusicHomeLibraryId != musicLib.id) {
      loadMusicHomeDashboard(active, musicLib)
    }
  }

  fun setGenreFilter(genre: String?) {
    if (_uiState.value.selectedGenreFilter == genre) return
    _uiState.update { it.copy(selectedGenreFilter = genre) }
    val active = _uiState.value.activeServer ?: return
    val library = _uiState.value.openLibrary ?: return
    loadLibraryItems(active, library, resetPagination = true)
  }

  fun navigateBack(): Boolean {
    val library = _uiState.value.openLibrary
    if (library != null) {
      if (library.isMusic && _uiState.value.musicActiveTab != JellyfinMusicTab.HOME) {
        setMusicTab(JellyfinMusicTab.HOME)
        return true
      }
      _uiState.update {
        it.copy(
          openLibrary = null,
          currentItems = emptyList(),
          selectedLibraryId = null,
          selectedGenreFilter = null,
          availableGenres = emptyList(),
          searchQuery = "",
          musicActiveTab = JellyfinMusicTab.HOME,
        )
      }
      val active = _uiState.value.activeServer ?: return true
      loadHomeDashboard(active)
      return true
    }
    return false
  }

  fun loadMusicHomeDashboard(
    server: JellyfinServer,
    library: JellyfinLibraryView,
  ) {
    loadDashboardJob?.cancel()
    loadItemsJob?.cancel()
    musicLoadJob?.cancel()
    loadedMusicHomeLibraryId = null
    musicLoadJob =
      viewModelScope.launch {
        _uiState.update { it.copy(isLoading = false, isMusicLoading = true) }

        val jumpBackDeferred =
          async {
            val playedTracks =
              jellyfinRepository
                .getItems(
                  server = server,
                  parentId = library.id,
                  includeItemTypes = "Audio",
                  sortBy = JellyfinSortBy.DATE_PLAYED,
                  sortOrder = JellyfinSortOrder.DESCENDING,
                  limit = 30,
                ).getOrNull()
                ?.items
                .orEmpty()

            val addedTracks =
              jellyfinRepository
                .getItems(
                  server = server,
                  parentId = library.id,
                  includeItemTypes = "Audio",
                  sortBy = JellyfinSortBy.DATE_ADDED,
                  sortOrder = JellyfinSortOrder.DESCENDING,
                  limit = 30,
                ).getOrNull()
                ?.items
                .orEmpty()

            val randomTracks =
              jellyfinRepository
                .getItems(
                  server = server,
                  parentId = library.id,
                  includeItemTypes = "Audio",
                  sortBy = JellyfinSortBy.RANDOM,
                  limit = 30,
                ).getOrNull()
                ?.items
                .orEmpty()

            val uniquePlayed = playedTracks.distinctBy { it.id }
            val playedIds = uniquePlayed.map { it.id }.toSet()
            val uniqueOthers =
              (addedTracks + randomTracks)
                .distinctBy { it.id }
                .filter { it.id !in playedIds }

            (uniquePlayed + uniqueOthers).take(24)
          }

        val recentlyPlayedAlbumsDeferred =
          async {
            jellyfinRepository
              .getItems(
                server = server,
                parentId = library.id,
                includeItemTypes = "MusicAlbum",
                sortBy = JellyfinSortBy.DATE_ADDED,
                sortOrder = JellyfinSortOrder.DESCENDING,
                limit = 15,
              ).getOrNull()
              ?.items
              .orEmpty()
          }

        val artistsToExploreDeferred =
          async {
            val endpointArtists =
              jellyfinRepository
                .getArtists(
                  server = server,
                  parentId = library.id,
                  limit = 30,
                ).getOrNull()
                ?.items
                .orEmpty()

            val itemArtists =
              jellyfinRepository
                .getItems(
                  server = server,
                  parentId = library.id,
                  includeItemTypes = "MusicArtist,Artist,AlbumArtist",
                  sortBy = JellyfinSortBy.RANDOM,
                  limit = 30,
                ).getOrNull()
                ?.items
                .orEmpty()

            (endpointArtists + itemArtists)
              .filter { it.name.isNotBlank() }
              .distinctBy { if (it.id.isNotBlank()) it.id else it.name.lowercase().trim() }
              .shuffled()
              .take(15)
          }

        val favoritesDeferred =
          async {
            jellyfinRepository
              .getItems(
                server = server,
                parentId = null,
                includeItemTypes = "Audio",
                isFavorite = true,
                sortBy = JellyfinSortBy.NAME,
                limit = 50,
              ).getOrNull()
              ?.items
              .orEmpty()
          }

        val playlistsDeferred =
          async {
            val serverPlaylists =
              jellyfinRepository
                .getItems(
                  server = server,
                  parentId = null,
                  includeItemTypes = "Playlist",
                  sortBy = JellyfinSortBy.NAME,
                  limit = 500,
                ).getOrNull()
                ?.items
                .orEmpty()

            val favoritesVirtualPlaylist =
              JellyfinItem(
                id = "virtual_favorites_playlist",
                name = "Favorites",
                type = "Playlist",
                overview = null,
                isFolder = true,
                isFavorite = true,
                primaryImageTag = null,
                albumPrimaryImageTag = null,
              )

            listOf(favoritesVirtualPlaylist) +
              serverPlaylists.filter { !it.name.equals("Favorites", ignoreCase = true) }
          }

        val jumpBackIn = jumpBackDeferred.await()
        val recentAlbums = recentlyPlayedAlbumsDeferred.await()
        val artistsToExplore = artistsToExploreDeferred.await()
        val favorites = favoritesDeferred.await()
        val playlists = playlistsDeferred.await()

        loadedMusicHomeLibraryId = library.id
        _uiState.update {
          it.copy(
            musicFavorites = favorites,
            musicPlaylists = playlists,
            musicJumpBackIn = jumpBackIn,
            musicRecentlyPlayedAlbums = recentAlbums,
            musicArtistsToExplore = artistsToExplore,
            isMusicLoading = false,
          )
        }
      }
  }

  fun setMusicTab(tab: JellyfinMusicTab) {
    if (_uiState.value.musicActiveTab == tab) return
    _uiState.update { it.copy(musicActiveTab = tab) }
    val active = _uiState.value.activeServer ?: return
    val library = _uiState.value.openLibrary ?: getMusicLibraryView() ?: return

    if (tab == JellyfinMusicTab.HOME) {
      if (loadedMusicHomeLibraryId != library.id) loadMusicHomeDashboard(active, library)
    } else {
      loadMusicTabItems(active, library, tab)
    }
  }

  fun setMusicViewMode(mode: MusicViewMode) {
    browserPreferences.jellyfinMusicViewMode.set(mode)
    _uiState.update { it.copy(musicViewMode = mode) }
  }

  fun setMusicSortField(field: MusicSortField) {
    browserPreferences.jellyfinMusicSortField.set(field)
    _uiState.update { it.copy(musicSortField = field) }
  }

  fun setMusicSortOrder(order: MusicSortOrder) {
    browserPreferences.jellyfinMusicSortOrder.set(order)
    _uiState.update { it.copy(musicSortOrder = order) }
  }

  private fun loadMusicTabItems(
    server: JellyfinServer,
    library: JellyfinLibraryView,
    tab: JellyfinMusicTab,
  ) {
    musicLoadJob?.cancel()
    musicLoadJob =
      viewModelScope.launch {
        _uiState.update { it.copy(isLoading = true, isMusicLoading = false) }
        when (tab) {
          JellyfinMusicTab.PLAYLISTS -> {
            val serverPlaylists =
              jellyfinRepository
                .getItems(
                  server = server,
                  parentId = null,
                  includeItemTypes = "Playlist",
                  sortBy = JellyfinSortBy.NAME,
                  limit = 500,
                ).getOrNull()
                ?.items
                .orEmpty()

            val favoriteTracks =
              jellyfinRepository
                .getItems(
                  server = server,
                  parentId = null,
                  includeItemTypes = "Audio",
                  isFavorite = true,
                  sortBy = JellyfinSortBy.NAME,
                  limit = 1,
                ).getOrNull()
                ?.items
                .orEmpty()

            val favoritesVirtualPlaylist =
              JellyfinItem(
                id = "virtual_favorites_playlist",
                name = "Favorites",
                type = "Playlist",
                overview = null,
                isFolder = true,
                isFavorite = true,
                primaryImageTag = null,
                albumPrimaryImageTag = null,
              )

            val combinedPlaylists =
              listOf(favoritesVirtualPlaylist) +
                serverPlaylists.filter { !it.name.equals("Favorites", ignoreCase = true) }
            _uiState.update { it.copy(musicPlaylists = combinedPlaylists, isLoading = false) }
          }
          JellyfinMusicTab.ARTISTS -> {
            val libraryItemsArtists =
              jellyfinRepository
                .getItems(
                  server = server,
                  parentId = library.id,
                  includeItemTypes = "MusicArtist,Artist,AlbumArtist",
                  sortBy = JellyfinSortBy.NAME,
                  limit = 500,
                ).getOrNull()
                ?.items
                .orEmpty()

            val rootItemsArtists =
              jellyfinRepository
                .getItems(
                  server = server,
                  parentId = null,
                  includeItemTypes = "MusicArtist,Artist,AlbumArtist",
                  sortBy = JellyfinSortBy.NAME,
                  limit = 500,
                ).getOrNull()
                ?.items
                .orEmpty()

            val libraryArtistsEndpoint =
              jellyfinRepository
                .getArtists(
                  server = server,
                  parentId = library.id,
                  limit = 500,
                ).getOrNull()
                ?.items
                .orEmpty()

            val rootArtistsEndpoint =
              jellyfinRepository
                .getArtists(
                  server = server,
                  parentId = null,
                  limit = 500,
                ).getOrNull()
                ?.items
                .orEmpty()

            val libraryAlbumArtistsEndpoint =
              jellyfinRepository
                .getArtists(
                  server = server,
                  parentId = library.id,
                  limit = 500,
                  albumArtistsOnly = true,
                ).getOrNull()
                ?.items
                .orEmpty()

            val rootAlbumArtistsEndpoint =
              jellyfinRepository
                .getArtists(
                  server = server,
                  parentId = null,
                  limit = 500,
                  albumArtistsOnly = true,
                ).getOrNull()
                ?.items
                .orEmpty()

            val allFetched =
              libraryItemsArtists + rootItemsArtists + libraryArtistsEndpoint + rootArtistsEndpoint +
                libraryAlbumArtistsEndpoint +
                rootAlbumArtistsEndpoint

            val combinedArtists =
              allFetched
                .filter { it.name.isNotBlank() }
                .distinctBy { if (it.id.isNotBlank()) it.id else it.name.lowercase().trim() }
                .sortedBy { it.name.lowercase() }

            _uiState.update { it.copy(musicArtists = combinedArtists, isLoading = false) }
          }
          JellyfinMusicTab.ALBUMS -> {
            val result =
              jellyfinRepository
                .getItems(
                  server = server,
                  parentId = library.id,
                  includeItemTypes = "MusicAlbum",
                  sortBy = JellyfinSortBy.NAME,
                  limit = 500,
                ).getOrNull()
                ?.items
                .orEmpty()
            _uiState.update { it.copy(musicAlbums = result, isLoading = false) }
          }
          JellyfinMusicTab.TRACKS -> {
            val result =
              jellyfinRepository
                .getItems(
                  server = server,
                  parentId = library.id,
                  includeItemTypes = "Audio",
                  sortBy = JellyfinSortBy.NAME,
                  limit = 500,
                ).getOrNull()
                ?.items
                .orEmpty()
            _uiState.update { it.copy(musicTracks = result, isLoading = false) }
          }
          JellyfinMusicTab.HOME -> {
            _uiState.update { it.copy(isLoading = false) }
          }
        }
      }
  }

  /** Concrete item types to request recursively so a library lists media, not folders. */
  private fun libraryItemTypes(collectionType: String?): String =
    when (collectionType?.lowercase()) {
      "movies" -> "Movie"
      "tvshows" -> "Series"
      "music" -> "MusicAlbum"
      "musicvideos" -> "MusicVideo"
      "boxsets" -> "BoxSet"
      "homevideos", "photos" -> "Video"
      else -> "Movie,Series"
    }

  fun openStudio(studio: JellyfinItem) {
    val active = _uiState.value.activeServer ?: return
    openLibrary(
      active,
      JellyfinLibraryView(
        id = studio.id,
        title = studio.name,
        itemTypes = "Movie,Series",
        studioId = studio.id,
      ),
    )
  }

  private fun loadLibraryItems(
    server: JellyfinServer,
    library: JellyfinLibraryView,
    resetPagination: Boolean = true,
  ) {
    val startIndex = if (resetPagination) 0 else _uiState.value.startIndex
    val currentList = if (resetPagination) emptyList() else _uiState.value.currentItems

    if (resetPagination) {
      loadItemsJob?.cancel()
      musicLoadJob?.cancel()
    }

    loadItemsJob =
      viewModelScope.launch {
        if (resetPagination) {
          _uiState.update {
            it.copy(
              isLoading = true,
              currentItems = emptyList(),
              startIndex = 0,
              hasMore = false,
              error = null,
            )
          }
        } else {
          _uiState.update { it.copy(isLoadingMore = true) }
        }

        val currentState = _uiState.value
        val studioId = library.studioId
        val parentId = if (studioId != null) null else library.id

        jellyfinRepository
          .getItems(
            server = server,
            parentId = parentId,
            includeItemTypes = library.itemTypes,
            sortBy = currentState.sortBy,
            sortOrder = currentState.sortOrder,
            isPlayed = if (currentState.isUnplayedOnly) false else null,
            genres = currentState.selectedGenreFilter,
            startIndex = startIndex,
            limit = 100,
            studioIds = studioId,
          ).onSuccess { queryResult ->
            val combined = (currentList + queryResult.items).distinctBy { it.id }
            _uiState.update {
              it.copy(
                currentItems = combined,
                totalRecordCount = queryResult.totalRecordCount,
                startIndex = combined.size,
                hasMore = combined.size < queryResult.totalRecordCount,
                isLoading = false,
                isLoadingMore = false,
                error = null,
              )
            }
          }.onFailure { err ->
            _uiState.update {
              it.copy(
                isLoading = false,
                isLoadingMore = false,
                error = err.message ?: "Failed to load items",
              )
            }
          }
      }
  }

  fun loadMoreItems() {
    val state = _uiState.value
    if (state.isLoading || state.isLoadingMore || !state.hasMore) return
    val active = state.activeServer ?: return
    val library = state.openLibrary ?: return
    loadLibraryItems(active, library, resetPagination = false)
  }

  fun onSearchQueryChanged(query: String) {
    _uiState.update { it.copy(searchQuery = query) }
    performSearch(query, debounceMs = 300L)
  }

  fun setSearchCategory(category: JellyfinSearchCategory) {
    _uiState.update { it.copy(searchCategory = category) }
    if (_uiState.value.searchQuery.isNotBlank()) {
      performSearch(_uiState.value.searchQuery, debounceMs = 0L)
    }
  }

  fun performSearch(
    query: String,
    debounceMs: Long = 0L,
  ) {
    val active = _uiState.value.activeServer ?: return
    searchJob?.cancel()
    if (query.isBlank()) {
      refresh()
      return
    }
    searchJob =
      viewModelScope.launch {
        if (debounceMs > 0) {
          delay(debounceMs)
        }
        _uiState.update { it.copy(isLoading = true, error = null) }
        val library = _uiState.value.openLibrary

        val includeTypes =
          when (_uiState.value.searchCategory) {
            JellyfinSearchCategory.ALL -> null
            JellyfinSearchCategory.MOVIES -> "Movie"
            JellyfinSearchCategory.SHOWS -> "Series"
            JellyfinSearchCategory.EPISODES -> "Episode"
          }

        val result =
          jellyfinRepository.getItems(
            server = active,
            parentId = library?.id,
            searchTerm = query,
            includeItemTypes = includeTypes,
            sortBy = _uiState.value.sortBy,
            sortOrder = _uiState.value.sortOrder,
            startIndex = 0,
            limit = 100,
          )
        result
          .onSuccess { queryResult ->
            _uiState.update {
              it.copy(
                currentItems = queryResult.items.distinctBy { item -> item.id },
                totalRecordCount = queryResult.totalRecordCount,
                startIndex = queryResult.items.size,
                hasMore = queryResult.items.size < queryResult.totalRecordCount,
                isLoading = false,
                error = null,
              )
            }
          }.onFailure { err ->
            _uiState.update { it.copy(isLoading = false, error = err.message) }
          }
      }
  }

  // ============================================================================
  // Media Details & Series Season/Episode Browsing (Material 3 Expressive)
  // ============================================================================

  fun deleteItem(
    itemId: String,
    onSuccess: (() -> Unit)? = null,
  ) {
    val active = _uiState.value.activeServer ?: return
    viewModelScope.launch {
      val res = jellyfinRepository.deleteItem(active, itemId)
      res.fold(
        onSuccess = {
          _uiState.update { state ->
            state.copy(
              currentItems = state.currentItems.filter { it.id != itemId },
              detailItem = if (state.detailItem?.id == itemId) null else state.detailItem,
            )
          }
          onSuccess?.invoke()
          refresh()
        },
        onFailure = { err ->
          Log.e("JellyfinViewModel", "Failed to delete item $itemId", err)
        },
      )
    }
  }

  fun deleteItems(
    itemIds: List<String>,
    onSuccess: (() -> Unit)? = null,
  ) {
    val active = _uiState.value.activeServer ?: return
    viewModelScope.launch {
      for (id in itemIds) {
        jellyfinRepository.deleteItem(active, id)
      }
      _uiState.update { state ->
        state.copy(
          currentItems = state.currentItems.filter { it.id !in itemIds },
        )
      }
      onSuccess?.invoke()
      refresh()
    }
  }

  fun openDetailById(itemId: String) {
    val active = _uiState.value.activeServer ?: return
    viewModelScope.launch {
      val res = jellyfinRepository.getItem(active, itemId)
      res.onSuccess { item ->
        openDetail(item)
      }
    }
  }

  fun openDetail(item: JellyfinItem) {
    val active = _uiState.value.activeServer ?: return
    detailJob?.cancel()
    seasonEpisodesJob?.cancel()

    _uiState.update {
      it.copy(
        detailItem = item,
        detailSeasons = emptyList(),
        selectedDetailSeasonId = null,
        detailEpisodes = emptyList(),
        detailSimilarItems = emptyList(),
        isDetailLoading = true,
      )
    }

    detailJob =
      viewModelScope.launch {
        val freshDeferred = async { jellyfinRepository.getItem(active, item.id) }
        val similarDeferred = async { jellyfinRepository.getSimilarItems(active, item.id, limit = 12) }

        val freshResult = freshDeferred.await()
        val similarResult = similarDeferred.await()

        val fullItem = freshResult.getOrNull() ?: item
        val similar = similarResult.getOrDefault(emptyList())

        _uiState.update {
          it.copy(
            detailItem = fullItem,
            detailSimilarItems = similar,
            isDetailLoading = false,
          )
        }

        if (fullItem.isSeries) {
          val seasonsResult = jellyfinRepository.getSeasons(active, fullItem.id)
          val rawSeasons = seasonsResult.getOrDefault(emptyList())
          val seasons =
            rawSeasons.sortedWith(
              compareBy<JellyfinItem> { it.indexNumber ?: Int.MAX_VALUE }
                .thenBy { it.name },
            )
          val initialSeason = seasons.firstOrNull { !it.isPlayed } ?: seasons.firstOrNull()

          _uiState.update {
            it.copy(
              detailSeasons = seasons,
              selectedDetailSeasonId = initialSeason?.id,
            )
          }

          if (initialSeason != null) {
            selectDetailSeason(initialSeason.id)
          }
        } else if (fullItem.type == "MusicArtist" || fullItem.type == "Artist" || fullItem.type == "AlbumArtist") {
          val albumsDeferred =
            async {
              val byParent =
                jellyfinRepository
                  .getItems(
                    server = active,
                    parentId = fullItem.id,
                    includeItemTypes = "MusicAlbum",
                    sortBy = JellyfinSortBy.NAME,
                    limit = 100,
                  ).getOrNull()
                  ?.items
                  .orEmpty()

              val byArtistId =
                jellyfinRepository
                  .getItems(
                    server = active,
                    artistIds = fullItem.id,
                    includeItemTypes = "MusicAlbum",
                    sortBy = JellyfinSortBy.NAME,
                    limit = 100,
                  ).getOrNull()
                  ?.items
                  .orEmpty()

              val allAlbums =
                jellyfinRepository
                  .getItems(
                    server = active,
                    includeItemTypes = "MusicAlbum",
                    sortBy = JellyfinSortBy.NAME,
                    limit = 300,
                  ).getOrNull()
                  ?.items
                  .orEmpty()

              val byName =
                allAlbums.filter { a ->
                  a.seriesName?.equals(fullItem.name, ignoreCase = true) == true
                }

              (byParent + byArtistId + byName)
                .filter { it.name.isNotBlank() }
                .distinctBy { it.id }
            }
          val tracksDeferred =
            async {
              val byParentTracks =
                jellyfinRepository
                  .getItems(
                    server = active,
                    parentId = fullItem.id,
                    includeItemTypes = "Audio",
                    sortBy = JellyfinSortBy.NAME,
                    limit = 200,
                  ).getOrNull()
                  ?.items
                  .orEmpty()

              val byArtistIdTracks =
                jellyfinRepository
                  .getItems(
                    server = active,
                    artistIds = fullItem.id,
                    includeItemTypes = "Audio",
                    sortBy = JellyfinSortBy.NAME,
                    limit = 200,
                  ).getOrNull()
                  ?.items
                  .orEmpty()

              (byParentTracks + byArtistIdTracks)
                .filter { it.name.isNotBlank() }
                .distinctBy { it.id }
            }

          val albums = albumsDeferred.await()
          val tracks = tracksDeferred.await()

          _uiState.update {
            it.copy(
              detailSeasons = albums,
              detailEpisodes = tracks,
            )
          }
        } else if (fullItem.type == "MusicAlbum" || fullItem.type == "Playlist") {
          val tracks =
            if (fullItem.id == "virtual_favorites_playlist" || fullItem.id == "favorites") {
              jellyfinRepository
                .getItems(
                  server = active,
                  parentId = null,
                  includeItemTypes = "Audio",
                  isFavorite = true,
                  sortBy = JellyfinSortBy.NAME,
                  limit = 500,
                ).getOrNull()
                ?.items
                .orEmpty()
            } else {
              jellyfinRepository
                .getItems(
                  server = active,
                  parentId = fullItem.id,
                  includeItemTypes = if (fullItem.type == "MusicAlbum") "Audio" else null,
                  limit = 200,
                ).getOrNull()
                ?.items
                .orEmpty()
                .ifEmpty {
                  jellyfinRepository
                    .getItems(
                      server = active,
                      parentId = fullItem.id,
                      limit = 200,
                    ).getOrNull()
                    ?.items
                    .orEmpty()
                }
            }

          _uiState.update {
            it.copy(
              detailEpisodes = tracks,
            )
          }
        }
      }
  }

  fun selectDetailSeason(seasonId: String) {
    val active = _uiState.value.activeServer ?: return
    val series = _uiState.value.detailItem ?: return
    seasonEpisodesJob?.cancel()

    _uiState.update {
      it.copy(
        selectedDetailSeasonId = seasonId,
        isDetailEpisodesLoading = true,
      )
    }

    seasonEpisodesJob =
      viewModelScope.launch {
        val result = jellyfinRepository.getEpisodes(active, series.id, seasonId)
        val episodes =
          offlineSyncManager.applyLocalStateOverlays(
            active.id,
            result.getOrDefault(emptyList()),
          )
        _uiState.update {
          it.copy(
            detailEpisodes = episodes,
            isDetailEpisodesLoading = false,
          )
        }
      }
  }

  fun closeDetail() {
    detailJob?.cancel()
    seasonEpisodesJob?.cancel()
    _uiState.update {
      it.copy(
        detailItem = null,
        detailSeasons = emptyList(),
        selectedDetailSeasonId = null,
        detailEpisodes = emptyList(),
        detailSimilarItems = emptyList(),
        isDetailLoading = false,
        isDetailEpisodesLoading = false,
      )
    }
  }

  fun openPerson(person: JellyfinPerson) {
    val active = _uiState.value.activeServer ?: return
    personJob?.cancel()
    _uiState.update {
      it.copy(
        personDetail = person,
        personOverview = null,
        personMedia = emptyList(),
        isPersonLoading = true,
      )
    }

    personJob =
      viewModelScope.launch {
        val bioDeferred = async { jellyfinRepository.getPerson(active, person.name) }
        val mediaDeferred =
          async { jellyfinRepository.getPersonMedia(active, personId = person.id, personName = person.name) }

        val bioResult = bioDeferred.await()
        val mediaResult = mediaDeferred.await()

        val bioItem = bioResult.getOrNull()
        val media = mediaResult.getOrDefault(emptyList()).distinctBy { it.id }

        _uiState.update {
          it.copy(
            personDetail =
              if (bioItem != null &&
                !bioItem.primaryImageTag.isNullOrBlank() &&
                person.primaryImageTag.isNullOrBlank()
              ) {
                person.copy(primaryImageTag = bioItem.primaryImageTag)
              } else {
                person
              },
            personOverview = bioItem?.overview?.takeIf { ov -> ov.isNotBlank() },
            personMedia = media,
            isPersonLoading = false,
          )
        }
      }
  }

  fun closePerson() {
    personJob?.cancel()
    _uiState.update {
      it.copy(
        personDetail = null,
        personOverview = null,
        personMedia = emptyList(),
        isPersonLoading = false,
      )
    }
  }

  // ── Downloads ─────────────────────────────────────────────────────────────

  /** Engine download list, exposed for per-item badges and indicators. */
  val downloads get() = downloadManager.downloads

  /** Live snapshot of the currently transferring item (progress and speed). */
  val activeSnapshot get() = downloadManager.activeSnapshot

  fun cancelDownload(itemId: String) {
    viewModelScope.launch(Dispatchers.IO) {
      val dl = downloadManager.downloads.value.firstOrNull { it.entity.jellyfinItemId == itemId && it.isActive }
      if (dl != null) {
        downloadManager.remove(dl, deleteFile = true)
      }
    }
  }

  fun downloadItem(item: JellyfinItem) {
    val server = _uiState.value.activeServer ?: return
    viewModelScope.launch(Dispatchers.IO) {
      val queued = enqueueJellyfinDownload(server, item)
      showDownloadToast(
        if (queued) {
          getApplication<Application>().getString(app.gyrolet.mpvrx.R.string.downloads_started)
        } else {
          getApplication<Application>().getString(app.gyrolet.mpvrx.R.string.downloads_already_downloaded)
        },
      )
    }
  }

  /** Downloads every episode of the currently selected detail season. */
  fun downloadSelectedSeason() {
    val server = _uiState.value.activeServer ?: return
    val episodes = _uiState.value.detailEpisodes.filter { it.type == "Episode" }
    if (episodes.isEmpty()) return
    viewModelScope.launch(Dispatchers.IO) {
      var queued = 0
      episodes.forEach { episode ->
        if (enqueueJellyfinDownload(server, episode)) queued++
      }
      showDownloadToast(
        getApplication<Application>().getString(app.gyrolet.mpvrx.R.string.downloads_episodes_queued, queued),
      )
    }
  }

  /** Downloads every episode of every season of the detail series. */
  fun downloadWholeSeries() {
    val server = _uiState.value.activeServer ?: return
    val series = _uiState.value.detailItem?.takeIf { it.isSeries } ?: return
    val seasons = _uiState.value.detailSeasons
    if (seasons.isEmpty()) return
    viewModelScope.launch(Dispatchers.IO) {
      var queued = 0
      seasons.forEach { season ->
        val episodes =
          jellyfinRepository
            .getEpisodes(server, series.id, season.id)
            .getOrDefault(emptyList())
            .filter { it.type == "Episode" }
        episodes.forEach { episode ->
          if (enqueueJellyfinDownload(server, episode)) queued++
        }
      }
      showDownloadToast(
        getApplication<Application>().getString(app.gyrolet.mpvrx.R.string.downloads_episodes_queued, queued),
      )
    }
  }

  /**
   * Resolves the direct stream URL plus external subtitle tracks and queues them.
   * Subtitles are saved as sidecars with the video's basename so local playback
   * (and the player's sibling-subtitle autoload) picks them up automatically.
   */
  private suspend fun enqueueJellyfinDownload(
    server: JellyfinServer,
    item: JellyfinItem,
  ): Boolean {
    if (downloadManager.entryForJellyfinItem(item.id) != null) return false

    val streamUrl = jellyfinRepository.getStreamUrl(server, item)
    if (streamUrl.isBlank()) return false
    val subtitleTracks =
      jellyfinRepository
        .getSubtitleTracks(server = server, itemId = item.id)
        .getOrDefault(emptyList())

    val extension =
      item.container
        ?.substringBefore(',')
        ?.trim()
        ?.lowercase()
        ?.takeIf { it.isNotBlank() && it.length <= 5 }
        ?: "mkv"

    val locations = downloadManager.locations
    val isEpisode = item.type == "Episode"
    val directory: java.io.File
    val fileName: String
    val displayTitle: String
    if (isEpisode) {
      val seriesName = item.seriesName ?: item.name
      val episodeCode = "S%02dE%02d".format(item.parentIndexNumber ?: 1, item.indexNumber ?: 0)
      directory = locations.jellyfinSeasonDir(seriesName, item.parentIndexNumber)
      fileName = "${DownloadLocations.sanitizeName("$episodeCode - ${item.name}")}.$extension"
      displayTitle = "$seriesName $episodeCode - ${item.name}"
    } else {
      val titleWithYear = item.name + (item.productionYear?.let { " ($it)" } ?: "")
      directory = locations.jellyfinMovieDir(titleWithYear)
      fileName = "${DownloadLocations.sanitizeName(titleWithYear)}.$extension"
      displayTitle = titleWithYear
    }

    val meta =
      DownloadMetadata(
        source = DownloadSources.JELLYFIN,
        title = displayTitle,
        posterUrl = jellyfinRepository.getImageUrl(server, item),
        sourceUrl = streamUrl,
        jellyfinServerId = server.id.toString(),
        jellyfinItemId = item.id,
        jellyfinSeriesName = item.seriesName,
        seasonNumber = item.parentIndexNumber,
        episodeNumber = item.indexNumber,
        isAudio = item.isAudio,
      )

    downloadManager.enqueueVideo(
      url = streamUrl,
      directory = directory,
      fileName = fileName,
      meta = meta,
      // Belt and braces for reverse proxies that strip query-string auth.
      headers = mapOf("X-Emby-Token" to server.accessToken),
      subtitles = subtitleTracks,
    )
    return true
  }

  /** Plays a completed local copy with its sidecar subtitles; true when handled. */
  private fun playLocalCopyIfAvailable(
    context: Context,
    item: JellyfinItem,
    title: String,
    posterUrl: String?,
    backdropUrl: String?,
  ): Boolean {
    val download = downloadManager.playableForJellyfinItem(item.id) ?: return false
    MediaUtils.playFile(
      source = download.file.absolutePath,
      context = context,
      launchSource = "jellyfin_download",
      title = title,
      subtitles = downloadManager.sidecarSubtitles(download).map { Uri.fromFile(it) },
      posterUrl = posterUrl,
      backdropUrl = backdropUrl,
      isAudio = item.isAudio,
    )
    return true
  }

  private suspend fun showDownloadToast(message: String) {
    withContext(Dispatchers.Main) {
      app.gyrolet.mpvrx.ui.components.AppToast
        .makeText(getApplication(), message, app.gyrolet.mpvrx.ui.components.AppToast.LENGTH_SHORT)
        .show()
    }
  }

  fun toggleItemFavorite(item: JellyfinItem) {
    val server = _uiState.value.activeServer ?: return
    val newFavoriteState = !item.isFavorite

    // Optimistic UI update
    fun updateItemInList(list: List<JellyfinItem>): List<JellyfinItem> =
      list.map { if (it.id == item.id) it.copy(isFavorite = newFavoriteState) else it }

    _uiState.update { state ->
      state.copy(
        heroItems = updateItemInList(state.heroItems),
        resumeItems = updateItemInList(state.resumeItems),
        latestMovies = updateItemInList(state.latestMovies),
        latestShows = updateItemInList(state.latestShows),
        librarySections = state.librarySections.map { it.copy(items = updateItemInList(it.items)) },
        recommendations = updateItemInList(state.recommendations),
        currentItems = updateItemInList(state.currentItems),
        detailItem =
          if (state.detailItem?.id ==
            item.id
          ) {
            state.detailItem.copy(isFavorite = newFavoriteState)
          } else {
            state.detailItem
          },
      )
    }

    viewModelScope.launch {
      jellyfinRepository.toggleFavorite(server, item, newFavoriteState)
    }
  }

  // ============================================================================
  // Server Management & Playback
  // ============================================================================

  fun addServer(
    serverUrl: String,
    serverName: String,
    authMode: JellyfinAuthMode,
    username: String = "",
    password: String = "",
    token: String = "",
    existingServerId: Long? = null,
    onSuccess: () -> Unit,
  ) {
    viewModelScope.launch {
      _uiState.update { it.copy(isAuthenticating = true, authError = null) }

      try {
        val serverToSave =
          if (authMode == JellyfinAuthMode.CREDENTIALS) {
            val authResult =
              jellyfinRepository.authenticate(serverUrl, username, password).getOrThrow()

            if (subtitlesPreferences.preferredLanguages.get().isBlank() &&
              !authResult.subtitleLanguage.isNullOrBlank()
            ) {
              subtitlesPreferences.preferredLanguages.set(authResult.subtitleLanguage)
            }
            if (audioPreferences.preferredLanguages.get().isBlank() && !authResult.audioLanguage.isNullOrBlank()) {
              audioPreferences.preferredLanguages.set(authResult.audioLanguage)
            }

            val effectiveUrl = authResult.normalizedServerUrl.ifBlank { JellyfinClient.normalizeUrl(serverUrl) }

            JellyfinServer(
              id = existingServerId ?: 0,
              name = serverName.ifBlank { "Jellyfin (${authResult.username})" },
              serverUrl = effectiveUrl,
              userId = authResult.userId,
              username = authResult.username,
              accessToken = authResult.accessToken,
              lastConnected = System.currentTimeMillis(),
            )
          } else {
            val user = jellyfinRepository.validateToken(serverUrl, token).getOrThrow()

            if (subtitlesPreferences.preferredLanguages.get().isBlank() && !user.subtitleLanguage.isNullOrBlank()) {
              subtitlesPreferences.preferredLanguages.set(user.subtitleLanguage)
            }
            if (audioPreferences.preferredLanguages.get().isBlank() && !user.audioLanguage.isNullOrBlank()) {
              audioPreferences.preferredLanguages.set(user.audioLanguage)
            }

            val effectiveUrl = user.normalizedServerUrl.ifBlank { JellyfinClient.normalizeUrl(serverUrl) }

            JellyfinServer(
              id = existingServerId ?: 0,
              name = serverName.ifBlank { "Jellyfin (${user.name})" },
              serverUrl = effectiveUrl,
              userId = user.id,
              username = user.name,
              accessToken = token.trim(),
              lastConnected = System.currentTimeMillis(),
            )
          }

        val savedServer =
          if (existingServerId != null && existingServerId > 0) {
            jellyfinRepository.updateServer(serverToSave)
            serverToSave
          } else {
            val id = jellyfinRepository.saveServer(serverToSave)
            serverToSave.copy(id = id)
          }
        _uiState.update {
          it.copy(
            isAuthenticating = false,
            authError = null,
            activeServer = savedServer,
          )
        }
        loadHomeDashboard(savedServer)
        if (!appearancePreferences.showJellyfinTab.get()) {
          appearancePreferences.showJellyfinTab.set(true)
        }
        onSuccess()
      } catch (e: Exception) {
        _uiState.update {
          it.copy(
            isAuthenticating = false,
            authError = e.localizedMessage ?: "Failed to connect to Jellyfin server",
          )
        }
      }
    }
  }

  fun deleteServer(server: JellyfinServer) {
    viewModelScope.launch {
      jellyfinRepository.deleteServer(server)
      val remaining = jellyfinRepository.allServers.firstOrNull() ?: emptyList()
      val newActive = remaining.firstOrNull { it.id != server.id }
      _uiState.update {
        it.copy(
          activeServer = newActive,
          openLibrary = null,
          currentItems = emptyList(),
          libraries = emptyList(),
          resumeItems = emptyList(),
          heroItems = emptyList(),
          latestMovies = emptyList(),
          latestShows = emptyList(),
          librarySections = emptyList(),
        )
      }
      if (newActive != null) {
        loadHomeDashboard(newActive)
      }
    }
  }

  fun playItem(
    context: Context,
    item: JellyfinItem,
    startFromBeginning: Boolean = false,
  ) {
    val server = _uiState.value.activeServer ?: return
    viewModelScope.launch(Dispatchers.IO) {
      val targetItem =
        if (item.type == "MusicAlbum" ||
          item.type == "MusicArtist" ||
          (item.isFolder && item.collectionType == "music")
        ) {
          val tracksResult =
            jellyfinRepository
              .getItems(
                server = server,
                parentId = item.id,
                includeItemTypes = "Audio",
              ).getOrNull()
          tracksResult?.items?.firstOrNull() ?: item
        } else if (item.isSeries) {
          val unplayedEpisode =
            jellyfinRepository
              .getItems(
                server = server,
                parentId = item.id,
                includeItemTypes = "Episode",
                sortBy = JellyfinSortBy.NAME,
                isPlayed = false,
                limit = 1,
              ).getOrNull()
              ?.items
              ?.firstOrNull()

          unplayedEpisode ?: jellyfinRepository
            .getItems(
              server = server,
              parentId = item.id,
              includeItemTypes = "Episode",
              limit = 1,
            ).getOrNull()
            ?.items
            ?.firstOrNull() ?: item
        } else {
          item
        }

      val isAudio =
        targetItem.isAudio ||
          targetItem.type == "Audio" ||
          targetItem.type == "Song" ||
          item.type == "MusicAlbum" ||
          item.type == "MusicArtist" ||
          item.collectionType == "music"
      val streamUrl = jellyfinRepository.getStreamUrl(server, targetItem)
      val mediaIdentifier = PlaybackIdentity.forUri(streamUrl)
      val posterUrl = jellyfinRepository.getImageUrl(server, targetItem)
      val backdropUrl = jellyfinRepository.getBackdropUrl(server, targetItem)

      val itemTitle =
        when {
          targetItem.seriesName != null && targetItem.indexNumber != null -> {
            val season = targetItem.parentIndexNumber ?: 1
            "${targetItem.seriesName} S${season}E${targetItem.indexNumber} - ${targetItem.name}"
          }

          else -> targetItem.name
        }

      // Offline-first: a completed download plays locally with its sidecar subtitles.
      if (!isAudio) {
        val localDownload = downloadManager.playableForJellyfinItem(targetItem.id)
        if (localDownload != null) {
          if (startFromBeginning) {
            val _ =
              runCatching {
                playbackStateRepository.deleteByTitle(PlaybackIdentity.forUri(localDownload.file.absolutePath))
                playbackStateRepository.deleteByTitle(
                  PlaybackIdentity.forUri(Uri.fromFile(localDownload.file).toString()),
                )
              }
          }
          withContext(Dispatchers.Main) {
            playLocalCopyIfAvailable(
              context = context,
              item = targetItem,
              title = itemTitle,
              posterUrl = posterUrl,
              backdropUrl = backdropUrl,
            )
          }
          return@launch
        }
      }

      if (startFromBeginning) {
        val _ =
          runCatching {
            playbackStateRepository.deleteByTitle(mediaIdentifier)
            playbackStateRepository.deleteByTitle(streamUrl)
          }
      }

      val freshItemDeferred =
        async {
          if (!startFromBeginning) {
            jellyfinRepository.getItem(server, targetItem.id).getOrNull()
          } else {
            null
          }
        }

      val subsDeferred =
        async {
          if (!isAudio) {
            jellyfinRepository
              .getSubtitleTracks(server = server, itemId = targetItem.id)
              .getOrDefault(emptyList())
          } else {
            emptyList()
          }
        }

      val freshItem = freshItemDeferred.await() ?: targetItem
      val effectivePositionTicks =
        if (!startFromBeginning) {
          freshItem.playbackPositionTicks ?: targetItem.playbackPositionTicks ?: 0L
        } else {
          0L
        }
      val positionSeconds = (effectivePositionTicks / JellyfinClient.TICKS_PER_SECOND).toInt()

      if (positionSeconds > 0 && !isAudio) {
        val durationSec = (freshItem.runTimeTicks ?: targetItem.runTimeTicks ?: 0L) / JellyfinClient.TICKS_PER_SECOND
        val _ =
          runCatching {
            val existing = playbackStateRepository.getVideoDataByTitle(mediaIdentifier)
            val stateToSave =
              existing?.copy(
                lastPosition = positionSeconds,
                timeRemaining = (durationSec - positionSeconds).toInt().coerceAtLeast(0),
              ) ?: PlaybackStateEntity(
                mediaTitle = mediaIdentifier,
                lastPosition = positionSeconds,
                playbackSpeed = 1.0,
                videoZoom = 0f,
                sid = -1,
                secondarySid = -1,
                subDelay = 0,
                subSpeed = 1.0,
                aid = -1,
                audioDelay = 0,
                timeRemaining = (durationSec - positionSeconds).toInt().coerceAtLeast(0),
              )
            playbackStateRepository.upsert(stateToSave)
          }
      }

      // Fire scrobble start non-blocking in background
      launch {
        jellyfinRepository.reportPlaybackStart(
          serverUrl = server.serverUrl,
          token = server.accessToken,
          itemId = targetItem.id,
          positionTicks = effectivePositionTicks,
        )
      }

      val externalSubs = subsDeferred.await()

      var playlistArtists: List<String> = emptyList()
      var playlistDurations: List<Int> = emptyList()
      val playlistData =
        if (isAudio) {
          val audioSource =
            if (item.id == "virtual_favorites_playlist" || item.id == "favorites") {
              jellyfinRepository
                .getItems(
                  server = server,
                  parentId = null,
                  includeItemTypes = "Audio",
                  isFavorite = true,
                  sortBy = JellyfinSortBy.NAME,
                  limit = 500,
                ).getOrNull()
                ?.items
                .orEmpty()
            } else if (item.type == "MusicAlbum" ||
              item.type == "MusicArtist" ||
              (item.isFolder && item.collectionType == "music") ||
              item.type == "Playlist"
            ) {
              jellyfinRepository
                .getItems(
                  server = server,
                  parentId = item.id,
                  includeItemTypes = "Audio",
                ).getOrNull()
                ?.items
                .orEmpty()
                .ifEmpty {
                  jellyfinRepository
                    .getItems(server = server, parentId = item.id)
                    .getOrNull()
                    ?.items
                    .orEmpty()
                }
            } else {
              val potentialSources =
                listOf(
                  _uiState.value.detailEpisodes,
                  _uiState.value.musicTracks,
                  _uiState.value.musicJumpBackIn,
                  _uiState.value.musicFavorites,
                  _uiState.value.latestMusic,
                  _uiState.value.currentItems,
                )
              val matchedList =
                potentialSources
                  .firstOrNull { list ->
                    list.any { it.id == targetItem.id }
                  }?.filter { it.isAudio || it.type == "Audio" || it.type == "Song" }

              if (!matchedList.isNullOrEmpty() && matchedList.any { it.id == targetItem.id }) {
                matchedList
              } else {
                listOf(targetItem)
              }
            }

          if (audioSource.isNotEmpty()) {
            val uris = ArrayList<Uri>(audioSource.size)
            val titles = ArrayList<String>(audioSource.size)
            val artworks = ArrayList<String>(audioSource.size)
            playlistArtists = audioSource.map { track -> track.seriesName ?: targetItem.seriesName ?: "" }
            playlistDurations = audioSource.map { it.durationSeconds.toInt() }
            var targetIdx = 0
            audioSource.forEachIndexed { idx, track ->
              if (track.id == targetItem.id) targetIdx = idx
              val tUrl = jellyfinRepository.getStreamUrl(server, track)
              val aUrl = jellyfinRepository.getImageUrl(server, track)
              uris.add(Uri.parse(tUrl))
              titles.add(track.name)
              artworks.add(aUrl)
            }
            Triple(uris, titles, targetIdx) to artworks
          } else {
            Triple(emptyList<Uri>(), emptyList<String>(), 0) to emptyList<String>()
          }
        } else if (targetItem.type == "Episode") {
          val episodesSource =
            _uiState.value.detailEpisodes.ifEmpty {
              _uiState.value.currentItems.filter { it.type == "Episode" }
            }

          if (episodesSource.size > 1) {
            val uris = ArrayList<Uri>(episodesSource.size)
            val titles = ArrayList<String>(episodesSource.size)
            playlistDurations = episodesSource.map { it.durationSeconds.toInt() }
            var targetIdx = 0
            episodesSource.forEachIndexed { index, ep ->
              if (ep.id == targetItem.id) targetIdx = index
              uris.add(Uri.parse(jellyfinRepository.getStreamUrl(server, ep)))
              titles.add(
                when {
                  ep.seriesName != null && ep.indexNumber != null ->
                    "${ep.seriesName} S${ep.parentIndexNumber ?: 1}E${ep.indexNumber} - ${ep.name}"
                  else -> ep.name
                },
              )
            }
            Triple(uris, titles, targetIdx) to emptyList<String>()
          } else {
            Triple(emptyList<Uri>(), emptyList<String>(), 0) to emptyList<String>()
          }
        } else {
          Triple(emptyList<Uri>(), emptyList<String>(), 0) to emptyList<String>()
        }

      val (playlistUris, playlistTitles, playlistIndex) = playlistData.first
      val playlistArtworkUrls = playlistData.second

      if (playlistDurations.isEmpty()) {
        playlistDurations = listOf(targetItem.durationSeconds.toInt())
      }

      val headers =
        mapOf(
          "X-Emby-Token" to server.accessToken,
          "X-Emby-Authorization" to JellyfinClient.authHeader(server.accessToken),
        )

      withContext(Dispatchers.Main) {
        MediaUtils.playFile(
          source = streamUrl,
          context = context,
          launchSource = if (isAudio) "jellyfin_music" else "jellyfin_stream",
          title = itemTitle,
          headers = headers,
          mediaDescription = targetItem.overview,
          posterUrl = posterUrl,
          backdropUrl = backdropUrl,
          subtitleTracks = externalSubs,
          playlist = playlistUris,
          playlistIndex = playlistIndex,
          playlistTitles = playlistTitles,
          playlistArtists = playlistArtists,
          playlistArtworkUrls = playlistArtworkUrls,
          isAudio = isAudio,
          playlistDurationsSeconds = playlistDurations,
        )
      }
    }
  }

  fun playSelected(
    context: Context,
    items: List<JellyfinItem>,
  ) {
    val server = _uiState.value.activeServer ?: return
    val videoPlayable = items.filter { it.isVideo }
    val audioPlayable = items.filter { it.isAudio || it.type == "Audio" || it.type == "Song" }
    val isAudio = videoPlayable.isEmpty() && audioPlayable.isNotEmpty()
    val playable = if (isAudio) audioPlayable else videoPlayable
    if (playable.isEmpty()) return

    val firstItem = playable.first()
    val streamUrl = jellyfinRepository.getStreamUrl(server, firstItem)
    val mediaIdentifier = PlaybackIdentity.forUri(streamUrl)
    val posterUrl = jellyfinRepository.getImageUrl(server, firstItem)
    val backdropUrl = jellyfinRepository.getBackdropUrl(server, firstItem)

    val itemTitle =
      when {
        firstItem.seriesName != null && firstItem.indexNumber != null ->
          "${firstItem.seriesName} S${firstItem.parentIndexNumber ?: 1}E${firstItem.indexNumber} - ${firstItem.name}"
        else -> firstItem.name
      }

    val playlistUris = ArrayList<Uri>(playable.size)
    val playlistTitles = ArrayList<String>(playable.size)
    playable.forEach { item ->
      playlistUris.add(Uri.parse(jellyfinRepository.getStreamUrl(server, item)))
      playlistTitles.add(
        when {
          item.seriesName != null && item.indexNumber != null ->
            "${item.seriesName} S${item.parentIndexNumber ?: 1}E${item.indexNumber} - ${item.name}"
          else -> item.name
        },
      )
    }

    val headers =
      mapOf(
        "X-Emby-Token" to server.accessToken,
        "X-Emby-Authorization" to JellyfinClient.authHeader(server.accessToken),
      )

    viewModelScope.launch(Dispatchers.IO) {
      val freshItem = jellyfinRepository.getItem(server, firstItem.id).getOrNull() ?: firstItem
      val effectivePositionTicks = freshItem.playbackPositionTicks ?: firstItem.playbackPositionTicks ?: 0L
      val positionSeconds = (effectivePositionTicks / JellyfinClient.TICKS_PER_SECOND).toInt()

      if (positionSeconds > 0 && !isAudio) {
        val durationSec = (freshItem.runTimeTicks ?: firstItem.runTimeTicks ?: 0L) / JellyfinClient.TICKS_PER_SECOND
        val _ =
          runCatching {
            val existing = playbackStateRepository.getVideoDataByTitle(mediaIdentifier)
            val stateToSave =
              existing?.copy(
                lastPosition = positionSeconds,
                timeRemaining = (durationSec - positionSeconds).toInt().coerceAtLeast(0),
              ) ?: PlaybackStateEntity(
                mediaTitle = mediaIdentifier,
                lastPosition = positionSeconds,
                playbackSpeed = 1.0,
                videoZoom = 0f,
                sid = -1,
                secondarySid = -1,
                subDelay = 0,
                subSpeed = 1.0,
                aid = -1,
                audioDelay = 0,
                timeRemaining = (durationSec - positionSeconds).toInt().coerceAtLeast(0),
              )
            playbackStateRepository.upsert(stateToSave)
          }
      }

      launch {
        jellyfinRepository.reportPlaybackStart(
          serverUrl = server.serverUrl,
          token = server.accessToken,
          itemId = firstItem.id,
          positionTicks = effectivePositionTicks,
        )
      }

      val playlistArtworks = if (isAudio) playable.map { jellyfinRepository.getImageUrl(server, it) } else emptyList()
      withContext(Dispatchers.Main) {
        MediaUtils.playFile(
          source = streamUrl,
          context = context,
          launchSource = if (isAudio) "jellyfin_music" else "jellyfin_stream",
          title = itemTitle,
          headers = headers,
          mediaDescription = firstItem.overview,
          posterUrl = posterUrl,
          backdropUrl = backdropUrl,
          playlist = playlistUris,
          playlistIndex = 0,
          playlistTitles = playlistTitles,
          playlistArtists = if (isAudio) playable.map { it.seriesName.orEmpty() } else emptyList(),
          playlistArtworkUrls = playlistArtworks,
          isAudio = isAudio,
          playlistDurationsSeconds = playable.map { it.durationSeconds.toInt() },
        )
      }
    }
  }

  fun togglePlayed(item: JellyfinItem) {
    val server = _uiState.value.activeServer ?: return
    viewModelScope.launch {
      val targetPlayed = !item.isPlayed
      val result =
        if (targetPlayed) {
          jellyfinRepository.markPlayed(server, item)
        } else {
          jellyfinRepository.markUnplayed(server, item)
        }
      result.onSuccess {
        _uiState.update { state ->
          fun updateList(list: List<JellyfinItem>) =
            list.map {
              if (it.id == item.id) {
                it.copy(
                  isPlayed = targetPlayed,
                  playbackPositionTicks = if (targetPlayed) 0L else it.playbackPositionTicks,
                )
              } else {
                it
              }
            }
          state.copy(
            currentItems = updateList(state.currentItems),
            resumeItems = updateList(state.resumeItems),
            heroItems = updateList(state.heroItems),
            latestMovies = updateList(state.latestMovies),
            latestShows = updateList(state.latestShows),
            librarySections = state.librarySections.map { it.copy(items = updateList(it.items)) },
            detailItem =
              if (state.detailItem?.id ==
                item.id
              ) {
                state.detailItem.copy(isPlayed = targetPlayed)
              } else {
                state.detailItem
              },
          )
        }
      }
    }
  }

  fun markSelectedPlayed(
    items: List<JellyfinItem>,
    played: Boolean,
  ) {
    val server = _uiState.value.activeServer ?: return
    viewModelScope.launch {
      val ids = items.map { it.id }.toSet()
      items.forEach { item ->
        launch {
          if (played) {
            jellyfinRepository.markPlayed(server, item)
          } else {
            jellyfinRepository.markUnplayed(server, item)
          }
        }
      }
      _uiState.update { state ->
        fun updateList(list: List<JellyfinItem>) =
          list.map {
            if (it.id in ids) {
              it.copy(
                isPlayed = played,
                playbackPositionTicks = if (played) 0L else it.playbackPositionTicks,
              )
            } else {
              it
            }
          }
        state.copy(
          currentItems = updateList(state.currentItems),
          resumeItems = updateList(state.resumeItems),
          heroItems = updateList(state.heroItems),
          latestMovies = updateList(state.latestMovies),
          latestShows = updateList(state.latestShows),
          librarySections = state.librarySections.map { it.copy(items = updateList(it.items)) },
        )
      }
    }
  }

  fun playRandom(context: Context) {
    val items =
      (
        _uiState.value.currentItems.ifEmpty {
          val fromSections = _uiState.value.librarySections.flatMap { it.items }
          if (fromSections.isNotEmpty()) fromSections else _uiState.value.latestMovies + _uiState.value.latestShows
        }
      ).filter { it.isVideo }
    if (items.isNotEmpty()) {
      playItem(context, items.random())
    }
  }

  fun resumeLastPlayed(context: Context) {
    viewModelScope.launch {
      val server = _uiState.value.activeServer ?: return@launch
      val resumeItems = jellyfinRepository.getResumeItems(server, limit = 1).getOrNull()
      val itemToPlay = resumeItems?.firstOrNull() ?: _uiState.value.currentItems.firstOrNull { it.isVideo }
      if (itemToPlay != null) {
        playItem(context, itemToPlay)
      }
    }
  }

  fun getStreamUrl(item: JellyfinItem): String {
    val server = _uiState.value.activeServer ?: return ""
    return jellyfinRepository.getStreamUrl(server, item)
  }

  companion object {
    // Keeps refreshing briefly after server playback ends, so the final stop save still lands.
    private const val SERVER_PLAYBACK_REFRESH_WINDOW_MS = 60_000L

    fun isMusicLibrary(item: JellyfinItem): Boolean {
      val col = item.collectionType?.lowercase()?.trim() ?: ""
      val type = item.type.lowercase().trim()
      val name = item.name.lowercase().trim()
      return col == "music" || type == "music" || type == "audio" || (name.contains("music") && !name.contains("video"))
    }

    fun isBookLibrary(item: JellyfinItem): Boolean {
      val col = item.collectionType?.lowercase()?.trim() ?: ""
      val type = item.type.lowercase().trim()
      val name = item.name.lowercase().trim()
      return col == "books" || col == "audiobooks" || type == "book" || type == "audiobook" || name.contains("book")
    }

    fun factory(application: Application): ViewModelProvider.Factory =
      viewModelFactory {
        initializer {
          JellyfinViewModel(application)
        }
      }
  }
}
