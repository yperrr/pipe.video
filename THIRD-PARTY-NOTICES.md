# Third-party notices

pipe.video bundles and links against the components listed below. This page
satisfies the corresponding attribution requirements.

## Components bundled in the APK

| Component | License | Role |
|---|---|---|
| [youtubedl-android](https://github.com/JunkFood02/youtubedl-android) | **GPL-3.0** | Packages yt-dlp, Python and ffmpeg for Android |
| [yt-dlp](https://github.com/yt-dlp/yt-dlp) | Unlicense (public domain) | Media extraction and downloading |
| [FFmpeg](https://ffmpeg.org/) | **GPL-2.0-or-later** (GPL build: includes libx264) | Trimming, conversion, cropping, GIF encoding |
| [x264](https://www.videolan.org/developers/x264.html) | GPL-2.0-or-later | H.264 encoder used for re-encoding |
| [CPython](https://www.python.org/) | PSF License | Runtime required by yt-dlp |

> **Direct consequence:** because the app links against youtubedl-android (GPL-3.0)
> and ships a GPL build of FFmpeg, **pipe.video is distributed under the GPL-3.0** —
> see [LICENSE](LICENSE). Any redistribution of the APK must come with access to the
> corresponding source code, which this repository provides.

## Linked libraries (non-copyleft)

| Component | License |
|---|---|
| AndroidX (Core, Lifecycle, Activity, Navigation, DataStore, Window) | Apache-2.0 |
| Jetpack Compose and Material 3 | Apache-2.0 |
| AndroidX Media3 / ExoPlayer | Apache-2.0 |
| Dagger Hilt | Apache-2.0 |
| Coil | Apache-2.0 |
| Kotlin and kotlinx.coroutines | Apache-2.0 |

## Trademarks and content

- "YouTube", "Instagram", "TikTok", "X", "Dailymotion", "WhatsApp" and "Messenger"
  are trademarks of their respective owners. pipe.video is not affiliated with,
  endorsed by, or sponsored by any of these companies.
- The app redistributes no content: media is downloaded by the user, on the user's
  own device, for personal use. Complying with each platform's terms of service and
  with applicable copyright law is the user's responsibility.
- The "Impact" typeface is **not** bundled; subtitle rendering uses the Android
  system's bold condensed sans-serif font.
