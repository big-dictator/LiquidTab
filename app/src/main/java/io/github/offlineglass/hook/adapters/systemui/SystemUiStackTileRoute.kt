package io.github.offlineglass.hook.adapters.systemui

import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy

/** The plugin still owns detail listening, scan/toggle callbacks, and both detail animations. */
internal class SystemUiStackTileRoute(loader: ClassLoader, private val panels: SystemUiStackRoute,
    record: Class<*>, tile: Class<*>) {
    private val prefix = "miui.systemui.controlcenter"
    private val controller = loader.loadClass("$prefix.qs.QSController")
    private val router = loader.loadClass("$prefix.panel.SecondaryPanelRouter")
    private val panel = loader.loadClass("$prefix.panel.SecondaryPanelRouter\$SecondaryPanel")
    private val secondary = "$prefix.panel.secondary"
    private val base = loader.loadClass("$secondary.SecondaryPanelControllerBase")
    private val detail = loader.loadClass("$secondary.detail.DetailPanelController")
    private val animator = loader.loadClass("$secondary.detail.DetailPanelAnimator")
    private val source = loader.loadClass("$secondary.DetailFromView")
    private val params = loader.loadClass("$secondary.DetailPanelParams")
    private val adapter = loader.loadClass("com.android.systemui.plugins.qs.DetailAdapter")
    private val bool = Boolean::class.javaPrimitiveType!!
    private val handle = SystemUiMemberContract.unique(controller, "handleShowDetail", Void.TYPE, bool, record)
    private val qs = record.declaredFields.single { it.type == controller }.apply { isAccessible = true }
    private val getHolder = record.getMethod("getHolder")
    private val setHolder = record.getMethod("setHolder", getHolder.returnType)
    private val item = getHolder.returnType.getField("itemView")
    private val getTile = record.getMethod("getTile")
    private val getAdapter = tile.getMethod("getDetailAdapter")
    private val secondaryClick = tile.getMethod("secondaryClick")
    private val showDetail = tile.getMethod("showDetail", bool)
    private val newParams = params.getConstructor(adapter, source, bool, bool)
    private val readAdapter = params.getMethod("getAdapter")
    private val readSide = params.getMethod("getRightOrLeft")
    private val readHeight = params.getMethod("getUseSpecificHeight")
    private val readSource = params.getMethod("getFromView")
    private val readParams = base.getMethod("getPanelParams")
    private val toDetail = SystemUiMemberContract.unique(router, "routeToDetail", Void.TYPE, params)
    private val toMain = SystemUiMemberContract.unique(router, "routeToMain", Void.TYPE)
    private val mainIdle = router.getMethod("getInMainPanelIdle")
    private val idle = router.getMethod("getInIdleState")
    private val inDetail = router.getMethod("getInDetailPanel")
    private val targetingDetail = router.getMethod("getToDetailPanel")
    private val hidden = SystemUiMemberContract.unique(base, "onHidden", Void.TYPE, panel)
    private val refresh = SystemUiMemberContract.unique(animator, "checkAndUpdateFromView", bool)
    private val from = animator.declaredFields.single { it.type == source }.apply { isAccessible = true }
    private val main = Handler(Looper.getMainLooper())

    init {
        require(item.type == View::class.java && getTile.returnType == tile && base.isAssignableFrom(detail))
        require(setHolder.returnType == Void.TYPE && secondaryClick.returnType == Void.TYPE &&
            showDetail.returnType == Void.TYPE && listOf(mainIdle, idle, inDetail, targetingDetail).all { it.returnType == bool })
        require(source.isInterface && source.getMethod("getItemFrame").returnType == ViewGroup::class.java &&
            source.getMethod("getIconFrame").returnType == View::class.java &&
            source.getMethod("getCornerRadius").returnType == Float::class.javaPrimitiveType &&
            source.methods.all { it.name in setOf("getItemFrame", "getIconFrame", "getIcon", "getCornerRadius",
                "setCornerRadius", "getChangeFrame", "getChangeToView", "setChangeToView", "changeAction") })
        require(readAdapter.returnType == adapter && readSource.returnType == source &&
            readSide.returnType == bool && readHeight.returnType == bool)
    }

    /** Held by the attached stack, never by the plugin after its window goes away. */
    class Parent(val target: Any, val valid: () -> Boolean, val discard: () -> Unit) {
        var covered = false
        fun canReturn() = covered && valid()
        fun onChildHidden(next: Any?) {
            if (next !== target && covered) discard()
        }
    }

    private class Request(val owner: Any, val member: SystemUiControlStacks.Member, val holder: Any,
        val button: SystemUiControlStacks.TileButton, val parent: Parent?)

    private var pending: Request? = null
    private var handling: Request? = null
    private val expire = Runnable { pending = null }
    private val parents = java.util.WeakHashMap<Any, WeakReference<Parent>>()

    fun open(owner: Any, group: SystemUiControlStacks.Group, index: Int,
        button: SystemUiControlStacks.TileButton, parent: Parent?): Boolean {
        if (pending != null) return true
        val member = group.tiles[index]
        val key = group.model.members[index].key
        if (!supports(key) || !button.isEnabled || !button.isShown || !button.isAttachedToWindow) return false
        return runCatching {
            if (parent == null && mainIdle.invoke(owner) != true ||
                parent != null && (!parent.valid() || parent.covered || idle.invoke(owner) != true)) return false
            val host = group.tiles.firstOrNull { it.openFusion == null } ?: return false
            val holder = getHolder.invoke(host.record) ?: return false
            val root = item.get(holder) as? View ?: return false
            if (root.rootView !== button.rootView || !root.isAttachedToWindow ||
                getTile.invoke(member.record) !== member.tile || !adapter.isInstance(getAdapter.invoke(member.tile))) return false
            pending = Request(owner, member, holder, button, parent)
            main.postDelayed(expire, 1500)
            // Honor Wi-Fi/Bluetooth configuration restrictions. Cellular secondaryClick can turn
            // on data and ignores single-SIM taps. showDetail requests its actual list without toggling.
            if (key.substringAfter(':') == "cell") showDetail.invoke(member.tile, true)
            else secondaryClick.invoke(member.tile)
            true
        }.getOrElse {
            clearRequest()
            SystemUiGlass.diagnostic("stack detail action: ${it.javaClass.simpleName}")
            false
        }
    }

    private fun clearRequest() {
        main.removeCallbacks(expire)
        pending = null
    }

    private fun handleRequest(chain: XposedInterface.Chain): Any? {
        val request = pending ?: return chain.proceed()
        val record = request.member.record
        if (chain.args[1] !== record || chain.args[0] != true || chain.thisObject !== qs.get(record))
            return chain.proceed()
        clearRequest()
        if (!request.button.isAttachedToWindow || !request.button.isShown ||
            getTile.invoke(record) !== request.member.tile || request.parent?.valid() == false ||
            (if (request.parent == null) mainIdle else idle).invoke(request.owner) != true) return null
        // Only the first member has an attached RecyclerView holder. Lend that holder solely
        // during the synchronous native check. Never bind/recycle another member's view.
        val previous = getHolder.invoke(record)
        if (previous !== request.holder) setHolder.invoke(record, request.holder)
        handling = request
        try {
            return chain.proceed()
        } finally {
            handling = null
            if (previous !== request.holder && getHolder.invoke(record) === request.holder)
                setHolder.invoke(record, previous)
        }
    }

    private fun routeDetail(chain: XposedInterface.Chain): Any? {
        val request = handling ?: return chain.proceed()
        val original = chain.args[0] ?: return chain.proceed()
        val nativeAdapter = readAdapter.invoke(original)
        if (chain.thisObject !== request.owner || nativeAdapter !== getAdapter.invoke(request.member.tile))
            return chain.proceed()
        val anchor = Anchor(request.button, request.parent)
        val proxy = Proxy.newProxyInstance(source.classLoader, arrayOf(source), anchor)
        val replacement = newParams.newInstance(nativeAdapter, proxy, readSide.invoke(original), readHeight.invoke(original))
        val parent = request.parent
        if (parent != null) {
            parents[request.owner] = WeakReference(parent)
            parent.covered = true
        }
        try {
            return chain.proceed(arrayOf<Any>(replacement))
        } finally {
            if (parent != null && targetingDetail.invoke(request.owner) != true && inDetail.invoke(request.owner) != true) {
                parents.remove(request.owner)
                parent.covered = false
            }
        }
    }

    fun isDetail(target: Any?) = detail.isInstance(target)

    fun install(hooks: MutableList<XC_MethodHook.Unhook>) {
        fun hook(method: Method, block: (XposedInterface.Chain) -> Any?) {
            val h = XposedBridge.framework().hook(method).setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH)
                .intercept(block)
            hooks += XC_MethodHook.Unhook { h.unhook() }
        }
        hook(handle, ::handleRequest)
        hook(toDetail, ::routeDetail)
        runCatching {
            val delegate = animator.classLoader!!.loadClass("$secondary.detail.DetailPanelTilesDelegate")
            val prepare = SystemUiMemberContract.unique(delegate, "prepareShow", Void.TYPE, params)
            val views = SystemUiMemberContract.unique(delegate, "getViews", HashMap::class.java)
                .apply { isAccessible = true }
            val spec = animator.classLoader!!.loadClass("$secondary.SecondaryParamsKt")
                .getMethod("from", adapter).also { require(it.returnType == String::class.java) }
            hook(prepare) { chain ->
                val data = chain.args[0] ?: return@hook chain.proceed()
                val sourceChip = anchor(readSource.invoke(data))?.frame?.chip ?: return@hook chain.proceed()
                val key = spec.invoke(null, readAdapter.invoke(data)) as? String ?: return@hook chain.proceed()
                @Suppress("UNCHECKED_CAST")
                val cache = views.invoke(chain.thisObject) as? HashMap<String, ViewGroup> ?: return@hook chain.proceed()
                val original = cache[key] ?: return@hook chain.proceed()
                if (original.parent != null || sourceChip.width <= 0) return@hook chain.proceed()
                // prepareShow retains the selected view until onHidden. Never leave our
                // transition in the shared cache used by ordinary tiles or plugin callbacks.
                val transition = ChipTransition(sourceChip)
                cache[key] = transition
                try { chain.proceed() } finally {
                    if (cache[key] === transition) cache[key] = original
                }
            }
        }.onFailure { SystemUiGlass.diagnostic("stack detail transition: ${it.message}") }
        hook(refresh) { chain ->
            // The native collapse otherwise re-queries the first holder, or skips animation
            // completely for the other members. Keep the exact button selected at entry.
            val anchor = anchor(from.get(chain.thisObject)) ?: return@hook chain.proceed()
            anchor.frame?.isAttachedToWindow == true
        }
        hook(toMain) { chain ->
            val owner = chain.thisObject ?: return@hook chain.proceed()
            val parent = parents[owner]?.get() ?: return@hook chain.proceed()
            if (!parent.canReturn() || inDetail.invoke(owner) != true) return@hook chain.proceed()
            if (idle.invoke(owner) == true) {
                runCatching { panels.backToStack(owner, parent.target) }.onFailure {
                    SystemUiGlass.diagnostic("stack nested return: ${it.javaClass.simpleName}")
                    return@hook chain.proceed()
                }
            }
            null
        }
        hooks += XposedBridge.hookMethod(hidden, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (!detail.isInstance(p.thisObject)) return
                val current = readParams.invoke(p.thisObject) ?: return
                val origin = anchor(readSource.invoke(current)) ?: return
                origin.restore()
                val parent = origin.parent.get() ?: return
                parents.entries.removeAll { it.value.get() === parent }
                parent.onChildHidden(p.args[0])
            }
        })
    }

    private fun anchor(value: Any?): Anchor? = if (value != null && Proxy.isProxyClass(value.javaClass))
        Proxy.getInvocationHandler(value) as? Anchor else null

    // The native animator supplies bounds and alpha. Read the live glyph again on
    // return, including state changes made in detail, without taking a bitmap.
    internal class ChipTransition(private val chip: android.widget.ImageView) :
        android.widget.FrameLayout(chip.context) {
        private val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        override fun dispatchDraw(canvas: android.graphics.Canvas) {
            val side = minOf(chip.width, chip.height)
            if (side <= 0) return
            fill.color = (chip.background as? android.graphics.drawable.GradientDrawable)?.color?.defaultColor ?: 0
            val radius = minOf(width, height, side) * .5f
            canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radius, radius, fill)
            val save = canvas.save()
            try {
                canvas.translate(width * .5f, height * .5f)
                val scale = minOf(width, height).toFloat() / side
                canvas.scale(scale, scale)
                canvas.translate(chip.paddingLeft - chip.width * .5f, chip.paddingTop - chip.height * .5f)
                canvas.concat(chip.imageMatrix)
                chip.drawable?.draw(canvas)
            } finally { canvas.restoreToCount(save) }
        }
    }

    private class Anchor(button: SystemUiControlStacks.TileButton, owner: Parent?) : InvocationHandler {
        // A detached source can still be queried synchronously by the collapse animator.
        // Drop the strong reference when the plugin releases its visible detail.
        var frame: SystemUiControlStacks.TileButton? = button
            private set
        val parent = WeakReference(owner)
        private var destination: Any? = null
        fun restore() {
            destination = null
            frame?.let { it.visibility = View.VISIBLE; it.chip.visibility = View.VISIBLE }
            frame = null
        }
        override fun invoke(self: Any, method: Method, args: Array<out Any?>?): Any? {
            val view = frame
            return when (method.name) {
                "getItemFrame", "getChangeFrame" -> view
                "getIconFrame" -> view?.chip
                "getCornerRadius" -> view?.chip?.let { minOf(it.width, it.height) * .5f } ?: 0f
                "setChangeToView" -> { destination = args?.firstOrNull(); null }
                "getChangeToView" -> destination
                "equals" -> self === args?.firstOrNull()
                "hashCode" -> System.identityHashCode(self)
                "toString" -> "LiquidTab stack tile"
                else -> null
            }
        }
    }

    companion object {
        fun supports(key: String): Boolean = (key.startsWith("tile:") || key.startsWith("card:")) &&
            when (key.substringAfter(':')) { "wifi", "bt", "cell" -> true; else -> false }
    }
}
