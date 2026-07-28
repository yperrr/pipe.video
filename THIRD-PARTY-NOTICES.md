# Notices de tiers

pipe.video embarque et utilise les composants ci-dessous. Cette page satisfait les
obligations d'attribution correspondantes.

## Composants embarqués dans l'APK

| Composant | Licence | Rôle |
|---|---|---|
| [youtubedl-android](https://github.com/JunkFood02/youtubedl-android) | **GPL-3.0** | Empaquetage de yt-dlp, Python et ffmpeg pour Android |
| [yt-dlp](https://github.com/yt-dlp/yt-dlp) | Unlicense (domaine public) | Extraction et téléchargement des médias |
| [FFmpeg](https://ffmpeg.org/) | **GPL-2.0-or-later** (build GPL : inclut libx264) | Découpe, conversion, recadrage, GIF |
| [x264](https://www.videolan.org/developers/x264.html) | GPL-2.0-or-later | Encodeur H.264 utilisé pour le ré-encodage |
| [CPython](https://www.python.org/) | PSF License | Runtime nécessaire à yt-dlp |

> **Conséquence directe :** parce que l'application est liée à youtubedl-android
> (GPL-3.0) et distribue un build GPL de FFmpeg, **pipe.video est distribué sous
> GPL-3.0** — voir [LICENSE](LICENSE). Toute redistribution de l'APK doit
> s'accompagner de l'accès au code source, ce que garantit ce dépôt public.

## Bibliothèques liées (non copyleft)

| Composant | Licence |
|---|---|
| AndroidX (Core, Lifecycle, Activity, Navigation, DataStore, Window) | Apache-2.0 |
| Jetpack Compose + Material 3 | Apache-2.0 |
| AndroidX Media3 / ExoPlayer | Apache-2.0 |
| Dagger Hilt | Apache-2.0 |
| Coil | Apache-2.0 |
| Kotlin / kotlinx.coroutines | Apache-2.0 |

## Marques et contenus

- « YouTube », « Instagram », « TikTok », « WhatsApp » et « Messenger » sont des
  marques de leurs détenteurs respectifs. pipe.video n'est ni affilié à, ni
  approuvé par ces sociétés.
- L'application ne redistribue aucun contenu : les médias sont téléchargés par
  l'utilisateur, sur son appareil, pour son usage. Le respect des conditions
  d'utilisation des plateformes et du droit d'auteur relève de l'utilisateur.
- La police « Impact » n'est **pas** embarquée ; le rendu des sous-titres utilise
  la police condensée grasse du système Android.
