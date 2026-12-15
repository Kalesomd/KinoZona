package local.kino

import org.junit.Assert.assertEquals
import org.junit.Test

class DisplayScaleTest {

    @Test
    fun tvNativeDensityIsNormalizedTo960x540ForChrome() {
        assertEquals(2.0f, DisplayScale.computeUiDensity(1920, 1080, 3.0f, true), 0.001f)
        assertEquals(2.0f, DisplayScale.computeUiDensity(1920, 1080, 2.0f, true), 0.001f)
        assertEquals(4.0f, DisplayScale.computeUiDensity(3840, 2160, 2.0f, true), 0.001f)
        assertEquals(1.3333f, DisplayScale.computeUiDensity(1280, 720, 2.0f, true), 0.001f)
        assertEquals(1.3333f, DisplayScale.computeUiDensity(1280, 720, 1.3333f, true), 0.001f)
        // Слишком маленький экран не уменьшает плотность ниже 1.
        assertEquals(1.0f, DisplayScale.computeUiDensity(800, 454, 1.0f, true), 0.001f)
    }

    @Test
    fun nonTvDevicesKeepSystemDensity() {
        assertEquals(1.0f, DisplayScale.computeUiDensity(800, 454, 1.0f, false), 0.001f)
        assertEquals(2.625f, DisplayScale.computeUiDensity(2400, 1080, 2.625f, false), 0.001f)
        assertEquals(3.0f, DisplayScale.computeUiDensity(1920, 1080, 3.0f, false), 0.001f)
    }

    @Test
    fun tvWebViewportIsAlways1600CssPxWideForFiveColumnGrid() {
        // 1080p: 1920 / 1600 = 1.2 физического px на CSS px → 120%.
        assertEquals(120, DisplayScale.computeWebInitialScalePercent(1920, true))
        // 720p: 1280 / 1600 = 0.8 → 80%.
        assertEquals(80, DisplayScale.computeWebInitialScalePercent(1280, true))
        // 4K: 3840 / 1600 = 2.4 → 240%.
        assertEquals(240, DisplayScale.computeWebInitialScalePercent(3840, true))
        // 8K предел ограничения.
        assertEquals(400, DisplayScale.computeWebInitialScalePercent(7680, true))
        // Обычные устройства не масштабируются принудительно.
        assertEquals(0, DisplayScale.computeWebInitialScalePercent(1920, false))
        assertEquals(0, DisplayScale.computeWebInitialScalePercent(2400, false))
        assertEquals(0, DisplayScale.computeWebInitialScalePercent(0, true))
    }
}
