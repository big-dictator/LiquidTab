package io.github.offlineglass.hook.adapters.spotify

import android.app.Activity
import android.content.res.Configuration
import android.graphics.*
import android.os.SystemClock
import android.view.*
import android.widget.FrameLayout
import android.widget.ImageView
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.*
import io.github.offlineglass.hook.adapters.*
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.roundToInt

/** Search browse page only. Native input/results screens retain their own toolbar. */
internal object SpotifySearchTopBar {
    private val sessions=WeakHashMap<Activity,WeakReference<Session>>()
    fun attach(activity: Activity) {
        val content=activity.findViewById<View>(android.R.id.content) as? FrameLayout ?: return
        if(activity.isFinishing || activity.isDestroyed)return
        sessions[activity]?.get()?.takeIf { !it.stopped && it.content===content }?.let { return }
        sessions[activity]?.get()?.stop()
        Session(activity,content).also { sessions[activity]=WeakReference(it);it.start() }
    }
    fun release(activity: Activity) { sessions[activity]?.get()?.stop() }
    private class Layer(context: android.content.Context): SpotifyTopPageLayer(context,SpotifyTopContinuity.Page.SEARCH) {
        val topGradient=SpotifyTopGradient()
        init { clipChildren=false;clipToPadding=false;translationZ=18f*resources.displayMetrics.density }
    }
    private class Session(val activity: Activity,val content: FrameLayout): ViewTreeObserver.OnPreDrawListener {
        private val decor=activity.window.decorView as? FrameLayout ?: content
        private val layer=Layer(activity)
        private val density=activity.resources.displayMetrics.density
        private fun dp(value: Float)=(value*density).roundToInt()
        var stopped=false;private set
        private var config=GlassConfig()
        private var configAt=0L
        private val nativeChrome=SpotifyNativeTopChrome()
        private val searchBinding=SpotifySearchBinding()
        private var structure: SpotifySearchBinding.Layout?=null
        private var titleLabel=""
        private var searchLabel=""
        private var semanticAttempts=0
        private var semanticRetryAt=0L
        private var composeNodes=emptyList<Any>()
        private var composeField=false
        private var scanAt=0L
        private var structureDirty=true
        private val startupLayout=ViewTreeObserver.OnGlobalLayoutListener {
            structureDirty=true
        }
        private var root: ViewGroup?=null
        private var bar: ViewGroup?=null
        private var bound: SpotifySearchBinding.Result?=null
        private var active=false
        private var oldStatus=0
        private var oldContrast=false
        private var observer: ViewTreeObserver?=null
        private data class Behavior(val view: View,val params: ViewGroup.LayoutParams,val field: java.lang.reflect.Field,
            val original: Any,val setter: java.lang.reflect.Method)
        private val savedBehaviors=ArrayList<Behavior>(2)
        private var feed: ViewGroup?=null
        private var feedTop=0
        private var feedClip=true
        private var nativeFeedHeight=0
        private var appliedFeedHeight=-1
        private var appliedFeedTop=-1
        private var rootTranslation=0f
        private var appliedRootTranslation: Float?=null
        private var viewportLift=0
        private data class Clip(val view: ViewGroup,val children: Boolean,val padding: Boolean)
        private val viewportClips=ArrayList<Clip>()
        private val rootLocation=IntArray(2)
        private var protection: ViewGroup?=null
        private val protectionAlpha=WeakHashMap<View,Float>()
        private var pinRetryAt=0L
        private var panel: GlassHostLayout?=null
        private var backdropSource: View?=null
        private var backdropAttempts=0
        private val visibilityBounds=Rect()
        private val leftBox=Rect()
        private val rightBox=Rect()
        private val titlePaint=Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface=Typeface.DEFAULT_BOLD }
        private val avatarAction: () -> Boolean = { click { it.avatar } }
        private val cameraAction: () -> Boolean = { click { it.camera } }
        private var focused=false
        private val attachListener=object: View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                if(!stopped) { scanAt=0L;structureDirty=true;observe();content.postInvalidateOnAnimation() }
            }
            override fun onViewDetachedFromWindow(v: View) {
                observer?.takeIf { it.isAlive }?.let { it.removeOnPreDrawListener(this@Session);it.removeOnGlobalLayoutListener(startupLayout) };observer=null
                if(activity.isFinishing || activity.isDestroyed)stop()
            }
        }
        private val nativeIds=HashMap<String,Int>()
        private fun find(root: View,name: String): View? {
            val id=nativeIds.getOrPut(name) { activity.resources.getIdentifier(name,"id",activity.packageName) }
            if(id==0)return null
            return root.findViewById<View>(id)?.takeUnless { it is AdapterOwnedOverlay || it is GlassHostLayout }
        }

        fun start() {
            content.addOnAttachStateChangeListener(attachListener)
            decor.addView(layer,FrameLayout.LayoutParams(-1,-1))
            layer.visibility=View.GONE
            observe()
        }
        private fun observe() {
            val next=content.viewTreeObserver
            if(next===observer || !next.isAlive)return
            observer?.takeIf { it.isAlive }?.let { it.removeOnPreDrawListener(this);it.removeOnGlobalLayoutListener(startupLayout) }
            next.addOnPreDrawListener(this);next.addOnGlobalLayoutListener(startupLayout);observer=next
        }
        private var retryAt=0L
        private var bindingFailures=0
        override fun onPreDraw(): Boolean {
            if(stopped)return true
            if(SystemClock.uptimeMillis()<retryAt)return true
            runCatching { update() }.onSuccess { bindingFailures=0 }.onFailure {
                bindingFailures++
                retryAt=SystemClock.uptimeMillis()+minOf(1000L,64L shl minOf(bindingFailures,4))
                android.util.Log.w("SpotifyGlass","Search binding temporarily unavailable; retain accepted toolbar",it)
                if(!config.enabled)restore()
            }
            if(layer.visibility==View.VISIBLE && layer.isLayoutRequested && decor.width>0) {
                layer.measure(View.MeasureSpec.makeMeasureSpec(decor.width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(decor.height,View.MeasureSpec.EXACTLY))
                layer.layout(0,0,decor.width,decor.height)
            }
            return true
        }
        private fun update() {
            observe()
            val now=SystemClock.uptimeMillis()
            if(configAt==0L || now-configAt>=500L) { config=HookConfigReader.read(activity,activity.packageName);configAt=now }
            if(!config.enabled || activity.resources.configuration.orientation!=Configuration.ORIENTATION_PORTRAIT) { restore();return }
            nativeChrome.maintain()
            val hasFocus=activity.hasWindowFocus()
            if(hasFocus && !focused) {
                scanAt=0;structureDirty=true;backdropAttempts=0
                panel?.invalidateNavigationSnapshot()
            }
            focused=hasFocus
            if(content.windowVisibility!=View.VISIBLE)return
            SpotifyTopDrawer.bind(layer,activity)
            if(composeNodes.isNotEmpty())SpotifyLibraryCompose.maintain(composeNodes)
            val eager=SpotifyTopContinuity.eager(activity,"search")
            val interval=if(active)1000L else 500L
            val retry=semanticRetryAt!=0L && now>=semanticRetryAt
            if(!SpotifyTopDrawer.isOpen(activity) && (hasFocus || !active) &&
                (eager || structureDirty || retry || scanAt==0L || now-scanAt>=interval)) {
                structureDirty=false
                val query=find(content,"query")
                if(query?.isShown==true && query.getGlobalVisibleRect(visibilityBounds)) { scanAt=now;restore();return }
                val discovered=searchBinding.layout(content)
                if(discovered==null) {
                    scanAt=now
                    if(root?.isAttachedToWindow!=true || root?.isShown!=true)restore()
                } else if(discovered!=structure || eager || retry || scanAt==0L ||
                    now-scanAt>=interval) {
                    scanAt=now
                    bind(discovered,now)
                }
            }
            if(!active || !SpotifyTopContinuity.accepts(activity,SpotifyTopContinuity.Page.SEARCH))return
            if(panel==null)build()
            pin()

            bar?.let { if(it.translationY!=0f)it.translationY=0f
                if(!composeField && it.top!=0)it.offsetTopAndBottom(-it.top) }
            layer.visibility=View.VISIBLE
            if(activity.window.statusBarColor!=Color.TRANSPARENT)activity.window.statusBarColor=Color.TRANSPARENT
            if(activity.window.isStatusBarContrastEnforced)activity.window.isStatusBarContrastEnforced=false
            layout();extendViewport();layoutFeed();refreshBackdrop()
        }
        private fun bind(next: SpotifySearchBinding.Layout,now: Long) {
            val data=searchBinding.read(next)
            // The CoordinatorLayout, browse app bar, toolbar container and
            // search field establish ownership before Compose actions are ready.
            // The isolated full-Compose field still needs its own mask.
            if(!next.composeField)nativeChrome.hide(next.bar)
            if(data==null && next.composeField)return
            val masked=if(next.composeField && data!=null)
                SpotifyLibraryCompose.bindVisual(data.search.source,listOf(data.search.virtualId),this) ?: return
                else emptyList()
            if(next!=structure) { semanticAttempts=0;semanticRetryAt=0L }
            if(!active || bar!==next.bar || root!==next.root) {
                restore();root=next.root;bar=next.bar
                oldStatus=activity.window.statusBarColor;oldContrast=activity.window.isStatusBarContrastEnforced
                rootTranslation=next.root.translationY
                active=true
            }
            SpotifyLibraryCompose.forget(composeNodes.filter { old -> masked.none { it===old } },this)
            composeNodes=masked
            if(next!=structure)bound=null
            if(data!=null) {
                if(bound==null)android.util.Log.i("SpotifyGlass","Search toolbar bound: native camera=${next.nativeCamera!=null}, Compose field=${next.composeField}")
                bound=data;semanticAttempts=0;semanticRetryAt=0L
            } else if(semanticAttempts<3 && bound==null) {
                val delay=32L shl semanticAttempts++
                semanticRetryAt=now+delay
                content.postInvalidateDelayed(delay)
                if(semanticAttempts==3)android.util.Log.w("SpotifyGlass","Search actions pending: profile/title/scanner or search-field semantics did not uniquely bind")
            } else semanticRetryAt=0L
            structure=next;composeField=next.composeField
            titleLabel=bound?.title?.label ?: searchBinding.title(next)
            val hint=bound?.search?.label ?: searchBinding.hint(next)
            if(searchLabel!=hint) {
                searchLabel=hint
                panel?.let { it.contentDescription=hint;it.invalidateNavigationSnapshot() }
            }
            if(next.composeField)nativeChrome.hide(next.bar)
            bound?.avatar?.let { SpotifyProfileArtwork.ensure(activity,it) { scanAt=0L;content.invalidate() } }
        }
        private fun click(action: (SpotifySearchBinding.Result) -> SpotifyHeaderBinding.Button): Boolean {
            if(!active || !activity.hasWindowFocus() || root?.isShown!=true || SpotifyTopDrawer.isOpen(activity))return false
            val current=searchBinding.layout(content) ?: return false
            if(current!=structure)return false
            return searchBinding.read(current)?.let(action)?.click()==true
        }
        private fun pin() {
            if(composeField)return
            if(feed!=null) {
                if(savedBehaviors.all { it.view.parent===bar?.parent && it.view.layoutParams===it.params })return
                releaseFeed()
            }
            val now=SystemClock.uptimeMillis()
            if(now<pinRetryAt)return
            pinRetryAt=now+500L
            val view=bar ?: return
            val coordinator=view.parent as? ViewGroup ?: return
            fun read(target: View): Behavior? {
                val params=target.layoutParams ?: return null
                val field=(params.javaClass.fields + params.javaClass.declaredFields).distinct().filter { f ->
                    !java.lang.reflect.Modifier.isStatic(f.modifiers) && f.type.methods.any { m ->
                        m.returnType==Boolean::class.javaPrimitiveType && m.parameterCount==3 &&
                        m.parameterTypes[0].isInstance(coordinator) && ViewGroup::class.java.isAssignableFrom(m.parameterTypes[0]) &&
                        m.parameterTypes[0]!=ViewGroup::class.java && m.parameterTypes[1]==View::class.java && m.parameterTypes[2]==Int::class.javaPrimitiveType
                    }
                }.singleOrNull()?.apply { isAccessible=true } ?: return null
                field.isAccessible=true
                val original=field.get(params) ?: return null
                val setter=params.javaClass.methods.singleOrNull { it.parameterCount==1 && it.parameterTypes[0]==field.type && it.returnType==Void.TYPE } ?: return null
                return Behavior(target,params,field,original,setter)
            }
            val recycler=find(coordinator,"browse_recycler_view") as? ViewGroup ?: return
            if(recycler.parent!==coordinator)return
            val pair=listOfNotNull(read(view),read(recycler))
            if(pair.size!=2)return
            try {
                pair.forEach { it.setter.invoke(it.params,null);it.view.requestLayout() }
                savedBehaviors.addAll(pair)
                feed=recycler;feedTop=recycler.paddingTop;feedClip=recycler.clipToPadding
                nativeFeedHeight=recycler.layoutParams.height
            } catch(error: Throwable) {
                pair.forEach { runCatching { it.setter.invoke(it.params,it.original) } };throw error
            }
        }
        private fun extendViewport() {
            val page=root ?: return
            // Compose's AndroidView holder starts below the status inset. Move
            // the actual native page, not only the color of the status bar.
            page.getLocationInWindow(rootLocation)
            val unshiftedTop=rootLocation[1]-page.translationY+rootTranslation
            val status=decor.rootWindowInsets?.getInsets(WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout())?.top ?: 0
            viewportLift=unshiftedTop.roundToInt().coerceIn(0,status)
            val desired=rootTranslation-viewportLift
            if(page.translationY!=desired)page.translationY=desired
            appliedRootTranslation=desired
            if(protection?.isAttachedToWindow!=true)protection=find(content,"system_bar_protection") as? ViewGroup
            // ProtectionLayout adds tagged plain Views above main_content for
            // each system-bar side. Suppress only its TOP protection, retaining
            // its insets callbacks and all bottom/side protections.
            protection?.let { parent ->
                for(i in 0 until parent.childCount) {
                    val child=parent.getChildAt(i)
                    val params=child.layoutParams as? FrameLayout.LayoutParams ?: continue
                    if(child.javaClass==View::class.java && child.tag!=null &&
                        params.gravity and Gravity.VERTICAL_GRAVITY_MASK==Gravity.TOP) {
                        if(!protectionAlpha.containsKey(child))protectionAlpha[child]=child.alpha
                        if(child.alpha!=0f)child.alpha=0f
                    }
                }
            }
            if(viewportClips.isEmpty()) {
                var ancestor: View?=page
                while(ancestor!=null) {
                    if(ancestor is ViewGroup) {
                        viewportClips+=Clip(ancestor,ancestor.clipChildren,ancestor.clipToPadding)
                        ancestor.clipChildren=false;ancestor.clipToPadding=false
                    }
                    if(ancestor===content)break
                    ancestor=ancestor.parent as? View
                }
            }
        }
        private fun layoutFeed() {
            val recycler=feed ?: return
            val parent=recycler.parent as? ViewGroup ?: return
            if(parent!==bar?.parent || parent.height<=0)return
            val space=bar?.height?.takeIf { it>0 } ?: return
            val top=feedTop+space+viewportLift
            if(recycler.paddingTop!=top)recycler.setPadding(recycler.paddingLeft,top,recycler.paddingRight,recycler.paddingBottom)
            appliedFeedTop=top
            if(recycler.clipToPadding)recycler.clipToPadding=false
            // CoordinatorLayout owns traversal. Never dispatch a second RecyclerView
            // layout from pre-draw or use a collapsing header as a clipping edge.
            val params=recycler.layoutParams
            // Use the window bottom as a cap even for wrap-content ancestors.
            val height=minOf(parent.height,decor.height)+viewportLift
            if(params.height!=height) {
                params.height=height
                recycler.layoutParams=params
                appliedFeedHeight=height
            }
        }
        private fun layout() {
            val host=panel ?: return
            val screen=decor.width.takeIf { it>0 } ?: return
            val side=((screen-glassHostWidthPx(content,5,config,density))/2).coerceAtLeast(0)
            val inset=decor.rootWindowInsets?.getInsets(WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout())?.top ?: 0
            layer.topGradient.setFadeHeight(inset+dp(168f))
            val top=inset+dp(6f);val size=dp(48f)
            val label=titleLabel
            titlePaint.textSize=24f*activity.resources.displayMetrics.scaledDensity
            val wanted=dp(64f)+titlePaint.measureText(label).roundToInt()
            val titleWidth=wanted.coerceAtMost((screen-2*side-size-dp(12f)).coerceAtLeast(size)).coerceAtLeast(size)
            leftBox.set(side,top,side+titleWidth,top+size)
            rightBox.set(screen-side-size,top,screen-side,top+size)
            val camera=(structure?.nativeCamera as? ImageView)?.drawable
            SpotifyTopContinuity.show(activity,SpotifyTopContinuity.Page.SEARCH,config,leftBox,rightBox,label,camera,
                avatarAction,cameraAction,root ?: return)
            val fieldTop=top+size+dp(8f)
            val width=(screen-2*side).coerceAtLeast(1)
            val params=host.layoutParams as FrameLayout.LayoutParams
            if(params.leftMargin!=side || params.topMargin!=fieldTop || params.width!=width || params.height!=size) {
                params.leftMargin=side;params.topMargin=fieldTop;params.width=width;params.height=size
                host.layoutParams=params
            }
        }
        private fun refreshBackdrop() {
            val host=panel ?: return
            val page=root ?: return
            if(!focused || config.solidBarEnabled || !config.backdropCapture || !host.isShown)return
            if(backdropSource!==page) {
                backdropSource=page;backdropAttempts=0
                host.invalidate()
            }
            // The first traversal can precede Android's display-list commit.
            // Keep the existing glass input during that handoff and wake only
            // this control, with a fixed retry budget.
            if(backdropAttempts<3 && host.retainedBackdropNodeForAdapter(page)==null) {
                backdropAttempts++
                host.postInvalidateOnAnimation()
            }
        }
        private fun build() {
            val paint=android.text.TextPaint(Paint.ANTI_ALIAS_FLAG)
            var label=""
            var clippedLabel=""
            var labelWidth=0f
            var labelSize=0f
            val state=object: AppNavigationState {
                override val allowsSoftwareBackdropCapture=false
                // The verified browse root contains the live feed and none of
                // the injected controls (which are siblings in DecorView).
                override fun resolveBackdropScene(host: View): View?=root
                override fun backdropSceneBaseColor(scene: View,fallback: Int)=0xFF121212.toInt()
                override fun resolveAutoDarkMode(host: View)=true
                override fun retainNavigationWithoutNativeSource(selectedIndex: Int)=true
                override fun suppressRedrawnSource()=false
                override fun forceNavigationBarImmersed(host: GlassHostLayout)=false
                override fun pauseBackdropWork(host: View)=stopped || !active || !activity.hasWindowFocus() || !host.isShown
                override fun allowsHostTouch()=!SpotifyTopDrawer.isOpen(activity)
                override fun performTap(host: View,source: ViewGroup?,index: Int,slotCount: Int)=click { it.search }
                override fun draw(canvas: Canvas,frame: AdapterNavigationFrame) {
                    paint.color=Color.BLACK;paint.textSize=16f*frame.scaledDensity
                    paint.style=Paint.Style.STROKE;paint.strokeWidth=2f*frame.density
                    val x=22f*frame.density;val y=frame.height/2f;val r=7f*frame.density
                    canvas.drawCircle(x,y-r*.2f,r,paint)
                    canvas.drawLine(x+r*.7f,y+r*.5f,x+r*1.5f,y+r*1.3f,paint)
                    paint.style=Paint.Style.FILL
                    val available=(frame.width-56f*frame.density).coerceAtLeast(0f)
                    if(label!=searchLabel || labelWidth!=available || labelSize!=paint.textSize) {
                        label=searchLabel;labelWidth=available;labelSize=paint.textSize
                        clippedLabel=android.text.TextUtils.ellipsize(label,paint,available,android.text.TextUtils.TruncateAt.END).toString()
                    }
                    canvas.drawText(clippedLabel,44f*frame.density,y-(paint.ascent()+paint.descent())/2,paint)
                }
            }
            val adapter=object: TargetAdapter {
                override val key="spotify-search-button"
                override val outerPanelPressScale=1f+4f/48f
                override val pressedIndicatorScale=1f+4f/48f
                override val ownsNavigationDrawing=true
                override val ownsNavigationTap=true
                override val managesHostSiblingOrder=true
                override val skipNavigationSnapshot=true
                override val hasPerFrameScene=true
                override val allowRenderNodeRefresh=false
                override val retainsExistingBackdropRenderNode=true
                override val skipBackdropStableDelay=true
                override val allowsSystemBackgroundBlur=false
                private val matrix=Matrix()
                override fun liveBackdropTransform(parent: View,host: View,out: Matrix)=SpotifyBackdropSampling.transform(parent,host,out,matrix)
                override fun backdropBlurEffect(radius: Float)=SpotifyBackdropSampling.effect(radius)
                override fun createNavigationState(context: android.content.Context)=state
                override fun glassSurfaceFillColor(dark: Boolean,selectedIndex: Int,defaultColor: Int)=
                    0xFFFFFF or (Color.alpha(defaultColor) shl 24)
                override fun normalizeConfig(config: GlassConfig)=config.copy(detachedPublish=false,hiddenMask=0,iconOnly=true,
                    barHeight=48f,cornerRadiusPercent=50f,selectedAccent=false)
            }
            panel=GlassHostLayout(activity,config,1,navigationSource=null,sliderEnabled=false,adapterOverride=adapter).also { host ->
                host.isClickable=true;host.isFocusable=false;host.elevation=0f
                host.contentDescription=searchLabel
                layer.addView(host,FrameLayout.LayoutParams(1,dp(48f)))
            }
        }
        private fun releaseFeed() {
            savedBehaviors.forEach { saved -> runCatching {
                if(saved.view.layoutParams===saved.params && saved.field.get(saved.params)==null)
                    saved.setter.invoke(saved.params,saved.original)
                saved.view.requestLayout()
            } };savedBehaviors.clear()
            feed?.let { recycler ->
                if(recycler.paddingTop==appliedFeedTop)recycler.setPadding(recycler.paddingLeft,feedTop,recycler.paddingRight,recycler.paddingBottom)
                if(feedClip && !recycler.clipToPadding)recycler.clipToPadding=true
                if(appliedFeedHeight>0 && recycler.layoutParams.height==appliedFeedHeight)
                    recycler.layoutParams=recycler.layoutParams.apply { height=nativeFeedHeight }
                recycler.requestLayout()
            };feed=null;appliedFeedHeight=-1;appliedFeedTop=-1
        }
        private fun restore() {
            SpotifyTopContinuity.leave(activity,SpotifyTopContinuity.Page.SEARCH)
            if(!config.enabled || activity.resources.configuration.orientation!=Configuration.ORIENTATION_PORTRAIT || stopped)nativeChrome.restore()
            else nativeChrome.maintain()
            if(!config.enabled || activity.resources.configuration.orientation!=Configuration.ORIENTATION_PORTRAIT || stopped) {
                SpotifyLibraryCompose.clear(composeNodes,this);composeNodes=emptyList()
            } else SpotifyLibraryCompose.maintain(composeNodes)
            releaseFeed()
            root?.let { page -> if(page.translationY==appliedRootTranslation)page.translationY=rootTranslation }
            appliedRootTranslation=null;viewportLift=0
            if(!config.enabled || activity.resources.configuration.orientation!=Configuration.ORIENTATION_PORTRAIT || stopped) {
                protectionAlpha.forEach { (view,alpha) -> if(view.alpha==0f)view.alpha=alpha }
                protectionAlpha.clear()
            }
            protection=null
            viewportClips.forEach { saved ->
                if(saved.children && !saved.view.clipChildren)saved.view.clipChildren=true
                if(saved.padding && !saved.view.clipToPadding)saved.view.clipToPadding=true
            };viewportClips.clear()
            if(active) { activity.window.statusBarColor=oldStatus;activity.window.isStatusBarContrastEnforced=oldContrast }
            pinRetryAt=0L;active=false;layer.visibility=View.GONE
            structure=null;bound=null;root=null;bar=null
            backdropSource=null;backdropAttempts=0
            semanticAttempts=0;semanticRetryAt=0L
        }
        fun stop() {
            if(stopped)return
            stopped=true;content.removeOnAttachStateChangeListener(attachListener)
            observer?.takeIf { it.isAlive }?.let { it.removeOnPreDrawListener(this);it.removeOnGlobalLayoutListener(startupLayout) };observer=null
            if(sessions[activity]?.get()===this)sessions.remove(activity)
            // content's detach callback runs inside DecorView's child-array
            // traversal. Mutating that array here invalidates its captured count
            // and crashes ViewGroup.dispatchDetachedFromWindow on relaunch.
            // A main-queue task also runs if the old layer is already detached.
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                restore()
                (layer.parent as? ViewGroup)?.removeView(layer);panel=null
            }
        }
    }
}
