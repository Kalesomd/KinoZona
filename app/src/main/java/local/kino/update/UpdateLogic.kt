package local.kino.update

import org.json.JSONObject
import java.net.URI
import java.security.MessageDigest
import java.util.Locale

/** Данные последнего релиза GitHub, пригодные для обновления APK. */
data class UpdateRelease(
    val tag: String,
    val versionName: String,
    val name: String,
    val notes: String,
    val apkUrl: String,
    val apkName: String,
    val apkSize: Long,
    val sha256: String?,
    val sha256Url: String?
)

enum class UpdateCheckStatus {
    UPDATE_AVAILABLE,
    UP_TO_DATE,
    NO_RELEASES,
    FAILED
}

data class UpdateCheckResult(
    val status: UpdateCheckStatus,
    val localVersion: String,
    val release: UpdateRelease? = null,
    val message: String? = null
)

/**
 * Чистая логика проверки обновлений через публичные GitHub Releases репозитория KINO.
 * Не содержит токенов и секретов; используется в приложении и модульных тестах.
 */
object UpdateLogic {
    const val OWNER = "Kalesomd"
    const val REPO = "kinozona"
    const val RELEASES_LATEST_URL = "https://api.github.com/repos/$OWNER/$REPO/releases/latest"
    const val REPOSITORY_URL = "https://github.com/$OWNER/$REPO"
    const val MAX_APK_BYTES = 200L * 1024L * 1024L
    const val MAX_NOTES_CHARS = 320

    private val VERSION_RE = Regex("^[vV]?(\\d+)(?:\\.(\\d+))?(?:\\.(\\d+))?(?:[-+].*)?$")
    private val SHA256_RE = Regex("[A-Fa-f0-9]{64}")

    fun parseVersion(raw: String?): IntArray? {
        val text = raw?.trim() ?: return null
        val match = VERSION_RE.matchEntire(text) ?: return null
        val major = match.groupValues[1].toIntOrNull() ?: return null
        val minor = match.groupValues[2].toIntOrNull() ?: 0
        val patch = match.groupValues[3].toIntOrNull() ?: 0
        return intArrayOf(major, minor, patch)
    }

    fun isNewerVersion(remote: String?, local: String?): Boolean {
        val remoteVersion = parseVersion(remote) ?: return false
        val localVersion = parseVersion(local) ?: intArrayOf(0, 0, 0)
        for (i in 0..2) {
            if (remoteVersion[i] != localVersion[i]) return remoteVersion[i] > localVersion[i]
        }
        return false
    }

    fun validateDownloadUrl(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        val uri = try {
            URI(raw.trim())
        } catch (_: Exception) {
            return false
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        if (uri.userInfo != null) return false
        if (uri.port != -1 && uri.port != 443) return false
        val host = uri.host?.lowercase(Locale.US) ?: return false
        return host == "github.com" || host == "api.github.com" || host.endsWith(".githubusercontent.com")
    }

    private fun findApkAsset(root: JSONObject): JSONObject? {
        val assets = root.optJSONArray("assets") ?: return null
        var fallback: JSONObject? = null
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name", "")
            if (!name.endsWith(".apk", ignoreCase = true)) continue
            if (name.contains("kino", ignoreCase = true)) return asset
            if (fallback == null) fallback = asset
        }
        return fallback
    }

    private fun findShaAsset(root: JSONObject, apkName: String): JSONObject? {
        val assets = root.optJSONArray("assets") ?: return null
        val wanted = (apkName + ".sha256").lowercase(Locale.US)
        var fallback: JSONObject? = null
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name", "").lowercase(Locale.US)
            if (name == wanted) return asset
            if (name.endsWith(".apk.sha256") && fallback == null) fallback = asset
        }
        return fallback
    }

    /** Разбирает ответ GitHub API `/releases/latest`; возвращает null, если нет пригодного APK. */
    fun parseReleaseJson(jsonText: String?): UpdateRelease? {
        if (jsonText.isNullOrBlank()) return null
        return try {
            val root = JSONObject(jsonText)
            if (root.optBoolean("draft", false) || root.optBoolean("prerelease", false)) return null
            val tag = root.optString("tag_name", "").trim()
            parseVersion(tag) ?: return null
            val versionName = tag.removePrefix("v").removePrefix("V")
            val apk = findApkAsset(root) ?: return null
            val apkUrl = apk.optString("browser_download_url", "").trim()
            if (!validateDownloadUrl(apkUrl)) return null
            val apkName = apk.optString("name", "").trim().ifBlank { "kino-$versionName.apk" }
            val apkSize = apk.optLong("size", 0L).coerceAtLeast(0L)
            var sha256: String? = parseChecksum(apk.optString("digest", ""))
            var sha256Url: String? = null
            val shaAsset = findShaAsset(root, apkName)
            if (shaAsset == null) {
                val direct = apk.optString("sha256_url", "").trim()
                if (validateDownloadUrl(direct)) sha256Url = direct
            } else {
                val url = shaAsset.optString("browser_download_url", "").trim()
                if (validateDownloadUrl(url)) sha256Url = url
                if (sha256 == null) {
                    // Некоторые фиды кладут готовый хеш прямо в digest sha-ассета.
                    sha256 = parseChecksum(shaAsset.optString("digest", ""))
                }
            }
            val notes = sanitizeNotes(root.optString("body", ""))
            val name = root.optString("name", "").trim().ifBlank { "KINO $versionName" }.take(120)
            UpdateRelease(
                tag = tag,
                versionName = versionName,
                name = name,
                notes = notes,
                apkUrl = apkUrl,
                apkName = apkName,
                apkSize = apkSize,
                sha256 = sha256,
                sha256Url = sha256Url
            )
        } catch (_: Exception) {
            null
        }
    }

    fun evaluateReleaseJson(jsonText: String?, localVersion: String): UpdateCheckResult {
        val release = parseReleaseJson(jsonText)
            ?: return UpdateCheckResult(UpdateCheckStatus.FAILED, localVersion, message = "INVALID_RELEASE")
        return if (isNewerVersion(release.tag, localVersion)) {
            UpdateCheckResult(UpdateCheckStatus.UPDATE_AVAILABLE, localVersion, release = release)
        } else {
            UpdateCheckResult(UpdateCheckStatus.UP_TO_DATE, localVersion, release = release)
        }
    }

    fun sanitizeNotes(raw: String?): String {
        val cleaned = (raw ?: "")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .lines()
            .joinToString("\n") { it.trimEnd() }
            .trim()
        if (cleaned.length <= MAX_NOTES_CHARS) return cleaned
        return cleaned.substring(0, MAX_NOTES_CHARS).trimEnd() + "…"
    }

    fun parseChecksum(text: String?): String? {
        val match = SHA256_RE.find(text ?: return null) ?: return null
        return match.value.lowercase(Locale.US)
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) sb.append(String.format(Locale.US, "%02x", b.toInt() and 0xff))
        return sb.toString()
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 0) return "0 Б"
        val kb = 1024.0
        val mb = kb * 1024.0
        return when {
            bytes >= mb -> String.format(Locale.US, "%.1f МБ", bytes / mb)
            bytes >= kb -> String.format(Locale.US, "%.0f КБ", bytes / kb)
            else -> "$bytes Б"
        }
    }
}
