package io.altphone.instantweb

import java.io.ByteArrayOutputStream
import java.net.URI

/**
 * Configuration and extracted endpoint metadata from the reference APK (base(1)).
 *
 * The app opens [DEFAULT_URL] immediately on launch without blocking on startup checks,
 * while matching the reference app's User-Agent suffix and headers so the server serves
 * the mobile streaming experience instead of the APK download landing page.
 */
object AppConfig {
    const val DEFAULT_URL = "https://net89.cc/mobile/home?app=1"
    const val FALLBACK_HOME_URL = "https://netmirror.app"
    const val PREFS_NAME = "instant_web_prefs"
    const val KEY_ACTIVE_URL = "active_url"
    const val KEY_IS_CUSTOM_URL = "is_custom_url"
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
     * Reference domains decoded from the base64 strings inside base(1)'s Hermes bundle.
     * Checked asynchronously in the background (or on error) to keep [DEFAULT_URL] current.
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

    /**
     * Normalizes user-entered URLs. Prepends `https://` when no scheme is provided,
     * and returns null if the input is blank or uses an unsupported scheme.
     */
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

    /**
     * Extracts and base64-decodes the `token_hash` field from a `/check.php` JSON payload.
     */
    fun extractTokenHashUrl(jsonBody: String): String? {
        val match = Regex("\"token_hash\"\\s*:\\s*\"([^\"]+)\"").find(jsonBody) ?: return null
        val decoded = decodeBase64Utf8(match.groupValues[1]) ?: return null
        return normalizeUrl(decoded)
    }

    /**
     * Pure-Kotlin Base64 decoder (works across API 24+ and JVM unit tests).
     */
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

    /**
     * Returns true for non-HTTP(S) schemes (e.g. `intent:`, `tg:`, `mailto:`) that should
     * be handed off to Android rather than loaded inside the WebView.
     */
    fun shouldOpenExternally(url: String): Boolean {
        val lower = url.trim().lowercase()
        return !(lower.startsWith("http://") ||
            lower.startsWith("https://") ||
            lower.startsWith("about:") ||
            lower.startsWith("blob:") ||
            lower.startsWith("data:"))
    }
}
