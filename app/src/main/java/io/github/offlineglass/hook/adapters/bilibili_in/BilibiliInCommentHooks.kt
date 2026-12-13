package io.github.offlineglass.hook.adapters.bilibili_in

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.util.Log
import io.github.offlineglass.hook.adapters.bilibili.BilibiliCommentGlass
import io.github.offlineglass.hook.adapters.bilibili.BilibiliDetailInsetsHooks
import io.github.offlineglass.hook.adapters.bilibili.BilibiliInCommentIndex
import io.github.offlineglass.hook.adapters.bilibili.BilibiliStoryCommentHooks
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import io.github.offlineglass.hook.glassHostBottomMarginPx
import java.lang.reflect.Proxy

internal object BilibiliInCommentHooks {
    private class InputPass {
        var capsule = false
    }

    private val composing = ThreadLocal<InputPass>()
    private val listDepth = ThreadLocal<Int>()
    private var started = false
    private var viewportType: Class<*>? = null
    private const val TAG = "LiquidTab.InComment"

    fun install(loader: ClassLoader) {
        BilibiliDetailInsetsHooks.install(loader, BilibiliInAdapter.PACKAGE_NAME, nativeCommentViewport = ::isNativeViewport)
        BilibiliStoryCommentHooks.install(loader, BilibiliInAdapter.PACKAGE_NAME, nativeActivityComments = true,
            nativeCommentLayout = BilibiliInCommentConstraints::extend)
    }

    private fun isNativeViewport(view: View): Boolean = viewportType?.isInstance(view) == true

    fun prepare(context: Context, loader: ClassLoader) {
        if (started) return
        started = true
        val cache = context.codeCacheDir.resolve("liquidtab-in-comment-contract.properties")
        val apk = context.applicationInfo.sourceDir
        val main = Handler(Looper.getMainLooper())
        fun activate(abi: BilibiliInCommentAbi) {
            installCompose(loader, abi)
            runCatching {
                val layout = abi.viewportLayout()
                abi.viewportInsetCallers().forEach { XposedBridge.framework().deoptimize(it) }
                BilibiliDetailInsetsHooks.bindCommentViewportDispatch(layout.declaringClass)
                viewportType = layout.declaringClass
                val invalidate = runCatching { abi.compositionInvalidator() }
                    .onFailure { Log.w(TAG, "Existing comment composition unavailable", it) }
                    .getOrElse { { _: View -> } }
                BilibiliDetailInsetsHooks.refreshCommentInsets(layout.declaringClass, invalidate)
            }.onFailure { Log.w(TAG, "Native viewport geometry retained", it) }
        }

        // A validated cache needs only reflection. Install it before the page
        // can make its first composition, without waiting for a posted callback.
        BilibiliInCommentIndex.cached(apk, cache.path)?.let { cached ->
            runCatching { activate(BilibiliInCommentAbi(cached, loader)) }
                .onFailure { Log.w(TAG, "Cached comment contract unavailable", it) }
            return
        }
        Thread({
            val linked = runCatching { BilibiliInCommentAbi(BilibiliInCommentIndex.resolve(apk, cache.path), loader) }
            main.post {
                linked.mapCatching(::activate)
                    .onSuccess { Log.i(TAG, "Verified comment input, buttons and list") }
                    .onFailure { Log.w(TAG, "Native comment UI retained", it) }
            }
        }, "LiquidTab-in-comment-contract").start()
    }

    private fun installCompose(loader: ClassLoader, abi: BilibiliInCommentAbi) {
        val keys = abi.color.parameterTypes.single()
        check(keys.isEnum)
        fun key(name: String) = requireNotNull(keys.getField(name).get(null))
        val inputKey = key("INPUT_BAR_BACKGROUND")
        val section = key("SECTION_BACKGROUND")
        val divider = key("CARD_DIVIDER")
        val page = key("PAGE_BACKGROUND")
        val sort = key("SORT")
        val composerIndex = abi.lazyColumn.parameterTypes.indexOfFirst { it.name == "androidx.compose.runtime.Composer" }
        val paddingType = abi.lazyColumn.parameterTypes[2]
        check(composerIndex > 7 && abi.bottomPadding.declaringClass == paddingType && paddingType.isInterface)

        XposedBridge.framework().deoptimize(abi.input)
        XposedBridge.framework().deoptimize(abi.list)

        // Install the entry hook last so a partial hook installation never strips native backgrounds.
        XposedBridge.hookMethod(abi.color, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val pass = composing.get() ?: return
                when (param.args[0]) {
                    inputKey -> pass.capsule = true
                    section, divider -> param.result = 0L
                    sort -> BilibiliCommentGlass.foregroundColor()?.let { param.result = it }
                }
            }
            override fun afterHookedMethod(param: MethodHookParam) {
                if (param.args[0] === page) (param.result as? Long)?.let(BilibiliCommentGlass::pageColor)
            }
        })
        XposedBridge.hookMethod(abi.background, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val pass = composing.get() ?: return
                if (!pass.capsule) return
                pass.capsule = false
                val original = param.args[0] ?: return
                BilibiliCommentGlass.decorateInternational(original, circular = false)?.let { param.result = it }
            }
        })
        XposedBridge.hookMethod(abi.size, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (composing.get() == null || param.args[1] != 44f) return
                val original = param.result ?: return
                BilibiliCommentGlass.decorateInternational(original, circular = true)?.let { param.result = it }
            }
        })
        XposedBridge.hookMethod(abi.minHeight, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (composing.get() != null && param.args[0] == 30f) param.args[0] = 44f
            }
        })
        XposedBridge.hookMethod(abi.rowPadding, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (composing.get() == null || param.args[1] != 12f || param.args[5] != 10) return
                param.args[1] = 0f
                param.args[3] = 0f
            }
        })
        XposedBridge.hookMethod(abi.list, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) { listDepth.set((listDepth.get() ?: 0) + 1) }
            override fun afterHookedMethod(param: MethodHookParam) {
                val depth = (listDepth.get() ?: 1) - 1
                if (depth == 0) listDepth.remove() else listDepth.set(depth)
            }
        })
        XposedBridge.hookMethod(abi.lazyColumn, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if ((listDepth.get() ?: 0) == 0) return
                runCatching {
                    val view = abi.view(param.args[composerIndex]) ?: return
                    if (!view.isAttachedToWindow || view.rootView !is android.view.ViewGroup) return
                    val current = param.args[0] ?: abi.empty
                    val listKey = param.args[1] ?: param.args[composerIndex - 1] ?: return
                    val padding = param.args[2]
                    val density = view.resources.displayMetrics.density
                    val bottom = 44f + glassHostBottomMarginPx(view) / density + 8f
                    val withSafeEnd = Proxy.newProxyInstance(loader, arrayOf(paddingType)) { self, method, args ->
                        when {
                            method == abi.bottomPadding -> maxOf(bottom, (padding?.let { method.invoke(it) } as? Float) ?: 0f)
                            method.name == "equals" -> self === args?.firstOrNull()
                            method.name == "hashCode" -> System.identityHashCode(self)
                            method.name == "toString" -> "LiquidTabCommentPadding"
                            padding != null -> method.invoke(padding, *(args ?: emptyArray()))
                            else -> 0f
                        }
                    }
                    val modifier = BilibiliCommentGlass.viewport(view, current, listKey = listKey)
                    param.args[0] = modifier
                    param.args[2] = withSafeEnd
                    // Modifier and content padding are arguments 0 and 2.
                    param.args[param.args.lastIndex] = (param.args.last() as Int) and 5.inv()
                }.onFailure { Log.w(TAG, "Comment list binding", it) }
            }
        })
        XposedBridge.hookAllMethods(Activity::class.java, "dispatchTouchEvent", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val activity = param.thisObject as? Activity ?: return
                if (activity.packageName == BilibiliInAdapter.PACKAGE_NAME)
                    BilibiliCommentGlass.touchActivity(activity, param.args[0] as MotionEvent)
            }
        })
        BilibiliCommentGlass.installInternational(loader, abi)
        XposedBridge.hookMethod(abi.input, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (BilibiliCommentGlass.begin(param.args)) composing.set(InputPass())
            }
            override fun afterHookedMethod(param: MethodHookParam) {
                composing.remove()
                BilibiliCommentGlass.end()
            }
        })
    }
}

