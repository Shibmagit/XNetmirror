package io.altphone.instantweb

import android.webkit.CookieManager
import android.webkit.WebResourceRequest

/**
 * Tracks the most recently observed stream URL and its request headers so the user can
 * hand off playback to an external player (VLC, MX Player, or TV casting apps).
 */
object StreamTracker {

    data class StreamInfo(
        val url: String,
        val userAgent: String,
        val referer: String?,
        val origin: String?,
        val cookie: String?
    ) {
        /**
         * Builds the flat `[key, value, ...]` header array understood by VLC and MX Player.
         */
        fun toPlayerHeadersArray(): Array<String> {
            val list = mutableListOf<String>()
            list.add("User-Agent"); list.add(userAgent)
            if (!referer.isNullOrBlank()) {
                list.add("Referer"); list.add(referer)
            }
            if (!origin.isNullOrBlank()) {
                list.add("Origin"); list.add(origin)
            }
            if (!cookie.isNullOrBlank()) {
                list.add("Cookie"); list.add(cookie)
            }
            return list.toTypedArray()
        }
    }

    @Volatile
    var latestStream: StreamInfo? = null
        private set

    fun captureIfStream(request: WebResourceRequest?, fallbackUserAgent: String) {
        val url = request?.url?.toString() ?: return
        if (!AppConfig.isMediaStreamUrl(url)) return

        val reqHeaders = request.requestHeaders ?: emptyMap()
        val ua = reqHeaders["User-Agent"] ?: reqHeaders["user-agent"] ?: fallbackUserAgent
        val referer = reqHeaders["Referer"] ?: reqHeaders["referer"]
        val origin = reqHeaders["Origin"] ?: reqHeaders["origin"]
        val cookie = try {
            CookieManager.getInstance().getCookie(url)
        } catch (_: Exception) {
            null
        }
        latestStream = StreamInfo(
            url = url,
            userAgent = ua,
            referer = referer,
            origin = origin,
            cookie = cookie
        )
    }

    fun clear() {
        latestStream = null
    }
}
