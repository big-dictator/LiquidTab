package io.github.offlineglass.hook.adapters.reddit

import android.graphics.Canvas
import android.view.WindowInsets
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** The home scaffold pads its feed and toolbar through separate modifier nodes. */
internal class RedditFeedInsets {
    private var lastFeed: Any? = null
    private var binding: Binding? = null
    val hasFeed get() = lastFeed != null
    val contentTopInsetDp get() = binding?.let {
        it.statusHeight / it.renderer.owner.resources.displayMetrics.density
    } ?: 0f
    var clearToolbarBackground = false
        set(value) {
            if (field == value) return
            field = value
            binding?.redraw()
        }
    var status = "waiting for home feed"; private set

    fun bind(feed: Any?, renderer: RedditSemantics.Binding?) {
        val top = renderer?.owner?.rootWindowInsets?.getInsets(WindowInsets.Type.statusBars())?.top ?: 0
        if (lastFeed === feed && (binding == null || binding?.renderer?.owner === renderer?.owner)) {
            binding?.statusHeight = top
            return
        }
        clear()
        if (feed == null || renderer == null || feed.javaClass != renderer.root.javaClass) return
        if (top <= 0) return
        lastFeed = feed
        runCatching {
            val candidate = discover(feed, renderer, top)
            candidate.install()
            binding = candidate
            status = "top inset bound"
        }.onFailure { status = "top inset unavailable: ${it.cause ?: it}" }
        XposedBridge.log("[LiquidTab][Reddit] $status")
    }

    fun clear() {
        lastFeed = null
        binding?.restore()
        binding = null
        status = "waiting for home feed"
    }

    private inner class Binding(
        val node: Any, val source: Field, val update: Method,
        val toolbar: Any, val background: Any, val renderer: RedditSemantics.Binding, var statusHeight: Int,
    ) {
        private val sourceClass = source.get(node).javaClass
        private val delegate = fields(sourceClass).single { it.type == source.type }
        private val constructor = sourceClass.getDeclaredConstructor(source.type, Int::class.javaPrimitiveType)
        private var original: Any? = null
        private var replacement: Any? = null
        private var hook: XC_MethodHook.Unhook? = null
        private var clipHook: XC_MethodHook.Unhook? = null
        private var backgroundHook: XC_MethodHook.Unhook? = null

        fun redraw() {
            renderer.invalidateLayers.invoke(null, renderer.root)
            renderer.owner.invalidate()
        }

        fun install() {
            hook = XposedBridge.hookMethod(update, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (param.thisObject !== node) return
                    val current = source.get(node) ?: return
                    if (current === replacement || current.javaClass != sourceClass || !isTopOnly(current)) return
                    val empty = constructor.newInstance(delegate.get(current), 0)
                    original = current
                    replacement = empty
                    source.set(node, empty)
                }
            })
            try {
                val scope = renderer.owner.javaClass.getMethod("getSharedDrawScope").invoke(renderer.owner).javaClass
                val drawDecoration = RedditReflection.method(background.javaClass) {
                    it.returnType == Void.TYPE && it.parameterTypes.contentEquals(arrayOf(scope))
                } ?: error("toolbar background draw unavailable")
                val drawContent = scope.declaredMethods.singleOrNull {
                    it.returnType == Void.TYPE && it.parameterCount == 0 && !Modifier.isStatic(it.modifiers)
                }?.apply { isAccessible = true }
                if (drawContent != null) backgroundHook = XposedBridge.hookMethod(drawDecoration, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (param.thisObject !== background || !clearToolbarBackground) return
                        drawContent.invoke(param.args[0])
                        param.result = null
                    }
                }) else XposedBridge.log("[LiquidTab][Reddit] toolbar draw-content contract unavailable")
                clipHook = XposedBridge.hookMethod(renderer.draw, object : XC_MethodHook() {
                    private var clippedCanvas: Canvas? = null
                    private var saveCount = 0

                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (param.thisObject !== toolbar || statusHeight == 0) return
                        val wrapper = param.args[0]
                        if (!renderer.canvasType.isInstance(wrapper)) return
                        val canvas = renderer.canvasField.get(wrapper) as? Canvas ?: return
                        saveCount = canvas.save()
                        clippedCanvas = canvas
                        // This sibling starts at the scaffold origin. Its background is
                        // outside the top padding and would otherwise cover the feed.
                        canvas.clipRect(0, statusHeight, renderer.owner.width, renderer.owner.height)
                    }

                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (param.thisObject !== toolbar) return
                        clippedCanvas?.restoreToCount(saveCount)
                        clippedCanvas = null
                    }
                })
                update.invoke(node)
                check(replacement != null && source.get(node) === replacement) { "feed inset update rejected" }
                redraw()
            } catch (error: Throwable) {
                restore()
                throw error
            }
        }

        fun restore() {
            backgroundHook?.unhook()
            backgroundHook = null
            clipHook?.unhook()
            clipHook = null
            hook?.unhook()
            hook = null
            if (replacement != null && source.get(node) === replacement) {
                runCatching {
                    source.set(node, original)
                    update.invoke(node)
                }.onFailure { XposedBridge.log("[LiquidTab][Reddit] restore home feed inset: ${it.message}") }
            }
        }
    }

    private fun discover(feed: Any, renderer: RedditSemantics.Binding, top: Int): Binding {
        val layoutType = feed.javaClass
        val parent = RedditReflection.method(layoutType) { it.parameterCount == 0 && it.returnType == layoutType }
            ?: error("layout parent ambiguous")
        // LayoutNode -> NodeChain -> Modifier.Node head. Walk only the feed's ancestors.
        val chains = fields(layoutType).filter {
            it.type != layoutType && Modifier.isFinal(it.modifiers)
        }.flatMap { chain ->
            val members = fields(chain.type)
            if (members.none { it.type == layoutType && Modifier.isFinal(it.modifiers) }) return@flatMap emptyList()
            members.filter { head ->
                !Modifier.isFinal(head.modifiers) &&
                    fields(head.type).count { link -> link.type == head.type } >= 3 &&
                    members.any { tail ->
                        Modifier.isFinal(tail.modifiers) && head.type != tail.type &&
                            head.type.isAssignableFrom(tail.type)
                    }
            }.map { head -> chain to head }
        }
        val (chain, head) = chains.singleOrNull() ?: error("modifier-chain ownership ambiguous: ${chains.size}")
        val links = fields(head.type).filter { it.type == head.type }
        fun modifierNodes(layout: Any): List<Any> {
            val queue = ArrayDeque<Any>()
            head.get(chain.get(layout))?.let(queue::add)
            val visited = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Any, Boolean>())
            while (queue.isNotEmpty()) {
                val node = queue.removeFirst()
                if (!visited.add(node)) continue
                check(visited.size <= 48) { "modifier chain exceeds budget" }
                links.forEach { it.get(node)?.let(queue::add) }
            }
            return visited.toList()
        }
        fun topPadding(nodes: List<Any>): List<Pair<Any, Field>> = nodes.mapNotNull { node ->
            if (node.javaClass.interfaces.none { contract ->
                contract.methods.any {
                    it.parameterCount == 3 && it.parameterTypes.last() == Long::class.javaPrimitiveType &&
                        it.parameterTypes.take(2).all(Class<*>::isInterface) && it.returnType.isInterface
                }
            }) return@mapNotNull null
            fields(node.javaClass).singleOrNull { field ->
                field.type.isInterface && field.type.methods.count { method ->
                    method.returnType == Int::class.javaPrimitiveType && method.parameterCount in 1..2
                } == 4 && field.get(node)?.let(::isTopOnly) == true
            }?.let { node to it }
        }
        val matches = ArrayList<Binding>()
        var layout: Any? = feed
        repeat(18) {
            val current = layout ?: return@repeat
            val outer = parent.invoke(current)
            val candidates = topPadding(modifierNodes(current))
            if (candidates.isNotEmpty() && outer != null) {
                val siblings = RedditLayoutBranch.children(outer).filter { it !== current }
                // The header and its foreground controls share the feed's top inset.
                // Only the header sibling has a packed-color background draw node.
                val toolbar = siblings.mapNotNull { sibling ->
                    val nodes = modifierNodes(sibling)
                    if (topPadding(nodes).size != 1) return@mapNotNull null
                    val decoration = nodes.singleOrNull { node ->
                        val type = node.javaClass
                        val members = fields(type)
                        members.count { it.type == Long::class.javaPrimitiveType } == 2 &&
                            members.count { it.type == Float::class.javaPrimitiveType } == 1 &&
                            members.any { it.type.name == "androidx.compose.ui.unit.LayoutDirection" } &&
                            type.interfaces.any { api -> api.methods.any { method ->
                                method.parameterCount == 1 && method.returnType == Void.TYPE &&
                                    method.parameterTypes[0].name.startsWith("androidx.compose.ui.node.")
                            } }
                    }
                    decoration?.let { sibling to it }
                }.singleOrNull()
                if (toolbar != null) candidates.forEach { (node, source) ->
                    val update = node.javaClass.declaredMethods.singleOrNull {
                        it.parameterCount == 0 && it.returnType == Void.TYPE && !Modifier.isStatic(it.modifiers)
                    }?.apply { isAccessible = true } ?: error("inset invalidation ambiguous")
                    matches += Binding(node, source, update, toolbar.first, toolbar.second, renderer, top)
                }
            }
            layout = outer
        }
        return matches.singleOrNull() ?: error("expected one home feed and toolbar pair, found ${matches.size}")
    }

    companion object {
        private fun fields(type: Class<*>): List<Field> = type.declaredFields.filter {
            !Modifier.isStatic(it.modifiers)
        }.onEach { it.isAccessible = true }

        private fun isTopOnly(value: Any): Boolean {
            val description = value.toString()
            return description.startsWith("(systemBars(") && description.endsWith(" only WindowInsetsSides(Top))")
        }
    }
}
