package local.kino.web

import android.content.Context
import local.kino.state.PageKind
import local.kino.state.PlaybackState
import org.json.JSONObject
import org.json.JSONTokener

data class PageReport(
    val kind: PageKind = PageKind.OTHER,
    val emptySearch: Boolean = false,
    val dialogOpen: Boolean = false,
    val title: String? = null
)

data class PlayerReport(
    val state: PlaybackState = PlaybackState.IDLE,
    val canSeek: Boolean = false,
    val controllable: Boolean = false,
    val positionSeconds: Double? = null,
    val durationSeconds: Double? = null
)

data class ScrollReport(
    val url: String,
    val scroll: Int,
    val anchor: String?
)

/**
 * Адаптер сайта Zona: загружает локализованные скрипты и формирует безопасные
 * вызовы JS-моста. Селекторы и правила сайта живут в assets/zona, а не в
 * обработчиках пульта и касаний.
 */
object SiteAdapter {
    const val ASSET_DIR = "zona"
    const val EARLY_GUARD_SCRIPT = "zona/early-guard.js"
    const val AD_VISIBILITY_SCRIPT = "zona/ad-visibility.js"
    const val ADAPTER_SCRIPT = "zona/site-adapter.js"

    val SCRIPTS = listOf(EARLY_GUARD_SCRIPT, AD_VISIBILITY_SCRIPT, ADAPTER_SCRIPT)

    fun loadAsset(context: Context, path: String): String {
        return context.assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    fun loadScripts(context: Context, includeAdVisibility: Boolean): List<String> {
        val result = ArrayList<String>(SCRIPTS.size)
        for (path in SCRIPTS) {
            if (path == AD_VISIBILITY_SCRIPT && !includeAdVisibility) continue
            result.add(loadAsset(context, path))
        }
        return result
    }

    fun jsString(value: String): String = JSONObject.quote(value)

    fun call(name: String): String =
        "(function(){try{return (window.__kino&&window.__kino.$name)?window.__kino.$name():null;}catch(e){return null;}})()"

    fun callStringArg(name: String, arg: String): String =
        "(function(){try{return (window.__kino&&window.__kino.$name)?window.__kino.$name(${jsString(arg)}):null;}catch(e){return null;}})()"

    fun callNumberArg(name: String, arg: Double): String =
        "(function(){try{return (window.__kino&&window.__kino.$name)?window.__kino.$name($arg):null;}catch(e){return null;}})()"

    fun moveFocusJs(direction: String): String = callStringArg("moveFocus", direction)
    fun ensureFocusJs(): String = call("ensureFocus")
    fun activateFocusJs(): String = call("activateFocus")
    fun closeTopLayerJs(): String = call("closeTopLayer")
    fun togglePlayJs(): String = call("togglePlay")
    fun playJs(): String = call("playVideo")
    fun pauseJs(): String = call("pauseVideo")
    fun pauseForBackgroundJs(): String = call("pauseForBackground")
    fun seekByJs(seconds: Double): String = callNumberArg("seekBy", seconds)
    fun applyResumeJs(seconds: Double): String = callNumberArg("applyResume", seconds)
    fun setInputModeJs(mode: String): String = callStringArg("setInputMode", mode)
    fun blurActiveJs(): String = call("blurActive")
    fun setDrivingRestrictedJs(restricted: Boolean): String = callStringArg("setDrivingRestricted", if (restricted) "1" else "0")
    fun refreshJs(): String = call("refresh")
    fun armFullscreenGestureJs(): String = call("armFullscreenGesture")
    fun completeFullscreenGestureJs(): String = call("completeFullscreenGesture")

    fun classifyTapJs(px: Double, py: Double, widthPx: Int, heightPx: Int): String =
        "(function(){try{return (window.__kino&&window.__kino.classifyTap)?" +
            "window.__kino.classifyTap($px,$py,${widthPx.coerceAtLeast(0)},${heightPx.coerceAtLeast(0)}):'defer';}" +
            "catch(e){return 'defer';}})()"

    fun scrollAtJs(px: Double, py: Double, dx: Double, dy: Double): String =
        "(function(){try{return (window.__kino&&window.__kino.scrollAt)?" +
            "window.__kino.scrollAt($px,$py,$dx,$dy):false;}catch(e){return false;}})()"

    fun restoreContextJs(scroll: Int, anchor: String?): String =
        "(function(){try{return (window.__kino&&window.__kino.restoreContext)?" +
            "window.__kino.restoreContext(${scroll.coerceAtLeast(0)},${jsString(anchor ?: "")}):false;}catch(e){return false;}})()"

    /** Запасной возврат по истории страницы, если WebView не показывает запись в canGoBack. */
    fun historyBackJs(): String =
        "(function(){try{if(window.history&&window.history.length>1){window.history.back();return true;}return false;}catch(e){return false;}})()"

    fun unquote(raw: String?): String? {
        if (raw == null) return null
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == "null" || trimmed == "undefined") return null
        return try {
            val value = JSONTokener(trimmed).nextValue()
            when (value) {
                is String -> value
                else -> value?.toString()
            }
        } catch (_: Exception) {
            null
        }
    }

    fun parsePageReport(raw: String?): PageReport? {
        if (raw.isNullOrBlank()) return null
        return try {
            val json = JSONObject(raw)
            val kind = when (json.optString("kind", "other")) {
                "catalog" -> PageKind.CATALOG
                "card" -> PageKind.CARD
                else -> PageKind.OTHER
            }
            PageReport(
                kind = kind,
                emptySearch = json.optBoolean("emptySearch", false),
                dialogOpen = json.optBoolean("dialogOpen", false),
                title = json.optString("title", "").take(120).ifBlank { null }
            )
        } catch (_: Exception) {
            null
        }
    }

    fun parsePlayerReport(raw: String?): PlayerReport? {
        if (raw.isNullOrBlank()) return null
        return try {
            val json = JSONObject(raw)
            val state = when (json.optString("state", "idle")) {
                "loading" -> PlaybackState.LOADING
                "playing" -> PlaybackState.PLAYING
                "paused" -> PlaybackState.PAUSED
                "unavailable" -> PlaybackState.UNAVAILABLE
                else -> PlaybackState.IDLE
            }
            val position = json.optDouble("position", Double.NaN).let { if (it.isFinite() && it >= 0.0) it else null }
            val duration = json.optDouble("duration", Double.NaN).let { if (it.isFinite() && it > 0.0) it else null }
            PlayerReport(
                state = state,
                canSeek = json.optBoolean("canSeek", false),
                controllable = json.optBoolean("controllable", false),
                positionSeconds = position,
                durationSeconds = duration
            )
        } catch (_: Exception) {
            null
        }
    }

    fun parseScrollReport(raw: String?): ScrollReport? {
        if (raw.isNullOrBlank()) return null
        return try {
            val json = JSONObject(raw)
            val url = json.optString("url", "")
            if (url.isBlank()) return null
            ScrollReport(
                url = url.take(2048),
                scroll = json.optInt("scroll", 0).coerceAtLeast(0),
                anchor = json.optString("anchor", "").take(160).ifBlank { null }
            )
        } catch (_: Exception) {
            null
        }
    }
}
