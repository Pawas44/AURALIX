# AURALIX — Android Client

A sleek, dual-mode client inspired by **YouTube** and **YouTube Music**, built natively for **Android** with Kotlin and Jetpack Compose.

---

## 📂 Project Architecture

```text
AURALIX/
├── .github/
│   └── workflows/
│       └── build-android.yml   # Cloud CI/CD: Automated builds & GitHub Releases for Android APK
├── android/                    # Android Native App (Kotlin + Jetpack Compose)
│   ├── app/
│   │   ├── auralix.keystore    # Release/Debug signing keystore
│   │   └── src/main/java/com/videoguard/app/
│   │       ├── audio/          # EqualizerEngine (10-band EQ, Bass Boost, Virtualizer, Reverb)
│   │       ├── cast/           # Google Cast integration
│   │       ├── data/           # Repositories, InnerTube sync, Search, Lyrics, Backup & Jam
│   │       ├── model/          # Data Models (VideoItem, UserAccount, UserPlaylist, AppMode)
│   │       ├── recommendation/ # Local taste profile & personalized mix generators
│   │       ├── service/        # MediaPlaybackService & PlaybackController
│   │       └── ui/
│   │           ├── components/ # TopBar, BottomBar, MiniPlayer, Player Overlay, Sheets
│   │           ├── screens/    # Feed, Music Home, Player, Library, You, Search, Support
│   │           └── theme/      # Colors, Typography & LiquidGlass design
│   ├── build.gradle.kts
│   └── gradlew
├── docs/
│   └── index.html              # GitHub Pages playlist deep-link fallback
├── index.html                  # Shared playlist deep-link landing page
├── build-android.cmd           # Local Windows debug APK build helper
├── .gitignore
└── README.md
```

---

## ✨ Features

- 🌓 **Dual Modes**: Seamlessly switch between **YouTube** and **YouTube Music** styling on the fly.
- 🎬 **Video & Music Playback**: Background audio, floating mini-player, full-screen video mode, offline downloads, and ghost caching.
- 🎛️ **Studio Equalizer & Reverb**: 10-band ISO EQ, 12 presets, Bass Boost, 3D Virtualizer, and reverb presets.
- 🎤 **Synchronized Lyrics**: Real-time LRCLIB karaoke lyrics, timing offset adjustment, transliteration, and shareable lyric cards.
- 🧠 **Smart Recommendations**: Local taste profile with Discover Weekly, Daily Mixes, Song Mixes, and strict Music/Video separation.
- 👥 **Listen Together (Live Jam)**: Real-time collaborative listening rooms with synced playback, chat, and floating reactions.
- 🔗 **1-Click Playlist Sharing & Import**: GZIP-compressed deep links plus Spotify / Apple Music / Amazon Music / plain-text tracklist import.
- 📺 **Google Cast & Android Auto**: Cast audio directly or browse queues/downloads in Android Auto.
- ☁️ **Automated CI/CD**: GitHub Actions automatically builds signed `AURALIX.apk` releases on pushes to `main`.

---

## 📲 How to Download & Install

1. Navigate to the [Latest GitHub Release](https://github.com/Pawas44/AURALIX/releases/latest) (or [GitHub Actions](https://github.com/Pawas44/AURALIX/actions)).
2. Download **`AURALIX.apk`** under **Assets**.
3. Open `AURALIX.apk` on your Android device and tap **Install**.

---

## 🛠️ Local Build (Windows)

Run `build-android.cmd` or execute Gradle directly:

```cmd
cd android
gradlew.bat assembleDebug
```
