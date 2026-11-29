#include <dlfcn.h>
#include <link.h>
#include <sys/mman.h>
#include <unistd.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <math.h>
#include <vector>
#include "scene_menu_background.generated.h"
#include "owned_relay_pool.h"
#include <menu_background_policy.h>
#include "scene_transition.generated.h"
#ifdef LIQUIDTAB_LSP_INPROCESS
#include "menu_scene_sites.h"
static HomeMenuSceneSites menu_scene;
#endif
extern "C" {
__attribute__((visibility("hidden"))) uint64_t menu_backdrop_color_tag=kBackdropColorcolorTag,menu_backdrop_colored_tag=kBackdropColorcoloredTag,
 menu_backdrop_ignore_tag=kBackdropColorignoreTag,menu_backdrop_expand_tag=kBackdropColorexpandTag,
 menu_backdrop_color_space_pool=kBackdropColorcolorSpacePool,menu_backdrop_expand_pool=kBackdropColorexpandPool;
__attribute__((visibility("hidden"))) uint64_t menu_timing_count,menu_timing_events[64][2];
void menu_timing_recognizer_hook();
__attribute__((visibility("hidden"))) void* menu_timing_recognizer_resume;
void menu_timing_recognized_hook();
__attribute__((visibility("hidden"))) void* menu_timing_recognized_resume;
void menu_timing_overlay_hook();
__attribute__((visibility("hidden"))) void* menu_timing_overlay_resume;
void menu_timing_build_hook();
__attribute__((visibility("hidden"))) void* menu_timing_build_resume;
void menu_timing_release_hook();
__attribute__((visibility("hidden"))) void* menu_timing_release_resume;
void menu_timing_blur_hook();
__attribute__((visibility("hidden"))) void* menu_timing_blur_resume;
void menu_timing_query_start_hook();
__attribute__((visibility("hidden"))) void* menu_timing_query_start_resume;
void menu_timing_query_done_hook();
__attribute__((visibility("hidden"))) void* menu_timing_query_done_resume;
void menu_timing_prepare_done_hook();
__attribute__((visibility("hidden"))) void* menu_timing_prepare_done_resume;
void menu_timing_batch_done_hook();
__attribute__((visibility("hidden"))) void* menu_timing_batch_done_resume;
void menu_timing_overlay_wait_done_hook();
__attribute__((visibility("hidden"))) void* menu_timing_overlay_wait_done_resume;
__attribute__((visibility("hidden"))) uint64_t menu_dim_config=0,menu_dim_valid=1;
__attribute__((visibility("hidden"))) uint64_t menu_scene_default=0,menu_scene_actual=0,menu_scene_config=0,menu_scene_valid=0,menu_scene_samples=0;
__attribute__((visibility("hidden"))) void *menu_scene_params_resume,*menu_scene_observe_resume;
__attribute__((visibility("hidden"))) uint64_t menu_scene_trace[256][2]{},menu_scene_trace_count=0;
__attribute__((visibility("hidden"))) uint64_t menu_dim_trace[256][2]{},menu_dim_trace_count=0,menu_alpha_trace[256][2]{},menu_alpha_trace_count=0,menu_scale_trace[256][2]{},menu_scale_trace_count=0;
__attribute__((visibility("hidden"))) void *menu_dim_observe_resume,*menu_alpha_observe_resume,*menu_scale_observe_resume;
void menu_dim_observe_hook();void menu_alpha_observe_hook();void menu_scale_observe_hook();
void menu_backdrop_wrap_first_hook();void menu_backdrop_wrap_second_hook();
__attribute__((visibility("hidden"))) void *menu_backdrop_wrap_first_resume,*menu_backdrop_wrap_second_resume;
__attribute__((visibility("hidden"))) uint64_t menu_backdrop_wraps=0,menu_backdrop_wrap_checks=0,menu_backdrop_wrap_rejections=0,menu_backdrop_allocation_misses=0;
void menu_backdrop_color_first_hook();void menu_backdrop_color_second_hook();
__attribute__((visibility("hidden"))) void *menu_backdrop_color_first_resume,*menu_backdrop_color_second_resume;
void menu_visibility_first_hook();void menu_visibility_second_hook();
__attribute__((visibility("hidden"))) void *menu_visibility_first_resume,*menu_visibility_second_resume;
__attribute__((visibility("hidden"))) uint64_t menu_visibility_calls=0,menu_visibility_forced=0,menu_visibility_owned=0;
void menu_backdrop_visible_hook();
__attribute__((visibility("hidden"))) void *menu_backdrop_visible_resume;
void menu_animate_first_hook();
void menu_animate_second_hook();
void menu_animate_capability_hook();
__attribute__((visibility("hidden"))) void *menu_animate_first_resume,*menu_animate_second_resume,*menu_animate_capability_resume;
void menu_scene_dim_hook();
__attribute__((visibility("hidden"))) void *menu_scene_dim_resume;
void menu_scene_params_hook();void menu_scene_observe_hook();
}
static uintptr_t dart;static unsigned matches;static bool ready,enabled;
static int modules(dl_phdr_info*i,size_t,void*){if(i->dlpi_name&&strstr(i->dlpi_name,"/libapp.so")){dart=i->dlpi_addr;++matches;}return 0;}
struct Patch{uintptr_t offset;void*hook;void**resume;uint32_t saved;unsigned char*relay;bool borrowed;unsigned char previous[64];};
static Patch patches[]={{kShortcutAnimateCapability,(void*)menu_animate_capability_hook,&menu_animate_capability_resume},{kShortcutAnimateFirst,(void*)menu_animate_first_hook,&menu_animate_first_resume},{kShortcutAnimateSecond,(void*)menu_animate_second_hook,&menu_animate_second_resume},{kBackdropWrapFirst,(void*)menu_backdrop_wrap_first_hook,&menu_backdrop_wrap_first_resume},{kBackdropWrapSecond,(void*)menu_backdrop_wrap_second_hook,&menu_backdrop_wrap_second_resume},{kBackdropDimColorFirst,(void*)menu_backdrop_color_first_hook,&menu_backdrop_color_first_resume},{kBackdropDimColorSecond,(void*)menu_backdrop_color_second_hook,&menu_backdrop_color_second_resume},{kDimObserve,(void*)menu_dim_observe_hook,&menu_dim_observe_resume},{kLayerAlphaObserve,(void*)menu_alpha_observe_hook,&menu_alpha_observe_resume},{kLayerScaleObserve,(void*)menu_scale_observe_hook,&menu_scale_observe_resume},{kShortcutSceneDim,(void*)menu_scene_dim_hook,&menu_scene_dim_resume},{kShortcutSceneRadius,(void*)menu_scene_params_hook,&menu_scene_params_resume},{kSceneRadiusObserve,(void*)menu_scene_observe_hook,&menu_scene_observe_resume}};
static void jump(unsigned char*p,void*t){const uint32_t words[]={0x58000051,0xd61f0220};memcpy(p,words,8);memcpy(p+8,&t,8);}
static std::vector<Patch> timing_patches;
#ifndef LIQUIDTAB_LSP_INPROCESS
static void bind_menu_timing(){
 const Patch candidates[]={
 {0xd89304,(void*)menu_timing_recognizer_hook,&menu_timing_recognizer_resume},
 {0x1102874,(void*)menu_timing_recognized_hook,&menu_timing_recognized_resume},
 {0x1ae0f2c,(void*)menu_timing_overlay_hook,&menu_timing_overlay_resume},
 {0x1185a80,(void*)menu_timing_build_hook,&menu_timing_build_resume},
 {0x9fce28,(void*)menu_timing_release_hook,&menu_timing_release_resume},
 {0x19f6c74,(void*)menu_timing_blur_hook,&menu_timing_blur_resume},
 {0x1ae4970,(void*)menu_timing_query_start_hook,&menu_timing_query_start_resume},
 {0x1ae4984,(void*)menu_timing_query_done_hook,&menu_timing_query_done_resume},
 {0x1ae4ab4,(void*)menu_timing_prepare_done_hook,&menu_timing_prepare_done_resume},
 {0x1ae2d94,(void*)menu_timing_batch_done_hook,&menu_timing_batch_done_resume},
 {0x1ae1b04,(void*)menu_timing_overlay_wait_done_hook,&menu_timing_overlay_wait_done_resume},
 };
 const unsigned char expected[][24]={
 {0xfd,0x79,0xbf,0xa9,0xfd,0x03,0x0f,0xaa,0xef,0x61,0x00,0xd1,0xa1,0x83,0x1f,0xf8,0x36,0x70,0x02,0xb8,0x20,0xb0,0x42,0xb8},
 {0xfd,0x79,0xbf,0xa9,0xfd,0x03,0x0f,0xaa,0xef,0xc1,0x00,0xd1,0xe3,0x03,0x02,0xaa,0xa1,0x83,0x1f,0xf8,0xa2,0x03,0x1f,0xf8},
 {0xfd,0x79,0xbf,0xa9,0xfd,0x03,0x0f,0xaa,0xef,0x41,0x02,0xd1,0xb6,0x83,0x1f,0xf8,0xa1,0x83,0x1c,0xf8,0xa2,0x03,0x1c,0xf8},
 {0xfd,0x79,0xbf,0xa9,0xfd,0x03,0x0f,0xaa,0xef,0x61,0x01,0xd1,0xe0,0x03,0x01,0xaa,0xa1,0x83,0x1f,0xf8,0xe1,0x03,0x02,0xaa},
 {0xfd,0x79,0xbf,0xa9,0xfd,0x03,0x0f,0xaa,0xef,0x21,0x00,0xd1,0xe2,0x03,0x01,0xaa,0xa1,0x83,0x1f,0xf8,0x41,0x70,0x41,0xb8},
 {0xfd,0x79,0xbf,0xa9,0xfd,0x03,0x0f,0xaa,0xef,0x61,0x00,0xd1,0xb6,0x83,0x1f,0xf8,0xa1,0x03,0x1f,0xf8,0xf0,0x03,0x02,0xaa},
 {0x84,0x20,0x46,0xf9,0x78,0xc3,0xc1,0x97,0xe1,0x03,0x00,0xaa,0xa1,0x83,0x1e,0xf8,0xf0,0x31,0xfa,0x97,0x61,0xf7,0x41,0x91},
 {0x61,0xf7,0x41,0x91,0x21,0x24,0x46,0xf9,0xe2,0x03,0x16,0xaa,0xa0,0x83,0x1e,0xf8,0x79,0x71,0x05,0x94,0xa2,0x83,0x5e,0xf8},
 {0x61,0xf7,0x41,0x91,0x21,0x18,0x46,0xf9,0x02,0x00,0x80,0xd2,0xa0,0x83,0x1e,0xf8,0xe8,0x0c,0xb7,0x97,0xe1,0x03,0x00,0xaa},
 {0xa0,0x03,0x57,0xf8,0x02,0x30,0x45,0xb8,0x42,0x80,0x1c,0x8b,0xa2,0x03,0x15,0xf8,0x01,0xb0,0x42,0xb8,0x21,0x80,0x1c,0x8b},
 {0xa2,0x83,0x5e,0xf8,0x40,0xf0,0x40,0xb8,0x00,0x80,0x1c,0x8b,0x60,0x00,0x20,0x37,0xa0,0x03,0x5f,0xf8,0x1f,0x00,0x00,0x14},
 };
 for(unsigned i=0;i<sizeof(candidates)/sizeof(*candidates);++i){
  auto patch=candidates[i];
  if(memcmp(reinterpret_cast<void*>(dart+patch.offset),expected[i],24))return;
 }
 timing_patches.assign(candidates,candidates+sizeof(candidates)/sizeof(*candidates));
}
#endif
__attribute__((constructor)) static void prepare(){
 char name[128]{};FILE*f=fopen("/proc/self/cmdline","r");if(!f)return;fread(name,1,127,f);fclose(f);if(strcmp(name,"com.miui.home"))return;
 dl_iterate_phdr(modules,nullptr);if(matches!=1)return;
#ifdef LIQUIDTAB_LSP_INPROCESS
 auto runtime=dlopen(home_runtime_path("libliquidtab_home_runtime.so"),RTLD_NOW|RTLD_NOLOAD);
 auto resolve=runtime?reinterpret_cast<bool(*)(HomeMenuSceneSites*,size_t)>(dlsym(runtime,"mi_home_resolve_menu_scene")):nullptr;
 const bool resolved=resolve&&resolve(&menu_scene,sizeof(menu_scene));
 if(runtime)dlclose(runtime);
 if(!resolved)return;
 static_assert(sizeof(patches)/sizeof(*patches)==HomeMenuSceneSites::Count);
 for(unsigned index=0;index<HomeMenuSceneSites::Count;index++)patches[index].offset=menu_scene.sites[index];
 menu_backdrop_color_tag=menu_scene.color_tag;menu_backdrop_colored_tag=menu_scene.colored_tag;
 menu_backdrop_ignore_tag=menu_scene.ignore_tag;menu_backdrop_expand_tag=menu_scene.expand_tag;
 menu_backdrop_color_space_pool=menu_scene.color_space_pool;menu_backdrop_expand_pool=menu_scene.expand_pool;
#else
 if(memcmp((void*)(dart+kShortcutSceneRadius),kShortcutSceneRadiusBytes,24)||memcmp((void*)(dart+kSceneRadiusObserve),kSceneRadiusObserveBytes,24))return;
 if(memcmp((void*)(dart+kShortcutAnimateCapability),kShortcutAnimateCapabilityBytes,24))return;
 if(memcmp((void*)(dart+kShortcutAnimateFirst),kShortcutAnimateFirstBytes,24)||memcmp((void*)(dart+kShortcutAnimateSecond),kShortcutAnimateSecondBytes,24))return;
 if(memcmp((void*)(dart+kShortcutSceneDim),kShortcutSceneDimBytes,24))return;
 if(memcmp((void*)(dart+kDimObserve),kDimObserveBytes,24)||memcmp((void*)(dart+kLayerAlphaObserve),kLayerAlphaObserveBytes,24)||memcmp((void*)(dart+kLayerScaleObserve),kLayerScaleObserveBytes,24))return;
 if(memcmp((void*)(dart+kBackdropDimColorFirst),kBackdropDimColorFirstBytes,24)||memcmp((void*)(dart+kBackdropDimColorSecond),kBackdropDimColorSecondBytes,24))return;
 if(memcmp((void*)(dart+kBackdropWrapFirst),kBackdropWrapFirstBytes,24)||memcmp((void*)(dart+kBackdropWrapSecond),kBackdropWrapSecondBytes,24))return;
 if(memcmp((void*)(dart+kBackdropVisibleFirst),kBackdropVisibleFirstBytes,24)||memcmp((void*)(dart+kBackdropVisibleSecond),kBackdropVisibleSecondBytes,24))return;
 if(memcmp((void*)(dart+kLauncherBackdropVisible),kLauncherBackdropVisibleBytes,24))return;
 bind_menu_timing();
 for(auto& p:timing_patches)memcpy(&p.saved,reinterpret_cast<void*>(dart+p.offset),4);
#endif
 for(auto&p:patches){memcpy(&p.saved,(void*)(dart+p.offset),4);p.relay=home_relay::claim(dart+p.offset,dart,&p.offset,1,"/liquidtab-home-probe/libliquidtab_home_menu_scene_background_");if(p.relay){p.borrowed=true;memcpy(p.previous,p.relay,64);}}ready=true;
}
extern "C" __attribute__((visibility("default"))) uintptr_t mi_home_bridge_target(){return ready?dart+patches[11].offset:0;}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_status(){return (__atomic_load_n(&menu_scene_samples,__ATOMIC_RELAXED)<<8)|(ready?1:0)|(enabled?2:0);}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_metrics(){
 uint64_t a=__atomic_load_n(&menu_scene_default,__ATOMIC_ACQUIRE),b=__atomic_load_n(&menu_scene_actual,__ATOMIC_ACQUIRE);double original,actual;memcpy(&original,&a,8);memcpy(&actual,&b,8);
 return (uint64_t(original*100+.5)<<32)|uint64_t(actual*100+.5);
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_set_menu_blur(uint64_t centi){if(centi>10000)return 0;double dp=double(centi)/100;uint64_t bits;memcpy(&bits,&dp,8);__atomic_store_n(&menu_scene_config,bits,__ATOMIC_RELEASE);__atomic_store_n(&menu_scene_valid,1,__ATOMIC_RELEASE);return 1;}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_set_enabled(int on){
 if(!ready)return 0;if(!on)enabled=false;size_t page=getpagesize();
 auto apply=[&](Patch& p){auto*t=(unsigned char*)(dart+p.offset);uintptr_t low=(uintptr_t)t&~(page-1);
  if(on&&!p.relay){for(uintptr_t delta=page;delta<0x7f00000&&!p.relay;delta+=page)for(int side=0;side<2;side++){
   void*m=mmap((void*)(side?low-delta:low+delta),page,3,MAP_PRIVATE|MAP_ANONYMOUS|MAP_FIXED_NOREPLACE,-1,0);if(m!=MAP_FAILED){p.relay=(unsigned char*)m;break;}}
   if(!p.relay)return 0;jump(p.relay,p.hook);memcpy(p.relay+32,&p.saved,4);jump(p.relay+36,t+4);__builtin___clear_cache((char*)p.relay,(char*)p.relay+64);if(mprotect(p.relay,page,5))return 0;*p.resume=p.relay+32;}
  if(p.borrowed){if(mprotect(p.relay,page,7))return 0;if(on){jump(p.relay,p.hook);memcpy(p.relay+32,&p.saved,4);jump(p.relay+36,t+4);*p.resume=p.relay+32;}else memcpy(p.relay,p.previous,64);__builtin___clear_cache((char*)p.relay,(char*)p.relay+64);if(mprotect(p.relay,page,5))return 0;}
  if(mprotect((void*)low,page,7))return 0;uint32_t word=on?0x14000000|(((p.relay-t)>>2)&0x3ffffff):p.saved;__atomic_store_n((uint32_t*)t,word,__ATOMIC_RELEASE);__builtin___clear_cache((char*)t,(char*)t+4);if(mprotect((void*)low,page,5))return 0;
 return 1;};
 for(auto& p:patches)if(!apply(p))return 0;
 for(auto& p:timing_patches)if(!apply(p))return 0;
 enabled=on!=0;return mi_home_bridge_status();
}

extern "C" __attribute__((visibility("default"))) uint64_t mi_home_set_menu_dim(uint64_t percent){if(!ready||percent>100)return 0;double amount=double(percent)/100;uint64_t bits;memcpy(&bits,&amount,8);__atomic_store_n(&menu_dim_config,bits,__ATOMIC_RELEASE);__atomic_store_n(&menu_dim_valid,1,__ATOMIC_RELEASE);return 1;}

struct BackdropColorTrace{uint64_t calls,matched;double native_alpha,animated_dim;uint64_t mode,expected_mode;};
static volatile BackdropColorTrace backdrop_color_trace;
// Both color joins and the wrapper run on the same Dart UI thread.
static thread_local home_menu_background::DimTransition backdrop_dim;
template<class T>static T read_at(uintptr_t p,long off){T v;memcpy(&v,(void*)(p+off),sizeof(v));return v;}
extern "C" __attribute__((visibility("hidden"))) void mi_home_backdrop_color(uintptr_t color,uintptr_t frame,uintptr_t heap,uintptr_t nil,uintptr_t pool){
 ++backdrop_color_trace.calls;__atomic_store_n(&menu_visibility_owned,0,__ATOMIC_RELEASE);
 uintptr_t ctx=read_at<uintptr_t>(frame,kBackdropColorcontextSpill);
 auto ref=[&](uintptr_t o,long f){return (heap<<32)|read_at<uint32_t>(o,f);};
 uintptr_t controller=ref(ctx,kBackdropColorcontrollerField);if(controller==nil||!(controller&1))return;
#ifdef LIQUIDTAB_LSP_INPROCESS
 auto mode=ref(controller,menu_scene.mode_field);auto expected=read_at<uintptr_t>(pool,menu_scene.mode_pool);
#else
 auto mode=ref(controller,kBackdropColormodeField);auto expected=read_at<uintptr_t>(pool,kBackdropColormodePool);
#endif
 backdrop_color_trace.mode=mode;backdrop_color_trace.expected_mode=expected;
 if(mode!=expected){backdrop_dim={};return;}__atomic_store_n(&menu_visibility_owned,1,__ATOMIC_RELEASE);
 if(!(color&1)||(read_at<uint64_t>(color,-1)>>12&0xfffff)!=(menu_backdrop_color_tag>>12))return;
 double dim=read_at<double>(frame,kBackdropColordimSpill);if(!isfinite(dim)||dim<0||dim>1)return;
 backdrop_color_trace.native_alpha=read_at<double>(color,7);backdrop_color_trace.animated_dim=dim;
 // Both native backdrop colors were just allocated by the verified
 // multiplyAlphaWithColor calls. Keep their base-color weights and apply
 // the same easing as the module overlay, before native composition.
 const auto bits=__atomic_load_n(&menu_dim_config,__ATOMIC_ACQUIRE);
 double target;
 memcpy(&target,&bits,sizeof(target));
 const double alpha=backdrop_color_trace.native_alpha;
 if(dim>0&&std::isfinite(alpha)&&alpha>=0&&alpha<=1){
  const double eased=backdrop_dim.sample(dim,target);
  const double adjusted=home_menu_background::dim_alpha(alpha*(eased/dim));
  memcpy(reinterpret_cast<void*>(color+7),&adjusted,sizeof(adjusted));
 }
 ++backdrop_color_trace.matched;
}

// Each row is one validated backdrop build, before the module wraps it.
static uint64_t backdrop_samples,backdrop_recent[8];

extern "C" __attribute__((visibility("hidden"))) uint64_t mi_home_backdrop_can_wrap(uintptr_t widget,uintptr_t frame,uintptr_t heap,uintptr_t nil,uintptr_t pool){
 ++menu_backdrop_wrap_checks;if(!__atomic_load_n(&menu_visibility_owned,__ATOMIC_ACQUIRE))return 0;
 double dim=read_at<double>(frame,kBackdropColordimSpill);
 uint64_t target_bits=__atomic_load_n(&menu_dim_config,__ATOMIC_ACQUIRE);
 double target;
 memcpy(&target,&target_bits,sizeof(target));
 // Keep the same paint tree from the first zero-alpha frame through the
 // native transition. A zero setting still avoids an unnecessary wrapper.
 if(!home_menu_background::has_dim_overlay(dim,target))return 0;
 const double alpha=backdrop_dim.sample(dim,target);
#ifdef LIQUIDTAB_LSP_INPROCESS
 const auto visibility_cid=menu_scene.visibility_cid;
#else
 const auto visibility_cid=kBackdropColorvisibilityCid;
#endif
 if(!(widget&1)||(read_at<uint64_t>(widget,-1)>>12&0xfffff)!=visibility_cid){++menu_backdrop_wrap_rejections;return 0;}
 // Visibility.build reads its boolean at +19 (verified by the resolver).
 const auto visible=read_at<uint32_t>(widget,19);
 const auto sequence=__atomic_load_n(&backdrop_samples,__ATOMIC_RELAXED);
 const auto raw=uint64_t(home_menu_background::dim_alpha(dim)*1000+.5);
 const auto eased=uint64_t(alpha*1000+.5);
 const auto native=uint64_t(home_menu_background::dim_alpha(backdrop_color_trace.native_alpha)*1000+.5);
 const unsigned state=visible==uint32_t(nil+32)?1:visible==uint32_t(nil+48)?0:2;
 __atomic_store_n(&backdrop_recent[sequence&7],raw|(eased<<10)|(native<<20)|(uint64_t(state)<<30),__ATOMIC_RELAXED);
 __atomic_store_n(&backdrop_samples,sequence+1,__ATOMIC_RELEASE);
 auto expand=read_at<uintptr_t>(pool,menu_backdrop_expand_pool);
 for(long off=7;off<=31;off+=8)if(read_at<double>(expand,off)!=INFINITY){++menu_backdrop_wrap_rejections;return 0;}
 uint64_t bits;
 memcpy(&bits,&alpha,sizeof(bits));
 return bits|1;
}

// Same native shortcut mode used by dimming; never infer menu ownership from size.
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_shortcut_scene_active(){return __atomic_load_n(&enabled,__ATOMIC_ACQUIRE)&&__atomic_load_n(&menu_visibility_owned,__ATOMIC_ACQUIRE);}

extern "C" __attribute__((visibility("default"))) const char* mi_home_dim_diagnostic(){
 static thread_local char output[900];
 uint64_t frequency;
 asm volatile("mrs %0, cntfrq_el0" : "=r"(frequency));
 const uint64_t timing_end=__atomic_load_n(&menu_timing_count,__ATOMIC_ACQUIRE);
 int used=snprintf(output,sizeof(output),"menu_timing_bound=%zu menu_events=",timing_patches.size());
 for(uint64_t i=timing_end>24?timing_end-24:0;i<timing_end&&frequency&&used<int(sizeof(output))-42;++i){
  const auto* event=menu_timing_events[i&63];
  const auto ticks=__atomic_load_n(event,__ATOMIC_RELAXED);
  const auto role=__atomic_load_n(event+1,__ATOMIC_RELAXED);
  used+=snprintf(output+used,sizeof(output)-used,"%u@%llu,",unsigned(role),
                static_cast<unsigned long long>(ticks*1000/frequency));
 }
 const auto end=__atomic_load_n(&menu_dim_trace_count,__ATOMIC_ACQUIRE);
 used+=snprintf(output+used,sizeof(output)-used," dim_samples=%llu dim_recent=",static_cast<unsigned long long>(end));
 for(uint64_t i=end>8?end-8:0;i<end&&used<int(sizeof(output))-16;++i){
  const auto bits=__atomic_load_n(&menu_dim_trace[i&255][0],__ATOMIC_ACQUIRE);
  double alpha;
  memcpy(&alpha,&bits,sizeof(alpha));
  used+=snprintf(output+used,sizeof(output)-used,"%.3f@%lx,",alpha,static_cast<unsigned long>(__atomic_load_n(&menu_dim_trace[i&255][1],__ATOMIC_RELAXED)-dart));
 }
 const auto frames=__atomic_load_n(&backdrop_samples,__ATOMIC_ACQUIRE);
 used+=snprintf(output+used,sizeof(output)-used," wrap_miss=%llu backdrop=%llu:",static_cast<unsigned long long>(__atomic_load_n(&menu_backdrop_allocation_misses,__ATOMIC_ACQUIRE)),static_cast<unsigned long long>(frames));
 for(uint64_t i=frames>8?frames-8:0;i<frames&&used<int(sizeof(output))-24;++i){
  const auto row=__atomic_load_n(&backdrop_recent[i&7],__ATOMIC_RELAXED);
  used+=snprintf(output+used,sizeof(output)-used,"%u/%u/%u/%u,",unsigned(row&1023),unsigned(row>>10&1023),unsigned(row>>20&1023),unsigned(row>>30));
 }
 return output;
}
