#define main legacy_semantic_test_main
#include "test_semantic_contract.cpp"
#undef main
#include "interaction_state.h"
int main(){
    string_lengths();static Model original,overlay;Snapshot out{};
    require(update(original,graph(),out),"seed source graph");
    require(overlay.seed_legacy(&original,Model::legacy_prefix_bytes()),"owned legacy seed");
    static_assert(Model::legacy_prefix_bytes()==1245720,"owned provider ABI");
    StringView roles[]={strings[0],strings[1],strings[2],{"com.miui.home:id/shortcut_menu",0}};
    roles[3].size=strlen(roles[3].data);InteractionSnapshot state{};
    Bytes popup;node(popup,0,-1,0,0,1080,2400,{900});node(popup,900,3,70,600,550,280,{901});
    node(popup,901,1,0,-450,421,421);
    require(!overlay.update(popup.data(),popup.size(),roles,4,out,&state),"legacy excludes hidden Hotseat");
    require(state.epoch&&state.menu_count==1&&state.folder_count==1,"overlay independent of hidden main page");
    require(state.menus[0].bounds[0]==70&&state.menus[0].bounds[1]==600,"native menu transform");
    auto epoch=state.epoch;Bytes duplicate;node(duplicate,900,3,0,0,550,280);node(duplicate,900,3,0,0,550,280);
    require(!overlay.update(duplicate.data(),duplicate.size(),roles,4,out,&state)&&state.epoch==epoch,"bad packet cannot replace overlay binding");
    auto normal=graph(110);require(overlay.update(normal.data(),normal.size(),roles,4,out,&state),"main page rebind");
    require(state.menu_count==0&&out.count==7,"detached menu invalidated while all folder roles retained");
    std::puts("PASS: legacy seed, hidden Hotseat, native popup transform, malformed packet rejection, menu detach/rebind");
}
