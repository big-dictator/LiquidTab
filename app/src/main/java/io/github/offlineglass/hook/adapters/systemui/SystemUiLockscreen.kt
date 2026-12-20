package io.github.offlineglass.hook.adapters.systemui

import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.util.WeakHashMap
import io.github.offlineglass.config.LockShortcut
import io.github.offlineglass.config.LockScreenMaterial

/** SystemUI owns the container. The lockscreen plugin can replace both inner
 * branches without recreating the container when the lock style changes. */
internal object SystemUiLockscreen {
    private val slots = WeakHashMap<ImageView, Slot>()
    fun isShortcut(view: View) = view is ImageView && slots.containsKey(view)
    private var active = false

    fun enabled(config: GlassConfig?) = config != null && config.enabled && config.usesLockShortcutGlass

    fun install(loader: ClassLoader) {
        val controller = loader.loadClass("com.android.keyguard.shortcut.MiuiShortcutController")
        val add = SystemUiMemberContract.unique(controller, "addShortcutViews", Void.TYPE, FrameLayout::class.java)
        XposedBridge.hookMethod(add, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (p.hasThrowable()) return
                val host = p.args[0] as? FrameLayout ?: return
                if (name(host) != "keyguard_shortcut_container") {
                    SystemUiGlass.diagnostic("keyguard shortcuts: unexpected container")
                    return
                }
                host.removeOnLayoutChangeListener(layout)
                host.addOnLayoutChangeListener(layout)
                bind(host)
            }
        })
    }

    private val layout = View.OnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> bind(v as FrameLayout) }
    private fun name(view: View) = if (view.id == View.NO_ID) null else
        runCatching { view.resources.getResourceEntryName(view.id) }.getOrNull()

    private fun buttons(host: FrameLayout, id: (View) -> String?): Pair<ImageView, ImageView>? {
        val root = host.getChildAt(0) as? FrameLayout ?: return null
        if (host.childCount != 1 || root.childCount != 1) return null
        val group = root.getChildAt(0) as? FrameLayout ?: return null
        if (id(group) != "keyguard_shortcut_layout" || group.childCount != 2) return null
        fun find(key: String): ImageView? {
            val parent = (0..1).map { group.getChildAt(it) }.singleOrNull { id(it) == "${key}_layout" }
                as? FrameLayout ?: return null
            if (parent.childCount != 1) return null
            return (parent.getChildAt(0) as? ImageView)?.takeIf { id(it) == key }
        }
        return (find("shortcut_view_left") ?: return null) to (find("shortcut_view_right") ?: return null)
    }

    private fun bind(host: FrameLayout) {
        val pair = buttons(host, ::name)
        if (pair == null) {
            if (host.childCount > 0) SystemUiGlass.diagnostic("keyguard shortcuts: missing or ambiguous normal layout")
            return
        }
        fun attach(image: ImageView) {
            if (slots.containsKey(image)) return
            slots[image] = Slot()
            image.addOnAttachStateChangeListener(detach)
            if (active) image.invalidate()
        }
        attach(pair.first)
        attach(pair.second)
    }

    private val detach = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = Unit
        override fun onViewDetachedFromWindow(v: View) {
            v.removeOnAttachStateChangeListener(this)
            slots.remove(v as ImageView)?.drop(v)
            SystemUiScope.forget(v)
        }
    }

    private class Slot {
        var scene: SystemUiScene? = null
        var glass: LockShortcutGlass? = null
        var failed = false
        fun drop(view: ImageView) {
            scene?.forget(view)
            scene = null
            glass?.release(view)
            glass = null
        }
    }

    /** Debug-only manager probe. Exercise the real resource contract with
     * unrelated widget subclasses and the real Glasmio effect on synthetic pixels. */
    fun verify(context: android.content.Context): Int {
        val host = FrameLayout(context)
        val names = mutableMapOf<View, String>()
        val root = FrameLayout(context).also { host.addView(it) }
        val group = FrameLayout(context).also { root.addView(it); names[it] = "keyguard_shortcut_layout" }
        fun add(key: String): ImageView {
            val parent = FrameLayout(context).also { group.addView(it); names[it] = "${key}_layout" }
            return object : ImageView(context) {}.also { parent.addView(it); names[it] = key }
        }
        val right = add("shortcut_view_right")
        val old = add("shortcut_view_left")
        check(buttons(host, names::get) == (old to right))
        group.removeViewAt(1)
        check(buttons(host, names::get) == null)
        val left = add("shortcut_view_left")
        check(buttons(host, names::get) == (left to right))
        add("shortcut_view_left")
        check(buttons(host, names::get) == null)
        val lens = LockShortcutGlass()
        val density = context.resources.displayMetrics.density
        val side = (110 * density).toInt()
        left.layout(0, 0, side, side)
        val input = android.graphics.Bitmap.createBitmap(side, side, android.graphics.Bitmap.Config.ARGB_8888)
        val frame = SystemUiScene.Frame(0, 0, SystemUiScope.Mode.KEYGUARD)
        try {
            for (dp in listOf(40, 56, 88)) {
                var glassPixel: Int? = null
                for (material in LockScreenMaterial.entries) {
                    val config = GlassConfig(enabled = true, postureEffectsEnabled = false,
                        lockShortcut = LockShortcut(true, dp), lockMaterial = material)
                    check(enabled(config) == (material != LockScreenMaterial.NATIVE))
                    input.eraseColor(0xff294578.toInt())
                    val paint = android.graphics.Paint().apply { color = 0xffdba372.toInt() }
                    Canvas(input).drawRect(side * .5f, 0f, side.toFloat(), side.toFloat(), paint)
                    frame.update(input, 1f, 0f)
                    val result = io.github.offlineglass.rendering.BoundedContourGpuProbe.renderNode(side, side) {
                        lens.draw(left, it, frame, config)
                    }
                    try {
                        val center = side / 2
                        val r = (dp * density * .5f).toInt()
                        fun alpha(dx: Int, dy: Int) = android.graphics.Color.alpha(result.getPixel(center + dx, center + dy))
                        if (material == LockScreenMaterial.NATIVE) {
                            check(alpha(0, 0) == 0 && alpha(r - 4, 0) == 0)
                            continue
                        }
                        val pixel = result.getPixel(center - r / 2, center)
                        check(glassPixel != pixel)
                        glassPixel = pixel
                        check(alpha(0, 0) > 200 && alpha(r - 4, 0) > 100) {
                            "$material ${dp}dp center=${alpha(0, 0)} edge=${alpha(r - 4, 0)} " +
                                "span=${(-r..r).filter { alpha(it, 0) > 100 }.let { it.firstOrNull() to it.lastOrNull() }}"
                        }
                        check(alpha(r + 3, 0) == 0 && alpha(r - 2, r - 2) == 0)
                        check(result.getPixel(center - r / 2, center) != result.getPixel(center + r / 2, center))
                    } finally { result.recycle() }
                }
            }
        } finally {
            lens.release(left)
            frame.node.discardDisplayList()
            input.recycle()
        }
        return 13
    }

    fun refresh() {
        val config = SystemUiGlass.config
        val wasActive = active
        active = enabled(config)
        if (!active && !wasActive) return
        slots.forEach { (image, slot) ->
            if (!active || !SystemUiWake.ready ||
                SystemUiScope.mode(image) != SystemUiScope.Mode.KEYGUARD) slot.drop(image)
            slot.failed = false
            image.invalidate()
        }
    }

    fun draw(image: ImageView, canvas: Canvas) {
        if (!active || !SystemUiWake.ready || !canvas.isHardwareAccelerated) return
        val slot = slots[image] ?: return
        val config = SystemUiGlass.config ?: return
        if (!config.usesLockShortcutGlass || slot.failed || image.drawable == null || !image.isAttachedToWindow) return
        runCatching {
            if (SystemUiScope.mode(image) != SystemUiScope.Mode.KEYGUARD) return
            val scene = slot.scene ?: SystemUiGlass.sceneFor(image).also { slot.scene = it }
            val frame = scene.frame(image) ?: return
            val glass = slot.glass ?: LockShortcutGlass().also { slot.glass = it }
            glass.draw(image, canvas, frame, config)
        }.onFailure {
            slot.failed = true
            slot.drop(image)
            SystemUiGlass.diagnostic("keyguard shortcut glass: ${it.javaClass.simpleName}: ${it.message}")
        }
    }
}
