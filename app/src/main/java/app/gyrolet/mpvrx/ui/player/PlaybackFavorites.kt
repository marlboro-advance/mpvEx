/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.ui.player

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import app.gyrolet.mpvrx.database.repository.PlaylistRepository
import app.gyrolet.mpvrx.repository.JellyfinRepository
import app.gyrolet.mpvrx.repository.NavidromeRepository
import app.gyrolet.mpvrx.utils.logging.Log
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koin.core.context.GlobalContext
import java.util.concurrent.ConcurrentHashMap

/**
 * The favorite of what is playing, shared by the music player's heart, the media notification and
 * the home-screen widget. They all read and change the same entry here, so a tap on one shows on
 * the others.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal object PlaybackFavorites {
  private const val TAG = "PlaybackFavorites"

  // The player and the notification both start watching a new item; one server request serves both.
  private const val SERVER_REFRESH_INTERVAL_MS = 5_000L
  private const val JELLYFIN = "jellyfin"
  private const val NAVIDROME = "navidrome"

  private val playlists by lazy { GlobalContext.get().get<PlaylistRepository>() }
  private val jellyfin by lazy { GlobalContext.get().get<JellyfinRepository>() }
  private val navidrome by lazy { GlobalContext.get().get<NavidromeRepository>() }
  private val scope =
    CoroutineScope(
      SupervisorJob() +
        Dispatchers.IO +
        CoroutineExceptionHandler { _, error -> Log.e(TAG, "Favorite update failed", error) },
    )
  private val toggleLock = Mutex()

  // The item the music player last showed. Its favorite stays a music one, whatever kind of media it
  // is, so the notification keeps the heart the player showed.
  private val musicPlayerItem = MutableStateFlow<String?>(null)

  // Media-server favorites, as the server reported them or as they were last set here.
  private val serverFavorites = MutableStateFlow<Map<String, Boolean>>(emptyMap())
  private val serverRefreshedAt = ConcurrentHashMap<String, Long>()

  // Counts the changes made here, so a server answer already on its way cannot undo one.
  private val serverChanges = ConcurrentHashMap<String, Int>()
  private val serverUpdates = Channel<Pair<ServerItem, Boolean>>(Channel.UNLIMITED)

  private class ServerItem(
    val key: String,
    val fetchFavorite: suspend () -> Boolean?,
    val setFavorite: suspend (Boolean) -> Unit,
  )

  private class Target(
    /** Every path the item may be saved under; a new favorite uses the first. */
    val paths: List<String>,
    val isAudio: Boolean,
    val server: ServerItem?,
  )

  init {
    // Server changes go out one at a time, in the order they were made.
    scope.launch {
      for ((item, favorite) in serverUpdates) {
        runCatching { item.setFavorite(favorite) }
          .onFailure { error -> Log.w(TAG, "Could not update the favorite on the media server", error) }
      }
    }
    // Stars set in the Navidrome browser.
    scope.launch {
      navidrome.favoriteUpdates.collect { (songId, favorite) ->
        serverFavorites.update { favorites ->
          favorites.mapValues { (key, value) ->
            if (key.startsWith("$NAVIDROME:") && key.endsWith(":$songId")) favorite else value
          }
        }
      }
    }
  }

  /** The music player shows [item]: its favorite is a music one, in the notification too. */
  fun showInMusicPlayer(item: PlaybackItem) {
    musicPlayerItem.value = item.stableId
  }

  /** [playsAsAudio]: [item] plays as music, so its favorite belongs with the music ones. */
  fun observe(
    context: Context,
    item: PlaybackItem,
    playsAsAudio: Boolean,
  ): Flow<Boolean> {
    val appContext = context.applicationContext
    return musicPlayerItem
      .map { it == item.stableId }
      .distinctUntilChanged()
      .flatMapLatest { inMusicPlayer ->
        flow {
          val target = target(appContext, item, playsAsAudio || inMusicPlayer)
          val server = target.server
          server?.let { refreshServerFavorite(appContext, it) }
          val serverFavorite =
            server?.let { serverFavorites.map { favorites -> favorites[it.key] }.distinctUntilChanged() }
              ?: flowOf(null)
          emitAll(
            combine(playlists.observeIsFavorite(target.paths, target.isAudio), serverFavorite) { local, remote ->
              remote ?: local
            },
          )
        }
      }.distinctUntilChanged()
      .flowOn(Dispatchers.IO)
  }

  /** The current state, as the home-screen widget shows it; it never asks a media server. */
  suspend fun isFavorite(
    context: Context,
    item: PlaybackItem,
    playsAsAudio: Boolean,
  ): Boolean =
    withContext(Dispatchers.IO) {
      val target = target(context.applicationContext, item, playsAsAudio || musicPlayerItem.value == item.stableId)
      target.server?.let { serverFavorites.value[it.key] } ?: playlists.isFavorite(target.paths, target.isAudio)
    }

  /** Flips the favorite of [item]. Returns the new state, or null when there is nothing to save it under. */
  suspend fun toggle(
    context: Context,
    item: PlaybackItem,
    title: String,
    playsAsAudio: Boolean,
  ): Boolean? {
    val appContext = context.applicationContext
    // Finishes even when the screen that asked for it goes away.
    return scope
      .async {
        toggleLock.withLock {
          val target = target(appContext, item, playsAsAudio || musicPlayerItem.value == item.stableId)
          if (target.paths.isEmpty()) return@withLock null
          val server = target.server
          val current =
            server?.let { serverFavorites.value[it.key] } ?: playlists.isFavorite(target.paths, target.isAudio)
          val favorite = !current
          playlists.markFavorite(target.paths, title, target.isAudio, favorite)
          if (server != null) {
            val _ = serverChanges.merge(server.key, 1) { old, added -> old + added }
            serverFavorites.update { it + (server.key to favorite) }
            val _ = serverUpdates.trySend(server to favorite)
          }
          MediaPlayerWidget.requestPillUpdate(appContext)
          favorite
        }
      }.await()
  }

  private suspend fun target(
    context: Context,
    item: PlaybackItem,
    playsAsAudio: Boolean,
  ): Target {
    // A file descriptor is a one-off handle; the content URI it came from names the media.
    val sources =
      listOf(item.originalUri, item.playableUri)
        .filter { it.isNotBlank() && !it.startsWith("fd://") }
        .distinct()
    val localPath = sources.firstNotNullOfOrNull { localPath(context, it) }
    return Target(
      paths = (listOfNotNull(localPath) + sources).distinct(),
      isAudio =
        item.audiobook != null ||
          playsAsAudio ||
          item.declaredMediaKind() == DeclaredPlaybackMediaKind.AUDIO,
      server = sources.firstNotNullOfOrNull { serverItem(it) },
    )
  }

  /** The file behind a local source, the path the music player used to save favorites under. */
  private fun localPath(
    context: Context,
    source: String,
  ): String? =
    if (source.startsWith("/")) {
      source
    } else {
      runCatching { Uri.parse(source).resolveLocalPath(context) }.getOrNull()
    }

  private suspend fun serverItem(source: String): ServerItem? {
    val uri = runCatching { Uri.parse(source) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase()
    if (scheme != "http" && scheme != "https") return null
    return jellyfinItem(uri) ?: navidromeItem(uri)
  }

  private suspend fun jellyfinItem(uri: Uri): ServerItem? {
    val segments = uri.pathSegments
    val mediaIndex =
      segments.indexOfFirst {
        it.equals("Videos", ignoreCase = true) ||
          it.equals("Audio", ignoreCase = true) ||
          it.equals("Items", ignoreCase = true)
      }
    if (mediaIndex < 0) return null
    val itemId = segments.getOrNull(mediaIndex + 1)?.takeIf(String::isNotBlank) ?: return null
    val host = uri.host?.takeIf(String::isNotBlank) ?: return null
    val apiKey = uri.getQueryParameter("api_key") ?: uri.getQueryParameter("ApiKey")
    val servers = jellyfin.allServers.first()
    val server =
      servers.firstOrNull { it.serverUrl.contains(host) || (!apiKey.isNullOrBlank() && it.accessToken == apiKey) }
        ?: servers.firstOrNull()
        ?: return null
    return ServerItem(
      key = "$JELLYFIN:${server.id}:$itemId",
      fetchFavorite = { jellyfin.getItem(server, itemId).getOrNull()?.isFavorite },
      setFavorite = { favorite -> jellyfin.toggleFavorite(server, itemId, favorite).getOrThrow() },
    )
  }

  private suspend fun navidromeItem(uri: Uri): ServerItem? {
    val path = uri.path.orEmpty()
    val isStream =
      path.contains("/rest/stream", ignoreCase = true) ||
        path.contains("stream.view", ignoreCase = true) ||
        uri.query.orEmpty().contains("stream.view", ignoreCase = true)
    if (!isStream) return null
    val songId = uri.getQueryParameter("id")?.takeIf(String::isNotBlank) ?: return null
    val username = uri.getQueryParameter("u")
    val host = uri.host.orEmpty()
    val servers = navidrome.allServers.first()
    val server =
      servers.firstOrNull { it.serverUrl.contains(host) || (!username.isNullOrBlank() && it.username == username) }
        ?: servers.firstOrNull()
        ?: return null
    return ServerItem(
      key = "$NAVIDROME:${server.id}:$songId",
      fetchFavorite = { navidrome.getSong(server, songId).getOrNull()?.isFavorite },
      setFavorite = { favorite -> navidrome.toggleFavorite(server, songId, favorite).getOrThrow() },
    )
  }

  private fun refreshServerFavorite(
    context: Context,
    server: ServerItem,
  ) {
    val now = SystemClock.elapsedRealtime()
    val refreshedAt = serverRefreshedAt[server.key]
    if (refreshedAt != null && now - refreshedAt < SERVER_REFRESH_INTERVAL_MS) return
    serverRefreshedAt[server.key] = now
    val changes = serverChanges[server.key]
    scope.launch {
      val favorite = runCatching { server.fetchFavorite() }.getOrNull() ?: return@launch
      val previous = serverFavorites.value[server.key]
      serverFavorites.update { favorites ->
        if (serverChanges[server.key] == changes) favorites + (server.key to favorite) else favorites
      }
      if (serverFavorites.value[server.key] != previous) MediaPlayerWidget.requestPillUpdate(context)
    }
  }
}
