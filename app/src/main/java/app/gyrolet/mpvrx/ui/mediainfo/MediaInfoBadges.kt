// SPDX-License-Identifier: AGPL-3.0-or-later

package app.gyrolet.mpvrx.ui.mediainfo

import app.gyrolet.mpvrx.ui.player.PlaybackFormatBadge
import app.gyrolet.mpvrx.ui.player.audioChannelsBadge
import app.gyrolet.mpvrx.ui.player.audioFormatBadges
import app.gyrolet.mpvrx.ui.player.bitDepthBadge
import app.gyrolet.mpvrx.ui.player.hdrBadges
import app.gyrolet.mpvrx.ui.player.imageFormatBadge
import app.gyrolet.mpvrx.ui.player.resolutionBadge
import app.gyrolet.mpvrx.ui.player.sourceBadge
import app.gyrolet.mpvrx.ui.player.subtitleBadge
import app.gyrolet.mpvrx.ui.player.subtitleFormatBadge
import app.gyrolet.mpvrx.ui.player.videoCodecBadge
import app.gyrolet.mpvrx.utils.media.MediaInfoOps
import java.util.Locale

internal fun MediaInfoOps.MediaInfoData.overviewBadges(
  fileName: String,
  imageFormat: String? = null,
): List<PlaybackFormatBadge> =
  buildList {
    val container = normalizeMediaInfoContainer(general.format)
    sourceBadge(
      container,
      fileName,
      general.completeName.substringAfterLast('/').substringAfterLast('\\'),
    )?.let(::add)
    imageFormatBadge(imageFormat ?: general.format)?.let(::add)
    videoStreams.forEach { addAll(it.formatBadges()) }
    audioStreams.forEach { addAll(it.formatBadges()) }
    subtitleFormatBadge(codec = general.format, externalFilename = fileName)?.let(::add)
    textStreams.forEach { addAll(it.formatBadges()) }
  }.distinctBy(PlaybackFormatBadge::label)

internal fun normalizeMediaInfoContainer(raw: String): String =
  when (raw.trim().lowercase(Locale.ROOT)) {
    "mpeg-4" -> "mp4"
    "quicktime" -> "mov"
    "3gp", "3gpp", "3g2" -> "3gp"
    "mpeg-ts", "mpeg ts", "bdav" -> "mpegts"
    "flash video" -> "flv"
    "mpeg-audio", "mpeg audio" -> "mp3"
    else -> raw.trim().lowercase(Locale.ROOT)
  }

internal fun MediaInfoOps.VideoStreamInfo.formatBadges(): List<PlaybackFormatBadge> =
  buildList {
    val w = width.reportedInt()?.takeIf { it in 1..65_535 }
    val h = height.reportedInt()?.takeIf { it in 1..65_535 }
    if (w != null && h != null) add(resolutionBadge(w, h))
    val codec = normalizeMediaInfoVideoCodec(format, formatProfile, codecId)
    (videoCodecBadge(codec) ?: format.textBadge())?.let(::add)
    addAll(hdrBadges(listOf(hdrFormat, hdrFormatCommercial).joinToString(" / ")))
    bitDepth.reportedInt()?.takeIf { it in 1..64 }?.let { add(bitDepthBadge(it)) }
  }

internal fun normalizeMediaInfoVideoCodec(
  format: String,
  formatProfile: String = "",
  codecId: String = "",
): String {
  val name = format.trim().lowercase(Locale.ROOT)
  val id = codecId.trim().uppercase(Locale.ROOT)
  return when {
    id == "XVID" -> "xvid"
    id == "DX50" || id == "DIV3" || id == "DIVX" || name == "divx" -> "divx"
    name in setOf("avc", "h.264", "video/avc") -> "h264"
    name in setOf("hevc", "h.265", "video/hevc") -> "hevc"
    name in setOf("vvc", "h.266", "video/vvc") -> "vvc"
    name in setOf("av1", "video/av01") -> "av1"
    name == "vp9" || id == "V_VP9" -> "vp9"
    name == "vp8" || id == "V_VP8" -> "vp8"
    name == "vp7" -> "vp7"
    name == "vp6" || name.startsWith("vp6") -> "vp6"
    name == "mpeg-4 visual" -> "mpeg4"
    name == "mpeg video" && (formatProfile.contains("version 1", true) || formatProfile.contains("mpeg-1", true)) ->
      "mpeg1video"
    name == "mpeg video" -> "mpeg2video"
    name in setOf("vc-1", "wmv", "wmv1", "wmv2", "wmv3", "windows media video") || id == "WVC1" -> "vc1"
    name in setOf("h.263", "h263", "sorenson h.263") -> "h263"
    name == "prores" || name == "apple prores" -> "prores"
    name in setOf("dnxhd", "dnxhr", "vc-3") -> "dnxhd"
    name == "huffyuv" -> "huffyuv"
    name == "ffv1" -> "ffv1"
    name in setOf("ut video", "utvideo") -> "utvideo"
    name == "dirac" -> "dirac"
    name in setOf("yuv", "rgb", "rgba", "raw", "raw video") -> "rawvideo"
    name in setOf("jpeg", "m-jpeg", "mjpeg", "motion jpeg") -> "mjpeg"
    name in setOf("sorenson spark", "flash video", "flv") -> "flv"
    name == "dolby vision" -> "dolby vision"
    else -> name
  }
}

internal fun MediaInfoOps.AudioStreamInfo.formatBadges(): List<PlaybackFormatBadge> =
  buildList {
    val name = format.trim().lowercase(Locale.ROOT)
    val codec = normalizeMediaInfoAudioCodec(format, formatProfile, codecId)
    val dtsProfile =
      when (name) {
        "dts xll" -> "DTS-HD MA"
        "dts xll x" -> "DTS-HD MA / DTS:X"
        "dts xbr" -> "DTS-HD HRA"
        else -> ""
      }
    val profile =
      listOf(format, formatProfile, commercialFormat, additionalFeatures, dtsProfile)
        .filter(String::isNotBlank)
        .joinToString(" / ")
    addAll(audioFormatBadges(codec, profile, additionalFeatures, title))
    val speakers = channelLayout.trim().split(Regex("\\s+"))
    val layout =
      if (speakers.size > 2 && speakers.all { it.lowercase(Locale.ROOT) in MEDIAINFO_SPEAKERS }) {
        val subs = speakers.count { it.startsWith("lfe", ignoreCase = true) }
        "${speakers.size - subs}.$subs"
      } else {
        channelLayout
      }
    audioChannelsBadge(layout, channels.reportedInt()?.toLong())?.let(::add)
    bitDepth.reportedInt()?.takeIf { it in 1..64 }?.let { add(bitDepthBadge(it)) }
  }

internal fun normalizeMediaInfoAudioCodec(
  format: String,
  formatProfile: String = "",
  codecId: String = "",
): String {
  val name = format.trim().lowercase(Locale.ROOT)
  val part = codecId.trim().uppercase(Locale.ROOT)
  return when {
    name in setOf("e-ac-3 joc", "audio/eac3-joc") -> "eac3-joc"
    part == "A_EAC3" || name in setOf("e-ac-3", "audio/eac3") -> "eac3"
    part == "A_AC3" || name in setOf("ac-3", "audio/ac3") -> "ac3"
    part == "A_AC4" || name in setOf("ac-4", "ac4", "audio/ac4") -> "ac4"
    part == "A_TRUEHD" || name in setOf("mlp fba", "mlp fba 16-ch", "truehd", "audio/true-hd") -> "truehd"
    name == "mlp" -> "mlp"
    name.startsWith("mpeg-h") || name == "mpegh" -> "mpegh"
    name == "mqa" -> "mqa"
    part == "A_DTS" || name.startsWith("dts") -> "dts"
    name.startsWith("aac") || name == "audio/mp4a-latm" -> "aac"
    name == "mpeg audio" && (formatProfile.contains("Layer 1", true) || part == "A_MPEG/L1") -> "mp1"
    name == "mpeg audio" && (formatProfile.contains("Layer 2", true) || part == "A_MPEG/L2") -> "mp2"
    name == "mpeg audio" && (formatProfile.contains("Layer 3", true) || part == "A_MPEG/L3") -> "mp3"
    name in setOf("alac", "apple lossless") || part == "A_ALAC" -> "alac"
    name in setOf("monkey's audio", "monkey’s audio") -> "ape"
    name in setOf("musepack sv7", "musepack sv8") -> "mpc8"
    name == "wavpack" || part == "A_WAVPACK4" -> "wavpack"
    name in setOf("tta", "true audio") || part == "A_TTA1" -> "tta"
    name == "tak" -> "tak"
    name == "amr" && formatProfile.contains("wide", true) -> "amr_wb"
    name in setOf("amr", "amr-nb", "amr-wb") -> name.replace('-', '_')
    name.startsWith("atrac") -> "atrac3"
    name in setOf("gsm", "gsm 6.10") -> "gsm"
    name == "ilbc" -> "ilbc"
    name == "wma" && formatProfile.contains("lossless", true) -> "wmalossless"
    name == "wma" && formatProfile.contains("pro", true) -> "wmapro"
    name in setOf("wma", "windows media audio") -> "wmav2"
    name in setOf("wma pro", "wma professional") -> "wmapro"
    name == "wma lossless" -> "wmalossless"
    name in setOf("g.711", "a-law", "u-law", "alaw", "mulaw") -> "pcm_alaw"
    name == "pcm" -> "pcm_s16le"
    name.startsWith("audio/") -> name.removePrefix("audio/")
    else -> name
  }
}

internal fun streamFormatBadge(
  streamTypeLabel: String,
  format: String,
): PlaybackFormatBadge? {
  val trimmed = format.trim().takeIf { it.isNotEmpty() && !it.equals("Unknown", ignoreCase = true) } ?: return null
  return when {
    streamTypeLabel.contains("Video", ignoreCase = true) ->
      videoCodecBadge(normalizeMediaInfoVideoCodec(trimmed))?.takeIf { it.asset != null }
    streamTypeLabel.contains("Audio", ignoreCase = true) ->
      audioFormatBadges(normalizeMediaInfoAudioCodec(trimmed), trimmed, null, null)
        .firstOrNull { it.asset != null }
    streamTypeLabel.contains("Image", ignoreCase = true) ->
      imageFormatBadge(trimmed)
    else ->
      subtitleFormatBadge(codec = trimmed)
  }
}

internal fun MediaInfoOps.TextStreamInfo.formatBadges(): List<PlaybackFormatBadge> {
  val formatName = format.lowercase(Locale.ROOT)
  val closedCaptions = formatName in setOf("eia-608", "cea-608", "eia-708", "cea-708")
  val isSdh = hearingImpaired || SDH_TITLE.containsMatchIn(title)
  val formatBadge =
    subtitleFormatBadge(
      codec = format,
      codecDescription = listOf(codecId, codecIdInfo, muxingMode).filter(String::isNotBlank).joinToString(" "),
    )
  val captionBadge = subtitleBadge(if (closedCaptions) formatName.replace('-', '_') else formatName, isSdh)
  return buildList {
    formatBadge?.let(::add)
    captionBadge?.let(::add)
    if (isEmpty()) format.textBadge()?.let(::add)
  }
}

private fun String.textBadge(): PlaybackFormatBadge? =
  trim().takeIf { it.isNotEmpty() && it != "---" }?.let { PlaybackFormatBadge(it) }

private fun String.reportedInt(): Int? =
  substringBefore(" / ")
    .trimStart()
    .takeWhile { it.isDigit() || it.isWhitespace() || it == '\u00a0' || it == '\u202f' }
    .filter(Char::isDigit)
    .toIntOrNull()

private val MEDIAINFO_SPEAKERS =
  setOf(
    "l",
    "r",
    "c",
    "lfe",
    "lfe2",
    "ls",
    "rs",
    "lss",
    "rss",
    "lb",
    "rb",
    "cs",
    "lc",
    "rc",
    "tfl",
    "tfr",
    "tfc",
    "tbl",
    "tbr",
    "tbc",
    "tcl",
    "tcr",
    "tc",
    "lrs",
    "rrs",
  )
private val SDH_TITLE = Regex("""\bSDH\b""", RegexOption.IGNORE_CASE)
