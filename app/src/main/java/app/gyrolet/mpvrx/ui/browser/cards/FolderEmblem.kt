// SPDX-License-Identifier: AGPL-3.0-or-later

package app.gyrolet.mpvrx.ui.browser.cards

import android.net.Uri
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import app.gyrolet.mpvrx.presentation.components.rememberAssetLogoPainter
import app.gyrolet.mpvrx.ui.icons.AppIcon
import app.gyrolet.mpvrx.ui.icons.Icon
import app.gyrolet.mpvrx.ui.icons.Icons
import app.gyrolet.mpvrx.utils.media.ScopedHiddenFolderScanner
import java.util.Locale

/** A well-known folder and the SVG (assets/folder_icons) drawn faintly over its folder icon. */
internal enum class FolderEmblem(
  asset: String,
) {
  Download("download"),
  Camera("camera"),
  Pictures("image"),
  Movies("movie"),
  Videos("video_library"),
  Tv("live_tv"),
  Music("music_note"),
  Documents("description"),
  Screenshots("screenshot"),
  ScreenRecordings("screen_record"),
  Recordings("mic"),
  Podcasts("podcasts"),
  Notifications("notifications"),
  Alarms("alarm"),
  Ringtones("phone_in_talk"),
  Audiobooks("headphones"),
  Bluetooth("bluetooth"),
  Gifs("gif_box"),
  Wallpapers("wallpaper"),
  Subtitles("subtitles"),
  Share("share"),
  Compressor("compress"),
  Android("android"),
  WhatsApp("whatsapp"),
  Telegram("telegram"),
  Instagram("instagram"),
  Facebook("facebook"),
  Messenger("messenger"),
  Snapchat("snapchat"),
  TikTok("tiktok"),
  X("x"),
  YouTube("youtube"),
  Discord("discord"),
  Reddit("reddit"),
  Signal("signal"),
  Viber("viber"),
  Pinterest("pinterest"),
  Threads("threads"),
  Line("line"),
  WeChat("wechat"),
  Spotify("spotify"),
  Vlc("vlc"),
  NewPipe("newpipe"),
  ;

  val assetPath = "folder_icons/$asset.svg"
}

/**
 * The emblem for a folder's own name, or else for the app folder holding it, so that
 * "WhatsApp Video/Sent" and "Android/media/com.whatsapp/WhatsApp/Media" are marked as WhatsApp too.
 * [path] may be a filesystem path or a Play Store folder grant.
 */
internal fun folderEmblemFor(
  name: String,
  path: String,
): FolderEmblem? {
  val localPath =
    if (path.startsWith("content://")) {
      runCatching { ScopedHiddenFolderScanner.localPathOf(Uri.parse(path)) }.getOrNull()
    } else {
      path
    }
  // Granted folders are named "Parent / Child"; only the folder's own name identifies it.
  val ownName = localPath?.substringAfterLast('/')?.takeIf(String::isNotBlank) ?: name.substringAfterLast(" / ")
  emblemForName(ownName)?.let { return it }
  if (!ownName.equals(name, ignoreCase = true)) emblemForName(name)?.let { return it }
  return localPath
    ?.trimEnd('/')
    ?.split('/')
    ?.dropLast(1)
    ?.asReversed()
    ?.take(MAX_APP_FOLDER_DEPTH)
    ?.firstNotNullOfOrNull(::appEmblemFor)
}

private fun emblemForName(name: String): FolderEmblem? =
  NAMED_FOLDERS[normalizedFolderName(name)] ?: appEmblemFor(name)

private fun appEmblemFor(segment: String): FolderEmblem? {
  APP_PACKAGES[segment.trim().lowercase(Locale.ROOT)]?.let { return it }
  val normalized = normalizedFolderName(segment)
  if (normalized.isEmpty()) return null
  return APP_NAMES[normalized] ?: APP_NAME_PREFIXES.firstOrNull { (prefix, _) -> normalized.startsWith(prefix) }?.second
}

private fun normalizedFolderName(name: String): String = name.lowercase(Locale.ROOT).filter(Char::isLetterOrDigit)

// A subfolder this many levels inside an app folder still belongs to it (Media/WhatsApp Video/Sent).
private const val MAX_APP_FOLDER_DEPTH = 6

private val NAMED_FOLDERS: Map<String, FolderEmblem> =
  buildMap {
    fun add(
      emblem: FolderEmblem,
      vararg names: String,
    ) = names.forEach { put(it, emblem) }
    add(
      FolderEmblem.Download,
      "download",
      "downloads",
      "downloaded",
      "mydownloads",
      "snaptube",
      "vidmate",
      "tubemate",
      "videoder",
      "ytdlnis",
      "seal",
      "adm",
      "idm",
      "1dm",
      "torrent",
      "torrents",
    )
    add(FolderEmblem.Camera, "dcim", "camera", "opencamera", "gcam", "cameraroll", "mpvsnaps", "snapshots")
    add(FolderEmblem.Pictures, "pictures", "picture", "photos", "photo", "images", "image", "gallery")
    add(FolderEmblem.Movies, "movies", "movie", "films", "film")
    add(FolderEmblem.Videos, "videos", "video", "myvideos", "clips", "videoclips")
    add(FolderEmblem.Tv, "tvshows", "tvseries", "series", "shows", "tv")
    add(FolderEmblem.Music, "music", "songs", "audio", "mp3", "mymusic")
    add(FolderEmblem.Documents, "documents", "document", "docs")
    add(FolderEmblem.Screenshots, "screenshots", "screenshot")
    add(
      FolderEmblem.ScreenRecordings,
      "screenrecordings",
      "screenrecording",
      "screenrecorder",
      "screenrecord",
      "screenrecords",
      "screencasts",
      "screencast",
    )
    add(
      FolderEmblem.Recordings,
      "recordings",
      "recording",
      "recorder",
      "soundrecordings",
      "soundrecorder",
      "voicerecorder",
      "voicerecordings",
      "callrecordings",
      "callrecording",
      "callrecorder",
      "voicenotes",
      "audiorecordings",
      "audiorecorder",
    )
    add(FolderEmblem.Podcasts, "podcasts", "podcast")
    add(FolderEmblem.Notifications, "notifications")
    add(FolderEmblem.Alarms, "alarms")
    add(FolderEmblem.Ringtones, "ringtones", "ringtone")
    add(FolderEmblem.Audiobooks, "audiobooks", "audiobook")
    add(FolderEmblem.Bluetooth, "bluetooth")
    add(FolderEmblem.Gifs, "gifs", "gif", "animatedgifs")
    add(FolderEmblem.Wallpapers, "wallpapers", "wallpaper")
    add(FolderEmblem.Subtitles, "subtitles", "subtitle", "subs")
    add(FolderEmblem.Share, "shareit", "xender", "quickshare", "nearbyshare")
    add(FolderEmblem.Compressor, "compressor")
    add(FolderEmblem.Android, "android")
  }

// Android/media and Android/data hold app folders under their package names.
private val APP_PACKAGES: Map<String, FolderEmblem> =
  mapOf(
    "com.whatsapp" to FolderEmblem.WhatsApp,
    "com.whatsapp.w4b" to FolderEmblem.WhatsApp,
    "org.telegram.messenger" to FolderEmblem.Telegram,
    "org.telegram.messenger.web" to FolderEmblem.Telegram,
    "org.telegram.plus" to FolderEmblem.Telegram,
    "org.thunderdog.challegram" to FolderEmblem.Telegram,
    "com.instagram.android" to FolderEmblem.Instagram,
    "com.facebook.katana" to FolderEmblem.Facebook,
    "com.facebook.lite" to FolderEmblem.Facebook,
    "com.facebook.orca" to FolderEmblem.Messenger,
    "com.facebook.mlite" to FolderEmblem.Messenger,
    "com.snapchat.android" to FolderEmblem.Snapchat,
    "com.zhiliaoapp.musically" to FolderEmblem.TikTok,
    "com.ss.android.ugc.trill" to FolderEmblem.TikTok,
    "com.twitter.android" to FolderEmblem.X,
    "com.google.android.youtube" to FolderEmblem.YouTube,
    "com.discord" to FolderEmblem.Discord,
    "com.reddit.frontpage" to FolderEmblem.Reddit,
    "org.thoughtcrime.securesms" to FolderEmblem.Signal,
    "com.viber.voip" to FolderEmblem.Viber,
    "com.pinterest" to FolderEmblem.Pinterest,
    "com.instagram.barcelona" to FolderEmblem.Threads,
    "jp.naver.line.android" to FolderEmblem.Line,
    "com.tencent.mm" to FolderEmblem.WeChat,
    "com.spotify.music" to FolderEmblem.Spotify,
    "org.videolan.vlc" to FolderEmblem.Vlc,
    "org.schabi.newpipe" to FolderEmblem.NewPipe,
  )

// Short or everyday words name an app only when they are the whole folder name.
private val APP_NAMES: Map<String, FolderEmblem> =
  mapOf(
    "signal" to FolderEmblem.Signal,
    "threads" to FolderEmblem.Threads,
    "line" to FolderEmblem.Line,
    "weixin" to FolderEmblem.WeChat,
    "spotify" to FolderEmblem.Spotify,
    "vlc" to FolderEmblem.Vlc,
  )

// "WhatsApp Video", "Telegram Documents", "Instagram Reels"...
private val APP_NAME_PREFIXES: List<Pair<String, FolderEmblem>> =
  listOf(
    "whatsapp" to FolderEmblem.WhatsApp,
    "gbwhatsapp" to FolderEmblem.WhatsApp,
    "telegram" to FolderEmblem.Telegram,
    "instagram" to FolderEmblem.Instagram,
    "facebook" to FolderEmblem.Facebook,
    "messenger" to FolderEmblem.Messenger,
    "snapchat" to FolderEmblem.Snapchat,
    "tiktok" to FolderEmblem.TikTok,
    "twitter" to FolderEmblem.X,
    "youtube" to FolderEmblem.YouTube,
    "discord" to FolderEmblem.Discord,
    "reddit" to FolderEmblem.Reddit,
    "viber" to FolderEmblem.Viber,
    "pinterest" to FolderEmblem.Pinterest,
    "wechat" to FolderEmblem.WeChat,
    "newpipe" to FolderEmblem.NewPipe,
  )

/**
 * The folder glyph shown when a folder has no thumbnail. Unless [customIcon] replaces it, a folder
 * with a well-known name carries its emblem, centred on the folder body at low opacity.
 */
@Composable
internal fun FolderPlaceholderIcon(
  name: String,
  path: String,
  customIcon: AppIcon?,
  contentDescription: String?,
  tint: Color,
  modifier: Modifier = Modifier,
) {
  val emblem = remember(name, path, customIcon) { if (customIcon == null) folderEmblemFor(name, path) else null }
  val painter = emblem?.let { rememberAssetLogoPainter(it.assetPath) }
  val emblemColor = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = EMBLEM_ALPHA)
  val emblemFilter = remember(emblemColor) { ColorFilter.tint(emblemColor) }
  Icon(
    customIcon ?: Icons.RoundedFilled.Folder,
    contentDescription = contentDescription,
    modifier =
      if (painter == null) {
        modifier
      } else {
        modifier.drawWithContent {
          drawContent()
          drawFolderEmblem(painter, emblemFilter)
        }
      },
    tint = tint,
  )
}

private fun DrawScope.drawFolderEmblem(
  painter: Painter,
  colorFilter: ColorFilter,
) {
  // The 24-unit folder glyph is fitted, centred, into this box.
  val side = minOf(size.width, size.height)
  val intrinsic = painter.intrinsicSize
  if (side <= 0f || intrinsic.width <= 0f || intrinsic.height <= 0f) return
  val limit = side * EMBLEM_SCALE
  val scale = minOf(limit / intrinsic.width, limit / intrinsic.height)
  val width = intrinsic.width * scale
  val height = intrinsic.height * scale
  translate(
    left = (size.width - width) / 2f,
    top = (size.height - height) / 2f + side * EMBLEM_BODY_OFFSET,
  ) {
    with(painter) { draw(Size(width, height), colorFilter = colorFilter) }
  }
}

private const val EMBLEM_SCALE = 0.34f
private const val EMBLEM_ALPHA = 0.38f

// The folder's tab takes the top of the glyph, so its body is centred one unit below the middle.
private const val EMBLEM_BODY_OFFSET = 1f / 24f
