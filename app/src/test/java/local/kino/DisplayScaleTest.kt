package local.kino

import org.junit.Assert.assertEquals
import org.junit.Test

class DisplayScaleTest {

    @Test
    fun tvDensityIsNormalizedTo960x540GridAtAnyResolution() {
        // 1080p при 480 dpi (типичная «крупная» ТВ-приставка) → как 320 dpi.
        assertEquals(2.0f, DisplayScale.computeUiDensity(1920, 1080, 3.0f, true), 0.001f)
        // 1080p при 320 dpi — эталон.
        assertEquals(2.0f, DisplayScale.computeUiDensity(1920, 1080, 2.0f, true), 0.001f)
        // 4K при низкой плотности масштабируется вверх до 4×.
        assertEquals(4.0f, DisplayScale.computeUiDensity(3840, 2160, 2.0f, true), 0.001f)
        // 720p при 320 dpi уменьшается до 1.333×.
        assertEquals(1.3333f, DisplayScale.computeUiDensity(1280, 720, 2.0f, true), 0.001f)
        // 720p при 213 dpi уже совпадает с эталоном.
        assertEquals(1.3333f, DisplayScale.computeUiDensity(1280, 720, 1.3333f, true), 0.001f)
        // Очень низкое разрешение не уменьшает плотность ниже 1.
        assertEquals(1.0f, DisplayScale.computeUiDensity(800, 454, 1.0f, true), 0.001f)
    }

    @Test
    fun nonTvDevicesKeepSystemDensity() {
        assertEquals(1.0f, DisplayScale.computeUiDensity(800, 454, 1.0f, false), 0.001f)
        assertEquals(2.625f, DisplayScale.computeUiDensity(2400, 1080, 2.625f, false), 0.001f)
        assertEquals(3.0f, DisplayScale.computeUiDensity(1920, 1080, 3.0f, false), 0.001f)
    }

    @Test
    fun webInitialScaleCompensatesTvDensityAndLeavesRegularDevicesAlone() {
        // 1080p 480 dpi: системная плотность 3, целевая 2 → 200% (CSS-вьюпорт 960).
        assertEquals(200, DisplayScale.computeWebInitialScalePercent(2.0f, 3.0f))
        // 1080p 320 dpi: масштаб не задаётся.
        assertEquals(0, DisplayScale.computeWebInitialScalePercent(2.0f, 2.0f))
        // 4K 320 dpi: 4 / 2 → 400%.
        assertEquals(400, DisplayScale.computeWebInitialScalePercent(4.0f, 2.0f))
        // 720p 320 dpi: 1.333 / 2 → 133%.
        assertEquals(133, DisplayScale.computeWebInitialScalePercent(1.3333f, 2.0f))
        // Телефон: плотность совпадает с системной.
        assertEquals(0, DisplayScale.computeWebInitialScalePercent(2.625f, 2.625f))
    }
}
