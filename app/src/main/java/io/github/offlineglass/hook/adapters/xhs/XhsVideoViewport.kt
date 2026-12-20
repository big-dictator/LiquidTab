package io.github.offlineglass.hook.adapters.xhs

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowInsets
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.util.WeakHashMap

/** 9.51: the player-only layer ends above BottomBarContainerView (2448/2656
 * on the inspected phone). Extend only that layer and its player, never the
 * guideline/control siblings. Keep native aspect-ratio/render measurement.
 */
internal object XhsVideoViewport {
    private const val ACTIVITY = "com.xingin.matrix.detail.activity.DetailFeedActivity"
    private const val ITEM = "com.xingin.matrix.detail.item.video.VideoFeedItemView"
    private const val PLAYER = "com.xingin.matrix.detail.item.video.player.VideoItemPlayerView"
    private const val BAR = "com.xingin.videofeed.container.bottombar.BottomBarContainerView"
    private val sessions = WeakHashMap<Activity, Session>()
    fun install() {
        for (event in listOf("onPostResume", "onStop", "onDestroy")) {
            XposedBridge.hookAllMethods(Activity::class.java, event, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    if (activity.javaClass.name != ACTIVITY) return
                    when (event) {
                        "onPostResume" -> sessions.getOrPut(activity) { Session(activity) }.start()
                        "onStop" -> sessions[activity]?.stop()
                        else -> sessions.remove(activity)?.stop()
                    }
                }
            })
        }
    }

    private class Session(activity: Activity) : ViewTreeObserver.OnPreDrawListener {
        private val root = activity.window.decorView as ViewGroup
        private val players = ArrayList<View>()
        private val visiblePlayers = ArrayList<View>()
        private val bars = ArrayList<View>()
        private val actionRows = LinkedHashMap<View, XhsVideoActionRow>()
        private val unmatched = HashSet<View>()
        private val visibleRows = ArrayList<XhsVideoActionRow>()
        private val scrims = ArrayList<View>()
        private val scrimBackgrounds = WeakHashMap<View, Drawable>()
        private val scrimIds = listOf("video_feed_top_mask", "video_feed_bottom_mask").map {
            root.resources.getIdentifier(it, "id", root.context.packageName)
        }
        private val originals = WeakHashMap<View, ViewGroup.LayoutParams>()
        private val backgrounds = WeakHashMap<View, Drawable?>()
        private var lastScan = 0L
        private var structureDirty = true
        private var listening = false
        private val visible = Rect()
        private val buttons = XhsVideoButtons()
        private val constraints = mapOf("topToTop" to 0, "topToBottom" to -1,
            "bottomToTop" to -1, "bottomToBottom" to 0,
            "topMargin" to 0, "bottomMargin" to 0)
        private data class Accessors(val constraints: Map<String, java.lang.reflect.Field>, val bias: java.lang.reflect.Field)
        private val fields = HashMap<Class<*>, Accessors>()
        private val layoutListener = ViewTreeObserver.OnGlobalLayoutListener { structureDirty = true }
        fun start() {
            if (listening) return
            listening = true
            lastScan = 0L
            structureDirty = true
            root.viewTreeObserver.addOnPreDrawListener(this)
            root.viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
            root.invalidate()
        }
        override fun onPreDraw(): Boolean {
            val portrait = root.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
            val keyboard = root.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true
            if (!portrait || keyboard) { restore(); return true }
            val now = SystemClock.uptimeMillis()
            val scan = lastScan == 0L || structureDirty && now - lastScan >= 100L || now - lastScan >= 500L
            if (scan) {
                lastScan = now
                structureDirty = false
                players.clear(); bars.clear(); scrims.clear(); unmatched.clear()
                fun visit(view: View) {
                    if (view is io.github.offlineglass.hook.adapters.AdapterOwnedOverlay || !view.isShown) return
                    if (view.javaClass.name == ITEM && view is ViewGroup) {
                        for (id in scrimIds) {
                            if (id == 0) continue
                            val scrim = view.findViewById<View>(id) ?: continue
                            val chrome = scrim.parent as? ViewGroup ?: continue
                            if (scrim.javaClass == View::class.java && !scrim.isClickable &&
                                chrome.parent === view && scrim.width == view.width &&
                                (scrim.background is GradientDrawable || scrimBackgrounds.containsKey(scrim))) {
                                scrims.add(scrim)
                            }
                        }
                    }
                    if (view.javaClass.name == PLAYER) { players.add(view); return }
                    if (view.javaClass.name == BAR) { bars.add(view); return }
                    if (view is ViewGroup) for (i in 0 until view.childCount) visit(view.getChildAt(i))
                }
                visit(root)
            }
            val enabled = buttons.isEnabled(root)
            if (enabled) {
                for (scrim in scrims) {
                    val background = scrim.background as? GradientDrawable ?: continue
                    scrimBackgrounds[scrim] = background
                    scrim.background = null
                }
            } else restoreScrims()
            var activePlayer: View? = null
            var activeArea = 0L
            visiblePlayers.clear()
            visibleRows.clear()
            for (player in players) {
                if (!player.isAttachedToWindow || !player.getGlobalVisibleRect(visible)) continue
                val layer = player.parent as? ViewGroup ?: continue
                val parent = layer.parent as? ViewGroup ?: continue
                val nested = parent.javaClass.name != ITEM
                val item = if (nested) parent.parent as? ViewGroup ?: continue else parent
                if (item.javaClass.name != ITEM || layer.javaClass.name !=
                    "androidx.constraintlayout.widget.ConstraintLayout" ||
                    layer.width < item.width * .9f || item.height < root.height * .8f) continue
                if (nested) {
                    if (!enabled || player in unmatched) continue
                    var row = actionRows[player]
                    if (scan || row == null) {
                        val found = XhsVideoActionRow.find(player, item, parent, layer, row)
                        if (found == null) {
                            unmatched.add(player)
                            continue
                        }
                        if (row !== found) {
                            row?.release()
                            actionRows[player] = found
                        }
                        row = found
                    }
                    if (!row.sync()) {
                        unmatched.add(player)
                        continue
                    }
                    visibleRows.add(row)
                } else if (!extend(layer, item.height) || !extend(player, 0)) continue
                visiblePlayers.add(player)
                val area = visible.width().toLong() * visible.height()
                if (area > activeArea) {
                    activeArea = area
                    activePlayer = player
                }
            }
            for (bar in bars) {
                if (activePlayer == null) continue
                if (!backgrounds.containsKey(bar)) backgrounds[bar] = bar.background
                if (bar.background != null) bar.background = null
            }
            buttons.update(root, bars, activePlayer, visiblePlayers, visibleRows)
            if (actionRows.size != visibleRows.size) {
                val iterator = actionRows.values.iterator()
                while (iterator.hasNext()) {
                    val row = iterator.next()
                    if (row !in visibleRows) {
                        row.release()
                        iterator.remove()
                    }
                }
            }
            return true
        }
        private fun extend(view: View, height: Int): Boolean {
            val params = view.layoutParams ?: return false
            if (params.javaClass.name != "androidx.constraintlayout.widget.ConstraintLayout\$LayoutParams") return false
            return runCatching {
                val type = params.javaClass
                val handles = fields.getOrPut(type) {
                    Accessors(constraints.keys.associateWith(type::getField), type.getField("verticalBias"))
                }
                val accessors = handles.constraints
                val verticalBias = handles.bias
                if (params.height == height && constraints.all { (key, value) ->
                        accessors.getValue(key).getInt(params) == value } &&
                    verticalBias.getFloat(params) == 0f) return true
                if (!originals.containsKey(view)) {
                    originals[view] = type.getConstructor(ViewGroup.LayoutParams::class.java)
                        .newInstance(params) as ViewGroup.LayoutParams
                }
                for ((key, value) in constraints) accessors.getValue(key).setInt(params, value)
                // Native split-layer constraints can retain the old bottom
                // boundary during layout. Fixed full-screen height plus the
                // default .5 bias put this layer at -103..2553 on a 2656px
                // screen. Anchor overflow to the top, never center it upward.
                verticalBias.setFloat(params, 0f)
                params.height = height
                view.layoutParams = params
                true
            }.onFailure { android.util.Log.w("LiquidTabInject", "XHS video viewport unavailable", it) }.getOrDefault(false)
        }
        private fun restore() {
            buttons.restore()
            actionRows.values.forEach { it.release() }
            actionRows.clear()
            unmatched.clear()
            visibleRows.clear()
            lastScan = 0L
            restoreScrims()
            originals.forEach { (view, params) -> view.layoutParams = params }
            originals.clear()
            backgrounds.forEach { (view, background) -> if (view.background == null) view.background = background }
            backgrounds.clear()
        }
        private fun restoreScrims() {
            scrimBackgrounds.forEach { (view, background) -> if (view.background == null) view.background = background }
            scrimBackgrounds.clear()
        }
        fun stop() {
            if (listening && root.viewTreeObserver.isAlive) root.viewTreeObserver.removeOnPreDrawListener(this)
            if (listening && root.viewTreeObserver.isAlive) root.viewTreeObserver.removeOnGlobalLayoutListener(layoutListener)
            listening = false
            restore()
            players.clear(); visiblePlayers.clear(); bars.clear(); scrims.clear()
        }
    }
}
