// SPDX-License-Identifier: AGPL-3.0-or-later
package app.gyrolet.mpvrx.ui.player

import app.gyrolet.mpvrx.domain.lyrics.SyncedLine
import java.text.Normalizer
import java.util.Locale

internal const val BEST_PART_MIN_DURATION_MS = 60_000L
internal const val BEST_PART_INTRO_MS = 5_000L
internal const val BEST_PART_OUTRO_MS = 20_000L

internal enum class BestPartSource { REPLAY, CHORUS, ESTIMATE }

internal data class MusicBestPart(
  val timeMs: Long,
  val source: BestPartSource,
)

internal fun chooseMusicBestPart(
  durationMs: Long,
  lines: List<SyncedLine>,
  offsetMs: Int,
  replayStartMs: Long? = null,
): MusicBestPart? {
  if (durationMs < BEST_PART_MIN_DURATION_MS) return null
  val allowed = BEST_PART_INTRO_MS..(durationMs - BEST_PART_OUTRO_MS)
  val timed =
    lines
      .mapNotNull { line ->
        val time = line.time.toLong() - offsetMs
        if (time !in 0 until durationMs) return@mapNotNull null
        val text =
          Normalizer
            .normalize(line.line, Normalizer.Form.NFKC)
            .lowercase(Locale.ROOT)
            .filter(Char::isLetterOrDigit)
        text.takeIf { it.length >= 2 }?.let { time to it }
      }.sortedBy { it.first }
      .distinctBy { it.first }
  replayStartMs?.takeIf { it in allowed }?.let { peak ->
    val lineStart = timed.lastOrNull { it.first in allowed && it.first in (peak - 3_000)..peak }?.first
    return MusicBestPart(lineStart ?: peak, BestPartSource.REPLAY)
  }

  // A repeated phrase in the same verse is weaker than a block that comes around again.
  for (blockSize in minOf(4, timed.size) downTo 2) {
    val starts = HashMap<List<String>, Long>()
    var firstChorus: Long? = null
    for (block in timed.windowed(blockSize)) {
      if (block.zipWithNext().any { (a, b) -> b.first - a.first > 9_000L }) continue
      val start = block.first().first
      val key = block.map { it.second }
      val earlier = starts[key]
      if (earlier != null && start - earlier >= 12_000L) {
        firstChorus = minOf(firstChorus ?: earlier, earlier)
      }
      if (start in allowed) starts.putIfAbsent(key, start)
    }
    if (firstChorus != null) return MusicBestPart(firstChorus, BestPartSource.CHORUS)
  }
  val repeatedLine =
    timed
      .filter { it.second.length >= 6 }
      .groupBy { it.second }
      .values
      .mapNotNull { repeats ->
        repeats
          .first()
          .first
          .takeIf {
            it in allowed && repeats.last().first - it >= 12_000L
          }?.let { it to repeats.size }
      }.sortedWith(compareByDescending<Pair<Long, Int>> { it.second }.thenBy { it.first })
      .firstOrNull()
  if (repeatedLine != null) return MusicBestPart(repeatedLine.first, BestPartSource.CHORUS)
  val estimate = maxOf(18_000L, (durationMs * 0.3).toLong()).coerceIn(allowed)
  return MusicBestPart(estimate, BestPartSource.ESTIMATE)
}
