package io.altphone.instantweb

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView

/**
 * Applies WebView settings matching the reference app, including its custom User-Agent suffix,
 * cookie persistence, and multi-window support for in-app verification windows.
 */
object WebViewConfigurator {

    @SuppressLint("SetJavaScriptEnabled")
    fun configure(webView: WebView) {
        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.builtInZoomControls = false
        settings.displayZoomControls = false
        settings.setSupportMultipleWindows(true)
        settings.javaScriptCanOpenWindowsAutomatically = true
        settings.allowFileAccess = true
        settings.allowContentAccess = true
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        settings.cacheMode = WebSettings.LOAD_DEFAULT

        val defaultUa = WebSettings.getDefaultUserAgent(webView.context)
        settings.userAgentString = buildUserAgent(defaultUa)

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)
    }

    fun buildUserAgent(defaultUa: String): String {
        return if (defaultUa.contains(AppConfig.USER_AGENT_SUFFIX.trim())) {
            defaultUa
        } else {
            "$defaultUa${AppConfig.USER_AGENT_SUFFIX}"
        }
    }
}
