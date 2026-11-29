#include "payload/menu_continuous_policy.h"
#include "payload/menu_snapshot_contour.h"
#include <assert.h>
#include <stdio.h>
using home_native_menu::Frame;using home_menu_curve::Clip;
int main(){
 home_menu_curve::Frames history;
 // Varied real menu dimensions, including tiny opening frames. Radius follows
 // the original animation; terminal radius stays 24, never a new larger value.
 for(double density:{1.,2.75,3.5,4.})for(double width:{30.,80.,200.,280.})for(double height:{6.,24.,286.,420.}){
  double radius=width==200?24:4;Frame f{119.398589,476.167903,width,height,1,radius,1,width,height};
  double normalized=fmin(radius,fmin(width,height)*.5);
  Clip c{f.left*density,f.top*density,width*density,height*density,density,normalized,normalized};
  assert(home_menu_curve::matches(f,c));history.publish(f);assert(history.contains(c));
  Clip other=c;other.left+=2;assert(!home_menu_curve::matches(f,other));
  other=c;other.radius_x+=1;assert(!home_menu_curve::matches(f,other));
  other=c;other.height+=1;assert(!home_menu_curve::matches(f,other));
  other=c;other.scale=NAN;assert(!home_menu_curve::matches(f,other));
  float physical[4];for(auto&r:physical)r=float(normalized*density);
  for(float snapshot:{.5f,1.f,2.f,4.f}){home_menu_contour::Mapping m{};assert(home_menu_contour::snapshot(density,physical,snapshot,m));for(unsigned i=0;i<4;++i)assert(fabs(m.radii[i]*snapshot-physical[i])<.0001);}
 }
 // A bounded UI/raster handoff keeps in-flight frames and evicts old ones.
 history={};Frame old{0,0,200,286,1,24,1,200,286};history.publish(old);
 assert(history.contains({0,0,550,786.5,2.75,24,24}));
 for(unsigned i=0;i<64;++i){Frame f=old;f.left=100+i;history.publish(f);}
 assert(history.count==64&&!history.contains({0,0,550,786.5,2.75,24,24}));
 assert(history.contains({163*2.75,0,550,786.5,2.75,24,24}));
 old.width=0;assert(!home_menu_curve::matches(old,{0,0,550,786.5,2.75,24,24}));
 puts("PASS menu-only measured frame matching, unchanged radii, animation normalization, snapshot scaling and bounded rebinding");
}
