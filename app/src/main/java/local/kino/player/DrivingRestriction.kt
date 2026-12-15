package local.kino.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.lang.reflect.Proxy

/**
 * Необязательный наблюдатель штатного автомобильного ограничения просмотра
 * (Android Automotive `CarUxRestrictionsManager`). На обычном Android и на
 * приставках без такого API классы отсутствуют, и наблюдатель ничего не делает.
 * При активации ограничения NO_VIDEO воспроизведение приостанавливается.
 */
class DrivingRestriction(
    private val context: Context,
    private val onRestrictedChanged: (Boolean) -> Unit
) {
    private var car: Any? = null
    private var manager: Any? = null
    private var listener: Any? = null
    private var listenerClass: Class<*>? = null
    private var registered = false

    fun start() {
        try {
            val carClass = Class.forName("android.car.Car")
            val lifecycleClass = Class.forName("android.car.Car\$CarServiceLifecycleListener")
            val handler = Handler(Looper.getMainLooper())
            val lifecycleListener = Proxy.newProxyInstance(
                lifecycleClass.classLoader,
                arrayOf(lifecycleClass)
            ) { _, method, args ->
                if (method.name == "onLifecycleChanged" && args != null && args.size >= 2) {
                    val ready = args[1] as? Boolean ?: false
                    if (ready && args[0] != null) onCarReady(args[0]!!)
                }
                null
            }
            val create = carClass.getMethod(
                "createCar",
                Context::class.java,
                Handler::class.java,
                lifecycleClass
            )
            car = create.invoke(null, context.applicationContext, handler, lifecycleListener)
        } catch (_: Throwable) {
            // Штатный автомобильный API недоступен на этом устройстве.
        }
    }

    private fun onCarReady(carObject: Any) {
        try {
            val getManager = carObject.javaClass.getMethod("getCarManager", String::class.java)
            val managerObject = getManager.invoke(carObject, "drivingstate") ?: return
            val restrictionsClass = Class.forName("android.car.drivingstate.CarUxRestrictions")
            val noVideoField = restrictionsClass.getField("UX_RESTRICTION_NO_VIDEO")
            val noVideoMask = noVideoField.getInt(null)
            val listenerClassLocal = Class.forName(
                "android.car.drivingstate.CarUxRestrictionsManager\$OnUxRestrictionsChangedListener"
            )
            val mainHandler = Handler(Looper.getMainLooper())
            val proxy = Proxy.newProxyInstance(
                listenerClassLocal.classLoader,
                arrayOf(listenerClassLocal)
            ) { _, method, args ->
                if (method.name == "onUxRestrictionsChanged" && args != null && args.isNotEmpty()) {
                    try {
                        val restrictions = args[0]
                        val active = restrictions.javaClass
                            .getMethod("getActiveRestrictions")
                            .invoke(restrictions) as? Int ?: 0
                        val restricted = (active and noVideoMask) != 0
                        mainHandler.post { onRestrictedChanged(restricted) }
                    } catch (_: Throwable) {
                        // ignore
                    }
                }
                null
            }
            val register = managerObject.javaClass.getMethod("registerListener", listenerClassLocal)
            register.invoke(managerObject, proxy)
            manager = managerObject
            listener = proxy
            listenerClass = listenerClassLocal
            registered = true
        } catch (_: Throwable) {
            // API есть, но формат отличается — не вмешиваемся в просмотр.
        }
    }

    fun stop() {
        try {
            if (registered && manager != null && listener != null && listenerClass != null) {
                val unregister = manager!!.javaClass.getMethod("unregisterListener", listenerClass!!)
                unregister.invoke(manager, listener)
            }
        } catch (_: Throwable) {
            // ignore
        }
        try {
            car?.javaClass?.getMethod("disconnect")?.invoke(car)
        } catch (_: Throwable) {
            // ignore
        }
        car = null
        manager = null
        listener = null
        listenerClass = null
        registered = false
    }
}
