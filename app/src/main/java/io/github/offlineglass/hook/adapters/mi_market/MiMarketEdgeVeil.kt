package io.github.offlineglass.hook.adapters.mi_market

import io.github.offlineglass.hook.glasmio.EdgeBlurBackdrop
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.View
import io.github.offlineglass.hook.adapters.AdapterOwnedOverlay

/** The shared bottom edge owns filtering independently of the status strip. */
internal class MiMarketEdgeVeil(context: Context) : View(context), AdapterOwnedOverlay {
    private val topBlur = EdgeBlurBackdrop()
    private val area = android.graphics.Rect()
    private val paint = Paint()
    private var key = emptyList<Int>()
    private var top: Shader? = null
    private var bottom: Shader? = null
    private var topEnd = 0
    private var bottomStart = 0
    init { isClickable=false; isFocusable=false; importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO }
    private val location = IntArray(2)
    private var progressive = false
    private var bottomBlur = false
    fun update(source: View?, blurTop: Boolean, blurBottom: Boolean, dark: Boolean, tintHeight: Int, bottomTop: Int) {
        if (progressive != blurTop || bottomBlur != blurBottom) invalidate()
        progressive = blurTop
        bottomBlur = blurBottom
        val topHeight = if (blurTop) {
            getLocationInWindow(location)
            io.github.offlineglass.hook.glasmio.statusStripHeight(this, location[1])
        } else tintHeight
        if (topBlur.sync(this, source)) invalidate()
        val tintStart = if (blurBottom) height else bottomTop
        val next = listOf(width,height,if(dark)1 else 0,topHeight,tintStart,if(blurBottom)1 else 0)
        if (key == next) return
        key=next; topEnd=topHeight; bottomStart=tintStart
        val rgb = if(dark)0x0018181B else 0x00FFFFFF
        val positions=FloatArray(17){it/16f}
        top=LinearGradient(0f,0f,0f,topHeight.coerceAtLeast(1).toFloat(),IntArray(17){
            val t=positions[it]; ((242f*(1f-t*t*(3f-2f*t))).toInt() shl 24) or rgb
        },positions,Shader.TileMode.CLAMP)
        if (blurBottom) { invalidate(); return }
        val start=io.github.offlineglass.hook.adapters.home_glass.bottomTintStart(bottomTop,height)
        bottom=LinearGradient(0f,start,0f,height.coerceAtLeast(bottomTop+1).toFloat(),
            intArrayOf(rgb,(72 shl 24)or rgb,(168 shl 24)or rgb,(199 shl 24)or rgb),
            floatArrayOf(0f,.35f,.75f,1f),Shader.TileMode.CLAMP)
        invalidate()
    }
    override fun onDetachedFromWindow() {
        topBlur.clear()
        super.onDetachedFromWindow()
    }
    override fun onDraw(canvas: Canvas) {
        area.set(0, 0, width, topEnd)
        if (progressive) topBlur.draw(canvas, this, area) else {
            paint.shader = top
            canvas.drawRect(area, paint)
        }
        if (bottomBlur) return
        paint.shader=bottom; canvas.drawRect(0f,bottomStart.toFloat(),width.toFloat(),height.toFloat(),paint)
    }
}
