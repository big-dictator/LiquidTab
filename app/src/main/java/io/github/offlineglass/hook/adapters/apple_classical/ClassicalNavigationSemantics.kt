package io.github.offlineglass.hook.adapters.apple_classical

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider

/** Classical exposes Compose test tags as virtual view IDs. Native actions stay with the provider. */
internal object ClassicalNavigationSemantics {
    var trace = ""
        private set

    private val tags = setOf("navigation_home", "navigation_library", "navigation_search")
    private val childId by lazy {
        runCatching {
            AccessibilityNodeInfo::class.java.getDeclaredMethod("getChildId", Int::class.javaPrimitiveType)
                .apply { isAccessible = true }
        }.onFailure { trace += " error=$it" }.getOrNull()
    }

    data class Tab(val tag: String, val virtualId: Int, val bounds: Rect, val selected: Boolean)
    data class Player(
        val body: Int, val artwork: Int, val touch: Int, val play: Int, val next: Int,
        val bounds: Rect, val playBounds: Rect, val nextBounds: Rect, val revision: Int,
    )
    data class Toolbar(val layer: Int, val menu: Int, val cast: Rect, val overflow: Rect)

    data class Row(
        val owner: View, val provider: AccessibilityNodeProvider, val tabs: List<Tab>,
        val branchId: Int, val player: Player?, val toolbar: Toolbar?, val mainScaffold: Boolean, val detailToolbar: Boolean,
    ) {
        val bounds = Rect().also { rect -> tabs.forEach { rect.union(it.bounds) } }

        fun playerAction(index: Int, longClick: Boolean): Boolean {
            val player = player ?: return false
            val (id, tag) = when (index) {
                1 -> player.play to "miniPlayerPlay"
                2 -> player.next to "miniPlayerNext"
                else -> player.touch to null
            }
            if (!owner.isShown || owner.accessibilityNodeProvider !== provider) return false
            val node = provider.createAccessibilityNodeInfo(id) ?: return false
            return try {
                val expected = if (tag == null) node.viewIdResourceName.isNullOrEmpty() else node.viewIdResourceName == tag
                expected && node.isVisibleToUser && node.isEnabled &&
                    if (longClick) node.isLongClickable && provider.performAction(id, AccessibilityNodeInfo.ACTION_LONG_CLICK, null)
                    else node.isClickable && provider.performAction(id, AccessibilityNodeInfo.ACTION_CLICK, null)
            } finally {
                @Suppress("DEPRECATION")
                node.recycle()
            }
        }

        fun liveSelection(): Int? {
            if (!owner.isShown || owner.accessibilityNodeProvider !== provider) return null
            var selected = -1
            for ((index, tab) in tabs.withIndex()) {
                val node = provider.createAccessibilityNodeInfo(tab.virtualId) ?: return null
                try {
                    if (node.viewIdResourceName != tab.tag || !node.isVisibleToUser) return null
                    if (node.isSelected) {
                        if (selected >= 0) return null
                        selected = index
                    }
                } finally {
                    @Suppress("DEPRECATION")
                    node.recycle()
                }
            }
            return selected.takeIf { it >= 0 }
        }

        fun select(index: Int): Boolean {
            val tab = tabs.getOrNull(index) ?: return false
            if (!owner.isShown || owner.accessibilityNodeProvider !== provider) return false
            val node = provider.createAccessibilityNodeInfo(tab.virtualId) ?: return false
            return try {
                node.viewIdResourceName == tab.tag && node.isVisibleToUser &&
                    node.isEnabled && node.isClickable &&
                    provider.performAction(tab.virtualId, AccessibilityNodeInfo.ACTION_CLICK, null)
            } finally {
                @Suppress("DEPRECATION")
                node.recycle()
            }
        }
    }

    fun find(root: View): Row? {
        trace = "no provider"
        val pending = ArrayDeque<View>()
        pending.add(root)
        var row: Row? = null
        var budget = 96
        while (pending.isNotEmpty() && budget-- > 0) {
            val view = pending.removeFirst()
            if (!view.isShown) continue
            val provider = view.accessibilityNodeProvider
            if (provider != null) {
                val candidate = read(view, provider)
                if (candidate != null) {
                    if (row != null) return null
                    row = candidate
                    continue
                }
            }
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) pending.add(view.getChildAt(index))
            }
        }
        return row.takeIf { pending.isEmpty() }
    }

    private fun read(owner: View, provider: AccessibilityNodeProvider): Row? = runCatching {
        trace = "child id unavailable"
        val readChildId = childId ?: return null
        trace = "walking provider"
        val pending = ArrayDeque<Int>()
        val parents = HashMap<Int, Int>()
        val boxes = HashMap<Int, Rect>()
        val childCounts = HashMap<Int, Int>()
        val playerTags = HashMap<String, Int>()
        val clickable = HashSet<Int>()
        val fingerprints = HashMap<Int, Int>()
        val castLabels = listOf("mr_cast_button_connected", "mr_cast_button_connecting",
            "mr_cast_button_disconnected", "content_description_chromecast").mapNotNull { name ->
            val id = owner.resources.getIdentifier(name, "string", targetSpec.packageName)
            if (id != 0) owner.resources.getString(id) else null
        }.toSet()
        val castNodes = HashSet<Int>()
        val overflowNodes = HashSet<Int>()
        val backNodes = HashSet<Int>()
        val seen = HashSet<Int>()
        val tabs = ArrayList<Tab>(tags.size)
        pending.add(AccessibilityNodeProvider.HOST_VIEW_ID)
        var budget = 320
        while (pending.isNotEmpty() && budget-- > 0) {
            val id = pending.removeFirst()
            if (!seen.add(id)) continue
            val node = provider.createAccessibilityNodeInfo(id) ?: continue
            try {
                if (!node.isVisibleToUser && id != AccessibilityNodeProvider.HOST_VIEW_ID) continue
                boxes[id] = Rect().also(node::getBoundsInScreen)
                childCounts[id] = node.childCount
                val tag = node.viewIdResourceName
                if (node.contentDescription?.toString() in castLabels) castNodes.add(id)
                if (tag == "more_options" && node.isClickable) overflowNodes.add(id)
                if (tag == "topBarBackButton") backNodes.add(id)
                if (node.isClickable && node.isLongClickable && tag.isNullOrEmpty()) clickable.add(id)
                if (tag == "miniPlayer" || tag == "expandedPlayerArtwork" ||
                    tag == "miniPlayerPlay" || tag == "miniPlayerNext") {
                    if (playerTags.put(tag, id) != null) playerTags[tag] = Int.MIN_VALUE
                }
                if (!node.text.isNullOrEmpty() || !node.contentDescription.isNullOrEmpty()) {
                    fingerprints[id] = 31 * (node.text?.toString()?.hashCode() ?: 0) +
                        (node.contentDescription?.toString()?.hashCode() ?: 0)
                }
                if (tag in tags) {
                    if (!node.isSelected && !node.isClickable) return null
                    val rect = Rect().also(node::getBoundsInScreen)
                    if (rect.isEmpty || !node.isEnabled || tabs.any { it.tag == tag }) return null
                    tabs.add(Tab(requireNotNull(tag), id, rect, node.isSelected))
                }
                for (index in 0 until node.childCount) {
                    val packed = readChildId.invoke(node, index) as Long
                    val child = (packed shr 32).toInt()
                    if (parents.put(child, id) != null) return null
                    pending.add(child)
                }
            } finally {
                @Suppress("DEPRECATION")
                node.recycle()
            }
        }
        trace = "nodes=${seen.size} pending=${pending.size} tabs=${tabs.size} selected=${tabs.count { it.selected }}"
        if (pending.isNotEmpty() || tabs.size != tags.size || tabs.count { it.selected } != 1) return null
        val sorted = tabs.sortedBy { it.bounds.left }
        if (sorted.zipWithNext().any { (a, b) ->
                a.bounds.right > b.bounds.left || a.bounds.top != b.bounds.top ||
                    a.bounds.bottom != b.bounds.bottom
            }) return null
        val screen = IntArray(2).also(owner::getLocationOnScreen)
        trace += " geometry verified"
        val bar = parents[sorted.first().virtualId] ?: return null
        if (childCounts[bar] != sorted.size || sorted.any { parents[it.virtualId] != bar }) return null
        var branch = bar
        repeat(2) {
            val parent = parents[branch] ?: return@repeat
            val box = boxes[parent] ?: return@repeat
            if (childCounts[parent] == 1 && box.width() == owner.width &&
                box.top >= screen[1] + owner.height * 0.65f &&
                box.bottom <= screen[1] + owner.height) branch = parent
        }
        trace += " branch found"
        val player = run {
            val body = playerTags["miniPlayer"] ?: return@run null
            val artwork = playerTags["expandedPlayerArtwork"] ?: return@run null
            val play = playerTags["miniPlayerPlay"] ?: return@run null
            val next = playerTags["miniPlayerNext"] ?: return@run null
            val common = parents[body] ?: return@run null
            if (parents[artwork] != common || parents[play] != body || parents[next] != body) return@run null
            val bodyBounds = boxes[body] ?: return@run null
            val artworkBounds = boxes[artwork] ?: return@run null
            val touch = clickable.singleOrNull {
                val box = boxes[it]
                parents[it] == common && childCounts[it] == 0 && box != null &&
                    box.contains(bodyBounds) && box.contains(artworkBounds) &&
                    box.top == bodyBounds.top && box.bottom == bodyBounds.bottom &&
                    box.width() >= owner.width * 0.8f &&
                    box.bottom <= sorted.first().bounds.top
            } ?: return@run null
            var revision = 0
            for ((id, hash) in fingerprints) {
                if (generateSequence(id) { parents[it] }.take(12).any { it == body || it == artwork }) {
                    revision += 31 * id + hash
                }
            }
            Player(body, artwork, touch, play, next, Rect(boxes.getValue(touch)), boxes.getValue(play),
                boxes.getValue(next), revision)
        }
        var mainScaffold = false
        val toolbar = run {
            val menu = overflowNodes.singleOrNull() ?: return@run null
            if (backNodes.isNotEmpty()) return@run null
            val buttons = parents[menu] ?: return@run null
            val layer = parents[buttons] ?: return@run null
            val menuBox = boxes[menu] ?: return@run null
            val buttonsBox = boxes[buttons] ?: return@run null
            val layerBox = boxes[layer] ?: return@run null
            if (childCounts[layer] != 1 || layerBox.width() != owner.width ||
                buttonsBox.width() != owner.width || !buttonsBox.contains(menuBox) ||
                menuBox.top > screen[1] + owner.height * .2f ||
                menuBox.right < screen[0] + owner.width * .9f) return@run null
            mainScaffold = true
            val cast = boxes.entries.singleOrNull { (id, rect) ->
                id != menu && parents[id] == buttons && rect.top == menuBox.top &&
                    rect.bottom == menuBox.bottom && rect.right == menuBox.left &&
                    kotlin.math.abs(rect.width() - menuBox.width()) <= 2 &&
                    (id in castNodes || castNodes.any { child ->
                        generateSequence(child) { parents[it] }.take(6).any { it == id }
                    })
            }?.value ?: nativeCast(owner, castLabels, menuBox) ?: return@run null
            if (!buttonsBox.contains(cast)) return@run null
            Toolbar(layer, menu, Rect(cast), Rect(menuBox))
        }
        val row = Row(owner, provider, sorted, branch, player, toolbar, mainScaffold, backNodes.isNotEmpty())
        row.takeIf {
            row.bounds.top >= screen[1] + owner.height * 0.65f &&
                row.bounds.width() >= owner.width * 0.65f
        }
    }.onFailure { trace += " error=$it" }.getOrNull()
    private fun nativeCast(owner: View, labels: Set<String>, menu: Rect): Rect? {
        val pending = ArrayDeque<View>()
        pending.add(owner)
        var budget = 96
        var found: Rect? = null
        while (pending.isNotEmpty() && budget-- > 0) {
            val view = pending.removeFirst()
            if (!view.isShown) continue
            if (view.contentDescription?.toString() in labels) {
                val screen = IntArray(2).also(view::getLocationOnScreen)
                val actual = Rect(screen[0], screen[1], screen[0] + view.width, screen[1] + view.height)
                val expected = Rect(menu).apply { offset(-menu.width(), 0) }
                if (expected.contains(actual) && !actual.isEmpty) {
                    if (found != null) return null
                    found = expected
                }
            }
            if (view is ViewGroup) {
                for (index in 0 until minOf(16, view.childCount)) pending.add(view.getChildAt(index))
            }
        }
        return found.takeIf { pending.isEmpty() }
    }
}

