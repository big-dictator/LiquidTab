
#include <link.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <sys/mman.h>
#include <unistd.h>
#include <android/log.h>
#include <dlfcn.h>
#include <cmath>
#include "semantic_contract.h"
#include "dock_layout_policy.h"
#include "dock_layout.generated.h"
extern "C" void layout_outer_hook();extern "C" void layout_x_full_hook();extern "C" void layout_x_packed_hook();extern "C" void layout_build_hook();extern "C" void layout_margin_hook();extern "C" void layout_center_hook();extern "C" void layout_delegate_hook();
extern "C" {__attribute__((visibility("hidden"))) uint64_t layout_data[40]{};__attribute__((visibility("hidden"))) uintptr_t layout_skip_background_return=0;__attribute__((visibility("hidden"))) double layout_span=0;__attribute__((visibility("hidden"))) double layout_inset=-1,layout_shift=0,layout_parent_width=0,layout_parent_height=0;__attribute__((visibility("hidden"))) double layout_maximum_margin=-1,layout_outer_delta=0;__attribute__((visibility("hidden"))) uint64_t layout_margin_percent=100;__attribute__((visibility("hidden"))) void* layout_outer_resume;__attribute__((visibility("hidden"))) uint64_t layout_active=0;__attribute__((visibility("hidden"))) void *layout_build_resume,*layout_margin_resume,*layout_delegate_resume,*layout_center_resume,*layout_x_full_resume,*layout_x_packed_resume;}
struct Patch{uintptr_t off;void* hook;void** resume;uint32_t original;unsigned char* relay;};
static uintptr_t base;static unsigned matches;static bool ready,enabled;
static int (*copy_bindings)(home_semantics::Snapshot*);
static Patch patches[]={{kDockOuterMargin,(void*)layout_outer_hook,&layout_outer_resume},{kDockBuild,(void*)layout_build_hook,&layout_build_resume},{kDockMargin,(void*)layout_margin_hook,&layout_margin_resume},{kDockDelegate,(void*)layout_delegate_hook,&layout_delegate_resume},{kDockCenter,(void*)layout_center_hook,&layout_center_resume},{kDockXFull,(void*)layout_x_full_hook,&layout_x_full_resume},{kDockXPacked,(void*)layout_x_packed_hook,&layout_x_packed_resume}};
static int modules(dl_phdr_info* i,size_t,void*){if(i->dlpi_name&&strstr(i->dlpi_name,"/libapp.so")){base=i->dlpi_addr;++matches;}return 0;}
static void jump(unsigned char*p,void*t){const uint32_t w[]={0x58000051,0xd61f0220};memcpy(p,w,8);memcpy(p+8,&t,8);}
__attribute__((constructor))static void prepare(){char n[128]{};FILE*f=fopen("/proc/self/cmdline","r");if(!f)return;fread(n,1,127,f);fclose(f);if(strcmp(n,"com.miui.home"))return;dl_iterate_phdr(modules,nullptr);if(matches!=1)return;
 for(const auto& check:kDockLayoutChecks)if(memcmp((void*)(base+check.offset),check.bytes,24)){__android_log_print(6,"LiquidTabHomeLayout","instruction contract mismatch %lx",check.offset);return;}
 for(auto& patch:patches)memcpy(&patch.original,(void*)(base+patch.off),4);
 void* provider=dlopen("/data/local/tmp/liquidtab-home-probe/libliquidtab_home_semantic_provider.so",RTLD_NOW|RTLD_NOLOAD);if(!provider)return;
 copy_bindings=(int(*)(home_semantics::Snapshot*))dlsym(provider,"mi_home_copy_semantic_bindings");if(!copy_bindings)return;
 layout_skip_background_return=base+kDockBackgroundReturn;ready=true;}
extern "C" __attribute__((visibility("default"))) uintptr_t mi_home_bridge_target(){return ready?base+patches[0].off:0;}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_status(){return (layout_data[0]<<8)|(ready?1:0)|(enabled?2:0);}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_metrics(){return (uintptr_t)layout_data;}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_layout_snapshot(){return (uintptr_t)layout_data;}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_set_enabled(int v){if(!ready)return 0;size_t page=getpagesize();
 for(auto&p:patches){auto*t=(unsigned char*)(base+p.off);uintptr_t low=(uintptr_t)t&~(page-1);
 if(v&&!p.relay){for(uintptr_t d=page;d<0x7f00000&&!p.relay;d+=page)for(int side=0;side<2;side++){void*m=mmap((void*)(side?low-d:low+d),page,3,MAP_PRIVATE|MAP_ANONYMOUS|MAP_FIXED_NOREPLACE,-1,0);if(m!=MAP_FAILED){p.relay=(unsigned char*)m;break;}}
 if(!p.relay)return 0;jump(p.relay,p.hook);memcpy(p.relay+32,&p.original,4);jump(p.relay+36,t+4);*p.resume=p.relay+32;__builtin___clear_cache((char*)p.relay,(char*)p.relay+64);if(mprotect(p.relay,page,5))return 0;}
 if(mprotect((void*)low,page,7))return 0;uint32_t w=v?(0x14000000|(((p.relay-t)>>2)&0x3ffffff)):p.original;__atomic_store_n((uint32_t*)t,w,__ATOMIC_RELEASE);__builtin___clear_cache((char*)t,(char*)t+4);if(mprotect((void*)low,page,5))return 0;
 }enabled=v;if(!v){layout_active=0;layout_shift=0;layout_outer_delta=0;}return mi_home_bridge_status();}

// Ordinary native helper only. Never enters Dart, allocates Dart objects or creates a Dart frame.
extern "C" __attribute__((visibility("hidden"))) void layout_prepare(double parent_w,double screen_w,double parent_h){
 home_semantics::Snapshot semantic{};home_dock::Geometry next{};
 layout_inset=-1;layout_active=0;layout_shift=0;layout_data[2]++;
 const unsigned percent=__atomic_load_n(&layout_margin_percent,__ATOMIC_ACQUIRE);
 if(!copy_bindings(&semantic)||!semantic.has_hotseat||!home_dock::resolve(semantic.viewport[0],semantic.viewport[1],semantic.hotseat.bounds,screen_w,parent_w,parent_h,next,layout_maximum_margin,percent))return;
 layout_inset=next.inset;layout_parent_width=parent_w;layout_parent_height=parent_h;layout_span=next.width-next.height;
 double* data=reinterpret_cast<double*>(layout_data);
 data[1]=next.margin;data[4]=parent_w;data[5]=parent_h;data[6]=screen_w;data[7]=next.scale;data[8]=next.width;data[9]=next.inset;
}

// This is called only at the verified Dock parent margin argument, with its
// original native double. It moves the whole native layout/hit-test parent.
extern "C" __attribute__((visibility("hidden"))) double layout_outer_margin(double original){
 if(!std::isfinite(original)||original<0)return original;
 const unsigned percent=__atomic_load_n(&layout_margin_percent,__ATOMIC_ACQUIRE);
 layout_maximum_margin=original;const double desired=original*percent/100.;
 layout_outer_delta=original-desired;
 double* data=reinterpret_cast<double*>(layout_data);
 data[32]=original;data[33]=desired;data[34]=layout_outer_delta;layout_data[35]=percent;++layout_data[36];
 return desired;
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_set_dock_margin(uint64_t percent){
 if(!ready||percent>100)return 0;
 __atomic_store_n(&layout_margin_percent,percent,__ATOMIC_RELEASE);return 1;
}
