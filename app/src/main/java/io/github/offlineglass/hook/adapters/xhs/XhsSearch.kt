package io.github.offlineglass.hook.adapters.xhs

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal object XhsSearch {
    const val INDEX = 5
    private const val ROUTE = "xhsdiscover://search/recommend"
    private data class Binding(val build: Method, val open: Method)
    @Volatile private var binding: Binding? = null
    val available get() = binding != null

    fun openFromBottomBar(host: View, inStore: Boolean): Boolean {
        if (!inStore) return open(host.context)
        val resources = host.resources
        val packageName = host.context.packageName

        val containerId = resources.getIdentifier("shopSearchBarContainer", "id", packageName)
        val searchBarId = resources.getIdentifier("mSearchBar", "id", packageName)
        val hintAreaId = resources.getIdentifier("mHintTextArea", "id", packageName)
        if (containerId == 0 || searchBarId == 0 || hintAreaId == 0) return false
        val container = XhsTopBinding.find(host.rootView) {
            it.id == containerId && it is ViewGroup && it.isShown && it.getGlobalVisibleRect(Rect())
        } ?: return false
        val searchBar = container.findViewById<ViewGroup>(searchBarId) ?: return false
        // The hint area opens the editor. The adjacent searchTv submits the suggested term.
        val hintArea = searchBar.findViewById<View>(hintAreaId) ?: return false
        return hintArea.parent === searchBar && hintArea.isShown && hintArea.isEnabled &&
            hintArea.hasOnClickListeners() && hintArea.getGlobalVisibleRect(Rect()) &&
            hintArea.performClick()
    }

    fun install(loader: ClassLoader) {
        binding = runCatching {
            val routers = loader.loadClass("com.xingin.android.xhscomm.router.Routers")
            val build = routers.getMethod("build", String::class.java)
            val open = build.returnType.getMethod("open", Context::class.java)
            check(Modifier.isStatic(build.modifiers) && open.returnType == Boolean::class.javaPrimitiveType)
            Binding(build, open)
        }.onFailure { android.util.Log.w("LiquidTabXhsSearch", "Native search router unavailable", it) }.getOrNull()
    }

    fun open(context: Context): Boolean {
        val routeBinding = binding ?: return false
        val activity = generateSequence(context) { (it as? ContextWrapper)?.baseContext?.takeIf { base -> base !== it } }
            .filterIsInstance<Activity>().firstOrNull()?.takeUnless { it.isDestroyed || it.isFinishing } ?: return false
        return runCatching {
            val route = routeBinding.build.invoke(null, ROUTE) ?: return false
            routeBinding.open.invoke(route, activity) == true
        }.onFailure { android.util.Log.w("LiquidTabXhsSearch", "Native search route unavailable", it) }.getOrDefault(false)
    }
}
