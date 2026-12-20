package io.github.offlineglass.hook.adapters.systemui

import android.content.res.Configuration
import android.content.Context
import android.os.Handler
import android.graphics.Rect
import android.os.Looper
import android.os.Process
import android.provider.Settings
import android.util.AtomicFile
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.SeekBar
import io.github.libxposed.api.XposedInterface
import io.github.offlineglass.config.ControlCenterArrangement
import io.github.offlineglass.config.ControlCenterBlueprint
import io.github.offlineglass.config.ControlCenterLayout
import io.github.offlineglass.config.ControlCenterMediaCardMetrics
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.ref.WeakReference
import java.io.File
import java.util.WeakHashMap
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/** Reuses the plugin's recycler and holders. Only the portrait main panel's placement is replaced. */
internal object SystemUiControlArrangement {
    private var raw = ""
    private var arrangement: ControlCenterArrangement? = null
    private val panels = WeakHashMap<Any, Panel>()
    private val stockWorker by lazy { Executors.newSingleThreadExecutor { task ->
        Thread(task, "LiquidTab-ControlStock").apply { isDaemon = true }
    } }
    private var checkedStock = ""
    private val main = Handler(Looper.getMainLooper())
    private var trial: Trial? = null
    private var hostContext: Context? = null
    @Volatile private var guardState = "idle"

    fun connect(context: Context) {
        hostContext = context.applicationContext ?: context
    }

    private class Trial(val layout: String) {
        var ready = false
        var clearing = false
        var clearMarker: (() -> Unit)? = null
    }

    fun status(): String = "arrangementSaved=${arrangement != null} arrangementPanels=${panels.size} " +
        "arrangementActive=${panels.values.count { it.plan != null }} arrangementFailed=${panels.values.count { it.failed }} " +
        "arrangementStage=${panels.values.joinToString(",") { it.stage }} arrangementGuard=$guardState " +
        "arrangementPasses=${panels.values.sumOf { it.layoutPasses }} arrangementBuilds=${panels.values.sumOf { it.planBuilds }}"

    fun configure(value: String) {
        if (raw == value) return
        raw = value
        arrangement = ControlCenterArrangement.decode(value)
        trial = null
        guardState = "idle"
        panels.values.toList().forEach { panel ->
            panel.releaseStacks()
            panel.plan = null
            panel.failed = false
            panel.offset = 0
            panel.refresh()
        }
    }

    fun refreshFusionPreview(view: View? = null) {
        if (arrangement == null) return
        panels.values.toList().forEach { panel ->
            if (view == null || panel.view.get() === view) {
                panel.plan = null
                // The adapter contents are unchanged. Preserve holder identity and native item animations.
                panel.view.get()?.requestLayout()
            }
        }
    }

    private class Panel(adapter: Any, view: ViewGroup) {
        val adapter = WeakReference(adapter)
        val view = WeakReference(view)
        var plan: Plan? = null
        var offset = 0
        var failed = false
        var stage = "attached"
        var layoutPasses = 0
        var planBuilds = 0
        val children = LinkedHashMap<Int, View>()
        var stackHost: SystemUiControlStacks.Host? = null

        fun releaseStacks() { stackHost?.release(); stackHost = null }

        fun refresh() {
            val group = view.get() ?: return
            group.post {
                runCatching {
                    val owner = adapter.get() ?: return@runCatching
                    // RecyclerView can skip its layout-manager pass when only the
                    // view's requestLayout flag changed and the bounds are unchanged.
                    owner.javaClass.getMethod("notifyDataSetChanged").invoke(owner)
                }.onFailure { stage = "refresh-${it.javaClass.simpleName}" }
                group.requestLayout()
            }
        }
    }

    private data class Slot(val position: Int, val rect: Rect, val tile: Boolean = false,
        val slider: Boolean = false, val wideRadius: Float? = null, val tileKey: String? = null,
        val fixedFusion: ControlCenterLayout.Control? = null, val wideMedia: Boolean = false,
        val spreadRow: Int? = null, val stack: SystemUiControlStacks.Group? = null,
        val compactNetworkRadius: Float? = null)
    private data class Plan(val slots: List<Slot>, val contentBottom: Int, val itemCount: Int,
        val width: Int, val height: Int, val entries: List<Pair<String?, Boolean>>, var records: Any,
        val stacks: List<SystemUiControlStacks.Group>) {
        val byPosition = slots.associateBy(Slot::position)
        // The visible child set is constant until a leading or trailing
        // edge crosses the viewport. Translation itself remains per frame.
        var firstOffset = 1
        var lastOffset = 0
    }

    private class StockApi(loader: ClassLoader) {
        val controller = loader.loadClass("miui.systemui.controlcenter.panel.main.qs.QSListController")
        private val host = loader.loadClass("com.android.systemui.plugins.miui.qs.MiuiQSHost")
        private val hostField = controller.declaredFields.single { it.type == host }.apply { isAccessible = true }
        private val stock = host.getMethod("getStockTiles").apply { require(returnType == String::class.java) }
        private val create = host.getMethod("createTile", String::class.java)
        private val available = create.returnType.getMethod("isAvailable")
        private val destroy = create.returnType.getMethod("destroy")
        private val change = host.getMethod("changeTiles", List::class.java, List::class.java)

        fun validate(owner: Any, requested: Set<String>): List<String> {
            val nativeHost = hostField.get(owner) ?: return emptyList()
            val catalog = (stock.invoke(nativeHost) as? String).orEmpty().split(',').map(String::trim).toSet()
            return requested.intersect(catalog).filter { spec ->
                runCatching {
                    val candidate = create.invoke(nativeHost, spec) ?: return@runCatching false
                    try { available.invoke(candidate) == true } finally { destroy.invoke(candidate) }
                }.getOrDefault(false)
            }
        }

        fun add(owner: Any, previous: List<String>, specs: List<String>) {
            val nativeHost = hostField.get(owner) ?: return
            val index = previous.indexOf("edit").let { if (it < 0) previous.size else it }
            val final = previous.toMutableList().apply { addAll(index, specs.filterNot(previous::contains)) }
            if (final != previous) change.invoke(nativeHost, previous, final)
        }
    }

    private class Api(loader: ClassLoader, palettes: Lazy<SystemUiPanelPalette.Palettes>) {
        val compactNetwork by lazy(LazyThreadSafetyMode.NONE) {
            runCatching { SystemUiCompactNetworkCard(loader) }
                .onFailure { SystemUiGlass.diagnostic("compact network card: ${it.javaClass.simpleName}") }
                .getOrNull()
        }
        private val prefix = "miui.systemui.controlcenter.panel.main"
        private val rv = loader.loadClass("androidx.recyclerview.widget.RecyclerView")
        val grid = loader.loadClass("androidx.recyclerview.widget.GridLayoutManager")
        private val linear = loader.loadClass("androidx.recyclerview.widget.LinearLayoutManager")
        private val manager = loader.loadClass("androidx.recyclerview.widget.RecyclerView\$LayoutManager")
        private val recycler = loader.loadClass("androidx.recyclerview.widget.RecyclerView\$Recycler")
        private val state = loader.loadClass("androidx.recyclerview.widget.RecyclerView\$State")
        private val holder = loader.loadClass("androidx.recyclerview.widget.RecyclerView\$ViewHolder")
        private val adapter = loader.loadClass("$prefix.recyclerview.MainPanelAdapter")
        private val content = loader.loadClass("$prefix.MainPanelContent")
        private val item = loader.loadClass("$prefix.recyclerview.MainPanelListItem")
        private val mode = loader.loadClass("$prefix.MainPanelController\$Mode")
        private val record = loader.loadClass("$prefix.qs.QSRecord")
        val panelView = loader.loadClass("miui.systemui.controlcenter.widget.MainPanelRecyclerView")
        private fun method(owner: Class<*>, name: String, vararg parameters: Class<*>) =
            owner.getMethod(name, *parameters)
        private val int = Int::class.javaPrimitiveType!!
        val attached = method(adapter, "onAttachedToRecyclerView", rv)
        val detached = method(adapter, "onDetachedFromRecyclerView", rv)
        val getManager = method(rv, "getLayoutManager")
        private val getAdapter = method(rv, "getAdapter")
        private val recyclerOwner = manager.declaredFields.single { it.type == rv }.apply { isAccessible = true }
        val layout = method(grid, "onLayoutChildren", recycler, state)
        val scroll = method(grid, "scrollVerticallyBy", int, recycler, state)
        val predictive = method(grid, "supportsPredictiveItemAnimations")
        val range = method(grid, "computeVerticalScrollRange", state)
        val scrollOffset = method(grid, "computeVerticalScrollOffset", state)
        val scrollExtent = method(linear, "computeVerticalScrollExtent", state)
        val scrollPosition = method(linear, "scrollToPosition", int)
        val smoothPosition = method(linear, "smoothScrollToPosition", rv, state, int)
        val smoothBy = method(rv, "smoothScrollBy", int, int)
        private val records = adapter.declaredFields.single { it.type == LinkedHashMap::class.java }
            .apply { isAccessible = true }
        private val currentMode = adapter.declaredFields.single { it.type == mode }.apply { isAccessible = true }
        private val spec = method(record, "getSpec").apply { require(returnType == String::class.java) }
        private val card = method(record, "isCard").apply { require(returnType == Boolean::class.javaPrimitiveType) }
        val count = method(state, "getItemCount")
        val preLayout = method(state, "isPreLayout")
        val obtain = method(recycler, "getViewForPosition", int)
        val attach = method(manager, "addView", View::class.java, int)
        val recycle = method(manager, "removeAndRecycleView", View::class.java, recycler)
        val clear = method(manager, "removeAndRecycleAllViews", recycler)
        val scrap = method(manager, "detachAndScrapAttachedViews", recycler)
        val translate = method(manager, "offsetChildrenVertical", int)
        private val viewHolder = method(rv, "getChildViewHolder", View::class.java)
        private val invalid = method(holder, "isInvalid")
        private val dirty = method(holder, "needsUpdate")
        private val removed = method(holder, "isRemoved")
        private val position = method(manager, "layoutDecoratedWithMargins", View::class.java, int, int, int, int)
        private val decorate = method(manager, "calculateItemDecorationsForChild", View::class.java, Rect::class.java)
        private val sliderWidths = WeakHashMap<View, Pair<WeakReference<SeekBar>, Int>>()
        val measure = method(manager, "measureChildWithMargins", View::class.java, int, int)
        val decoratedHeight = method(manager, "getDecoratedMeasuredHeight", View::class.java)
        private val roles = mapOf(
            loader.loadClass("$prefix.brightness.BrightnessSliderController") to "brightness",
            loader.loadClass("$prefix.volume.VolumeSliderController") to "volume",
            loader.loadClass("$prefix.media.MediaPlayerController") to "media",
            loader.loadClass("$prefix.devicecenter.entry.DeviceCenterEntryController") to "fusion",
            loader.loadClass("$prefix.qs.EditButtonController") to "edit",
        )
        private val header = loader.loadClass("$prefix.header.HeaderSpaceController")
        val stock = runCatching { StockApi(loader) }.getOrNull()
        val stacks by lazy(LazyThreadSafetyMode.NONE) {
            runCatching { SystemUiControlStacks.Api(loader, record, palettes) }
                .onFailure { SystemUiGlass.diagnostic("stack tile contract: ${it.message}") }.getOrNull()
        }
        init { require(item.isAssignableFrom(record) && ViewGroup::class.java.isAssignableFrom(panelView)) }

        fun normal(adapter: Any) = (currentMode.get(adapter) as? Enum<*>)?.name == "NORMAL"
        fun records(adapter: Any): Any = records.get(adapter)

        fun needsRebind(parent: ViewGroup, view: View): Boolean {
            val holder = viewHolder.invoke(parent, view) ?: return true
            return invalid.invoke(holder) == true || dirty.invoke(holder) == true || removed.invoke(holder) == true
        }

        fun findPanel(owner: Any): Panel? {
            val view = recyclerOwner.get(owner) as? ViewGroup ?: return null
            if (!panelView.isInstance(view) || getManager.invoke(view) !== owner) return null
            if (view.resources.getResourceEntryName(view.id) != "main_panel") return null
            val attachedAdapter = getAdapter.invoke(view) ?: return null
            if (!adapter.isInstance(attachedAdapter)) return null
            return Panel(attachedAdapter, view)
        }

        fun stockOwner(adapter: Any): Any? {
            val contract = stock ?: return null
            return (records.get(adapter) as? Map<*, *>)?.keys?.singleOrNull(contract.controller::isInstance)
        }

        fun entries(adapter: Any): List<Pair<String?, Boolean>> {
            val map = records.get(adapter) as? Map<*, *> ?: error("Missing native content")
            return map.flatMap { (owner, values) ->
                require(content.isInstance(owner) && values is List<*>)
                values.map { entry ->
                    require(item.isInstance(entry))
                    val key = if (record.isInstance(entry)) {
                        ControlCenterLayout.canonicalControlKey(
                            (if (card.invoke(entry) == true) "card:" else "tile:") + (spec.invoke(entry) as String))
                    } else roles[entry!!.javaClass] ?: roles[owner!!.javaClass]
                    key to header.isInstance(owner)
                }
            }
        }

        private val fusionLaunch by lazy(LazyThreadSafetyMode.NONE) {
            runCatching {
                val type = roles.entries.single { it.value == "fusion" }.key
                val starter = loader.loadClass("com.android.systemui.plugins.ActivityStarter")
                val field = type.declaredFields.single { it.type == starter }.apply { isAccessible = true }
                val launch = starter.getMethod("startActivity", android.content.Intent::class.java,
                    Boolean::class.javaPrimitiveType).also { require(it.returnType == Void.TYPE) }
                field to launch
            }.onFailure { SystemUiGlass.diagnostic("stack fusion contract: ${it.message}") }.getOrNull()
        }

        fun stackTiles(adapter: Any, keys: Set<String>): Map<String, SystemUiControlStacks.Member> {
            val binding = stacks ?: return emptyMap()
            val map = records.get(adapter) as? Map<*, *> ?: return emptyMap()
            return buildMap {
                if ("fusion" in keys) {
                    // DeviceCenterEntryController owns an action, not a QSTile. Use
                    // the plugin's ActivityStarter so keyguard and routing stay native.
                    val owner = map.keys.singleOrNull { it != null && roles[it.javaClass] == "fusion" }
                    val contract = fusionLaunch
                    val starter = if (owner != null) contract?.first?.get(owner) else null
                    if (owner != null && starter != null && contract != null) {
                        put("fusion", SystemUiControlStacks.Member(owner, starter) {
                            val intent = android.content.Intent("com.milink.service.deviceworld")
                                .addCategory(android.content.Intent.CATEGORY_DEFAULT).putExtra("ref", "control_center")
                            contract.second.invoke(starter, intent, false)
                        })
                    }
                }
                for (list in map.values) for (entry in list as? List<*> ?: continue) {
                    if (entry == null || !record.isInstance(entry)) continue
                    val key = ControlCenterLayout.canonicalControlKey(
                        (if (card.invoke(entry) == true) "card:" else "tile:") + (spec.invoke(entry) as String))
                    if (key in keys) binding.model(entry)?.let { put(key, SystemUiControlStacks.Member(entry, it)) }
                }
            }
        }

        fun place(owner: Any, view: View, slot: Slot, offset: Int) {
            val rect = slot.rect
            val inset = Rect()
            decorate.invoke(owner, view, inset)
            val margins = view.layoutParams as ViewGroup.MarginLayoutParams
            // A tile slot describes the icon. Its native holder also contains
            // top spacing, a label and a larger hit area.
            val width = if (slot.tile) maxOf(rect.width(), dimension(view, "control_center_universal_1_row_size")) else rect.width()
            slot.tileKey?.let { key ->
                SystemUiControlGeometry.setTileKey(view, key)
                SystemUiControlGeometry.tileImage(view)?.let { image ->
                    SystemUiControlGeometry.tileLabel(image)?.let { label ->
                        SystemUiGlass.reportTileIcon(view, image, key, label.text)
                    }
                }
            }
            val wide = slot.wideRadius != null && alignWideTile(view, slot)
            val padding = if (slot.tile && !wide) tileIconTop(view) else 0
            val height = if (slot.tile && !wide) maxOf(margins.height, rect.height() + padding) else rect.height()
            val left = rect.left - (width - rect.width()) / 2
            val top = rect.top - offset - padding
            if (slot.slider) alignSlider(view, height)
            slot.compactNetworkRadius?.let {
                check(compactNetwork?.apply(view, minOf(width, height), it) == true) { "Missing compact network card layout" }
            }
            if (slot.fixedFusion != null) SystemUiFusionLayout.setSize(view, slot.fixedFusion)
            if (slot.wideMedia) check(SystemUiMediaCardCorners.setWide(view, true)) { "Missing wide media holder layout" }
            if (view.measuredWidth != width || view.measuredHeight != height || view.isLayoutRequested) {
                view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
            }
            position.invoke(owner, view, left - margins.leftMargin - inset.left,
                top - margins.topMargin - inset.top, left + width + margins.rightMargin + inset.right,
                top + height + margins.bottomMargin + inset.bottom)
        }

        private data class TileFrame(val frame: WeakReference<View>, val width: Int, val height: Int,
            val topMargin: Int, val childHeight: Int, val image: WeakReference<android.widget.ImageView>,
            val imageWidth: Int, val imageHeight: Int)
        private val wideFrames = WeakHashMap<View, TileFrame>()

        private fun alignWideTile(view: View, slot: Slot): Boolean {
            val frame = pluginChild(view, "icon_frame") as? ViewGroup ?: return false
            val image = SystemUiControlGeometry.tileImage(view) ?: return false
            val child = image.parent as? View ?: return false
            val params = frame.layoutParams as? FrameLayout.LayoutParams ?: return false
            if (frame.parent !== view || child.parent !== frame || frame.childCount != 1) return false
            val imageParams = image.layoutParams
            wideFrames.getOrPut(view) { TileFrame(WeakReference(frame), params.width, params.height,
                params.topMargin, child.layoutParams.height, WeakReference(image), imageParams.width, imageParams.height) }
            SystemUiControlGeometry.setWideTile(image, slot.wideRadius, view.resources)
            val width = slot.rect.width()
            val height = slot.rect.height()
            if (params.width == width && params.height == height && params.topMargin == 0 &&
                child.layoutParams.height == height && imageParams.width == width && imageParams.height == height) return true
            params.width = width
            params.height = height
            params.topMargin = 0
            child.layoutParams.height = height
            imageParams.width = width
            imageParams.height = height
            image.forceLayout()
            child.forceLayout()
            frame.forceLayout()
            view.forceLayout()
            return true
        }

        private fun tileIconTop(view: View): Int {
            val iconFrame = pluginChild(view, "icon_frame")
            val params = iconFrame?.layoutParams as? FrameLayout.LayoutParams
            return if (iconFrame?.parent === view && params != null) {
                view.paddingTop + params.topMargin
            } else dimension(view, "qs_tile_item_icon_margin_top")
        }

        private fun alignSlider(view: View, trackHeight: Int) {
            val seekBar = pluginChild(view, "slider") as? SeekBar ?: return
            // The plugin lays this horizontal SeekBar out before rotating it by 270°.
            if (seekBar.rotation != 270f || seekBar.layoutParams.width == trackHeight) return
            sliderWidths.putIfAbsent(view, WeakReference(seekBar) to seekBar.layoutParams.width)
            seekBar.layoutParams.width = trackHeight
            seekBar.forceLayout()
            (seekBar.parent as? View)?.forceLayout()
            view.forceLayout()
        }

        fun restoreSlider(view: View) {
            compactNetwork?.restore(view)
            SystemUiControlStacks.unmount(view)
            SystemUiArrangementSwipe.clear(view)
            SystemUiFusionLayout.setSize(view, null)
            SystemUiMediaCardCorners.setWide(view, false)
            SystemUiControlGeometry.clearTileKey(view)
            wideFrames.remove(view)?.let { old ->
                old.frame.get()?.let { frame ->
                    frame.layoutParams.width = old.width
                    frame.layoutParams.height = old.height
                    (frame.layoutParams as? FrameLayout.LayoutParams)?.topMargin = old.topMargin
                    (frame as? ViewGroup)?.getChildAt(0)?.let { child ->
                        child.layoutParams.height = old.childHeight
                        child.forceLayout()
                    }
                    frame.forceLayout()
                }
                old.image.get()?.let { image ->
                    image.layoutParams.width = old.imageWidth
                    image.layoutParams.height = old.imageHeight
                    image.forceLayout()
                    SystemUiControlGeometry.setWideTile(image, null)
                }
                view.forceLayout()
            }
            val previous = sliderWidths.remove(view) ?: return
            val seekBar = previous.first.get() ?: return
            seekBar.layoutParams.width = previous.second
            seekBar.forceLayout()
            (seekBar.parent as? View)?.forceLayout()
            view.forceLayout()
        }
    }

    private fun pluginChild(view: View, name: String): View? {
        val id = view.resources.getIdentifier(name, "id", "miui.systemui.plugin")
        return if (id == 0) null else view.findViewById(id)
    }

    private fun dimension(view: View, name: String): Int {
        val resources = view.resources
        val id = resources.getIdentifier(name, "dimen", "miui.systemui.plugin")
        return if (id == 0) 0 else resources.getDimensionPixelSize(id)
    }

    fun install(loader: ClassLoader, handles: MutableList<XC_MethodHook.Unhook>,
        palettes: Lazy<SystemUiPanelPalette.Palettes>) {
        val hooks = mutableListOf<XC_MethodHook.Unhook>()
        runCatching {
            val api = Api(loader, palettes)
            val framework = XposedBridge.framework()
            fun hook(method: java.lang.reflect.Method, block: (XposedInterface.Chain) -> Any?) {
                val handle = framework.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH)
                    .intercept(block)
                hooks += XC_MethodHook.Unhook { handle.unhook() }
            }
            val touch = SystemUiMemberContract.unique(ViewGroup::class.java, "dispatchTouchEvent",
                Boolean::class.javaPrimitiveType, MotionEvent::class.java)
            hook(touch) { chain ->
                val event = chain.args[0] as? MotionEvent ?: return@hook chain.proceed()
                SystemUiControlStacks.stackTouch(chain.thisObject, event) ?: chain.proceed()
            }
            api.stacks?.installTileDetails(loader, hooks)
            hook(api.attached) { chain ->
                val result = chain.proceed()
                val view = chain.args[0] as? ViewGroup
                if (view != null && api.panelView.isInstance(view)) {
                    val manager = api.getManager.invoke(view)
                    if (api.grid.isInstance(manager)) panels[manager] = Panel(chain.thisObject!!, view)
                }
                result
            }
            hook(api.detached) { chain ->
                panels.entries.removeAll {
                    (it.value.adapter.get() === chain.thisObject).also { detached ->
                        if (detached) {
                            it.value.releaseStacks()
                            it.value.children.values.forEach(api::restoreSlider)
                        }
                    }
                }
                chain.proceed()
            }
            hook(api.predictive) { chain ->
                val panel = panels[chain.thisObject]
                if (active(api, panel) || panel?.children?.isNotEmpty() == true) false else chain.proceed()
            }
            hook(api.layout) { chain ->
                val manager = chain.thisObject!!
                // The plugin can attach its adapter before the module sees the window callback.
                val panel = panels[manager] ?: runCatching { api.findPanel(manager) }.getOrNull()
                    ?.also { panels[manager] = it } ?: return@hook chain.proceed()
                val recycler = chain.args[0]
                if (!active(api, panel) || api.preLayout.invoke(chain.args[1]) == true) {
                    panel.stage = when {
                        arrangement == null -> "no-layout"
                        panel.failed -> "rolled-back"
                        api.preLayout.invoke(chain.args[1]) == true -> "pre-layout"
                        else -> "inactive-${panel.view.get()?.resources?.configuration?.orientation}-${panel.adapter.get()?.let(api::normal)}"
                    }
                    if (panel.children.isNotEmpty() || panel.stackHost != null) release(api, panel, manager, recycler)
                    return@hook chain.proceed()
                }
                val state = chain.args[1]
                val count = api.count.invoke(state) as Int
                val plan = runCatching {
                    panel.layoutPasses++
                    val view = panel.view.get() ?: return@runCatching null
                    val adapter = panel.adapter.get() ?: return@runCatching null
                    val previous = panel.plan
                    val records = api.records(adapter)
                    if (previous != null && previous.itemCount == count && previous.width == view.width &&
                        previous.height == view.height && (previous.records === records ||
                            previous.stacks.isEmpty() && previous.entries == api.entries(adapter))) {
                        val replaced = previous.records !== records
                        previous.records = records
                        if (replaced || panel.children.values.any { api.needsRebind(view, it) }) {
                            panel.children.values.forEach(api::restoreSlider)
                            api.scrap.invoke(manager, recycler)
                            panel.children.clear()
                        }
                        previous
                    } else plan(api, panel, manager, recycler, count)
                }
                    .onFailure { disable(panel, it) }.getOrNull()
                if (plan == null) {
                    if (panel.children.isNotEmpty() || panel.stackHost != null) release(api, panel, manager, recycler)
                    return@hook chain.proceed()
                }
                runCatching {
                    panel.plan = plan
                    panel.offset = panel.offset.coerceIn(0, scrollLimit(panel, plan))
                    fill(api, panel, manager, recycler, plan, relayout = true)
                    panel.stage = "placed-${plan.slots.size}"
                    confirmTrial()
                }.fold(onSuccess = { null }, onFailure = {
                    disable(panel, it)
                    release(api, panel, manager, recycler)
                    chain.proceed()
                })
            }
            hook(api.scroll) { chain ->
                val manager = chain.thisObject!!
                val panel = panels[manager] ?: return@hook chain.proceed()
                val plan = panel.plan
                if (plan == null) {
                    if (panel.children.isEmpty()) return@hook chain.proceed()
                    panel.view.get()?.requestLayout()
                    return@hook 0
                }
                if (!active(api, panel) || api.count.invoke(chain.args[2]) != plan.itemCount) {
                    panel.view.get()?.requestLayout()
                    return@hook 0
                }
                val next = (panel.offset + (chain.args[0] as Int)).coerceIn(0, scrollLimit(panel, plan))
                val delta = next - panel.offset
                if (delta == 0) return@hook 0
                runCatching {
                    api.translate.invoke(manager, -delta)
                    panel.offset = next
                    fill(api, panel, manager, chain.args[1], plan)
                    delta
                }.getOrElse {
                    disable(panel, it)
                    panel.view.get()?.requestLayout()
                    0
                }
            }
            hook(api.range) { chain -> panels[chain.thisObject]?.plan?.contentBottom ?: chain.proceed() }
            hook(api.scrollOffset) { chain -> panels[chain.thisObject]?.takeIf { it.plan != null }?.offset ?: chain.proceed() }
            hook(api.scrollExtent) { chain ->
                val panel = panels[chain.thisObject]?.takeIf { it.plan != null }
                panel?.view?.get()?.let { it.height } ?: chain.proceed()
            }
            hook(api.scrollPosition) { chain ->
                val panel = panels[chain.thisObject] ?: return@hook chain.proceed()
                val plan = panel.plan ?: return@hook chain.proceed()
                val destination = offsetForPosition(panel, plan, chain.args[0] as Int)
                val delta = destination - panel.offset
                if (delta != 0) {
                    api.translate.invoke(chain.thisObject, -delta)
                    panel.offset = destination
                    panel.view.get()?.requestLayout()
                }
                null
            }
            hook(api.smoothPosition) { chain ->
                val panel = panels[chain.thisObject] ?: return@hook chain.proceed()
                val plan = panel.plan ?: return@hook chain.proceed()
                val delta = offsetForPosition(panel, plan, chain.args[2] as Int) - panel.offset
                if (delta != 0) api.smoothBy.invoke(chain.args[0], 0, delta)
                null
            }
        }.onSuccess {
            handles.addAll(hooks)
            SystemUiArrangementSwipe.install(loader, handles)
        }.onFailure {
            hooks.forEach { hook -> hook.unhook() }
            SystemUiGlass.diagnostic("control center arrangement unavailable: ${it.javaClass.simpleName}")
        }
    }

    private fun active(api: Api, panel: Panel?): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper() || arrangement == null || panel == null || panel.failed) return false
        val view = panel.view.get() ?: return false
        val adapter = panel.adapter.get() ?: return false
        return view.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT &&
            view.layoutDirection == View.LAYOUT_DIRECTION_LTR && runCatching { api.normal(adapter) }.getOrDefault(false)
    }

    private fun plan(api: Api, panel: Panel, manager: Any, recycler: Any?, count: Int): Plan? {
        val stored = arrangement ?: return null
        val view = panel.view.get() ?: return null
        val adapter = panel.adapter.get() ?: return null
        if (count !in 1..160 || view.width <= 0 || view.height <= 0 || view.rootView.width <= 0 ||
            kotlin.math.abs(view.rootView.width - stored.board.width) > 2) {
            panel.stage = "viewport-${view.width}x${view.height}-${view.rootView.width}-${stored.board.width}-$count"
            return null
        }
        val entries = api.entries(adapter)
        if (entries.size != count) { panel.stage = "count-${entries.size}-$count"; return null }
        val nativeKeys = entries.mapNotNull { it.first }
        if (nativeKeys.distinct().size != nativeKeys.size) { panel.stage = "duplicate-roles"; return null }
        val saved = if ("fusion" in nativeKeys) stored else stored.withoutDeviceCenter() ?: return null
        val fusion = saved.visible.firstOrNull { it.key == "fusion" }
        var supported = if (fusion?.fixedFusionColumns != null && !SystemUiFusionLayout.available(view.javaClass.classLoader)) {
            val full = saved.resizeFusion(4, fromLeft = false) ?: saved.resizeFusion(4, fromLeft = true) ?: return null
            full.lockFusionSingleRow(false) ?: full
        } else saved
        if (supported.visible.any { it.wideMedia } && !SystemUiMediaCardCorners.wideAvailable(view.javaClass.classLoader)) {
            supported = supported.resizeMedia(wide = false, fromLeft = false) ?: return null
        }
        val compactNetwork = supported.visible.filter { it.compactNetwork }
        if (compactNetwork.isNotEmpty() && api.compactNetwork == null) {
            for (control in compactNetwork) {
                supported = supported.resizeFromHandle(control.key, 2, fromLeft = false) ?: return null
            }
        }
        if ("fusion" in nativeKeys && fusion?.fusionSingleRowLocked != true &&
            SystemUiFusionLayout.previewEnabled(view.javaClass.classLoader)) {
            supported = supported.resizeFusion(4, fromLeft = false)
                ?: supported.resizeFusion(4, fromLeft = true) ?: supported
        }
        if ("fusion" in nativeKeys && supported.visible.any { it.key == "fusion" && it.fixedFusionColumns == null }) {
            SystemUiFusionLayout.previewHeight(view)?.let { supported = supported.previewFusionTwoRows(it) ?: supported }
        }
        val stackTiles = if (supported.stacks.isNotEmpty() && api.stacks?.parent(view) != null)
            api.stackTiles(adapter, supported.stackedKeys) else emptyMap()
        val unavailable = supported.stacks.filter { group -> group.members.any { it.key !in stackTiles } }
            .mapTo(HashSet()) { it.key }
        val layout = supported.withoutStacks(unavailable).includeNativeTiles(nativeKeys)
        if (layout.stacks.any { it.key in unavailable }) return null
        // The editor and the plugin can resolve the same dimensions at different
        // densities. Project the saved grid once, before placing any holders.
        val grid = layout.board.controls.firstOrNull { it.key == "fusion" }
        val savedWidth = grid?.fusionSize?.fullWidth ?: grid?.width
            ?: layout.board.width - 2 * layout.board.controls.minOf { it.x }
        val margin = dimension(view, "control_center_universal_margin")
        val available = view.width - 2 * margin
        if (savedWidth <= 0 || available <= 0) return null
        val scale = minOf(1f, available.toFloat() / savedWidth)
        val controls = layout.alignedControls().associate { control ->
            control.key to if (scale == 1f) control else {
                val left = (control.x - (layout.board.width - savedWidth) / 2) * scale
                val width = (control.width * scale).roundToInt().coerceAtLeast(1)
                val height = (control.height * scale).roundToInt().coerceAtLeast(1)
                if (width > available || left < -1f || left + width > available + 1f) return null
                control.copy(
                    x = left.roundToInt().coerceIn(0, available - width) + margin,
                    y = layout.top + ((control.y - layout.top) * scale).roundToInt(),
                    width = width, height = height, radius = control.radius * scale,
                    fusionSize = control.fusionSize?.let { size -> size.copy(fullWidth = available,
                        fullHeight = (size.fullHeight * scale).roundToInt(), fullRadius = size.fullRadius * scale) },
                )
            }
        }
        val spreadRows = layout.spreadRows(entries.count { it.second })
        if (!nativeKeys.containsAll(listOf("brightness", "volume")) ||
            !controls.keys.containsAll(listOf("brightness", "volume"))) {
            panel.stage = "missing-slider-${nativeKeys.size}"
            return null
        }
        val origin = layout.top
        val horizontal = if (scale == 1f) (view.width - layout.board.width) / 2 else 0
        val gap = (view.width * .035f).roundToInt()
        if (controls.values.any { it.x + horizontal < 0 || it.x + it.width + horizontal > view.width }) {
            panel.stage = "outside-panel-${view.width}"
            return null
        }
        if (!prepareTrial(panel)) { panel.stage = "waiting-guard"; return null }
        requestStock(api, panel, adapter, layout.stock.filterTo(HashSet()) {
            "tile:$it" !in layout.hidden && "tile:$it" !in nativeKeys
        })
        panel.children.values.forEach(api::restoreSlider)
        api.scrap.invoke(manager, recycler)
        panel.children.clear()
        panel.plan = null
        panel.planBuilds++
        val slots = mutableListOf<Slot>()
        var head = view.paddingTop
        entries.forEachIndexed { index, entry ->
            if (entry.second) {
                val height = measureExtra(api, manager, recycler, index, view.width)
                if (height > 0) slots += Slot(index, Rect(0, head, view.width, head + height))
                head += height
            }
        }
        head += margin
        var end = head
        val media = controls["media"] ?: layout.board.controls.firstOrNull { it.key == "media" }
        val mediaMetrics = if (layout.stacks.isNotEmpty()) ControlCenterMediaCardMetrics.read(view.resources) else null
        val stacks = layout.stacks.map { stack ->
            val geometry = controls.getValue(stack.key)
            val top = head + geometry.y - origin
            val bounds = Rect(geometry.x + horizontal, top, geometry.x + geometry.width + horizontal, top + geometry.height)
            end = maxOf(end, bounds.bottom + gap)
            val host = stack.members.first { stackTiles.getValue(it.key).openFusion == null }
            val position = entries.indexOfFirst { it.first == host.key }
            check(position >= 0) { "Missing native holder for stack" }
            val radius = media?.nativeRadius ?: geometry.nativeRadius
            val limit = mediaMetrics?.compactRadiusLimit(media ?: geometry) ?: media?.limit ?: geometry.limit
            SystemUiControlStacks.Group(stack, radius, limit, stack.members.map { stackTiles.getValue(it.key) }).also {
                slots += Slot(position, bounds, spreadRow = spreadRows[stack.key], stack = it)
            }
        }
        for ((index, entry) in entries.withIndex()) {
            val key = entry.first ?: continue
            if (key in layout.stackedKeys) continue
            val geometry = controls[key] ?: continue
            val top = head + geometry.y - origin
            val rect = if (key == "edit") {
                val nativeHeight = measureExtra(api, manager, recycler, index, view.width, decorated = false)
                Rect(0, top, view.width, top + nativeHeight.coerceAtLeast(1))
            } else Rect(geometry.x + horizontal, top,
                geometry.x + geometry.width + horizontal, top + geometry.height)
            end = maxOf(end, rect.bottom + gap)
            val tile = key.startsWith("tile:")
            slots += Slot(index, rect, tile, geometry.slider, geometry.radius.takeIf { geometry.wideTile },
                key.takeIf { tile }, geometry.takeIf { it.fixedFusionColumns != null }, geometry.wideMedia, spreadRows[key],
                compactNetworkRadius = geometry.radius.takeIf { geometry.compactNetwork })
        }
        for ((index, entry) in entries.withIndex()) {
            if (entry.second || entry.first in layout.hidden || entry.first in layout.stackedKeys ||
                slots.any { it.position == index }) continue
            val height = measureExtra(api, manager, recycler, index, view.width)
            if (height == 0) continue
            slots += Slot(index, Rect(0, end, view.width, end + height))
            end += height
        }
        return Plan(slots.sortedBy { it.position }, end + view.paddingBottom, count,
            view.width, view.height, entries, api.records(adapter), stacks)
    }

    private fun measureExtra(api: Api, manager: Any, recycler: Any?, index: Int, width: Int,
        decorated: Boolean = true): Int {
        val child = api.obtain.invoke(recycler, index) as View
        api.attach.invoke(manager, child, 0)
        try {
            api.measure.invoke(manager, child, 0, 0)
            if (!decorated) return child.measuredHeight.coerceIn(0, width * 2)
            val margins = child.layoutParams as ViewGroup.MarginLayoutParams
            return ((api.decoratedHeight.invoke(manager, child) as Int) + margins.topMargin + margins.bottomMargin)
                .coerceIn(0, width * 2)
        } finally { api.recycle.invoke(manager, child, recycler) }
    }

    private fun fill(api: Api, panel: Panel, manager: Any, recycler: Any?, plan: Plan, relayout: Boolean = false) {
        val view = panel.view.get() ?: return
        val adapter = panel.adapter.get() ?: return
        if (!relayout && panel.offset in plan.firstOffset..plan.lastOffset && view.height == plan.height) return
        if (plan.stacks.isEmpty()) panel.releaseStacks()
        val stackHost = panel.stackHost ?: if (plan.stacks.isNotEmpty()) {
            SystemUiControlStacks.Host(checkNotNull(api.stacks), view).also { panel.stackHost = it }
        } else null
        val bottom = panel.offset + view.height
        panel.children.entries.removeAll { (position, child) ->
            val rect = plan.byPosition[position]?.rect
            if (rect != null && rect.bottom > panel.offset && rect.top < bottom) false else {
                api.restoreSlider(child)
                api.recycle.invoke(manager, child, recycler)
                true
            }
        }
        var first = 0
        var last = Int.MAX_VALUE
        for (slot in plan.slots) {
            val entry = slot.rect.top - view.height + 1
            val exit = slot.rect.bottom
            if (panel.offset < entry) {
                last = minOf(last, entry - 1)
                continue
            }
            if (panel.offset >= exit) {
                first = maxOf(first, exit)
                continue
            }
            first = maxOf(first, entry)
            last = minOf(last, exit - 1)
            val current = panel.children[slot.position]
            if (current != null) {
                if (relayout && current.isLayoutRequested) {
                    api.place(manager, current, slot, panel.offset)
                }
                slot.stack?.let { checkNotNull(stackHost).mount(current, it) }
                continue
            }
            val child = api.obtain.invoke(recycler, slot.position) as View
            val index = panel.children.keys.count { it < slot.position }
            SystemUiArrangementSwipe.place(child, view, adapter, slot.spreadRow)
            api.attach.invoke(manager, child, index)
            panel.children[slot.position] = child
            api.place(manager, child, slot, panel.offset)
            slot.stack?.let { checkNotNull(stackHost).mount(child, it) }
        }
        plan.firstOffset = first
        plan.lastOffset = if (view.height == plan.height) last else -1
    }

    private fun requestStock(api: Api, panel: Panel, adapter: Any, missing: Set<String>) {
        if (missing.isEmpty() || checkedStock == raw) return
        val stock = api.stock ?: return
        val owner = api.stockOwner(adapter) ?: return
        val view = panel.view.get() ?: return
        val resolver = view.context.contentResolver
        val revision = raw
        checkedStock = revision
        stockWorker.execute {
            val valid = runCatching { stock.validate(owner, missing) }.getOrDefault(emptyList())
            view.post {
                if (raw != revision || !active(api, panel)) {
                    if (checkedStock == revision) checkedStock = ""
                    return@post
                }
                runCatching {
                    val previous = Settings.Secure.getString(resolver, ControlCenterBlueprint.TILES)
                        ?.split(',')?.map(String::trim)?.filter(String::isNotEmpty)?.distinct().orEmpty()
                    if (previous.isNotEmpty() && previous.size + valid.size <= 150) stock.add(owner, previous, valid)
                    if (valid.size != missing.size) {
                        SystemUiGlass.diagnostic("selected controls unavailable: ${(missing - valid.toSet()).joinToString()}")
                    }
                }.onFailure { SystemUiGlass.diagnostic("adding control unavailable: ${it.javaClass.simpleName}") }
            }
        }
    }

    private fun prepareTrial(panel: Panel): Boolean {
        trial?.let { return it.ready }
        val context = hostContext ?: return false
        val candidate = Trial(raw).also { trial = it }
        guardState = "queued"
        stockWorker.execute {
            runCatching {
                guardState = "writing"
                val digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(candidate.layout.toByteArray()).joinToString("") { "%02x".format(it) }
                val file = AtomicFile(File(context.cacheDir, "liquidtab-control-layout-trial"))
                val previous = runCatching { file.readFully().decodeToString() }.getOrNull()
                val marker = "$digest:${Process.myPid()}"
                val interrupted = previous?.substringBefore(':') == digest && previous != marker
                if (interrupted) {
                    guardState = "interrupted"
                    main.post {
                        panel.stage = "interrupted-guard"
                        SystemUiGlass.diagnostic("control center arrangement skipped after interrupted trial")
                    }
                    return@execute
                }
                val output = file.startWrite()
                try {
                    output.write(marker.toByteArray())
                    file.finishWrite(output)
                } catch (error: Exception) {
                    file.failWrite(output)
                    throw error
                }
                guardState = "written"
                main.post {
                    if (trial !== candidate) return@post
                    candidate.clearMarker = {
                        stockWorker.execute {
                            if (runCatching { file.readFully().decodeToString() }.getOrNull() == marker) file.delete()
                        }
                    }
                    candidate.ready = true
                    guardState = "ready"
                    panel.refresh()
                }
            }.onFailure {
                guardState = "failed-${it.javaClass.simpleName}"
                main.post { SystemUiGlass.diagnostic("control center arrangement guard unavailable: ${it.javaClass.simpleName}") }
            }
        }
        return false
    }

    private fun confirmTrial() {
        val candidate = trial ?: return
        if (candidate.clearing) return
        candidate.clearing = true
        main.postDelayed({ candidate.clearMarker?.invoke() }, 6_000L)
    }

    private fun scrollLimit(panel: Panel, plan: Plan) =
        (plan.contentBottom - (panel.view.get()?.height ?: 0)).coerceAtLeast(0)

    private fun offsetForPosition(panel: Panel, plan: Plan, position: Int): Int {
        if (position <= 0) return 0
        val top = plan.slots.firstOrNull { it.position == position }?.rect?.top ?: return panel.offset
        return (top - (panel.view.get()?.paddingTop ?: 0)).coerceIn(0, scrollLimit(panel, plan))
    }

    private fun disable(panel: Panel, error: Throwable) {
        panel.failed = true
        panel.plan = null
        SystemUiGlass.diagnostic("control center arrangement rolled back: ${error.cause?.javaClass?.simpleName ?: error.javaClass.simpleName}")
    }

    private fun release(api: Api, panel: Panel, manager: Any, recycler: Any?) {
        panel.releaseStacks()
        panel.children.values.forEach(api::restoreSlider)
        api.clear.invoke(manager, recycler)
        panel.children.clear()
        panel.plan = null
    }
}
