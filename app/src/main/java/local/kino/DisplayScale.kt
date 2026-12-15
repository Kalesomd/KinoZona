package local.kino

import android.content.Context
import android.content.pm.PackageManager
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Адаптивный масштаб интерфейса и WebView.
 *
 * На Android TV / Google TV (и ТВ-приставках с leanback) интерфейс приводится
 * к эталонной сетке 960×540 dp независимо от разрешения и заявленной плотности:
 * 720p → 1.333×, 1080p → 2×, 4K → 4×. Это устраняет «гигантский» интерфейс на
 * приставках, которые при 1080p сообщают плотность 480 dpi (640×360 dp), и
 * сохраняет одинаковую относительную компоновку на разных ТВ.
 *
 * На обычных Android-устройствах (телефон, автомобильная приставка 800×454)
 * используется системная плотность без изменений.
 */
object DisplayScale {
    private const val TV_REFERENCE_HEIGHT_DP = 540f
    // Виртуальный desktop-вьюпорт для ТВ: при ширине >= 1536 CSS сайт Zona
    // включает сетку 2xl:grid-cols-5 (пять фильмов в ряд), а на 1600×900
    // помещаются шапка, фильтры и полный первый ряд из пяти карточек.
    private const val TV_WEB_TARGET_WIDTH_CSS = 1600f
    private const val TV_MIN_WEB_HEIGHT_PX = 600

    fun isTelevision(context: Context): Boolean {
        val pm = context.packageManager
        return pm.hasSystemFeature(PackageManager.FEATURE_TELEVISION) ||
            pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    }

    /** Чистая функция для тестов: эффективная плотность в px/dp. */
    fun computeUiDensity(screenWidthPx: Int, screenHeightPx: Int, density: Float, television: Boolean): Float {
        if (!television) return density
        val minSidePx = min(screenWidthPx, screenHeightPx).toFloat()
        val reference = max(1f, minSidePx / TV_REFERENCE_HEIGHT_DP)
        return max(1f, reference)
    }

    fun uiDensity(context: Context): Float {
        val dm = context.resources.displayMetrics
        return computeUiDensity(
            screenWidthPx = dm.widthPixels,
            screenHeightPx = dm.heightPixels,
            density = dm.density,
            television = isTelevision(context)
        )
    }

    /**
     * Чистая функция: процент initialScale WebView для ТВ или 0 для обычных
     * устройств. На ТВ масштаб всегда приводит ширину CSS-вьюпорта к 1600 CSS px
     * (100% = 1 CSS px на физический px, как в WebView.setInitialScale).
     */
    fun computeWebInitialScalePercent(screenWidthPx: Int, television: Boolean): Int {
        if (!television || screenWidthPx <= 0) return 0
        return (screenWidthPx / TV_WEB_TARGET_WIDTH_CSS * 100f).roundToInt().coerceIn(25, 400)
    }

    fun webInitialScalePercent(context: Context): Int {
        val dm = context.resources.displayMetrics
        if (!isTelevision(context)) return 0
        val minSide = min(dm.widthPixels, dm.heightPixels)
        if (minSide < TV_MIN_WEB_HEIGHT_PX) return 0
        return computeWebInitialScalePercent(max(dm.widthPixels, dm.heightPixels), true)
    }
}
