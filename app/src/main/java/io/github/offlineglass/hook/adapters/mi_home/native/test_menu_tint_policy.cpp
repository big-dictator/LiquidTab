#include "payload/menu_tint_policy.h"
#include <assert.h>
#include <math.h>
#include <initializer_list>
int main(){
 using namespace home_menu_tint;
 for(unsigned i=0;i<=100;++i)for(unsigned night:{0u,128u}){
  unsigned packed=i|night;assert(valid(packed));float u=uniform(true,packed);
  assert(fabsf((night?-u-1:u-2)-float(i)/100)<1e-6);
  assert(uniform(false,packed)==.08f);
  assert(with_platform_night(packed,PlatformNight::Unknown)==packed);
  assert(with_platform_night(packed,PlatformNight::Light)==i);
  assert(with_platform_night(packed,PlatformNight::Dark)==(i|128u));
 }
 assert(uniform(true,0)==2);assert(uniform(true,100)==3);
 assert(uniform(true,128)==-1);assert(uniform(true,228)==-2);
 for(unsigned i=0;i<512;i++)assert(valid(i)==(i<=100||(i>=128&&i<=228)));
}
