package local.kino

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import local.kino.input.CursorOverlayView
import local.kino.input.RemoteInput
import local.kino.player.DrivingRestriction
import local.kino.player.FullscreenController
import local.kino.state.InputMode
import local.kino.state.NavigationContext
import local.kino.state.PageKind
import local.kino.state.PlaybackSession
import local.kino.state.PlaybackState
import local.kino.state.SessionStore
import local.kino.web.NavigationPolicy
import local.kino.web.PageReport
import local.kino.web.PlayerReport
import local.kino.web.ScrollReport
import local.kino.web.SiteAdapter
import local.kino.web.ZonaWebView
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Единственная Activity KINO: каталог и плеер Zona в WebView, собственная
 * панель навигации, режимы пульта/курсора/касаний, полноэкранный слой,
 * состояния загрузки и ошибок.
 */
class MainActivity : Activity() {

    private enum class ErrorKind { NONE, OFFLINE, SITE, TLS, HTTP, PLAYER, UNKNOWN }

    private lateinit var root: FrameLayout
    private lateinit var column: LinearLayout
    private lateinit var topBar: LinearLayout
    private lateinit var contentFrame: FrameLayout
    private lateinit var bottomBar: LinearLayout
    private lateinit var fullscreenContainer: FrameLayout
    private lateinit var cursorOverlay: CursorOverlayView
    private lateinit var loadingOverlay: LinearLayout
    private lateinit var errorOverlay: LinearLayout
    private lateinit var errorMessageView: TextView
    private lateinit var retryButton: TextView
    private lateinit var errorHomeButton: TextView
    private lateinit var emptySearchBanner: LinearLayout
    private lateinit var emptySearchText: TextView
    private lateinit var emptySearchDismiss: TextView
    private lateinit var restrictionBanner: TextView
    private lateinit var homeButton: TextView
    private lateinit var backButton: TextView
    private lateinit var modeButton: TextView
    private lateinit var seekBackButton: TextView
    private lateinit var playPauseButton: TextView
    private lateinit var seekForwardButton: TextView
    private lateinit var fullscreenButton: TextView
    private lateinit var zonaWebView: ZonaWebView
    private lateinit var fullscreenController: FullscreenController
    private lateinit var remoteInput: RemoteInput
    private lateinit var sessionStore: SessionStore
    private lateinit var drivingRestriction: DrivingRestriction

    private val mainHandler = Handler(Looper.getMainLooper())
    private val debug: Boolean by lazy {
        (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    }

    private var filterEnabled = true
    private var experimentalAdRules = false
    private var initialValidationPage: String? = null
    private var simulateDriving = false

    private val navigationContexts = LinkedHashMap<String, NavigationContext>()
    private val lastResumeSaved = HashMap<String, Double>()
    private val appClickableViews = ArrayList<View>()

    private var playbackSession = PlaybackSession()
    private var pageReport = PageReport()
    private var currentPageKey: String? = null
    private var lastAttemptedUrl: String? = null
    private var pendingResumeUrl: String? = null
    private var pendingResumeSeconds: Double? = null
    private var lastContextPersist = 0L

    private var errorVisible = false
    private var errorKind = ErrorKind.NONE
    private var imeVisible = false
    private var imeCompactChrome = false
    private var legacyStableBottom = 0
    private var playerBarVisible = false
    private var emptyBannerDismissed = false
    private var drivingRestricted = false
    private var resumedFlag = false
    private var destroyed = false
    private var loading = false

    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            window.statusBarColor = Color.TRANSPARENT
            window.navigationBarColor = Color.TRANSPARENT
            window.isNavigationBarContrastEnforced = false
        }
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        sessionStore = SessionStore(this)
        parseDebugIntent(intent)
        buildUi()
        setupNavigationIdsAndFocus()
        setupInsets()
        registerNetworkCallback()

        drivingRestriction = DrivingRestriction(this) { restricted ->
            mainHandler.post { onDrivingRestrictionChanged(restricted) }
        }
        drivingRestriction.start()
        if (simulateDriving) {
            mainHandler.post { onDrivingRestrictionChanged(true) }
        }

        remoteInput.initialize(sessionStore.loadMode(), defaultInputMode())
        updateModeButton(remoteInput.mode)
        if (debug && initialValidationPage != null) {
            zonaWebView.loadValidationPage(initialValidationPage!!)
        } else {
            zonaWebView.loadHome()
        }
        updateChromeVisibility()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (debug && (intent.hasExtra("validation_page") || intent.hasExtra("disable_filter") ||
                intent.hasExtra("simulate_driving") || intent.hasExtra("enable_ad_network_rule"))
        ) {
            setIntent(intent)
            recreate()
        }
    }

    private fun parseDebugIntent(intent: Intent?) {
        filterEnabled = true
        experimentalAdRules = false
        initialValidationPage = null
        simulateDriving = false
        if (!debug || intent == null) return
        if (intent.getBooleanExtra("disable_filter", false)) filterEnabled = false
        if (intent.getBooleanExtra("simulate_driving", false)) simulateDriving = true
        if (intent.getBooleanExtra("enable_ad_network_rule", false)) experimentalAdRules = true
        val page = intent.getStringExtra("validation_page")
        if (!page.isNullOrBlank()) initialValidationPage = page
    }

    // ---------- Построение интерфейса ----------

    private fun buildUi() {
        root = FrameLayout(this).apply {
            setBackgroundColor(getColor(R.color.kino_background))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_bar)
            setPadding(dp(4), 0, dp(4), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(48)
            )
        }
        homeButton = makeBarButton(R.string.action_home)
        backButton = makeBarButton(R.string.action_back)
        modeButton = makeBarButton(R.string.mode_focus)
        modeButton.contentDescription = getString(R.string.mode_toggle_description)
        topBar.addView(homeButton)
        topBar.addView(backButton)
        topBar.addView(modeButton)
        appClickableViews.add(homeButton)
        appClickableViews.add(backButton)
        appClickableViews.add(modeButton)

        contentFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.bg_bar)
            setPadding(dp(4), 0, dp(4), 0)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(48)
            )
        }
        seekBackButton = makeBarButton(R.string.player_seek_back)
        playPauseButton = makeBarButton(R.string.player_play)
        seekForwardButton = makeBarButton(R.string.player_seek_forward)
        fullscreenButton = makeBarButton(R.string.player_fullscreen)
        bottomBar.addView(seekBackButton)
        bottomBar.addView(playPauseButton)
        bottomBar.addView(seekForwardButton)
        bottomBar.addView(fullscreenButton)
        bottomBar.contentDescription = getString(R.string.player_bar_description)
        appClickableViews.add(seekBackButton)
        appClickableViews.add(playPauseButton)
        appClickableViews.add(seekForwardButton)
        appClickableViews.add(fullscreenButton)

        column.addView(topBar)
        column.addView(contentFrame)
        column.addView(bottomBar)

        cursorOverlay = CursorOverlayView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            visibility = View.GONE
        }
        fullscreenContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        // WebView — первый слой области контента.
        val webCallbacks = object : ZonaWebView.Callbacks {
            override fun onPageStarted(url: String) = this@MainActivity.onPageStarted(url)
            override fun onScriptsReady(url: String) = this@MainActivity.onScriptsReady(url)
            override fun onMainFrameError(message: String) = this@MainActivity.onMainFrameError(message)
            override fun onHttpError(code: Int) = this@MainActivity.onHttpError(code)
            override fun onTlsError() = this@MainActivity.onTlsError()
            override fun onBlockedNavigation(host: String) {
                // Внешние переходы подавляются без навигации; хост не логируется в release.
            }
            override fun onProgress(progress: Int) {
                // Индикатор загрузки управляется жизненным циклом страницы.
            }
            override fun onPageReport(report: PageReport) = this@MainActivity.onPageReport(report)
            override fun onPlayerReport(report: PlayerReport) = this@MainActivity.onPlayerReport(report)
            override fun onScrollReport(report: ScrollReport) = this@MainActivity.onScrollReport(report)
            override fun onNavigationChanged(canGoBack: Boolean) {
                // Кнопка Back всегда доступна; навигация проверяется политикой.
            }
            override fun onPlayBlocked(reason: String) = fallbackTapPlayerCenter()
            override fun onShowCustomView(view: View, callback: WebChromeClient.CustomViewCallback) {
                fullscreenController.showCustomView(view, callback)
            }
            override fun onHideCustomView() {
                fullscreenController.hideCustomView()
            }
        }
        zonaWebView = ZonaWebView(this, null, webCallbacks, debug, filterEnabled, experimentalAdRules)
        zonaWebView.webView.id = View.generateViewId()
        contentFrame.addView(
            zonaWebView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        buildOverlays()

        root.addView(column)
        root.addView(cursorOverlay)
        root.addView(fullscreenContainer)
        setContentView(root)

        fullscreenController = FullscreenController(this, fullscreenContainer, zonaWebView.webView) {
            onFullscreenChanged()
        }
        remoteInput = RemoteInput(this, zonaWebView.webView, cursorOverlay, remoteCallbacks)

        homeButton.setOnClickListener { goHome() }
        backButton.setOnClickListener { handleBack() }
        modeButton.setOnClickListener { remoteInput.toggleMode() }
        seekBackButton.setOnClickListener { seekBy(-10.0) }
        seekForwardButton.setOnClickListener { seekBy(10.0) }
        playPauseButton.setOnClickListener { onPlayPauseClicked() }
        fullscreenButton.setOnClickListener {
            if (fullscreenController.isAppFullscreen()) fullscreenController.exitAppFullscreen()
            else fullscreenController.enterAppFullscreen()
        }
    }

    private fun buildOverlays() {
        loadingOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(getColor(R.color.kino_background))
            isClickable = true
            visibility = View.GONE
        }
        val progress = ProgressBar(this).apply { isIndeterminate = true }
        loadingOverlay.addView(progress, LinearLayout.LayoutParams(dp(48), dp(48)))
        val loadingText = TextView(this).apply {
            text = getString(R.string.state_loading)
            setTextColor(getColor(R.color.kino_muted))
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, 0)
        }
        loadingOverlay.addView(loadingText)
        contentFrame.addView(
            loadingOverlay,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        errorOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(getColor(R.color.kino_background))
            setPadding(dp(24), dp(16), dp(24), dp(16))
            isClickable = true
            visibility = View.GONE
        }
        errorMessageView = TextView(this).apply {
            setTextColor(getColor(R.color.kino_text))
            textSize = 18f
            gravity = Gravity.CENTER
            maxLines = 3
        }
        errorOverlay.addView(
            errorMessageView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        val errorButtons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, 0)
        }
        retryButton = makeBarButton(R.string.action_retry).apply {
            isFocusableInTouchMode = true
            setOnClickListener { retryCurrent() }
        }
        errorHomeButton = makeBarButton(R.string.action_home).apply {
            isFocusableInTouchMode = true
            setOnClickListener { goHome() }
        }
        errorButtons.addView(retryButton)
        errorButtons.addView(errorHomeButton)
        errorOverlay.addView(errorButtons)
        appClickableViews.add(retryButton)
        appClickableViews.add(errorHomeButton)
        contentFrame.addView(
            errorOverlay,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        emptySearchBanner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = getDrawable(R.drawable.bg_overlay_panel)
            setPadding(dp(12), 0, dp(4), 0)
            isClickable = true
            visibility = View.GONE
        }
        emptySearchText = TextView(this).apply {
            text = getString(R.string.empty_search)
            setTextColor(getColor(R.color.kino_text))
            textSize = 14f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        emptySearchBanner.addView(
            emptySearchText,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        emptySearchDismiss = makeBarButton(R.string.action_dismiss).apply {
            setOnClickListener {
                emptyBannerDismissed = true
                emptySearchBanner.visibility = View.GONE
            }
        }
        emptySearchBanner.addView(emptySearchDismiss)
        appClickableViews.add(emptySearchDismiss)
        val bannerParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            setMargins(dp(6), dp(6), dp(6), 0)
        }
        // Баннер пустого поиска занимает отдельную строку и не перекрывает диалог.
        column.addView(emptySearchBanner, 1, bannerParams)

        restrictionBanner = TextView(this).apply {
            text = getString(R.string.driving_restricted)
            setTextColor(Color.WHITE)
            textSize = 14f
            gravity = Gravity.CENTER
            setBackgroundColor(getColor(R.color.kino_accent))
            setPadding(dp(12), dp(8), dp(12), dp(8))
            visibility = View.GONE
        }
        contentFrame.addView(
            restrictionBanner,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        )
    }

    private fun setupNavigationIdsAndFocus() {
        val webId = zonaWebView.webView.id
        listOf(homeButton, backButton, modeButton).forEach { it.nextFocusDownId = webId }
        listOf(seekBackButton, playPauseButton, seekForwardButton, fullscreenButton).forEach {
            it.nextFocusUpId = webId
        }
        retryButton.nextFocusRightId = errorHomeButton.id
        errorHomeButton.nextFocusLeftId = retryButton.id
        zonaWebView.webView.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus && ::remoteInput.isInitialized && remoteInput.mode == InputMode.FOCUS && !errorVisible) {
                zonaWebView.evaluate(SiteAdapter.ensureFocusJs(), null)
            }
        }
    }

    private fun makeBarButton(textRes: Int): TextView {
        return TextView(this, null, 0, R.style.KinoBarButton).apply {
            text = getString(textRes)
            id = View.generateViewId()
            setTextColor(resources.getColorStateList(R.color.bar_button_text, theme))
            background = resources.getDrawable(R.drawable.bg_bar_button, theme)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            includeFontPadding = false
            setPadding(dp(12), 0, dp(12), 0)
            minHeight = dp(48)
            minWidth = dp(48)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(48)
            ).apply {
                marginEnd = dp(4)
            }
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    private fun defaultInputMode(): InputMode {
        val pm = packageManager
        val television = pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_TELEVISION) ||
            pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)
        val touch = pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_TOUCHSCREEN)
        return if (television || !touch) InputMode.FOCUS else InputMode.TOUCH
    }

    private val remoteCallbacks = object : RemoteInput.Callbacks {
        override fun onModeChanged(mode: InputMode) {
            updateModeButton(mode)
        }

        override fun isImeVisible(): Boolean = imeVisible

        override fun isNativeFocusLayerActive(): Boolean = errorVisible

        override fun focusToolbarModeButton(): Boolean {
            if (topBar.visibility != View.VISIBLE) return false
            modeButton.requestFocus()
            return true
        }

        override fun focusBottomBar(): Boolean {
            if (bottomBar.visibility != View.VISIBLE) return false
            val target = when {
                playPauseButton.isEnabled -> playPauseButton
                seekBackButton.isEnabled -> seekBackButton
                seekForwardButton.isEnabled -> seekForwardButton
                else -> fullscreenButton
            }
            return target.requestFocus()
        }

        override fun onCursorTapAt(x: Float, y: Float): Boolean = handleCursorTap(x, y)

        override fun onPlayRestricted() {
            showRestrictedToast()
        }

        override fun saveMode(mode: InputMode) {
            sessionStore.saveMode(mode)
        }
    }

    private fun updateModeButton(mode: InputMode) {
        val res = when (mode) {
            InputMode.FOCUS -> R.string.mode_focus
            InputMode.CURSOR -> R.string.mode_cursor
            InputMode.TOUCH -> R.string.mode_touch
        }
        modeButton.text = getString(res)
        modeButton.contentDescription = getString(R.string.mode_toggle_description)
    }

    // ---------- Системные отступы и клавиатура ----------

    private fun setupInsets() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            root.setOnApplyWindowInsetsListener { v, insets ->
                val fullscreen = ::fullscreenController.isInitialized && fullscreenController.isFullscreen()
                val ime = insets.getInsets(WindowInsets.Type.ime())
                val imeShown = insets.isVisible(WindowInsets.Type.ime())
                imeVisible = imeShown
                var availableHeight: Int
                if (fullscreen) {
                    v.setPadding(0, 0, 0, ime.bottom)
                    availableHeight = v.height - ime.bottom
                } else {
                    val bars = insets.getInsets(
                        WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                    )
                    val bottom = maxOf(bars.bottom, ime.bottom)
                    v.setPadding(bars.left, bars.top, bars.right, bottom)
                    availableHeight = v.height - bars.top - bottom
                }
                // На очень низком окне (телефон в ландшафте с большой клавиатурой)
                // прячем верхнюю панель, чтобы полю ввода и диалогу хватало места.
                val compact = imeShown && !fullscreen &&
                    availableHeight < (COMPACT_IME_HEIGHT_DP * resources.displayMetrics.density)
                val compactChanged = compact != imeCompactChrome
                imeCompactChrome = compact
                if (compactChanged && ::topBar.isInitialized) updateChromeVisibility()
                if (::remoteInput.isInitialized) remoteInput.onContainerResized()
                WindowInsets.CONSUMED
            }
        } else {
            @Suppress("DEPRECATION")
            root.setOnApplyWindowInsetsListener { _, insets ->
                @Suppress("DEPRECATION")
                legacyStableBottom = insets.stableInsetBottom
                root.post { updateLegacyWindowState() }
                insets
            }
            root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                    root.post { updateLegacyWindowState() }
                }
            }
        }
        root.requestApplyInsets()
    }

    /**
     * API 28–29: окно сжимается клавиатурой через adjustResize, а inset клавиатуры
     * может не приходить. Определяем клавиатуру по нижней области экрана вне окна
     * и на низком экране прячем шапку, чтобы полю ввода хватало места.
     */
    private fun updateLegacyWindowState() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) return
        if (!::root.isInitialized || !::topBar.isInitialized) return
        val dm = resources.displayMetrics
        val loc = IntArray(2)
        root.getLocationOnScreen(loc)
        val gap = dm.heightPixels - (loc[1] + root.height) - legacyStableBottom
        val ime = gap > (60f * dm.density).toInt()
        val fullscreen = ::fullscreenController.isInitialized && fullscreenController.isFullscreen()
        val availableDp = root.height / dm.density
        val compact = ime && !fullscreen && availableDp < COMPACT_IME_HEIGHT_DP
        var changed = false
        if (ime != imeVisible) {
            imeVisible = ime
            changed = true
        }
        if (compact != imeCompactChrome) {
            imeCompactChrome = compact
            changed = true
        }
        if (changed && ::remoteInput.isInitialized) {
            updateChromeVisibility()
            remoteInput.onContainerResized()
        }
    }

    // ---------- Сетевые состояния ----------

    private fun registerNetworkCallback() {
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onLost(network: Network) {
                    mainHandler.post { onNetworkLost() }
                }
            }
            cm.registerDefaultNetworkCallback(cb)
            networkCallback = cb
        } catch (_: Exception) {
            // ignore
        }
    }

    private fun onNetworkLost() {
        if (destroyed || errorVisible) return
        val url = zonaWebView.currentUrl() ?: return
        if (url.startsWith(NavigationPolicy.VALIDATION_PREFIX)) return
        lastAttemptedUrl = url
        val key = NavigationPolicy.pageKey(url)
        if (key != null) {
            pendingResumeUrl = key
            pendingResumeSeconds = playbackSession.resumeSeconds ?: sessionStore.loadResume(key)
        }
        zonaWebView.evaluate(SiteAdapter.pauseForBackgroundJs(), null)
        showError(getString(R.string.error_offline), ErrorKind.OFFLINE)
    }

    // ---------- Колбэки WebView ----------

    private fun onPageStarted(url: String) {
        if (destroyed) return
        lastAttemptedUrl = url
        val key = NavigationPolicy.pageKey(url)
        currentPageKey = key
        if (pendingResumeUrl != null && pendingResumeUrl != key) {
            pendingResumeUrl = null
            pendingResumeSeconds = null
        }
        hideError()
        emptyBannerDismissed = false
        emptySearchBanner.visibility = View.GONE
        pageReport = PageReport()
        playbackSession = PlaybackSession()
        lastResumeSaved.clear()
        loading = true
        loadingOverlay.visibility = View.VISIBLE
        remoteInput.cancelKeys()
        updatePlayerBar()
    }

    private fun onScriptsReady(url: String) {
        if (destroyed) return
        loading = false
        loadingOverlay.visibility = View.GONE
        remoteInput.onScriptsReady()
        zonaWebView.evaluate(SiteAdapter.setDrivingRestrictedJs(drivingRestricted), null)
        val key = NavigationPolicy.pageKey(url)
        val ctx = key?.let { navigationContexts[it] }
        if (ctx != null && (ctx.scroll > 0 || !ctx.focusAnchor.isNullOrBlank())) {
            zonaWebView.evaluate(SiteAdapter.restoreContextJs(ctx.scroll, ctx.focusAnchor), null)
        }
        if (pendingResumeUrl != null && pendingResumeUrl == key) {
            val seconds = pendingResumeSeconds
            if (seconds != null && seconds > 5.0) {
                zonaWebView.evaluate(SiteAdapter.applyResumeJs(seconds), null)
            }
            pendingResumeUrl = null
            pendingResumeSeconds = null
        }
    }

    private fun onMainFrameError(message: String) {
        if (destroyed) return
        val kind = if (message == getString(R.string.error_offline)) ErrorKind.OFFLINE
        else if (message == getString(R.string.error_tls)) ErrorKind.TLS
        else ErrorKind.SITE
        showError(message, kind)
    }

    private fun onHttpError(code: Int) {
        showError(getString(R.string.error_http, code), ErrorKind.HTTP)
    }

    private fun onTlsError() {
        showError(getString(R.string.error_tls), ErrorKind.TLS)
    }

    private fun onPageReport(report: PageReport) {
        if (destroyed) return
        pageReport = report
        if (report.emptySearch) {
            if (!emptyBannerDismissed) emptySearchBanner.visibility = View.VISIBLE
        } else {
            emptyBannerDismissed = false
            emptySearchBanner.visibility = View.GONE
        }
    }

    private fun onPlayerReport(report: PlayerReport) {
        if (destroyed) return
        val previous = playbackSession
        val pageKey = NavigationPolicy.pageKey(zonaWebView.currentUrl() ?: "") ?: currentPageKey
        if (pageKey != null) currentPageKey = pageKey
        val resumePos = report.positionSeconds?.takeIf {
            report.state == PlaybackState.PLAYING || report.state == PlaybackState.PAUSED
        }
        playbackSession = PlaybackSession(
            state = report.state,
            resumeSeconds = previous.resumeSeconds,
            canSeek = report.canSeek,
            controllable = report.controllable,
            durationSeconds = report.durationSeconds
        ).withResume(resumePos ?: previous.resumeSeconds)

        if (resumePos != null && report.canSeek && resumePos > 5.0 && pageKey != null) {
            val last = lastResumeSaved[pageKey]
            if (last == null || abs(last - resumePos) >= 5.0) {
                lastResumeSaved[pageKey] = resumePos
                sessionStore.saveResume(pageKey, resumePos)
            }
        }

        if (report.state == PlaybackState.UNAVAILABLE) {
            if (pageKey != null) {
                pendingResumeUrl = pageKey
                pendingResumeSeconds = report.positionSeconds ?: sessionStore.loadResume(pageKey)
                    ?: previous.resumeSeconds
            }
            if (!(errorVisible && errorKind == ErrorKind.PLAYER)) {
                showError(getString(R.string.error_player_unavailable), ErrorKind.PLAYER)
            }
        } else if (errorVisible && errorKind == ErrorKind.PLAYER && report.state != PlaybackState.IDLE) {
            hideError()
        }
        updatePlayerBar()
    }

    private fun onScrollReport(report: ScrollReport) {
        if (destroyed) return
        val key = NavigationPolicy.pageKey(report.url) ?: return
        currentPageKey = key
        val ctx = NavigationContext(report.url, report.scroll, report.anchor).sanitized()
        navigationContexts[key] = ctx
        while (navigationContexts.size > MAX_NAV_CONTEXTS) {
            val oldest = navigationContexts.keys.firstOrNull() ?: break
            navigationContexts.remove(oldest)
        }
        val now = SystemClock.uptimeMillis()
        if (now - lastContextPersist >= 1000L) {
            lastContextPersist = now
            sessionStore.saveNavigation(ctx)
        }
    }

    private fun onFullscreenChanged() {
        updateChromeVisibility()
        root.requestApplyInsets()
        remoteInput.onContainerResized()
        if (!fullscreenController.hasCustomView() && remoteInput.mode == InputMode.FOCUS && !errorVisible) {
            zonaWebView.webView.requestFocus()
            zonaWebView.evaluate(SiteAdapter.ensureFocusJs(), null)
        }
    }

    private fun updateChromeVisibility() {
        val fullscreen = ::fullscreenController.isInitialized && fullscreenController.isFullscreen()
        val topWanted = if (fullscreen || imeCompactChrome) View.GONE else View.VISIBLE
        if (topBar.visibility != topWanted) topBar.visibility = topWanted
        val bottomWanted = if (!fullscreen && playerBarVisible) View.VISIBLE else View.GONE
        if (bottomBar.visibility != bottomWanted) bottomBar.visibility = bottomWanted
    }

    private fun updatePlayerBar() {
        val state = playbackSession.state
        val active = state == PlaybackState.LOADING || state == PlaybackState.PLAYING ||
            state == PlaybackState.PAUSED
        playerBarVisible = active && !errorVisible
        updateChromeVisibility()
        // Не переписываем тексты и состояния кнопок без изменения: ежесекундные
        // отчёты плеера о позиции не должны дёргать разметку панели.
        val wantedText = getString(
            if (state == PlaybackState.PLAYING || state == PlaybackState.LOADING) R.string.player_pause
            else R.string.player_play
        )
        if (playPauseButton.text.toString() != wantedText) playPauseButton.text = wantedText
        val playEnabled = active && playbackSession.controllable && !drivingRestricted
        if (playPauseButton.isEnabled != playEnabled) playPauseButton.isEnabled = playEnabled
        val seekEnabled = active && playbackSession.canSeek && !drivingRestricted
        if (seekBackButton.isEnabled != seekEnabled) seekBackButton.isEnabled = seekEnabled
        if (seekForwardButton.isEnabled != seekEnabled) seekForwardButton.isEnabled = seekEnabled
        if (fullscreenButton.isEnabled != active) fullscreenButton.isEnabled = active
    }

    private fun showError(message: String, kind: ErrorKind) {
        if (destroyed) return
        errorVisible = true
        errorKind = kind
        errorMessageView.text = message
        errorOverlay.visibility = View.VISIBLE
        loading = false
        loadingOverlay.visibility = View.GONE
        emptySearchBanner.visibility = View.GONE
        if (fullscreenController.isFullscreen()) fullscreenController.exit()
        playerBarVisible = false
        updateChromeVisibility()
        retryButton.post { retryButton.requestFocus() }
    }

    private fun hideError() {
        if (!errorVisible) return
        errorVisible = false
        errorKind = ErrorKind.NONE
        errorOverlay.visibility = View.GONE
        updatePlayerBar()
        if (::remoteInput.isInitialized && remoteInput.mode == InputMode.FOCUS &&
            !fullscreenController.hasCustomView()
        ) {
            zonaWebView.webView.requestFocus()
            zonaWebView.evaluate(SiteAdapter.ensureFocusJs(), null)
        }
    }

    private fun retryCurrent() {
        val target = lastAttemptedUrl?.takeIf { NavigationPolicy.isAllowedNavigation(it, debug) }
            ?: zonaWebView.currentUrl()
        if (errorKind == ErrorKind.PLAYER && target != null) {
            val key = NavigationPolicy.pageKey(target)
            pendingResumeUrl = key
            pendingResumeSeconds = playbackSession.resumeSeconds
                ?: key?.let { sessionStore.loadResume(it) }
        }
        hideError()
        loading = true
        loadingOverlay.visibility = View.VISIBLE
        zonaWebView.retry(target)
        updatePlayerBar()
    }

    // ---------- Действия интерфейса ----------

    private fun goHome() {
        pendingResumeUrl = null
        pendingResumeSeconds = null
        hideError()
        emptyBannerDismissed = false
        emptySearchBanner.visibility = View.GONE
        zonaWebView.loadHome()
    }

    private fun handleBack() {
        if (fullscreenController.exit()) return
        if (errorVisible) {
            navigateBackFallback()
            return
        }
        zonaWebView.evaluate(SiteAdapter.closeTopLayerJs()) { raw ->
            if (raw != "true") navigateBackFallback()
        }
    }

    private fun navigateBackFallback() {
        if (zonaWebView.goBack()) {
            mainHandler.postDelayed({ restoreContextForCurrentUrl() }, 450L)
            return
        }
        val current = zonaWebView.currentUrl()
        if (debug && !errorVisible && current != null &&
            current.startsWith(NavigationPolicy.VALIDATION_PREFIX)
        ) {
            zonaWebView.evaluate(SiteAdapter.historyBackJs()) { raw ->
                if (raw == "true") {
                    mainHandler.postDelayed({ restoreContextForCurrentUrl() }, 600L)
                } else {
                    goHome()
                }
            }
            return
        }
        val url = current
        val key = NavigationPolicy.pageKey(url)
        val homeKey = NavigationPolicy.pageKey(NavigationPolicy.HOME_URL)
        if (url != null && key != homeKey) {
            goHome()
        } else if (errorVisible) {
            goHome()
        } else {
            finish()
        }
    }

    private fun restoreContextForCurrentUrl() {
        if (destroyed) return
        val url = zonaWebView.currentUrl() ?: return
        val key = NavigationPolicy.pageKey(url) ?: return
        val ctx = navigationContexts[key] ?: return
        if (ctx.scroll > 0 || !ctx.focusAnchor.isNullOrBlank()) {
            zonaWebView.evaluate(SiteAdapter.restoreContextJs(ctx.scroll, ctx.focusAnchor), null)
        }
    }

    private fun onPlayPauseClicked() {
        if (drivingRestricted) {
            showRestrictedToast()
            return
        }
        val state = playbackSession.state
        if (state == PlaybackState.PLAYING || state == PlaybackState.LOADING) {
            zonaWebView.evaluate(SiteAdapter.pauseJs(), null)
        } else {
            zonaWebView.evaluate(SiteAdapter.playJs()) { raw ->
                val res = SiteAdapter.unquote(raw)
                if (res == "blocked" || res == "no") {
                    fallbackTapPlayerCenter()
                } else if (res == "restricted") {
                    showRestrictedToast()
                }
            }
        }
    }

    private fun seekBy(seconds: Double) {
        if (drivingRestricted) {
            showRestrictedToast()
            return
        }
        zonaWebView.evaluate(SiteAdapter.seekByJs(seconds), null)
    }

    private fun fallbackTapPlayerCenter() {
        if (destroyed || errorVisible || fullscreenController.hasCustomView() || drivingRestricted) return
        zonaWebView.evaluate(
            "(function(){try{return (window.__kino&&window.__kino.getPlayerCenter)?window.__kino.getPlayerCenter():'';}catch(e){return '';}})()"
        ) { raw ->
            val value = SiteAdapter.unquote(raw) ?: return@evaluate
            val parts = value.split(',')
            if (parts.size == 2) {
                val x = parts[0].toFloatOrNull()
                val y = parts[1].toFloatOrNull()
                if (x != null && y != null) remoteInput.tapWebViewAt(x, y)
            }
        }
    }

    private fun handleCursorTap(x: Float, y: Float): Boolean {
        val oLoc = IntArray(2)
        val vLoc = IntArray(2)
        cursorOverlay.getLocationInWindow(oLoc)
        for (i in appClickableViews.indices.reversed()) {
            val v = appClickableViews[i]
            if (!v.isShown || !v.isEnabled) continue
            v.getLocationInWindow(vLoc)
            val left = vLoc[0] - oLoc[0]
            val top = vLoc[1] - oLoc[1]
            if (x >= left && x <= left + v.width && y >= top && y <= top + v.height) {
                v.performClick()
                return true
            }
        }
        if (errorVisible) return true
        if (loading) return true
        if (restrictionBanner.isShown) {
            restrictionBanner.getLocationInWindow(vLoc)
            val top = vLoc[1] - oLoc[1]
            if (y >= top && y <= top + restrictionBanner.height) return true
        }
        if (emptySearchBanner.isShown) {
            emptySearchBanner.getLocationInWindow(vLoc)
            val left = vLoc[0] - oLoc[0]
            val top = vLoc[1] - oLoc[1]
            if (x >= left && x <= left + emptySearchBanner.width &&
                y >= top && y <= top + emptySearchBanner.height
            ) {
                return true
            }
        }
        if (!zonaWebView.isShown || zonaWebView.webView.width <= 0 || zonaWebView.webView.height <= 0) {
            return false
        }
        zonaWebView.webView.getLocationInWindow(vLoc)
        val webLeft = vLoc[0] - oLoc[0]
        val webTop = vLoc[1] - oLoc[1]
        if (x >= webLeft && x <= webLeft + zonaWebView.webView.width &&
            y >= webTop && y <= webTop + zonaWebView.webView.height
        ) {
            remoteInput.tapWebViewAt(x - webLeft, y - webTop)
            return true
        }
        return false
    }

    // ---------- Автомобильное ограничение ----------

    private fun onDrivingRestrictionChanged(restricted: Boolean) {
        drivingRestricted = restricted
        restrictionBanner.visibility = if (restricted) View.VISIBLE else View.GONE
        zonaWebView.evaluate(SiteAdapter.setDrivingRestrictedJs(restricted), null)
        if (restricted) {
            if (playbackSession.state == PlaybackState.PLAYING || playbackSession.state == PlaybackState.LOADING) {
                playbackSession = playbackSession.copy(state = PlaybackState.PAUSED)
            }
        }
        updatePlayerBar()
        if (restricted) showRestrictedToast()
    }

    private fun showRestrictedToast() {
        Toast.makeText(this, R.string.driving_restricted, Toast.LENGTH_SHORT).show()
    }

    // ---------- Ввод и жизненный цикл ----------

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (destroyed) return super.dispatchKeyEvent(event)
        val key = event.keyCode
        if (key == KeyEvent.KEYCODE_BACK || key == KeyEvent.KEYCODE_ESCAPE) {
            if (imeVisible) return super.dispatchKeyEvent(event)
            if (event.action == KeyEvent.ACTION_UP) handleBack()
            return true
        }
        if (fullscreenController.hasCustomView()) return super.dispatchKeyEvent(event)
        if (remoteInput.handleKeyEvent(event)) return true
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            when (key) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                    if (playerBarVisible) {
                        onPlayPauseClicked()
                        return true
                    }
                }
                KeyEvent.KEYCODE_MEDIA_PLAY -> {
                    if (playerBarVisible && !drivingRestricted) {
                        zonaWebView.evaluate(SiteAdapter.playJs(), null)
                        return true
                    }
                }
                KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                    if (playerBarVisible) {
                        zonaWebView.evaluate(SiteAdapter.pauseJs(), null)
                        return true
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (imeVisible) {
            @Suppress("DEPRECATION")
            super.onBackPressed()
            return
        }
        handleBack()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (::fullscreenController.isInitialized) fullscreenController.onWindowFocusChanged(hasFocus)
        if (!hasFocus && ::remoteInput.isInitialized) remoteInput.cancelKeys()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        root.requestApplyInsets()
        if (::remoteInput.isInitialized) remoteInput.onContainerResized()
    }

    override fun onResume() {
        super.onResume()
        resumedFlag = true
        if (::zonaWebView.isInitialized) {
            zonaWebView.webView.onResume()
        }
    }

    override fun onPause() {
        super.onPause()
        resumedFlag = false
        if (::remoteInput.isInitialized) remoteInput.cancelKeys()
        if (::zonaWebView.isInitialized) {
            zonaWebView.evaluate(SiteAdapter.pauseForBackgroundJs(), null)
            mainHandler.postDelayed({
                if (!resumedFlag && !destroyed) {
                    try {
                        zonaWebView.webView.onPause()
                    } catch (_: Exception) {
                        // ignore
                    }
                }
            }, 100L)
        }
    }

    override fun onDestroy() {
        destroyed = true
        mainHandler.removeCallbacksAndMessages(null)
        try {
            networkCallback?.let {
                val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                cm.unregisterNetworkCallback(it)
            }
        } catch (_: Exception) {
            // ignore
        }
        if (::drivingRestriction.isInitialized) drivingRestriction.stop()
        if (::remoteInput.isInitialized) remoteInput.release()
        if (::fullscreenController.isInitialized) fullscreenController.release()
        if (::zonaWebView.isInitialized) zonaWebView.destroyWebView()
        super.onDestroy()
    }

    companion object {
        private const val MAX_NAV_CONTEXTS = 20
        private const val COMPACT_IME_HEIGHT_DP = 200f
    }
}
