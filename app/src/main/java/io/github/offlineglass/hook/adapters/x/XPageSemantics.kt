package io.github.offlineglass.hook.adapters.x

import android.app.Activity
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityNodeInfo
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import io.github.offlineglass.hook.compat.XposedHelpers
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Independent page roles. No dependency on navigation, Haze, shader or DEX availability. */
internal object XPageSemantics {
    private var installed=false
    private val sessions=WeakHashMap<Activity,Session>()
    fun install() {
        if(installed) return
        installed=true
        XposedBridge.hookAllMethods(Activity::class.java,"onPostResume",object: XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) { (p.thisObject as? Activity)?.let(::onHostReady) }
        })
        XposedBridge.hookAllMethods(Activity::class.java,"onStop",object: XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) { sessions[p.thisObject]?.stop() }
        })
        XposedBridge.hookAllMethods(Activity::class.java,"onDestroy",object: XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) { sessions.remove(p.thisObject)?.close() }
        })
    }
    fun onHostReady(activity: Activity) {
        if(activity.packageName!=XAdapter.PACKAGE_NAME || activity.isDestroyed) return
        sessions.getOrPut(activity) { Session(activity) }.resume()
        XReplyComposerGlass.onHostReady(activity)
    }
    fun request(anchor: View) { sessions.values.filter { it.root.get()===anchor.rootView }.forEach { it.request() } }
    fun onTabChanged(anchor: View) {
        sessions.values.firstOrNull { it.root.get() === anchor.rootView }?.onTabChanged()
    }
    private fun syncChromeVisibility() {
        XAdapter.onFullScreenMediaChanged(sessions.values.any { it.resumed && (it.gallery || it.immersiveVideo) })
        XAdapter.onSemanticReplyChanged(sessions.values.any { it.resumed && it.reply })
        XAdapter.onComposerPageChanged(sessions.values.any { it.resumed && it.composer })
    }

    private class Session(activity: Activity) {
        val root=WeakReference(activity.window.decorView)
        private val activityRef=WeakReference(activity)
        var resumed=false;private set
        var gallery=false;private set
        var immersiveVideo=false;private set
        var reply=false;private set
        var composer=false;private set
        private var queued=false
        private var lastScan=0L
        private var lastReport=""
        private data class TargetHandle(val editorId: Int,val parentId: Int,var bounds: RectF)
        private data class Snapshot(val target: RectF?,val gallery: Boolean,val handle: TargetHandle?,
                                    val composer: Boolean=false,val immersiveVideo: Boolean=false,
                                    val grokGap: Int?=null)
        private val targets=WeakHashMap<View,TargetHandle>()
        private val hosts=java.util.Collections.newSetFromMap(WeakHashMap<View,Boolean>())
        private val scanTask=Runnable { queued=false;if(resumed) scan() }
        private val settleTask=Runnable { request() }
        // Native chat can be mounted by Compose after landing selection, without
        // another Android layout. Only retry during entry, never on idle frames.
        private val grokDelays=longArrayOf(190,350,700,1400,2800)
        private var grokAttempt=0
        private val grokTask=Runnable {
            if (XBottomBarHooks.selectedIndex == XRenderer.GROK_INDEX) request()
        }
        fun onTabChanged() {
            root.get()?.removeCallbacks(grokTask)
            grokAttempt=0
            if (XBottomBarHooks.selectedIndex == XRenderer.GROK_INDEX) request()
            else hosts.forEach { XGrokViewport.onNativeChat(it,null) }
        }
        private var observer: ViewTreeObserver?=null
        private val layout=ViewTreeObserver.OnGlobalLayoutListener { request() }
        private val preDraw=ViewTreeObserver.OnPreDrawListener {
            // Refresh only the two already verified semantic IDs. RenderNode
            // translations/keyboard animations need not dispatch global layout.
            if(resumed) targets.entries.toList().forEach { (host,handle) ->
                val provider=host.accessibilityNodeProvider
                val editor=provider?.createAccessibilityNodeInfo(handle.editorId)
                val parent=provider?.createAccessibilityNodeInfo(handle.parentId)
                val current=try {
                    if(editor!=null && parent!=null && host.isShown) replyBounds(host,editor,parent) else null
                } finally {
                    @Suppress("DEPRECATION")
                    editor?.recycle()
                    @Suppress("DEPRECATION")
                    parent?.recycle()
                }
                if(current==null) {
                    targets.remove(host);XReplyComposerGlass.onSemantics(host,null);request()
                } else if(current!=handle.bounds) {
                    handle.bounds=current
                    XReplyComposerGlass.onSemantics(host,current)
                }
            }
            true
        }
        fun resume() {
            resumed=true
            grokAttempt=0
            val view=root.get() ?: return
            val tree=view.viewTreeObserver
            if(observer!==tree) { detach();observer=tree;tree.addOnGlobalLayoutListener(layout);tree.addOnPreDrawListener(preDraw) }
            request()
            // Bounded startup retries only; later discovery is layout/resume driven.
            view.removeCallbacks(settleTask)
            view.postDelayed(settleTask,750)
        }
        fun request() {
            val view=root.get() ?: return
            if(!resumed || queued) return
            queued=true
            view.postDelayed(scanTask,(180L-(SystemClock.uptimeMillis()-lastScan)).coerceAtLeast(0L))
        }
        fun stop() {
            resumed=false;gallery=false;immersiveVideo=false;reply=false;composer=false
            root.get()?.let { it.removeCallbacks(scanTask);it.removeCallbacks(settleTask);it.removeCallbacks(grokTask) }
            queued=false
            hosts.toList().forEach {
                XGrokViewport.onNativeChat(it,null)
                XReplyComposerGlass.onSemantics(it,null)
            }
            syncChromeVisibility()
        }
        private fun detach() { observer?.takeIf { it.isAlive }?.let { it.removeOnGlobalLayoutListener(layout);it.removeOnPreDrawListener(preDraw) };observer=null }
        fun close() { stop();detach();hosts.clear();targets.clear() }
        private fun scan() {
            lastScan=SystemClock.uptimeMillis()
            val view=root.get() ?: return
            val seen=mutableSetOf<View>()
            val grokTab=XBottomBarHooks.selectedIndex == XRenderer.GROK_INDEX
            var anyGallery=false
            var anyImmersiveVideo=false
            var anyReply=false
            var anyComposer=false
            var grokGap:Int?=null
            fun walk(v: View,depth: Int) {
                if(depth>24 || !v.isShown) return
                if(v.javaClass.name.startsWith("androidx.compose.ui.platform.") && v.accessibilityNodeProvider!=null) {
                    seen+=v
                    val result=read(v)
                    val gap=if(grokTab) result.grokGap else null
                    XGrokViewport.onNativeChat(v,gap)
                    if(gap!=null) grokGap=gap
                    anyGallery=anyGallery || result.gallery
                    anyImmersiveVideo=anyImmersiveVideo || result.immersiveVideo
                    anyReply=anyReply || result.target!=null
                    anyComposer=anyComposer || result.composer
                    if(result.handle!=null) targets[v]=result.handle else targets.remove(v)
                    XReplyComposerGlass.onSemantics(v,result.target)
                    return
                }
                if(v is ViewGroup) for(i in 0 until v.childCount) walk(v.getChildAt(i),depth+1)
            }
            runCatching { walk(view,0) }.onFailure {
                activityRef.get()?.let { a -> java.io.File(a.getExternalFilesDir(null),"liquidtab-x-pages.txt").writeText("semantic contract failure: ${it.javaClass.simpleName}: ${it.message}") }
                return
            }
            (hosts.toSet()-seen).forEach {
                XGrokViewport.onNativeChat(it,null)
                targets.remove(it);XReplyComposerGlass.onSemantics(it,null)
            }
            hosts.clear();hosts.addAll(seen)
            if(grokGap!=null || !grokTab) {
                view.removeCallbacks(grokTask)
                grokAttempt=0
            } else if(grokAttempt<grokDelays.size && view.handler?.hasCallbacks(grokTask)==false) {
                view.postDelayed(grokTask,grokDelays[grokAttempt++])
            }
            gallery=anyGallery;immersiveVideo=anyImmersiveVideo;reply=anyReply;composer=anyComposer
            syncChromeVisibility()
            val report="gallery=$gallery; immersiveVideo=$immersiveVideo; reply=$reply; composer=$composer; hosts=${hosts.size}; resumed=$resumed; grokGap=$grokGap"
            if(report!=lastReport) {
                lastReport=report
                activityRef.get()?.let { a -> runCatching {
                    java.io.File(a.getExternalFilesDir(null),"liquidtab-x-pages.txt").writeText(report)
                } }
            }
        }
        private fun isReplyField(node: AccessibilityNodeInfo): Boolean =
            node.isVisibleToUser && node.viewIdResourceName?.substringAfterLast('/')=="post-detail-reply-text-field" &&
                (node.isEditable || (node.isClickable && node.isEnabled))

        private fun replyBounds(host: View,editor: AccessibilityNodeInfo,parent: AccessibilityNodeInfo): RectF? {
            // A collapsed preview can be clickable before Compose creates its editable text field.
            if(!isReplyField(editor)) return null
            val e=Rect().also(editor::getBoundsInScreen)
            val r=Rect().also(parent::getBoundsInScreen)
            if(e.isEmpty || parent.childCount<2 || !r.contains(e) || r.width()<=host.width*.7f || r.height()>=host.height*.5f) return null
            val screen=IntArray(2).also(host::getLocationOnScreen)
            val window=IntArray(2).also(host::getLocationInWindow)
            return RectF(r).apply { offset((window[0]-screen[0]).toFloat(),(window[1]-screen[1]).toFloat()) }
        }
        private fun read(host: View): Snapshot {
            val provider=host.accessibilityNodeProvider ?: return Snapshot(null,false,null)
            data class Entry(val id: Int,val node: AccessibilityNodeInfo,val parent: Entry?,val videoPage: Rect?=null)
            val queue=ArrayDeque<Entry>();val all=mutableListOf<Entry>();val ids=mutableSetOf<Int>()
            val found=mutableListOf<TargetHandle>()
            var media=false
            var fullScreenVideo=false
            var fullComposer=false
            var grokEditors=0
            var grokGap:Int?=null
            try {
                provider.createAccessibilityNodeInfo(View.NO_ID)?.let { queue.add(Entry(View.NO_ID,it,null)) }
                while(queue.isNotEmpty() && all.size<1200) {
                    val e=queue.removeFirst();all+=e
                    val n=e.node
                    val tag=n.viewIdResourceName?.substringAfterLast('/')
                    if(tag=="chat_text_input" && n.isVisibleToUser &&
                        (n.isEditable || (n.className=="android.widget.EditText" && n.isClickable))) {
                        val editor=Rect().also(n::getBoundsInScreen)
                        var parent=e.parent
                        while(parent!=null) {
                            val page=parent.node
                            if(page.isVisibleToUser && page.viewIdResourceName?.substringAfterLast('/')=="GrokNativeChat") {
                                val bounds=Rect().also(page::getBoundsInScreen)
                                if(!editor.isEmpty && bounds.contains(editor) && editor.width()>=host.width*.5f &&
                                    bounds.width()>=host.width*.85f && bounds.height()>=host.height*.7f) {
                                    grokEditors++
                                    // Measure inside the already inset Compose child. Its own bottom
                                    // clearance remains constant across our parent's remeasure.
                                    val screen=IntArray(2).also(host::getLocationOnScreen)
                                    grokGap=(screen[1]+host.height-editor.bottom).coerceAtLeast(0)
                                }
                                break
                            }
                            parent=parent.parent
                        }
                    }
                    val videoPage=if(n.isVisibleToUser && tag=="VideoTab" && n.childCount>0) {
                        Rect().also(n::getBoundsInScreen).takeIf { it.width()>=host.width*.85f && it.height()>=host.height*.7f }
                    } else e.videoPage
                    if(videoPage!=null && n.isVisibleToUser && tag=="ImmersiveVideo" && n.childCount>0) {
                        val bounds=Rect().also(n::getBoundsInScreen)
                        fullScreenVideo=fullScreenVideo || (!bounds.isEmpty && videoPage.contains(bounds) &&
                            bounds.width()>=videoPage.width()*.85f && bounds.height()>=videoPage.height()*.7f)
                    }
                    if(n.isEditable && n.isVisibleToUser) {
                        // Stable native page tag plus an actual editable descendant; independent
                        // of IME visibility, text/locale, obfuscated owners and navigation binding.
                        var ancestor=e.parent
                        while(ancestor!=null) {
                            val rootNode=ancestor.node
                            if(rootNode.isVisibleToUser && rootNode.childCount>0 &&
                                rootNode.viewIdResourceName?.substringAfterLast('/')=="ComposerRoot") {
                                val bounds=Rect().also(rootNode::getBoundsInScreen)
                                val editorBounds=Rect().also(n::getBoundsInScreen)
                                if(bounds.width()>=host.width*.85f && bounds.height()>=host.height*.7f &&
                                    !editorBounds.isEmpty && bounds.contains(editorBounds)) fullComposer=true
                            }
                            ancestor=ancestor.parent
                        }
                    }
                    if(n.isVisibleToUser && tag=="MediaGallery" && n.childCount>0) {
                        val r=Rect().also(n::getBoundsInScreen)
                        if(r.width()>=host.width*.85f && r.height()>=host.height*.7f) media=true
                    }
                    if(isReplyField(n)) {
                        var parent=e.parent
                        while(parent!=null) {
                            val bounds=replyBounds(host,n,parent.node)
                            if(bounds!=null) {
                                found+=TargetHandle(e.id,parent.id,bounds)
                                break
                            }
                            parent=parent.parent
                        }
                    }
                    for(i in 0 until n.childCount) {
                        val packed=runCatching { XposedHelpers.callMethod(n,"getChildId",i) as Long }.getOrNull() ?: continue
                        val id=(packed ushr 32).toInt()
                        if(ids.add(id)) provider.createAccessibilityNodeInfo(id)?.let { queue.add(Entry(id,it,e,videoPage)) }
                    }
                }
                val handle=found.singleOrNull()
                if(grokEditors>1) android.util.Log.w("OfflineGlassX","Ambiguous Grok chat editors: $grokEditors")
                return Snapshot(handle?.bounds,media,handle,fullComposer,fullScreenVideo,
                    grokGap.takeIf { grokEditors==1 && queue.isEmpty() })
            } finally {
                @Suppress("DEPRECATION")
                (all+queue).forEach { it.node.recycle() }
            }
        }
    }
}
