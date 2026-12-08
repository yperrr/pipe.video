<div align="center">

# pipe.video

**Cut a clip out of any online video and share it — entirely on your phone.**

[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)
[![Platform](https://img.shields.io/badge/platform-Android%208.0%2B-3DDC84?logo=android&logoColor=white)](#requirements)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.1-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)](https://developer.android.com/compose)

</div>

---

Sharing "the funny bit at 4:57" usually means sending a link and a timecode, and
hoping the other person scrubs to the right spot. **pipe.video** removes that step:
share a link into the app, trim the exact moment, pick a format, and send the clip
itself.

Everything runs **on-device** — no server, no account, nothing uploaded. Media is
fetched and processed by a bundled `yt-dlp` and `ffmpeg`.

## Highlights

- **Starts from a share.** Hit *Share → pipe.video* in YouTube, X, Instagram, TikTok
  or your browser and the link is picked up automatically. Timecoded links (`?t=297`)
  preselect the start point.
- **Trim precisely.** Drag the range handles, type an exact `HH:MM:SS.mmm`, nudge by
  ±0.1 s, or snap a bound to the current playhead. What you preview is what you get.
- **Downloads only the clip.** A 10-second cut from a two-hour stream downloads
  roughly ten seconds of data — not the whole video.
- **Formats.** Video (best available, 1080p, 720p, 480p, 360p), MP3, or animated GIF.
  H.264 + AAC by default, so clips play everywhere chat apps do.
- **Cropping.** Automatic removal of solid letterbox bars, plus manual cropping with
  aspect-ratio presets (free, 1:1, 4:3, 16:9, 16:10, foldable ratios).
- **GIF captions.** Pull the video's own subtitles — each line timed to its own
  moment — rendered meme-style. Drag to place, pinch to size, directly on the preview.
- **Music-aware.** Auto-generated "art tracks" default to MP3 with full ID3 tags and
  embedded cover art.
- **Photo posts.** Instagram and TikTok carousels open as a share carousel: send items
  one at a time, each dropped from the list once shared.
- **Share and forget.** Native Android share sheet, with an optional *delete after
  sharing* so clips don't pile up.
- **Built for foldables.** Single pane folded, dual pane unfolded, hinge-aware layout.
- **Updates itself.** Checks GitHub for a new release at launch and every few hours,
  then downloads and installs it in two taps. Nightly builds are never offered.

## How it works

```
share / paste link
      ↓
  yt-dlp  ──► metadata + preview stream        (nothing downloaded yet)
      ↓
  trim, crop, choose a format                  (live preview)
      ↓
  yt-dlp  ──► downloads only the selected section
      ↓
  ffmpeg  ──► exact cut, crop, GIF or audio encode
      ↓
Android share sheet ──► WhatsApp, Messenger, …
```

Processing runs in a foreground service with per-stage progress, so backgrounding the
app doesn't interrupt a job.

## Requirements

- Android 8.0 (API 26) or newer, `arm64-v8a` / `armeabi-v7a` / `x86_64`
- Roughly 200 MB of storage: the app ships Python, `yt-dlp` and `ffmpeg` natively

## Building

Requires **Android Studio** (Ladybug or newer), **JDK 17** and **Android SDK 35**.

```bash
git clone https://github.com/yperrr/pipe.video.git
cd pipe.video
./gradlew installDebug     # build and install on a connected device
```

The first link analysis unpacks the bundled Python/ffmpeg once; this happens in the
background at startup.

### Instagram sign-in

Some Instagram posts require an authenticated session. **Settings → Instagram → Sign
in** opens a web view scoped to Meta's login domains. The resulting session cookies
are encrypted at rest with an Android Keystore key, excluded from cloud backups, and
only ever handed to the local `yt-dlp` as a short-lived temporary file.

### Logo

The app logo lives twice: as the drawable the app actually renders
([`app/src/main/res/drawable/logo_pipe_video.xml`](app/src/main/res/drawable/logo_pipe_video.xml))
and as an editable source next to it ([`docs/branding/`](docs/branding)).
[`scripts/vector-convert.ps1`](scripts/vector-convert.ps1) converts between the two,
in either direction — the direction is inferred from the input extension:

```powershell
# drawable -> SVG, to open in Illustrator / Figma / Inkscape
.\scripts\vector-convert.ps1 app\src\main\res\drawable\logo_pipe_video.xml -OutFile docs\branding\logo_pipe_video.svg -Force

# edited SVG -> drawable
.\scripts\vector-convert.ps1 docs\branding\logo_pipe_video.svg -OutFile app\src\main\res\drawable\logo_pipe_video.xml -SizeDp 96 -Force
```

Paths, fills, strokes and `<group>` transforms are handled. Gradients, clip-paths and
non-path shapes (`<rect>`, `<circle>`, `<text>`, …) are reported and skipped, so
flatten them to paths in the editor first.

### Releasing

[`scripts/release.ps1`](scripts/release.ps1) builds the release APK, tags `vX.Y.Z`,
and publishes a GitHub release with the APK attached, using the
[GitHub CLI](https://cli.github.com/):

```powershell
.\scripts\release.ps1 -Version 1.1.0
```

To sign with your own key, add a (gitignored) `keystore.properties` at the repo root:

```properties
storeFile=release.jks
storePassword=…
keyAlias=pipe
keyPassword=…
```

Without it, release builds fall back to the debug key — fine for personal installs,
not for distribution.

Installed apps pick the release up on their own: they ask
`api.github.com/repos/yperrr/pipe.video/releases/latest` (which skips drafts and
pre-releases such as `nightly`), compare its tag with their `versionName`, and offer
the attached `.apk`. The download is checked against the SHA-256 GitHub publishes for
the asset, and Android refuses it unless it is signed with the installed app's key —
so every release must keep the same signing key, and bump `versionCode` (the script
does). Only release-key builds check: debug builds, and release builds that fell back
to the debug key, could not install the published APK anyway.

## Tech stack

| Area | Choice |
|---|---|
| UI | Jetpack Compose, Material 3, adaptive layouts for foldables |
| Playback | AndroidX Media3 / ExoPlayer |
| Media pipeline | [youtubedl-android](https://github.com/JunkFood02/youtubedl-android) (`yt-dlp` + `ffmpeg`) |
| Architecture | MVVM, Hilt, Kotlin coroutines & Flow, DataStore |
| Sharing | `FileProvider` + Android Sharesheet |

```
app/src/main/java/pipe/video/app/
  domain/     models — media info, formats, trim range, crop, subtitle cues
  data/       yt-dlp & ffmpeg repositories, settings, clip storage, cookies
  service/    foreground processing service
  share/      share sheet integration
  ui/         Compose screens: home, editor, result, carousel, settings
```

## Privacy

pipe.video has no backend and no analytics. Links, media and settings never leave the
device except through the share sheet, at your explicit request. The update check asks
GitHub's public API for the latest release, sending only the app's version in its
`User-Agent`; it can be turned off in the settings. Instagram cookies —
the only sensitive data the app stores — are encrypted with a non-exportable Android
Keystore key and excluded from backups.

## License

Released under the **GNU General Public License v3.0** — see [LICENSE](LICENSE).

This is a requirement, not a preference: the app links against
[youtubedl-android](https://github.com/JunkFood02/youtubedl-android) (GPL-3.0) and
ships a GPL build of FFmpeg. Full component list and attributions in
[THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md).

## Disclaimer

pipe.video downloads media on your own device, for your own use. It hosts nothing and
redistributes nothing. Respecting each platform's terms of service and applicable
copyright is the user's responsibility.

Not affiliated with, endorsed by, or sponsored by YouTube, Instagram, TikTok, X,
Dailymotion, WhatsApp or Meta. All trademarks belong to their respective owners.

---

<div align="center">
<sub>If pipe.video is useful to you, you can <a href="https://ko-fi.com/sabata">support the app</a>.</sub>
</div>
