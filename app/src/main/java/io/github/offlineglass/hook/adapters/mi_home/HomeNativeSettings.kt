package io.github.offlineglass.hook.adapters.mi_home

import android.content.BroadcastReceiver
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.database.ContentObserver
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.SystemClock
import android.provider.Settings
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.config.LocalSettings
import io.github.offlineglass.config.SystemTheme
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/** Module-owned Binder endpoint. No socket, root host or activation command. */
internal object HomeNativeSettings {
    const val METHOD = "home_native_endpoint"
    private const val ENDPOINT = "io.github.offlineglass.home.Settings"
    private const val CALLBACK = "io.github.offlineglass.home.SettingsCallback"
    private const val RELOAD = IBinder.FIRST_CALL_TRANSACTION + 1
    private const val PROTOCOL = 14
    private const val HYPEROS_NIGHT_MODE = "dark_mode_enable"
    private fun valueCount(protocol: Int) = when (protocol) {
        1 -> 10
        2 -> 11
        3 -> 12
        4 -> 13
        5 -> 15
        6, 7 -> 16
        8 -> 18
        9 -> 19
        10 -> 20
        11, 12 -> 22
        13 -> 24
        else -> 26
    }
    private var peerProtocol = PROTOCOL
    private val worker = Executors.newSingleThreadScheduledExecutor { Thread(it, "LiquidTab-HomeConfig").apply { isDaemon = true } }
    private val guard = Any()
    private var revision = 0L
    private var current: IntArray? = null
    private var peer: IBinder? = null
    private var death: IBinder.DeathRecipient? = null
    private var endpoint: IBinder? = null
    private val sending = AtomicBoolean()
    private val pending = AtomicBoolean()
    private var retryDelayMs = 250L
    private var retryScheduled = false

    fun reloadLauncher(): Boolean {
        val (callback, protocol) = synchronized(guard) {
            (peer ?: return false) to peerProtocol
        }
        val exited = CountDownLatch(1)
        val recipient = IBinder.DeathRecipient { exited.countDown() }
        val data = Parcel.obtain()
        try {
            callback.linkToDeath(recipient, 0)
            data.writeInterfaceToken(CALLBACK)
            data.writeInt(protocol)
            return callback.transact(RELOAD, data, null, IBinder.FLAG_ONEWAY) &&
                exited.await(2, TimeUnit.SECONDS)
        } catch (_: android.os.DeadObjectException) {
            return true
        } finally {
            runCatching { callback.unlinkToDeath(recipient, 0) }
            data.recycle()
        }
    }

    private const val OUTLINE_DISABLED = 1024
    private const val ABOVE_BASELINE = 2048

    private fun edgeAppearance(strength: Float, outline: Boolean): Int {
        val tenths = (strength.coerceIn(0f, GlassConfig.MAX_HOME_GLASS_HIGHLIGHT_PERCENT) * 10f).roundToInt()
        val strengthBits = if (tenths > 1000) ABOVE_BASELINE or (tenths - 1000) else 1000 - tenths
        return strengthBits or (if (outline) 0 else OUTLINE_DISABLED)
    }

    private fun wireValues(values: IntArray, protocol: Int): List<Int> {
        val wire = values.take(valueCount(protocol)).toMutableList()
        if (protocol == 9) wire[18] = 0
        if (protocol == 11) { wire[20] = 0; wire[21] = 0 }
        if (protocol < 7) {
            wire[5] = wire[5].coerceAtMost(300)
            if (wire.size > 12 && (wire[12] and ABOVE_BASELINE) != 0) wire[12] = wire[12] and OUTLINE_DISABLED
        }
        return wire
    }

    fun values(c: GlassConfig, night: Boolean) = intArrayOf(
        if (c.enabled) 1 else 0, (c.homeShortcutBlurRadius * 100).toInt().coerceIn(0, 10000), HomeMenuBlurControl.centiDp(c.homeShortcutGlassBlurRadius),
        if (c.homeLiquidGlassEnabled) 1 else 0, c.homeDockMarginPercent.toInt().coerceIn(0, 100), c.homeGlassRefractionPercent.roundToInt().coerceIn(0, GlassConfig.MAX_HOME_GLASS_REFRACTION_PERCENT.toInt()),
        c.homeMenuTintOpacity.toInt().coerceIn(0, 100) or (if (night) 128 else 0), c.homeMenuDimAmount.toInt().coerceIn(0, 100),
        if (c.homeWidgetGlassEnabled) 1 else 0, c.homeDockRadiusPercent.toInt().coerceIn(0, 200), c.homeDockHeightPercent.toInt().coerceIn(75, 130),
        c.homeDockCurvePercent.toInt().coerceIn(0, 200),
        edgeAppearance(c.homeGlassHighlightStrength, c.outlineEnabled),
        c.homeWidgetTintStrength.roundToInt(), (c.homeGlassBlurRadius * 100f).roundToInt(),
        c.homeGlassTintOpacity.roundToInt(),
        c.homeLargeFolderRadiusPercent.roundToInt(), c.homeLargeFolderCurvePercent.roundToInt(),
    )

    // Application and activity configurations may have per-app night overrides.
    fun isDark(context: Context): Boolean =
        when (runCatching { Settings.System.getInt(context.contentResolver, HYPEROS_NIGHT_MODE, -1) }.getOrNull()) {
            0 -> false
            1 -> true
            else -> SystemTheme.isDark(context)
        }

    private fun refresh(app: Context): Boolean {
        val next = values(LocalSettings.configFor(app, "com.miui.home"), isDark(app)) +
            sleepWidgetDecoration(app) + calendarWidgetTint(app)
        if (current?.contentEquals(next) != true) {
            current = next
            revision = maxOf(revision + 1, SystemClock.elapsedRealtimeNanos())
            return true
        }
        return false
    }

    private fun sleepWidgetDecoration(app: Context): IntArray {
        val packageName = "com.mi.health"
        val empty = IntArray(6)
        return runCatching {
            val resources = app.packageManager.getResourcesForApplication(packageName)
            val image = resources.getIdentifier("widget_sleep_2_1_bg_os3", "drawable", packageName)
            if (image == 0) return empty
            val namespace = "http://schemas.android.com/apk/res/android"
            fun verifiedLayout(name: String): Int {
                val layout = resources.getIdentifier(name, "layout", packageName)
                if (layout == 0) return 0
                return resources.getLayout(layout).use { parser ->
                    var root = false
                    var decoration = false
                    var images = 0
                    var foreground = false
                    while (parser.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                        if (parser.eventType != org.xmlpull.v1.XmlPullParser.START_TAG) continue
                        if (parser.depth == 1) {
                            root = parser.name == "FrameLayout" &&
                                parser.getAttributeResourceValue(namespace, "id", 0) == android.R.id.background
                        } else if (parser.depth == 2) {
                            val fills = parser.getAttributeIntValue(namespace, "layout_width", 0) == -1 &&
                                parser.getAttributeIntValue(namespace, "layout_height", 0) == -1
                            if (parser.name == "ImageView") {
                                images++
                                decoration = fills &&
                                    parser.getAttributeResourceValue(namespace, "id", 0) == 0 &&
                                    parser.getAttributeResourceValue(namespace, "src", 0) == image
                            }
                            if (parser.name == "LinearLayout" && fills) foreground = true
                        }
                    }
                    if (root && decoration && foreground && images == 1) layout else 0
                }
            }
            val active = verifiedLayout("layout_sleep_widget_2_1_os3")
            val preview = verifiedLayout("layout_sleep_widget_2_1_os3_preview")
            val stepsBackground = resources.getIdentifier(
                "widget_os4_step_blur_corners_background", "drawable", packageName,
            )
            val stepsColor = resources.getIdentifier("step_widget_OS4_default_stack_color", "color", packageName)
            val solid = if (stepsBackground != 0 && stepsColor != 0) {
                resources.getXml(stepsBackground).use { parser ->
                    var shape = false
                    var color = 0
                    while (parser.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                        if (parser.eventType != org.xmlpull.v1.XmlPullParser.START_TAG) continue
                        when {
                            parser.depth == 1 -> shape = parser.name == "shape"
                            parser.depth == 2 && parser.name == "solid" ->
                                color = parser.getAttributeResourceValue(namespace, "color", 0)
                        }
                    }
                    shape && color == stepsColor
                }
            } else false
            if (!solid || (active == 0 && preview == 0)) return empty
            fun colorForNight(mode: Int): Int {
                val config = Configuration(app.resources.configuration).apply {
                    uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or mode
                }
                val colors = app.createPackageContext(packageName, 0)
                    .createConfigurationContext(config).resources
                return colors.getColor(stepsColor, null)
            }
            val light = colorForNight(Configuration.UI_MODE_NIGHT_NO)
            val dark = colorForNight(Configuration.UI_MODE_NIGHT_YES)
            if (light.ushr(24) in 1..254 && dark.ushr(24) in 1..254) {
                intArrayOf(active, preview, light, dark, image, stepsBackground)
            } else empty
        }.getOrDefault(empty)
    }

    private fun calendarWidgetTint(app: Context): IntArray {
        val packageName = "com.android.calendar"
        val empty = IntArray(2)
        return runCatching {
            val pkg = app.createPackageContext(packageName, 0)
            val resources = pkg.resources
            fun resource(type: String, name: String) = resources.getIdentifier(name, type, packageName)
            val layout = resource("layout", "month_view_widget_new_s")
            val drawable = resource("drawable", "widget_common_background_default")
            val color = resource("color", "widget_bg_default")
            val nodes = intArrayOf(
                android.R.id.background, android.R.id.widget_frame, resource("id", "main_container"),
                resource("id", "header"), resource("id", "tv_month"),
            )
            if (layout == 0 || drawable == 0 || color == 0 || nodes.any { it == 0 }) return empty
            val firstChildPath = listOf("LinearLayout", "FrameLayout", "LinearLayout", "RelativeLayout", "TextView")
            val android = "http://schemas.android.com/apk/res/android"
            val verifiedLayout = resources.getLayout(layout).use { parser ->
                for ((index, type) in firstChildPath.withIndex()) {
                    do {
                        val event = parser.next()
                        if (event == org.xmlpull.v1.XmlPullParser.END_TAG ||
                            event == org.xmlpull.v1.XmlPullParser.END_DOCUMENT) return@use false
                    } while (event != org.xmlpull.v1.XmlPullParser.START_TAG)
                    if (parser.depth != index + 1 || parser.name != type ||
                        parser.getAttributeResourceValue(android, "id", 0) != nodes[index]
                    ) return@use false
                    if (index == 1 && (
                        parser.getAttributeResourceValue(android, "background", 0) != drawable ||
                        parser.getAttributeIntValue(android, "layout_width", 0) != -1 ||
                        parser.getAttributeIntValue(android, "layout_height", 0) != -1
                    )) return@use false
                }
                true
            }
            if (!verifiedLayout) return empty
            fun colors(mode: Int): Int? {
                val config = Configuration(pkg.resources.configuration).apply {
                    uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or mode
                }
                val themed = pkg.createConfigurationContext(config).resources
                return themed.getXml(drawable).use { parser ->
                    var shape = false
                    while (parser.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                        if (parser.eventType != org.xmlpull.v1.XmlPullParser.START_TAG) continue
                        if (parser.depth == 1) {
                            if (parser.name != "shape") return@use null
                            shape = true
                        } else if (shape && parser.depth == 2 && parser.name == "solid" &&
                            parser.getAttributeResourceValue(android, "color", 0) == color
                        ) {
                            return@use themed.getColor(color, null)
                        }
                    }
                    null
                }
            }
            val light = colors(Configuration.UI_MODE_NIGHT_NO) ?: return empty
            val dark = colors(Configuration.UI_MODE_NIGHT_YES) ?: return empty
            if (dark == light || dark.ushr(24) != 255) empty else intArrayOf(nodes.last(), dark)
        }.getOrDefault(empty)
    }

    private fun trusted(app: Context) =
        app.packageManager.getPackagesForUid(Binder.getCallingUid())?.let { it.size == 1 && it[0] == "com.miui.home" } == true

    fun acquire(context: Context): Bundle {
        val app = context.applicationContext ?: context
        check(trusted(app)) { "Desktop settings caller rejected" }
        synchronized(guard) {
            if (endpoint == null) {
                val themeObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
                    override fun onChange(selfChange: Boolean) = publishTheme(app)
                }
                val resolver = app.contentResolver
                resolver.registerContentObserver(Settings.System.getUriFor(HYPEROS_NIGHT_MODE), false, themeObserver)
                resolver.registerContentObserver(Settings.Secure.getUriFor("ui_night_mode"), false, themeObserver)
                app.registerComponentCallbacks(object : ComponentCallbacks {
                    override fun onConfigurationChanged(newConfig: Configuration) {
                        publishTheme(app)
                    }

                    override fun onLowMemory() = Unit
                })
                app.registerReceiver(object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        publishTheme(app)
                    }
                }, IntentFilter(Intent.ACTION_CONFIGURATION_CHANGED), Context.RECEIVER_EXPORTED)
                endpoint = object : Binder() {
                    init { attachInterface(null, ENDPOINT) }
                    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                        if (code == INTERFACE_TRANSACTION) { reply?.writeString(ENDPOINT); return true }
                        if (code !in FIRST_CALL_TRANSACTION..FIRST_CALL_TRANSACTION + 1) return super.onTransact(code, data, reply, flags)
                        check(trusted(app)) { "Desktop settings caller rejected" }
                        data.enforceInterface(ENDPOINT)
                        val requestedProtocol = data.readInt()
                        check(requestedProtocol in 1..PROTOCOL)
                        if (code == FIRST_CALL_TRANSACTION) {
                            val callback = requireNotNull(data.readStrongBinder())
                            check(data.dataAvail() == 0)
                            synchronized(guard) {
                                peer?.let { old -> death?.let { runCatching { old.unlinkToDeath(it, 0) } } }
                                val recipient = IBinder.DeathRecipient { synchronized(guard) { if (peer === callback) { peer = null; death = null } } }
                                callback.linkToDeath(recipient, 0)
                                peer = callback; death = recipient; peerProtocol = requestedProtocol
                                refresh(app)
                                requireNotNull(reply).writeNoException()
                                reply.writeInt(requestedProtocol); reply.writeInt(android.os.Process.myUid()); reply.writeLong(revision)
                                wireValues(requireNotNull(current), requestedProtocol).forEach(reply::writeInt)
                            }
                        } else {
                            val ack = data.readLong()
                            val state = data.readInt()
                            val detail = data.readString().orEmpty().take(2048)
                            check(data.dataAvail() == 0)
                            worker.execute { File(app.cacheDir, "mi_home_lsp_status.txt").writeText("revision=$ack state=$state $detail") }
                            requireNotNull(reply).writeNoException()
                        }
                        return true
                    }
                }
        }
            return Bundle().apply { putBinder("endpoint", endpoint) }
        }
    }

    private fun publishTheme(app: Context) {
        synchronized(guard) {
            val previous = current ?: return
            val tint = (previous[6] and 127) or (if (isDark(app)) 128 else 0)
            if (tint == previous[6]) return
            current = previous.copyOf().apply { this[6] = tint }
            revision = maxOf(revision + 1, SystemClock.elapsedRealtimeNanos())
        }
        pending.set(true)
        drain(app)
    }

    fun publish(context: Context) {
        val app = context.applicationContext ?: context
        synchronized(guard) { refresh(app) }
        pending.set(true)
        drain(app)
    }

    private data class Delivery(val callback: IBinder?, val revision: Long, val values: IntArray, val protocol: Int)

    private fun drain(app: Context) {
        if (!sending.compareAndSet(false, true)) return
        worker.execute {
          try {
           while (pending.getAndSet(false)) {
            // Coalesces slider changes without blocking UI or queuing every tick.
            val snapshot = synchronized(guard) { Delivery(peer, revision, current!!.clone(), peerProtocol) }
            val callback = snapshot.callback ?: continue
            val data = Parcel.obtain(); val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(CALLBACK); data.writeInt(snapshot.protocol); data.writeLong(snapshot.revision)
                wireValues(snapshot.values, snapshot.protocol).forEach(data::writeInt)
                check(callback.transact(IBinder.FIRST_CALL_TRANSACTION, data, reply, 0))
                reply.readException()
                        retryDelayMs = 250L
                    } catch (failure: Exception) {
                File(app.cacheDir, "mi_home_lsp_status.txt").writeText("Binder settings delivery failed: $failure")
                        if (synchronized(guard) { peer === callback && callback.isBinderAlive }) {
                            // A live Binder can reject a transaction transiently.
                            // Keep its registration and retry the latest snapshot.
                            if (!retryScheduled) {
                                retryScheduled = true
                                val delay = retryDelayMs
                                retryDelayMs = (delay * 2).coerceAtMost(4_000L)
                                worker.schedule({
                                    retryScheduled = false
                                    pending.set(true)
                                    drain(app)
                                }, delay, TimeUnit.MILLISECONDS)
                            }
                            break
                        }
            } finally { reply.recycle(); data.recycle() }
           }
          } finally {
            sending.set(false)
            if (pending.get()) drain(app)
          }
        }
    }
}
