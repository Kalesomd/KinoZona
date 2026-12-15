package local.kino.state

import android.content.Context
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.min

enum class InputMode {
    FOCUS,
    CURSOR,
    TOUCH
}

enum class PageKind {
    CATALOG,
    CARD,
    OTHER
}

enum class PlaybackState {
    IDLE,
    LOADING,
    PLAYING,
    PAUSED,
    UNAVAILABLE
}

/** Контекст страницы для возврата из карточки и повтора загрузки. */
data class NavigationContext(
    val pageUrl: String? = null,
    val scroll: Int = 0,
    val focusAnchor: String? = null
) {
    fun sanitized(): NavigationContext = copy(
        pageUrl = pageUrl?.take(2048),
        scroll = scroll.coerceAtLeast(0),
        focusAnchor = focusAnchor?.take(160)
    )
}

data class InputSession(
    val mode: InputMode = InputMode.FOCUS,
    val cursorPosition: Pair<Float, Float>? = null
)

data class PlaybackSession(
    val state: PlaybackState = PlaybackState.IDLE,
    val resumeSeconds: Double? = null,
    val canSeek: Boolean = false,
    val controllable: Boolean = false,
    val durationSeconds: Double? = null
) {
    fun withResume(seconds: Double?): PlaybackSession {
        val safe = seconds?.takeIf { it.isFinite() && it >= 0.0 && it <= MAX_RESUME_SECONDS }
        return copy(resumeSeconds = safe)
    }

    companion object {
        const val MAX_RESUME_SECONDS = 24.0 * 60.0 * 60.0
    }
}

/** Локальное состояние оболочки: режим ввода, контекст навигации и позиция просмотра. */
class SessionStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveMode(mode: InputMode) {
        prefs.edit()
            .putString(KEY_MODE, mode.name)
            .putInt(KEY_MODE_SCHEMA, MODE_SCHEMA_CURSOR_DEFAULT)
            .apply()
    }

    fun loadMode(): InputMode? {
        val raw = prefs.getString(KEY_MODE, null) ?: return null
        return try {
            InputMode.valueOf(raw)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Однократная миграция для ТВ: после перехода на управление курсором
     * сохранённый ранее режим «Фокус» игнорируется, пока пользователь сам не
     * переключит режим в новой версии.
     */
    fun loadModeWithMigration(defaultMode: InputMode): InputMode? {
        if (defaultMode != InputMode.CURSOR) return loadMode()
        val schema = prefs.getInt(KEY_MODE_SCHEMA, 1)
        if (schema < MODE_SCHEMA_CURSOR_DEFAULT) {
            prefs.edit().putInt(KEY_MODE_SCHEMA, MODE_SCHEMA_CURSOR_DEFAULT).apply()
            return null
        }
        return loadMode()
    }

    fun saveNavigation(context: NavigationContext) {
        val safe = context.sanitized()
        prefs.edit()
            .putString(KEY_PAGE_URL, safe.pageUrl)
            .putInt(KEY_SCROLL, safe.scroll)
            .putString(KEY_ANCHOR, safe.focusAnchor)
            .apply()
    }

    fun loadNavigation(): NavigationContext {
        return NavigationContext(
            pageUrl = prefs.getString(KEY_PAGE_URL, null),
            scroll = prefs.getInt(KEY_SCROLL, 0),
            focusAnchor = prefs.getString(KEY_ANCHOR, null)
        ).sanitized()
    }

    fun saveResume(url: String, seconds: Double) {
        if (!seconds.isFinite() || seconds < 0.0 || seconds > PlaybackSession.MAX_RESUME_SECONDS) return
        val current = loadResumeMap()
        current.put(url, seconds)
        while (current.length() > MAX_RESUME_ENTRIES) {
            val first = current.keys().asSequence().firstOrNull() ?: break
            current.remove(first)
        }
        prefs.edit().putString(KEY_RESUME_MAP, current.toString()).apply()
    }

    fun loadResume(url: String): Double? {
        val value = loadResumeMap().optDouble(url, Double.NaN)
        return if (value.isFinite() && value >= 0.0) value else null
    }

    fun clearResume(url: String) {
        val current = loadResumeMap()
        if (current.has(url)) {
            current.remove(url)
            prefs.edit().putString(KEY_RESUME_MAP, current.toString()).apply()
        }
    }

    private fun loadResumeMap(): JSONObject {
        val raw = prefs.getString(KEY_RESUME_MAP, null) ?: return JSONObject()
        return try {
            JSONObject(raw)
        } catch (_: Exception) {
            JSONObject()
        }
    }

    companion object {
        private const val PREFS_NAME = "kino_session"
        private const val KEY_MODE = "input_mode"
        private const val KEY_MODE_SCHEMA = "input_mode_schema"
        private const val MODE_SCHEMA_CURSOR_DEFAULT = 2
        private const val KEY_PAGE_URL = "nav_page_url"
        private const val KEY_SCROLL = "nav_scroll"
        private const val KEY_ANCHOR = "nav_focus_anchor"
        private const val KEY_RESUME_MAP = "resume_map"
        private const val MAX_RESUME_ENTRIES = 12

        /**
         * Безопасное ограничение позиции курсора и прокрутки.
         * Вынесено для проверки без Android-зависимостей.
         */
        fun clampScroll(scroll: Int, maxScroll: Int): Int = max(0, min(scroll, max(0, maxScroll)))
    }
}
