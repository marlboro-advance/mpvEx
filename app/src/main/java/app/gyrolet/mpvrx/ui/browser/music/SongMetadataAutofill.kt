// SPDX-License-Identifier: AGPL-3.0-or-later
package app.gyrolet.mpvrx.ui.browser.music

import android.content.Context
import app.gyrolet.mpvrx.data.artwork.MotionArtworkMatching
import app.gyrolet.mpvrx.data.artwork.MotionArtworkQuery
import app.gyrolet.mpvrx.network.SharedHttpClient
import app.gyrolet.mpvrx.network.awaitResponse
import app.gyrolet.mpvrx.utils.logging.Log
import app.gyrolet.mpvrx.utils.storage.FileTypeUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.abs

@Serializable
internal data class SongMetadataMatch(
  @SerialName("trackName") val title: String = "",
  @SerialName("artistName") val artist: String = "",
  @SerialName("collectionName") val album: String = "",
  @SerialName("trackNumber") val track: Int = 0,
  @SerialName("discNumber") val disc: Int = 0,
  @SerialName("releaseDate") val releaseDate: String = "",
  @SerialName("trackTimeMillis") val durationMs: Long = 0,
) {
  val year: Int get() = releaseDate.take(4).toIntOrNull()?.takeIf { it in 1000..9999 } ?: 0

  fun fillMissing(song: MusicSong): MusicSong {
    val newAlbum = album.trim().takeIf { it.isNotEmpty() && !song.hasAlbumTag }
    val newTrack = track.takeIf { it in 1..999 }?.let { it + (disc.takeIf { n -> n in 2..99 } ?: 0) * 1000 }
    return song.copy(
      title = title.trim().takeIf { it.isNotEmpty() && song.titleIsFallback } ?: song.title,
      artist = artist.trim().takeIf { it.isNotEmpty() && song.artistIsMissing } ?: song.artist,
      album = newAlbum ?: song.album,
      albumId = if (newAlbum != null) 0 else song.albumId,
      hasAlbumTag = newAlbum != null || song.hasAlbumTag,
      trackNumber = song.trackNumber.takeIf { it > 0 } ?: newTrack ?: 0,
      year = song.year.takeIf { it > 0 } ?: year,
    )
  }
}

private val trackNumberPrefix = Regex("""^\d{1,3}(?:[._-]\d{1,3})?\s*[._-]\s*""")
private val artistTitleSeparator = Regex("""\s+[-–—]\s+""")

private val MusicSong.fileTitle: String
  get() =
    if (path.startsWith('/') || path.startsWith("file://")) {
      FileTypeUtils.stripExtension(path.substringAfterLast('/'))
    } else {
      ""
    }

private val MusicSong.titleIsFallback: Boolean
  get() = title.isUnidentified("Unknown Title") || title.equals(fileTitle, ignoreCase = true)

private val MusicSong.artistIsMissing: Boolean
  get() = artist.isUnidentified("Unknown Artist")

internal fun MusicSong.hasMissingMetadata(): Boolean =
  titleIsFallback || artistIsMissing || !hasAlbumTag || trackNumber <= 0 || year <= 0

internal fun MusicSong.metadataSearchTerms(): Pair<String, String> {
  val knownArtist = artist.takeUnless { artistIsMissing }.orEmpty()
  if (!titleIsFallback) return title to knownArtist
  val cleaned = (fileTitle.ifBlank { title }).replaceFirst(trackNumberPrefix, "").replace('_', ' ').trim()
  val parts = cleaned.split(artistTitleSeparator, limit = 2)
  val artistPrefix = MotionArtworkMatching.normalize(parts.first())
  val split =
    parts.size == 2 &&
      (knownArtist.isEmpty() || artistPrefix == MotionArtworkMatching.normalize(knownArtist))
  return if (split) {
    parts[1] to knownArtist.ifBlank { parts[0] }
  } else {
    cleaned.takeUnless { it.isUnidentified("Unknown Title") }.orEmpty() to knownArtist
  }
}

private fun String.isUnidentified(fallback: String): Boolean =
  isBlank() || equals("<unknown>", ignoreCase = true) || equals(fallback, ignoreCase = true)

internal object SongMetadataAutofill {
  private const val TAG = "SongMetadataAutofill"
  private const val STORE = "music_metadata_fills"
  private const val MAX_RESPONSE_BYTES = 512L * 1024
  private val json =
    Json {
      ignoreUnknownKeys = true
      coerceInputValues = true
    }
  private val catalog = "https://itunes.apple.com/search".toHttpUrl()
  private val client by lazy {
    SharedHttpClient.derive {
      cookieJar(CookieJar.NO_COOKIES)
      callTimeout(8, TimeUnit.SECONDS)
    }
  }

  suspend fun search(
    song: MusicSong,
    title: String,
    artist: String,
  ): List<SongMetadataMatch> =
    withContext(Dispatchers.IO) {
      val query = MotionArtworkQuery(title.trim(), artist.trim(), song.album.takeIf { song.hasAlbumTag })
      val searchTitle = MotionArtworkMatching.cleanTitle(query.title)
      require(searchTitle.isNotBlank()) { "Provide a song title" }
      val term = listOf(searchTitle, query.artist).filter(String::isNotBlank).joinToString(" ")
      val url =
        catalog
          .newBuilder()
          .addQueryParameter("term", term)
          .addQueryParameter("entity", "song")
          .addQueryParameter("limit", "25")
          .addQueryParameter("country", MotionArtworkMatching.storefront())
          .build()
      val matches =
        client.newCall(Request.Builder().url(url).build()).awaitResponse().use { response ->
          if (!response.isSuccessful) throw IOException("iTunes Search HTTP ${response.code}")
          val body = response.body
          if (body.contentLength() > MAX_RESPONSE_BYTES || body.source().request(MAX_RESPONSE_BYTES + 1)) {
            throw IOException("Unexpected catalogue response size")
          }
          json.decodeFromString<CatalogResult>(body.string()).results
        }
      rankSongMetadataMatches(song, query, matches)
    }

  fun applySaved(
    context: Context,
    songs: List<MusicSong>,
  ): List<MusicSong> {
    val store = context.getSharedPreferences(STORE, Context.MODE_PRIVATE).all
    if (store.isEmpty()) return songs
    return songs.map { song ->
      val raw = store[song.uri.toString()] as? String ?: return@map song
      try {
        val saved = json.decodeFromString<SavedFill>(raw)
        if (saved.size == song.size && saved.modified == song.dateModified) saved.match.fillMissing(song) else song
      } catch (error: SerializationException) {
        Log.w(TAG, "Could not read saved metadata fill", error)
        song
      }
    }
  }

  fun save(
    context: Context,
    song: MusicSong,
  ) {
    val store = context.getSharedPreferences(STORE, Context.MODE_PRIVATE)
    val values =
      SongMetadataMatch(
        title = song.title,
        artist = song.artist.takeUnless { song.artistIsMissing }.orEmpty(),
        album = song.album.takeIf { song.hasAlbumTag }.orEmpty(),
        track = song.trackNumber % 1000,
        disc = song.trackNumber / 1000,
        releaseDate = song.year.toString(),
      )
    val record = SavedFill(song.size, song.dateModified, values)
    if (!store.edit().putString(song.uri.toString(), json.encodeToString(record)).commit()) {
      throw IOException("Could not save song metadata")
    }
  }

  @Serializable
  private data class CatalogResult(
    val results: List<SongMetadataMatch>,
  )

  @Serializable
  private data class SavedFill(
    val size: Long,
    val modified: Long,
    val match: SongMetadataMatch,
  )
}

internal fun rankSongMetadataMatches(
  song: MusicSong,
  query: MotionArtworkQuery,
  matches: List<SongMetadataMatch>,
): List<SongMetadataMatch> {
  val knownSong =
    query.copy(
      title = song.title.takeUnless { song.titleIsFallback } ?: query.title,
      artist = song.artist.takeUnless { song.artistIsMissing } ?: query.artist,
    )
  return matches
    .filter { match ->
      val durationFits =
        song.durationMs <= 0 || match.durationMs <= 0 ||
          abs(song.durationMs - match.durationMs) <= maxOf(6_000L, song.durationMs / 20)
      durationFits &&
        MotionArtworkMatching.titleMatches(query, match.title) &&
        MotionArtworkMatching.titleMatches(knownSong, match.title) &&
        (knownSong.artist.isBlank() || MotionArtworkMatching.artistsMatch(knownSong, match.artist, match.title)) &&
        match.fillMissing(song) != song
    }.distinctBy { Triple(it.title, it.artist, it.album) }
    .sortedWith(
      compareByDescending<SongMetadataMatch> { MotionArtworkMatching.albumMatches(query, it.album) }
        .thenBy {
          if (song.durationMs > 0 &&
            it.durationMs > 0
          ) {
            abs(song.durationMs - it.durationMs)
          } else {
            Long.MAX_VALUE
          }
        },
    ).take(6)
}
