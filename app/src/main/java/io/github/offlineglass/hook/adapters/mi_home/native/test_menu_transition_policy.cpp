#include <stdio.h>
#include <stdlib.h>
#include <initializer_list>
#include "payload/menu_transition_policy.h"
#include "payload/folder_source_policy.h"
using namespace home_menu_transition;
static void require(bool value,const char*s){if(!value){fprintf(stderr,"FAIL %s\n",s);exit(1);}}
int main(){
 for(double width:{180.,300.,480.})for(double height:{80.,260.,600.})for(bool top:{false,true}){
  Rect target{120,220,120+width,220+height},anchor{180,180,244,244};Frame last{};
  for(int i=0;i<=100;i++){Frame f{};require(frame(target,anchor,i/100.,height/width,top,24,f),"all menu sizes supported");require(f.scale>=.92&&f.scale<=1&&f.alpha>=0&&f.alpha<=1,"bounded optics/progress");require(fabs(f.width/width-f.height/height)<1e-12,"rigid content scale, no collapsing text crop");require(fabs(f.radius/f.scale-fmin(24.,fmin(width,height)/2))<1e-12,"outer radius matches scaled terminal radius");if(i)require(f.width>=last.width&&f.alpha>=last.alpha,"monotone reveal");last=f;}
  require(last.left==target.left&&last.top==target.top&&last.width==width&&last.height==height&&last.scale==1&&last.alpha==1,"terminal exactness, no geometry/material handoff jump");
 }
 Frame a{},b{};require(frame({0,0,300,200},{20,20,80,80},-1,2./3,true,24,a)&&a.alpha==0,"negative spring progress clamps");require(frame({0,0,300,200},{20,20,80,80},2,2./3,true,24,b)&&b.alpha==1,"spring overshoot ends exactly");require(!frame({0,0,0,200},{20,20,80,80},.5,1,true,24,b),"bad target rejected");require(!frame({0,0,300,200},{20,20,80,80},.5,1,true,24,b),"height/width field contract checked");
 Slots slots;require(slots.find(1,true)!=slots.find(2,true),"thread states isolated");for(unsigned i=3;i<=8;i++)require(slots.find(i,true),"bounded slots");require(!slots.find(9,true),"overflow rejects");
 using home_folder_source::full_scene;require(full_scene(false,false,false),"static folder full desktop");require(full_scene(false,false,true),"drag folder full desktop");require(!full_scene(true,false,true)&&!full_scene(false,true,true),"Dock/search source isolation");require(full_scene(false,false,false),"release retains full desktop");
 puts("PASS menu complete-frame transition and consistent folder source lifecycle");return 0;
}
