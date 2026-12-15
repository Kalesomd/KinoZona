package local.kino.web

import java.net.URI
import java.util.Locale

enum class AdRuleKind {
    REQUEST_HOST,
    REQUEST_VAST_EMPTY,
    COSMETIC_SELECTOR,
    COSMETIC_TEXT
}

/**
 * Подтверждённое правило фильтрации.
 * [match] — точечный HTTPS-хост для сетевых запросов или устойчивый признак
 * рекламного элемента для страницы. [evidence] — ссылка на воспроизводимый пример.
 * [enabled] = false означает, что правило задокументировано по наблюдению, но
 * намеренно не применяется по умолчанию до подтверждения безопасного перехода
 * к основному видео (см. research.md, SC-05).
 */
data class AdRule(
    val id: String,
    val kind: AdRuleKind,
    val match: String,
    val evidence: String,
    val enabled: Boolean = true
)

/**
 * Сетевые и косметические правила фильтрации рекламы.
 * Правила добавляются только после воспроизводимого наблюдения.
 */
object AdFilter {
    /** Хост отдельного рекламного видео преролла, наблюдавшийся у фильма и серии. */
    const val AD_VIDEO_HOST = "xvacdn77.pupibujisareni.com"
    /** Второй наблюдаемый хост рекламного видео (живая проверка 2026-12-15). */
    const val AD_VIDEO_HOST_ALT = "hg.korotinushka.org"
    /** Хост VAST-эндпоинта рекламного плагина плеера (живая проверка 2026-12-15). */
    const val VAST_HOST = "vast.ufouxbwn.com"
    const val VAST_PATH = "/vast.php"
    /** Пустой VAST: валидный ответ «реклама не заполнена», чтобы плеер перешёл к контенту. */
    const val EMPTY_VAST_XML = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><VAST version=\"3.0\"></VAST>"

    val rules: List<AdRule> = listOf(
        AdRule(
            id = "vast-empty-ufouxbwn",
            kind = AdRuleKind.REQUEST_VAST_EMPTY,
            match = "https://$VAST_HOST$VAST_PATH",
            evidence = "research.md: живая проверка 2026-12-15 на эмуляторе — запрос VAST к " +
                "$VAST_HOST$VAST_PATH; ответ 200 с пустым VAST приводит к запуску основного видео " +
                "без преролла у фильма и серии (проверено в приложении)"
        ),
        AdRule(
            id = "vast-empty-pupibujisareni",
            kind = AdRuleKind.REQUEST_VAST_EMPTY,
            match = "https://pupibujisareni.com/do2/{id}/vast",
            evidence = "research.md: живая проверка 2026-12-15 — VAST-запрос плеера к " +
                "pupibujisareni.com/do2/.../vast; тот же VAST-эндпоинт, что и подтверждённый " +
                "$VAST_HOST$VAST_PATH"
        ),
        AdRule(
            id = "request-ad-video-host-xvacdn77",
            kind = AdRuleKind.REQUEST_HOST,
            match = AD_VIDEO_HOST,
            evidence = "research.md: отдельный рекламный видеоэлемент преролла фильма и серии; " +
                "живая проверка 2026-12-15: блокировка хоста приводит к ошибке рекламного видео " +
                "и остановке перехода к основному ролику — правило выключено до подтверждения пропуска",
            enabled = false
        ),
        AdRule(
            id = "request-ad-video-host-korotinushka",
            kind = AdRuleKind.REQUEST_HOST,
            match = AD_VIDEO_HOST_ALT,
            evidence = "research.md: живая проверка 2026-12-15 на эмуляторе — первая рекламная вставка " +
                "около 30 с; блокировка медиахоста не гарантирует переход к основному видео",
            enabled = false
        ),
        AdRule(
            id = "cosmetic-ad-containers",
            kind = AdRuleKind.COSMETIC_SELECTOR,
            match = ".ad-banner,.ad-label,.ad-slot,.preroll-overlay,[data-kino-ad],[data-ad],ins.adsbygoogle",
            evidence = "validation/ads.html: статический баннер, подпись, динамический контейнер, " +
                "оверлей преролла; research.md: рекламный оверлей и отсчёт «Реклама 1/2»"
        ),
        AdRule(
            id = "cosmetic-preroll-counter-text",
            kind = AdRuleKind.COSMETIC_TEXT,
            match = "^Реклама\\s+\\d+\\s*/\\s*\\d+$",
            evidence = "research.md: живая проверка 2026-12-15 — подпись «Реклама 1/2» скрыта " +
                "без остановки рекламного видео; SC-05 остаётся открытым, так как само видео не удалено"
        )
    )

    /** Активные по умолчанию сетевые правила. */
    fun networkRules(): List<AdRule> = rules.filter { it.enabled && it.kind == AdRuleKind.REQUEST_HOST }

    /**
     * Возвращает сработавшее правило для HTTPS-запроса или null.
     * [includeDisabled] включает задокументированные экспериментальные правила
     * для отладочных парных проверок.
     */
    fun shouldBlock(url: String?, includeDisabled: Boolean = false): AdRule? {
        if (url.isNullOrBlank()) return null
        val uri = try {
            URI(url.trim())
        } catch (_: Exception) {
            return null
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        val host = uri.host?.lowercase(Locale.US) ?: return null
        if (uri.userInfo != null) return null
        if (uri.port != -1 && uri.port != 443) return null
        val candidates = if (includeDisabled) rules.filter { it.kind == AdRuleKind.REQUEST_HOST }
        else networkRules()
        for (rule in candidates) {
            if (host == rule.match.lowercase(Locale.US)) return rule
        }
        return null
    }

    fun isBlocked(url: String?, includeDisabled: Boolean = false): Boolean =
        shouldBlock(url, includeDisabled) != null

    /**
     * Возвращает правило пустого VAST-ответа для подтверждённого рекламного
     * эндпоинта плеера. Запрос не блокируется ошибкой, а получает валидный
     * пустой VAST, иначе рекламный плагин повторяет попытки и не запускает видео.
     */
    fun shouldRewriteVast(url: String?): AdRule? {
        if (url.isNullOrBlank()) return null
        val uri = try {
            URI(url.trim())
        } catch (_: Exception) {
            return null
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        if (uri.userInfo != null) return null
        if (uri.port != -1 && uri.port != 443) return null
        val host = uri.host?.lowercase(Locale.US) ?: return null
        val path = uri.path ?: return null
        if (host == VAST_HOST && path == VAST_PATH) {
            return rules.firstOrNull { it.id == "vast-empty-ufouxbwn" && it.enabled }
        }
        if (host == "pupibujisareni.com" &&
            Regex("^/do2/[A-Za-z0-9_-]+/vast/?$", RegexOption.IGNORE_CASE).matches(path)
        ) {
            return rules.firstOrNull { it.id == "vast-empty-pupibujisareni" && it.enabled }
        }
        return null
    }
}
