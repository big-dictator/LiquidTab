package io.github.offlineglass.hook.adapters.mi_health

import android.content.Context
import android.os.Process
import android.util.Log
import io.github.offlineglass.hook.HookConfigReader
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.io.File

/** Adapt the Health feed before React mounts it. */
internal object MiHealthHealthBundle {
    private val bannerElement = Regex("""[\w$]+\.default\.createElement\([\w$]+\.OperationalBanner,\{width:[\w$]+\}\)""")
    private val androidFooterPadding = Regex("""\{paddingBottom:20\+[\w$]+\.bottom\}""")
    private data class Input(val path: String, val size: Long, val modified: Long)
    private var previous: Input? = null
    private var replacement: File? = null
    private val unrelated = LinkedHashSet<Input>()

    fun install(loader: ClassLoader, packageName: String) {
        runCatching {
            val catalyst = loader.loadClass("com.facebook.yrn.cxx.bridge.YRNCatalystInstanceImpl")
            val application = loader.loadClass("com.xiaomi.fitness.common.extensions.ApplicationExtKt")
                .getMethod("getApplication")
            fun hook(name: String, pathIndex: Int, vararg signature: Class<*>) {
                val method = catalyst.getMethod(name, *signature)
                check(method.returnType == Void.TYPE)
                XposedBridge.hookMethod(method, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        runCatching {
                            val path = param.args[pathIndex] as? String ?: return
                            val source = File(path)
                            if (source.name != "index.android.bundle") return
                            val context = application.invoke(null) as? Context ?: return
                            if (context.packageName != packageName || !HookConfigReader.read(context, packageName).enabled) return
                            val root = File(context.applicationInfo.dataDir).canonicalFile
                            val real = source.canonicalFile
                            if (!real.path.startsWith(root.path + File.separator)) return
                            rewrite(real, context.codeCacheDir)?.let { param.args[pathIndex] = it.path }
                        }.onFailure { Log.w("MiHealthHealthBundle", "Health bundle contract failed", it) }
                    }
                })
            }
            hook("registerSegment", 1, Int::class.javaPrimitiveType!!, String::class.java)
            hook("loadScriptFromFile", 0, String::class.java, String::class.java, Boolean::class.javaPrimitiveType!!)
        }.onFailure { Log.w("MiHealthHealthBundle", "React bundle loader unavailable", it) }
    }

    @Synchronized
    private fun rewrite(source: File, cache: File): File? {
        val identity = Input(source.path, source.length(), source.lastModified())
        if (identity == previous) return replacement?.takeIf { it.isFile }
        if (identity in unrelated) return null
        if (!source.isFile || identity.size !in 1..24L * 1024 * 1024) return null
        val script = source.readText(Charsets.UTF_8)
        val element = if (script.contains("e.OperationalBanner=function") &&
            script.contains("[HealthOperationalBanner] getHealthBannerList error")) {
            bannerElement.findAll(script).singleOrNull()
        } else null
        if (element == null) {
            if (unrelated.size >= 8) unrelated.remove(unrelated.first())
            unrelated += identity
            return null
        }
        // The JS feed adds its own safe-area inset below the footer. The
        // native viewport already reserves space for the glass bar.
        val feedStart = script.lastIndexOf("__d(function", element.range.first)
        val padding = androidFooterPadding.findAll(script, feedStart.coerceAtLeast(0))
            .takeWhile { it.range.last < element.range.first }
            .singleOrNull()
        val revised = script.replaceRange(element.range, "null").let { feed ->
            if (feedStart >= 0 && padding != null) {
                feed.replaceRange(padding.range, "{paddingBottom:20}")
            } else feed
        }
        val output = File(cache, "offlineglass-health-${Process.myPid()}.js")
        val temporary = File.createTempFile("offlineglass-health-", ".tmp", cache)
        try {
            temporary.writeText(revised, Charsets.UTF_8)
            check(temporary.renameTo(output))
            previous = identity
            replacement = output
            XposedBridge.log("[OfflineGlass][MiHealth] Health promotional component omitted before mount")
            return output
        } finally {
            temporary.delete()
        }
    }
}
