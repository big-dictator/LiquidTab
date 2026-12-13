package io.github.offlineglass.config

/** App detail entries and main navigation hosts share the same capability list. */
internal object FeedScrollCollapseTargets {
    fun supports(key: String?) = when (key) {
        "bilibili", "bilibili_in", "tieba", "zhihu", "youtube", "spotify", "facebook" -> true
        else -> false
    }

    fun description(key: String): String = if (key == "spotify")
        "显示迷你播放器时，上滑将它移到底栏同一行，下滑或点按缩小的底栏可展开。"
    else "首页信息流上滑时收起底栏和独立按键；下滑或点按收起的底栏可展开。"
}
