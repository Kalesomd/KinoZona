package local.kino.web

import java.net.URI
import java.util.Locale

/**
 * Политика навигации KINO: только точный доверенный HTTPS-хост Zona и,
 * в отладочной сборке, локальная контрольная страница из assets.
 */
object NavigationPolicy {
    const val TRUSTED_HOST = "ru7.zona-tv.link"
    const val HOME_URL = "https://ru7.zona-tv.link/"
    const val VALIDATION_PREFIX = "file:///android_asset/validation/"

    fun isTrustedUrl(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        val uri = parse(raw) ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        if (uri.host?.lowercase(Locale.US) != TRUSTED_HOST) return false
        if (uri.userInfo != null) return false
        val port = uri.port
        if (port != -1 && port != 443) return false
        return true
    }

    fun isLocalValidationUrl(raw: String?, allowLocalValidation: Boolean): Boolean {
        if (!allowLocalValidation || raw == null) return false
        if (!raw.startsWith(VALIDATION_PREFIX)) return false
        val rest = raw.removePrefix(VALIDATION_PREFIX)
        if (rest.isEmpty()) return false
        if (rest.contains("..") || rest.contains('\\')) return false
        return true
    }

    fun isAllowedNavigation(raw: String?, allowLocalValidation: Boolean = false): Boolean =
        isTrustedUrl(raw) || isLocalValidationUrl(raw, allowLocalValidation)

    fun isTrustedOrLocal(raw: String?, allowLocalValidation: Boolean = false): Boolean =
        isAllowedNavigation(raw, allowLocalValidation)

    /** Только хост для безопасного журнала: без пути, параметров и фрагмента. */
    fun hostForLog(raw: String?): String {
        val uri = parse(raw ?: return "invalid") ?: return "invalid"
        val host = uri.host?.lowercase(Locale.US)
        if (!host.isNullOrBlank()) return host
        return uri.scheme?.lowercase(Locale.US) ?: "invalid"
    }

    /** Канонический адрес страницы без параметров запроса и фрагмента. */
    fun pageKey(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val uri = parse(raw) ?: return null
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return null
        if (scheme == "file") {
            return raw.take(2048)
        }
        if (!scheme.equals("https", ignoreCase = true)) return null
        val host = uri.host?.lowercase(Locale.US) ?: return null
        val port = if (uri.port == -1 || uri.port == 443) "" else ":${uri.port}"
        val path = uri.rawPath ?: "/"
        return "https://$host$port$path"
    }

    private fun parse(raw: String): URI? {
        return try {
            URI(raw.trim())
        } catch (_: Exception) {
            null
        }
    }
}
