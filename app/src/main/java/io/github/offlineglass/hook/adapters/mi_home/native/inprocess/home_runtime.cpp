#include <jni.h>
#include <android/log.h>
#include <link.h>
#include <dlfcn.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <string>
#include <mutex>
#include <vector>
#include "home_config_protocol.h"
#include "home_surface_policy.h"
#include "dock_geometry_settings.h"
static std::mutex lock;
struct Part{const char*file;void*handle=nullptr;uint64_t(*set)(int)=nullptr;uint64_t(*status)()=nullptr;int mode=0;bool available=false;std::string rejection;};
static Part parts[]={
 {"libliquidtab_home_code_guard_settings_v33.so"},{"libliquidtab_home_shell_bootstrap_v3.so"},{"libliquidtab_home_probe_v3.so"},
 {"libliquidtab_home_semantic_provider.so"},{"libliquidtab_home_folder_interactions_v6.so"},{"libliquidtab_home_material_roles_v59.so"},
 {"libliquidtab_home_menu_scene_background_v11.so"},{"libliquidtab_home_dock_layout_v16.so"},{"libliquidtab_home_kyant_v163.so"}};
static std::string directory,error;static bool installed;static int previous[home_config_size];static bool configured;
#ifdef __ANDROID__
#include <sys/mman.h>
#include <unistd.h>
#include "home_relay_arena.h"
static home_arena::Pool relay_pool;
extern "C" __attribute__((visibility("default"))) void*mi_home_allocate_relay(uintptr_t target){
 const home_arena::Backend backend{size_t(getpagesize()),
  [](uintptr_t hint,size_t size)->void*{return mmap(reinterpret_cast<void*>(hint),size,PROT_READ|PROT_WRITE|PROT_EXEC,MAP_PRIVATE|MAP_ANONYMOUS|MAP_FIXED_NOREPLACE,-1,0);},
  [](uintptr_t page,size_t size)->int{return mprotect(reinterpret_cast<void*>(page),size,PROT_READ|PROT_WRITE|PROT_EXEC);},
  [](void*memory,size_t size){munmap(memory,size);}};
 return relay_pool.allocate(target,backend);
}
#include "engine_resolver.h"
#include "dock_app_geometry.h"
#include "dock_app_scaffold.h"
#include "launcher_semantics_sites.h"
#include "material_role_resolver.h"
#include "menu_scene_resolver.h"
#include "dock_layout_resolver.h"
#include "dock_refresh_resolver.h"
#include "menu_panel_resolver.h"
#include "widget_return_resolver.h"
#include "widget_floating_resolver.h"
struct LauncherImageFiles {
 std::vector<unsigned char> file,unpacked;
 home_engine::Elf elf,metadata;
 std::string path;
 bool open(const std::string& owner){
  if(!path.empty())return path==owner;
  home_dock_app::ImageFile image;
  std::string reason;
  if(!image.load(owner.c_str(),file,reason)||!elf.open(file)||
     !home_dock_app::decode_metadata(elf,unpacked)||!metadata.open(unpacked))return false;
  path=owner;
  return true;
 }
};
// The applying worker decodes the app image once per initialization and
// releases the bytes afterward. Every consumer still verifies its own code.
static thread_local LauncherImageFiles* launcher_startup_files;
struct LauncherImage {
 const char* leaf;
 std::string path;
 uintptr_t base=0;
 std::vector<std::pair<uint64_t,uint64_t>> executable;
 unsigned count=0;
 static int visit(dl_phdr_info* info,size_t,void* context){
  auto& image=*static_cast<LauncherImage*>(context);
  if(!info->dlpi_name)return 0;
  const char* leaf=strrchr(info->dlpi_name,'/');
  if(strcmp(leaf?leaf+1:info->dlpi_name,image.leaf))return 0;
  if(++image.count!=1)return 0;
  image.base=info->dlpi_addr;image.path=info->dlpi_name;
  for(unsigned i=0;i<info->dlpi_phnum;i++){
   const auto& segment=info->dlpi_phdr[i];
   if(segment.p_type==PT_LOAD&&(segment.p_flags&(PF_R|PF_X))==(PF_R|PF_X))
    image.executable.emplace_back(segment.p_vaddr,segment.p_memsz);
  }
  return 0;
 }
 bool verify(const home_engine::Elf& elf,uint64_t pc,size_t size)const{
  if(pc>UINTPTR_MAX-base||size>UINTPTR_MAX-base-pc)return false;
  const auto* code=elf.code(pc,size);if(!code)return false;
  unsigned matches=0;
  for(const auto& range:executable)if(pc>=range.first&&size<=range.second&&pc-range.first<=range.second-size)++matches;
  return matches==1&&!memcmp(code,reinterpret_cast<const void*>(base+pc),size);
 }
 template<class Discover> bool discover(Discover&& resolver){
  dl_iterate_phdr(visit,this);
  if(count!=1)return false;
  LauncherImageFiles local;
  auto& files=launcher_startup_files&&!strcmp(leaf,"libapp.so")?*launcher_startup_files:local;
  if(!files.open(path))return false;
  return resolver(files.elf,files.metadata,[&](const auto& source,uint64_t pc,size_t size){return verify(source,pc,size);});
 }
};
struct LauncherPlatformSites {uintptr_t semantics=0;HomeCaptureSites capture{};};
// Share the one metadata decode between early PassBlur registration and
// the semantics consumer. Never retain an APK buffer or a window pointer.
static const LauncherPlatformSites& launcher_platform_sites(){
 static const auto sites=[]{
  LauncherPlatformSites out{};
  LauncherImage image{"libapp_launcher.so"};
  image.discover([&](const auto& elf,const auto& metadata,const auto& compare){
   const auto offset=home_launcher_sites::resolve_semantics(elf,metadata,compare);
   if(offset)out.semantics=image.base+offset;
   if(home_launcher_sites::resolve_capture(elf,metadata,compare,out.capture)){
    out.capture.add+=image.base;out.capture.enhance+=image.base;
   }
   return out.semantics||out.capture.add;
  });
  return out;
 }();
 return sites;
}
extern "C" __attribute__((visibility("default"))) uintptr_t mi_home_resolve_semantics_site(){
 return launcher_platform_sites().semantics;
}
extern "C" __attribute__((visibility("default"))) bool mi_home_resolve_folder_sites(uintptr_t* out,size_t count){
 if(!out||count!=4)return false;
 static const auto resolved=[]{
  home_launcher_sites::FolderSites sites{};
  LauncherImage image{"libapp.so"};
  image.discover([&](const auto& elf,const auto& metadata,const auto& compare){
   if(!home_launcher_sites::resolve_folder(elf,metadata,compare,sites))return false;
   sites.select+=image.base;sites.clear+=image.base;sites.anchor+=image.base;sites.blur+=image.base;
   return true;
  });
  return sites;
 }();
 if(!resolved.select)return false;
 out[0]=resolved.select;out[1]=resolved.clear;out[2]=resolved.anchor;out[3]=resolved.blur;
 return true;
}
extern "C" __attribute__((visibility("default"))) bool mi_home_resolve_widget_return(HomeWidgetReturnSites* out,size_t size){
 if(!out||size!=sizeof(*out))return false;
 static const auto sites=[]{
  HomeWidgetReturnSites state{};
  LauncherImage{"libapp.so"}.discover([&](const auto& elf,const auto& metadata,const auto& compare){
   state.direction_join=home_widget_return::dart_site(elf,metadata,compare);
   state.prepare_join=home_widget_return::prepare_site(elf,metadata,compare);
   return state.direction_join!=0;
  });
  if(state.direction_join){
   LauncherImage eng{"libhyper_os_flutter.so"};
   if(eng.discover([&](const auto& elf,const auto& metadata,const auto& compare){
      return home_widget_return::engine_sites(elf,metadata,compare,state);
   })){
    state.make_image+=eng.base;state.impeller_texture+=eng.base;state.deferred_texture+=eng.base;
   }
   else state.make_image=0;
  }
  return state;
 }();
 *out=sites;
 return sites.direction_join&&sites.make_image;
}
extern "C" __attribute__((visibility("default"))) bool mi_home_resolve_material_roles(HomeMaterialRoleSites* out,size_t size){
 if(!out||size!=sizeof(*out))return false;
 static const auto resolved=[]{
  HomeMaterialRoleSites sites{};
  LauncherImage{"libapp.so"}.discover([&](const auto& elf,const auto& metadata,const auto& compare){
   if(!home_material_roles::resolve(elf,metadata,compare,sites))return false;
   home_widget_floating::resolve(elf,metadata,compare,sites.widget_floating);
   return true;
  });
  return sites;
 }();
 if(!resolved.glass_factory)return false;
 *out=resolved;return true;
}
extern "C" __attribute__((visibility("default"))) bool mi_home_resolve_menu_scene(HomeMenuSceneSites* out,size_t size){
 if(!out||size!=sizeof(*out))return false;
 static const auto resolved=[]{
  HomeMenuSceneSites scene{};
  LauncherImage{"libapp.so"}.discover([&](const auto& elf,const auto& metadata,const auto& compare){
   return home_menu_scene::resolve(elf,metadata,compare,scene);
  });
  return scene;
 }();
 if(!resolved.sites[HomeMenuSceneSites::Radius])return false;
 *out=resolved;return true;
}
extern "C" __attribute__((visibility("default"))) bool mi_home_resolve_dock_layout(HomeDockLayoutSites* out,size_t size){
 if(!out||size!=sizeof(*out))return false;
 static const auto resolved=[]{
  HomeDockLayoutSites sites{};
  LauncherImage{"libapp.so"}.discover([&](const auto& elf,const auto& metadata,const auto& compare){
   return home_dock_layout::resolve(elf,metadata,compare,sites);
  });
  return sites;
 }();
 if(!resolved.build)return false;
 *out=resolved;return true;
}
extern "C" __attribute__((visibility("default"))) bool mi_home_resolve_dock_refresh(HomeDockRefreshSites* out,size_t size){
 if(!out||size!=sizeof(*out))return false;
 static const auto resolved=[]{
  HomeDockRefreshSites sites{};
  LauncherImage{"libapp.so"}.discover([&](const auto& elf,const auto& metadata,const auto& compare){
   return home_dock_refresh::resolve(elf,metadata,compare,sites)||
          home_dock_refresh::resolve_direct(elf,metadata,compare,sites);
  });
  return sites;
 }();
 if(!resolved.choose)return false;
 *out=resolved;return true;
}
extern "C" __attribute__((visibility("default"))) bool mi_home_resolve_menu_panel(HomeMenuPanelSites* out,size_t size){
 if(!out||size!=sizeof(*out))return false;
 static const auto resolved=[]{
  HomeMenuPanelSites sites{};
  LauncherImage{"libapp.so"}.discover([&](const auto& elf,const auto& metadata,const auto& compare){
   return home_menu_panel::resolve(elf,metadata,compare,sites);
  });
  return sites;
 }();
 if(!resolved.compose)return false;
 *out=resolved;return true;
}
static home_dock_app::Resolver dock_app_resolver;
static bool dock_app_attempted;
static int dock_app_image(dl_phdr_info*i,size_t,void*ctx){if(!i->dlpi_name)return 0;const char*n=strrchr(i->dlpi_name,'/');if(n&&!strcmp(n+1,"libapp.so")){auto*p=static_cast<std::vector<std::pair<uintptr_t,std::string>>*>(ctx);p->emplace_back(i->dlpi_addr,i->dlpi_name);}return 0;}
extern "C" __attribute__((visibility("default"))) bool mi_home_resolve_dock_scaffold(HomeDockScaffoldContract* out){
 if(!out)return false;
 LauncherImage image{"libapp.so"};
 return image.discover([&](const auto& elf,const auto& metadata,const auto&){
  return home_dock_app::resolve_scaffold(elf,metadata,image.base,*out);
 });
}
extern "C" __attribute__((visibility("default"))) const char*mi_home_dock_height_error(){return dock_app_attempted?dock_app_resolver.error.c_str():"height binding not attempted";}
extern "C" __attribute__((visibility("default"))) int mi_home_dock_height_contract(HomeDockHeightContract*out){
 if(!out||out->size!=sizeof(*out))return 0;
 if(!dock_app_attempted){
  dock_app_attempted=true;std::vector<std::pair<uintptr_t,std::string>>images;dl_iterate_phdr(dock_app_image,&images);
  if(images.size()!=1)return dock_app_resolver.reject("Dock loaded owner missing/ambiguous");
  if(!dock_app_resolver.prepare(images[0].second.c_str()))return 0;
  for(unsigned i=0;i<dock_app_resolver.contract.count;i++)
   if(memcmp(reinterpret_cast<void*>(images[0].first+dock_app_resolver.contract.sites[i]),&dock_app_resolver.contract.words[i],4)||
      memcmp(reinterpret_cast<void*>(images[0].first+dock_app_resolver.contract.sites[i]-4),&dock_app_resolver.contract.producers[i],4))
    return dock_app_resolver.reject("loaded Dock height code mismatch");
  auto&contract=dock_app_resolver.contract;
  if(contract.mark_element_dirty&&memcmp(reinterpret_cast<void*>(images[0].first+contract.mark_element_dirty),
        home_dock_app::dirty_entry,sizeof(home_dock_app::dirty_entry))){
   contract.mark_element_dirty=0;contract.layer_state_cid=0;
  }
  if(contract.indicator_anchor&&memcmp(reinterpret_cast<void*>(images[0].first+contract.indicator_anchor),
                                      contract.indicator_words,sizeof(contract.indicator_words))){
   contract.indicator_anchor=contract.indicator_builder=0;
  }
  if(contract.drag_placeholder_y_store&&
     memcmp(reinterpret_cast<void*>(images[0].first+contract.drag_placeholder_y_store-12),
            contract.drag_placeholder_words,sizeof(contract.drag_placeholder_words))){
   contract.drag_placeholder_y_store=0;
  }
 }
 if(!dock_app_resolver.contract.count)return 0;*out=dock_app_resolver.contract;return 1;
}

static home_engine::Resolver engine_resolver;
static uintptr_t resolved_engine_base;
static bool engine_bindings_ready;
static bool engine_binding_attempted;
static std::string engine_binding_rejection;
static std::string resolved_engine_path;
static unsigned resolved_engine_count;
static int engine_image(dl_phdr_info*i,size_t,void*){
 if(!i->dlpi_name)return 0;const char*n=strrchr(i->dlpi_name,'/');
 if(n&&!strcmp(n+1,"libhyper_os_flutter.so")){++resolved_engine_count;resolved_engine_base=i->dlpi_addr;resolved_engine_path=i->dlpi_name;}return 0;
}
static bool prepare_engine(){
 if(engine_bindings_ready)return true;if(engine_binding_attempted){error=engine_binding_rejection;return false;}
 engine_binding_attempted=true;auto reject=[](const std::string&why){error=engine_binding_rejection=why;return false;};
 resolved_engine_count=0;dl_iterate_phdr(engine_image,nullptr);
 if(resolved_engine_count!=1)return reject("engine image missing/ambiguous");
 if(!engine_resolver.prepare(resolved_engine_path.c_str()))return reject(engine_resolver.error);
 for(unsigned i=0;i<engine_resolver.bindings.size();i++){
  auto& binding=engine_resolver.bindings[i];
  if(binding.bytes.empty()||!memcmp(reinterpret_cast<void*>(resolved_engine_base+binding.window),binding.bytes.data(),binding.bytes.size()))continue;
  if(!engine_resolver.disable_optional(i,"loaded engine/file structure mismatch"))return reject(engine_resolver.error);
  binding={};
 }
 const auto& canvas=engine_resolver.canvas_access;
 uintptr_t getter=0;
 memcpy(&getter,reinterpret_cast<const void*>(resolved_engine_base+canvas.slot),sizeof(getter));
 if(getter!=resolved_engine_base+canvas.getter)return reject("loaded Canvas dispatcher slot mismatch");
 for(auto* geometry:{&engine_resolver.widget_ellipse,&engine_resolver.widget_rect})if(geometry->vtable){
  uintptr_t mesh=0;
  memcpy(&mesh,reinterpret_cast<const void*>(resolved_engine_base+geometry->slot),sizeof(mesh));
  if(mesh!=resolved_engine_base+geometry->method)*geometry={};
 }
 const auto& layout=engine_resolver.filter_layout;
 __android_log_print(ANDROID_LOG_INFO,"LiquidTabHomeRuntime",
    "Verified Canvas=%u snapshot=%u+%u sampler=%u",canvas.canvas,
    layout.snapshot_stack,layout.valid_offset,layout.sampler_stride);
 if(!engine_resolver.degraded.empty())
  __android_log_print(ANDROID_LOG_WARN,"LiquidTabHomeRuntime","Optional engine bindings unavailable: %s",engine_resolver.degraded.c_str());
 engine_bindings_ready=true;return true;
}
extern "C" __attribute__((visibility("default"))) bool mi_home_filter_layout(HomeFilterLayout* out,size_t size){
 if(!engine_bindings_ready||!out||size!=sizeof(*out))return false;
 *out=engine_resolver.filter_layout;
 return true;
}
extern "C" __attribute__((visibility("default"))) int mi_home_wallpaper_layout_ready(){
 if(!engine_bindings_ready)return 0;
 for(auto* binding:{&engine_resolver.wallpaper_save,&engine_resolver.wallpaper_import}){
  if(binding->bytes.empty()||memcmp(reinterpret_cast<void*>(resolved_engine_base+binding->window),
      binding->bytes.data(),binding->bytes.size()))return 0;
 }
 return 1;
}
extern "C" __attribute__((visibility("default"))) uintptr_t mi_home_widget_geometry_vtable(bool circular){
 if(!engine_bindings_ready)return 0;
 return circular?engine_resolver.widget_ellipse.vtable:engine_resolver.widget_rect.vtable;
}
extern "C" __attribute__((visibility("default"))) uintptr_t mi_home_engine_offset(unsigned index){return engine_bindings_ready&&index<engine_resolver.bindings.size()?engine_resolver.bindings[index].address:0;}
extern "C" __attribute__((visibility("default"))) void mi_home_folder_clip_sources(uintptr_t*offsets){
 if(!engine_bindings_ready)return;
 const auto& clips=engine_resolver.folder_clips;
 offsets[0]=clips.id_offset;offsets[1]=clips.round_rect;offsets[2]=clips.superellipse;
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_native_widget_clip_id(uintptr_t wrapper){
 const auto& clips=engine_resolver.folder_clips;
 if(!engine_bindings_ready||!clips.engine_layer_value||wrapper<4096||(wrapper&7))return 0;
 if(*reinterpret_cast<const uintptr_t*>(wrapper)!=resolved_engine_base+clips.engine_layer_vtable)return 0;
 const auto layer=*reinterpret_cast<const uintptr_t*>(wrapper+clips.engine_layer_value);
 if(layer<4096||(layer&7))return 0;
 return *reinterpret_cast<const uint64_t*>(layer+clips.id_offset);
}
extern "C" __attribute__((visibility("default"))) bool mi_home_native_widget_clip_capable(){
 return engine_bindings_ready&&engine_resolver.folder_clips.engine_layer_value;
}
extern "C" __attribute__((visibility("default"))) bool mi_home_native_radius_capable(){
 const auto& reader=engine_resolver.glass_radius;
 return engine_bindings_ready&&reader.address&&!reader.bytes.empty()&&
  !memcmp(reinterpret_cast<const void*>(resolved_engine_base+reader.window),reader.bytes.data(),reader.bytes.size());
}
extern "C" __attribute__((visibility("default"))) bool mi_home_native_blur_capable(){
 const auto& reader=engine_resolver.glass_blur;
 return engine_bindings_ready&&reader.address&&!reader.bytes.empty()&&
  !memcmp(reinterpret_cast<const void*>(resolved_engine_base+reader.window),reader.bytes.data(),reader.bytes.size());
}
extern "C" __attribute__((visibility("default"))) int mi_home_native_contour(uintptr_t* offsets){
 if(!engine_bindings_ready)return 0;
 const auto& path=engine_resolver.native_contour;
 if(!path.table)return 0;
 const auto base=resolved_engine_base;
 const uint64_t* slots=reinterpret_cast<const uint64_t*>(base+path.table);
 if(slots[0]!=base+path.destroy_geometry.address||slots[22]!=base+path.path_source.address)return 0;
 for(const auto* binding:{&path.polygon,&path.release_path,&path.init_path,
                         &path.destroy_geometry,&path.path_source}){
  if(binding->bytes.empty()||memcmp(reinterpret_cast<const void*>(base+binding->window),
                                   binding->bytes.data(),binding->bytes.size()))return 0;
 }
 offsets[0]=base+path.table;
 offsets[1]=base+path.polygon.address;offsets[2]=base+path.release_path.address;
 offsets[3]=base+path.init_path.address;offsets[4]=base+path.destroy_geometry.address;
 offsets[5]=0; // Reserved. G2 coverage does not depend on vendor Contains.
 return 1;
}
extern "C" __attribute__((visibility("default"))) int mi_home_engine_patch_allowed(uintptr_t offset,int replay){return engine_bindings_ready&&engine_resolver.can_patch(offset,replay!=0);}
extern "C" __attribute__((visibility("default"))) int mi_home_engine_compare(const void*a,const void*b,size_t n){
 if(engine_bindings_ready){uintptr_t pc=reinterpret_cast<uintptr_t>(a)-resolved_engine_base;
  for(const auto&r:engine_resolver.bindings)if(!r.field&&!r.bytes.empty()&&(pc==r.address||pc==r.address+4)){
   if(r.validation)return 0;
   size_t skip=pc-r.window;if(skip>=r.bytes.size())return 1;
   // Shared verified instruction/field/call binding replaces the old ELF's
   // literal bytes. Revalidate its actual image bytes, never an old address.
   return memcmp(a,r.bytes.data()+skip,std::min(n,r.bytes.size()-skip));
  }
 }return memcmp(a,b,n);
}
#endif
static bool target(){char name[128]{};FILE*f=fopen("/proc/self/cmdline","r");if(!f)return false;fread(name,1,127,f);fclose(f);return !strcmp(name,"com.miui.home");}
static int modules(dl_phdr_info*i,size_t,void*ctx){auto*c=static_cast<unsigned*>(ctx);if(!i->dlpi_name)return 0;const char*s=strrchr(i->dlpi_name,'/');s=s?s+1:i->dlpi_name;if(!strcmp(s,"libapp.so"))++c[0];if(!strcmp(s,"libapp_launcher.so"))++c[1];if(!strcmp(s,"libhyper_os_flutter.so"))++c[2];return 0;}
static bool native_ready(){unsigned c[3]{};dl_iterate_phdr(modules,c);return c[0]==1&&c[1]==1&&c[2]==1;}
static void fail(const std::string&s){error=s;__android_log_print(ANDROID_LOG_ERROR,"LiquidTabHomeRuntime","%s",s.c_str());}
static void reject_part(Part& part,const std::string& stage){
 auto detail=part.handle?reinterpret_cast<const char*(*)()>(dlsym(part.handle,"mi_home_bridge_last_error")):nullptr;
 const char*reason=detail?detail():nullptr;
 part.rejection=stage+(reason&&*reason?std::string(":")+reason:"");
 fail(std::string(part.file)+": "+part.rejection);
}
#ifdef __ANDROID__
extern "C" void mi_home_core_guard_prepare();
extern "C" uint64_t mi_home_core_guard_set_enabled(int);
extern "C" uint64_t mi_home_core_guard_status();
#endif
static bool load(Part&p){
#ifdef __ANDROID__
 if(&p==&parts[0]){
  mi_home_core_guard_prepare();
  p.set=mi_home_core_guard_set_enabled;p.status=mi_home_core_guard_status;
  if((p.status()&1)==1)return true;
  reject_part(p,"reclaim_contract_rejected");
  return false;
 }
#endif
 if(!p.handle){auto path=directory+"/"+p.file;p.handle=dlopen(path.c_str(),RTLD_NOW|RTLD_LOCAL);
  if(!p.handle){
   const char* why=dlerror();
   p.rejection="dlopen_failed";
   if(why&&*why)p.rejection+=":"+std::string(why).substr(0,384);
   fail(std::string(p.file)+": "+p.rejection);
   return false;
  }
  auto prepare=reinterpret_cast<void(*)()>(dlsym(p.handle,"mi_home_bridge_prepare"));if(prepare)prepare();
 }
 p.set=reinterpret_cast<uint64_t(*)(int)>(dlsym(p.handle,"mi_home_bridge_set_enabled"));p.status=reinterpret_cast<uint64_t(*)()>(dlsym(p.handle,"mi_home_bridge_status"));auto capability=reinterpret_cast<uintptr_t(*)()>(dlsym(p.handle,"mi_home_bridge_target"));
 if(!p.set||!p.status||!capability||!capability()||(p.status()&1)!=1){reject_part(p,"binding_rejected");return false;}return true;
}
// Part 8 accepts mode 2 as native material with the desktop contours enabled.
static constexpr int soft_glass_mode=2;
static int part_mode(unsigned index,const int*c){
 return !c[0]?0:index==8&&!c[3]?soft_glass_mode:1;
}
static bool toggle(Part&p,int mode){
 if(p.mode==mode)return true;
 const uint64_t status=p.set(mode);
 const auto mask=&p==&parts[8]?11u:3u;
 const auto expected=mode==soft_glass_mode?11u:mode?3u:1u;
 if((status&mask)!=expected){
  // Reconcile a failed transition before attempting rollback.
  // A rejected setter may already have activated its renderer. The status
  // getter is independent of the return code and lets rollback turn it off.
  const uint64_t observed=mask==11u&&p.status?p.status():status;
  p.mode=mask==11u?(observed&2?(observed&8?soft_glass_mode:1):0):(mode?1:p.mode);
  reject_part(p,mode?"enable_rejected":"disable_rejected");return false;
 }
 p.mode=mode;return true;
}
// The renderer can read base semantics directly. Folder interactions supply
// the enhanced page/press data and shortcut controls only when available.
static constexpr unsigned needs[]={0,1,1,1,1|1<<3,1,1,1|1<<1|1<<3,1|1<<1|1<<2|1<<3|1<<5};
static unsigned missing_dependency(unsigned index){
 for(unsigned dependency=0;dependency<index;dependency++)
  if((needs[index]&(1u<<dependency))&&!parts[dependency].mode)return dependency;
 return index;
}
static bool parameter(unsigned index,const char*name,uint64_t v){
 auto f=reinterpret_cast<uint64_t(*)(uint64_t)>(dlsym(parts[index].handle,name));if(!f||!f(v)){fail(std::string("configuration contract rejected: ")+name);return false;}return true;
}
static bool prepare_part(unsigned index,int mode,const int* config){
 auto& part=parts[index];
 const auto missing=missing_dependency(index);
 if(missing!=index){
  part.available=false;
  part.rejection=std::string("needs_")+parts[missing].file;
  return true;
 }
 part.available=load(part);
 // The renderer can consume a retained frame immediately when enabled.
 // Keep it loaded and inactive until apply() has published its settings.
 if(index==8)return true;
 // A launcher already building its first layer can execute the Dock hooks
 // during the rest of initialization. Seed both inputs before enabling them.
 if(index==7&&part.available&&mode){
  const home_dock::GeometrySettings geometry{unsigned(config[4]),unsigned(config[10])};
  if(!parameter(7,"mi_home_set_dock_geometry",geometry.packed()))return false;
 }
 // MAML publishes its radius while creating the widget's first texture.
 // Seed the value before the producer can reach the newly installed hook.
 if(index==5&&part.available&&mode&&!parameter(5,"mi_home_set_maml_radius",
                                               part_mode(8,config)?unsigned(config[16]):100u))return false;
 if(!part.available||!mode||toggle(part,mode))return true;
 const auto failure=part.rejection;
 if(!toggle(part,false))return false;
 part.rejection=failure;
 part.available=false;
 return true;
}
static bool apply(const int*c){
 if(configured&&!memcmp(previous,c,sizeof(previous)))return true;
 int desired[9],was[9];
 for(unsigned i=0;i<9;i++){
  desired[i]=parts[i].available?part_mode(i,c):0;
  was[i]=parts[i].mode;
 }
 bool ok=true;for(int i=8;i>=0&&ok;i--)if(!desired[i])ok=toggle(parts[i],0);
 for(unsigned i=0;i<8&&ok;i++)if(desired[i])ok=toggle(parts[i],desired[i]);
 const bool all=!configured||!previous[0]||previous[3]!=c[3];
 bool repaint=false;
 const struct {unsigned part,index;const char*name;} parameters[]={
  {6,1,"mi_home_set_menu_blur"},{6,7,"mi_home_set_menu_dim"},
  {8,2,"mi_home_set_menu_blur"},{8,5,"mi_home_set_glass_refraction"},{8,6,"mi_home_set_menu_tint"},
  {8,8,"mi_home_set_widget_glass"},{8,9,"mi_home_set_dock_radius"},
  {8,11,"mi_home_set_dock_curve"},{8,12,"mi_home_set_edge_appearance"},
  {8,13,"mi_home_set_widget_tint"},{8,14,"mi_home_set_desktop_blur"},{8,15,"mi_home_set_desktop_tint"}};
 if(ok&&c[0])for(const auto&p:parameters)if(desired[p.part]&&(all||previous[p.index]!=c[p.index])){
  // Material sliders only configure liquid optics. The two Dock contour
  // values remain live when the renderer is in native-glass mode.
  if(p.part==8&&!c[3]&&p.index!=9&&p.index!=11)continue;
  if(p.part==8)repaint=true;
  if(!parameter(p.part,p.name,c[p.index])){ok=false;break;}
 }
 if(ok&&desired[8]&&c[3]&&(all||previous[35]!=c[35])){
  repaint=true;
  ok=parameter(8,"mi_home_set_glasmio_diffusion",unsigned(c[35]));
 }
 // The background is independent of both the layout and the optical recipe.
 if(ok&&desired[8]&&(all||previous[31]!=c[31]||
    (!c[3]&&memcmp(previous+32,c+32,3*sizeof(*c))))) {
  const unsigned policy=unsigned(c[31])|(c[3]?home_surface::glasmio:0u)|
      (unsigned(c[32])<<8)|(unsigned(c[33])<<16)|(unsigned(c[34])<<24);
  repaint=true;
  ok=parameter(8,"mi_home_set_surface_policy",policy);
 }
 if(ok&&desired[8]&&(all||previous[16]!=c[16]||previous[17]!=c[17])){
  repaint=true;
  ok=parameter(8,"mi_home_set_large_folder_shape",unsigned(c[16])|(unsigned(c[17])<<8));
 }
 if(ok&&desired[8]&&!toggle(parts[8],desired[8])){
  const auto failure=parts[8].rejection;
  ok=!configured&&toggle(parts[8],0);
  if(ok){
   parts[8].available=false;
   parts[8].rejection=failure;
   desired[8]=0;
  }
 }
 if(ok&&desired[5]&&(all||previous[16]!=c[16]||bool(previous[0])!=bool(c[0])))
  ok=parameter(5,"mi_home_set_maml_radius",desired[8]?unsigned(c[16]):100u);
 if(ok&&desired[5]&&(all||was[8]!=desired[8]||previous[8]!=c[8]))
  ok=parameter(5,"mi_home_set_widget_stack_background",desired[8]==1&&c[8]);
 if(ok&&desired[5]&&(all||was[8]!=desired[8]||home_widget_decoration(previous)!=home_widget_decoration(c)||
    home_widget_decoration_drawables(previous)!=home_widget_decoration_drawables(c)||
    home_step_backdrop(previous)!=home_step_backdrop(c)||previous[29]!=c[29])){
  const auto step_receipt=reinterpret_cast<uint64_t(*)()>(dlsym(parts[5].handle,"mi_home_step_backdrop_receipt"));
  const auto set_step=reinterpret_cast<uint64_t(*)(uint64_t,uint32_t)>(dlsym(parts[5].handle,"mi_home_set_step_backdrop"));
  const bool liquid_widgets=desired[8]==1&&c[8];
  const uint64_t steps=liquid_widgets&&step_receipt&&(step_receipt()&1)?home_step_backdrop(c):0;
  const uint64_t sleep_layouts=liquid_widgets?home_widget_decoration(c):0;
  const uint64_t sleep_drawables=sleep_layouts?home_widget_decoration_drawables(c,steps!=0):0;
  ok=set_step&&set_step(steps,steps?uint32_t(c[29]):0)&&
   parameter(5,"mi_home_set_widget_decoration",sleep_layouts)&&
   parameter(5,"mi_home_set_widget_decoration_drawables",sleep_drawables);
  if(!ok)fail("configuration contract rejected: widget background ownership");
 }
 const uint64_t calendar=desired[8]==1?home_calendar_tint_rule(c):0;
 if(ok&&desired[5]&&(all||home_calendar_tint_rule(previous)!=calendar||previous[26]!=c[26])){
  const auto set_palette=reinterpret_cast<uint64_t(*)(uint64_t,uint32_t)>(
   dlsym(parts[5].handle,"mi_home_set_calendar_backdrop_palette"));
  ok=set_palette&&set_palette(calendar,uint32_t(c[26]));
  if(!ok)fail("configuration contract rejected: calendar backdrop palette");
 }
 if(ok&&desired[7]&&(all||previous[4]!=c[4]||previous[10]!=c[10])){
  const home_dock::GeometrySettings dock{unsigned(c[4]),unsigned(c[10])};
  ok=parameter(7,"mi_home_set_dock_geometry",dock.packed());
 }
 if(ok&&desired[8]&&repaint)ok=parameter(8,"mi_home_flush_settings",0);
 if(!ok){for(int i=8;i>=0;i--)if(!was[i])toggle(parts[i],0);for(unsigned i=0;i<9;i++)if(was[i])toggle(parts[i],was[i]);return false;}
 memcpy(previous,c,sizeof(previous));configured=true;return true;
}
static std::string initialize(const std::string&next,const int*c){
 std::lock_guard<std::mutex>hold(lock);if(!target())return "wrong target process";if(!native_ready())return "waiting for native launcher modules";
 if(!installed&&!c[0])return "disabled";
 if(!directory.empty()&&directory!=next)return "module generation changed; normal launcher restart required";directory=next;error.clear();
#ifdef __ANDROID__
 if(!prepare_engine())return error;
#endif
 if(!installed){
#ifdef __ANDROID__
  LauncherImageFiles startup_files;
  struct StartupScope {
   explicit StartupScope(LauncherImageFiles& files){launcher_startup_files=&files;}
   ~StartupScope(){launcher_startup_files=nullptr;}
  } startup_scope(startup_files);
#endif
  for(unsigned i=0;i<9;i++)if(!prepare_part(i,part_mode(i,c),c))return error;
  installed=true;
 }
 bool ok=apply(c);if(ok)__android_log_print(ANDROID_LOG_INFO,"LiquidTabHomeRuntime","module-owned in-process runtime active=%d liquid=%d",c[0],c[3]);
 if(!ok)return error;
 if(!c[0])return "disabled";
 for(unsigned i:{6u,7u,8u})if(parts[i].mode)return "active";
 return error.empty()?"no desktop feature contract available":error;
}
static uint64_t refresh_native(){
 std::lock_guard<std::mutex>hold(lock);if(!installed||!parts[1].mode)return 0;
 auto request=reinterpret_cast<uint64_t(*)()>(dlsym(parts[1].handle,"mi_home_request_owned_frame"));if(request)request();
 auto refresh=reinterpret_cast<uint64_t(*)()>(dlsym(parts[1].handle,"mi_home_refresh_owned_semantics"));if(refresh)refresh();
 if(parts[4].mode){
  auto folders=reinterpret_cast<uint64_t(*)()>(dlsym(parts[4].handle,"mi_home_refresh_owned_semantics"));if(folders)folders();
 }
 return parts[3].status?parts[3].status()>>8:0;
}
static bool native_consumers_ready(){
 std::lock_guard<std::mutex>hold(lock);
 return installed&&parts[1].status&&(parts[1].status()&768)==256&&
  parts[3].status&&(parts[3].status()>>8)&&parts[5].status&&(parts[5].status()>>8)&&
   (!parts[7].mode||(parts[7].status&&(parts[7].status()>>8)));
}
extern "C" JNIEXPORT jboolean JNICALL Java_io_github_offlineglass_hook_adapters_mi_1home_HomeNativeRuntime_ready(JNIEnv*,jclass){return target()&&native_ready();}
extern "C" JNIEXPORT jstring JNICALL Java_io_github_offlineglass_hook_adapters_mi_1home_HomeNativeRuntime_apply(JNIEnv*env,jclass,jstring root,jintArray values){
 const int count=env->GetArrayLength(values);if(count<10||count>home_config_size)return env->NewStringUTF("configuration size mismatch");
 int c[home_config_size]{};c[10]=100;c[11]=100;c[13]=100;c[15]=8;c[16]=100;c[17]=100;c[30]=100;c[31]=1;c[32]=c[33]=c[34]=100;c[35]=0;env->GetIntArrayRegion(values,0,count,c);
 if(!home_config_valid(c))return env->NewStringUTF("configuration values out of range");
 const char*s=env->GetStringUTFChars(root,nullptr);std::string next=s;env->ReleaseStringUTFChars(root,s);
 return env->NewStringUTF(initialize(next,c).c_str());
}
extern "C" JNIEXPORT jlong JNICALL Java_io_github_offlineglass_hook_adapters_mi_1home_HomeNativeRuntime_refresh(JNIEnv*,jclass){return refresh_native();}
#ifdef __ANDROID__
#include "home_native_entry.h"
#endif
