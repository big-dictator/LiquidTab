package io.github.offlineglass.hook.adapters.bilibili_in

import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.util.concurrent.atomic.AtomicBoolean

/** Leave home creation, routing and the original no-splash continuation to the app. */
internal object BilibiliInSplashHooks {
    fun install(loader: ClassLoader) {
        runCatching {
            val binding = BilibiliInSplashBinding.resolve(
                loader.loadClass("com.bilibili.lib.performance.PerformanceConfigKey"),
                loader.loadClass("kotlin.jvm.functions.Function0"),
            )
            XposedBridge.hookMethod(binding.reader(), object : XC_MethodHook() {
                private val brand = AtomicBoolean()
                private val splash = AtomicBoolean()
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val flag = param.thisObject
                    if (!binding.matches(flag)) return
                    param.result = true
                    val reported = if (flag === binding.brand()) brand else splash
                    if (reported.compareAndSet(false, true)) {
                        android.util.Log.i("LiquidTabSplash", "com.bilibili.app.in: $flag=true")
                    }
                }
            })
        }.onFailure {
            XposedBridge.log("[LiquidTab/BilibiliInSplash] unsupported performance flags: $it")
        }
    }
}
