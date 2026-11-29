package io.github.offlineglass.hook.adapters.apple_classical

import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.RenderNode
import android.view.View
import java.lang.reflect.Field
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.IdentityHashMap

/** Only the branch verified by Classical's three native tabs can be suppressed. */
internal object ClassicalNavigationDraw {
    var trace = ""
        private set

    private val installed = HashSet<Method>()
    private val masked = IdentityHashMap<Any, Binding>()
    var playerTrace = ""
        private set
    private val wrappers = HashMap<Method, CanvasAccess>()
    private var recording: Method? = null

    private class CanvasAccess(val wrapper: Any, val field: Field) {
        fun record(node: RenderNode, bounds: Rect, action: () -> Unit) {
            val canvas = node.beginRecording(bounds.width(), bounds.height())
            val original = field.get(wrapper)
            try {
                canvas.translate(-bounds.left.toFloat(), -bounds.top.toFloat())
                field.set(wrapper, canvas)
                action()
            } finally {
                field.set(wrapper, original)
                node.endRecording()
            }
        }

        companion object {
            fun resolve(sample: Any): CanvasAccess? = runCatching {
                val type = sample.javaClass
                val field = type.fields.single { !Modifier.isStatic(it.modifiers) && it.type == Canvas::class.java }
                CanvasAccess(type.getConstructor().newInstance(), field)
            }.getOrNull()
        }
    }

    class PlayerBinding(
        private val navigation: Binding, private val body: Any, private val artwork: Any,
        private val surface: Any, private val shadow: Any,
    ) {
        private val nodes = listOf(body, artwork, surface, shadow)
        private var maskedForPlayer = false

        fun capture(output: RenderNode, bounds: Rect): Boolean {
            val access = wrappers[navigation.draw] ?: return false
            if (recording != null || bounds.isEmpty) return false
            return runCatching {
                recording = navigation.draw
                output.setPosition(0, 0, bounds.width(), bounds.height())
                access.record(output, bounds) {
                    navigation.draw.invoke(body, access.wrapper, null)
                    navigation.draw.invoke(artwork, access.wrapper, null)
                }
                true
            }.onFailure {
                output.discardDisplayList()
                XposedBridge.log("[LiquidTab][Classical] player foreground cannot record: $it")
            }.also { recording = null }.getOrDefault(false)
        }

        fun mask(value: Boolean): Boolean {
            if (maskedForPlayer == value) return true
            return runCatching {
                check(!value || navigation.draw in installed)
                for (node in nodes) {
                    if (value) masked[node] = navigation else if (masked[node] === navigation) masked.remove(node)
                }
                navigation.invalidate.invoke(null, navigation.root)
                navigation.owner.invalidate()
                maskedForPlayer = value
                true
            }.getOrElse {
                for (node in nodes) if (masked[node] === navigation) masked.remove(node)
                maskedForPlayer = false
                false
            }
        }
    }

    private fun layoutId(node: Any, fields: List<Field>, role: String) =
        fields.any { field -> field.get(node)?.toString()?.contains("LayoutIdElement(layoutId=$role)") == true }

    class Binding(
        val owner: View,
        val root: Any,
        val branch: Any,
        val draw: Method,
        val invalidate: Method,
        private val parents: List<Method>,
        private val table: Any,
        private val keyField: Field,
        private val valueField: Field,
    ) {
        private fun parent(node: Any): Any? {
            val parent = parents.first().invoke(node) ?: return null
            return parent.takeIf { parents.all { getter -> getter.invoke(node) === parent } }
        }

        fun requestScaffoldMeasure() {
            runCatching {
                val container = parent(branch) ?: return
                val boolean = Boolean::class.javaPrimitiveType
                val contract = owner.javaClass.methods.singleOrNull {
                    it.returnType == Void.TYPE && it.parameterTypes.contentEquals(
                        arrayOf(root.javaClass, boolean, boolean, boolean),
                    )
                } ?: return
                contract.invoke(owner, container, false, true, true)
            }
        }

        fun bindToolbar(toolbar: ClassicalNavigationSemantics.Toolbar): Binding? = runCatching {
            val keys = keyField.get(table) as IntArray
            val nodes = valueField.get(table) as Array<*>
            if (keys.size != nodes.size || nodes.size > 131072) return null
            fun find(id: Int): Any? = keys.indices.singleOrNull { keys[it] == id && root.javaClass.isInstance(nodes[it]) }
                ?.let { nodes[it] }
            val layer = find(toolbar.layer) ?: return null
            val menu = find(toolbar.menu) ?: return null
            if (layer === root || layer === branch || layer === menu ||
                generateSequence(menu, ::parent).take(8).none { it === layer }) return null
            Binding(owner, root, layer, draw, invalidate, parents, table, keyField, valueField)
        }.getOrNull()

        fun bindPlayer(player: ClassicalNavigationSemantics.Player): PlayerBinding? = runCatching {
            playerTrace = "reading layout ids"
            val keys = keyField.get(table) as IntArray
            val nodes = valueField.get(table) as Array<*>
            if (keys.size != nodes.size || nodes.size > 131072) return null
            fun find(id: Int): Any? = keys.indices.singleOrNull { keys[it] == id && root.javaClass.isInstance(nodes[it]) }
                ?.let { nodes[it] }
            val taggedBody = find(player.body) ?: return null
            val taggedArtwork = find(player.artwork) ?: return null
            val taggedTouch = find(player.touch) ?: return null
            playerTrace = "resolving layout modifier role"
            val modifier = root.javaClass.fields
                .filter { !Modifier.isStatic(it.modifiers) && it.type.isInterface }
                .groupBy { it.type }.values.singleOrNull { fields ->
                    fields.size == 2 && generateSequence(taggedTouch, ::parent).take(6)
                        .any { layoutId(it, fields, "playerTouchTarget") }
                } ?: return null
            fun findRole(node: Any, role: String) =
                generateSequence(node, ::parent).take(6).firstOrNull { layoutId(it, modifier, role) }
            playerTrace = "resolving body and artwork role"
            val body = findRole(taggedBody, "miniPlayer") ?: return null
            val artwork = findRole(taggedArtwork, "artwork") ?: return null
            val surface = findRole(taggedTouch, "playerTouchTarget") ?: return null
            playerTrace = "verifying common scaffold"
            val container = parent(body) ?: return null
            if (parent(artwork) !== container || parent(surface) !== container) return null
            playerTrace = "resolving player shadow"
            val shadow = nodes.filter { root.javaClass.isInstance(it) }
                .singleOrNull { it != null && layoutId(it, modifier, "playerShadow") && parent(it) === container }
                ?: return null
            playerTrace = "bound"
            PlayerBinding(this, body, artwork, surface, shadow)
        }.onFailure { playerTrace += " error=$it" }.getOrNull()

        fun setMasked(value: Boolean): Boolean {
            val current = masked[branch]
            if (value && current === this || !value && current == null) return true
            return runCatching {
                if (value && draw !in installed) {
                    XposedBridge.hookMethod(draw, object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            if (recording === draw) return
                            if (draw !in wrappers) {
                                param.args.firstOrNull()?.let(CanvasAccess::resolve)?.let { wrappers[draw] = it }
                            }
                            if (masked.containsKey(param.thisObject)) param.result = null
                        }
                    })
                    installed.add(draw)
                }
                if (value) masked[branch] = this else if (current === this) masked.remove(branch)
                invalidate.invoke(null, root)
                owner.invalidate()
                true
            }.getOrElse {
                if (masked[branch] === this) masked.remove(branch)
                false
            }
        }
    }

    fun bind(row: ClassicalNavigationSemantics.Row): Binding? = runCatching {
        trace = "owner root"
        val owner = row.owner
        val root = owner.javaClass.getMethod("getRoot").invoke(owner) ?: return null
        val type = root.javaClass
        trace = "layout table getter"
        val table = owner.javaClass.methods.singleOrNull {
            it.name == "getLayoutNodes" && it.parameterCount == 0 && !it.isBridge
        }?.invoke(owner) ?: return null
        trace = "layout table fields"
        val tableFields = table.javaClass.fields.filterNot { Modifier.isStatic(it.modifiers) }
        val keyField = tableFields.singleOrNull { it.type == IntArray::class.java } ?: return null
        val keys = keyField.get(table) as? IntArray ?: return null
        val valueField = tableFields.singleOrNull { it.type == Array<Any>::class.java } ?: return null
        val values = valueField.get(table) as? Array<*> ?: return null
        if (keys.size != values.size || values.size > 131072 || values.none { it === root }) return null
        trace = "semantic ids to layout nodes"
        val requested = row.tabs.map { it.virtualId } + row.branchId
        val picked = requested.map { id ->
            keys.indices.singleOrNull { keys[it] == id && type.isInstance(values[it]) } ?: return null
        }
        trace = "semantic id field"
        val idField = type.fields.singleOrNull { field ->
            !Modifier.isStatic(field.modifiers) && field.type == Int::class.javaPrimitiveType &&
                picked.all { field.getInt(values[it]) == keys[it] }
        } ?: return null
        trace = "layout ancestry"
        val parents = type.methods.filter {
            !Modifier.isStatic(it.modifiers) && it.returnType == type && it.parameterCount == 0
        }
        if (parents.isEmpty()) return null
        val branch = values[picked.last()] ?: return null
        if (branch === root || idField.getInt(branch) != row.branchId) return null
        for (index in picked.dropLast(1)) {
            var node = values[index] ?: return null
            var found = false
            for (depth in 0 until 12) {
                val child = node
                node = parents.first().invoke(child) ?: break
                if (parents.any { it.invoke(child) !== node }) return null
                if (node === branch) {
                    found = true
                    break
                }
            }
            if (!found) return null
        }
        trace = "draw ABI"
        val draw = type.methods.singleOrNull { method ->
            method.returnType == Void.TYPE && method.parameterCount == 2 &&
                method.parameterTypes[0].isInterface && method.parameterTypes[0].methods.any {
                    it.parameterTypes.contentEquals(arrayOf(FloatArray::class.java))
                } && method.parameterTypes[0].methods.any {
                    it.parameterTypes.contentEquals(arrayOf(Float::class.javaPrimitiveType,
                        Float::class.javaPrimitiveType, Float::class.javaPrimitiveType,
                        Float::class.javaPrimitiveType, Int::class.javaPrimitiveType))
                }
        } ?: return null
        trace = "invalidation ABI"
        val invalidate = owner.javaClass.declaredMethods.singleOrNull {
            Modifier.isStatic(it.modifiers) && it.returnType == Void.TYPE &&
                it.parameterTypes.contentEquals(arrayOf(type))
        }?.apply { isAccessible = true } ?: return null
        trace = "bound"
        Binding(owner, root, branch, draw, invalidate, parents, table, keyField, valueField)
    }.onFailure { trace += " error=$it" }.getOrNull()
}





