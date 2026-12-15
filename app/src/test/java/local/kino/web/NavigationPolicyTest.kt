package local.kino.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationPolicyTest {

    @Test
    fun trustedHostRequiresExactHttpsOrigin() {
        assertTrue(NavigationPolicy.isTrustedUrl("https://ru7.zona-tv.link/"))
        assertTrue(NavigationPolicy.isTrustedUrl("https://RU7.zona-tv.link/35945255-film.html?x=1#top"))
        assertTrue(NavigationPolicy.isTrustedUrl("https://ru7.zona-tv.link:443/compilations"))

        assertFalse(NavigationPolicy.isTrustedUrl("http://ru7.zona-tv.link/"))
        assertFalse(NavigationPolicy.isTrustedUrl("https://sub.ru7.zona-tv.link/"))
        assertFalse(NavigationPolicy.isTrustedUrl("https://ru7.zona-tv.link.evil.example/"))
        assertFalse(NavigationPolicy.isTrustedUrl("https://ru7.zona-tv.link@evil.example/"))
        assertFalse(NavigationPolicy.isTrustedUrl("https://ru7.zona-tv.link:8443/"))
        assertFalse(NavigationPolicy.isTrustedUrl("javascript:alert(1)"))
        assertFalse(NavigationPolicy.isTrustedUrl("intent://ru7.zona-tv.link/"))
        assertFalse(NavigationPolicy.isTrustedUrl(null))
    }

    @Test
    fun localValidationAllowedOnlyInDebugAndInsidePrefix() {
        val ok = "file:///android_asset/validation/ads.html#card"
        assertTrue(NavigationPolicy.isLocalValidationUrl(ok, true))
        assertFalse(NavigationPolicy.isLocalValidationUrl(ok, false))
        assertFalse(NavigationPolicy.isLocalValidationUrl("file:///android_asset/other/ads.html", true))
        assertFalse(NavigationPolicy.isLocalValidationUrl("file:///android_asset/validation/../secret", true))
        assertFalse(NavigationPolicy.isLocalValidationUrl("file:///data/data/local.kino/ads.html", true))
        assertFalse(NavigationPolicy.isAllowedNavigation("https://evil.example/", true))
        assertTrue(NavigationPolicy.isAllowedNavigation(ok, true))
    }

    @Test
    fun logHostContainsOnlyHost() {
        assertEquals("ru7.zona-tv.link", NavigationPolicy.hostForLog("https://ru7.zona-tv.link/secret/path?token=1"))
        assertEquals("evil.example", NavigationPolicy.hostForLog("https://evil.example/a"))
        assertEquals("file", NavigationPolicy.hostForLog("file:///android_asset/validation/ads.html"))
        assertEquals("invalid", NavigationPolicy.hostForLog("not a url"))
        assertEquals("invalid", NavigationPolicy.hostForLog(null))
    }

    @Test
    fun pageKeyDropsQueryAndFragmentForHttpsButKeepsValidationState() {
        assertEquals(
            "https://ru7.zona-tv.link/35945255-film.html",
            NavigationPolicy.pageKey("https://ru7.zona-tv.link/35945255-film.html?token=secret#player")
        )
        assertEquals(
            "https://ru7.zona-tv.link/",
            NavigationPolicy.pageKey("https://ru7.zona-tv.link/?q=shrek")
        )
        assertEquals(
            "file:///android_asset/validation/ads.html#card",
            NavigationPolicy.pageKey("file:///android_asset/validation/ads.html#card")
        )
        assertEquals(null, NavigationPolicy.pageKey("http://ru7.zona-tv.link/"))
        assertEquals(null, NavigationPolicy.pageKey(""))
    }
}
