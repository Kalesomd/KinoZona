package local.kino.input

import android.content.Context
import local.kino.web.SiteAdapter

/**
 * Сенсорные жесты плеера. Двойное касание у левого/правого края перематывает
 * на [SEEK_SECONDS] секунд, если источник поддерживает перемотку. Скрипт
 * подключается к доверенной странице вместе с адаптером сайта и не перехватывает
 * свайпы каталога, обычные нажатия кнопок и системную клавиатуру.
 */
object TouchInput {
    const val SCRIPT_ASSET = "zona/touch-gestures.js"
    const val SEEK_SECONDS = 10
    const val EDGE_FRACTION = 0.28

    fun loadScript(context: Context): String {
        return context.assets.open(SCRIPT_ASSET).bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    /** Все скрипты страницы в порядке внедрения: реклама, адаптер, касания. */
    fun loadPageScripts(context: Context, includeAdVisibility: Boolean): List<String> {
        val scripts = ArrayList<String>()
        scripts.addAll(SiteAdapter.loadScripts(context, includeAdVisibility))
        scripts.add(loadScript(context))
        return scripts
    }
}
