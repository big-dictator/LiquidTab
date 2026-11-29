#include <android/log.h>
#include <link.h>
#include <dlfcn.h>
#include <sys/mman.h>
#include <unistd.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <mutex>
#include "protected_code_pages.h"
#ifndef LIQUIDTAB_LSP_INPROCESS
#include "dock_layout.generated.h"
#include "interaction_contract_v3.generated.h"
#include "scene_menu_background.generated.h"
#include "interaction_engine_v43.generated.h"
#include "kyant_engine.generated.h"
#include "scaffold_config.generated.h"
#include "semantics_provider.generated.h"
#include "search_owner_v2.generated.h"
#include "search_copies.generated.h"
#include "material_roles_v11.generated.h"
#include "shell_bootstrap.generated.h"
#include "native_readback.generated.h"
#include "menu_backdrop.generated.h"
#include "menu_compose.generated.h"
#include "menu_transition.generated.h"
#include "menu_opacity.generated.h"
#include "dock_refresh.generated.h"
#include "backdrop_lifecycle.generated.h"
#include "source_quality.generated.h"
#include "scene_transition.generated.h"
#include "widget_timing.generated.h"
#include "widget_snapshot.generated.h"
#include "widget_capture_plan.generated.h"
#include "widget_image_placement.generated.h"
#include "menu_animation.generated.h"
#endif
static uintptr_t engine,dart,rust;
static uintptr_t reclaim_entry,release_entry;
static unsigned engine_matches,dart_matches,rust_matches;
static bool ready,enabled;
static home_code_pages::Ranges protected_pages;
static std::mutex protected_pages_lock;
static uint64_t calls,skipped,reclaims;
extern "C" void mi_home_guard_hook();
extern "C" {__attribute__((visibility("hidden"))) void* mi_home_guard_original=nullptr;}
static int modules(dl_phdr_info* info,size_t,void*){
 if(info->dlpi_name&&strstr(info->dlpi_name,"/libhyper_os_flutter.so")){engine=info->dlpi_addr;++engine_matches;}
 if(info->dlpi_name&&strstr(info->dlpi_name,"/libapp.so")){dart=info->dlpi_addr;++dart_matches;}
 if(info->dlpi_name&&strstr(info->dlpi_name,"/libapp_launcher.so")){rust=info->dlpi_addr;++rust_matches;}
 return 0;
}
extern "C" __attribute__((visibility("hidden"))) bool mi_home_guard_reclaim(void* address,size_t length,const void* pin,size_t* released){
 auto native=reinterpret_cast<bool(*)(void*,size_t,const void*,size_t*)>(mi_home_guard_original);
 if(!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE))return native(address,length,pin,released);
 size_t protected_bytes=0;
 std::lock_guard<std::mutex> hold(protected_pages_lock);
 bool result=protected_pages.apply(reinterpret_cast<uintptr_t>(address),length,
  [&](uintptr_t p,size_t n){return native(reinterpret_cast<void*>(p),n,pin,released);},protected_bytes);
 __atomic_add_fetch(&calls,1,__ATOMIC_RELAXED);
 __atomic_add_fetch(&skipped,protected_bytes,__ATOMIC_RELAXED);
 return result;
}
static unsigned char saved[4];static unsigned char* relay;
static void jump(unsigned char* p,void* target){const uint32_t code[2]={0x58000051,0xd61f0220};memcpy(p,code,8);memcpy(p+8,&target,8);}
static bool patch(bool on){
 const size_t page=getpagesize();auto* target=reinterpret_cast<unsigned char*>(reclaim_entry);
 uintptr_t low=reinterpret_cast<uintptr_t>(target)&~(page-1);
 if(on&&!relay){
  for(uintptr_t delta=page;delta<0x07f00000&&!relay;delta+=page)for(int side=0;side<2;side++){
   uintptr_t hint=side?low-delta:low+delta;
   void* memory=mmap(reinterpret_cast<void*>(hint),page,PROT_READ|PROT_WRITE,MAP_PRIVATE|MAP_ANONYMOUS|MAP_FIXED_NOREPLACE,-1,0);
   if(memory!=MAP_FAILED){relay=static_cast<unsigned char*>(memory);break;}
  }
  if(!relay)return false;
  jump(relay,reinterpret_cast<void*>(mi_home_guard_hook));memcpy(relay+32,target,4);jump(relay+36,target+4);
  __builtin___clear_cache(reinterpret_cast<char*>(relay),reinterpret_cast<char*>(relay+64));
  if(mprotect(relay,page,PROT_READ|PROT_EXEC))return false;
  mi_home_guard_original=relay+32;
 }
 if(mprotect(reinterpret_cast<void*>(low),page,PROT_READ|PROT_WRITE|PROT_EXEC))return false;
 if(on){intptr_t delta=relay-target;uint32_t branch=0x14000000|((delta>>2)&0x03ffffff);__atomic_store_n(reinterpret_cast<uint32_t*>(target),branch,__ATOMIC_RELEASE);}
 else memcpy(target,saved,4);
 __builtin___clear_cache(reinterpret_cast<char*>(target),reinterpret_cast<char*>(target+4));
 return mprotect(reinterpret_cast<void*>(low),page,PROT_READ|PROT_EXEC)==0;
}
static bool code_matches(uintptr_t target,const unsigned char* bytes){
 const auto* actual=reinterpret_cast<const unsigned char*>(target);
 if(memcmp(actual+4,bytes+4,20))return false;
 uint32_t word;memcpy(&word,actual,4);
 return !memcmp(actual,bytes,4)||(word>>26)==5;
}
__attribute__((constructor)) static void prepare(){
 char name[128]{};FILE* f=fopen("/proc/self/cmdline","r");if(!f)return;fread(name,1,127,f);fclose(f);if(strcmp(name,"com.miui.home"))return;
 dl_iterate_phdr(modules,nullptr);if(engine_matches!=1||dart_matches!=1||rust_matches!=1)return;
#include "cold_guard.generated.h"
 if(!kGuardReclaimHelper||!kGuardReleaseCold)return;
 for(const auto& check:kGuardChecks)if(memcmp(reinterpret_cast<void*>(engine+check.offset),check.bytes,24))return;
#ifdef LIQUIDTAB_LSP_INPROCESS
 if(!protected_pages.add_page(engine+kGuardReclaimHelper,getpagesize()))return;
#else
 for(const auto& check:kNativeChecks)if(!code_matches(engine+check.offset,check.bytes))return;
 if(!code_matches(rust+kRustSemantics,kSemanticsBytes)||!code_matches(engine+kSemanticsEnabled,kSemanticsEnabledBytes))return;
 for(const auto& check:kSearchChecks)if(!code_matches(dart+check.offset,check.bytes))return;
 if(!code_matches(engine+kSearchShared,kSearchSharedBytes))return;
 for(const auto& check:kDockLayoutChecks)if(!code_matches(dart+check.offset,check.bytes))return;
 // The owned producer exposes the verified allocation target; no class-name map.
 void* producer=dlopen("/data/local/tmp/liquidtab-home-probe/libliquidtab_home_probe_v3.so",RTLD_NOW|RTLD_NOLOAD);if(!producer)return;
 auto target=reinterpret_cast<uintptr_t(*)()>(dlsym(producer,"mi_home_bridge_target"));
 const auto scaffold=target?target():0;
 if(!scaffold)return;
 const uintptr_t entries[]={dart+kShortcutAnimateCapability,dart+kShortcutAnimateFirst,dart+kShortcutAnimateSecond,dart+kWidgetPlan_async_join,dart+kWidgetPlan_picture_join,dart+kWidgetPlan_generic_join,engine+kWidgetImage_draw,engine+kWidgetSnapshot_call,dart+kWidgetTiming_alpha_join,dart+kWidgetTiming_source_join,dart+kMenuClassicReady,dart+kBackdropDimColorFirst,dart+kBackdropDimColorSecond,dart+kLauncherBackdropVisible,dart+kMenuOpacityForce,dart+kMenuFrameBegin,dart+kMenuFrameCapture,dart+kMenuFrameApply,dart+kMenuFrameAlpha,dart+kBackdropCreateArgs,dart+kBackdropEnabledSetter,dart+kBackdropUpdated,dart+kDimObserve,dart+kLayerAlphaObserve,dart+kLayerScaleObserve,rust+kQualityVsync,rust+kRustQualityAdd,rust+kRustQualityReadd,dart+kMenuComposeReady,dart+kMenuBackdropCreate,dart+kMenuBackdropUpdate,engine+kNativeNeedsReadback,engine+kEngineEndReplay,engine+kShellFrame,engine+kShellFrameThunk,dart+kRoleGlassFactory,dart+kRoleDarkFactory,dart+kRoleLightFactory,dart+kRoleNativeReady,dart+kRoleBootstrap,dart+kTarget,rust+kRustSemantics,engine+kSemanticsEnabled,
  dart+kSearchCapsuleBuild,dart+kSearchTap,engine+kSearchShared,
  engine+kEngineClipGeometry,engine+kEngineRuntimeRender,engine+kEngineSaveLayer,engine+kEngineHyperMaterial,
  engine+kGuardReclaimHelper,dart+kDockShouldRelayout,dart+kDockRefreshChoose,dart+kDockRefreshInvoke,dart+kDockOuterMargin,dart+kDockBuild,dart+kDockMargin,dart+kDockCenter,dart+kDockDelegate,dart+kDockXFull,dart+kDockXPacked,dart+kFolderSource,dart+kFolderSourceClear,dart+kSourceAnchorJoin,dart+kShortcutBlurJoin,dart+kShortcutSceneRadius,dart+kSceneRadiusObserve,engine+kRuntimeSnapshotJoin};
 for(uintptr_t entry:entries)if(!protected_pages.add_page(entry==dart+kTarget?scaffold:entry,getpagesize()))return;
#endif
 reclaim_entry=engine+kGuardReclaimHelper;release_entry=engine+kGuardReleaseCold;
 memcpy(saved,reinterpret_cast<void*>(reclaim_entry),4);ready=true;
 __android_log_print(ANDROID_LOG_INFO,"LiquidTabHomeCodeGuard","verified target-only code exclusions: ranges=%u bytes=%zu",protected_pages.count(),protected_pages.bytes());
}
#ifdef LIQUIDTAB_LSP_INPROCESS
// Each adapter registers the actual page at the point where it makes its
// verified target writable. The guard no longer owns other adapters' PCs.
extern "C" __attribute__((visibility("default"))) bool mi_home_guard_protect_target(uintptr_t start,size_t length){
 const size_t page=getpagesize();
 if(!ready||!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE)||!length||length>2*page||
    (start&(page-1))||(length&(page-1))||length>UINTPTR_MAX-start)return false;
 struct Range{uintptr_t start,end;unsigned matches;} range{start,start+length,0};
 dl_iterate_phdr([](dl_phdr_info* info,size_t,void* data){
  auto& r=*static_cast<Range*>(data);
  if(info->dlpi_addr!=engine&&info->dlpi_addr!=dart&&info->dlpi_addr!=rust)return 0;
  const auto page=uintptr_t(getpagesize());
  for(unsigned i=0;i<info->dlpi_phnum;i++){
   const auto& ph=info->dlpi_phdr[i];
   if(ph.p_type!=PT_LOAD||!(ph.p_flags&PF_X)||!ph.p_memsz)continue;
   const auto lo=info->dlpi_addr+ph.p_vaddr;
   const auto hi=lo+ph.p_memsz;
   if(r.start>=(lo&~(page-1))&&r.end<=((hi+page-1)&~(page-1)))++r.matches;
  }
  return 0;
 },&range);
 if(range.matches!=1)return false;
 const uintptr_t pages[]={start,start+page};
 std::lock_guard<std::mutex> hold(protected_pages_lock);
 return protected_pages.add_pages(pages,length/page,page);
}
#endif
extern "C" __attribute__((visibility("default"))) uintptr_t mi_home_bridge_target(){return ready?reclaim_entry:0;}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_status(){return (__atomic_load_n(&calls,__ATOMIC_RELAXED)<<8)|(ready?1:0)|(enabled?2:0);}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_metrics(){return __atomic_load_n(&skipped,__ATOMIC_RELAXED);}
// Called by the verified Dock adapter before it publishes any branch patches.
// Synchronize with reclaim so an older call cannot discard a newly patched page
// after registration returns. The original helper only calls madvise.
extern "C" __attribute__((visibility("default"))) bool mi_home_guard_protect_dock(const uintptr_t* sites,unsigned count){
 if(!ready||!sites||!count||count>80)return false;
 uintptr_t addresses[80];
 for(unsigned i=0;i<count;++i){
  if(!sites[i]||sites[i]>UINTPTR_MAX-dart)return false;
  addresses[i]=dart+sites[i];
 }
 std::lock_guard<std::mutex> hold(protected_pages_lock);
 return protected_pages.add_pages(addresses,count,getpagesize());
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_set_enabled(int value){
 if(!ready)return 0;if(!value)enabled=false;if(!patch(value!=0))return 0;if(value)enabled=true;return mi_home_bridge_status();
}
// Diagnostic export: run the original cold-page release with our exclusions.
// The loader calls this only with peers running, never during patch installation.
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_guard_verify_reclaim(){
 if(!enabled)return 0;reinterpret_cast<void(*)(int)>(release_entry)(1);
 return __atomic_add_fetch(&reclaims,1,__ATOMIC_RELAXED);
}
