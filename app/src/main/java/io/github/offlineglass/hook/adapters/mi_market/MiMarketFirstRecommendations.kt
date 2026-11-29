package io.github.offlineglass.hook.adapters.mi_market

import android.app.Activity
import android.content.Context
import android.util.Log
import io.github.offlineglass.hook.HookConfigReader
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.reflect.Modifier

internal object MiMarketFirstRecommendations {
    fun install(loader: ClassLoader) {
        runCatching {
            // This entry only launches RecommendFloatWebActivity with URL_FIRST_RECOMMEND.
            val privacyHelper = Class.forName(
                "com.xiaomi.market.business_ui.useragreement.PrivacyHelperKt", false, loader,
            )
            val showFirst = privacyHelper.getDeclaredMethod("showRecommend", Context::class.java)
            require(showFirst.returnType == Void.TYPE && Modifier.isStatic(showFirst.modifiers))

            XposedBridge.hookMethod(showFirst, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val activity = param.args[0] as? Activity ?: return
                    if (activity.packageName != "com.xiaomi.market" ||
                        !HookConfigReader.read(activity, activity.packageName).enabled
                    ) return
                    param.result = null
                    Log.i("LiquidTabMarketBinding", "Blocked first device app recommendations")
                }
            })
        }.onFailure {
            Log.w("LiquidTabMarketBinding", "First device recommendation binding unavailable", it)
        }
    }
}
