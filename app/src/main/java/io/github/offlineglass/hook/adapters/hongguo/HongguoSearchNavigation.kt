package io.github.offlineglass.hook.adapters.hongguo

import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.view.View
import android.view.ViewGroup

internal enum class HongguoPage(val label: String) {
    HOME("首页"), THEATER("剧场"), MALL("商城"), PROFILE("我的");

    companion object {
        fun fromNativeType(type: String?) = when (type) {
            "VideoSeriesFeedTab" -> HOME
            "BookStore" -> THEATER
            "ShopMall" -> MALL
            "MyProfile" -> PROFILE
            else -> null
        }

        fun fromNativeLabel(label: String?) = when (label) {
            "首页", "短剧" -> HOME
            "剧场" -> THEATER
            "商城" -> MALL
            "我", "我的" -> PROFILE
            else -> null
        }
    }
}

internal object HongguoSearchNavigation {
    fun open(context: Context, page: HongguoPage?, top: HongguoTopBar?): Boolean = when (page) {
        HongguoPage.HOME -> top?.openSearch() == true || openScreen(context, HOME_SEARCH)
        HongguoPage.PROFILE -> openScreen(context, HOME_SEARCH)
        HongguoPage.THEATER -> top?.nativeBackdrop()?.let(::theaterSearch)?.performClick() == true
        HongguoPage.MALL -> openScreen(context, MALL_SEARCH, mallSearchUri)
        null -> false
    }

    private fun openScreen(context: Context, activityName: String, data: Uri? = null): Boolean {
        val intent = Intent().setClassName(context.packageName, activityName)
        if (data != null) intent.setData(data)
        return runCatching {
            val destination = intent.resolveActivity(context.packageManager) ?: return false
            if (destination.packageName != context.packageName || destination.className != activityName) return false
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private const val HOME_SEARCH = "com.dragon.read.component.biz.impl.HongguoSearchActivity"
    private const val MALL_SEARCH = "com.dragon.read.component.biz.impl.search.activity.EComSearchActivity"
    private val mallSearchUri = Uri.parse("dragon8662://mallSearch?search_type=0" +
        "&enter_from=search_order_center_saas_xtab_homepage&previous_page=base_tab_mall.xtab_homepage" +
        "&search_position=search_order_center")

    private fun theaterSearch(scene: View): View? {
        val queue = ArrayDeque<Pair<View, Boolean>>()
        queue.add(scene to false)
        val bounds = Rect()
        val sceneBounds = Rect()
        val position = IntArray(2)
        if (!scene.getGlobalVisibleRect(sceneBounds)) return null
        var result: View? = null
        var budget = 256
        while (queue.isNotEmpty() && budget-- > 0) {
            val (view, inTheater) = queue.removeFirst()
            if (!view.isShown || !view.isAttachedToWindow || view.width <= 0 || view.height <= 0) continue
            val owner = inTheater || view.javaClass.name ==
                "com.dragon.read.component.biz.impl.bookmall.widge.BookMallCoordinatorLayout"
            if (owner && view.javaClass.name ==
                "com.dragon.read.component.biz.impl.bookmall.search.SearchWordDisplayView" &&
                view.isClickable && view.isEnabled && view.width > scene.width / 2
            ) {
                view.getLocationOnScreen(position)
                if (position[0] + view.width / 2 !in sceneBounds.left until sceneBounds.right) continue
                if (result != null) return null
                result = view
                continue
            }
            if (view is ViewGroup && (owner || view.getGlobalVisibleRect(bounds) &&
                bounds.top < sceneBounds.top + sceneBounds.height() / 3)
            ) for (index in 0 until view.childCount) {
                val child = view.getChildAt(index)
                if (child.javaClass.name.startsWith("androidx.recyclerview.") ||
                    child.javaClass.name.startsWith("androidx.compose.") || child is android.webkit.WebView
                ) continue
                queue.add(child to owner)
            }
        }
        return result.takeIf { queue.isEmpty() }
    }
}
