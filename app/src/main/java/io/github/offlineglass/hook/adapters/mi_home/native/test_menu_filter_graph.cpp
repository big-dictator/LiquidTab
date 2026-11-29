#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "payload/menu_backdrop.generated.h"
#include "payload/menu_filter_graph.generated.h"
static unsigned char objects[256][512];static unsigned cids[256],next_id=2;
template<class T>static T read(uintptr_t p,int off=0){T v{};memcpy(&v,objects[p>>12]+off,sizeof(v));return v;}
template<class T>static void put(uintptr_t p,int off,T v){memcpy(objects[p>>12]+off,&v,sizeof(v));}
struct FakeHeap{uintptr_t nil=1;bool object(uintptr_t p)const{return p!=nil&&(p&1)&&(p>>12)<256;}unsigned cid(uintptr_t p)const{return object(p)?cids[p>>12]:0;}uintptr_t ref(uintptr_t p,int off)const{return read<uint32_t>(p,off);}};
#include "payload/menu_filter_graph.h"
static void require(bool v,const char*s){if(!v){fprintf(stderr,"FAIL %s\n",s);exit(1);}}
static uintptr_t make(unsigned cid){unsigned i=next_id++;require(i<256,"bounded fixture");memset(objects[i],0,512);cids[i]=cid;return (i<<12)|1;}
static void ref(uintptr_t p,int off,uintptr_t v){put<uint32_t>(p,off,v);}
static uintptr_t graph(double alpha=0.3){
 auto name=make(93);put<uint32_t>(name,7,8);memcpy(objects[name>>12]+15,"sRGB",4);auto space=make(1001);ref(space,15,name);auto color=make(kMenuUiColorCid);for(int off=7;off<=31;off+=8)put<double>(color,off,alpha);ref(color,39,space);
 auto mode=make(1002);put<uint64_t>(mode,7,7);auto cf=make(kMenuColorCid);ref(cf,7,color);ref(cf,11,mode);ref(cf,15,1);put<uint64_t>(cf,19,1);
 auto blur=make(kMenuGaussianCid);for(unsigned off:kMenuGaussianDoubles)put<double>(blur,off,0.01);auto g=make(kComposeDartCid);ref(g,7,blur);ref(g,11,cf);return g;
}
int main(){FakeHeap h;auto a=graph();MenuGraphSignature s{},t{};require(menu_graph_build(a,h,s),"authorized graph fields");auto b=graph();require(a!=b,"moved addresses");require(menu_graph_build(b,h,t)&&menu_graph_equal(s,t),"moving GC changes no primitive signature");require(menu_graph_count==0,"unregistered graphs never own a role");register_menu_graph(a,h);register_menu_graph(b,h);require(menu_graph_count==1,"rebinding duplicate coalesced");require(menu_graph_owned(s),"menu graph owns inner background");register_menu_graph(b,h,false);require(!menu_graph_owned(s),"identical non-menu graph rejects ambiguous suppression");MenuGraphSignature u{};auto c=graph(0.8);require(menu_graph_build(c,h,u)&&!menu_graph_equal(s,u),"similar structure with different color rejected");auto unsupported=make(6000);MenuGraphSignature bad{};require(!menu_graph_build(unsupported,h,bad),"unknown class rejected");auto cycle=make(kComposeDartCid);ref(cycle,7,cycle);ref(cycle,11,cycle);bad={};require(!menu_graph_build(cycle,h,bad),"cycle bounded");for(int i=0;i<40;i++){auto node=h.ref(a,11),color=h.ref(node,7);put<double>(color,7,double(i));register_menu_graph(a,h);}require(menu_graph_count==32,"cache remains bounded");puts("PASS menu primitive graph: GC, scope, ambiguity, rebuild, cycle, cache");}
