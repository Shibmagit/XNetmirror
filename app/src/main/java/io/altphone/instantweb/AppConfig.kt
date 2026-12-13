package io.altphone.instantweb

import java.net.URI

/**
 * Configuration and extracted endpoint metadata from the reference APK (base(1)).
 *
 * Unlike the closed-source binary, which polls `/check.php` across the [EXTRACTED_CHECK_DOMAINS]
 * list before loading UI, this open-source app skips startup checks and opens [DEFAULT_URL]
 * immediately.
 */
object AppConfig {
    const val DEFAULT_URL = "https://netmirror.app"
    const val PREFS_NAME = "instant_web_prefs"
    const val KEY_ACTIVE_URL = "active_url"
    const val CHECK_ENDPOINT_PATH = "/check.php"

    /**
     * JS hook invoked by the reference app on Android hardware back press.
     */
    const val PRESS_FROM_APP_SCRIPT =
        "if (typeof pressfromAPP === 'function') { pressfromAPP(); } true;"

    /**
     * Reference domains decoded from the base64 strings inside base(1)'s Hermes bundle.
     * Kept for documentation and optional manual switching; never polled during startup.
     */
    val EXTRACTED_CHECK_DOMAINS: List<String> = listOf(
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
        "https://mobidetects.store",
        "https://mobiledetect.app"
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
