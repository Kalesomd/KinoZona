package local.kino.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateLogicTest {

    private val releaseJson = """
        {
          "tag_name": "v0.2.0",
          "name": "KINO 0.2.0",
          "body": "Обновление плеера и фильтра.",
          "draft": false,
          "prerelease": false,
          "assets": [
            {
              "name": "kino-v0.2.0.apk.sha256",
              "size": 70,
              "browser_download_url": "https://github.com/Kalesomd/kinozona/releases/download/v0.2.0/kino-v0.2.0.apk.sha256"
            },
            {
              "name": "kino-v0.2.0.apk",
              "size": 2500000,
              "digest": "sha256:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
              "browser_download_url": "https://github.com/Kalesomd/kinozona/releases/download/v0.2.0/kino-v0.2.0.apk"
            }
          ]
        }
    """.trimIndent()

    @Test
    fun versionComparisonIsNumericSemver() {
        assertTrue(UpdateLogic.isNewerVersion("v0.2.0", "0.1.0"))
        assertTrue(UpdateLogic.isNewerVersion("0.1.1", "0.1.0"))
        assertTrue(UpdateLogic.isNewerVersion("v1.0.0", "0.99.99"))
        assertTrue(UpdateLogic.isNewerVersion("0.1.0", "0.0.9"))
        assertFalse(UpdateLogic.isNewerVersion("v0.1.0", "0.1.0"))
        assertFalse(UpdateLogic.isNewerVersion("v0.0.9", "0.1.0"))
        assertFalse(UpdateLogic.isNewerVersion("latest", "0.1.0"))
        assertFalse(UpdateLogic.isNewerVersion(null, "0.1.0"))
        assertEquals(listOf(0, 2, 0), UpdateLogic.parseVersion("v0.2.0-beta")?.toList())
        assertEquals(listOf(1, 2, 0), UpdateLogic.parseVersion("1.2")?.toList())
    }

    @Test
    fun downloadUrlAllowsOnlyHttpsGithubHosts() {
        assertTrue(UpdateLogic.validateDownloadUrl("https://github.com/Kalesomd/kinozona/releases/download/v0.2.0/kino.apk"))
        assertTrue(UpdateLogic.validateDownloadUrl("https://objects.githubusercontent.com/path/file.apk"))
        assertTrue(UpdateLogic.validateDownloadUrl("https://api.github.com/repos/Kalesomd/kinozona/releases/latest"))
        assertFalse(UpdateLogic.validateDownloadUrl("http://github.com/Kalesomd/kinozona/releases/download/v0.2.0/kino.apk"))
        assertFalse(UpdateLogic.validateDownloadUrl("https://github.com.evil.example/kino.apk"))
        assertFalse(UpdateLogic.validateDownloadUrl("https://evil.example/kino.apk"))
        assertFalse(UpdateLogic.validateDownloadUrl("https://user:pass@github.com/kino.apk"))
        assertFalse(UpdateLogic.validateDownloadUrl("file:///sdcard/kino.apk"))
        assertFalse(UpdateLogic.validateDownloadUrl(null))
    }

    @Test
    fun releaseJsonPicksKinoApkAndDigest() {
        val release = UpdateLogic.parseReleaseJson(releaseJson)
        assertNotNull(release)
        release!!
        assertEquals("v0.2.0", release.tag)
        assertEquals("0.2.0", release.versionName)
        assertEquals("kino-v0.2.0.apk", release.apkName)
        assertEquals(2500000L, release.apkSize)
        assertEquals("https://github.com/Kalesomd/kinozona/releases/download/v0.2.0/kino-v0.2.0.apk", release.apkUrl)
        assertEquals("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef", release.sha256)
        assertNotNull(release.sha256Url)
        assertEquals("Обновление плеера и фильтра.", release.notes)
    }

    @Test
    fun releaseJsonUsesShaAssetAndRejectsUnsafeOrIncompleteData() {
        val withShaAsset = """
            {
              "tag_name": "v0.3.0",
              "assets": [
                {"name": "app.apk", "size": 10, "browser_download_url": "https://github.com/Kalesomd/kinozona/releases/download/v0.3.0/app.apk"},
                {"name": "app.apk.sha256", "browser_download_url": "https://github.com/Kalesomd/kinozona/releases/download/v0.3.0/app.apk.sha256"}
              ]
            }
        """.trimIndent()
        val release = UpdateLogic.parseReleaseJson(withShaAsset)
        assertNotNull(release)
        assertEquals("app.apk", release!!.apkName)
        assertNotNull(release.sha256Url)
        assertNull(release.sha256)

        assertNull(UpdateLogic.parseReleaseJson("not json"))
        assertNull(UpdateLogic.parseReleaseJson("""{"tag_name":"v0.3.0","assets":[]}"""))
        assertNull(UpdateLogic.parseReleaseJson("""{"tag_name":"v0.3.0","assets":[{"name":"kino.apk","browser_download_url":"http://github.com/kino.apk"}]}"""))
        assertNull(UpdateLogic.parseReleaseJson("""{"tag_name":"latest","assets":[{"name":"kino.apk","browser_download_url":"https://github.com/kino.apk"}]}"""))
        assertNull(UpdateLogic.parseReleaseJson("""{"tag_name":"v0.3.0","draft":true,"assets":[{"name":"kino.apk","browser_download_url":"https://github.com/kino.apk"}]}"""))
    }

    @Test
    fun evaluateReleaseDetectsAvailableUpToDateAndInvalid() {
        val available = UpdateLogic.evaluateReleaseJson(releaseJson, "0.1.0")
        assertEquals(UpdateCheckStatus.UPDATE_AVAILABLE, available.status)
        assertNotNull(available.release)

        val same = UpdateLogic.evaluateReleaseJson(releaseJson, "0.2.0")
        assertEquals(UpdateCheckStatus.UP_TO_DATE, same.status)
        assertNull(same.message)

        val invalid = UpdateLogic.evaluateReleaseJson("{}", "0.2.0")
        assertEquals(UpdateCheckStatus.FAILED, invalid.status)
        assertEquals("INVALID_RELEASE", invalid.message)
    }

    @Test
    fun checksumAndHashHelpers() {
        val hash = UpdateLogic.sha256Hex("abc".toByteArray())
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", hash)
        assertEquals(hash, UpdateLogic.parseChecksum("$hash  kino.apk\n"))
        assertEquals(hash, UpdateLogic.parseChecksum("SHA256:$hash"))
        assertNull(UpdateLogic.parseChecksum("no-checksum"))
        assertEquals("2.4 МБ", UpdateLogic.formatBytes(2_500_000))
        assertEquals("1 КБ", UpdateLogic.formatBytes(1024))
        assertTrue(UpdateLogic.sanitizeNotes("a".repeat(1000)).length <= UpdateLogic.MAX_NOTES_CHARS + 1)
    }
}
