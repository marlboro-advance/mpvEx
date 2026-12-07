// SPDX-License-Identifier: AGPL-3.0-or-later
package app.gyrolet.mpvrx.data.lyrics.providers

import app.gyrolet.mpvrx.ui.player.BEST_PART_INTRO_MS
import app.gyrolet.mpvrx.ui.player.BEST_PART_MIN_DURATION_MS
import app.gyrolet.mpvrx.ui.player.BEST_PART_OUTRO_MS
import app.gyrolet.mpvrx.utils.logging.Log
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlin.math.abs

private val webVersion = Regex(""""INNERTUBE_CONTEXT_CLIENT_VERSION"\s*:\s*"(2\.[0-9.]{5,40})"""")

/** Uses the public markers of the exact video, only when the listener asks for Best Part. */
internal suspend fun fetchYouTubeReplayPeak(
  videoId: String,
  durationMs: Long,
): Long? =
  withTimeoutOrNull(4_500L) {
    if (durationMs < BEST_PART_MIN_DURATION_MS || !SimpMusicProvider.YOUTUBE_ID.matches(videoId)) {
      return@withTimeoutOrNull null
    }
    val pageUrl = "https://www.youtube.com/watch?v=$videoId"
    val html = lyricsGet(pageUrl, YOUTUBE_BROWSER_HEADERS) ?: return@withTimeoutOrNull null
    youtubePageObject(html, "ytInitialData")?.let { youtubeReplayPeak(it, durationMs) }?.let {
      return@withTimeoutOrNull it
    }
    val version = webVersion.find(html)?.groupValues?.get(1) ?: return@withTimeoutOrNull null
    val request =
      buildJsonObject {
        put("videoId", videoId)
        putJsonObject("context") {
          putJsonObject("client") {
            put("clientName", "WEB")
            put("clientVersion", version)
            put("hl", "en")
          }
        }
      }
    val response =
      lyricsPost(
        url = "https://www.youtube.com/youtubei/v1/next",
        body = request.toString(),
        headers = YOUTUBE_BROWSER_HEADERS,
      ) ?: return@withTimeoutOrNull null
    try {
      val data = lyricsJson.parseToJsonElement(response) as? JsonObject ?: return@withTimeoutOrNull null
      youtubeReplayPeak(data, durationMs)
    } catch (error: SerializationException) {
      Log.w("YouTubeReplayPeak", "Could not parse public replay markers", error)
      null
    }
  }

private data class ReplayMarker(
  val startMs: Long,
  val durationMs: Long,
  val strength: Double,
)

internal fun youtubeReplayPeak(
  data: JsonObject,
  durationMs: Long,
): Long? {
  if (durationMs < BEST_PART_MIN_DURATION_MS) return null
  val modern =
    data
      .objectsNamed("markersList")
      .firstOrNull { it.string("markerType") == "MARKER_TYPE_HEATMAP" }
      ?.objectsNamed("markers")
  val markers =
    (modern ?: data.objectsNamed("heatMarkerRenderer"))
      .take(300)
      .mapNotNull { marker ->
        val start = (marker.string("startMillis") ?: marker.string("timeRangeStartMillis"))?.toLongOrNull()
        val length = (marker.string("durationMillis") ?: marker.string("markerDurationMillis"))?.toLongOrNull()
        val intensity =
          (marker.string("intensityScoreNormalized") ?: marker.string("heatMarkerIntensityScoreNormalized"))
            ?.toDoubleOrNull()
        if (start == null || start !in 0..(durationMs + 60_000L) ||
          length == null || length !in 1..durationMs ||
          intensity == null || intensity !in 0.0..1.0
        ) {
          return@mapNotNull null
        }
        ReplayMarker(start, length, intensity)
      }.distinctBy { it.startMs }
      .sortedBy { it.startMs }
      .toList()
  if (markers.size < 10) return null
  val tail = markers.last()
  if (abs(tail.startMs + tail.durationMs - durationMs) > maxOf(5_000L, durationMs / 20)) return null

  val allowed = BEST_PART_INTRO_MS..(durationMs - BEST_PART_OUTRO_MS)
  val eligible = markers.filter { it.startMs in allowed }
  if (eligible.size < 3) return null
  val peaks =
    eligible.map { marker ->
      val center = marker.startMs
      val nearby = eligible.filter { abs(it.startMs - center) <= 3_500L }
      val trend = eligible.filter { abs(it.startMs - center) <= 35_000L }.map { it.strength }.sorted()
      val lift = nearby.map { it.strength }.average() - trend[trend.size / 2]
      marker to lift
    }
  val highest = peaks.maxOf { it.second }
  if (highest < 0.045) return null
  // Start near the leading edge of an actual bump, not an isolated hot opening frame.
  val center = peaks.first { it.second == highest }.first.startMs
  return peaks
    .firstOrNull { (marker, lift) -> center - marker.startMs in 0..6_000L && lift >= highest * 0.6 }
    ?.first
    ?.startMs ?: center
}
