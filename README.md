# TorrentPro — Android BitTorrent Client & Video Streamer

**TorrentPro** is a modern, lightweight, battery-efficient BitTorrent client and streaming video player for Android. Built with **Kotlin**, **Jetpack Compose (Material 3 Expressive)**, **libtorrent4j (Rasterbar libtorrent 2.x)**, and **AndroidX Media3 (ExoPlayer)**.

---

## Update says "App not installed"?

Versions 2.1.0 and 2.1.1 were signed with the wrong key. If you have one of them, **uninstall TorrentPro, then install the latest version.** You only need to do this once. Uninstalling erases the app's download list and settings; files in `Download/TorrentPro` stay on your phone.

If you have version 2.0.0 or older, just install the latest version over it. Nothing is lost.

## What's New in v2.2.0

### The app no longer gets stuck closing again and again
Some phones closed TorrentPro while a downloading video was streaming, and it then closed again every time it was opened, because it went straight back to the same download.

- If the app closes unexpectedly while it starts up or while a video is open, the next start **lists your downloads as paused** (nothing is deleted), does not reopen the video, and shows a notice. Tap **Resume** on a download when you want it to carry on. If the notice includes error details, you can copy them.
- Android bringing the video screen back after a crash no longer streams the same download again.
- The torrent engine now reads and writes files in the plain way instead of with memory-mapped files, which can end the whole app with a native crash on phone storage.
- An error while serving the video or updating the list no longer takes the app down.

The exact cause of the reported crash could not be reproduced on an emulator. The first two points make sure the app always opens; the last two remove the most likely causes, but are not a confirmed fix. If the app still closes, the notice after the next start says so, and its error details help.

## What's New in v2.1.2

- Signed with TorrentPro's original key again, so it installs over 2.0.0 and older.

## What's New in v2.1.1

- Release builds now require a fixed signing key, so a different computer can no longer produce an update that phones refuse to install. No changes to the app's features.

## What's New in v2.1.0

- **Aspect ratio control** in the video player: Fit (original), Crop to fill screen, Stretch to fill screen, 16:9, 4:3 and 21:9.
- **Uninstall the old version before installing this one.** v2.1.0 is signed with a new key, so Android will not install it over an earlier version. Uninstalling erases the app's download list and settings; files saved in `Download/TorrentPro` stay on your phone.

## What's New in v2.0.0

### Security fix: please update
Versions up to 1.2.0 ran the video streaming server on every network interface and sent any file the app could read to whoever asked. It now accepts connections only from the phone itself, and only for links the app created.

### New design
- Material 3 Expressive, with colours from your wallpaper (Android 12+) and light and dark themes.
- Separate **Downloads**, **Completed** and **Settings** screens, with a bottom bar on phones and a side rail on tablets and in landscape.
- New app icon.

### Fixes and improvements
- **Choose Folder** works for folders on internal storage and SD cards. Android asks for *All files access* where it needs to.
- Downloads added from `.torrent` files come back after a restart, and paused downloads stay paused.
- Pause now switches off the torrent engine's automatic management, which could otherwise restart a paused download.
- Streaming a video that is still downloading waits for the missing part instead of reading blank data.
- Android 14 and newer no longer stop background downloads after the daily time limit.
- An upload limit of 0 now means unlimited, and magnet links with any hash format are tracked.

### Building
JDK 21 and the Android 37.1 SDK. Release builds need the signing key: set `signing.store`, `signing.storePassword`, `signing.keyAlias` and `signing.keyPassword` in `local.properties`. Use the same key for every release. Optional: `build.root` (build output folder).

## What's New in v1.2.0

### Crash fixes
- **Closed about 30 seconds after an action:** tapping *Resume All* with an empty list, or adding a torrent that could not be read, started the download service without a notification, and Android stopped the app.
- **Closed after hours in the background (Android 15+):** Android limits this kind of background work to about 6 hours a day. Downloads now pause and a notification explains why.
- **Closed when opening a very large file:** picking a movie instead of a `.torrent` file ran out of memory. Files over 20 MB are now rejected.
- **Preventive hardening:** the video buffer is capped to fit the app's memory, torrent engine access is thread-safe, status polling runs off the UI thread, and the player no longer replaces the app-wide crash handler.

### Android 15+ and all screen sizes
- Built for Android 16 (API 36). Android 8.0 or newer is required.
- Layouts adapt to small phones, large system fonts, landscape, tablets and foldables.
- Dialogs scroll, buttons wrap, and the video controls rearrange on narrow screens.

### Other fixes
- The Completed list is now kept after restarting the app, and removing an entry updates the list.
- Magnet links with upper-case hashes are now tracked correctly.
- *Delete files* only removes data inside the torrent's own download folder.
- The playback speed list is readable.

## What's New in v1.1.0

### 1. Robust Video Streaming & Player Controls
- **Fix for Stream Video Crash**: Debounced navigation, guarded local HTTP range server, and lifecycle-safe Media3 ExoPlayer lifecycle prevents crashes.
- **Double-Tap Seek**: Double-tap left side to rewind 10s (`-10s`), double-tap right side to fast-forward 10s (`+10s`) with animated visual feedback.
- **Swipe Gestures**:
  - Vertical swipe on the left half adjusts screen brightness (0–100%) with on-screen HUD.
  - Vertical swipe on the right half adjusts media volume (0–100%) with on-screen HUD.
- **Subtitle & Audio Track Selection**: Quick dialogs to inspect and switch between embedded subtitle and audio languages or turn subtitles off.
- **Playback Speed Selector**: 0.5x, 0.75x, 1.0x, 1.25x, 1.5x, 2.0x.
- **Audio Focus & Noisy Audio**: Automatic pause when headphones are disconnected (`ACTION_AUDIO_BECOMING_NOISY`) or phone calls arrive.
- **Orientation Toggle**: Smooth rotation between portrait and landscape.
- **External Player Support**: Stream into VLC, MX Player, or Just Player via `FileProvider` without `FileUriExposedException`.

### 2. Individual Destination per Download & Transparent Path Display
- **Per-Download Destination**: Choose a custom destination folder for any download without altering the global default.
- **Human-Readable Storage Display**: Displays friendly paths such as `Internal Storage > Download > TorrentPro` or `SD Card > Movies` instead of raw `content://` URIs or fake filesystem paths.
- **Persistable SAF Permissions**: Uses `ContentResolver.takePersistableUriPermission()` so folder access persists across app restarts and device reboots.

### 3. Investigation & Fix for External File Manager Deletion Issue
- **Root Cause Identified**: Previous versions defaulted to app-specific external storage (`context.getExternalFilesDir()`), placing files in `Android/data/com.torrentpro.app/files/`. Android 11+ Scoped Storage strictly blocks third-party File Managers from accessing or deleting files inside `Android/data/`. In addition, active disk file descriptors in the libtorrent engine remained open while paused.
- **Fix Applied**: 
  1. Default destination moved to public storage: `Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)/TorrentPro`.
  2. Libtorrent disk cache is explicitly flushed with `saveResumeData(TorrentHandle.FLUSH_DISK_CACHE)` on pause and interruption, releasing active file handles.
  3. External file managers can now freely view, manage, and delete interrupted and completed files.
  4. If a partial file is deleted externally, TorrentPro detects it gracefully, updating the UI to *"Partial file removed externally"* with a *"Restart Download"* button instead of crashing.

### 4. Customizable Connection & Network Settings
- Configurable listen port (1–65535 with validation).
- Global max connections (10–200) and per-torrent max connections (5–100).
- Download & upload rate limiters (KB/s).
- DHT bootstrap node customization.
- **Test Connection** tool: Non-blocking socket verification to check network reachability to bootstrap nodes.

---

## APK Location

* Download `TorrentPro.apk` from [GitHub Releases](https://github.com/pravinkumar2k02/TorrentPro/releases/latest).
* A copy is also kept in the repository root: [TorrentPro.apk](TorrentPro.apk).
