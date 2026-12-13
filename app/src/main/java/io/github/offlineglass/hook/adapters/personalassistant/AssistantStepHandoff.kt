package io.github.offlineglass.hook.adapters.personalassistant

import android.app.Activity
import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Intent
import android.content.Context
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.IInterface
import android.os.Looper
import android.os.Parcelable
import android.os.SystemClock
import android.os.Trace
import android.view.SurfaceControl
import io.github.offlineglass.config.ConfigContract
import io.github.offlineglass.hook.compat.XposedBridge

/** Matches an assistant widget launch to the corresponding Health detail route. */
internal object AssistantStepHandoff {
    const val HEALTH = "com.mi.health"
    private const val ROUTER_ACTION = "$HEALTH.action.ROUTER"
    private const val PUBLISH = "assistant_step_offer"
    private const val TAKE = "assistant_step_take"
    private const val LOOKUP = "assistant_widget_lookup"
    private const val WIDGET_ID = "widgetId"
    private const val CLICK = "click"
    private const val OPTIONS = "options"
    private const val ACCEPTED = "accepted"
    private const val FRESH_FOR_MS = 5_000L
    private val api by lazy { PlatformElement() }
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var pending: Bundle? = null
    private var pendingId = 0
    private var pendingClick: PendingIntent? = null
    private var expiresAt = 0L
    private val expire = Runnable { expireOffer() }

    fun handles(method: String) = method == PUBLISH || method == TAKE || method == LOOKUP

    fun offer(context: Context, widgetId: Int, click: PendingIntent, element: Any) {
        if (widgetId <= 0 || click.creatorPackage != HEALTH || !click.isActivity || element !is Parcelable) return
        runCatching {
            val options = ActivityOptions.makeBasic()
            api.set.invoke(options, element)
            val result = context.contentResolver.call(ConfigContract.URI, PUBLISH, null, Bundle(1).apply {
                putBundle(OPTIONS, options.toBundle())
                putInt(WIDGET_ID, widgetId)
                putParcelable(CLICK, click)
            })
            if (result?.getBoolean(ACCEPTED) == true) {
                Trace.beginSection("LiquidTab Assistant step handoff available")
                Trace.endSection()
            }
        }.onFailure { XposedBridge.log("Assistant step handoff could not be published: $it") }
    }

    /** Called only in the manager's provider process. */
    @Synchronized
    fun receive(context: Context, method: String, packageName: String?, extras: Bundle?): Bundle? {
        val expected = when (method) {
            PUBLISH -> AssistantGlass.PACKAGE
            TAKE, LOOKUP -> HEALTH
            else -> return null
        }
        val caller = Binder.getCallingUid()
        if (packageName != expected || expected !in context.packageManager.getPackagesForUid(caller).orEmpty()) {
            return Bundle.EMPTY
        }
        if (method == PUBLISH) {
            // Keep the platform payload opaque here. The manager process has
            // neither the injected hidden-API binding nor ownership of the image.
            val options = extras?.getBundle(OPTIONS)
                ?: return Bundle.EMPTY
            val click = extras.getParcelable(CLICK, PendingIntent::class.java) ?: return Bundle.EMPTY
            val id = extras.getInt(WIDGET_ID)
            if (id <= 0 || click.creatorPackage != HEALTH || !click.isActivity) return Bundle.EMPTY
            pendingId = id
            pendingClick = click
            pending = options
            expiresAt = SystemClock.uptimeMillis() + FRESH_FOR_MS
            main.removeCallbacks(expire)
            main.postAtTime(expire, expiresAt)
            return Bundle(1).apply { putBoolean(ACCEPTED, true) }
        }
        if (pending == null || SystemClock.uptimeMillis() >= expiresAt) return Bundle.EMPTY
        if (method == LOOKUP) return Bundle(1).apply { putInt(WIDGET_ID, pendingId) }
        if (extras?.getParcelable(CLICK, PendingIntent::class.java) != pendingClick) return Bundle.EMPTY
        val options = pending?.takeIf { SystemClock.uptimeMillis() < expiresAt }
        clearOffer()
        return if (options == null) Bundle.EMPTY else Bundle(1).apply { putBundle(OPTIONS, options) }
    }

    @Synchronized
    private fun expireOffer() {
        if (SystemClock.uptimeMillis() >= expiresAt) clearOffer()
    }

    private fun clearOffer() {
        pending = null
        pendingId = 0
        pendingClick = null
        expiresAt = 0L
        main.removeCallbacks(expire)
    }

    fun installRouter(loader: ClassLoader) {
        val router = Class.forName("$HEALTH.router.framework.RouterActivity", false, loader)
            .asSubclass(Activity::class.java)
        val manager = Class.forName("com.xiaomi.wearable.yrn.helper.WearableRouterManager", false, loader)
        val promise = Class.forName("com.facebook.react.bridge.Promise", false, loader)
        val int = Int::class.javaPrimitiveType!!
        val start = manager.getDeclaredMethod("openPage", Activity::class.java, String::class.java,
            int, promise, ActivityOptions::class.java).also { require(it.returnType == Void.TYPE) }
        val framework = XposedBridge.framework()
        fun takeOptions(activity: Activity, current: ActivityOptions?): ActivityOptions? = runCatching {
            val options = current?.let { api.optionsFrom(it.toBundle()) }
                ?: ActivityOptions.makeBasic()
            if (api.get.invoke(options) != null) return@runCatching null
            val resolver = activity.contentResolver
            val id = resolver.call(ConfigContract.URI, LOOKUP, null, null)?.getInt(WIDGET_ID) ?: 0
            if (id <= 0) return@runCatching null
            // UiUtils uses an implicit router Intent and the widget ID as the immutable sender's request code.
            // Android sets the resolved component on delivery. Reconstruct its filter to look up the existing token.
            val filter = Intent(activity.intent).setComponent(null)
            val click = PendingIntent.getActivities(activity, id, arrayOf(filter),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE) ?: return@runCatching null
            val result = resolver.call(ConfigContract.URI, TAKE, null, Bundle(1).apply { putParcelable(CLICK, click) })
            val native = result?.getBundle(OPTIONS) ?: return@runCatching null
            val element = api.get.invoke(api.optionsFrom(native)) as? Parcelable ?: return@runCatching null
            if (!api.isWidgetElement(element)) return@runCatching null
            api.set.invoke(options, element)
            options
        }.onFailure { XposedBridge.log("Assistant Health widget launch options unavailable: $it") }.getOrNull()

        // Health can dispatch a widget action to a native Activity when its RN route is disabled.
        val nativeStart = Activity::class.java.getDeclaredMethod("startActivityForResult",
            android.content.Intent::class.java, int, Bundle::class.java)
        framework.hook(nativeStart).intercept { chain ->
            val activity = chain.thisObject as? Activity ?: return@intercept chain.proceed()
            if (!router.isInstance(activity) || activity.intent?.action != ROUTER_ACTION) return@intercept chain.proceed()
            val intent = chain.getArg(0) as? android.content.Intent ?: return@intercept chain.proceed()
            if (intent.resolveActivity(activity.packageManager)?.packageName != HEALTH) return@intercept chain.proceed()
            val original = chain.getArg(2) as? Bundle
            val next = takeOptions(activity, original?.let(api::optionsFrom)) ?: return@intercept chain.proceed()
            val args = chain.getArgs().toTypedArray()
            args[2] = Bundle(original ?: Bundle.EMPTY).apply { putAll(next.toBundle()) }
            chain.proceed(args)
        }
        framework.hook(start).intercept { chain ->
            val activity = chain.getArg(0) as? Activity ?: return@intercept chain.proceed()
            if (!router.isInstance(activity) || activity.intent?.action != ROUTER_ACTION) return@intercept chain.proceed()
            val url = chain.getArg(1) as? String ?: return@intercept chain.proceed()
            val uri = Uri.parse(url)
            if (!uri.isHierarchical || uri.getQueryParameter("_root") in setOf("1", "true")) return@intercept chain.proceed()
            Trace.beginSection("LiquidTab Assistant step router reached detail")
            Trace.endSection()
            val next = takeOptions(activity, chain.getArg(4) as? ActivityOptions) ?: return@intercept chain.proceed()
            val args = chain.getArgs().toTypedArray()
            args[4] = next
            Trace.beginSection("LiquidTab Assistant step detail handoff")
            try { chain.proceed(args) } finally { Trace.endSection() }
        }
        // This native overload carries options across React page preloading.
        // Keep its tiny default-argument caller from inlining past the hook.
        runCatching {
            val producer = manager.getDeclaredMethod("openPage\$default", manager, Activity::class.java,
                String::class.java, int, promise, ActivityOptions::class.java, int, Any::class.java)
            framework.deoptimize(producer)
        }.onFailure { XposedBridge.log("Assistant step router producer could not be deoptimized: $it") }
    }

    private class PlatformElement {
        val type = Class.forName("android.app.ElementSurfaceTransition", false, null)
            .asSubclass(Parcelable::class.java)
        val get = ActivityOptions::class.java.getMethod("getElementSurfaceTransition")
            .also { require(it.returnType == type) }
        val set = ActivityOptions::class.java.getMethod("setElementSurfaceTransition", type)
            .also { require(it.returnType == Void.TYPE) }
        private val from = ActivityOptions::class.java.getMethod("fromBundle", Bundle::class.java)
            .also { require(it.returnType == ActivityOptions::class.java) }
        private val owner = type.getMethod("getPackageName")
        private val target = type.getMethod("getOpeningPkg")
        private val surface = type.getMethod("getElementSurface")
        private val callback = type.getMethod("getUpdateCallback")

        fun optionsFrom(original: Bundle?): ActivityOptions =
            if (original == null) ActivityOptions.makeBasic() else from.invoke(null, original) as ActivityOptions

        fun isWidgetElement(element: Parcelable): Boolean = owner.invoke(element) == AssistantGlass.PACKAGE &&
            target.invoke(element) == HEALTH && (surface.invoke(element) as? SurfaceControl)?.isValid == true &&
            (callback.invoke(element) as? IInterface)?.asBinder()?.isBinderAlive == true
    }
}
