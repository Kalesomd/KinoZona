package local.kino.input

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.webkit.WebView
import local.kino.R
import local.kino.state.InputMode
import local.kino.web.SiteAdapter

/** Видимый указатель с контрастной обводкой на светлом и тёмном фоне. */
class CursorOverlayView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val dotRadius = resources.getDimension(R.dimen.cursor_radius)
    private val ringRadius = dotRadius + 2.5f * density
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.BLACK
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#E53935")
    }

    var cursorX: Float = 0f
        private set
    var cursorY: Float = 0f
        private set

    init {
        setWillNotDraw(false)
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        elevation = 100f
    }

    fun setCursorPosition(x: Float, y: Float) {
        if (x == cursorX && y == cursorY) return
        cursorX = x
        cursorY = y
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawCircle(cursorX, cursorY, ringRadius, borderPaint)
        canvas.drawCircle(cursorX, cursorY, dotRadius, fillPaint)
        canvas.drawCircle(cursorX, cursorY, dotRadius * 0.36f, dotPaint)
    }
}

/**
 * Управление пультом: фокус по DOM, экранный курсор с плавным ускорением,
 * прокрутка у края, одно действие OK и переключение режимов.
 */
class RemoteInput(
    private val activity: Activity,
    private val webView: WebView,
    private val overlay: CursorOverlayView,
    private val callbacks: Callbacks
) {
    interface Callbacks {
        fun onModeChanged(mode: InputMode)
        fun isImeVisible(): Boolean
        fun isNativeFocusLayerActive(): Boolean
        fun focusToolbarModeButton(): Boolean
        fun focusBottomBar(): Boolean
        fun onCursorTapAt(x: Float, y: Float): Boolean
        fun onPlayRestricted()
        fun saveMode(mode: InputMode)
    }

    var mode: InputMode = InputMode.FOCUS
        private set

    private val handler = Handler(Looper.getMainLooper())
    private val pressedKeys = LinkedHashSet<Int>()
    private var activeDirKey: Int? = null
    private var dirDownTime = 0L
    private var lastTickTime = 0L
    private var tickerRunning = false
    private var cursorReady = false
    private var cursorX = 0f
    private var cursorY = 0f
    private var scrollAccumX = 0f
    private var scrollAccumY = 0f
    private var lastScrollEval = 0L

    private val ticker = object : Runnable {
        override fun run() {
            tickerRunning = false
            if (mode != InputMode.CURSOR) return
            val key = activeDirKey ?: return
            val vec = vectorFor(key) ?: return
            val now = SystemClock.uptimeMillis()
            val dt = ((now - lastTickTime).coerceIn(1L, 64L)) / 1000f
            lastTickTime = now
            val elapsed = (now - dirDownTime).coerceAtLeast(0L) / 1000f
            val density = activity.resources.displayMetrics.density
            val baseSpeed = 180f * density
            val maxSpeed = 1400f * density
            val speed = baseSpeed + (maxSpeed - baseSpeed) * (elapsed / 1.0f).coerceIn(0f, 1f)
            val stepX = vec.first * speed * dt
            val stepY = vec.second * speed * dt

            if (!cursorReady) ensureCursor()
            applyCursorStep(stepX, stepY, now)

            if (mode == InputMode.CURSOR && activeDirKey != null) {
                tickerRunning = true
                handler.postDelayed(this, 16L)
            }
        }
    }

    init {
        overlay.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or_, ob ->
            val oldW = or_ - ol
            val oldH = ob - ot
            val newW = r - l
            val newH = b - t
            if (newW <= 0 || newH <= 0) return@addOnLayoutChangeListener
            if (cursorReady && oldW > 0 && oldH > 0 && (oldW != newW || oldH != newH)) {
                cursorX = (cursorX * newW / oldW).coerceIn(0f, (newW - 1).coerceAtLeast(0).toFloat())
                cursorY = (cursorY * newH / oldH).coerceIn(0f, (newH - 1).coerceAtLeast(0).toFloat())
            } else if (!cursorReady) {
                cursorX = newW / 2f
                cursorY = newH / 2f
                cursorReady = true
            }
            overlay.setCursorPosition(cursorX, cursorY)
        }
    }

    fun initialize(savedMode: InputMode?, defaultMode: InputMode) {
        val startMode = when (savedMode) {
            InputMode.FOCUS, InputMode.CURSOR -> savedMode
            InputMode.TOUCH -> InputMode.TOUCH
            null -> defaultMode
        }
        mode = startMode
        if (mode == InputMode.CURSOR) {
            overlay.visibility = View.VISIBLE
            ensureCursor()
        } else {
            overlay.visibility = View.GONE
        }
    }

    fun onScriptsReady() {
        webView.evaluateJavascript(SiteAdapter.setInputModeJs(jsModeName(mode)), null)
        if (mode == InputMode.FOCUS) {
            if (!callbacks.isNativeFocusLayerActive()) {
                webView.requestFocus()
                webView.evaluateJavascript(SiteAdapter.ensureFocusJs(), null)
            }
        } else if (mode == InputMode.CURSOR) {
            ensureCursor()
            overlay.visibility = View.VISIBLE
        }
    }

    fun setMode(newMode: InputMode) {
        if (newMode == mode) {
            applyModeVisuals()
            return
        }
        mode = newMode
        stopTicker()
        applyModeVisuals()
        webView.evaluateJavascript(SiteAdapter.setInputModeJs(jsModeName(mode)), null)
        if (mode == InputMode.FOCUS) {
            if (!callbacks.isNativeFocusLayerActive()) {
                webView.requestFocus()
                webView.evaluateJavascript(SiteAdapter.ensureFocusJs(), null)
            }
        } else if (mode == InputMode.CURSOR) {
            ensureCursor()
        }
        callbacks.onModeChanged(mode)
        callbacks.saveMode(mode)
    }

    fun toggleMode() {
        val next = when (mode) {
            InputMode.FOCUS -> InputMode.CURSOR
            InputMode.CURSOR -> InputMode.FOCUS
            InputMode.TOUCH -> InputMode.FOCUS
        }
        setMode(next)
    }

    private fun applyModeVisuals() {
        if (mode == InputMode.CURSOR) {
            overlay.visibility = View.VISIBLE
            ensureCursor()
        } else {
            overlay.visibility = View.GONE
        }
        callbacks.onModeChanged(mode)
    }

    fun isCursorMode(): Boolean = mode == InputMode.CURSOR

    fun handleKeyEvent(event: KeyEvent): Boolean {
        val key = event.keyCode
        val isDpad = key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN ||
            key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT
        val isOk = key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER ||
            key == KeyEvent.KEYCODE_NUMPAD_ENTER || key == KeyEvent.KEYCODE_BUTTON_A
        if (!isDpad && !isOk) return false
        if (callbacks.isImeVisible()) return false

        if (mode == InputMode.CURSOR) {
            return handleCursorKey(event, key, isDpad, isOk)
        }
        if (callbacks.isNativeFocusLayerActive()) return false

        var switchedFromTouch = false
        if (mode == InputMode.TOUCH) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                setMode(InputMode.FOCUS)
                switchedFromTouch = true
            } else {
                return false
            }
        }
        if (mode != InputMode.FOCUS) return false
        if (!switchedFromTouch && !webView.hasFocus()) return false
        return handleFocusKey(event, key, isDpad, isOk)
    }

    private fun handleFocusKey(event: KeyEvent, key: Int, isDpad: Boolean, isOk: Boolean): Boolean {
        if (isDpad) {
            val dir = directionFor(key) ?: return false
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                webView.evaluateJavascript(SiteAdapter.moveFocusJs(dir)) { raw ->
                    if (raw != "true") {
                        if (dir == "up") callbacks.focusToolbarModeButton()
                        else if (dir == "down") callbacks.focusBottomBar()
                    }
                }
            }
            return true
        }
        if (isOk) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                activateFocusedElement()
            }
            return true
        }
        return false
    }

    private fun activateFocusedElement() {
        webView.evaluateJavascript(SiteAdapter.activateFocusJs()) { raw ->
            val result = SiteAdapter.unquote(raw) ?: return@evaluateJavascript
            when {
                result == "ime" -> showKeyboard()
                result == "restricted" -> callbacks.onPlayRestricted()
                result.startsWith("tap:") -> {
                    val parts = result.removePrefix("tap:").split(',')
                    if (parts.size == 2) {
                        val x = parts[0].toFloatOrNull() ?: return@evaluateJavascript
                        val y = parts[1].toFloatOrNull() ?: return@evaluateJavascript
                        tapWebViewAt(x, y)
                    }
                }
            }
        }
    }

    private fun showKeyboard() {
        webView.requestFocus()
        val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showSoftInput(webView, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun handleCursorKey(event: KeyEvent, key: Int, isDpad: Boolean, isOk: Boolean): Boolean {
        if (isDpad) {
            val now = SystemClock.uptimeMillis()
            when (event.action) {
                KeyEvent.ACTION_DOWN -> {
                    if (event.repeatCount == 0) {
                        pressedKeys.add(key)
                        activeDirKey = key
                        dirDownTime = now
                        ensureCursor()
                        val vec = vectorFor(key)
                        if (vec != null) {
                            val nudge = 12f * activity.resources.displayMetrics.density
                            applyCursorStep(vec.first * nudge, vec.second * nudge, now)
                        }
                        if (!tickerRunning) {
                            lastTickTime = now
                            tickerRunning = true
                            handler.postDelayed(ticker, 16L)
                        }
                    }
                }
                KeyEvent.ACTION_UP -> {
                    pressedKeys.remove(key)
                    if (activeDirKey == key) {
                        activeDirKey = pressedKeys.lastOrNull()
                        dirDownTime = now
                        if (activeDirKey == null) stopTicker()
                    }
                }
            }
            return true
        }
        if (isOk) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                ensureCursor()
                callbacks.onCursorTapAt(cursorX, cursorY)
            }
            return true
        }
        return false
    }

    private fun applyCursorStep(stepX: Float, stepY: Float, now: Long) {
        if (mode != InputMode.CURSOR || overlay.width <= 0 || overlay.height <= 0) return
        val maxX = (overlay.width - 1).coerceAtLeast(0).toFloat()
        val maxY = (overlay.height - 1).coerceAtLeast(0).toFloat()
        val oldX = cursorX
        val oldY = cursorY
        cursorX = (cursorX + stepX).coerceIn(0f, maxX)
        cursorY = (cursorY + stepY).coerceIn(0f, maxY)
        overlay.setCursorPosition(cursorX, cursorY)
        val leftoverX = stepX - (cursorX - oldX)
        val leftoverY = stepY - (cursorY - oldY)
        if (kotlin.math.abs(leftoverX) <= 0.5f && kotlin.math.abs(leftoverY) <= 0.5f) return
        val rect = webRectRelativeToOverlay() ?: return
        scrollAccumX += leftoverX
        scrollAccumY += leftoverY
        if (now - lastScrollEval >= 50L) {
            val dx = scrollAccumX
            val dy = scrollAccumY
            scrollAccumX = 0f
            scrollAccumY = 0f
            lastScrollEval = now
            // Указатель у края экрана продолжает прокручивать содержимое под ним.
            val localX = (cursorX - rect[0]).coerceIn(0f, (webView.width - 1).coerceAtLeast(0).toFloat())
            val localY = (cursorY - rect[1]).coerceIn(0f, (webView.height - 1).coerceAtLeast(0).toFloat())
            webView.evaluateJavascript(
                SiteAdapter.scrollAtJs(localX.toDouble(), localY.toDouble(), dx.toDouble(), dy.toDouble()),
                null
            )
        }
    }

    private fun stopTicker() {
        handler.removeCallbacks(ticker)
        tickerRunning = false
        pressedKeys.clear()
        activeDirKey = null
        scrollAccumX = 0f
        scrollAccumY = 0f
    }

    fun cancelKeys() {
        stopTicker()
    }

    private fun ensureCursor() {
        val w = overlay.width
        val h = overlay.height
        if (w <= 0 || h <= 0) return
        if (!cursorReady) {
            cursorX = w / 2f
            cursorY = h / 2f
            cursorReady = true
        } else {
            cursorX = cursorX.coerceIn(0f, (w - 1).coerceAtLeast(0).toFloat())
            cursorY = cursorY.coerceIn(0f, (h - 1).coerceAtLeast(0).toFloat())
        }
        overlay.setCursorPosition(cursorX, cursorY)
    }

    /** Пересчёт позиции курсора после смены размеров или выхода из полноэкранного режима. */
    fun onContainerResized() {
        if (mode == InputMode.CURSOR) {
            ensureCursor()
        }
    }

    /** Одно нажатие в точке WebView (локальные координаты View, пиксели). */
    fun tapWebViewAt(x: Float, y: Float) {
        if (webView.width <= 0 || webView.height <= 0) return
        if (x < 0f || y < 0f || x > webView.width || y > webView.height) return
        val now = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
        down.source = InputDevice.SOURCE_TOUCHSCREEN
        val up = MotionEvent.obtain(now, now + 40L, MotionEvent.ACTION_UP, x, y, 0)
        up.source = InputDevice.SOURCE_TOUCHSCREEN
        try {
            webView.dispatchTouchEvent(down)
        } finally {
            down.recycle()
        }
        webView.postDelayed({
            try {
                webView.dispatchTouchEvent(up)
            } catch (_: Exception) {
                // ignore
            } finally {
                up.recycle()
            }
        }, 40L)
    }

    private fun webRectRelativeToOverlay(): FloatArray? {
        if (webView.width <= 0 || webView.height <= 0) return null
        val wLoc = IntArray(2)
        val oLoc = IntArray(2)
        webView.getLocationInWindow(wLoc)
        overlay.getLocationInWindow(oLoc)
        val left = (wLoc[0] - oLoc[0]).toFloat()
        val top = (wLoc[1] - oLoc[1]).toFloat()
        return floatArrayOf(left, top, left + webView.width, top + webView.height)
    }

    fun release() {
        stopTicker()
        handler.removeCallbacksAndMessages(null)
    }

    private fun directionFor(key: Int): String? = when (key) {
        KeyEvent.KEYCODE_DPAD_UP -> "up"
        KeyEvent.KEYCODE_DPAD_DOWN -> "down"
        KeyEvent.KEYCODE_DPAD_LEFT -> "left"
        KeyEvent.KEYCODE_DPAD_RIGHT -> "right"
        else -> null
    }

    private fun vectorFor(key: Int): Pair<Float, Float>? = when (key) {
        KeyEvent.KEYCODE_DPAD_UP -> 0f to -1f
        KeyEvent.KEYCODE_DPAD_DOWN -> 0f to 1f
        KeyEvent.KEYCODE_DPAD_LEFT -> -1f to 0f
        KeyEvent.KEYCODE_DPAD_RIGHT -> 1f to 0f
        else -> null
    }

    private fun jsModeName(mode: InputMode): String = when (mode) {
        InputMode.FOCUS -> "focus"
        InputMode.CURSOR -> "cursor"
        InputMode.TOUCH -> "touch"
    }
}
