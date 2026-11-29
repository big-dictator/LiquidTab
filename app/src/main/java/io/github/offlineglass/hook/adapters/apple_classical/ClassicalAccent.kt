package io.github.offlineglass.hook.adapters.apple_classical

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Resources
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import io.github.offlineglass.config.ConfigContract
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.HookConfigReader
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.reflect.Modifier
import java.util.WeakHashMap

internal object ClassicalAccent {
    private const val ROSE = 0xfffa2d48.toInt()
    private const val LIGHT_BLUE = 0xff0088ff.toInt()
    private const val DARK_BLUE = 0xff0091ff.toInt()
    @Volatile private var active = false
    @Volatile private var nativeDark = false
    val color: Int get() = if (active) ROSE else if (nativeDark) DARK_BLUE else LIGHT_BLUE

    private var application: Application? = null
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val activities = WeakHashMap<Activity, Unit>()
    private var providerResolved = false

    fun install(app: Application) {
        if (app.packageName != targetSpec.packageName || application != null) return
        application = app
        nativeDark = (app.resources.configuration.uiMode and 0x30) == 0x20
        active = HookConfigReader.readStartupConfig(app, app.packageName)?.let(::enabled) == true
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, state: Bundle?) {
                activities[activity] = Unit
                nativeDark = (activity.resources.configuration.uiMode and 0x30) == 0x20
            }
            override fun onActivityDestroyed(activity: Activity) { activities.remove(activity) }
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
        })
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val data = intent.extras ?: return
                if (data.getString(ConfigContract.KEY_PACKAGE) != app.packageName ||
                    !data.containsKey(ConfigContract.KEY_REVISION)) return
                HookConfigReader.acceptPushedConfig(app.packageName, GlassConfig.fromBundle(data),
                    revision = data.getLong(ConfigContract.KEY_REVISION))
            }
        }
        runCatching {
            app.registerReceiver(receiver, IntentFilter(ConfigContract.ACTION_CONFIG_RESPONSE),
                ConfigContract.CONFIG_SYNC_PERMISSION, main, Context.RECEIVER_EXPORTED)
        }.onFailure { XposedBridge.log("[LiquidTab][Classical] accent subscription failed: $it") }
        if (active) installProviders(app)
    }

    private fun enabled(config: GlassConfig) = config.enabled && config.appleMusicClassicAccent

    fun update(config: GlassConfig) {
        main.post {
            val app = application ?: return@post
            val next = enabled(config)
            if (active == next) return@post
            active = next
            if (next) installProviders(app)
            activities.keys.toList().filterNot { it.isFinishing || it.isDestroyed }.forEach(Activity::recreate)
        }
    }

    private fun installProviders(app: Application) {
        if (providerResolved) return
        providerResolved = true
        runCatching {
            val ids = listOf("systemBlue", "color_primary").map {
                app.resources.getIdentifier(it, "color", app.packageName)
            }.filter { it != 0 }.toSet()
            val getColor = Resources::class.java.getMethod("getColor", Int::class.javaPrimitiveType, Resources.Theme::class.java)
            XposedBridge.hookMethod(getColor, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!active || param.args[0] !in ids || param.hasThrowable()) return
                    val resources = param.thisObject as Resources
                    if (resources.getResourcePackageName(param.args[0] as Int) == app.packageName) param.result = ROSE
                }
            })
        }.onFailure { XposedBridge.log("[LiquidTab][Classical] accent resources unavailable: $it") }
        runCatching {
            val info = app.applicationInfo
            val owner = ClassicalPaletteContract.resolve(listOf(info.sourceDir) + info.splitSourceDirs.orEmpty())
            val provider = Class.forName(owner, false, app.classLoader).declaredConstructors.single {
                val args = it.parameterTypes
                args.size == 5 && !args[0].isPrimitive && args[1] == Any::class.java &&
                    args[2] == Boolean::class.javaPrimitiveType && !args[3].isPrimitive &&
                    args[4] == Boolean::class.javaPrimitiveType
            }
            val rejected = HashSet<Class<*>>()
            val palettes = WeakHashMap<Any, Any>()
            XposedBridge.hookMethod(provider, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!active) return
                    val original = param.args[1] ?: return
                    val type = original.javaClass
                    if (type.classLoader !== app.classLoader || type in rejected) return
                    palettes[original]?.let { param.args[1] = it; return }
                    val replacement = runCatching { replacePalette(original) }.getOrNull()
                    if (replacement == null) rejected.add(type) else {
                        palettes[original] = replacement
                        param.args[1] = replacement
                    }
                }
            })
        }.onFailure { XposedBridge.log("[LiquidTab][Classical] Compose accent contract unavailable: $it") }
    }

    private fun replacePalette(original: Any): Any? {
        val type = original.javaClass
        val fields = type.declaredFields.filterNot { Modifier.isStatic(it.modifiers) }
        if (fields.size != 30 || fields.any { it.type != Long::class.javaPrimitiveType }) return null
        val ctor = type.declaredConstructors.singleOrNull {
            it.parameterCount == fields.size && it.parameterTypes.all { p -> p == Long::class.javaPrimitiveType }
        }?.apply { isAccessible = true } ?: return null
        val values = fields.map { it.isAccessible = true; it.getLong(original) }
        val accent = values.singleOrNull { it == packed(LIGHT_BLUE) || it == packed(DARK_BLUE) } ?: return null
        if (packed(0xffffffff.toInt()) !in values || packed(0xff000000.toInt()) !in values) return null
        val markers = Array<Any>(fields.size) { packed(0xffb73100.toInt() + it) }
        val sample = ctor.newInstance(*markers)
        val ordered = markers.map { marker -> fields.single { it.getLong(sample) == marker } }
        val args = Array<Any>(ordered.size) { index ->
            ordered[index].getLong(original).let { if (it == accent) packed(ROSE) else it }
        }
        return ctor.newInstance(*args)
    }

    private fun packed(argb: Int): Long = argb.toLong() shl 32
}
