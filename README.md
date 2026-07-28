# pipe.video

**Android app that pipes a clip from any online video straight into a chat.**

Paste (or share) a link from YouTube, X/Twitter, Instagram, TikTok, Dailymotion…,
pick the exact moment you want, choose a format, and share it — without ever
leaving your phone, and without hunting for timecodes.

Everything runs **on-device**: no backend, no account, nothing uploaded anywhere.
Downloading and cutting use a bundled `yt-dlp` + `ffmpeg`.

## Features

- **Share-target integration** — hit "Share → pipe.video" from YouTube/X/… and the
  link is picked up automatically. Timecoded links (`?t=90`) preselect the start.
- **Precise trimming** — drag handles, type an exact `HH:MM:SS.mmm` timecode, nudge
  by ±0.1s/±1s, or snap a bound to the current playhead. Preview matches the result.
- **Only the clip is downloaded** — not the whole video, even for a 5s cut of a
  2-hour stream.
- **Output formats** — video (max available / 1080p / 720p / 480p / 360p), MP3, or
  animated GIF. H.264 + AAC by default, for maximum compatibility with chat apps.
- **Cropping** — automatic solid-border removal, and a manual crop with aspect-ratio
  lock (free, 1:1, 4:3, 16:9, 16:10, foldable ratios…).
- **GIF captions** — pull the video's own subtitles, synced cue by cue, rendered in
  the classic meme style; drag to place and pinch to resize, right on the preview.
- **Mix mode** — put the clip's audio over a picked photo or video.
- **Music tracks** — auto-generated "art tracks" default to MP3 with full ID3 tags
  and embedded cover art.
- **Photo posts** — TikTok/Instagram carousels open in a share carousel, one item at
  a time, each removed after sharing.
- **Share & forget** — native Android share sheet, with an optional
  "delete after sharing" so nothing piles up.
- **Foldable-aware** — single pane folded, two panes unfolded, hinge-aware layout
  (built and tested on a Galaxy Z Fold).

## Stack

- Kotlin + **Jetpack Compose** (Material 3)
- **Media3 / ExoPlayer** for preview and trimming
- **[youtubedl-android](https://github.com/JunkFood02/youtubedl-android)** for the
  bundled `yt-dlp` and `ffmpeg`
- **Hilt** (DI), **DataStore** (settings), **WindowManager** + Material 3 adaptive
  for foldables
- Native sharing through `FileProvider` + the Android Sharesheet

## Architecture

```
app/src/main/java/pipe/video/app/
  PipeApp.kt              Hilt application — warms up the yt-dlp/ffmpeg binaries
  MainActivity.kt         Edge-to-edge, incoming share links, window size + posture
  domain/                 Models (MediaInfo, OutputFormat, TrimRange, CropRect…)
  data/                   YtDlpRepository, FFmpegRunner, Settings, ClipStorage, cookies
  service/                ProcessingService (foreground processing)
  share/                  ShareManager (Sharesheet + delete-after-share)
  ui/                     AppViewModel + Compose screens (home, editor, result,
                          carousel, settings) + foldable support
```

## Build & run

Requirements: **Android Studio** (Ladybug or newer), JDK 17, Android SDK 35.

```bash
./gradlew assembleDebug         # build the debug APK
./gradlew installDebug          # install on the connected device/emulator
```

> The first link analysis unpacks Python/ffmpeg once (done in the background at
> startup). The APK is large because those native binaries ship per ABI
> (`armeabi-v7a`, `arm64-v8a`, `x86_64`).

### Instagram

Some Instagram posts require being logged in. **Settings → Instagram → Sign in**
opens a web view; the resulting session cookies stay in app-private storage, are
excluded from cloud backups, and are only ever passed to the local `yt-dlp`.

## Publishing a release

[`scripts/release.ps1`](scripts/release.ps1) builds the release APK, tags `vX.Y.Z`,
creates the GitHub release and attaches the APK. It uses the
[GitHub CLI](https://cli.github.com/) — run `gh auth login` once.

Optional signing key: create `keystore.properties` at the repo root (gitignored):

```properties
storeFile=release.jks
storePassword=...
keyAlias=pipe
keyPassword=...
```

```powershell
keytool -genkeypair -v -keystore release.jks -alias pipe -keyalg RSA -keysize 2048 -validity 10000
```

Without it, release builds fall back to the debug key — installable, but not fit
for wide distribution.

```powershell
.\scripts\release.ps1 -Version 1.1.0      # bump version, tag, build, publish
.\scripts\release.ps1                     # release the version already in the build file
.\scripts\release.ps1 -Version 1.2.0 -Draft -Notes "GIF support"
```

An Android Studio run configuration (**Publish GitHub Release**) is included too.

## Status & limits

- **Android only.** iOS isn't covered (no reliable on-device `yt-dlp`; it would need
  a backend).
- Some videos (private, age-restricted, geo-blocked) can fail.
- Built as a personal tool for sharing clips with friends.

## License

Released under the **GNU General Public License v3.0** — see [LICENSE](LICENSE).
This is required: the app links against
[youtubedl-android](https://github.com/JunkFood02/youtubedl-android) (GPL-3.0) and
ships a GPL build of FFmpeg. See [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md)
for the full component list.

pipe.video downloads media on the user's own device for personal use; it doesn't
host or redistribute any content. Respecting each platform's terms of service and
applicable copyright is the user's responsibility. Not affiliated with YouTube,
Instagram, TikTok, WhatsApp or any other service mentioned.
