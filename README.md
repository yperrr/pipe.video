# pipe.video

Application **Android native** qui sert de « pipe » entre une source de média en ligne
(YouTube, X/Twitter, Dailymotion…) et une app sociale (WhatsApp, Messenger…) :

1. **Colle ou partage** un lien vers l'app.
2. **Choisis l'extrait** : poignées visuelles sur la timeline **ou saisie manuelle du timecode**
   (`HH:MM:SS.mmm`), avec lecture de la sélection.
3. **Choisis le format** : vidéo Full HD (1080p), vidéo réduite (480p) ou audio MP3.
4. **Partage** le fichier produit via la feuille de partage Android — avec option
   **« supprimer après partage »**.

Tout se passe **sur l'appareil**, sans backend : le téléchargement et la découpe utilisent
`yt-dlp` + `ffmpeg` embarqués ([youtubedl-android](https://github.com/JunkFood02/youtubedl-android),
la brique de l'app *Seal*).

## Stack

- Kotlin + **Jetpack Compose** (Material 3)
- **Media3 / ExoPlayer** pour l'aperçu et le réglage de la coupe
- **youtubedl-android** (`library` + `ffmpeg`) pour `yt-dlp`
- **Hilt** (DI), **DataStore** (réglages), **WindowManager** + Material 3 adaptive
  pour le support des **pliables** (Galaxy Z Fold : mono-pane plié, deux-panneaux déplié,
  posture tabletop)
- Partage natif via `FileProvider` + Android Sharesheet

## Architecture

```
app/src/main/java/video/pipe/app/
  PipeApp.kt              Application Hilt — warm-up des binaires yt-dlp/ffmpeg
  MainActivity.kt         Edge-to-edge, réception du lien partagé, window size class + posture
  domain/                 Modèles (MediaInfo, OutputFormat, TrimRange, ClipResult)
  data/                   YtDlpRepository, SettingsRepository, ClipStorage, JobBus
  service/                ProcessingService (foreground service de traitement)
  share/                  ShareManager (Sharesheet + suppression après partage)
  ui/                     AppViewModel + écrans Compose (home, editor, result, settings) + foldable
```

## Build & exécution

Prérequis : **Android Studio** (Ladybug ou plus récent), JDK 17, SDK Android 35.

```bash
./gradlew assembleDebug         # construit l'APK debug
./gradlew installDebug          # installe sur l'appareil/émulateur connecté
```

> La première analyse de lien déclenche le déballage unique de Python/ffmpeg (fait au
> démarrage en tâche de fond). L'APK est volumineux car les binaires natifs sont embarqués
> par ABI (`armeabi-v7a`, `arm64-v8a`, `x86_64`).

## Statut / limites

- **Android d'abord.** iOS n'est pas couvert (pas de `yt-dlp` on-device fiable ;
  nécessiterait un backend).
- Certaines vidéos (privées, restreintes par âge, géobloquées) peuvent échouer.
- Pour un usage personnel de partage d'extraits entre amis.
