package io.github.offlineglass.hook.adapters.systemui

import android.content.Context
import android.graphics.drawable.Drawable
import android.view.View
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.reflect.Proxy

/** Supplies inert, local device-card examples to the plugin's own two-row layout path. */
internal class SystemUiFusionPreviewDevices(loader: ClassLoader, holder: Class<*>, wrapper: Class<*>,
    deviceInfo: Class<*>, private val category: String, hooks: MutableList<XC_MethodHook.Unhook>) {
    private val icon = loader.loadClass("com.miui.circulate.device.api.Icon")
    private val battery = loader.loadClass("com.miui.circulate.device.api.BatteryInfo")
    private val deviceType = loader.loadClass("com.miui.circulate.device.api.Constant\$DeviceType")
        .getField("ANDROID_PHONE").get(null) as String
    private val online = loader.loadClass("com.miui.circulate.device.api.Constant\$State")
        .getField("STATE_ONLINE").getInt(null)
    private val int = Int::class.javaPrimitiveType
    private val device = deviceInfo.getConstructor(String::class.java, String::class.java, String::class.java,
        String::class.java, String::class.java, icon, int)
    private val wrap = wrapper.getConstructor(deviceInfo, icon, int, Drawable::class.java,
        android.graphics.drawable.Icon::class.java, Int::class.javaObjectType, battery, String::class.java, int)
    private var samples = emptyList<Any>()

    init {
        val function = loader.loadClass("kotlin.jvm.functions.Function1")
        val bind = SystemUiMemberContract.unique(holder, "bindDeviceInfo", Void.TYPE, wrapper, function)
        val item = holder.getField("itemView").apply { require(type == View::class.java) }
        val originalClickable = java.util.WeakHashMap<View, Boolean>()
        val disabled = Proxy.newProxyInstance(function.classLoader, arrayOf(function)) { proxy, method, args ->
            when (method.name) {
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.firstOrNull()
                "toString" -> "LiquidTab device preview"
                else -> null
            }
        }
        hooks += XposedBridge.hookMethod(bind, object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                val view = item.get(p.thisObject) as View
                originalClickable.remove(view)?.let { view.isClickable = it }
                if (samples.any { it === p.args[0] }) p.args[1] = disabled
            }

            override fun afterHookedMethod(p: MethodHookParam) {
                if (p.hasThrowable() || p.args[1] !== disabled) return
                val view = item.get(p.thisObject) as View
                originalClickable[view] = view.isClickable
                view.isClickable = false
            }
        })
    }

    fun append(context: Context, native: List<*>, count: Int): List<*> {
        if (samples.isEmpty()) {
            val icons = listOf(android.R.drawable.ic_menu_compass, android.R.drawable.ic_menu_camera,
                android.R.drawable.ic_menu_myplaces, android.R.drawable.ic_menu_view)
            samples = icons.mapIndexed { index, icon ->
                val entry = device.newInstance("liquidtab:preview:$index", category, deviceType,
                    "测试设备 ${index + 1}", "", null, online)
                val drawable = context.getDrawable(icon)?.mutate()?.apply { setTint(android.graphics.Color.WHITE) }
                wrap.newInstance(entry, null, online, drawable, null, null, null, null, online)
            }
        }
        return native + samples.take(count)
    }
}
