package io.github.offlineglass.hook.adapters.systemui

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.util.WeakHashMap

/** Long press runs in its own window. The root supplies PassBlur, while the sibling
 * shade_background is a consumer with a separately animated dim and blend. */
internal object SystemUiNotificationModal {
    private const val PACKAGE = "com.android.systemui.statusbar.notification"
    private class Owner(val type: Class<*>, val row: Field, val normal: Field, val menu: Field) {
        fun rowHost(background: View): View? {
            val parent = background.parent as? View ?: return null
            val host = parent.parent as? View ?: return null
            if (!type.isInstance(host) || row.get(host) !== parent || normal.get(parent) !== background) return null
            return host
        }
        fun menuHost(item: ViewGroup): View? {
            val parent = item.parent as? ViewGroup ?: return null
            val host = parent.parent as? View ?: return null
            return host.takeIf { type.isInstance(it) && menu.get(it) === parent }
        }
    }
    private var owner: Owner? = null
    private val sources = WeakHashMap<View, Source>()

    // The wrapper intercepts outside taps across the whole window. Only its
    // current dialog child owns a material, even while the menu is fading out.
    private class DialogOwner(val type: Class<*>, val dialog: Field, val container: Field) {
        fun host(card: ViewGroup): View? {
            val wrapper = card.parent as? FrameLayout ?: return null
            val host = wrapper.parent as? View ?: return null
            return host.takeIf {
                type.isInstance(it) && container.get(it) === wrapper && dialog.get(it) === card
            }
        }
    }

    class Source(root: View) {
        private val window = WeakReference(root)
        private var active: Boolean? = null
        fun refresh() { active = null }

        // show() may set the background mode after attaching the row. Read it once
        // on the first draw, shared by all the controls in this window.
        fun provider(): View? {
            val root = window.get() ?: return null
            if (!root.isAttachedToWindow) return null
            if (active == null) active = SystemUiGlass.hasBackgroundBlur(root)
            return if (active == true) root else null
        }
    }

    private val layout = Layout { view ->
        if (view.id == View.NO_ID) null else runCatching { view.resources.getResourceEntryName(view.id) }.getOrNull()
    }

    private class Layout(private val name: (View) -> String?) {
        fun window(host: View) = (host.parent as? FrameLayout)?.takeIf { content(it) === host }

        fun content(root: FrameLayout): View? {
            if (root.childCount !in 2..8) return null
            var shade = false
            var host: View? = null
            for (i in 0 until root.childCount) {
                val child = root.getChildAt(i)
                when (name(child)) {
                    "shade_background" -> if (shade) return null else shade = true
                    "modal_window_view" -> if (host != null || !shade) return null else host = child
                }
            }
            return host
        }

        fun icon(item: ViewGroup): ImageView? {
            if (item.childCount !in 2..6) return null
            var icon: ImageView? = null
            var title = false
            for (index in 0 until item.childCount) {
                val child = item.getChildAt(index)
                when (name(child)) {
                    "modal_menu_icon" -> {
                        if (icon != null || child !is ImageView) return null
                        icon = child
                    }
                    "modal_menu_title" -> {
                        if (title || child !is TextView) return null
                        title = true
                    }
                }
            }
            // Flip-screen text-only items inflate the same layout without an icon.
            return icon?.takeIf { title && it.drawable != null }
        }

        fun actions(card: ViewGroup): Pair<TextView, TextView>? {
            if (card.childCount !in 2..12) return null
            var title = false
            var buttons: ViewGroup? = null
            for (i in 0 until card.childCount) {
                val child = card.getChildAt(i)
                when (name(child)) {
                    "modal_dialog_title" -> {
                        if (title || child !is TextView) return null
                        title = true
                    }
                    "modal_dialog_button_container" -> {
                        if (buttons != null || child !is ViewGroup) return null
                        buttons = child
                    }
                }
            }
            if (!title || buttons == null || buttons.childCount !in 2..5) return null
            var negative: TextView? = null
            var positive: TextView? = null
            for (i in 0 until buttons.childCount) {
                val child = buttons.getChildAt(i)
                when (name(child)) {
                    "modal_dialog_negative_button" -> {
                        if (negative != null || child !is TextView) return null
                        negative = child
                    }
                    "modal_dialog_positive_button" -> {
                        if (positive != null || child !is TextView) return null
                        positive = child
                    }
                }
            }
            return Pair(negative ?: return null, positive ?: return null)
        }
    }

    private fun source(host: View): Source? {
        val root = layout.window(host) ?: return null
        return sources.getOrPut(root) { Source(root) }.also { it.refresh() }
    }

    // Called only at attachment. The temporary measurement row can be removed
    // and re-added before the first frame, and is also reused outside the modal.
    fun rowSource(background: View): Source? = owner?.rowHost(background)?.let(::source)

    private val attachment = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            val item = v.parent as? ViewGroup ?: return
            val host = owner?.menuHost(item) ?: return
            if (layout.icon(item) !== v) return
            SystemUiGlass.modalSurface(v, source(host) ?: return)
        }
        override fun onViewDetachedFromWindow(v: View) = Unit
    }

    private fun installDialog(loader: ClassLoader, host: Class<*>) {
        val owner = DialogOwner(host,
            host.getField("mModalDialog").apply { require(type == View::class.java) },
            host.getField("mDialogContainer").apply { require(type == FrameLayout::class.java) })
        val binder = loader.loadClass("$PACKAGE.style.view.ModalDialogViewBinder")
        val state = loader.loadClass("$PACKAGE.style.domain.NotificationMaterialStateInteractor")
        val bind = SystemUiMemberContract.unique(binder, "bind", Void.TYPE, View::class.java, state)
        require(Modifier.isStatic(bind.modifiers))
        val listener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                val card = v as? ViewGroup ?: return
                runCatching {
                    val window = owner.host(card) ?: return
                    val (negative, positive) = layout.actions(card) ?: return
                    val shared = source(window) ?: return
                    val res = card.resources
                    fun radius(name: String): Float? {
                        val id = res.getIdentifier(name, "dimen", "com.android.systemui")
                        return if (id == 0) null else res.getDimensionPixelSize(id).toFloat()
                    }
                    val outer = radius("notification_item_bg_radius") ?: return
                    SystemUiGlass.modalSurface(card, shared, outer)
                    val inner = radius("notification_modal_dialog_button_radius") ?: return
                    SystemUiGlass.modalSurface(negative, shared, inner, 0x1effffff)
                    // Keep the native action emphasis. If the theme no longer
                    // supplies a solid color leave this button entirely native.
                    val id = res.getIdentifier("modal_dialog_confirm_btn_bg", "drawable", "com.android.systemui")
                    if (id == 0) return
                    val fill = card.context.getDrawable(id) as? android.graphics.drawable.GradientDrawable
                    val color = fill?.color?.defaultColor ?: return
                    SystemUiGlass.modalSurface(positive, shared, inner,
                        (color and 0xffffff) or ((color ushr 24).coerceAtMost(216) shl 24))
                }.onFailure { SystemUiGlass.diagnostic("modal dialog attachment: ${it.message}") }
            }
            override fun onViewDetachedFromWindow(v: View) = Unit
        }
        // bind precedes show(), so the card has no parent at bind time.
        XposedBridge.hookMethod(bind, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (p.hasThrowable()) return
                val card = p.args[0] as? ViewGroup ?: return
                card.removeOnAttachStateChangeListener(listener)
                card.addOnAttachStateChangeListener(listener)
                if (card.isAttachedToWindow) listener.onViewAttachedToWindow(card)
            }
        })
    }

    fun install(loader: ClassLoader, row: Class<*>, normal: Field) {
        val host = loader.loadClass("$PACKAGE.modal.ModalWindowView").asSubclass(FrameLayout::class.java)
        val modalRow = host.getField("mModalRow").apply { require(type == row) }
        val menu = host.getField("mMenuView").apply { require(View::class.java.isAssignableFrom(type)) }
        owner = Owner(host, modalRow, normal, menu)
        runCatching { installDialog(loader, host) }
            .onFailure { SystemUiGlass.diagnostic("modal dialog contract: ${it.message}") }

        // The manager calls this for show/exit only. Its per-frame setBlurRatio
        // changes the scale on the same node and needs no callback.
        runCatching {
            val entry = loader.loadClass("$PACKAGE.collection.NotificationEntry")
            val current = host.getField("mEntry").apply { require(type == entry) }
            val original = entry.getField("row").apply { require(type == row) }
            val blur = loader.loadClass("$PACKAGE.utils.BlurUtilsImpl")
            val apply = SystemUiMemberContract.unique(blur, "applyModalContainerBlur", Void.TYPE,
                Float::class.javaPrimitiveType, View::class.java)
            XposedBridge.hookMethod(apply, object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    val root = p.args[1] as? FrameLayout ?: return
                    val progress = p.args[0] as Float
                    // Let all original zero-radius cleanup writes pass through.
                    if (progress <= 0f) {
                        SystemUiBlur.endNotificationModal(root)
                        return
                    }
                    // show() may run before individual children receive their attach callbacks.
                    val target = layout.content(root) ?: return
                    if (!host.isInstance(target) || (modalRow.get(target) as? View)?.parent !== target) return
                    val model = current.get(target) ?: return
                    val origin = original.get(model) as? View ?: return
                    SystemUiBlur.beginNotificationModal(root, origin, progress)
                }

                override fun afterHookedMethod(p: MethodHookParam) {
                    if (p.hasThrowable()) SystemUiBlur.endNotificationModal(p.args[1] as? View ?: return)
                    sources[p.args[1]]?.refresh()
                }
            })
        }.onFailure { SystemUiGlass.diagnostic("modal blur lifecycle: ${it.message}") }

        // The native binder runs for every new menu item, including an in-place
        // rebuild. It can run before the menu itself has a parent.
        val binder = loader.loadClass("$PACKAGE.style.view.NotificationMenuViewBinder")
        val item = loader.loadClass("com.android.systemui.plugins.statusbar.NotificationMenuRowPlugin\$MenuItem")
        val type = loader.loadClass("com.miui.systemui.material.NotificationViewType")
        val state = loader.loadClass("$PACKAGE.style.domain.NotificationMaterialStateInteractor")
        val getView = SystemUiMemberContract.unique(item, "getMenuView", View::class.java)
        val bind = SystemUiMemberContract.unique(binder, "bind", Void.TYPE, item, type, state)
        require(Modifier.isStatic(bind.modifiers) && item.isInterface)
        XposedBridge.hookMethod(bind, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (p.hasThrowable()) return
                val content = getView.invoke(p.args[0]) as? ViewGroup ?: return
                val button = layout.icon(content) ?: return
                button.removeOnAttachStateChangeListener(attachment)
                button.addOnAttachStateChangeListener(attachment)
                if (button.isAttachedToWindow) attachment.onViewAttachedToWindow(button)
            }
        })
    }

    /** Isolated views, no SystemUI classes, screen reads or real notifications. */
    fun verify(context: android.content.Context): Int {
        class Row : FrameLayout(context) {
            @JvmField val surface = View(context)
        }
        class Host : FrameLayout(context) {
            @JvmField var current = Row()
            @JvmField var actions: View = FrameLayout(context)
            @JvmField var dialog: View? = null
            @JvmField var container = FrameLayout(context)
        }
        val contract = Owner(Host::class.java, Host::class.java.getField("current"),
            Row::class.java.getField("surface"), Host::class.java.getField("actions"))
        val fixture = Layout { it.tag as? String }
        val root = FrameLayout(context)
        val host = Host().apply { tag = "modal_window_view" }
        val shade = View(context).apply { tag = "shade_background" }
        root.addView(shade)
        root.addView(host)
        val row = host.current
        host.addView(row)
        row.addView(row.surface)
        val dimmed = View(context)
        row.addView(dimmed)
        check(fixture.window(host) === root && contract.rowHost(row.surface) === host)
        check(contract.rowHost(dimmed) == null)
        host.current = Row()
        check(contract.rowHost(row.surface) == null)
        host.removeView(row)
        host.current = row
        root.addView(row)
        check(contract.rowHost(row.surface) == null)
        root.removeView(row)
        host.addView(row)
        check(contract.rowHost(row.surface) === host)
        val menu = host.actions as ViewGroup
        host.addView(menu)
        val item = FrameLayout(context)
        menu.addView(item)
        val title = TextView(context).apply { tag = "modal_menu_title" }
        val button = object : ImageView(context) {}.apply { tag = "modal_menu_icon" }
        item.addView(title)
        item.addView(button)
        check(fixture.icon(item) == null)
        button.setImageDrawable(android.graphics.drawable.ColorDrawable(-1))
        check(fixture.icon(item) === button && contract.menuHost(item) === host)
        val duplicate = ImageView(context).apply { tag = button.tag }
        item.addView(duplicate)
        check(fixture.icon(item) == null)
        item.removeView(duplicate)
        item.removeView(title)
        check(fixture.icon(item) == null)
        item.addView(title)
        val replacement = FrameLayout(context)
        host.addView(replacement)
        host.actions = replacement
        check(contract.menuHost(item) == null)
        menu.removeView(item)
        replacement.addView(item)
        check(contract.menuHost(item) === host && fixture.icon(item) === button)
        val dialogOwner = DialogOwner(Host::class.java, Host::class.java.getField("dialog"),
            Host::class.java.getField("container"))
        val card = object : FrameLayout(context) {}
        val controls = FrameLayout(context).apply { tag = "modal_dialog_button_container" }
        val cancel = TextView(context).apply { tag = "modal_dialog_negative_button" }
        val confirm = object : TextView(context) {}.apply { tag = "modal_dialog_positive_button" }
        controls.addView(cancel)
        controls.addView(View(context))
        controls.addView(confirm)
        card.addView(TextView(context).apply { tag = "modal_dialog_title" })
        card.addView(controls)
        host.addView(host.container)
        host.container.addView(card)
        check(dialogOwner.host(card) == null)
        host.dialog = card
        check(dialogOwner.host(card) === host && fixture.actions(card) == (cancel to confirm))
        check(dialogOwner.host(host.container) == null && fixture.actions(host.container) == null)
        controls.addView(TextView(context).apply { tag = confirm.tag })
        check(fixture.actions(card) == null)
        controls.removeViewAt(controls.childCount - 1)
        controls.removeView(cancel)
        check(fixture.actions(card) == null)
        controls.addView(cancel)
        val previous = host.container
        host.container = FrameLayout(context)
        check(dialogOwner.host(card) == null)
        previous.removeView(card)
        host.addView(host.container)
        host.container.addView(card)
        check(dialogOwner.host(card) === host && fixture.actions(card) == (cancel to confirm))
        root.addView(View(context).apply { tag = shade.tag })
        check(fixture.window(host) == null)
        root.removeViewAt(root.childCount - 1)
        root.removeView(shade)
        check(fixture.window(host) == null)
        return 20
    }
}
