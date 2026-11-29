package io.github.offlineglass.hook.adapters.apple_music

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.AssetManager
import android.content.res.ColorStateList
import android.content.res.Resources
import android.content.res.TypedArray
import android.util.TypedValue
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
import kotlin.math.roundToInt

/** Updates the native palette when the committed Apple Music setting changes. */
internal object AppleMusicClassicAccent {
    private const val ROSE = 0xfa2d48
    @Volatile private var active = false
    private var installed = false
    private var preferred = false
    private var app: Application? = null
    private val activities = WeakHashMap<Activity, Boolean>()
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private lateinit var classLoader: ClassLoader
    private val resourceHooks = mutableListOf<XC_MethodHook.Unhook>()
    private var paletteBinding: (() -> XC_MethodHook.Unhook)? = null
    private var paletteAttempted = false
    private var paletteHook: XC_MethodHook.Unhook? = null
    private var refreshResources: ((Resources) -> Unit)? = null
    private val refresh = Runnable {
        val application = app ?: return@Runnable
        if (active == preferred) return@Runnable
        active = preferred
        updateHooks(application)
        val windows = activities.keys.filterNot { it.isFinishing || it.isDestroyed }
        (listOf(application.resources) + windows.map { it.resources }).distinct().forEach { resources ->
            runCatching { refreshResources?.invoke(resources) }.onFailure {
                XposedBridge.log("[LiquidTab][AppleMusic] accent resource refresh unavailable: ${it.message}")
            }
        }
        // Reinflation updates cached XML selectors and restarts composition in place.
        windows.forEach(Activity::recreate)
    }

    fun applyConfig(config: GlassConfig) {
        main.post {
            preferred = config.enabled && config.appleMusicClassicAccent
            main.removeCallbacks(refresh)
            main.post(refresh)
        }
    }

    fun tint(color: Int): Int {
        if (!active) return color
        return when (color and 0x00ffffff) {
            0x0088ff, 0x0091ff, 0x0085ff -> (color and 0xff000000.toInt()) or ROSE
            else -> color
        }
    }

    fun install(application: Application, loader: ClassLoader) {
        if (installed || application.packageName != targetSpec.packageName) return
        installed = true
        app = application
        classLoader = loader
        val context = application
        val initial = HookConfigReader.readStartupConfig(context, context.packageName)
        active = initial?.let { it.enabled && it.appleMusicClassicAccent } == true
        preferred = active
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, state: Bundle?) { activities[activity] = true }
            override fun onActivityDestroyed(activity: Activity) { activities.remove(activity) }
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
        })
        val configReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val extras = intent.extras ?: return
                val pkg = targetSpec.packageName
                if (extras.getString(ConfigContract.KEY_PACKAGE) != pkg ||
                    !extras.containsKey(ConfigContract.KEY_REVISION)) return
                HookConfigReader.acceptPushedConfig(pkg, GlassConfig.fromBundle(extras),
                    revision = extras.getLong(ConfigContract.KEY_REVISION))
            }
        }
        runCatching {
            context.registerReceiver(configReceiver, IntentFilter(ConfigContract.ACTION_CONFIG_RESPONSE),
                ConfigContract.CONFIG_SYNC_PERMISSION, main, Context.RECEIVER_EXPORTED)
        }.onFailure {
            XposedBridge.log("[LiquidTab][AppleMusic] live accent subscription unavailable: ${it.message}")
        }
        updateHooks(application)
    }

    private fun updateHooks(application: Application) {
        if (!active) {
            resourceHooks.forEach(XC_MethodHook.Unhook::unhook)
            resourceHooks.clear()
            paletteHook?.unhook()
            paletteHook = null
            return
        }
        runCatching { installResources(application.resources) }.onFailure {
            XposedBridge.log("[LiquidTab][AppleMusic] classic accent resource contract unavailable: ${it.message}")
        }
        runCatching {
            if (!paletteAttempted) {
                paletteAttempted = true
                val info = application.applicationInfo
                val paths = listOf(info.sourceDir) + info.splitSourceDirs.orEmpty()
                paletteBinding = bindPalettes(AppleMusicPaletteContract.resolvePalettes(paths), classLoader)
            }
            paletteHook = paletteBinding?.invoke()
        }.onFailure {
            XposedBridge.log("[LiquidTab][AppleMusic] classic accent Compose contract unavailable: ${it.message}")
        }
    }

    private fun installResources(resources: Resources) {
        runCatching {
            val impl = Resources::class.java.getDeclaredMethod("getImpl").apply { isAccessible = true }
            val clear = impl.returnType.getDeclaredMethod("clearAllCaches").apply { isAccessible = true }
            refreshResources = { owner -> clear.invoke(impl.invoke(owner)) }
        }.onFailure {
            XposedBridge.log("[LiquidTab][AppleMusic] native palette cache contract unavailable: ${it.message}")
        }
        val packageName = targetSpec.packageName
        val names = listOf("key_color", "key_color_light", "key_color_dark", "system_blue",
            "color_primary", "color_primary_crossfade_bottom", "color_primary_disabled",
            "color_primary_disabled_track", "color_primary_gradient_start", "color_primary_pressed",
            "color_primary_rollover")
        val ids = names.map { resources.getIdentifier(it, "color", packageName) }.filter { it != 0 }.toSet()
        check(ids.isNotEmpty()) { "No native accent resources" }

        val resourcePackage = AssetManager::class.java.getDeclaredMethod("getResourcePackageName", Int::class.javaPrimitiveType)
            .apply { isAccessible = true }
        fun owned(assets: AssetManager, id: Int) = id in ids &&
            runCatching { resourcePackage.invoke(assets, id) == packageName }.getOrDefault(false)

        val assetValue = AssetManager::class.java.getDeclaredMethod("getResourceValue",
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, TypedValue::class.java,
            Boolean::class.javaPrimitiveType)
        resourceHooks.add(XposedBridge.hookMethod(assetValue, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (!active || param.result != true) return
                val value = param.args[2] as TypedValue
                if (value.type !in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT) return
                val assets = param.thisObject as AssetManager
                if (owned(assets, param.args[0] as Int) || owned(assets, value.resourceId)) value.data = tint(value.data)
            }
        }))

        val typedColor = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (!active || param.hasThrowable()) return
                val array = param.thisObject as TypedArray
                val id = array.getResourceId(param.args[0] as Int, 0)
                if (!owned(array.resources.assets, id)) return
                when (val result = param.result) {
                    is Int -> param.result = tint(result)
                    is ColorStateList -> if (!result.isStateful) {
                        val color = tint(result.defaultColor)
                        if (color != result.defaultColor) param.result = ColorStateList.valueOf(color)
                    }
                }
            }
        }
        resourceHooks.add(XposedBridge.hookMethod(TypedArray::class.java.getMethod("getColor",
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType), typedColor))
        resourceHooks.add(XposedBridge.hookMethod(TypedArray::class.java.getMethod("getColorStateList",
            Int::class.javaPrimitiveType), typedColor))

        val resolveAttribute = Resources.Theme::class.java.getMethod("resolveAttribute", Int::class.javaPrimitiveType,
            TypedValue::class.java, Boolean::class.javaPrimitiveType)
        resourceHooks.add(XposedBridge.hookMethod(resolveAttribute, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (!active || param.result != true) return
                val theme = param.thisObject as Resources.Theme
                val value = param.args[1] as TypedValue
                if (value.type in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT &&
                    owned(theme.resources.assets, value.resourceId)) value.data = tint(value.data)
            }
        }))
        XposedBridge.log("[LiquidTab][AppleMusic] classic accent bound to ${ids.size} native color resources")
    }

    private fun bindPalettes(names: AppleMusicPaletteContract.Palettes, loader: ClassLoader): () -> XC_MethodHook.Unhook {
        val apple = Class.forName(names.apple(), false, loader)
        val bindings = mutableMapOf(apple to Palette(apple, listOf("keyColor", "systemBlue")))
        names.material()?.let { name ->
            runCatching {
                val material = Class.forName(name, false, loader)
                bindings[material] = Palette(material, listOf("primary", "surfaceTint"))
            }.onFailure { XposedBridge.log("[LiquidTab][AppleMusic] Material palette contract unavailable: ${it.message}") }
        } ?: XposedBridge.log("[LiquidTab][AppleMusic] Material palette could not be identified uniquely")
        val provider = Class.forName(names.provider(), false, loader).declaredConstructors.single {
            val types = it.parameterTypes
            types.size == 5 && !types[0].isPrimitive && types[1] == Any::class.java &&
                types[2] == Boolean::class.javaPrimitiveType && !types[3].isPrimitive &&
                types[4] == Boolean::class.javaPrimitiveType
        }
        val hook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (!active) return
                val original = param.args[1] ?: return
                param.args[1] = bindings[original.javaClass]?.apply(original) ?: original
            }
        }
        XposedBridge.log("[LiquidTab][AppleMusic] live Compose palette bound (${bindings.size} schemes)")
        return { XposedBridge.hookMethod(provider, hook) }
    }

    private class Palette(type: Class<*>, roles: List<String>) {
        private val constructor = type.declaredConstructors.single {
            it.parameterCount in 20..120 && it.parameterTypes.all { param -> param == Long::class.javaPrimitiveType }
        }.apply { isAccessible = true }
        private val fields: List<java.lang.reflect.Field>
        private val slots: List<Int>
        private val copies = WeakHashMap<Any, Any>()

        init {
            // Probe the mapping between constructor inputs, fields and named color roles.
            val markers = Array<Any>(constructor.parameterCount) { index -> (0xffb73100L or (index + 1).toLong()) shl 32 }
            val sample = constructor.newInstance(*markers)
            val declared = type.declaredFields.filter {
                !Modifier.isStatic(it.modifiers) && it.type == Long::class.javaPrimitiveType
            }.onEach { it.isAccessible = true }
            fields = markers.map { marker -> declared.single { it.getLong(sample) == marker } }
            val description = sample.toString()
            slots = roles.map { markerSlot(description, it, markers.size) }
            check(slots.distinct().size == slots.size) { "Ambiguous theme color slots" }
        }

        @Synchronized
        fun apply(original: Any): Any {
            copies[original]?.let { return it }
            val args = Array<Any>(fields.size) { fields[it].getLong(original) }
            var changed = false
            for (slot in slots) {
                val packed = args[slot] as Long
                if (packed and 0xffffffffL != 0L) continue
                val color = (packed ushr 32).toInt()
                val replacement = tint(color)
                if (color == replacement) continue
                args[slot] = replacement.toLong() shl 32
                changed = true
            }
            if (!changed) return original
            return constructor.newInstance(*args).also { copies[original] = it }
        }
    }

    private fun markerSlot(description: String, role: String, count: Int): Int {
        val match = Regex("(?:^|[, ()])${role}=Color\\(([^,]+), ([^,]+), ([^,]+), ([^,]+), [^)]*\\)")
            .findAll(description).single()
        val channels = match.groupValues.drop(1).map { (it.toFloat() * 255f).roundToInt() }
        val slot = channels[2] - 1
        check(channels[0] == 183 && channels[1] == 49 && channels[3] == 255 && slot in 0 until count) {
            "Unverified Compose color encoding for $role"
        }
        return slot
    }
}
