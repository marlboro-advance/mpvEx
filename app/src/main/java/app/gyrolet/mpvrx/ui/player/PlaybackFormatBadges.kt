// SPDX-License-Identifier: AGPL-3.0-or-later

package app.gyrolet.mpvrx.ui.player

import app.gyrolet.mpvrx.utils.media.fileExtension
import `is`.xyz.mpv.MPVNode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.transformLatest
import java.util.Locale

internal data class PlaybackFormatBadge(
  val label: String,
  /** Relative to media_format_logos; null displays the format name as text. */
  val asset: String? = null,
  val artwork: BadgeArtwork = BadgeArtwork.ThemeInk,
  val detail: String = label,
  val isChannelLayout: Boolean = false,
  val lightTintArgb: Long? = null,
  val darkTintArgb: Long? = null,
  val darkAsset: String? = null,
  val preserveColors: Boolean = false,
)

internal enum class BadgeArtwork { ThemeInk, Original }

private const val HDR10_PLUS_LABEL = "HDR10+"

@OptIn(ExperimentalCoroutinesApi::class)
internal fun observePlaybackFormatBadges(): Flow<List<PlaybackFormatBadge>> =
  PlaybackSession.state
    .map { state ->
      state.currentItem
        ?.takeIf { !it.isDefinitelyAudioOnly() && state.phase in setOf(PlaybackPhase.READY, PlaybackPhase.BACKGROUND) }
        ?.let { state.generation to it }
    }.distinctUntilChanged()
    .flatMapLatest { media ->
      if (media == null) {
        flowOf(emptyList())
      } else {
        val (generation, item) = media
        var hdr10PlusTrackId: Long? = null
        val changes =
          merge(
            PlaybackSession.propNode["track-list"].map { Unit },
            PlaybackSession.propNode["metadata"].map { Unit },
            PlaybackSession.propString["file-format"].map { Unit },
            PlaybackSession.propString["vid"].map { Unit },
            PlaybackSession.propString["aid"].map { Unit },
            PlaybackSession.propString["sid"].map { Unit },
            PlaybackSession.propInt["video-params/w"].map { Unit },
            PlaybackSession.propInt["video-params/h"].map { Unit },
            PlaybackSession.propString["video-params/gamma"].map { Unit },
            PlaybackSession.propString["video-params/primaries"].map { Unit },
            PlaybackSession.propString["video-params/colormatrix"].map { Unit },
            PlaybackSession.propString["video-params/pixelformat"].map { Unit },
            PlaybackSession.propString["video-params/hw-pixelformat"].map { Unit },
            PlaybackSession.propString["video-params/stereo-in"].map { Unit },
            PlaybackSession.propString["audio-params/channels"].map { Unit },
            PlaybackSession.propInt["audio-params/channel-count"].map { Unit },
            PlaybackSession.propString["current-tracks/audio/codec-profile"].map { Unit },
          )
        val sceneProbes =
          combine(
            PlaybackSession.propInt["current-tracks/video/id"],
            PlaybackSession.propString["video-params/gamma"],
          ) { id, gamma ->
            id?.takeIf { gamma?.lowercase(Locale.ROOT) in PQ_TRANSFERS }
          }.distinctUntilChanged().transformLatest { id ->
            if (id != null && id > 0) {
              // Sample after the selected decoder settles; scene values are too noisy to observe continuously.
              for (waitMillis in HDR_SCENE_RETRY_DELAYS) {
                delay(waitMillis)
                emit(id.toLong())
              }
            }
          }
        merge<Long?>(changes.map { null }, sceneProbes)
          .conflate()
          .map { probeTrackId ->
            val snapshot =
              PlaybackSession.readLoadedMedia(generation) {
                readPlaybackFormatBadges(it, item, hdr10PlusTrackId, probeTrackId)
              }
            hdr10PlusTrackId = snapshot?.hdr10PlusTrackId
            snapshot?.badges.orEmpty()
          }.onStart { emit(emptyList()) }
      }
    }.distinctUntilChanged()
    .flowOn(Dispatchers.IO)

private data class PlaybackBadgeSnapshot(
  val badges: List<PlaybackFormatBadge>,
  val hdr10PlusTrackId: Long?,
)

private fun readPlaybackFormatBadges(
  media: PlaybackSession.PropertyReader,
  item: PlaybackItem,
  hdr10PlusTrackId: Long?,
  probeTrackId: Long?,
): PlaybackBadgeSnapshot? {
  val video = media.node("current-tracks/video")?.asMap().orEmpty()
  val videoTrackId = video["id"]?.asInt() ?: return null
  if (videoTrackId <= 0L || video.flag("albumart")) return null

  val filename = media.string("filename")
  val audio = media.node("current-tracks/audio")?.asMap().orEmpty()
  val hasAudio = (audio["id"]?.asInt() ?: 0L) > 0L
  if (video.flag("image") || item.mimeType?.startsWith("image/", ignoreCase = true) == true) {
    if (hasAudio) return null
    val codec = video.text("codec")
    val badge =
      sequenceOf(
        item.mimeType,
        filename?.fileExtension(),
        item.title?.fileExtension(),
        item.originalUri.fileExtension(),
        if (codec == "mjpeg") "jpeg" else codec,
      ).firstNotNullOfOrNull(::imageFormatBadge)
    return PlaybackBadgeSnapshot(listOfNotNull(badge), null)
  }
  val videoParams = media.node("video-params")?.asMap().orEmpty()
  val decodedVideo = media.node("video-dec-params")?.asMap() ?: videoParams
  val decodedAudio = media.node("audio-params")?.asMap().orEmpty()
  val subtitle = media.node("current-tracks/sub")?.asMap().orEmpty()
  val dimensions =
    decodedVideo.dimensions("w", "h")
      ?: video.dimensions("demux-w", "demux-h")
      ?: validDimensions(item.videoWidth.toLong(), item.videoHeight.toLong())
  val bitDepth = decodedVideo.reportedVideoBitDepth() ?: videoParams.reportedVideoBitDepth()
  val rangeBadges =
    media.selectedVideoRangeBadges(
      video,
      decodedVideo,
      videoParams,
      bitDepth,
      sawHdr10Plus = hdr10PlusTrackId == videoTrackId,
      sampleHdr10Plus = probeTrackId == videoTrackId,
    )

  val badges =
    buildList {
      val source =
        sourceBadge(
          media.string("file-format"),
          filename,
          item.title,
          item.networkSource?.relativePath?.substringAfterLast('/'),
          item.originalUri.substringAfterLast('/'),
        )
      // Video badges first (source/container, resolution, codec, HDR/IMAX, bit depth, 3D),
      // then Audio badges (format, channels, bit depth, AD), then Subtitles.
      source?.let(::add)
      dimensions?.let { (width, height) -> add(resolutionBadge(width, height)) }
      videoCodecBadge(video.text("codec"))?.let(::add)
      addAll(rangeBadges)
      bitDepth?.let { depth ->
        add(bitDepthBadge(depth))
      }
      if (decodedVideo.text("stereo-in").orEmpty().lowercase(Locale.ROOT) in STEREOSCOPIC_MODES) {
        add(PlaybackFormatBadge("3D", "symbols/3d.svg", BadgeArtwork.Original))
      }
      if (hasAudio) {
        val audioCodec = audio.text("codec")
        val audioProfile = audio.text("codec-profile") ?: media.string("current-tracks/audio/codec-profile")
        val audioTags = audio["metadata"].formatTags(AUDIO_FORMAT_METADATA_FIELDS)
        addAll(audioFormatBadges(audioCodec, audioProfile, audioTags, audio.text("title")))
        audioChannelsBadge(
          audio.text("demux-channels") ?: decodedAudio.text("channels"),
          audio["demux-channel-count"]?.asInt() ?: decodedAudio["channel-count"]?.asInt(),
        )?.let(::add)
        resolveAudioFormatInfo(
          codec = audioCodec,
          profile = audioProfile,
          sampleRate = null,
          bitsPerSample = null,
          bitrate = null,
          trackMetadata = audio["metadata"]?.asMap()?.mapValues { (_, value) -> value.asString() },
        )?.sourceBitDepth?.let { add(bitDepthBadge(it)) }
        if (audio.flag("visual-impaired")) add(PlaybackFormatBadge("AD", "symbols/ad.svg"))
      }
      val subtitleCodec = subtitle.text("codec")
      subtitleFormatBadge(subtitleCodec, subtitle.text("codec-desc"), subtitle.text("external-filename"))?.let(::add)
      subtitleBadge(subtitleCodec, subtitle.flag("hearing-impaired"), subtitle.text("title"))?.let(::add)
    }.distinctBy(PlaybackFormatBadge::label)
  return PlaybackBadgeSnapshot(badges, videoTrackId.takeIf { rangeBadges.any { it.label == HDR10_PLUS_LABEL } })
}

internal fun PlaybackSession.PropertyReader.notificationFormatLabel(localize: (AudioQuality) -> String): String? {
  val video = node("current-tracks/video")?.asMap().orEmpty()
  if ((video["id"]?.asInt() ?: 0L) > 0L && !video.flag("albumart") && !video.flag("image")) {
    videoCodecBadge(video.text("codec"))?.let { return it.label }
  }

  val audio = node("current-tracks/audio")?.asMap().orEmpty()
  val codec = audio.text("codec") ?: return null
  val fileBitDepth = string("metadata/by-key/BITS_PER_SAMPLE") ?: string("metadata/by-key/bits_per_sample")
  val bitsPerSample =
    fileBitDepth?.takeIf {
      !audio.flag("external") && node("track-list")?.asArray()?.count { track -> track["type"]?.asString() == "audio" } == 1
    }
  val format =
    resolveAudioFormatInfo(
      codec = codec,
      profile = audio.text("codec-profile") ?: string("current-tracks/audio/codec-profile"),
      sampleRate = audio["demux-samplerate"]?.asInt()?.toInt()?.takeIf { it > 0 } ?: int("audio-params/samplerate"),
      bitsPerSample = bitsPerSample,
      bitrate = null,
      trackMetadata = audio["metadata"]?.asMap()?.mapValues { (_, value) -> value.asString() },
    ) ?: return null
  return when (format.quality) {
    AudioQuality.HiRes, AudioQuality.Lossless, AudioQuality.Lossy -> "${format.codecLabel} \u00B7 ${localize(format.quality)}"
    AudioQuality.Dsd, AudioQuality.Unknown -> format.codecLabel
  }
}

internal fun PlaybackSession.PropertyReader.selectedVideoRangeBadges(
  track: Map<String, MPVNode>,
  decoded: Map<String, MPVNode>,
  reported: Map<String, MPVNode>,
  bitDepth: Int?,
  sawHdr10Plus: Boolean = false,
  sampleHdr10Plus: Boolean = true,
): List<PlaybackFormatBadge> {
  val tag =
    track["metadata"].formatTags(HDR_METADATA_FIELDS)
      ?: if (!track.flag("external")) node("metadata").formatTags(HDR_METADATA_FIELDS) else null
  val transfer = (decoded.text("gamma") ?: reported.text("gamma")).orEmpty().lowercase(Locale.ROOT)
  val dynamicHdr =
    sawHdr10Plus ||
      sampleHdr10Plus &&
      transfer in PQ_TRANSFERS &&
      (
        decoded.hasHdr10PlusScene() ||
          reported.hasHdr10PlusScene() ||
          node("video-out-params")?.asMap()?.hasHdr10PlusScene() == true
      )
  return hdrBadges(
    hdrTag = tag,
    transfer = transfer,
    primaries = decoded.text("primaries") ?: reported.text("primaries"),
    bitDepth = bitDepth,
    isDolbyVision =
      (decoded.text("colormatrix") ?: reported.text("colormatrix")) == "dolbyvision" ||
        listOf("dolby-vision-profile", "source-dolby-vision-profile").any { (track[it]?.asInt() ?: 0L) > 0L },
    isHdr10Plus = dynamicHdr,
  )
}

internal fun Map<String, MPVNode>.reportedVideoBitDepth(): Int? =
  sequenceOf(text("hw-pixelformat"), text("pixelformat")).firstNotNullOfOrNull(::pixelFormatBitDepth)

private fun Map<String, MPVNode>.flag(key: String): Boolean = (get(key) as? MPVNode.BooleanNode)?.value == true

private fun Map<String, MPVNode>.text(key: String): String? = get(key)?.asString()?.trim()?.takeIf(String::isNotEmpty)

private fun MPVNode?.formatTags(fields: Set<String>): String? =
  this
    ?.asMap()
    .orEmpty()
    .entries
    .asSequence()
    .filter { (key, _) -> key.lowercase(Locale.ROOT).replace(' ', '_').replace('-', '_') in fields }
    .mapNotNull { (_, value) -> value.asString()?.take(120) }
    .joinToString(" / ")
    .takeIf(String::isNotBlank)

private fun Map<String, MPVNode>.hasHdr10PlusScene(): Boolean =
  HDR10_PLUS_SCENE_FIELDS.any { (get(it)?.asDouble() ?: 0.0) > 0.0 }

private fun Map<String, MPVNode>.dimensions(
  width: String,
  height: String,
): Pair<Int, Int>? = validDimensions(get(width)?.asInt(), get(height)?.asInt())

private fun validDimensions(
  width: Long?,
  height: Long?,
): Pair<Int, Int>? =
  if (width != null && height != null && width in 1L..65_535L && height in 1L..65_535L) {
    width.toInt() to height.toInt()
  } else {
    null
  }

internal fun resolutionBadge(
  width: Int,
  height: Int,
): PlaybackFormatBadge {
  val shortEdge = minOf(width, height)
  val longEdge = maxOf(width, height)
  val label =
    when {
      shortEdge >= 4_320 || longEdge >= 7_680 && shortEdge >= 3_240 -> "8K"
      shortEdge >= 2_160 || longEdge >= 3_840 && shortEdge >= 1_600 -> "4K"
      else -> "${shortEdge}p"
    }
  return buildResolutionBadge(label, detail = "$label ($width × $height)")
}

internal fun resolutionLabelBadge(raw: String?): PlaybackFormatBadge? {
  val trimmed = raw?.trim()?.takeIf(String::isNotEmpty) ?: return null
  val normalized = trimmed.uppercase(Locale.ROOT)
  val dimMatch = Regex("""(\d{3,5})\s*[xX×]\s*(\d{3,5})""").find(trimmed)
  if (dimMatch != null) {
    val w = dimMatch.groupValues[1].toIntOrNull()
    val h = dimMatch.groupValues[2].toIntOrNull()
    if (w != null && h != null && w in 1..65_535 && h in 1..65_535) {
      return resolutionBadge(w, h)
    }
  }
  val label =
    when {
      normalized == "8K" || normalized.startsWith("8K ") -> "8K"
      normalized == "4K" || normalized.startsWith("4K ") -> "4K"
      normalized == "2K" || normalized.startsWith("2K ") -> "1440p"
      else -> {
        val pToken = normalized.substringBefore(' ').lowercase(Locale.ROOT)
        if (pToken in RESOLUTION_ASSETS) pToken else return null
      }
    }
  return buildResolutionBadge(label, detail = trimmed)
}

private fun buildResolutionBadge(
  label: String,
  detail: String,
): PlaybackFormatBadge {
  val (asset, darkAsset, artwork, preserveColors) =
    when (label) {
      "8K" -> Quad("resolution/8k.svg", "resolution/8k-dark.svg", BadgeArtwork.Original, false)
      "4K" -> Quad("resolution/4k.svg", "resolution/4k-dark.svg", BadgeArtwork.Original, false)
      in RESOLUTION_ASSETS -> Quad("resolution/$label.svg", null, BadgeArtwork.ThemeInk, false)
      else -> Quad(null, null, BadgeArtwork.ThemeInk, false)
    }
  val (lightTint, darkTint) =
    when (label) {
      "8K", "4320p", "4K", "2160p", "1440p", "1080p" -> 0xFF946700L to 0xFFFFD56BL
      "1200p", "1024p", "900p", "720p" -> 0xFF176FAEL to 0xFF69C4FFL
      else -> 0xFF5F6C7DL to 0xFFBBC7D6L
    }
  return PlaybackFormatBadge(
    label = label,
    asset = asset,
    artwork = artwork,
    detail = detail,
    lightTintArgb = lightTint,
    darkTintArgb = darkTint,
    darkAsset = darkAsset,
    preserveColors = preserveColors,
  )
}

private data class Quad<A, B, C, D>(
  val first: A,
  val second: B,
  val third: C,
  val fourth: D,
)

internal fun pixelFormatBitDepth(raw: String?): Int? {
  val format = raw?.lowercase(Locale.ROOT) ?: return null
  return when {
    format in EIGHT_BIT_FORMATS || PLANAR_EIGHT_BIT.matches(format) -> 8
    format in TEN_BIT_FORMATS -> 10
    else ->
      LISTED_BIT_DEPTH
        .find(format)
        ?.groupValues
        ?.get(1)
        ?.toIntOrNull()
  }
}

internal fun bitDepthBadge(depth: Int): PlaybackFormatBadge {
  val asset = depth.takeIf { it in BIT_DEPTH_ASSETS }?.let { "video/$it-bit.svg" }
  val (lightTint, darkTint) =
    when {
      depth <= 9 -> 0xFF5F6C7DL to 0xFFBBC7D6L
      depth in 10..16 -> 0xFF946700L to 0xFFFFD56BL
      else -> 0xFF14786FL to 0xFF74DCCFL
    }
  return PlaybackFormatBadge(
    label = "$depth-bit",
    asset = asset,
    lightTintArgb = lightTint,
    darkTintArgb = darkTint,
  )
}

internal fun subtitleBadge(
  codec: String?,
  hearingImpaired: Boolean,
  title: String?,
): PlaybackFormatBadge? =
  when {
    codec.orEmpty().trim().lowercase(Locale.ROOT).replace('-', '_') in CAPTION_CODECS ->
      PlaybackFormatBadge("CC", "symbols/cc.svg")
    hearingImpaired || SDH_TITLE.containsMatchIn(title.orEmpty()) -> PlaybackFormatBadge("SDH", "symbols/sdh.svg")
    else -> null
  }

internal fun subtitleFormatBadge(
  codec: String? = null,
  codecDescription: String? = null,
  externalFilename: String? = null,
): PlaybackFormatBadge? {
  val descriptor = listOfNotNull(codec, codecDescription).joinToString(" ").lowercase(Locale.ROOT)
  val tokens = Regex("[a-z0-9]+").findAll(descriptor).map { it.value }.toSet()
  val extension = externalFilename?.fileExtension()?.lowercase(Locale.ROOT)
  val extensionFormat =
    when (extension) {
      "srt" -> "srt"
      "vtt" -> "vtt"
      "ass" -> "ass"
      "ssa" -> "ssa"
      "idx" -> "idx"
      "sub" -> "sub"
      "sup" -> "sup"
      "ttml", "dfxp" -> "ttml"
      "sbv" -> "sbv"
      "stl" -> "stl"
      "txt" -> "txt"
      else -> null
    }
  val format =
    extensionFormat ?: when {
      "subrip" in tokens || "srt" in tokens || "s_text/utf8" in descriptor || "s_text/utf-8" in descriptor -> "srt"
      "webvtt" in tokens || "vtt" in tokens -> "vtt"
      "advanced substation alpha" in descriptor || "ass" in tokens -> "ass"
      "ssa" in tokens || "substation alpha" in descriptor -> "ssa"
      "idx" in tokens -> "idx"
      "vobsub" in tokens ||
        "microdvd" in tokens ||
        "subviewer" in tokens ||
        "dvdsub" in tokens ||
        "dvbsub" in tokens ||
        "dvd_subtitle" in descriptor ||
        "dvb_subtitle" in descriptor ||
        "sub" in tokens -> "sub"
      "pgs" in tokens || "hdmv" in tokens || "sup" in tokens -> "sup"
      "ttml" in tokens || "dfxp" in tokens || "stpp" in tokens -> "ttml"
      "sbv" in tokens -> "sbv"
      "ebustl" in tokens || "stl" in tokens || "ebu-stl" in descriptor -> "stl"
      "txt" in tokens ||
        "text" in tokens ||
        "utf8" in tokens ||
        "utf-8" in descriptor ||
        "mov_text" in descriptor ||
        "tx3g" in tokens ||
        "timed text" in descriptor ||
        "plain text" in descriptor -> "txt"
      else -> return null
    }
  val detail =
    when (format) {
      "srt" -> "SubRip subtitles (SRT)"
      "vtt" -> "WebVTT subtitles (VTT)"
      "ass" -> "Advanced SubStation Alpha subtitles (ASS)"
      "ssa" -> "SubStation Alpha subtitles (SSA)"
      "sub" -> "SUB subtitles"
      "idx" -> "VobSub index subtitles (IDX)"
      "sup" -> "PGS bitmap subtitles (SUP)"
      "ttml" -> "Timed Text Markup Language subtitles (TTML)"
      "sbv" -> "SBV subtitles"
      "txt" -> "Plain text subtitles (TXT)"
      else -> "EBU STL subtitles"
    }
  val (lightTint, darkTint) = subtitleBadgeTints(format)
  return PlaybackFormatBadge(
    label = format.uppercase(Locale.ROOT),
    asset = "subtitles/$format.svg",
    detail = detail,
    lightTintArgb = lightTint,
    darkTintArgb = darkTint,
  )
}

private fun subtitleBadgeTints(format: String): Pair<Long, Long> =
  when (format) {
    "srt" -> 0xFF4F3FB0L to 0xFFB9ACFFL
    "vtt" -> 0xFF00727DL to 0xFF6FE0E8L
    "ass" -> 0xFFA32D68L to 0xFFFF9ACBL
    "ssa" -> 0xFF5B3FADL to 0xFFC0AAFFL
    "idx" -> 0xFFA66310L to 0xFFFFC079L
    "sub" -> 0xFF4E43B0L to 0xFFB7ADFFL
    "sup" -> 0xFF1A6499L to 0xFF8FCFFFL
    "ttml" -> 0xFF0F6E5AL to 0xFF79DCC2L
    "sbv" -> 0xFFAE2636L to 0xFFFF9AA6L
    "txt" -> 0xFF52617AL to 0xFFB7C7E0L
    else -> 0xFF8A6117L to 0xFFFFD07AL
  }

internal fun videoCodecBadge(codec: String?): PlaybackFormatBadge? =
  when (codec?.trim()?.lowercase(Locale.ROOT)) {
    "h264", "h.264", "avc", "h.264 / avc" ->
      PlaybackFormatBadge(
        "AVC",
        "video/avc.svg",
        BadgeArtwork.Original,
        detail = "AVC (H.264)",
      )
    "hevc", "h265", "h.265", "h.265 / hevc" ->
      PlaybackFormatBadge(
        "HEVC",
        "video/hevc.svg",
        BadgeArtwork.Original,
        detail = "HEVC (H.265)",
      )
    "vvc", "h266", "h.266", "vvc / h.266" ->
      PlaybackFormatBadge(
        "VVC",
        "video/vvc.svg",
        BadgeArtwork.Original,
        detail = "VVC (H.266)",
        darkAsset = "video/vvc-dark.svg",
      )
    "av1" ->
      PlaybackFormatBadge(
        "AV1",
        "symbols/av1.svg",
        lightTintArgb = 0xFF006F73,
        darkTintArgb = 0xFF69DED7,
      )
    "vp9" ->
      PlaybackFormatBadge(
        "VP9",
        "codecs/vp9.svg",
        BadgeArtwork.Original,
        darkAsset = "codecs/vp9-dark.svg",
      )
    "vp8" ->
      PlaybackFormatBadge(
        "VP8",
        "codecs/vp8.svg",
        BadgeArtwork.Original,
        darkAsset = "codecs/vp8-dark.svg",
      )
    "vp7" ->
      PlaybackFormatBadge(
        "VP7",
        "codecs/vp7.svg",
        BadgeArtwork.Original,
        darkAsset = "codecs/vp7-dark.svg",
      )
    "vp6", "vp6f", "vp6a" ->
      PlaybackFormatBadge(
        "VP6",
        "codecs/vp6.svg",
        BadgeArtwork.Original,
        darkAsset = "codecs/vp6-dark.svg",
      )
    "mpeg4", "mpeg-4", "mpeg-4 part 2", "mpeg-4 visual", "mp4v" ->
      PlaybackFormatBadge(
        "MPEG-4",
        "codecs/mpeg-4.svg",
        lightTintArgb = 0xFF52617A,
        darkTintArgb = 0xFFB7C7E0,
      )
    "theora" -> PlaybackFormatBadge("Theora", "codecs/theora.svg", BadgeArtwork.Original)
    "xvid" ->
      PlaybackFormatBadge(
        "XviD",
        "video/xvid.svg",
        lightTintArgb = 0xFF367D40,
        darkTintArgb = 0xFF9AE28C,
      )
    "divx", "dx50", "div3", "msmpeg4v3" ->
      PlaybackFormatBadge(
        "DivX",
        "video/divx.svg",
        lightTintArgb = 0xFF0077C8,
        darkTintArgb = 0xFF56B8FF,
      )
    "mpeg2video", "mpeg2", "mpeg-2" ->
      PlaybackFormatBadge(
        "MPEG-2",
        "codecs/mpeg-2.svg",
        lightTintArgb = 0xFF52617A,
        darkTintArgb = 0xFFB7C7E0,
      )
    "mpeg1video", "mpeg1", "mpeg-1" ->
      PlaybackFormatBadge(
        "MPEG-1",
        "codecs/mpeg-1.svg",
        lightTintArgb = 0xFF52617A,
        darkTintArgb = 0xFFB7C7E0,
      )
    "vc1", "vc-1", "wvc1", "wmv3", "wmv2", "wmv1", "wmv", "vc-1 / wmv" ->
      PlaybackFormatBadge(
        "VC-1",
        "codecs/vc-1.svg",
        lightTintArgb = 0xFF1A6499,
        darkTintArgb = 0xFF7AC2FF,
      )
    "h263", "h.263", "h263p", "h263i" ->
      PlaybackFormatBadge(
        "H.263",
        "codecs/h263.svg",
        lightTintArgb = 0xFF52617A,
        darkTintArgb = 0xFFB7C7E0,
      )
    "prores", "apple prores" ->
      PlaybackFormatBadge(
        "ProRes",
        "video/prores.svg",
        lightTintArgb = 0xFF8C5A08,
        darkTintArgb = 0xFFF5C96B,
      )
    "dnxhd", "dnxhr", "avid dnxhd" ->
      PlaybackFormatBadge(
        "DNxHD",
        "video/dnxhd.svg",
        lightTintArgb = 0xFF5B3FAD,
        darkTintArgb = 0xFFC0AAFF,
      )
    "huffyuv", "ffvhuff" ->
      PlaybackFormatBadge(
        "Huffyuv",
        "codecs/huffyuv.svg",
        lightTintArgb = 0xFF0E7490,
        darkTintArgb = 0xFF67E8F9,
      )
    "ffv1" ->
      PlaybackFormatBadge(
        "FFV1",
        "codecs/ffv1.svg",
        lightTintArgb = 0xFF14786F,
        darkTintArgb = 0xFF74DCCF,
      )
    "utvideo" ->
      PlaybackFormatBadge(
        "UtVideo",
        "codecs/utvideo.svg",
        lightTintArgb = 0xFF0E7490,
        darkTintArgb = 0xFF67E8F9,
      )
    "dirac" ->
      PlaybackFormatBadge(
        "Dirac",
        "codecs/dirac.svg",
        lightTintArgb = 0xFF4F3FB0,
        darkTintArgb = 0xFFB9ACFF,
      )
    "rawvideo", "raw", "raw video", "raw uncompressed video" ->
      PlaybackFormatBadge(
        "RAW",
        "video/raw-video.svg",
        detail = "Raw Video",
        lightTintArgb = 0xFF9B6510,
        darkTintArgb = 0xFFFFC56B,
      )
    "mjpeg", "m-jpeg", "motion jpeg" ->
      PlaybackFormatBadge(
        "MJPEG",
        "codecs/mjpeg.svg",
        detail = "Motion JPEG",
        lightTintArgb = 0xFFA66310,
        darkTintArgb = 0xFFFFC079,
      )
    "flv1", "flv", "flv video", "sorenson spark" ->
      PlaybackFormatBadge(
        "FLV",
        "codecs/flv.svg",
        lightTintArgb = 0xFFB81D24,
        darkTintArgb = 0xFFFF7A80,
      )
    "dolby vision", "dolby-vision", "dovi", "dvhe", "dvh1" ->
      PlaybackFormatBadge("Dolby Vision", "symbols/dolby-vision.svg")
    else -> codec?.trim()?.takeIf(TECHNICAL_NAME::matches)?.let { PlaybackFormatBadge(it.uppercase(Locale.ROOT)) }
  }

internal fun hdrBadges(
  hdrTag: String?,
  transfer: String = "",
  primaries: String? = null,
  bitDepth: Int? = null,
  isDolbyVision: Boolean = false,
  isHdr10Plus: Boolean = false,
): List<PlaybackFormatBadge> =
  buildList {
    val tag = hdrTag.orEmpty()
    val transferName = transfer.trim().lowercase(Locale.ROOT)
    val isPq = transferName in PQ_TRANSFERS
    val isBt2020 = primaries?.trim().equals("bt.2020", ignoreCase = true)
    // A file has one base dynamic range. Resolve the most specific format first, then
    // suppress every less specific tag so HDR10+ never also produces an HDR/HDR10 badge.
    val hasDolbyVision = isDolbyVision || DOLBY_VISION_TAG.containsMatchIn(tag)
    val hasHdr10Plus = isHdr10Plus || HDR10_PLUS_TAG.containsMatchIn(tag)
    val hasHlg = transferName in HLG_TRANSFERS || HLG_TAG.containsMatchIn(tag)
    if (hasDolbyVision) {
      add(PlaybackFormatBadge("Dolby Vision", "symbols/dolby-vision.svg"))
    }
    if (hasHdr10Plus) {
      add(
        PlaybackFormatBadge(
          HDR10_PLUS_LABEL,
          "video/alternates/hdr10-plus-original-color.svg",
          BadgeArtwork.Original,
          darkAsset = "video/hdr10-plus-color-dark.svg",
          preserveColors = true,
        ),
      )
    }
    if (hasHlg) {
      add(
        PlaybackFormatBadge(
          "HLG",
          "video/hlg.svg",
          lightTintArgb = 0xFF31764D,
          darkTintArgb = 0xFF7DE0A0,
        ),
      )
    }
    if (!hasDolbyVision && !hasHdr10Plus && !hasHlg) {
      // Non-HDR video is SDR by default, so omit SDR and show only active HDR formats.
      when {
        HDR10_TAG.containsMatchIn(tag) || isPq && isBt2020 && bitDepth == 10 ->
          add(
            PlaybackFormatBadge(
              "HDR10",
              "video/hdr10.svg",
              lightTintArgb = 0xFF946700,
              darkTintArgb = 0xFFFFD56B,
            ),
          )
        isPq || HDR_TAG.containsMatchIn(tag) ->
          add(
            PlaybackFormatBadge(
              "HDR",
              "symbols/hdr.svg",
              lightTintArgb = 0xFF9B6510,
              darkTintArgb = 0xFFFFC56B,
            ),
          )
        else -> Unit
      }
    }
    if (IMAX_ENHANCED.containsMatchIn(tag)) {
      add(
        PlaybackFormatBadge(
          "IMAX Enhanced",
          "symbols/imax-enhanced.svg",
          lightTintArgb = 0xFF345A78,
          darkTintArgb = 0xFF9BD6FF,
        ),
      )
    } else if (IMAX_TAG.containsMatchIn(tag)) {
      add(
        PlaybackFormatBadge(
          "IMAX",
          "symbols/imax.svg",
          lightTintArgb = 0xFF3D4959,
          darkTintArgb = 0xFFE0E7F0,
        ),
      )
    }
  }

internal fun audioFormatBadges(
  codec: String?,
  profile: String?,
  metadata: String?,
  title: String?,
): List<PlaybackFormatBadge> {
  val codecName = codec?.trim()?.lowercase(Locale.ROOT) ?: return emptyList()
  val explicitJoc = codecName in EAC3_JOC_CODECS
  val baseCodec = if (explicitJoc) "eac3" else codecName
  val baseProfile = profile.takeUnless { baseCodec in ATMOS_CARRIER_CODECS || baseCodec == "ac3" }
  val format = resolveAudioFormatInfo(baseCodec, baseProfile, null, null, null) ?: return emptyList()
  val tags = listOfNotNull(profile, metadata, title)
  val atmos =
    explicitJoc ||
      codecName in ATMOS_CARRIER_CODECS &&
      tags.any { matchesAudioFeature(it, DOLBY_ATMOS_TAG) }
  val dtsX = codecName == "dts" && tags.any { matchesAudioFeature(it, DTS_X_PROFILE) }
  return buildList {
    if (atmos) {
      add(
        PlaybackFormatBadge(
          "Dolby Atmos",
          "symbols/dolby-atmos.svg",
          lightTintArgb = 0xFF3D4959,
          darkTintArgb = 0xFFE0E7F0,
        ),
      )
    }
    if (dtsX) {
      if (matchesAudioFeature(profile.orEmpty(), DTS_X_IMAX)) {
        add(
          PlaybackFormatBadge(
            "DTS:X IMAX",
            "symbols/alternates/imax-dts-x.svg",
            lightTintArgb = 0xFF98500B,
            darkTintArgb = 0xFFFFA24D,
          ),
        )
      } else {
        add(
          PlaybackFormatBadge(
            "DTS:X",
            "symbols/dts-x.svg",
            lightTintArgb = 0xFF98500B,
            darkTintArgb = 0xFFFFA24D,
          ),
        )
      }
    }
    if (!dtsX || format.codecLabel != "DTS") add(audioCodecBadge(format.codecLabel))
  }
}

private fun matchesAudioFeature(
  tag: String,
  feature: Regex,
): Boolean = feature.containsMatchIn(tag) && !NEGATED_AUDIO_FEATURE.containsMatchIn(tag)

internal fun audioCodecBadge(label: String): PlaybackFormatBadge =
  when (label.trim().uppercase(Locale.ROOT)) {
    "DOLBY ATMOS" ->
      PlaybackFormatBadge(
        "Dolby Atmos",
        "symbols/dolby-atmos.svg",
        lightTintArgb = 0xFF3D4959,
        darkTintArgb = 0xFFE0E7F0,
      )
    "DOLBY DIGITAL" ->
      PlaybackFormatBadge(
        "Dolby Digital",
        "audio/dolby-digital.svg",
        lightTintArgb = 0xFF3D4959,
        darkTintArgb = 0xFFE0E7F0,
      )
    "DOLBY DIGITAL PLUS" ->
      PlaybackFormatBadge(
        "Dolby Digital Plus",
        "audio/dolby-digital-plus.svg",
        lightTintArgb = 0xFF3D4959,
        darkTintArgb = 0xFFE0E7F0,
      )
    "DOLBY TRUEHD" ->
      PlaybackFormatBadge(
        "Dolby TrueHD",
        "audio/dolby-truehd.svg",
        lightTintArgb = 0xFF3D4959,
        darkTintArgb = 0xFFE0E7F0,
      )
    "DOLBY AC-4", "AC-4" ->
      PlaybackFormatBadge(
        "Dolby AC-4",
        "audio/dolby-ac4.svg",
        lightTintArgb = 0xFF3D4959,
        darkTintArgb = 0xFFE0E7F0,
      )
    "MPEG-H" ->
      PlaybackFormatBadge(
        "MPEG-H",
        "audio/mpeg-h.svg",
        BadgeArtwork.Original,
        darkAsset = "audio/mpeg-h-dark.svg",
        preserveColors = true,
      )
    "MQA" ->
      PlaybackFormatBadge(
        "MQA",
        "audio/mqa.svg",
        BadgeArtwork.Original,
        darkAsset = "audio/mqa-dark.svg",
        preserveColors = true,
      )
    "DTS-HD MA" ->
      PlaybackFormatBadge(
        "DTS-HD MA",
        "audio/dts-hd-master-audio.svg",
        BadgeArtwork.Original,
        darkAsset = "audio/dts-hd-master-audio-dark.svg",
      )
    "DTS-HD HRA", "DTS-HD" ->
      PlaybackFormatBadge(
        label,
        "audio/dts-hd.svg",
        lightTintArgb = 0xFF94601C,
        darkTintArgb = 0xFFFFC56B,
      )
    "DTS:X" ->
      PlaybackFormatBadge(
        "DTS:X",
        "symbols/dts-x.svg",
        lightTintArgb = 0xFF98500B,
        darkTintArgb = 0xFFFFA24D,
      )
    "DTS" ->
      PlaybackFormatBadge(
        "DTS",
        "symbols/dts.svg",
        lightTintArgb = 0xFF546170,
        darkTintArgb = 0xFFC8D2DF,
      )
    "AAC" -> PlaybackFormatBadge("AAC", "codecs/aac.svg", BadgeArtwork.Original)
    "FLAC" ->
      PlaybackFormatBadge(
        "FLAC",
        "codecs/flac.svg",
        BadgeArtwork.Original,
        darkAsset = "codecs/flac-dark.svg",
      )
    "ALAC" ->
      PlaybackFormatBadge(
        "ALAC",
        "codecs/alac.svg",
        detail = "Apple Lossless (ALAC)",
        lightTintArgb = 0xFF536274,
        darkTintArgb = 0xFFE0E7F0,
      )
    "MP1" ->
      PlaybackFormatBadge(
        "MP1",
        "codecs/mp1.svg",
        lightTintArgb = 0xFF52617A,
        darkTintArgb = 0xFFB7C7E0,
      )
    "MP2" ->
      PlaybackFormatBadge(
        "MP2",
        "codecs/mp2.svg",
        lightTintArgb = 0xFF52617A,
        darkTintArgb = 0xFFB7C7E0,
      )
    "MP3" -> PlaybackFormatBadge("MP3", "codecs/mp3.svg")
    "DSD" -> PlaybackFormatBadge("DSD", "codecs/dsd.svg")
    "OPUS" -> PlaybackFormatBadge("Opus", "codecs/opus.svg")
    "VORBIS" -> PlaybackFormatBadge("Vorbis", "codecs/vorbis.svg", BadgeArtwork.Original)
    "SPEEX" -> PlaybackFormatBadge("Speex", "codecs/speex.svg", BadgeArtwork.Original)
    "APE" -> PlaybackFormatBadge("APE", "codecs/ape.svg", BadgeArtwork.Original)
    "TTA" ->
      PlaybackFormatBadge(
        "TTA",
        "codecs/tta.svg",
        lightTintArgb = 0xFF0E7490,
        darkTintArgb = 0xFF67E8F9,
      )
    "TAK" ->
      PlaybackFormatBadge(
        "TAK",
        "codecs/tak.svg",
        lightTintArgb = 0xFF0E7490,
        darkTintArgb = 0xFF67E8F9,
      )
    "MLP" ->
      PlaybackFormatBadge(
        "MLP",
        "codecs/mlp.svg",
        detail = "Meridian Lossless Packing (MLP)",
        lightTintArgb = 0xFF3D4959,
        darkTintArgb = 0xFFE0E7F0,
      )
    "AMR", "AMR NB", "AMR WB", "AMR-NB", "AMR-WB" ->
      PlaybackFormatBadge(
        label.replace(' ', '-'),
        "codecs/amr.svg",
        lightTintArgb = 0xFF4F6D52,
        darkTintArgb = 0xFF9BE0A2,
      )
    "ATRAC", "ATRAC3", "ATRAC3P" ->
      PlaybackFormatBadge(
        "ATRAC",
        "codecs/atrac.svg",
        detail = label,
        lightTintArgb = 0xFF1F5DA0,
        darkTintArgb = 0xFF8CC4FF,
      )
    "GSM", "GSM MS" ->
      PlaybackFormatBadge(
        "GSM",
        "codecs/gsm.svg",
        detail = label,
        lightTintArgb = 0xFF5F6C7D,
        darkTintArgb = 0xFFBBC7D6,
      )
    "ILBC" ->
      PlaybackFormatBadge(
        "iLBC",
        "codecs/ilbc.svg",
        lightTintArgb = 0xFF5F6C7D,
        darkTintArgb = 0xFFBBC7D6,
      )
    "WMA" ->
      PlaybackFormatBadge(
        "WMA",
        "codecs/wma.svg",
        lightTintArgb = 0xFF1A6499,
        darkTintArgb = 0xFF7AC2FF,
      )
    "WMA PRO" ->
      PlaybackFormatBadge(
        "WMA Pro",
        "codecs/wma-pro.svg",
        lightTintArgb = 0xFF1A6499,
        darkTintArgb = 0xFF7AC2FF,
      )
    "WMA LOSSLESS" ->
      PlaybackFormatBadge(
        "WMA Lossless",
        "codecs/wma-lossless.svg",
        lightTintArgb = 0xFF1A6499,
        darkTintArgb = 0xFF7AC2FF,
      )
    "PCM" ->
      PlaybackFormatBadge(
        "PCM",
        "codecs/pcm.svg",
        lightTintArgb = 0xFF14786F,
        darkTintArgb = 0xFF74DCCF,
      )
    "G.711", "G.711 A-LAW", "G.711 U-LAW", "G.711 µ-LAW" ->
      PlaybackFormatBadge(
        "G.711",
        "codecs/g711.svg",
        detail = label,
        lightTintArgb = 0xFF5F6C7D,
        darkTintArgb = 0xFFBBC7D6,
      )
    "MPC7", "MPC8" ->
      PlaybackFormatBadge(
        "Musepack",
        "codecs/musepack.svg",
        BadgeArtwork.Original,
        darkAsset = "codecs/musepack-dark.svg",
      )
    "WAVPACK" ->
      PlaybackFormatBadge(
        "WavPack",
        "codecs/wavpack.svg",
        lightTintArgb = 0xFF596779,
        darkTintArgb = 0xFFC5D0DE,
      )
    else -> PlaybackFormatBadge(label.take(22))
  }

internal fun audioChannelsBadge(
  layout: String?,
  count: Long?,
): PlaybackFormatBadge? {
  val layoutName = layout.orEmpty().trim().lowercase(Locale.ROOT)
  val speakers = layoutName.split(SPEAKER_SEPARATOR).filter(String::isNotBlank)
  val label =
    CHANNEL_LAYOUT.find(layoutName)?.value ?: when {
      count == 1L || layoutName == "mono" || layoutName == "fc" || layoutName == "c" -> "1.0"
      count == 2L || layoutName == "stereo" -> "2.0"
      speakers.size >= 2 && speakers.all { it in SPEAKER_POSITIONS } -> {
        val subwoofers = speakers.count { it == "lfe" || it == "lfe2" }
        val heights = speakers.count { it in HEIGHT_SPEAKER_POSITIONS }
        val bed = speakers.size - subwoofers - heights
        if (heights > 0) "$bed.$subwoofers.$heights" else "$bed.$subwoofers"
      }
      count != null && count in 3L..64L -> "$count ch"
      else -> return null
    }
  val asset =
    when {
      label in CHANNEL_LAYOUT_ASSETS -> "channels/$label.svg"
      label.endsWith(" ch") -> {
        val n = label.removeSuffix(" ch")
        if (n in CHANNEL_COUNT_ASSETS) "channels/${n}ch.svg" else null
      }
      else -> null
    }
  return PlaybackFormatBadge(
    label,
    asset,
    isChannelLayout = true,
    lightTintArgb = 0xFF146A80,
    darkTintArgb = 0xFF64CEDB,
  )
}

internal fun sourceBadge(
  fileFormat: String?,
  vararg filenames: String?,
): PlaybackFormatBadge? {
  val names = filenames.filterNotNull()
  // WEB-DL and similar marks are release tags, not information supplied by a URL or a codec.
  RELEASE_BADGES.firstOrNull { (pattern, _) -> names.any(pattern::containsMatchIn) }?.let { return it.second }
  val formats =
    fileFormat
      .orEmpty()
      .lowercase(Locale.ROOT)
      .split(',')
      .map(String::trim)
  val extension = names.firstNotNullOfOrNull { it.fileExtension().takeIf(String::isNotBlank) }
  val isMatroska = "matroska" in formats || "mkv" in formats
  val isWebM = "webm" in formats
  val isMov = "mov" in formats || "quicktime" in formats
  val isMp4 = formats.any { it in MP4_FORMATS }
  val is3gp = formats.any { it in THREE_GP_FORMATS }
  return when {
    (isMatroska || isWebM) && extension == "webm" || isWebM && !isMatroska ->
      PlaybackFormatBadge(
        "WebM",
        "codecs/webm.svg",
        BadgeArtwork.Original,
        darkAsset = "codecs/webm-dark.svg",
      )
    isMatroska ->
      PlaybackFormatBadge(
        "Matroska",
        "codecs/matroska.svg",
        BadgeArtwork.Original,
        darkAsset = "codecs/matroska-dark.svg",
      )
    isMov || isMp4 || is3gp ->
      // mpv can report the same comma-separated demuxer names for all three containers.
      when {
        extension == "mov" || extension == "qt" || isMov && !isMp4 && !is3gp ->
          PlaybackFormatBadge(
            "MOV",
            "codecs/mov.svg",
            lightTintArgb = 0xFF3E63A8,
            darkTintArgb = 0xFF8EB8FF,
          )
        extension in THREE_GP_FORMATS || is3gp && !isMp4 && !isMov ->
          PlaybackFormatBadge(
            "3GP",
            "codecs/3gp.svg",
            BadgeArtwork.Original,
            darkAsset = "codecs/3gp-dark.svg",
          )
        extension in MP4_FORMATS || isMp4 && !isMov && !is3gp ->
          PlaybackFormatBadge(
            "MP4",
            "codecs/mp4.svg",
            lightTintArgb = 0xFF0A66C2,
            darkTintArgb = 0xFF6BB7FF,
          )
        else -> null
      }
    "ogg" in formats || "ogv" in formats || "oga" in formats ->
      PlaybackFormatBadge(
        "Ogg",
        "codecs/ogg.svg",
        lightTintArgb = 0xFF3E4C5E,
        darkTintArgb = 0xFFD0DCEB,
      )
    "flac" in formats ->
      PlaybackFormatBadge(
        "FLAC",
        "codecs/flac.svg",
        BadgeArtwork.Original,
        darkAsset = "codecs/flac-dark.svg",
      )
    "avi" in formats ->
      PlaybackFormatBadge(
        "AVI",
        "codecs/avi.svg",
        lightTintArgb = 0xFF7A4B16,
        darkTintArgb = 0xFFF2B66D,
      )
    "mpegts" in formats || "mpeg-ts" in formats || "ts" in formats || "m2ts" in formats ->
      PlaybackFormatBadge(
        "MPEG-TS",
        "codecs/mpeg-ts.svg",
        lightTintArgb = 0xFF3B668C,
        darkTintArgb = 0xFF8AC4F5,
      )
    "flv" in formats || "flash video" in formats ->
      PlaybackFormatBadge(
        "FLV",
        "codecs/flv.svg",
        lightTintArgb = 0xFFB81D24,
        darkTintArgb = 0xFFFF7A80,
      )
    else -> null
  }
}

internal fun imageFormatBadge(format: String?): PlaybackFormatBadge? =
  when (format?.trim()?.lowercase(Locale.ROOT)?.removePrefix("image/")) {
    "jpeg", "jpg", "jfif" ->
      PlaybackFormatBadge(
        "JPEG",
        "images/jpeg.svg",
        lightTintArgb = 0xFF0F6D8C,
        darkTintArgb = 0xFF6FD3F2,
      )
    "png" ->
      PlaybackFormatBadge(
        "PNG",
        "images/png.svg",
        lightTintArgb = 0xFF4F3FB0,
        darkTintArgb = 0xFFB9ACFF,
      )
    "webp" ->
      PlaybackFormatBadge(
        "WebP",
        "images/webp.svg",
        BadgeArtwork.Original,
        darkAsset = "images/webp-dark.svg",
      )
    "heic", "heif", "vnd.android.heic" ->
      PlaybackFormatBadge(
        "HEIC",
        "images/heic.svg",
        lightTintArgb = 0xFF1A6499,
        darkTintArgb = 0xFF8FCFFF,
      )
    "avif" ->
      PlaybackFormatBadge(
        "AVIF",
        "images/avif.svg",
        BadgeArtwork.Original,
        preserveColors = true,
      )
    "gif" ->
      PlaybackFormatBadge(
        "GIF",
        "images/gif.svg",
        lightTintArgb = 0xFFA32D68,
        darkTintArgb = 0xFFFF9ACB,
      )
    "bmp", "x-ms-bmp", "bitmap" ->
      PlaybackFormatBadge(
        "BMP",
        "images/bmp.svg",
        lightTintArgb = 0xFF5F6C7D,
        darkTintArgb = 0xFFBBC7D6,
      )
    else -> null
  }

internal fun mimeTypeFormatBadge(mime: String?): PlaybackFormatBadge? =
  when (mime?.trim()?.lowercase(Locale.ROOT)) {
    "video/avc" -> videoCodecBadge("h264")
    "video/hevc" -> videoCodecBadge("hevc")
    "video/av01" -> videoCodecBadge("av1")
    "video/vvc" -> videoCodecBadge("vvc")
    "video/x-vnd.on2.vp9" -> videoCodecBadge("vp9")
    "video/x-vnd.on2.vp8" -> videoCodecBadge("vp8")
    "video/mp4v-es" -> videoCodecBadge("mpeg4")
    "video/3gpp" -> videoCodecBadge("h263")
    "video/mpeg2" -> videoCodecBadge("mpeg2video")
    "video/mpeg" -> videoCodecBadge("mpeg1video")
    "video/vc1", "video/x-ms-wmv", "video/wvc1" -> videoCodecBadge("vc1")
    "video/divx" -> videoCodecBadge("divx")
    "video/x-flv" -> videoCodecBadge("flv")
    "video/raw" -> videoCodecBadge("rawvideo")
    "video/mjpeg" -> videoCodecBadge("mjpeg")
    "video/dolby-vision" -> videoCodecBadge("dolby vision")
    "video/mp4" -> sourceBadge("mp4")
    "video/x-matroska" -> sourceBadge("matroska")
    "video/webm" -> sourceBadge("webm")
    "video/quicktime" -> sourceBadge("mov")
    "video/x-msvideo", "video/avi" -> sourceBadge("avi")
    "video/mp2t" -> sourceBadge("mpegts")
    "video/ogg" -> sourceBadge("ogg")
    "audio/mp4a-latm", "audio/aac", "audio/mp4" -> audioCodecBadge("AAC")
    "audio/mpeg" -> audioCodecBadge("MP3")
    "audio/mpeg-l2" -> audioCodecBadge("MP2")
    "audio/mpeg-l1" -> audioCodecBadge("MP1")
    "audio/flac", "audio/x-flac" -> audioCodecBadge("FLAC")
    "audio/opus" -> audioCodecBadge("OPUS")
    "audio/vorbis", "audio/ogg" -> audioCodecBadge("VORBIS")
    "audio/ac3" -> audioCodecBadge("DOLBY DIGITAL")
    "audio/eac3" -> audioCodecBadge("DOLBY DIGITAL PLUS")
    "audio/eac3-joc" -> audioCodecBadge("DOLBY ATMOS")
    "audio/ac4" -> audioCodecBadge("DOLBY AC-4")
    "audio/dts" -> audioCodecBadge("DTS")
    "audio/dts-hd" -> audioCodecBadge("DTS-HD")
    "audio/dts-uhd" -> audioCodecBadge("DTS:X")
    "audio/raw", "audio/x-wav", "audio/wav" -> audioCodecBadge("PCM")
    "audio/alac" -> audioCodecBadge("ALAC")
    "audio/amr-wb" -> audioCodecBadge("AMR-WB")
    "audio/3gpp", "audio/amr" -> audioCodecBadge("AMR-NB")
    "audio/g711-alaw", "audio/g711-mlaw" -> audioCodecBadge("G.711")
    "audio/gsm" -> audioCodecBadge("GSM")
    "audio/wma", "audio/x-ms-wma" -> audioCodecBadge("WMA")
    "audio/wma-lossless" -> audioCodecBadge("WMA LOSSLESS")
    "audio/truehd" -> audioCodecBadge("DOLBY TRUEHD")
    "audio/mhm1", "audio/mpegh" -> audioCodecBadge("MPEG-H")
    else -> imageFormatBadge(mime)
  }

private fun releaseTag(token: String) =
  Regex("""(?<![\p{L}\p{N}])(?:$token)(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE)

private val RELEASE_BADGES =
  listOf(
    releaseTag("remux|bdremux") to
      PlaybackFormatBadge(
        "Remux",
        "source/remux.svg",
        lightTintArgb = 0xFF536274,
        darkTintArgb = 0xFFC4CFDD,
      ),
    releaseTag("web[ ._-]?dl") to
      PlaybackFormatBadge(
        "WEB-DL",
        "source/web-dl.svg",
        lightTintArgb = 0xFF086DB2,
        darkTintArgb = 0xFF68BFFF,
      ),
    releaseTag("web[ ._-]?rip") to
      PlaybackFormatBadge(
        "WEBRip",
        "source/web-rip.svg",
        lightTintArgb = 0xFF007C8D,
        darkTintArgb = 0xFF61D8E5,
      ),
    releaseTag(
      "blu[ ._-]?ray|bdrip|brrip",
    ) to
      PlaybackFormatBadge(
        "Blu-ray",
        "source/blu-ray.svg",
        lightTintArgb = 0xFF0072B5,
        darkTintArgb = 0xFF38B6FF,
      ),
    releaseTag("hdtv") to
      PlaybackFormatBadge(
        "HDTV",
        "source/hdtv.svg",
        lightTintArgb = 0xFF405F9E,
        darkTintArgb = 0xFF91AEFF,
      ),
    releaseTag("cam(?:rip)?") to
      PlaybackFormatBadge(
        "CAM",
        "source/cam.svg",
        lightTintArgb = 0xFF9B4242,
        darkTintArgb = 0xFFFF9992,
      ),
    releaseTag("dvd[ ._-]?rip") to
      PlaybackFormatBadge(
        "DVDRip",
        "source/dvd-rip.svg",
        lightTintArgb = 0xFF80621E,
        darkTintArgb = 0xFFF0C66D,
      ),
    releaseTag("dvd[ ._-]?scr") to
      PlaybackFormatBadge(
        "DVDScr",
        "source/dvd-screener.svg",
        lightTintArgb = 0xFF865B22,
        darkTintArgb = 0xFFE9B96B,
      ),
    releaseTag("dvd[ ._-]?video") to
      PlaybackFormatBadge(
        "DVD Video",
        "source/dvd-video.svg",
        lightTintArgb = 0xFF536274,
        darkTintArgb = 0xFFC4CFDD,
      ),
    releaseTag("r5") to
      PlaybackFormatBadge(
        "R5",
        "source/r5.svg",
        lightTintArgb = 0xFF624AAB,
        darkTintArgb = 0xFFB8A2FF,
      ),
    releaseTag("seadex") to
      PlaybackFormatBadge(
        "SeaDex",
        "source/seadex.svg",
        lightTintArgb = 0xFF14786F,
        darkTintArgb = 0xFF74DCCF,
      ),
  )

private val HDR_METADATA_FIELDS = setOf("hdr_format", "hdr_format_commercial", "video_range_type")
private val AUDIO_FORMAT_METADATA_FIELDS =
  setOf(
    "format_commercial_ifany",
    "format_additionalfeatures",
    "format_additional_features",
    "format_profile",
    "codec_profile",
  )
private val HDR_SCENE_RETRY_DELAYS = listOf(150L, 350L, 750L, 1_500L)
private val HDR10_PLUS_SCENE_FIELDS = listOf("scene-max-r", "scene-max-g", "scene-max-b", "scene-avg")
private val PQ_TRANSFERS = setOf("pq", "smpte2084", "smpte-st-2084", "smpte st 2084")
private val HLG_TRANSFERS = setOf("hlg", "arib-std-b67", "arib std-b67")
private val DOLBY_VISION_TAG =
  Regex("""\bdolby[ ._-]*vision\b|\bdovi(?=\b|with)|\bdv(?:he|h1)\.\d{2}\b""", RegexOption.IGNORE_CASE)
private val HDR10_PLUS_TAG =
  Regex(
    """hdr[ ._-]?10(?:\s*\+|[ ._-]*plus\b)|\bst[ ._-]?2094(?:[ ._-]40|[ ._-]+app(?:lication)?[ ._-]+4)\b""",
    RegexOption.IGNORE_CASE,
  )
private val HDR10_TAG = Regex("""\bhdr[ ._-]?10\b""", RegexOption.IGNORE_CASE)
private val HDR_TAG = Regex("""\bhdr\b""", RegexOption.IGNORE_CASE)
private val HLG_TAG = Regex("""\bhlg\b""", RegexOption.IGNORE_CASE)
private val IMAX_ENHANCED = Regex("""\bimax[ ._-]+enhanced\b""", RegexOption.IGNORE_CASE)
private val IMAX_TAG = Regex("""\bimax\b""", RegexOption.IGNORE_CASE)
private val STEREOSCOPIC_MODES =
  setOf(
    "sbs2l",
    "sbs2r",
    "sbsl",
    "sbsr",
    "abl",
    "abr",
    "ab2l",
    "ab2r",
    "tbl",
    "tbr",
    "tb2l",
    "tb2r",
    "irl",
    "irr",
    "icl",
    "icr",
    "chl",
    "chr",
    "al",
    "ar",
    "ml",
    "mr",
  )
private val CAPTION_CODECS = setOf("eia_608", "eia_708", "cea_608", "cea_708")
private val SDH_TITLE = Regex("""\bSDH\b""", RegexOption.IGNORE_CASE)
private val TECHNICAL_NAME = Regex("[A-Za-z0-9_+.-]{1,18}")
private val EAC3_JOC_CODECS = setOf("eac3-joc", "eac3_joc", "e-ac-3-joc", "eac3joc")
private val ATMOS_CARRIER_CODECS = setOf("eac3", "e-ac-3", "truehd", "ac4")
private val DOLBY_ATMOS_TAG = Regex("""\b(?:atmos|joc)\b""", RegexOption.IGNORE_CASE)
private val DTS_X_PROFILE = Regex("""\bdts[ :_-]?x\b""", RegexOption.IGNORE_CASE)
private val DTS_X_IMAX = Regex("""\bdts[ :_-]?x[ ._-]+imax\b""", RegexOption.IGNORE_CASE)
private val NEGATED_AUDIO_FEATURE =
  Regex("""\b(?:no|non|not|without)[ ._-]+(?:dolby[ ._-]+)?(?:atmos|joc|dts[ :_-]?x)\b""", RegexOption.IGNORE_CASE)
private val CHANNEL_LAYOUT = Regex("""^\d{1,2}\.\d(?:\.\d{1,2})?(?=\(|\s|$)""")
private val SPEAKER_SEPARATOR = Regex("""[\s+-]+""")
private val HEIGHT_SPEAKER_POSITIONS =
  setOf("tc", "tfl", "tfc", "tfr", "tbl", "tbc", "tbr", "tsl", "tsr", "tcl", "tcr")
private val SPEAKER_POSITIONS =
  HEIGHT_SPEAKER_POSITIONS +
    setOf(
      "fl",
      "fr",
      "fc",
      "lfe",
      "lfe2",
      "bl",
      "br",
      "bc",
      "sl",
      "sr",
      "flc",
      "frc",
      "wl",
      "wr",
      "l",
      "r",
      "c",
      "ls",
      "rs",
      "lss",
      "rss",
      "lb",
      "rb",
      "cs",
      "lc",
      "rc",
      "lrs",
      "rrs",
      "lw",
      "rw",
    )
private val MP4_FORMATS = setOf("mp4", "m4v", "m4a")
private val THREE_GP_FORMATS = setOf("3gp", "3gpp", "3g2")
private val RESOLUTION_ASSETS =
  setOf(
    "4320p",
    "2160p",
    "1440p",
    "1200p",
    "1080p",
    "1024p",
    "900p",
    "720p",
    "576p",
    "540p",
    "480p",
    "360p",
    "240p",
    "144p",
  )
private val BIT_DEPTH_ASSETS = setOf(8, 9, 10, 11, 12, 13, 14, 15, 16, 18, 20, 24, 32, 48, 64)
private val CHANNEL_LAYOUT_ASSETS =
  setOf(
    "1.0",
    "2.0",
    "2.1",
    "3.0",
    "3.1",
    "4.0",
    "4.1",
    "5.0",
    "5.1",
    "5.1.2",
    "5.1.4",
    "6.0",
    "6.1",
    "7.0",
    "7.1",
    "7.1.2",
    "7.1.4",
    "9.1.4",
    "9.1.6",
  )
private val CHANNEL_COUNT_ASSETS = setOf("3", "4", "5", "6", "7", "8", "9", "10", "12", "16")
private val EIGHT_BIT_FORMATS =
  setOf("nv12", "nv21", "yuyv422", "uyvy422", "rgba", "bgra", "rgb24", "bgr24", "rgb0", "bgr0")
private val TEN_BIT_FORMATS = setOf("rgb30", "bgr30", "x2rgb10le", "x2bgr10le", "x2rgb10be", "x2bgr10be")
private val PLANAR_EIGHT_BIT = Regex("""(?:yuva?\d{3}p|yuvj\d{3}p|gbrap?|gray8|gray)""")
private val LISTED_BIT_DEPTH =
  Regex("""^(?:(?:yuva?\d{3}p|gbrap?|gray|xyz|p[024])0?)(9|10|12|14|16)(?:le|be)?$""")
