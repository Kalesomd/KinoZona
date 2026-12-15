package local.kino.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdFilterTest {

    @Test
    fun unsafeOrUnconfirmedRequestsAreNotBlockedByDefault() {
        // Живая проверка 2026-12-15: блокировка медиахоста преролла остановила
        // переход к основному видео, поэтому сетевые правила выключены.
        assertTrue(AdFilter.networkRules().isEmpty())
        assertFalse(AdFilter.shouldBlock("https://xvacdn77.pupibujisareni.com/ad") != null)
        assertFalse(AdFilter.isBlocked("https://hg.korotinushka.org/ad"))
        assertFalse(AdFilter.isBlocked("https://ru7.zona-tv.link/"))
        assertFalse(AdFilter.isBlocked("not a url"))
        assertFalse(AdFilter.isBlocked(null))
    }

    @Test
    fun experimentalRulesMatchOnlyExactHttpsHost() {
        val xva = AdFilter.shouldBlock("https://xvacdn77.pupibujisareni.com/video", includeDisabled = true)
        assertNotNull(xva)
        assertEquals("request-ad-video-host-xvacdn77", xva!!.id)
        assertTrue(AdFilter.isBlocked("https://hg.korotinushka.org/ad", includeDisabled = true))

        assertFalse(AdFilter.isBlocked("http://xvacdn77.pupibujisareni.com/ad", includeDisabled = true))
        assertFalse(AdFilter.isBlocked("https://sub.xvacdn77.pupibujisareni.com/ad", includeDisabled = true))
        assertFalse(AdFilter.isBlocked("https://xvacdn77.pupibujisareni.com.evil.example/ad", includeDisabled = true))
        assertFalse(AdFilter.isBlocked("https://ru7.zona-tv.link/media-router/vv/1.m3u8", includeDisabled = true))
    }

    @Test
    fun rulesHaveEvidenceAndCosmeticRulesStayEnabled() {
        for (rule in AdFilter.rules) {
            assertTrue(rule.id.isNotBlank())
            assertTrue(rule.match.isNotBlank())
            assertTrue(rule.evidence.isNotBlank())
            if (rule.kind != AdRuleKind.REQUEST_HOST) assertTrue(rule.enabled)
        }
        assertTrue(AdFilter.rules.any { it.kind == AdRuleKind.COSMETIC_TEXT && it.enabled })
        assertEquals(0, AdFilter.rules.count { it.kind == AdRuleKind.REQUEST_HOST && it.enabled })
        assertTrue(AdFilter.EMPTY_VAST_XML.contains("<VAST"))
    }

    @Test
    fun vastEndpointsGetEmptyVastInsteadOfBlockingError() {
        val ufox = AdFilter.shouldRewriteVast("https://vast.ufouxbwn.com/vast.php?zone=1")
        assertNotNull(ufox)
        assertEquals("vast-empty-ufouxbwn", ufox!!.id)
        assertEquals(AdRuleKind.REQUEST_VAST_EMPTY, ufox.kind)

        val pupi = AdFilter.shouldRewriteVast("https://pupibujisareni.com/do2/abc_DEF-123/vast")
        assertNotNull(pupi)
        assertEquals("vast-empty-pupibujisareni", pupi!!.id)
        assertNotNull(AdFilter.shouldRewriteVast("https://pupibujisareni.com/do2/abc123/vast/?x=1"))

        assertEquals(null, AdFilter.shouldRewriteVast("http://vast.ufouxbwn.com/vast.php"))
        assertEquals(null, AdFilter.shouldRewriteVast("https://vast.ufouxbwn.com/other.php"))
        assertEquals(null, AdFilter.shouldRewriteVast("https://sub.vast.ufouxbwn.com/vast.php"))
        assertEquals(null, AdFilter.shouldRewriteVast("https://pupibujisareni.com/do2/abc/other"))
        assertEquals(null, AdFilter.shouldRewriteVast("https://ru7.zona-tv.link/media-router/vv/1.m3u8"))
        assertEquals(null, AdFilter.shouldRewriteVast("not a url"))
        assertEquals(null, AdFilter.shouldRewriteVast(null))
    }
}
