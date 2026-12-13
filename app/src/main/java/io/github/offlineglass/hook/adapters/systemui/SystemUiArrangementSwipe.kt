package io.github.offlineglass.hook.adapters.systemui

import android.view.View
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.ref.WeakReference
import java.lang.reflect.InvocationTargetException
import java.util.WeakHashMap

/** Supplies the placed grid row to the native horizontal shade-switch animation. */
internal object SystemUiArrangementSwipe {
    private class Placement(parent: View, adapter: Any, val row: Int) {
        val parent = WeakReference(parent)
        val adapter = WeakReference(adapter)
    }

    private val rows = WeakHashMap<View, Placement>()

    fun place(view: View, parent: View, adapter: Any, row: Int?) {
        if (row != null) rows[view] = Placement(parent, adapter, row) else rows.remove(view)
    }

    fun clear(view: View) { rows.remove(view) }

    fun install(loader: ClassLoader, handles: MutableList<XC_MethodHook.Unhook>) = runCatching {
        val prefix = "miui.systemui.controlcenter.panel.main"
        val adapter = loader.loadClass("$prefix.recyclerview.MainPanelAdapter")
        val holder = loader.loadClass("$prefix.recyclerview.MainPanelItemViewHolder")
        val content = loader.loadClass("$prefix.MainPanelContent")
        val animator = loader.loadClass("$prefix.anim.SpreadRowsAnimator")
        val animatorField = adapter.declaredFields.single { it.type == animator }.apply { isAccessible = true }
        val view = holder.getField("itemView").apply { require(type == View::class.java) }
        val update = SystemUiMemberContract.unique(adapter, "updateSpread", Void.TYPE, holder)
        val getOwner = SystemUiMemberContract.unique(holder, "getOwner", content)
        val offsets = SystemUiMemberContract.unique(animator, "getSlideTransXValues", FloatArray::class.java)
        val float = Float::class.javaPrimitiveType
        val scale = SystemUiMemberContract.unique(animator, "getScaleFactor", float)
        val apply = SystemUiMemberContract.unique(content, "onSpreadChange", Void.TYPE, holder, float, float)
        handles += XposedBridge.hookMethod(update, object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                if (rows.isEmpty()) return
                val item = p.args[0]
                val child = view.get(item) as? View ?: return
                val placement = rows[child] ?: return
                val parent = placement.parent.get() ?: return
                if (child.parent !== parent || placement.adapter.get() !== p.thisObject) return
                val owner = getOwner.invoke(item) ?: return
                val motion = animatorField.get(p.thisObject) ?: return
                val values = offsets.invoke(motion) as? FloatArray ?: return
                if (values.isEmpty()) return
                val factor = scale.invoke(motion) as Float
                val offset = values[placement.row.coerceIn(0, values.lastIndex)]
                // Dispatch through the original owner, including any native content-specific behavior.
                try {
                    apply.invoke(owner, item, factor, offset)
                    p.result = null
                } catch (e: InvocationTargetException) {
                    p.throwable = e.targetException
                }
            }
        })
        SystemUiGlass.diagnostic("custom control center horizontal animation rows bound")
    }.onFailure { SystemUiGlass.diagnostic("custom control center animation rows: ${it.message}") }
}
