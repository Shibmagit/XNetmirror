package io.altphone.instantweb

import android.annotation.SuppressLint
import android.app.PictureInPictureParams
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.util.Rational
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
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
import kotlin.math.abs

/**
 * Main entry point: opens the NetMirror WebView immediately in Portrait for browsing,
 * switches automatically to Landscape during video playback, and provides native PiP,
 * external player handoff, bookmarks/shortcuts, and call/Bluetooth media controls.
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

    private lateinit var mediaController: MediaSessionController

    private var popupWebView: WebView? = null
    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null

    private var isTouchLocked = false
    private var isVideoPlaying = false
    private var isJsFullscreen = false
    private var manualLandscapeOverride: Boolean? = null
    private var hasRetriedMirrorOnHttpError = false
    @Volatile
    private var configuredUserAgent: String = AppConfig.USER_AGENT_SUFFIX.trim()

    private val uiHandler = Handler(Looper.getMainLooper())
    private val backgroundExecutor = Executors.newSingleThreadExecutor()
    private val hideUnlockRunnable = Runnable { unlockButton.visibility = View.GONE }
    private val restorePortraitRunnable = Runnable {
        if (!isVideoPlaying && !isJsFullscreen && customView == null) {
            manualLandscapeOverride = null
            syncOrientationAndSystemBars()
        }
    }

    private val prefs by lazy {
        getSharedPreferences(AppConfig.PREFS_NAME, Context.MODE_PRIVATE)
    }

    private inner class PlayerBridge {
        @JavascriptInterface
        fun onVideoStateChanged(playing: Boolean, fullscreen: Boolean) {
            uiHandler.post {
                if (isFinishing || isDestroyed) return@post
                handleVideoStateUpdate(playing, fullscreen)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)

        bindViews()
        applySystemBarInsets()
        setupMediaController()
        setupWebView()
        setupControls()
        setupBackNavigation()

        val shortcutUrl = extractLaunchUrl(intent)
        if (shortcutUrl != null) {
            loadUrlWithHeaders(shortcutUrl)
        } else if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState)
        } else {
            loadUrlWithHeaders(getActiveUrl())
            if (!isCustomUrl()) {
                resolveMirrorInBackground(forceReload = false)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractLaunchUrl(intent)?.let { url ->
            closePopupWindow()
            hideError()
            loadUrlWithHeaders(url)
        }
    }

    private fun extractLaunchUrl(intent: Intent?): String? {
        val raw = intent?.getStringExtra(AppConfig.EXTRA_START_URL) ?: return null
        return AppConfig.normalizeUrl(raw)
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
            if (isImmersiveStreamingActive()) {
                view.setPadding(0, 0, 0, 0)
            } else {
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            }
            insets
        }
    }

    private fun setupMediaController() {
        mediaController = MediaSessionController(
            context = this,
            onPlayRequested = { sendPlayerCommand("play") },
            onPauseRequested = { sendPlayerCommand("pause") },
            onToggleRequested = { sendPlayerCommand("toggle") },
            onSeekBackRequested = { sendPlayerCommand("seekBack") },
            onSeekForwardRequested = { sendPlayerCommand("seekForward") }
        )
    }

    private fun sendPlayerCommand(action: String) {
        uiHandler.post {
            if (!isFinishing && !isDestroyed) {
                webView.evaluateJavascript(AppConfig.buildMediaControlScript(action), null)
            }
        }
    }

    private fun setupWebView() {
        WebViewConfigurator.configure(webView)
        configuredUserAgent = webView.settings.userAgentString
        webView.addJavascriptInterface(PlayerBridge(), "AndroidPlayerBridge")

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val url = request?.url?.toString() ?: return false
                if (AppConfig.shouldOpenExternally(url)) {
                    confirmAndOpenExternalUrl(url)
                    return true
                }
                return false
            }

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                StreamTracker.captureIfStream(request, configuredUserAgent)
                return super.shouldInterceptRequest(view, request)
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                super.onPageStarted(view, url, favicon)
                StreamTracker.clear()
                handleVideoStateUpdate(playing = false, fullscreen = false)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                progressBar.visibility = View.GONE
                CookieManager.getInstance().flush()
                webView.evaluateJavascript(AppConfig.PLAYER_OBSERVER_SCRIPT, null)
                if (!url.isNullOrBlank()) {
                    BookmarkStore.saveLastVisited(prefs, view?.title.orEmpty(), url)
                }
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
                enterFullscreenCustomView(view, callback)
            }

            override fun onHideCustomView() {
                exitFullscreenVideo()
            }

            override fun onPermissionRequest(request: PermissionRequest?) {
                grantProtectedMediaIfRequested(request) { super.onPermissionRequest(it) }
            }
        }

        webView.setDownloadListener { url, _, _, _, _ ->
            confirmAndOpenExternalUrl(url)
        }
    }

    private fun handleVideoStateUpdate(playing: Boolean, fullscreen: Boolean) {
        isVideoPlaying = playing
        isJsFullscreen = fullscreen
        mediaController.onPlaybackChanged(playing)

        if (playing || fullscreen || customView != null) {
            uiHandler.removeCallbacks(restorePortraitRunnable)
            syncOrientationAndSystemBars()
        } else {
            // Debounce returning to portrait so brief pauses/buffering don't flip the screen.
            uiHandler.removeCallbacks(restorePortraitRunnable)
            uiHandler.postDelayed(restorePortraitRunnable, 450L)
        }
    }

    private fun isImmersiveStreamingActive(): Boolean {
        return customView != null || isJsFullscreen || isVideoPlaying
    }

    private fun syncOrientationAndSystemBars() {
        val wantLandscape = manualLandscapeOverride ?: isImmersiveStreamingActive()
        val targetOrientation = if (wantLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        if (requestedOrientation != targetOrientation) {
            requestedOrientation = targetOrientation
        }
        setImmersiveMode(isImmersiveStreamingActive())
    }

    private fun openPopupWindow(transport: WebView.WebViewTransport) {
        closePopupWindow()

        val child = WebView(this)
        WebViewConfigurator.configure(child)
        child.addJavascriptInterface(PlayerBridge(), "AndroidPlayerBridge")
        child.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val url = request?.url?.toString() ?: return false
                if (AppConfig.shouldOpenExternally(url)) {
                    confirmAndOpenExternalUrl(url)
                    return true
                }
                return false
            }

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                StreamTracker.captureIfStream(request, configuredUserAgent)
                return super.shouldInterceptRequest(view, request)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                CookieManager.getInstance().flush()
                child.evaluateJavascript(AppConfig.PLAYER_OBSERVER_SCRIPT, null)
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

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                enterFullscreenCustomView(view, callback)
            }

            override fun onHideCustomView() {
                exitFullscreenVideo()
            }

            override fun onPermissionRequest(request: PermissionRequest?) {
                grantProtectedMediaIfRequested(request) { super.onPermissionRequest(it) }
            }
        }
        child.setDownloadListener { url, _, _, _, _ ->
            confirmAndOpenExternalUrl(url)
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
        setupDraggableControlsButton()

        lockOverlay.setOnClickListener {
            unlockButton.visibility = View.VISIBLE
            uiHandler.removeCallbacks(hideUnlockRunnable)
            uiHandler.postDelayed(hideUnlockRunnable, 3000L)
        }

        unlockButton.setOnClickListener {
            setTouchLocked(false)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupDraggableControlsButton() {
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        controlsButton.post {
            val savedX = prefs.getFloat(AppConfig.KEY_CONTROLS_X, -1f)
            val savedY = prefs.getFloat(AppConfig.KEY_CONTROLS_Y, -1f)
            if (savedX >= 0f && savedY >= 0f && rootContainer.width > controlsButton.width) {
                controlsButton.x = savedX.coerceIn(0f, (rootContainer.width - controlsButton.width).toFloat())
                controlsButton.y = savedY.coerceIn(0f, (rootContainer.height - controlsButton.height).toFloat())
            }
        }

        var downRawX = 0f
        var downRawY = 0f
        var startX = 0f
        var startY = 0f
        var isDragging = false

        controlsButton.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = view.x
                    startY = view.y
                    isDragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!isDragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        isDragging = true
                    }
                    if (isDragging) {
                        val maxX = (rootContainer.width - view.width).coerceAtLeast(0).toFloat()
                        val maxY = (rootContainer.height - view.height).coerceAtLeast(0).toFloat()
                        view.x = (startX + dx).coerceIn(0f, maxX)
                        view.y = (startY + dy).coerceIn(0f, maxY)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (isDragging) {
                        prefs.edit()
                            .putFloat(AppConfig.KEY_CONTROLS_X, view.x)
                            .putFloat(AppConfig.KEY_CONTROLS_Y, view.y)
                            .apply()
                    } else {
                        showControlsDialog()
                    }
                    true
                }
                else -> false
            }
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
            getString(R.string.menu_pip),
            getString(R.string.menu_external_player),
            getString(R.string.menu_bookmarks),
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
                    0 -> enterVideoPictureInPicture(showToastIfUnavailable = true)
                    1 -> openInExternalPlayer()
                    2 -> showBookmarksDialog()
                    3 -> {
                        hideError()
                        webView.reload()
                    }
                    4 -> {
                        hideError()
                        loadUrlWithHeaders(getActiveUrl())
                    }
                    5 -> {
                        Toast.makeText(this, R.string.refreshing_mirror, Toast.LENGTH_SHORT).show()
                        resolveMirrorInBackground(forceReload = true)
                    }
                    6 -> setTouchLocked(true)
                    7 -> toggleOrientation()
                    8 -> showUrlDialog()
                    9 -> openExternalUrl(webView.url ?: getActiveUrl())
                }
            }
            .show()
    }

    private fun enterVideoPictureInPicture(showToastIfUnavailable: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            if (showToastIfUnavailable) {
                Toast.makeText(this, R.string.pip_not_supported, Toast.LENGTH_SHORT).show()
            }
            return
        }
        if (!isImmersiveStreamingActive() && showToastIfUnavailable) {
            Toast.makeText(this, R.string.pip_start_video_first, Toast.LENGTH_SHORT).show()
            return
        }
        val params = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
            .build()
        enterPictureInPictureMode(params)
    }

    private fun openInExternalPlayer() {
        val stream = StreamTracker.latestStream
        if (stream == null) {
            Toast.makeText(this, R.string.no_stream_detected, Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(stream.url), "video/*")
            putExtra("headers", stream.toPlayerHeadersArray())
            putExtra("title", webView.title ?: getString(R.string.app_name))
        }
        try {
            startActivity(Intent.createChooser(intent, getString(R.string.menu_external_player)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.no_external_player, Toast.LENGTH_SHORT).show()
        }
    }

    private fun showBookmarksDialog() {
        val currentUrl = webView.url ?: getActiveUrl()
        val currentTitle = webView.title?.takeIf { it.isNotBlank() } ?: currentUrl
        val lastWatched = BookmarkStore.getLastVisited(prefs)
        val saved = BookmarkStore.getBookmarks(prefs)

        val labels = mutableListOf<String>()
        val actions = mutableListOf<() -> Unit>()

        labels.add(getString(R.string.bookmark_save_current))
        actions.add {
            BookmarkStore.addOrUpdate(prefs, currentTitle, currentUrl)
            Toast.makeText(this, R.string.bookmark_saved, Toast.LENGTH_SHORT).show()
        }

        labels.add(getString(R.string.bookmark_pin_shortcut))
        actions.add {
            val ok = BookmarkStore.pinHomeShortcut(this, currentTitle, currentUrl)
            val msg = if (ok) R.string.shortcut_pinned else R.string.shortcut_not_supported
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }

        if (lastWatched != null && lastWatched.url != currentUrl) {
            labels.add(getString(R.string.bookmark_continue_prefix) + lastWatched.title)
            actions.add {
                hideError()
                loadUrlWithHeaders(lastWatched.url)
            }
        }

        for (entry in saved) {
            labels.add(entry.title)
            actions.add {
                hideError()
                loadUrlWithHeaders(entry.url)
            }
        }

        val builder = AlertDialog.Builder(this)
            .setTitle(R.string.bookmarks_title)
            .setItems(labels.toTypedArray()) { _, idx ->
                actions[idx].invoke()
            }
        if (saved.isNotEmpty()) {
            builder.setNeutralButton(R.string.bookmark_remove) { _, _ ->
                showRemoveBookmarkDialog(saved)
            }
        }
        builder.setNegativeButton(R.string.dialog_cancel, null).show()
    }

    private fun showRemoveBookmarkDialog(entries: List<BookmarkStore.BookmarkEntry>) {
        val titles = entries.map { it.title }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(R.string.bookmark_remove)
            .setItems(titles) { _, idx ->
                BookmarkStore.remove(prefs, entries[idx].url)
                Toast.makeText(this, R.string.bookmark_removed, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.dialog_cancel, null)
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
        val currentlyLandscape = manualLandscapeOverride ?: isImmersiveStreamingActive()
        manualLandscapeOverride = !currentlyLandscape
        syncOrientationAndSystemBars()
    }

    private fun enterFullscreenCustomView(
        view: View?,
        callback: WebChromeClient.CustomViewCallback?
    ) {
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
        webView.visibility = View.INVISIBLE
        controlsButton.visibility = View.GONE
        syncOrientationAndSystemBars()
    }

    private fun grantProtectedMediaIfRequested(
        request: PermissionRequest?,
        fallback: (PermissionRequest) -> Unit
    ) {
        if (request == null) return
        val protectedMedia = request.resources.filter {
            it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID
        }
        if (protectedMedia.isNotEmpty()) {
            request.grant(protectedMedia.toTypedArray())
        } else {
            fallback(request)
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
        if (!isTouchLocked && !isInPictureInPictureMode) {
            controlsButton.visibility = View.VISIBLE
        }
        if (!isVideoPlaying && !isJsFullscreen) {
            manualLandscapeOverride = null
        }
        syncOrientationAndSystemBars()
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

    private fun confirmAndOpenExternalUrl(url: String) {
        val displayTarget = if (url.length > 100) url.take(100) + "…" else url
        AlertDialog.Builder(this)
            .setTitle(R.string.external_prompt_title)
            .setMessage(displayTarget)
            .setPositiveButton(R.string.external_prompt_open) { _, _ ->
                openExternalUrl(url)
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun openExternalUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.loading_failed, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && isImmersiveStreamingActive()) {
            enterVideoPictureInPicture(showToastIfUnavailable = false)
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        if (isInPictureInPictureMode) {
            controlsButton.visibility = View.GONE
            progressBar.visibility = View.GONE
        } else {
            if (!isTouchLocked && customView == null) {
                controlsButton.visibility = View.VISIBLE
            }
            syncOrientationAndSystemBars()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    override fun onPause() {
        super.onPause()
        if (!isInPictureInPictureMode) {
            webView.onPause()
            popupWebView?.onPause()
        }
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
        popupWebView?.onResume()
    }

    override fun onDestroy() {
        uiHandler.removeCallbacksAndMessages(null)
        backgroundExecutor.shutdownNow()
        mediaController.release()
        closePopupWindow()
        rootContainer.removeView(webView)
        webView.destroy()
        super.onDestroy()
    }
}
