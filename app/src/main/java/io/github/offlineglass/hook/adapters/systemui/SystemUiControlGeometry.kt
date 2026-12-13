package io.github.offlineglass.hook.adapters.systemui

import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.graphics.drawable.AnimatedVectorDrawable
import android.graphics.drawable.Drawable
import io.github.offlineglass.config.ControlCenterCardMetrics
import io.github.offlineglass.config.ControlCenterLayout
import io.github.offlineglass.config.ControlCenterStack
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import io.github.offlineglass.rendering.StaticTileGlyph
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Matches radius overrides to the native recycler and its material views. */
internal object SystemUiControlGeometry {
    private val roles = WeakHashMap<View, String>()
    private class Key(parent: ViewGroup, val value: String) { val parent = WeakReference(parent) }
    private val keys = WeakHashMap<View, Key>()
    private var overrides: Map<String, Float> = emptyMap()
    data class TileLabel(val text: String, val state: Int, val color: Int)
    class WideTile(val radius: Float, val metrics: ControlCenterCardMetrics) {
        val paint = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        val bounds = android.graphics.Rect()
        var label: TileLabel? = null
        var displayText = ""
        var measuredWidth = -1
        private var sampledGlyph = WeakReference<Drawable>(null)
        private var paintedShare = 1f

        fun glyphExtent(glyph: Drawable, viewport: Int): Int {
            if (sampledGlyph.get() !== glyph) {
                sampledGlyph = WeakReference(glyph)
                paintedShare = if (glyph is AnimatedVectorDrawable)
                    runCatching { StaticTileGlyph.paintedShare(glyph) }.getOrDefault(1f) else 1f
            }
            return metrics.wideIconExtent(viewport, paintedShare)
        }
    }
    private val wideTiles = WeakHashMap<View, WideTile>()
    private val compactNetworkCards = WeakHashMap<View, Float>()
    private val compactFusion = WeakHashMap<View, Float>()
    private val fusionBase = WeakHashMap<View, Float>()
    private val stackRadiusLimits = WeakHashMap<View, Float>()
    private data class StackDetailRadius(val native: Float, val limit: Float)
    private val stackDetailRadii = WeakHashMap<View, StackDetailRadius>()
    private val tileImages = WeakHashMap<View, WeakReference<ImageView>>()
    private val tileKeys = WeakHashMap<View, String>()
    private val labels = WeakHashMap<ImageView, TileLabel>()
    private val metrics = WeakHashMap<android.content.res.Resources, ControlCenterCardMetrics>()

    fun bindTile(owner: View, image: ImageView) {
        tileImages[owner] = WeakReference(image)
    }

    fun tileImage(owner: View): ImageView? = tileImages[owner]?.get()
    fun tileKey(owner: View): String? = tileKeys[owner]
    fun setTileKey(owner: View, key: String) {
        tileKeys[owner] = key
        tileImage(owner)?.let { identify(it, key) }
    }
    fun clearTileKey(owner: View) { tileKeys.remove(owner) }

    fun updateTileLabel(owner: View, view: ImageView, text: CharSequence?, state: Int) {
        val res = owner.resources
        val variant = when (state) { 2 -> "enabled"; 1 -> "disabled"; else -> "unavailable" }
        val id = res.getIdentifier("qs_card_primary_text_${variant}_color", "color", "miui.systemui.plugin")
        val color = if (id == 0) android.graphics.Color.WHITE else owner.context.getColor(id)
        val label = TileLabel(text?.toString().orEmpty(), state, color)
        if (labels.put(view, label) != label) view.invalidate()
    }

    fun tileLabel(view: ImageView): TileLabel? = labels[view]

    fun setWideTile(view: View, radius: Float?, resources: android.content.res.Resources? = null) {
        if (wideTiles[view]?.radius == radius) return
        if (radius == null) wideTiles.remove(view) else wideTiles[view] = WideTile(radius,
            if (resources == null) ControlCenterCardMetrics.read(null)
            else metrics.getOrPut(resources) { ControlCenterCardMetrics.read(resources) })
        view.invalidateOutline()
        view.invalidate()
    }

    fun wideTileRadius(view: View): Float? = wideTiles[view]?.radius
    fun wideTile(view: View): WideTile? = wideTiles[view]
    fun nativeCardRadius(view: View): Float? = compactNetworkCards[view] ?: compactFusion[view] ?:
        wideTileRadius(view) ?: fusionBase[view]

    // external_entry_background uses this dimension. SOLID_BACKGROUND reports a
    // plain rectangle while the plugin swaps the drawable during a material bind.
    fun bindFusionRadius(view: View, resources: android.content.res.Resources = view.resources) {
        val id = resources.getIdentifier("control_center_universal_corner_radius", "dimen", "miui.systemui.plugin")
        if (id == 0) return
        val radius = try { resources.getDimensionPixelSize(id).toFloat() }
            catch (_: android.content.res.Resources.NotFoundException) { return }
        if (radius <= 0f || fusionBase.put(view, radius) == radius) return
        view.invalidateOutline()
        view.invalidate()
    }

    fun hasFusionRadius(view: View) = fusionBase.containsKey(view)

    fun compactNetwork(view: View) = compactNetworkCards.containsKey(view)

    fun setCompactNetwork(view: View, radius: Float?) {
        if (compactNetworkCards[view] == radius) return
        if (radius == null) compactNetworkCards.remove(view) else compactNetworkCards[view] = radius
        view.invalidateOutline()
        view.invalidate()
    }

    fun setCompactFusion(view: View, radius: Float?) {
        if (compactFusion[view] == radius) return
        if (radius == null) compactFusion.remove(view) else {
            compactFusion[view] = radius
            identify(view, "fusion")
        }
        view.invalidateOutline()
        view.invalidate()
    }

    fun setOverrides(raw: String) { overrides = ControlCenterLayout.overrides(raw) }

    fun setStackRadiusLimit(view: View, radius: Float) { stackRadiusLimits[view] = radius }
    fun stackRadiusLimit(view: View): Float? = stackRadiusLimits[view]

    fun setStackDetailRadius(view: View, native: Float, limit: Float) {
        stackDetailRadii[view] = StackDetailRadius(native, limit)
    }

    fun stackDetailRadius(view: View, fallbackPercent: Float): Float? = stackDetailRadii[view]?.let {
        ControlCenterStack.detailRadius(view.width, view.height, it.native, percent(view) ?: fallbackPercent, it.limit)
    }

    fun usesSliderCurve(view: View): Boolean = !compactNetwork(view) &&
        (usesSliderCardCurve(view) || roles[view]?.let(ControlCenterLayout::usesSliderCurve) == true)
    fun usesSliderCardCurve(view: View): Boolean = !compactNetwork(view) &&
        (wideTiles.containsKey(view) || roles[view]?.let(ControlCenterLayout::usesSliderCardCurve) == true)
    fun isStackDetail(view: View): Boolean = roles[view]?.let(ControlCenterStack::isDetailCornerGroup) == true

    fun identify(view: View, role: String) {
        if (role.isBlank()) return
        val key = ControlCenterLayout.canonicalControlKey(role)
        if (roles.put(view, key) != key) {
            keys.remove(view)
            view.invalidateOutline()
            view.invalidate()
        }
    }

    fun percent(view: View): Float? {
        if (compactNetwork(view)) return overrides["radius:1x1"]
        if (roles[view] == "fusion" && SystemUiFusionLayout.isExpanded(view)) {
            return overrides[ControlCenterLayout.EXPANDED_CARD_RADIUS_GROUP]
        }
        roles[view]?.takeIf { it.startsWith(ControlCenterStack.PREFIX) || ControlCenterStack.isDetailCornerGroup(it) }?.let {
            return ControlCenterLayout.cornerOverride(overrides, it)
        }
        if (overrides.isEmpty() || SystemUiScope.mainPanel(view) == null) return null
        return key(view)?.let { ControlCenterLayout.cornerOverride(overrides, it, wideTiles.containsKey(view),
            compactFusion.containsKey(view), SystemUiMediaCardCorners.isWide(view), SystemUiFusionLayout.isExpanded(view)) }
    }

    fun horizontalButtonPercent(): Float? =
        ControlCenterLayout.cornerOverride(overrides, "card:wifi")

    fun wideTileStatus() = wideTiles.entries.filter { it.key.isShown }.joinToString(",") { (view, card) ->
        "${roles[view]}:${view.width}x${view.height}/${card.radius}/${percent(view)}/${SystemUiGlass.radius(view)}"
    }

    private fun resource(view: View) = runCatching { view.resources.getResourceEntryName(view.id) }.getOrNull()

    private fun key(view: View): String? {
        roles[view]?.let { return it }
        val id = if (view.id == View.NO_ID) null else resource(view)
        if (id == "progress_bg") return sliderRole(view)
        if (id == "qs_tile" || id == "big_tile" || id == "icon") return null
        val immediate = view.parent as? ViewGroup ?: return null
        keys[view]?.takeIf { it.parent.get() === immediate }?.let { return it.value }
        // Static controls can be distinguished by resource ancestry and sibling slot.
        val components = ArrayList<String>(5)
        var owner = view
        while (!SystemUiSampling.isMainPanel(owner) && components.size < 12) {
            val parent = owner.parent as? ViewGroup ?: return null
            roles[owner]?.let { role ->
                components += role
                return components.asReversed().joinToString("/").also { keys[view] = Key(immediate, it) }
            }
            val segment = resource(owner)
            val position = parent.indexOfChild(owner)
            if (position < 0) return null
            val siblings = (0 until position).count { resource(parent.getChildAt(it)) == segment }
            components += if (segment == null) "slot#$position" else if (siblings == 0) segment else "$segment#$siblings"
            owner = parent
        }
        return if (SystemUiSampling.isMainPanel(owner)) components.asReversed().joinToString("/")
            .also { keys[view] = Key(immediate, it) } else null
    }

    private fun sliderRole(view: View): String? = ((view.parent as? View)?.parent as? View)?.let(roles::get)

    fun install(loader: ClassLoader, handles: MutableList<XC_MethodHook.Unhook>) {
        runCatching {
            val holder = Class.forName("miui.systemui.controlcenter.panel.main.recyclerview.ToggleSliderViewHolder", false, loader)
            val item = holder.getField("itemView").apply { require(type == View::class.java) }
            for ((name, role) in listOf("brightness.BrightnessSliderController" to "brightness", "volume.VolumeSliderController" to "volume")) {
                val owner = Class.forName("miui.systemui.controlcenter.panel.main.$name", false, loader)
                val getter = SystemUiMemberContract.unique(owner, "getSliderHolder", holder)
                handles += XposedBridge.hookMethod(getter, object : XC_MethodHook() {
                    override fun afterHookedMethod(p: MethodHookParam) {
                        if (!p.hasThrowable()) p.result?.let { identify(item.get(it) as View, role) }
                    }
                })
            }
        }.onFailure { SystemUiGlass.diagnostic("control layout slider identity: ${it.message}") }
    }

}
