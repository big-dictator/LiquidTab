package io.github.offlineglass.hook.adapters.systemui

import android.content.Context
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AnimatedVectorDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.ImageView
import io.github.offlineglass.config.ConfigContract
import io.github.offlineglass.config.ControlCenterBlueprint
import io.github.offlineglass.config.ControlCenterLayout
import java.util.WeakHashMap
import java.util.concurrent.Executors

/** Shortcut-order changes are published independently of SystemUI views and rendering. */
internal object SystemUiControlOrder {
    private val worker by lazy { Executors.newSingleThreadExecutor() }
    private val cardLabels = mutableMapOf<String, ControlCenterBlueprint.CardLabel>()
    private val fusionHeights = mutableMapOf<Int, Int>()
    private data class TileState(val key: String, val label: String, val token: Any, val level: Int)
    private val tileStates = WeakHashMap<ImageView, TileState>()
    private val idFields = WeakHashMap<Class<*>, java.lang.reflect.Field?>()

    fun updateTileIcon(owner: View, view: ImageView, key: String, label: CharSequence?, glyph: Drawable?) {
        glyph ?: return
        val art = runCatching {
            val resources = view.resources
            val iconTag = owner.resources.getIdentifier("qs_icon_tag", "id", "miui.systemui.plugin")
            val native = if (iconTag != 0) view.getTag(iconTag) else null
            val canonical = ControlCenterLayout.canonicalControlKey(key)
            val title = label?.toString()?.take(200).orEmpty()
            val state = TileState(canonical, title, native ?: glyph.constantState ?: glyph, glyph.level)
            if (tileStates[view] == state) return
            val resource = native?.let { token ->
                val type = token.javaClass
                val field = if (idFields.containsKey(type)) idFields[type] else {
                    val name = when (type.name) {
                        "com.android.systemui.qs.tileimpl.QSTileImpl\$ResourceIcon" -> "mResId"
                        "com.android.systemui.qs.tileimpl.QSTileImpl\$DrawableIconWithRes" -> "mId"
                        else -> null
                    }
                    name?.let { type.getField(it).takeIf { field -> field.type == Int::class.javaPrimitiveType } }
                        .also { idFields[type] = it }
                }
                field?.getInt(token)?.let { id ->
                    runCatching { resources.getResourceName(id) }.getOrNull()?.takeIf {
                        it.startsWith("com.android.systemui:drawable/") || it.startsWith("miui.systemui.plugin:drawable/")
                    }
                }
            }
            var bitmap: Bitmap? = null
            if (resource == null) {
                val original = android.graphics.Rect(glyph.bounds)
                bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
                try {
                    glyph.setBounds(0, 0, 64, 64)
                    glyph.draw(Canvas(bitmap))
                } finally { glyph.bounds = original }
            }
            tileStates[view] = state
            Bundle().apply {
                putString("key", canonical)
                putString("label", title)
                putString("resource", resource)
                putParcelable("bitmap", bitmap)
                putBoolean("fullSize", glyph is AnimatedVectorDrawable)
                putBoolean("bitmapSize", glyph is BitmapDrawable)
            }
        }.getOrNull() ?: return
        val resolver = view.context.contentResolver
        worker.execute {
            runCatching { resolver.call(ConfigContract.URI, ControlCenterBlueprint.TILE_ICON_REPORT, null, art) }
        }
    }

    // Share the resolved end frame, not a resource guess or a transient animation
    // frame. No view or drawable is accessed on the worker thread.
    fun reportStackIcon(context: Context, key: String, frame: Bitmap, ratio: Float) {
        val resolver = context.contentResolver
        worker.execute {
            runCatching {
                val image = Bitmap.createScaledBitmap(frame, 64, 64, true)
                resolver.call(ConfigContract.URI, ControlCenterBlueprint.TILE_ICON_REPORT, null, Bundle().apply {
                    putString("key", key)
                    putFloat("stackRatio", ratio)
                    putParcelable("bitmap", image)
                })
            }
        }
    }

    fun updateCardLabel(view: View, key: String, active: Boolean) {
        if (key != "card:wifi" && key != "card:cell") return
        val res = view.resources
        fun child(name: String) = res.getIdentifier(name, "id", "miui.systemui.plugin")
        val box = view.findViewById<View>(child("label_container")) as? ViewGroup ?: return
        val title = box.findViewById<View>(child("title")) as? TextView ?: return
        val subtitle = box.findViewById<View>(child("status")) as? TextView ?: return
        if (title.parent !== box || subtitle.parent !== box || title.text.isNullOrBlank()) return
        val label = ControlCenterBlueprint.CardLabel(title.text.toString().take(200), subtitle.text.toString().take(200), active)
        if (cardLabels.put(key, label) == label) return
        val resolver = view.context.contentResolver
        worker.execute {
            runCatching {
                resolver.call(ConfigContract.URI, ControlCenterBlueprint.CARD_LABEL_REPORT, null, Bundle().apply {
                    putString("key", key)
                    putString("title", label.title)
                    putString("subtitle", label.subtitle)
                    putBoolean("active", label.active)
                })
            }
        }
    }

    fun updateFusionMode(view: View, height: Int) {
        if (SystemUiScope.mainPanel(view) == null) return
        val orientation = view.resources.configuration.orientation
        if (fusionHeights.put(orientation, height) == height) return
        val resolver = view.context.contentResolver
        worker.execute {
            runCatching {
                resolver.call(ConfigContract.URI, ControlCenterBlueprint.FUSION_MODE_REPORT, null, Bundle().apply {
                    putInt("orientation", orientation)
                    putInt("height", height)
                })
            }
        }
    }

    fun connect(context: Context) {
        val resolver = (context.applicationContext ?: context).contentResolver
        fun publish() {
            worker.execute {
                runCatching {
                    val order = Settings.Secure.getString(resolver, ControlCenterBlueprint.TILES)
                        ?.takeIf { it.isNotBlank() } ?: return@execute
                    val wordless = Settings.Secure.getInt(resolver, ControlCenterBlueprint.WORDLESS, 1)
                    resolver.call(ConfigContract.URI, ControlCenterBlueprint.REPORT, null, Bundle().apply {
                        putString(ControlCenterBlueprint.TILES, order)
                        putInt(ControlCenterBlueprint.WORDLESS, wordless)
                    })
                }
            }
        }
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = publish()
        }
        runCatching {
            resolver.registerContentObserver(Settings.Secure.getUriFor(ControlCenterBlueprint.TILES), false, observer)
            resolver.registerContentObserver(Settings.Secure.getUriFor(ControlCenterBlueprint.WORDLESS), false, observer)
        }
        publish()
    }
}
