#pragma once
#include <stdint.h>
#include <stddef.h>
#include <string.h>
#include <math.h>

// Launcher-owned semantics, consumed from native incremental updates. Neither
// screen slots nor obfuscated widget names identify a folder.
namespace home_semantics {
struct StringView { const char* data; size_t size; };
struct Owner { int32_t id; float bounds[4]; uint32_t children; };
struct Snapshot {
    uint64_t epoch;
    float viewport[2];
    bool has_hotseat;
    Owner hotseat;
    uint32_t count;
    Owner folders[128];
};
struct InteractionSnapshot {
    uint64_t epoch;
    float viewport[2];
    uint32_t menu_count,folder_count;
    Owner menus[32],folders[128];
};
enum Role : uint8_t { None, Folder, Hotseat, ShortcutMenu };
struct Node {
    bool used, valid;
    Role role;
    int32_t id, parent;
    float rect[4], matrix[16];
    uint32_t count;
    int32_t children[128];
};
struct Cursor {
    const unsigned char* bytes;
    size_t size, offset;
    bool valid=true;
    template<class T> T take() {
        T value{};
        if (offset>size || sizeof(T)>size-offset) {valid=false;return value;}
        memcpy(&value,bytes+offset,sizeof(T));offset+=sizeof(T);return value;
    }
    bool skip(size_t count) {
        if(offset>size||count>size-offset){valid=false;return false;}
        offset+=count;return true;
    }
};
class Model {
    Node nodes_[1024]{}, pending_[1024]{};
    int32_t folder_ids_[128]{};
    unsigned folder_count_=0;
    uint64_t epoch_=0;
    const char* error_=nullptr;
    // Appended after the unchanged legacy POD prefix. Only our owned native
    // provider can seed this prefix; external application objects are not read.
    int32_t menu_ids_[32]{};
    unsigned menu_count_=0;
    uint64_t interaction_epoch_=0;
    // Keep the legacy node prefix byte-for-byte compatible with the owned
    // provider. Native page semantics publish scroll separately from the
    // unscrolled child transforms; it is not an extra screen coordinate.
    struct ScrollData { uint32_t actions; float position, maximum, minimum; };
    ScrollData scroll_[1024]{}, pending_scroll_[1024]{};
    Node* find(int32_t id,bool create=false) {
        unsigned index=(uint32_t(id)*2654435761u)&1023u;
        for(unsigned n=0;n<1024;n++,index=(index+1)&1023u){
            Node& node=nodes_[index];
            if(!node.used){
                if(!create)return nullptr;
                node={};node.used=true;node.id=id;node.parent=-1;return &node;
            }
            if(node.id==id)return &node;
        }
        return nullptr;
    }
    static bool same(StringView s,const char* value) {
        size_t length=strlen(value);
        return s.size==length&&s.data&&memcmp(s.data,value,length)==0;
    }
    static int32_t string_index(Cursor& c,size_t count) {
        int32_t i=c.take<int32_t>();
        if(i < -1 || (i>=0&&size_t(i)>=count))c.valid=false;
        return i;
    }
    static void attributes(Cursor& c) {
        int32_t n=c.take<int32_t>();
        if(n < -1 || n>256){c.valid=false;return;}
        if(n>0)c.skip(size_t(n)*16);
    }
    static void product(float* out,const float* a,const float* b) {
        float value[16]{};
        for(unsigned col=0;col<4;col++)for(unsigned row=0;row<4;row++)
            for(unsigned k=0;k<4;k++)value[row+col*4]+=a[row+k*4]*b[k+col*4];
        memcpy(out,value,sizeof(value));
    }
    float page_scroll(Node& node) {
        const auto& data=scroll_[size_t(&node-nodes_)];
        // Native horizontal scroll actions, finite extent, and multiple
        // whole-page children form one contract. Ordinary lists fail it.
        if(!(data.actions&12)||(data.actions&48)||node.count<2||
           !isfinite(data.position)||!isfinite(data.maximum)||!isfinite(data.minimum)||
           data.maximum<=data.minimum)return 0;
        float width=node.rect[2]-node.rect[0],height=node.rect[3]-node.rect[1];
        if(width<=0||height<=0)return 0;
        float pages=(data.maximum-data.minimum)/width;
        if(fabsf(pages-roundf(pages))>.001f||node.count!=unsigned(roundf(pages))+1||
           fabsf(node.matrix[12])>.02f||fabsf(node.matrix[13])>.02f)return 0;
        Node* first=find(node.children[0]);Node* second=find(node.children[1]);
        if(!first||!second)return 0;
        float base=first->matrix[12];float step=second->matrix[12]-base;
        if(fabsf(fabsf(step)-width)>.02f)return 0;
        for(unsigned i=0;i<node.count;i++){
            Node* child=find(node.children[i]);if(!child||!child->valid)return 0;
            const auto* m=child->matrix;
            if(fabsf(child->rect[2]-child->rect[0]-width)>.02f||
               fabsf(child->rect[3]-child->rect[1]-height)>.02f||
               fabsf(m[0]-1)>.0001f||fabsf(m[5]-1)>.0001f||fabsf(m[1])>.0001f||
               fabsf(m[4])>.0001f||fabsf(m[13])>.02f||
               fabsf(m[12]-(base+i*step))>.02f)return 0;
            for(unsigned j=0;j<i;j++)if(Node* other=find(node.children[j]))
                if(fabsf(other->matrix[12]-m[12])<.02f)return 0;
        }
        // A full fresh native snapshot may already translate every page by
        // -scroll. Incremental caches can still contain unscrolled pages. Use
        // the verified first-page basis so the offset is applied exactly once.
        return base+(step>0?1.f:-1.f)*(data.position-data.minimum);
    }
    bool owner(Node& node,Owner& output) {
        float matrix[16];memcpy(matrix,node.matrix,sizeof(matrix));
        Node* current=&node;int32_t visited[64];unsigned depth=0;
        while(current->id!=0){
            if(depth==64||current->parent<0)return false;
            for(unsigned i=0;i<depth;i++)if(visited[i]==current->id)return false;
            visited[depth++]=current->id;
            current=find(current->parent);
            if(!current||!current->valid)return false;
            float local[16];memcpy(local,current->matrix,sizeof(local));
            float scroll=page_scroll(*current);
            // parent * translation(-scroll, 0) * child, in logical units.
            if(scroll!=0)for(unsigned row=0;row<4;row++)local[12+row]-=local[row]*scroll;
            product(matrix,local,matrix);
        }
        float box[4]={INFINITY,INFINITY,-INFINITY,-INFINITY};
        for(unsigned i=0;i<4;i++){
            float x=node.rect[(i&1)?2:0],y=node.rect[(i&2)?3:1];
            float w=matrix[3]*x+matrix[7]*y+matrix[15];
            if(!isfinite(w)||fabsf(w)<1e-6f)return false;
            float px=(matrix[0]*x+matrix[4]*y+matrix[12])/w;
            float py=(matrix[1]*x+matrix[5]*y+matrix[13])/w;
            if(!isfinite(px)||!isfinite(py))return false;
            box[0]=fminf(box[0],px);box[1]=fminf(box[1],py);
            box[2]=fmaxf(box[2],px);box[3]=fmaxf(box[3],py);
        }
        if(box[2]<=box[0]||box[3]<=box[1])return false;
        output.id=node.id;output.children=node.count;memcpy(output.bounds,box,sizeof(box));
        return true;
    }
    bool fail(const char* why){error_=why;return false;}
public:
    static constexpr size_t legacy_prefix_bytes(){return offsetof(Model,menu_ids_);}
    bool seed_legacy(const void* bytes,size_t size){
        if(!bytes||size!=legacy_prefix_bytes())return false;
        memcpy(this,bytes,size);return true;
    }
    const char* error()const{return error_;}
    bool update(const void* bytes,size_t length,const StringView* strings,size_t count,Snapshot& out,
                InteractionSnapshot* interaction=nullptr,bool interaction_only=false) {
        error_=nullptr;
        if(!bytes||!strings||!length||length>262144||count>4096)return fail("packet limits");
        Cursor c{static_cast<const unsigned char*>(bytes),length,0};unsigned used=0;
        while(c.valid&&c.offset<c.size){
            if(used==1024)return fail("node update capacity");
            Node& n=pending_[used];n={};n.used=n.valid=true;n.parent=-1;
            n.id=c.take<int32_t>();if(n.id<0)return fail("negative node identity");
            for(unsigned j=0;j<used;j++)if(pending_[j].id==n.id)return fail("duplicate node identity");
            c.take<uint64_t>();auto& scroll=pending_scroll_[used];
            scroll.actions=c.take<uint32_t>();c.skip(7*4);
            scroll.position=c.take<float>();scroll.maximum=c.take<float>();scroll.minimum=c.take<float>();
            int32_t resource=string_index(c,count);
            if(resource>=0){
                if(same(strings[resource],"com.miui.home:id/folder"))n.role=Folder;
                else if(same(strings[resource],"com.miui.home:id/hotseat"))n.role=Hotseat;
                else if(same(strings[resource],"com.miui.home:id/shortcut_menu"))n.role=ShortcutMenu;
            }
            for(unsigned j=0;j<5;j++){string_index(c,count);attributes(c);}
            for(unsigned j=0;j<3;j++)string_index(c,count);
            c.skip(8);
            for(float& f:n.rect){f=c.take<float>();if(!isfinite(f))c.valid=false;}
            for(float& f:n.matrix){f=c.take<float>();if(!isfinite(f))c.valid=false;}
            n.count=c.take<uint32_t>();if(n.count>128)return fail("child capacity");
            for(unsigned j=0;j<n.count;j++){n.children[j]=c.take<int32_t>();if(n.children[j]<0)c.valid=false;}
            c.skip(n.count*4);
            uint32_t actions=c.take<uint32_t>();if(actions>256)return fail("custom action capacity");
            c.skip(actions*4);++used;
        }
        if(!c.valid||c.offset!=c.size)return fail("serialized node ABI");
        // Only changed parent edges are touched; geometry lookup follows the
        // ancestors of folder owners, never a per-frame traversal of the tree.
        for(unsigned i=0;i<used;i++)if(Node* old=find(pending_[i].id))
            for(unsigned j=0;j<old->count;j++)if(Node* child=find(old->children[j]))
                if(child->parent==old->id)child->parent=-1;
        for(unsigned i=0;i<used;i++){
            Node* node=find(pending_[i].id,true);if(!node)return fail("node cache capacity");
            int32_t parent=node->parent;*node=pending_[i];node->parent=parent;
            scroll_[size_t(node-nodes_)]=pending_scroll_[i];
        }
        for(unsigned i=0;i<used;i++)for(unsigned j=0;j<pending_[i].count;j++){
            Node* child=find(pending_[i].children[j],true);if(!child)return fail("node cache capacity");
            child->parent=pending_[i].id;
        }
        unsigned alive=0;
        for(unsigned i=0;i<folder_count_;i++)if(Node* node=find(folder_ids_[i])){
            Owner value{};if(node->role==Folder&&owner(*node,value))folder_ids_[alive++]=node->id;
        }
        folder_count_=alive;
        alive=0;
        for(unsigned i=0;i<menu_count_;i++)if(Node* node=find(menu_ids_[i])){
            Owner value{};if(node->role==ShortcutMenu&&owner(*node,value))menu_ids_[alive++]=node->id;
        }
        menu_count_=alive;
        for(unsigned i=0;i<used;i++)if(pending_[i].role==ShortcutMenu){
            Node* node=find(pending_[i].id);Owner value{};if(!owner(*node,value))continue;
            bool known=false;for(unsigned j=0;j<menu_count_;j++)if(menu_ids_[j]==node->id)known=true;
            if(!known){if(menu_count_==32)return fail("shortcut menu owner capacity");menu_ids_[menu_count_++]=node->id;}
        }
        for(unsigned i=0;i<used;i++)if(pending_[i].role==Folder){
            Node* node=find(pending_[i].id);Owner value{};if(!owner(*node,value))continue;
            bool known=false;for(unsigned j=0;j<folder_count_;j++)if(folder_ids_[j]==node->id)known=true;
            if(!known){if(folder_count_==128)return fail("folder owner capacity");folder_ids_[folder_count_++]=node->id;}
        }
        Node* root=find(0);if(!root||!root->valid)return fail("root temporarily absent");
        Snapshot next{};next.viewport[0]=root->rect[2]-root->rect[0];next.viewport[1]=root->rect[3]-root->rect[1];
        if(next.viewport[0]<100||next.viewport[1]<100||next.viewport[0]>20000||next.viewport[1]>20000)return fail("viewport contract");
        // Overlay semantics can temporarily exclude the main Hotseat. Publish
        // independently before the legacy main-page ownership gate below.
        if(interaction){
            InteractionSnapshot value{};value.epoch=++interaction_epoch_;
            memcpy(value.viewport,next.viewport,sizeof(value.viewport));
            for(unsigned i=0;i<menu_count_;i++){
                Node* node=find(menu_ids_[i]);if(node&&owner(*node,value.menus[value.menu_count]))++value.menu_count;
            }
            for(unsigned i=0;i<folder_count_;i++){
                Node* node=find(folder_ids_[i]);if(node&&owner(*node,value.folders[value.folder_count]))++value.folder_count;
            }
            *interaction=value;
        }
        if(interaction_only)return interaction!=nullptr;
        for(unsigned i=0;i<1024;i++)if(nodes_[i].used&&nodes_[i].role==Hotseat){
            Owner value{};if(!owner(nodes_[i],value))continue;
            if(next.has_hotseat)return fail("ambiguous hotseat ownership");
            next.hotseat=value;next.has_hotseat=true;
        }
        if(!next.has_hotseat)return fail("launcher hotseat ownership absent");
        for(unsigned i=0;i<folder_count_;i++){
            Node* node=find(folder_ids_[i]);if(node&&owner(*node,next.folders[next.count]))++next.count;
        }
        next.epoch=++epoch_;out=next;return true;
    }
};
} // namespace home_semantics
