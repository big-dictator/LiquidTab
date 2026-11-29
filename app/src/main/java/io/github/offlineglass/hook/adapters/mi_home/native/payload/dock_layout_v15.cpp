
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
#include "owned_relay_pool.h"
#include "dock_layout_policy.h"
#include "dock_layout.generated.h"
extern "C" void layout_should_relayout_hook();extern "C" void layout_refresh_choose_hook();extern "C" void layout_refresh_invoke_hook();extern "C" void layout_outer_hook();extern "C" void layout_x_full_hook();extern "C" void layout_x_packed_hook();extern "C" void layout_build_hook();extern "C" void layout_margin_hook();extern "C" void layout_center_hook();extern "C" void layout_delegate_hook();
extern "C" {__attribute__((visibility("hidden"))) uint64_t layout_data[40]{};__attribute__((visibility("hidden"))) uintptr_t layout_skip_background_return=0;__attribute__((visibility("hidden"))) double layout_span=0;__attribute__((visibility("hidden"))) double layout_inset=-1,layout_shift=0,layout_parent_width=0,layout_parent_height=0;__attribute__((visibility("hidden"))) double layout_maximum_margin=-1,layout_outer_delta=0;__attribute__((visibility("hidden"))) uint64_t layout_margin_percent=100;__attribute__((visibility("hidden"))) uint64_t layout_relayout_pending=1;__attribute__((visibility("hidden"))) uint64_t layout_margin_ready=0;__attribute__((visibility("hidden"))) uintptr_t layout_position_return=0;__attribute__((visibility("hidden"))) uintptr_t layout_build_clip_resume=0;__attribute__((visibility("hidden"))) double layout_position_trace[2]{};__attribute__((visibility("hidden"))) void* layout_should_relayout_resume;__attribute__((visibility("hidden"))) void* layout_outer_resume;__attribute__((visibility("hidden"))) uint64_t layout_active=0;__attribute__((visibility("hidden"))) void *layout_build_resume,*layout_margin_resume,*layout_delegate_resume,*layout_center_resume,*layout_x_full_resume,*layout_x_packed_resume;}
struct Patch{uintptr_t off;void* hook;void** resume;uint32_t original;unsigned char* relay;bool borrowed;unsigned char previous_jump[64];};
static uintptr_t base;static unsigned matches;static bool ready,enabled;
static int (*copy_bindings)(home_semantics::Snapshot*);
#include "dock_refresh_runtime.h"
extern "C" {__attribute__((visibility("hidden"))) void* layout_refresh_choose_resume;__attribute__((visibility("hidden"))) void* layout_refresh_invoke_resume;}
static Patch patches[]={{kDockShouldRelayout,(void*)layout_should_relayout_hook,&layout_should_relayout_resume},{kDockRefreshChoose,(void*)layout_refresh_choose_hook,&layout_refresh_choose_resume},{kDockRefreshInvoke,(void*)layout_refresh_invoke_hook,&layout_refresh_invoke_resume},{kDockOuterMargin,(void*)layout_outer_hook,&layout_outer_resume},{kDockBuild,(void*)layout_build_hook,&layout_build_resume},{kDockMargin,(void*)layout_margin_hook,&layout_margin_resume},{kDockDelegate,(void*)layout_delegate_hook,&layout_delegate_resume},{kDockCenter,(void*)layout_center_hook,&layout_center_resume},{kDockXFull,(void*)layout_x_full_hook,&layout_x_full_resume},{kDockXPacked,(void*)layout_x_packed_hook,&layout_x_packed_resume}};
static int modules(dl_phdr_info* i,size_t,void*){if(i->dlpi_name&&strstr(i->dlpi_name,"/libapp.so")){base=i->dlpi_addr;++matches;}return 0;}
static void jump(unsigned char*p,void*t){const uint32_t w[]={0x58000051,0xd61f0220};memcpy(p,w,8);memcpy(p+8,&t,8);}
__attribute__((constructor))static void prepare(){char n[128]{};FILE*f=fopen("/proc/self/cmdline","r");if(!f)return;fread(n,1,127,f);fclose(f);if(strcmp(n,"com.miui.home"))return;dl_iterate_phdr(modules,nullptr);if(matches!=1)return;
 for(const auto& check:kDockLayoutChecks)if(memcmp((void*)(base+check.offset),check.bytes,24)){__android_log_print(6,"LiquidTabHomeLayout","instruction contract mismatch %lx",check.offset);return;}
 for(const auto&check:kDockRefreshChecks)if(memcmp(reinterpret_cast<void*>(base+check.offset),check.bytes,24))return;
 for(const auto&child:kChildContracts){const RoleCheck*match=nullptr;for(const auto&check:kRoleChecks)if(check.pc==child.pc){match=&check;break;}if(!match||memcmp(reinterpret_cast<void*>(base+match->pc),match->bytes,24))return;}
 for(auto& patch:patches)memcpy(&patch.original,(void*)(base+patch.off),4);
 void* provider=dlopen("/data/local/tmp/liquidtab-home-probe/libliquidtab_home_semantic_provider.so",RTLD_NOW|RTLD_NOLOAD);if(!provider)return;
 copy_bindings=(int(*)(home_semantics::Snapshot*))dlsym(provider,"mi_home_copy_semantic_bindings");if(!copy_bindings)return;
 // Match a retired relay to its ORIGINAL site first. A high-address new hook
 // must not consume a scarce relay needed by a lower-address legacy hook.
 for(auto&patch:patches){
  patch.relay=home_relay::claim(base+patch.off,base,&patch.off,1,"/liquidtab-home-probe/libliquidtab_home_dock_layout_");
  if(patch.relay){patch.borrowed=true;memcpy(patch.previous_jump,patch.relay,64);}
 }
 void* shell=dlopen("/data/local/tmp/liquidtab-home-probe/libliquidtab_home_shell_bootstrap_v3.so",RTLD_NOW|RTLD_NOLOAD);
 if(!shell)return;request_native_frame=reinterpret_cast<uint64_t(*)()>(dlsym(shell,"mi_home_request_owned_frame"));if(!request_native_frame)return;
 // One-time migration of our own previous immutable POD ABI. It is not a
 // target version locator. Its recorded displacement restores the original
 // measured outer margin from the CURRENT native semantic bounds.
 void* accepted=dlopen("/data/local/tmp/liquidtab-home-probe/libliquidtab_home_dock_layout_v3.so",RTLD_NOW|RTLD_NOLOAD);
 if(accepted){auto snapshot=reinterpret_cast<uint64_t(*)()>(dlsym(accepted,"mi_home_layout_snapshot"));home_semantics::Snapshot sem{};
  if(snapshot&&copy_bindings(&sem)&&sem.has_hotseat){auto d=reinterpret_cast<const double*>(snapshot());
   if(d&&d[7]>0&&d[6]>0&&d[5]>0&&std::isfinite(d[1])&&d[1]>=0&&d[1]<=d[5]/2&&std::abs(d[7]*d[6]-sem.viewport[0])<1&&std::abs((sem.hotseat.bounds[3]-sem.hotseat.bounds[1])/d[7]-d[5])<1&&std::abs(d[8]-(d[6]-2*d[1]))<.001)layout_maximum_margin=d[1];
  }
 }
 void* legacy=dlopen("/data/local/tmp/liquidtab-home-probe/libliquidtab_home_dock_layout_v7.so",RTLD_NOW|RTLD_NOLOAD);
 if(layout_maximum_margin<0&&legacy){auto snapshot=reinterpret_cast<uint64_t(*)()>(dlsym(legacy,"mi_home_layout_snapshot"));home_semantics::Snapshot sem{};
  if(snapshot&&copy_bindings(&sem)&&sem.has_hotseat){auto data=reinterpret_cast<const double*>(snapshot());
   if(data&&std::isfinite(data[34])&&data[34]>=0&&data[7]>0&&std::abs(data[7]*data[6]-sem.viewport[0])<1&&data[5]>0){
    double baseline=(sem.viewport[1]-sem.hotseat.bounds[3])/data[7]+data[34];
    if(std::isfinite(baseline)&&baseline>=0&&baseline<=data[5]/2)layout_maximum_margin=baseline;
   }
  }
 }
 layout_build_clip_resume=base+kDockBuildClipResume;layout_position_return=base+kDockPositionReturn;layout_skip_background_return=base+kDockBackgroundReturn;ready=true;}
extern "C" __attribute__((visibility("default"))) uintptr_t mi_home_bridge_target(){return ready?base+patches[0].off:0;}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_status(){return (layout_data[0]<<8)|(ready?1:0)|(enabled?2:0);}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_metrics(){return (uintptr_t)layout_data;}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_layout_snapshot(){return (uintptr_t)layout_data;}
static bool apply_patch(Patch& p,bool on){
 const size_t page=getpagesize();auto*t=reinterpret_cast<unsigned char*>(base+p.off);uintptr_t low=reinterpret_cast<uintptr_t>(t)&~(page-1);
 if(on&&!p.relay){
  for(uintptr_t d=page;d<0x7f00000&&!p.relay;d+=page)for(int side=0;side<2;side++){
   void*m=mmap(reinterpret_cast<void*>(side?low-d:low+d),page,3,MAP_PRIVATE|MAP_ANONYMOUS|MAP_FIXED_NOREPLACE,-1,0);
   if(m!=MAP_FAILED){p.relay=static_cast<unsigned char*>(m);break;}
  }
  if(!p.relay)return false;
  jump(p.relay,p.hook);memcpy(p.relay+32,&p.original,4);jump(p.relay+36,t+4);*p.resume=p.relay+32;
  __builtin___clear_cache(reinterpret_cast<char*>(p.relay),reinterpret_cast<char*>(p.relay+64));if(mprotect(p.relay,page,5))return false;
 }
 if(p.borrowed){
  if(mprotect(p.relay,page,7))return false;
  if(on){jump(p.relay,p.hook);memcpy(p.relay+32,&p.original,4);jump(p.relay+36,t+4);*p.resume=p.relay+32;}
  else memcpy(p.relay,p.previous_jump,64);
  __builtin___clear_cache(reinterpret_cast<char*>(p.relay),reinterpret_cast<char*>(p.relay+64));if(mprotect(p.relay,page,5))return false;
 }
 if(mprotect(reinterpret_cast<void*>(low),page,7))return false;
 const uint32_t word=on?(0x14000000|(((p.relay-t)>>2)&0x3ffffff)):p.original;
 __atomic_store_n(reinterpret_cast<uint32_t*>(t),word,__ATOMIC_RELEASE);
 __builtin___clear_cache(reinterpret_cast<char*>(t),reinterpret_cast<char*>(t+4));return mprotect(reinterpret_cast<void*>(low),page,5)==0;
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_set_enabled(int value){
 if(!ready)return 0;
 if(!value){enabled=false;layout_active=0;layout_shift=0;layout_outer_delta=0;}
 for(auto&patch:patches)if(!apply_patch(patch,value!=0)){
  __android_log_print(ANDROID_LOG_ERROR,"LiquidTabHomeLayout","Dock bridge failed at verified site %lx",patch.off);
  for(auto&undo:patches)apply_patch(undo,false);enabled=false;layout_active=0;layout_shift=0;layout_outer_delta=0;return 0;
 }
 enabled=value!=0;return mi_home_bridge_status();
}

// Ordinary native helper only. Never enters Dart, allocates Dart objects or creates a Dart frame.
extern "C" __attribute__((visibility("hidden"))) void layout_prepare(double parent_w,double screen_w,double parent_h){
 home_semantics::Snapshot semantic{};home_dock::Geometry next{};
 layout_data[2]++;
 const unsigned percent=__atomic_load_n(&layout_margin_percent,__ATOMIC_ACQUIRE);
 if(!copy_bindings(&semantic)||!semantic.has_hotseat)return;
 // Cold attachment can see an already cached native parent. Seed its original
 // margin once, before this bridge has ever adjusted that parent's argument.
 if(layout_maximum_margin<0&&layout_data[36]==0&&screen_w>0&&semantic.viewport[0]>0)
  {layout_maximum_margin=(semantic.viewport[1]-semantic.hotseat.bounds[3])/(semantic.viewport[0]/screen_w);
   if(percent!=100){__atomic_add_fetch(&refresh_generation,1,__ATOMIC_RELEASE);request_frame();}}
 if(!home_dock::resolve(semantic.viewport[0],semantic.viewport[1],semantic.hotseat.bounds,screen_w,parent_w,parent_h,next,layout_maximum_margin,percent))return;
 layout_outer_delta=layout_maximum_margin-next.margin;layout_margin_ready=1;
 layout_inset=next.inset;layout_parent_width=parent_w;layout_parent_height=parent_h;layout_span=next.width-next.height;
 double* data=reinterpret_cast<double*>(layout_data);
 data[1]=next.margin;data[4]=parent_w;data[5]=parent_h;data[6]=screen_w;data[7]=next.scale;data[8]=next.width;data[9]=next.inset;
}

// This is called only at the verified Dock parent margin argument, with its
// original native double. It moves the whole native layout/hit-test parent.
extern "C" __attribute__((visibility("hidden"))) double layout_outer_margin(double original,double logical_screen_w){
 if(!std::isfinite(original)||original<0)return original;
 const unsigned percent=__atomic_load_n(&layout_margin_percent,__ATOMIC_ACQUIRE);
 if(layout_maximum_margin<0){home_semantics::Snapshot sem{};if(copy_bindings(&sem)&&sem.has_hotseat&&sem.viewport[0]>0&&std::isfinite(logical_screen_w)&&logical_screen_w>0){
  double scale=sem.viewport[0]/logical_screen_w;
  double measured=(sem.viewport[1]-sem.hotseat.bounds[3])/scale;
  if(std::isfinite(measured)&&measured>=0){layout_maximum_margin=measured;if(percent!=100){__atomic_add_fetch(&refresh_generation,1,__ATOMIC_RELEASE);request_frame();}}
 }}
 if(layout_maximum_margin<0)return original;
 const double desired=layout_maximum_margin*percent/100.;layout_outer_delta=layout_maximum_margin-desired;layout_margin_ready=1;
 double* data=reinterpret_cast<double*>(layout_data);
 data[32]=layout_maximum_margin;data[33]=desired;data[34]=layout_outer_delta;data[38]=original;layout_data[35]=percent;++layout_data[36];
 return original-layout_outer_delta;
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_set_dock_margin(uint64_t percent){
 if(!ready||percent>100)return 0;
 __atomic_store_n(&layout_margin_percent,percent,__ATOMIC_RELEASE);
 if(layout_maximum_margin>=0){layout_outer_delta=layout_maximum_margin*(100-percent)/100.;layout_margin_ready=1;}
 __atomic_store_n(&layout_relayout_pending,1,__ATOMIC_RELEASE);
 __atomic_add_fetch(&refresh_generation,1,__ATOMIC_RELEASE);++dock_refresh_trace.requests;request_frame();return 1;
}

extern "C" __attribute__((visibility("hidden"))) uintptr_t layout_should_relayout(uintptr_t native,uintptr_t delegate,uintptr_t heap,uintptr_t nil){
 if(!enabled||!layout_active||!__atomic_load_n(&layout_relayout_pending,__ATOMIC_ACQUIRE))return native;
 DockHeap h{heap<<32,nil,0};if(!h.object(delegate))return native;auto constraints=h.ref(delegate,27);if(!h.object(constraints))return native;
 double width=refresh_read<double>(constraints,15),height=refresh_read<double>(constraints,31);
 if(!std::isfinite(width)||!std::isfinite(height)||std::abs(width-layout_parent_width)>.001||std::abs(height-layout_parent_height)>.001)return native;
 ++layout_data[39];return nil+0x20;
}
extern "C" __attribute__((visibility("default"))) double mi_home_get_dock_margin_baseline(){return layout_maximum_margin;}
