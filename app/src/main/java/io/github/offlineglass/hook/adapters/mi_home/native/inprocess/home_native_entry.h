#pragma once
#include "home_config_protocol.h"
#include "home_package_identity.h"
#include "home_content_bootstrap.h"
#include "home_worker_timing.h"
#include "runtime_generation.generated.h"
#include <errno.h>
#include <poll.h>
#include <pthread.h>
#include <sys/eventfd.h>
#include <sys/stat.h>
#include <unistd.h>
#include <signal.h>
#include <atomic>
#include <chrono>
#include <condition_variable>

// LSPosed's public native ABI. Framework scope and loading are authoritative.
struct NativeAPIEntries{uint32_t version;int(*hook)(void*,void*,void**);int(*unhook)(void*);};
using HomeLibraryLoaded=void(*)(const char*,void*);
static const NativeAPIEntries*home_api;
#include "assistant_scene_runtime.h"
#include "assistant_scale_runtime.h"
static std::atomic<unsigned> home_manager_appid;
static int home_worker_pid;
static std::atomic<int> home_entry_pid;
static char home_directory[4096];
static std::atomic<void*>home_runtime;
static void(*home_runtime_retain)(void*);
static void(*home_runtime_release)(void*);
static void*(*home_asset_original)(void*);
static void*(*home_resolver_original)(void* const*);
enum class HomeRuntimeSource : unsigned { None, AssetManager, ContentResolver };
static std::atomic<HomeRuntimeSource>home_runtime_source;
static std::atomic<bool>home_images_ready;
static std::mutex home_observer_mutex;
static bool home_asset_attempted,home_resolver_attempted;
static int home_wakeup=-1;
static HomeConfigInbox home_inbox;
static std::atomic<bool> home_reload_requested;
static int64_t home_applied_revision;
static std::atomic<bool>home_endpoint_dead{true};
static AIBinder*home_endpoint;
static AIBinder*home_callback;
static AIBinder_DeathRecipient*home_death;
static std::atomic<uintptr_t>home_connection_epoch;
static void*home_death_cookie;
static constexpr char home_endpoint_descriptor[]="io.github.offlineglass.home.Settings";
static constexpr char home_callback_descriptor[]="io.github.offlineglass.home.SettingsCallback";

extern "C" {
__attribute__((visibility("hidden"))) unsigned mi_home_widget_startup_pending;
__attribute__((visibility("hidden"))) void* mi_home_widget_startup_original;
void mi_home_widget_startup_hook();
}
static std::mutex home_widget_startup_mutex;
static std::condition_variable home_widget_startup_changed;
static std::atomic<unsigned> home_widget_startup_binding;
static std::atomic<unsigned> home_widget_startup_wait_ms;
static unsigned home_first_config_ms,home_first_prepare_ms;
enum class HomeWidgetStartup { WaitingForSettings, Applying, Complete };
static HomeWidgetStartup home_widget_startup=HomeWidgetStartup::WaitingForSettings;

extern "C" __attribute__((visibility("hidden"))) void mi_home_await_widget_startup(){
 const auto begin=std::chrono::steady_clock::now();
 std::unique_lock<std::mutex>hold(home_widget_startup_mutex);
 if(home_widget_startup==HomeWidgetStartup::Complete)return;
 // Wait briefly for an authenticated snapshot. Only a snapshot requiring
 // widget material ownership gets the remaining one-time startup budget.
 if(home_runtime_source.load(std::memory_order_acquire)!=HomeRuntimeSource::None)
  home_widget_startup_changed.wait_until(hold,begin+std::chrono::milliseconds(160),[]{
   return home_widget_startup!=HomeWidgetStartup::WaitingForSettings;
  });
 if(home_widget_startup==HomeWidgetStartup::Applying)
  home_widget_startup_changed.wait_until(hold,begin+std::chrono::milliseconds(1300),[]{
   return home_widget_startup==HomeWidgetStartup::Complete;
  });
 const bool ready=home_widget_startup==HomeWidgetStartup::Complete;
 if(!ready){
  home_widget_startup=HomeWidgetStartup::Complete;
  __atomic_store_n(&mi_home_widget_startup_pending,0u,__ATOMIC_RELEASE);
  home_widget_startup_changed.notify_all();
 }
 const unsigned elapsed=std::chrono::duration_cast<std::chrono::milliseconds>(
  std::chrono::steady_clock::now()-begin).count();
 if(!ready)home_widget_startup_wait_ms.store(1000+elapsed,std::memory_order_relaxed);
 else{
  unsigned unseen=0;
  home_widget_startup_wait_ms.compare_exchange_strong(unseen,elapsed+1,std::memory_order_relaxed);
 }
}
static void home_complete_initial_config(){
 {
  std::lock_guard<std::mutex>hold(home_widget_startup_mutex);
  home_widget_startup=HomeWidgetStartup::Complete;
  __atomic_store_n(&mi_home_widget_startup_pending,0u,__ATOMIC_RELEASE);
 }
 home_widget_startup_changed.notify_all();
}
// The authenticated configuration is available before the visual payloads
// finish loading. Native/liquid ownership changes already restart this process.
static std::atomic<bool> home_full_resolution;
static std::atomic<unsigned> home_capture_binding,home_capture_changes;
using HomeWindowAction=uintptr_t(*)(void*);
static HomeWindowAction home_add_window,home_update_window;
template<bool Creating>
static uintptr_t home_window_action(void* window){
 if(home_capture::full_size(window,launcher_platform_sites().capture,Creating,
       home_full_resolution.load(std::memory_order_acquire)))
  home_capture_changes.fetch_add(1,std::memory_order_relaxed);
 return (Creating?home_add_window:home_update_window)(window);
}
static void home_bind_capture(){
 unsigned unseen=0;
 if(!home_capture_binding.compare_exchange_strong(unseen,1))return;
 const auto& sites=launcher_platform_sites().capture;
 if(!sites.add||!sites.enhance){
  home_capture_binding.store(4);
  return;
 }
 // Both Rust entries own a single mutable window. Preserve the native result.
 // No on_vsync calls, locks, synthetic lifecycle callbacks or per-frame scan.
 unsigned status=0;
 if(!home_api->hook(reinterpret_cast<void*>(sites.add),reinterpret_cast<void*>(home_window_action<true>),
      reinterpret_cast<void**>(&home_add_window)))status|=1;
 if(!home_api->hook(reinterpret_cast<void*>(sites.enhance),reinterpret_cast<void*>(home_window_action<false>),
      reinterpret_cast<void**>(&home_update_window)))status|=2;
 home_capture_binding.store(8|status);
}
static void home_share_initial_widget_config(const int* values){
 home_full_resolution.store(values[0]&&values[3],std::memory_order_release);
 {
  std::lock_guard<std::mutex>hold(home_widget_startup_mutex);
  if(home_widget_startup!=HomeWidgetStartup::WaitingForSettings)return;
  const bool owns_backdrop=home_widget_decoration_drawables(values)||home_step_backdrop(values)||
   home_calendar_tint_rule(values);
  home_widget_startup=owns_backdrop?HomeWidgetStartup::Applying:HomeWidgetStartup::Complete;
  if(!owns_backdrop)__atomic_store_n(&mi_home_widget_startup_pending,0u,__ATOMIC_RELEASE);
 }
 home_widget_startup_changed.notify_all();
}
static void home_bind_widget_startup(){
 unsigned unseen=0;
 if(!home_widget_startup_binding.compare_exchange_strong(unseen,1))return;
 HomeMaterialRoleSites sites{};
 if(!mi_home_resolve_material_roles(&sites,sizeof(sites))||!sites.widget_decoration.inflate_begin){
  home_widget_startup_binding.store(3);
  return;
 }
 LauncherImage image{"libapp.so"};
 dl_iterate_phdr(LauncherImage::visit,&image);
 if(image.count!=1){
  home_widget_startup_binding.store(3);
  return;
 }
 {
  std::lock_guard<std::mutex>hold(home_widget_startup_mutex);
  if(home_widget_startup==HomeWidgetStartup::Complete)return;
  __atomic_store_n(&mi_home_widget_startup_pending,1u,__ATOMIC_RELEASE);
 }
 auto entry=reinterpret_cast<void*>(image.base+sites.widget_decoration.inflate_begin);
 if(home_api->hook(entry,reinterpret_cast<void*>(mi_home_widget_startup_hook),&mi_home_widget_startup_original)==0){
  home_widget_startup_binding.store(2);
  return;
 }
 __atomic_store_n(&mi_home_widget_startup_pending,0u,__ATOMIC_RELEASE);
 home_widget_startup_changed.notify_all();
 home_widget_startup_binding.store(3);
}

static bool home_trusted_manager(unsigned uid){
 if(uid<10000||uid/100000!=getuid()/100000)return false;
 if(home_manager_appid.load())return home_peer_allowed(home_manager_appid.load(),getuid(),uid);
 if(!home_package_uid(uid,"io.github.offlineglass"))return false;
 home_manager_appid=uid%100000;return true;
}
static std::string home_private_file(const char*leaf){
 char base[256];snprintf(base,sizeof(base),"/data/user_de/%u/com.miui.home/files",getuid()/100000);mkdir(base,0700);
 return std::string(base)+"/"+leaf;
}
static std::string home_metrics(){
 const auto arena=relay_pool.metrics();std::string result=" relay_pages="+std::to_string(arena>>32)+" relay_slots="+std::to_string(uint32_t(arena));
 result+=" widget_startup="+std::to_string(home_widget_startup_binding.load())+"/"+
         std::to_string(home_widget_startup_wait_ms.load())+"/"+
         std::to_string(home_first_config_ms)+"/"+std::to_string(home_first_prepare_ms);
 result+=" assistant_scale_binding="+std::to_string(assistant_scale_binding.load());
 result+=" assistant_scene="+std::to_string(assistant_scene_bindings.load())+"/"+
         std::to_string(__atomic_load_n(&lt_scene_hits,__ATOMIC_RELAXED))+"/"+
         std::to_string(__atomic_load_n(&lt_immediate_hits,__ATOMIC_RELAXED))+"/"+
         std::to_string(__atomic_load_n(&lt_wallpaper_hits,__ATOMIC_RELAXED));
 const auto source=home_runtime_source.load(std::memory_order_acquire);
 if(source!=HomeRuntimeSource::None)
  result+=source==HomeRuntimeSource::AssetManager?" runtime_source=asset_manager":" runtime_source=content_resolver";
 for(unsigned i=0;i<9;i++){
  if(parts[i].status)result+=" p"+std::to_string(i)+"="+std::to_string(parts[i].status());
  if(!parts[i].rejection.empty())result+=" rejected_p"+std::to_string(i)+"="+parts[i].rejection;
 }
 const auto glass=parts[8].status?parts[8].status():0;
 const char* glass_state="unavailable";
 if(glass&4)glass_state="failed";
 else if(glass&8)glass_state="native_material";
 else if(glass&2)glass_state=(glass>>8)?"filter_applied":"waiting_for_draw";
 else if(glass&1)glass_state="available";
 result+=" glass_state="+std::string(glass_state);
 result+=" capture="+std::to_string(home_capture_binding.load())+"/"+std::to_string(home_capture_changes.load());
 if(parts[8].handle){
  if(auto texture=reinterpret_cast<uint32_t(*)()>(dlsym(parts[8].handle,"mi_home_wallpaper_size"))){
   const auto dim=texture();
   result+=" wallpaper="+std::to_string(dim>>16)+"x"+std::to_string(dim&65535u);
  }
  if(previous[3]){
   result+=" glasmio_diffusion="+std::to_string(previous[35]);
  }
  if(auto events=reinterpret_cast<unsigned(*)()>(dlsym(parts[8].handle,"mi_home_surface_events")))
  {
   const unsigned bits=events();
   result+=" surfaces="+std::to_string(bits)+" dock_bg="+std::to_string(previous[31]);
   if(bits&1024)result+=" dock_scene=mapped";
   if(bits&2048)result+=" dock_slot=measured";
   if(bits&4096)result+=" dock_key=anonymous";
   if(bits&8192)result+=" dock_rebound=1";
   if(bits&16384)result+=" dock_missing_clip=1";
  }
  if((glass&8)&&parts[8].mode){
   if(auto edges=reinterpret_cast<void(*)(uint64_t*)>(dlsym(parts[8].handle,"mi_home_native_edges"))){
    uint64_t values[4]{};edges(values);result+=" native_edges=";
    for(auto v:values)result+=std::to_string(v>>32)+">"+std::to_string(uint32_t(v))+"/";
   }
  }
  if(parts[7].handle){
   float g[8]{};
   auto baseline=reinterpret_cast<bool(*)(float*)>(dlsym(parts[7].handle,"mi_home_dock_baseline"));
   if(baseline&&baseline(g)){
    result+=" dock_viewport=";
    for(float value:g)result+=std::to_string(int(value+.5f))+"/";
    if(auto icons=reinterpret_cast<unsigned(*)(float*)>(dlsym(parts[7].handle,"mi_home_dock_icons"))){
     float positions[16];
     const auto count=icons(positions);
     result+=" dock_centers=";
     for(unsigned j=0;j<count;j++)
      result+=std::to_string(int(g[7]+g[6]*.5f+positions[j]*(g[0]-2*g[7]-g[6])+.5f))+"/";
    }
   }
  }
  auto optics=reinterpret_cast<void(*)(uint64_t*)>(dlsym(parts[8].handle,"mi_home_widget_optics_receipt"));
  if(optics){
   uint64_t rows[17]{};optics(rows);
   result+=" widget_native_clips="+std::to_string(rows[16])+" widget_optics=";
   for(unsigned i=0;i<16;i+=2){
    if(!rows[i])continue;
    const auto draw=rows[i+1];
    for(unsigned j=0;j<4;++j)result+=std::to_string(int16_t(rows[i]>>(16*j)))+"/";
    result+=std::to_string(draw&255)+"/"+std::to_string((draw>>8)&255)+"/"+
      std::to_string((draw>>16)&255)+"/"+std::to_string((draw>>24)&255)+"/"+
      std::to_string(draw>>32)+",";
   }
  }
  auto contours=reinterpret_cast<void(*)(uint64_t*)>(dlsym(parts[8].handle,"mi_home_widget_native_contours"));
  if(contours){
   uint64_t rows[16]{};contours(rows);
   result+=" widget_native_contours=";
   for(unsigned i=0;i<16;i+=2){
    if(!rows[i])continue;
    for(unsigned j=0;j<4;++j)result+=std::to_string(int16_t(rows[i]>>(16*j)))+"/";
    result+=std::to_string(uint32_t(rows[i+1]))+"/"+std::to_string(rows[i+1]>>32)+",";
   }
  }
  auto scene=dlsym(parts[8].handle,"mi_home_scene_only_paints");
  if(scene)result+=" scene_only_paints="+std::to_string(reinterpret_cast<uint64_t(*)()>(scene)());
  if(parts[5].handle){
   auto clip_bindings=reinterpret_cast<uint64_t(*)()>(dlsym(parts[5].handle,"mi_home_widget_clip_bindings"));
   if(clip_bindings)result+=" widget_clip_bindings="+std::to_string(clip_bindings());
   auto binding=reinterpret_cast<uint64_t(*)()>(dlsym(parts[5].handle,"mi_home_maml_radius_binding"));
   if(binding){
    const uint64_t status=binding();
    result+=" maml_radius_binding="+std::to_string(status&1)+"/"+std::to_string(status>>1);
   }
   auto maml=reinterpret_cast<uint64_t(*)()>(dlsym(parts[5].handle,"mi_home_maml_radius_receipt"));
   const uint64_t radius=maml?maml():0;
   if(radius)result+=" maml_radius="+std::to_string(radius&0xffffff)+"/"+
    std::to_string((radius>>24)&0xffffff)+"/"+std::to_string(radius>>48);
  auto stack=reinterpret_cast<uint64_t(*)()>(dlsym(parts[5].handle,"mi_home_widget_stack_background_receipt"));
  const uint64_t backdrop=stack?stack():0;
  result+=" widget_stack_background="+std::to_string(backdrop&1)+"/"+std::to_string(backdrop>>1);
  }
  auto folders=reinterpret_cast<void(*)(uint64_t*)>(dlsym(parts[8].handle,"mi_home_folder_shape_receipt"));
  if(folders){
   uint64_t rows[32]{};folders(rows);result+=" folder_shapes=";
   for(unsigned i=0;i<32;i+=2){
    if(!rows[i])continue;
    for(unsigned j=0;j<4;++j)result+=std::to_string(int16_t(rows[i]>>(16*j)))+"/";
    const auto shape=rows[i+1];
    result+=std::to_string(shape&65535)+"/"+std::to_string((shape>>16)&32767)+
            "/"+std::to_string(shape>>31)+",";
   }
  }
  auto large=reinterpret_cast<uint64_t(*)()>(dlsym(parts[8].handle,"mi_home_large_folder_paints"));
  if(large)result+=" large_folder_paints="+std::to_string(large());
  auto shape=reinterpret_cast<unsigned(*)()>(dlsym(parts[8].handle,"mi_home_large_folder_drawn_shape"));
  if(shape){const unsigned v=shape();result+=" large_folder_drawn="+std::to_string(v&65535)+"/"+std::to_string(v>>16);}
  auto drawn=reinterpret_cast<unsigned(*)()>(dlsym(parts[8].handle,"mi_home_desktop_tint_drawn"));
  if(drawn){
   const auto tint=drawn();
   if(tint<=228)result+=" desktop_tint_drawn="+std::to_string(tint&127)+" desktop_dark_drawn="+std::to_string(tint>>7);
  }
  auto menu_drawn=reinterpret_cast<unsigned(*)()>(dlsym(parts[8].handle,"mi_home_menu_tint_drawn"));
  auto surface_drawn=reinterpret_cast<unsigned(*)(unsigned)>(dlsym(parts[8].handle,"mi_home_drawn_surface_tint"));
  if(surface_drawn){
   const auto folder=surface_drawn(0),dock=surface_drawn(1);
   if(folder<=228)result+=" folder_dark_drawn="+std::to_string(folder>>7);
   if(dock<=228)result+=" dock_dark_drawn="+std::to_string(dock>>7);
  }
  if(menu_drawn){
   const auto tint=menu_drawn();
   if(tint<=228)result+=" menu_tint_drawn="+std::to_string(tint&127)+" menu_dark_drawn="+std::to_string(tint>>7);
  }
 }
 if(parts[6].handle){
  auto describe=reinterpret_cast<const char*(*)()>(dlsym(parts[6].handle,"mi_home_dim_diagnostic"));
  if(describe)result+=" "+std::string(describe());
 }
 if(parts[5].handle){
  auto night=reinterpret_cast<unsigned(*)()>(dlsym(parts[5].handle,"mi_home_platform_night"));
  if(night)result+=" launcher_night="+std::to_string(night());
  auto decorations=reinterpret_cast<void(*)(uint64_t*)>(dlsym(parts[5].handle,"mi_home_widget_decoration_counts"));
  if(decorations){
   uint64_t counts[8]{};decorations(counts);
   result+=" widget_decoration="+std::to_string(counts[0])+"/"+std::to_string(counts[1])+
           "/"+std::to_string(counts[2])+"/"+std::to_string(counts[3])+
           " widget_decoration_preview="+std::to_string(counts[4])+
           " widget_decoration_path="+std::to_string(counts[5])+"/"+std::to_string(counts[6])+
           " widget_decoration_resources="+std::to_string(uint32_t(counts[7]))+"/"+std::to_string(counts[7]>>32);
  }
  auto steps=reinterpret_cast<uint64_t(*)()>(dlsym(parts[5].handle,"mi_home_step_backdrop_receipt"));
  if(steps){
   const auto receipt=steps();
   result+=" step_backdrop="+std::to_string(receipt&1)+"/"+std::to_string(receipt>>1);
  }
  auto calendar=reinterpret_cast<void(*)(uint64_t*)>(dlsym(parts[5].handle,"mi_home_calendar_tint_counts"));
  if(calendar){
   uint64_t counts[4]{};calendar(counts);
   result+=" calendar_tint="+std::to_string(counts[0])+"/"+std::to_string(uint32_t(counts[1]))+
           "/"+std::to_string(counts[1]>>32)+"/"+std::to_string(counts[2])+"/"+std::to_string(counts[3]);
  }
  auto folders=reinterpret_cast<void(*)(uint64_t*)>(dlsym(parts[5].handle,"mi_home_folder_role_counts"));
  auto folderLayers=reinterpret_cast<void(*)(uint64_t*)>(dlsym(parts[5].handle,"mi_home_folder_layer_counts"));
  if(folderLayers){
   uint64_t counts[6]{};folderLayers(counts);
   result+=" folder_scene_filter="+std::to_string(counts[0])+"/"+std::to_string(counts[1])+
           "/"+std::to_string(counts[2])+" folder_scene_roles="+std::to_string(counts[3])+
           "/"+std::to_string(counts[4])+"/"+std::to_string(counts[5]);
  }
  auto preview_owner=reinterpret_cast<uint64_t(*)()>(dlsym(parts[5].handle,"mi_home_folder_preview_owner"));
  if(preview_owner)result+=" folder_preview_owner="+std::to_string(preview_owner());
  if(folders){
   uint64_t counts[6]{};folders(counts);
   result+=" folder_role="+std::to_string(counts[0])+"/"+std::to_string(counts[1])+
           "/"+std::to_string(counts[2])+"/"+std::to_string(counts[3])+
           "/"+std::to_string(counts[4])+"/"+std::to_string(counts[5]);
  }
  auto foreground=reinterpret_cast<void(*)(uint64_t*)>(dlsym(parts[5].handle,"mi_home_menu_foreground_counts"));
  auto dividers=reinterpret_cast<unsigned(*)()>(dlsym(parts[5].handle,"mi_home_menu_dividers"));
  if(dividers){
   const auto state=dividers();
   result+=" menu_dividers="+std::to_string(state&3)+"/"+std::to_string(state>>2);
  }
  if(foreground){
   uint64_t counts[4]{};foreground(counts);
   result+=" menu_foreground="+std::to_string(counts[0])+"/"+std::to_string(counts[1])+
           "/"+std::to_string(counts[2])+"/"+std::to_string(counts[3]);
  }
 }
 if(parts[7].handle){auto describe=reinterpret_cast<const char*(*)()>(dlsym(parts[7].handle,"mi_home_layout_diagnostic"));if(describe)result+=" "+std::string(describe());}
 if(parts[5].handle){
  auto captures=reinterpret_cast<unsigned(*)()>(dlsym(parts[5].handle,"mi_home_widget_filter_epoch"));
  if(captures)result+=" widget_native="+std::to_string(captures());
  auto clones=reinterpret_cast<unsigned(*)()>(dlsym(parts[5].handle,"mi_home_widget_clone_matches"));
  if(clones)result+=" widget_clone="+std::to_string(clones());
  auto handoffs=reinterpret_cast<void(*)(uint64_t*)>(dlsym(parts[5].handle,"mi_home_widget_handoff_counts"));
  if(handoffs){uint64_t counts[2]{};handoffs(counts);
   result+=" widget_lazy_handoff="+std::to_string(counts[0])+" widget_native_handoff="+std::to_string(counts[1]);}
  auto flights=reinterpret_cast<void(*)(uint64_t*)>(dlsym(parts[5].handle,"mi_home_widget_return_directions"));
  if(flights){uint64_t counts[2]{};flights(counts);
   result+=" widget_flight_push="+std::to_string(counts[0])+" widget_flight_pop="+std::to_string(counts[1]);}
  auto floating=reinterpret_cast<void(*)(uint64_t*)>(dlsym(parts[5].handle,"mi_home_widget_floating_counts"));
  if(floating){uint64_t counts[3]{};floating(counts);
   result+=" widget_floating="+std::to_string(counts[0])+"/"+std::to_string(counts[1])+"/"+std::to_string(counts[2]);}


 }
 if(parts[8].handle){
  auto paints=reinterpret_cast<uint64_t(*)()>(dlsym(parts[8].handle,"mi_home_widget_glass_paints"));
  if(paints)result+=" widget_paints="+std::to_string(paints());
  auto baked=reinterpret_cast<uint64_t(*)()>(dlsym(parts[8].handle,"mi_home_widget_capture_contours"));
  if(baked)result+=" widget_baked_contours="+std::to_string(baked());
  auto shapes=reinterpret_cast<void(*)(uint64_t*)>(dlsym(parts[8].handle,"mi_home_widget_shape_receipt"));
  if(shapes){
   uint64_t rows[16]{};shapes(rows);result+=" widget_shapes=";
   for(unsigned i=0;i<16;i+=2){
    if(!rows[i])continue;
    for(unsigned j=0;j<4;++j)result+=std::to_string(int16_t(rows[i]>>(16*j)))+"/";
    result+=std::to_string(rows[i+1])+",";
   }
  }
  auto trace=reinterpret_cast<void(*)(uint64_t*)>(dlsym(parts[8].handle,"mi_home_desktop_glass_counts"));
  if(trace){uint64_t counts[17]{};trace(counts);
   result+=" widget_matched="+std::to_string(counts[0])+" widget_no_clip="+std::to_string(counts[1])+
           " widget_shader="+std::to_string(counts[2])+" edge_shader="+std::to_string(counts[3])+
           " widget_press_maps="+std::to_string(counts[4])+
           " widget_drag_paints="+std::to_string(counts[5])+
           " interaction_contours="+std::to_string(counts[6])+
           " folder_preview_shape="+std::to_string(counts[7]&65535)+"/"+
            std::to_string((counts[7]>>16)&65535)+"/"+std::to_string(counts[7]>>32)+
           " folder_preview_stages="+std::to_string(counts[8])+
           " widget_return_bound="+std::to_string(counts[9])+
           " widget_snapshot_bound="+std::to_string(counts[10])+
           " widget_prepare_bound="+std::to_string(counts[11])+
           " widget_return_armed="+std::to_string(counts[12])+
           " widget_return_candidate="+std::to_string(counts[13])+
           " widget_return_split="+std::to_string(counts[14])+
           " widget_return_suppressed="+std::to_string(counts[15])+
           " widget_return_crop="+std::to_string(counts[16]);
  }
 }
 return result;
}
static std::string home_report(const std::string&state){
 const auto metrics=home_metrics();
 char text[4096];snprintf(text,sizeof(text),"pid=%d backend=lsp-native-entry generation=%s engine_contracts=%u manager_appid=%u revision=%lld %s%s\n",getpid(),HOME_RUNTIME_GENERATION,home_engine_contract_count,home_manager_appid.load(),(long long)home_applied_revision,state.c_str(),metrics.c_str());
 __android_log_print(ANDROID_LOG_INFO,"LiquidTabHomeRuntime","%s",text);
 const auto cache=home_private_file("liquidtab-home-runtime.txt");
 if(FILE*f=fopen(cache.c_str(),"we")){fputs(text,f);fclose(f);}
 char external[256];snprintf(external,sizeof(external),"/storage/emulated/%u/Android/data/com.miui.home/files/liquidtab-home-runtime.txt",getuid()/100000);
 if(FILE*f=fopen(external,"we")){fputs(text,f);fclose(f);}
 return metrics;
}
static void home_wake(){uint64_t one=1;if(home_wakeup>=0)(void)write(home_wakeup,&one,sizeof(one));}
enum HomeDrawReport : unsigned { HomeGlassReport=1u,HomeGeometryReport=2u,HomeDockReport=HomeGlassReport|HomeGeometryReport };
static std::atomic<unsigned> home_draw_reports;
static void home_queue_draw_report(HomeDrawReport report){
 if(!home_draw_reports.fetch_or(report,std::memory_order_release))home_wake();
}
extern "C" __attribute__((visibility("default"))) void mi_home_report_desktop_glass(){
 home_queue_draw_report(HomeGlassReport);
}
static std::mutex home_menu_draw_mutex;
static char home_menu_draw[560];
static char home_dock_geometry[128];
extern "C" __attribute__((visibility("default"))) void mi_home_report_dock_geometry(unsigned generation,double actual,double expected){
 {
  std::lock_guard<std::mutex> hold(home_menu_draw_mutex);
  snprintf(home_dock_geometry,sizeof(home_dock_geometry)," dock_layout_generation=%u actual_h=%.3f expected_h=%.3f",generation,actual,expected);
 }
 // Update the launcher file and the module ACK in the same worker pass.
 home_queue_draw_report(HomeDockReport);
}
extern "C" __attribute__((visibility("default"))) void mi_home_report_menu_draw(const char*record){
 if(!record)return;
 {
  std::lock_guard<std::mutex> hold(home_menu_draw_mutex);
  snprintf(home_menu_draw,sizeof(home_menu_draw),"%s",record);
 }
 home_queue_draw_report(HomeGeometryReport);
}
static std::string home_take_draw_reports(const int*config){
 char menu[sizeof(home_menu_draw)],dock[sizeof(home_dock_geometry)];
 {
  std::lock_guard<std::mutex> hold(home_menu_draw_mutex);
  memcpy(menu,home_menu_draw,sizeof(menu));memcpy(dock,home_dock_geometry,sizeof(dock));
  home_menu_draw[0]=home_dock_geometry[0]=0;
 }
 std::string record=dock;
 if(config[3]&&menu[0])record+=" menu_bg_blur="+std::to_string(config[1])+
  " menu_blur="+std::to_string(config[2])+" menu_dim="+std::to_string(config[7])+" "+menu;
 return record;
}
static bool home_queue(int64_t revision,const int*c){
 if(!home_inbox.submit(revision,c))return false;home_wake();return true;
}
static bool home_status_ok(const AParcel*reply){
 if(!reply)return false;AStatus*s=nullptr;bool ok=AParcel_readStatusHeader(reply,&s)==STATUS_OK&&s&&AStatus_isOk(s);if(s)AStatus_delete(s);return ok;
}
static binder_status_t home_on_config(AIBinder*,transaction_code_t code,const AParcel*data,AParcel*reply){
 if(code==FIRST_CALL_TRANSACTION+2){
  static std::atomic<unsigned> assistant_uid;
  const unsigned uid=AIBinder_getCallingUid();
  if(uid<10000||uid/100000!=getuid()/100000)return STATUS_PERMISSION_DENIED;
  if(uid!=assistant_uid.load()){
   if(!home_package_uid(uid,"com.miui.personalassistant"))return STATUS_PERMISSION_DENIED;
   assistant_uid.store(uid);
  }
  int32_t action=0;int64_t token=0;
  if(!reply||AParcel_readInt32(data,&action)!=STATUS_OK||AParcel_readInt64(data,&token)!=STATUS_OK)
   return STATUS_BAD_VALUE;
  if(action==3){
   AIBinder* window=nullptr;
   if(token<0||token>1||AParcel_readStrongBinder(data,&window)!=STATUS_OK)return STATUS_BAD_VALUE;
   if(AParcel_getDataPosition(data)!=AParcel_getDataSize(data)||(token&&window)){
    if(window)AIBinder_decStrong(window);
    return STATUS_BAD_VALUE;
   }
   assistant_feed_focus(window,token==1);
   return AParcel_writeInt32(reply,1);
  }
  if(AParcel_getDataPosition(data)!=AParcel_getDataSize(data)||action<0||action>2||
     (action==0?token!=0:token<=0))return STATUS_BAD_VALUE;
  if(action==0){
   static std::mutex discovery;
   static bool resolved=false;
   std::lock_guard<std::mutex> guard(discovery);
   if(!resolved){
    bind_assistant_scale();
    resolved=bind_assistant_scene();
    if(resolved)home_queue_draw_report(HomeGlassReport);
   }
  }
  const bool available=assistant_scene_ready.load();
  if(available&&action!=0)assistant_scene_window(token,action==1);
  return AParcel_writeInt32(reply,available?1:0);
 }
 const bool preview=code==FIRST_CALL_TRANSACTION+3;
 const bool reload=code==FIRST_CALL_TRANSACTION+1;
 if(code!=FIRST_CALL_TRANSACTION&&!reload&&!preview)return STATUS_UNKNOWN_TRANSACTION;
 if(!home_trusted_manager(AIBinder_getCallingUid()))return STATUS_PERMISSION_DENIED;
 int32_t protocol=0;
 if(AParcel_readInt32(data,&protocol)!=STATUS_OK||protocol!=home_protocol)return STATUS_BAD_VALUE;
 if(preview){
  if(!reply||AParcel_getDataPosition(data)!=AParcel_getDataSize(data))return STATUS_BAD_VALUE;
  std::unique_lock<std::mutex>guard(lock,std::try_to_lock);
  if(!guard||!parts[7].mode||!parts[8].mode)return AParcel_writeInt32(reply,0);
  auto baseline=reinterpret_cast<bool(*)(float*)>(dlsym(parts[7].handle,"mi_home_dock_baseline"));
  auto quadrant=reinterpret_cast<bool(*)(float*)>(dlsym(parts[8].handle,"mi_home_dock_quadrant"));
  float values[41+16]{};
  if(!baseline||!baseline(values))return AParcel_writeInt32(reply,0);
  auto icons=reinterpret_cast<unsigned(*)(float*)>(dlsym(parts[7].handle,"mi_home_dock_icons"));
  const unsigned n=icons?icons(values+41):0;
  int count=quadrant&&quadrant(values)?41:8;
  if(n&&n<=16){
   if(count==8)for(int k=8;k<41;k++)values[k]=1.f;
   count=41+n;
  }
  if(AParcel_writeInt32(reply,count)!=STATUS_OK)return STATUS_BAD_VALUE;
  for(int j=0;j<count;j++)if(AParcel_writeFloat(reply,values[j])!=STATUS_OK)return STATUS_BAD_VALUE;
  return STATUS_OK;
 }
 if(reload){
  if(AParcel_getDataPosition(data)!=AParcel_getDataSize(data))return STATUS_BAD_VALUE;
  home_reload_requested.store(true,std::memory_order_release);
  home_wake();
  return STATUS_OK;
 }
 int32_t c[home_config_size];int64_t revision=0;
 if(!reply||AParcel_readInt64(data,&revision)!=STATUS_OK)return STATUS_BAD_VALUE;
 for(auto&v:c)if(AParcel_readInt32(data,&v)!=STATUS_OK)return STATUS_BAD_VALUE;
 if(AParcel_getDataPosition(data)!=AParcel_getDataSize(data)||!home_queue(revision,c))return STATUS_BAD_VALUE;
 AStatus*s=AStatus_newOk();auto status=AParcel_writeStatusHeader(reply,s);AStatus_delete(s);return status;
}
static bool home_connect(std::string&why){
 if(home_endpoint){AIBinder_unlinkToDeath(home_endpoint,home_death,home_death_cookie);AIBinder_decStrong(home_endpoint);home_endpoint=nullptr;}
 static home_content::Api content;home_endpoint=content.acquire(home_runtime.load(std::memory_order_acquire),why);if(!home_endpoint)return false;
 static AIBinder_Class*type=AIBinder_Class_define(home_endpoint_descriptor,[](void*)->void*{return nullptr;},[](void*){},[](AIBinder*,transaction_code_t,const AParcel*,AParcel*)->binder_status_t{return STATUS_UNKNOWN_TRANSACTION;});
 if(!home_callback){
  static AIBinder_Class*callback_type=AIBinder_Class_define(home_callback_descriptor,[](void*)->void*{return nullptr;},[](void*){},home_on_config);
  home_callback=AIBinder_new(callback_type,nullptr);
  home_death=AIBinder_DeathRecipient_new([](void*cookie){if(home_connection_epoch.load()==reinterpret_cast<uintptr_t>(cookie)){home_endpoint_dead.store(true,std::memory_order_release);home_wake();}});
 }
 AParcel*request=nullptr,*reply=nullptr;int32_t protocol=0,manager_uid=0,c[home_config_size];int64_t revision=0;
 home_endpoint_dead.store(false,std::memory_order_release);
 home_death_cookie=reinterpret_cast<void*>(home_connection_epoch.fetch_add(1)+1);
 bool ok=AIBinder_associateClass(home_endpoint,type)&&AIBinder_linkToDeath(home_endpoint,home_death,home_death_cookie)==STATUS_OK&&
  AIBinder_prepareTransaction(home_endpoint,&request)==STATUS_OK&&AParcel_writeInt32(request,home_protocol)==STATUS_OK&&AParcel_writeStrongBinder(request,home_callback)==STATUS_OK&&
  AIBinder_transact(home_endpoint,FIRST_CALL_TRANSACTION,&request,&reply,0)==STATUS_OK&&home_status_ok(reply)&&
  AParcel_readInt32(reply,&protocol)==STATUS_OK&&protocol==home_protocol&&AParcel_readInt32(reply,&manager_uid)==STATUS_OK&&home_trusted_manager(manager_uid)&&AParcel_readInt64(reply,&revision)==STATUS_OK;
 if(ok)for(auto&v:c)if(AParcel_readInt32(reply,&v)!=STATUS_OK){ok=false;break;}
 if(ok){
  ok=home_queue(revision,c);
  if(ok)home_share_initial_widget_config(c);
 }
 if(request)AParcel_delete(request);if(reply)AParcel_delete(reply);
 if(!ok){home_endpoint_dead.store(true);why="module Binder registration rejected";}return ok;
}
static void home_ack(int64_t revision,const std::string&state,const std::string& metrics,const std::string& drawing={}){
 if(!home_endpoint||home_endpoint_dead.load())return;
 auto detail="pid="+std::to_string(getpid())+" generation="+HOME_RUNTIME_GENERATION+" state="+state+metrics;
 detail+=drawing;
 AParcel*request=nullptr,*reply=nullptr;
 bool ok=AIBinder_prepareTransaction(home_endpoint,&request)==STATUS_OK&&AParcel_writeInt32(request,home_protocol)==STATUS_OK&&
  AParcel_writeInt64(request,revision)==STATUS_OK&&AParcel_writeInt32(request,state=="active"?1:state=="disabled"?0:state=="reload_pending"?2:-1)==STATUS_OK&&
  AParcel_writeString(request,detail.c_str(),detail.size())==STATUS_OK&&AIBinder_transact(home_endpoint,FIRST_CALL_TRANSACTION+1,&request,&reply,0)==STATUS_OK&&home_status_ok(reply);
 if(request)AParcel_delete(request);if(reply)AParcel_delete(reply);
 if(!ok){
  home_endpoint_dead.store(true,std::memory_order_release);
  home_wake(); // Re-enter registration even if no further draw or config arrives.
 }
}
static int64_t home_worker_now(){
 using namespace std::chrono;
 return duration_cast<milliseconds>(steady_clock::now().time_since_epoch()).count();
}
static void*home_worker(void*){
 pthread_setname_np(pthread_self(),"LiquidTab-Home");
 unsigned attempts=0,semantic=40;int c[home_config_size]{};std::string state="waiting_for_module_settings";HomeActivationPolicy activation;
 const auto started=home_worker_now();
 HomeWorkerTiming timing;
 for(;;){
  if(home_reload_requested.exchange(false,std::memory_order_acq_rel)&&target()){
   home_report("transport=binder state=manual_reload");
   if(kill(getpid(),SIGTERM)==0)return nullptr;
  }
  if(home_endpoint_dead.load()){
   std::string why;
   if(!home_connect(why)){
    if(attempts==0||attempts%10==0)home_report("state=waiting_for_module_settings "+why);
    ++attempts;pollfd event{home_wakeup,POLLIN,0};poll(&event,1,std::min(attempts,30u)*1000);
    uint64_t ignored;while(read(home_wakeup,&ignored,sizeof(ignored))>0){}continue;
   }
   if(!home_applied_revision)home_first_config_ms=unsigned(home_worker_now()-started);
   attempts=0;
  }
  const int64_t revision=home_images_ready.load(std::memory_order_acquire)?
   home_inbox.latest(home_applied_revision,c):0;
  if(revision){
   if(activation.needs_reload(c)){
    // The authoritative setting is already committed in the module. Finish
    // this scoped process instead of late-patching a constructed native tree.
    // The next normal launch reads the latest snapshot before any visual hook.
    // No file/property/Root host/command activates it; both master directions
    // and native/liquid ownership changes use this same lifecycle contract.
    home_applied_revision=revision;state="reload_pending";
    const auto metrics=home_report("transport=binder state="+state+" master="+std::to_string(c[0])+" liquid="+std::to_string(c[3]));home_ack(revision,state,metrics);
    if(target())kill(getpid(),SIGTERM);return nullptr;
   }
   const auto prepare_started=home_worker_now();
   configure_assistant_scale(c[30]);
   state=initialize(home_directory,c);
   if(!home_applied_revision){
    home_first_prepare_ms=unsigned(home_worker_now()-prepare_started);
    home_complete_initial_config();
   }
   // Receipt and renderer acceptance are separate; errors are reported, never
   // converted into an activation success or cached as authoritative settings.
   home_applied_revision=revision;semantic=c[0]&&state=="active"&&!native_consumers_ready()?0:40;
   timing.refresh_at=0;
   const auto metrics=home_report("transport=binder state="+state+" menu_dark="+std::to_string((c[6]&128)!=0)+
               " assistant_scale_percent="+std::to_string(c[30])+" widget_tint="+std::to_string(c[13])+" desktop_blur="+std::to_string(c[14])+" desktop_tint="+std::to_string(c[15])+" large_folder_shape="+std::to_string(c[16])+
               "/"+std::to_string(c[17]));home_ack(revision,state,metrics);
  }
  if(semantic<40&&timing.refresh_due(home_worker_now())){
   refresh_native();++semantic;
   timing.refreshed(home_worker_now());
   // A semantics packet alone is not sufficient: wait for the actual role and
   // Dock layout consumers and an unambiguous Shell. Bounded startup window,
   // no repeated engine discovery or permanent per-frame/tree polling.
   const bool ready=native_consumers_ready();
   if(ready||semantic==40){semantic=40;const auto metrics=home_report("transport=binder state="+state+" consumers_ready="+(ready?"1":"0"));home_ack(home_applied_revision,state,metrics);}
  }
  if(timing.draw_due(home_worker_now())){
   const unsigned reports=home_draw_reports.exchange(0,std::memory_order_acq_rel);
   if(reports){
    const bool active=state=="active";
    const auto metrics=active&&(reports&HomeGlassReport)?home_report("transport=binder state=active"):std::string{};
    if(reports&HomeGeometryReport){
     auto drawing=home_take_draw_reports(previous);
     if(active&&!drawing.empty())home_ack(home_applied_revision,state,metrics.empty()?home_metrics():metrics,drawing);
    }
    timing.reported(home_worker_now());
   }
  }
  const auto timeout=timing.timeout(home_worker_now(),semantic<40,home_draw_reports.load(std::memory_order_acquire)!=0);
  pollfd event{home_wakeup,POLLIN,0};int result=poll(&event,1,timeout);
  if(result<0&&errno!=EINTR)break;uint64_t ignored;while(read(home_wakeup,&ignored,sizeof(ignored))>0){}
 }
 return nullptr;
}
static void home_maybe_worker(){
 if(home_runtime_source.load(std::memory_order_acquire)==HomeRuntimeSource::None)return;
 int expected=0;if(!__atomic_compare_exchange_n(&home_worker_pid,&expected,getpid(),false,__ATOMIC_ACQ_REL,__ATOMIC_ACQUIRE))return;
 home_wakeup=eventfd(0,EFD_CLOEXEC|EFD_NONBLOCK);if(home_wakeup<0){home_report("event_queue_unavailable");return;}
 pthread_t t;if(pthread_create(&t,nullptr,home_worker,nullptr)==0)pthread_detach(t);else home_report("worker_unavailable");
}
static void home_observe_runtime(void*runtime,HomeRuntimeSource source){
 if(!runtime||home_runtime.load(std::memory_order_acquire))return;
 void*expected=nullptr;
 // Both public producers borrow a Runtime in this scoped launcher process.
 // The retained instance owns the settings connection across activity changes.
 home_runtime_retain(runtime);
 if(!home_runtime.compare_exchange_strong(expected,runtime,std::memory_order_acq_rel)){
  home_runtime_release(runtime);return;
 }
 home_report("entry=loaded state=waiting_for_launcher_images");
 home_runtime_source.store(source,std::memory_order_release);
 home_maybe_worker();
}
static void*home_asset_observer(void*runtime){
 void*result=home_asset_original(runtime);
 if(result)home_observe_runtime(runtime,HomeRuntimeSource::AssetManager);
 return result;
}
static void*home_resolver_observer(void* const* runtime){
 void*result=home_resolver_original(runtime);
 if(result&&runtime&&!home_runtime.load(std::memory_order_acquire))
  home_observe_runtime(*runtime,HomeRuntimeSource::ContentResolver);
 return result;
}
static void home_install_runtime_observers(){
 std::unique_lock<std::mutex>guard(home_observer_mutex,std::try_to_lock);
 if(!guard||!home_api||home_runtime.load(std::memory_order_acquire))return;
 static constexpr char app[]="libhyper_os_app_public.so",core[]="libhyper_os_core_data_public.so";
 std::string why;
 if(!home_runtime_retain){
  auto retain=home_public::lookup(app,"Runtime_inc_strong",why);
  if(!retain)return;
  auto release=home_public::lookup(app,"Runtime_dec_strong",why);
  if(!release)return;
  home_runtime_retain=reinterpret_cast<void(*)(void*)>(retain);
  home_runtime_release=reinterpret_cast<void(*)(void*)>(release);
 }
 if(!home_asset_attempted){
  const auto asset=home_public::lookup(app,"Runtime_get_asset_manager",why,true);
  if(asset){
   home_asset_attempted=true;
   if(home_api->hook(reinterpret_cast<void*>(asset),reinterpret_cast<void*>(home_asset_observer),reinterpret_cast<void**>(&home_asset_original)))
    __android_log_print(ANDROID_LOG_WARN,"LiquidTabHomeRuntime","Runtime asset observer rejected");
  }
 }
 if(!home_resolver_attempted&&!home_runtime.load(std::memory_order_acquire)){
  // Launcher uses this same public constructor for settings and material
  // queries after startup. It receives a pointer to a borrowed Runtime.
  const auto resolver=home_public::lookup(core,"content_resolver_new",why,true);
  if(resolver){
   home_resolver_attempted=true;
   if(home_api->hook(reinterpret_cast<void*>(resolver),reinterpret_cast<void*>(home_resolver_observer),reinterpret_cast<void**>(&home_resolver_original)))
    __android_log_print(ANDROID_LOG_WARN,"LiquidTabHomeRuntime","Runtime ContentResolver observer rejected");
  }
 }
}
static void home_library_loaded(const char*name,void*){
 // LSPosed may notify even for our RTLD_NOLOAD lookups. Never recursively hook
 // or dispatch a second worker from a nested loader notification.
 static thread_local bool dispatching=false;if(dispatching)return;
 struct Dispatch{bool&value;Dispatch(bool&v):value(v){value=true;}~Dispatch(){value=false;}}dispatch(dispatching);
 // No threads, probes or patches in HYOS spawner. Scope remains exact launcher.
 const int pid=getpid();
 if(home_entry_pid.load(std::memory_order_acquire)!=pid){
  if(getuid()<10000||!target())return;
  if(home_entry_pid.exchange(pid,std::memory_order_acq_rel)!=pid)
   home_report("entry=loaded state=waiting_for_runtime");
 }
 home_public::loader_epoch.fetch_add(1,std::memory_order_relaxed);
 if(!home_runtime.load(std::memory_order_acquire))home_install_runtime_observers();
 const bool ready=home_images_ready.load(std::memory_order_acquire)||native_ready();
 const char* leaf=name?strrchr(name,'/'):nullptr;
 if(ready||(name&&!strcmp(leaf?leaf+1:name,"libapp_launcher.so")))home_bind_capture();
 if(ready||(name&&!strcmp(leaf?leaf+1:name,"libapp.so")))home_bind_widget_startup();
 if(ready&&!home_images_ready.exchange(true,std::memory_order_acq_rel))home_wake();
 home_maybe_worker();
}
extern "C" __attribute__((visibility("default"),used)) HomeLibraryLoaded native_init(const NativeAPIEntries*api){
 // Register the loader callback even when initialized before the child has
 // its final process name. The callback owns all target and capability checks.
 if(!api||!api->version||!api->hook||!api->unhook)return nullptr;
 home_api=api;
 Dl_info info{};if(!dladdr(reinterpret_cast<void*>(native_init),&info)||!info.dli_fname)return nullptr;
 const char*slash=strrchr(info.dli_fname,'/');if(!slash||static_cast<size_t>(slash-info.dli_fname)>=sizeof(home_directory))return nullptr;
 memcpy(home_directory,info.dli_fname,slash-info.dli_fname);home_directory[slash-info.dli_fname]=0;
 home_library_loaded(nullptr,nullptr);return home_library_loaded;
}
