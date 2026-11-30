package app.marlboroadvance.mpvex.repository.tmdb

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import app.marlboroadvance.mpvex.preferences.TmdbPreferences
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/** Small TMDB v3 client. Requests are only made when the user has supplied their own key. */
class TmdbRepository(
  private val preferences: TmdbPreferences,
  private val client: OkHttpClient,
) {
  private val detailsCache = ConcurrentHashMap<String, TmdbTitleDetails>()
  private val episodeCache = ConcurrentHashMap<String, List<TmdbEpisode>>()

  fun hasApiKey(): Boolean = preferences.getApiKey().isNotBlank()

  suspend fun validateApiKey(key: String): Result<Unit> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
    runCatching {
      val json = request("/configuration", key)
      require(json.has("images")) { "TMDB did not accept this API key" }
    }
  }

  suspend fun findTitle(query: String, isTv: Boolean, year: String? = null): Result<TmdbTitleDetails?> =
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
      runCatching {
        val cleanQuery = query.trim()
        require(cleanQuery.isNotBlank()) { "A title is required" }
        val cacheKey = "${if (isTv) "tv" else "movie"}:$cleanQuery:$year"
        detailsCache[cacheKey]?.let { return@runCatching it }
        val key = preferences.getApiKey()
        require(key.isNotBlank()) { "Add your TMDB API key in Settings → Connections" }
        val search = request("/search/${if (isTv) "tv" else "movie"}?query=${encode(cleanQuery)}", key)
        val results = search.optJSONArray("results")
        if (results == null || results.length() == 0) return@runCatching null
        val wantedYear = year?.toIntOrNull()
        val best = (0 until results.length()).map { results.getJSONObject(it) }
          .maxByOrNull { result ->
            val resultName = result.optString(if (isTv) "name" else "title")
            val resultYear = (result.optString(if (isTv) "first_air_date" else "release_date")).take(4).toIntOrNull()
            (if (resultName.equals(cleanQuery, ignoreCase = true)) 100 else 0) +
              (if (wantedYear != null && wantedYear == resultYear) 30 else 0) +
              result.optDouble("vote_count", 0.0).coerceAtMost(20.0).toInt()
          } ?: return@runCatching null
        val id = best.optInt("id")
        if (id <= 0) return@runCatching null
        val detail = request("/${if (isTv) "tv" else "movie"}/$id?append_to_response=credits", key)
        parseDetails(detail, isTv).also { detailsCache[cacheKey] = it }
      }
    }

  suspend fun getSeasonEpisodes(seriesId: Int, seasonNumber: Int): Result<List<TmdbEpisode>> =
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
      runCatching {
        val cacheKey = "$seriesId:$seasonNumber"
        episodeCache[cacheKey]?.let { return@runCatching it }
        val key = preferences.getApiKey()
        require(key.isNotBlank()) { "Add your TMDB API key in Settings → Connections" }
        val result = request("/tv/$seriesId/season/$seasonNumber", key)
        val array = result.optJSONArray("episodes")
        val episodes = if (array == null) emptyList() else (0 until array.length()).map { index ->
          val episode = array.getJSONObject(index)
          TmdbEpisode(
            number = episode.optInt("episode_number"),
            name = episode.optString("name"),
            overview = episode.optString("overview"),
            rating = episode.optDouble("vote_average", 0.0).takeIf { it > 0.0 },
            stillUrl = imageUrl(episode.optString("still_path")),
          )
        }
        episodeCache[cacheKey] = episodes
        episodes
      }
    }

  suspend fun loadArtwork(url: String): Bitmap? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
    runCatching {
      val request = Request.Builder().url(url).build()
      client.newCall(request).execute().use { response ->
        if (!response.isSuccessful) return@use null
        response.body?.byteStream()?.use(BitmapFactory::decodeStream)
      }
    }.getOrNull()
  }

  private fun request(path: String, key: String = preferences.getApiKey()): JSONObject {
    val separator = if (path.contains('?')) '&' else '?'
    val request = Request.Builder()
      .url("$BASE_URL$path${separator}api_key=${encode(key)}")
      .get()
      .build()
    client.newCall(request).execute().use { response ->
      val body = response.body?.string().orEmpty()
      if (!response.isSuccessful) {
        val message = runCatching { JSONObject(body).optString("status_message") }.getOrNull()
        error(message?.takeIf { it.isNotBlank() } ?: "TMDB request failed (${response.code})")
      }
      return JSONObject(body)
    }
  }

  private fun parseDetails(json: JSONObject, isTv: Boolean): TmdbTitleDetails {
    val title = json.optString(if (isTv) "name" else "title")
    val credits = json.optJSONObject("credits")?.optJSONArray("cast")
    val cast = if (credits == null) emptyList() else (0 until minOf(credits.length(), 12)).mapNotNull { index ->
      credits.optJSONObject(index)?.optString("name")?.takeIf { it.isNotBlank() }
    }
    val production = json.optJSONArray("production_companies")
    val studios = if (production == null) emptyList() else (0 until production.length()).mapNotNull { index ->
      production.optJSONObject(index)?.optString("name")?.takeIf { it.isNotBlank() }
    }
    val seasonsJson = json.optJSONArray("seasons")
    val seasons = if (seasonsJson == null) emptyList() else (0 until seasonsJson.length()).mapNotNull { index ->
      seasonsJson.optJSONObject(index)?.let { TmdbSeason(it.optInt("season_number"), it.optString("name"), it.optInt("episode_count")) }
    }.filter { it.number > 0 }
    return TmdbTitleDetails(
      id = json.optInt("id"),
      isTv = isTv,
      title = title,
      overview = json.optString("overview").takeIf { it.isNotBlank() },
      releaseDate = json.optString(if (isTv) "first_air_date" else "release_date").takeIf { it.isNotBlank() },
      rating = json.optDouble("vote_average", 0.0).takeIf { it > 0.0 },
      posterUrl = imageUrl(json.optString("poster_path")),
      backdropUrl = imageUrl(json.optString("backdrop_path"), "w1280"),
      cast = cast,
      studios = studios,
      seasons = seasons,
    )
  }

  private fun imageUrl(path: String, size: String = "w500"): String? =
    path.takeIf { it.isNotBlank() && it != "null" }?.let { "https://image.tmdb.org/t/p/$size$it" }

  private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())

  private companion object {
    const val BASE_URL = "https://api.themoviedb.org/3"
  }
}

data class TmdbTitleDetails(
  val id: Int,
  val isTv: Boolean,
  val title: String,
  val overview: String?,
  val releaseDate: String?,
  val rating: Double?,
  val posterUrl: String?,
  val backdropUrl: String?,
  val cast: List<String>,
  val studios: List<String>,
  val seasons: List<TmdbSeason>,
)

data class TmdbSeason(val number: Int, val name: String, val episodeCount: Int)
data class TmdbEpisode(val number: Int, val name: String, val overview: String, val rating: Double?, val stillUrl: String?)
