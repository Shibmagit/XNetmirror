package io.altphone.instantweb

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.View
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.util.concurrent.Executors

/**
 * Main entry point that opens the NetMirror WebView immediately without startup blocking,
 * while applying the required User-Agent/headers and supporting `_blank` verification popups.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var rootContainer: FrameLayout
    private lateinit var webView: WebView
    private lateinit var progressBar: ProgressBar
    private lateinit var errorContainer: LinearLayout
    private lateinit var errorDetail: TextView
    private lateinit var fullscreenContainer: FrameLayout
    private lateinit var popupContainer: LinearLayout
    private lateinit var popupWebHolder: FrameLayout
    private lateinit var popupTitle: TextView
    private lateinit var lockOverlay: FrameLayout
    private lateinit var unlockButton: Button
    private lateinit var controlsButton: TextView

    private var popupWebView: WebView? = null
    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var isTouchLocked = false
    private var isLandscapeLocked = false
    private var hasRetriedMirrorOnHttpError = false

    private val uiHandler = Handler(Looper.getMainLooper())
    private val backgroundExecutor = Executors.newSingleThreadExecutor()
    private val hideUnlockRunnable = Runnable { unlockButton.visibility = View.GONE }

    private val prefs by lazy {
        getSharedPreferences(AppConfig.PREFS_NAME, Context.MODE_PRIVATE)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)

        bindViews()
        applySystemBarInsets()
        setupWebView()
        setupControls()
        setupBackNavigation()

        if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState)
        } else {
            loadUrlWithHeaders(getActiveUrl())
            if (!isCustomUrl()) {
                resolveMirrorInBackground(forceReload = false)
            }
        }
    }

    private fun bindViews() {
        rootContainer = findViewById(R.id.root_container)
        webView = findViewById(R.id.web_view)
        progressBar = findViewById(R.id.progress_bar)
        errorContainer = findViewById(R.id.error_container)
        errorDetail = findViewById(R.id.error_detail)
        fullscreenContainer = findViewById(R.id.fullscreen_container)
        popupContainer = findViewById(R.id.popup_container)
        popupWebHolder = findViewById(R.id.popup_web_holder)
        popupTitle = findViewById(R.id.popup_title)
        lockOverlay = findViewById(R.id.lock_overlay)
        unlockButton = findViewById(R.id.unlock_button)
        controlsButton = findViewById(R.id.controls_button)

        findViewById<Button>(R.id.close_popup_button).setOnClickListener {
            closePopupWindow()
        }
        findViewById<Button>(R.id.retry_button).setOnClickListener {
            hideError()
            webView.reload()
        }
        findViewById<Button>(R.id.browser_button).setOnClickListener {
            openExternalUrl(webView.url ?: getActiveUrl())
        }
    }

    private fun applySystemBarInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(rootContainer) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            if (customView == null) {
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            } else {
                view.setPadding(0, 0, 0, 0)
            }
            insets
        }
    }

    private fun setupWebView() {
        WebViewConfigurator.configure(webView)

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val url = request?.url?.toString() ?: return false
                if (AppConfig.shouldOpenExternally(url)) {
                    openExternalUrl(url)
                    return true
                }
                return false
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                progressBar.visibility = View.GONE
                CookieManager.getInstance().flush()
            }

            override fun onReceivedHttpError(
                view: WebView?,
                request: WebResourceRequest?,
                errorResponse: WebResourceResponse?
            ) {
                val status = errorResponse?.statusCode ?: return
                if (request?.isForMainFrame == true &&
                    (status == 404 || status >= 500) &&
                    !isCustomUrl() &&
                    !hasRetriedMirrorOnHttpError
                ) {
                    hasRetriedMirrorOnHttpError = true
                    resolveMirrorInBackground(forceReload = true)
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    showError(error?.description?.toString().orEmpty())
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (newProgress in 1..99) {
                    progressBar.visibility = View.VISIBLE
                    progressBar.progress = newProgress
                } else {
                    progressBar.visibility = View.GONE
                }
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                openPopupWindow(transport)
                resultMsg.sendToTarget()
                return true
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view == null) return
                if (customView != null) {
                    callback?.onCustomViewHidden()
                    return
                }
                customView = view
                customViewCallback = callback
                fullscreenContainer.addView(
                    view,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                )
                fullscreenContainer.visibility = View.VISIBLE
                webView.visibility = View.GONE
                controlsButton.visibility = View.GONE
                setImmersiveMode(true)
            }

            override fun onHideCustomView() {
                exitFullscreenVideo()
            }
        }

        webView.setDownloadListener { url, _, _, _, _ ->
            openExternalUrl(url)
        }
    }

    private fun openPopupWindow(transport: WebView.WebViewTransport) {
        closePopupWindow()

        val child = WebView(this)
        WebViewConfigurator.configure(child)
        child.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val url = request?.url?.toString() ?: return false
                if (AppConfig.shouldOpenExternally(url)) {
                    openExternalUrl(url)
                    return true
                }
                return false
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                CookieManager.getInstance().flush()
                popupTitle.text = view?.title?.takeIf { it.isNotBlank() }
                    ?: Uri.parse(url.orEmpty()).host
                    ?: getString(R.string.popup_window_title)
            }
        }
        child.webChromeClient = object : WebChromeClient() {
            override fun onCloseWindow(window: WebView?) {
                closePopupWindow()
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                if (!title.isNullOrBlank()) {
                    popupTitle.text = title
                }
            }
        }
        child.setDownloadListener { url, _, _, _, _ ->
            openExternalUrl(url)
        }

        popupWebView = child
        popupTitle.text = getString(R.string.popup_window_title)
        popupWebHolder.addView(
            child,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        popupContainer.visibility = View.VISIBLE
        transport.webView = child
    }

    private fun closePopupWindow() {
        val child = popupWebView ?: run {
            popupContainer.visibility = View.GONE
            return
        }
        popupWebView = null
        popupWebHolder.removeView(child)
        child.destroy()
        popupContainer.visibility = View.GONE
        CookieManager.getInstance().flush()
    }

    private fun setupControls() {
        controlsButton.setOnClickListener { showControlsDialog() }

        lockOverlay.setOnClickListener {
            unlockButton.visibility = View.VISIBLE
            uiHandler.removeCallbacks(hideUnlockRunnable)
            uiHandler.postDelayed(hideUnlockRunnable, 3000L)
        }

        unlockButton.setOnClickListener {
            setTouchLocked(false)
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isTouchLocked) {
                    Toast.makeText(this@MainActivity, R.string.touch_locked, Toast.LENGTH_SHORT)
                        .show()
                    return
                }
                if (customView != null) {
                    exitFullscreenVideo()
                    return
                }
                val popup = popupWebView
                if (popup != null) {
                    if (popup.canGoBack()) {
                        popup.goBack()
                    } else {
                        closePopupWindow()
                    }
                    return
                }
                webView.evaluateJavascript(AppConfig.PRESS_FROM_APP_SCRIPT, null)
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    private fun showControlsDialog() {
        val options = arrayOf(
            getString(R.string.menu_reload),
            getString(R.string.menu_home),
            getString(R.string.menu_refresh_mirror),
            getString(R.string.menu_lock),
            getString(R.string.menu_rotate),
            getString(R.string.menu_set_url),
            getString(R.string.menu_open_browser)
        )
        AlertDialog.Builder(this)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        hideError()
                        webView.reload()
                    }
                    1 -> {
                        hideError()
                        loadUrlWithHeaders(getActiveUrl())
                    }
                    2 -> {
                        Toast.makeText(this, R.string.refreshing_mirror, Toast.LENGTH_SHORT).show()
                        resolveMirrorInBackground(forceReload = true)
                    }
                    3 -> setTouchLocked(true)
                    4 -> toggleOrientation()
                    5 -> showUrlDialog()
                    6 -> openExternalUrl(webView.url ?: getActiveUrl())
                }
            }
            .show()
    }

    private fun showUrlDialog() {
        val input = EditText(this).apply {
            setText(getActiveUrl())
            setSingleLine(true)
            setSelection(text.length)
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.dialog_url_title)
            .setView(input)
            .setPositiveButton(R.string.dialog_save) { _, _ ->
                val normalized = AppConfig.normalizeUrl(input.text.toString())
                if (normalized != null) {
                    prefs.edit()
                        .putString(AppConfig.KEY_ACTIVE_URL, normalized)
                        .putBoolean(AppConfig.KEY_IS_CUSTOM_URL, true)
                        .apply()
                    hideError()
                    loadUrlWithHeaders(normalized)
                } else {
                    Toast.makeText(this, R.string.invalid_url, Toast.LENGTH_SHORT).show()
                }
            }
            .setNeutralButton(R.string.dialog_reset) { _, _ ->
                prefs.edit()
                    .remove(AppConfig.KEY_ACTIVE_URL)
                    .putBoolean(AppConfig.KEY_IS_CUSTOM_URL, false)
                    .apply()
                hideError()
                loadUrlWithHeaders(AppConfig.DEFAULT_URL)
                resolveMirrorInBackground(forceReload = false)
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun resolveMirrorInBackground(forceReload: Boolean) {
        backgroundExecutor.execute {
            val resolved = MirrorResolver.resolveActiveUrl() ?: return@execute
            if (isFinishing || isDestroyed) return@execute
            uiHandler.post {
                if (isFinishing || isDestroyed) return@post
                val current = getActiveUrl()
                if (resolved != current || forceReload) {
                    prefs.edit()
                        .putString(AppConfig.KEY_ACTIVE_URL, resolved)
                        .putBoolean(AppConfig.KEY_IS_CUSTOM_URL, false)
                        .apply()
                    hideError()
                    loadUrlWithHeaders(resolved)
                }
            }
        }
    }

    private fun loadUrlWithHeaders(url: String) {
        webView.loadUrl(url, AppConfig.DEFAULT_HEADERS)
    }

    private fun setTouchLocked(locked: Boolean) {
        isTouchLocked = locked
        uiHandler.removeCallbacks(hideUnlockRunnable)
        lockOverlay.visibility = if (locked) View.VISIBLE else View.GONE
        unlockButton.visibility = if (locked) View.VISIBLE else View.GONE
        controlsButton.visibility = if (locked) View.GONE else View.VISIBLE
        if (locked) {
            uiHandler.postDelayed(hideUnlockRunnable, 2000L)
        }
    }

    private fun toggleOrientation() {
        isLandscapeLocked = !isLandscapeLocked
        requestedOrientation = if (isLandscapeLocked) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    private fun exitFullscreenVideo() {
        val view = customView ?: return
        fullscreenContainer.removeView(view)
        fullscreenContainer.visibility = View.GONE
        customView = null
        customViewCallback?.onCustomViewHidden()
        customViewCallback = null
        webView.visibility = View.VISIBLE
        if (!isTouchLocked) {
            controlsButton.visibility = View.VISIBLE
        }
        setImmersiveMode(false)
    }

    private fun setImmersiveMode(enabled: Boolean) {
        val controller = WindowInsetsControllerCompat(window, rootContainer)
        if (enabled) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        ViewCompat.requestApplyInsets(rootContainer)
    }

    private fun showError(detail: String) {
        errorDetail.text = detail.ifBlank { getActiveUrl() }
        errorContainer.visibility = View.VISIBLE
    }

    private fun hideError() {
        errorContainer.visibility = View.GONE
    }

    private fun isCustomUrl(): Boolean {
        return prefs.getBoolean(AppConfig.KEY_IS_CUSTOM_URL, false)
    }

    private fun getActiveUrl(): String {
        val stored = prefs.getString(AppConfig.KEY_ACTIVE_URL, null)
        return stored?.let { AppConfig.normalizeUrl(it) } ?: AppConfig.DEFAULT_URL
    }

    private fun openExternalUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.loading_failed, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    override fun onPause() {
        super.onPause()
        webView.onPause()
        popupWebView?.onPause()
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
        popupWebView?.onResume()
    }

    override fun onDestroy() {
        uiHandler.removeCallbacksAndMessages(null)
        backgroundExecutor.shutdownNow()
        closePopupWindow()
        rootContainer.removeView(webView)
        webView.destroy()
        super.onDestroy()
    }
}
