#include <stdio.h>
#include <stdlib.h>
#include "payload/native_menu_frame.h"
#include "payload/role_cache_policy.h"
using namespace home_native_menu;
static void require(bool value,const char*why){if(!value){fprintf(stderr,"FAIL %s\n",why);exit(1);}}
int main(){
 // Native reveal first stretches from a small square, then into a rectangle;
 // applying a terminal H/W constraint here would silently lose that motion.
 for(double target_height:{104.,198.,286.})for(double t:{0.,.1,.35,.65,1.,1.02}){
  double width=24+176*t,height=width*(1+(target_height/200-1)*t);
  Frame f{27,420-height,width,height,width/200,4+20*t,.8,200,target_height};
  require(valid(f),"native stretch and spring overshoot preserved");
 }
 Frame zero{0,0,0,0,0,4,0,200,104};require(valid(zero),"initial invisible frame is legitimate");
 uintptr_t flag=0;require(foreground(true,0x10001,0x10021,flag)&&flag==0x10031,"liquid owns foreground stage");require(foreground(false,0x10001,0x10021,flag)&&flag==0x10021,"native mode preserves foreground animation");require(foreground(true,0x10001,0x10031,flag)&&flag==0x10031,"native disabled flag remains disabled");require(!foreground(true,0x10001,0x123456,flag)&&flag==0x123456,"unknown predicate rejected without modification");
 auto bad=zero;bad.height=NAN;require(!valid(bad),"nonfinite geometry rejected");bad=zero;bad.width=-1;require(!valid(bad),"negative bounds rejected");bad=zero;bad.target_width=0;require(!valid(bad),"missing measured constraints rejected");
 Slots slots;auto*a=slots.find(1,true);a->pending=true;require(slots.find(2,true)!=a&&!slots.find(2,false)->pending,"thread state isolated");for(unsigned i=3;i<=8;i++)require(slots.find(i,true),"bounded slots");require(!slots.find(9,true),"overflow rejected");
 unsigned roles[128],next=0;for(unsigned i=0;i<128;i++)roles[i]=i<8?(i==7?2:1):4;
 for(unsigned n=0;n<10000;n++){unsigned i=home_role_cache::victim(4,next,[&](unsigned k){return roles[k];});require(i>=8&&i<128,"repeated animation clones preserve all static bindings");}
 for(auto&r:roles)r=1;require(home_role_cache::victim(4,next,[&](unsigned k){return roles[k];})==128,"full static cache rejects menu admission");
 puts("PASS native stretch/overshoot/zero/bad frame/thread isolation");
}
