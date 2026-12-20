
#include <link.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <sys/mman.h>
#include <unistd.h>
#include <android/log.h>
#include <dlfcn.h>
#include <algorithm>
#include <cmath>
#include <vector>
#include "dock_height_contract.h"
#include "dock_geometry_settings.h"
#include "dock_margin_alignment.h"
#include "semantic_contract.h"
#include "owned_relay_pool.h"
#include "dock_layout_policy.h"
#include "dock_binding_lifecycle.h"
#include "dock_layout.generated.h"
#ifdef LIQUIDTAB_LSP_INPROCESS
#include "dock_layout_sites.h"
extern "C" {
__attribute__((visibility("hidden"))) HomeDockLayoutSites layout_native_contract;
}
static_assert(offsetof(HomeDockLayoutSites,stack_alignment)==80&&offsetof(HomeDockLayoutSites,glass_cid)==120&&
              offsetof(HomeDockLayoutSites,grid_slot)==128&&offsetof(HomeDockLayoutSites,screen_width_field)==152&&
              offsetof(HomeDockLayoutSites,unlock)==168&&offsetof(HomeDockUnlockSites,widget_tag)==8&&
              offsetof(HomeDockUnlockSites,offset_tag)==16);
#else
#include "dock_unlock.generated.h"
#endif
extern "C" void layout_height_hook();extern "C" void layout_should_relayout_hook();extern "C" void layout_refresh_choose_hook();extern "C" void layout_refresh_invoke_hook();extern "C" void layout_outer_hook();extern "C" void layout_x_full_hook();extern "C" void layout_x_packed_hook();extern "C" void layout_build_hook();extern "C" void layout_margin_hook();extern "C" void layout_center_hook();extern "C" void layout_delegate_hook();
extern "C" {__attribute__((visibility("hidden"))) uint64_t layout_data[40]{};__attribute__((visibility("hidden"))) uintptr_t layout_skip_background_return=0;__attribute__((visibility("hidden"))) double layout_span=0;__attribute__((visibility("hidden"))) double layout_inset=-1,layout_shift=0,layout_parent_width=0,layout_parent_height=0;__attribute__((visibility("hidden"))) double layout_maximum_margin=-1,layout_outer_delta=0;__attribute__((visibility("hidden"))) uint64_t layout_margin_percent=100;__attribute__((visibility("hidden"))) uint64_t layout_relayout_pending=1;__attribute__((visibility("hidden"))) uint64_t layout_margin_ready=0;__attribute__((visibility("hidden"))) uintptr_t layout_position_return=0;__attribute__((visibility("hidden"))) uintptr_t layout_build_clip_resume=0;__attribute__((visibility("hidden"))) double layout_position_trace[2]{};__attribute__((visibility("hidden"))) void* layout_should_relayout_resume;__attribute__((visibility("hidden"))) void* layout_outer_resume;__attribute__((visibility("hidden"))) uint64_t layout_active=0;__attribute__((visibility("hidden"))) uint64_t layout_unlock_ready=0,layout_unlock_wraps=0;__attribute__((visibility("hidden"))) double layout_unlock_x=0,layout_unlock_y=0;__attribute__((visibility("hidden"))) void *layout_build_resume,*layout_margin_resume,*layout_delegate_resume,*layout_center_resume,*layout_x_full_resume,*layout_x_packed_resume;}
struct Patch{uintptr_t off;void* hook;void** resume;uint32_t original;unsigned char* relay;bool borrowed;unsigned char previous_jump[64];};
static uintptr_t base;static unsigned matches;static bool ready,enabled;
extern "C" void layout_unlock_location_hook();
#ifdef LIQUIDTAB_LSP_INPROCESS
extern "C" void layout_sample_hook();
extern "C" {__attribute__((visibility("hidden"))) void* layout_sample_resume;}
#endif
extern "C" void layout_indicator_anchor_hook();
extern "C" void layout_drag_placeholder_y_hook();
extern "C" {
__attribute__((visibility("hidden"))) void* layout_unlock_location_resume;
__attribute__((visibility("hidden"))) uint64_t layout_unlock_locations;
__attribute__((visibility("hidden"))) void* layout_indicator_anchor_resume;
__attribute__((visibility("hidden"))) double layout_indicator_dock_top;
__attribute__((visibility("hidden"))) uint64_t layout_indicator_ready,layout_indicator_reads;
__attribute__((visibility("hidden"))) void* layout_drag_placeholder_y_resume;
__attribute__((visibility("hidden"))) uintptr_t layout_drag_placeholder_x_return;
__attribute__((visibility("hidden"))) uint64_t layout_drag_placeholder_writes;
__attribute__((visibility("hidden"))) double layout_drag_placeholder_shift;
}
static char height_binding_error[192]="height ABI unavailable";
static HomeDockHeightContract height_contract;static home_dock::MarginAlignment margin_alignment;
extern "C" {__attribute__((visibility("hidden"))) uintptr_t layout_height_field;__attribute__((visibility("hidden"))) void*layout_height_resume;
__attribute__((visibility("hidden"))) uint64_t layout_height_percent=100;}
static double layout_native_height,layout_returned_height,layout_icon_extent;static unsigned height_reads;
static home_dock::GeometryInbox requested_dock_geometry;
static home_dock::ParentHeightRecovery height_recovery;
static home_dock::PositionRefresh position_refresh;
static double position_native_height,position_icon_extent;
static double expected_parent_height(){
 const auto native=position_native_height>0?position_native_height:layout_native_height;
 const auto icon=position_native_height>0?position_icon_extent:layout_icon_extent;
 return home_dock::height(native,icon,__atomic_load_n(&layout_height_percent,__ATOMIC_ACQUIRE));
}
static std::atomic<double> position_written_height;
static std::atomic<unsigned> position_writes;
extern "C" {
void layout_position_height_hook();
__attribute__((visibility("hidden"))) void* layout_position_height_resume;
}
static std::atomic<unsigned> height_recoveries;
static unsigned height_reported_generation,stack_before_viewport;
static bool measured_baseline;
static double retained_origin;
static const char* dock_error="native_image";
extern "C" __attribute__((visibility("default"))) const char* mi_home_bridge_last_error(){return dock_error;}
static unsigned position_missed_generation;
extern "C" {
// Logical coordinates in the original parent, never screen pixels.
__attribute__((visibility("hidden"))) double layout_stack_top,layout_stack_bottom,layout_cell_center;
}
static void(*report_dock_geometry)(unsigned,double,double);
static std::atomic<bool> dock_binding_pending{false};
static std::atomic<unsigned> dock_paint_reported{0};
// One immutable sample per settled geometry for the manager's bounded ACK.
// Publish the measured pixels, not the requested logical dimensions.
struct DockPaintSample{ unsigned generation; double left,right,bottom,height; };
static DockPaintSample dock_last_paint{};
static bool dock_owner_bound;
static int32_t dock_owner_id;
static float dock_owner_viewport[2];
#include "dock_backdrop.h"
struct DockPaintGeometry{double viewport_w=0,viewport_h=0,scale=0,height=0,width=0,margin=0;unsigned generation=0;double native_height=0,icon=0,maximum_margin=0,radius=-1;int owner=-1;};
static unsigned dock_density_bits;
extern "C" __attribute__((visibility("default"))) float mi_home_dock_density(){
 const auto bits=__atomic_load_n(&dock_density_bits,__ATOMIC_ACQUIRE);
 float scale;memcpy(&scale,&bits,sizeof(scale));return scale;
}
static std::mutex dock_paint_mutex;static DockPaintGeometry dock_paint_geometry;
static home_dock::InitialPaint initial_paint;
static std::atomic<bool> initial_sample_ready{false};
static unsigned paint_baselines;
extern "C" {__attribute__((visibility("hidden"))) uint64_t layout_build_trace[4]{};__attribute__((visibility("hidden"))) uint64_t layout_delegate_trace[5]{};}
static int (*copy_bindings)(home_semantics::Snapshot*);
static uint64_t (*shortcut_scene_active)();
static bool layout_consume_alignment();
static void layout_apply_requested_geometry();
static void layout_verify_parent_height();
static bool layout_menu_visible();
extern "C" {
__attribute__((visibility("hidden"))) uintptr_t layout_refresh_native_load;
__attribute__((visibility("hidden"))) uintptr_t layout_refresh_native_call;
__attribute__((visibility("hidden"))) uintptr_t layout_refresh_after_call;
}
static bool layout_needs_parent_rebuild(unsigned generation){
 if(!height_contract.mark_element_dirty||!layout_refresh_native_call||layout_menu_visible())return false;
 return position_refresh.pending(generation)||(dock_owner_bound&&
        home_dock::ParentHeightRecovery::mismatch(layout_parent_height,expected_parent_height()));
}
#include "dock_refresh_runtime.h"
// A grid read can predate module activation, and semantic bounds can
// include the title. The unmodified Stack must be identifiable before
// its first painted margin, otherwise layout and paint wait on each other.
extern "C" __attribute__((visibility("default"))) bool mi_home_matches_dock_backdrop(
 int owner,float vw,float vh,float x,float y,float w,float h,float scale){
 if(!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE))return false;
 std::lock_guard<std::mutex>hold(dock_paint_mutex);
 const auto generation=__atomic_load_n(&refresh_generation,__ATOMIC_ACQUIRE);
 if(!__atomic_load_n(&layout_active,__ATOMIC_ACQUIRE))
  return initial_paint.matches(generation,owner,vw,vh,x,y,w,h,scale);
 return generation==dock_paint_geometry.generation&&
        home_dock::matches_backdrop(dock_paint_geometry,owner,vw,vh,x,y,w,h,scale);
}
static bool layout_menu_visible(){return dock_menu_visible.load(std::memory_order_acquire);}
static bool local_stack_placement(unsigned generation){
 return !dock_has_writer()||position_missed_generation==generation||!height_recovery.can_retry()||
        !height_contract.count||expected_parent_height()<=0;
}
static home_dock::BindingLifecycle binding_lifecycle;
static void(*observe_bindings)(void(*)(const home_semantics::Snapshot*));
static void on_owned_binding(const home_semantics::Snapshot*s){
 if(!s||!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE)||!binding_lifecycle.observe(*s))return;
 dock_binding_pending.store(true,std::memory_order_release);
 request_frame();
}

// Binder and the semantic observer publish inputs only. All Dock layout
// consumers switch to the same settings at the root of a Dart build.
static void layout_apply_requested_geometry(){
 const auto requested=requested_dock_geometry.latest();
 const bool rebind=dock_binding_pending.load(std::memory_order_acquire)&&
  dock_binding_pending.exchange(false,std::memory_order_acq_rel);
 const bool settings_changed=requested.margin!=layout_margin_percent||requested.height!=layout_height_percent;
 bool acquired=false;
 if(initial_sample_ready.load(std::memory_order_acquire)&&
    initial_sample_ready.exchange(false,std::memory_order_acq_rel)&&!rebind&&!settings_changed&&layout_maximum_margin<0){
  std::lock_guard<std::mutex>hold(dock_paint_mutex);
  const double fallback=initial_paint.take(__atomic_load_n(&refresh_generation,__ATOMIC_ACQUIRE));
  if(fallback>=0){
   layout_maximum_margin=fallback;measured_baseline=true;acquired=true;++paint_baselines;
  }
 }
 if(!rebind&&!settings_changed&&!acquired)return;
 height_recovery.reset();
 bool same_viewport=true;
 if(rebind){
  home_semantics::Snapshot current{};
  same_viewport=dock_owner_bound&&copy_bindings(&current)&&current.has_hotseat&&
   current.viewport[0]==dock_owner_viewport[0]&&current.viewport[1]==dock_owner_viewport[1];
  dock_owner_bound=false;
  retained_origin=0;
  if(!same_viewport){
   if(measured_baseline){layout_maximum_margin=-1;measured_baseline=false;layout_margin_ready=0;}
   margin_alignment.reset();layout_indicator_ready=0;
   // Invalidate the wrapper and drag transform from the previous viewport.
   layout_parent_width=0;layout_active=0;layout_shift=0;
  }
 }
 if(same_viewport)margin_alignment.rearm();
 if(settings_changed)retained_origin=0;
 __atomic_store_n(&layout_margin_percent,requested.margin,__ATOMIC_RELEASE);
 __atomic_store_n(&layout_height_percent,requested.height,__ATOMIC_RELEASE);
 if(layout_maximum_margin>=0){
  layout_outer_delta=layout_maximum_margin*(100-requested.margin)/100.+margin_alignment.correction();
  layout_margin_ready=1;
 }
 __atomic_store_n(&layout_relayout_pending,1,__ATOMIC_RELEASE);
 __atomic_add_fetch(&refresh_generation,1,__ATOMIC_RELEASE);
 ++dock_refresh_trace.requests;
}
extern "C" {__attribute__((visibility("hidden"))) void* layout_refresh_choose_resume;__attribute__((visibility("hidden"))) void* layout_refresh_invoke_resume;}
static std::vector<Patch> patches={{kDockShouldRelayout,(void*)layout_should_relayout_hook,&layout_should_relayout_resume},{kDockRefreshChoose,(void*)layout_refresh_choose_hook,&layout_refresh_choose_resume},{kDockRefreshInvoke,(void*)layout_refresh_invoke_hook,&layout_refresh_invoke_resume},{kDockOuterMargin,(void*)layout_outer_hook,&layout_outer_resume},{kDockBuild,(void*)layout_build_hook,&layout_build_resume},{kDockMargin,(void*)layout_margin_hook,&layout_margin_resume},{kDockDelegate,(void*)layout_delegate_hook,&layout_delegate_resume},{kDockCenter,(void*)layout_center_hook,&layout_center_resume},{kDockXFull,(void*)layout_x_full_hook,&layout_x_full_resume},{kDockXPacked,(void*)layout_x_packed_hook,&layout_x_packed_resume}};
static Patch unlock_patch{};
static unsigned protected_dock_sites;
extern "C" {
__attribute__((visibility("hidden"))) uint64_t layout_delegate_receiver=5;
__attribute__((visibility("hidden"))) home_dock::CellWidths layout_cell_widths{};
static_assert(sizeof(layout_cell_widths)==2*sizeof(double));
__attribute__((visibility("hidden"))) int64_t layout_delegate_height_spill=-112;
}
static int modules(dl_phdr_info* i,size_t,void*){if(i->dlpi_name&&strstr(i->dlpi_name,"/libapp.so")){base=i->dlpi_addr;++matches;}return 0;}
static void jump(unsigned char*p,void*t){const uint32_t w[]={0x58000051,0xd61f0220};memcpy(p,w,8);memcpy(p+8,&t,8);}
__attribute__((constructor))static void prepare(){char n[128]{};FILE*f=fopen("/proc/self/cmdline","r");if(!f)return;fread(n,1,127,f);fclose(f);if(strcmp(n,"com.miui.home"))return;dl_iterate_phdr(modules,nullptr);if(matches!=1)return;
 uintptr_t build_clip_resume=kDockBuildClipResume,drag_return=kDockBackgroundReturn;
 uintptr_t unlock_location=0;
#ifdef LIQUIDTAB_LSP_INPROCESS
 auto owner=dlopen(home_runtime_path("libliquidtab_home_runtime.so"),RTLD_NOW|RTLD_NOLOAD);
 auto resolve=owner?reinterpret_cast<bool(*)(HomeDockLayoutSites*,size_t)>(dlsym(owner,"mi_home_resolve_dock_layout")):nullptr;
 auto refresh=owner?reinterpret_cast<bool(*)(HomeDockRefreshSites*,size_t)>(dlsym(owner,"mi_home_resolve_dock_refresh")):nullptr;
 auto material=owner?reinterpret_cast<bool(*)(HomeMaterialRoleSites*,size_t)>(dlsym(owner,"mi_home_resolve_material_roles")):nullptr;
 const bool layout_ok=resolve&&resolve(&layout_native_contract,sizeof(layout_native_contract));
 const bool refresh_ok=layout_ok&&refresh&&refresh(&layout_refresh_contract,sizeof(layout_refresh_contract));
 const bool resolved=refresh_ok&&material&&material(&layout_material_contract,sizeof(layout_material_contract));
 dock_error=!layout_ok?"hotseat_layout":!refresh_ok?"build_dispatch":!resolved?"element_visitors":"site_table";
 if(owner)dlclose(owner);
 if(!resolved)return;
 const auto& current=layout_native_contract;
 layout_delegate_height_spill=current.delegate_height_spill;
 const uintptr_t layout_sites[]={current.relayout,kDockRefreshChoose,kDockRefreshInvoke,current.outer,current.build,
  current.margin,current.delegate,current.center,current.x_full,current.x_packed};
 if(patches.size()!=sizeof(layout_sites)/sizeof(*layout_sites))return;
 for(unsigned index=0;index<patches.size();index++)patches[index].off=layout_sites[index];
 build_clip_resume=current.clip_resume;drag_return=current.drag_return;
 unlock_location=current.unlock.location;
 if(current.margin_sample)patches.push_back({current.margin_sample,(void*)layout_sample_hook,&layout_sample_resume});
#else
 for(const auto& check:kDockLayoutChecks)if(memcmp((void*)(base+check.offset),check.bytes,24)){__android_log_print(6,"LiquidTabHomeLayout","instruction contract mismatch %lx",check.offset);return;}
 bool unlock_verified=true;
 for(const auto& check:kDockUnlockChecks)
  if(memcmp(reinterpret_cast<void*>(base+check.pc),check.bytes,24))unlock_verified=false;
 if(unlock_verified)unlock_location=kDockUnlockLocation;
#endif
#ifndef LIQUIDTAB_LSP_INPROCESS
 for(const auto&check:kDockRefreshChecks)if(memcmp(reinterpret_cast<void*>(base+check.offset),check.bytes,24))return;
 for(const auto&child:kChildContracts){const RoleCheck*match=nullptr;for(const auto&check:kRoleChecks)if(check.pc==child.pc){match=&check;break;}if(!match||memcmp(reinterpret_cast<void*>(base+match->pc),match->bytes,24))return;}
#endif
 // These are instructions in the verified Dart frame. Relay addresses point
 // to a different instruction stream and must never be used as these targets.
 layout_refresh_native_load=base+kDockRefreshInvoke+4;
 layout_refresh_native_call=base+kDockRefreshInvoke+8;
 layout_refresh_after_call=base+kDockRefreshInvoke+12;
 // The current AOT getter and all verified inline consumers share one value.
 // Changing its scalar return updates native parent constraints, menu anchors,
 // drag rectangles and touch regions without mutating a managed GridConfig.
 auto runtime=dlopen(home_runtime_path("libliquidtab_home_runtime.so"),RTLD_NOW|RTLD_NOLOAD);
 auto geometry=runtime?reinterpret_cast<int(*)(HomeDockHeightContract*)>(dlsym(runtime,"mi_home_dock_height_contract")):nullptr;
 if(runtime)report_dock_geometry=reinterpret_cast<decltype(report_dock_geometry)>(dlsym(runtime,"mi_home_report_dock_geometry"));
 if(geometry&&geometry(&height_contract)){height_binding_error[0]=0;layout_height_field=height_contract.height_field;
  for(unsigned i=0;i<height_contract.count;i++)patches.push_back({height_contract.sites[i],(void*)layout_height_hook,&layout_height_resume});
  if(kDockPositionHeightStore)patches.push_back({kDockPositionHeightStore,(void*)layout_position_height_hook,&layout_position_height_resume});
  if(height_contract.indicator_anchor)patches.push_back({height_contract.indicator_anchor,(void*)layout_indicator_anchor_hook,&layout_indicator_anchor_resume});
  if(height_contract.drag_placeholder_y_store&&height_contract.drag_placeholder_x_return==drag_return){
   patches.push_back({height_contract.drag_placeholder_y_store,(void*)layout_drag_placeholder_y_hook,&layout_drag_placeholder_y_resume});
   layout_drag_placeholder_x_return=base+height_contract.drag_placeholder_x_return;
  }
 }
 if(dock_direct_only()){
  if(!height_contract.mark_element_dirty){dock_error="direct_dirty_contract";return;}
  // No verified position callback: leave the native parent and its title
  // calculation alone. Apply both settings to the owned child and delegate.
  patches.erase(std::remove_if(patches.begin(),patches.end(),[](const Patch& p){
   return p.hook==(void*)layout_margin_hook||p.hook==(void*)layout_height_hook;
  }),patches.end());
 }
 if(!height_contract.count&&geometry){
  auto describe=reinterpret_cast<const char*(*)()>(dlsym(runtime,"mi_home_dock_height_error"));
  if(describe)snprintf(height_binding_error,sizeof(height_binding_error),"%s",describe());
 }
 if(!height_contract.count)__android_log_print(ANDROID_LOG_ERROR,"LiquidTabHomeLayout","Dock height unavailable: %s",height_binding_error);
 dock_error="layout_protection";
 // The engine can discard private AOT code pages while Home stays alive.
 // Register the exact validated patch list, including runtime-discovered
 // height sites, before writing any of the branch instructions.
#ifdef LIQUIDTAB_LSP_INPROCESS
 auto guard=dlopen(home_runtime_path("libliquidtab_home_runtime.so"),RTLD_NOW|RTLD_NOLOAD);
#else
 auto guard=dlopen("/data/local/tmp/liquidtab-home-probe/libliquidtab_home_code_guard_settings_v33.so",RTLD_NOW|RTLD_NOLOAD);
#endif
 auto protect=guard?reinterpret_cast<bool(*)(const uintptr_t*,unsigned)>(dlsym(guard,"mi_home_guard_protect_dock")):nullptr;
 std::vector<uintptr_t> sites;sites.reserve(patches.size()+1);
 for(auto& patch:patches){
  memcpy(&patch.original,(void*)(base+patch.off),4);
  sites.push_back(patch.off);
 }
 if(unlock_location&&std::find(sites.begin(),sites.end(),unlock_location)==sites.end()){
  unlock_patch={unlock_location,(void*)layout_unlock_location_hook,&layout_unlock_location_resume};
  memcpy(&unlock_patch.original,(void*)(base+unlock_location),4);
  sites.push_back(unlock_location);
 }
 bool protected_sites=protect&&protect(sites.data(),sites.size());
 if(!protected_sites&&unlock_patch.off&&protect){
  unlock_patch={};
  sites.pop_back();
  protected_sites=protect(sites.data(),sites.size());
 }
 if(!unlock_patch.off)
  __android_log_print(ANDROID_LOG_WARN,"LiquidTabHomeLayout","Dock unlock location contract unavailable");
 if(!protected_sites){
  __android_log_print(ANDROID_LOG_ERROR,"LiquidTabHomeLayout","Dock code-page protection rejected");
  return;
 }
 protected_dock_sites=sites.size();dock_error="semantic_provider";
 void* provider=dlopen("/data/local/tmp/liquidtab-home-probe/libliquidtab_home_semantic_provider.so",RTLD_NOW|RTLD_NOLOAD);if(!provider)return;
 copy_bindings=(int(*)(home_semantics::Snapshot*))dlsym(provider,"mi_home_copy_semantic_bindings");if(!copy_bindings)return;
 observe_bindings=reinterpret_cast<decltype(observe_bindings)>(dlsym(provider,"mi_home_set_binding_observer"));if(!observe_bindings)return;
 if(auto scene=dlopen("/data/local/tmp/liquidtab-home-probe/libliquidtab_home_menu_scene_background_v11.so",RTLD_NOW|RTLD_NOLOAD))
  shortcut_scene_active=reinterpret_cast<decltype(shortcut_scene_active)>(dlsym(scene,"mi_home_shortcut_scene_active"));
 // Match a retired relay to its ORIGINAL site first. A high-address new hook
 // must not consume a scarce relay needed by a lower-address legacy hook.
 auto claim_relay=[](Patch& patch){
  patch.relay=home_relay::claim(base+patch.off,base,&patch.off,1,"/liquidtab-home-probe/libliquidtab_home_dock_layout_");
  if(patch.relay){patch.borrowed=true;memcpy(patch.previous_jump,patch.relay,64);}
 };
 for(auto& patch:patches)claim_relay(patch);
 if(unlock_patch.off)claim_relay(unlock_patch);
 dock_error="frame_request";
 void* shell=dlopen("/data/local/tmp/liquidtab-home-probe/libliquidtab_home_shell_bootstrap_v3.so",RTLD_NOW|RTLD_NOLOAD);
 if(!shell)return;request_native_frame=reinterpret_cast<uint64_t(*)()>(dlsym(shell,"mi_home_request_owned_frame"));if(!request_native_frame)return;
 layout_build_clip_resume=base+build_clip_resume;layout_position_return=base+kDockPositionReturn;layout_skip_background_return=base+drag_return;dock_error="";ready=true;}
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
 if(!value){
  enabled=false;layout_active=0;layout_shift=0;layout_outer_delta=0;
  if(__atomic_exchange_n(&layout_unlock_ready,0,__ATOMIC_ACQ_REL))apply_patch(unlock_patch,false);
 }
 for(auto&patch:patches)if(!apply_patch(patch,value!=0)){
  __android_log_print(ANDROID_LOG_ERROR,"LiquidTabHomeLayout","Dock bridge failed at verified site %lx",patch.off);
  for(auto&undo:patches)apply_patch(undo,false);enabled=false;layout_active=0;layout_shift=0;layout_outer_delta=0;return 0;
 }
 if(value&&unlock_patch.off&&!__atomic_load_n(&layout_unlock_ready,__ATOMIC_ACQUIRE)){
  if(apply_patch(unlock_patch,true))__atomic_store_n(&layout_unlock_ready,1,__ATOMIC_RELEASE);
  else {
   apply_patch(unlock_patch,false);
   __android_log_print(ANDROID_LOG_WARN,"LiquidTabHomeLayout","Dock unlock hook unavailable");
  }
 }
 __atomic_store_n(&enabled,value!=0,__ATOMIC_RELEASE);
 if(value){observe_bindings(on_owned_binding);request_frame();}else binding_lifecycle.reset();
 return mi_home_bridge_status();
}

// Ordinary native helper only. Never enters Dart, allocates Dart objects or creates a Dart frame.
extern "C" __attribute__((visibility("hidden"))) void layout_prepare(double parent_w,double screen_w,double parent_h){
 home_semantics::Snapshot semantic{};home_dock::Geometry next{};
 layout_data[2]++;
 const unsigned percent=__atomic_load_n(&layout_margin_percent,__ATOMIC_ACQUIRE);
 const bool viewport=copy_bindings(&semantic)&&semantic.has_hotseat&&
  semantic.viewport[0]>0&&semantic.viewport[1]>0&&std::isfinite(semantic.viewport[0])&&
  std::isfinite(semantic.viewport[1])&&screen_w>0;
 const bool same_owner=viewport&&dock_owner_bound&&dock_owner_id==semantic.hotseat.id&&
  dock_owner_viewport[0]==semantic.viewport[0]&&dock_owner_viewport[1]==semantic.viewport[1];
 const double observed=viewport?home_dock::retained_margin(semantic.viewport[0],semantic.viewport[1],
                  semantic.hotseat.bounds,screen_w,parent_w,parent_h):-1;
 if(layout_maximum_margin<0&&viewport){
  if(observed>=0){
   measured_baseline=true;layout_maximum_margin=observed;
  }else if(home_dock::resolve_stack(screen_w,parent_w,parent_h,0,percent,semantic.viewport[0]/screen_w,next)){
   std::lock_guard<std::mutex>hold(dock_paint_mutex);
   initial_paint.arm(__atomic_load_n(&refresh_generation,__ATOMIC_ACQUIRE),semantic.viewport[0],
                     semantic.viewport[1],screen_w,parent_w,parent_h,semantic.hotseat.id);
  }
 }
 // The producer itself is unique to Home's Hotseat. The assembly also checks
 // its fresh glass child before wrapping it. Geometry never identifies a view.
 if(!home_dock::resolve_stack(screen_w,parent_w,parent_h,layout_maximum_margin,percent,
                              viewport?semantic.viewport[0]/screen_w:1.,next)){
  layout_parent_width=0;layout_active=0;layout_shift=0;layout_indicator_ready=0;
  return;
 }
 const unsigned generation=__atomic_load_n(&refresh_generation,__ATOMIC_ACQUIRE);
 const bool retained=local_stack_placement(generation);
 // Physical calibration is relative to the glass actually painted, not
 // the semantic bounds of a title or transient animation.
 const double measured=(observed>=0?observed:next.margin)+retained_origin;
 const auto native_target=expected_parent_height();
 // Position can provide the original height even when the inline grid
 // getter is absent. Do not scale a previously resized parent twice.
 const auto target=(position_native_height>0||height_contract.count)&&!dock_direct_only()&&native_target>0?native_target:
  home_dock::height(parent_h,layout_icon_extent,__atomic_load_n(&layout_height_percent,__ATOMIC_ACQUIRE));
 const auto placement=home_dock::place_stack(parent_h,target,next.margin,measured,retained);
 if(placement.center()!=layout_cell_center)__atomic_store_n(&layout_relayout_pending,1,__ATOMIC_RELEASE);
 layout_stack_top=placement.top;layout_stack_bottom=placement.bottom;
 layout_cell_center=placement.center();next.height=placement.height;
 if(!same_owner)__atomic_store_n(&layout_data[15],0,__ATOMIC_RELEASE);
 dock_owner_bound=viewport;
 if(viewport){
  const float density=next.scale;unsigned bits;memcpy(&bits,&density,sizeof(bits));
  __atomic_store_n(&dock_density_bits,bits,__ATOMIC_RELEASE);
  dock_owner_id=semantic.hotseat.id;
  dock_owner_viewport[0]=semantic.viewport[0];dock_owner_viewport[1]=semantic.viewport[1];
  layout_unlock_x=screen_w/2;layout_unlock_y=semantic.viewport[1]/next.scale-next.margin-next.height/2;
 }else ++stack_before_viewport;
 layout_outer_delta=layout_maximum_margin-next.margin+margin_alignment.correction();layout_margin_ready=1;
 layout_indicator_dock_top=next.height+next.margin;
 layout_indicator_ready=viewport;
 if(layout_parent_width!=parent_w||layout_parent_height!=parent_h||layout_span!=next.width-next.height)
  __atomic_store_n(&layout_relayout_pending,1,__ATOMIC_RELEASE);
 layout_cell_widths=home_dock::cell_widths(parent_w,screen_w,next,layout_maximum_margin);
 layout_inset=next.inset;layout_parent_width=parent_w;layout_parent_height=parent_h;layout_span=next.width-next.height;
 if(!retained&&height_recovery.can_retry()&&!layout_menu_visible()&&
    __atomic_load_n(&served_generation,__ATOMIC_ACQUIRE)==__atomic_load_n(&refresh_generation,__ATOMIC_ACQUIRE)&&
    home_dock::ParentHeightRecovery::mismatch(parent_h,expected_parent_height()))request_frame();
 double* data=reinterpret_cast<double*>(layout_data);
 data[1]=next.margin;data[4]=parent_w;data[5]=parent_h;data[6]=screen_w;data[7]=next.scale;data[8]=next.width;data[9]=next.inset;
 if(!viewport)return; // No fabricated density, preview or physical calibration.
 {std::lock_guard<std::mutex>hold(dock_paint_mutex);dock_paint_geometry={semantic.viewport[0],semantic.viewport[1],next.scale,next.height,next.width,next.margin,generation,
   position_native_height>0?position_native_height:height_contract.count&&!dock_direct_only()&&layout_native_height>0?layout_native_height:parent_h,
   position_native_height>0?position_icon_extent:layout_icon_extent,layout_maximum_margin,
   dock_paint_geometry.scale==next.scale&&dock_paint_geometry.height==next.height?dock_paint_geometry.radius:-1,semantic.hotseat.id};}
}

// Both producers read the original grid value. The position writer may run
// before the center builder, especially on a cold start with titles enabled.
static unsigned margin_samples;
static void layout_set_margin_baseline(double original){
 const unsigned percent=__atomic_load_n(&layout_margin_percent,__ATOMIC_ACQUIRE);
 // GridController.hotSeatsMarginBottom is the original scalar consumed by
 // WidgetLocationCalculator. Overlay/rebind bounds may already be displaced.
 if(layout_maximum_margin!=original||measured_baseline){
  layout_maximum_margin=original;measured_baseline=false;retained_origin=0;
  margin_alignment.reset();
  __atomic_add_fetch(&refresh_generation,1,__ATOMIC_RELEASE);
  request_frame();
 }
 const double desired=layout_maximum_margin*percent/100.;layout_outer_delta=layout_maximum_margin-desired+margin_alignment.correction();layout_margin_ready=1;
 double* data=reinterpret_cast<double*>(layout_data);
 data[32]=layout_maximum_margin;data[33]=desired;data[34]=layout_outer_delta;data[38]=original;layout_data[35]=percent;
}
extern "C" __attribute__((visibility("hidden"))) void layout_sample_margin(double original){
 if(!std::isfinite(original)||original<0)return;
 ++margin_samples;
 if(original!=layout_maximum_margin||!layout_margin_ready||measured_baseline)layout_set_margin_baseline(original);
}
extern "C" __attribute__((visibility("hidden"))) double layout_outer_margin(double original){
 if(!std::isfinite(original)||original<0)return original;
 layout_set_margin_baseline(original);
 ++layout_data[36];
 return dock_direct_only()?original:original-layout_outer_delta;
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_set_dock_margin(uint64_t percent){
 if(!ready||percent>100)return 0;
 if(requested_dock_geometry.update(false,percent))request_frame();
 return 1;
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_set_dock_geometry(uint64_t packed){
 const auto next=home_dock::GeometrySettings::decode(packed);
 if(!ready||!next.valid())return 0;
 const bool changed=requested_dock_geometry.submit(next);
 if(!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE)){
  // No consumers are attached yet. Publish the pair before the first frame.
  __atomic_store_n(&layout_margin_percent,next.margin,__ATOMIC_RELEASE);
  __atomic_store_n(&layout_height_percent,next.height,__ATOMIC_RELEASE);
 }else if(changed)request_frame();
 return 1;
}

extern "C" __attribute__((visibility("hidden"))) uintptr_t layout_should_relayout(uintptr_t native,uintptr_t delegate,uintptr_t heap,uintptr_t nil){
 if(!enabled||!layout_active||!__atomic_load_n(&layout_relayout_pending,__ATOMIC_ACQUIRE))return native;
 DockHeap h{heap<<32,nil,0};if(!h.object(delegate))return native;auto constraints=h.ref(delegate,27);if(!h.object(constraints))return native;
 double width=refresh_read<double>(constraints,15),height=refresh_read<double>(constraints,31);
 if(!layout_cell_widths.accepts(width)||!std::isfinite(height)||height<=0)return native;
 ++layout_data[39];return nil+0x20;
}
extern "C" __attribute__((visibility("hidden"))) double layout_height_value(double native,uintptr_t config,uintptr_t heap,uintptr_t nil){
 if(!enabled||!std::isfinite(native)||native<=0)return native;
 DockHeap h{heap<<32,nil,0};if(!h.object(config))return native;
 auto icon=h.ref(config,height_contract.icon_field);if(!h.object(icon))return native;
 double iw=refresh_read<double>(icon,height_contract.icon_width),ih=refresh_read<double>(icon,height_contract.icon_height);
 if(!std::isfinite(iw)||!std::isfinite(ih)||iw<=0||ih<=0||iw>native*2||ih>native*2)return native;
 layout_native_height=native;++height_reads;
 layout_icon_extent=std::fmax(iw,ih);
 layout_returned_height=home_dock::height(native,layout_icon_extent,__atomic_load_n(&layout_height_percent,__ATOMIC_ACQUIRE));
 return layout_returned_height;
}
// AOT can read the same height into D0, D1 or another FP register. Restore
// precisely that destination in our own full-register spill, preserving all
// other input values; the native position-cache constructor consumes D1.
extern "C" __attribute__((visibility("hidden"))) void layout_height_apply(double native,uintptr_t config,uintptr_t heap,uintptr_t nil,uintptr_t site,void*saved_vectors,uintptr_t caller_return){
 const uintptr_t offset=site-base;unsigned low=0,high=height_contract.count;
 while(low<high){unsigned mid=low+(high-low)/2;if(height_contract.sites[mid]<offset)low=mid+1;else high=mid;}
 if(low==height_contract.count||height_contract.sites[low]!=offset)return;
 const auto owner=height_contract.owners[low];
 if(kDockPositionHeightStore&&owner==height_contract.grid_height_getter&&caller_return==base+kDockPositionHeightReturn){
  home_dock::store_height_result(saved_vectors,height_contract.words[low],native);
  return;
 }
 const unsigned reads_before=height_reads;
 const double value=layout_height_value(native,config,heap,nil);
 const bool position=owner==kDockPositionCallback;
 if(height_reads!=reads_before&&position){
  position_native_height=native;position_icon_extent=layout_icon_extent;position_written_height=value;
  ++position_writes;
 }
 home_dock::store_height_result(saved_vectors,height_contract.words[low],value);
}
// The original callback passes D1 directly to the LayerPosition factory.
// Own this input even if the getter's inline object validation was bypassed.
extern "C" __attribute__((visibility("hidden"))) double layout_position_height(double native){
 if(!std::isfinite(native)||native<=0)return native;
 position_native_height=native;
 position_icon_extent=layout_icon_extent;
 const auto value=expected_parent_height();
 position_written_height.store(value,std::memory_order_relaxed);
 ++position_writes;
 return value;
}

static void layout_verify_parent_height(){
 if(!dock_owner_bound||layout_menu_visible()||!dock_has_writer())return;
 const auto generation=__atomic_load_n(&refresh_generation,__ATOMIC_ACQUIRE);
 if(position_missed_generation==generation||__atomic_load_n(&served_generation,__ATOMIC_ACQUIRE)!=generation)return;
 const double target=expected_parent_height();
 using Action=home_dock::ParentHeightRecovery::Action;
 const auto action=height_recovery.check(layout_parent_height,target);
 if(action==Action::None){
  if(report_dock_geometry&&target>0&&layout_parent_height>0&&
     !home_dock::ParentHeightRecovery::mismatch(layout_parent_height,target)&&height_reported_generation!=generation){
   height_reported_generation=generation;report_dock_geometry(generation,layout_parent_height,target);
  }
  return;
 }
 if(action==Action::Refresh){
  __atomic_store_n(&layout_relayout_pending,1,__ATOMIC_RELEASE);
  __atomic_add_fetch(&refresh_generation,1,__ATOMIC_RELEASE);
  ++dock_refresh_trace.requests;++height_recoveries;
 }
 request_frame();
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_set_dock_height(uint64_t percent){
 if(!ready||percent<home_dock::kMinHeightPercent||percent>home_dock::kMaxHeightPercent)return 0;
 // Missing optional height capability must never disable other accepted glass.
 // height_sites=0 remains explicit in the module diagnostics.
 if(requested_dock_geometry.update(true,percent))request_frame();
 return 1;
}
// Only read from the manager snapshot/diagnostic path. Actual cell offsets
// include the native delegate's horizontal shift. Remove the common origin
// (cells are wider than icons), retaining relative distances between icons.
extern "C" __attribute__((visibility("default"))) unsigned mi_home_dock_icons(float* centers){
 std::lock_guard<std::mutex>hold(dock_paint_mutex);
 const auto& g=dock_paint_geometry;
 const auto count=__atomic_load_n(&layout_data[15],__ATOMIC_ACQUIRE);
 if(!(g.icon>0&&g.scale>0&&g.width>g.height)||!count||count>16)return 0;
 if(count==1){centers[0]=.5f;return 1;}
 double offsets[16];
 for(unsigned j=0;j<count;++j){
  const auto bits=__atomic_load_n(&layout_data[16+j],__ATOMIC_RELAXED);
  memcpy(&offsets[j],&bits,sizeof(bits));
  if(!std::isfinite(offsets[j]))return 0;
 }
 if(__atomic_load_n(&layout_data[15],__ATOMIC_ACQUIRE)!=count)return 0;
 std::sort(offsets,offsets+count);
 const auto span=offsets[count-1]-offsets[0];
 if(!std::isfinite(span)||span<=0||std::abs(span-(g.width-g.height))>1.0)return 0;
 for(unsigned j=0;j<count;++j){
  if(j&&offsets[j]-offsets[j-1]<g.icon*.5)return 0;
  centers[j]=(offsets[j]-offsets[0])/span;
 }
 return count;
}
extern "C" __attribute__((visibility("default"))) bool mi_home_dock_baseline(float* out){
 std::lock_guard<std::mutex>hold(dock_paint_mutex);
 const auto& g=dock_paint_geometry;
 if(!(g.scale>0&&g.native_height>0&&g.maximum_margin>=0&&g.radius>=0&&g.height>0))return false;
 out[0]=g.viewport_w;out[1]=g.viewport_h;out[2]=g.maximum_margin*g.scale;
 out[3]=g.native_height*g.scale;out[4]=g.icon*g.scale;out[5]=g.radius*g.scale;
 out[6]=g.height*g.scale;out[7]=g.margin*g.scale;
 return true;
}
extern "C" __attribute__((visibility("default"))) void mi_home_observe_dock_paint(double x,double y,double w,double h,double scale,double radius){
 if(!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE))return;
 if(!__atomic_load_n(&layout_active,__ATOMIC_ACQUIRE)){
  if(layout_menu_visible())return;
  bool notify;
  {
   std::lock_guard<std::mutex>hold(dock_paint_mutex);
   notify=initial_paint.observe(__atomic_load_n(&refresh_generation,__ATOMIC_ACQUIRE),x,y,w,h,scale);
  }
  if(notify){initial_sample_ready.store(true,std::memory_order_release);request_frame();}
  return;
 }
 DockPaintGeometry g;{
  std::lock_guard<std::mutex>hold(dock_paint_mutex);
  g=dock_paint_geometry;
  if(radius>=0&&std::abs(scale-g.scale)<=.0001&&std::abs(h-g.height*scale)<scale&&
     std::abs(w-g.width*scale)<scale&&std::abs(x-g.viewport_w/2)<scale)
   dock_paint_geometry.radius=radius;
 }
 if(g.scale<=0||std::abs(scale-g.scale)>.0001)return;
 const auto generation=__atomic_load_n(&refresh_generation,__ATOMIC_ACQUIRE);
 if(g.generation!=generation)return;
 if(layout_menu_visible()){margin_alignment.discard(generation);return;}
 const bool settled=__atomic_load_n(&served_generation,__ATOMIC_ACQUIRE)==generation;
 if(margin_alignment.observe(generation,settled,g.viewport_w,g.viewport_h,scale,g.height,g.width,g.margin,x,y,w,h))request_frame();
 const double tolerance=std::fmax(1.,.25*scale);
 if(dock_paint_reported.load(std::memory_order_relaxed)!=generation&&settled&&
    std::abs(w-g.width*scale)<=tolerance&&std::abs(h-g.height*scale)<=tolerance&&
    std::abs(x-g.viewport_w/2)<=tolerance&&std::abs(g.viewport_h-y-h/2-g.margin*scale)<=tolerance&&
    dock_paint_reported.exchange(generation,std::memory_order_relaxed)!=generation){
  {
   std::lock_guard<std::mutex>hold(dock_paint_mutex);
   if(dock_paint_geometry.generation!=generation)return;
   dock_last_paint={generation,x-w*.5,g.viewport_w-x-w*.5,g.viewport_h-y-h*.5,h};
  }
  if(report_dock_geometry)report_dock_geometry(generation,h/scale,g.height);
  __android_log_print(ANDROID_LOG_INFO,"LiquidTabHomeLayout",
    "Dock painted generation=%u logical=%.3fx%.3f margin=%.3f center_px=%.1f,%.1f viewport_px=%.0fx%.0f measured_bottom=%.3f",
    generation,g.width,g.height,g.margin,x,y,g.viewport_w,g.viewport_h,(g.viewport_h-y-h/2)/scale);
 }
}
static bool layout_consume_alignment(){
 const auto generation=__atomic_load_n(&refresh_generation,__ATOMIC_ACQUIRE);
 if(layout_menu_visible()){margin_alignment.discard(generation);return false;}
 const bool local=local_stack_placement(generation);
 if(!margin_alignment.consume(generation,local?&retained_origin:nullptr))return false;
 if(layout_maximum_margin>=0)layout_outer_delta=layout_maximum_margin*(100-__atomic_load_n(&layout_margin_percent,__ATOMIC_ACQUIRE))/100.+margin_alignment.correction();
 __atomic_store_n(&layout_relayout_pending,1,__ATOMIC_RELEASE);__atomic_add_fetch(&refresh_generation,1,__ATOMIC_RELEASE);++dock_refresh_trace.requests;return true;
}
extern "C" __attribute__((visibility("default"))) double mi_home_get_dock_margin_baseline(){return layout_maximum_margin;}
extern "C" __attribute__((visibility("default"))) const char*mi_home_layout_diagnostic(){
 unsigned intact_sites=0;
 if(__atomic_load_n(&enabled,__ATOMIC_ACQUIRE))for(const auto& patch:patches){
  const auto site=base+patch.off;
  const auto target=reinterpret_cast<uintptr_t>(patch.relay);
  const auto expected=0x14000000u|uint32_t(((target-site)>>2)&0x3ffffffu);
  if(target&&__atomic_load_n(reinterpret_cast<const uint32_t*>(site),__ATOMIC_RELAXED)==expected)++intact_sites;
 }
 DockPaintSample paint;
 {std::lock_guard<std::mutex>hold(dock_paint_mutex);paint=dock_last_paint;}
 const bool aligned=paint.generation&&paint.generation==__atomic_load_n(&refresh_generation,__ATOMIC_ACQUIRE);
 static char text[1800];
 int prefix=aligned?snprintf(text,sizeof(text),"dock_paint_aligned=1 dock_lrbh_px=%.1f/%.1f/%.1f/%.1f ",
    paint.left,paint.right,paint.bottom,paint.height):snprintf(text,sizeof(text),"dock_paint_aligned=0 ");
 if(prefix<0||size_t(prefix)>=sizeof(text))return "";
 snprintf(text+prefix,sizeof(text)-prefix,"height_pct=%llu height_reads=%u height_sites=%u height_binding=%s native_h=%.3f returned_h=%.3f icon_extent=%.3f delegate_seen=%llu delegate_stage=%llu delegate_width=%.3f cell_h=%.3f center_y=%.3f center_shift=%.3f origin_correction=%.3f dock_build=%llu stage=%llu child_cid=%llu free=%llu prepare=%llu outer=%llu requests=%llu walks=%llu delivered=%llu missing=%llu phase=%llu native_margin=%.3f desired_margin=%.3f parent=%.3fx%.3f unlock_ready=%llu unlock_wrapped=%llu unlock_locations=%llu indicator_native=%u indicator_bound=%d indicator_reads=%llu position_written_h=%.3f height_recoveries=%u positioned_parent_bound=%d positioned_parent_refreshes=%llu position_calls=%llu position_matches=%u position_workers=%u position_misses=%u",
  (unsigned long long)layout_height_percent,height_reads,height_contract.count,height_contract.count?"ready":height_binding_error,layout_native_height,layout_returned_height,layout_icon_extent,(unsigned long long)layout_delegate_trace[0],(unsigned long long)layout_delegate_trace[1],reinterpret_cast<double*>(layout_delegate_trace)[2],reinterpret_cast<double*>(layout_delegate_trace)[3],reinterpret_cast<double*>(layout_data)[10],layout_shift,margin_alignment.correction(),(unsigned long long)layout_build_trace[0],(unsigned long long)layout_build_trace[1],(unsigned long long)layout_build_trace[2],(unsigned long long)layout_build_trace[3],
  (unsigned long long)layout_data[2],(unsigned long long)layout_data[36],(unsigned long long)dock_refresh_trace.requests,(unsigned long long)dock_refresh_trace.walks,(unsigned long long)dock_refresh_trace.delivered,(unsigned long long)dock_refresh_trace.missing,(unsigned long long)dock_refresh_trace.phase,layout_maximum_margin,reinterpret_cast<double*>(layout_data)[1],layout_parent_width,layout_parent_height,
  (unsigned long long)layout_unlock_ready,(unsigned long long)layout_unlock_wraps,(unsigned long long)layout_unlock_locations,
  height_contract.indicator_height_reads,height_contract.indicator_anchor!=0,(unsigned long long)layout_indicator_reads,
  position_written_height.load(std::memory_order_relaxed),height_recoveries.load(std::memory_order_relaxed),
  height_contract.layer_position_builder!=0,(unsigned long long)dock_refresh_trace.positioned,
  (unsigned long long)dock_refresh_trace.position,__atomic_load_n(&dock_position_matches,__ATOMIC_RELAXED),
  __atomic_load_n(&dock_position_workers,__ATOMIC_RELAXED),__atomic_load_n(&dock_position_misses,__ATOMIC_RELAXED));
 const auto used=strlen(text);
 const auto requested=requested_dock_geometry.latest();
 snprintf(text+used,sizeof(text)-used," position_recreated=%u position_fallback_stage=%u position_pool_entry=%lx requested_height=%u requested_margin=%u dock_menu=%u dock_deferrals=%u position_writes=%u dock_sites_protected=%u dock_sites_intact=%u drag_placeholder_bound=%u drag_placeholder_writes=%llu drag_placeholder_shift=%.3f",
  __atomic_load_n(&dock_position_recreated,__ATOMIC_RELAXED),__atomic_load_n(&dock_position_fallback_stage,__ATOMIC_RELAXED),
  __atomic_load_n(&dock_position_pool_entry,__ATOMIC_RELAXED),requested.height,requested.margin,
  unsigned(layout_menu_visible()),dock_menu_deferrals.load(std::memory_order_relaxed),position_writes.load(std::memory_order_relaxed),
  protected_dock_sites,intact_sites,unsigned(layout_drag_placeholder_x_return!=0),
  (unsigned long long)layout_drag_placeholder_writes,layout_drag_placeholder_shift);
 const auto end=strlen(text);
 snprintf(text+end,sizeof(text)-end," dock_dispatch=%s state_refresh=%u margin_reads=%u early_stack=%u stack_top=%.3f stack_bottom=%.3f cell_center=%.3f paint_baselines=%u",
  dock_direct_only()?"element":dock_has_writer()?"position":"stack",dock_direct_rebuilds,
  margin_samples,stack_before_viewport,layout_stack_top,layout_stack_bottom,layout_cell_center,paint_baselines);
 return text;
}
