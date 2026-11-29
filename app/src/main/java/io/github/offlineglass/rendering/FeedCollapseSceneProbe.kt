package io.github.offlineglass.rendering

import android.graphics.Paint
import android.graphics.Path
import android.graphics.RenderNode
import android.os.Bundle
import kotlin.math.ceil
import kotlin.math.floor

/** Shell-only debug fixture using synthetic artwork, never a device screenshot. */
internal object FeedCollapseSceneProbe {
    private data class Case(val reference: RenderNode, val retained: RenderNode, val selection: Path)

    fun run(): Bundle = runCatching {
        val cases = ArrayList<Case>()
        val nodes = ArrayList<RenderNode>()
        var reuseHits = 0
        try {
        for (padding in intArrayOf(5, 23)) {
            val scene = RenderNode("FeedCollapseFixture")
            nodes.add(scene)
            val w = 176 + padding * 2
            val h = 76 + padding * 2
            scene.setPosition(0, 0, w, h)
            val c = scene.beginRecording(w, h)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            try {
                for (y in 0 until h step 5) for (x in 0 until w step 7) {
                    paint.color = ((80 + ((x * 27 + y) % 175)) shl 24) or ((x * 739 + y * 65383) and 0xffffff)
                    c.drawRect(x.toFloat(), y.toFloat(), x + 6f, y + 4f, paint)
                }
            } finally { scene.endRecording() }
                var retained: RenderNode? = null
                val inputs = ExactRenderInputs(8)
                val coords = listOf(48.125f to 37.6875f, 48.375f to 37.75f, 48.25f to 37.625f,
                    25.7f to 46.3f, 68.75f to 40.375f)
                for ((cx, cy) in coords) {
                    val radius = 16f
                    val left = floor(cx - radius - padding).toInt()
                    val top = floor(cy - radius - padding).toInt()
                    val right = ceil(cx + radius + padding).toInt()
                    val bottom = ceil(cy + radius + padding).toInt()
                    val wrapper = RenderNode("ReferenceCollapseWrapper")
                    nodes.add(wrapper)
                    val nx = right - left
                    val ny = bottom - top
                    fun record(node: RenderNode) {
                        val recording = node.beginRecording(nx, ny)
                        try {
                            recording.translate(cx - left, cy - top)
                            recording.scale(1f, 1f)
                            recording.translate(-(cx + padding), -(cy + padding))
                            recording.drawRenderNode(scene)
                        } finally { node.endRecording() }
                    }
                    wrapper.setPosition(left, top, right, bottom)
                    record(wrapper)
                    inputs.set(0, nx.toFloat()); inputs.set(1, ny.toFloat())
                    inputs.set(4, 1f); inputs.set(5, 1f)
                    FeedCollapseScene.stageTranslationKey(inputs, cx - left, cy - top, cx + padding, cy + padding)
                    if (retained == null || !inputs.matches(scene)) {
                        retained = RenderNode("RetainedCollapseWrapper").also {
                            nodes.add(it)
                            it.setPosition(left, top, right, bottom)
                            record(it)
                        }
                        inputs.commit(scene)
                    } else reuseHits++
                    cases.add(Case(wrapper, checkNotNull(retained),
                        Path().apply { addCircle(cx, cy, radius, Path.Direction.CW) }))
                }
        }
        check(reuseHits > 0) { "Fixture did not exercise retained input" }
        // A single renderer owns all the inputs. Destroying separate
        // HardwareRenderers can invalidate a shared child mid-comparison.
        val width = 352
        val height = cases.size * 76 * 2
        val bitmap = BoundedContourGpuProbe.renderNode(width, height) { canvas ->
            canvas.drawColor(0xff27374a.toInt())
            cases.forEachIndexed { index, case ->
                for (pass in 0..1) for (column in 0..1) {
                    val save = canvas.save()
                    canvas.translate(176f * column, 76f * (index * 2 + pass))
                    canvas.clipRect(0, 0, 176, 76)
                    if (pass == 1) canvas.clipPath(case.selection)
                    canvas.drawRenderNode(if (column == 0) case.reference else case.retained)
                    canvas.restoreToCount(save)
                }
            }
        }
        try {
            val data = IntArray(width * height)
            bitmap.getPixels(data, 0, width, 0, 0, width, height)
            for (y in 0 until height) for (x in 0 until 176) {
                check(data[y * width + x] == data[y * width + x + 176]) {
                    "Wrapper cache differs: case=${y / 152}, clip=${(y / 76) % 2 == 1}, x=$x, y=${y % 76}"
                }
            }
        } finally { bitmap.recycle() }
        Bundle().apply {
            putBoolean("passed", true); putInt("cases", cases.size * 2)
            putInt("comparedPixels", height * 176); putInt("reuseHits", reuseHits)
        }
        } finally { nodes.asReversed().forEach(RenderNode::discardDisplayList) }
    }.getOrElse { error ->
        Bundle().apply { putBoolean("passed", false); putString("error", error.message) }
    }
}
