#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <initializer_list>
#include "payload/menu_backdrop.generated.h"
#include "payload/menu_filter_graph.generated.h"
#include "payload/menu_animation.generated.h"
alignas(16) static unsigned char data[256][512];static unsigned types[256],next_id=2;
template<class T>static T read(uintptr_t p,int off=0){T v{};memcpy(&v,reinterpret_cast<void*>(p+off),sizeof(v));return v;}
template<class T>static void put(uintptr_t p,int off,T v){memcpy(reinterpret_cast<void*>(p+off),&v,sizeof(v));}
static uintptr_t object(unsigned i){return reinterpret_cast<uintptr_t>(data[i])+1;}
struct Heap{uintptr_t nil=1;bool object(uintptr_t p)const{return p>=::object(2)&&p<::object(256)&&((p-::object(0))%512)==0;}unsigned cid(uintptr_t p)const{return object(p)?types[(p-::object(0))/512]:0;}uintptr_t ref(uintptr_t p,int off)const{auto i=read<uint32_t>(p,off);return i==1?nil:i<256?::object(i):0;}};
#include "payload/menu_filter_graph.h"
#include "payload/menu_animation_graph.h"
#include "payload/menu_animation_policy.h"
static void require(bool v,const char*s){if(!v){fprintf(stderr,"FAIL %s\n",s);exit(1);}}
static uintptr_t make(unsigned cid){require(next_id<256,"fixture bound");unsigned i=next_id++;memset(data[i],0,512);types[i]=cid;return object(i);}
static void ref(uintptr_t p,int off,uintptr_t v){put<uint32_t>(p,off,v==1?1:(v-object(0))/512);}
static uintptr_t classic(double sigma,double width=200,bool rect=true){
 auto f=make(kMenuClassicCid);put<double>(f,7,sigma);put<double>(f,15,sigma);ref(f,59,1);ref(f,63,1);ref(f,111,1);
 if(rect){auto r=make(kMenuRectCid);put<double>(r,7,0);put<double>(r,15,0);put<double>(r,23,width);put<double>(r,31,100);ref(f,107,r);}else ref(f,107,1);
 return f;
}
int main(){Heap h;MenuGraphSignature a{},b{};
 MenuZeroRevealGate gate;require(gate.begin(true,0)&&gate.end()&&!gate.end(),"zero geometry selections restored exactly once");require(!gate.begin(false,0)&&!gate.end(),"native material unchanged");require(!gate.begin(true,24)&&!gate.end(),"nonzero sigma unchanged");require(gate.begin(true,0)&&!gate.begin(true,24)&&!gate.end(),"new entry replaces interrupted primitive state");
 MenuZeroRevealStates states;require(states.find(1,true)!=states.find(2,true),"concurrent isolates cannot share pending state");for(unsigned i=3;i<=8;i++)require(states.find(i,true),"bounded thread slots");require(!states.find(9,true)&&states.find(1,false),"capacity failure rejects without losing owner");
 auto first=classic(24,30),moved=classic(24,30);require(menu_animation_graph(first,h,a)&&menu_animation_graph(moved,h,b)&&menu_graph_equal(a,b),"GC address-independent reveal signature");require(!menu_animation_owned(a),"unknown filter has no ownership");register_menu_animation(first,h);register_menu_animation(moved,h);require(menu_animation_count==1&&menu_animation_owned(a),"coalesced rebuild");
 auto final=classic(24,200);b={};require(menu_animation_graph(final,h,b)&&!menu_graph_equal(a,b)&&!menu_animation_owned(b),"first and last animation rectangles cannot alias");register_menu_animation(first,h,false);require(!menu_animation_owned(a),"same style in a non-menu scope rejects ambiguity");
 auto bad=classic(24);ref(bad,107,make(6000));b={};require(!menu_animation_graph(bad,h,b),"unknown rectangle rejected");
 auto colors=make(90);put<int32_t>(colors,11,2);auto color=make(61);put<int64_t>(color,7,0xffaabbccLL);ref(colors,15,color);auto colored=classic(24);ref(colored,59,colors);a={};require(menu_animation_graph(colored,h,a),"packed ARGB boxed integer supported");auto moved_colors=make(90);put<int32_t>(moved_colors,11,2);auto moved_color=make(61);put<int64_t>(moved_color,7,0xffaabbccLL);ref(moved_colors,15,moved_color);ref(colored,59,moved_colors);b={};require(menu_animation_graph(colored,h,b)&&menu_graph_equal(a,b),"boxed ARGB survives moving GC");
 for(int i=0;i<60;i++)register_menu_animation(classic(24,200+i),h);require(menu_animation_count==32,"bounded animation/rebinding cache");
 puts("PASS menu reveal: zero/native gate, moving GC, geometry, scope ambiguity, rebind, cache");return 0;
}
