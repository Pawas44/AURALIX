# AURALIX — Android Client

A sleek, dual-mode client inspired by **YouTube** and **YouTube Music**, built natively for **Android** with Kotlin and Jetpack Compose (`com.auralix.app`).

---

## 📂 Project Architecture

```text
AURALIX/
├── .github/
│   └── workflows/
│       ├── ci-build.yml        # CI: Unit tests & Android debug APK verification
│       └── release-android.yml # CD: Signed GitHub Release APK publishing
├── android/                    # Android Native App (Kotlin 2.0.21 + Jetpack Compose)
│   ├── app/
│   │   ├── auralix.keystore    # Signing keystore
│   │   ├── build.gradle.kts    # App module config (Min SDK 26 / Target SDK 35)
│   │   └── src/
│   │       ├── main/java/com/auralix/app/
│   │       │   ├── audio/          # EqualizerEngine (10-band EQ, Bass Boost, Virtualizer, Reverb)
│   │       │   ├── cast/           # Google Cast integration
│   │       │   ├── data/           # Repositories, InnerTube sync, Search, Lyrics, Backup & Jam
│   │       │   ├── model/          # Data Models (VideoItem, UserAccount, UserPlaylist, AppMode)
│   │       │   ├── recommendation/ # Local taste profile & personalized mix generators
│   │       │   ├── service/        # MediaPlaybackService & PlaybackController
│   │       │   └── ui/
│   │       │       ├── components/ # TopBar, BottomBar, MiniPlayer, Player Overlay, Sheets
│   │       │       ├── screens/    # Feed, Music Home, Player, Library, You, Search, Support
│   │       │       └── theme/      # Colors, Typography & LiquidGlass design
│   │       └── test/java/com/auralix/app/
│   ├── build.gradle.kts
│   └── gradlew
├── docs/
│   └── index.html              # GitHub Pages playlist deep-link fallback (pending Pages config)
├── index.html                  # Root playlist deep-link landing page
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
- ☁️ **Separated CI/CD**: Automated unit tests + debug build verification (`ci-build.yml`) and release publishing (`release-android.yml`).

---

## 📲 Download & Install

1. Navigate to the [Latest GitHub Release](https://github.com/Pawas44/AURALIX/releases/latest) (or [GitHub Actions](https://github.com/Pawas44/AURALIX/actions)).
2. Download **`AURALIX.apk`** under **Assets**.
3. Open `AURALIX.apk` on your Android device (Android 8.0 / API 26+) and tap **Install**.

---

## 🛠️ Local Build & Tests

### Prerequisites
- **JDK 17**
- **Android SDK** (API Level 35 build-tools)

### Commands
```cmd
cd android
gradlew.bat testDebugUnitTest assembleDebug
```

Install debug APK via ADB:
```bash
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
```
