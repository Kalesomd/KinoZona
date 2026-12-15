package local.kino.update

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Проверяет публичные GitHub Releases репозитория KINO и загружает APK обновления
 * в приватный кэш приложения. Сетевые операции идут в одном фоновом потоке;
 * результаты и прогресс доставляются в главный поток.
 */
class UpdateManager(
    private val context: Context,
    private val listener: Listener
) {
    interface Listener {
        fun onUpdateCheckFinished(result: UpdateCheckResult)
        fun onUpdateDownloadProgress(downloaded: Long, total: Long, percent: Int?)
        fun onUpdateDownloadFinished(release: UpdateRelease, apkFile: File)
        fun onUpdateDownloadFailed(message: String?)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private val operationId = AtomicInteger(0)
    @Volatile
    private var activeConnection: HttpURLConnection? = null
    @Volatile
    private var destroyed = false

    private val updateDir: File
        get() = File(context.cacheDir, "updates")
    private val partFile: File
        get() = File(updateDir, "kino-update.apk.part")

    val apkFile: File
        get() = UpdateFileProvider.apkFile(context)

    private fun currentVersionName(): String {
        return try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            info.versionName ?: "0.0.0"
        } catch (_: Exception) {
            "0.0.0"
        }
    }

    fun checkForUpdates() {
        if (destroyed) return
        val id = operationId.incrementAndGet()
        disconnectActive()
        executor.execute {
            val result = try {
                performCheck()
            } catch (_: Exception) {
                UpdateCheckResult(UpdateCheckStatus.FAILED, currentVersionName(), message = "NETWORK")
            }
            post(id) { listener.onUpdateCheckFinished(result) }
        }
    }

    private fun performCheck(): UpdateCheckResult {
        val local = currentVersionName()
        val conn = openConnection(URL(UpdateLogic.RELEASES_LATEST_URL))
        activeConnection = conn
        try {
            conn.requestMethod = "GET"
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("User-Agent", "KINO-Android")
            conn.connectTimeout = 10000
            conn.readTimeout = 15000
            val code = conn.responseCode
            if (code == 404) {
                return UpdateCheckResult(UpdateCheckStatus.NO_RELEASES, local)
            }
            if (code != 200) {
                closeQuietly(if (code >= 400) conn.errorStream else null)
                return UpdateCheckResult(UpdateCheckStatus.FAILED, local, message = "HTTP $code")
            }
            val text = conn.inputStream.use { readLimited(it, 512 * 1024) }
            return UpdateLogic.evaluateReleaseJson(text, local)
        } catch (_: Exception) {
            return UpdateCheckResult(UpdateCheckStatus.FAILED, local, message = "NETWORK")
        } finally {
            activeConnection = null
            try {
                conn.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    fun downloadUpdate(release: UpdateRelease) {
        if (destroyed) return
        if (!UpdateLogic.validateDownloadUrl(release.apkUrl)) {
            mainHandler.post {
                if (!destroyed) listener.onUpdateDownloadFailed("BAD_URL")
            }
            return
        }
        val id = operationId.incrementAndGet()
        disconnectActive()
        executor.execute {
            var failure: String? = null
            try {
                downloadInternal(id, release)
            } catch (e: Exception) {
                if (id == operationId.get()) failure = e.message ?: e.javaClass.simpleName
            }
            if (failure != null) {
                post(id) { listener.onUpdateDownloadFailed(failure) }
            }
        }
    }

    private fun downloadInternal(id: Int, release: UpdateRelease) {
        val dir = updateDir
        if (!dir.exists() && !dir.mkdirs()) throw IOException("STORAGE")
        if (id != operationId.get()) return
        if (partFile.exists()) partFile.delete()
        if (apkFile.exists()) apkFile.delete()

        val expectedChecksum = release.sha256 ?: release.sha256Url?.let { fetchChecksum(id, it) }
        if (id != operationId.get()) return

        val conn = openConnection(URL(release.apkUrl))
        activeConnection = conn
        var input: InputStream? = null
        var output: FileOutputStream? = null
        try {
            conn.requestMethod = "GET"
            conn.setRequestProperty("Accept", "application/octet-stream")
            conn.setRequestProperty("User-Agent", "KINO-Android")
            conn.connectTimeout = 15000
            conn.readTimeout = 30000
            val code = conn.responseCode
            if (code != 200) {
                closeQuietly(if (code >= 400) conn.errorStream else null)
                throw IOException("HTTP $code")
            }
            if (!UpdateLogic.validateDownloadUrl(conn.url?.toString())) {
                throw IOException("BAD_REDIRECT")
            }
            val headerLength = try {
                conn.contentLengthLong
            } catch (_: Exception) {
                -1L
            }
            val total = when {
                headerLength > 0 -> headerLength
                release.apkSize > 0 -> release.apkSize
                else -> -1L
            }
            if (total > UpdateLogic.MAX_APK_BYTES) throw IOException("TOO_LARGE")

            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            var lastReport = 0L
            var lastPercent = -1
            val buffer = ByteArray(16 * 1024)
            input = conn.inputStream
            output = FileOutputStream(partFile)
            while (true) {
                if (id != operationId.get()) {
                    cleanupPart()
                    return
                }
                val count = input.read(buffer)
                if (count == -1) break
                downloaded += count
                if (downloaded > UpdateLogic.MAX_APK_BYTES) throw IOException("TOO_LARGE")
                output.write(buffer, 0, count)
                digest.update(buffer, 0, count)
                val now = System.currentTimeMillis()
                val percent = if (total > 0) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else null
                if (now - lastReport >= 150L || (percent != null && percent != lastPercent && percent % 5 == 0)) {
                    lastReport = now
                    lastPercent = percent ?: -1
                    post(id) { listener.onUpdateDownloadProgress(downloaded, total, percent) }
                }
            }
            output.flush()
            if (id != operationId.get()) {
                cleanupPart()
                return
            }
            if (total > 0 && downloaded != total) {
                throw IOException("SIZE_MISMATCH")
            }
            val actualChecksum = digest.digest().joinToString("") { String.format(Locale.US, "%02x", it.toInt() and 0xff) }
            if (expectedChecksum != null && !expectedChecksum.equals(actualChecksum, ignoreCase = true)) {
                throw IOException("CHECKSUM")
            }
            closeQuietly(input)
            input = null
            output.close()
            output = null

            // Проверяем, что скачан APK именно KINO, до передачи системному установщику.
            val archiveInfo = try {
                context.packageManager.getPackageArchiveInfo(partFile.absolutePath, 0)
            } catch (_: Exception) {
                null
            }
            if (archiveInfo == null || archiveInfo.packageName != context.packageName) {
                throw IOException("PACKAGE")
            }
            if (apkFile.exists()) apkFile.delete()
            if (!partFile.renameTo(apkFile)) throw IOException("RENAME")
            post(id) { listener.onUpdateDownloadFinished(release, apkFile) }
        } finally {
            closeQuietly(input)
            try {
                output?.close()
            } catch (_: Exception) {
            }
            activeConnection = null
            try {
                conn.disconnect()
            } catch (_: Exception) {
            }
            if (partFile.exists() && (!apkFile.exists() || id != operationId.get())) {
                try {
                    partFile.delete()
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun fetchChecksum(id: Int, url: String): String? {
        if (!UpdateLogic.validateDownloadUrl(url)) return null
        val conn = openConnection(URL(url))
        try {
            conn.requestMethod = "GET"
            conn.setRequestProperty("User-Agent", "KINO-Android")
            conn.connectTimeout = 8000
            conn.readTimeout = 10000
            if (conn.responseCode != 200) {
                closeQuietly(conn.errorStream)
                return null
            }
            if (id != operationId.get()) return null
            val text = conn.inputStream.use { readLimited(it, 4096) }
            return UpdateLogic.parseChecksum(text)
        } catch (_: Exception) {
            return null
        } finally {
            try {
                conn.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    fun cancelCurrent() {
        operationId.incrementAndGet()
        disconnectActive()
        cleanupPart()
    }

    private fun cleanupPart() {
        try {
            if (partFile.exists()) partFile.delete()
        } catch (_: Exception) {
        }
    }

    fun destroy() {
        destroyed = true
        cancelCurrent()
        mainHandler.removeCallbacksAndMessages(null)
        executor.shutdownNow()
    }

    private fun post(id: Int, block: () -> Unit) {
        mainHandler.post {
            if (!destroyed && id == operationId.get()) block()
        }
    }

    private fun openConnection(url: URL): HttpURLConnection {
        val conn = url.openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = true
        return conn
    }

    private fun disconnectActive() {
        try {
            activeConnection?.disconnect()
        } catch (_: Exception) {
        }
    }

    private fun readLimited(input: InputStream, limit: Int): String {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val n = input.read(buffer)
            if (n == -1) break
            total += n
            if (total > limit) throw IOException("TOO_LARGE")
            out.write(buffer, 0, n)
        }
        return out.toString("UTF-8")
    }

    private fun closeQuietly(stream: InputStream?) {
        try {
            stream?.close()
        } catch (_: Exception) {
        }
    }
}
