package io.github.offlineglass.hook.adapters.personalassistant

import android.appwidget.AppWidgetHostView
import android.view.View
import android.view.ViewGroup
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.ref.WeakReference
import java.lang.reflect.Modifier

/** Chooses the render node that can read the scene behind a native widget card. */
internal class AssistantWidgetMaterialOwner(private val loader: ClassLoader) {
    class Card(view: ViewGroup, warm: ViewGroup) {
        private val owner = WeakReference(view)
        val warmTarget = WeakReference(warm)
        fun backdropTarget(): ViewGroup? = owner.get()
    }
    private fun group(name: String) =
        Class.forName("${AssistantGlass.PACKAGE}.$name", false, loader).asSubclass(ViewGroup::class.java)

    private val pageType = group("core.view.WidgetCardView")
    private val stackType = runCatching { group("homepage.stack.StackHostView") }.getOrNull()
    private val loopType = runCatching { group("homepage.stack.StackLoopView") }.getOrNull()
    private val mamlType = runCatching { group("core.view.MaMlHostView") }.getOrNull()

    private val getHost = pageType.methods.single {
        it.name == "getHostView" && it.parameterCount == 0 && !it.isBridge &&
            !Modifier.isStatic(it.modifiers) && it.returnType.isInterface
    }
    private val getLoop = stackType?.methods?.singleOrNull {
        it.name == "getStackLoopView" && it.parameterCount == 0 && !it.isBridge &&
            !Modifier.isStatic(it.modifiers) && it.returnType == loopType
    }
    private var loopId = View.NO_ID

    fun isCard(view: View): Boolean = pageType.isInstance(view)

    fun observeEditorLayout() {
        val grid = group("homepage.stack.view.StackGridContainer")
        val editor = group("homepage.stack.view.StackExpandLayer")
        val getGrid = editor.getMethod("getContentContainer").also { require(it.returnType == grid) }
        val bounds = Array(4) { Int::class.javaPrimitiveType!! }
        val base = group("core.view.BaseWidgetCardView")
        require(base.isAssignableFrom(pageType))
        val frame = base.getDeclaredMethod("setFrame", *bounds)
        val direct = base.getDeclaredMethod("superSetFrame", *bounds)
        require(listOf(frame, direct, pageType.getDeclaredMethod("setFrame", *bounds)).all {
            !Modifier.isStatic(it.modifiers) && it.returnType == Boolean::class.javaPrimitiveType
        })
        XposedBridge.hookMethod(frame, object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                val page = p.thisObject as View
                val parent = page.parent as? ViewGroup ?: return
                if (!grid.isInstance(parent) || !isCard(page) || !AssistantGlass.usesLiquidBackdrops() ||
                    !AssistantGlass.inOverlay(page)) return
                val host = getHost.invoke(page) as? View ?: return
                if (host.parent !== page) return
                var ancestor: View? = parent
                repeat(12) {
                    val view = ancestor ?: return
                    if (editor.isInstance(view)) {
                        // Match the native inner-card branch even during item metadata replacement.
                        // Ordinary cell layout starts a second position spring and posts an XY reset.
                        if (getGrid.invoke(view) === parent) p.result = direct.invoke(page, *p.args)
                        return
                    }
                    ancestor = view.parent as? View
                }
            }
        })
    }

    fun observeStackOrder(rebind: (View) -> Unit) {
        val loop = loopType ?: return
        val bool = Boolean::class.javaPrimitiveType!!
        val change = loop.getDeclaredMethod("onCardOrderChanged", bool, bool)
        require(change.returnType == Void.TYPE && !Modifier.isStatic(change.modifiers))
        XposedBridge.hookMethod(change, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (p.hasThrowable() || !AssistantGlass.onMain() || !AssistantGlass.usesLiquidBackdrops()) return
                val owner = p.thisObject as ViewGroup
                val stack = owner.parent as? ViewGroup ?: return
                if (stackType?.isInstance(stack) != true || getLoop?.invoke(stack) !== owner ||
                    !AssistantGlass.inOverlay(owner)) return
                // detachViewFromParent/attachViewToParent reorder render nodes without a
                // window attach callback. Reconcile only the live pages of this stack.
                for (index in 0 until owner.childCount) {
                    val page = owner.getChildAt(index)
                    if (!isCard(page)) continue
                    val host = getHost.invoke(page) as? View ?: continue
                    if (host.parent === page) rebind(host)
                }
                owner.invalidate()
            }
        })
    }

    fun cardFor(host: View): Card? {
        val page = host.parent as? ViewGroup ?: return null
        if (!isCard(page) || !AssistantGlass.inOverlay(page)) return null
        if (host !is AppWidgetHostView && mamlType?.isInstance(host) != true) return null
        // Replacements briefly have two children; only the native getter identifies the active host.
        if (getHost.invoke(page) !== host) return null
        val loop = page.parent as? ViewGroup ?: return null
        // The native edit grid, loop and transition layer all move the same page.
        // Alpha, caching and temporary reparenting must never move its material to its child.
        if (loopType?.isInstance(loop) != true) return Card(page, page)
        val stack = loop.parent as? ViewGroup ?: return null
        if (stackType?.isInstance(stack) != true || getLoop?.invoke(stack) !== loop) return null
        if (loopId == View.NO_ID) loopId = loop.resources.getIdentifier("stack_card", "id", AssistantGlass.PACKAGE)
        if (loopId == 0 || loop.id != loopId) return null
        val outer = stack.parent as? ViewGroup
        return Card(page, outer?.takeIf { isCard(it) && getHost.invoke(it) === stack } ?: page)
    }
}
