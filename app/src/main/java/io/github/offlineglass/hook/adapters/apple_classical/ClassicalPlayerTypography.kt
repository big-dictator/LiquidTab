package io.github.offlineglass.hook.adapters.apple_classical

import android.content.Context
import io.github.offlineglass.hook.HookConfigReader
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.reflect.Modifier

/** Preserves the native two-line typesetting while giving it the player's full height. */
internal object ClassicalPlayerTypography {
    private var attempted = false

    fun install(context: Context, loader: ClassLoader) {
        if (attempted) return
        attempted = true
        runCatching {
            val info = context.applicationInfo
            val paths = listOf(info.sourceDir) + info.splitSourceDirs.orEmpty()
            val contract = ClassicalPaletteContract.resolvePlayerContent(paths).split('#', limit = 2)
            val content = Class.forName(contract[0], false, loader).declaredMethods.single {
                Modifier.isStatic(it.modifiers) && it.name == contract[1] && it.returnType == Void.TYPE &&
                    it.parameterCount == 6 &&
                    it.parameterTypes[0].name == "com.apple.android.music.classical.services.models.TrackMetaData" &&
                    it.parameterTypes[1] == Boolean::class.javaPrimitiveType &&
                    it.parameterTypes[2] == it.parameterTypes[3] &&
                    it.parameterTypes.last() == Int::class.javaPrimitiveType
            }
            val paddingType = ClassicalPaletteContract.resolvePlayerPadding(paths)
                .map { Class.forName(it, false, loader) }
                .single { type -> type.superclass?.let { it != Any::class.java && Modifier.isAbstract(it.modifiers) } == true &&
                    type.declaredFields.count { it.type == Float::class.javaPrimitiveType } == 4 }
            val padding = paddingType
                .declaredConstructors.single { it.parameterCount == 4 &&
                    it.parameterTypes.all { type -> type == Float::class.javaPrimitiveType } }
            val nesting = ThreadLocal<Int>()
            XposedBridge.hookMethod(content, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    nesting.set((nesting.get() ?: 0) + 1)
                }
                override fun afterHookedMethod(param: MethodHookParam) {
                    val left = (nesting.get() ?: 1) - 1
                    if (left > 0) nesting.set(left) else nesting.remove()
                }
            })
            XposedBridge.hookMethod(padding, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (nesting.get() == null || param.args[0] != 0f || param.args[1] != 10f ||
                        param.args[2] != 0f || param.args[3] != 10f ||
                        HookConfigReader.startupSnapshot(targetSpec.packageName)?.enabled != true) return
                    param.args[1] = 0f
                    param.args[3] = 0f
                }
            })
        }.onFailure { XposedBridge.log("[LiquidTab][Classical] player text padding unavailable: $it") }
    }
}


