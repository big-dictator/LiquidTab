package io.github.offlineglass.hook.adapters.wechat

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.WeakHashMap

/** Keep native rows attached behind the header and composer without changing the scroll viewport. */
internal class WeChatMessageDrawRange private constructor(
    private val viewport: ViewGroup,
    private val getManager: Method,
    private val managerType: Class<*>,
    private val field: Field,
    private val axisType: Class<*>,
    private var helper: Any?,
) : View.OnLayoutChangeListener {
    private class Range(var bottom: Int = 0, var top: Int = 0, var recycling: Int = 0)
    private val range = Range()
    private val position = IntArray(2)
    private val active get() = range.bottom > 0 || range.top > 0
    private val refill = Runnable {
        if (active && viewport.isAttachedToWindow && !viewport.isLayoutRequested) viewport.requestLayout()
    }

    fun update(pixels: Int, header: Int) {
        // The pull-to-load container can scroll independently of the header.
        val top = if (header > 0) {
            viewport.getLocationInWindow(position)
            position[1].coerceIn(0, header * 2)
        } else 0
        if (pixels == range.bottom && top == range.top) return
        val previous = active
        range.bottom = pixels
        range.top = top
        if (!active) {
            viewport.removeOnLayoutChangeListener(this)
            helper?.let(ranges::remove)
        } else if (!previous) {
            viewport.addOnLayoutChangeListener(this)
            refreshHelper()
            helper?.let { ranges[it] = range }
        }
        // Scrolling already fills from the latest range. A stationary list
        // also needs a fill after its composer/panel finishes changing size.
        viewport.removeCallbacks(refill)
        if (active) {
            if (!previous) viewport.postOnAnimation(refill) else viewport.postDelayed(refill, 64L)
        }
    }

    override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
        if (refreshHelper() && helper != null) viewport.postOnAnimation(refill)
    }

    private fun refreshHelper(): Boolean {
        val manager = getManager.invoke(viewport)
        val current = if (manager?.javaClass == managerType) field.get(manager)?.takeIf(axisType::isInstance) else null
        if (current === helper) return false
        helper?.let(ranges::remove)
        helper = current
        current?.let { ranges[it] = range }
        return true
    }

    companion object {
        private val ranges = WeakHashMap<Any, Range>()
        private val bindings = HashMap<Class<*>, Field?>()

        fun bind(viewport: ViewGroup): WeChatMessageDrawRange? {
            val getManager = runCatching { viewport.javaClass.getMethod("getLayoutManager") }.getOrNull() ?: return null
            val manager = getManager.invoke(viewport) ?: return null
            val type = manager.javaClass
            if (type.name != "com.tencent.mm.ui.chatting.layoutmanager.ChattingLinearLayoutManager") return null
            if (!bindings.containsKey(type)) {
                bindings[type] = runCatching { resolve(viewport.context, type, manager) }
                    .onFailure { XposedBridge.log("WeChat message draw range unavailable: ${it.message}") }.getOrNull()
            }
            val field = bindings[type] ?: return null
            val helper = field.get(manager) ?: return null
            return WeChatMessageDrawRange(viewport, getManager, type, field, helper.javaClass, helper)
        }

        private fun resolve(context: Context, type: Class<*>, manager: Any): Field {
            val linear = checkNotNull(type.superclass)
            check(linear.name == "androidx.recyclerview.widget.LinearLayoutManager")
            val base = checkNotNull(linear.superclass)
            val field = linear.declaredFields.single { f ->
                Modifier.isAbstract(f.type.modifiers) && f.type.declaredMethods.any { method ->
                    Modifier.isStatic(method.modifiers) && method.returnType == f.type &&
                        method.parameterTypes.contentEquals(arrayOf(base, Int::class.javaPrimitiveType))
                }
            }.apply { isAccessible = true }
            val vertical = checkNotNull(field.get(manager)).javaClass
            // Identify the two accessors by their actual geometry on an isolated
            // vertical manager. All other metrics (including end-after-padding)
            // must keep returning their native values.
            val recycler = checkNotNull(type.classLoader).loadClass("androidx.recyclerview.widget.RecyclerView")
            val sample = recycler.getConstructor(Context::class.java, AttributeSet::class.java)
                .newInstance(context, null) as ViewGroup
            val probe = linear.getConstructor(Context::class.java).newInstance(context)
            recycler.getMethod("setLayoutManager", base).invoke(sample, probe)
            val axis = checkNotNull(field.get(probe))
            check(axis.javaClass == vertical)
            val accessors = field.type.declaredMethods.filter {
                Modifier.isAbstract(it.modifiers) && it.parameterCount == 0 && it.returnType == Int::class.javaPrimitiveType
            }.map { vertical.getDeclaredMethod(it.name).apply { isAccessible = true } }
            val measure = base.getMethod("setMeasureSpecs", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            fun measureSample(height: Int, bottom: Int): List<Int> {
                sample.setPadding(3, 7, 11, bottom)
                measure.invoke(probe, View.MeasureSpec.makeMeasureSpec(101, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                return accessors.map { it.invoke(axis) as Int }
            }
            val first = measureSample(251, 17)
            val second = measureSample(307, 23)
            fun matching(a: Int, b: Int) = accessors.indices.single { first[it] == a && second[it] == b }
            val end = accessors[matching(251, 307)]
            val endPadding = accessors[matching(17, 23)]
            matching(251 - 17, 307 - 23) // Verify a separate native scroll edge.

            val scroll = linear.declaredMethods.single { it.name == "scrollVerticallyBy" && it.parameterCount == 3 }
            val (_, recyclerType, state) = scroll.parameterTypes
            val fill = linear.declaredMethods.single {
                val p = it.parameterTypes
                it.returnType == Int::class.javaPrimitiveType && p.size == 4 &&
                    p[0] == recyclerType && p[2] == state && p[3] == Boolean::class.javaPrimitiveType
            }
            val callers = listOf(linear.getDeclaredMethod("onLayoutChildren", recyclerType, state),
                linear.declaredMethods.single { it.returnType == Void.TYPE && it.parameterTypes.contentEquals(
                    arrayOf(Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType, state)) },
                linear.declaredMethods.single { it.returnType == Void.TYPE && it.parameterTypes.contentEquals(
                    arrayOf(recyclerType, fill.parameterTypes[1])) })
            callers.forEach { XposedBridge.framework().deoptimize(it) }
            val extend = object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val extra = ranges[param.thisObject]?.bottom ?: return
                    val native = param.result as? Int ?: return
                    param.result = native + extra
                }
            }
            val hook = XposedBridge.hookMethod(endPadding, extend)
            try {
                XposedBridge.hookMethod(end, extend)
            } catch (error: Throwable) {
                hook.unhook()
                throw error
            }
            runCatching {
                // During forward scrolling the recycler compares decorated row ends
                // against a local offset, never consulting the viewport start.
                val recycle = callers.last()
                val child = View(context).apply {
                    layoutParams = linear.getMethod("generateDefaultLayoutParams").invoke(probe) as ViewGroup.LayoutParams
                }
                val childEnd = field.type.declaredMethods.filter {
                    Modifier.isAbstract(it.modifiers) && it.returnType == Int::class.javaPrimitiveType &&
                        it.parameterTypes.contentEquals(arrayOf(View::class.java))
                }.map { vertical.getDeclaredMethod(it.name, View::class.java).apply { isAccessible = true } }
                    .single { method ->
                        // Only the decorated end includes the margin but ignores translation.
                        fun matches(y: Int, margin: Int): Boolean {
                            (child.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin = margin
                            child.layout(2, 19, 71, y)
                            child.translationY = 13f
                            return method.invoke(axis, child) == y + margin
                        }
                        matches(83, 5) && matches(127, 9)
                    }
                val extraSpace = linear.declaredMethods.single { method ->
                    !Modifier.isStatic(method.modifiers) && !Modifier.isFinal(method.modifiers) &&
                        method.returnType == Int::class.javaPrimitiveType &&
                        method.parameterTypes.contentEquals(arrayOf(state)) &&
                        base.methods.none { it.name == method.name && it.parameterTypes.contentEquals(method.parameterTypes) }
                }
                XposedBridge.framework().deoptimize(fill)
                val hooks = ArrayList<XC_MethodHook.Unhook>()
                try {
                    hooks += XposedBridge.hookMethod(recycle, object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            ranges[field.get(param.thisObject)]?.let { it.recycling++ }
                        }
                        override fun afterHookedMethod(param: MethodHookParam) {
                            ranges[field.get(param.thisObject)]?.let { it.recycling-- }
                        }
                    })
                    hooks += XposedBridge.hookMethod(childEnd, object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            val range = ranges[param.thisObject] ?: return
                            if (range.recycling <= 0 || range.top <= 0) return
                            val endY = param.result as? Int ?: return
                            param.result = endY + range.top
                        }
                    })
                    // Refill the leading edge when reversing direction or relaying out.
                    hooks += XposedBridge.hookMethod(extraSpace, object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            val range = ranges[field.get(param.thisObject)] ?: return
                            val native = param.result as? Int ?: return
                            if (range.top > native) param.result = range.top
                        }
                    })
                } catch (error: Throwable) {
                    hooks.forEach { it.unhook() }
                    throw error
                }
            }.onFailure { XposedBridge.log("WeChat header draw range unavailable: ${it.message}") }
            return field
        }
    }
}
