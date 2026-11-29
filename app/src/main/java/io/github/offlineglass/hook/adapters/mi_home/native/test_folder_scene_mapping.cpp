#include "payload/folder_filter_space.h"
#include "payload/folder_source_policy.h"
#include "payload/widget_runtime_mapping.h"
#include <stdio.h>
#include <stdlib.h>
static void near(float a,float b){if(fabsf(a-b)>.005f){fprintf(stderr,"actual %.6f expected %.6f\n",a,b);exit(1);}}
static void matrix(float*m,float sx,float sy,float tx,float ty){for(unsigned i=0;i<16;i++)m[i]=i%5==0?1:0;m[0]=sx;m[5]=sy;m[12]=tx;m[13]=ty;}
int main(){
 // Actual static-folder parent inset. EffectTransform is relative to the
 // glass layer, while Canvas is relative to its parent container. The inset
 // must be composed into Canvas ONCE, not also added to the input mask.
 {float local[]={16.181818f,7.089444f,60,60},c[16],e[16],s[16];matrix(c,2.75f,2.75f,32,1687);matrix(e,2.75f,2.75f,0,0);matrix(s,1,1,-76.5f,-1706.49597f);home_folder_filter_space::Mapping out{};
  if(!home_folder_filter_space::resolve(local,c,e,s,out))return 6;near(out.lens[0],165);near(out.lens[1],165);near(out.offset[0],-76.5f);near(out.offset[1],-1706.49597f);near(out.desktop[2],0);near(out.desktop[3],0);
  c[10]=.95f;c[14]=5;e[10]=1.05f;if(!home_folder_filter_space::resolve(local,c,e,s,out))return 7;near(out.offset[0],-76.5f);near(out.desktop[3],0);}
 if(!home_folder_source::full_scene(false,false,false)||!home_folder_source::full_scene(false,false,true)||home_folder_source::full_scene(true,false,true)||home_folder_source::full_scene(false,true,true))return 2;
 // Seven native layout families:1x1,1x2,2x1,2x2 Grid4/Grid9,4x2 Grid10/Grid18.
 // Measured/representative local geometry only; runtime has no size/type table.
 float sizes[][2]={{60,60},{60,153},{153,60},{153,153},{153,153},{315,153},{315,153}};
 unsigned cases=0;
 for(auto&size:sizes)for(int frame=0;frame<=100;frame++)for(bool clipped:{false,true})for(bool inset:{false,true}){
  float p=frame/100.f,sx=.25f+2.5f*p,sy=.5f+2.25f*p;
  float local[]={inset?16.181818f:0.f,inset?7.089444f:0.f,size[0],size[1]},c[16],e[16],s[16];
  float x=clipped?-124.5f:70.f,y=426.496f;matrix(c,sx,sy,x-sx*local[0],y-sy*local[1]);matrix(e,sx,sy,0,0);matrix(s,1,1,-fmaxf(x,0.f),-y);if(frame&1){c[10]=.95f;c[14]=5;}
  home_folder_filter_space::Mapping out{};if(!home_folder_filter_space::resolve(local,c,e,s,out))return 3;
  near(out.axis[0],sx);near(out.axis[1],sy);near(out.lens[0],size[0]*sx);near(out.lens[1],size[1]*sy);
  near(out.offset[0],-x);near(out.offset[1],-y);near(out.desktop[0],1);near(out.desktop[1],1);near(out.desktop[2],0);near(out.desktop[3],0);
  for(unsigned iy=0;iy<3;iy++)for(unsigned ix=0;ix<3;ix++){
   float px=x+size[0]*sx*ix*.5f,py=y+size[1]*sy*iy*.5f;
   near(px+out.offset[0],size[0]*sx*ix*.5f);near(py+out.offset[1],size[1]*sy*iy*.5f);
   near(px*out.desktop[0]+out.desktop[2],px);near(py*out.desktop[1]+out.desktop[3],py);
  }
  if(frame==100){float f[]={x+size[0]*sx*.5f,y+size[1]*sy*.5f,size[0]*sx,size[1]*sy},a[]={1,1,0,0};home_widget_runtime::Mapping old{};if(!home_widget_runtime::resolve(f,s,a,old))return 4;for(unsigned i=0;i<2;i++){near(out.offset[i],old.offset[i]);near(out.lens[i],old.lens[i]);}}
  ++cases;
 }
 float bad[16],local[]={0,0,60,60};matrix(bad,1,1,0,0);bad[4]=.2f;home_folder_filter_space::Mapping m{};if(home_folder_filter_space::resolve(local,bad,bad,bad,m))return 5;
 printf("PASS %u folder frames: full scene lifecycle, independent XY close, nine points, viewport and terminal handoff\n",cases);
}
