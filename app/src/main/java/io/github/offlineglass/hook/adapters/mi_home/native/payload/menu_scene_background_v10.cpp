#include <dlfcn.h>
#include <link.h>
#include <sys/mman.h>
#include <unistd.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <math.h>
#include "scene_menu_background.generated.h"
#include "owned_relay_pool.h"
#include "scene_transition.generated.h"
extern "C" {
__attribute__((visibility("hidden"))) uint64_t menu_dim_config=0,menu_dim_valid=1;
__attribute__((visibility("hidden"))) uint64_t menu_scene_default=0,menu_scene_actual=0,menu_scene_config=0,menu_scene_valid=0,menu_scene_samples=0;
__attribute__((visibility("hidden"))) void *menu_scene_params_resume,*menu_scene_observe_resume;
__attribute__((visibility("hidden"))) uint64_t menu_scene_trace[256][2]{},menu_scene_trace_count=0;
__attribute__((visibility("hidden"))) uint64_t menu_dim_trace[256][2]{},menu_dim_trace_count=0,menu_alpha_trace[256][2]{},menu_alpha_trace_count=0,menu_scale_trace[256][2]{},menu_scale_trace_count=0;
__attribute__((visibility("hidden"))) void *menu_dim_observe_resume,*menu_alpha_observe_resume,*menu_scale_observe_resume;
void menu_dim_observe_hook();void menu_alpha_observe_hook();void menu_scale_observe_hook();
void menu_backdrop_wrap_first_hook();void menu_backdrop_wrap_second_hook();
__attribute__((visibility("hidden"))) void *menu_backdrop_wrap_first_resume,*menu_backdrop_wrap_second_resume;
__attribute__((visibility("hidden"))) uint64_t menu_backdrop_wraps=0,menu_backdrop_wrap_checks=0,menu_backdrop_wrap_rejections=0;
void menu_backdrop_color_first_hook();void menu_backdrop_color_second_hook();
__attribute__((visibility("hidden"))) void *menu_backdrop_color_first_resume,*menu_backdrop_color_second_resume;
void menu_visibility_first_hook();void menu_visibility_second_hook();
__attribute__((visibility("hidden"))) void *menu_visibility_first_resume,*menu_visibility_second_resume;
__attribute__((visibility("hidden"))) uint64_t menu_visibility_calls=0,menu_visibility_forced=0,menu_visibility_owned=0;
void menu_backdrop_visible_hook();
__attribute__((visibility("hidden"))) void *menu_backdrop_visible_resume;
void menu_scene_dim_hook();void menu_scene_scale_hook();
__attribute__((visibility("hidden"))) void *menu_scene_dim_resume,*menu_scene_scale_resume;
void menu_scene_params_hook();void menu_scene_observe_hook();
}
static uintptr_t dart;static unsigned matches;static bool ready,enabled;
static int modules(dl_phdr_info*i,size_t,void*){if(i->dlpi_name&&strstr(i->dlpi_name,"/libapp.so")){dart=i->dlpi_addr;++matches;}return 0;}
struct Patch{uintptr_t offset;void*hook;void**resume;uint32_t saved;unsigned char*relay;bool borrowed;unsigned char previous[64];};
static Patch patches[]={{kBackdropWrapFirst,(void*)menu_backdrop_wrap_first_hook,&menu_backdrop_wrap_first_resume},{kBackdropWrapSecond,(void*)menu_backdrop_wrap_second_hook,&menu_backdrop_wrap_second_resume},{kBackdropDimColorFirst,(void*)menu_backdrop_color_first_hook,&menu_backdrop_color_first_resume},{kBackdropDimColorSecond,(void*)menu_backdrop_color_second_hook,&menu_backdrop_color_second_resume},{kDimObserve,(void*)menu_dim_observe_hook,&menu_dim_observe_resume},{kLayerAlphaObserve,(void*)menu_alpha_observe_hook,&menu_alpha_observe_resume},{kLayerScaleObserve,(void*)menu_scale_observe_hook,&menu_scale_observe_resume},{kShortcutSceneDim,(void*)menu_scene_dim_hook,&menu_scene_dim_resume},{kShortcutSceneScale,(void*)menu_scene_scale_hook,&menu_scene_scale_resume},{kShortcutSceneRadius,(void*)menu_scene_params_hook,&menu_scene_params_resume},{kSceneRadiusObserve,(void*)menu_scene_observe_hook,&menu_scene_observe_resume}};
static void jump(unsigned char*p,void*t){const uint32_t words[]={0x58000051,0xd61f0220};memcpy(p,words,8);memcpy(p+8,&t,8);}
__attribute__((constructor)) static void prepare(){
 char name[128]{};FILE*f=fopen("/proc/self/cmdline","r");if(!f)return;fread(name,1,127,f);fclose(f);if(strcmp(name,"com.miui.home"))return;
 dl_iterate_phdr(modules,nullptr);if(matches!=1)return;
 if(memcmp((void*)(dart+kShortcutSceneRadius),kShortcutSceneRadiusBytes,24)||memcmp((void*)(dart+kSceneRadiusObserve),kSceneRadiusObserveBytes,24))return;
 if(memcmp((void*)(dart+kShortcutSceneDim),kShortcutSceneDimBytes,24)||memcmp((void*)(dart+kShortcutSceneScale),kShortcutSceneScaleBytes,24))return;
 if(memcmp((void*)(dart+kDimObserve),kDimObserveBytes,24)||memcmp((void*)(dart+kLayerAlphaObserve),kLayerAlphaObserveBytes,24)||memcmp((void*)(dart+kLayerScaleObserve),kLayerScaleObserveBytes,24))return;
 if(memcmp((void*)(dart+kBackdropDimColorFirst),kBackdropDimColorFirstBytes,24)||memcmp((void*)(dart+kBackdropDimColorSecond),kBackdropDimColorSecondBytes,24))return;
 if(memcmp((void*)(dart+kBackdropWrapFirst),kBackdropWrapFirstBytes,24)||memcmp((void*)(dart+kBackdropWrapSecond),kBackdropWrapSecondBytes,24))return;
 if(memcmp((void*)(dart+kBackdropVisibleFirst),kBackdropVisibleFirstBytes,24)||memcmp((void*)(dart+kBackdropVisibleSecond),kBackdropVisibleSecondBytes,24))return;
 if(memcmp((void*)(dart+kLauncherBackdropVisible),kLauncherBackdropVisibleBytes,24))return;
 for(auto&p:patches){memcpy(&p.saved,(void*)(dart+p.offset),4);p.relay=home_relay::claim(dart+p.offset,dart,&p.offset,1,"/liquidtab-home-probe/libliquidtab_home_menu_scene_background_");if(p.relay){p.borrowed=true;memcpy(p.previous,p.relay,64);}}ready=true;
}
extern "C" __attribute__((visibility("default"))) uintptr_t mi_home_bridge_target(){return ready?dart+kShortcutSceneRadius:0;}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_status(){return (__atomic_load_n(&menu_scene_samples,__ATOMIC_RELAXED)<<8)|(ready?1:0)|(enabled?2:0);}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_metrics(){
 uint64_t a=__atomic_load_n(&menu_scene_default,__ATOMIC_ACQUIRE),b=__atomic_load_n(&menu_scene_actual,__ATOMIC_ACQUIRE);double original,actual;memcpy(&original,&a,8);memcpy(&actual,&b,8);
 return (uint64_t(original*100+.5)<<32)|uint64_t(actual*100+.5);
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_set_menu_blur(uint64_t centi){if(centi>10000)return 0;double dp=double(centi)/100;uint64_t bits;memcpy(&bits,&dp,8);__atomic_store_n(&menu_scene_config,bits,__ATOMIC_RELEASE);__atomic_store_n(&menu_scene_valid,1,__ATOMIC_RELEASE);return 1;}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_set_enabled(int on){
 if(!ready)return 0;if(!on)enabled=false;size_t page=getpagesize();
 for(auto&p:patches){auto*t=(unsigned char*)(dart+p.offset);uintptr_t low=(uintptr_t)t&~(page-1);
  if(on&&!p.relay){for(uintptr_t delta=page;delta<0x7f00000&&!p.relay;delta+=page)for(int side=0;side<2;side++){
   void*m=mmap((void*)(side?low-delta:low+delta),page,3,MAP_PRIVATE|MAP_ANONYMOUS|MAP_FIXED_NOREPLACE,-1,0);if(m!=MAP_FAILED){p.relay=(unsigned char*)m;break;}}
   if(!p.relay)return 0;jump(p.relay,p.hook);uint32_t replay=p.offset==kLauncherBackdropVisible?0xd503201f:p.saved;memcpy(p.relay+32,&replay,4);jump(p.relay+36,t+4);__builtin___clear_cache((char*)p.relay,(char*)p.relay+64);if(mprotect(p.relay,page,5))return 0;*p.resume=p.relay+32;}
  if(p.borrowed){if(mprotect(p.relay,page,7))return 0;if(on){jump(p.relay,p.hook);uint32_t replay=p.offset==kLauncherBackdropVisible?0xd503201f:p.saved;memcpy(p.relay+32,&replay,4);jump(p.relay+36,t+4);*p.resume=p.relay+32;}else memcpy(p.relay,p.previous,64);__builtin___clear_cache((char*)p.relay,(char*)p.relay+64);if(mprotect(p.relay,page,5))return 0;}
  if(mprotect((void*)low,page,7))return 0;uint32_t word=on?0x14000000|(((p.relay-t)>>2)&0x3ffffff):p.saved;__atomic_store_n((uint32_t*)t,word,__ATOMIC_RELEASE);__builtin___clear_cache((char*)t,(char*)t+4);if(mprotect((void*)low,page,5))return 0;
 }enabled=on!=0;return mi_home_bridge_status();
}

extern "C" __attribute__((visibility("default"))) uint64_t mi_home_set_menu_dim(uint64_t percent){if(!ready||percent>100)return 0;double amount=double(percent)/100;uint64_t bits;memcpy(&bits,&amount,8);__atomic_store_n(&menu_dim_config,bits,__ATOMIC_RELEASE);__atomic_store_n(&menu_dim_valid,1,__ATOMIC_RELEASE);return 1;}

struct BackdropColorTrace{uint64_t calls,matched;double native_alpha,animated_dim;uint64_t mode,expected_mode;};
static volatile BackdropColorTrace backdrop_color_trace;
template<class T>static T read_at(uintptr_t p,long off){T v;memcpy(&v,(void*)(p+off),sizeof(v));return v;}
extern "C" __attribute__((visibility("hidden"))) void mi_home_backdrop_color(uintptr_t color,uintptr_t frame,uintptr_t heap,uintptr_t nil,uintptr_t pool){
 ++backdrop_color_trace.calls;__atomic_store_n(&menu_visibility_owned,0,__ATOMIC_RELEASE);
 uintptr_t ctx=read_at<uintptr_t>(frame,kBackdropColorcontextSpill);
 auto ref=[&](uintptr_t o,long f){return (heap<<32)|read_at<uint32_t>(o,f);};
 uintptr_t controller=ref(ctx,kBackdropColorcontrollerField);if(controller==nil||!(controller&1))return;
 auto mode=ref(controller,kBackdropColormodeField);auto expected=read_at<uintptr_t>(pool,kBackdropColormodePool);
 backdrop_color_trace.mode=mode;backdrop_color_trace.expected_mode=expected;if(mode!=expected)return;__atomic_store_n(&menu_visibility_owned,1,__ATOMIC_RELEASE);
 if(!(color&1)||(read_at<uint64_t>(color,-1)>>12&0xfffff)!=kBackdropColorcolorCid)return;
 double dim=read_at<double>(frame,kBackdropColordimSpill);if(!isfinite(dim)||dim<0||dim>1)return;
 backdrop_color_trace.native_alpha=read_at<double>(color,7);backdrop_color_trace.animated_dim=dim;
 // Observe the native shortcut animation. Its original Color is untouched;
 // an independent pointer-transparent native widget owns dimming at the return join.
 ++backdrop_color_trace.matched;
}

extern "C" __attribute__((visibility("hidden"))) uint64_t mi_home_backdrop_can_wrap(uintptr_t widget,uintptr_t frame,uintptr_t heap,uintptr_t nil,uintptr_t pool){
 ++menu_backdrop_wrap_checks;if(!__atomic_load_n(&menu_visibility_owned,__ATOMIC_ACQUIRE))return 0;
 double dim=read_at<double>(frame,kBackdropColordimSpill);
 if(!isfinite(dim)||dim<0||dim>1||!(widget&1)||(read_at<uint64_t>(widget,-1)>>12&0xfffff)!=kBackdropColorvisibilityCid){++menu_backdrop_wrap_rejections;return 0;}
 auto expand=read_at<uintptr_t>(pool,kBackdropColorexpandPool);
 for(long off=7;off<=31;off+=8)if(read_at<double>(expand,off)!=INFINITY){++menu_backdrop_wrap_rejections;return 0;}
 return 1;
}
