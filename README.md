# InstantMirror

A lightweight, MIT-licensed Android `WebView` client built from the extracted URLs and runtime behavior of `base(1)` (`app.netmirror.netmirrornew`), designed to **open immediately** without React Native overhead or `/check.php` startup polling delays.

## What Changed vs `base(1)`
- **Instant launch:** Loads the active app endpoint (`https://net89.cc/mobile/home?app=1`) directly in `MainActivity.onCreate()` without blocking on `/check.php` startup polling, while syncing `token_hash` silently in the background.
- **App compatibility:** Appends the extracted ` /OS.Gatu v3.0` User-Agent suffix, clears Android's `X-Requested-With` package header, and handles `_blank` verification popups in-app while preserving the parent session.
- **Portrait menu & auto-landscape streaming:** Keeps the browse/menu screens locked to portrait and switches automatically to sensor landscape (and immersive fullscreen) during video playback, returning to portrait when playback ends.
- **Native Android extras:** Floating Picture-in-Picture (PiP), stream capture for 1-tap handoff to VLC / MX Player / TV casting apps, native Bookmarks / Continue Watching + Home Screen shortcuts, `AudioFocus` auto-pause on phone calls, Bluetooth `MediaSession` controls, external link confirmation prompt, and a draggable `⋮` controls button positioned clear of the header.
- **Native Kotlin `WebView`:** Replaces the ~50 MB React Native + Hermes bundle with a minimal native Android app.
- **Preserved controls:** Includes fullscreen HTML5 video support, `pressfromAPP()` back-button hook + WebView back navigation, screen touch lock/unlock overlay, landscape/portrait toggle, external download/intent handling, offline retry screen, and an in-app custom URL switcher.

See [docs/extracted-base1-analysis.md](docs/extracted-base1-analysis.md) for the exact endpoints and behavior extracted from `base(1)`.

## Building
This container does not include the Android SDK or JDK, so build the APK using either:
1. **GitHub Actions:** Push this repository to GitHub and run the [build-apk.yml](.github/workflows/build-apk.yml) workflow to build `InstantMirror.apk` and run unit tests (`gradle testDebugUnitTest assembleDebug`).
2. **Android Studio / Local Gradle:** Open `/home/user/altphone` in Android Studio (JDK 17, Android SDK 35) and run `gradle assembleDebug`.
