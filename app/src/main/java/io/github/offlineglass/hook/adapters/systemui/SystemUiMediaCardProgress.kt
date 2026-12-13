package io.github.offlineglass.hook.adapters.systemui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.text.TextUtils
import android.text.format.DateUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import io.github.offlineglass.config.ControlCenterMediaCardMetrics
import kotlin.math.roundToInt
import java.lang.reflect.Proxy
import kotlin.math.roundToLong

/** Timeline sourced from the same MiPlay model as the native media detail panel. */
internal class SystemUiMediaCardProgress(context: Context, private val source: Source) : LinearLayout(context) {
    private val elapsed = timeLabel(Gravity.START)
    private val remaining = timeLabel(Gravity.END)
    private val seek = TimelineSeekBar(context)
    private var observing = false
    private var dragging: Source.Track? = null
    private var track: Source.Track? = null
    private var tint = 0
    private var elapsedSeconds = Long.MIN_VALUE
    private var remainingSeconds = Long.MIN_VALUE
    private val observer = source.observer { update() }
    val color get() = tint
    val playFraction get() = seek.progress / seek.max.toFloat()
    val hasTrack get() = track != null
    val elapsedText get() = elapsed.text
    val remainingText get() = remaining.text
    fun playingPackage() = source.playingPackage()

    fun timelineFrame(owner: ViewGroup) = frame(owner, seek, elapsed, remaining)

    init {
        orientation = VERTICAL
        addView(seek, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(LinearLayout(context).apply {
            setPaddingRelative(seek.paddingStart, 0, seek.paddingEnd, 0)
            addView(elapsed, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(remaining, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onStartTrackingTouch(bar: SeekBar) { dragging = track }
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val current = dragging ?: track ?: return
                val position = (current.duration * (progress / 1000.0)).roundToLong()
                time(current.duration, position)
                if (dragging == null) source.seek(context, current, position)
            }
            override fun onStopTrackingTouch(bar: SeekBar) {
                val sent = if (seek.cancelled) false else dragging?.let {
                    source.seek(context, it, (it.duration * (bar.progress / 1000.0)).roundToLong())
                } == true
                dragging = null
                if (!sent) update()
            }
        })
    }

    private fun timeLabel(edge: Int) = TextView(context).apply {
        textSize = 11f
        gravity = edge
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    override fun onVisibilityAggregated(visible: Boolean) {
        super.onVisibilityAggregated(visible)
        observe(visible)
    }

    override fun onDetachedFromWindow() {
        observe(false)
        super.onDetachedFromWindow()
    }

    private fun observe(visible: Boolean) {
        if (observing == visible) return
        observing = visible
        source.observe(observer, visible)
        if (!visible) dragging = null
    }

    fun setTint(color: Int) {
        if (tint == color) return
        tint = color
        elapsed.setTextColor(color)
        remaining.setTextColor(color)
        seek.trackColor = color
    }

    private fun update() {
        if (dragging != null) return
        val current = source.read()
        track = current
        val duration = current?.duration ?: 0L
        seek.isEnabled = current?.seekable == true
        val position = current?.position ?: 0L
        seek.progress = if (duration > 0) (position * 1000.0 / duration).toInt() else 0
        seek.invalidate()
        time(duration, position)
    }

    private fun time(duration: Long, position: Long) {
        val played = if (duration > 0) position / 1000 else -1L
        val left = if (duration > 0) (duration - position) / 1000 else -1L
        if (played != elapsedSeconds) {
            elapsedSeconds = played
            elapsed.text = if (played < 0) "" else DateUtils.formatElapsedTime(played)
        }
        if (left != remainingSeconds) {
            remainingSeconds = left
            remaining.text = if (left < 0) "" else "−" + DateUtils.formatElapsedTime(left)
        }
    }

    private class TimelineSeekBar(context: Context) : SeekBar(context) {
        private val density = resources.displayMetrics.density
        private val inset = (ControlCenterMediaCardMetrics.PROGRESS_INSET_DP * density).roundToInt()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        var cancelled = false
            private set
        var trackColor = android.graphics.Color.WHITE
            set(value) { field = value; invalidate() }

        init {
            max = 1000
            thumb = null
            setPadding(inset, 0, inset, 0)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (!isEnabled) return false
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                cancelled = false
                // MainPanelRecyclerView normally intercepts horizontal travel to switch panels.
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            if (event.actionMasked == MotionEvent.ACTION_CANCEL) cancelled = true
            val handled = super.onTouchEvent(event)
            if (!handled || event.actionMasked == MotionEvent.ACTION_UP || cancelled) {
                parent?.requestDisallowInterceptTouchEvent(false)
            }
            return handled
        }

        override fun onDraw(canvas: Canvas) {
            val radius = ControlCenterMediaCardMetrics.PROGRESS_TRACK_DP * density / 2f
            val left = paddingLeft.toFloat()
            val right = (width - paddingRight).toFloat()
            if (right <= left) return
            val center = height * .5f
            paint.color = trackColor
            paint.alpha = (paint.alpha * ControlCenterMediaCardMetrics.PROGRESS_REMAINING_ALPHA).roundToInt()
            canvas.drawRoundRect(left, center - radius, right, center + radius, radius, radius, paint)
            if (progress <= 0) return
            paint.color = trackColor
            val filled = (right - left) * progress / max
            val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
            canvas.drawRoundRect(if (rtl) right - filled else left, center - radius,
                if (rtl) right else left + filled, center + radius, radius, radius, paint)
        }
    }

    internal class Source(loader: ClassLoader) {
        private val model = loader.loadClass("com.android.systemui.MiPlayDetailViewModel")
        private val instance = model.getField("INSTANCE").get(null)
        private val liveData = loader.loadClass("androidx.lifecycle.LiveData")
        private val observerType = loader.loadClass("androidx.lifecycle.Observer")
        private val read = liveData.getMethod("getValue")
        private val observe = liveData.getMethod("observeForever", observerType)
        private val remove = liveData.getMethod("removeObserver", observerType)
        private val media = stream("getMMediaMetaData")
        private val position = stream("getMPosition")
        private val actions = stream("getMPlaybackActions")
        private val casting = stream("getMIsCasting")
        private val app = stream("getMAppMetadata")
        private val metadata = loader.loadClass("com.miui.miplay.audio.data.MediaMetaData")
        private val duration = SystemUiMemberContract.unique(metadata, "getDuration", Long::class.javaPrimitiveType)
        private val mediaId = SystemUiMemberContract.unique(metadata, "getMediaId", String::class.java)
        private val title = SystemUiMemberContract.unique(metadata, "getTitle", String::class.java)
        private val pkg = SystemUiMemberContract.unique(metadata, "getPackageId", String::class.java)
        private val appType = loader.loadClass("com.miui.miplay.audio.data.AppMetaData")
        private val appPackage = SystemUiMemberContract.unique(appType, "getPackageName", String::class.java)

        data class Track(val id: String?, val title: String, val pkg: String, val duration: Long, val position: Long,
            val seekable: Boolean)

        private fun stream(name: String) = SystemUiMemberContract.unique(model, name, liveData).invoke(instance)

        fun observer(changed: () -> Unit): Any = Proxy.newProxyInstance(observerType.classLoader, arrayOf(observerType)) { proxy, method, args ->
            when (method.name) {
                "onChanged" -> { changed(); null }
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.firstOrNull()
                "toString" -> "LiquidTab media timeline observer"
                else -> null
            }
        }

        fun observe(listener: Any, start: Boolean) {
            val method = if (start) observe else remove
            for (stream in listOf(media, position, actions, casting)) runCatching { method.invoke(stream, listener) }
                .onFailure { SystemUiGlass.diagnostic("media timeline observer: ${it.javaClass.simpleName}") }
        }

        fun playingPackage(): String? = runCatching {
            val fromMedia = read.invoke(media)?.takeIf(metadata::isInstance)?.let { pkg.invoke(it) as? String }
            fromMedia?.takeIf(String::isNotBlank)
                ?: read.invoke(app)?.takeIf(appType::isInstance)?.let { appPackage.invoke(it) as? String }?.takeIf(String::isNotBlank)
        }.getOrNull()

        fun read(): Track? = runCatching {
            val value = read.invoke(media)?.takeIf(metadata::isInstance) ?: return null
            val length = (duration.invoke(value) as Long).takeIf { it > 0 } ?: return null
            val action = read.invoke(actions) as? Long ?: 0L
            val packageName = playingPackage().orEmpty()
            val name = (title.invoke(value) as? String).orEmpty()
            Track(mediaId.invoke(value) as? String, name, packageName, length,
                (read.invoke(position) as? Long ?: 0L).coerceIn(0L, length),
                read.invoke(casting) != true && packageName.isNotBlank() && name.isNotBlank() &&
                    (action and PlaybackState.ACTION_SEEK_TO != 0L || action == 0L))
        }.getOrNull()

        fun seek(context: Context, track: Track, target: Long): Boolean {
            val current = read() ?: return false
            if (!current.seekable || current.pkg != track.pkg || current.id != track.id || current.title != track.title) return false
            return runCatching {
                val session = findSession(context, current) ?: return false
                session.transportControls.seekTo(target.coerceIn(0L, current.duration))
                true
            }.onFailure { SystemUiGlass.diagnostic("media timeline seek: ${it.javaClass.simpleName}") }.getOrDefault(false)
        }

        private fun findSession(context: Context, current: Track): MediaController? {
            val manager = context.getSystemService(MediaSessionManager::class.java) ?: return null
            val sessions = manager.getActiveSessions(null).filter {
                it.packageName == current.pkg && (it.playbackState?.actions ?: 0L) and PlaybackState.ACTION_SEEK_TO != 0L
            }
            val match = sessions.filter { session ->
                val description = session.metadata?.description
                (!current.id.isNullOrBlank() && description?.mediaId == current.id) || description?.title?.toString() == current.title
            }
            return if (match.isEmpty()) sessions.singleOrNull() else match.singleOrNull()
        }
    }

    data class Frame(val left: Float, val right: Float, val center: Float, val elapsedX: Float,
        val remainingX: Float, val elapsedBaseline: Float, val remainingBaseline: Float, val textSize: Float, val rtl: Boolean)

    companion object {
        fun frame(owner: ViewGroup, seek: SeekBar, elapsed: TextView, remaining: TextView): Frame? {
            fun bounds(view: View) = Rect(0, 0, view.width, view.height).also { owner.offsetDescendantRectToMyCoords(view, it) }
            if (listOf(seek, elapsed, remaining).any { it.width <= 0 || it.height <= 0 }) return null
            val bar = bounds(seek)
            val start = bounds(elapsed)
            val end = bounds(remaining)
            val rtl = seek.layoutDirection == LAYOUT_DIRECTION_RTL
            return Frame(bar.left + seek.paddingLeft.toFloat(), bar.right - seek.paddingRight.toFloat(),
                bar.exactCenterY(),
                if (rtl) (start.right - elapsed.compoundPaddingRight).toFloat() else (start.left + elapsed.compoundPaddingLeft).toFloat(),
                if (rtl) (end.left + remaining.compoundPaddingLeft).toFloat() else (end.right - remaining.compoundPaddingRight).toFloat(),
                (start.top + elapsed.baseline).toFloat(), (end.top + remaining.baseline).toFloat(), elapsed.textSize, rtl)
        }
    }
}
