package io.altphone.instantweb

import java.io.ByteArrayOutputStream
import java.net.URI

/**
 * Configuration and extracted endpoint metadata from the reference APK (base(1)).
 */
object AppConfig {
    const val DEFAULT_URL = "https://net89.cc/mobile/home?app=1"
    const val FALLBACK_HOME_URL = "https://netmirror.app"
    const val PREFS_NAME = "instant_web_prefs"
    const val KEY_ACTIVE_URL = "active_url"
    const val KEY_IS_CUSTOM_URL = "is_custom_url"
    const val KEY_CONTROLS_X = "controls_x"
    const val KEY_CONTROLS_Y = "controls_y"
    const val EXTRA_START_URL = "io.altphone.instantweb.EXTRA_START_URL"
    const val CHECK_ENDPOINT_PATH = "/check.php"

    /**
     * Required User-Agent suffix checked by the NetMirror backend (`fetchUA` in base(1)).
     */
    const val USER_AGENT_SUFFIX = " /OS.Gatu v3.0"

    /**
     * Request headers sent by the reference React Native WebView to suppress Android's
     * default `X-Requested-With: <packageName>` header.
     */
    val DEFAULT_HEADERS: Map<String, String> = mapOf("X-Requested-With" to "")

    /**
     * JS hook invoked by the reference app on Android hardware back press.
     */
    const val PRESS_FROM_APP_SCRIPT =
        "if (typeof pressfromAPP === 'function') { pressfromAPP(); } true;"

    /**
     * Observes HTML5 `<video>` playback and fullscreen state in the page so the activity
     * can switch between Portrait (menu) and Landscape (streaming) automatically.
     */
    const val PLAYER_OBSERVER_SCRIPT = """
        (function() {
          if (!window.__altphoneControl) {
            window.__altphoneControl = function(action) {
              var videos = Array.prototype.slice.call(document.querySelectorAll('video'));
              if (!videos.length) return false;
              var v = videos.find(function(x) { return !x.paused && !x.ended; })
                || videos.find(function(x) { return x.currentSrc || x.src; })
                || videos[0];
              if (!v) return false;
              if (action === 'play') { v.play(); }
              else if (action === 'pause') { v.pause(); }
              else if (action === 'toggle') { if (v.paused) v.play(); else v.pause(); }
              else if (action === 'seekBack') { v.currentTime = Math.max(0, (v.currentTime || 0) - 10); }
              else if (action === 'seekForward') { v.currentTime = (v.currentTime || 0) + 10; }
              return true;
            };
          }
          if (window.__altphoneObserverInstalled) return;
          window.__altphoneObserverInstalled = true;
          function report() {
            if (!window.AndroidPlayerBridge) return;
            var videos = document.querySelectorAll('video');
            var playing = false;
            for (var i = 0; i < videos.length; i++) {
              var v = videos[i];
              if (!v.paused && !v.ended && v.readyState >= 2) {
                playing = true;
                break;
              }
            }
            var fs = !!(document.fullscreenElement || document.webkitFullscreenElement);
            window.AndroidPlayerBridge.onVideoStateChanged(playing, fs);
          }
          ['play', 'playing', 'pause', 'ended', 'emptied'].forEach(function(evt) {
            document.addEventListener(evt, report, true);
          });
          document.addEventListener('fullscreenchange', report, true);
          document.addEventListener('webkitfullscreenchange', report, true);
          var mo = new MutationObserver(function() {
            if (!document.querySelector('video')) report();
          });
          if (document.body) {
            mo.observe(document.body, { childList: true, subtree: true });
          }
          report();
        })();
    """

    fun buildMediaControlScript(action: String): String {
        return "if (typeof window.__altphoneControl === 'function') { window.__altphoneControl('$action'); }"
    }

    /**
     * Reference domains decoded from the base64 strings inside base(1)'s Hermes bundle.
     */
    val EXTRACTED_CHECK_DOMAINS: List<String> = listOf(
        "https://mobiledetect.app",
        "https://mobidetect.art",
        "https://mobidetects.live",
        "https://mobidetect.click",
        "https://mobidetect.cc",
        "https://mobidetects.ink",
        "https://mobidetect.ink",
        "https://mobidetect.live",
        "https://mobidetect.pro",
        "https://mobidetect.store",
        "https://mobidetect.shop",
        "https://mobidetect.site",
        "https://mobidetect.space",
        "https://mobidetect.vip",
        "https://mobidetect.wiki",
        "https://mobidetect.xyz",
        "https://mobidetects.top",
        "https://mobidetects.xyz",
        "https://mobidetects.art",
        "https://mobidetects.cc",
        "https://mobidetects.info",
        "https://mobidetects.pro",
        "https://mobidetects.store"
    )

    fun normalizeUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        val candidate = if ("://" in trimmed) trimmed else "https://$trimmed"
        return try {
            val uri = URI(candidate)
            val scheme = uri.scheme?.lowercase()
            if ((scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()) {
                candidate
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun extractTokenHashUrl(jsonBody: String): String? {
        val match = Regex("\"token_hash\"\\s*:\\s*\"([^\"]+)\"").find(jsonBody) ?: return null
        val decoded = decodeBase64Utf8(match.groupValues[1]) ?: return null
        return normalizeUrl(decoded)
    }

    fun decodeBase64Utf8(encoded: String): String? {
        val clean = encoded.trim().replace("\n", "").replace("\r", "")
        if (clean.isEmpty() || clean.length % 4 != 0) return null

        val out = ByteArrayOutputStream()
        var buffer = 0
        var bits = 0
        for (ch in clean) {
            if (ch == '=') break
            val value = when (ch) {
                in 'A'..'Z' -> ch - 'A'
                in 'a'..'z' -> ch - 'a' + 26
                in '0'..'9' -> ch - '0' + 52
                '+' -> 62
                '/' -> 63
                else -> return null
            }
            buffer = (buffer shl 6) or value
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((buffer shr bits) and 0xFF)
            }
        }
        return out.toString(Charsets.UTF_8.name())
    }

    fun shouldOpenExternally(url: String): Boolean {
        val lower = url.trim().lowercase()
        return !(lower.startsWith("http://") ||
            lower.startsWith("https://") ||
            lower.startsWith("about:") ||
            lower.startsWith("blob:") ||
            lower.startsWith("data:"))
    }

    /**
     * Identifies playable master/video stream URLs while ignoring individual HLS/DASH segments.
     */
    fun isMediaStreamUrl(url: String): Boolean {
        val lower = url.trim().lowercase()
        if (!(lower.startsWith("http://") || lower.startsWith("https://"))) return false
        val pathOnly = lower.substringBefore('?').substringBefore('#')
        if (pathOnly.endsWith(".ts") || pathOnly.endsWith(".m4s") || pathOnly.endsWith(".vtt")) {
            return false
        }
        return pathOnly.endsWith(".m3u8") ||
            pathOnly.endsWith(".mpd") ||
            pathOnly.endsWith(".mp4") ||
            pathOnly.endsWith(".mkv") ||
            pathOnly.endsWith(".webm") ||
            lower.contains(".m3u8?") ||
            lower.contains(".mp4?") ||
            lower.contains("mime=video")
    }
}
