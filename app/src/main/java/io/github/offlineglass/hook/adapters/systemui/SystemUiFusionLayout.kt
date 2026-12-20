package io.github.offlineglass.hook.adapters.systemui

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import io.github.offlineglass.BuildConfig
import io.github.offlineglass.config.ControlCenterExpandedCardMetrics
import io.github.offlineglass.config.ControlCenterLayout
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.ref.WeakReference
import java.lang.reflect.ParameterizedType
import java.lang.reflect.WildcardType
import java.util.IdentityHashMap
import java.util.WeakHashMap
import kotlin.math.roundToInt

/** Keeps the plugin's device holders and click handlers while adapting the entry card's available space. */
internal object SystemUiFusionLayout {
    private const val PREFIX = "miui.systemui.controlcenter.panel.main.devicecenter"
    private const val PLUGIN = "miui.systemui.plugin"
    private data class Entry(val list: WeakReference<ViewGroup>, val nativeHeight: Int,
        val metrics: ControlCenterExpandedCardMetrics?,
        var size: ControlCenterLayout.Control? = null, var pendingRefresh: Boolean = false, var twoRows: Boolean = false,
        var appliedHeight: Int = 0, var appliedRadius: Float? = null, var nativeExpandable: Boolean = false,
        var restoreNativeMode: Boolean = false)
    private val entries = WeakHashMap<View, Entry>()
    private data class Circle(val background: WeakReference<View>, val more: Boolean)
    private val circlesByHolder = WeakHashMap<View, Circle>()
    private val adapters = WeakHashMap<Any, WeakReference<Any>>()
    private val layouts = WeakHashMap<Class<*>, Binding>()
    private val previewModes = WeakHashMap<View, Boolean>()
    private var previewCount = 0

    fun available(loader: ClassLoader?) = layouts.keys.any { it.classLoader === loader }
    fun isExpanded(view: View): Boolean = entries[view]?.let {
        val metrics = it.metrics ?: return@let false
        it.twoRows && it.size == null && view.height >= metrics.fusionHeight - 1
    } == true

    fun expandedMetrics(view: View) = entries[view]?.metrics?.takeIf { isExpanded(view) }

    fun previewEnabled(loader: ClassLoader?) = previewCount > 0 &&
        layouts.any { (root, binding) -> root.classLoader === loader && binding.preview != null }

    fun configurePreview(count: Int) {
        if (!BuildConfig.DEBUG_FUSION_TWO_ROWS || count == previewCount) return
        val wasPreviewing = previewCount > 0
        previewCount = count.coerceIn(0, 4)
        for ((root, entry) in entries.toList()) {
            val binding = layouts[root.javaClass] ?: continue
            val list = entry.list.get() ?: continue
            if (binding.preview == null || !list.isAttachedToWindow) continue
            list.post {
                if (list.isAttachedToWindow && list.parent === root) runCatching {
                    val adapter = binding.listAdapter.invoke(list)
                    adapters[adapter]?.get()?.let { binding.scheduleUpdate.invoke(it) }
                }.onFailure { SystemUiGlass.diagnostic("fusion preview refresh: ${it.javaClass.simpleName}") }
            }
        }
        if (wasPreviewing != (previewCount > 0)) SystemUiControlArrangement.refreshFusionPreview()
    }

    fun previewHeight(view: View): Int? {
        if (previewModes[view] != true) return null
        return ControlCenterExpandedCardMetrics.read(view.resources)?.fusionHeight
    }

    private class Binding(loader: ClassLoader) {
        val recycler = loader.loadClass("androidx.recyclerview.widget.RecyclerView")
        val list = loader.loadClass("$PREFIX.entry.DeviceCenterEntryRecyclerView")
        val root = loader.loadClass("$PREFIX.entry.DeviceCenterEntryFrameLayout")
        val holder = loader.loadClass("$PREFIX.entry.DeviceCenterEntryViewHolder")
        val device = loader.loadClass("$PREFIX.devices.DeviceItemViewHolder")
        val more = loader.loadClass("$PREFIX.devices.DetailViewHolder")
        val buttonRoot = loader.loadClass("$PREFIX.customview.CustomRootView")
        val controller = loader.loadClass("$PREFIX.devices.DeviceCenterCardController")
        val adapter = loader.loadClass("androidx.recyclerview.widget.RecyclerView\$Adapter")
        private val manager = loader.loadClass("androidx.recyclerview.widget.RecyclerView\$LayoutManager")
        private val nativeManager = controller.declaredFields.single { manager.isAssignableFrom(it.type) }.type
        private val getManager = recycler.getMethod("getLayoutManager").apply { require(returnType == manager) }
        private val childCount = manager.getMethod("getChildCount").apply { require(returnType == Int::class.javaPrimitiveType) }
        private val child = manager.getMethod("getChildAt", Int::class.javaPrimitiveType)
            .apply { require(returnType == View::class.java) }
        val beforeAnimationSnapshot = recycler.getDeclaredMethod("dispatchLayoutStep3").apply {
            require(java.lang.reflect.Modifier.isPrivate(modifiers) && returnType == Void.TYPE)
        }
        val onLayout = SystemUiMemberContract.unique(recycler, "onLayout", Void.TYPE,
            Boolean::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
        private val info = loader.loadClass("miui.systemui.devicecenter.devices.DeviceInfoWrapper")
        private val data = loader.loadClass("com.miui.circulate.device.api.DeviceInfo")
        val getAdapter = SystemUiMemberContract.unique(controller, "getAdapter", adapter)
        val listAdapter = recycler.getMethod("getAdapter").apply { require(returnType == adapter) }
        val nativeAdapter = controller.declaredFields.single { adapter.isAssignableFrom(it.type) }.type
        val adapterList = SystemUiMemberContract.unique(nativeAdapter, "getRecyclerView", recycler)
        val update = SystemUiMemberContract.unique(controller, "handleUpdateList", Void.TYPE,
            Boolean::class.javaPrimitiveType).apply { isAccessible = true }
        val scheduleUpdate = SystemUiMemberContract.unique(controller, "updateList", Void.TYPE)
            .apply { isAccessible = true }
        val pending = controller.declaredFields.single { field ->
            val element = (field.genericType as? ParameterizedType)?.actualTypeArguments?.singleOrNull()
            field.type == List::class.java && (element == info ||
                (element as? WildcardType)?.upperBounds?.contentEquals(arrayOf(info)) == true)
        }.apply { isAccessible = true }
        private val deviceInfo = SystemUiMemberContract.unique(info, "getDeviceInfo", data)
        private val category = SystemUiMemberContract.unique(data, "getCategory", String::class.java)
        private val nearby = loader.loadClass("com.miui.circulate.device.api.Constant\$DeviceCategory")
            .getField("NEARBY").get(null) as String

        var preview: SystemUiFusionPreviewDevices? = null
            private set

        fun enablePreview(hooks: MutableList<XC_MethodHook.Unhook>) {
            if (BuildConfig.DEBUG_FUSION_TWO_ROWS) runCatching {
                preview = SystemUiFusionPreviewDevices(loader = controller.classLoader, device, info, data, nearby, hooks)
            }.onFailure { SystemUiGlass.diagnostic("fusion preview contract: ${it.message}") }
        }

        fun nearby(item: Any?) = info.isInstance(item) && deviceInfo.invoke(item)?.let { category.invoke(it) == nearby } == true

        fun activeItems(view: ViewGroup): List<View> {
            val layout = getManager.invoke(view) ?: return emptyList()
            if (!nativeManager.isInstance(layout)) return emptyList()
            val count = childCount.invoke(layout) as Int
            if (count !in 1..16) return emptyList()
            return (0 until count).mapNotNull { child.invoke(layout, it) as? View }
                .filter { it.parent === view && it.visibility == View.VISIBLE }
        }
    }

    fun setSize(root: View, control: ControlCenterLayout.Control?) {
        val binding = layouts[root.javaClass] ?: return
        val entry = entries[root] ?: entry(root, binding) ?: return
        val list = entry.list.get() ?: return
        val previous = entry.size
        if (previous == null && control == null) return
        entry.size = control
        if (control != null) {
            entry.twoRows = false
            entry.restoreNativeMode = false
        } else entry.restoreNativeMode = true
        SystemUiControlGeometry.setCompactFusion(root, control?.takeIf { it.fusionSize != null }?.radius)
        val height = control?.height ?: entry.nativeHeight
        if (list.layoutParams.height != height) {
            list.layoutParams.height = height
            list.forceLayout()
            root.forceLayout()
        }
        if (control?.fixedFusionColumns != previous?.fixedFusionColumns && !entry.pendingRefresh) {
            entry.pendingRefresh = true
            list.post {
                entry.pendingRefresh = false
                if (list.isAttachedToWindow && list.parent === root) runCatching {
                    val adapter = binding.listAdapter.invoke(list)
                    adapters[adapter]?.get()?.let { binding.scheduleUpdate.invoke(it) }
                }.onFailure { SystemUiGlass.diagnostic("fusion refresh: ${it.javaClass.simpleName}") }
            }
        }
    }

    private fun entry(root: View, binding: Binding): Entry? {
        if (!binding.root.isInstance(root) || root !is FrameLayout || root.childCount != 1) return null
        val list = root.getChildAt(0) as? ViewGroup ?: return null
        val listId = root.resources.getIdentifier("list", "id", PLUGIN)
        if (!binding.list.isInstance(list) || listId == 0 || list.id != listId) return null
        return Entry(WeakReference(list), list.layoutParams.height, ControlCenterExpandedCardMetrics.read(root.resources))
            .also { state ->
                entries[root] = state
                // The outer panel can resize without laying out its fixed-height
                // RecyclerView again. Only reconcile a missed height change.
                root.addOnLayoutChangeListener { view, _, top, _, bottom, _, _, _, _ ->
                    val height = bottom - top
                    if (height > 0 && height != state.appliedHeight && !state.twoRows) {
                        val child = state.list.get() ?: return@addOnLayoutChangeListener
                        if (child.parent === view && child.isLaidOut) runCatching {
                            arrange(binding, child, view, state)
                        }.onFailure { SystemUiGlass.diagnostic("fusion resize: ${it.javaClass.simpleName}") }
                    }
                }
            }
    }

    fun geometryChanged(root: View) {
        val entry = entries[root] ?: return
        if (entry.twoRows || (entry.size == null && previewCount > 0 && layouts[root.javaClass]?.preview != null)) return
        val list = entry.list.get() ?: return
        if (entry.appliedRadius != null && list.isLaidOut && list.parent === root) runCatching {
            if (entry.appliedRadius != singleRowRadius(root, entry)) list.requestLayout()
        }.onFailure { SystemUiGlass.diagnostic("fusion radius: ${it.javaClass.simpleName}") }
    }

    private fun container(item: View): View? {
        val group = item as? ViewGroup ?: return null
        val child = if (group.childCount == 1) group.getChildAt(0) else return null
        return child.takeIf { it.id != View.NO_ID &&
            it.id == it.resources.getIdentifier("container", "id", PLUGIN) }
    }

    /** The visible device circle is the same view whose bounds the row layout adjusts. */
    fun circleForClick(container: View): View? {
        val item = container.parent as? View ?: return null
        val circle = circlesByHolder[item] ?: return null
        return circle.background.get()?.takeIf { !circle.more && it === container && it.isShown }
    }

    private fun singleRowRadius(root: View, entry: Entry): Float {
        if (entry.size != null || SystemUiGlass.enabled(SystemUiGlass.modeFor(root))) return SystemUiGlass.radius(root)
        val id = root.resources.getIdentifier("control_center_universal_corner_radius", "dimen", PLUGIN)
        return if (id != 0) root.resources.getDimensionPixelSize(id).toFloat() else Float.NaN
    }

    private data class ButtonBounds(val x: Float, val y: Float, val width: Float, val height: Float)

    private fun buttonBounds(item: View, background: View): ButtonBounds {
        // Place the resting circle. A pressed/recycled holder's transient scale must
        // never become the next layout's diameter or change its distance to the edge.
        if (!item.isPressed && !background.isPressed && !item.hasTransientState()) {
            resetRestingScale(item)
            resetRestingScale(background)
        }
        return ButtonBounds(
            item.left + background.left + background.width * .5f,
            item.top + background.top + background.height * .5f,
            background.width.toFloat(), background.height.toFloat(),
        )
    }

    private fun resetRestingScale(view: View) {
        if (view.animation != null || view.hasTransientState() || view.scaleX != view.scaleY ||
            view.scaleX <= 0f || view.scaleX >= 1f) return
        view.scaleX = 1f
        view.scaleY = 1f
    }

    private fun arrange(binding: Binding, list: ViewGroup, root: View, entry: Entry) {
        val width = root.width
        val metrics = entry.metrics.takeIf { entry.twoRows && entry.size == null }
        // Center on the rendered card, not the plugin's nominal row height.
        val height = root.height
        if (width <= 0 || height <= 0) return
        val columns = entry.size?.fixedFusionColumns ?: 4
        val items = binding.activeItems(list)
        val circles = items.mapNotNull { item -> circlesByHolder[item]?.background?.get()
            ?.takeIf { it.parent === item }?.let { item to it } }
        circles.forEach { (item, background) ->
            SystemUiGlass.setFusionButtonBackground(background, columns == 2 && circlesByHolder[item]?.more == false)
        }
        // Only the native device row owns these circles. The empty card and external service keep their own layout.
        if (circles.size != items.size || circles.isEmpty()) return
        val rows = if (metrics == null && !entry.twoRows) mapOf(0 to circles)
        else if (metrics == null) circles.groupBy { it.first.top }.toSortedMap()
        else circles.groupBy { (item, background) ->
            if (list.top + item.top + background.top + background.height * .5f >= height * .5f) 1 else 0
        }.toSortedMap()
        if (circles.any { (_, background) -> background.width <= 0 || background.height <= 0 } ||
            metrics != null && rows.size > 2) return
        val radius = metrics?.radiusLimit ?: singleRowRadius(root, entry)
        if (!radius.isFinite()) return
        entry.appliedHeight = height
        entry.appliedRadius = radius.takeIf { metrics == null }
        for ((rowPosition, row) in rows) {
            val ordered = row.sortedWith(compareBy<Pair<View, View>> { circlesByHolder[it.first]?.more == true }
                .thenBy { it.first.left })
            val bounds = ordered.map { (item, background) -> buttonBounds(item, background) }
            val centers = if (metrics == null) ControlCenterLayout.fusionCenters(width, height, radius,
                bounds.map { it.width * .5f })
            else metrics.buttonCenters(width, bounds.map { it.width },
                singleAtEnd = ordered.size == 1 && circlesByHolder[ordered[0].first]?.more == true)
            ordered.forEachIndexed { index, (item, _) ->
                val button = bounds[index]
                val center = list.left + button.x
                item.offsetLeftAndRight((centers[index] - center).roundToInt())
                if (rows.size == 1 || metrics != null) {
                    val centerY = list.top + button.y
                    val target = if (metrics == null) height * .5f else {
                        val edge = metrics.fusionButtonInset + button.height * .5f
                        if (rowPosition == 0) edge else height - edge
                    }
                    item.offsetTopAndBottom((target - centerY).roundToInt())
                }
            }
        }
    }

    fun install(loader: ClassLoader, handles: MutableList<XC_MethodHook.Unhook>) {
        val hooks = mutableListOf<XC_MethodHook.Unhook>()
        runCatching {
            val binding = Binding(loader)
            binding.enablePreview(hooks)
            val itemCount = SystemUiMemberContract.unique(binding.nativeAdapter, "getItemCount", Int::class.javaPrimitiveType)
            fun updateNativeRows(entry: Entry, list: ViewGroup) {
                val adapter = binding.listAdapter.invoke(list)?.takeIf(binding.nativeAdapter::isInstance) ?: return
                // The native controller chooses its mode from the same list, including More.
                val expanded = entry.size == null && (itemCount.invoke(adapter) as Int) > 4
                if (expanded == entry.twoRows) return
                entry.twoRows = expanded
                (list.parent as? View)?.let { root ->
                    root.invalidateOutline()
                    root.invalidate()
                }
            }
            val item = binding.holder.getField("itemView").apply { require(type == View::class.java) }
            val mode = binding.holder.declaredClasses.single { it.simpleName == "Mode" }
            val twoRows = mode.getField("MODE_2_ROWS").apply { require(type == mode) }.get(null)
            val changeMode = SystemUiMemberContract.unique(binding.holder, "changeMode", Void.TYPE, mode,
                Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
            val measureButton = SystemUiMemberContract.unique(binding.buttonRoot, "onMeasure", Void.TYPE,
                Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            val originalLists = IdentityHashMap<XC_MethodHook.MethodHookParam, List<*>?>()
            hooks += XposedBridge.hookMethod(binding.getAdapter, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (!p.hasThrowable()) p.result?.let { adapters[it] = WeakReference(p.thisObject) }
                }
            })
            hooks += XposedBridge.hookMethod(binding.update, object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    runCatching {
                        val adapter = binding.getAdapter.invoke(p.thisObject)
                        if (!binding.nativeAdapter.isInstance(adapter)) return
                        val list = binding.adapterList.invoke(adapter) as? ViewGroup ?: return
                        val root = list.parent as? View ?: return
                        val entry = entries[root] ?: entry(root, binding) ?: return
                        val columns = entry.size?.fixedFusionColumns
                        val native = binding.pending.get(p.thisObject) as? List<*>
                        val available = when {
                            previewCount > 0 && binding.preview != null ->
                                binding.preview!!.append(root.context, native.orEmpty(), previewCount)
                            else -> native ?: return
                        }
                        entry.nativeExpandable = available.size > 3
                        val selected = if (columns == null) available
                            else ControlCenterLayout.fusionDevices(available, columns, binding::nearby)
                        if (selected === native) return
                        binding.pending.set(p.thisObject, selected)
                        originalLists[p] = native
                    }.onFailure { SystemUiGlass.diagnostic("fusion device list: ${it.javaClass.simpleName}") }
                }

                override fun afterHookedMethod(p: MethodHookParam) {
                    if (originalLists.containsKey(p)) {
                        runCatching { binding.pending.set(p.thisObject, originalLists.remove(p)) }
                            .onFailure { SystemUiGlass.diagnostic("fusion source restore: ${it.javaClass.simpleName}") }
                    }
                }
            })
            hooks += XposedBridge.hookMethod(changeMode, object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    val entry = entries[item.get(p.thisObject) as View] ?: return
                    if (entry.size != null) p.result = null
                    else if (entry.restoreNativeMode) p.args[2] = true
                }

                override fun afterHookedMethod(p: MethodHookParam) {
                    if (p.hasThrowable()) return
                    val root = item.get(p.thisObject) as? View ?: return
                    val entry = entries[root] ?: entry(root, binding) ?: return
                    if (entry.size == null) entry.restoreNativeMode = false
                    val expanded = entry.size == null && p.args[0] === twoRows
                    if (entry.twoRows != expanded) {
                        entry.twoRows = expanded
                        root.invalidateOutline()
                        root.invalidate()
                    }
                    if (expanded && previewCount > 0 && binding.preview != null) {
                        SystemUiGlass.diagnostic("fusion preview: native two-row mode")
                    }
                }
            })
            for ((type, isMore) in listOf(binding.device to false, binding.more to true)) {
                val view = type.getField("itemView").apply { require(this.type == View::class.java) }
                hooks += XposedBridge.hookAllConstructors(type, object : XC_MethodHook() {
                    override fun afterHookedMethod(p: MethodHookParam) {
                        if (p.hasThrowable()) return
                        val itemView = view.get(p.thisObject) as View
                        if (binding.buttonRoot.isInstance(itemView)) {
                            container(itemView)?.let { circlesByHolder[itemView] = Circle(WeakReference(it), isMore) }
                        }
                    }
                })
            }
            hooks += XposedBridge.hookMethod(measureButton, object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    val widthSpec = p.args[0] as Int
                    val button = circlesByHolder[p.thisObject]?.background?.get() ?: return
                    val root = (p.thisObject as View).parent?.parent as? View
                    val params = button.layoutParams
                    val circleWidth = entries[root]?.metrics?.buttonSize
                        ?: ControlCenterExpandedCardMetrics.buttonDiameter(button.resources) ?: return
                    // Set both dimensions before FrameLayout measures the child. Do not
                    // request another pass from inside RecyclerView's layout.
                    params.width = circleWidth
                    params.height = circleWidth
                    if (View.MeasureSpec.getMode(widthSpec) != View.MeasureSpec.AT_MOST) return
                    val available = View.MeasureSpec.getSize(widthSpec)
                    // CustomRootView divides an AT_MOST width by four, even when its fixed-size child is wider.
                    if (circleWidth > available / 4 && circleWidth <= available) {
                        p.args[0] = View.MeasureSpec.makeMeasureSpec(circleWidth, View.MeasureSpec.EXACTLY)
                    }
                }
            })
            hooks += XposedBridge.hookMethod(binding.beforeAnimationSnapshot, object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    if (!binding.list.isInstance(p.thisObject)) return
                    val list = p.thisObject as ViewGroup
                    val root = list.parent as? View ?: return
                    runCatching {
                        val entry = entries[root] ?: entry(root, binding) ?: return
                        if (entry.list.get() !== list) return
                        updateNativeRows(entry, list)
                        // RecyclerView has placed the live holders and is about to record their
                        // destination bounds. Its LayoutManager excludes disappearing holders.
                        arrange(binding, list, root, entry)
                    }.onFailure { SystemUiGlass.diagnostic("fusion placement: ${it.javaClass.simpleName}") }
                }
            })
            hooks += XposedBridge.hookMethod(binding.onLayout, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (p.hasThrowable() || !binding.list.isInstance(p.thisObject)) return
                    val list = p.thisObject as ViewGroup
                    val root = list.parent as? View ?: return
                    runCatching {
                        val entry = entries[root] ?: entry(root, binding) ?: return
                        if (entry.list.get() !== list) return
                        updateNativeRows(entry, list)
                        val nativeTwoRows = entry.twoRows
                        val canExpand = nativeTwoRows || entry.size?.fusionSingleRowLocked == true && entry.nativeExpandable
                        SystemUiControlOrder.updateFusionMode(root, if (canExpand) entry.metrics?.fusionHeight ?: 0 else 0)
                        val panel = root.parent as? View ?: return
                        if ((previewModes.put(panel, nativeTwoRows) == true) != nativeTwoRows) {
                            SystemUiControlArrangement.refreshFusionPreview(panel)
                        }
                    }.onFailure { SystemUiGlass.diagnostic("fusion row: ${it.javaClass.simpleName}") }
                }
            })
            layouts[binding.root] = binding
        }.onSuccess { handles += hooks }.onFailure {
            hooks.forEach(XC_MethodHook.Unhook::unhook)
            SystemUiGlass.diagnostic("fusion entry contract: ${it.message}")
        }
    }
}
