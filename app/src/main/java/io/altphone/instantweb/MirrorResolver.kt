package io.altphone.instantweb

import java.net.HttpURLConnection
import java.net.URL

/**
 * Non-blocking resolver for the active `token_hash` endpoint from `/check.php`.
 * Called in the background so startup never blocks on network timeouts.
 */
object MirrorResolver {

    private const val CONNECT_TIMEOUT_MS = 3000
    private const val READ_TIMEOUT_MS = 3000

    fun resolveActiveUrl(domains: List<String> = AppConfig.EXTRACTED_CHECK_DOMAINS): String? {
        for (domain in domains) {
            val endpoint = domain.trimEnd('/') + AppConfig.CHECK_ENDPOINT_PATH
            try {
                val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    setRequestProperty("Accept", "application/json")
                }
                val code = conn.responseCode
                if (code in 200..299) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    conn.disconnect()
                    val url = AppConfig.extractTokenHashUrl(body)
                    if (url != null) return url
                } else {
                    conn.disconnect()
                }
            } catch (_: Exception) {
                // Try the next mirror domain.
            }
        }
        return null
    }
}
