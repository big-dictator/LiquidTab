package io.github.offlineglass.hook.adapters.apple_classical

import android.content.Context
import android.content.res.Resources
import kotlin.math.roundToInt
import io.github.offlineglass.hook.HookConfigReader
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.IdentityHashMap

/** Extends only the Classical scaffold's content constraint during its native solver call. */
internal object ClassicalFeedViewport {
    private var attempted = false
    private val elements = HashMap<Class<*>, Field?>()
    private val textReaders = HashMap<Class<*>, Method?>()
    // Constraint clones backlink to their parents; their hashCode may recurse.
    private val known = IdentityHashMap<Any, List<Edit>>()

    private data class Edit(val entries: MutableList<Any>, val index: Int, val original: Any, val replacement: Any)

    fun install(context: Context, loader: ClassLoader) {
        if (attempted) return
        attempted = true
        installPlayerHeight(context)
        runCatching {
            val info = context.applicationInfo
            val name = ClassicalPaletteContract.resolveConstraintScope(listOf(info.sourceDir) + info.splitSourceDirs.orEmpty())
            val type = Class.forName(name, false, loader)
            val tree = type.declaredFields.single {
                !Modifier.isStatic(it.modifiers) && Iterable::class.java.isAssignableFrom(it.type)
            }.apply { isAccessible = true }
            // The scope also mutates one integer hash, but has only one one-argument object consumer.
            val apply = type.declaredMethods.single {
                !Modifier.isStatic(it.modifiers) && it.returnType == Void.TYPE &&
                    it.parameterCount == 1 && !it.parameterTypes[0].isPrimitive
            }
            XposedBridge.hookMethod(apply, object : XC_MethodHook() {
                private val changed = IdentityHashMap<MethodHookParam, List<Edit>>()

                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (HookConfigReader.startupSnapshot(targetSpec.packageName)?.enabled != true) return
                    val document = param.thisObject ?: return
                    if (!known.containsKey(document)) {
                        if (known.size >= 32) known.clear()
                        val value = tree.get(document)
                        val candidate = runCatching { resolve(value) }.onFailure {
                            XposedBridge.log("[LiquidTab][Classical] scaffold binding error: $it")
                        }.getOrNull()
                        known[document] = candidate.orEmpty()
                    }
                    val edits = known[document]?.takeIf { it.isNotEmpty() } ?: return
                    if (edits.any { it.entries.getOrNull(it.index) !== it.original }) return
                    for (edit in edits) edit.entries[edit.index] = edit.replacement
                    changed[param] = edits
                }

                override fun afterHookedMethod(param: MethodHookParam) {
                    for (edit in changed.remove(param).orEmpty()) {
                        if (edit.entries.getOrNull(edit.index) === edit.replacement) edit.entries[edit.index] = edit.original
                    }
                }
            })
        }.onFailure { XposedBridge.log("[LiquidTab][Classical] feed constraint unavailable: $it") }
    }

    private fun installPlayerHeight(context: Context) {
        runCatching {
            val pkg = targetSpec.packageName
            val id = context.resources.getIdentifier("mini_player_height", "dimen", pkg)
            if (id == 0) return
            val method = Resources::class.java.getMethod("getDimensionPixelSize", Int::class.javaPrimitiveType)
            XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (param.args[0] != id || param.hasThrowable() ||
                        HookConfigReader.startupSnapshot(pkg)?.enabled != true) return
                    val resources = param.thisObject as Resources
                    if (resources.getResourcePackageName(id) != pkg) return
                    val height = if (resources.configuration.screenWidthDp >= 675) 64 else 48
                    param.result = (height * resources.displayMetrics.density).roundToInt()
                }
            })
        }.onFailure { XposedBridge.log("[LiquidTab][Classical] player height resource unavailable: $it") }
    }

    private fun resolve(tree: Any?): List<Edit>? {
        val root = tree ?: return null
        val content = value(root, "content") ?: return null
        val nav = value(root, "bottomNavBar") ?: return null
        if (value(root, "singleEventsContainer") == null || !isPair(content, "top", "parent", "top")) return null
        val bottomKey = key(content, "bottom") ?: return null
        val bottomEntries = children(bottomKey) ?: return null
        val original = bottomEntries.singleOrNull() ?: return null
        val relationship = children(original) ?: return null
        val from = relationship.getOrNull(0) ?: return null
        val to = relationship.getOrNull(1) ?: return null
        if (!isText(to, "top")) return null
        if (!isText(from, "bottomNavBar")) {
            if (value(root, "miniPlayer") == null || value(root, "playerTouchTarget") == null ||
                value(root, "playerShadow") == null || value(root, "artwork") == null) return null
            val barrier = children(root)?.mapNotNull { children(it)?.singleOrNull() }
                ?.singleOrNull { candidate ->
                    isText(value(candidate, "type"), "barrier") &&
                        isText(value(candidate, "direction"), "top") &&
                        children(value(candidate, "contains"))?.let { anchors ->
                            anchors.size == 2 && anchors.any { isText(it, "miniPlayer") } &&
                                anchors.any { isText(it, "bottomNavBar") }
                        } == true
                } ?: return null
            val barrierKey = children(root)?.singleOrNull { children(it)?.singleOrNull() === barrier } ?: return null
            if (text(from) != text(barrierKey)) return null
        }
        if (!isPair(nav, "bottom", "parent", "bottom")) return null
        val parentEdge = value(nav, "bottom") ?: return null
        val changes = mutableListOf(Edit(bottomEntries, 0, original, parentEdge))
        val player = value(root, "miniPlayer")
        val artwork = value(root, "artwork")
        if (player != null && artwork != null && isPair(player, "bottom", "bottomNavBar", "top") &&
            isPair(player, "end", "parent", "end") && isPair(artwork, "start", "parent", "start")) {
            val edge = checkNotNull(children(value(player, "end")))
            val art = checkNotNull(children(value(artwork, "start")))
            val constructor = edge[2].javaClass.declaredConstructors.singleOrNull {
                it.parameterTypes.contentEquals(arrayOf(Float::class.javaPrimitiveType))
            }
            if (constructor != null && art[2].javaClass === edge[2].javaClass) {
                changes.add(Edit(edge, 2, edge[2], constructor.newInstance(16f)))
                changes.add(Edit(art, 2, art[2], constructor.newInstance(28f)))
            }
        }
        return changes
    }

    private fun key(node: Any, name: String): Any? = children(node)?.singleOrNull { isText(it, name) }
    private fun value(node: Any, name: String): Any? = children(key(node, name))?.singleOrNull()

    private fun isPair(node: Any, anchor: String, target: String, edge: String): Boolean {
        val pair = children(value(node, anchor)) ?: return false
        return pair.size == 4 && isText(pair[0], target) && isText(pair[1], edge)
    }

    private fun isText(node: Any?, expected: String): Boolean {
        node ?: return false
        if (textReaders.containsKey(node.javaClass)) return text(node) == expected
        val reader = node.javaClass.methods.singleOrNull {
            it.name != "toString" && it.parameterCount == 0 && it.returnType == String::class.java &&
                !Modifier.isStatic(it.modifiers) && it.invoke(node) == expected
        } ?: return false
        textReaders[node.javaClass] = reader
        return true
    }

    private fun text(node: Any): String? = textReaders[node.javaClass]?.invoke(node) as? String

    @Suppress("UNCHECKED_CAST")
    private fun children(node: Any?): MutableList<Any>? {
        node ?: return null
        val field = if (elements.containsKey(node.javaClass)) elements[node.javaClass] else
            node.javaClass.fields.singleOrNull {
                !Modifier.isStatic(it.modifiers) && it.type == ArrayList::class.java
            }.also { elements[node.javaClass] = it }
        return field?.get(node) as? MutableList<Any>
    }
}






