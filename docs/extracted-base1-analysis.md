# Extracted Analysis of `base(1)`

Source inspected: `/home/user/Downloads/Saved shares/base(1)` (unpacked from `base(1).apk`).

## Binary Summary
- **Package ID:** `app.netmirror.netmirrornew`
- **App Name:** `NetMirror`
- **Version:** `3.0`
- **Framework:** React Native (`libreactnative.so`) + Hermes bytecode (`assets/index.android.bundle`, HBC v96, 1,215,512 bytes) + `react-native-webview` (`RNCWebViewFileProvider`)
- **VCS Metadata:** `META-INF/version-control-info.textproto` reports `NO_SUPPORTED_VCS_FOUND` (closed-source release build).

## Extracted Startup & WebView Behavior
From `assets/index.android.bundle` (`App`, `fetchSourceAndPost`, `fetchUA`, `handleUnlock`, `handleWebViewMessage`, `backAction`):
- **Fallback Landing URL:** `https://netmirror.app` (redirects to the public APK download page at `https://netmirror.gg/10/en-np`)
- **Active App URL (resolved from `/check.php` `token_hash`):** `https://net89.cc/mobile/home?app=1`
- **Custom User-Agent (`fetchUA`):** `<default Android WebView UA> + " /OS.Gatu v3.0"` (without the `/OS.Gatu v3.0` suffix, `net89.cc/mobile/home?app=1` returns HTTP 404)
- **Custom Headers:** `X-Requested-With: ""` (suppresses Android WebView's default package-name header)
- **Startup Check Path:** `/check.php` (stored base64-encoded as `L2NoZWNrLnBocA==`)
- **Startup Check Domains (base64-encoded in bundle):**
  - `https://mobidetect.art`
  - `https://mobidetects.live`
  - `https://mobidetect.click`
  - `https://mobidetect.cc`
  - `https://mobidetects.ink`
  - `https://mobidetect.ink`
  - `https://mobidetect.live`
  - `https://mobidetect.pro`
  - `https://mobidetect.store`
  - `https://mobidetect.shop`
  - `https://mobidetect.site`
  - `https://mobidetect.space`
  - `https://mobidetect.vip`
  - `https://mobidetect.wiki`
  - `https://mobidetect.xyz`
  - `https://mobidetects.top`
  - `https://mobidetects.xyz`
  - `https://mobidetects.art`
  - `https://mobidetects.cc`
  - `https://mobidetects.info`
  - `https://mobidetects.pro`
  - `https://mobidetects.store`
  - `https://mobiledetect.app`
- **Why the original app opens slowly:** It loops over the `mobidetect.*` check endpoints with POST requests before presenting the content (with UI text `"It may be take more then 30 sec."` and error codes `1`, `2`, `3`, `69`).
- **WebView Interactions:**
  - Invokes `pressfromAPP()` in the loaded page on hardware back press.
  - Supports fullscreen playback, touch/screen lock (`unlockButton` / `handleUnlock`), orientation toggling, and external download URL handling.

## How This Open-Source Replacement Differs
- Written natively in Kotlin with zero React Native/Hermes runtime overhead.
- Removes all `/check.php` and `mobidetect.*` startup polling so the `WebView` opens `https://netmirror.app` immediately on launch.
- Preserves fullscreen video playback, hardware back hook (`pressfromAPP()`), touch lock, orientation toggle, error retry UI, and external link/download handling.
- Allows overriding the target URL in-app if the mirror domain changes.
