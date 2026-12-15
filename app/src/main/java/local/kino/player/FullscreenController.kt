package local.kino.player

import android.app.Activity
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.FrameLayout

/**
 * Полноэкранный слой: события WebChromeClient для видео и полноэкранный режим
 * самой оболочки. Back сначала закрывает полноэкранный слой, затем навигацию.
 */
class FullscreenController(
    private val activity: Activity,
    private val fullscreenContainer: FrameLayout,
    private val webView: WebView,
    private val onFullscreenChanged: (Boolean) -> Unit
) {
    private var customView: View? = null
    private var customCallback: WebChromeClient.CustomViewCallback? = null
    private var appFullscreen = false

    fun hasCustomView(): Boolean = customView != null
    fun isAppFullscreen(): Boolean = appFullscreen
    fun isFullscreen(): Boolean = appFullscreen || customView != null

    fun showCustomView(view: View, callback: WebChromeClient.CustomViewCallback) {
        if (customView != null) {
            callback.onCustomViewHidden()
            return
        }
        customView = view
        customCallback = callback
        (view.parent as? ViewGroup)?.removeView(view)
        fullscreenContainer.removeAllViews()
        fullscreenContainer.addView(
            view,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        fullscreenContainer.visibility = View.VISIBLE
        webView.visibility = View.INVISIBLE
        applySystemBars()
        onFullscreenChanged(true)
    }

    fun hideCustomView() {
        val view = customView ?: return
        val callback = customCallback
        customView = null
        customCallback = null
        fullscreenContainer.removeView(view)
        fullscreenContainer.visibility = View.GONE
        webView.visibility = View.VISIBLE
        webView.requestFocus()
        try {
            callback?.onCustomViewHidden()
        } catch (_: Exception) {
            // ignore
        }
        applySystemBars()
        onFullscreenChanged(isFullscreen())
    }

    fun enterAppFullscreen() {
        if (appFullscreen || customView != null) return
        appFullscreen = true
        applySystemBars()
        onFullscreenChanged(true)
    }

    fun exitAppFullscreen() {
        if (!appFullscreen) return
        appFullscreen = false
        applySystemBars()
        onFullscreenChanged(isFullscreen())
    }

    /** Закрывает полноэкранный слой (видео или оболочки), если он активен. */
    fun exit(): Boolean {
        return when {
            customView != null -> {
                hideCustomView()
                true
            }
            appFullscreen -> {
                exitAppFullscreen()
                true
            }
            else -> false
        }
    }

    fun onWindowFocusChanged(hasFocus: Boolean) {
        if (hasFocus && isFullscreen()) applySystemBars()
    }

    private fun applySystemBars() {
        val window = activity.window
        val decor = window.decorView
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val controller = window.insetsController
            if (controller != null) {
                if (isFullscreen()) {
                    controller.hide(WindowInsets.Type.systemBars())
                    controller.systemBarsBehavior =
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                } else {
                    controller.show(WindowInsets.Type.systemBars())
                }
            }
        } else {
            @Suppress("DEPRECATION")
            decor.systemUiVisibility = if (isFullscreen()) {
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            } else {
                0
            }
        }
        decor.requestApplyInsets()
    }

    fun release() {
        val callback = customCallback
        customView = null
        customCallback = null
        try {
            callback?.onCustomViewHidden()
        } catch (_: Exception) {
            // ignore
        }
        fullscreenContainer.removeAllViews()
        fullscreenContainer.visibility = View.GONE
        appFullscreen = false
    }
}
