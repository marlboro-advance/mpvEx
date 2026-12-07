// SPDX-License-Identifier: AGPL-3.0-or-later
package app.gyrolet.mpvrx.ui.player

import android.content.Context
import android.net.Uri
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.annotation.StringRes
import app.gyrolet.mpvrx.R
import app.gyrolet.mpvrx.domain.network.NetworkPlaybackUri
import app.gyrolet.mpvrx.utils.media.fileExtension
import `is`.xyz.mpv.MPVNode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.roundToInt

internal data class AudioInfoFact(
  @StringRes val label: Int,
  val value: String,
  val emphasized: Boolean = false,
)

internal data class AudioInfoSection(
  @StringRes val title: Int,
  val facts: List<AudioInfoFact>,
)

internal data class AudioAnalysisInput(
  val source: String,
  val trackOrdinal: Int,
  val durationSeconds: Double?,
  val checkHighResolution: Boolean,
)

internal data class AudioInfoReport(
  val quality: AudioQuality,
  val sections: List<AudioInfoSection>,
  val output: List<AudioInfoFact>,
  val metadata: AudioInfoSection?,
  val analysisInput: AudioAnalysisInput?,
)

internal suspend fun readAudioInfoReport(
  context: Context,
  playback: PlaybackSessionState,
): AudioInfoReport? =
  withContext(Dispatchers.IO) {
    PlaybackSession.readLoadedMedia(playback.generation) { reader ->
      reader.audioInfoReport(context, playback.currentItem)
    }
  }

private fun PlaybackSession.PropertyReader.audioInfoReport(
  context: Context,
  item: PlaybackItem?,
): AudioInfoReport? {
  val track = node("current-tracks/audio")?.asMap() ?: return null
  val trackId = track["id"]?.asInt()?.takeIf { it > 0 } ?: return null
  val external = (track["external"] as? MPVNode.BooleanNode)?.value == true
  val path = (if (external) track.text("external-filename") else item?.originalUri ?: string("path")).orEmpty()
  val uri = Uri.parse(path)
  val scheme = uri.scheme?.lowercase(Locale.ROOT)
  val localPath =
    when (scheme) {
      null -> path.takeIf { it.startsWith('/') }
      "file" -> uri.path
      else -> null
    }
  val localSource = localPath != null || scheme == "content"
  val tracks =
    node("track-list")
      ?.asArray()
      .orEmpty()
      .filter { it["type"]?.asString() == "audio" && (it["external"] as? MPVNode.BooleanNode)?.value != true }
  val trackTags = track["metadata"]?.asMap().orEmpty().tags()
  val fileTags = if (external) emptyMap() else node("metadata")?.asMap().orEmpty().tags()

  fun tag(vararg names: String): String? = names.firstNotNullOfOrNull { trackTags[it] ?: fileTags[it] }

  val decoded = node("audio-params")?.asMap().orEmpty()
  val output = node("audio-out-params")?.asMap().orEmpty()
  val codec = track.text("codec")
  val sourceRate = track.positiveInt("demux-samplerate") ?: decoded.positiveInt("samplerate")
  val channels = track.positiveInt("demux-channel-count") ?: decoded.positiveInt("channel-count")
  val duration =
    if (external) {
      null
    } else {
      double("duration")?.takeIf { it.isFinite() && it > 0 }
        ?: item?.durationSeconds?.takeIf { it > 0 }?.toDouble()
    }
  val format =
    resolveAudioFormatInfo(
      codec = codec,
      profile = track.text("codec-profile"),
      sampleRate = sourceRate,
      bitsPerSample =
        if (tracks.size <= 1 || external) tag("bits_per_sample", "bits_per_raw_sample", "bit_depth") else null,
      bitrate = track["demux-bitrate"]?.asInt()?.takeIf { it > 0 } ?: track["hls-bitrate"]?.asInt(),
      trackMetadata = trackTags,
    )
  val quality = format?.quality ?: AudioQuality.Unknown
  val bits = format?.sourceBitDepth
  val bitrate = format?.bitrate
  val pcmRate =
    if (sourceRate != null && channels != null && bits != null) {
      sourceRate.toLong() * channels * bits
    } else {
      null
    }
  val fileSize =
    if (external) {
      null
    } else {
      item?.networkSource?.fileSize?.takeIf { it > 0 } ?: double("file-size")?.toLong()?.takeIf { it > 0 }
    }
  val sourceFormat =
    path.fileExtension().takeIf { it.length in 1..8 && it.all(Char::isLetterOrDigit) }
      ?: string("file-format").takeUnless { external }
  val source =
    buildList {
      addFact(R.string.audio_info_quality, context.getString(quality.labelRes), emphasized = true)
      addFact(R.string.media_info_stat_format, sourceFormat?.uppercase(Locale.ROOT))
      addFact(R.string.audio_info_codec, format?.codecLabel)
      addFact(R.string.media_info_stat_sample_rate, sourceRate?.let { context.audioInfoKhz(it.toDouble()) })
      addFact(R.string.media_info_stat_bit_depth, bits?.let { context.getString(R.string.audio_info_bits, it) })
      addFact(
        R.string.media_info_stat_channels,
        track.text("demux-channels") ?: context.audioInfoChannels(decoded, channels),
      )
      addFact(R.string.ui_bitrate, bitrate?.let { context.audioInfoKbps(it) })
      addFact(R.string.ui_duration, duration?.toLong()?.let(DateUtils::formatElapsedTime))
      addFact(R.string.ui_file_size, fileSize?.let { Formatter.formatFileSize(context, it) })
      if (bitrate != null && pcmRate != null) {
        val ratio = context.audioInfoNumber(bitrate.toDouble() * 100 / pcmRate, 1)
        addFact(R.string.audio_info_compression, context.getString(R.string.audio_info_pcm_percent, ratio))
      }
      val location =
        when {
          localPath != null -> R.string.audio_info_local_file
          scheme == "content" -> R.string.audio_info_android_file
          !external && item?.networkSource != null || scheme == NetworkPlaybackUri.SCHEME ->
            R.string.audio_info_network_file
          path.isNotBlank() -> R.string.audio_info_stream
          else -> null
        }
      addFact(R.string.audio_info_location, location?.let { context.getString(it) })
      // Only report a filesystem path. Stream URLs can contain credentials or one-shot tokens.
      addFact(R.string.media_info_file_path, localPath)
    }
  val signal =
    buildList {
      addFact(R.string.audio_info_pcm_rate, pcmRate?.let { context.audioInfoKbps(it) })
      addFact(
        R.string.audio_info_frequency_range,
        sourceRate?.let { context.getString(R.string.audio_info_nyquist, context.audioInfoKhz(it / 2.0)) },
      )
      addFact(
        R.string.audio_info_bit_depth_range,
        bits?.let { context.getString(R.string.audio_info_db, context.audioInfoNumber((6.02 * it).roundToInt())) },
      )
    }
  val filters =
    node("af")
      ?.asArray()
      ?.filterNot { (it["enabled"] as? MPVNode.BooleanNode)?.value == false }
  val filterNames = filters?.mapNotNull { it["name"]?.asString() }.orEmpty()
  val loudness =
    buildList {
      fun replayGain(
        @StringRes label: Int,
        key: String,
        isPeak: Boolean = false,
      ) {
        val number =
          track[key]?.asDouble()
            ?: tag(key.replace('-', '_'), key)?.let { value ->
              value
                .lowercase(Locale.ROOT)
                .removeSuffix("db")
                .trim()
                .toDoubleOrNull()
            }
        val db = number?.takeIf { it.isFinite() && (!isPeak || it > 0) }?.let { if (isPeak) 20 * log10(it) else it }
        addFact(
          label,
          db?.let {
            val value = context.audioInfoNumber(it, 2)
            context.getString(if (isPeak) R.string.audio_info_dbfs else R.string.audio_info_db, value)
          },
        )
      }
      replayGain(R.string.audio_info_track_gain, "replaygain-track-gain")
      replayGain(R.string.audio_info_track_peak, "replaygain-track-peak", isPeak = true)
      replayGain(R.string.audio_info_album_gain, "replaygain-album-gain")
      replayGain(R.string.audio_info_album_peak, "replaygain-album-peak", isPeak = true)
      if (isEmpty()) addFact(R.string.audio_info_replaygain, context.getString(R.string.audio_info_no_gain_tags))
      filters?.let {
        val enabled = filterNames.any { name -> name == "dynaudnorm" || name == "loudnorm" }
        addFact(R.string.pref_audio_volume_normalization_title, context.getString(audioInfoEnabledLabel(enabled)))
      }
    }
  val outputRate = output.positiveInt("samplerate")
  val outputFormat = output.text("format")
  val passthrough = outputFormat?.startsWith("spdif") == true
  val processing =
    buildList {
      addFact(R.string.audio_info_engine, context.getString(R.string.audio_info_engine_mpv))
      addFact(R.string.audio_info_decoder, track.text("decoder-desc") ?: track.text("decoder"))
      filters?.let {
        val enabled =
          filters.any { filter ->
            val name = filter["name"]?.asString().orEmpty()
            name in equalizerFilters ||
              filter["params"]?.asMap()?.values.orEmpty().any { value ->
                val argument = value.asString().orEmpty()
                equalizerFilters.any { argument.contains("$it=") }
              }
          }
        addFact(R.string.btn_label_equalizer, context.getString(audioInfoEnabledLabel(enabled)))
        addFact(R.string.audio_info_filters, filterNames.distinct().joinToString(", "))
      }
      val speed = double("speed")?.takeIf { it.isFinite() && it > 0 }
      if (speed != null && abs(speed - 1.0) > 0.001) {
        val value = context.getString(R.string.audio_info_speed_value, context.audioInfoNumber(speed, 3))
        addFact(R.string.ui_playback_speed, value)
      }
      if (outputFormat != null) {
        addFact(R.string.pref_audio_passthrough_title, context.getString(audioInfoEnabledLabel(passthrough)))
      }
      val decodedRate = decoded.positiveInt("samplerate")
      if (!passthrough && decodedRate != null && outputRate != null && decodedRate != outputRate) {
        addFact(
          R.string.audio_info_mpv_resampling,
          context.getString(
            R.string.audio_info_rate_change,
            context.audioInfoKhz(decodedRate.toDouble()),
            context.audioInfoKhz(outputRate.toDouble()),
          ),
        )
      }
      addFact(R.string.audio_info_bit_perfect, context.getString(R.string.audio_info_bit_perfect_unverified))
    }
  val outputFacts =
    buildList {
      addFact(R.string.audio_info_output_driver, string("current-ao"))
      addFact(R.string.audio_info_mpv_output_rate, outputRate?.let { context.audioInfoKhz(it.toDouble()) })
      addFact(R.string.audio_info_mpv_output_format, outputFormat)
      addFact(R.string.audio_info_mpv_output_channels, context.audioInfoChannels(output))
    }
  val metadata =
    buildList {
      val mainItem = item.takeUnless { external }
      addFact(
        R.string.audio_info_track_title,
        tag("title") ?: mainItem?.title ?: if (external) track.text("title") else string("media-title"),
      )
      addFact(R.string.audio_info_artist, tag("artist") ?: mainItem?.artist)
      addFact(R.string.audio_info_album, tag("album"))
      addFact(R.string.audio_info_album_artist, tag("album_artist", "albumartist", "album artist"))
      addFact(R.string.audio_info_genre, tag("genre"))
      addFact(R.string.audio_info_composer, tag("composer"))
      addFact(R.string.audio_info_date, tag("date", "year"))
      addFact(R.string.audio_info_track_number, tag("track", "tracknumber", "track_number"))
      addFact(R.string.audio_info_disc_number, tag("disc", "discnumber", "disc_number", "disk"))
      addFact(R.string.audio_info_isrc, tag("isrc"))
      addFact(R.string.audio_info_label, tag("label", "publisher", "organization", "record_label"))
      addFact(R.string.audio_info_copyright, tag("copyright"))
    }
  val ordinal = if (external) 0 else tracks.indexOfFirst { it["id"]?.asInt() == trackId }
  val analysisInput =
    if (localSource && ordinal >= 0) {
      AudioAnalysisInput(
        source = path,
        trackOrdinal = ordinal,
        durationSeconds = duration,
        checkHighResolution = codec == "flac" || sourceFormat.equals("wav", ignoreCase = true),
      )
    } else {
      null
    }
  return AudioInfoReport(
    quality = quality,
    sections =
      listOf(
        AudioInfoSection(R.string.audio_info_source, source),
        AudioInfoSection(R.string.audio_info_signal, signal),
        AudioInfoSection(R.string.audio_info_loudness, loudness),
        AudioInfoSection(R.string.audio_info_processing, processing),
      ).filter { it.facts.isNotEmpty() },
    output = outputFacts,
    metadata = AudioInfoSection(R.string.audio_info_metadata, metadata).takeIf { metadata.isNotEmpty() },
    analysisInput = analysisInput,
  )
}

private val equalizerFilters = setOf("equalizer", "bass", "treble", "firequalizer", "anequalizer", "superequalizer")

private fun Map<String, MPVNode>.text(key: String): String? = get(key)?.asString()?.trim()?.takeIf(String::isNotEmpty)

private fun Map<String, MPVNode>.positiveInt(key: String): Int? =
  get(key)?.asInt()?.takeIf { it in 1..Int.MAX_VALUE.toLong() }?.toInt()

private fun Map<String, MPVNode>.tags(): Map<String, String> =
  entries
    .mapNotNull { (key, value) ->
      value
        .asString()
        ?.trim()
        ?.takeIf(String::isNotEmpty)
        ?.let { key.lowercase(Locale.ROOT) to it }
    }.toMap()

private fun Context.audioInfoChannels(
  params: Map<String, MPVNode>,
  count: Int? = params.positiveInt("channel-count"),
): String? =
  params.text("hr-channels") ?: params.text("channels") ?: count?.let {
    resources.getQuantityString(R.plurals.audio_info_channel_count, it, it)
  }

private fun audioInfoEnabledLabel(enabled: Boolean): Int =
  if (enabled) R.string.audio_info_on else R.string.player_sheets_off

internal fun MutableList<AudioInfoFact>.addFact(
  @StringRes label: Int,
  value: String?,
  emphasized: Boolean = false,
) {
  value?.trim()?.takeIf(String::isNotEmpty)?.let { add(AudioInfoFact(label, it, emphasized)) }
}

internal fun Context.audioInfoNumber(
  value: Number,
  fractionDigits: Int = 0,
): String =
  NumberFormat
    .getNumberInstance(resources.configuration.locales[0] ?: Locale.getDefault())
    .apply { maximumFractionDigits = fractionDigits }
    .format(value)

internal fun Context.audioInfoKhz(rate: Double): String =
  getString(R.string.audio_info_khz, audioInfoNumber(rate / 1_000, 3))

private fun Context.audioInfoKbps(rate: Long): String =
  getString(R.string.audio_info_kbps, audioInfoNumber(rate / 1_000.0, 1))
