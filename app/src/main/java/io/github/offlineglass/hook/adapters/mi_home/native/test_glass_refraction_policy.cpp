#include "payload/glass_refraction_policy.h"
#include <cassert>
#include <cmath>
#include <initializer_list>
int main(){
 for(float density:{1.f,2.75f,3.2f,4.f})for(float snapshot_scale:{.5f,1.f,2.f}){
  float original=-20*density/snapshot_scale;
  for(unsigned percent:{0u,50u,100u,200u,300u,500u}){
   // Folder, Dock, native menu reveal and final menu use the same physical
   // displacement even when their backdrop snapshots have different scales.
   auto actual=home_glass_refraction::amount(original,false,percent);
   assert(std::abs(actual-original*percent/100)<.0001f);
   assert(home_glass_refraction::amount(original,true,percent)==original);
  }
 }
 assert(home_glass_refraction::amount(-20,false,10000)==-100);
}
