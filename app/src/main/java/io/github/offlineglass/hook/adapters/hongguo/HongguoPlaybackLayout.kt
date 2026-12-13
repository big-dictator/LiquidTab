package io.github.offlineglass.hook.adapters.hongguo

import android.content.Context
import android.os.SystemClock
import android.os.Trace
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.SeekBar
import android.widget.TextView
import io.github.offlineglass.BuildConfig
import io.github.offlineglass.hook.GlassHostLayout
import java.lang.reflect.Method
import kotlin.math.roundToInt

/** Homepage video overlays share the native player page, independently of its bottom tab row. */
internal class HongguoPlaybackLayout {
    private data class Target(
        val view: View,
        val track: View? = null,
    )
    private class Player(
        val view: FrameLayout,
        val viewport: View?,
        val owner: FrameLayout,
        val targets: List<Target>,
        val nextCheck: Long,
    ) {
        val children = owner.childCount
    }
    private data class SeekAccessors(val track: Method, val artworkRoot: Method, val thumb: Method)
    private data class Shift(val original: Float, val applied: Float)

    private var observer: ViewTreeObserver? = null
    private var nativeScene: View? = null
    private var nativeChannel: String? = null
    private var dirty = true
    private var nextScan = 0L
    private var players = emptyList<Player>()
    private var rightControlsType: Class<*>? = null
    private var resolvedRightControls = false
    private val shifts = mutableMapOf<View, Shift>()
    private val feedViewport = HongguoFeedViewport()
    private val seekAccessors = mutableMapOf<Class<*>, SeekAccessors?>()
    private val onLayout = ViewTreeObserver.OnGlobalLayoutListener { dirty = true }
    private val rootLocation = IntArray(2)
    private val targetLocation = IntArray(2)
    private val playerLocation = IntArray(2)
    private val viewportLocation = IntArray(2)
    private val playerSearch = ArrayDeque<ViewGroup>()

    fun update(host: GlassHostLayout, source: ViewGroup?, scene: View?, channel: String?) {
        val root = host.parent as? ViewGroup ?: return clear()
        if (!host.config.enabled || !host.isShown || !host.barVisibilityTarget ||
            source?.isShown != true || host.height <= 0 || root.height <= root.width
        ) return clear()
        if (scene == null) return

        val treeObserver = root.viewTreeObserver
        if (observer !== treeObserver) {
            clear()
            observer = treeObserver
            treeObserver.addOnGlobalLayoutListener(onLayout)
        }
        if (nativeScene !== scene || nativeChannel != channel) {
            nativeScene = scene
            nativeChannel = channel
            dirty = true
            nextScan = 0L
        }
        val now = SystemClock.uptimeMillis()
        if (dirty && now >= nextScan) {
            dirty = false
            nextScan = now + if (players.isEmpty()) 350L else 180L
            val tracing = BuildConfig.DEBUG && Trace.isEnabled()
            if (tracing) Trace.beginSection("LiquidTab.HongguoPlaybackBind")
            try {
                players = discover(root, scene, host.context.classLoader, now)
                shifts.keys.filter { view -> players.none { player -> player.targets.any { it.view === view } } }
                    .forEach(::restore)
            } finally {
                if (tracing) Trace.endSection()
            }
        }
        feedViewport.apply()
        if (players.isEmpty()) return

        root.getLocationOnScreen(rootLocation)
        // Keep drag scale and translation out of the player coordinate system.
        if (!host.isLaidOut || host.isLayoutRequested || host.barVisibilityAnimating) return
        val barTop = rootLocation[1] + host.top - root.scrollY
        val bottomGap = (rootLocation[1] + root.height - barTop - host.height).coerceAtLeast(0)
        val progressGap = bottomGap / 2
        val controlGap = progressGap + (4f * host.resources.displayMetrics.density).roundToInt()
        for (player in players) {
            if (!player.view.isAttachedToWindow) continue
            player.view.getLocationOnScreen(playerLocation)
            val viewport = player.viewport
            val pageOffset = if (viewport != null) {
                viewport.getLocationOnScreen(viewportLocation)
                playerLocation[1] - viewportLocation[1] - viewport.paddingTop
            } else 0
            val commonBottom = playerLocation[1] + player.view.height - pageOffset
            for ((view, track) in player.targets) {
                if (!view.isAttachedToWindow || !view.isShown || view.height == 0 || track?.isShown == false) {
                    restore(view)
                    continue
                }
                val current = view.translationY
                val previous = shifts[view]?.takeIf { it.applied == current }
                val original = previous?.original ?: current
                val nativeBottom = if (track == null) commonBottom else {
                    track.getLocationOnScreen(targetLocation)
                    targetLocation[1] + trackEdge(track) + (original - current).roundToInt() - pageOffset
                }
                val gap = if (track != null) progressGap else controlGap
                val lift = (nativeBottom - (barTop - gap)).coerceAtLeast(0)
                if (lift == 0 || lift > host.height + bottomGap + gap) {
                    restore(view)
                    continue
                }
                val translated = original - lift
                if (current != translated || previous == null) {
                    view.translationY = translated
                    shifts[view] = Shift(original, translated)
                }
            }
        }
    }

    private fun trackEdge(track: View): Int {
        val drawableBottom = (track as? SeekBar)?.progressDrawable?.bounds
            ?.takeUnless { it.isEmpty }?.bottom
        return when {
            drawableBottom != null -> (track.paddingTop + drawableBottom).coerceIn(0, track.height)
            track is SeekBar -> track.height
            // The native series track draws through the middle of its touch area.
            else -> ((track.height + track.paddingTop) / 2).coerceIn(0, track.height)
        }
    }

    private fun discover(root: ViewGroup, scene: View, loader: ClassLoader, now: Long): List<Player> {
        if (!resolvedRightControls) {
            rightControlsType = resolveRightControlsType(loader)
            resolvedRightControls = true
        }
        val playerRoots = findPlayers(root, scene)
        val pages = playerRoots.map { player ->
            val viewport = generateSequence(player.parent as? View) { it.parent as? View }
                .take(4).firstOrNull { it.hasType(VIDEO_PAGER) }
                ?.takeIf { player.height >= it.height * .8f }
            player to viewport
        }
        feedViewport.bind(root, pages.mapNotNull { (player, viewport) -> viewport?.let { player to it } })
        return pages.mapNotNull { (player, viewport) ->
            // The fullscreen-capable variant adds overlay siblings in SingleTouchFrameLayout.
            val owner = (player.parent as? FrameLayout)?.takeIf { it.hasType(SINGLE_TOUCH_OWNER) } ?: player
            val previous = players.firstOrNull { it.view === player && it.viewport === viewport && it.owner === owner }
            if (previous != null && owner.childCount == previous.children && now < previous.nextCheck &&
                previous.targets.all { it.view.isAttachedToWindow && it.track?.isAttachedToWindow != false }
            ) return@mapNotNull previous
            val children = descendants(owner, depthLimit = 10, budget = 768)
                ?: return@mapNotNull null
            val tracks = children.filter {
                (it is SeekBar || it.hasType(SERIES_SEEK_TRACK)) &&
                    it.width >= owner.width * .45f && it.height in 1..(owner.height / 5)
            }
            val progress = tracks.singleOrNull()?.let { track ->
                val layer = progressLayer(track, owner)
                if (layer != null || track is SeekBar) Target(layer ?: track, track)
                else null
            }
            val controls = children.filterIsInstance<ViewGroup>().filter {
                it.width > 0 && it.height in 1..(owner.height / 2) &&
                    (progress == null || it !== progress.view && !isAncestor(it, progress.view) &&
                        !isAncestor(progress.view, it))
            }
            val info = controls.filter { it.hasType(INFO_PANEL) }.singleOrNull()
            val footer = controls.filter { resourceName(it) == "bottom_relate_series_container" }
                .singleOrNull()
            val right = rightActionsWrapper(controls, owner)
            val fullScreen = findFullscreenEntrance(player, owner)
            player.getLocationOnScreen(playerLocation)
            val independent = listOfNotNull(info, footer, right).filter { view ->
                // Only overlays belonging to the lower part of this player qualify.
                view.getLocationOnScreen(targetLocation)
                targetLocation[1] + view.height > playerLocation[1] + player.height / 2
            } + listOfNotNull(fullScreen)
            val targets = independent.filter { view ->
                independent.none { other -> other !== view && isAncestor(other, view) }
            }.map { Target(it) } + listOfNotNull(progress)
            Player(player, viewport, owner, targets, now + if (targets.isEmpty()) 400L else 1_200L)
        }
    }

    /** The native portrait player puts the icon-and-label action in its own click container. */
    private fun findFullscreenEntrance(player: FrameLayout, owner: FrameLayout): View? {
        val roots = if (owner === player) listOf(player) else listOf(player, owner)
        var result: View? = null
        for (root in roots) for (i in 0 until root.childCount) {
            val overlay = root.getChildAt(i) as? RelativeLayout ?: continue
            if (overlay.width < player.width * .85f) continue
            for (j in 0 until overlay.childCount) {
                val click = overlay.getChildAt(j) as? LinearLayout ?: continue
                val placement = click.layoutParams as? RelativeLayout.LayoutParams ?: continue
                if (placement.width != ViewGroup.LayoutParams.WRAP_CONTENT ||
                    placement.height != ViewGroup.LayoutParams.WRAP_CONTENT || click.childCount != 1
                ) continue
                val content = click.getChildAt(0) as? LinearLayout ?: continue
                if (content.orientation != LinearLayout.HORIZONTAL || content.childCount != 2 ||
                    content.getChildAt(0) !is ImageView
                ) continue
                val label = content.getChildAt(1) as? TextView ?: continue
                if (label.text.toString().trim() != "全屏观看") continue
                if (result != null && result !== click) return null
                result = click
            }
        }
        return result
    }

    /** Find full-size playback holders without entering each holder's media or controls. */
    private fun findPlayers(root: ViewGroup, scene: View): List<FrameLayout> {
        if (scene !is ViewGroup) return emptyList()
        val result = ArrayList<FrameLayout>(4)
        val probeWidth = root.width * .6f
        val probeHeight = root.height * .4f
        playerSearch.add(scene)
        var remaining = 512
        try {
            while (playerSearch.isNotEmpty() && remaining-- > 0) {
                val group = playerSearch.removeFirst()
                if (group.visibility != View.VISIBLE || group.width < probeWidth || group.height < probeHeight) continue
                if (group is FrameLayout && group.hasType(SEEK_GESTURE_OWNER) &&
                    group.width >= root.width * .65f && group.height >= root.height / 2
                ) {
                    result.add(group)
                    continue
                }
                for (i in 0 until group.childCount) {
                    val child = group.getChildAt(i) as? ViewGroup ?: continue
                    if (child.width >= probeWidth && child.height >= probeHeight) playerSearch.add(child)
                }
            }
            return result.takeIf { playerSearch.isEmpty() }.orEmpty()
        } finally {
            playerSearch.clear()
        }
    }

    private fun rightActionsWrapper(controls: List<ViewGroup>, owner: ViewGroup): ViewGroup? {
        val nativeRight = controls.filter { rightControlsType?.isInstance(it) == true }.singleOrNull()
            ?: controls.filter { it.hasType(RIGHT_ACTION_COLUMN) }.singleOrNull()
            ?: return null
        // Red Fruit animates its inner rail using translationY. Apply the lift to the
        // single-child placement frame owned by the full-width playback overlay.
        return generateSequence(nativeRight.parent as? ViewGroup) { it.parent as? ViewGroup }
            .take(4).takeWhile { it !== owner }.filter { candidate ->
                val overlay = candidate.parent as? ViewGroup ?: return@filter false
                candidate.javaClass == FrameLayout::class.java && candidate.childCount == 1 &&
                    candidate.width in 1..(owner.width / 3) && candidate.height > 0 &&
                    overlay.width >= owner.width * .85f && candidate.left >= overlay.width / 2 &&
                    candidate.right <= overlay.width && (overlay === owner || overlay.parent === owner)
            }.toList().singleOrNull()
    }

    private fun progressLayer(track: View, owner: ViewGroup): ViewGroup? {
        val layers = generateSequence(track.parent as? ViewGroup) { it.parent as? ViewGroup }
            .take(4).takeWhile { it !== owner }
            .filter { it.width >= owner.width * .45f && it.height in 1..(owner.height / 5) }
            .filter { layer ->
                val type = layer.javaClass
                if (!seekAccessors.containsKey(type)) seekAccessors[type] = progressAccessors(type)
                val accessors = seekAccessors[type] ?: return@filter false
                runCatching {
                    val artworkRoot = accessors.artworkRoot.invoke(layer) as? ViewGroup
                    val thumb = accessors.thumb.invoke(layer) as? View
                    accessors.track.invoke(layer) === track && artworkRoot != null &&
                        isAncestor(layer, artworkRoot) && isAncestor(artworkRoot, track) &&
                        thumb != null && isAncestor(artworkRoot, thumb)
                }.getOrDefault(false)
            }.toList()
        return layers.singleOrNull()
    }

    private fun progressAccessors(type: Class<*>): SeekAccessors? = runCatching {
        val track = type.getMethod("getSeekBar")
        val root = type.getMethod("getRoot")
        val thumb = type.getMethod("getThumbView")
        if (!View::class.java.isAssignableFrom(track.returnType) ||
            !ViewGroup::class.java.isAssignableFrom(root.returnType) ||
            !View::class.java.isAssignableFrom(thumb.returnType)
        ) return null
        SeekAccessors(track, root, thumb)
    }.getOrNull()

    private fun resourceName(view: View): String? =
        if (view.id == View.NO_ID) null
        else runCatching { view.resources.getResourceEntryName(view.id) }.getOrNull()

    private fun descendants(root: View, depthLimit: Int, budget: Int): List<View>? {
        val queue = ArrayDeque<Pair<View, Int>>()
        queue.add(root to 0)
        val visible = ArrayList<View>()
        var remaining = budget
        while (queue.isNotEmpty() && remaining-- > 0) {
            val (view, depth) = queue.removeFirst()
            if (view.visibility != View.VISIBLE) continue
            visible.add(view)
            if (view is ViewGroup && depth < depthLimit) {
                for (index in 0 until view.childCount) queue.add(view.getChildAt(index) to depth + 1)
            }
        }
        return visible.takeIf { queue.isEmpty() }
    }

    private fun isAncestor(ancestor: View, child: View): Boolean {
        var parent = child.parent as? View
        while (parent != null && parent !== ancestor) parent = parent.parent as? View
        return parent === ancestor
    }

    private fun View.hasType(name: String): Boolean {
        var type: Class<*>? = javaClass
        while (type != null) {
            if (type.name == name) return true
            type = type.superclass
        }
        return false
    }

    // ShortSeriesRightView constructs its frame through this public factory.
    // Discover the current return type through the factory and asView contracts.
    private fun resolveRightControlsType(loader: ClassLoader): Class<*>? = runCatching {
        val api = loader.loadClass(RIGHT_CONTROLS_FACTORY)
        val controller = api.getMethod("createRightInteractionRootView", Context::class.java).returnType
        controller.getMethod("asView").returnType.takeIf {
            it !== FrameLayout::class.java && FrameLayout::class.java.isAssignableFrom(it)
        }
    }.getOrNull()

    private fun restore(view: View) {
        val shift = shifts.remove(view) ?: return
        if (view.translationY == shift.applied) view.translationY = shift.original
    }

    fun clear() {
        if (observer == null) return
        observer?.takeIf { it.isAlive }?.removeOnGlobalLayoutListener(onLayout)
        observer = null
        nativeScene = null
        nativeChannel = null
        shifts.keys.toList().forEach(::restore)
        feedViewport.clear()
        players = emptyList()
        nextScan = 0L
        dirty = true
    }

    private companion object {
        const val SEEK_GESTURE_OWNER =
            "com.dragon.read.component.shortvideo.impl.shortserieslayer.progressbarlayer.ExpandSeekBarDragFrameLayout"
        const val SINGLE_TOUCH_OWNER = "com.dragon.read.component.shortvideo.impl.fullscreen.SingleTouchFrameLayout"
        const val INFO_PANEL = "com.dragon.read.component.shortvideo.impl.infopanel.ShortSeriesInfoPanelV2"
        const val VIDEO_PAGER = "androidx.viewpager2.widget.ViewPager2"
        const val SERIES_SEEK_TRACK = "com.dragon.read.component.seriessdk.ui.progressbarlayer.SSSeekBarFixed"
        const val RIGHT_ACTION_COLUMN =
            "com.dragon.read.component.shortvideo.impl.rightview.LimitHeightByChildrenConstraintLayout"
        const val RIGHT_CONTROLS_FACTORY = "com.dragon.read.component.shortvideo.ssbiz.SSBizShortVideoApi"
    }
}
