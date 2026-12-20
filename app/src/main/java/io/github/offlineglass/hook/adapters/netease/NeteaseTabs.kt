package io.github.offlineglass.hook.adapters.netease

import android.view.View
import android.view.ViewGroup
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal class NeteaseTabs private constructor(
    val source: ViewGroup, val roles: List<Int>, private val cells: List<View>, private val api: Contract,
    private val nativeCodes: List<String>,
) {
    // The native pager can replace Notes with Following in the same visual slot.
    // Keep the original code for dispatch and observe the active plugin's tabTitle
    // when a social cell is reused without replacing the row.
    private val socialCell = cells.getOrNull(nativeCodes.indexOf("social")) as? ViewGroup
    private val following = "follow" in nativeCodes || hasFollowingTitle()
    private fun hasFollowingTitle(): Boolean {
        val cell = socialCell ?: return false
        if (cell.childCount != 1) return false
        val title = cell.getChildAt(0).contentDescription ?: return false
        return FOLLOWING.contentEquals(title)
    }
    val hidden = (if (1 in roles) 0 else 2) or (if (SOCIAL in roles && !following) 0 else 4)
    fun label(role: Int): String = if (role == SOCIAL && following) FOLLOWING else NETEASE_LABELS[role]

    fun current(row: ViewGroup): Boolean = row === source && row.childCount == cells.size &&
        cells.indices.all { row.getChildAt(it) === cells[it] } &&
        (socialCell == null || following == hasFollowingTitle())
    fun selection() = runCatching { roles.getOrNull(api.selected.invoke(source) as Int) }.getOrNull()
    fun tap(role: Int): Boolean {
        if (!source.isAttachedToWindow || !current(source)) return false
        val position = roles.indexOf(role)
        if (cells.getOrNull(position)?.isEnabled != true) return false
        return runCatching {
            val tab = api.at.invoke(source, position)
            check(api.owner.invoke(tab) === source && api.position.invoke(tab) == position &&
                api.code.invoke(tab) == nativeCodes[position])
            api.select.invoke(tab, api.click)
            true
        }.onFailure { android.util.Log.w("NeteaseTabs", "Native tab selection failed", it) }.getOrDefault(false)
    }

    companion object {
        private const val SOCIAL = 2
        private const val FOLLOWING = "关注"
        private val codes = listOf("main", "search", "social", "mine")
        private data class Contract(val at: Method, val code: Method, val owner: Method, val position: Method,
            val count: Method, val selected: Method, val select: Method, val click: Any)
        private val bindings = mutableMapOf<Class<*>, Contract?>()
        private fun contract(row: Class<*>): Contract? {
            if (bindings.containsKey(row)) return bindings[row]
            val result = runCatching {
                val count = row.getMethod("getTabCount")
                val selected = row.getMethod("getSelectedTabPosition")
                check(count.returnType == Integer.TYPE && selected.returnType == Integer.TYPE)
                row.declaredMethods.mapNotNull { method ->
                    if (Modifier.isStatic(method.modifiers) || method.parameterTypes.singleOrNull() != Integer.TYPE)
                        return@mapNotNull null
                    val type = method.returnType
                    if (type.isPrimitive || type.isArray) return@mapNotNull null
                    val members = type.declaredMethods.filter { it.parameterCount == 0 && !Modifier.isStatic(it.modifiers) }
                    fun unique(result: Class<*>) = members.singleOrNull { it.returnType == result }
                    val owner = unique(row) ?: return@mapNotNull null
                    val code = unique(String::class.java) ?: return@mapNotNull null
                    val position = unique(Integer.TYPE) ?: return@mapNotNull null
                    if (members.none { it.returnType == View::class.java }) return@mapNotNull null
                    val select = type.declaredMethods.singleOrNull {
                        !Modifier.isStatic(it.modifiers) && it.returnType == Void.TYPE &&
                            it.parameterTypes.singleOrNull()?.let { t -> t.isEnum && row.declaredMethods.any { dispatch ->
                                !Modifier.isStatic(dispatch.modifiers) && dispatch.returnType == Void.TYPE &&
                                    dispatch.parameterTypes.contentEquals(arrayOf(type, t))
                            } } == true
                    } ?: return@mapNotNull null
                    val origins = select.parameterTypes.single().enumConstants.orEmpty().filterIsInstance<Enum<*>>()
                    if (origins.none { it.name == "TAB_SLIDE" }) return@mapNotNull null
                    val click = origins.singleOrNull { it.name == "TAB_CLICK" } ?: return@mapNotNull null
                    listOf(method, owner, code, position, select).forEach { it.isAccessible = true }
                    Contract(method, code, owner, position, count, selected, select, click)
                }.single()
            }.onFailure { android.util.Log.w("NeteaseTabs", "Missing or ambiguous navigation model", it) }.getOrNull()
            bindings[row] = result
            return result
        }
        fun read(row: ViewGroup): NeteaseTabs? {
            if (row.javaClass.name != NETEASE_NAVIGATION_TAB_LAYOUT_CLASS || row.childCount !in 2..4) return null
            val api = contract(row.javaClass) ?: return null
            return runCatching {
                val count = api.count.invoke(row) as Int
                if (count != row.childCount) return null
                val nativeCodes = List(count) { position ->
                    val tab = api.at.invoke(row, position) ?: return null
                    if (api.owner.invoke(tab) !== row || api.position.invoke(tab) != position) return null
                    api.code.invoke(tab) as String
                }
                val roles = nativeCodes.map { if (it == "follow") SOCIAL else codes.indexOf(it) }
                if (-1 in roles || 0 !in roles || 3 !in roles || roles.distinct().size != count) return null
                NeteaseTabs(row, roles, List(count) { row.getChildAt(it) }, api, nativeCodes)
            }.getOrNull()
        }
    }
}
