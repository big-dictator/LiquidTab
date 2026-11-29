#include <stdio.h>
#include <stdlib.h>
#include <initializer_list>
#include "payload/menu_snapshot_contour.h"
static void require(bool v,const char*s){if(!v){fprintf(stderr,"FAIL %s\n",s);exit(1);}}
int main(){
 for(float density:{1.5f,2.75f,4.f})for(float motion:{.15f,.4f,.86f,1.f,1.02f})for(float texture:{.48f,1.f,2.75f}){
  float local_radius=4+20*(motion-.15f)/.85f;
  float physical[]={local_radius*density,local_radius*density*.8f,local_radius*density*.6f,local_radius*density*.9f};home_menu_contour::Mapping out{};
  require(home_menu_contour::snapshot(density,physical,texture,out),"animated native contour maps");
  for(unsigned i=0;i<4;i++)require(fabsf(out.radii[i]*texture-physical[i])<.0001f,"shader boundary is exactly physical native boundary at all scales");
  require(fabsf(out.scale*texture-density)<.0001f,"native shape parameters converted once");
 }
 home_menu_contour::Mapping out{};float radii[]={1,2,3,4};require(!home_menu_contour::snapshot(1,radii,0,out),"invalid snapshot rejected");radii[1]=NAN;require(!home_menu_contour::snapshot(1,radii,1,out),"invalid shape rejected");puts("PASS one contour transform across motion, density, snapshot scale and asymmetric corners");
}
