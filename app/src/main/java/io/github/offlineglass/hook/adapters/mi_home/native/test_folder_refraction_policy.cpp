#include "payload/folder_refraction_policy.h"
#include <cassert>
#include <cmath>
#include <initializer_list>
int main(){
 for(float density:{1.f,2.75f,3.2f,4.f})for(float source_scale:{.5f,1.f,2.f}){
  float original=-20*density/source_scale;
  for(unsigned percent:{0u,50u,100u,200u,300u}){
   auto actual=home_folder_refraction::amount(original,false,false,false,percent);
   assert(std::abs(actual-original*percent/100)<.0001f);
   // The same setting must not touch persistent Dock/search or either menu.
   assert(home_folder_refraction::amount(original,true,false,false,percent)==original);
   assert(home_folder_refraction::amount(original,false,true,false,percent)==original);
   assert(home_folder_refraction::amount(original,false,false,true,percent)==original);
  }
 }
 assert(home_folder_refraction::amount(-20,false,false,false,10000)==-60);
}
