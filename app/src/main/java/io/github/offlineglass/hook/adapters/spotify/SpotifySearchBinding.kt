package io.github.offlineglass.hook.adapters.spotify

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo

/** Search header ownership and virtual actions, shared by early masking and rendering. */
internal class SpotifySearchBinding {
    private val childId=runCatching { AccessibilityNodeInfo::class.java.getDeclaredMethod("getChildId",Int::class.javaPrimitiveType).apply { isAccessible=true } }.getOrNull()
    data class Result(val avatar: SpotifyHeaderBinding.Button,val title: SpotifyHeaderBinding.Button,
        val search: SpotifyHeaderBinding.Button,val camera: SpotifyHeaderBinding.Button)
    data class Layout(val root: ViewGroup,val bar: ViewGroup,val header: ViewGroup,val field: ViewGroup,
        val nativeCamera: View? = null,val composeField: Boolean = false)
    private val ids=HashMap<Pair<String,String>,Int>()
    private fun resource(view: View,name: String,type: String)=ids.getOrPut(type to name) {
        view.resources.getIdentifier(name,type,view.context.packageName)
    }
    private fun string(view: View,name: String): String? {
        val id=resource(view,name,"string")
        return if(id==0)null else view.resources.getString(id)
    }
    private fun find(view: View,name: String): View? {
        val id=resource(view,name,"id")
        return if(id==0)null else view.findViewById(id)
    }
    fun title(layout: Layout) = string(layout.header,"search_tab_title").orEmpty()
    fun hint(layout: Layout) = string(layout.field,if(layout.nativeCamera==null)
        "browse_searchbar_field_hint_updated" else "search_screen_input_hint").orEmpty()
    private fun nodes(root: View): List<SpotifyHeaderBinding.Button> {
        val found=ArrayList<SpotifyHeaderBinding.Button>();var owners=0;var views=0
        fun owner(view: View) {
            if(owners>=4 || views++>=64)return
            val provider=view.accessibilityNodeProvider
            if(provider==null) { if(view is ViewGroup)for(i in 0 until view.childCount)owner(view.getChildAt(i));return }
            owners++
            val visited=HashSet<Int>()
            fun visit(id: Int,click: Int?,clickBounds: Rect?,depth: Int) {
                if(depth>24 || visited.size>=256 || !visited.add(id))return
                val node=provider.createAccessibilityNodeInfo(id) ?: return
                try {
                    val bounds=Rect().also { node.getBoundsInScreen(it) }
                    val action=if(node.isClickable)id else click
                    val actionBounds=if(node.isClickable)bounds else clickBounds
                    val label=node.text?.toString()?.takeIf { it.isNotBlank() } ?: node.contentDescription?.toString().orEmpty()
                    if(!bounds.isEmpty && action!=null && actionBounds!=null)
                        found+=SpotifyHeaderBinding.Button(label,false,view,action,Rect(actionBounds),Rect(bounds),id)
                    for(i in 0 until node.childCount) {
                        val raw=childId?.invoke(node,i) as? Long ?: continue
                        visit((raw shr 32).toInt(),action,actionBounds,depth+1)
                    }
                } finally { @Suppress("DEPRECATION") node.recycle() }
            }
            visit(View.NO_ID,null,null,0)
        }
        owner(root);return found
    }
    private fun action(nodes: List<SpotifyHeaderBinding.Button>, label: String?): SpotifyHeaderBinding.Button? =
        label?.let { text -> nodes.filter { it.label==text }.distinctBy { it.source to it.virtualId }.singleOrNull() }

    fun read(layout: Layout): Result? {
        val header=nodes(layout.header)
        val title=action(header,title(layout)) ?: return null
        val nativeCamera=layout.nativeCamera
        val avatar: SpotifyHeaderBinding.Button
        val camera: SpotifyHeaderBinding.Button
        if(nativeCamera==null) {
            val profile=action(header,string(layout.header,"browse_profile")) ?: return null
            camera=action(header,string(layout.header,"scan_code_content_description")) ?: return null
            if(profile.source!==title.source || camera.source!==title.source ||
                setOf(profile.virtualId,title.virtualId,camera.virtualId).size!=3)return null
            // The full toolbar has three actions in one Compose owner. Scope image
            // decoding to the profile action subtree, excluding title and scanner.
            avatar=profile.copy(artworkId=profile.virtualId)
        } else {
            val profile=header.filter { it.source===title.source && it.virtualId!=title.virtualId &&
                it.artworkId==it.virtualId && it.bounds.right<=title.bounds.left &&
                kotlin.math.abs(it.bounds.width()-it.bounds.height())<=2 }.singleOrNull() ?: return null
            avatar=profile.copy(profileHeaderOwner=true)
            camera=SpotifyHeaderBinding.Button(nativeCamera.contentDescription?.toString().orEmpty(),
                false,nativeCamera,View.NO_ID,Rect(),nativeAction=true)
        }
        val fieldNodes=nodes(layout.field)
        val field=action(fieldNodes,hint(layout)) ?: return null
        if(nativeCamera==null) {
            val actionDescription=action(fieldNodes,string(layout.field,"browse_searchbar_field_hint_voice_updated")) ?: return null
            if(actionDescription.source!==field.source || actionDescription.virtualId!=field.virtualId ||
                field.source===title.source)return null
        }
        if(layout.composeField && field.source!==layout.field)return null
        return Result(avatar,title,field,camera)
    }
    fun layout(content: View): Layout? {
        val legacy=find(content,"browse_content_state") as? ViewGroup
        if(legacy!=null) {
            val bar=find(legacy,"browse_app_bar") as? ViewGroup ?: return null
            val toolbar=find(bar,"browse_toolbar_container") as? ViewGroup ?: return null
            val field=find(bar,"browse_search_bar_container") as? ViewGroup ?: return null
            if(!toolbar.isShown)return null
            val face=find(toolbar,"face_header_container") as? ViewGroup
            if(face==null)return Layout(legacy,bar,toolbar,field)
            val camera=find(face.parent as? ViewGroup ?: return null,"camera_button")?.takeIf { it.isShown } ?: return null
            return Layout(legacy,bar,face,field,camera)
        }
        val face=find(content,"face_header_container") as? ViewGroup ?: return null
        val parent=face.parent as? ViewGroup ?: return null
        val camera=find(parent,"camera_button") ?: return null
        if(!face.isShown || !camera.isShown)return null
        var ancestor=parent.parent as? View
        var count=0
        while(ancestor!=null && count++<16) {
            if(ancestor is ViewGroup && ancestor.accessibilityNodeProvider!=null) {
                return Layout(ancestor,parent,face,ancestor,camera,true)
            }
            ancestor=ancestor.parent as? View
        }
        return null
    }
}
