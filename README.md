# InstantMirror

A lightweight, MIT-licensed Android `WebView` client built from the extracted URLs and runtime behavior of `base(1)` (`app.netmirror.netmirrornew`), designed to **open immediately** without React Native overhead or `/check.php` startup polling delays.

## What Changed vs `base(1)`
- **Instant launch:** Loads `https://netmirror.app` directly in `MainActivity.onCreate()` without polling `mobidetect.*` `/check.php` endpoints or showing a 30-second startup gate.
- **Native Kotlin `WebView`:** Replaces the ~50 MB React Native + Hermes bundle with a minimal native Android app.
- **Preserved controls:** Includes fullscreen HTML5 video support, `pressfromAPP()` back-button hook + WebView back navigation, screen touch lock/unlock overlay, landscape/portrait toggle, external download/intent handling, offline retry screen, and an in-app custom URL switcher.

See [docs/extracted-base1-analysis.md](docs/extracted-base1-analysis.md) for the exact endpoints and behavior extracted from `base(1)`.

## Building
This container does not include the Android SDK or JDK, so build the APK using either:
1. **GitHub Actions:** Push this repository to GitHub and run the [build-apk.yml](.github/workflows/build-apk.yml) workflow to build `InstantMirror.apk` and run unit tests (`gradle testDebugUnitTest assembleDebug`).
2. **Android Studio / Local Gradle:** Open `/home/user/altphone` in Android Studio (JDK 17, Android SDK 35) and run `gradle assembleDebug`.
