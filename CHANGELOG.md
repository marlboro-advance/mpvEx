# Changelog

These notes are written in plain English and focus on what changed for real use.

## 3.3.0 — Resonance

**Release date:** December 5, 2026 · [Compare every change since 3.2.0 →](https://github.com/Riteshp2001/mpvRx/compare/v3.2.0...v3.3.0)

<p align="center"><strong>Visualizers that sing along. Back gestures that show the way.</strong><br />Voice-reactive visualizers · Predictive back everywhere · Faster folders · Steadier NAS streaming · Beta updates</p>

Every visualizer now reacts to **voices** as well as the beat, and **predictive back** previews where you are going from every screen, the music player, and player sheets. Local folders appear sooner and count more accurately, network shares keep up with high-bitrate video, and sideload builds can follow **signed beta builds** straight from a notification.

> **ℹ️ Build tags used below:** `FongMi` = FongMi APK only · `Sideload` = every build except Google Play · no tag = every build.

---

### 🧭 At a glance

| | Feature | Where to find it | Build |
| :-: | --- | --- | :-: |
| 🎤 | **Visualizers react to voices** and turn a full 360° | Music player → Visualizer | All |
| ↩️ | **Predictive back** with three animation styles | Settings → Appearance → Animations → Back animation style | All |
| 🎬 | **Video opening and controls animations** | Settings → Appearance → Animations | All |
| 🗂️ | **Faster folders**, folder emblems, and accurate counts | Home → Folder / Tree / Library | All |
| 📡 | **Steadier SMB and SFTP streaming** for 4K remuxes | Network | All |
| 📻 | **SHOUTcast radio** mounts open again | Network → Stream URL / playlists | All |
| 🗜️ | **Compress from Media Info** | Media Info → Compress | All |
| 🧪 | **Beta Update** notifications for CI builds | Settings → About → Updates → Beta Update | `Sideload` |

---

### ✨ Release highlights

#### 🎤 Visualizers that react to voices

Every visualizer now responds to singing and speech as well as the beat. Each word sends a ripple through **Blob**, **Galaxy**, and **Particle**, a ring down the **Cuboid** tunnel, and a lift through the middle of the wavy seekbar, while Blob and Galaxy shift color with the voice. A solo instrument in the vocal range, such as a lead guitar, can trigger them too.

- **Free rotation:** drag Blob or Galaxy to turn it a full 360 degrees in any direction, including over the top and underneath. With reduced motion on, Blob still follows your drags; only its automatic spin stays off.
- **Straight from the decoder:** FongMi builds feed the visualizers the audio mpv decodes, in time with what you hear, so they no longer need the microphone permission. · `FongMi`

#### ↩️ Predictive back everywhere

On Android 14 and newer, swiping back previews where it goes: the previous screen, the Home tab, the music player collapsing into the mini player, closing player sheets, and leaving the player. Pages that slide away exit through the edge where the swipe started.

- The new **Back animation style** setting replaces the screen transition style. Choose **Expressive**, **Peek**, or **Soft fade**; the same style animates opening screens and switching tabs. Expressive is the default and replaces saved Card selections.
- The first frame of a back swipe no longer shows the page underneath through the page you are leaving (#717).
- Tabs stay ready once you have visited them, so switching back is instant, and returning from a child screen selects the right tab. The Profile tab's Recently added shelf and playlist covers no longer flash their placeholders when you come back from Settings.

#### 🗂️ Faster, more accurate local browsing

- **Files first:** Folder, Tree, and Library show playable files before optional metadata finishes loading. Tree View and the hidden-folder picker reach deeply nested `.nomedia` and dot folders without changing which folders your hidden-folder settings allow.
- **Folder emblems:** common folders such as Download, Camera, Movies, Screenshots, WhatsApp, Telegram, and Instagram show a faint icon on their folder art. Folders with a custom icon keep it.
- **Accurate counts:** Tree View counts videos that are on storage but not yet indexed by Android, including ones inside folders Android already lists, and adds their known durations to folder totals. Refreshing the storage list rebuilds the tree once instead of once per volume.
- **Blacklists per media type:** a folder blacklisted for video only still shows its audio when the browser includes audio, in both Folder and Tree View, and parent folders no longer count blacklisted files. Playlists still find their items in blacklisted folders.
- **Minimum duration:** folder listings hide files shorter than the minimum duration once their length is known, as the Library already did.

#### 📡 Network streaming that keeps up

- **SMB:** each stream keeps up to three 512 KiB reads in flight instead of waiting for one 256 KiB read at a time, so Wi-Fi latency spikes no longer starve high-bitrate 4K remuxes. Short reads ask for no more than before, and files that are still being written on the server (a download or a seed) open instead of failing with a sharing violation (#1073).
- **SFTP:** abandoning a stream after a seek ends its channel at once instead of waiting, without a timeout, for the server to drain it. At most eight channels are open at a time, below OpenSSH's default limit of ten, so rapid seeking and resuming deep into a file no longer stall playback (#1074).
- **FTP:** listings use MLSD and MLST where the server offers them. Folders with square brackets show their contents, and files with special characters in their names open from those folders.
- **Radio:** SHOUTcast mounts such as `http://host:port/;stream/1` play again through a small local relay that keeps their stream titles, and direct radio URLs skip yt-dlp.

---

### 🆕 What's new

#### 🎬 Playback and picture

- **Video opening and controls animations** both default to **Off** and offer four styles each. The opening animations, **Fade**, **Cinematic**, **Iris**, and **Curtain**, start once the first frame appears instead of uncovering a black screen. The controls styles, **Slide**, **Fade**, **Cinematic**, and **Bounce**, all follow **Animation speed**.
- **Format logos:** Media Info and the player's format badges show logos for common video and audio formats.
- **Screenshots with MediaCodec embed:** screenshots and frame captures work while `vo=mediacodec_embed` (MediaCodec embed and Dolby Vision passthrough) is active, at the video's native size and with subtitles when included (#1053).
- **Cast:** a Cast session belongs to the app rather than the player that started it, so the remote keeps working after that player closes or Android recreates mpvRx, and the seek bar holds its target while the receiver catches up.

#### 📚 Library and files

- **Compress from Media Info:** videos opened from other apps can be compressed from the Media Info screen. The output goes to Movies/Compressor when the source folder is not writable (#1055).
- The Library delete confirmation lists the files it will delete (#1057).
- **Google Play build:** Tree View works with your granted folders even without media permission, like Folder View. Files that only a granted folder can show, such as dot files, also appear in folders Android lists (Folder, Tree, Library, and Music), and whitelists and blacklists match granted folders by their real location.

#### 🔄 Updates

- **Beta Update:** enable **Settings → About → Updates → Beta Update** to be notified about signed builds from successful CI runs. Tap **Download** in the notification to download the APK and start installation. Beta builds may contain bugs. · `Sideload`

---

### 🔧 Improvements and fixes

#### 🎮 Player

- The first moments of audio are no longer muted when a file loads; playback starts after the audio guard releases (#1047).
- Video-to-Audio playback keeps playing in the background (#1064). The music player's system bars follow the theme, and a sought chapter stays highlighted (#717).
- The lowest row of video controls keeps a gap from the screen edge when the navigation bar is hidden, matching the top bar's margin in landscape. Above a landscape seekbar, the custom (Lua) buttons sit as far from the track as the buttons below it (#717).
- Anime4K reads Android's thermal headroom the right way round and ignores invalid readings (#1058).
- Imported YouTube cookies always win over stale cookie options in custom yt-dlp options or `mpv.conf`.
- The media notification draws the repeat-off icon correctly and labels each repeat mode.

#### 🎵 Music and library

- Artists and Albums read Matroska tags from `.mka` files (#1060).
- Up-next rows load covers at row size through the shared thumbnail cache, the player's volume sync runs only while it is visible, and the music playlists tab and library sorting do less work.
- Folders, playlists, snapshots, network lists, downloads, the Secure Folder, and file pickers no longer cut off early with the mini player showing; the last item and selection actions stay reachable above it.
- Only the real `Android/data` folder gets its scanning exception. A folder whose name merely starts the same way, such as `Android/database`, skips cache and temp folders as usual.

#### ⚡ Performance and stability

- **Lighter animations:** the now-playing bars, loading placeholders, the dimmed backdrop behind player sheets, the blur on nearby lyrics lines, and expand arrows redraw only while they animate. The playlist sheet redraws only the tracks that changed.
- **Smoother everyday screens:** lyrics, the lyrics editor, the lyric line under the music controls, the audiobook chapter list, and the audio waveform follow playback without rebuilding the whole screen on every position update. Scrolling no longer rebuilds the navigation bar while its labels slide away, and long lists such as downloads, snapshots, fonts, and Jellyfin libraries reuse rows of the same kind. Copy, move, and Secure Folder progress updates about 20 times a second, so the screen behind the progress dialog stays responsive.
- Background CPU use is lower, and processes Android ends while cached are no longer reported as crashes (#1061).
- Fixed a crash while checking for updates that was reported with the Coral theme. No theme change is needed.

#### 📺 Android TV

- Leaving MediaCodec playback is faster, and D-pad focus reaches the subtitle actions (#1063).

#### 🎨 Look and feel

- The legacy navigation bar is rounded along the top, and browser headers keep their rounded lower corners when you select items.

---

### 🧹 Changes to previous features

- **Back animation style** replaces the screen transition style, and **Expressive** replaces saved **Card** selections.
- **Supported Codecs** shows HDR support with the original text chip again instead of codec logos, and the player's format badges no longer show the subtitle format or CC/SDH badges (#717).
- **Video renderer:** `gpu-next` stays off unless you turn it on in **Settings → Decoder**. Vulkan remains opt-in.
- Visualizers no longer ask for the microphone permission. · `FongMi`

## 3.2.0 — Playback

**Release date:** November 28, 2026 · [Compare every change since 3.1.1 →](https://github.com/Riteshp2001/mpvRx/compare/v3.1.1...v3.2.0)

<p align="center"><strong>Your player, your layout. Better listening, wherever you go.</strong><br />Player layout switching · Sharper album art · Background playback · Music sleep timer · LAN discovery · Watched threshold</p>

Switch between the **video and music player layouts**, enjoy sharper covers and more animated artwork, and choose how video behaves when you leave the player. This update also makes seeking smoother, finds more servers on your network, improves sheets across the app, and gives you control over when videos are marked watched.

> **ℹ️ Build tags used below:** `FongMi` = FongMi APK only · `Sideload` = every build except Google Play · no tag = every build.

---

### 🧭 At a glance

| | Feature | Where to find it | Build |
| :-: | --- | --- | :-: |
| 🔀 | **Switch player layouts** without changing the playing file | Player → Switch to audio / video player | All |
| 🖼️ | **High-quality covers** and more motion artwork | Settings → Audio → Artwork | All |
| 🌙 | **Music sleep timer**, including end of song | Music player → Playlist → Sleep timer | All |
| 🎧 | **Simpler background playback** and Back controls | Settings → Player → Background playback / Auto Picture-in-Picture | All |
| 📡 | **Find more local network servers** | Network → Find nearby servers | All |
| ✅ | **Choose the watched threshold** | Settings → Player → Watched threshold | All |
| 📺 | **Adjust TV remote seeking** | Settings → Player → Seeking | All |
| 🌈 | **Linear Passthrough** HDR mode | HDR Screen Output | All |

---

### ✨ Release highlights

#### 🔀 Switch between music and video layouts

Choose the player presentation that suits what you're playing. The video player has a **Switch to audio player** button, and the music player has a **Switch to video player** button. Playback continues as you switch. Audio shown in the video layout uses the same high-quality cover as the music player when available. With video-based orientation selected, audio follows its audio orientation setting instead of being forced to portrait by square artwork. The player follows the selected layout for system bars, volume and brightness feedback, and picture-in-picture.

On tablets, **Dual-pane music player on tablets** lets you choose whether the queue and lyrics appear beside the music player (#1028).

#### 🖼️ Sharper covers and more motion artwork

**High-quality artwork** is on by default. It looks for a matching Apple Music cover up to 3000 px, then a TIDAL cover, even when the file has embedded art. Downloaded covers are cached for later playback; the existing artwork remains the fallback.

- **TIDAL video covers** no longer need developer credentials. **Spotify Canvas** can be used as a final motion-art source with your Spotify session cookie. · `Sideload` for Spotify Canvas
- Motion clips are cached while they loop and fade in when ready. Immersive artwork fills the screen, and swiping the cover changes tracks as soon as you release it.
- Embedded covers in Matroska audio files are found more reliably, including in the mini player.

#### 🎧 Background playback that is easier to control

Music and audiobooks keep playing in the background. For video, one **Video Player Background Playback** switch covers Home, app switching, and screen-off. Long-press the player's background button to keep the current video playing once, even when the switch is off.

- **Back keeps the video playing** lets Back return to the list while a video continues with notification controls, or close the video instead. **Back enters picture-in-picture** separately controls whether Back enters PiP when auto-PiP is enabled. Android TV keeps its Back-to-close behavior.
- The system media notification appears while playback is in the background and works without notification permission. Playback ends and its position is saved when you clear mpvRx from Recents.
- The **video mini player** and swipe-down-to-minimize gesture have been removed; the audio mini player remains. The old audio background switch, per-video background choice, screen-off-only option, and notification-style selector have also been removed (#1027).
- Read-ahead cache is preserved when the video surface is lost, so returning from the background need not download the same buffered data again. Audio focus is reacquired when playback starts, unless **Ignore audio focus** is enabled.

#### 🌙 A sleep timer for music

Open the timer from the music player's playlist. Choose 5, 15, 30, or 60 minutes, enter a custom time, or stop at the **end of the current song**. The timer survives collapsing the music player.

#### 📡 Find more servers on your network

**Find nearby servers** now checks the local subnet for SMB, FTP, SFTP, and WebDAV services as well as advertised servers, helping find shares that do not announce themselves. DLNA discovery and connections are more reliable; live tuner streams can play without a known length, and available artwork, artist, and duration are carried into playback (#1017, #1033).

---

### 🆕 What's new

#### 🎬 Playback and picture

- **Watched threshold:** choose the percentage at which a video is marked watched, or turn automatic marking off. The default remains 95%. Music is no longer treated as watched video or offered video watched actions.
- **Linear Passthrough** adds an hdr-toys BT.2100 PQ output mode for compatible HDR displays. HDR screen output remains off by default; when enabled, Linear Passthrough is the default mode, with a compatible fallback where needed.
- **Choose the TV seek step:** select a preset or a custom 1–120 seconds. Holding the remote button still accelerates the seek; the default is 10 seconds.
- **Audio output sheet:** see the current media output, change the output through Android's picker, and adjust media volume where Android allows it.
- **Swipe settings:** choose whether swipes switch main pages, independently of inner tabs, and use separate swipe actions and zones for audio and video items (#717).

#### 📚 Library and files

- **Hidden folders** show an eye-off badge. Granted `.nomedia` folders also appear in Library and Tree views where supported, including Play Store Tree mode.
- **Sharper thumbnails:** thumbnails are generated at the size needed for their cards using up to eight cores, without the old quality cap. The thumbnail quality and processing-core settings have been removed; older cached thumbnails regenerate.
- Recently Played and Recently Added shelves show watched checkmarks and honor grayscale watched thumbnails. Resolution chips use the dimensions known to MediaStore, and subtitle chips better distinguish ASS, SSA, and PGS.

#### 🎨 Sheets and controls

- Bottom sheets and player panels have been refreshed across the app, with clearer headers and more consistent sizing and dragging on phones, tablets, and landscape screens.
- Player panels retain their Liquid Glass backdrop and opacity, while native HDR uses its compatible translucent treatment. The video controls keep a stable bottom safe area when system bars appear or disappear.
- The audio button highlights active audio filters. On the first and last queue items, unavailable previous and next buttons are dimmed unless repeat-all wraps the queue.

---

### 🔧 Improvements and fixes

#### 🎮 Player and statistics

- Swipe and seekbar scrubbing no longer block the UI while mpv processes seeks; the seek thumb stays at the requested position until playback catches up. Seeking within the cache no longer shows a misleading network buffering spinner.
- Videos without a saved position start without waiting for a resume-state restore. Network playback and pinch zoom avoid unnecessary work on the main thread.
- Open panels and sheets are better protected from accidental dismissal, and closing them keeps previously hidden player controls hidden.
- Statistics can remain visible with Ambient. On `FongMi`, mpv's OSD is layered above Ambient and album art, including in picture-in-picture. The music layout turns statistics off; switching to the video layout makes them available again. Sync statistics now respect window inset padding.
- Subtitle window scaling was removed. The bundled mpvlib update fixes decomposed Korean Hangul in subtitles across all builds (#1026, #1037).

#### 🎵 Music, library, and network

- Media notifications and system or Bluetooth controls handle player returns, background transitions, and playback state more reliably. Optional microphone and notification permissions are requested in response to relevant actions instead of repeatedly on return to the app.
- Opening a deleted file no longer crashes the app, and refreshing the library picks up newly downloaded media more reliably (#1032).
- TV stream entry is placed below saved connections and bookmarks and no longer opens the keyboard merely on focus (#1035). Jellyfin credits wrap instead of overflowing.
- Video and subtitle metadata are refreshed more reliably; ASS/SSA and PGS tracks are labeled more accurately.

#### 🧹 Changes to previous features

- Automatic black-bar detection and cropping for Ambient have been removed. Fit, Stretch, Crop, and manual zoom remain available.
- The automatic missing-subtitle-font downloader and its setting have been removed; subtitle font handling now relies on mpvlib.
- Preview builds and the preview update channel have been retired. Updates now follow stable GitHub releases.
- The native playback backend has been updated to **mpvlib 1.1.8.9**.

---

## 3.1.1 — Motion

**Release date:** November 23, 2026 · [Compare every change since 3.0.2 →](https://github.com/Riteshp2001/mpvRx/compare/v3.0.2...v3.1.1)

<p align="center"><strong>Smoother motion. Richer detail. More ways to play.</strong><br />Motion interpolation · Dolby Vision passthrough · Media format badges · Torrent downloads · Floating lyrics · TV file picker</p>

This is the biggest mpvRx update since 3.0.0. The **FongMi** build adds **GPU motion interpolation** and **Dolby Vision passthrough**. All builds get **media format badges** and a rebuilt **Media Info** screen. You can also **download torrents** to watch offline, let **Ambient trim baked-in black bars**, browse files with the **Android TV remote**, keep **floating lyrics** visible over other apps, and sync lyrics yourself in the new **lyrics editor**. Hundreds of smaller improvements and fixes are listed below.

> **ℹ️ Build tags used below:** `FongMi` = FongMi APK only · `Sideload` = every build except Google Play · no tag = every build.

---

### 🧭 At a glance

| | Feature | Where to find it | Build |
| :-: | --- | --- | :-: |
| 🎞️ | **Motion interpolation** up to your display's refresh rate | Settings → Decoder, or the **Motion Interpolation** player button | `FongMi` |
| 🌈 | **Dolby Vision passthrough** and **MediaCodec embed** | Settings → Decoder | `FongMi` |
| 🏷️ | **Media format badges** and a rebuilt **Media Info** | Settings → Player Layout → Media format badges | All |
| 📥 | **Torrent downloads** for offline viewing | Torrent file picker → Download | `Sideload` |
| 💡 | **Ambient black-bar trimming** | Aspect → Fit Screen, then turn on Ambient | All |
| 📺 | **Remote-friendly file picker** | Open File on Android TV | All |
| 🎵 | **Floating lyrics** over other apps | Settings → Audio → Floating lyrics | All |
| ✍️ | **Lyrics editor** with tap-to-sync timing | Music player → Lyrics → Edit lyrics | All |
| 🎛️ | **Live player settings** with search and favorites | Player → More → Player settings | All |
| 🔈 | **Audio output** choice and **surround passthrough** | Settings → Audio | All |
| 🌐 | **DLNA / UPnP** server browsing | Network | All |
| 🎨 | **Light, dark, and AMOLED palettes** | Settings → Appearance → Custom theme | All |

---

### ✨ Release highlights

#### 🎞️ Smoother motion with GPU frame interpolation · `FongMi`

Watch 24 and 30 fps video with fluid motion. **Motion interpolation** generates in-between frames on the GPU, up to your display's refresh rate or a fixed target you choose.

- **Turn it on** in **Settings → Decoder → Motion interpolation**, or add the **Motion Interpolation** button to your player layout. Tap the button to toggle it, or long-press it for **Motion settings**. The button lights up while interpolation is running and uses a softer accent while it waits for a requirement.
- **Pick a target FPS.** **Auto** goes up to the display's maximum refresh rate. A fixed rate caps it where you want it. Picking a rate also turns interpolation on.
- **See what it's doing.** A live status line shows the current state (*Interpolating*, *Passthrough*, *Waiting*, *Paused*, *Unsupported*, …) along with source fps → output fps · display Hz.
- **Clear requirements.** It needs **GPU Next with Vulkan** and a device with **Vulkan 1.2 (Android 10+)**. If your renderer isn't set up, **Use GPU Next + Vulkan** switches it for you; reopen the video to apply. It does not run with MediaCodec embed. If `mpv.conf` sets `video-sync`, it must use a `display-*` mode.

#### 🌈 Dolby Vision passthrough and direct video output · `FongMi`

- **Dolby Vision passthrough** lets a compatible Android decoder handle Dolby Vision itself. Devices without a Dolby Vision decoder use the HDR10 base layer when the file has one, instead of playing sound with no picture.
- **MediaCodec embed** sends decoded video straight to the screen. Subtitles and the OSD stay on a separate layer, and the picture still follows aspect, crop, zoom, and pan.
- **Dolby Vision Profile 7:** choose Automatic, keep the enhancement layer, use the HDR10 base layer only, or convert to Profile 8.1.
- **Vulkan frame import:** Automatic, direct sampling, compute shader, or fragment shader.
- **Hold last frame between videos** removes the black flash when the next file starts.
- **Video Quality** shows Dolby Vision details, and tracks derived from Dolby Vision are labeled with their DV profile.

#### 🏷️ Media format badges and a rebuilt Media Info

See what you're playing at a glance. Badges below the video title show resolution, video codec, bit depth, and HDR format (**HDR10**, **HDR10+**, **Dolby Vision**). They also cover **IMAX** and **3D**, audio formats such as **Dolby Atmos**, **TrueHD**, **Dolby Digital Plus**, **DTS:X**, and **DTS-HD MA**, the channel layout, and the release source (Remux, WEB-DL, Blu-ray, …). Badges appear on phones, tablets, and Android TV.

- Toggle them in **Settings → Player Layout → Media format badges**. **Colorize media format badges** switches between brand colors and theme-colored symbols with grayscale logos.
- **Media Info** opens from the new ⓘ button beside the player title. It is now a structured overview that uses the same badges, plus subtitle format badges for SRT, ASS/SSA, WebVTT, TTML, PGS, VobSub, SBV, and STL. For network streams, it shows everything the player can read from the stream. The Thumbnail tab was removed.

#### 📥 Download torrents to watch offline · `Sideload`

Open a magnet link or `.torrent` file and choose **Download** instead of Play. For a torrent with several media files, use the download button next to the file you want. The picker shows whether each file is queued, downloading, ready to retry, or downloaded.

Track or cancel the transfer in **Downloads**. Finished files are verified before they appear in the `Torrents` subfolder of your download location. Closing the picker or starting playback does not stop a queued download.

#### 💡 Let Ambient trim baked-in black bars

Choose **Fit Screen** and turn on **Ambient**. mpvRx checks several frames for black bars baked into any of the four edges, trims the bars it can confirm, and lights the space around the picture. If it cannot confirm a bar, it leaves the frame alone. Turning Ambient off restores the original framing.

The regular aspect modes remain **Fit Screen → Stretch → Crop**. Stretch, Crop, and custom ratios do not auto-trim. The scan does not run continuously. For a film that changes aspect ratio during playback, use Fit Screen with Ambient off to keep every frame intact.

#### 📺 Browse files with the Android TV remote

**Open File** now uses mpvRx's full-screen picker for internal storage and readable USB drives. Larger rows and a clear focus outline make it easier to see what the remote will select. **Back** returns focus to the folder you just left, even when that folder has scrolled off-screen.

Choose **Search** to filter the current folder. If a location is inaccessible, use **Grant access**, or switch to the system picker if the TV has one.

#### 🎵 Floating lyrics and a built-in lyrics editor

- **Floating lyrics:** enable it with audio background playback and grant Android's **Display over other apps** permission. The lyrics pill docks on either side of the screen, reopens the player, and can be hidden until you reopen mpvRx.
- **Edit and sync lyrics yourself:** select a line and tap **Set time** as the song plays; the editor advances to the next line. You can nudge timing by ±0.1 s, insert or delete lines, paste plain text or LRC, or clear all timestamps to keep plain lyrics. Edits are stored only in mpvRx and never change your audio file. **Restore original lyrics** reloads the embedded, local, or online version.
- The lyrics source list now labels timing quality: **Word-synced**, **Partly word-synced**, **Line-synced**, or **Plain text**.

#### 🎛️ Player settings without leaving playback

Open **Player settings** from **More** while the video keeps playing. You can search every player setting, pin favorites with the heart, and open nested pages. Most changes apply to the running video right away. Settings that only take effect after a restart, or that `mpv.conf` controls, are clearly marked.

---

### 🆕 What's new

#### 🎬 Video and picture

- **HW+ explains what it can't run.** Mirror, vertical flip, CPU debanding, and Anime4K ArtCNN need CPU frames. Instead of skipping them silently, mpvRx shows a warning with a **Use HW** action that switches the decoder and then applies the feature.
- **Online video quality picker:** HLS master playlists start at the highest-quality rendition, and you can switch renditions from **Video Quality**, including on live streams. An `hls-bitrate` setting in `mpv.conf` still takes precedence.
- **Live streams** show a **LIVE** badge in the seekbar, and audio files can show mpv-decoded album art. Compatible renderer changes apply without reopening the file. · `FongMi`
- **Linear HDR** keeps inverse tone mapping on and tone mapping set to Clip. Each of these options explains how to hand control to `mpv.conf`.

#### 🔊 Audio

- **Audio output:** choose **Auto**, **AudioTrack**, **AAudio (low latency)**, or **OpenSL ES**.
- **Surround passthrough** sends audio over HDMI or optical to a receiver: Dolby Digital; Dolby Digital and DTS; or everything, including TrueHD and DTS-HD. If the output can't take a format, mpvRx decodes it instead.
- **Ignore audio focus** keeps playback going alongside other apps without pausing or lowering the volume.
- **Spatial audio** widens stereo tracks for a more immersive sound.
- **AutoEq headphone correction:** search for your headphones and apply a measured preset. The equalizer now has separate **Tone**, **Bands**, and **AutoEq** tabs, with Harman reference curves (In-ear 2019, Over-ear 2018).
- **External audio discovery:** mpvRx finds matching audio files next to the video and restores your pick on the next open.
- **Audio Properties** shows title, artist, album, album artist, genre, composer, date, track and disc numbers, ISRC, label, copyright, codec, and channels.

#### 🎵 Music player

- **Animated album covers** can also come from **TIDAL** (with your developer credentials) when Apple Music has none. Apple Music matching needs no account, and a still cover remains the fallback.
- **Immersive artwork:** edge-to-edge album art in portrait and landscape.
- The **mini player** has previous, play/pause, and next buttons, and choosing another song can keep it minimized.
- **Format badges** on now-playing artwork get a gold finish and a soft glow that respects reduced motion.
- New footer toggles show or hide **album artwork** and the **visualizer**. A new **Free** audio orientation is available for full-screen and in-app playback.

#### 💬 Subtitles

- **Download missing fonts:** when subtitles use a script, emoji, math, music, or symbol characters that no system font covers, mpvRx downloads a matching Noto font and redraws the current line. Find it under Subtitles → Fonts (on by default).
- **Pinch to resize** a held subtitle with a second finger. When you lift that finger, the remaining finger keeps dragging without a jump.
- **Nested discovery** finds matching subtitles up to two subfolders below the video, including on saved network sources.
- **Box corner radius** rounds the subtitle background box.
- Image subtitles get **recolor** and **brightness** settings, and primary and secondary subtitles get a **vertical shift**. · `FongMi`

#### 🌐 Network and streaming

- **DLNA / UPnP:** browse nearby media servers, including their folders, albums, and playlists, or add a server by its device description URL. Saved items keep their server reference even when the playable URL changes, and playlists keep their order (#936).
- **YouTube cookies:** if YouTube asks for sign-in or verification, import a Netscape `cookies.txt` and retry the video once. Manage the file under **Network → YouTube cookies**. Only unexpired YouTube cookies are kept, in private storage excluded from backups. `Sideload`
- **Jellyfin discovery:** new **Critics' Choice** and **Popular Studios** shelves, plus a redesigned series page with a clearer episode list and actions.
- **Jellyfin offline sync:** watched status and resume positions of downloaded Jellyfin movies and episodes sync back to the server when you're online again. Offline progress shows in the app right away.
- **Custom AI provider:** use any **OpenAI-compatible Chat Completions** endpoint with an optional key and a model ID, or fetch the model list and check access. Error messages never show your key.

#### 📚 Library, Profile, and files

- **Continue Watching** is an optional, collapsible shelf above the folder list. It shows playback progress, time remaining, and a **See all** action.
- **Profile layout:** reorder or hide Profile cards, sections, and individual statistics. Resetting the layout keeps your history. Profile adds a **Recently added** shelf, and mixed audio and video rankings now use **Most played** (#993).
- **Space check before copying or moving:** the folder picker shows how much space is needed and how much is free, and blocks destinations without room. Moves within the same storage are renames and need no extra space (#980).
- Folder deletion can remove nested media. **Grayscale watched thumbnails** is now a toggle in Sort & View.

#### 🎨 Look and feel

- **Custom palettes:** edit separate **light**, **dark**, and **AMOLED** palettes. Start from any theme, then adjust contrast, surfaces, and filled-button colors, with a preview and a reset for each color (#952).
- **Material 3 Expressive fields:** text fields, dropdowns, and number inputs share one connected style, with animated focus corners and validation messages.
- **Connected dock:** the mini player and navigation bar join into a single stacked dock. A switch under **Appearance → Navigation actions** restores the classic separate panels.
- **New toasts:** in-app messages come in normal, success, info, warning, error, and loading styles. They stack, can be swiped away, and can be turned off with **App toasts** under **Gesture and Action Overlays**.
- **Festival icons:** a date-based seasonal icon appears beside the title, and tapping it shows a greeting.
- New installs start with the **Lavender** theme and centered landscape playback controls. Existing choices are kept.

#### 📺 Android TV

- The TV control bar shows the active decoder (**HW+**, **HW**, **SW**, or **Auto**) and opens the decoder chooser.
- **Press Back twice to exit** asks again before leaving the player or closing the app.
- Subtitle, audio, and folder pickers open the system picker when the TV has one, and fall back to mpvRx's own lists when it doesn't.

#### 📊 Statistics and developer tools

- Choose a default **Statistics** page, **Console**, or **Off** from **More**. Swipe to scroll long pages or Console output without changing volume or brightness.
- **Page 7** brings time, network, battery, thermal, CPU, memory, cache, and torrent details into the native overlay. Android-only readings are only sampled while the page is visible.
- **Page 4** starts with a searchable gesture guide that uses native mpv symbols, and Console text is easier to read in portrait.
- Playback statistics are translated into every supported language.
- The full-screen **Lua editor** has an edge-to-edge code canvas, an immersive mode, and a discard prompt. **Save As** keeps the original filename and extension instead of adding `.txt`.

---

### 🔧 Improvements

#### 🎮 Player controls and seeking

- **Choose where playback controls go:** **Center of screen**, **With button row**, **Above seekbar**, or **Below seekbar**, set separately for portrait and landscape. The layout preview follows your choice, and side groups fade at the edge when they overflow.
- **Faster seeking:** seeks snap to keyframes by default. Exact seeks stay on with **Use precise seeking**, for videos under 2 minutes, and for A–B loops. Scrubbing shows frames while you drag, network streams avoid unnecessary precise seeks, and releasing the seekbar no longer causes a second seek that froze the picture.
- **Taps that feel like YouTube:** the seek animation matches YouTube on the web, and repeated taps on the same side add to one running total. **Require double tap for every seek** makes every jump need a fresh double tap. **Single tap on left** and **Single tap on right** run the side action with one tap.
- **Zoom snaps** near Fit, screen fill, and the detected black-bar edge. Keep pinching to pass a stop. Picking Fit, Stretch, Crop, or a ratio resets manual zoom and pan.
- **Bottom sheets adapt to the screen:** long content can expand in portrait, landscape sheets use up to 85% of the screen height, and settings pages get compact draggable headers.
- **More** uses larger, fully tappable Statistics and Anime4K chips with a prominent selected state. Both rows still scroll horizontally and show TV focus.
- Buttons and player titles are slightly larger. Zoom and speed values are shown large and centered, and compact controls show the current speed next to its icon.
- The thin playback-progress line is back in the persistent status display. Long titles scroll when they don't fit.
- **Skip chips** now name what they skip (intro, recap, outro, credits, or preview), and skip markers are recognized in more languages.
- A **manual rotation** lasts until the next media launch, across next and previous videos, PiP, and the mini player (#949). Tablets and foldables follow the system orientation.
- Queue reordering is steadier and no longer jumps rows on release (#717). Speed presets fill the sheet width, and the Playlist and Lyrics Translate sheets match the other frosted player sheets.

#### 🎵 Music, audio tracks, and subtitles

- **Audio track choice you can trust:** a track you picked yourself, including **Audio Off**, is restored before any automatic choice, even when loading in the background. Otherwise, preferred languages are tried in order, with regular tracks favored over commentary or description tracks. If `mpv.conf` sets the audio language, mpv stays in charge.
- **Subtitle preferences** are checked in order, support regional tags and two- or three-letter language codes, and respect a saved **Subtitles Off**. Picking a matching sidecar file no longer overrides your preferred language.
- Embedded covers are kept at full resolution, with better folder-artwork fallbacks (#717).
- The tablet landscape music player always uses two panes. Album transitions, lyric edges, and lyric spacing are smoother.
- The **particles** visualizer has denser, sharper particles with beat-driven highlights. Particles and the blob respond to touch and to mouse or stylus hover.
- Online caption language matching is improved, and web streams reload when caption settings need to take effect.

#### 📚 Library and appearance

- Tree, list, grid, and search highlight the title you played most recently. New thumbnails fade in from a soft blur.
- ZIP archives show thumbnails for stored entries, and ZIP playback progress appears in playlists and ZIP folders. Added playlists appear before the built-in favorites.
- Jellyfin featured cards adapt to tablet widths, and titles, ratings, and artwork fit their cards without clipping or double outlines.
- **Liquid Glass** uses a lighter overlay and vignette so subtitles are easier to read. Labels stay readable even without button backgrounds, and slider and switch handles blend in your dynamic colors.
- Your app wallpaper stays in place while the music player expands or collapses.

#### ⚡ Performance

- Faster player startup: the video surface is created while the core prepares, and unchanged scripts are reused instead of copied again.
- Artwork work and memory are capped. Remote originals are saved straight to disk, and image caches are released under memory pressure.
- Playlist discovery stops when its screen is paused, which prevents background CPU use that could get the app killed.

---

### 🐛 Fixes

#### Playback and overlays

- **YouTube Ambient:** toggling the effect fades the lighting instead of resizing the video. The effect follows aspect and zoom changes, keeps the last good sample through brief capture failures, steps aside for Statistics and Console, and keeps app-drawn subtitles inside the picture.
- Audio-only playback covers the video layer first, so a previous frame or an embedded cover-art video no longer flashes behind the music player.
- Tapping the seekbar no longer pauses playback. Hold-to-speed gestures no longer block the UI while waiting for mpv, and tapping dismisses volume or brightness feedback without triggering a playback action.
- Returning from Picture-in-Picture opens straight into the video's orientation. The music player respects Android's rotation lock, and the mini player keeps showing A–B loops.
- Fixed a renderer wait that could stall reopening a video for several seconds. Audio continues smoothly when the video surface changes or the playback service starts.
- Fixed a saved audio track sometimes being ignored, which could leave a video silent.
- Fixed videos with `#` in the filename playing without a picture (#943).
- Fixed duplicate lyric translations and duplicate subtitle picker rows (#931). Clip exports include embedded subtitles again, including ASS (#940).
- Statistics and Console no longer get out of sync with their buttons, and choosing **Off** also cancels a temporary Statistics display.
- Double-tap seeking is reliable again for repeated taps (#905).

#### Network, storage, and interface

- HLS streams no longer start at the lowest quality.
- ISO playback over WebDAV uses better range reads and no longer freezes the interface (#926, #928, #929). The IPTV browser accepts larger playlists.
- Fixed casting local media when the TV is reachable through a network other than the device's default connection (#944).
- Screenshots of network streams are named after the title instead of the URL.
- Storage pickers return Home to the storage list when you have more than one volume and stop Back at volume boundaries. Playback gestures beside subtitle tuning panels follow the panel's settings (#995, #996).
- Network address fields keep keyboard focus while suggestions are shown (#913). Copy confirmations no longer appear twice, and player titles are larger (#947, #948).
- Fixed an AAC metadata crash and stopped incomplete probes from getting stuck in the video cache. Fixed wallpaper preview flashes.
- **Settings import** keeps valid entries and reports how many were skipped. An unrelated crash or early exit no longer undoes a valid import (#951).
- Tree view markers and Liquid Glass controls display correctly again (#953, #965).
- Secure Folder biometric unlock is more reliable. On Google Play, canceling Android's move approval removes the temporary copy. Restore checks that each write succeeded and never overwrites existing files.

---

### 📦 Compatibility and removals

- **Google Play is now a separate package.** It uses `com.gyrolet.mpvrx`, while sideload builds keep `app.gyrolet.mpvrx`. Direct media links work on Play, but yt-dlp, torrents, and the sideload updater are not included. Microphone and Wi-Fi hardware are now optional, so more devices can install it. Play builds show a **Tester** badge.
- **FongMi direct output has trade-offs.** GPU effects are limited with MediaCodec embed, and Dolby Vision passthrough is unavailable while Liquid Glass draws the video.
- **Android 8 is still supported.** Android 8–11 can use the system installer fallback again. Stable and Preview update channels remain; the separate Experimental channel was removed.
- **Replaced:** the standalone **Auto crop black bars** toggle is replaced by Ambient's automatic trimming. The **Switch songs in mini player** setting was removed because the mini player now always has previous and next buttons.
- **Removed:** the two-finger playback-speed swipe, the PaxSenix lyrics provider, the player button background-hiding option, and the Media Info Thumbnail tab. Spotify Canvas covers and KU100/SOFA headphone processing, briefly available in preview builds, were also removed. Apple Music and TIDAL motion covers, other lyrics providers, and stereo widening remain.

---

### 🧰 Under the hood

- **mpvlib 1.1.8.8** across the Standard, Non-Vulkan, FongMi, and Play Store builds.
- Built against Android SDK 37.2, with Gradle 9.8.2 and refreshed dependencies. The minimum and target SDK levels are unchanged.
- Google Play builds now use full R8 optimization, with mapping files archived for crash reports.
- Manual audio choices are stored separately from automatic ones. Existing libraries are migrated automatically.

---

### 🙏 Thanks

- Everyone who reported issues and tested preview builds, including the reports behind #717, #905, #913, #926, #928, #929, #931, #936, #940, #943, #944, #947, #948, #949, #951, #952, #953, #965, #980, #993, #995, and #996.
- [Resonada](https://gitlab.com/resonada/resonada) for the audio-format artwork and AutoEq data, and the [AutoEq](https://github.com/jaakkopasanen/AutoEq) project for its headphone measurements.

## 3.0.2 — Android TV, Music and Playback Improvements

**Release date:** October 25, 2026

This release brings dedicated Android TV navigation and playback controls, a phone-to-TV remote, a live expandable music player, ISO file discovery, and improvements throughout playback, Jellyfin, library management and app updates. The notes below cover the changes since 3.0.1.

### Music Player

- **Live expansion from the mini player:** Tapping or swiping up the music mini player grows it into the full player inside the app instead of opening a separate screen. The motion is drawn from the live player rather than a saved snapshot, follows your finger in both directions, can be caught mid-way, and supports predictive back to collapse it again.
- **Uninterrupted playback while expanding:** Playback stays with the background service the whole time, so expanding or collapsing never re-attaches the player or pauses the audio. Lyrics, the queue and the sleep timer stay as you left them between visits. Video and Android TV still use the full player screen.
- **Back returns to the mini player:** On phones and tablets, Back from the expanded music player collapses it on the first press and keeps the current browser tab or folder. Covered browser callbacks no longer intercept the player's Back gesture or send the app to Home, and the new TV focus groups stay limited to TV. Open player sheets and fullscreen lyrics still close first.
- **Animated album artwork:** Optional Apple Music animated covers include improved song, artist and album matching, more reliable discovery and retry handling, and a still-cover fallback while loading or when the artwork surface is unavailable. Motion artwork plays without taking audio focus or enabling its audio tracks.
- **Sharper album covers:** Fullscreen and album artwork are cached for their display size instead of enlarging the small thumbnails used in song rows.
- **More reliable synced lyrics:** Lyrics parsing checks whether line timing is usable before treating lyrics as synchronized.

### Player

- **Ambience rendering fixed:** Corrected shader errors that could turn playback blue or corrupt the picture when enabling Glow, Ambilight, Cinema, Echo or Mirror on OpenGL ES. Vignette fading now uses defined shader math across GPU drivers.

- **Regular controls when glass is off for HDR:** With Liquid Glass on and "Liquid glass in HDR mode" off, turning on HDR output now switches every player control, slider, sheet and panel to its regular look, exactly as with Liquid Glass off, instead of glass buttons that could no longer show the video behind them. The same applies whenever HDR output is controlled by mpv.conf.

- **Buttons beside play/pause in landscape:** With play/pause placed below the seekbar, the left and right button groups now sit on either side of it in the same row instead of taking a row of their own. If they do not fit, they scroll sideways and fade out at the edge that has more buttons.

- **Button background opacity:** The setting is now a level for every player button background, including the title, chapter, speed, decoder, zoom, A-B loop and frame-navigation pills, play/pause, the cast button, custom Lua buttons and the skip chip. The default keeps the usual see-through look, 100% makes all of them fully opaque and 0% fully clear; icons and labels always stay fully visible. Earlier values of the old setting are not carried over.

- **Cast button matches the other buttons:** It now uses the same round button as the rest of the player, follows Liquid Glass and the hidden-background option, and no longer flashes a large square when pressed.

- **No faint marks on see-through pills:** With Liquid Glass off, message pills such as "Resumed from" no longer show a faint shadow line through their background, because shadows now sit only outside the shape. The same applies to dragged queue and playlist rows, the media scopes overlay and the layout editor. Liquid Glass surfaces no longer paint a faint box past their rounded edges.

- **Consistent spacing around the seekbar:** The layout buttons, play/pause row, seekbar, custom Lua buttons and skip chip now share one edge margin and one gap in every layout combination. Nothing above them jumps anymore while buffering, while the volume or brightness slider shows, or while seeking with the controls hidden.

- **Videos open the right way round from the first launch:** The player no longer opens in the wrong orientation and then turns once playback starts. When the media library has no size for a video, as is common for MKV and for files opened from other apps, or no rotation, as on Android 10 and older, the player reads the size and rotation straight from the MP4, MOV, 3GP, MKV or WebM header. That read starts in the background when you tap the video, so it is normally done before the player screen appears, even from a slow SD card on first launch. If the size still cannot be found, the screen keeps its current orientation instead of guessing, and the player turns it as soon as the header or the video reports the real shape. Each launch logs how the orientation was decided, how long that took, and any later turn, so slow or wrong cases can be measured.

- **Rotation stays consistent during playback:** Preserve media-library rotation handling, use the container's rotation before the first decoded frame, and keep rotated videos at the correct shape in the mini player. A saved custom aspect ratio no longer blocks automatic video orientation.

- **mpvlib 1.1.4:** Updated native libraries, including HarfBuzz 15, FreeType 2.15, LittleCMS 2.19 and curl 8.23. The FongMi build also picks up FongMi's latest playback changes.

- **Android TV style volume and brightness:** The volume and brightness levels now show as a single sleek capsule that fills from the bottom with the same gradient as before, with the value inside at the top and the icon inside at the bottom. Both stay readable as the level rises under them. While one is showing, the seekbar, every button row, custom Lua buttons, the skip chip and the dimmed background all step aside, so only the level sits over the video.

- **Persistent status bar:** An optional line over the video shows the time, the battery level and the playback progress or estimated finish time, set up under Settings > Player controls. It stays in exactly the same place whether the player controls are showing or not, and does not move when the system bars appear. Its clock follows the player clock format and turns over on the minute.

- **HDR Toys updated:** The bundled hdr-toys shaders now match the latest upstream release, including the reworked Astra tone mapping and Bottosson gamut mapping, shared BT.2390 logic and corrected BT.2446 A processing. The new BT.2446 B, BT.2407 and Annex 5 shaders are bundled too. The linear profile for EXR and HDR images passes its stability options under their current names again, so they take effect.

- **Redesigned clip editor:** The clip panel now groups its controls into Range and Output sections of connected cards. A summary card at the top shows the clip length and has a Preview button that plays the clip and stops at its end. The start and end each have buttons that step 0.1 seconds back or forward, repeating while held, and a button that sets them to the current position. Quick lengths of 5, 10, 15, 30 and 60 seconds set the end from the start. The crop row shows the selected size and can reset it to the full frame, the audio and subtitle tracks are picked from drop-down lists, and a switch burns the chosen subtitles into the clip.

- **Streaming headers from mpv.conf:** Referrer and custom HTTP header defaults apply to playback and playlist requests, while explicit per-media headers retain priority. The in-app HLS proxy has been removed so mpv handles stream playback directly.

- **Buffering feedback during network waits:** The indicator covers opening a network item, cache stalls and seek-related waits, including when the controls are hidden, while retaining the checks that avoid misleading indicators for local playback or paused media.

- **Double-tap seeking keeps controls hidden:** Restored deferred single-tap handling so double taps on either side do not bring up or toggle the player controls.

- **Remote playback and downloads:** Improved Cast playback-state tracking, audiobook progress synchronization and download output-name reservations.

### Liquid Glass

- **The wallpaper shows through every floating bar:** With a wallpaper or an animated background on, the mini player and the selection action bar now refract the wallpaper behind them, as the navigation bar already did, instead of letting the sharp list text underneath show through the glass. This works with the legacy navigation bar too.
- **No empty glass over the video:** Until the video can be shown through the glass, for example while its first frame loads or the renderer changes, the volume and brightness level keeps its regular darker capsule instead of an empty glass outline, and the pressed seekbar thumb refracts only the track.

### Jellyfin

- **Expressive featured carousel:** The home banner is now a Material 3 multi-browse carousel. The next title peeks beside the current one, slides grow and shrink as they move, text fades in only once a slide is wide enough, and tapping a peeking slide brings it forward.
- **Library carousel:** Three or more libraries scroll as a carousel of artwork tiles; one or two stay as cards.
- **Consistent spacing:** Section titles, rows, grids, lists, search and tabs share one screen gutter that widens on tablets, so everything lines up on the same edge. Rows scroll edge to edge while their first card stays aligned with the title.
- **Cleaner cards:** Artwork corners follow their card's corners, list rows use the same tonal cards as episodes, artists show round artwork, and the library card no longer shows a square background behind its rounded artwork.
- **Clearer states:** The connect, empty-folder, no-results and connection-error screens use the app's shared expressive layout, and every Jellyfin label and accessibility description is translated.
- **Playback and artwork:** Improved subtitle handling and episode artwork fallback to the series poster. Discovery cards use more consistent poster sizes, compact gaps and whole-card selection targets.

### Settings Restore

- **Damaged backups no longer crash the app:** Restoring a configuration folder skips damaged or mismatched entries instead of failing, and reports how many were skipped. If restored settings still crash the app, including native player crashes and freezes, they are reverted automatically on the next launch.

### Crash Reporting

- **Broader crash reporting:** Capture reports for startup failures, out-of-memory errors, background crashes, native crashes, freezes (ANRs) and recorded system kills while the app is in use. On Android 10 and older, which keep no exit history, the app also detects an unexpected close while on screen and includes available session logs. Recovery can show a saved report on the next launch and return to the running app when dismissed.

### Tree Browser

- **Immediate file actions:** Deleting or moving files and folders updates Tree mode immediately; renames appear before storage work finishes. Failed or cancelled items return, successful changes remain applied through stale scans, and operation refreshes keep the current list on screen.
- **ZIP browsing:** Improved archive handling, date sorting and content-URI archive timestamps. ZIP entries no longer offer thumbnail or metadata fields that they cannot populate, and playlist toolbar actions use consistent icons and spacing.

### Media Library

- **ISO files are visible:** Recognize `.iso` and `.ISO` as playable video files in the shared file, folder, Tree, network and archive filters. System video pickers include ISO disc-image MIME types, and direct-link detection, network MIME handling, torrent file selection and folder metadata use the same format support. ISO playback continues to use mpv's native support.
- **New and extracted files appear sooner:** Discover readable videos before Android MediaStore finishes indexing them, prioritize known media and extraction folders, refresh folder caches consistently and avoid duplicates once indexing catches up. Refresh requests no longer queue behind optional metadata enrichment.
- **Scan filters, whitelist and maintenance:** Settings > Folders can skip videos shorter than a chosen length and files smaller than a chosen size, limit the library to whitelisted folders, force a full rescan, and clear the metadata and thumbnail cache. The filters and the whitelist apply to the Library, Folders and Tree views and to folder contents alike. A whitelist with no folders restricts nothing, so removing the last folder never hides the whole library.
- **Blacklist and whitelist on their own screens:** Settings > Folders keeps the scan filters with the other media library options and opens the blacklist and the whitelist on separate screens. Each shows its folders as one connected list that scrolls within the screen, with the Add folder button always at the bottom.

### Interface

- **One style for drop-down lists:** Drop-down lists across the app, including the Secure Folder security question, the connection protocol, server address suggestions, Seerr resolution, Jellyfin seasons, the audiobook source, online subtitle search filters, the lyrics provider and the subtitle border style, now open the same menu. Options are connected rows with the selected one highlighted and checked. The music source picker keeps its own design.
- **Legacy navigation bar makes way for the keyboard:** With Legacy navigation bar turned on, the bar now hides while the keyboard is open instead of sitting on top of it, so it no longer covers the content just above the keyboard while you type. It comes back once the keyboard has closed.
- **Consistent choice dialogs:** Preference pickers, including Language, use the shared centered Material 3 Expressive dialog, connected option rows and selected-state styling, with visible remote focus on TV.
- **Navigation and settings alignment:** Extended the bottom navigation surface to its full area and aligned settings sliders with their rows.
- **Wallpaper from a link:** Download a custom wallpaper from an HTTP or HTTPS image URL in the wallpaper editor.
- **Lighter defaults:** With no saved preference, Liquid Glass and external display projection start off, player controls use a simpler layout, and browser cards skip optional duration probes and size/path chips. Android 11 and older start with the legacy navigation bar; TV starts without video thumbnails or seasonal backdrops.
- **Settings organization:** Moved the Advanced language and notification group below Scripts and updated search destinations.

### Android TV

- **Dedicated TV layout:** Added a collapsible side navigation rail and player controls built for a remote, with a focusable seekbar, accelerating D-pad seeking, transport buttons, subtitle/audio/chapter controls, clock, buffering feedback and skip actions.
- **Side menu and content work together:** Right from the side menu always enters the current tab, at the item you left there where possible and otherwise at its first item, instead of jumping to whatever happened to be nearest, such as a toolbar button. Left from the edge of the content returns to the menu, and choosing a tab moves into it once it has loaded. In right-to-left languages the directions are mirrored, so the menu can be left at all.
- **Focus stays on screen:** Focus can no longer slip into tabs or pages that are not showing, and tabs are no longer prepared in the background on TV. Every screen opens with something focused, the list rather than the toolbar where there is one, and Back returns to the folder, video or playlist you opened.
- **Refresh button instead of pull to refresh:** Lists that refreshed with a pull gesture show a Refresh button above them on TV, and the remote's Refresh key works too. Phones and tablets keep pull to refresh.
- **Nothing cut off at the edges:** Content stays inside the TV-safe area, so sets that crop the picture no longer hide toolbars, the side menu or the last row. Lists still scroll to the edge, and the focused item stays about a third of the way in, so the next one is always in view.
- **Mini player:** It sits as a compact card in the bottom corner instead of covering the menu's Settings item, and its buttons can be reached with the remote. Selecting the title opens the player.
- **No invisible focus:** Floating buttons no longer hide while a list scrolls, and a hidden one can no longer take focus. Playlist grid cards show the same focus outline as other cards.
- **Remote instead of gestures:** Reordering a playlist, the tabs in settings or the custom player buttons shows Move up and Move down buttons instead of drag handles, and a custom button slot opens from its title so its fields and buttons can be reached. The image and snapshot viewers turn pages with Left and Right, with their buttons above and below. Release notes and long confirmations scroll with Up and Down once there is nothing else to move to.
- **Settings focus and TV options:** Entering a settings page moves focus into its controls, Back restores the previous row, and mobile-only settings and search results are hidden on TV without changing saved phone preferences. TV uses remote seeking and transport actions independently of touch gesture mappings.
- **Player overlays and volume:** TV sheets, sliders and HUD controls stay inside the safe area and support D-pad adjustment. Volume key changes show the player volume indicator. Touch-only brightness, PiP, projection, video mini-player, biometric and haptic behavior are skipped on TV.
- **Seeking feedback clears:** The TV seek indicator has its own restartable timeout and clears when another video loads, fixing the indicator remaining on screen after seeking.
- **Jellyfin remote navigation:** Added scoped focus, D-pad handoff, focus memory and visible highlights across Jellyfin libraries, music tabs, episodes, people and Seerr. TV library cards keep a fixed width so their focus outlines remain visible.

### Phone Remote for Android TV

- **Control a TV from your phone:** Discover mpvRx TVs on the local network and send D-pad navigation, playback, volume and text input from the phone remote screen. TV key delivery also reaches focused dialogs.
- **Pairing approval:** Compare the six-digit pairing code and approve the phone on the TV. Paired remote sessions use encrypted communication.

### App Updates

- **Native installation:** Stable, Preview and Experimental updates use Android installer sessions, requesting silent self-updates on Android 12+ with confirmation when Android requires it.
- **Optional background updates:** A separate switch downloads updates on unmetered networks and installs while mpvRx and its player are idle.
- **Reliable progress and recovery:** Downloads survive navigation and process restarts, retain resumable partials, support cancellation, and keep the sheet open while downloading or staging an install.
- **Safer handoff:** Verify the APK identity, signing certificates and version before installation, preserve a manual installer fallback, and handle permission requests and installation results through the sheet and notifications.
- **Translated controls:** New updater settings and status messages are available in all existing app languages.
- **Installation recovery:** Check the installed version on return and keep update-sheet state consistent after an installation attempt.

### Acknowledgments

- Added BitChord and Neo Player to the app's acknowledgments, alongside the credits for TV navigation and other upstream work.

**Full changelog:** [v3.0.1...v3.0.2](https://github.com/Riteshp2001/mpvRx/compare/v3.0.1...v3.0.2)

## 3.0.1 — Smoother Browsing, More Reliable Playback

**Release date:** October 21, 2026

This update builds on 3.0.0 with smoother media browsing, more reliable local and network playback, clearer media information, and a steadier update download sheet.

### Browsing and Performance

- **Smoother scrolling:** Thumbnail reads, decoding, and generation wait for scrolling to settle. Cached artwork remains visible, failed thumbnail work is throttled, and background work adapts to devices with smaller memory budgets.
- **Less background overhead:** Reuse decoded album artwork, reduce repeated media and audiobook-folder checks, and avoid repeatedly decoding watch-statistics data during playback.
- **No oversized grid gaps:** Media tiles size themselves around their visible thumbnail, title, and metadata. The fix covers Library, Folders, Tree, search, network browsing, playlists, and music grids, while allowing long titles and larger text to wrap.
- **Better screen clearance:** Lists, playlists, recents, floating action buttons, and the mini player account more consistently for navigation bars, selection bars, and system insets.
- **More reliable metadata fields:** FPS, codecs, duration, subtitles, and resolution options populate the active view when enabled. FPS can appear without Resolution, and supported fields are available in playlists, recents, and Tree.
- **More consistent sorting:** Correct playlist sort order, limit local music sorting to supported fields, and align audio-folder controls with their card preferences.

### Thumbnails and Artwork

- **Auto, MediaStore, or Native:** Choose the thumbnail generator in Appearance. Auto is the default for installations without a saved choice: it tries Android MediaStore first and uses native artwork or frame extraction when needed. Explicit MediaStore and Native choices remain independent.
- **Broader Auto coverage:** Try system thumbnails for local media, including hidden folders, .nomedia folders, and granted document URIs. Android 10 and newer use the current system thumbnail API, with the legacy API on Android 8–9.
- **One artwork policy:** Local audio and video cards, folder previews, mini-player artwork, and audio artwork honor the selected generator. Switching generators refreshes the relevant previews and caches.
- **Faster playback launch:** Opening local media no longer waits for synchronous thumbnail or artwork extraction.
- **Thumbnail information:** MediaInfo includes thumbnail previews and cache details. Network images also respect the network-thumbnail visibility setting.

### Playback and Streaming

- **Correct portrait startup:** Rotation-tagged videos use available source geometry and rotation metadata without briefly forcing a landscape window. Missing rotation stays unresolved until reliable metadata arrives, and delayed events from a previous file cannot rotate the current video.
- **Independent autoplay:** Video and audio autoplay work even when the next/previous buttons are hidden. Playback queues preserve browser order and the existing repeat behavior.
- **Accurate buffering feedback:** Show the buffering indicator for confirmed network cache waits, including stalls after seeking and with hidden controls. Local playback, pauses, file loading, and decoder restarts no longer produce false buffering indicators.
- **Missing local durations:** Only local audio and video with missing duration metadata receive the additional duration probe.
- **Updated intro skipping:** TheIntroDB integration uses its v4 media API.

### Network Browsing

- **SMB loading recovery:** Bound connection and directory-listing waits, detect broken sessions, and handle reconnection and cancellation more reliably to address folders that otherwise keep loading indefinitely.
- **More responsive SMB connections:** Improve idle-session checks and socket handling, and keep concurrent directory requests isolated.
- **Better seeking on slow servers:** Prefetch and reuse byte-range chunks so media with distant audio and video regions does not repeatedly reopen the same slow source.
- **Connection-row polish:** Keep the auto-connect checkbox fully visible within its touch target.

### Music and Media Details

- **Correct lyrics per song:** Tighten track matching and prevent lyrics from a previous song appearing on the next one.
- **Glass playlist picker:** The music player's Add to playlist sheet follows the Liquid Glass setting and shares the player's inset, keyboard, and dismissal handling.
- **Selection details:** Inspect multiple selected items in a MediaInfo-style sheet, including total size and duration, resolution and codec summaries, item and folder details, and copy/share actions.
- **Consistent information cards:** Single-media and selection details share connected quick-stat styling, with readable row shapes in AMOLED themes.
- **Clearer audio information:** Keep a plain audio-format indicator while removing artwork quality badges.
- **Better delete confirmations:** Keep Cancel aligned with Delete and let the size segment fit its content without unnecessarily stretching the dialog.

### Appearance and Navigation

- **Cleaner background transitions:** Wallpaper and animated backgrounds use a sequential fade-through transition to avoid overlapping text and ghosted content.
- **Correct glass backdrop:** Liquid Glass navigation includes the composed theme, wallpaper, or animated background in its captured backdrop.
- **Background animation settings:** Animation preferences have a dedicated screen with more consistent background-type handling.
- **Connected settings:** About and Folders use the shared expressive connected shapes.
- **Localization:** Updated settings labels and new information and download-sheet messages across supported languages.

### Updates and Downloads

- **Experimental channel:** Add signed CI builds alongside Stable and Nightly (Preview), with compact channel labels.
- **Reliable channel checks:** Recognize a changed source commit even when a CI build number is reused, and preserve the other channel's published feed during deployment.
- **Correct package selection:** Keep the installed Standard, FongMi, or Non-Vulkan distribution and the appropriate architecture or Universal package. The download sheet shows the selected package and its size.
- **Safer downloads:** Validate published APK sizes and available SHA-256 checksums, retain interrupted downloads for resuming, and recheck cached APKs before installation.
- **Persistent download sheet:** Keep one sheet through update checks, progress, failures, and installation readiness. Prevent duplicate downloads and accidental dismissal during a download, and provide inline retry and installer-permission handling.
- **Latest-build updates:** Stable, Nightly, and Experimental continue to offer the latest eligible build for their channel.

## 3.0.0 — Expressive

**Release date:** October 18, 2026

<p align="center">
  <img src="https://raw.githubusercontent.com/Riteshp2001/mpvRx/403294620e0c38b7ec965a493ff6b97efcbb4198/website/public/images/icon.png" width="160" height="160" alt="mpvRx solid purple app icon" />
</p>

<p align="center"><strong>A fresh face. More color. Your player.</strong><br />A revamped mpvRx icon · Material 3 Expressive · Liquid Glass · Profile Hub</p>

**A new chapter deserves a new face.** mpvRx 3.0.0 arrives with a revamped app icon and a refreshed interface to match. Open the player to discover connected Material 3 Expressive layouts, more control over color, and a new home for your playlists, snapshots, and watch statistics.

### 💜 Meet the new mpvRx icon

**A bold purple play mark. Softer curves. A fresh identity for 3.0.0.**

The revamped icon brings the player’s identity into focus: a rounded, ribbon-like play symbol with a distinctive detached tip, finished in solid purple. It gives mpvRx a recognizable new face on your home screen and introduces the expressive look waiting inside the app.

This is the visual centerpiece of **mpvRx 3.0.0 — Expressive**. The Classic logo remains available in App icon settings if you prefer the familiar look.

### ✨ More to explore

- **Expressive from screen to screen:** Connected shapes, full-tile selection, rounded controls, and refreshed navigation, settings, dialogs, and player panels.
- **Color picking you can see:** An HSV color wheel with an independent brightness slider, a touch-controlled color field, hue strip, RGB sliders, selected-color preview, and quick swatches. Subtitle colors also include opacity adjustment; theme colors and custom shortcut backgrounds share the same picker.
- **Liquid Glass controls (experimental):** Refractive styling for player controls and sliders on Android 12 and newer, with a dedicated settings page and an optional HDR mode.
- **Less waiting, more watching:** Saved library and folder listings appear immediately, with media changes refreshed in the background.
- **Your new Profile hub:** Recents, Playlists, Snapshots, and watch statistics together, with an editable avatar.
- **Six ways to set the mood:** Ambilight, Cinema, Echo, and Mirror join Glow and YouTube ambient modes, with quality presets and adjustment controls.
- **Hands-on subtitles:** Long-press and drag to reposition, pinch to resize, and adjust primary and secondary tracks independently.
- **Lyrics, reworked:** A new lrc.red provider, automatic provider matching, backing vocals and duets, and faster access to embedded lyrics.
- **Another way to install:** A Google Play build joins the release lineup with user-selected media folders, a universal APK, and an app bundle.
- **Under the hood:** mpvlib 1.1.3 across the release builds.

### 🚀 Three things to try first

1. **Explore the new look.** Take the revamped icon and connected layouts for a spin, then try the new picker in custom theme colors.
2. **Set the scene.** Explore ambient lighting and tune the player’s Liquid Glass controls.
3. **Make yourself at home.** Visit Profile for playlists, snapshots, recent media, and watch statistics.

---

### A New Look

#### Material 3 Expressive

- **App-wide redesign:** Navigation, media lists and grids, Music, settings, overlays, MediaInfo, Downloads, and Navidrome screens follow Material 3 Expressive shapes, typography, and motion.
- **Connected settings:** Preference rows join into connected groups with section markers, and settings groups use flat tonal surfaces instead of background cards.
- **Expressive dialogs and menus:** Confirmation dialogs, playlist forms, the sleep timer, dropdowns, and popups share one expressive style, and menus open anchored to the control that opened them.
- **Full-tile selection:** Selecting media fills the whole tile with connected shapes in grid and list layouts, including Songs, Albums, Artists, and Playlists in Music.
- **Player sheets:** Audio, subtitle, quality, chapter, playlist, speed, aspect, stats, and post-processing sheets share consistent selected and unselected states. The controls drawer keeps three columns on every screen size, and draggable panels have proper headers.
- **Material Symbols:** Hand-drawn icons were replaced with Material Symbols, search fields use the expressive style, and browser titles use variable display type.
- **Interface scale:** The default app interface scale is now 0.95 for a slightly denser layout.

#### Liquid Glass

- **Experimental feature:** Available on Android 12 and newer. HDR glass is separately optional; rendering and performance can vary by device.

- **Real refraction:** Liquid Glass bends light with lens curvature and physics-based highlights, and falls back to standard Material controls when turned off.
- **Live video behind the glass:** Player controls, sheets, and panels refract the playing video in real time, even while zoomed or panned. HDR video is supported, and the glass waits for a rendered HDR frame before sampling it.
- **More glass surfaces:** The seekbar (with a liquid thumb), brightness and volume sliders, subtitle color sliders, the selection bar, player update pills, the cast button, and music sheets all use glass.
- **Dedicated settings page:** A Liquid Glass page under Appearance offers opacity, blur, refraction, and chromatic aberration controls with a live preview.
- **Frosted navigation:** A progressive blur sits behind the floating navigation bar.

#### Navigation and Motion

- **Floating navigation:** The bottom bar gained spring-driven motion, rubber-band gestures, and collapse-on-scroll, including on tablets. A new Navigation category in Appearance settings controls it.
- **Smoother transitions:** Tab switches, screen changes, and the jump from Home to Settings animate smoothly, without a flash at app launch.

#### Icons and Splash Screen

- **Revamped mpvRx icon:** A rounded play mark with a detached tip and a solid purple finish introduces the new visual identity of 3.0.0. The Classic logo remains available.

- **Icon builder:** Combine supported backgrounds and logos with a live preview, connected selection tiles, and a swipe carousel. Wallpaper colors are available on Android 12 and newer; your previous icon carries over.
- **Custom background tile:** Pick a solid color and logo, compare the requested color with the closest supported native launcher icon, then confirm the icon change. An optional home-screen shortcut preserves the exact chosen color on supported launchers.
- **Matching preset splash:** On Android 13 and newer, a built-in icon selection sets the splash theme for the next cold start. Older Android versions retain the default splash; custom shortcuts do not replace it.

#### A Shared Color Picker

- **Pick visually or precisely:** Use the HSV wheel to choose hue and saturation with a separate brightness slider, drag across the saturation/brightness field, move the hue strip, or switch to RGB sliders. A live swatch and hex readout show the selected color, with quick colors close at hand.
- **Right where you need it:** Subtitle colors stay embedded beneath the Text, Border, and Shadow controls. Custom theme colors and the new shortcut-background editor use the same component.
- **Subtitle transparency:** Adjust opacity over a checkerboard preview. Theme and shortcut backgrounds use solid colors.
- **Connected design:** The picker’s sections use the app’s Material 3 Expressive connected shapes and theme colors.

### Animated Backgrounds

- **More ways to personalize:** Animated backgrounds include snow, rain, sakura, fireflies, bubbles, geometry, bokeh, ripples, space particles, constellations, aurora, and seasonal themes.
- **Connected preview:** The background picker uses centered connected tiles, the shared icon switch, and a scrollable preview.
- **Smoother animation:** Particle budgets adapt to screen area, with frame-pacing improvements and less repeated shader and curve work.

### Profile, Playlists, and Library

#### Profile Hub

- **Everything personal in one place:** Recents, Playlists, and Snapshots moved from separate navigation tabs into a new Profile screen.
- **Your profile:** Set an avatar with cropping and browse media shelves under a redesigned header.
- **Watch statistics:** A bento grid shows animated media shares, today's watch time, and watched-threshold controls, and updates live.

#### Playlists

- **Video and audio pages:** Playlists are split by type, with Favorites pinned to the top and sort and layout controls in the top bar.
- **Better covers:** Playlists show stacked artwork, use local song artwork, and can be deleted from Profile.
- **Cleaner history:** Playlists never appear as recently played items.

#### Browsing

- **Responsive folder previews:** Connected collages show at most four sections and adapt to compact screens and folder contents, with consistent selection tile sizes.
- **Sort sheet:** Changing between Library, Folders, and Tree keeps the sheet open; irrelevant folder-grid options are hidden in Library view.

- **Live updates:** The browser refreshes while it is open when videos or songs are added or removed.
- **Optimistic delete:** Deleting from Library view removes items immediately.
- **Internal storage label:** The internal volume is labeled "Internal Storage" instead of a folder named "0".
- **Blacklists everywhere:** Folder blacklists also apply in Library and Tree, without leaving empty parent folders behind.

### Faster Loading and Hidden Folders

#### Instant Reopen

- **No rescans on launch:** Folders, Tree, and Library reuse their saved lists when nothing has changed. Photos, screenshots, and downloads no longer count as changes; only video and audio do.
- **Saved video lists:** Each opened folder remembers its videos and shows them immediately, then refreshes in the background.
- **Saved tree:** The folder tree is kept in durable storage, keeps its hierarchy during background checks, and uses the same loading indicator as Folders.
- **Leaner scanning:** Scans check each folder once instead of each file, so large libraries need far fewer storage queries. Normal refreshes no longer trigger a full-storage media scan.

#### Hidden Folders (.nomedia)

- **Folder access:** Detected hidden folders can be granted access through Android's folder picker. The access lists put .nomedia folders before dot-folders.

- **Per-view hidden scans:** Choose separately whether Library, Tree, and Folders include hidden folders, with switches for marker files and dot-folders and per-marker exclusions.
- **Listed without waiting:** Hidden folders appear right away; their durations fill in afterwards in the background.
- **External changes noticed:** Adding or removing a .nomedia marker in another app is picked up while Folders is open.
- **Android data folders:** .nomedia markers inside Android data folders are respected (#825).

#### Thumbnails

- **Generated where you look:** Thumbnails are generated when a folder opens or Library is idle, visible cards come first, and grids fill in while you scroll.
- **Kept across launches:** Thumbnails no longer reload when you reopen the app, and finished thumbnails are never thrown away.
- **Smart mode:** Prefers embedded cover art before falling back to a frame from the video.

### Player

#### Faster, Steadier Starts

- **Quicker video open:** Non-essential setup, web-only features, yt-dlp, and font syncing run after playback starts instead of before it.
- **No black screen on open:** Video decoding waits until the display surface is ready, and the first frame uses the correct orientation.
- **Startup hang fixed:** A native callback could deadlock the player while it started.

#### Background Playback

- **Video comes back:** Video resumes correctly after screen-off background playback and after long background sleeps (#848).
- **Steadier playback:** Picture-in-picture metadata, frame-rate hints, and track bitrate handling are more reliable, with less redundant seek and thumbnail work.

#### Seeking and Controls

- **Responsive seeking:** The seekbar follows rapid seeks immediately, scrubbing shows a live preview, and an expanding seek ripple with a soft glass halo confirms each seek.
- **Your choice:** Choose whether the seekbar appears during horizontal-swipe seeking while the controls are hidden. The seekbar style preview gains selectable options, including skip markers.
- **Easier to read:** A subtle vignette sits behind the top and bottom control bars, and on-screen numbers no longer jitter.
- **Orientation memory:** Live sessions handle orientation changes better, and remembered aspect ratios are more accurate.
- **Custom filter presets:** Save your own video filter presets (#787).

#### Subtitles

- **Move and resize by touch:** Long-press a subtitle and drag to move it, or pinch on it to resize. Gestures run at native speed, and mpv's own background box highlights the text while you adjust it or swipe between lines.
- **Independent tracks:** Primary and secondary subtitles move separately, and the other track hides while one is being moved.
- **Zoom with the video:** An option zooms the on-screen display and subtitles together with the video.
- **Secondary subtitle sync:** Sync applies to secondary subtitles too, with one-tap delay offsets (#781). Turning on a secondary track no longer overrides the primary track's ASS styles.

#### Mini Player and Full Player

- **One continuous motion:** The mini player expands into the full player and collapses back without stalling the interface, because mpv preparation no longer blocks the UI thread.
- **Clear of the navigation bar:** The mini player animates into place and stays clear of the navigation bar and floating buttons.
- **Dismiss and go back:** Dismissing the mini player and pressing Back behave predictably.
- **No black space:** Swiping the music player past full screen no longer drags the sheet off its edge (#876).

#### mpv Core

- **mpvlib 1.1.3:** All builds use the latest native mpv library.
- **More accurate playback:** Track, timing, and metadata properties are read with correct types, intent seeks keep millisecond precision, HTTP headers carry over between files, screenshots save reliably, and shaders apply only once mpv is ready.
- **YouTube quality:** yt-dlp keeps YouTube video formats and the quality you chose.

### Ambient Lighting

- **Four new modes:** Ambilight, Cinema, Echo, and Mirror join Glow and YouTube.
- **Fine-tuning:** Each new mode has Fast, Balanced, and High Quality presets plus sliders for samples, spread, intensity, saturation, warmth, fade, opacity, and vignette.
- **Cleaner light:** Smoother B-spline sampling, plus fixes for banding, streaks, and mirrored edge artifacts.
- **Easier on the battery:** Glow uses fewer resources, eases off in Battery Saver or below 20% battery, and throttles while menus are open.
- **Hold the last frame:** Ambient lighting can keep showing the last frame while playback is inactive.
- **Tablets:** The ambient gradient also appears behind the landscape playlist and lyrics panes.

### Music and Lyrics

#### Music

- **Animated covers:** Embedded GIF and WebP artwork animates in the music player and mini player, and pauses when playback pauses.
- **Widget:** Artwork fades smoothly, and a music pill was added.
- **Faster library:** Songs appear before album tags finish verifying, and artwork selection is stable.
- **Layout:** Music grids use the same spacing as Home, and the playlist sheet and lyrics layout were refined.

#### Lyrics

- **New provider:** lrc.red joins the lineup. Automatic mode races providers and falls back to LRCLIB.
- **Richer lyrics:** Backing vocals, duets, and overlapping voices display correctly, including in translations, and timed lyrics that run past the end of a song are rejected.
- **Clearer picker:** Provider rows show current, fetching, not found, and retry states, with rotating loading messages.
- **Embedded first:** Embedded lyrics show immediately, and automatic online lookups can be turned off (#835).
- **Fixes:** Lyrics no longer go stale when the track changes in the background, and translation and romanization handle parentheses and each line correctly.

### Network, Streaming, and Downloads

- **Server suggestions:** Saved and discovered servers appear as editable suggestions with protocol labels.
- **SMB:** Leave the path blank to browse every share on a server. Administrative shares are hidden, listings stay separate per share (#841), connections time out instead of hanging, and share, domain, and guest logins were repaired.
- **IPTV and Syncplay:** Xtream provider links and Player API catalog fallback are supported, and Syncplay address lookup and login are fixed (#832).
- **Streaming tools:** The yt-dlp manager and P2P controls now live in Network settings.
- **Downloads:** The Downloads screen was redesigned, and in-app updates resume interrupted APK downloads.
- **Steadier lists:** Network and music lists stay on screen during temporary connection failures.
- **WebDAV filenames:** Preserve decomposed Unicode filenames in playback URLs, fixing HTTP 404 errors for some files copied from macOS (#881).

### Google Play Build

- **New edition:** A Google Play build ships as a universal APK and an app bundle alongside the existing variants.
- **Play-compliant:** It leaves out yt-dlp, torrent streaming, AI features, unofficial lyrics providers and translation, scraped subtitle sources, and in-app updates.
- **Folders you choose:** Pick folders with Android's folder picker to include them, along with their subfolders and .nomedia folders. Folders list quickly, empty folders are hidden, overlapping folders appear once, and chosen folders have their own section below Hidden folder scan.
- **Full playback support:** Resume positions, progress, swipe actions, and sibling playlists work for chosen folders, and durations fill in the background. Deleting a chosen folder itself is turned off (#853).

### Settings and Tools

- **Permission recovery:** If storage, notification, or microphone access is revoked, mpvRx asks again as soon as you return instead of leaving you to find it in system settings. All files access, which Android grants only from its settings page, opens that page directly.
- **Config editor:** Includes the mpv manual offline for documentation-driven completion, plus search and replace, go-to-line, saved drafts, syntax highlighting, and touch-friendly tools.
- **Secure Folder settings:** A new settings screen to destroy, hide, or unhide the Secure Folder, enable biometrics behind a PIN, and choose a 4- or 6-digit PIN.
- **Debug logs:** Logs save into your mpv configuration folder, and you can share the full log file or copy all logs.
- **Notification style:** Also available under Advanced (#717).
- **Fonts:** Every imported font file is kept, duplicate families are flagged in the font pickers (#860), and the chosen app font is honored everywhere (#717).
- **Hall of Fame:** A redesigned contributors screen, with avatars cached for 72 hours.
- **Reorder navigation:** Rearrange bottom navigation destinations and Music library tabs from their settings.
- **Device Info:** Refreshed information layout, corrected copy/version output, and a list of native dependencies reported by mpvlib.

### Translations

- **Ukrainian:** Added a complete Ukrainian translation, contributed by [@WATCHER-00](https://github.com/WATCHER-00). Every user-facing string and plural is covered.
- **New strings:** Completed 61 missing strings across all ten existing translation locales, including icons, hidden-folder scanning, ambient effects, downloads, navigation, and the color picker.
- **Translation cleanup:** Removed redundant locale copies of non-translatable resources while preserving formatting placeholders; HSV wheel controls are localized.

### Removed

- **Anitomy and GuessIt:** The bundled filename parsers and their Python packages were removed. The built-in parser handles filenames, and the app is smaller.
- **Separate Recents and Playlists tabs:** Both now live in Profile, along with Snapshots.
- **Fixed launcher icons:** Replaced by the icon builder; your previous choice carries over.

### Fixes

- **Resolution labels:** 4:3 and anamorphic videos with 1080 lines are labeled 1080p instead of 720p or 480p (#796).
- **Liquid Glass sliders:** Subtitle color sliders drag smoothly instead of scrolling the page (#861).
- **Layout polish:** Checkboxes have space before their labels, and browser controls, audio rows, and expandable headers line up (#717).
- **Folder settings:** Folder settings and the blacklist scroll together as one list.
- **RTL and system navigation:** The player controls drawer stays on the right in RTL layouts, and three-button navigation has improved contrast.
- **Playlist interaction:** Connected playlist rows and more stable drag reordering.

### Release and Upgrade

- **Version:** 3.0.0, with an increased Android version code so it can update existing 2.7.2 stable and preview installations signed with the same key.
- **Packages:** Standard universal and per-architecture APKs, FongMi, No Vulkan, and Play Store universal APKs, plus a Play Store app bundle.
- **Changes since 2.7.2:** [Full comparison](https://github.com/Riteshp2001/mpvRx/compare/v2.7.2...v3.0.0).

### Thanks

Thanks to [@ThisisWyatt](https://github.com/ThisisWyatt), [@Arnab11](https://github.com/Arnab11), [@Utsavrajputt](https://github.com/Utsavrajputt), and [@SunnyVishnu3](https://github.com/SunnyVishnu3) for their pull requests, to [@WATCHER-00](https://github.com/WATCHER-00) for the Ukrainian translation, and to everyone who reported bugs and UI issues.

## 2.7.2 - Hotfixes - mpvlib 1.1.1, Track Badges, Pinned Videos, and Font Sharing

### Highlights

- Upgraded the standard and non-Vulkan mpv backends to mpvlib 1.1.1.
- Pin individual videos to the top of their folder in both the folder and file-tree browsers, in list and grid layouts.
- The lyrics source sheet now shows a clear status marker for every provider: currently showing, fetching, found, nothing found, failed, or not fetched yet.
- Added visual track badges for audio and subtitle streams (Default, Forced, External, Descriptive, Mono, and Stereo).
- Redesigned audio and subtitle selection rows to match the playlist sheet with vibrant gradient outlines and accent highlights.
- Downloaded Google Fonts are now saved directly to mpv's font directory, making them immediately available for OSD and subtitles, and can be deleted from the font picker.
- Added independent ambient edge-blending sliders for Glow and YouTube ambient lighting.
- Cleaned up obsolete mpv configuration options and streamlined subtitle settings.
- Clipped IconSwitch ripples to the pill shape to prevent press feedback from overflowing.

### mpv Core and Playback

- **mpvlib 1.1.1:** Upgraded the native mpv library for standard and non-Vulkan distributions.
- **Option and property cleanup:** Dropped invalid or dead options (`vd-lavc-queue`, `http-allow-redirect`, `ytdl-path`), corrected dynamic property names, and ensured subtitle languages are passed via `sub-add`.
- **Ambient edge blending:** Added independent edge-blending sliders for Glow and YouTube ambient lighting to smoothly feather illumination into video edges.

### Library and Browsing

- **Pinned videos:** Select one or more videos and use the pin action in the selection bar to keep them at the top of the folder, ahead of the chosen sort order. Pinned videos show a pin badge on their thumbnail; selecting only pinned videos switches the action to Unpin.

### Lyrics

- **Provider status markers:** Each lyrics source row now has a colored status chip on the right with an icon and label, and the Auto row shows which provider is currently supplying the lyrics.
- **Failures told apart from misses:** Providers that time out or error are now reported as Failed instead of being treated as having no lyrics, and providers that answered empty during the automatic search are marked as Nothing found.

### Subtitles, Audio, and Fonts

- **Track badges:** Added clear badges indicating default, forced, external, descriptive, mono, and stereo tracks across audio and subtitle sheets.
- **Track selection styling:** Unified audio and subtitle track rows with playlist-style active indicators, featuring a themed accent fill and gradient outline.
- **Direct font sharing with mpv:** Downloaded Google Fonts are written directly to mpv's configuration fonts directory, enabling instant subtitle and OSD rendering without manual font mapping.
- **Delete downloaded fonts:** Each downloaded font in the picker has a delete button on the right; deleting the active font falls back to the built-in Google Sans Flex.
- **Streamlined subtitle preferences:** Reorganized typography cards and removed redundant secondary subtitle options for a cleaner settings experience.

### User Interface and Interaction

- **IconSwitch clipping:** Confined touch-interaction ripples to the rounded switch pill so press feedback stays strictly within bounds.
- **Sheet refinements:** Polished layout, typography, and scrolling in the lyrics provider and Google Fonts picker sheets.

### Fixes

- **Seeking with controls shown:** Swipe seeking no longer hides the seekbar, bottom buttons, and custom Lua buttons while the full controls are visible; they now auto-hide after the normal timeout even mid-seek.
- **Online subtitle search:** The search field can be edited again, and it stays above the keyboard while typing.
- **Text input in player sheets:** Text fields inside player bottom sheets can take focus and receive keyboard input again.
- **Bookmarks:** Bookmark names no longer accumulate past bookmark titles.
- **Image viewer:** Pinch zoom now anchors inside the picture rather than the letterbox area.

## 2.7.0 & 2.7.1 - Font Hotfix - Snapshots, Rich Lyrics, Smarter Browsing, and Playback Polish

### App and Player Fonts

- mpv now uses the app's bundled Google Sans Flex face for on-screen display text by default.
- `osd-font` is part of mpv.conf ownership, so an explicitly delegated config value remains authoritative over the app default.
- Appearance now offers one searchable App font picker with built-in Google Sans Flex, the Android system font, and downloadable families from Google Fonts.
- Google Fonts metadata is cached, downloaded TTF files are validated before activation, and non-Latin text retains the Android system fallback.

### Highlights

- A new Snapshots library saves lossless frame captures, groups them into folders, supports sorting and bulk management, and can return directly to the captured moment in a video.
- Network browsing now includes optional image browsing with a full-screen viewer, plus read-only ZIP navigation and direct playback without extracting an archive.
- Regular playlists can mix local and network media, while local M3U and M3U8 playlists can be discovered and refreshed automatically across supported storage locations.
- Lyrics gained sixteen online providers, ISRC-aware matching, provider search, stronger synchronized-result selection, and a compact active-line presentation below album art.
- Right-to-left lyrics, optional forced left-to-right subtitle rendering, and independently adjustable secondary subtitles improve multilingual playback.
- The responsive home-screen widget provides artwork, metadata, and transport controls; idle or missing-art states now show the centered music note logo inside a theme-colored circular halo that switches with the widget's light or dark theme.
- Wallpaper presets, a realistic home preview, wallpaper-derived theme colors, app-wide UI scaling, and Liquid Glass surfaces expand appearance customization.
- Player behavior is more predictable across rotation, Surface replacement, PiP, background playback, seeking, Android TV, and compact or landscape layouts.
- Automatic configuration backups, restore-aware onboarding, watch statistics, bounded debug logs, and a redesigned crash-recovery screen improve resilience and diagnostics.

### Snapshots, Images, and Archives

#### Snapshot Library

- **Save to Snapshots:** Capture a lossless PNG from the frame-navigation panel, store it in the system gallery, and record its source media and playback position.
- **Dedicated library:** Enable a Snapshots navigation tab to browse captures in a photo grid, select multiple items, and remove saved records in bulk.
- **Return to playback:** Open a snapshot and jump back to the exact source video and captured timestamp.
- **Snapshot folders:** Create in-app folders, choose a destination while capturing, and organize snapshot records without moving or duplicating the gallery files themselves.
- **Presentation fixes:** Added a folder mosaic layout and improved snapshot sorting, folder covers, wallpaper continuity, and photo-grid presentation.

#### Network Images and ZIP Files

- **Network image browsing:** Optionally show common image formats alongside folders and videos on WebDAV, SMB, FTP, and SFTP connections.
- **Full-screen image viewer:** Open network images with swipe navigation, pinch zoom, and rotation controls.
- **Clear media identity:** Image and video rows use type badges when both kinds are visible in one network folder.
- **ZIP virtual folders:** Import readable ZIP archives as persistent read-only playlists, browse them as folder trees, and play supported media directly through mpv without extracting them first.
- **Archive queues:** Next and Previous follow sibling media entries inside the archive, and ZIP folders can be opened from the browser action menu.
- **Filename understanding:** Added GuessIt-based title and metadata inference with a fast Kotlin/Anitomy fallback when the Python parser is unavailable.

### Playlists and Network Browsing

#### Mixed-Source Playlists

- Add WebDAV, SMB, FTP, and SFTP videos to regular playlists alongside local files.
- Long-press a network file to add it directly to a playlist.
- Show source, path, size, and connection badges for network entries; disconnected entries remain visible and become playable again when their connection is recreated.
- Preserve stored queue order and item identity while allowing natural display sorting, source metadata, selection, bookmarks, and responsive list or grid layouts.
- Added persistent Sort and View choices to playlist library, detail, and Add Videos screens, including manual-grid controls and full filename display.
- Improved playlist reordering, grid toggles, landscape sizing, release-build playlist sheets, thumbnail selection, and subtitle indicators.

#### Local IPTV Discovery

- Automatically discover M3U and M3U8 files from readable internal storage, SD cards, USB volumes, MediaStore, and folders granted through Android's storage picker.
- Refresh changed sources after media-index, storage-mount, permission, or manual scan events without blocking the interface.
- Deduplicate canonical file and document locations, preserve playlist history, skip HLS segment manifests, and retain unavailable imported sources until the storage returns.
- Use the first entry's IPTV logo or cached thumbnail as playlist artwork and resolve relative media and logo paths more reliably.

#### Browser Reliability

- Kept view and grid settings isolated to the browser where they were selected and refined file-picker layouts across orientations.
- Improved resolution metadata loading, source formatting, media browsing, and optimistic folder removal.
- Preserved the Movies filesystem fallback with cancellable, deduplicated traversal and routed shared text links through streaming-link handling.
- Refined manual-grid controls and dual-pane scaling so cards remain usable at compact widths.

### Music, Audiobooks, and Lyrics

#### Audiobooks and Streaming Music

- Fetch online cover art and metadata for local books and Audiobookshelf entries.
- Moved Audiobooks into the compact music-source selector so books can be opened in place without a separate top-level header action.
- Route supported music-streaming links to the audio-player interface and fetch their remote artwork when available.
- Isolated artwork ownership and playback checkpoints so one music item cannot overwrite another item's presentation or progress.
- Added a dual-mode equalizer with graphic and parametric controls, live curve visualization, and persistent audio settings.
- Artwork swiping now follows the active queue across repeated gestures, shuffle order, and repeat-all wrapping.
- Added fast scrolling to large music libraries and ordered album tracks naturally by disc and track number.
- Improved Audiobookshelf and Seerr header actions, sizing, and layout.

#### Lyrics

- Added sixteen online providers behind one lyrics registry, with provider timeouts, priority ordering, and ISRC-based recording matching before lyric lookup.
- Added provider search and a single source line above the scrubber; the same area shows the current lyric while the full lyrics view is closed.
- Prefer word-timed lyrics, then line-synchronized lyrics, before plain text during automatic searches.
- Search more aggressively for synchronized results and avoid settling prematurely for an unsynchronized response.
- Cache successful provider-specific lyric results per track, including timing and translations, while explicit refresh still bypasses the cache.
- Added an active lyric strip below album art and improved dual-pane lyrics, compact overflow following, source controls, and bottom-bar spacing.
- Moved the audio-format badge between seek timers and balanced the surrounding audio controls.
- Reset music subtabs cleanly when returning from another main tab.

### Subtitles and Multilingual Text

- Detect the strong direction of each karaoke line and reveal synchronized words from the correct edge for right-to-left scripts.
- Added a translated **Force left-to-right subtitles** preference backed by mpv's bidirectional-text compatibility option, while respecting explicit mpv.conf ownership.
- Added independent secondary-subtitle selection, scale, and vertical position controls.
- Apply supported secondary subtitle properties consistently through player startup, live settings, reset behavior, and subtitle positioning.
- Added navigation actions to file and folder pickers used for external subtitle selection.
- Improved picker filtering so supported subtitle and audio files remain available while filename matches are prioritized through sorting.

### Player, Playback, and Controls

#### Playback Behavior

- Added **Confirm before leaving playback**, which requires a second Back press after active sheets, panels, lock state, and TV controls have handled navigation.
- Added a **Only for longer videos** resume mode with a configurable minimum duration while preserving existing Always, Ask, Never, and audiobook behavior.
- Added a per-video **Remember** choice for background playback while retaining separate audio and audiobook behavior.
- Exposed video-quality selection consistently across supported video sources and limited online stream selectors to sources that can use them.
- Aligned precise and fast seeking behavior with mpvEx and repaired unresolved seek-state handling.
- Preserved the demuxer cache across Android Surface loss so renderer handoffs no longer force unnecessary network rebuffering.
- Avoided redundant zero-position seeks that could flush the decoder, briefly black out video, and restart first-time playback.
- Horizontal swipe seeking now keeps the amount/time indicator without showing a duplicate seekbar.
- Improved initial video orientation, notification-dismissal shutdown, PiP audio cleanup, and stopped-background-player handling.
- Exposed the complete SMB path to Lua scripts instead of only the shortened display path.

#### Layout and Interaction

- Added app-wide UI scaling and preserved the selected scale across device rotation.
- Restored the correct phone landscape layout instead of treating every rotated phone as a tablet; tablet detection now follows the stable smallest-width classification.
- Refined player sheets, overlays, draggable panels, playlists, track rows, and preference pages for compact and landscape screens.
- Fixed clipped or escaping pressed-state feedback on rounded cards, pills, track rows, mini-player surfaces, and frame-review controls.
- Added Liquid Glass editing bars and strengthened floating navigation surfaces while preserving readable compatibility fallbacks.
- Unified switches on Material's expressive 250 ms thumb morph with theme-safe check and close symbols.
- Restored reliable Telegram-style theme reveals from browser-title taps after changing Appearance settings.
- Improved the mini-player progress fill contrast and clipped its interaction feedback to the rounded container.
- Kept player controls aligned under forced-dark playback and restored panel dragging and playlist sizing.

#### Notifications and Android TV

- Added ongoing-activity metadata for supported live-notification and Dynamic Island integrations.
- Improved D-pad entry into player sheets and made the seekbar focusable and scrubbable on Android TV.
- Avoided an R8 verification failure seen on strict ART implementations, including some Android TV and lower-end devices.

### Widget, Navigation, and Pickers

#### Home-Screen Widget

- Added compact and wide home-screen widget layouts with full-bleed artwork, title and artist metadata, Previous, Play/Pause, and Next actions.
- Follow the app's light, dark, AMOLED, dynamic, built-in, or custom color scheme and refresh when playback, queue, theme, or widget dimensions change.
- Use Android 12 responsive size maps with portrait and landscape fallbacks on older supported Android versions.
- Show the mpvRx launcher icon instead of a generic music or video glyph when no artwork is available.
- Add a theme-accented circular halo behind the icon, with stronger emphasis while no media is playing and a subtler fallback during active playback.

#### Responsive Selection and Navigation

- Moved folder destinations into a bounded responsive bottom sheet that leaves room for actions on phones, tablets, and short landscape screens.
- Unified app-owned file, folder, playlist, sort, view, option, AI-model, swipe-action, translation-language, subtitle-source, blacklist, audiobook-cover, and Cast-speed selectors on the same responsive sheet.
- Preserve picker navigation through rotation, recover from invalid or unreadable paths, search with stable item keys, and let hardware Back move to the parent folder before dismissing.
- Respect reduced-motion preferences by snapping sheets open while retaining normal Material motion otherwise.
- Improved distant-tab transitions, optimistic folder removal, header actions, top-bar sizing, and responsive manual-grid controls.
- Added a dedicated contributor Hall of Fame with highlighted contributor grids.

### Jellyfin, Media Servers, and Downloads

- Automatically enable the Jellyfin navigation tab after a server is added.
- Added a transparent gradient Jellyfin header that transitions with scrolling and increased the hero carousel size.
- Display Jellyfin title-logo artwork where available and refined technical metadata, title, and detail layouts.
- Reflow technical details into a responsive selectable grid on compact screens.
- Added a Hotstar-style clockwise circular progress indicator for Jellyfin downloads.
- Improved add-server keyboard insets, shared sheet headers, and media-server action icons.
- Simplified peer-to-peer streaming descriptions consistently across every supported language.

### Backup, Statistics, Logs, and Recovery

- Back up portable app settings automatically under the selected `Configuration/Backup` folder when the app moves to the background.
- Deduplicate identical backups, retain the latest seven, and exclude device-local storage permissions from portable exports.
- Onboarding can select a Configuration folder, restore its newest valid settings backup, and configure its `Downloads` child as the default download location.
- Added watch statistics for real, active playback time with audio/video totals, sessions, a seven-day chart, top media, and reset support.
- Added a configurable 1-10 MB debug-log budget with rolling UTF-8 byte limits across capture, sharing, and export.
- Redesigned crash recovery with focused restart, diagnostics, copy/share, close, and conditional database-repair actions.

### Appearance and Wallpaper

- Added code-drawn Aurora, Sunset, Ocean, Midnight, Mist, and Blossom wallpaper presets alongside None and custom images.
- Added a real home-screen preview using the app's top bar, folder cards, and navigation surface instead of an isolated wallpaper-only preview.
- Added Fit/Fill presentation, preview locking, clearer Replace behavior, and a single Wallpaper card in Appearance settings.
- Enriched Aurora, Ocean, Blossom, and Mist with layered scenery, depth, reflections, stars, light rays, bubbles, foliage, and petals.
- Derive app theme colors from a selected custom wallpaper for a more coherent background and control palette.
- Added Liquid Glass surfaces to the main navigation and mini-player while preserving compatible fallbacks.
- Added progressive navigation blur and kept wallpaper rendering edge-to-edge without a stale light/dark startup flash.
- Completed wallpaper labels and controls in every existing translation locale.

### Build Compatibility and Releases

#### Platform and Build Compatibility

- Updated the standard and non-Vulkan mpv backends to mpvlib 1.0.10; the FongMi backend remains on its compatible 1.0.9 profile.
- Enabled 16 KB ELF page alignment across native build configurations for newer Android devices.
- Parallelized distribution builds and strengthened release signing, asset verification, and version-tag handling.
- Preview and tagged pre-release APKs now retain the production application ID; only debug APKs use a package suffix.

## Hellyeah !!! Version -> 2.6.0 - Audiobooks, Media Servers, Custom Themes, and Flexible Controls

### Highlights

- A dedicated audiobook library, shared audio-player controls, chapter navigation, listening progress, and Audiobookshelf integration.
- Navidrome and Subsonic music-server support, alongside expanded Jellyfin and Seerr features.
- Downloads for supported links and Jellyfin media, including selectable YouTube download quality.
- Live subtitle generation, improvements to dual subtitles, and better subtitle editing workflows.
- Custom light and dark themes, full-screen wallpapers, and portable theme backups with embedded Base64 images.
- Configurable video, folder, and music-row swipe actions, adjustable edge-zone widths, and optional inner-tab swipes.
- Expanded audio visualizers, professional media scopes, post-processing presets, and external-display projection.
- Player lifecycle, network-request, library-refresh, accessibility, and Android TV improvements.

### Audiobooks and Listening Progress

#### Local Audiobook Library

- **Dedicated library:** Browse books separately from songs with a unified top bar, search, sorting, list/grid views, covers, details, and metadata editing.
- **Single-file and folder imports:** Import individual files, including M4B, or folders containing multiple tracks and disc subfolders. Track ordering keeps a book together instead of treating each file as an unrelated song.
- **Book metadata:** Read supported embedded tags and sidecar metadata, including author/narrator information, covers, and chapters. Present the combined duration and listening position across the book's files.
- **Resume and completion:** Save the current book, track, position, and finished state across file transitions, background playback, and reopening the player.
- **Listening preferences:** Added book playback speed, configurable pause rewind, timed sleep, and end-of-chapter sleep behavior.
- **Library separation:** Added an `.audiobook` folder marker and music-scanner integration so recognized audiobook folders do not also clutter the normal song library.
- **Library removal:** Books can be removed from the audiobook library without treating that action as a request to delete their source media.

#### Shared Player and Bookmarks

- **One audio-player interface:** Books reuse the normal audio controls, seekbar, speed sheet, playlist, up-next presentation, gestures, and visualizers instead of opening an unrelated player layout.
- **Whole-book navigation:** Display book-relative progress and seek across track boundaries while retaining pause state. Book queues preserve their established file order rather than applying song-style shuffle and repeat.
- **Artwork and identity:** Show the book title, author/narrator, file titles, and cover artwork; portrait book covers use a fitted presentation instead of being forced into a cropped square.
- **Shared bookmarks:** Added persistent playback bookmarks for videos, music, and audiobooks, with add, name, rename, delete, list, and seek actions.
- **Bookmark controls:** Use the existing bookmark/chapter controls to open saved points and long-press to capture a named playback position, where the control is enabled.
- **Combined chapters:** Merge native/book chapters and custom bookmarks in the displayed timeline and seekbar markers without replacing the native chapter data used by automatic skipping. Audiobook chapters and files have dedicated navigation tabs.
- **Correct bookmark ownership:** Capture the actually loaded media identity and timestamp together so a queue transition cannot assign an outgoing position to the next item.
- **Supplied book text:** Reuse the lyrics view for supported embedded/local text without automatically searching or translating through online song-lyrics services.

#### Audiobookshelf

- **Server management:** Add, edit, select, and remove Audiobookshelf connections, with username/password or API-token authentication and library selection.
- **Remote browsing:** Browse and search server books with covers, book details, progress, sorting, and the audiobook list/grid presentation.
- **Shared playback:** Map remote tracks and chapters into the existing audiobook player so remote books use the same timeline, resume, chapter, and listening controls.
- **Progress synchronization:** Read server progress and synchronize listening position and finished state back to the server during playback and completion updates.
- **Consistent details:** Consolidated local and remote book details and improved Audiobookshelf JSON parsing. Remote entries remain separate from the local-book list.

### Music and Media Servers

#### Navidrome and Subsonic

- **New music-server support:** Connect to Navidrome and compatible Subsonic servers using the Subsonic REST API, including token/salt authentication and HTTPS connections.
- **Library browsing:** Browse songs, albums, artists, playlists, and detail sheets through shared music components rather than a separate playback interface.
- **Queues and favorites:** Improved server-backed queue operations and favorite synchronization for Navidrome and Jellyfin music.
- **Independent presentation:** Preserve provider-specific music view and sort preferences.
- **Music source selection:** Switch between local music and configured supported servers from the music interface. Hide redundant or unavailable source controls and show the correct subtabs for the selected provider.

#### Jellyfin and Seerr

- **Per-library home sections:** Show dynamic Latest sections for individual libraries, with fallback handling when a server does not return the expected grouped results.
- **Series-aware browsing:** Group show entries as series with appropriate posters and season information, improve series filtering, and avoid duplicated recommendations and hero items.
- **Smarter episode actions:** Resume an in-progress episode, continue with the next unwatched episode, or restart from the detail sheet instead of treating every series selection as the same first episode.
- **Reliable watch state:** Corrected playback tracking timestamps, progress synchronization, and automatic refresh of watched/resume state.
- **Richer detail sheets:** Show cast, directors, writers, and producers. Open a person's details and filmography from their credits.
- **Detail presentation:** Refined hero year badges, title clipping, restart actions, and storyline expansion. Read more appears only when the text actually overflows.
- **Separate browsing state:** Selecting Jellyfin music no longer takes over the main Jellyfin browser's home state; music subtabs remain available in the music-source view.
- **Seerr request profiles:** Fetch Radarr/Sonarr quality profiles for requests and provide a profile picker instead of relying only on a server default.
- **Correct availability:** Improved Seerr's disconnected presentation and the status of media that has been deleted from the library.
- **Server settings:** Added a dedicated media-server settings experience with inline connections, profile avatars, and overflow actions.

#### Music Browsing and Playback

- **Track information:** Added audio-format and quality badges, playlist total duration, and immediate display of known track duration instead of waiting unnecessarily for playback.
- **Artwork sizing:** Added configurable music-grid cover size and improved edge-to-edge artwork in playlist rows, responsive player artwork, and tablet portrait cover scaling.
- **Scoped-storage discovery:** Restore songs whose MediaStore entries do not expose a usable direct filesystem path, using content URIs rather than discarding valid entries on Android 10 and later.
- **Mini-player controls:** Added an option to switch songs from the background mini player.
- **Queue interactions:** Refined playlist scrolling, reordering, selection, and playback actions, with more consistent favorites handling.
- **Lyrics timing:** Recognize whole-second embedded LRC timestamps in the synchronized-lyrics view and improve multilingual text rendering.
- **Less network work:** Limit automatic lyrics lookup to audio, avoid remote metadata-retriever probes, and deduplicate active requests.

### Downloads, Streaming, and Playlists

#### Download Manager

- **Download queue:** Added a Downloads screen with queued items, progress, notifications, thumbnails, and pause/resume/cancel controls where supported by the download engine.
- **Destination selection:** Choose a download folder through Android's storage picker and track downloads from the Network and Jellyfin entry points.
- **Link downloads:** Download from the Play Link sheet and network recent entries. Direct files use the download queue, while supported HLS/DASH and extractor links use the yt-dlp foreground-service path; magnet links retain the torrent workflow.
- **YouTube quality:** Added downloads from the selected quality/rendition, including pairing and merging separate video/audio streams and improved finalization of completed files.
- **Responsive enqueueing:** Move download enqueue work off the UI path and improve progress, thumbnail, and completion handling.

#### Jellyfin Offline Media

- Download individual episodes, whole seasons, and complete series from the media details workflow.
- Save supported external subtitles as sidecar files alongside downloaded video.
- Show downloaded-state badges and prefer completed local downloads, with their subtitles, when playback is opened again.
- Improved Jellyfin download handling alongside player lifecycle and wake-lock fixes.

#### Connections and Playlist Sources

- **Xtream Codes:** Added credential-based Xtream Codes playlist import alongside the existing playlist sources.
- **Connection editor:** Replaced separate add/edit dialogs with a shared, keyboard-aware sheet, protocol-specific ports, validation, and appropriate anonymous/HTTPS controls.
- **Password edits:** Preserve an existing connection password when the replacement field is left blank; provide an explicit clear-password action.
- **URL handling:** Improved server URL resolution and protocol hints so connection setup better handles entered hostnames, URLs, schemes, and default ports.
- **Accessible connection actions:** Keep connection menus and actions clear of the floating Add button.
- **Recent torrents:** Save torrent source links in recent playback history.
- **Resolved sources:** Analyze the actual resolved playlist source instead of applying metadata/analysis work to the wrong wrapper URL.
- **Fewer repeated requests:** Avoid redundant remote loads and video-track reselection during surface handoffs, while retaining normal reconnect and replacement-load behavior.

#### yt-dlp Installation

- Restore compatible detection of existing installed yt-dlp files and keep the legacy shell wrapper optional during runtime preparation.
- Validate a newly downloaded candidate with the bundled runtime before replacing the installed file; retain the previous installation if validation fails.
- Serialize installation/update preparation and avoid duplicate operations.
- Show selectable, bounded diagnostic output in yt-dlp Streaming settings when installation or updating fails instead of only leaving the app in a Not Installed state.

### Player Controls and Playback

#### Controls and Layout

- **Optional controls drawer:** Added a setting to show or hide the controls drawer and standardized its heading as Controls drawer.
- **Stable action grid:** Keep the drawer's three-column layout intact at different display densities and make the Cast icon inherit the same foreground colors as neighboring controls.
- **Overlay indicators:** Keep indicators near the visible controls, then move them upward when controls hide. Use a slimmer pill and compact text-only hold-speed feedback.
- **Locked playback:** Simplified unlocking and improved interactions with player controls and playlists.
- **Consistent sheets:** Standardized drag handles, titles, section headers, metadata spacing, touch targets, navigation-bar insets, and scrolling across player sheets, including equalizer and audio-properties dialogs.
- **Familiar tool placement:** Retained audio tools beside Add external audio, subtitle tools beside Add external subtitles, and the previous More action arrangement. External subtitle translate/remove controls remain directly accessible.
- **Room for controls:** Let audio channel choices and aspect/post-processing options wrap, keep scopes scrollable, and remove unnecessarily restrictive height limits from ambience and post-processing sheets.
- **Draggable panels:** Retained the 380 dp maximum width while improving safe-area padding, drag targets, available portrait height, scroll bounds, and horizontal positioning.
- **Chapter availability:** Configured chapter/bookmark buttons remain visible but disabled when the combined chapter/bookmark list is empty.
- **Portrait layout:** Refined header alignment, status indicators, audio controls, and artwork sizing without replacing the familiar audio/video control layout.

#### Seeking and Playback State

- **Resume modes:** Added Always, Ask, and Never. Ask begins at the start and offers the saved position in an actionable pill; resume/start-afresh feedback respects the resume-indicator preference.
- **Fast double taps:** Keep non-precise seeking fast and handle requests near the end of a file without introducing unnecessary repeated seeks.
- **Configured speed restoration:** Restore the user-selected default speed after a temporary hold-speed gesture rather than always forcing 1x.
- **Gesture presentation:** Hide the bottom seekbar during horizontal gesture seeking when the main controls are hidden, and keep zoom/pan transformations synchronized with the player.
- **Frame-review feedback:** Replace the large central frame-delta overlay with a signed value beside the bottom frame counter. Forward/backward changes use distinct colors and fade after interaction, while snapshots remain available.
- **Initial orientation:** Honor requested rotation before the first layout and improve wake-lock and controls handling during playback transitions.
- **Song-to-video handoff:** Prevent stale outgoing-song state from selecting the music interface or hiding the video surface while a new video is being prepared, addressing the active-playback recurrence of .
- **Video startup:** Keep GPU video output disabled until an Android surface is attached, preserving the configured renderer and addressing the missing-surface failure reported in .

#### Notifications and Skip Markers

- Use Android's progress-notification style in place of the custom progress layout, with clearer chapter progress and artwork placement.
- Improve notification updates, queue transitions, background-session ownership, and chapter progress reporting.
- Added SkipDB to the skip-marker provider options and improved marker validation and merging.
- Guard asynchronous intro lookups against media changes so a previous file's results cannot replace the current file's markers.
- Hide manual skip pills when the corresponding automatic action is enabled: intro/recap follow auto-intro, and outro/credits/preview follow auto-outro. Preference changes also update paused playback without removing timeline markers.

### Audio Visualizers and Video Processing

#### Audio Visualization

- **Wavy seekbar:** Added a configurable traveling wave for the played portion of the audio seekbar, with a dim remaining track, playhead dot, interactive seeking, and a smooth flattened pause state.
- **Reactive ribbons:** Drive ribbons from low, mid, and high audio bands and current output volume, with beat pulses and improved thickness, speed, edge joining, and seekbar-color matching.
- **Light and dark appearance:** Use transparent rendering and contrast-aware colors so visualizers blend with the current artwork/ambient background in both themes.
- **Responsive stage:** Refined existing Blob, Galaxy, Cuboid, and Particle rendering, removed unnecessary insets, and preserved separate artwork/control sizing. The upper visualizer can extend behind the status bar.
- **Paused rendering:** Fixed the frozen spectrum spike in the Blob visualizer and improved renderer/surface handling.
- **Visualizer cleanup:** Removed the Musializer mode while retaining and refining the supported visualizers.

#### Media Scopes

- Added selected-audio-track multichannel waveform analysis and real-time luma, RGBY, and vectorscope views in the video player.
- Added responsive scope overlays, keyboard access, and localized controls.
- Expose analysis resolution and frame-rate settings so scope quality and processing cost can be adjusted for the device.

#### Post-Processing

- Added a dedicated post-processing player control and settings sheet with preset descriptions and expandable parameter controls.
- Included Natural, Vivid, Anime, Clean, Cel Shaded, Cartoon, Cinematic, Dreamy, Retro, Bloom, Scanlines, White Balance, and Film styles, plus None. Some preset chains are ports of Eden effects.
- Added 22 GLSL effects for combinations of sharpening, levels, color grading, denoising, cel/cartoon processing, bloom/blur, filmic tone, grain, debanding, lens effects, scanlines, split toning, vignette, and white balance.
- Allow per-effect tuning through persistent sliders, with debounced live shader rebuilding and integration into mpv's shader chain across playback and PiP.
- Updated HDR Toys tone-mapping and transfer-function shaders, including additional tone-mapping implementations.

#### Crop, Ambient, and Decoding

- Expanded automatic black-bar cropping to supported online playback through active-player analysis.
- Avoid stale online crop-cache reuse and analyze resolved playlist sources correctly. Use a standard switch in the automatic-crop setting.
- Center ambient video bounds, derive the ambient presentation from post-crop geometry, and refresh it when crop state changes.
- Preserve ambient backgrounds during visualizer playback and improve surface handoff to external displays.
- Restrict hardware-decoding requests to codecs reported as supported by the device.

### Subtitles and Text

#### Live Captions and AI Workflows

- **Playback-time transcription:** Generate subtitles in short, overlapping audio chunks rather than waiting for the whole media file to finish processing.
- **Seek-aware processing:** Cancel work for the old playback position when seeking and restart near the new position with bounded look-ahead, preventing obsolete captions from taking over the timeline.
- **Translated captions:** Optionally translate generated cues into the selected language, with source-text fallback when translation fails.
- **Speech providers:** Support the configured Groq, OpenAI, and OpenRouter speech-to-text paths. Keep model selections/catalogs per provider and refresh available model choices.
- **Generation reliability:** Improve SRT generation, ordered cue merging, bounded retries, temporary-audio cleanup, cancellation, and displayed generation/translation progress.

#### Tracks, Search, and Rendering

- Group audio tracks by source and make track selection metadata easier to scan.
- Move Primary/Secondary subtitle indicators to the trailing side beside external-track actions.
- When Primary is unchecked while Secondary is selected, promote Secondary into Primary, clear the secondary slot, and apply primary positioning.
- Preserve the familiar online-subtitle search controls and independently scrolling results while improving spacing.
- Improve downloaded subtitle filenames and external-file handling.
- Improve multilingual subtitle/lyrics rendering and default font fallback.
- Write the supported shared subtitle font-size option instead of an unsupported secondary font-size property, while retaining separate supported secondary positioning and scaling.
- Avoid unnecessary subtitle-text queries when no primary subtitle track is selected.

### Custom Themes, Wallpapers, and Settings Backups

#### Appearance Editors

- Added custom-theme creation, selection, editing, and deletion.
- Customize primary, secondary, tertiary, and background colors independently for light and dark appearance.
- Added dedicated theme and wallpaper editor screens, with live previews rather than requiring manual color or image-file editing.
- Added full-screen custom wallpapers with image selection, zoom, positioning, Fit/Fill behavior, blur up to 40 dp, and transparency controls.
- Preserve wallpaper configuration across startup and retain adjustments when reopening the editor.
- Improved custom-theme propagation, flatter folder presentation, and media-badge appearance.
- Fix light-theme visibility of 4K/HDR overlays and watched-progress fills on dark artwork scrims.

#### Portable Backups

- Store newly saved wallpapers as Base64 PNG data in the app's existing wallpaper preference.
- Include custom-theme colors, selected theme, wallpaper image, and wallpaper adjustments in settings exports.
- Convert accessible legacy file/content wallpaper references into embedded image data when exporting or importing.
- Keep large image data out of navigation state and avoid displaying encoded data as a filename.
- Preserve supplementary Unicode characters and string-set contents in the new backup format.
- Parse and validate imported preferences before applying them in one batch, preventing malformed XML or an invalid wallpaper from partially changing appearance settings.
- Preserve support for older backup formats and report invalid values instead of silently replacing them with defaults.
- Complete the XML snapshot before opening the export destination, preserve cancellation, and count imported network records only after insertion succeeds.
- Preserve the exclusion of device-bound network passwords; imported connections require credentials to be entered again.

### Library, Navigation, and Swipe Actions

#### Browsing and Layout

- **Adjustable grids:** Expose independent folder/video column controls in grid mode and give the network browser its own folder-column count rather than a fixed two-column layout.
- **Consistent cards:** Refine list/grid gutters, metadata fields, title gaps, badges, and cell-relative artwork sizing across local and network browsing.
- **Folder pinning:** Restore consistent pin/unpin behavior and improve folder sorting/presentation.
- **Search:** Migrate inline and remaining custom search fields to Material 3 search controls, including settings, mpv help, codec capabilities, and torrent selection. Improve IME Search handling, focus, and keyboard opening in music/network screens.
- **Stable navigation:** Retain the expanding navigation dock with stable slots, foreground-only interaction, and consistent transitions. Non-adjacent tab changes no longer animate through intermediate tabs, and Back returns through Home where appropriate.
- **Event-driven refresh:** Remove unnecessary resume-triggered work, observe real media and permission changes, and prevent stale scans from replacing newer results.
- **Folder NEW badges:** Keep one debounced, view-model-owned update path, cache folder membership for badge-only changes, and avoid recounts merely from returning to a tab. Cancelled work no longer replaces counts with temporary zeros.

#### Item Swipe Actions

- Added configurable left/right actions for supported local video, folder, and music rows.
- Available actions include None, watched-state toggle, Add to Playlist, Play Next, Add to Queue, Delete, Mark New, Last Played, Finished, and Clear History.
- Folder actions apply to the relevant media inside the folder, with confirmation and permission handling for destructive operations.
- Music folder actions collect audio files, while video folder actions retain their video scope. Grid, multi-selection, and unsupported-source restrictions remain in place.
- Preserve explicit New and cleared-history label state independently from automatic age/progress calculations.
- Added independent left/right swipe-zone widths from 1% to 50%, with a 25% default.
- Show each zone's actual percentage and proportional width in the settings preview.
- Choosing None releases that zone for tab navigation and shows 0%, while remembering the width for re-enabling.
- Capture only the enabled inward swipe from the appropriate physical edge; middle and outward gestures remain available to the tab pager.

#### Inner Tabs

- Enabled horizontal swiping between Music, Network, and Recents inner tabs.
- Added a Swipe between inner tabs setting without changing tap navigation or the main navigation pager.

### Android TV, External Displays, and Feedback

#### TV and External Screens

- Added partial Android TV support, including TV launcher metadata, D-pad focus handling, and remote-friendly onboarding, browsing, settings, and player controls.
- Improved focus and navigation through constrained player controls and sheets; touch-only row swipe actions remain disabled on television devices.
- Added configurable projection to Android presentation-capable external displays while retaining controls on the main device.
- Improve external-surface ownership, attachment, removal, and recovery instead of treating display changes as unrelated playback sessions.

#### Haptics and Motion

- Integrated Kmp-Vibrate and expanded meaningful feedback for selection, drag/reorder, player gestures, speed/equalizer controls, sliders, and playlist actions.
- Added a Haptic feedback preference and keep app/system opt-outs and device capabilities in control.
- Use adjustment landmarks and throttling rather than generating unrestricted feedback for every small value change.
- Refine selection indicators, action bars, playlist motion, player controls, and sheets using the shared Material motion policy and reduced-motion behavior.

### Settings, Scripting, and Configuration

- Organize network configuration and media-server management into their appropriate settings sections and remove the duplicated Autoplay next audio setting from Player settings.
- Improve settings summaries and search targets for relocated or newly added options, including gestures and swipe-zone widths.
- Cache mpv configuration for startup reuse and improve config/editor workflows.
- Treat the script master switch, selected Lua/JavaScript files, and configured directory as part of the native runtime configuration.
- Apply script disable/re-enable changes by rebuilding the player runtime with the current queue, position, and paused state, rather than leaving removed scripts running or loading duplicates.
- Keep mini-player and notification re-entry from bypassing a required script-runtime refresh, and prune disabled cached scripts even when the configured document tree is unavailable.
- Fix editor autocomplete placement around the on-screen keyboard across the shared mpv configuration and script editors.

### Reliability, Diagnostics, and Developer Changes

- Added playback and lifecycle Perfetto tracing.
- Removed blocking browser-side work before player launch and allowed a newer direct load to supersede a pending stop.
- Refined lifecycle ownership and background/foreground handoffs so activity changes, queued loads, and service state do not compete over the same playback session.
- Remove temporary auto-crop filters only when the app-owned filter is present, avoiding repeated missing-filter errors.
- Guard missing or unreadable wallpaper files and invalid image bounds before decoding.
- Integrated CrashX, stored crash reports, a dedicated debug-log viewer, and improved crash/recovery and report-preparation messages.
- Extend the database for downloads, server integrations, audiobook progress, playback marks, and shared bookmarks, with migrations that preserve existing data.
- Resolve native mpvlib variants from GitHub release artifacts instead of committing large AAR binaries to the repository.
- Updated Gradle, Android Gradle Plugin, Kotlin, KSP, Room, Compose, and Material dependencies.
- Added Dependabot configuration and refreshed checkout, Java setup, and release actions.

### Documentation, Website, and Translations

- Added the project website and expanded installation, feature, settings, and scripting documentation.
- Added branded website themes, refreshed screenshots/showcases, and improved light-mode contrast.
- Refined website deployment rules so preview and pull-request builds can be skipped while retaining production deployment.
- Audited the custom mpv command/scripting reference and expanded the user guides.
- Added citation metadata, repository contributor presentation, an in-app contributors section, and acknowledgments for upstream projects and adapted work.
- Expanded translations across Arabic, German, Spanish, French, Hindi, Japanese, Brazilian Portuguese, Russian, and Simplified Chinese.

### Upgrade Notes

- New settings backups use format version 2. This version imports older backups, but older app versions do not understand the new encoded string-set format.
- A legacy wallpaper must still be readable to embed it in a backup. Missing images cause export/import to report a failure instead of producing a falsely portable backup.
- Settings backups contain preferences and saved network-connection configuration, not a complete backup of media files or every library database table.
- Network passwords and Android storage permission grants are not transferred by settings export.
- Live transcription and translation use configured external providers, require suitable credentials/network access, and may incur provider charges. They are not an offline speech engine.
- Download availability, pause/resume support, external subtitles, and selected formats depend on the source and download engine. DRM-protected content is not unlocked by these features.
- Audiobook import does not bypass DRM, and metadata/chapter availability depends on the files and storage provider.
- Android TV support remains partial. Server features depend on the server's capabilities, permissions, and configuration.

## 2.5.0 - Frame Review, Auto Crop & Library Performance

> [!IMPORTANT]
> **Project hiatus:** Following version 2.5.0, mpvRx development will be paused until further notice.

### 🎬 Frame Review, Seeking & Playback
- **Frame-Level Review**: Added a full-player Frame Review mode with horizontal frame swipes, previous/next-frame controls, precise frame and millisecond readouts, snapshots with optional subtitles, and a transparent responsive layout.
- **Frame-Addressed Timeline**: The Frame Review slider now selects integer video frames. Dragging uses throttled keyframe previews, while release performs an exact mpv seek with bounded refinement and adjacent-frame correction for precision without sustained decoder load.
- **Reliable Forward and Backward Seeking**: Backward seeks use exact targets to keep audio and video aligned. Forward seeks stop safely before EOF and a subsequent forward action can finish playback instead of becoming unresponsive near the end.
- **Safer Surface Recovery**: MediaCodec video is suspended before an Android playback surface is destroyed and restored only for the matching playback generation, reducing black frames and decoder failures after surface recreation.
- **thumbfast Seek Preview Removal**: Removed the separate ThumbFast overlay engine, frame-decode cache, preference, and UI. Scrubbing now uses one throttled live-video preview path, reducing duplicate decoder work and stale preview races.
- **Smoother Startup and Controls**: Reduced startup control flicker, replaced overshooting control springs with predictable timed transitions, and improved seek coalescing so rapid gestures settle on the latest requested position.
- **Correct Orientation from the First Frame**: Local videos pass their known dimensions into the player so portrait and landscape orientation can be selected before playback appears instead of rotating after startup.
- **Correct Audio State Across Transitions**: Playback teardown no longer carries a temporary seek mute into the next file, and terminal playback state is persisted immediately when a file reaches EOF.
- **Persistent Video Geometry**: Video zoom survives file loads, while crop, pan, zoom, stretch, and ambient rendering now share one consistent geometry path.
- **Immediate Runtime Changes**: Clearing playback history updates repository-backed state immediately, and edited enabled Lua scripts reload with the next player core.

### ✂️ Automatic Crop & Video Output
- **Automatic Black-Bar Cropping**: Added an Auto Crop aspect mode that samples multiple frames, detects persistent black borders conservatively, and caches results for repeat playback.
- **Variable-Aspect Safety**: Auto Crop now handles changing aspect ratios, source rotation, and short or dark scenes without retaining stale crop measurements.
- **Stretch and Ambient Compatibility**: Cropping works correctly in stretch layouts and updates the ambient background from the same final video geometry.
- **Translated Auto Crop Experience**: Auto Crop status, actions, results, and error messages are available across every supported app language.
- **Cleaner HDR Configuration**: Removed redundant tone-mapping and gamut-mapping overrides so HDR output follows the selected pipeline without conflicting transformations.

### 🎛️ Player Controls, PiP & Navigation
- **Onboarding Never Blocks the App**: "Get started" now always enters the app, even when permissions were skipped — the finish page lists any missing permissions in an amber warning instead of the quick-tour toggle, and screens that need storage show a compact in-place "Grant access" prompt.
- **Search Bar Respects the Status Bar**: The inline search bar (folders, videos, music, playlists, network, Jellyfin) no longer renders under the status bar and camera cutout — the system-inset padding lost in the Material search migration is back.
- **Streaming Link Handling Toggle**: New "Open streaming site links" switch in player settings controls whether mpvRx registers for YouTube, Vimeo, Twitch, Odysee, and Bilibili links — turn it off and those links go straight to their own apps while direct media URLs keep working.
- **Correct First Playlist Entry**: Opening any video other than the first from a folder no longer shows the opened video's name on the playlist sheet's first row — stale launch metadata from the temporary one-item queue is now cleared before the folder playlist is published.
- **Right-Edge Action Panel**: Added a bare right-edge pull handle that opens the complete player action set in the app's movable `DraggablePanel`.
- **Consistent Action Tiles**: Player actions use a responsive three-column tile layout with normalized icon sizes, no nested circular backgrounds, dynamic colors, and full-tile indicators for active settings such as Background Playback, HDR, Ambient, Repeat, Shuffle, transforms, speed, and zoom.
- **Swipe Speed Lock**: Added a hold-speed swipe gesture with locking, haptic feedback, and reliable restoration to 1x when the lock is released.
- **Configurable Audio Seeking**: Music-player rewind and forward controls now use the configured double-tap seek duration.
- **Reliable PiP Handoffs**: Expanding PiP restores the full player without interrupting playback, Back opens the mini player where appropriate, and the PiP close action stops playback cleanly.
- **Supported-Link Routing**: Expanded Open by default coverage for supported YouTube domains.
### 🌐 Network Streaming & Protocols
- **Auto-Next at End of File Restored**: Videos and music advance to the next queue item again when a file finishes — in the player and during background playback. A 2.5.0 change suppressed the end-of-file signal that keep-open builds rely on; it now flows again and is validated against the playback position so a dropped network stream can't fake it and skip mid-file.
- **Proxy Connection Slot Leak**: Timed-out network proxy operations no longer leave their late-arriving upstream streams open, which could exhaust small servers' connection limits and fail every following request.
- **WebDAV Playback Reliability**: Playback no longer fails outright on servers whose share root rejects or empties a depth-0 PROPFIND (common behind reverse proxies) — only credential rejections abort the connection now, and file sizes fall back to an HTTP HEAD/ranged probe when PROPFIND can't provide them. Failed proxy streams also recover: a dead upstream session is evicted so the next seek reconnects instead of buffering forever, and upstream failures are now logged (redacted) instead of silently returning 503.
- **No yt-dlp for Local Proxy Streams**: Loopback proxy URLs (all SMB/FTP/SFTP/WebDAV/torrent playback) are excluded from the yt-dlp hook outright, so extensionless network files can't be misrouted through the extractor.
- **YouTube on 32-bit and x86 Devices**: Fixed shared YouTube links failing with "could not load this link" on armeabi-v7a and x86 devices — the bundled Python runtime only shipped its arm64 build configuration, so yt-dlp crashed with "No module named \_sysconfigdata\_\_android\_..." before extraction could start.
- **SFTP Support**: Added SFTP as a full network protocol alongside SMB, FTP, and WebDAV — browse folders, stream with seeking through the secure loopback proxy, and manage connections from the same add/edit dialogs (default port 22).
- **Large-File Freeze & EOF Seek Fix**: Network reconnect options now reach the primary playback stream, so a dropped connection or a failed seek-reopen recovers automatically instead of freezing large files or showing endless buffering when seeking back after the end of a file.
- **Proxy Hang Guard**: A network body that ends early now surfaces as a recoverable disconnect instead of leaving the player waiting forever for missing bytes.
- **More Robust WebDAV Streaming**: Full-file streams reuse the shared HTTP client (consistent timeouts, no per-request client leak), and servers that ignore byte-range requests fall back to skip-to-offset streaming so seeking keeps working everywhere.
- **Music on Network Shares**: WebDAV, SMB, FTP, and SFTP browsers now show and play audio files when "Show audio in browser" is enabled, including folder queues and the audio-player interface.
- **Fewer Duplicate Requests**: Prevented duplicate network request bursts during playback startup.

### 🎬 Playback & Stability
- **Precise End-of-File Seeks**: Avoided non-precise seeks into EOF that could end playback unexpectedly.
- **Ambient Sheet Theming**: Fixed the Ambient sheet appearance in light mode.
- **Cleaner Builds**: Resolved Kotlin and Material API warnings and updated dependencies.

### � Onboarding & Quick Tour
- **Step-by-Step Permission Setup**: The first-run permission page is now a guided stepper — one permission per screen with progress dots, so everything fits any display without clipping. Optional permissions (notifications, audio) can be skipped individually, and skipping storage skips the whole permission flow.
- **Quick Tour Opt-In**: The final setup step offers a quick-tour toggle; the in-app tour itself ships in an upcoming release.

### �📋 Media Info
- **Image Details**: JPG, PNG, WebP, GIF, TIFF and other images now get a dedicated Image tab with resolution, format, bit depth, color space, compression, and orientation — including embedded cover images found inside audio and video files.
- **Other & Raw Tabs**: Timecode tracks, programs, and future MediaInfo section kinds appear in a new Other tab together with MKV attachment names, and the complete MediaInfo report is readable in-app from a Raw tab.
- **Full-Value Reader**: Tapping any field opens a scrollable, selectable popup with its complete value and a copy action, so long values are never lost to truncation.
- **Kind-Aware Overview**: Images show resolution, format, bit depth, and size; music shows duration, channels, sample rate, and bitrate; irrelevant placeholders such as "No Video" no longer appear.
- **Complete Container Metadata**: Every General field MediaInfo reports is listed, and the file's system path is shown both under the title and in the container card.

### 🌐 Network, Storage & Subtitles
- **Network Folder Bookmarks**: Save, open, and manage frequently used folders from saved SMB, FTP, and WebDAV connections without duplicating credentials.
- **Hardened WebDAV Playback**: Long-running streams are no longer cut off by a whole-call timeout, reserved filename characters are encoded exactly once, duplicate server entries are removed, and reverse-proxy hrefs resolve safely.
- **Network Subtitle Refresh**: External subtitles are discovered and refreshed correctly for WebDAV and other network media. Next/previous queue navigation now follows the current network item instead of reusing the first item's cached path.
- **Configurable Hidden Folders**: Added controls for including dot-prefixed and `.nomedia` folders that Android MediaStore normally omits.
- **Incremental Hidden Scanning**: Hidden-folder discovery now reuses indexed scan state and refreshes changed roots instead of repeatedly traversing the full storage tree.
- **Android 10 File Operations**: Restored rename, move, delete, and storage permission behavior on Android 10 while retaining scoped-storage handling on newer Android versions.
- **Cleaner Subtitle Colors**: Removed the duplicated subtitle background-color control so one setting owns the rendered value.

### 🎵 Music, Notifications, Lyrics & Playlists
- **Colloquial Hinglish Romanization**: Added a casual Latin-script lyrics option for Indic languages, including per-line mixed-script detection, Hindi schwa deletion, long-vowel handling, nasalization fixes, and cleaner Punjabi apostrophes.
- **No Stale Lyrics After Track Changes**: In-flight lyrics loading, source switching, and translation are cancelled and identity-checked so a slow previous track cannot overwrite the current song.
- **Reliable Notification Favorites**: Music notification favorites use the same stable identity as the app, update immediately, and stay synchronized with playlist changes.
- **Isolated Notification Controls**: Media notification actions now target the active playback session, include a close action, and avoid duplicate or cross-session commands.
- **Save Queue as Playlist**: The current player queue can be saved directly as a named playlist.
- **Faster Playlist Artwork**: Playlist rows reuse cached video thumbnails instead of regenerating artwork while browsing.
- **Relevant Queue Actions Only**: Play Next and Add to Queue remain available for audio selections without appearing in video selection menus where those actions are not supported.

### 📦 Installation
- **Obtainium Access**: Added a direct Obtainium badge and corrected setup link in the project README for easier installation and update tracking.

### ⚡ Library, Documentation & Stability
- **Smooth Large Libraries**: Lists containing hundreds of videos suspend thumbnail decoding, disk reads, and cache-key work during flings, then resume a bounded viewport batch after scrolling settles.
- **Incremental Playback Progress**: Five-second playback persistence updates only the affected library row instead of rebuilding and re-sorting every video, preserving stable lazy-list items and reducing mid-scroll jank.
- **Lower Per-Card Overhead**: Thumbnail preferences are observed once per screen, repository work runs off the main thread, and large video pickers use stable content types and scroll-aware loading.
- **Documentation Crash Fixed**: Fixed issue #571, where scrolling through mpv Input Command documentation crashed on the duplicated `COMMAND:playlist-next` lazy-list key. Playlist commands now appear once and all documentation rows have category-qualified unique keys.
- **More Reliable Player State**: Fixed playback-state updates that could lag behind user actions and improved queue, notification, and playlist synchronization during repeated media changes.

## 2.4.0 — Playlists, Playback Reliability & Expressive Navigation

### 🎬 Playback, PiP & Performance
- **Faster Video Startup**: Removed blocking external asset synchronization from the launch path. Validated internal mpv assets are reused immediately while external assets refresh after playback begins.
- **Reliable Seek Thumbnails**: Hardened ThumbFast-style preview initialization, request ordering, caching, and decode behavior so scrubbing shows the newest requested frame without stale replacements.
- **Clean PiP Dismissal**: Consolidated PiP close handling into one idempotent teardown path, preventing lingering playback, duplicated audio, and brief audio glitches after the PiP window is dismissed.
- **Safer Playback Transitions**: Improved yt-dlp, ambient-mode, clip-editor, renderer, queue, and audio-player lifecycle handling across repeated media changes.
- **Actionable Player Diagnostics**: Expanded statistics Page 6 with real process memory, Java/native heap, mpv cache, buffered duration, packet/file cache, torrent, and playback-health data.

### 📚 Playlists, Queues & Web Media
- **YouTube Playlist Support**: YouTube and other supported web playlist links can be imported from the Playlists tab with ordered videos, titles, channel metadata, and thumbnails alongside existing M3U/M3U8 support.
- **Metadata-Rich Player Queues**: Pasting a YouTube playlist into a link field now starts its first video and preloads every entry into the in-player playlist drawer with title, channel, artwork, duration, and stable URL metadata.
- **More Flexible Queues**: Added Play Next and Add to Queue actions, mixed audio/video playlist support, reliable local M3U path resolution, and safer queue ownership during media handoffs.
- **Shared Favorites Playlists**: Video favorites now appear as Favorite Videos in the main Playlists tab, while the same Favorite Songs collection is available from both Music and Playlists with consistent configured cover-art sizing.
- **Cleaner Playlist Browsing**: Favorite collections are clearly separated by media type, remote cards have consistent selection styling, and network playlist thumbnails and folder queues are restored.
- **Clear yt-dlp Setup**: First-time web playback now prompts before installing yt-dlp and shows installation progress instead of appearing to buffer indefinitely.

### 🔎 Search, Lyrics & Discovery
- **Production Settings Search**: Expanded settings coverage with ranked fuzzy matching, typo tolerance, subsequence matching, direct conditional-setting routing, precise scrolling, and highlighted matches.
- **Better Lyrics Coverage**: Added embedded ID3v2 lyrics extraction for MP3 files and improved online lyrics lookup for YouTube media.
- **Focused Browser Actions**: Queue selection actions now appear only in modes where they are valid, avoiding video-mode actions that depend on audio inclusion.

### 🧭 Navigation & Interface
- **Responsive Tab Navigation**: Added a smooth one-to-one sliding navigation pill and cancellable page transitions so rapid or random tab taps always settle on the latest selected destination.
- **Stable Swipe Navigation**: Restored predictable tab swipes and removed competing page-state writers that could leave the browser between screens.
- **Refined Player Controls**: Added always-dark player control backgrounds, unified light/dark button palettes, refreshed segmented controls, and improved audio-player controls.

### 🔔 Notifications & Remote Controls
- **Stateful Media Actions**: Media notifications now use Material Symbol transport icons, visibly distinguish saved Favorites, cycle Repeat states correctly, and expose expanded playback controls.
- **Reliable Notification Ownership**: Prevented duplicate media cards, restored the correct audio route, and kept notification state synchronized with the active playback session.
- **Clear PiP Seeking**: PiP controls now use dedicated Replay 10 and Forward 10 Material Symbols for precise ten-second seeking.

## 2.3.0 — Playback, Streaming Quality & Media Experience

### 🎬 Playback Reliability & Native Tools
- **Reliable Media Handoffs**: Reworked ownership across the player, mini-player, and background service so stale activities, callbacks, resolvers, and queues cannot take over a newer request. Audio-to-video, video-to-audio, playlist, URI, torrent, and yt-dlp transitions now avoid freezes, audio-only video, lost metadata, and mismatched queues.
- **Safer Session Recovery**: Playback position restores correctly after session recreation, HTTP demux cache survives player transitions, videos pause when the app moves to the background, and mini-player replacement no longer races the active session.
- **FDSAN-Safe mpv Builds**: Fixed the Android libmpv subprocess file-descriptor sanitizer crash in both standard and Fongmi builds, refreshed the bundled mpv libraries, and hardened native stop/replacement sequencing.
- **Native Video Clipping**: Added an on-player clipping workflow and hardened the editor and export path for reliable repeated use.
- **Player Lifecycle Fixes**: Prevented duplicate audio autoplay advances, playlist-sheet crashes, released-session service shutdowns, stale background-playback handoffs, and cross-contamination between audio brightness and playlist selection.
- **Restored Ambient Glow**: Brought back the proven v1.4.1 ambient glow shader and removed conflicting legacy ambient behavior.

### 🌐 Streaming Quality, yt-dlp & Subtitles
- **Per-Video Quality Selection**: Added a quality control for network streams and per-item yt-dlp format selection, with the chosen format carried through playback instead of applying one global guess.
- **Clearer Web Playback Status**: Improved yt-dlp web playback, resolver status feedback, and quality-button visibility across the player layouts.
- **Episode-Aware Subtitle Search**: SubHub searches now retain the current season and episode context when media moves through the playback pipeline.
- **Dedicated Subtitle Preferences**: Added a focused subtitle section to Settings so subtitle controls are easier to find and manage.

### 🍿 Jellyfin & Seerr
- **Built-In Seerr Requests**: Integrated Seerr with Jellyfin so movies and series can be discovered and requested inside mpvRx, with refined discovery cards and live request-status updates.
- **Jellyfin Music in the mpvRx Player**: Jellyfin audio now uses the full music-player experience, with a redesigned Music section, complete album queues, swipeable tabs, home playlists, favorites, and synchronized favorite state.
- **Faster Jellyfin Actions**: Added direct quick play, YouTube trailers, improved resume actions, and a browser FAB that closes predictably, follows scrolling, and blocks accidental tab gestures while open.
- **Richer Library Browsing**: Moved libraries ahead of Continue Watching, redesigned list and episode layouts, improved season selection, and fixed tablet mini-player overlap.
- **Jellyfin Stability**: Fixed authentication persistence, music queue resolution, cover-art loading, local artwork handling, bitmap crashes, and incorrect album playback.

### 🎵 Music, Lyrics & Recents
- **Refined, Translated and Romanized Lyrics**: Improved the lyrics interface and controls, added lyric translation and romanization, and made Hindi and Indic transliteration, full-sentence parsing, and per-line results faster and more accurate.
- **Playlist Favorites & Feedback**: Added favorite controls in the music player, protected the default playlist, introduced square playlist artwork, and added an animated visualizer indicator for the currently playing track.
- **Reliable Local Music Discovery**: Folder artwork and local artwork URIs now decode correctly, and the music library automatically scans after the first permission grant and when the app resumes.
- **Separate Video and Audio History**: Recently Played now has swipeable Video and Audio tabs with independent filtering, counts, empty states, scrolling, and artwork sizing.

### 🧭 Browsing & Interface
- **Fuzzy Media Search**: Added typo-tolerant folder and video search for faster navigation through large libraries.
- **More Predictable Browser Controls**: Improved FAB expansion, outside-tap dismissal, scroll integration, quick-play access, and recent-item padding across browser screens.
- **Smoother Navigation**: Removed the bottom-navbar delay during page swipes, added swipe navigation to Jellyfin music tabs, and merged Network tabs into the header for a cleaner layout.
- **Player Control Polish**: Refined gesture handling, added speed-scaled remaining time, improved timer contrast, tightened control spacing, and made quality-control placement more consistent.

### 📦 Updates & Release Delivery
- **Preview Update Channel**: Added preview-build discovery to the in-app updater and a live release channel to the preview download site.
- **Activity-Aware Preview Builds**: Preview automation now checks for unpublished app changes before building, while still supporting complete manual builds.
- **Clearer Download Links**: Updated preview-site download link colors for better visibility.

## 2.2.2 — Lyrics & Navigation Hotfix

- **Smooth Karaoke Fill**: Word-timed lyrics now fill continuously from left to right with a soft glow. The previous per-letter jump, scale, and layout movement have been removed.
- **Reliable Tab Swiping**: Main browser navigation now uses the pager's settled page as its single source of truth, preventing interrupted swipes from leaving Recents and Playlists stuck between pages.
- **Synchronized Builds**: Standard, Fongmi, and non-Vulkan packages are built together from the same release tag and app source revision.

## 2.2.1 — Playback & Lyrics Hotfix

### 🎬 Video Playback Reliability
- **Black Screen on Startup Fixed**: Video output now waits for Android to attach a valid render surface before mpv initializes the renderer. This restores the proven 2.1.0 startup order and prevents `Missing surface pointer`, audio-only playback, and permanent `video=eof` states on slower devices, including Vivo devices running Android 16.
- **Safer Surface Recreation**: If the surface disappears while a file is loading, video selection is deferred until the replacement surface is attached instead of racing a destroyed native window.
- **Single Video-Restoration Path**: Removed duplicate Activity-level restoration state so `PlaybackSession` is the sole owner of deferred video selection.

### 🎤 Lyrics & Update Notes
- **Word-Timed Karaoke for Standard LRC**: Regular LRCLIB line-synced lyrics now receive stable per-word timing, so the active line animates word by word instead of displaying one static sentence. Enhanced LRC files keep their original word timestamps.
- **Consistent Centered Lyrics**: Normal and fullscreen lyrics now use the same centered layout for active lines, translations, and plain lyrics.
- **Maintained Markdown Renderer**: Update release notes now use the lightweight Material 3 Markdown renderer from Maven Central instead of a custom parser.

## 2.2.0 — Jellyfin, Torrent Series & Player Reliability Release

### 🪼 Jellyfin Streaming Integration
- **Built-in Jellyfin Client & Tab**: Connect to your Jellyfin server and browse Movies, Shows, and Music directly inside the app, with authenticated streaming, external subtitle support, and a bottom-sheet server setup flow that replaces the old dialog.
- **JellyCine-Style Home Experience**: Completely redesigned Jellyfin tab using Material 3 Expressive components — hero carousel with autoscroll animations, resume carousel, expanded Top Picks, and a dedicated Music section on the home page.
- **Richer Library Cards & Ratings**: Library cards now fetch real cover art and show IMDb star ratings, with Rotten Tomatoes ratings reorganized for readability and your libraries prioritized in the order you use them.
- **Faster, Smarter Library Browsing**: Libraries are queried by item type instead of slow folder traversal, with server-side genre filtering, prioritized Shows/Movies in search results, search debouncing, and direct breadcrumb navigation.
- **Episode Auto-Play & Next-Episode Overlay**: Series continue automatically with a next-episode overlay, audio/subtitle language sync between episodes, and an item info sheet for details before you play.
- **Two-Way Playback Sync**: Playback state (pause/resume/stop) is reported to the server in real time, and the app pulls your freshest watch position from Jellyfin before starting playback — resume works across devices.

### 🧲 Torrent Series & Network Streaming
- **Series Torrents Become a Real Playlist**: Multi-file torrents now appear as one playlist entry per episode (sorted naturally), so you can jump between episodes from the queue sheet, use next/previous, auto-advance at the end of an episode, and keep separate resume positions per file. Switching episodes restarts the stream on the right file automatically.
- **Media Tab Redesign**: The Torrent tab became the unified Media tab in JellyCine style — hero banner, resume carousel, poster cards, and a detail sheet — with saved torrent and network streams unified in one place and a save/open action on recent stream links.
- **Network Tabs Reorganized**: Tabs reordered to Local Network, Media, and Syncplay, with "Saved Links" naming and a streamlined Media tab UI.
- **Smarter Recents**: YouTube links now persist their real video titles and thumbnails into recents, and network streaming episode rows show proper episode titles with Jellyfin artwork fallback.
- **Honest Buffering Indicator**: A proper buffering spinner for network and torrent streams that only appears during genuine cache stalls — no more flicker while seeking or when controls are hidden.

### 🎤 Lyrics & Audio Experience
- **Letter-by-Letter Karaoke Lyrics**: Synced lyrics now animate every single character on its own beat — letters rise into place with a pop, glow briefly, and sweep from dim to bright, driven by a frame-interpolated playback clock so the wave stays fluid even between position updates.
- **Centered Lyric Focus**: The active line glides to the center of the view (instead of sticking to the top) with a depth-of-field falloff — nearby lines stay readable while distant lines blur and fade. Fullscreen lyrics are center-aligned with larger type.
- **Visualizer Engine Cleanup**: All four visualizers (Galaxy, Blob, Cuboid, Particle) now share one audio analysis source of truth — beats, volume gating, and spectrum data are identical across styles, and a dead duplicate rendering engine was removed.
- **Audio Quality-of-Life**: New audio file picker with persistent folder selection, an autoplay-next-audio preference, immediate audio stop when closing the player, correct "now playing" highlight in the music list, and a crash fix when starting playback from the Songs tab.

### 🎬 Player Reliability & Playback Engine
- **Load Recovery & Watchdog**: Media that never becomes ready now times out with a visible error and automatic retry instead of hanging forever; playback also recovers cleanly after reopening the app, and end-file metadata edge cases no longer crash the session.
- **Resume Position Correctness**: Each video resumes from its own saved position — the next playlist item no longer inherits the previous video's progress, progress is persisted for the active playlist item, and history identity is unified for local files.
- **Subtitle Improvements**: Choose preferred subtitles by ordered title keywords (e.g. "Dialogue" before "Signs"), yt-dlp subtitle titles no longer confuse language filters, and subtitle scale/position now compensate correctly during GPU video zoom and pan (#395).
- **Skip Markers Fixed**: Intro/outro skip markers no longer accidentally advance to the next video, and marker metadata survives track changes.
- **Zero-Permission External Playback**: Files shared from other apps play via file descriptors without any storage permission, with robust fallbacks for content URIs.
- **mpv.conf Option Ownership Page**: A dedicated, organized settings page (replacing the old popup) to hand specific option groups — renderer, decoder, shaders, subtitles, and more — over to your mpv.conf, with per-option control, live counts, and one-tap reset.

### 🧭 UI, Navigation & Updates
- **Expressive Adaptive Navigation Bar**: New Material 3 expressive navbar that sizes its pill to the actual content, adapts between phone and tablet instead of cramming six tabs, and centers correctly on launch.
- **Codec Support Indicators**: Per-video decoder support badges across browsing screens and a cleaned-up codec capabilities page, so you can see hardware vs. software decode support at a glance.
- **In-App Updates Get a Bottom Sheet**: The update dialog was replaced with a modern bottom sheet that renders release notes as formatted Markdown (headings, lists, bold, links) with version chips, release date, size, and download progress.
- **Picture-in-Picture Polish**: The media notification now stays available in PiP mode (#402).

### ⚡ Performance, Networking & Stability
- **One Shared HTTP Stack**: The bundled libcurl was replaced by the app-wide OkHttp client (scripts, Jellyfin reporting, subtitles all included), reducing native footprint and unifying cookies, headers, and TLS handling.
- **ANR & Leak Fixes**: Fixed a teardown ANR, audio-focus races, and an HLS credential leak; preference listeners are now shared instead of one per collector.
- **Snappier Lists**: Recently-played lookups are indexed, per-render date formatters were hoisted, recompositions were trimmed in Jellyfin browsing, and the library scrollbar no longer overlaps content.
- **Cleaner Codebase**: The project was reorganized along MVVM lines (update feature split into domain/UI layers, domain no longer depends on UI), every compiler warning was fixed, and dead code was removed.

## 2.1.0 — Feature & Experience Release

### 🧲 Native Torrent Streaming & Media Browsing
- **Built-in Torrent Streaming Engine**: Stream and play `.torrent` files, magnet links, and HTTP torrent URLs directly with background piece caching, sequential download prioritization, and integrated local streaming server.
- **Dedicated Torrent File & Episode Picker**: Interactive file selection screen showing all playable video and audio items within multi-file torrents, complete with individual file sizes, format tags, launch status, and episode labels.
- **Anime & Series Torrent Cards**: Redesigned Torrent history cards in Network Streaming that automatically group multi-episode series with expandable episode lists, poster art, synopsis, release year, and media type tags.
- **Smart TMDB Metadata & Artwork Parsing**: Multi-stage metadata engine that intelligently parses filenames, seasons, and episodes (supporting complex scene tags, colon separators like `S1:E1`, cross-format `1x01`, dashes, and anime numbering) with multi-candidate fallback search against TMDB to fetch high-resolution posters, backdrops, and overviews.
- **Inline Episode Search & Sorting**: Built-in search bar within expanded torrent cards to quickly filter large episode collections by title, file path, or episode number, alongside ascending/descending (1–N / A–Z) sorting toggles.
- **Torrent Playback History & Progress Memory**: Automatically tracks opened and watched torrent files with checkmark badges and one-tap resume capabilities.
- **Real-Time Torrent Buffering Status**: Live buffer duration indicator and demuxer cache percentage chip displayed directly beneath the player loading spinner during network cache buffering.

### 🎵 Music Library Revamp & Audio Player Experience
- **Dedicated Music Library Screen**: Completely redesigned Music tab with organized sub-tabs for **Songs**, **Albums**, **Artists**, **Playlists**, and **Folders**.
- **Audio Folder Browser & Sorting**: Integrated folder-based audio browser in the Music Library with folder sorting dialog (`FolderSortDialog`), instant text filtering, and clean audio-only traversal.
- **Customizable & Reorderable Music Sub-Tabs**: Preference setting to toggle visibility and customize the ordering of Music Library sub-tabs to match your workflow.
- **Interactive Cover Art Swipe Pager**: Horizontal swipe gestures on album art cards to fluidly navigate between previous and next tracks in active playlists with real-time drag physics.
- **Synchronized LRC Lyrics & In-Place Lyrics View**: Full support for synchronized LRC lyrics featuring white active-line highlighting, tap-to-restore fullscreen mode, auto-hiding controls, and embedded vs. external source toggling.
- **Audio Visualizers & Reactivity**: Full visualizer support across 4 distinct styles (Galaxy, Blob, 3D Cuboid Warptunnel, Particle) with spectrum capture lifecycle optimizations that suspend rendering behind sheets to save battery.
- **In-Place Lossless Specs & Audio Enhancements**:
  - Direct on-card Lossless badge with tap-to-expand details (`HI-RES LOSSLESS`, format, sample rate, bit depth, bitrate).
  - Quick-access Equalizer button in player controls, dedicated playback speed indicator next to A-B loop, and in-player playlist management.
  - Dynamic Range Compression (DRC) audio filter and non-overriding filter pipeline.

### 📦 Release Flavors & Device Compatibility
- **Standard Default Build**: The primary release featuring full `gpu-next` and Vulkan hardware acceleration, built for standard modern Android devices.
- **Non-Vulkan Compatibility Build**: A dedicated flavor with Vulkan disabled to eliminate startup and playback crashes on legacy GPU drivers and older devices without Vulkan support.
- **Fongmi High-Performance Build**: Advanced flavor supporting MediaCodec hardware decoding under Vulkan mode, aggressive rendering optimizations, and Dolby Vision (DV) playback capabilities.

### 🌐 Network Streaming, Proxies & Protocols
- **In-App HLS Proxy Engine**: Added dedicated local HLS proxy server with a settings toggle for optimized live stream and HLS media handling.
- **SMB Tree Ownership & Session Reliability**: Resolved DiskShare closing issues where session-cached SMB connections were prematurely closed during per-request streams.
- **Preserved HTTP Headers & Cookies**: Custom headers, cookies, and user-agent strings are now properly preserved across network stream resolvers and playback requests.
- **Recent Stream Cards & Quick Autofill**: Quick paste and autofill stream cards with one-tap playback launch.

### 📱 UI Polish, Themes & Controls
- **New Aurora Theme**: Added modern Aurora gradient color theme and refreshed navigation library icons.
- **Auto-Marquee for Long Media Titles**: Implemented continuous auto-marquee scrolling for long track names, torrent titles, and episode filenames across all list rows.
- **Expanded Video Sharpness Limits**: Expanded video sharpness adjustments to a full $\pm 10$ range (Issue #391).
- **Translucent Bottom Sheets & Normal Seekbar Polish**: Soft translucent sheet background styling (Issue #391) and fixed normal seekbar track coloring in dark themes (Issue #393).
- **Smooth Tab Pager & Navigation Inset Clearance**: Added pre-paging cache (`beyondViewportPageCount = 1`) and graphics-layer translation to prevent jank during tab swipes, with bottom padding clearance across all tabs to prevent navigation button overlap.
- **Video Mini-Player Control**: Option to toggle mini-player for video playback independently of audio, with subtitle suppression in mini-player mode.
- **Pulsing Search Highlights & Autoscroll**: Settings search now smoothly scrolls to and pulses the target preference with a high-contrast highlight indicator.
- **Unified Audio & Video Folder Blacklisting**: Manage blacklisted directories for audio and video media libraries independently or together.
- **Supported Codecs Inspection Screen**: Detailed hardware vs. software decoder capabilities list for all audio and video media codecs supported on device.
- **Full Multi-Language Localization**: Added complete Hindi language translation support alongside English, Arabic, German, Spanish, French, Japanese, Brazilian Portuguese, Russian, and Simplified Chinese.

### ⚡ Performance, Engine & Stability
- **Upgraded MPV Engine & FFmpeg 9.0**: Updated bundled `mpvlib` binaries with updated SSL certificates, Fongmi Vulkan / MediaCodec support, and universal non-Vulkan fallbacks for older devices.
- **Precise Network Seek Previews & Seek Guards**: Enhanced seekbar thumbnail scrubbing precision over network streams, non-blocking thumbnail extraction, and seek-guarding to prevent audio stuttering during rapid scrubbing.
- **Playback History Disambiguation**: Resolved history collisions for same-named files in different directories by keying history records with unique canonical paths (Issue #382).
- **Jetpack Compose Low-Power Tuning**: Phase-deferred layout and draw calls, memoized image bitmaps, optimized list recycling with `contentType`, and elimination of recomposition stalls during tab swiping.
- **Memory & Lifecycle Hardening**: Added LeakCanary detection in debug builds, persistent foreground playback notification services, and leak-free session teardowns.

## 2.0.0 — Major Release

### 🎵 Music Player & Audio Experience
- **Dedicated Music & Audio Player Interface**: Built a full-fledged audio player UI with responsive portrait/landscape layouts, dynamic theme backgrounds, transparent visualizers, cover art polish, and real-time metadata display.
- **Tablet Landscape Dual-Pane Music Player**: New tablet-optimized two-pane music player layout with smooth drag-and-drop playlist reordering.
- **Interactive Audio Visualizers**:
  - **3D Cuboid Warptunnel Visualizer**: Ported native Compose Canvas 3D tunnel visualizer featuring dynamic tunnel radius, touch-steering controls, 3D rotation gestures, pinch-zoom, screen-filling scale, dynamic theme palettes, and interactive reactivity.
  - **OpenGL Blob & Galaxy Visualizers**: High-rate spectrum capture, FFT audio-capture energy processing, tuned frequency envelopes, frame-time-aware interpolation, and responsive beat decay for smooth, jump-free rendering.
  - **PCM-based Visualizer Pipeline**: New per-bin FFT texture pipeline for enhanced audio spectrum analysis with dual waveform/FFT capture.
- **Separate Background Playback Controls**: Introduced independent background playback settings for audio vs. video media with notification permission prompts, system brightness restriction to valid ranges, and automatic service cleanup.
- **Smarter Media Notifications**: Audio notifications now strip file extensions from track titles and fall back to embedded album art when MPV reports no thumbnail.
- **Uninterrupted Background Music**: Swiping back during audio playback keeps the song playing, the playback service stays alive when reopening the player from a notification, and toggling the background playback setting off no longer pauses active music.
- **Equalizer & Audio Filters**: Added a built-in equalizer with debounced MPV audio filter updates for smooth slider movement, A-B looping, and persistent pitch correction controls.
- **Audio Playlist Management**: Added drag-and-drop playlist item reordering, M3U/IPTV `tvg-logo` thumbnail fallbacks, square 1:1 artwork cards, and automatic sibling audio file list population.
- **Audio Player Orientation & Controls**: Added configurable audio player orientation settings, centered play/pause controls in portrait mode, and dedicated audio background playback toggle.
- **Audio Mode UI Fixes**: System bars no longer flicker when opening sheets in audio mode, and seekbar timer colors adapt to the active theme.

### 📺 Google Cast & Remote Controls
- **Native Cast Integration**: Added stateful Google Cast buttons to both portrait and landscape player control bars with layout migration support for existing configurations.
- **Local & Remote Media Handoff**: Casts remote HTTP(S) streams directly, while local `file://` and `content://` media are served over a secure, tokenized local HTTP server with byte-range seeking and CORS support.
- **Remote Cast Controller**: Full-featured remote control dialog supporting play/pause, volume adjustment, seeking, playback speed selection, and media track switching.
- **Playback Continuity**: Seamlessly synchronizes title, play state, duration, and position when transferring playback between local device and Cast receivers, restoring state on disconnect.
- **Graceful Cast Degradation**: The player stays fully functional when the Google Cast module is unavailable on a device.

### ⚡ Performance & Video Player Polish
- **GPU View Transformations**: Implemented hardware-accelerated GPU view transformations for ultra-smooth video panning and zoom.
- **Refined Touch Gestures**: Restricted video pan gestures to two-finger operations to prevent accidental screen shifts while scrubbing or adjusting volume/brightness. Decoupled video and subtitle gesture toggles.
- **Snap-to-Preset Hold-Speed**: Hold-speed gesture now snaps to fixed presets (0.5x, 1x, 1.5x, 2x, 2.5x, 3x, 3.5x, 4x) displayed as a clean text pill, replacing the old overlay slider.
- **Native Ported Thumbnail Pipeline**: Integrated fast native video thumbnail extraction pipeline (ported from mpvRex) for instant seekbar scrubbing previews and refreshed visible thumbnail updates.
- **YouTube-Style Ambient Lighting**: Added ambient background mode that dynamically projects matching video color highlights around the player.
- **Display Refresh Rate Auto-Matching**: Automatically adjusts the display refresh rate to match video source frame rates for smooth, tear-free video output.
- **Anime4K & Vulkan Upscaling**: Added standalone Anime4K Ultra upscaling mode with `gpu-next` Vulkan requirement checks and optimized baseline profiles.
- **HDR Mode Hardening**: HDR modes are now properly gated by renderer support (GPU Next + Vulkan), colors are restored correctly when HDR is disabled, and your last selected HDR mode is remembered between sessions.
- **Linear HDR Restored**: Reverted Linear HDR to use mpv-native pipeline without hdr-toys shaders, fixing brightness issues on supported devices.
- **Robust Player Sessions**: Added an mpv session coordinator that reliably tears down and recovers sessions (no ghost players after crashes), sanitizes the mpv config, and collects player diagnostics.
- **Negative Brightness Control**: Support for negative brightness adjustment to dim the display below system default minimums.
- **Instant Video Launch & Startup Optimization**: Offloaded file loading to `Dispatchers.Default` to eliminate UI thread blocking. Deferred cold-start DB init, grammar pre-load, and auto-update checks to cut first-frame time significantly.
- **Screenshot Timestamps & Templates**: Re-worked screenshot templates (`%F`, `%P`, `%p`, `%wH`, `%wM`, `%wS`, `%wT`) to use exact video playback position instead of wall-clock time.
- **Audio Decoder Fallback**: Added audio decoder check and fallback for unsupported audio codecs in compressor.

### 📱 UI & Modern Tablet Dual-Pane Design
- **Telegram-Style Floating Pill Navbar**: Redesigned bottom navigation bar with a modern floating pill design, smooth sliding indicator animations, and gesture-synced pill motion that follows finger swipes across tabs.
- **Horizontal Pager Tab Navigation**: Implemented swipeable horizontal pager transitions across main navigation tabs (`MainScreen`).
- **Tablet & Foldable Dual-Pane Layouts**: Full dual-pane interface support for Folder List, File System Browser, and Settings screens with active folder card highlights and animated navigation pills.
- **Dynamic Grid & Column Layouts**: Independent grid/list view toggles for folders and video lists with custom column counts, side-by-side column sliders, and haptic feedback ticks on snap.
- **Quick Play FAB & Direct Play Toggle**: Added Quick Play Floating Action Button (FAB) with action menu (Open File, Recently Played, Open Link) and a new **Direct Quick Play** setting to immediately launch recent media without showing the menu.
- **Tree View Path Compression**: Configurable single-child folder flattening (`Off`, 1–5, `Unlimited`) applied per navigation step.
- **FAB Alignment & Exit Animations**: Aligned FAB Y-positions across Home, Recents, and File System screens, and preserved floating action bar buttons during exit animations.
- **Navbar & Toolbar Polish**: Fixed floating navbar bottom inset padding, added a smooth animated selection toolbar, and fixed the bottom navbar hiding in the audio library.
- **Unified Blur Theme Transitions**: Consistent blur-based theme transitions throughout the app.
- **Rounded Material Symbol Icons**: All app icons unified onto rounded Material Symbols with a cleaner icon pipeline.
- **Header Theme Toggle**: Single tap on app name/screen title now toggles dark/light theme with circular reveal animation (always enabled).

### 🌐 Syncplay & Network Streaming
- **Synchronized Room Playback**: Complete Syncplay client implementation featuring server connections, room creation/joining, MD5 password authentication, latency compensation, protocol version handshakes, and user list sync with background reconnection fixes.
- **Native HLS/DASH Streaming**: Direct media URLs (`.m3u8`, `.mpd`, `.mp4`, `.ts`) bypass yt-dlp to use MPV's native ffmpeg demuxers for faster, crash-free playback.
- **Expanded Protocol Support**: Added native stream detection and intent filter handling for `gopher://`, `sctp://`, `data://`, and MIME-only external player intents.
- **WebDAV Connectivity Enhancements**: Depth-zero `PROPFIND` connection checks for compatibility with servers like FileBrowser Quantum, with consistent trailing slash handling.
- **yt-dlp Audio Quality Selection**: Preferred audio stream quality selector (Auto, 64, 128, 192, 256 kbps) for network media links.
- **Lua Script Module Syncing**: Automatically syncs `script-modules/` to internal storage so Lua `require()` calls locate custom MPV modules.

### 🤖 AI Providers & Smart Tools
- **Multi-Provider AI Engine**: Integrated support for OpenAI, Anthropic, Groq, OpenRouter, Together AI, and OpenCode.
- **Resilient AI Parsing**: Added reasoning-block stripping, fallback JSON parsers, and provider-specific model memory for smart file renaming and subtitle cleanup.

### 🔍 Subtitle System & Search
- **Real-Time Subtitle Merging**: Online subtitle search results from SubHub and Wyzie stream in live as requests complete.
- **Anime Skip Integration**: Added Anime Skip provider integration (GraphQL api.anime-skip.com) for intro/ending detection, and removed obsolete TMDB mirror.
- **Hitbox & Gesture Adjustments**: Dynamic multi-line wrapped text hitbox calculations under zoom/pan, option to invert swipe subtitle gesture direction, and automatic secondary subtitle position offset using primary hitbox to prevent overlap.
- **Subtitle Track Roles**: Subtitle track sheet now displays track roles (primary/secondary) for multi-role subtitle tracks.
- **Stream Subtitle Fix**: Subtitles load reliably on network streams without breaking background playback.
- **Korean Subtitle Fix**: Fixed broken Korean Jamo rendering using NFC Unicode normalization.
- **Subtitle Persistence & Search Keyboard Fix**: Subtitles persist across sessions reliably (`addSubtitleSuspend`), and soft keyboard no longer covers the subtitle search dialog (`adjustResize`).

### ⚙️ Settings, Lifecycle, i18n & Binary Footprint
- **Dedicated MediaSearchEngine**: High-performance search engine indexing files and folders with VideoFolder references.
- **Incremental Folder Scanning**: Hidden folder scanning is now incremental and DB-backed, so revisiting large libraries is dramatically faster.
- **Settings Search & Suggestions**: Dynamic reflection-based settings search with query history and real-time suggestions.
- **App Language Preference**: Added per-app language selection independent of system language settings.
- **Redesigned Permission Setup**: Storage permission page redesigned with separate File & Notification sections and a guided Next-button flow, now responsive across screen sizes.
- **mpv Config Validation**: The config editor validates `mpv.conf` before saving and properly closes editor streams to avoid file lockups.
- **Folder Deletion Behavior**: Media-only deletion mode by default (removes video/audio files while protecting documents/images) with full recursive deletion toggle in settings.
- **Unified Background Playback Lifecycle**: Streamlined PiP transitions, screen lock/unlock handling, and task removal behavior for Android 15/16.
- **Android 16 Compatibility**: Native libmpv subprocess handling updated for Android 16, with a cache-safe, coordinated MPV teardown process.
- **Binary Footprint Optimization**: Removed ~50 MB of unused `libpython_bin.so` binaries across all CPU architectures.
- **Toast Notifications for Blocked Audio**: Displays helpful toast alerts when background playback is restricted by notification settings.
- **Memory Leak & Crash Fixes**: Plugged 5 memory leaks across player activity, main activity, and background services, and fixed audio player back navigation crashes.
- **Full Multi-Language Localization**: Complete string key synchronization and translations across English, Arabic, German, Spanish, French, Japanese, Brazilian Portuguese, Russian, and Simplified Chinese.
- **Code Cleanup**: Removed dead code, extracted shared utilities, DRY/SOLID cleanup across codebase.

### 🔒 Secure Folder
- **PIN Gate & Grid Screen**: Secure Folder now requires PIN authentication before access, with a grid view of secured media.
- **Biometric Authentication**: Added fingerprint and face unlock support for quick access (when device supports BIOMETRIC_STRONG).
- **Layout Mode**: Enabled List/Grid layout toggle in Secure Folder sort options.
- **Back Button Behavior**: Pressing back in selection mode now deselects all items first before navigating back.
- **Hide Entry Point**: Option to hide Secure Folder from preferences (still accessible via title double-tap).
- **Don't Ask Again Flags**: Added "don't ask again" options for move, restore, delete, and hide entry point confirmations.
- **Tablet Responsiveness**: Improved Secure Folder UI for tablet and foldable devices.

### 🏷️ Branding, Licensing & Cleanup
- **App Rename**: The app is now branded **mpvRx** (renamed from "MpvRx") across UI, docs, and metadata.
- **New License**: Relicensed to **CC BY-NC 4.0** with license headers applied across the codebase.
- **Acknowledgements**: Added credit for MpvRex and Pixel Player (UI and thumbnail pipeline inspiration) and AFinity.
- **Code Quality**: Added ktlint formatting enforcement and fixed AAPT resource and Kotlin compiler warnings.

## 1.5.0-preview.5 — Preview Release

### Syncplay
- **Synchronized room playback**: Added Syncplay server, room, username, and optional password controls to Network Streaming.
- **Live player integration**: Local pause, resume, seek, file, and playback-position changes are shared with the room, while remote room updates are applied to mpv.
- **Protocol compatibility fixes**: Added the legacy and real protocol version handshake fields, MD5 server-password handling, latency compensation, user-list updates, and `ignoringOnTheFly` feedback suppression.
- **Localized interface**: Extracted all Syncplay UI text into Android resources and translated it for Arabic, German, Spanish, French, Japanese, Brazilian Portuguese, Russian, and Simplified Chinese.

### Google Cast
- **Native Cast control**: Added the standard stateful Google Cast button to portrait and landscape player controls, including a one-time layout migration for existing users.
- **Local and remote media handoff**: Receiver-accessible HTTP(S) streams are loaded directly; Android-local `file://` and `content://` media use a tokenized temporary LAN server with byte-range seeking and CORS support.
- **Playback continuity**: The sender transfers title, play state, duration, and current position, pauses local playback after a successful receiver load, and restores local playback at the receiver position when casting ends.
- **Complete sender controls**: Added Cast SDK expanded controls, notification/lock-screen integration, reconnection support, and receiver volume controls.
- **Receiver compatibility guardrail**: Casting uses Google's Default Media Receiver, so containers and codecs unsupported by the selected TV/Chromecast are not transcoded automatically.

### Playback Lifecycle & Background Playback
- **One background playback switch**: Audio preferences and the player background button now control the same persistent setting for both audio and video.
- **Reliable screen lock and unlock handling**: Playback now follows the selected background policy across screen-off, lock-screen, unlock, and resume transitions without losing the prior play state.
- **PiP lifecycle coordination**: Picture-in-picture transitions, PiP dismissal, screen locking while in PiP, and activity teardown now share one lifecycle policy instead of competing playback paths.
- **Persistent task-removal playback**: Swiping the app out of Recents no longer kills an active foreground playback session, so background audio continues until explicitly stopped.
- **Foreground service cleanup**: Disabling background playback immediately pauses playback and stops its foreground service and notification.
- **Preference migration**: Existing users who enabled the legacy audio-only screen-lock option are migrated to the unified background playback setting.

### Subtitle Search
- **Results appear as they arrive**: Online subtitle results are merged into the list as each selected SubHub source or Wyzie completes instead of waiting for every request.
- **Race-free repeat searches**: Starting another subtitle search cancels the previous request and clears stale results before streaming the new matches.

### Playback Engine
- **Updated bundled mpvlib**: Refreshed the packaged `mpvlib.aar` used by all preview APK variants.

### Media Library & Audio Browsing
- **Preference-aware media switch**: The Video/Audio selector appears only when audio browsing is enabled, remembers the selected library type, and resets to Video when audio browsing is disabled.
- **Complete audio playlists**: Audio launches now populate the active playlist so previous and next controls update and navigate correctly.
- **Square audio artwork**: Audio thumbnails use a square presentation in both grid and list cards while video thumbnails remain 16:9.
- **Audio-safe editing**: Video compression actions are hidden for audio selections and guarded from opening with audio files.

### Player Polish
- **Rounded streaming cache indicator**: Buffered seekbar progress is clipped to the same pill-shaped ends as the normal seek track.
- **Smoother natural visualizer**: Higher-rate spectrum capture, tuned frequency envelopes, frame-time-aware interpolation, and responsive beat decay make the audio blob react fluidly without harsh jumps.

### AI Providers & Smart Tools
- **Current provider protocols**: OpenAI, Anthropic, Groq, OpenRouter, Together, and OpenCode Zen requests now follow their current API shapes; OpenCode models are routed through Responses, Messages, Gemini, or Chat Completions as required.
- **Resilient response parsing**: Text, multipart content, reasoning blocks, citations, provider errors, and both object- and array-based model lists are parsed without relying on one rigid response schema.
- **Thinking-model rename fixes**: AI rename and subtitle-title output now discard reasoning and code fences, accept structured JSON fields, preserve extensions, and reject empty or unsafe names.
- **Provider-specific model memory**: Each provider keeps its own selected model and cached model list, preventing stale selections when switching services.
- **Correct speech endpoints**: Groq and OpenAI use supported transcription models, while OpenRouter speech requests use its current base64 JSON audio format.

## 1.5.0-preview.4 — Preview Release

### Google Cast
- **Native Cast control**: Added the standard stateful Google Cast button to portrait and landscape player controls, including a one-time layout migration for existing users.
- **Local and remote media handoff**: Receiver-accessible HTTP(S) streams are loaded directly; Android-local `file://` and `content://` media use a tokenized temporary LAN server with byte-range seeking and CORS support.
- **Playback continuity**: The sender transfers title, play state, duration, and current position, pauses local playback after a successful receiver load, and restores local playback at the receiver position when casting ends.
- **Complete sender controls**: Added Cast SDK expanded controls, notification/lock-screen integration, reconnection support, and receiver volume controls.
- **Receiver compatibility guardrail**: Casting uses Google's Default Media Receiver, so containers and codecs unsupported by the selected TV/Chromecast are not transcoded automatically.

### Playback Lifecycle & Background Playback
- **One background playback switch**: Audio preferences and the player background button now control the same persistent setting for both audio and video.
- **Reliable screen lock and unlock handling**: Playback now follows the selected background policy across screen-off, lock-screen, unlock, and resume transitions without losing the prior play state.
- **PiP lifecycle coordination**: Picture-in-picture transitions, PiP dismissal, screen locking while in PiP, and activity teardown now share one lifecycle policy instead of competing playback paths.
- **Persistent task-removal playback**: Swiping the app out of Recents no longer kills an active foreground playback session, so background audio continues until explicitly stopped.
- **Foreground service cleanup**: Disabling background playback immediately pauses playback and stops its foreground service and notification.
- **Preference migration**: Existing users who enabled the legacy audio-only screen-lock option are migrated to the unified background playback setting.

### Subtitle Search
- **Results appear as they arrive**: Online subtitle results are merged into the list as each selected SubHub source or Wyzie completes instead of waiting for every request.
- **Race-free repeat searches**: Starting another subtitle search cancels the previous request and clears stale results before streaming the new matches.

### Playback Engine
- **Updated bundled mpvlib**: Refreshed the packaged `mpvlib.aar` used by all preview APK variants.

### Media Library & Audio Browsing
- **Preference-aware media switch**: The Video/Audio selector appears only when audio browsing is enabled, remembers the selected library type, and resets to Video when audio browsing is disabled.
- **Complete audio playlists**: Audio launches now populate the active playlist so previous and next controls update and navigate correctly.
- **Square audio artwork**: Audio thumbnails use a square presentation in both grid and list cards while video thumbnails remain 16:9.
- **Audio-safe editing**: Video compression actions are hidden for audio selections and guarded from opening with audio files.

### Player Polish
- **Rounded streaming cache indicator**: Buffered seekbar progress is clipped to the same pill-shaped ends as the normal seek track.
- **Smoother natural visualizer**: Higher-rate spectrum capture, tuned frequency envelopes, frame-time-aware interpolation, and responsive beat decay make the audio blob react fluidly without harsh jumps.

### AI Providers & Smart Tools
- **Current provider protocols**: OpenAI, Anthropic, Groq, OpenRouter, Together, and OpenCode Zen requests now follow their current API shapes; OpenCode models are routed through Responses, Messages, Gemini, or Chat Completions as required.
- **Resilient response parsing**: Text, multipart content, reasoning blocks, citations, provider errors, and both object- and array-based model lists are parsed without relying on one rigid response schema.
- **Thinking-model rename fixes**: AI rename and subtitle-title output now discard reasoning and code fences, accept structured JSON fields, preserve extensions, and reject empty or unsafe names.
- **Provider-specific model memory**: Each provider keeps its own selected model and cached model list, preventing stale selections when switching services.
- **Correct speech endpoints**: Groq and OpenAI use supported transcription models, while OpenRouter speech requests use its current base64 JSON audio format.

## 1.5.0-preview.3 — Preview Release

### Playback Hotfix
- **Audio and video transitions rebuilt**: Every item is loaded with file-local video-track selection, preventing audio state from producing a black screen on the next video.
- **Reliable next-item playback**: Runtime navigation now sends an actual mpv `loadfile` replacement and clears the previous EOF pause state.
- **Preference-safe EOF handling**: Autoplay, Repeat One, Repeat All, Shuffle, playlist mode, and close-at-end now behave consistently, including very short audio files.
- **Safe seeking**: Audio never enters the native video-thumbnail path, and video thumbnails are generated only on demand while scrubbing—not automatically during file load.
- **Separated render surfaces**: The blob surface is mounted only for media independently identified as audio, preventing it from covering video during track-list transitions.
- **True beat response**: With audio-capture permission, real FFT data exclusively drives the blob; brightness and bloom are reduced while bass onsets pulse more clearly.

### 🔊 Audio Blob Visualizer
- **OpenGL ES 3.0 blob visualizer** — when playing audio without cover art, a reactive 3D blob appears behind the player controls. The blob morphs, pulses, and shifts color based on audio energy with a bloom/glow post-process.
- **Touch rotation**: Drag the blob to rotate it in 3D.
- **Pinch zoom fixed**: The blob now properly shrinks/enlarges when pinching — `pinchScaleFromRenderer()` was hardcoded to always return `1f`, resetting zoom on every new gesture.
- **Smaller default size**: Camera distance increased so the blob fits cleanly within screen bounds instead of nearly filling the height.
- **Audio Preferences toggle**: New "Audio blob visualizer" switch in Settings > Audio to enable or disable it.
- **Audio filter setting moved**: Audio filter (compressor/equalizer) options now live in Audio Preferences instead of the player's MoreSheet.

### 🎬 yt-dlp Changes
- **Audio quality preferences**: Independent bitrate caps for `Auto`, 64, 128, 192, and 256 kbps — composed with existing codec, resolution, FPS, HDR, and container selectors.
- **Serialized URL loading**: Initial and replacement URL loads now use one cancellable serialized job, preventing overlapping libmpv commands when links are pasted rapidly.
- **Graceful error recovery**: Recoverable URL load failures return to the player UI with an error message instead of escaping to the process-wide crash handler.
- **Audio quality removed from MoreSheet**: yt-dlp audio quality selector moved from the player's MoreSheet to yt-dlp settings.

### 📻 Audio Browsing
- **MediaStore + filesystem discovery** for common audio formats, neutral media counts, audio MIME mapping, and Android 13 `READ_MEDIA_AUDIO` permission handling.
- **Audio cards** show metadata titles, embedded cover artwork when available (via `audio-display=embedded-first`), and a music-note fallback icon.
- **Portrait-only playback** — audio files force sensor-portrait orientation and prevent the rotation action from switching back to landscape.
- **Sibling playlist includes audio** — when "Include audio" is on, the next/previous track list includes audio files from the same folder.
- **Audio icon placeholder fix**: Exported icon now displays correctly for audio files without cover art.
- **Audio pitch correction fix**: Pitch correction no longer persists when switching to a new video — resets to default per-file.
- **Audio autoplay race condition fixed**: Eliminated a race condition that could cause audio files to fail starting playback.

### 🌐 Network & External Playback
- **WebDAV PROPFIND fix**: Connection checks now use a depth-zero `PROPFIND` request instead of Sardine's `HEAD`-based `exists()` call, making it work with servers like FileBrowser Quantum that reject `HEAD` on DAV collections.
- **WebDAV trailing slash**: Collection URLs consistently keep a trailing slash during validation and browsing.
- **External-player discovery**: Added a MIME-only intent filter so external-player pickers can find mpvRx before attaching the final video or audio URI.
- **More protocol support**: Added `gopher://`, `sctp://`, and `data://` to network stream detection and intent filters.
- **Stream compatibility improved**: Better handling of edge-case media streams and improved browsing reliability.

### 🌲 Tree View Navigation
- **Configurable path compression**: New `Off`, 1–5, and `Unlimited` choices for single-child folder flattening. Applied independently per navigation step, preserving predictable physical paths. Tree View refreshes instantly when the depth changes.

### 🎨 Icon Consistency
- Converted all three `painterResource(R.drawable.ic_material_symbols_check)` usages to `Icons.Default.Check` through the app's `AppIcon` / `Icon` system.
- `SectionHeader.leadingIcon` and `CompactExpressiveIconButton.imageVector` now accept `AppIcon` instead of raw `ImageVector`, keeping everything on the unified icon pipeline.

### 🔊 Audio Playback Runtime Fixes
- **`local_media_path` extra**: Internal launches now pass the resolved filesystem path alongside the content URI, giving mpv a reliable fallback when `content://` URIs fail.
- **Serialized load dispatcher**: Added a dedicated `Dispatchers.Default.limitedParallelism(1)` dispatcher for media loading — prevents race conditions when queuing multiple load commands.
- **`vid=auto` before playback**: Non-M3U file loads explicitly reset the video track to auto before loading, avoiding "no video track" state from previous audio-only plays.
- **`audio-display=embedded-first`**: Enabled MPV's embedded cover art rendering for audio files.
- **Orientation on audio launch**: `setOrientation()` checks `isKnownAudioLaunch()` immediately, before the track-list event settles — fixes the black-screen + landscape glitch on audio start.
- **Subtitle "Off" option**: Added an explicit "Off" choice in the player subtitle sheet so users can disable subtitles without cycling through all tracks.

### 🗑️ Folder Deletion Behavior
- **Media-only deletion (default)**: Deleting a folder now only removes audio/video files — other files (images, logs, documents) are left untouched.
- **"Delete folder + all contents" toggle**: New option in Appearance Settings > File Browser to switch back to full recursive deletion when needed.
- **Album View cleanup fix**: Fixed an issue where the last video file in a folder was deleted but the empty folder remained.

### 📱 Tablet & Display
- **Dynamic refresh rate**: The player can now dynamically adjust the display refresh rate to match the video frame rate for smoother playback.
- **Dual-pane navigation fix**: Resolved a state leak that could cause crashes when navigating in tablet dual-pane mode.
- **Dual-pane settings button hidden**: The redundant settings button is no longer shown in dual-pane mode on tablets.
- **Folder card height fix**: Manual grid column counts now align properly with folder card heights in dual-pane layout.

### 🔍 Settings Search
- **Search history**: Recently searched terms are saved and displayed for quick re-selection.
- **Search suggestions**: The search field now shows contextual suggestions as you type.
- **Reflection-based fallback**: Settings search can dynamically discover settings via reflection when static indices are incomplete.



## 1.5.0-preview.2 — Preview Release

### 📦 MpvLib Update
- Updated mpv library and its dependencies

### ⚡ Performance & Startup
- **Faster video open**: Opening a video file now uses `Dispatchers.Default` for the `playFile()` call — keeps the UI thread free and the player starts faster
- **Leaner startup sync**: The MPV directory sync no longer blanket-copies `shaders/` and `fonts/` on every launch — only config files, scripts, and `script-opts/` are synced upfront. Shaders referenced in `mpv.conf` are pulled on demand via `syncReferencedShaders()`, and fonts are handled by the font manager. This cuts down startup time noticeably, especially for users with large shader packs
- **Removed Dynamic Speed Overlay**: The old `SpeedControlSlider` (a full-size overlay with a dot-track slider) and `CompactSpeedIndicator` are gone. Hold-speed is now shown as a simple, clean text pill (e.g. "2x"). The `showDynamicSpeedOverlay` preference has been removed too — no more toggles, no more clutter
- **Snap-to-preset hold speed**: The hold-speed gesture now snaps to fixed presets (0.5x → 1x → 1.5x → 2x → 2.5x → 3x → 3.5x → 4x) instead of a free-form slider. The settings slider also snaps to these values, so what you see is what you get
- **Hold speed range capped**: Boost speed is now capped at 0.5x–4x range (previously went up to 6x)

### 📱 Tablet Dual-Pane Layouts
- **Folder view dual pane**: On tablets (600dp+ smallest screen width), you can now see your folder list on the left and a video list on the right — tap a folder, see its contents immediately beside it. A new "Dual Pane View" toggle in Appearance Settings lets you turn this on/off
- **Settings dual pane**: The Settings screen also gets a two-panel layout on tablets — the section list stays on the left, and the selected settings page opens on the right. The currently active section is highlighted with a subtle background
- **Back navigation in dual pane**: Pressing back in dual-pane mode deselects the folder/settings page instead of closing the screen

### 🎥 Player & Subtitles
- **Invert swipe subtitle direction**: New "Invert swipe subtitles direction" setting in Gesture Preferences. When enabled, swiping left-to-right seeks backward and right-to-left seeks forward — useful if you prefer the mirrored behaviour
- **Screenshot overhaul**: Screenshot filename templates got a proper rework:
  - `%wH`, `%wM`, `%wS`, `%wT` now use the **video playback position** (not the wall clock time) — so screenshot filenames actually match the video timestamp
  - New template placeholders: `%F` (filename without extension), `%P` (position as `HH:MM:SS.mmm`), `%p` (position as `HH:MM:SS`)
  - `%f` now resolves from the actual filename first, falling back to media-title — more reliable naming
- **Korean Jamo subtitle fix**: Downloaded subtitles that use Korean Jamo (composite characters) now go through NFC Unicode normalization. No more broken/corrupted Korean glyphs in subtitles
- **Subtitle search keyboard fix**: Added `android:windowSoftInputMode="adjustResize"` to PlayerActivity — the subtitle search dialog no longer gets hidden behind the on-screen keyboard
- **Subtitle persistence fix**: External subtitles and subtitle settings now survive across playback sessions more reliably. Added `addSubtitleSuspend()` (suspend version) for better coroutine handling during subtitle loading
- **Cache indicator fix**: The buffered range on the seekbar no longer double-counts the played portion — it now shows the correct remaining buffer ahead of the playhead
- **Color hex fix**: `toColorHexString()` now manually extracts ARGB components instead of using `Int.toHexString()` which produced wrong values for some colors

### 🛠️ Lua Script Improvements
- **Lua `require()` support**: Custom Lua scripts using `require()` can now find modules in `script-modules/` subdirectories. The app recursively syncs helper folders from `scripts/` to internal storage, so Lua's C-level `fopen()` can actually read them. Modules are also cleaned up when scripts are disabled in settings

### 🧹 Cleanup
- **Removed libpython binaries**: Deleted ~50 MB of unused `libpython_bin.so` files from all 4 architectures — they were never loaded by the app
- **Simplified MPV version display**: Removed the `cleanBundledMpvVersion()` hack in CrashActivity — MPV version now shows cleanly without needing string patching
- **Fonts folder no longer auto-set**: When changing the base storage root, the fonts folder preference is no longer blindly overwritten — it's only cleared if it was pointing at the old root. This prevents accidental font-folder resets

## 1.5.0-preview.1 — Preview Release

### 📦 MpvLib Update
- Updated mpv library and its dependencies

### ⚡ Performance & Stability
- **Startup optimization**: Deferred cold-start DB initialization, grammar pre-load, and auto-update check to cut first-frame time significantly
- **Memory leak fixes**: Plugged 5 memory leaks across PlayerActivity (screen-state receiver), PlayerViewModel (LRU caches, temp subtitle cleanup), MediaPlaybackService (bitmap leak), MainActivity (unused scope), and NetworkLifecycleObserver (uncancelled coroutine)
- **UI smoothness**: Optimized seekbar spring animation, precomputed skip-segment colors, memoized immutable copies in PlayerControls, hoisted per-card preference collectors
- **Player crash fix**: Resolved a crash in PlayerActivity during stream initialization
- **Streaming optimizations**: Load network streams on `Dispatchers.IO` instead of Default to reduce CPU pool contention

### 🎨 UI/UX Improvements
- **Dynamic Grids**: Added responsive grid layouts — auto-adjusts column count based on screen width across FileSystemBrowser, FolderList, VideoList, Playlist, and RecentlyPlayed screens
- **Centered controls**: Play/pause and navigation buttons now center in portrait mode
- **Haptic feedback**: Sort dialog sliders now provide haptic ticks on snap
- **Slider layout**: Column sliders placed side-by-side for better space usage
- **Theme refresh**: Boosted container saturation and surface tints across all themes (light/dark) for vivid, non-washed-out appearance
- **Subtitle sheet redesign**: Inline SeriesSelectionControls directly in the OnlineSubtitleSearchSheet search row
- **Compressor back-press fix**: Video compressor overlay now handles system back press correctly

### 🎥 Player & Streaming
- **HLS/DASH streaming fix**: Direct media URLs (.m3u8/.mpd/.mp4/.ts) now bypass yt-dlp and use mpv's native ffmpeg HLS demuxer — these streams previously failed in yt-dlp's generic extractor
- **yt-dlp audio selection**: New audio track selector in the yt-dlp panel; preferred languages sanitization for better auto-selection
- **Collapsible advanced settings**: YtdlpSettingsScreen now organizes advanced options under collapsible sections
- **Console option**: Added Console toggle in MoreSheet stats rows — opens the mpv debug console via script-message
- **Subtitle hitbox fixes**: Dynamic hitbox detection for multi-line wrapped text; fixed hitbox under zoom/pan; lowered minimum subtitle scale limit
- **Subtitle loading fix**: Fixed subtitle loading and player overlay issues with IntentSubtitleLoadPolicy and M3uPlaybackPolicy
- **Negative brightness**: Added negative brightness range support in vertical sliders
- **Streaming overlays**: Fixed streaming playback overlays and thumbnail rendering

### 🔍 Anime Skip Provider
- New **Anime Skip** provider (api.anime-skip.com GraphQL) for intro/ending detection — searches via MAL ID, pairs consecutive timestamps
- Removed dead db.videasy.net TMDB mirror (providers now skip IMDB resolution without it)
- Cleaned up WyzieSearchRepository: removed fallback mirror logic and dead VideasyTmdbTrendingResponse

### 📁 Media Search Engine
- **New MediaSearchEngine**: Dedicated search engine for searching files/folders with optimized indexing
- **FolderListScreen integration**: Search across folders and videos using the new engine with VideoFolder references
- **Multiple refactors**: Cleaned up search logic, improved readability, and added Kotlin smart-casting clarifications

### 🐛 Bug Fixes
- Fixed mpv console ytdl_hook warnings (removed invalid 'all_subtitles' option)
- Fixed video-aspect-override deprecation warnings
- Resolved player crash during stream playback
- Fixed subtitle swipe gesture hitbox
- Fixed dynamic grid rendering edge cases

## 1.4.1-final

### Player, Playback & Stability
- Fixed stuttering and massive frame drops by optimizing video and screen synchronization.
- Fixed overlapping video frames/glitches when skipping rapidly through videos.
- Fixed picture-in-picture mode progress sync so your playback progress is correctly saved on exit.
- Prevented screen locking when opening the video's chapter list if the video has no chapters.
- Fixed visible screen rotation animation glitches when using the swipe-back gesture to exit the player.
- Adjusted player bottom controls bar padding to a more comfortable size.
- Cleaned up redundant HDR colorspace and tone mapping settings to avoid visual confusion.
- Fixed sudden crashes when loading or playing certain media files.
- Added outlined text with a black border to the Stats Page 6 overlay so text stays readable over any video content.

### Library, File Browser & Sizing
- Fixed playback, titles showing up as raw IDs (like `msf:1000`), missing thumbnails, and progress tracking for local M3U/M3U8 playlists.
- Added support for folder thumbnails in folder grid view (disabled by default, can be turned on in settings).
- Centralized file sorting options and improved title alignment in grid layouts.
- Fixed selection bar background in library list and grid layouts.
- Added Copy, Move, and Compress/Downscale options to the library selection bar.
- Fixed top toolbar delete button showing during folder selection to prevent accidental folder deletions.
- Fixed thumbnail taps so they toggle item selection instead of selecting ranges of items.
- Fixed library Media Info button to open details page instead of playing the file.

### Gestures & Dialogs
- Fixed subtitle swipe and pinch gesture detection zones so they are more responsive and natural to use.
- Added custom skip keywords for video openings and endings to automatically skip intros/outros.
- Redesigned the Sort and View Options Dialog to be more compact, with a collapsible "Fields" toggle section.
- Fixed bottom control bar icon scaling for smaller/larger screens.
- Fixed a visual glitch where the seekbar layout preview looked wavy.

### Network & Connections
- Added support for sending your playback progress to Jellyfin when playing videos externally.

- Many More Small QOL Fixes and Optimizations

## 1.4.0

### Player And Seek Preview

- added the ThumbFast-style seek preview UI and thumbnail cache improvements.
- restored the legacy live-video seek preview path and added a Player setting to switch between ThumbFast thumbnail preview and legacy live seeking.
- tightened ThumbFast preview accuracy by using smaller preview time buckets and preventing stale thumbnail requests from replacing the newest preview frame.
- fixed glitched player vector icons and tightened subtitle/notch safe-area behavior.
-  improved launch smoothness and predictive back behavior.

### Subtitles

-  added subtitle font management in Settings > Subtitles: choose a fonts directory, see the selected source folder, reload fonts, clear the font cache, and select the default subtitle font.
-  added custom subtitle border styles and a shadow offset slider.
- **Arnab Sadhukhan** added subtitle zoom gestures.
- **Arnab Sadhukhan** optimized the subtitle pinch hit-zone for multi-line subtitles.
- **Arnab Sadhukhan** added horizontal swipe on subtitles to seek dialog lines.

### Browser, Library, And Storage

- redesigned the Media Info page to use a premium, tabbed Material 3 interface with beautiful overview stats, container metadata detail, track summaries, and customizable sharing.
- implemented the unified Media Library view mode.
- added multi-select range handling, folder copy/move/rename, and SMB mutex/reconnection guards.
- redesigned settings sections and moved progress-related options into cleaner places.
- fixed segmented button unchecked color handling.
- fixed Lua script copy behavior.

### Gestures And Quality Of Life

- **Arnab Sadhukhan** added the playlist swipe-up gesture in the player when swiped up from middle of screen now playlists open.
- **Arnab Sadhukhan** added auto-scroll to the currently selected theme.
- Removed Avif / Jpeg-Xl type images from the settings selection
- Added Font selection in the Subtitle Settings section.
- Fixed issue of Lua script when copying specific part Copied whole Lua script.
- added Expressive Scrollbar like in Pixel player

## 1.3.9

> # 🚀 **CURL IS NOW SUPPORTED!**
> ### ⚠️ **EXPERIMENTAL** — This is brand new and may or may not work properly on your device. ⚠️
> Lua and JavaScript scripts can now make HTTP requests through the new native libcurl bridge via JNI.
> Use it, break it, and report issues so we can make it stable!, see `MPVRX_CUSTOM_COMMANDS.d` for tutorial on how to use in Lua and JS.
>
> **What this means:** You can now write scripts that fetch data from the internet — APIs, subtitles, metadata, you name it — all through libcurl compiled directly into the app.

- AI support has been updated. Gemini is removed and OpenCode Zen AI is now available for AI rename, subtitle formatting, and subtitle translation.
- AI model lists now come from the provider APIs instead of a saved model list in the app. OpenRouter also marks free models using the pricing data returned by OpenRouter itself.
- Background playback is fixed so repeat keeps working after using the headphone button, and returning to the player no longer restarts the current stream from the beginning.
- Subtitle search has been updated for the latest Wyzie source changes.
- Added Hybrid Skip Markers. The player can now check IntroDB, TIDB, and AniSkip together and use whichever result is found first.
- Anime4K settings are now easier to use with a collapsible section in Decoder Preferences and also Added Optimization by Sunny Vishnu .
- Added a setting to show or hide Media Info from Android's share/open-with screen.
- Added documentation for custom Lua/JS player commands in `MPVRX_CUSTOM_COMMANDS.md`.

## 1.3.8

- **Integrated yt-dlp by [**SunnyVishnu3**](https://github.com/SunnyVishnu3)** — Added full yt-dlp integration for video watching audio/video from YouTube and other supported sites directly within the app (_Dont expect from me to add Download Functionality_). **Note: You need to download yt-dlp first (Settings > Advanced > yt-dlp Manager) before playing YouTube links — don't be clueless.**
- Fixed Issue of USer defined Colors Filters were not getting Saved and not getting applied through Mpv conf by [**SunnyVishnu3**](https://github.com/SunnyVishnu3)
- Fixed Gemini AI Error Generating / Translating Subs.
- Fixed Crashing issue of MpvRx , in a nutshell Ambient mode and Custom lua were not initialized in Sync causing to crash player sometimes
- That's all for Today Adiosss!!

## 1.3.7

- **Updated Wyzie subtitle API integration** — Synced with latest Wyzie API changes: added `ai` field for AI-translated subtitle detection, updated provider sources list (removed `subdl`, `podnapisi`, `ajatttools`; added `tvsubtitles`), and fixed TMDB endpoints to include API key authentication.
- **Material 3 Expressive Design** — Complete visual overhaul using Material 3 Expressive design system for a more modern, fluid, and engaging experience
- **Smoother Animations** — Replaced rigid linear transitions with spring-based physics animations throughout the app (navigation, controls, browser, dialogs)
- Added Voltage Battery Temperature And improved the style of Page 6
- Added Optimized Ambient Mode with Eco Battery Saver Mode who want to take feel of Ambient without much Battery Impact
- Removed Dead Code and also Optimized some File Handling / Ui Rendering Operations
- **Settings export now stores app version**  exported XML files include the app version, so import dialogs show the correct version instead of "unknown".
- **HEVC 10bit thumbnails**  added a software-decoder fallback using Android's MediaCodec API. When the system can't decode a video frame (e.g. HEVC 10bit on devices without hardware support), the app now tries Google's software decoder before giving up. This means more thumbnails will show up on devices with limited codec support ( To be tested Propelry on unsupported device).
- **Fixed app icon on Android 16**  changed the adaptive icon background from transparent to opaque black so the icon doesn't disappear on launchers that don't handle transparency well.
- **User mpv.conf now has highest priority**  during player startup, your mpv.conf settings are re-applied after all app defaults so they always take precedence. but some of the Hardcoded things doesnt change like for example `sid, aid`.
-

## 1.3.6

- **Six AI providers, one gorgeous settings page**  OpenAI, Anthropic, OpenRouter, and Together joined Groq and Gemini in a completely redesigned UI. Every provider gets its own API key, every single model is visible (free ones get a bold green badge), and the new searchable model picker sorts free models to the top. The offline model experience got a premium card-based overhaul too  tiers, speed/translation badges, device recommendations, DeepSeek-R1 support, reasoning toggles, and a benchmark button for downloaded models. One-tap download, delete, and switch between models without ever leaving the screen.

- **Subtitle translation**  SUPPORTS ASS Subs Translation tooooooooo..... , you can now configure your target languages once in settings. One language means one tap to translate. Two or more means a clean picker showing only the languages you chose. Translation progress appears right on the video screen (even with the sheet closed), partially translated subs survive restarts, and a red X lets you cancel mid-translation instantly. When using local models, the system automatically picks the best downloaded model for each language, keeps it warm between chunks, and never runs two local AI jobs at once.

- **Generate subtitles from video audio**  **_(EXPERIMENTAL)_** This is work in progress might not work Don't baby Cry that this shit aint working ,i ain't getting paid enough to implement this whole heartedly , so what it does is -> one tap generates subtitles using the audio you're already playing. Media3 extraction feeds Groq, Gemini, or offline Whisper, and the resulting SRT/VTT saves automatically.

- **Smarter AI across the board**  reasoning tags are automatically stripped from final results, token limits prevent stalls in heavy tasks, and every AI feature (rename, formatting, translation) comes with customizable prompts that fall back gracefully to built-in instructions.

- **Real-time subtitle toggle**  new on/off switch in AI settings to control real-time subtitle generation from audio. When off, the indicator and generate button are hidden from the player.

- **AI features respect the master switch**  turning off AI Integration now hides all AI indicators (translation, real-time subs) and buttons (generate, translate, format) from the player view. Renamed "AI Subtitle Search Formatting" to "AI Search" for clarity.


## 1.3.5

- **Removed Play Store and F-Droid build variants**  streamlined to a single `standard` flavor with full update support and all features enabled.
- **Revamped README**  comprehensive feature documentation organized by category, UPI QR code and Buy Me a Coffee links in the Support section.
- **SMB Network Thumbnail Generation**  fixed thumbnail generation for SMB shares through Codex AI (Beta).
- **Bulk AI Rename**  rename multiple files at once using Gemini or Groq with concurrency limiting and edge case handling.
- **AI Subtitle Translation**  translate subtitles using AI providers with custom prompts, progress indication, and user preference management.
- **AI Subtitle Translation Enhancements**  in-house developed translation pipeline with fully customizable prompts and per-user preference overrides.

## 1.3.4

- Capped generated thumbnails to safer preview sizes so large videos do not waste memory while browsing.
- Improved MKV/WebM thumbnail handling, including embedded artwork and smarter fallback frames.
- Cleaned old thumbnail cache paths when clearing thumbnail cache.
- Fixed the About and crash info screen showing `UNKNOWN` in the bundled mpv version.
- Updated Gradle, Kotlin, Compose, Koin, Navigation 3, AndroidX, and related dependency versions through the version catalog.
- Added SUbHub MpvRx specific Subtitle Fetching nd Downloading featured developed by me
- Added Video COmpresser Overlay in Tree Mode also
- Cleaned up codebase and Improved Playback bottlenecks
- Added Window Offset to prevent Camera notch overlap issues


## 1.3.3

- Fixed Background Playback and Pip issues
- Anime4K should feel much smoother now. The player now uses the clean six-preset Anime4K flow from the reference app and avoids piling old shader work on top of the new preset when you switch modes.
- Anime4K is still off by default, but when you turn it on the picker is simpler: Off, A, B, C, A+, B+, and C+.
- Moved the Fast / Balanced / High Anime4K choice into Decoder settings, with Balanced as the default.
- Removed frame interpolation because it added a lot of GPU load and did not add enough real value.
- Removed the old OneThird and Halfway thumbnail choices.
- Removed the unused old player screen path.
- Cleaned up the track sheets so audio, subtitle, chapter, decoder, and online subtitle lists no longer depend on the old generic sheet.
- Removed SubDL from subtitle search sources.
- Network streaming is now opt-in instead of being enabled on a fresh install.
- HDR and Ambient controls are no longer placed on the default player buttons, so heavy visual extras stay out of the way unless you add them yourself.
- Turning HDR on now starts with Linear HDR by default.
- The app now does less background media scanning and cache cleanup on startup, which should help large libraries open with less churn.
- Added new MpvLib File with Some Optimization and Removing Deprecated Andorid Versions
- Thumbnails are now Loaded Faster and more Precisly

## 1.3.2

### HDR hdr-toys Pipeline

- Replaced the old 3-mode HDR system (Off / SDR with HDR / Normal HDR) with a proper shader-based pipeline powered by [hdr-toys](https://github.com/natural-harmonia-gropius/hdr-toys).
- Four HDR modes are now available: **BT.2100 PQ** (HDR10), **BT.2100 HLG**, **BT.2020**, and **Linear HDR** (mpv-native, no shaders).
- 77 GLSL shaders are bundled in the app and copied to the mpv config directory on first use  no manual setup required.
- The HDR panel no longer shows an "Off" option. Off is the default and is toggled by the HDR button; the panel only presents the four active modes.
- Selecting a mode while GPU Next + Vulkan is unavailable shows a clear error pill and falls back to Off safely.
- Added `boostSdrToHdr` preference (used by the Linear HDR path).
- `HdrToysManager` cleanly removes all hdr-toys shaders when switching to Off or when the pipeline is not ready, so no stale shaders leak between sessions.

### Thermal & Battery Improvements

- Added `ThermalMonitor`  samples `PowerManager.getThermalHeadroom()` (Android 11+) every 10 seconds during playback.
- Ambient shader sample budget is automatically capped based on thermal headroom: 8 samples (severe), 12 (moderate), 18 (mild), uncapped (cool).
- Anime4K is proactively downgraded to C/Fast when thermal headroom drops below 40%, before frame drops even start.
- Ambient shader recompilation is now skipped when all parameters are identical to the last compiled version  reduces unnecessary GPU stutter on orientation changes and no-op callbacks.
- Removed redundant dual position polling: the event-driven `time-pos` observer and the polling loop were both updating the same StateFlow, causing double seek-bar recompositions on every MPV event.
- Background playback position poll interval halved from 250 ms to 500 ms when controls are not visible, cutting idle JNI wake-ups by 50%.

### Stats Page 6  Fixes

- **GPU estimate bar fixed**: was using cumulative drop + delay totals that drifted to 100% after long sessions and added a fixed FPS-proportional baseline (120fps with zero drops showed 70% GPU load). Now uses per-second delta counts relative to the current frame rate  0 drops = 0%, all frames dropped = 100%.
- **CPU label corrected**: relabelled from "CPU Usage" to "App CPU (this process)" to accurately reflect that `getElapsedCpuTime()` measures only MpvRx's own process, not the whole device.
- **Frame drop text now shows per-second deltas** alongside the all-time totals, so you can tell current rendering pressure at a glance.
- **Pause-aware poll backoff**: the stats loop backs off from 1 s to 2 s intervals when playback is paused, cutting pointless JNI calls when metrics are static.

### Gesture & Action Overlay Toggles

- Added a new **"Gesture & Action Overlays"** section in Player Settings with seven independent on/off switches:
  - **Volume slider overlay**  vertical pill shown during volume swipe
  - **Brightness slider overlay**  vertical pill shown during brightness swipe
  - **Hold speed overlay**  speed badge and slider shown during long-press speed boost
  - **Aspect ratio feedback**  pill shown when cycling aspect ratio
  - **Zoom level feedback**  pill shown when pinching to zoom
  - **Repeat & shuffle feedback**  pill shown when toggling repeat or shuffle
  - **Action feedback pills**  brief text pills from custom buttons, ambient toggle, subtitle drag, and Lua/JS scripts
- All overlays default to **on**, so existing behaviour is unchanged until the user opts out.
- Disabling an overlay suppresses only the visual pill  the underlying gesture action (volume change, speed change, etc.) still happens normally.

## 1.3.1

- Update FFmpeg to n8.1 (latest stable)
- Update Android SDK to 36, build tools 36.0.0
- Update Kotlin to 2.1.21, Gradle to 8.11.1
- Update dependencies: unibreak 6.2, harfbuzz 11.5.0, fribidi 1.0.17, freetype 2.13.4, mbedtls 3.6.5
- Add mujs 1.3.5 support for JavaScript scripting inside mpv
- JavaScript (.js) scripts are now supported alongside Lua scripts, with "Scripts (Lua / JS)" kept to the main section titles.
- Script editor now uses the native Sora editor with TextMate syntax highlighting for Lua and JavaScript.
- Script editor includes a chip toggle to choose between `.lua` and `.js` file extensions when creating or editing scripts.
- Custom player buttons can now run either Lua or JavaScript, with language selection per button and import/export support.
- Long-pressing the HDR button now opens an HDR Output panel with Off, SDR with HDR, and Normal HDR modes.
- Media title resolution improved: MPV's resolved title is preferred for non-direct-media URLs and when the current filename looks like a generic route (e.g., `/watch`, `/stream`).
- Updated mpv library dependency from `mpv-android-lib-v0.0.1.aar` to `mpvlib.aar` and removed the old AAR.
- Added Multiple new provider to Wyzie subtitle sources.
- PiP and background playback now save the latest watched position instead of returning to the timestamp from before PiP started.
- Video lists refresh playback progress as soon as the saved position changes, so returning from the player shows the current progress.
- Folder thumbnails now begin rendering immediately when a folder opens, while still using cached thumbnail data first.

## 1.3.0

- The project now carries the `MpvRx` name across the app, docs, and release files.
- Tree View `NEW` labels now work properly and update as you watch.
- Single-child folders now flatten automatically so you reach files faster.
- Subtitle matching is smarter and better at finding subtitles that line up.
- Cached library data shows up first, then refreshes quietly in the background.
- Browser updates now react to changes instead of constantly polling.
- The player now remembers your chosen aspect ratio.
- Seeking feels steadier and cleanup after playback is smoother.
- Ambient mode and Lua scripting were reverted.
- The settings page was revamped.
- New tab and video animations were added.
- Icons were refreshed across the app.
- Network and playlist behavior was cleaned up.
- Folder pinning was added.
- A video size downgrade option was added in the video editing section.
- Page 6 was added to More Sheet for battery usage and extra system info.
- A new status icon row can show network speed, battery percentage, and time.

## 1.2.9

- Library scanning became faster and more dependable.
- Subtitle search got a noticeable improvement.
- Theme picking now jumps to the active theme more cleanly.
- Ambient mode got another round of polish and fixes.

## 1.2.8-hotfix

- A rough ambient mode change was rolled back to keep playback stable.
- The zoom sheet layout was cleaned up.
- Playback profiles became easier to manage.

## 1.2.8

- Background playback became more dependable.
- File rename and delete flows became safer and clearer.
- Custom buttons load more reliably.
- Play Store and F-Droid releases were cleaned up.
- The update and media tools were reorganized.

## 1.2.7

- The seekbar was cleaned up and accidental swipe behavior was reduced.
- F-Droid builds were added.
- Release packaging and signing became more reliable.

## 1.2.6

- Background playback and notifications became steadier.
- Filter presets and video quality controls were improved.
- External subtitle scaling and positioning were fixed.

## 1.2.5

- Video scaling and smooth motion options were added.
- Thumbnail generation became faster and more consistent.
- Browser spacing and player gestures were cleaned up.

## 1.2.4

- New videos now show a `NEW` label more reliably.
- Rotated videos and aspect handling were improved.
- Subtitle styling controls were expanded.
- Playlist order and storage permission handling were cleaned up.

## 1.2.3

- Network thumbnails became optional.
- Recently Played works better with network items.
- Thumbnail loading became faster.
- Browser navigation and floating actions became more consistent.

## 1.2.2

- Repeat and shuffle now stay the way you left them.
- Subtitle preferences now carry across playback more reliably.
- Hardware decoding falls back more safely on tricky devices.
- Player rotation and status bar behavior were improved.
- SMB playback became more dependable.

## 1.2.1

- Grid mode arrived for folders and videos.
- Scroll position is remembered when you come back.
- Thumbnail visibility can be toggled.
- A background playback edge case was fixed.

## 1.2.0

- The app got a major Material 3 refresh.
- Settings were reorganized into a cleaner card layout.
- Local M3U playlists were added.
- Recently Played got pull-to-refresh.
- Track and subtitle handling became smarter.

## 1.1.0

- Network browsing arrived for SMB, FTP, and WebDAV.
- File manager mode and breadcrumb navigation were added.
- Playlist mode became more useful.
- Recently Played learned how to handle playlists too.
- The project website and screenshots were refreshed.

## 1.0.0

- First public release.
- Media info viewing and sharing were added.
- F-Droid release work was prepared.
