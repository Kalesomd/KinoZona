package local.kino

import android.content.Context
import android.content.pm.PackageManager
import kotlin.math.abs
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

    /** Чистая функция: процент initialScale WebView или 0, если масштаб системный. */
    fun computeWebInitialScalePercent(uiDensity: Float, systemDensity: Float): Int {
        if (abs(uiDensity - systemDensity) < 0.001f) return 0
        return (uiDensity * 100f).roundToInt().coerceIn(25, 400)
    }

    fun webInitialScalePercent(context: Context): Int {
        val dm = context.resources.displayMetrics
        return computeWebInitialScalePercent(uiDensity(context), dm.density)
    }
}
