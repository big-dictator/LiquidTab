package io.github.offlineglass.hook.adapters.systemui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RenderNode
import android.os.Looper
import android.view.View
import android.view.ViewTreeObserver
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.ceil

/** MIUI's five-argument setMiShadow enables a separate cutout on the row.
 * A path outline on the row leaves a rectangular hole in that shadow. Keep
 * the native parameters, but cut the shadow with the exact material path. */
internal object SystemUiHeadsUpShadow {
    private val rows = WeakHashMap<View, Shadow>()
    private lateinit var setter: Method
    private var replaying = false
    private var active = 0

    fun install(row: Class<*>, normal: Field) {
        val f = Float::class.javaPrimitiveType
        setter = SystemUiMemberContract.unique(View::class.java, "setMiShadow", Void.TYPE,
            Int::class.javaPrimitiveType, f, f, f, f)
        XposedBridge.hookMethod(setter, object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                if (replaying || !row.isInstance(p.thisObject) || Looper.myLooper() != Looper.getMainLooper()) return
                val host = p.thisObject as View
                val radius = p.args[3] as Float
                val spread = p.args[4] as Float
                val color = p.args[0] as Int
                val surface = normal.get(host) as? View
                // This is the contract used by NotificationUtil and the mini-window animator.
                if (surface == null || !radius.isFinite() || radius <= 0f || spread != 1f || Color.alpha(color) == 0) {
                    rows.remove(host)?.release(host, restore = false)
                    return
                }
                val shadow = rows.getOrPut(host) { Shadow() }
                shadow.color = color
                shadow.dx = p.args[1] as Float
                shadow.dy = p.args[2] as Float
                shadow.radius = radius
                if (shadow.node != null) {
                    // Let the native setter update layout and Z without a second shadow.
                    p.args[0] = Color.TRANSPARENT
                }
            }
        })
    }

    private class Shadow : ViewTreeObserver.OnDrawListener {
        var color = 0
        var dx = 0f
        var dy = 0f
        var radius = 0f
        var node: RenderNode? = null
        private val ink by lazy(LazyThreadSafetyMode.NONE) { RenderNode("LiquidTab-HeadsUpPenumbra") }
        private val pose = Matrix()
        private val recordedPose = Matrix()
        private val values = FloatArray(9)
        private var background = WeakReference<View>(null)
        private var observer = WeakReference<ViewTreeObserver>(null)
        private var inset = 0
        private var parent = WeakReference<View>(null)
        private var generation = -1
        private var padding = 0
        private var lastRadius = 0f
        private var lastColor = 0
        private var lastX = 0f
        private var lastY = 0f
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        private fun native(row: View, shadowColor: Int) {
            replaying = true
            // MIUI also uses the radius as RenderNode elevation. Keep the
            // native Z ordering when replacing the shadow's pixels.
            try { setter.invoke(row, shadowColor, dx, dy, radius, 1f) }
            finally { replaying = false }
        }

        fun release(row: View, restore: Boolean) {
            val layer = node ?: return
            node = null
            active--
            observer.get()?.takeIf { it.isAlive }?.removeOnDrawListener(this)
            observer.clear()
            background.clear()
            layer.discardDisplayList()
            ink.discardDisplayList()
            parent.get()?.invalidate()
            parent.clear()
            if (restore) native(row, color)
        }

        fun record(layer: RenderNode, shape: Path, width: Int, height: Int): Int {
            if (!layer.hasDisplayList() || generation != shape.generationId || lastRadius != radius ||
                lastX != dx || lastY != dy || lastColor != color) {
                // Give alpha compositing the full penumbra even when row.clipBounds
                // ends exactly at the bottom of the notification.
                padding = ceil(2f * radius + maxOf(abs(dx), abs(dy))).toInt()
                val canvas = layer.beginRecording(width + 2 * padding, height + 2 * padding)
                try {
                    canvas.translate(padding.toFloat(), padding.toFloat())
                    paint.setShadowLayer(radius, dx, dy, color)
                    canvas.clipOutPath(shape)
                    canvas.drawPath(shape, paint)
                } finally { layer.endRecording() }
                generation = shape.generationId
                lastRadius = radius
                lastColor = color
                lastX = dx
                lastY = dy
            }
            return padding
        }

        fun prepare(shape: SystemUiGlass.HeadsUpContour): RenderNode {
            val layer = node ?: RenderNode("LiquidTab-HeadsUpShadow").apply {
                pivotX = 0f
                pivotY = 0f
                setClipToBounds(false)
                setHasOverlappingRendering(false)
            }
            // During launch the measured row can still have the collapsed height.
            val pad = record(ink, shape.path, shape.width, shape.height)
            ink.setPosition(-pad, -pad, shape.width + pad, shape.height + pad)
            inset = shape.left
            return layer
        }

        fun update(row: View, owner: View, surface: View, shape: SystemUiGlass.HeadsUpContour) {
            val layer = prepare(shape)
            if (background.get() !== surface) background = WeakReference(surface)
            val tree = row.viewTreeObserver
            if (observer.get() !== tree && tree.isAlive) {
                observer.get()?.takeIf { it.isAlive }?.removeOnDrawListener(this)
                tree.addOnDrawListener(this)
                observer = WeakReference(tree)
            }
            if (node == null) {
                native(row, Color.TRANSPARENT)
                node = layer
                active++
                onDraw()
            }
            if (parent.get() !== owner) {
                parent.get()?.invalidate()
                parent = WeakReference(owner)
                owner.invalidate()
            }
        }

        // The notification stack publishes the composed Folme properties in its own
        // pre-draw callback. Read both final View matrices after all pre-draw callbacks,
        // including when the parent reuses its display list. Never invalidate here.
        override fun onDraw() {
            val layer = node ?: return
            val surface = background.get() ?: return
            val row = surface.parent as? View ?: return
            layer.setPosition(row.left, row.top, row.right, row.bottom)
            layer.alpha = row.alpha * row.transitionAlpha
            place(layer, row.matrix, surface.matrix, surface.left - row.scrollX,
                surface.top - row.scrollY, inset - surface.scrollX, -surface.scrollY)
        }

        private fun place(layer: RenderNode, row: Matrix, surface: Matrix, x: Int, y: Int, left: Int, top: Int) {
            pose.set(row)
            pose.preTranslate(x.toFloat(), y.toFloat())
            pose.preConcat(surface)
            pose.preTranslate(left.toFloat(), top.toFloat())
            pose.getValues(values)
            // The drag and rebound only change properties of the retained node.
            // A simultaneous rotation or perspective needs the complete matrix.
            if (values[Matrix.MSKEW_X] == 0f && values[Matrix.MSKEW_Y] == 0f && pose.isAffine) {
                layer.scaleX = values[Matrix.MSCALE_X]
                layer.scaleY = values[Matrix.MSCALE_Y]
                layer.translationX = values[Matrix.MTRANS_X]
                layer.translationY = values[Matrix.MTRANS_Y]
                pose.reset()
            } else {
                layer.scaleX = 1f
                layer.scaleY = 1f
                layer.translationX = 0f
                layer.translationY = 0f
            }
            if (layer.hasDisplayList() && recordedPose == pose) return
            val canvas = layer.beginRecording()
            try {
                canvas.concat(pose)
                canvas.drawRenderNode(ink)
            } finally { layer.endRecording() }
            recordedPose.set(pose)
        }

        fun verifyMotion(): Int {
            val row = Matrix()
            val surface = Matrix()
            var cases = 0
            try {
                // Down, drag with nested scaling and a changing launch inset,
                // rotated handoff, then reverse back to the original bounds.
                for (step in listOf(0, 1, 2, 3, 2, 1, 0)) {
                    val width = 336 - step * 8
                    val height = 92 + step * 18
                    val left = (336 - width) / 2
                    val path = SystemUiGlassCurve.contour(width.toFloat(), height.toFloat(), 32f)
                    val layer = prepare(SystemUiGlass.HeadsUpContour(path, left, width, height))
                    node = layer
                    layer.setPosition(80, 70, 416, 162)
                    row.setScale(1f - step * .022f, 1f - step * .018f, 168f, 46f)
                    row.postTranslate(-step * 2.5f, step * 6.5f)
                    surface.setScale(1f - step * .025f, 1f + step * .01f, 114f, 37f)
                    if (step == 3) surface.postRotate(5f, 168f, 46f)
                    place(layer, row, surface, 6, -3, left, 0)
                    val frame = io.github.offlineglass.rendering.BoundedContourGpuProbe.renderNode(500, 310) {
                        it.drawColor(Color.WHITE)
                        it.drawRenderNode(layer)
                    }
                    try {
                        fun sample(x: Float, y: Float): Int {
                            val point = floatArrayOf(x + left, y)
                            surface.mapPoints(point)
                            point[0] += 6f
                            point[1] -= 3f
                            row.mapPoints(point)
                            return Color.red(frame.getPixel(80 + point[0].toInt(), 70 + point[1].toInt()))
                        }
                        for (offset in listOf(-3f, 3f)) {
                            for (value in listOf(sample(offset, height / 2f), sample(width - offset, height / 2f),
                                sample(width / 2f, offset), sample(width / 2f, height - offset))) {
                                check(if (offset > 0f) value == 255 else value in 100..249) {
                                    "shadow drag step=$step offset=$offset red=$value"
                                }
                                cases++
                            }
                        }
                    } finally { frame.recycle() }
                }
            } finally {
                node?.discardDisplayList()
                ink.discardDisplayList()
            }
            return cases
        }
    }

    fun sync(surface: View, owned: Boolean) {
        if (rows.isEmpty()) return
        val row = surface.parent as? View ?: return
        val shadow = rows[row] ?: return
        runCatching {
            val parent = row.parent as? View
            val shape = if (owned && parent != null && row.isHardwareAccelerated && row.width > 0 &&
                row.height > 0 && SystemUiHeadsUp.ownsBackground(surface))
                SystemUiGlass.headsUpContour(surface) else null
            if (shape == null || parent == null) shadow.release(row, restore = true)
            else shadow.update(row, parent, surface, shape)
        }.onFailure {
            rows.remove(row)
            runCatching { shadow.release(row, restore = true) }
            SystemUiGlass.diagnostic("heads-up shadow: ${it.javaClass.simpleName}")
        }
    }

    fun drawBehind(parent: Any?, child: View, canvas: Canvas) {
        if (active == 0 || !canvas.isHardwareAccelerated || child.parent !== parent ||
            Looper.myLooper() != Looper.getMainLooper()) return
        rows[child]?.node?.let(canvas::drawRenderNode)
    }

    fun verify(): Int {
        val layer = RenderNode("LiquidTab-ShadowProbe")
        val shadow = Shadow().apply { color = 0x73000000; radius = 32f; dy = 5f }
        var cases = 0
        try {
            for (width in listOf(336, 232)) for (r in listOf(30f, 43f)) {
                val h = 92
                val shape = SystemUiGlassCurve.contour(width.toFloat(), h.toFloat(), r)
                val pad = shadow.record(layer, shape, width, h)
                layer.setPosition(0, 0, width + pad * 2, h + pad * 2)
                val frame = io.github.offlineglass.rendering.BoundedContourGpuProbe.renderNode(layer.width, layer.height) {
                    it.drawColor(Color.WHITE)
                    it.drawRenderNode(layer)
                }
                try {
                    check(frame.getPixel(pad + width / 2, pad + h / 2) == Color.WHITE)
                    for (y in listOf(pad + 1, pad + h - 2)) for (x in listOf(pad + 1, pad + width - 2)) {
                        val outside = Color.red(frame.getPixel(if (x < frame.width / 2) x - 3 else x + 3, y))
                        val corner = Color.red(frame.getPixel(x, y))
                        check(corner in 100..253 && abs(corner - outside) <= 16) { "shadow corner $x,$y: $corner / $outside" }
                        cases++
                    }
                } finally { frame.recycle() }
            }
        } finally { layer.discardDisplayList() }
        return cases
    }

    fun verifyMotion() = Shadow().apply { color = 0x73000000; radius = 32f; dy = 5f }.verifyMotion()
}
