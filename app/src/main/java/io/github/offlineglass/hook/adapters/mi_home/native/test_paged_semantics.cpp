#define main original_semantic_test_main
#include "test_semantic_contract.cpp"
#undef main
static void scroll_node(Bytes& b,float position,uint32_t actions=12,bool duplicate=false,float base=0){
 size_t offset=b.size();node(b,3,-1,0,0,1080,2100,{10,20});
 memcpy(b.data()+offset+12,&actions,4);
 float values[]={position,1080,0};memcpy(b.data()+offset+44,values,12);
 node(b,10,-1,base,0,1080,2100,{30});node(b,20,-1,base+(duplicate?0:1080),0,1080,2100,{40});
}
int main(){
 string_lengths();static Model model;Snapshot out{};Bytes b;
 node(b,0,-1,0,0,1080,2400,{2,3});node(b,2,0,0,2082,1080,256);
 scroll_node(b,1080);node(b,30,1,32,151,508,512);node(b,40,1,32,151,508,512);
 require(update(model,b,out)&&out.count==2,"two native page owners");
 require(out.folders[0].bounds[0]==-1048&&out.folders[1].bounds[0]==32,"native scroll offset maps page-local rendering");
 Bytes motion;scroll_node(motion,540);
 require(update(model,motion,out)&&out.folders[1].bounds[0]==572,"fractional native scroll with unchanged child owners");
 Bytes native_fresh;scroll_node(native_fresh,1080,12,false,-1080);
 require(update(model,native_fresh,out)&&out.folders[1].bounds[0]==32,"fresh native snapshot already includes scroll; never subtract twice");
 Bytes native_motion;scroll_node(native_motion,540,12,false,-540);
 require(update(model,native_motion,out)&&out.folders[1].bounds[0]==572,"fresh fractional native transform remains intact");
 Bytes vertical;scroll_node(vertical,1080,48);
 require(update(model,vertical,out)&&out.folders[1].bounds[0]==1112,"other scrolling axes stay unchanged");
 Bytes ambiguous;scroll_node(ambiguous,1080,12,true);
 require(update(model,ambiguous,out)&&out.folders[0].bounds[0]==32,"duplicate page transforms cannot invent a scroll correction");
 Bytes rebind;scroll_node(rebind,1080);
 require(update(model,rebind,out)&&out.folders[1].bounds[0]==32,"page reconstruction rebinds scroll contract");
 std::puts("PASS: page offset, fractional swipe, axis isolation, ambiguous pages and reconstruction");
}
