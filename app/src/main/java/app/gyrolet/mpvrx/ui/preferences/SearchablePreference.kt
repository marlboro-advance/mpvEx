/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.ui.preferences

import androidx.annotation.StringRes
import app.gyrolet.mpvrx.R
import app.gyrolet.mpvrx.domain.motion.MotionInterpolation
import app.gyrolet.mpvrx.presentation.Screen
import app.gyrolet.mpvrx.ui.background.BackgroundType
import app.gyrolet.mpvrx.ui.background.RandomInterval
import app.gyrolet.mpvrx.ui.browser.music.MusicTab
import app.gyrolet.mpvrx.ui.securefolder.SecureFolderSettingsScreen
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.min

/**
 * Represents a searchable preference item.
 * Used to index all preferences for the settings search feature.
 */
data class SearchablePreference(
  @StringRes val titleRes: Int? = null,
  val title: String? = null,
  @StringRes val summaryRes: Int? = null,
  val summary: String? = null,
  val keywords: List<String> = emptyList(),
  val category: String,
  val screen: Screen,
  @StringRes val targetRes: Int? = null,
  val anchorItemIndex: Int? = null,
)

data class SettingsSearchResult(
  val preference: SearchablePreference,
  val titleMatchIndices: Set<Int>,
  val score: Int,
)

private data class SearchEntrySpec(
  @StringRes val titleRes: Int,
  val keywords: List<String>,
  @StringRes val targetRes: Int? = null,
)

private fun MutableList<SearchablePreference>.addSearchEntries(
  category: String,
  screen: Screen,
  anchorItemIndex: Int,
  vararg entries: SearchEntrySpec,
) {
  entries.forEach { entry ->
    add(
      SearchablePreference(
        titleRes = entry.titleRes,
        keywords = entry.keywords,
        category = category,
        screen = screen,
        targetRes = entry.targetRes,
        anchorItemIndex = anchorItemIndex,
      ),
    )
  }
}

/**
 * All searchable preferences indexed for settings search.
 */
object SearchablePreferences {
  private val staticPreferences: List<SearchablePreference> =
    buildList {
      // Appearance preferences
      add(
        SearchablePreference(
          titleRes = R.string.pref_appearance_title,
          summaryRes = R.string.pref_appearance_summary,
          keywords = listOf("theme", "dark", "light", "amoled", "material you", "color", "appearance"),
          category = "Appearance",
          screen = AppearancePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_appearance_amoled_mode_title,
          summaryRes = R.string.pref_appearance_amoled_mode_summary,
          keywords = listOf("amoled", "black", "dark", "oled", "pure black"),
          category = "Appearance",
          screen = AppearancePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_appearance_liquid_glass_title,
          summaryRes = R.string.pref_appearance_liquid_glass_summary,
          keywords = listOf("liquid glass", "glass", "blur", "translucent", "navigation", "seekbar", "switch"),
          category = "Appearance",
          screen = LiquidGlassPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_liquid_glass_in_hdr_title,
          summaryRes = R.string.pref_liquid_glass_in_hdr_summary,
          keywords = listOf("hdr", "liquid glass", "textureview", "surfaceview", "player controls", "sdr"),
          category = "Appearance",
          screen = LiquidGlassPreferencesScreen,
        ),
      )
      listOf(
        R.string.pref_liquid_glass_opacity to listOf("opacity", "transparency", "backdrop"),
        R.string.pref_liquid_glass_frost to listOf("frost", "blur", "frosted"),
        R.string.pref_liquid_glass_refraction_height to listOf("refraction", "lens", "edge", "width"),
        R.string.pref_liquid_glass_refraction_amount to listOf("refraction", "lens", "strength"),
        R.string.pref_liquid_glass_depth to listOf("depth", "lens"),
        R.string.pref_liquid_glass_chromatic to listOf("chromatic", "aberration", "dispersion", "rainbow"),
        R.string.pref_liquid_glass_vibrancy to listOf("vibrancy", "color"),
        R.string.player_sheets_filters_Saturation to listOf("saturation", "color"),
        R.string.player_sheets_filters_brightness to listOf("brightness", "color"),
        R.string.player_sheets_filters_contrast to listOf("contrast", "color"),
        R.string.pref_liquid_glass_highlight_style to listOf("highlight", "style", "ambient", "plain"),
        R.string.pref_liquid_glass_highlight_strength to listOf("highlight", "strength"),
        R.string.pref_liquid_glass_highlight_width to listOf("highlight", "width", "rim"),
        R.string.pref_liquid_glass_highlight_blur to listOf("highlight", "blur", "softness"),
      ).forEach { (titleRes, keywords) ->
        add(
          SearchablePreference(
            titleRes = titleRes,
            keywords = listOf("liquid glass", "kyant") + keywords,
            category = "Appearance",
            screen = LiquidGlassPreferencesScreen,
            targetRes = titleRes,
          ),
        )
      }
      add(
        SearchablePreference(
          titleRes = R.string.pref_appearance_app_font_title,
          summaryRes = R.string.pref_appearance_app_font_summary_search,
          keywords =
            listOf(
              "font",
              "system",
              "typeface",
              "google sans",
              "google fonts",
              "download",
              "ui",
              "appearance",
            ),
          category = "Appearance",
          screen = AppearancePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_appearance_ui_scale_title,
          summaryRes = R.string.pref_appearance_ui_scale_summary,
          keywords = listOf("scale", "size", "zoom", "ui", "display", "appearance"),
          category = "Appearance",
          screen = AppearancePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_appearance_show_unplayed_old_video_label_title,
          summaryRes = R.string.pref_appearance_show_unplayed_old_video_label_summary,
          keywords = listOf("unplayed", "old", "label", "video", "new", "indicator"),
          category = "Appearance",
          screen = AppearancePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_appearance_unplayed_old_video_days_title,
          keywords = listOf("days", "old", "video", "threshold", "time"),
          category = "Appearance",
          screen = AppearancePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_appearance_auto_scroll_title,
          summaryRes = R.string.pref_appearance_auto_scroll_summary,
          keywords = listOf("scroll", "auto", "last played", "resume", "position"),
          category = "Appearance",
          screen = AppearancePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_appearance_show_video_thumbnails_title,
          summaryRes = R.string.pref_appearance_show_video_thumbnails_summary,
          keywords = listOf("thumbnail", "thumbnails", "preview", "poster", "video"),
          category = "Appearance",
          screen = AppearancePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_appearance_thumbnail_generator_title,
          summaryRes = R.string.pref_appearance_thumbnail_generator_summary,
          keywords =
            listOf(
              "thumbnail",
              "generator",
              "auto",
              "default",
              "fallback",
              "native",
              "mediastore",
              "android",
              "system",
              "preview",
              "hidden",
            ),
          category = "Appearance",
          screen = AppearancePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_appearance_thumbnail_generation_title,
          summaryRes = R.string.pref_appearance_thumbnail_generation_summary,
          keywords =
            listOf(
              "thumbnail",
              "generation",
              "frame",
              "hybrid",
              "first frame",
              "embedded",
              "slider",
              "percentage",
              "preview",
            ),
          category = "Appearance",
          screen = AppearancePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_gesture_tap_thumbnail_to_select_title,
          summaryRes = R.string.pref_gesture_tap_thumbnail_to_select_summary,
          keywords = listOf("thumbnail", "selection", "select", "tap", "gesture"),
          category = "Appearance",
          screen = AppearancePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_appearance_show_network_thumbnails_title,
          summaryRes = R.string.pref_appearance_show_network_thumbnails_summary,
          keywords = listOf("network", "thumbnail", "stream", "preview", "images"),
          category = "Appearance",
          screen = AppearancePreferencesScreen,
        ),
      )
      // Layout preferences
      add(
        SearchablePreference(
          titleRes = R.string.pref_layout_title,
          summaryRes = R.string.pref_layout_summary,
          keywords = listOf("layout", "controls", "buttons", "player", "customize", "arrange"),
          category = "Appearance",
          screen = PlayerControlsPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_layout_top_right_controls,
          keywords = listOf("controls", "top", "right", "landscape", "buttons"),
          category = "Appearance",
          screen = PlayerControlsPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_layout_bottom_right_controls,
          keywords = listOf("controls", "bottom", "right", "landscape", "buttons"),
          category = "Appearance",
          screen = PlayerControlsPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_layout_bottom_left_controls,
          keywords = listOf("controls", "bottom", "left", "landscape", "buttons"),
          category = "Appearance",
          screen = PlayerControlsPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_layout_portrait_bottom_controls,
          keywords = listOf("controls", "portrait", "bottom", "buttons"),
          category = "Appearance",
          screen = PlayerControlsPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_appearance_force_dark_player_buttons_background_title,
          summaryRes = R.string.pref_appearance_force_dark_player_buttons_background_summary,
          keywords = listOf("dark", "black", "background", "buttons", "player", "light theme"),
          category = "Appearance",
          screen = PlayerControlsPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_player_display_hide_player_control_time,
          keywords = listOf("time", "hide", "controls", "disappear", "timeout", "ms"),
          category = "Appearance",
          screen = PlayerControlsPreferencesScreen,
        ),
      )

      // Player preferences
      add(
        SearchablePreference(
          titleRes = R.string.pref_player,
          summaryRes = R.string.pref_player_summary,
          keywords = listOf("player", "orientation", "gestures", "controls", "playback"),
          category = "Player",
          screen = PlayerPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_player_orientation,
          keywords = listOf("orientation", "landscape", "portrait", "rotate", "screen"),
          category = "Player",
          screen = PlayerPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_player_save_position_on_quit,
          keywords = listOf("save", "position", "resume", "remember", "progress"),
          category = "Player",
          screen = PlayerPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_player_watched_threshold_title,
          keywords = listOf("watched", "threshold", "completed", "finished", "mark", "progress", "percent"),
          category = "Player",
          screen = PlayerPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_player_close_after_eof,
          keywords = listOf("close", "end", "playback", "quit", "finish"),
          category = "Player",
          screen = PlayerPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_player_remember_brightness,
          keywords = listOf("brightness", "remember", "display", "screen"),
          category = "Player",
          screen = PlayerPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_autoplay_next_video_title,
          summaryRes = R.string.pref_autoplay_next_video_summary,
          keywords = listOf("autoplay", "next", "video", "auto", "advance", "continuous"),
          category = "Player",
          screen = PlayerPreferencesScreen,
        ),
      )
      if (app.gyrolet.mpvrx.BuildConfig.MPV_SUPPORTS_FONGMI_EXTENSIONS) {
        add(
          SearchablePreference(
            titleRes = R.string.pref_keep_video_frame_title,
            summaryRes = R.string.pref_keep_video_frame_summary,
            keywords = listOf("black", "flash", "frame", "gapless", "next", "transition"),
            category = "Player",
            screen = PlayerPreferencesScreen,
          ),
        )
      }
      add(
        SearchablePreference(
          titleRes = R.string.pref_auto_pip_title,
          summaryRes = R.string.pref_auto_pip_summary,
          keywords = listOf("pip", "picture", "auto", "navigation", "home", "back"),
          category = "Player",
          screen = PlayerPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_pip_on_back_title,
          summaryRes = R.string.pref_pip_on_back_summary,
          keywords = listOf("pip", "picture", "back", "button", "home", "gesture", "close"),
          category = "Player",
          screen = PlayerPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_player_external_display_projection_title,
          summaryRes = R.string.pref_player_external_display_projection_summary,
          keywords = listOf("external display", "hdmi", "usb-c", "wireless display", "projection", "screen"),
          category = "Player",
          screen = PlayerPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_player_keep_screen_on_when_paused_title,
          summaryRes = R.string.pref_player_keep_screen_on_when_paused_summary,
          keywords = listOf("keep screen on", "screen", "awake", "paused", "pause", "display", "sleep"),
          category = "Player",
          screen = PlayerPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_player_autoplay_after_screen_unlock_title,
          summaryRes = R.string.pref_player_autoplay_after_screen_unlock_summary,
          keywords = listOf("autoplay", "screen unlock", "unlock", "resume", "lock screen", "continue playback"),
          category = "Player",
          screen = PlayerPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.show_splash_ovals_on_double_tap_to_seek,
          keywords = listOf("oval", "circle", "double tap", "seek", "visual", "feedback"),
          category = "Player",
          screen = PlayerPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.show_time_on_double_tap_to_seek,
          keywords = listOf("time", "double tap", "seek", "overlay", "timestamp"),
          category = "Player",
          screen = PlayerPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_player_use_precise_seeking,
          keywords = listOf("precise", "seek", "keyframes", "accurate", "navigation"),
          category = "Player",
          screen = PlayerPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_tv_seek_duration_title,
          keywords = listOf("seek", "duration", "remote", "dpad", "skip", "seconds", "custom", "tv"),
          category = "Player",
          screen = PlayerPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_player_custom_skip_duration_title,
          summaryRes = R.string.pref_player_custom_skip_duration_summary,
          keywords = listOf("custom skip", "skip duration", "forward", "seek", "seconds", "jump"),
          category = "Player",
          screen = PlayerPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_online_skip_markers_title,
          summary = "Fetch intro, recap, outro, credits, and preview markers from an online provider.",
          keywords =
            listOf(
              "online",
              "skip markers",
              "intro",
              "outro",
              "credits",
              "preview",
              "recap",
              "opening",
              "ending",
            ),
          category = "Player",
          screen = PlayerPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_marker_provider_title,
          targetRes = R.string.pref_online_skip_markers_title,
          summary = "Choose IntroDB, TIDB, AniSkip, or Anime Skip for online intro/outro markers.",
          keywords =
            listOf(
              "provider",
              "source",
              "introdb",
              "tidb",
              "theintrodb",
              "aniskip",
              "anime",
              "animeskip",
              "online markers",
              "skip provider",
            ),
          category = "Player",
          screen = PlayerPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_chapter_detect_title,
          summary = "Create skip markers from chapter names such as opening, ending, credits, or preview.",
          keywords =
            listOf(
              "chapter titles",
              "chapters",
              "intro",
              "outro",
              "opening",
              "ending",
              "credits",
              "preview",
              "markers",
            ),
          category = "Player",
          screen = PlayerPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_auto_skip_intro_title,
          summary = "Skip opening markers automatically during playback.",
          keywords = listOf("auto skip", "intro", "opening", "automatic", "skip op"),
          category = "Player",
          screen = PlayerPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_auto_skip_outro_title,
          summary = "Skip ending markers automatically during playback.",
          keywords = listOf("auto skip", "outro", "ending", "credits", "automatic", "skip ed"),
          category = "Player",
          screen = PlayerPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_haptic_feedback_title,
          keywords = listOf("haptic", "vibration", "feedback", "selection", "drag"),
          category = "Gestures",
          screen = GesturePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_confirm_back_to_exit_title,
          summaryRes = R.string.pref_confirm_back_to_exit_summary,
          keywords = listOf("back", "exit", "confirm", "double", "leave", "playback"),
          category = "Gestures",
          screen = GesturePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_player_resume_playback_title,
          keywords = listOf("resume", "position", "always", "ask", "never", "minimum", "duration"),
          category = "Player",
          screen = PlayerPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_player_resume_min_duration,
          summaryRes = R.string.pref_player_resume_mode_min_duration_summary,
          keywords = listOf("resume", "minimum", "duration", "length", "short", "seconds"),
          category = "Player",
          screen = PlayerPreferencesScreen,
          targetRes = R.string.pref_player_resume_playback_title,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_video_swipe_title,
          keywords = listOf("swipe", "left", "right", "video", "folder", "watched", "queue", "delete"),
          category = "Gestures",
          screen = GesturePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_main_page_swipes_title,
          summaryRes = R.string.pref_main_page_swipes_summary,
          keywords = listOf("swipe", "page", "pages", "navigation", "buttons", "home", "music", "profile"),
          category = "Gestures",
          screen = GesturePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_nested_tab_swipes_title,
          keywords = listOf("swipe", "nested", "inner", "tabs", "navigation", "music", "network", "recents"),
          category = "Gestures",
          screen = GesturePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_video_swipe_separate_audio,
          summaryRes = R.string.pref_video_swipe_separate_audio_summary,
          keywords = listOf("swipe", "audio", "video", "music", "separate", "action"),
          category = "Gestures",
          screen = VideoSwipePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_video_swipe_right,
          keywords = listOf("swipe", "video", "folder", "action", "zone", "width", "edge", "percentage"),
          category = "Gestures",
          screen = VideoSwipePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_video_swipe_left,
          keywords = listOf("swipe", "video", "folder", "action", "zone", "width", "edge", "percentage"),
          category = "Gestures",
          screen = VideoSwipePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_player_gestures_brightness,
          keywords = listOf("brightness", "gesture", "swipe", "display", "control"),
          category = "Gestures",
          screen = GesturePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_player_gestures_volume,
          keywords = listOf("volume", "gesture", "swipe", "audio", "sound"),
          category = "Gestures",
          screen = GesturePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_player_gestures_pinch_to_zoom,
          keywords = listOf("zoom", "pinch", "gesture", "scale", "crop", "video"),
          category = "Gestures",
          screen = GesturePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_player_gestures_horizontal_swipe_to_seek,
          keywords = listOf("horizontal", "swipe", "seek", "gesture", "left", "right"),
          category = "Gestures",
          screen = GesturePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_player_gestures_horizontal_swipe_sensitivity,
          summaryRes = R.string.pref_player_gestures_horizontal_swipe_sensitivity_summary,
          keywords = listOf("horizontal", "swipe", "sensitivity", "seek", "distance", "speed"),
          category = "Gestures",
          screen = GesturePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_player_gestures_hold_for_multiple_speed,
          keywords = listOf("hold", "speed", "multiple", "playback", "tempo", "rate"),
          category = "Gestures",
          screen = GesturePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_player_controls_allow_gestures_in_panels,
          keywords = listOf("gestures", "panels", "controls", "overlay", "enable"),
          category = "Player",
          screen = PlayerPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.swap_the_volume_and_brightness_slider,
          keywords = listOf("swap", "volume", "brightness", "slider", "left", "right"),
          category = "Player",
          screen = PlayerPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_player_controls_show_loading_circle,
          keywords = listOf("loading", "circle", "indicator", "buffer", "progress"),
          category = "Player",
          screen = PlayerPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_player_controls_drawer_title,
          summaryRes = R.string.pref_player_controls_drawer_summary,
          keywords = listOf("controls", "drawer", "chevron", "panel", "side", "drag", "more controls"),
          category = "Player",
          screen = PlayerPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_player_display_show_status_bar,
          keywords = listOf("status bar", "navigation", "system", "show", "hide", "immersive"),
          category = "Player",
          screen = PlayerPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_nav_bar_title,
          summaryRes = R.string.pref_nav_bar_summary,
          keywords = listOf("navigation bar", "controls", "system", "show", "hide"),
          category = "Player",
          screen = PlayerPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_player_display_reduce_player_animation,
          keywords = listOf("reduce", "animation", "motion", "performance", "smooth"),
          category = "Player",
          screen = PlayerPreferencesScreen,
        ),
      )

      // Gesture preferences
      add(
        SearchablePreference(
          titleRes = R.string.pref_gesture,
          summaryRes = R.string.pref_gesture_summary,
          keywords = listOf("gesture", "single tap", "double tap", "swipe", "media controls", "touch"),
          category = "Gestures",
          screen = GesturePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_player_double_tap_seek_duration,
          keywords = listOf("seek", "duration", "single tap", "double tap", "time", "seconds"),
          category = "Gestures",
          screen = GesturePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_gesture_require_double_tap_title,
          summaryRes = R.string.pref_gesture_require_double_tap_summary,
          keywords = listOf("seek", "double tap", "strict", "single tap", "continuous", "youtube", "repeat"),
          category = "Gestures",
          screen = GesturePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_double_tap_seek_area_width_title,
          summaryRes = R.string.pref_double_tap_seek_area_width_summary,
          keywords = listOf("area", "width", "single tap", "double tap", "seek", "region", "percent"),
          category = "Gestures",
          screen = GesturePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_gesture_double_tap_left_title,
          keywords = listOf("single tap", "double tap", "left", "seek", "backward", "rewind"),
          category = "Gestures",
          screen = GesturePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_gesture_double_tap_center_title,
          keywords = listOf("single tap", "double tap", "center", "play", "pause", "action"),
          category = "Gestures",
          screen = GesturePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_gesture_double_tap_right_title,
          keywords = listOf("single tap", "double tap", "right", "seek", "forward", "advance"),
          category = "Gestures",
          screen = GesturePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_gesture_use_single_tap_for_left_title,
          summaryRes = R.string.pref_gesture_use_single_tap_for_left_summary,
          keywords = listOf("single", "tap", "left", "seek", "rewind", "controls", "zone"),
          category = "Gestures",
          screen = GesturePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_gesture_use_single_tap_for_center_title,
          summaryRes = R.string.pref_gesture_use_single_tap_for_center_summary,
          keywords = listOf("single", "tap", "center", "play", "pause", "controls", "zone"),
          category = "Gestures",
          screen = GesturePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_gesture_use_single_tap_for_right_title,
          summaryRes = R.string.pref_gesture_use_single_tap_for_right_summary,
          keywords = listOf("single", "tap", "right", "seek", "forward", "controls", "zone"),
          category = "Gestures",
          screen = GesturePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_gesture_media_previous,
          keywords = listOf("media", "previous", "gesture", "control", "backward"),
          category = "Gestures",
          screen = GesturePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_gesture_media_play,
          keywords = listOf("media", "play", "pause", "gesture", "control"),
          category = "Gestures",
          screen = GesturePreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_gesture_media_next,
          keywords = listOf("media", "next", "gesture", "control", "forward"),
          category = "Gestures",
          screen = GesturePreferencesScreen,
        ),
      )
      // Storage / Folder preferences
      add(
        SearchablePreference(
          titleRes = R.string.pref_folders_title,
          summaryRes = R.string.pref_folders_summary,
          keywords = listOf("folders", "blacklist", "hide", "exclude", "manage"),
          category = "Folders",
          screen = FoldersPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_folders_include_hidden_title,
          targetRes = R.string.pref_hidden_scan_per_mode_title,
          summaryRes = R.string.pref_folders_include_hidden_summary,
          keywords =
            listOf("hidden", "dot folder", "dot file", "marker", "custom", "no media", "nomedia", "include", "scan"),
          category = "Folders",
          screen = FoldersPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_folders_add_folder,
          keywords = listOf("add", "folder", "exclude", "blacklist"),
          category = "Folders",
          screen = FolderBlacklistScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_folders_clear_all,
          keywords = listOf("clear", "all", "folders", "blacklist", "reset"),
          category = "Folders",
          screen = FolderBlacklistScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_blacklist_title,
          summaryRes = R.string.pref_blacklist_summary,
          keywords = listOf("blacklist", "exclude", "excluded", "hide", "folder", "audio", "video"),
          category = "Folders",
          screen = FoldersPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_filter_short_videos,
          keywords = listOf("minimum duration", "short videos", "filter", "scan"),
          category = "Folders",
          screen = FoldersPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_filter_small_files,
          keywords = listOf("small files", "minimum size", "filter", "scan"),
          category = "Folders",
          screen = FoldersPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_whitelist_title,
          summaryRes = R.string.pref_whitelist_summary,
          keywords = listOf("include", "allow", "folder", "whitelist", "only"),
          category = "Folders",
          screen = FoldersPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_whitelist_enable,
          keywords = listOf("whitelist", "enable", "only", "scan", "restrict"),
          category = "Folders",
          screen = FolderWhitelistScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_whitelist_add,
          keywords = listOf("whitelist", "add", "folder", "include", "allow"),
          category = "Folders",
          screen = FolderWhitelistScreen,
        ),
      )
      // Decoder preferences
      add(
        SearchablePreference(
          titleRes = R.string.pref_decoder,
          summaryRes = R.string.pref_decoder_summary,
          keywords = listOf("decoder", "hardware", "gpu", "debanding", "video"),
          category = "Decoder",
          screen = DecoderPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_decoder_try_hw_dec_title,
          keywords = listOf("hardware", "decoding", "hw", "acceleration", "gpu"),
          category = "Decoder",
          screen = DecoderPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_decoder_mediacodec_embed_title,
          summaryRes = R.string.pref_decoder_mediacodec_embed_summary,
          keywords = listOf("mediacodec", "embed", "direct", "output", "battery", "vo"),
          category = "Decoder",
          screen = DecoderPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_decoder_gpu_next_title,
          summaryRes = R.string.pref_decoder_gpu_next_summary,
          keywords = listOf("gpu", "next", "rendering", "backend", "vulkan", "opengl"),
          category = "Decoder",
          screen = DecoderPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_decoder_vulkan_experimental_title,
          summaryRes = R.string.pref_decoder_vulkan_summary,
          keywords = listOf("vulkan", "gpu", "rendering", "graphics", "api", "performance"),
          category = "Decoder",
          screen = DecoderPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_decoder_debanding_title,
          keywords = listOf("deband", "banding", "gradient", "visual", "quality"),
          category = "Decoder",
          screen = DecoderPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_decoder_yuv420p_title,
          summaryRes = R.string.pref_decoder_yuv420p_summary,
          keywords = listOf("yuv420p", "chroma", "subsampling", "format", "compatibility"),
          category = "Decoder",
          screen = DecoderPreferencesScreen,
        ),
      )
      if (app.gyrolet.mpvrx.BuildConfig.MPV_SUPPORTS_DOLBY_VISION_DIRECT) {
        add(
          SearchablePreference(
            titleRes = R.string.pref_decoder_dolby_vision_direct_title,
            summaryRes = R.string.pref_decoder_dolby_vision_direct_summary,
            keywords = listOf("dolby vision", "dv", "dovi", "hdr", "passthrough", "direct", "mediacodec"),
            category = "Decoder",
            screen = DecoderPreferencesScreen,
          ),
        )
        add(
          SearchablePreference(
            titleRes = R.string.pref_decoder_dovi_p7_title,
            keywords =
              listOf(
                "dolby vision",
                "dv",
                "dovi",
                "profile 7",
                "fel",
                "mel",
                "enhancement layer",
                "8.1",
                "hdr10",
              ),
            category = "Decoder",
            screen = DecoderPreferencesScreen,
          ),
        )
        add(
          SearchablePreference(
            titleRes = R.string.pref_decoder_vulkan_import_title,
            keywords = listOf("vulkan", "aimagereader", "mediacodec", "import", "compute", "fragment", "direct"),
            category = "Decoder",
            screen = DecoderPreferencesScreen,
          ),
        )
      }
      add(
        SearchablePreference(
          titleRes = R.string.pref_anime4k_title,
          summaryRes = R.string.pref_anime4k_summary,
          keywords = listOf("anime4k", "upscale", "shader", "anime", "upscale"),
          category = "Decoder",
          screen = DecoderPreferencesScreen,
        ),
      )

      // Subtitle preferences
      add(
        SearchablePreference(
          titleRes = R.string.pref_subtitles,
          summaryRes = R.string.pref_subtitles_summary,
          keywords = listOf("subtitles", "subs", "language", "fonts", "text", "wyzie"),
          category = "Subtitles",
          screen = SubtitlesPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_subtitle_search_title,
          summaryRes = R.string.pref_subtitle_search_summary,
          keywords = listOf("subtitle", "search", "online", "download", "wyzie", "subs"),
          category = "Subtitles",
          screen = SubtitlesPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_preferred_languages,
          keywords = listOf("language", "preferred", "subtitle", "audio", "locale", "code"),
          category = "Subtitles",
          screen = SubtitlesPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_subtitles_autoload_title,
          summaryRes = R.string.pref_subtitles_autoload_summary,
          keywords = listOf("autoload", "automatic", "subtitles", "external", "load"),
          category = "Subtitles",
          screen = SubtitlesPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.player_sheets_sub_override_ass,
          summaryRes = R.string.player_sheets_sub_override_ass_subtitle,
          keywords = listOf("ass", "override", "subtitle", "ssa", "format", "style"),
          category = "Subtitles",
          screen = SubtitlesPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.player_sheets_sub_scale_by_window,
          summaryRes = R.string.player_sheets_sub_scale_by_window_summary,
          keywords = listOf("scale", "window", "subtitle", "size", "resize", "fit"),
          category = "Subtitles",
          screen = SubtitlesPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_subtitles_secondary_pinch_zoom,
          summaryRes = R.string.pref_subtitles_secondary_pinch_zoom_summary,
          keywords = listOf("pinch", "zoom", "secondary", "subtitle", "scale", "dual"),
          category = "Subtitles",
          screen = SubtitlesPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_subtitles_fonts_dir,
          summaryRes = R.string.pref_subtitles_font_directory_summary,
          keywords = listOf("fonts", "directory", "subtitle", "custom", "folder"),
          category = "Subtitles",
          screen = SubtitlesPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_subtitles_font_title,
          summaryRes = R.string.pref_subtitles_font_no_custom,
          keywords = listOf("font", "fonts", "family", "subtitle", "typography", "custom"),
          category = "Subtitles",
          screen = SubtitlesPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_subtitle_sources_title,
          keywords = listOf("subtitle", "sources", "provider", "wyzie", "search"),
          category = "Subtitles",
          screen = SubtitlesPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_subtitles_search_languages,
          keywords = listOf("subtitle", "languages", "search", "preferred"),
          category = "Subtitles",
          screen = SubtitlesPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_hearing_impaired_title,
          keywords = listOf("hearing", "impaired", "sdh", "subtitle", "accessibility"),
          category = "Subtitles",
          screen = SubtitlesPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_preferred_formats_title,
          keywords = listOf("format", "srt", "ass", "ssa", "subtitle"),
          category = "Subtitles",
          screen = SubtitlesPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_preferred_encodings_title,
          keywords = listOf("encoding", "utf-8", "cp1252", "subtitle"),
          category = "Subtitles",
          screen = SubtitlesPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_subtitles_clear_downloads,
          summaryRes = R.string.pref_subtitles_clear_downloads_summary,
          keywords = listOf("subtitle", "downloads", "clear", "delete", "cache"),
          category = "Subtitles",
          screen = SubtitlesPreferencesScreen,
        ),
      )

      // Audio preferences
      add(
        SearchablePreference(
          titleRes = R.string.pref_audio,
          summaryRes = R.string.pref_audio_summary,
          keywords = listOf("audio", "language", "channels", "pitch", "sound"),
          category = "Audio",
          screen = AudioPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_audio_visualizer_style_title,
          keywords =
            listOf(
              "music",
              "audio",
              "visualizer",
              "visualiser",
              "reactive",
              "blob",
              "galaxy",
              "spectrum",
              "codepen",
              "zain raza",
            ),
          category = "Audio",
          screen = AudioPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_audio_orientation_title,
          keywords = listOf("audio", "music", "orientation", "portrait", "landscape", "auto", "rotate"),
          category = "Audio",
          screen = AudioPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_audio_dual_pane_for_tablet_title,
          summaryRes = R.string.pref_audio_dual_pane_for_tablet_summary,
          keywords = listOf("tablet", "music", "player", "layout", "dual pane", "single pane", "sidebar"),
          category = "Audio",
          screen = AudioPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_preferred_languages,
          keywords = listOf("language", "preferred", "subtitle", "audio", "locale", "code"),
          category = "Audio",
          screen = AudioPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_audio_pitch_correction_title,
          summaryRes = R.string.pref_audio_pitch_correction_summary,
          keywords = listOf("pitch", "correction", "speed", "audio", "sound"),
          category = "Audio",
          screen = AudioPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_audio_spatial_title,
          summaryRes = R.string.pref_audio_spatial_summary,
          keywords = listOf("spatial", "stereo", "wide", "immersive", "music", "audio"),
          category = "Audio",
          screen = AudioPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_audio_skip_silence_title,
          summaryRes = R.string.pref_audio_skip_silence_summary,
          keywords = listOf("skip", "silence", "trim", "pause", "podcast", "audiobook", "audio"),
          category = "Audio",
          screen = AudioPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_audio_volume_normalization_title,
          summaryRes = R.string.pref_audio_volume_normalization_summary,
          keywords = listOf("volume", "normalization", "loudness", "audio", "sound"),
          category = "Audio",
          screen = AudioPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_ignore_audio_focus_title,
          summaryRes = R.string.pref_ignore_audio_focus_summary,
          keywords = listOf("audio", "focus", "ignore", "mix", "simultaneous", "音频焦点", "同时播放"),
          category = "Audio",
          screen = AudioPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_autoplay_next_audio_title,
          summaryRes = R.string.pref_autoplay_next_audio_summary,
          keywords = listOf("autoplay", "next", "audio", "music", "advance", "continuous"),
          category = "Audio",
          screen = AudioPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_audio_crossfade_title,
          summaryRes = R.string.pref_audio_crossfade_summary,
          keywords = listOf("crossfade", "fade", "blend", "transition", "gapless", "music", "song"),
          category = "Audio",
          screen = AudioPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_video_background_playback_title,
          summaryRes = R.string.pref_video_background_playback_summary,
          keywords = listOf("background", "playback", "video", "home", "screen off", "long press", "once"),
          category = "Player",
          screen = PlayerPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_video_background_on_back_title,
          summaryRes = R.string.pref_video_background_on_back_summary,
          keywords = listOf("background", "playback", "video", "back", "button", "close", "keep playing"),
          category = "Player",
          screen = PlayerPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_playback_notification_title,
          summaryRes = R.string.pref_playback_notification_summary,
          keywords =
            listOf(
              "notification",
              "media controls",
              "lock screen",
              "hide",
              "buttons",
              "rewind",
              "forward",
              "speed",
              "favorite",
              "chapter",
              "close",
            ),
          category = "Player",
          screen = PlayerPreferencesScreen,
        ),
      )
      addSearchEntries(
        category = "Player",
        screen = PlaybackNotificationPreferencesScreen,
        anchorItemIndex = 0,
        SearchEntrySpec(
          R.string.pref_notification_visibility_title,
          listOf(
            "notification",
            "hide notification",
            "no notification",
            "turn off notification",
            "media controls",
            "audio",
            "video",
          ),
        ),
      )
      addSearchEntries(
        category = "Player",
        screen = PlaybackNotificationPreferencesScreen,
        anchorItemIndex = 3,
        SearchEntrySpec(
          R.string.pref_notification_buttons_left,
          listOf("notification", "button", "left", "media controls"),
        ),
      )
      addSearchEntries(
        category = "Player",
        screen = PlaybackNotificationPreferencesScreen,
        anchorItemIndex = 4,
        SearchEntrySpec(
          R.string.pref_notification_buttons_right,
          listOf("notification", "button", "right", "media controls"),
        ),
      )
      addSearchEntries(
        category = "Player",
        screen = PlaybackNotificationPreferencesScreen,
        anchorItemIndex = 5,
        SearchEntrySpec(
          R.string.pref_notification_buttons_seek_step,
          listOf("notification", "rewind", "forward", "seek", "skip", "seconds"),
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_audio_channels,
          keywords = listOf("channels", "audio", "stereo", "surround", "output", "sound"),
          category = "Audio",
          screen = AudioPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_audio_volume_boost_cap,
          keywords = listOf("volume", "boost", "cap", "maximum", "amplify"),
          category = "Audio",
          screen = AudioPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_audio_output_title,
          keywords = listOf("output", "driver", "aaudio", "audiotrack", "opensl", "latency", "audio"),
          category = "Audio",
          screen = AudioPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_audio_passthrough_title,
          summaryRes = R.string.pref_audio_passthrough_summary,
          keywords = listOf("passthrough", "spdif", "hdmi", "receiver", "soundbar", "dolby", "dts", "truehd", "ac3"),
          category = "Audio",
          screen = AudioPreferencesScreen,
        ),
      )

      // Advanced preferences
      add(
        SearchablePreference(
          titleRes = R.string.pref_custom_lua_title,
          summaryRes = R.string.pref_custom_lua_summary,
          keywords = listOf("lua", "js", "javascript", "custom", "button", "code", "player", "overlay", "script"),
          category = "Player",
          screen = CustomButtonScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_advanced,
          summaryRes = R.string.pref_advanced_summary,
          keywords = listOf("advanced", "mpv", "config", "logs", "debug"),
          category = "Advanced",
          screen = AdvancedPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_export_settings_title,
          summaryRes = R.string.pref_export_settings_summary,
          keywords = listOf("export", "backup", "settings", "xml", "save"),
          category = "Advanced",
          screen = AdvancedPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_import_settings_title,
          summaryRes = R.string.pref_import_settings_summary,
          keywords = listOf("import", "restore", "settings", "xml", "load"),
          category = "Advanced",
          screen = AdvancedPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_advanced_mpv_conf_storage_location,
          keywords = listOf("storage", "location", "directory", "folder", "config"),
          category = "Advanced",
          screen = AdvancedPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_advanced_mpv_conf,
          keywords = listOf("mpv", "conf", "config", "configuration", "settings"),
          category = "Advanced",
          screen = AdvancedPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_advanced_input_conf,
          keywords = listOf("input", "conf", "keybindings", "shortcuts", "keys", "controls"),
          category = "Advanced",
          screen = AdvancedPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_enable_lua_scripts_title,
          summaryRes = R.string.pref_enable_lua_scripts_summary,
          keywords = listOf("scripts", "lua", "js", "javascript", "enable", "load", "plugin"),
          category = "Advanced",
          screen = AdvancedPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_manage_lua_scripts_title,
          summaryRes = R.string.pref_manage_lua_scripts_summary,
          keywords = listOf("scripts", "lua", "js", "javascript", "manage", "select", "plugin"),
          category = "Advanced",
          screen = AdvancedPreferencesScreen,
        ),
      )
      if (app.gyrolet.mpvrx.BuildConfig.ENABLE_YTDLP) {
        add(
          SearchablePreference(
            titleRes = R.string.ui_yt_dlp_manager,
            summaryRes = R.string.ui_install_and_update_yt_dlp_for_streaming_support,
            keywords = listOf("yt-dlp", "online", "streaming", "extractor", "network", "download"),
            category = "Network",
            screen = NetworkConfigurationPreferencesScreen,
          ),
        )
      }
      add(
        SearchablePreference(
          titleRes = R.string.pref_advanced_enable_recently_played_title,
          summaryRes = R.string.pref_advanced_enable_recently_played_summary,
          keywords = listOf("recently", "played", "history", "enable", "track"),
          category = "Advanced",
          screen = AdvancedPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_advanced_clear_playback_history,
          keywords = listOf("clear", "history", "playback", "reset", "delete"),
          category = "Advanced",
          screen = AdvancedPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_clear_config_cache_title,
          summaryRes = R.string.pref_clear_config_cache_summary,
          keywords = listOf("clear", "config", "cache", "mpv", "settings"),
          category = "Advanced",
          screen = AdvancedPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_clear_thumbnail_cache_title,
          summaryRes = R.string.pref_clear_thumbnail_cache_summary,
          keywords = listOf("clear", "thumbnail", "cache", "preview", "images"),
          category = "Advanced",
          screen = AdvancedPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_advanced_clear_fonts_cache,
          keywords = listOf("clear", "fonts", "cache", "reset"),
          category = "Advanced",
          screen = AdvancedPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_advanced_verbose_logging_title,
          summaryRes = R.string.pref_advanced_verbose_logging_summary,
          keywords = listOf("verbose", "logging", "debug", "output"),
          category = "Advanced",
          screen = AdvancedPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_advanced_dump_logs_title,
          summaryRes = R.string.pref_advanced_dump_logs_summary,
          keywords = listOf("logs", "debug", "dump", "share", "export"),
          category = "Advanced",
          screen = AdvancedPreferencesScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_codecs_title,
          summaryRes = R.string.pref_codecs_summary,
          keywords =
            listOf(
              "codec",
              "codecs",
              "hardware",
              "software",
              "decoder",
              "decoding",
              "av1",
              "hevc",
              "h264",
              "vp9",
              "hardware acceleration",
              "gpu",
              "cpu",
              "battery",
              "heating",
              "media",
              "mime",
            ),
          category = "Advanced",
          screen = CodecCapabilitiesScreen,
        ),
      )

      // AI / Intelligence
      add(
        SearchablePreference(
          titleRes = R.string.pref_section_ai_title,
          summary = "AI-powered rename, subtitle formatting, speech-to-text, subtitle translation",
          keywords =
            listOf(
              "ai",
              "opencode",
              "groq",
              "openai",
              "anthropic",
              "together",
              "openrouter",
              "machine learning",
              "intelligence",
            ),
          category = "AI",
          screen = AiIntegrationScreen,
          targetRes = R.string.pref_section_ai_title,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_ai_provider_title,
          summary =
            "Choose OpenCode, Groq, OpenAI, Anthropic, OpenRouter, Together, or a custom OpenAI-compatible provider",
          keywords =
            listOf(
              "provider",
              "opencode",
              "groq",
              "openai",
              "anthropic",
              "together",
              "openrouter",
              "custom",
              "compatible",
              "base url",
              "local",
              "offline",
              "api",
            ),
          category = "AI",
          screen = AiIntegrationScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.search_api_key_config_title,
          summary = "Enter and verify your AI provider API key",
          keywords = listOf("api key", "key", "authentication", "token", "verify", "opencode", "groq", "openai"),
          category = "AI",
          screen = AiIntegrationScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_custom_openai_base_url_title,
          summaryRes = R.string.pref_custom_openai_base_url_summary,
          keywords =
            listOf(
              "custom",
              "openai",
              "compatible",
              "base url",
              "endpoint",
              "self hosted",
              "ollama",
              "lm studio",
            ),
          category = "AI",
          screen = AiIntegrationScreen,
          targetRes = R.string.pref_ai_provider_title,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_custom_openai_key_title,
          summaryRes = R.string.pref_custom_openai_key_summary,
          keywords = listOf("custom", "openai", "api key", "authentication", "token"),
          category = "AI",
          screen = AiIntegrationScreen,
          targetRes = R.string.pref_ai_provider_title,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_custom_openai_model_title,
          summaryRes = R.string.pref_custom_openai_model_summary,
          keywords = listOf("custom", "openai", "model id", "manual", "discovery"),
          category = "AI",
          screen = AiIntegrationScreen,
          targetRes = R.string.pref_ai_provider_title,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.search_ai_model_selection_title,
          summary = "Fetch and select which AI model to use",
          keywords = listOf("model", "llm", "opencode", "gpt", "claude", "mixtral", "deepseek", "selection"),
          category = "AI",
          screen = AiIntegrationScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_ai_rename_title,
          summary = "Use AI to generate clean filenames for bulk rename operations",
          keywords = listOf("rename", "bulk", "filename", "clean", "ai", "organize"),
          category = "AI",
          screen = AiIntegrationScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_ai_search_title,
          summary = "Auto-format video titles for Wyzie/SubHub subtitle search",
          keywords = listOf("subtitle", "search", "format", "wyzie", "subhub", "title", "ai"),
          category = "AI",
          screen = AiIntegrationScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.search_stt_title,
          summary = "Configure STT provider, real-time model, audio language, and output format",
          keywords =
            listOf(
              "speech",
              "stt",
              "transcription",
              "whisper",
              "audio",
              "language",
              "voice",
              "speech to text",
            ),
          category = "AI",
          screen = AiIntegrationScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_translation_section,
          summary = "Translate external subtitles using AI with auto-translate target languages",
          keywords = listOf("translation", "translate", "subtitle", "language", "auto", "target"),
          category = "AI",
          screen = AiIntegrationScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.search_custom_ai_prompts_title,
          summary = "Override default instructions for rename, translation, and formatting tasks",
          keywords = listOf("prompt", "custom", "instructions", "override", "rename", "translate", "format"),
          category = "AI",
          screen = AiIntegrationScreen,
        ),
      )

      // Settings added after the original catalog. Keep route metadata beside each entry so
      // search coverage and exact lazy-list navigation cannot drift independently.
      addSearchEntries(
        category = "Appearance",
        screen = AppearancePreferencesScreen,
        anchorItemIndex = 3,
        SearchEntrySpec(
          R.string.pref_tree_flatten_depth_title,
          listOf("tree", "folder", "path", "flatten", "compression"),
        ),
        SearchEntrySpec(R.string.ui_dual_pane_view, listOf("tablet", "two pane", "split", "folder")),
      )
      if (!app.gyrolet.mpvrx.BuildConfig.SCOPED_STORAGE_ONLY) {
        addSearchEntries(
          category = "Appearance",
          screen = AppearancePreferencesScreen,
          anchorItemIndex = 3,
          SearchEntrySpec(
            R.string.ui_delete_folder_all_contents,
            listOf("delete", "folder", "all files", "media only"),
          ),
        )
      }
      addSearchEntries(
        category = "Appearance",
        screen = AppearancePreferencesScreen,
        anchorItemIndex = 5,
        SearchEntrySpec(
          R.string.pref_appearance_thumbnail_position_title,
          listOf("thumbnail", "frame", "position", "percent", "preview"),
          R.string.pref_appearance_thumbnail_generation_title,
        ),
      )
      addSearchEntries(
        category = "Appearance",
        screen = AppearancePreferencesScreen,
        anchorItemIndex = 7,
        SearchEntrySpec(R.string.pref_nav_music_title, listOf("music", "audio", "tab", "navigation")),
        SearchEntrySpec(R.string.pref_nav_profile_title, listOf("profile", "you", "library", "tab", "navigation")),
        SearchEntrySpec(
          R.string.profile_layout_title,
          listOf("profile", "customize", "layout", "reorder", "hide", "sections"),
        ),
        SearchEntrySpec(R.string.profile_layout_sections, listOf("profile", "sections", "order", "visibility")),
        SearchEntrySpec(
          R.string.profile_recently_added,
          listOf("profile", "recently added", "new", "videos", "shelf"),
          R.string.profile_layout_sections,
        ),
        SearchEntrySpec(
          R.string.navbar_glow_title,
          listOf("glass", "glow", "navbar", "rim", "highlight", "liquid glass"),
        ),
        SearchEntrySpec(
          R.string.legacy_navigation_bar_title,
          listOf("legacy", "classic", "bottom", "navigation", "mpvex"),
        ),
        SearchEntrySpec(
          R.string.progressive_navigation_blur_title,
          listOf("haze", "blur", "progressive", "navigation", "navbar"),
        ),
        SearchEntrySpec(R.string.pref_nav_network_title, listOf("network", "stream", "tab", "navigation")),
        SearchEntrySpec(R.string.pref_nav_jellyfin_title, listOf("jellyfin", "server", "tab", "navigation")),
        SearchEntrySpec(R.string.pref_quick_play_fab_title, listOf("quick play", "fab", "floating button", "random")),
        SearchEntrySpec(R.string.pref_quick_play_fab_direct_title, listOf("quick play", "direct", "random", "chooser")),
      )
      addSearchEntries(
        category = "Appearance",
        screen = AppearancePreferencesScreen,
        anchorItemIndex = 9,
        SearchEntrySpec(
          R.string.connected_mini_player_navigation_title,
          listOf("mini player", "navigation", "connected", "dock", "separate", "classic"),
        ),
        SearchEntrySpec(
          R.string.pref_tv_double_back_exit_title,
          listOf("back", "exit", "close", "quit", "twice", "double", "remote", "tv"),
        ),
      )
      addSearchEntries(
        category = "Appearance",
        screen = AppearancePreferencesScreen,
        anchorItemIndex = 9,
        SearchEntrySpec(
          R.string.pref_anim_controls_style_title,
          listOf("animation", "controls", "fade", "slide", "cinematic", "bounce"),
        ),
        SearchEntrySpec(
          R.string.pref_anim_video_open_title,
          listOf("animation", "video", "opening", "launch", "cinematic", "iris", "curtain", "fade"),
        ),
        SearchEntrySpec(
          R.string.pref_anim_back_style_title,
          listOf(
            "animation",
            "back",
            "gesture",
            "predictive",
            "screen",
            "navigation",
            "transition",
            "expressive",
            "peek",
            "card",
            "fade",
          ),
        ),
        SearchEntrySpec(R.string.pref_anim_speed_title, listOf("animation", "speed", "duration", "motion")),
      )

      addSearchEntries(
        category = "Appearance",
        screen = PlayerControlsPreferencesScreen,
        anchorItemIndex = 5,
        SearchEntrySpec(
          R.string.pref_section_seekbar_style,
          listOf("seekbar", "style", "thick", "thin", "squiggly", "wavy"),
        ),
      )
      addSearchEntries(
        category = "Appearance",
        screen = ControlLayoutEditorScreen(ControlRegion.BOTTOM_RIGHT),
        anchorItemIndex = 0,
        SearchEntrySpec(
          R.string.ui_landscape_seekbar_position,
          listOf("landscape", "seekbar", "position", "above", "below", "buttons"),
        ),
        SearchEntrySpec(
          R.string.pref_layout_landscape_playback_position,
          listOf(
            "landscape",
            "playback",
            "play",
            "pause",
            "previous",
            "next",
            "seekbar",
            "above",
            "below",
            "center",
            "position",
          ),
        ),
      )
      addSearchEntries(
        category = "Appearance",
        screen = ControlLayoutEditorScreen(ControlRegion.PORTRAIT_BOTTOM),
        anchorItemIndex = 0,
        SearchEntrySpec(
          R.string.ui_portrait_seekbar_position,
          listOf("portrait", "seekbar", "position", "above", "below", "buttons"),
        ),
        SearchEntrySpec(
          R.string.pref_layout_portrait_playback_position,
          listOf(
            "portrait",
            "playback",
            "play",
            "pause",
            "previous",
            "next",
            "seekbar",
            "above",
            "below",
            "center",
            "position",
          ),
        ),
      )
      addSearchEntries(
        category = "Appearance",
        screen = PlayerControlsPreferencesScreen,
        anchorItemIndex = 7,
        SearchEntrySpec(
          R.string.pref_player_buttons_opacity,
          listOf("opacity", "transparency", "transparent", "alpha", "background", "buttons", "player"),
        ),
        SearchEntrySpec(
          R.string.ui_time_network_clock,
          listOf("clock", "time", "network", "format", "12 hour", "24 hour"),
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_layout_media_format_badges_title,
          summaryRes = R.string.pref_layout_media_format_badges_summary,
          keywords = listOf("badge", "format", "codec", "resolution", "hdr", "video title", "player layout"),
          category = "Appearance",
          screen = PlayerControlsPreferencesScreen,
          anchorItemIndex = 9,
        ),
      )

      addSearchEntries(
        category = "Player",
        screen = PlayerPreferencesScreen,
        anchorItemIndex = 1,
        SearchEntrySpec(
          R.string.pref_playlist_mode_title,
          listOf("playlist", "next", "previous", "navigation", "queue"),
        ),
        SearchEntrySpec(R.string.ui_show_media_info_in_chooser, listOf("media info", "chooser", "open with", "system")),
      )
      addSearchEntries(
        category = "Player",
        screen = PlayerPreferencesScreen,
        anchorItemIndex = 3,
        SearchEntrySpec(R.string.pref_player_show_buffered_range_title, listOf("buffer", "seekbar", "cache", "range")),
        SearchEntrySpec(
          R.string.pref_player_show_chapter_indicators_title,
          listOf("chapter", "seekbar", "markers", "indicator"),
        ),
        SearchEntrySpec(
          R.string.pref_custom_intro_keywords_enabled,
          listOf("custom", "intro", "opening", "keywords", "chapters"),
          R.string.pref_chapter_detect_title,
        ),
        SearchEntrySpec(
          R.string.pref_custom_intro_keywords_title,
          listOf("custom", "intro", "opening", "keywords", "chapters"),
          R.string.pref_chapter_detect_title,
        ),
        SearchEntrySpec(
          R.string.pref_custom_outro_keywords_enabled,
          listOf("custom", "outro", "ending", "keywords", "chapters"),
          R.string.pref_chapter_detect_title,
        ),
        SearchEntrySpec(
          R.string.pref_custom_outro_keywords_title,
          listOf("custom", "outro", "ending", "keywords", "chapters"),
          R.string.pref_chapter_detect_title,
        ),
      )
      addSearchEntries(
        category = "Player",
        screen = PlayerPreferencesScreen,
        anchorItemIndex = 5,
        SearchEntrySpec(
          R.string.pref_player_safe_area_window_title,
          listOf("safe area", "cutout", "notch", "insets", "window"),
        ),
      )
      addSearchEntries(
        category = "Player",
        screen = PlayerPreferencesScreen,
        anchorItemIndex = 7,
        SearchEntrySpec(R.string.ui_image_format, listOf("screenshot", "image", "format", "png", "jpeg", "webp")),
        SearchEntrySpec(R.string.ui_include_subtitles_in_screenshots, listOf("screenshot", "subtitle", "capture")),
        SearchEntrySpec(R.string.ui_filename_template, listOf("screenshot", "filename", "template", "placeholder")),
        SearchEntrySpec(R.string.ui_jpeg_webp_quality, listOf("screenshot", "jpeg", "webp", "quality", "compression")),
        SearchEntrySpec(R.string.ui_png_compression, listOf("screenshot", "png", "compression")),
        SearchEntrySpec(R.string.ui_webp_lossless, listOf("screenshot", "webp", "lossless"), R.string.ui_image_format),
      )
      addSearchEntries(
        category = "Player",
        screen = PlayerPreferencesScreen,
        anchorItemIndex = 9,
        SearchEntrySpec(R.string.pref_app_toasts_title, listOf("toast", "popup", "message", "notification", "overlay")),
        SearchEntrySpec(R.string.pref_volume_overlay_title, listOf("overlay", "volume", "gesture", "slider")),
        SearchEntrySpec(R.string.pref_brightness_overlay_title, listOf("overlay", "brightness", "gesture", "slider")),
        SearchEntrySpec(R.string.pref_hold_speed_overlay_pref_title, listOf("overlay", "hold", "speed", "feedback")),
        SearchEntrySpec(R.string.pref_aspect_ratio_overlay_title, listOf("overlay", "aspect ratio", "feedback")),
        SearchEntrySpec(R.string.pref_zoom_overlay_title, listOf("overlay", "zoom", "level", "feedback")),
        SearchEntrySpec(R.string.pref_repeat_shuffle_overlay_title, listOf("overlay", "repeat", "shuffle", "feedback")),
        SearchEntrySpec(R.string.pref_action_feedback_overlay_title, listOf("overlay", "action", "feedback", "pills")),
        SearchEntrySpec(
          R.string.pref_provider_status_overlay_title,
          listOf("overlay", "provider", "status", "network"),
        ),
      )

      addSearchEntries(
        category = "Gestures",
        screen = GesturePreferencesScreen,
        anchorItemIndex = 1,
        SearchEntrySpec(
          R.string.pref_player_gestures_pinch_to_zoom_subtitles,
          listOf("pinch", "zoom", "subtitle", "gesture"),
        ),
        SearchEntrySpec(
          R.string.pref_player_gestures_swipe_subtitles_to_seek_dialog,
          listOf("swipe", "subtitle", "seek", "dialog"),
        ),
        SearchEntrySpec(
          R.string.pref_player_gestures_swipe_subtitles_invert_direction,
          listOf("swipe", "subtitle", "invert", "direction"),
        ),
        SearchEntrySpec(
          R.string.pref_player_gestures_enable_center_swipe_up_gesture,
          listOf("swipe up", "center", "playlist", "gesture"),
        ),
      )
      addSearchEntries(
        category = "Gestures",
        screen = GesturePreferencesScreen,
        anchorItemIndex = 3,
        SearchEntrySpec(
          R.string.pref_gesture_center_vertical_subtitle_position_title,
          listOf("hold", "drag", "subtitle", "position", "center"),
        ),
      )

      addSearchEntries(
        category = "Decoder",
        screen = DecoderPreferencesScreen,
        anchorItemIndex = 1,
        SearchEntrySpec(R.string.pref_decoder_profile_title, listOf("mpv", "profile", "fast", "quality", "decoder")),
        SearchEntrySpec(
          R.string.pref_anime4k_in_4k_title,
          listOf("anime4k", "4k", "upscale"),
          R.string.pref_anime4k_title,
        ),
        SearchEntrySpec(
          R.string.pref_decoder_gpu_next_enable_title,
          listOf("gpu-next", "vulkan", "decoder", "enable"),
          R.string.pref_decoder_gpu_next_title,
        ),
        SearchEntrySpec(
          R.string.pref_anime4k_quality_title,
          listOf("anime4k", "quality", "shader"),
          R.string.pref_anime4k_title,
        ),
        SearchEntrySpec(
          R.string.pref_anime4k_darken_title,
          listOf("anime4k", "darken", "lines"),
          R.string.pref_anime4k_title,
        ),
        SearchEntrySpec(
          R.string.pref_anime4k_thin_title,
          listOf("anime4k", "thin", "lines"),
          R.string.pref_anime4k_title,
        ),
        SearchEntrySpec(
          R.string.pref_anime4k_deblur_title,
          listOf("anime4k", "deblur", "sharp"),
          R.string.pref_anime4k_title,
        ),
      )
      if (MotionInterpolation.isBuildSupported) {
        addSearchEntries(
          category = "Decoder",
          screen = DecoderPreferencesScreen,
          anchorItemIndex = 3,
          SearchEntrySpec(
            R.string.motion_title,
            listOf("motion", "interpolation", "memc", "smooth", "fps", "60fps", "frame"),
          ),
          SearchEntrySpec(
            R.string.motion_target_title,
            listOf("target", "fps", "auto", "60", "30", "24", "refresh rate", "motion"),
            R.string.motion_title,
          ),
        )
      }

      addSearchEntries(
        category = "Audio",
        screen = AudioPreferencesScreen,
        anchorItemIndex = 1,
        SearchEntrySpec(R.string.ui_include_audio_files, listOf("audio", "files", "browser", "folders", "library")),
        SearchEntrySpec(R.string.ui_minimum_audio_duration, listOf("audio", "minimum", "duration", "short", "filter")),
        SearchEntrySpec(R.string.pref_music_tabs_title, listOf("music", "library", "tabs", "order", "songs", "albums")),
      )
      addSearchEntries(
        category = "Audio",
        screen = AudioPreferencesScreen,
        anchorItemIndex = 3,
        SearchEntrySpec(R.string.pref_audio_ambient_mode_title, listOf("audio", "ambient", "background", "visualizer")),
        SearchEntrySpec(
          R.string.pref_audio_immersive_artwork_title,
          listOf("audio", "music", "immersive", "artwork", "album", "cover", "background"),
        ),
        SearchEntrySpec(
          R.string.pref_audio_wavy_seekbar_title,
          listOf("audio", "wavy", "seekbar", "visualizer", "animation", "wave"),
        ),
        SearchEntrySpec(
          R.string.pref_audio_high_quality_artwork_title,
          listOf(
            "audio",
            "music",
            "artwork",
            "album",
            "cover",
            "high quality",
            "hd",
            "resolution",
            "apple",
            "tidal",
            "download",
          ),
        ),
        SearchEntrySpec(
          R.string.pref_audio_animated_artwork_title,
          listOf(
            "audio",
            "music",
            "animated",
            "artwork",
            "album",
            "cover",
            "apple",
            "tidal",
            "spotify",
            "canvas",
            "motion",
          ),
        ),
        SearchEntrySpec(
          R.string.pref_audio_animated_artwork_apple_music_title,
          listOf("audio", "music", "animated", "artwork", "apple", "motion", "cover"),
        ),
        SearchEntrySpec(
          R.string.pref_audio_animated_artwork_tidal_title,
          listOf("audio", "music", "animated", "artwork", "tidal", "video", "cover"),
        ),
      )
      if (!app.gyrolet.mpvrx.BuildConfig.IS_PLAY_STORE_BUILD) {
        addSearchEntries(
          category = "Audio",
          screen = AudioPreferencesScreen,
          anchorItemIndex = 3,
          SearchEntrySpec(
            R.string.pref_audio_animated_artwork_spotify_title,
            listOf("audio", "music", "animated", "artwork", "spotify", "canvas", "video"),
          ),
          SearchEntrySpec(
            R.string.pref_spotify_sp_dc_cookie,
            listOf("spotify", "cookie", "sp_dc", "session", "canvas", "artwork"),
          ),
        )
      }
      addSearchEntries(
        category = "Audio",
        screen = AudioPreferencesScreen,
        anchorItemIndex = 5,
        SearchEntrySpec(R.string.pref_autoplay_next_audio_title, listOf("autoplay", "next", "audio", "music")),
        SearchEntrySpec(
          R.string.pref_audio_drc_title,
          listOf("audio", "dynamic range", "compression", "drc", "loudness"),
        ),
        SearchEntrySpec(R.string.pref_lyrics_auto_translate, listOf("lyrics", "translation", "automatic", "language")),
        SearchEntrySpec(R.string.pref_lyrics_target_language, listOf("lyrics", "translation", "target", "language")),
        SearchEntrySpec(R.string.pref_lyrics_display_mode, listOf("lyrics", "translation", "display", "style")),
      )

      addSearchEntries(
        category = "Subtitles",
        screen = SubtitlesPreferencesScreen,
        anchorItemIndex = 3,
        SearchEntrySpec(R.string.reload_fonts, listOf("subtitle", "font", "reload", "rescan")),
        SearchEntrySpec(
          R.string.clear_font_directory,
          listOf("subtitle", "font", "clear", "folder"),
          R.string.pref_subtitles_fonts_dir,
        ),
      )
      addSearchEntries(
        category = "Subtitles",
        screen = SubtitlesPreferencesScreen,
        anchorItemIndex = 5,
        SearchEntrySpec(R.string.pref_subtitles_search_mode_title, listOf("subtitle", "search", "mode", "source")),
        SearchEntrySpec(
          R.string.pref_subtitles_subhub_sources_title,
          listOf("subtitle", "subhub", "sources", "provider"),
        ),
        SearchEntrySpec(
          R.string.pref_betaseries_api_key_title,
          listOf("subtitle", "betaseries", "api", "key"),
          R.string.pref_subtitles_subhub_sources_title,
        ),
        SearchEntrySpec(
          R.string.pref_jimaku_api_key_title,
          listOf("subtitle", "jimaku", "api", "key", "japanese"),
          R.string.pref_subtitles_subhub_sources_title,
        ),
        SearchEntrySpec(
          R.string.pref_subdl_api_key_title,
          listOf("subtitle", "subdl", "api", "key"),
          R.string.pref_subtitles_subhub_sources_title,
        ),
        SearchEntrySpec(
          R.string.pref_subsource_api_key_title,
          listOf("subtitle", "subsource", "api", "key"),
          R.string.pref_subtitles_subhub_sources_title,
        ),
        SearchEntrySpec(
          R.string.pref_subs_ro_api_key_title,
          listOf("subtitle", "subs.ro", "romanian", "api", "key"),
          R.string.pref_subtitles_subhub_sources_title,
        ),
        SearchEntrySpec(
          R.string.pref_subx_api_key_title,
          listOf("subtitle", "subx", "spanish", "api", "key"),
          R.string.pref_subtitles_subhub_sources_title,
        ),
        SearchEntrySpec(R.string.pref_wyzie_api_key_title, listOf("subtitle", "wyzie", "api", "key")),
        SearchEntrySpec(
          R.string.pref_ai_subtitles_title,
          listOf("subtitle", "ai", "search", "provider"),
          R.string.pref_subtitle_sources_title,
        ),
      )

      addSearchEntries(
        category = "Advanced",
        screen = AdvancedPreferencesScreen,
        anchorItemIndex = 9,
        SearchEntrySpec(R.string.pref_app_language_title, listOf("app", "language", "locale", "translation")),
      )
      addSearchEntries(
        category = "Advanced",
        screen = AdvancedPreferencesScreen,
        anchorItemIndex = 3,
        SearchEntrySpec(
          R.string.pref_clear_storage_root_title,
          listOf("storage", "root", "folder", "clear"),
          R.string.pref_advanced_mpv_conf_storage_location,
        ),
      )
      addSearchEntries(
        category = "Advanced",
        screen = AdvancedPreferencesScreen,
        anchorItemIndex = 5,
        SearchEntrySpec(R.string.pref_mpv_conf_overrides_title, listOf("mpv", "config", "override", "ownership")),
      )
      if (!app.gyrolet.mpvrx.BuildConfig.IS_PLAY_STORE_BUILD) {
        addSearchEntries(
          category = "Network",
          screen = NetworkConfigurationPreferencesScreen,
          anchorItemIndex = 1,
          SearchEntrySpec(R.string.pref_enable_p2p_streaming_title, listOf("p2p", "torrent", "streaming", "enable")),
        )
      }
      addSearchEntries(
        category = "Advanced",
        screen = CustomButtonScreen,
        anchorItemIndex = 0,
        SearchEntrySpec(
          R.string.pref_custom_buttons_title,
          listOf("custom", "buttons", "lua", "player", "script"),
          R.string.pref_custom_lua_title,
        ),
      )

      if (app.gyrolet.mpvrx.BuildConfig.ENABLE_YTDLP) {
        addSearchEntries(
          category = "Network",
          screen = NetworkConfigurationPreferencesScreen,
          anchorItemIndex = 0,
          SearchEntrySpec(R.string.ui_download_media_subtitles, listOf("yt-dlp", "subtitle", "download", "manual")),
          SearchEntrySpec(
            R.string.ui_include_auto_generated_subtitles,
            listOf("yt-dlp", "subtitle", "automatic", "captions", "youtube"),
          ),
          SearchEntrySpec(R.string.ytdlp_playlist_behavior, listOf("yt-dlp", "playlist", "video", "all entries")),
          SearchEntrySpec(
            R.string.ytdlp_cookies_title,
            listOf("youtube", "yt-dlp", "cookies", "sign in", "authentication", "bot", "import"),
          ),
        )
      }

      addSearchEntries(
        category = "AI",
        screen = AiIntegrationScreen,
        anchorItemIndex = 0,
        SearchEntrySpec(R.string.pref_ai_enabled_title, listOf("ai", "enable", "disable", "features")),
        SearchEntrySpec(R.string.pref_stt_title, listOf("speech", "text", "realtime", "subtitle", "transcription")),
        SearchEntrySpec(R.string.pref_stt_output_format_title, listOf("speech", "text", "subtitle", "srt", "vtt")),
        SearchEntrySpec(R.string.pref_stt_provider_title, listOf("speech", "text", "provider", "groq", "openai")),
        SearchEntrySpec(R.string.pref_audio_language_title, listOf("speech", "audio", "language", "detect")),
        SearchEntrySpec(
          R.string.pref_enable_translation_title,
          listOf("subtitle", "translation", "enable", "language"),
        ),
        SearchEntrySpec(
          R.string.ui_auto_translate_target_languages,
          listOf("subtitle", "translation", "target", "languages"),
          R.string.pref_translation_section,
        ),
        SearchEntrySpec(
          R.string.pref_override_instructions_title,
          listOf("ai", "prompt", "override", "instructions", "custom"),
        ),
      )

      addSearchEntries(
        category = "Media Servers",
        screen = MediaServersPreferencesScreen,
        anchorItemIndex = 1,
        SearchEntrySpec(
          R.string.pref_jellyfin_server_management,
          listOf("jellyfin", "server", "remote", "streaming", "account"),
        ),
      )
      addSearchEntries(
        category = "Media Servers",
        screen = MediaServersPreferencesScreen,
        anchorItemIndex = 2,
        SearchEntrySpec(
          R.string.pref_seerr_server_management,
          listOf("seerr", "jellyseerr", "overseerr", "requests", "server", "api"),
        ),
      )
      addSearchEntries(
        category = "Media Servers",
        screen = MediaServersPreferencesScreen,
        anchorItemIndex = 3,
        SearchEntrySpec(
          R.string.pref_navidrome_title,
          listOf("navidrome", "subsonic", "opensubsonic", "music", "server", "stream", "audio"),
        ),
        SearchEntrySpec(
          R.string.pref_navidrome_add_server,
          listOf("navidrome", "subsonic", "connect", "server", "music"),
          R.string.pref_navidrome_title,
        ),
      )
      addSearchEntries(
        category = "Media Servers",
        screen = MediaServersPreferencesScreen,
        anchorItemIndex = 4,
        SearchEntrySpec(
          R.string.pref_audiobookshelf_title,
          listOf("audiobookshelf", "abs", "audiobook", "audiobooks", "server", "stream", "listening", "book"),
        ),
        SearchEntrySpec(
          R.string.pref_audiobookshelf_add_server,
          listOf("audiobookshelf", "abs", "connect", "server", "token", "login"),
          R.string.pref_audiobookshelf_title,
        ),
      )

      addSearchEntries(
        category = "Appearance",
        screen = AppearancePreferencesScreen,
        anchorItemIndex = 1,
        SearchEntrySpec(R.string.pref_appearance_category_theme, listOf("theme", "dark", "light", "system", "dynamic")),
        SearchEntrySpec(
          R.string.pref_appearance_system_font_title,
          listOf("font", "system", "default"),
          R.string.pref_appearance_app_font_title,
        ),
        SearchEntrySpec(
          R.string.app_font_google_fonts_title,
          listOf("google", "font", "download", "typeface"),
          R.string.pref_appearance_app_font_title,
        ),
        SearchEntrySpec(
          R.string.app_font_google_sans_flex,
          listOf("google sans", "font", "built in"),
          R.string.pref_appearance_app_font_title,
        ),
        SearchEntrySpec(
          R.string.pref_appearance_custom_theme_title,
          listOf("custom", "theme", "colors", "palette"),
          R.string.pref_appearance_category_theme,
        ),
        SearchEntrySpec(
          R.string.pref_appearance_custom_theme_name,
          listOf("custom", "theme", "name"),
          R.string.pref_appearance_category_theme,
        ),
        SearchEntrySpec(
          R.string.pref_appearance_custom_theme_light_primary,
          listOf("custom", "theme", "light", "primary"),
          R.string.pref_appearance_category_theme,
        ),
        SearchEntrySpec(
          R.string.pref_appearance_custom_theme_light_secondary,
          listOf("custom", "theme", "light", "secondary"),
          R.string.pref_appearance_category_theme,
        ),
        SearchEntrySpec(
          R.string.pref_appearance_custom_theme_light_tertiary,
          listOf("custom", "theme", "light", "tertiary"),
          R.string.pref_appearance_category_theme,
        ),
        SearchEntrySpec(
          R.string.pref_appearance_custom_theme_light_background,
          listOf("custom", "theme", "light", "background"),
          R.string.pref_appearance_category_theme,
        ),
        SearchEntrySpec(
          R.string.pref_appearance_custom_theme_dark_primary,
          listOf("custom", "theme", "dark", "primary"),
          R.string.pref_appearance_category_theme,
        ),
        SearchEntrySpec(
          R.string.pref_appearance_custom_theme_dark_secondary,
          listOf("custom", "theme", "dark", "secondary"),
          R.string.pref_appearance_category_theme,
        ),
        SearchEntrySpec(
          R.string.pref_appearance_custom_theme_dark_tertiary,
          listOf("custom", "theme", "dark", "tertiary"),
          R.string.pref_appearance_category_theme,
        ),
        SearchEntrySpec(
          R.string.pref_appearance_custom_theme_dark_background,
          listOf("custom", "theme", "dark", "background"),
          R.string.pref_appearance_category_theme,
        ),
        SearchEntrySpec(
          R.string.pref_appearance_custom_wallpaper_title,
          listOf("wallpaper", "background", "image", "photo"),
        ),
        SearchEntrySpec(
          R.string.pref_appearance_custom_wallpaper_crop_title,
          listOf("wallpaper", "crop", "fit", "fill"),
          R.string.pref_appearance_custom_wallpaper_title,
        ),
        SearchEntrySpec(
          R.string.pref_appearance_custom_wallpaper_use_colors,
          listOf("wallpaper", "colors", "theme", "palette"),
          R.string.pref_appearance_custom_wallpaper_title,
        ),
        SearchEntrySpec(
          R.string.pref_appearance_custom_wallpaper_zoom,
          listOf("wallpaper", "zoom", "scale"),
          R.string.pref_appearance_custom_wallpaper_title,
        ),
        SearchEntrySpec(
          R.string.pref_appearance_custom_wallpaper_horizontal,
          listOf("wallpaper", "horizontal", "position"),
          R.string.pref_appearance_custom_wallpaper_title,
        ),
        SearchEntrySpec(
          R.string.pref_appearance_custom_wallpaper_vertical,
          listOf("wallpaper", "vertical", "position"),
          R.string.pref_appearance_custom_wallpaper_title,
        ),
        SearchEntrySpec(
          R.string.pref_appearance_custom_wallpaper_blur,
          listOf("wallpaper", "blur"),
          R.string.pref_appearance_custom_wallpaper_title,
        ),
        SearchEntrySpec(
          R.string.pref_appearance_custom_wallpaper_transparency,
          listOf("wallpaper", "opacity", "transparency"),
          R.string.pref_appearance_custom_wallpaper_title,
        ),
      )
      addSearchEntries(
        category = "Appearance",
        screen = AppIconPreferencesScreen,
        anchorItemIndex = 0,
        SearchEntrySpec(R.string.pref_app_icon_title, listOf("app", "launcher", "icon", "logo", "purple")),
        SearchEntrySpec(
          R.string.app_icon_section_logo,
          listOf("app", "icon", "logo", "mark"),
          R.string.pref_app_icon_title,
        ),
        SearchEntrySpec(
          R.string.app_icon_custom_background,
          listOf("app", "icon", "custom", "color", "background"),
          R.string.pref_app_icon_title,
        ),
        SearchEntrySpec(
          R.string.app_icon_use_wallpaper_colors,
          listOf("app", "icon", "wallpaper", "colors"),
          R.string.pref_app_icon_title,
        ),
        SearchEntrySpec(
          R.string.app_icon_create_custom_shortcut,
          listOf("app", "icon", "custom", "home", "shortcut"),
          R.string.pref_app_icon_title,
        ),
      )
      addSearchEntries(
        category = "Appearance",
        screen = BackgroundAnimationPreferencesScreen,
        anchorItemIndex = 0,
        SearchEntrySpec(R.string.bg_pref_title, listOf("background", "animation", "effects", "particles")),
        SearchEntrySpec(R.string.bg_parallax_title, listOf("background", "parallax", "tilt", "motion")),
        SearchEntrySpec(R.string.bg_over_wallpaper_title, listOf("background", "animation", "wallpaper", "overlay")),
        SearchEntrySpec(
          R.string.bg_seasonal_title,
          listOf("background", "seasonal", "holiday", "festival", "halloween", "diwali"),
        ),
        SearchEntrySpec(
          R.string.bg_interval_title,
          listOf("background", "random", "shuffle", "interval", "daily"),
          R.string.bg_random,
        ),
      )
      BackgroundType.PICKABLE.forEach { type ->
        add(
          SearchablePreference(
            titleRes = type.labelRes,
            keywords = listOf("background", "animation", "effect"),
            category = "Appearance",
            screen = BackgroundAnimationPreferencesScreen,
          ),
        )
      }
      RandomInterval.entries.forEach { interval ->
        add(
          SearchablePreference(
            titleRes = interval.labelRes,
            keywords = listOf("background", "random", "interval", "shuffle"),
            category = "Appearance",
            screen = BackgroundAnimationPreferencesScreen,
            targetRes = R.string.bg_random,
          ),
        )
      }
      addSearchEntries(
        category = "Audio",
        screen = AudioPreferencesScreen,
        anchorItemIndex = 1,
        SearchEntrySpec(
          R.string.pref_music_player_switch_title,
          listOf("music", "player", "source", "local", "jellyfin", "navidrome", "audiobooks"),
        ),
        SearchEntrySpec(
          R.string.pref_lyrics_auto_fetch_online,
          listOf("lyrics", "online", "automatic", "fetch", "local"),
        ),
      )
      addSearchEntries(
        category = "Audio",
        screen = AudioPreferencesScreen,
        anchorItemIndex = 9,
        SearchEntrySpec(
          R.string.pref_floating_lyrics_title,
          listOf("floating", "lyrics", "overlay", "pill", "background"),
        ),
      )
      addSearchEntries(
        category = "AI",
        screen = AiIntegrationScreen,
        anchorItemIndex = 15,
        SearchEntrySpec(
          R.string.pref_custom_rename_prompt_label,
          listOf("ai", "custom", "rename", "prompt"),
          R.string.pref_override_instructions_title,
        ),
        SearchEntrySpec(
          R.string.pref_custom_translation_prompt_label,
          listOf("ai", "custom", "translation", "prompt"),
          R.string.pref_override_instructions_title,
        ),
        SearchEntrySpec(
          R.string.pref_custom_format_prompt_label,
          listOf("ai", "custom", "subtitle", "format", "prompt"),
          R.string.pref_override_instructions_title,
        ),
        SearchEntrySpec(
          R.string.ui_real_time_model,
          listOf("speech", "transcription", "stt", "model"),
          R.string.search_stt_title,
        ),
        SearchEntrySpec(
          R.string.pref_verify_key,
          listOf("ai", "api", "key", "verify"),
          R.string.search_api_key_config_title,
        ),
        SearchEntrySpec(
          R.string.pref_fetch_models,
          listOf("ai", "model", "fetch"),
          R.string.search_ai_model_selection_title,
        ),
        SearchEntrySpec(
          R.string.pref_check_model_access,
          listOf("ai", "model", "verify", "access"),
          R.string.search_ai_model_selection_title,
        ),
      )
      addSearchEntries(
        category = "Appearance",
        screen = PlayerControlsPreferencesScreen,
        anchorItemIndex = 7,
        SearchEntrySpec(
          R.string.pref_custom_time_label,
          listOf("custom", "time", "controls", "timeout"),
          R.string.pref_player_display_hide_player_control_time,
        ),
      )
      addSearchEntries(
        category = "Player",
        screen = PlayerPreferencesScreen,
        anchorItemIndex = 7,
        SearchEntrySpec(
          R.string.ui_template,
          listOf("screenshot", "filename", "template"),
          R.string.ui_filename_template,
        ),
      )
      addSearchEntries(
        category = "Advanced",
        screen = CustomButtonScreen,
        anchorItemIndex = 0,
        SearchEntrySpec(
          R.string.ui_button_title,
          listOf("custom", "button", "title", "name"),
          R.string.pref_custom_lua_title,
        ),
      )
      MusicTab.entries.forEach { tab ->
        add(
          SearchablePreference(
            titleRes = tab.titleRes,
            keywords = listOf("music", "tabs", "order", "navigation", "enable"),
            category = "Audio",
            screen = AudioPreferencesScreen,
            anchorItemIndex = 3,
          ),
        )
      }
      addSearchEntries(
        category = "Player",
        screen = PlayerPreferencesScreen,
        anchorItemIndex = 1,
        SearchEntrySpec(
          R.string.pref_player_web_stream_links_title,
          listOf("web", "stream", "links", "external", "browser"),
        ),
        SearchEntrySpec(
          R.string.pref_resume_indicator_overlay_title,
          listOf("resume", "indicator", "overlay", "position"),
        ),
      )
      addSearchEntries(
        category = "Gestures",
        screen = GesturePreferencesScreen,
        anchorItemIndex = 1,
        SearchEntrySpec(
          R.string.pref_gesture_show_seekbar_horizontal_title,
          listOf("seekbar", "horizontal", "swipe", "seek"),
        ),
        SearchEntrySpec(
          R.string.pref_gesture_single_tap_left_title,
          listOf("single", "tap", "left", "action"),
          R.string.pref_gesture_double_tap_left_title,
        ),
        SearchEntrySpec(
          R.string.pref_gesture_single_tap_center_title,
          listOf("single", "tap", "center", "action"),
          R.string.pref_gesture_double_tap_center_title,
        ),
        SearchEntrySpec(
          R.string.pref_gesture_single_tap_right_title,
          listOf("single", "tap", "right", "action"),
          R.string.pref_gesture_double_tap_right_title,
        ),
        SearchEntrySpec(
          R.string.pref_custom_seek_label,
          listOf("custom", "seek", "seconds", "double tap"),
          R.string.pref_player_double_tap_seek_duration,
        ),
      )
      addSearchEntries(
        category = "Advanced",
        screen = AdvancedPreferencesScreen,
        anchorItemIndex = 1,
        SearchEntrySpec(
          R.string.pref_auto_backup_title,
          listOf("automatic", "backup", "settings", "restore", "folder"),
        ),
        SearchEntrySpec(R.string.pref_debug_log_size_title, listOf("debug", "log", "size", "limit", "storage")),
      )
      addSearchEntries(
        category = "Folders",
        screen = FoldersPreferencesScreen,
        anchorItemIndex = 0,
        SearchEntrySpec(R.string.pref_hidden_scan_per_mode_title, listOf("hidden", "folders", "scan", "nomedia")),
        SearchEntrySpec(
          R.string.pref_hidden_scan_library,
          listOf("hidden", "scan", "library"),
          R.string.pref_hidden_scan_per_mode_title,
        ),
        SearchEntrySpec(
          R.string.pref_hidden_scan_tree,
          listOf("hidden", "scan", "tree"),
          R.string.pref_hidden_scan_per_mode_title,
        ),
        SearchEntrySpec(
          R.string.pref_hidden_scan_folders,
          listOf("hidden", "scan", "folders"),
          R.string.pref_hidden_scan_per_mode_title,
        ),
        SearchEntrySpec(
          R.string.pref_folders_hidden_markers_title,
          listOf("hidden", "markers", "nomedia", "scan"),
          R.string.pref_hidden_scan_per_mode_title,
        ),
        SearchEntrySpec(
          R.string.pref_hidden_scan_dot,
          listOf("hidden", "dot", "folders", "scan"),
          R.string.pref_hidden_scan_per_mode_title,
        ),
        SearchEntrySpec(
          R.string.pref_folders_add_marker_title,
          listOf("hidden", "marker", "add", "nomedia"),
          R.string.pref_hidden_scan_per_mode_title,
        ),
        SearchEntrySpec(
          R.string.pref_folders_marker_name,
          listOf("hidden", "marker", "name", "nomedia"),
          R.string.pref_hidden_scan_per_mode_title,
        ),
      )
      addSearchEntries(
        category = "Media Servers",
        screen = MediaServersPreferencesScreen,
        anchorItemIndex = 1,
        SearchEntrySpec(
          R.string.pref_jellyfin_title,
          listOf("jellyfin", "server", "login"),
          R.string.pref_jellyfin_server_management,
        ),
        SearchEntrySpec(
          R.string.pref_jellyfin_add_server,
          listOf("jellyfin", "add", "server"),
          R.string.pref_jellyfin_server_management,
        ),
        SearchEntrySpec(
          R.string.pref_jellyfin_add_another_server,
          listOf("jellyfin", "another", "server"),
          R.string.pref_jellyfin_server_management,
        ),
        SearchEntrySpec(
          R.string.pref_seerr_title,
          listOf("seerr", "jellyseerr", "overseerr", "server"),
          R.string.pref_seerr_server_management,
        ),
        SearchEntrySpec(
          R.string.pref_seerr_add_server,
          listOf("seerr", "add", "server"),
          R.string.pref_seerr_server_management,
        ),
        SearchEntrySpec(
          R.string.pref_navidrome_add_another_server,
          listOf("navidrome", "add", "server"),
          R.string.pref_navidrome_title,
        ),
        SearchEntrySpec(
          R.string.pref_audiobookshelf_add_another_server,
          listOf("audiobookshelf", "add", "server"),
          R.string.pref_audiobookshelf_title,
        ),
      )
      addSearchEntries(
        category = "Folders",
        screen = SecureFolderSettingsScreen,
        anchorItemIndex = 0,
        SearchEntrySpec(R.string.secure_folder_settings_title, listOf("secure", "folder", "private", "vault")),
        SearchEntrySpec(R.string.secure_folder_biometric_title, listOf("secure", "folder", "biometric", "fingerprint")),
        SearchEntrySpec(R.string.secure_folder_reset_pin, listOf("secure", "folder", "pin", "password", "change")),
        SearchEntrySpec(
          R.string.secure_folder_reset_security_question,
          listOf("secure", "folder", "security", "question"),
        ),
        SearchEntrySpec(
          R.string.secure_folder_forgot_pin_title,
          listOf("secure", "folder", "forgot", "pin", "recover"),
        ),
        SearchEntrySpec(R.string.secure_folder_hide_settings, listOf("secure", "folder", "hide", "entry")),
        SearchEntrySpec(R.string.secure_folder_destroy_title, listOf("secure", "folder", "destroy", "delete", "reset")),
      )
      if (app.gyrolet.mpvrx.BuildConfig.ENABLE_YTDLP) {
        addSearchEntries(
          category = "Network",
          screen = NetworkConfigurationPreferencesScreen,
          anchorItemIndex = 0,
          SearchEntrySpec(
            R.string.ui_yt_dlp_streaming,
            listOf("yt-dlp", "streaming", "install"),
            R.string.ui_yt_dlp_manager,
          ),
          SearchEntrySpec(R.string.ui_release_channel, listOf("yt-dlp", "release", "stable", "nightly", "update")),
          SearchEntrySpec(R.string.ytdlp_subtitles_language, listOf("yt-dlp", "subtitles", "language")),
        )
      }
      if (app.gyrolet.mpvrx.BuildConfig.ENABLE_UPDATE_FEATURE) {
        addSearchEntries(
          category = "About",
          screen = AboutScreen,
          anchorItemIndex = 0,
          SearchEntrySpec(R.string.ui_auto_check_for_updates, listOf("update", "automatic", "startup")),
        )
        if (!app.gyrolet.mpvrx.BuildConfig.DEBUG) {
          addSearchEntries(
            category = "About",
            screen = AboutScreen,
            anchorItemIndex = 0,
            SearchEntrySpec(R.string.update_use_ci_builds, listOf("update", "channel", "CI", "nightly", "rollback")),
          )
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
          addSearchEntries(
            category = "About",
            screen = AboutScreen,
            anchorItemIndex = 0,
            SearchEntrySpec(
              R.string.update_auto_install,
              listOf("update", "automatic", "install", "download", "unmetered"),
            ),
          )
        }
      }

      // About
      add(
        SearchablePreference(
          titleRes = R.string.pref_about_title,
          summaryRes = R.string.pref_about_summary,
          keywords = listOf("about", "version", "licenses", "acknowledgments", "info", "app"),
          category = "About",
          screen = AboutScreen,
        ),
      )
      add(
        SearchablePreference(
          titleRes = R.string.pref_hall_of_fame_title,
          summaryRes = R.string.pref_hall_of_fame_summary,
          keywords = listOf("hall of fame", "contributors", "credits", "developers", "testers", "issues", "community"),
          category = "About",
          screen = HallOfFameScreen,
        ),
      )
    }.distinctBy { Triple(it.screen, it.titleRes, it.title) }

  /**
   * Screen-level fallback terms for controls that do not need a dedicated result card. This keeps
   * every settings area discoverable without duplicating each Compose control in two registries.
   * Dedicated entries above still win whenever they match.
   */
  private val screenFallbackPreferences: List<SearchablePreference> =
    listOf(
      SearchablePreference(
        titleRes = R.string.pref_appearance_title,
        summaryRes = R.string.pref_appearance_summary,
        keywords =
          listOf(
            "theme dark light system dynamic amoled font names labels thumbnails frame quality position",
            "navigation home music profile network jellyfin quick play fab auto scroll",
            "grid columns list folder cards video cards chips path extension duration resolution framerate subtitle",
          ),
        category = "Appearance",
        screen = AppearancePreferencesScreen,
      ),
      SearchablePreference(
        titleRes = R.string.pref_player,
        keywords =
          listOf(
            "orientation speed background playback mini player close end eof notification media info pip screen unlock",
            "seeking precise buffered chapters brightness volume zoom pan system bars safe area controls timeout clock",
            "screenshot snapshot format template quality compression subtitles playlist repeat shuffle intro outro skip overlays animations",
          ),
        category = "Player",
        screen = PlayerPreferencesScreen,
      ),
      SearchablePreference(
        titleRes = R.string.pref_decoder,
        summaryRes = R.string.pref_decoder_summary,
        keywords =
          listOf(
            "profile hardware software decoding mediacodec gpu next vulkan hdr sdr yuv420p",
            "deband iterations threshold range grain brightness saturation gamma contrast hue sharpness anime4k restore upscale darken thin deblur",
          ),
        category = "Decoder",
        screen = DecoderPreferencesScreen,
      ),
      SearchablePreference(
        titleRes = R.string.pref_audio,
        summaryRes = R.string.pref_audio_summary,
        keywords =
          listOf(
            "preferred language delay pitch correction channels volume boost normalization drc",
            "audio player background playback visualizer style blob galaxy cuboid orientation ambient music tabs order minimum duration",
          ),
        category = "Audio",
        screen = AudioPreferencesScreen,
      ),
      SearchablePreference(
        titleRes = R.string.pref_gesture,
        summaryRes = R.string.pref_gesture_summary,
        keywords =
          listOf(
            "double tap seek area left center right single tap media previous play pause next custom key",
            "subtitle pinch zoom swipe invert direction playlist center swipe thumbnail select",
          ),
        category = "Gestures",
        screen = GesturePreferencesScreen,
      ),
      SearchablePreference(
        titleRes = R.string.pref_layout_title,
        summaryRes = R.string.pref_layout_summary,
        keywords =
          listOf(
            "control layout editor buttons top left top right bottom left bottom right portrait landscape",
            "seekbar wavy custom button script icon action long press position reset",
          ),
        category = "Appearance",
        screen = PlayerControlsPreferencesScreen,
      ),
      SearchablePreference(
        titleRes = R.string.pref_subtitles,
        summaryRes = R.string.pref_subtitles_summary,
        keywords =
          listOf(
            "preferred language autoload auto enable font folder size scale border bold italic colors shadow background justification position",
            "ass override window blend delay speed save folder download online search subtitle hub wyzie sources formats encodings hearing impaired api key",
          ),
        category = "Subtitles",
        screen = SubtitlesPreferencesScreen,
      ),
      SearchablePreference(
        titleRes = R.string.pref_folders_title,
        summaryRes = R.string.pref_folders_summary,
        keywords =
          listOf(
            "folder blacklist exclude hidden audio video nomedia scan add remove clear storage pinned",
          ),
        category = "Folders",
        screen = FoldersPreferencesScreen,
      ),
      SearchablePreference(
        titleRes = R.string.pref_section_ai_title,
        summaryRes = R.string.pref_section_ai_summary,
        keywords =
          listOf(
            "enable provider opencode groq openai anthropic openrouter together api key model verify",
            "rename subtitle format translation speech text stt realtime whisper language output prompt custom auto translate",
          ),
        category = "AI",
        screen = AiIntegrationScreen,
      ),
      SearchablePreference(
        titleRes = R.string.pref_media_servers_title,
        summaryRes = R.string.pref_media_servers_summary,
        keywords = listOf("jellyfin seerr jellyseerr overseerr media server streaming remote music player"),
        category = "Media Servers",
        screen = MediaServersPreferencesScreen,
      ),
      SearchablePreference(
        titleRes = R.string.pref_advanced,
        keywords =
          listOf(
            "language backup restore storage folder mpv config input conf lua scripts logs verbose history cache fonts",
            "network streaming cookies proxy user agent configuration editor",
          ),
        category = "Advanced",
        screen = AdvancedPreferencesScreen,
      ),
      SearchablePreference(
        titleRes = R.string.pref_codecs_title,
        summaryRes = R.string.pref_codecs_summary,
        keywords =
          listOf(
            "codec capability hardware software av1 hevc h264 vp9 audio video mime device decoder report",
          ),
        category = "Codecs",
        screen = CodecCapabilitiesScreen,
      ),
      SearchablePreference(
        titleRes = R.string.pref_about_title,
        summaryRes = R.string.pref_about_summary,
        keywords =
          listOf(
            "version update auto update changelog release license open source libraries github privacy about",
          ),
        category = "About",
        screen = AboutScreen,
      ),
    )

  private data class SearchField(
    val value: String,
    val weight: Int,
  )

  private val playStoreHiddenTitles =
    setOf(
      R.string.pref_enable_p2p_streaming_title,
      R.string.pref_player_web_stream_links_title,
      R.string.ui_yt_dlp_manager,
      R.string.ytdlp_subtitles_language,
      R.string.ytdlp_playlist_behavior,
      R.string.pref_lyrics_auto_translate,
      R.string.pref_lyrics_target_language,
      R.string.pref_lyrics_display_mode,
    )

  // Play builds omit AI, P2P and lyrics translation, so their settings must not surface.
  private fun SearchablePreference.isAvailable(): Boolean =
    !app.gyrolet.mpvrx.BuildConfig.IS_PLAY_STORE_BUILD ||
      (screen != AiIntegrationScreen && titleRes?.let(playStoreHiddenTitles::contains) != true)

  internal fun forScreens(screens: Set<Screen>): List<SearchablePreference> =
    (staticPreferences + screenFallbackPreferences)
      .filter { it.screen in screens && it.isAvailable() }
      .distinctBy { it.screen to it.searchTargetKey }

  fun search(
    query: String,
    includeSecureFolder: Boolean = true,
    television: Boolean = false,
    screens: Set<Screen>? = null,
    getStringRes: (Int) -> String,
  ): List<SettingsSearchResult> {
    if (query.isBlank()) return emptyList()

    val normalizedQuery = normalizeSearchText(query)
    if (normalizedQuery.isBlank()) return emptyList()

    fun available(preference: SearchablePreference): Boolean =
      (screens == null || preference.screen in screens) &&
        preference.isAvailable() &&
        (includeSecureFolder || preference.screen != SecureFolderSettingsScreen) &&
        (
          if (television) {
            TvSettingsPolicy.supportsSearch(
              preference,
            )
          } else {
            TvSettingsPolicy.supportsMobileSearch(preference)
          }
        )

    val directResults =
      staticPreferences
        .mapIndexedNotNull { index, preference ->
          val entry = if (television) TvSettingsPolicy.searchEntry(preference) else preference
          entry.takeIf(::available)?.match(normalizedQuery, getStringRes, index)
        }.sortedWith(
          compareByDescending<SettingsSearchResult> { it.score }
            .thenBy { it.preference.category }
            .thenBy { result ->
              result.preference.titleRes?.let(getStringRes) ?: result.preference.title.orEmpty()
            },
        )
    if (directResults.isNotEmpty()) return directResults

    return screenFallbackPreferences
      .mapIndexedNotNull { index, preference ->
        val entry = if (television) TvSettingsPolicy.searchEntry(preference) else preference
        entry.takeIf(::available)?.match(normalizedQuery, getStringRes, staticPreferences.size + index)
      }.sortedByDescending(SettingsSearchResult::score)
  }

  private fun SearchablePreference.match(
    normalizedQuery: String,
    getStringRes: (Int) -> String,
    index: Int,
  ): SettingsSearchResult? {
    val resolvedTitle = titleRes?.let(getStringRes) ?: title.orEmpty()
    val fields =
      listOf(
        SearchField(normalizeSearchText(resolvedTitle), 8),
        SearchField(normalizeSearchText(keywords.joinToString(" ")), 4),
        SearchField(normalizeSearchText(summaryRes?.let(getStringRes) ?: summary.orEmpty()), 2),
        SearchField(normalizeSearchText(category), 1),
        SearchField(normalizeSearchText(getStringRes(searchCategoryTitleRes(category))), 1),
      )
    val queryTokens = normalizedQuery.split(' ').filter(String::isNotBlank)
    val tokenScores =
      queryTokens.map { token ->
        fields.maxOfOrNull { field -> fieldMatchScore(token, field.value) * field.weight } ?: 0
      }
    if (tokenScores.any { it <= 0 }) return null

    val phraseScore = fields.maxOfOrNull { field -> fieldMatchScore(normalizedQuery, field.value) * field.weight } ?: 0
    val score = phraseScore * 10 + tokenScores.sum() * 2 - index.coerceAtMost(500)
    return SettingsSearchResult(
      preference = this,
      titleMatchIndices = titleMatchIndices(normalizedQuery, resolvedTitle),
      score = score,
    )
  }

  private fun fieldMatchScore(
    query: String,
    candidate: String,
  ): Int {
    if (query.isBlank() || candidate.isBlank()) return 0
    if (candidate == query) return 1_000
    if (candidate.startsWith(query)) return 900 - (candidate.length - query.length).coerceAtMost(100)

    val words = candidate.split(' ').filter(String::isNotBlank)
    if (query in words) return 850
    words.indexOfFirst { it.startsWith(query) }.takeIf { it >= 0 }?.let { wordIndex ->
      return 800 - wordIndex.coerceAtMost(50)
    }

    val substringIndex = candidate.indexOf(query)
    if (substringIndex >= 0) return 700 - substringIndex.coerceAtMost(100)

    val compactQuery = query.replace(" ", "")
    val compactCandidate = candidate.replace(" ", "")
    fuzzySubsequenceScore(compactQuery, compactCandidate)?.let { return 400 + it }

    if (query.length >= 4) {
      val closestDistance = words.minOfOrNull { word -> editDistance(query, word, 2) } ?: Int.MAX_VALUE
      if (closestDistance <= 2) return 300 - closestDistance * 50
    }
    return 0
  }

  private fun fuzzySubsequenceScore(
    query: String,
    candidate: String,
  ): Int? {
    if (query.isEmpty() || candidate.isEmpty() || query.length > candidate.length) return null
    var candidateIndex = 0
    var previousMatch = -1
    var score = 0
    for (queryCharacter in query) {
      val matchIndex = candidate.indexOf(queryCharacter, candidateIndex)
      if (matchIndex < 0) return null
      score += if (previousMatch >= 0 && matchIndex == previousMatch + 1) 12 else 5
      score -= (matchIndex - candidateIndex).coerceAtMost(8)
      previousMatch = matchIndex
      candidateIndex = matchIndex + 1
    }
    return score - (candidate.length - query.length).coerceAtMost(80)
  }

  private fun editDistance(
    first: String,
    second: String,
    limit: Int,
  ): Int {
    if (abs(first.length - second.length) > limit) return limit + 1
    var previous = IntArray(second.length + 1) { it }
    for (firstIndex in first.indices) {
      val current = IntArray(second.length + 1)
      current[0] = firstIndex + 1
      var rowMinimum = current[0]
      for (secondIndex in second.indices) {
        current[secondIndex + 1] =
          min(
            min(current[secondIndex] + 1, previous[secondIndex + 1] + 1),
            previous[secondIndex] + if (first[firstIndex] == second[secondIndex]) 0 else 1,
          )
        rowMinimum = min(rowMinimum, current[secondIndex + 1])
      }
      if (rowMinimum > limit) return limit + 1
      previous = current
    }
    return previous.last()
  }

  private fun titleMatchIndices(
    normalizedQuery: String,
    title: String,
  ): Set<Int> {
    val (normalizedTitle, originalIndices) = normalizeSearchTextWithIndices(title)
    if (normalizedTitle.isBlank()) return emptySet()

    val matched = linkedSetOf<Int>()
    normalizedQuery.split(' ').filter(String::isNotBlank).forEach { token ->
      val substringIndex = normalizedTitle.indexOf(token)
      if (substringIndex >= 0) {
        repeat(token.length) { offset -> originalIndices.getOrNull(substringIndex + offset)?.let(matched::add) }
      } else {
        fuzzySubsequenceIndices(token, normalizedTitle)
          ?.mapNotNull(originalIndices::getOrNull)
          ?.let(matched::addAll)
      }
    }
    return matched
  }

  private fun fuzzySubsequenceIndices(
    query: String,
    candidate: String,
  ): List<Int>? {
    var searchFrom = 0
    return buildList {
      query.forEach { character ->
        val matchIndex = candidate.indexOf(character, searchFrom)
        if (matchIndex < 0) return null
        add(matchIndex)
        searchFrom = matchIndex + 1
      }
    }
  }

  private fun normalizeSearchText(value: String): String = normalizeSearchTextWithIndices(value).first

  private fun normalizeSearchTextWithIndices(value: String): Pair<String, List<Int>> {
    val output = StringBuilder(value.length)
    val originalIndices = mutableListOf<Int>()
    value.forEachIndexed { index, character ->
      val normalized =
        Normalizer
          .normalize(character.toString(), Normalizer.Form.NFD)
          .filterNot { Character.getType(it) == Character.NON_SPACING_MARK.toInt() }
          .lowercase()
      normalized.forEach { normalizedCharacter ->
        val searchableCharacter = if (normalizedCharacter.isLetterOrDigit()) normalizedCharacter else ' '
        if (searchableCharacter == ' ' && output.lastOrNull() == ' ') return@forEach
        output.append(searchableCharacter)
        originalIndices += index
      }
    }
    val rawOutput = output.toString()
    val firstContentIndex = rawOutput.indexOfFirst { it != ' ' }
    if (firstContentIndex < 0) return "" to emptyList()
    val lastContentIndex = rawOutput.indexOfLast { it != ' ' }
    return rawOutput.substring(firstContentIndex, lastContentIndex + 1) to
      originalIndices.subList(firstContentIndex, lastContentIndex + 1)
  }
}
