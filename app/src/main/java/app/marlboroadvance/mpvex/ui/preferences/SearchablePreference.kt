package app.marlboroadvance.mpvex.ui.preferences

import androidx.annotation.StringRes
import app.marlboroadvance.mpvex.R
import app.marlboroadvance.mpvex.presentation.Screen

/** Represents a searchable setting. */
data class SearchablePreference(
  @StringRes val titleRes: Int? = null,
  val title: String? = null,
  @StringRes val summaryRes: Int? = null,
  val summary: String? = null,
  val keywords: List<String> = emptyList(),
  val category: String,
  val screen: Screen,
)

object SearchablePreferences {
  val allPreferences: List<SearchablePreference> by lazy {
    buildList {
      add(SearchablePreference(title = "Connections", summary = "TMDB API key, metadata, posters, and ratings", keywords = listOf("TMDB", "metadata", "API", "key", "poster", "artwork", "movie", "show"), category = "Connections", screen = ConnectionsScreen))
      add(SearchablePreference(titleRes = R.string.pref_appearance_title, summaryRes = R.string.pref_appearance_summary, keywords = listOf("theme", "dark", "light", "amoled", "material you", "color", "appearance"), category = "Appearance", screen = AppearancePreferencesScreen))
      add(SearchablePreference(titleRes = R.string.pref_layout_title, summaryRes = R.string.pref_layout_summary, keywords = listOf("layout", "controls", "buttons", "player", "customize", "arrange"), category = "Appearance", screen = PlayerControlsPreferencesScreen))
      add(SearchablePreference(titleRes = R.string.pref_player, summaryRes = R.string.pref_player_summary, keywords = listOf("player", "orientation", "gestures", "controls", "playback"), category = "Player", screen = PlayerPreferencesScreen))
      add(SearchablePreference(titleRes = R.string.pref_gesture, summaryRes = R.string.pref_gesture_summary, keywords = listOf("gesture", "double tap", "swipe", "touch"), category = "Gestures", screen = GesturePreferencesScreen))
      add(SearchablePreference(titleRes = R.string.pref_folders_title, summaryRes = R.string.pref_folders_summary, keywords = listOf("folders", "blacklist", "hide", "exclude"), category = "Folders", screen = FoldersPreferencesScreen))
      add(SearchablePreference(titleRes = R.string.pref_decoder, summaryRes = R.string.pref_decoder_summary, keywords = listOf("decoder", "hardware", "gpu", "video"), category = "Decoder", screen = DecoderPreferencesScreen))
      add(SearchablePreference(titleRes = R.string.pref_subtitles, summaryRes = R.string.pref_subtitles_summary, keywords = listOf("subtitles", "subs", "language", "fonts"), category = "Subtitles", screen = SubtitlesPreferencesScreen))
      add(SearchablePreference(titleRes = R.string.pref_audio, summaryRes = R.string.pref_audio_summary, keywords = listOf("audio", "language", "channels", "sound"), category = "Audio", screen = AudioPreferencesScreen))
      add(SearchablePreference(titleRes = R.string.pref_advanced, summaryRes = R.string.pref_advanced_summary, keywords = listOf("advanced", "mpv", "config", "logs", "debug"), category = "Advanced", screen = AdvancedPreferencesScreen))
      add(SearchablePreference(titleRes = R.string.pref_about_title, summaryRes = R.string.pref_about_summary, keywords = listOf("about", "version", "licenses", "info"), category = "About", screen = AboutScreen))
    }
  }

  fun search(query: String, getStringRes: (Int) -> String): List<SearchablePreference> {
    if (query.isBlank()) return emptyList()
    val normalizedQuery = query.lowercase().trim()
    return allPreferences.filter { pref ->
      val title = (pref.titleRes?.let(getStringRes) ?: pref.title.orEmpty()).lowercase()
      val summary = (pref.summaryRes?.let(getStringRes) ?: pref.summary.orEmpty()).lowercase()
      title.contains(normalizedQuery) || summary.contains(normalizedQuery) ||
        pref.keywords.joinToString(" ").lowercase().contains(normalizedQuery) ||
        pref.category.lowercase().contains(normalizedQuery)
    }
  }
}
