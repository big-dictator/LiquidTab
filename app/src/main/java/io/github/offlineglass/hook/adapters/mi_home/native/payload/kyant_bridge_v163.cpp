// Phone Dock experiment. Kyant supplies optics; native PassBlur supplies pixels.
// No icons, input handlers, whole-screen capture or per-frame tree scans.
#include <android/log.h>
#include <dlfcn.h>
#include <link.h>
#include <sys/mman.h>
#include <unistd.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <stdio.h>
#include <math.h>
#include <initializer_list>
#include "kyant_engine.generated.h"
#include "semantic_contract.h"
#include "interaction_state.h"
#include "interaction_engine_v43.generated.h"
#include "native_shape.h"
#include "surface_role_policy.h"
#include "owned_relay_pool.h"
#include "desktop_edge_settings.h"
#include "engine_shared_pair.h"
#include "role_cache_policy.h"
#include "owned_menu_config.generated.h"
#include "menu_animation.generated.h"
#include "folder_source_policy.h"
#include "dock_backdrop.h"
#include "folder_filter_space.h"
#include "glass_refraction_policy.h"
#include "menu_snapshot_contour.h"
#include "menu_continuous_policy.h"
#include "menu_continuous.generated.h"
#include "menu_snapshot_mapping.h"
#include "kyant_shader_folder_scene.generated.h"
#include "widget_snapshot.generated.h"
#include "widget_snapshot_mapping.h"
#include "widget_runtime_mapping.h"
#include <time.h>
#include "widget_filter_space.h"
#include "widget_filter_space.generated.h"
#include "widget_stage.generated.h"
#include <pthread.h>
#include "menu_tint_policy.h"
#include "home_surface_policy.h"
#include "engine_shared_pair.h"
#include "home_glasmio_contour.h"
extern "C" void mi_home_save_layer_hook();
extern "C" void mi_home_hyper_material_hook();
extern "C" {
__attribute__((visibility("hidden"))) void* mi_home_save_layer_original=nullptr;
__attribute__((visibility("hidden"))) void* mi_home_hyper_material_original=nullptr;
}
static uintptr_t engine;
static unsigned matches;
static bool ready,failed;static bool widget_snapshot_ready,menu_reveal_ready,wallpaper_feed_ready;
static int material_mode=0;
static int active_material_mode(){return __atomic_load_n(&material_mode,__ATOMIC_ACQUIRE);}
static bool use_liquid_material(){return active_material_mode()==1;}
static thread_local unsigned widget_snapshot_depth;
static pthread_mutex_t widget_anchor_mutex=PTHREAD_MUTEX_INITIALIZER;
static home_widget_snapshot::Anchors widget_anchors;
static uint64_t widget_capture_contours;
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_widget_capture_contours(){
 return __atomic_load_n(&widget_capture_contours,__ATOMIC_RELAXED);
}
struct WidgetCaptureRow {uint64_t layer;float capture[4],map[4];};struct WidgetCaptureTrace {uint64_t scopes,draws,mapped,missing;WidgetCaptureRow rows[32];};static WidgetCaptureTrace widget_capture_trace;
struct WidgetAlignmentAudit{uint64_t checked,missing,failed;double max_error;struct Row{uint64_t layer;float reference[4],capture[4],actual[4],sample[4];double error;}rows[32];};static WidgetAlignmentAudit widget_alignment_audit;
extern "C" {void mi_home_widget_capture_hook();__attribute__((visibility("hidden"))) void*mi_home_widget_capture_target=nullptr;__attribute__((visibility("hidden"))) void*mi_home_widget_capture_continue=nullptr;}
extern "C" __attribute__((visibility("hidden"))) void mi_home_widget_capture_enter(){
 ++widget_snapshot_depth;
 __atomic_add_fetch(&widget_capture_trace.scopes,1,__ATOMIC_RELAXED);
}
extern "C" __attribute__((visibility("hidden"))) void mi_home_widget_capture_leave(){
 if(widget_snapshot_depth)--widget_snapshot_depth;
}

static uint64_t paints,created;
static unsigned diagnostics;
static uint64_t source_updates,source_generation,scene_only_paints;
static uint64_t glass_refraction_percent=100;
static uint64_t widget_glass_enabled=0;
static bool use_widget_contour(){
 return !use_liquid_material()||__atomic_load_n(&widget_glass_enabled,__ATOMIC_RELAXED);
}
static uint64_t widget_glass_paints;
static uint64_t widget_glass_matches,widget_no_clip,widget_runtime_paints,edge_runtime_paints,widget_press_maps,widget_drag_paints;
static unsigned interaction_contours;
static uint64_t folder_preview_drawn;
static unsigned folder_preview_stages;
static void(*report_desktop_glass)();
static unsigned edge_appearance;
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_widget_glass_paints(){
 return __atomic_load_n(&widget_glass_paints,__ATOMIC_RELAXED);
}
extern "C" __attribute__((visibility("default"))) void mi_home_desktop_glass_counts(uint64_t* out){
 out[0]=__atomic_load_n(&widget_glass_matches,__ATOMIC_RELAXED);
 out[1]=__atomic_load_n(&widget_no_clip,__ATOMIC_RELAXED);
 out[2]=__atomic_load_n(&widget_runtime_paints,__ATOMIC_RELAXED);
 out[3]=__atomic_load_n(&edge_runtime_paints,__ATOMIC_RELAXED);
 out[4]=__atomic_load_n(&widget_press_maps,__ATOMIC_RELAXED);
 out[5]=__atomic_load_n(&widget_drag_paints,__ATOMIC_RELAXED);
 // Keep the metrics ABI with the retired live-return slots zeroed.
 memset(out+6,0,11*sizeof(*out));
 out[10]=widget_snapshot_ready;
 out[6]=__atomic_load_n(&interaction_contours,__ATOMIC_RELAXED);
 out[7]=__atomic_load_n(&folder_preview_drawn,__ATOMIC_ACQUIRE);
 out[8]=__atomic_load_n(&folder_preview_stages,__ATOMIC_ACQUIRE);
}
static void first_glass_event(uint64_t& counter){
 if(__atomic_add_fetch(&counter,1,__ATOMIC_RELAXED)==1&&report_desktop_glass)report_desktop_glass();
}
static void record_search_input(bool scene_only){
 static unsigned reported;
 const unsigned bit=scene_only?2u:1u;
 if((__atomic_load_n(&reported,__ATOMIC_RELAXED)&bit)||
    (__atomic_fetch_or(&reported,bit,__ATOMIC_RELAXED)&bit))return;
 __android_log_print(ANDROID_LOG_INFO,"LiquidTabHomeKyant",
                     "Search glass input=%s",scene_only?"native_scene":"wallpaper");
}
static void record_folder_preview(unsigned stage){
 if(__atomic_load_n(&folder_preview_stages,__ATOMIC_RELAXED)&stage)return;
 __atomic_fetch_or(&folder_preview_stages,stage,__ATOMIC_RELEASE);
 if(report_desktop_glass)report_desktop_glass();
}
static unsigned surface_policy=home_surface::defaults;
static bool native_blur_capable,native_radius_capable;
static float (*dock_density)();
static bool (*matches_dock_backdrop)(int,float,float,float,float,float,float,float);
static thread_local unsigned unkeyed_dock_slot=~0u,unkeyed_search_slot=~0u;
static uint64_t native_edges[4]{};
extern "C" __attribute__((visibility("default"))) void mi_home_native_edges(uint64_t* out){
 for(unsigned j=0;j<4;++j)out[j]=__atomic_load_n(&native_edges[j],__ATOMIC_RELAXED);
}
static unsigned surface_events;
static void surface_event(unsigned bit){
 if(!(__atomic_load_n(&surface_events,__ATOMIC_RELAXED)&bit)&&
    !(__atomic_fetch_or(&surface_events,bit,__ATOMIC_RELAXED)&bit)&&report_desktop_glass)report_desktop_glass();
}
extern "C" __attribute__((visibility("default"))) unsigned mi_home_surface_events(){
 return __atomic_load_n(&surface_events,__ATOMIC_RELAXED)|(native_blur_capable?1u:0u);
}
static uint64_t dock_radius_percent=100;
static uint64_t dock_curve_percent=100;
static void(*observe_dock_paint)(double,double,double,double,double,double);
static uint64_t menu_tint_packed=8;
static unsigned(*read_platform_night)();
static unsigned theme_tint(unsigned packed){
 if(!read_platform_night)return packed;
 return home_menu_tint::with_platform_night(packed,home_menu_tint::PlatformNight(read_platform_night()));
}
static unsigned widget_tint_percent=40,desktop_blur_centi=0,desktop_tint_percent=8;
// Common optical base for native glass widgets in each theme.
static constexpr uint32_t widget_light_base=0xffffffu,widget_dark_base=0x1a1a1bu;
static unsigned desktop_tint_drawn=256,folder_tint_drawn=256,dock_tint_drawn=256;
static unsigned menu_tint_drawn=256;
static constexpr unsigned default_folder_shape=100u|(100u<<8);
static unsigned folder_shape=default_folder_shape;
static uint64_t large_folder_paints;
static unsigned large_folder_drawn_shape;
static unsigned large_folder_drawn_config=~0u;
struct WidgetShapeDraw {uint64_t bounds; unsigned style;};
static WidgetShapeDraw widget_shape_draws[8]{};
static WidgetShapeDraw folder_shape_draws[16]{};
static uint64_t widget_optics[8][2]{};
static uint64_t widget_native_clips;
static WidgetShapeDraw widget_native_contours[8]{};
extern "C" __attribute__((visibility("default"))) void mi_home_widget_native_contours(uint64_t* out){
 for(unsigned i=0;i<8;++i){
  out[2*i]=__atomic_load_n(&widget_native_contours[i].bounds,__ATOMIC_ACQUIRE);
  out[2*i+1]=__atomic_load_n(&widget_native_contours[i].style,__ATOMIC_RELAXED);
 }
}
extern "C" __attribute__((visibility("default"))) void mi_home_widget_optics_receipt(uint64_t* out){
 for(unsigned i=0;i<8;i++){
  out[2*i]=__atomic_load_n(&widget_optics[i][0],__ATOMIC_ACQUIRE);
  out[2*i+1]=__atomic_load_n(&widget_optics[i][1],__ATOMIC_RELAXED);
 }
 out[16]=__atomic_load_n(&widget_native_clips,__ATOMIC_RELAXED);
}
extern "C" __attribute__((visibility("default"))) void mi_home_folder_shape_receipt(uint64_t*out){
 for(unsigned i=0;i<16;++i){
  out[2*i]=__atomic_load_n(&folder_shape_draws[i].bounds,__ATOMIC_ACQUIRE);
  out[2*i+1]=__atomic_load_n(&folder_shape_draws[i].style,__ATOMIC_RELAXED);
 }
}
extern "C" __attribute__((visibility("default"))) void mi_home_widget_shape_receipt(uint64_t*out){
 for(unsigned i=0;i<8;++i){
  out[2*i]=__atomic_load_n(&widget_shape_draws[i].bounds,__ATOMIC_ACQUIRE);
  out[2*i+1]=__atomic_load_n(&widget_shape_draws[i].style,__ATOMIC_RELAXED);
 }
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_large_folder_paints(){
 return __atomic_load_n(&large_folder_paints,__ATOMIC_RELAXED);
}
extern "C" __attribute__((visibility("default"))) unsigned mi_home_large_folder_drawn_shape(){
 return __atomic_load_n(&large_folder_drawn_shape,__ATOMIC_ACQUIRE);
}
extern "C" __attribute__((visibility("default"))) unsigned mi_home_desktop_tint_drawn(){
 return __atomic_load_n(&desktop_tint_drawn,__ATOMIC_ACQUIRE);
}
extern "C" __attribute__((visibility("default"))) unsigned mi_home_drawn_surface_tint(unsigned dock){
 return __atomic_load_n(dock?&dock_tint_drawn:&folder_tint_drawn,__ATOMIC_ACQUIRE);
}
extern "C" __attribute__((visibility("default"))) unsigned mi_home_menu_tint_drawn(){
 return __atomic_load_n(&menu_tint_drawn,__ATOMIC_ACQUIRE);
}
static uintptr_t widget_ellipse_vtable,widget_rect_vtable;
static uint64_t (*glass_request_frame)();

static thread_local uint64_t last_generation=~uint64_t(0);
extern "C" void mi_home_clip_hook();
extern "C" {__attribute__((visibility("hidden"))) void* mi_home_clip_original=nullptr;}
static uint64_t (*source_status)();
static int (*copy_bindings)(home_semantics::Snapshot*,uint64_t*);
static int (*filter_role)(void*);
static unsigned (*exact_filter_roles)(void*);
static unsigned (*widget_clip_role)(uint64_t);
static unsigned (*widget_filter_epoch)();
static unsigned (*folder_filter_epoch)();
static unsigned (*folder_scene_role)(uint64_t);
static void (*set_animation_glass)(int);
static void (*set_widget_animation)(uint64_t);
static int (*refresh_interactions)(home_interactions::State*,uint64_t*);
static uint64_t *owned_menu_bits,*owned_menu_valid;
static thread_local home_interactions::State interaction;
static thread_local uint64_t interaction_revision;
static bool read_interactions(){
 return refresh_interactions&&refresh_interactions(&interaction,&interaction_revision);
}
static thread_local home_semantics::Snapshot semantic;
static thread_local uint64_t semantic_revision;
static void* program;
static void* owned_stage;
using home_engine_shared::Pair;
static auto release_owner(){return reinterpret_cast<home_engine_shared::ReleaseOwner>(engine+kEngineReleaseTexture);}
static uint32_t wallpaper_size;
extern "C" __attribute__((visibility("default"))) uint32_t mi_home_wallpaper_size(){
 return __atomic_load_n(&wallpaper_size,__ATOMIC_RELAXED);
}
struct RasterSource {
 Pair backdrop{},input{};
 long width=0,height=0;
 ~RasterSource(){
  home_engine_shared::release(input,release_owner());
  home_engine_shared::release(backdrop,release_owner());
 }
};
// Runtime effects can replay after the producer has swapped its texture.
static thread_local RasterSource raster_source;
extern "C" void mi_home_runtime_hook();
extern "C" {__attribute__((visibility("hidden"))) void* mi_home_runtime_original=nullptr;}
template<class T> static T& at(void* p,size_t n){return *reinterpret_cast<T*>(static_cast<unsigned char*>(p)+n);}
static void* zero(size_t n){return calloc(1,n);}
static void log(const char* event){__android_log_print(ANDROID_LOG_INFO,"LiquidTabHomeKyant","%s",event);}
static uint16_t field(unsigned char* t,int index){auto* v=t-*reinterpret_cast<int32_t*>(t);int o=4+index*2;return o<*reinterpret_cast<uint16_t*>(v)?*reinterpret_cast<uint16_t*>(v+o):0;}
static unsigned char* indirect(unsigned char* t,int index){int o=field(t,index);if(!o)return nullptr;auto* p=t+o;return p+*reinterpret_cast<uint32_t*>(p);}
static int find_engine(dl_phdr_info* info,size_t,void*){
 if(info->dlpi_name&&strstr(info->dlpi_name,"/libhyper_os_flutter.so")){engine=info->dlpi_addr;++matches;}return 0;
}
static bool init_program(){
 auto* blob=static_cast<unsigned char*>(zero(sizeof(kHomeKyantShader)));if(!blob)return false;
 memcpy(blob,kHomeKyantShader,sizeof(kHomeKyantShader));
 auto* stage_table=indirect(blob+*reinterpret_cast<uint32_t*>(blob),4);if(!stage_table)return false;
 void* mapping=zero(64),*mapping_ref=zero(16),*stage=zero(1024),*effect=zero(32);
 if(!mapping||!mapping_ref||!stage||!effect)return false;
 at<uintptr_t>(mapping,0)=engine+kVtMapping;
 at<void*>(mapping,8)=blob;at<uint64_t>(mapping,16)=sizeof(kHomeKyantShader);
 at<void*>(mapping_ref,0)=mapping;
 reinterpret_cast<void(*)(void*,void*,void*)>(engine+kEngineRuntimeStage)(stage,stage_table,mapping_ref);
 at<uintptr_t>(effect,0)=engine+kVtRuntimeEffect;at<int32_t>(effect,8)=1;at<void*>(effect,16)=stage;
 owned_stage=stage;
 program=zero(64);if(!program)return false;at<void*>(program,48)=effect;
 return true;
}
struct Material {
 unsigned widget_epoch=0;
 unsigned folder_epoch=0;
 unsigned folder_geometry_revision=0,typed_folder_role=0;
 unsigned folder_config=default_folder_shape;
 bool square_widget=false,clock_widget=false,circular_clip=false;
 unsigned reported_widget_style=~0u;
 unsigned reported_folder_style=~0u;
 uint64_t reported_folder_bounds=0;
 void* folder_filter=nullptr;
 void* widget_filter=nullptr;
 void* widget_replacement_source=nullptr;
 bool clock_snapshot=false;
 uint64_t reported_widget_optics=~uint64_t(0);
 void* original;void* filter;void* composed_filter;float* uniforms;
 uint64_t layer;int owner;bool dock,shape_ready,search,interaction,menu,folder,large_folder;
 float local_width,local_height;home_shape::Radii radii;
 bool offscreen,full_scene,live,folder_preview,scene_only,projected_folder,projected_dock;void* canvas;uint64_t used;Pair runtime_owner,composed_owner;Pair canonical;
 Pair native_copy{}; unsigned native_percent=100; float native_radius=-1;
 float input_matrix[16];
 float filter_local[4];float clip_rect[4];home_shape::Radii clip_raw;uint64_t clip_key,widget_extent,clip_layer;
 float widget_intrinsic[2];float widget_anchor[4];float scene_frame[4],scene_scale;float frame[4],world[4],world_scale,world_radius[4],optical_scale;
 struct {float bounds[12];unsigned mask,filter;int blend;uint64_t source_at_capture;unsigned sent;uint64_t after_ns;bool armed;} menu_draw;

};
struct SceneChecks {uint64_t owned_calls,owned_false,owned_true,last_flags,last_window,other_calls;};static SceneChecks scene_checks;

static thread_local Material cache[128]{};
static thread_local unsigned cache_size;static thread_local uint64_t cache_clock;
static thread_local unsigned folder_geometry_revision;
static thread_local home_role_cache::ObjectIndex<128,256,uint64_t> material_by_layer,material_by_clip,material_by_preview,widget_by_extent;
static thread_local home_role_cache::PointerIndex<128,256> material_by_uniforms;
static thread_local home_role_cache::PointerIndex<256,512> owned_filters;
// Only materials used by a replay can own a pending native overlay. Cached
// entries stay available for subsequent frames and nested replays.
static thread_local Material* live_materials[sizeof(cache)/sizeof(*cache)]{};
static thread_local unsigned live_material_count;
static thread_local Material* last_contents_material;
static uint64_t cache_recycles,cache_rejections;
struct SurfaceRow{uint64_t layer;unsigned stage;int owner;unsigned role,flags;float x,y,w,h;};struct SurfaceTrace{uint64_t count;SurfaceRow rows[128];};static thread_local SurfaceTrace surface_trace;
struct NativeOverlayTrace{uint64_t owned,glass,other,same_live_original;};static volatile NativeOverlayTrace overlay_trace;
struct RuntimeTrace{uint64_t calls,own_stage,selected,full_scene,snapshots,snapshot_selected;unsigned choose_tid,input_tid;};static thread_local RuntimeTrace runtime_trace;
static bool widget_filter_space_ready;
struct FolderSceneTrace{uint64_t count,rejected,anisotropic;struct Row{uint64_t layer;float canvas[4],effect[4],snapshot[4],lens[2],offset[2],desktop[4],axis[2];}rows[64];};static FolderSceneTrace folder_scene_trace;
struct FolderRejectTrace{uint64_t count;struct Row{uint64_t layer;float local[4],canvas[16],effect[16],snapshot[16];}rows[16];};static FolderRejectTrace folder_reject_trace;
static uint64_t folder_nonuniform_clips;
static uint64_t moving_hits;
struct RevealStats{uint64_t matched,no_clip,rendered;};static volatile RevealStats reveal_stats;
struct MenuPaintRow{uint64_t layer;float x,y,w,h,radius,scale;unsigned classic,full_scene;};
struct MenuPaintTrace{uint64_t count;MenuPaintRow rows[128];};static volatile MenuPaintTrace menu_paint_trace;
struct MenuOpticsTrace{uint64_t count;float rows[128][8];};static volatile MenuOpticsTrace optics_trace;
struct MappingRow{uint64_t layer;float values[22];};struct MappingTrace{uint64_t count;MappingRow rows[128];};static volatile MappingTrace mapping_trace;

struct QualityRow {uint64_t layer;uint32_t menu,width,height,wall_width,wall_height;float sx,sy,ex,ey;};
static struct {uint64_t count;QualityRow rows[256];} quality_trace;

static void* find_blur(void* p,int depth=0){
 if(!p||depth>8)return nullptr;
 uintptr_t vt=at<uintptr_t>(p,0);
 if(vt==engine+kVtBlurFilter||vt==engine+kVtGlassFilter||vt==engine+kVtClassicBlurRect||vt==engine+kVtBlurRect)return p;
 if(vt!=engine+kVtComposeFilter)return nullptr;
 if(void* a=find_blur(at<void*>(p,40),depth+1))return a;
 return find_blur(at<void*>(p,56),depth+1);
}
static bool equal_bounds(const float*a,const float*b){for(unsigned i=0;i<4;i++)if(fabsf(a[i]-b[i])>2)return false;return true;}

extern "C" void mi_home_copy_native_filter(Pair*,void*,uintptr_t);
extern "C" void mi_home_make_menu_blur(Pair*,uintptr_t,float,float);
extern "C" void mi_home_widget_share_hook();
extern "C" {__attribute__((visibility("hidden"))) void* mi_home_widget_share_original=nullptr;}
static void(*copy_filter_role)(void*,const Pair*,bool);
extern "C" __attribute__((visibility("hidden"))) void mi_home_pass_widget_share(void*source,const Pair*copy){
 if(copy_filter_role)copy_filter_role(source,copy,use_widget_contour());
}
static void release_material(Material& material){
 for(Pair* pair:{&material.composed_owner,&material.runtime_owner,&material.canonical,&material.native_copy})
  home_engine_shared::release(*pair,release_owner());
}
static void retain_native_identity(Material& result,void* original){
 if(at<uintptr_t>(original,0)!=engine+kVtGlassFilter||result.search)return;
 // This copy is for native equality checks against retained layer clones.
 const auto shared=mi_home_widget_share_original?
  reinterpret_cast<uintptr_t>(mi_home_widget_share_original):engine+kNativeGlassShared;
 mi_home_copy_native_filter(&result.canonical,original,shared);
}
// The original may also belong to a retained scene. Never edit it or the
// canonical equality key. Reuse the engine-owned clone for an unchanged
// recipe and local bounds. A changed animation frame always gets a fresh copy.
static void* native_surface(Material& v,void* original,unsigned policy,float radius){
 if(!v.canonical.object||v.menu||v.search)return original;
 const unsigned pct=home_surface::blur(policy,v.dock,v.folder,v.owner==-16);
 float a=at<float>(original,40),b=at<float>(original,44);
 const bool blur=native_blur_capable&&home_surface::scale(a,b,pct);
 const bool contour=radius>0&&native_radius_capable&&isfinite(at<float>(original,48))&&
    fabsf(at<float>(original,48)-radius)>.001f;
 if(!blur&&!contour)return original;
 const bool stable=!memcmp(static_cast<char*>(v.canonical.object)+8,static_cast<char*>(original)+8,40)&&
    reinterpret_cast<bool(*)(void*,void*)>(engine+kNativeGlassEquals)(v.canonical.object,original);
 if(stable&&v.native_copy.object&&v.native_percent==pct&&v.native_radius==radius)return v.native_copy.object;
 Pair copy{};
 const auto shared=mi_home_widget_share_original?
   reinterpret_cast<uintptr_t>(mi_home_widget_share_original):engine+kNativeGlassShared;
 mi_home_copy_native_filter(&copy,original,shared);
 if(!copy.object||!copy.control||copy.object==original||at<uintptr_t>(copy.object,0)!=engine+kVtGlassFilter||
    memcmp(static_cast<char*>(copy.object)+8,static_cast<char*>(original)+8,40)){
  home_engine_shared::release(copy,release_owner());return original;
 }
 if(blur){at<float>(copy.object,40)=a;at<float>(copy.object,44)=b;}
 if(contour&&at<float>(copy.object,48)==at<float>(original,48)){
  at<float>(copy.object,48)=radius;
  const unsigned role=v.dock?0:v.large_folder?1:v.folder?2:3;
  const auto before=at<float>(original,48);
  const auto receipt=(uint64_t(lroundf(fminf(65535.f,fmaxf(0.f,before))*100))<<32)|uint32_t(lroundf(radius*100));
  __atomic_store_n(&native_edges[role],receipt,__ATOMIC_RELAXED);
  surface_event(64u<<role);
 }
 home_engine_shared::release(v.native_copy,release_owner());
 v.native_copy=copy;v.native_percent=stable?pct:~0u;v.native_radius=radius;
 if(blur)surface_event(v.dock?4u:v.folder?8u:16u);
 return copy.object;
}
static void map_legacy_lens(float* u,float scale,bool search=false){
 u[kHome_refractionHeight]=18.f*scale;
 u[kHome_refractionAmount]=home_glass_refraction::amount(-20.f*scale,search,
  __atomic_load_n(&glass_refraction_percent,__ATOMIC_RELAXED));
}
// A retained filter may be drawn again without a new choose_filter call.
static void update_liquid_optics(const Material& material){
 float* u=material.uniforms;
 // Every non-search mapping uses the same 18 dp height and -20 dp
 // displacement. Recover filter pixels on replay without accumulating scale.
 if(!material.search)u[kHome_refractionAmount]=home_glass_refraction::amount(
  u[kHome_refractionHeight]*(-20.f/18.f),false,
  __atomic_load_n(&glass_refraction_percent,__ATOMIC_RELAXED));
 u[kHome_desktopBlur]=(material.menu||material.search)?0.f:
  float(__atomic_load_n(&desktop_blur_centi,__ATOMIC_RELAXED))*.01f;
 u[kHome_glasmio]=0.f; // Retain the legacy uniform offset without a fog pass.
}
static bool make_material(Material& result,void* original){
 void* native_blur=find_blur(original);if(!native_blur&&!result.menu)return false;
 alignas(16) unsigned char data[kHomeUniformBytes]{},meta[48]{},samplers[32]{},shader[96]{},holder[72]{};
 at<void*>(meta,32)=data;at<uint64_t>(meta,40)=kHomeUniformBytes;
 at<void*>(shader,48)=program;at<void*>(shader,56)=meta;
 at<void*>(shader,64)=samplers;
 at<unsigned char*>(shader,72)=static_cast<unsigned char*>(samplers)+32;
 at<unsigned char*>(shader,80)=static_cast<unsigned char*>(samplers)+32;
 reinterpret_cast<void(*)(void*,void*)>(engine+kEngineInitShader)(holder,shader);
 void* runtime=at<void*>(holder,48);
 result.runtime_owner=at<Pair>(holder,48);
 if(!runtime||at<uintptr_t>(runtime,0)!=engine+kVtRuntimeFilter)return false;
 float* uniforms=at<float*>(at<void*>(runtime,72),0);
 if(!uniforms)return false;
 uniforms[kHome_canvasSize]=semantic.viewport[0];uniforms[kHome_canvasSize+1]=semantic.viewport[1];
 uniforms[kHome_depthEffect]=.2f;uniforms[kHome_tintStrength]=.08f;uniforms[kHome_nativeClipInfo+3]=-1;
 result.original=original;result.filter=runtime;result.uniforms=uniforms;
 if(result.menu&&native_blur&&at<uintptr_t>(original,0)!=engine+kVtGlassFilter){
  void* input=find_blur(original);if(!input)return false;
  Pair retained{};
  if(at<uintptr_t>(input,0)==engine+kVtClassicBlurRect){
   float sx=at<float>(input,40),sy=at<float>(input,44);
   if(!isfinite(sx)||!isfinite(sy)||sx<0||sy<0)return false;
   // The reveal Classic has tint/color stages. Keep only a native Gaussian,
   // with exactly its animated sigma; zero needs no native inner filter.
   if(sx>=.000244140625f||sy>=.000244140625f){
    mi_home_make_menu_blur(&retained,engine+kNativeMenuBlurMake,sx,sy);
    if(!retained.object||!retained.control||at<uintptr_t>(retained.object,0)!=engine+kVtBlurFilter){
     home_engine_shared::release(retained,release_owner());
     return false;
    }
   }
  }else {uintptr_t shared=reinterpret_cast<uintptr_t>(at<void*>(at<void*>(input,0),16));mi_home_copy_native_filter(&retained,input,shared);}
  if(retained.object){
  alignas(16) unsigned char outer[72]{},inner[72]{},combined[72]{};
  at<Pair>(outer,48)=at<Pair>(holder,48);at<Pair>(inner,48)=retained;
  reinterpret_cast<void(*)(void*,void*,void*)>(engine+kEngineInitCompose)(combined,outer,inner);
  result.composed_owner=at<Pair>(combined,48);result.composed_filter=result.composed_owner.object;
  home_engine_shared::release(retained,release_owner());
  if(!result.composed_filter||at<uintptr_t>(result.composed_filter,0)!=engine+kVtComposeFilter)return false;
  }

 }

 __atomic_add_fetch(&created,1,__ATOMIC_RELAXED);
 return true;
}
static bool matrix(void* canvas,float out[16]){
 uint64_t index=at<uint64_t>(canvas,0x138)+at<uint64_t>(canvas,0x140);
 if(!index||index>10000)return false;
 --index;void** blocks=at<void**>(canvas,0x120);if(!blocks)return false;
 auto* state=static_cast<unsigned char*>(blocks[index/16])+(index%16)*0x260;
 memcpy(out,state,64);for(unsigned i=0;i<16;i++)if(!isfinite(out[i]))return false;
 return true;
}
struct Rect4 {float left,top,right,bottom;};
static bool surface_frame(const Rect4& rect,const float* m,bool projected,
                          home_folder_filter_space::ProjectedFrame& out){
 if(projected)return home_folder_filter_space::frame(m,rect.left,rect.top,rect.right,rect.bottom,out);
 const float cx=(rect.left+rect.right)*.5f,cy=(rect.top+rect.bottom)*.5f;
 const float scale=hypotf(m[0],m[1]);
 if(!isfinite(scale)||scale<.01f)return false;
 out={m[0]*cx+m[4]*cy+m[12],m[1]*cx+m[5]*cy+m[13],
      (rect.right-rect.left)*scale,(rect.bottom-rect.top)*hypotf(m[4],m[5]),scale};
 return true;
}
static bool folder_capture_frame(const Rect4& rect,float (&frame)[4]){
 if(!read_interactions()||!interaction.source_id||!interaction.source_active||
    interaction.density<=0||interaction.density>10)return false;
 const double* a=interaction.anchor;
 for(unsigned i=0;i<4;i++)if(!isfinite(a[i]))return false;
 const float w=rect.right-rect.left,h=rect.bottom-rect.top;
 const double right=a[2]-a[0]-rect.right,bottom=a[3]-a[1]-rect.bottom;
 // The native shortcut source includes folder caption space below a
 // horizontally centered glass rect.
 if(w<=0||h<=0||rect.left<-.5||rect.top<-.5||right<-.5||bottom<-.5||
    fabs(rect.left-right)>1||bottom<rect.top-.5)return false;
 const float density=interaction.density;
 frame[0]=(a[0]+rect.left+w/2)*density;frame[1]=(a[1]+rect.top+h/2)*density;
 frame[2]=w*density;frame[3]=h*density;
 return true;
}
struct Radius2 {float x,y;};
struct Radius4 {float tl,tr,br,bl;};
struct ClipRecord {
 void* canvas;float x,y,w,h,local_w,local_h,scale;Radius4 radii;
 home_shape::Radii raw_radii;bool super;Rect4 local_rect;bool tilted;
 uint64_t large_folder_source=0;
 bool circular=false;
 uint64_t layer=0;
};
static uintptr_t clip_layer_id_offset;
static void* round_clip_original;
static void* super_clip_original;
static thread_local uint64_t drawing_clip_layer;
template<void** Original> static void apply_layer_clip(void* layer,void* mutator){
 const uint64_t outer=drawing_clip_layer;
 drawing_clip_layer=active_material_mode()?at<uint64_t>(layer,clip_layer_id_offset):0;
 reinterpret_cast<void(*)(void*,void*)>(*Original)(layer,mutator);
 drawing_clip_layer=outer;
}
static thread_local ClipRecord clips[32]{};static thread_local unsigned clip_tick;
static thread_local ClipRecord folder_preview_clip;
struct SquareFolderContour {home_shape::Radii radii{}; bool ready=false;};
static thread_local SquareFolderContour square_folder_contour;
struct DesktopContour {home_shape::Radii radii; unsigned curve; bool continuous;};
static DesktopContour desktop_contour(const ClipRecord& clip,unsigned settings,bool squareWidget){
 if(clip.circular)return {clip.raw_radii,0,false};
 DesktopContour shape{
  squareWidget&&square_folder_contour.ready?square_folder_contour.radii:clip.raw_radii,
  settings>>8,false
 };
 const unsigned percent=settings&255u;
 const float limit=fminf(clip.local_w,clip.local_h)*.5f;
 if(percent!=100||squareWidget){
  for(auto* corner:{&shape.radii.tl,&shape.radii.tr,&shape.radii.bl,&shape.radii.br}){
   corner->x=fminf(corner->x*(percent*.01f),limit);
   corner->y=fminf(corner->y*(percent*.01f),limit);
  }
 }
 shape.continuous=shape.curve&&(shape.radii.tl.x>0||shape.radii.tr.x>0||
  shape.radii.bl.x>0||shape.radii.br.x>0);
 return shape;
}
static unsigned dock_settings(){
 return unsigned(__atomic_load_n(&dock_radius_percent,__ATOMIC_ACQUIRE)|
                (__atomic_load_n(&dock_curve_percent,__ATOMIC_ACQUIRE)<<8));
}
// The glass image filter is independent of ClipGeometry. Its positive
// radius is in display pixels; DrawHyperMaterial applies the animation
// transform / device scale itself, so never multiply by animated scale.
static float native_edge(const Material& v,const ClipRecord* clip){
 if(!native_radius_capable||!clip||clip->circular||(!v.dock&&!v.folder&&v.owner!=-16))return -1;
 const unsigned settings=v.dock?dock_settings():(v.large_folder||v.owner==-16)?
    __atomic_load_n(&folder_shape,__ATOMIC_ACQUIRE):default_folder_shape;
 const auto shape=desktop_contour(*clip,settings,v.square_widget);
 const auto& r=shape.radii;
 if(r.tl.x!=r.tl.y||memcmp(&r.tl,&r.tr,sizeof(r.tl))||memcmp(&r.tl,&r.bl,sizeof(r.tl))||
    memcmp(&r.tl,&r.br,sizeof(r.tl))||(!r.tl.x&&(settings&255)))return -1;
 const float density=dock_density?dock_density():0;
 return home_surface::glass_radius(r.tl.x,density>0?density:clip->scale,shape.curve,clip->local_w,clip->local_h);
}
static uint64_t (*curve_generation)();static int (*curve_matches)(const home_menu_curve::Clip*);static uint64_t (*shortcut_scene_active)();static bool curve_ready;
struct MenuCurveTrace {uint64_t checks,converted,cached,rejected,inactive;struct Row{uint64_t generation;float left,top,width,height,scale,before,after;unsigned operation;}rows[128];};static MenuCurveTrace menu_curve_trace;
struct ContinuousGeometry {uintptr_t vtable;home_shape::Rect rect;home_shape::Radii radii;};
static_assert(sizeof(ContinuousGeometry)==kMenuContinuousGeometrySize&&offsetof(ContinuousGeometry,rect)==kMenuContinuousRectOffset&&offsetof(ContinuousGeometry,radii)==kMenuContinuousRadiiOffset);
struct RoundedGeometry {uintptr_t vtable;home_shape::Rect rect;Radius2 radius;};
static_assert(sizeof(RoundedGeometry)==32&&offsetof(RoundedGeometry,radius)==24);
static thread_local ContinuousGeometry curve_geometries[32];static thread_local unsigned curve_geometry_tick;
static thread_local RoundedGeometry rounded_geometries[32];static thread_local unsigned rounded_geometry_tick;
struct NativePathApi {
 uintptr_t vtable=0;
 void (*polygon)(void*,const home_shape::Point*,size_t,bool)=nullptr;
 void (*release)(void*)=nullptr;
 void (*init)(void*,const void*)=nullptr;
 void (*destroy)(void*)=nullptr;
};
static NativePathApi native_path;
struct NativePathGeometry {
 uintptr_t vtable=0;
 unsigned char geometry_state[40]{};
 alignas(8) unsigned char path[24]{};
};
static_assert(offsetof(NativePathGeometry,path)==48&&sizeof(NativePathGeometry)==72);
struct NativePathCache {
 struct Entry {
  Rect4 rect{};
  home_shape::Radii radii{};
  unsigned strength=0;
  NativePathGeometry geometry;
 } entries[16];
 unsigned cursor=0;
 ~NativePathCache(){
  for(auto& entry:entries)if(entry.geometry.vtable)native_path.destroy(&entry.geometry);
 }
};

// Maintain the 33-value preview contract for older managers. New managers
// use the same continuous field locally, even while the Dock is resized.
extern "C" __attribute__((visibility("default"))) bool mi_home_dock_quadrant(float* data){
 const float w=data[0]-2*data[7],h=data[6];
 if(!(w>0&&h>0))return false;
 const float r=fminf(data[5]*.01f*__atomic_load_n(&dock_radius_percent,__ATOMIC_ACQUIRE),fminf(w,h)*.5f);
 if(!(r>0)){for(unsigned j=0;j<=32;++j)data[8+j]=1;return true;}
 const home_glasmio::Corner corner(w*.5f,h*.5f,r,r,100);
 for(unsigned j=0;j<=32;++j){
  const auto p=corner.point(j,32);
  data[8+j]=hypotf(1-p.x,1-p.y);
 }
 return true;
}

static void* native_contour_path(const Rect4& rect,const DesktopContour& shape){
 if(!native_path.vtable||rect.right<=rect.left||rect.bottom<=rect.top)return nullptr;
 static thread_local NativePathCache cache;
 for(auto& entry:cache.entries){
  if(entry.geometry.vtable&&entry.strength==shape.curve&&
     !memcmp(&entry.rect,&rect,sizeof(rect))&&!memcmp(&entry.radii,&shape.radii,sizeof(shape.radii)))
   return &entry.geometry;
 }
 constexpr unsigned segments=home_glasmio::segments;
 home_shape::Point points[4*(segments+1)];
 const home_shape::Point corners[]={{rect.left,rect.top},{rect.right,rect.top},
                                    {rect.right,rect.bottom},{rect.left,rect.bottom}};
 const home_shape::Point radii[]={shape.radii.tl,shape.radii.tr,shape.radii.br,shape.radii.bl};
 const home_shape::Point inward[]={{1,1},{-1,1},{-1,-1},{1,-1}};
 const float halfW=(rect.right-rect.left)*.5f,halfH=(rect.bottom-rect.top)*.5f;
 // A single quadrant serves all equal corners. Geometry is retained across
 // frames and reused by the corresponding long-press / widget captures.
 home_shape::Point solved[segments+1]{},last{};
 unsigned count=0;
 for(unsigned i=0;i<4;i++){
  const auto r=radii[i];
  if(r.x<=0||r.y<=0){points[count++]=corners[i];continue;}
  if(last.x!=r.x||last.y!=r.y){
   const home_glasmio::Corner field(halfW,halfH,r.x,r.y,shape.curve);
   for(unsigned j=0;j<=segments;j++)solved[j]=field.point(j,segments);
   last=r;
  }
  for(unsigned j=0;j<=segments;j++){
   const auto p=solved[i%2?segments-j:j];
   points[count++]={corners[i].x+inward[i].x*r.x*p.x,corners[i].y+inward[i].y*r.y*p.y};
  }
 }
 struct {void* data;uint64_t flags;} sk_path{};
 native_path.polygon(&sk_path,points,count,true);
 if(!sk_path.data)return nullptr;
 auto& entry=cache.entries[cache.cursor++%16];
 if(entry.geometry.vtable)native_path.destroy(&entry.geometry);
 entry.geometry={};
 native_path.init(entry.geometry.path,&sk_path);
 native_path.release(sk_path.data);
 entry.geometry.vtable=native_path.vtable;
 entry.rect=rect;entry.radii=shape.radii;entry.strength=shape.curve;
 return &entry.geometry;
}
struct DockClipTrace{uint64_t checked,owned,ambiguous;float percent,radius;};static DockClipTrace dock_clip_trace;
static uint64_t clip_extent(const Rect4& rect){
 const float size[]={rect.right-rect.left,rect.bottom-rect.top};
 uint32_t parts[2];memcpy(parts,size,sizeof(size));
 uint64_t hash=14695981039346656037ull;
 for(auto word:parts)hash=(hash^word)*1099511628211ull;
 return hash?hash:1;
}
static uint64_t clip_key(const Rect4& rect,const home_shape::Radii& radii){
 uint32_t parts[8];memcpy(parts,&radii,sizeof(parts));
 uint64_t hash=clip_extent(rect);
 for(auto word:parts)hash=(hash^word)*1099511628211ull;
 return hash?hash:1;
}
static bool aligned_rect(const Rect4& a,const Rect4& b){
 return fabsf(a.left-b.left)<=.05f&&fabsf(a.top-b.top)<=.05f&&
        fabsf(a.right-b.right)<=.05f&&fabsf(a.bottom-b.bottom)<=.05f;
}
static bool owned_menu_clip(const home_menu_curve::Clip&clip){
 if(!curve_ready||!shortcut_scene_active||!shortcut_scene_active()){++menu_curve_trace.inactive;return false;}
 uint64_t generation=curve_generation();if(!generation)return false;++menu_curve_trace.checks;
 struct Entry {uint64_t generation;home_menu_curve::Clip clip;bool result;};static thread_local Entry entries[16]{};static thread_local unsigned tick;
 for(const auto&e:entries)if(e.generation==generation&&!memcmp(&e.clip,&clip,sizeof(clip))){++menu_curve_trace.cached;return e.result;}
 bool match=curve_matches(&clip)==1;entries[tick++&15]={generation,clip,match};if(!match)++menu_curve_trace.rejected;return match;
}

static ContinuousGeometry* rounded_superellipse(const Rect4&rect,const home_shape::Radii&raw){
 auto&replacement=curve_geometries[curve_geometry_tick++&31];replacement={engine+kMenuContinuousVtable,{rect.left,rect.top,rect.right,rect.bottom},raw};
 return &replacement;
}
static void* continuous_geometry(const Rect4&rect,const home_shape::Radii&raw,const home_menu_curve::Clip&clip,unsigned operation){
 auto* replacement=rounded_superellipse(rect,raw);
 auto&r=menu_curve_trace.rows[menu_curve_trace.converted++&127];r={curve_generation(),float(clip.left),float(clip.top),float(clip.width),float(clip.height),float(clip.scale),raw.tl.x,replacement->radii.tl.x,operation};return replacement;
}
static void* desktop_clip(void* original,const ClipRecord&clip,const DesktopContour&shape,bool nativeMaterial){
 const auto& rect=clip.local_rect;
 const auto& r=shape.radii;
 const bool uniform=!memcmp(&r.tl,&r.tr,sizeof(r.tl))&&!memcmp(&r.tl,&r.bl,sizeof(r.tl))&&
                    !memcmp(&r.tl,&r.br,sizeof(r.tl));
 if(shape.continuous||!uniform){
  if(void* path=native_contour_path(rect,shape))return path;
  // An engine without the validated path ABI can still let the shader own
  // liquid coverage. Preserve native nonuniform geometry on unsupported ROMs.
  if(!uniform&&nativeMaterial)return original;
 }
 auto& replacement=rounded_geometries[rounded_geometry_tick++&31];
 const bool shaderClip=shape.continuous&&!nativeMaterial;
 replacement={engine+kVtRoundRect,{rect.left,rect.top,rect.right,rect.bottom},
               {shaderClip?0.f:r.tl.x,shaderClip?0.f:r.tl.y}};
 return &replacement;
}
static void report_widget_contour(const ClipRecord& clip,const DesktopContour& shape){
 auto& row=widget_native_contours[clip.layer%8];
 const uint64_t bounds=uint64_t(uint16_t(lroundf(clip.x)))|
  uint64_t(uint16_t(lroundf(clip.y)))<<16|uint64_t(uint16_t(lroundf(clip.w)))<<32|
  uint64_t(uint16_t(lroundf(clip.h)))<<48;
 const uint64_t style=uint64_t(lroundf(shape.radii.tl.x*100))|(uint64_t(shape.curve)<<32);
 if(__atomic_load_n(&row.bounds,__ATOMIC_RELAXED)==bounds&&
    __atomic_load_n(&row.style,__ATOMIC_RELAXED)==style)return;
 __atomic_store_n(&row.style,style,__ATOMIC_RELAXED);
 __atomic_store_n(&row.bounds,bounds,__ATOMIC_RELEASE);
 const bool first=__atomic_add_fetch(&widget_native_clips,1,__ATOMIC_RELAXED)==1;
 if(first&&report_desktop_glass)report_desktop_glass();
}
extern "C" __attribute__((visibility("hidden"))) void* mi_home_prepare_clip(void* canvas,void* geometry,unsigned operation){
 const auto mode=active_material_mode();
 if(!mode||!geometry)return geometry;
 const bool liquid=mode==1;
 uintptr_t vt=at<uintptr_t>(geometry,0);bool super=vt==engine+kVtRoundSuperellipse;
 const bool circular=widget_ellipse_vtable&&vt==engine+widget_ellipse_vtable;
 const bool rectangle=widget_rect_vtable&&vt==engine+widget_rect_vtable;
 if(!rectangle&&!circular&&!super&&vt!=engine+kVtRoundRect&&vt!=engine+kVtFillRoundRect)return geometry;
 Rect4 rect=reinterpret_cast<Rect4(*)(void*)>(engine+kEngineGeoRect)(geometry);
 if(rectangle&&widget_by_extent.find(clip_extent(rect),[](unsigned index,uint64_t key){
   return cache[index].widget_extent==key&&cache[index].owner==-16;
  })==128)return geometry;
 float m[16];if(!matrix(canvas,m))return geometry;
 const bool cutout=operation==0;
 if(circular&&(fabsf((rect.right-rect.left)-(rect.bottom-rect.top))>.05f||rect.right<=rect.left))return geometry;
 const bool tilted=home_folder_filter_space::needs_projection(m);
 const float scale=hypotf(m[0],m[1]);
 bool uniform=!tilted&&fabsf(m[5]-scale)<=.001f;
 if(!uniform&&!tilted)++folder_nonuniform_clips;
 // The native dispatcher uses a path-backed FillRoundRect for ordinary
 // menu corners; its capsule optimization alone uses RoundRectGeometry.
 // Read the actual PathSource, not the unrelated base-class optional fields.
 home_shape::Radii fill_radii{};bool fill_source=false;
 if(vt==engine+kVtFillRoundRect){
  auto*source=static_cast<unsigned char*>(geometry)+kMenuContinuousFillSourceOffset;
  if(at<uintptr_t>(source,0)==engine+kMenuContinuousPathVtable){
   Rect4 bounds=reinterpret_cast<Rect4(*)(void*)>(engine+kEngineGeoRect)(source);home_shape::Radii original{};
   memcpy(&original,source+kMenuContinuousRadiiOffset,sizeof(original));bool symmetric=true;
   const float*values=reinterpret_cast<const float*>(&original);
   for(unsigned i=0;i<8;++i)if(!isfinite(values[i])||values[i]<0||fabsf(values[i]-values[i&1])>.0001f)symmetric=false;
   rect=bounds;fill_radii=original;fill_source=true;
   if(uniform&&symmetric&&curve_ready&&shortcut_scene_active()){
    home_menu_curve::Clip clip{m[0]*bounds.left+m[12],m[5]*bounds.top+m[13],(bounds.right-bounds.left)*scale,(bounds.bottom-bounds.top)*scale,scale,original.tl.x,original.tl.y};
    if(owned_menu_clip(clip)){geometry=continuous_geometry(bounds,original,clip,operation);super=true;}
   }
  }
 }
 Radius4 radii{};home_shape::Radii raw{};
 if(super){radii=reinterpret_cast<Radius4(*)(void*)>(engine+kEngineGeoRadii4)(geometry);memcpy(&raw,static_cast<unsigned char*>(geometry)+kNativeRadiiOffset,sizeof(raw));}
 else if(fill_source){raw=fill_radii;radii={raw.tl.x,raw.tr.x,raw.br.x,raw.bl.x};}
 else if(!rectangle){
  const float radius=(rect.right-rect.left)*.5f;
  const auto r=circular?Radius2{radius,radius}:reinterpret_cast<Radius2(*)(void*)>(engine+kEngineGeoRadii)(geometry);
  radii={r.x,r.x,r.x,r.x};raw={{r.x,r.y},{r.x,r.y},{r.x,r.y},{r.x,r.y}};
 }
 for(float f:reinterpret_cast<const float(&)[8]>(raw))if(!isfinite(f)||f<0)return geometry;

 if(uniform&&!super&&vt==engine+kVtRoundRect){
  home_menu_curve::Clip clip{m[0]*rect.left+m[12],m[5]*rect.top+m[13],(rect.right-rect.left)*scale,(rect.bottom-rect.top)*scale,scale,raw.tl.x,raw.tl.y};
  if(owned_menu_clip(clip)){
   // Exact native stack layout verified from DlDispatcherBase's producer.
   // Native ClipGeometry consumes it synchronously, just as its own caller does.
   geometry=continuous_geometry(rect,raw,clip,operation);super=true;
  }
 }
 home_folder_filter_space::ProjectedFrame frame{};
 if(!surface_frame(rect,m,tilted,frame))return geometry;
 ClipRecord extra{};
 auto& c=rectangle?extra:clips[clip_tick++%32];
 const float s=frame.scale;
 c={canvas,frame.x,frame.y,frame.width,frame.height,rect.right-rect.left,rect.bottom-rect.top,
    s,{radii.tl*s,radii.tr*s,radii.br*s,radii.bl*s},raw,super,rect,tilted};
 c.circular=circular;
 c.layer=drawing_clip_layer;
 if(circular)return geometry;
 // Dock has no extracted shortcut preview. Folder and widget captures may
 // contain an opaque backdrop, so their native clip must retain the corners.
 unsigned percent=__atomic_load_n(&dock_radius_percent,__ATOMIC_ACQUIRE);
 unsigned curve=__atomic_load_n(&dock_curve_percent,__ATOMIC_ACQUIRE);
 const unsigned folderSettings=__atomic_load_n(&folder_shape,__ATOMIC_ACQUIRE);
 const bool widgetContourEnabled=!liquid||__atomic_load_n(&widget_glass_enabled,__ATOMIC_RELAXED);
 const unsigned nativeWidgetRole=!cutout&&!rectangle&&c.layer&&widget_clip_role?widget_clip_role(c.layer):0;
 // Default radii also need Glasmio coverage, including superellipse replays.
 if(!failed&&source_status&&cache_size){
  constexpr unsigned dock=1,largeFolder=2,folder=4,squareWidget=8,widget=16,other=32;
  float folderFrame[4]{};bool folderRead=false,folderCapture=false;
  unsigned interactionPath=0;
  uint64_t folderSource=0,folderSourceUse=0;
  const Material* widgetContour=nullptr;
  bool ambiguousWidgetContour=false;
  const bool shortcut=cutout&&shortcut_scene_active&&shortcut_scene_active();
  ++dock_clip_trace.checked;
  auto candidate=[&](unsigned i,uint64_t key,bool extentOnly){
   const auto&v=cache[i];
   if((extentOnly?v.widget_extent:v.clip_key)!=key||
      fabsf(v.clip_rect[2]-v.clip_rect[0]-c.local_w)>.001f||
      fabsf(v.clip_rect[3]-v.clip_rect[1]-c.local_h)>.001f)return 0u;
   const bool sameLocal=!memcmp(v.clip_rect,&rect,sizeof(rect));
   const bool isWidget=v.owner==-16;
   if(extentOnly&&!isWidget)return 0u;
   const bool captureWidget=isWidget&&widget_snapshot_depth;
   const float*b=v.scene_frame;
   const bool sameCenter=fabsf(b[0]-c.x)<=2&&fabsf(b[1]-c.y)<=2;
   const bool sameExtent=fabsf(b[2]-c.w)<=2&&fabsf(b[3]-c.h)<=2;
   const bool sameReplay=sameLocal&&v.canvas==canvas&&sameCenter&&(sameExtent||isWidget||v.folder);
   const bool sameRadius=!memcmp(&v.clip_raw,&raw,sizeof(raw));
   // During a page swipe the retained Flutter clip moves in device space.
   // Match its inherited layer identity and native local contour. A shortcut
   // preview still uses its changed extent to identify the captured source.
   const bool movingFolder=v.folder&&!v.interaction&&!v.folder_preview&&c.layer&&v.clip_layer==c.layer&&
    sameLocal&&sameRadius&&(sameExtent||!(shortcut_scene_active&&shortcut_scene_active()));
   const bool ownedCutout=extentOnly&&shortcut&&sameCenter&&sameExtent;
   // The widget's background host may clip the same frame with its own
   // radius. Only inherit a different contour for that exact canvas frame.
   if(!sameRadius&&!(extentOnly&&(ownedCutout||(sameLocal&&((sameReplay&&sameExtent)||captureWidget)))))return 0u;
   if(v.dock&&sameLocal&&
      ((v.canvas==canvas&&(uniform||sameReplay))||(c.layer&&v.clip_layer==c.layer)))return dock;
   if(!sameReplay&&!movingFolder&&!ownedCutout&&!(captureWidget&&sameLocal)){
    if(!v.folder||v.interaction||v.folder_preview)return 0u;
    // The folder source can be captured before the menu backdrop exists.
    // Confirm the native folder's desktop frame, or its explicitly recorded
    // source anchor for a capture whose viewport origin has moved.
    if(!(sameCenter&&sameExtent)){
     if(!folderRead){folderRead=true;folderCapture=folder_capture_frame(rect,folderFrame);}
     if(!folderCapture||!equal_bounds(b,folderFrame))return 0u;
    }
    interactionPath|=4;
   }else if(captureWidget){
    interactionPath|=2;
   }else if(!sameExtent){
    interactionPath|=1;
   }
   if(v.large_folder&&!v.interaction&&!v.folder_preview&&!movingFolder&&(!sameReplay||!sameExtent)&&v.used>=folderSourceUse){
    // The press avatar can replay the same clip on the page canvas with a
    // different scale or on its own canvas with the captured source anchor.
    folderSource=v.layer;folderSourceUse=v.used;
   }
   if(v.dock)return dock;
   if(v.folder)return v.large_folder?largeFolder:folder;
   if(isWidget){
    if(widgetContour&&(widgetContour->circular_clip!=v.circular_clip||
       memcmp(&widgetContour->clip_raw,&v.clip_raw,sizeof(v.clip_raw))))ambiguousWidgetContour=true;
    if(!sameRadius)interactionPath|=8;
    if(rectangle)interactionPath|=16;
    if(ownedCutout)interactionPath|=32;
    widgetContour=&v;
    return v.square_widget?squareWidget:widget;
   }
   return other;
  };
  unsigned roles=rectangle?0:material_by_clip.roles(clip_key(rect,raw),
   [&](unsigned i,uint64_t key){return candidate(i,key,false);});
  if(!roles&&widgetContourEnabled)
   roles=widget_by_extent.roles(clip_extent(rect),[&](unsigned i,uint64_t key){return candidate(i,key,true);});
  const bool ownedDock=roles==dock;
  const bool ownedFolder=roles==folder||roles==largeFolder;
  const bool ownedWidget=widgetContourEnabled&&widgetContour&&!ambiguousWidgetContour&&(roles==widget||roles==squareWidget);
  const uint64_t source=ownedDock||ownedFolder||ownedWidget?source_status():0;
  if((source&3)==3&&((source>>8)&0xffffff)){
   if(interactionPath&&(__atomic_load_n(&interaction_contours,__ATOMIC_RELAXED)&interactionPath)!=interactionPath){
    __atomic_fetch_or(&interaction_contours,interactionPath,__ATOMIC_RELAXED);
    if(report_desktop_glass)report_desktop_glass();
   }
   if(ownedDock){
    ++dock_clip_trace.owned;dock_clip_trace.percent=percent;
    dock_clip_trace.radius=fminf(raw.tl.x*(percent*.01f),fminf(c.local_w,c.local_h)*.5f);
    return desktop_clip(geometry,c,desktop_contour(c,percent|(curve<<8),false),!liquid);
   }
   const unsigned settings=roles==largeFolder||ownedWidget?folderSettings:default_folder_shape;
   if(roles==largeFolder&&folderSource){
    // Multiple Flutter layer copies may have the same proven native frame
    // and radii. Their shape agrees. Use the latest source for this replay.
    c.large_folder_source=folderSource;
    folder_preview_clip=c;
    record_folder_preview(1);
   }
   const auto nativeClip=c;
   if(ownedWidget){
    c.raw_radii=widgetContour->clip_raw;
    c.circular=widgetContour->circular_clip;
    if(rectangle&&!cutout)clips[clip_tick++%32]=c;
   }
   const auto shape=desktop_contour(c,settings,roles==squareWidget);
   if(ownedWidget&&nativeWidgetRole)report_widget_contour(nativeClip,shape);
   return desktop_clip(geometry,nativeClip,shape,!liquid||(ownedWidget&&nativeWidgetRole));
  }
  if(roles&(roles-1))++dock_clip_trace.ambiguous;
 }
 // A composited Flutter clip can belong to a widget with no backdrop at all.
 // Its verified native layer identity supplies ownership independently of glass.
 if(nativeWidgetRole){
  const home_shape::Point corners[]={raw.tl,raw.tr,raw.br,raw.bl};
  bool rounded=false,circle=fabsf(c.local_w-c.local_h)<.01f;
  const float half_short=fminf(c.local_w,c.local_h)*.5f;
  for(const auto& corner:corners){
   rounded|=corner.x>0&&corner.y>0;
   circle&=corner.x>=half_short-.01f&&corner.y>=half_short-.01f;
  }
  if(rounded&&!circle){
   const auto shape=desktop_contour(c,folderSettings,nativeWidgetRole==2);
   report_widget_contour(c,shape);
   return desktop_clip(geometry,c,shape,true);
  }
 }
 return geometry;
}
static const ClipRecord* clip_for(void* canvas,float x,float y,float w,float h,bool tilted=false,
                                 const Rect4* intrinsic=nullptr){
 const ClipRecord* approximate=nullptr;
 for(unsigned i=0;i<32&&i<clip_tick;i++){
  const auto& c=clips[(clip_tick-i-1)%32];
  if(c.canvas!=canvas||c.tilted!=tilted||!(fabsf(c.w-w)<2&&fabsf(c.h-h)<2&&
     fabsf(c.x-x)<2&&fabsf(c.y-y)<2))continue;
  if(!intrinsic||!memcmp(intrinsic,&c.local_rect,sizeof(*intrinsic)))return &c;
  if(!approximate)approximate=&c;
 }
 return approximate;
}
// These three coverages are actual native SaveLayer inputs/clip limits, not
// guessed screen boxes. A stale clip record can never identify a fullscreen blur.
struct NativeOptionalRect {Rect4 rect;unsigned char has;unsigned char padding[3];};
static_assert(sizeof(NativeOptionalRect)==20&&offsetof(NativeOptionalRect,has)==16);
static void(*report_menu_draw)(const char*);
static unsigned menu_blend_offset;
static uint64_t menu_draw_time(){
 timespec now{};clock_gettime(CLOCK_MONOTONIC,&now);
 return uint64_t(now.tv_sec)*1000000000ull+now.tv_nsec;
}
static unsigned resolve_menu_blend_offset(const uint32_t*save_layer){
 // SaveLayer saves its Paint reference in X21. Locate the blend-range
 // test and the switch bitmask consumer in that same verified function.
 bool paint=false;for(unsigned i=0;i<32;i++)paint|=save_layer[i]==0xaa0103f5;
 if(!paint)return 0;
 unsigned offset=0;
 for(unsigned i=32;i+13<0x1800/4;i++){
  const auto word=save_layer[i];
  if((word&0xffc003ff)!=0x394002ac||save_layer[i+4]!=0xf100399f||
     save_layer[i+12]!=0x5285bc68||save_layer[i+13]!=0x1acc2516)continue;
  if(offset)return 0;
  offset=(word>>10)&4095;
 }
 return offset;
}
static void capture_menu_draw(Material&v,void*canvas,const void*layer_bounds,const void*paint,unsigned filter){
 auto& row=v.menu_draw;
 if(!report_menu_draw||!kEngineGetLocalCoverage||row.armed||row.sent>=2||(row.sent&&menu_draw_time()<row.after_ns))return;
 NativeOptionalRect limits[3]{};
 if(layer_bounds)memcpy(&limits[0],layer_bounds,sizeof(limits[0]));
 auto coverage=reinterpret_cast<void(*)(void*,void*,bool)>(engine+kEngineGetLocalCoverage);
 coverage(&limits[1],canvas,false);coverage(&limits[2],canvas,true);
 row.mask=0;memset(row.bounds,0,sizeof(row.bounds));
 for(unsigned i=0;i<3;i++)if(limits[i].has==1){
  row.mask|=1u<<i;memcpy(row.bounds+i*4,&limits[i].rect,16);
 }
 row.blend=menu_blend_offset&&paint?static_cast<const uint8_t*>(paint)[menu_blend_offset]:-1;
 row.source_at_capture=__atomic_load_n(&source_generation,__ATOMIC_RELAXED);
 row.filter=filter;row.armed=true;
}
static void publish_menu_draw(Material&v,long width,long height,const float*transform){
 auto&row=v.menu_draw;if(!row.armed)return;
 row.armed=false;++row.sent;row.after_ns=menu_draw_time()+200000000ull;
 const auto*b=row.bounds;const auto*f=v.scene_frame;
 char text[560];snprintf(text,sizeof(text),
  "menu_draw=%llu/%u filter=%u blend=%d bounds_mask=%u hint=%.1f,%.1f,%.1f,%.1f clip=%.1f,%.1f,%.1f,%.1f material_clip=%.1f,%.1f,%.1f,%.1f frame=%.1f,%.1f,%.1f,%.1f snapshot=%ldx%ld map=%.3f,%.3f,%.1f,%.1f wall_gen=%llu/%llu scene=%u",
  (unsigned long long)v.layer,row.sent,row.filter,row.blend,row.mask,b[0],b[1],b[2],b[3],b[4],b[5],b[6],b[7],
  b[8],b[9],b[10],b[11],f[0],f[1],f[2],f[3],width,height,transform[0],transform[5],transform[12],transform[13],
  static_cast<unsigned long long>(row.source_at_capture),
  static_cast<unsigned long long>(__atomic_load_n(&source_generation,__ATOMIC_RELAXED)),unsigned(v.full_scene));
 report_menu_draw(text);
}
// GetLocalCoverageLimit is already in physical render-pass coordinates in
// this engine. ClipGeometry also supplies its own material rectangle, consumed
// by DrawHyperMaterial even when regular clip coverage stays fullscreen.
static const ClipRecord* interaction_clip(void* canvas,const float m[16],const void* layer_bounds,bool classic,void* original,bool menu_scoped){
 if(classic){
  const double*r=&at<double>(original,kClassicClipRect);
  if(isfinite(r[0])&&isfinite(r[1])&&isfinite(r[2])&&isfinite(r[3])&&r[2]>r[0]&&r[3]>r[1]){
   float x=m[0]*(r[0]+r[2])/2+m[12],y=m[5]*(r[1]+r[3])/2+m[13];
   if(const auto*c=clip_for(canvas,x,y,(r[2]-r[0])*m[0],(r[3]-r[1])*m[5]))return c;
  }
 }
 NativeOptionalRect options[2]{};
 auto coverage=reinterpret_cast<void(*)(void*,void*,bool)>(engine+kEngineGetLocalCoverage);
 coverage(&options[0],canvas,false);coverage(&options[1],canvas,true);
 if(menu_scoped){
  // Native reveal clips the measured child with its current animated RRect.
  // Prefer that exact visible coverage over the child's terminal material
  // rectangle, so the lens edge grows with the native path from its first frame.
  const ClipRecord*visible=nullptr;
  for(const auto&o:options){const auto&r=o.rect;if(o.has!=1||!isfinite(r.left)||!isfinite(r.top)||!isfinite(r.right)||!isfinite(r.bottom)||r.right<=r.left||r.bottom<=r.top)continue;
   auto*c=clip_for(canvas,(r.left+r.right)/2,(r.top+r.bottom)/2,r.right-r.left,r.bottom-r.top);if(!c)continue;
   if(visible&&(fabsf(visible->x-c->x)>2||fabsf(visible->y-c->y)>2||fabsf(visible->w-c->w)>2||fabsf(visible->h-c->h)>2))return nullptr;visible=c;
  }
  if(visible)return visible;
 }
 if(at<unsigned char>(canvas,kNativeMaterialHasShape)==1){
  const auto&r=at<Rect4>(canvas,kNativeMaterialRect);
  if(isfinite(r.left)&&isfinite(r.top)&&isfinite(r.right)&&isfinite(r.bottom)&&r.right>r.left&&r.bottom>r.top){
   const auto*c=clip_for(canvas,(r.left+r.right)/2,(r.top+r.bottom)/2,r.right-r.left,r.bottom-r.top);
   bool owned_coverage=classic;
   // Native reveal animation intersects the same shape with an outer clip.
   // Fullscreen Compose filters cannot satisfy this containment relation.
   for(const auto&o:options)if(o.has==1&&o.rect.right>o.rect.left&&o.rect.bottom>o.rect.top&&
    o.rect.left>=r.left-2&&o.rect.top>=r.top-2&&o.rect.right<=r.right+2&&o.rect.bottom<=r.bottom+2)owned_coverage=true;
   if(c&&owned_coverage)return c;
  }
 }
 const ClipRecord* found=nullptr;
 for(const auto&optional:options){
  const auto&r=optional.rect;if(optional.has!=1||!isfinite(r.left)||!isfinite(r.top)||!isfinite(r.right)||!isfinite(r.bottom)||r.right<=r.left||r.bottom<=r.top)continue;
  const auto*c=clip_for(canvas,(r.left+r.right)/2,(r.top+r.bottom)/2,r.right-r.left,r.bottom-r.top);
  if(!c||c->radii.tl<=0)continue;
  if(found&&(fabsf(found->x-c->x)>2||fabsf(found->y-c->y)>2||fabsf(found->w-c->w)>2||fabsf(found->h-c->h)>2))return nullptr;found=c;
 }
 return found;
}
static bool folder_contains(const home_semantics::Owner& owner,float x,float y,float w,float h,float tolerance){
 const float* b=owner.bounds;
 float left=x-w/2-b[0],right=b[2]-x-w/2;
 float top=y-h/2-b[1],bottom=b[3]-y-h/2;
 // Native folder background is a symmetric inset of the semantic owner;
 // the remaining lower area belongs to its native caption. No size table.
 return left>=-tolerance&&right>=-tolerance&&top>=-tolerance&&bottom>=-tolerance&&
  fabsf(left-right)<tolerance*2&&bottom>=top-tolerance&&w>0&&h>0;
}
static unsigned known_folder_material(void*original,const ClipRecord& clip){
 bool matched=false;
 unsigned roles=0;
 for(unsigned i=0;i<cache_size;i++){
  const auto&v=cache[i];
  if(!v.folder||!v.canonical.object)continue;
  // Native equality excludes layout. A clip can inherit the native size
  // classification only from a typed, live folder with the same contour.
  const bool same_contour=!v.interaction&&!v.folder_preview&&v.typed_folder_role&&v.clip_key&&
   !(fabsf(v.clip_rect[2]-v.clip_rect[0]-clip.local_w)>.05f||
     fabsf(v.clip_rect[3]-v.clip_rect[1]-clip.local_h)>.05f||
     memcmp(&v.clip_raw,&clip.raw_radii,sizeof(v.clip_raw)));
  if(matched&&(!same_contour||(roles&v.typed_folder_role)==v.typed_folder_role))continue;
  if(!reinterpret_cast<bool(*)(void*,void*)>(engine+kNativeGlassEquals)(v.canonical.object,original))continue;
  matched=true;
  if(same_contour)roles|=v.typed_folder_role;
 }
 if(const unsigned role=home_surface_role::unique(roles))return role;
 return matched?1u:0u;
}
static bool source_frame(const ClipRecord& clip,const float*r,float (&frame)[4]){
 if(fabs(r[2]-clip.local_w)>.05||fabs(r[3]-clip.local_h)>.05)return false;
 return folder_capture_frame({r[0],r[1],r[0]+r[2],r[1]+r[3]},frame);
}
static bool resolve_widget_anchor(Material& material,void* original,const ClipRecord* clip,
    bool tilted,const home_widget_snapshot::Frame& frame,float (&mapping)[4]){
 if(!widget_snapshot_ready||material.owner!=-16)return false;
 const float width=at<float>(original,16),height=at<float>(original,20);
 material.widget_intrinsic[0]=width;material.widget_intrinsic[1]=height;
 bool mapped=false;
 pthread_mutex_lock(&widget_anchor_mutex);
 widget_anchors.viewport(semantic.viewport[0],semantic.viewport[1]);
 if(widget_snapshot_depth)mapped=widget_anchors.lookup(material.layer,frame,width,height,mapping);
 else if(!tilted){
  const auto& rect=material.clip_rect;
  const unsigned role=(material.square_widget?home_surface_role::kSquareWidget:0u)|
    (material.clock_widget?home_surface_role::kClockWidget:0u);
  const home_widget_snapshot::Contour contour{{rect[0],rect[1],rect[2],rect[3]},material.clip_raw,
   role?role:16u,material.circular_clip};
  widget_anchors.observe(material.layer,frame,width,height,clip?&contour:nullptr);
 }
 pthread_mutex_unlock(&widget_anchor_mutex);
 return mapped;
}
static bool apply_shape(Material& material,const ClipRecord& original){
 ClipRecord adjusted=original;
 float* u=material.uniforms;
 u[kHome_dockCurve]=0;
 const bool widget=material.owner==-16;
 const unsigned folderShape=(material.large_folder||widget)?
  __atomic_load_n(&folder_shape,__ATOMIC_ACQUIRE):default_folder_shape;
 material.folder_config=folderShape;
 if(widget||material.folder||material.dock){
  const auto settings=material.dock?
   dock_settings():folderShape;
  const auto shape=desktop_contour(original,settings,material.square_widget);
  adjusted.raw_radii=shape.radii;
  adjusted.super=shape.continuous;
  adjusted.radii={shape.radii.tl.x*original.scale,shape.radii.tr.x*original.scale,
                  shape.radii.br.x*original.scale,shape.radii.bl.x*original.scale};
  if(!original.circular){
   // Desktop roles need only four aspect ratios, not Impeller's octants.
   u[kHome_dockCurve]=1+shape.curve*.01f;
   const home_shape::Point radii[]={shape.radii.tl,shape.radii.tr,shape.radii.br,shape.radii.bl};
   for(unsigned j=0;j<4;++j)
    u[kHome_nativeClipParameters+j]=radii[j].x>0?radii[j].y/radii[j].x:0.f;
   material.shape_ready=false;
  }
 }
 const ClipRecord&c=adjusted;
 for(unsigned i=0;i<4;i++)u[kHome_cornerRadii+i]=reinterpret_cast<const float*>(&c.radii)[i];
 u[kHome_nativeClipInfo]=c.super?1:0;u[kHome_nativeClipInfo+2]=c.scale;
 if(!c.super||u[kHome_dockCurve]>0)return true;
 if(!material.shape_ready||material.local_width!=c.local_w||material.local_height!=c.local_h||memcmp(&material.radii,&c.raw_radii,sizeof(c.raw_radii))){
  home_shape::Rect rect{0,0,c.local_w,c.local_h};home_shape::Parameters params{};
  reinterpret_cast<void(*)(void*,const void*,const void*)>(engine+kEngineMakeSuperellipse)(&params,&rect,&c.raw_radii);
  const float* raw=reinterpret_cast<const float*>(&params);
  for(unsigned i=0;i<104;i++)if(!isfinite(raw[i]))return false;
  home_shape::pack(u+kHome_nativeClipParameters,params);u[kHome_nativeClipInfo+1]=params.same?1:0;
  material.local_width=c.local_w;material.local_height=c.local_h;material.radii=c.raw_radii;material.shape_ready=true;
 }
 return true;
}
static void refresh_widget_shape(Material& material){
 if(material.circular_clip||!material.clip_key||
    material.folder_config==__atomic_load_n(&folder_shape,__ATOMIC_ACQUIRE)||
    !(material.world_scale>0.f))return;
 ClipRecord clip{};
 memcpy(&clip.local_rect,material.clip_rect,sizeof(clip.local_rect));
 clip.local_w=clip.local_rect.right-clip.local_rect.left;
 clip.local_h=clip.local_rect.bottom-clip.local_rect.top;
 clip.scale=material.world_scale;
 clip.raw_radii=material.clip_raw;
 auto* uniforms=material.uniforms;
 const float output_scale=uniforms[kHome_nativeClipInfo+2];
 if(!apply_shape(material,clip))return;
 for(unsigned i=0;i<4;i++){
  material.world_radius[i]=uniforms[kHome_cornerRadii+i];
  uniforms[kHome_cornerRadii+i]=material.world_radius[i]*output_scale/material.world_scale;
 }
 uniforms[kHome_nativeClipInfo+2]=output_scale;
}
extern "C" __attribute__((visibility("hidden"))) void* mi_home_choose_filter(void* canvas,void* original,const uint64_t* call_context,const void* layer_bounds,const void* paint){
 const auto mode=active_material_mode();
 if(!mode||failed||!original)return original;
 const bool liquid=mode==1;
 const bool widgetContourEnabled=!liquid||__atomic_load_n(&widget_glass_enabled,__ATOMIC_RELAXED);
 const uintptr_t vt=at<uintptr_t>(original,0);
 const bool glass=vt==engine+kVtGlassFilter;
 const bool menu_reveal=liquid&&menu_reveal_ready&&owned_menu_bits&&owned_menu_valid;
 const bool classic_type=menu_reveal&&vt==engine+kVtClassicBlurRect;
 const bool composed=menu_reveal&&vt==engine+kVtComposeFilter;
 // Ordinary filters, including the native app-window blur, never have a
 // LiquidTab material role. Leave them before touching the role registry.
 if(!glass&&!classic_type&&!composed)return original;
 uint64_t source=source_status();if((source&3)!=3||!((source>>8)&0xffffff))return original;
 volatile SurfaceRow*trace=nullptr;
 if(glass&&(surface_trace.count++&63)==0){if(!runtime_trace.choose_tid)runtime_trace.choose_tid=gettid();auto index=(surface_trace.count>>6)&127;trace=&surface_trace.rows[index];trace->layer=call_context[2];trace->stage=1;trace->owner=0;trace->role=0;trace->flags=0;}
 unsigned scoped_role=!glass&&filter_role?filter_role(original):0;
 bool classic=classic_type&&scoped_role==4; // Menu reveal only; other Classic passes stay native.
 if(classic)++reveal_stats.matched;
 if(!glass&&!classic&&!composed)return original;
 if(!copy_bindings(&semantic,&semantic_revision))return original;if(trace)trace->stage=2;
 float m[16];if(!matrix(canvas,m))return original;
 float scale=hypotf(m[0],m[1]);
 const bool projected=glass&&home_folder_filter_space::needs_projection(m);
 if(!projected&&(!isfinite(scale)||scale<.01f))return original;
 if(trace)trace->stage=3;
 bool interaction_ready=!glass&&read_interactions();
 const ClipRecord* clip=nullptr;float x,y,width,height;
 bool tilted_widget=projected;
 bool folderPreview=false;
 if(glass){
  const float* r=&at<float>(original,8);for(int i=0;i<4;i++)if(!isfinite(r[i]))return original;
  if(r[2]<=0||r[3]<=0)return original;
  const Rect4 intrinsic{r[0],r[1],r[0]+r[2],r[1]+r[3]};
  home_folder_filter_space::ProjectedFrame frame{};
  if(!surface_frame(intrinsic,m,projected,frame))return original;
  x=frame.x;y=frame.y;width=frame.width;height=frame.height;scale=frame.scale;
  clip=clip_for(canvas,x,y,width,height,tilted_widget,&intrinsic);
  const auto& preview=folder_preview_clip;
  if(!projected&&preview.canvas==canvas&&preview.large_folder_source){
   record_folder_preview(2);
   if(aligned_rect(intrinsic,preview.local_rect)&&fabsf(preview.x-x)<2&&fabsf(preview.y-y)<2&&
      fabsf(preview.w-width)<2&&fabsf(preview.h-height)<2){
    clip=&preview;
    record_folder_preview(4);
   }
  }
  folderPreview=!projected&&clip&&clip->large_folder_source&&aligned_rect(intrinsic,clip->local_rect);
  if(folderPreview){
   // The native folder clip was matched to a live source before replay.
   // Press-light filter copies can compare equal to another surface's filter.
   const unsigned exact=exact_filter_roles?exact_filter_roles(original):0;
   folderPreview=exact_filter_roles&&home_surface_role::folder_preview_allowed(exact);
   record_folder_preview(folderPreview?8:32);
  }
 }else{
  clip=interaction_clip(canvas,m,layer_bounds,classic,original,scoped_role==4);if(!clip){if(classic)++reveal_stats.no_clip;static thread_local uint64_t seen[16]{};static thread_local unsigned n;uint64_t id=call_context[2];bool known=false;for(unsigned i=0;i<n;i++)known|=seen[i]==id;
   if(classic&&!known&&n<16){seen[n++]=id;const double*r=&at<double>(original,kClassicClipRect);__android_log_print(ANDROID_LOG_INFO,"LiquidTabHomeKyant","unmatched classic layer=%llu rect=%.2f,%.2f,%.2f,%.2f",(unsigned long long)id,r[0],r[1],r[2],r[3]);}return original;}
  x=clip->x;y=clip->y;width=clip->w;height=clip->h;
 }
 if(trace){trace->stage=4;trace->x=x;trace->y=y;trace->w=width;trace->h=height;}
 uint64_t layer_id=call_context[3]==1?call_context[2]:0;
 // The overlay can omit its backdrop ID. A verified match already carries
 // the source folder's identity. Keep preview uniforms apart from its live
 // desktop material while both can be replayed in one frame.
 if(folderPreview)layer_id=clip->large_folder_source;
 const unsigned scene_folder=layer_id&&glass&&!folderPreview&&folder_scene_role?folder_scene_role(layer_id):0;
 auto& layerIndex=folderPreview?material_by_preview:material_by_layer;
 // A search SaveLayer can lose its backdrop ID when replayed. Only a
 // unique, exact native search owner may use this separate cache slot.
 const bool anonymousSearch=!layer_id&&glass&&liquid&&clip&&!clip->circular&&
    !widget_snapshot_depth&&exact_filter_roles&&exact_filter_roles(original)==2u;
 const unsigned resident=layer_id?layerIndex.find(layer_id,[](unsigned i,uint64_t id){return cache[i].layer==id; }):(anonymousSearch?unkeyed_search_slot:unkeyed_dock_slot);
 Material* material=resident<cache_size?&cache[resident]:nullptr;
 // A SaveLayer can be anonymous. Never borrow another filter's identity
 // or put a fake ID into the shared folder/widget layer map.
 bool verifiedDock=false;
 if(glass&&!anonymousSearch&&!folderPreview&&!scene_folder&&!widget_snapshot_depth&&semantic.has_hotseat&&
    (!layer_id||!material||!material->dock)){
  const float vw=semantic.viewport[0],vh=semantic.viewport[1];
  const bool inRow=!projected&&width>height&&y>vh*.5f&&fabsf(x-vw*.5f)<scale;
  if(!layer_id||inRow){
   const auto exact=exact_filter_roles?exact_filter_roles(original):0u;
   const bool measured=!exact&&inRow&&clip&&!clip->circular&&matches_dock_backdrop&&
     matches_dock_backdrop(semantic.hotseat.id,vw,vh,x,y,width,height,scale);
   verifiedDock=home_dock::confirms_backdrop(exact,measured);
   if(verifiedDock&&!( __atomic_load_n(&surface_policy,__ATOMIC_RELAXED)&1)){surface_event(2);return nullptr;}
   if(verifiedDock&&measured)surface_event(2048);
  }
 }
 if(anonymousSearch){
  if(material&&(!material->search||material->live))return original;
 }else if(!layer_id){
  if(!verifiedDock)return original;
  if(material&&material->owner!=semantic.hotseat.id)material=nullptr;
  surface_event(4096);
 }
 if(verifiedDock&&clip&&!clip->circular&&material&&!material->dock){
  // Replace a provisional value-equal binding. Never mutate a live filter
  // already submitted for another surface in the current pass.
  if(material->live||material->menu||material->interaction||material->typed_folder_role)return original;
  material->dock=true;material->owner=semantic.hotseat.id;
  material->search=material->folder=material->large_folder=false;
  material->square_widget=material->clock_widget=material->circular_clip=false;
  material->widget_filter=material->widget_replacement_source=nullptr;
  material->folder_filter=nullptr;
  surface_event(8192);
 }
 const unsigned widget_epoch=widget_filter_epoch?widget_filter_epoch():0;
 const unsigned folder_epoch=folder_filter_epoch?folder_filter_epoch():0;
 ClipRecord retainedClip;
 auto useContour=[&](const home_shape::Radii& raw,bool circular,const Rect4& local){
  retainedClip={canvas,x,y,width,height,local.right-local.left,local.bottom-local.top,scale,
    {raw.tl.x*scale,raw.tr.x*scale,raw.br.x*scale,raw.bl.x*scale},
    raw,false,local,tilted_widget,0,circular};
  clip=&retainedClip;
 };
 auto useWidgetContour=[&](const Material& source,const Rect4& local){
  useContour(source.clip_raw,source.circular_clip,local);
 };
 const bool animated_dock_transform=glass&&(projected||fabsf(m[5]-scale)>.001f);
 if(!clip&&material&&((projected&&material->folder)||material->dock)&&!material->interaction&&
    !material->folder_preview&&material->clip_key){
  const float* bounds=&at<float>(original,8);
  const Rect4 local{bounds[0],bounds[1],bounds[0]+bounds[2],bounds[1]+bounds[3]};
  Rect4 recorded{};memcpy(&recorded,material->clip_rect,sizeof(recorded));
  // A clipped page can replay the same retained backdrop without publishing
  // its rounded clip again. Reuse only that layer's identical local contour.
  if(aligned_rect(local,recorded)&&
     (material->folder_filter==original||(material->canonical.object&&
       reinterpret_cast<bool(*)(void*,void*)>(engine+kNativeGlassEquals)(material->canonical.object,original)))){
   useContour(material->clip_raw,false,recorded);
   retainedClip.layer=material->clip_layer;
  }
 }
 if(scene_folder&&clip&&!clip->circular&&material&&!material->folder){
  // At startup a value-equal filter can provisionally bind this layer to a
  // widget. The live backdrop owner now proves its role. Reuse the shader
  // allocation and replace the cached policy before applying shape or tint.
  material->owner=-6;
  material->dock=material->search=material->menu=false;
  material->interaction=material->offscreen=false;
  material->folder=true;
  material->large_folder=scene_folder==home_surface_role::kLargeFolder;
  material->typed_folder_role=scene_folder;
  material->folder_filter=original;
  material->folder_epoch=folder_epoch;
  material->folder_geometry_revision=++folder_geometry_revision;
  material->square_widget=material->clock_widget=material->circular_clip=false;
  material->widget_filter=material->widget_replacement_source=nullptr;
  if(glass_request_frame)glass_request_frame();
 }
 unsigned capturedWidgetRole=0;
 if(glass&&!scene_folder&&widget_snapshot_depth&&widgetContourEnabled){
  const float* bounds=&at<float>(original,8);
  const home_shape::Rect local{bounds[0],bounds[1],bounds[0]+bounds[2],bounds[1]+bounds[3]};
  home_widget_snapshot::Contour contour{};
  pthread_mutex_lock(&widget_anchor_mutex);
  const bool matched=widget_anchors.lookup_contour(layer_id,local,contour);
  pthread_mutex_unlock(&widget_anchor_mutex);
  // An image can raster on a different worker. That worker has its own
  // material bank, so use the source's layer identity and intrinsic bounds.
  if(matched&&(!material||material->owner==-16)){
   capturedWidgetRole=contour.role;
   useContour(contour.radii,contour.circular,{local.left,local.top,local.right,local.bottom});
  }
 }
 if(material&&glass&&!scene_folder&&material->folder&&!material->folder_preview&&!material->interaction&&
    material->widget_epoch!=widget_epoch){
  material->widget_epoch=widget_epoch;
  const auto role=filter_role?filter_role(original):0;
  if(home_surface_role::widget(role)){
   if(material->typed_folder_role)++folder_geometry_revision;
   material->typed_folder_role=0;
   material->owner=-16;material->folder=false;material->large_folder=false;material->widget_filter=original;
   material->square_widget=(role&home_surface_role::kSquareWidget)!=0;
   material->clock_widget=(role&home_surface_role::kClockWidget)!=0;
  }
 }
 if(material&&material->owner==-16){
  material->widget_replacement_source=nullptr;
  if(!glass||!widgetContourEnabled)return original;
  if(material->widget_filter!=original||material->widget_epoch!=widget_epoch){
   const int role=capturedWidgetRole?capturedWidgetRole:filter_role?filter_role(original):0;
   // The display list can replace its native clone while keeping its layer.
   // Use the retained canonical filter to confirm a role-cache miss.
   if(!home_surface_role::widget(role)&&(role||!material->canonical.object||
      !reinterpret_cast<bool(*)(void*,void*)>(engine+kNativeGlassEquals)(material->canonical.object,original)))return original;
   material->widget_filter=original;
   material->widget_epoch=widget_epoch;
   if(home_surface_role::widget(role)){
    material->square_widget=(role&home_surface_role::kSquareWidget)!=0;
    material->clock_widget=(role&home_surface_role::kClockWidget)!=0;
   }
  }
  // A cached or pressed widget can replay its filter on a canvas with a
  // different outer clip. The same retained layer and local glass rectangle
  // still identify its contour. Keep the configured shape in the replay.
  if(material->clip_key&&!capturedWidgetRole){
   const float* bounds=&at<float>(original,8);
   const Rect4 local{bounds[0],bounds[1],bounds[0]+bounds[2],bounds[1]+bounds[3]};
   Rect4 stored{};memcpy(&stored,material->clip_rect,sizeof(stored));
   if(aligned_rect(local,stored)&&(!clip||(aligned_rect(clip->local_rect,stored)&&
      (clip->circular!=material->circular_clip||memcmp(&clip->raw_radii,&material->clip_raw,sizeof(clip->raw_radii)))))){
    useWidgetContour(*material,local);
   }
  }
 }
 if(!material){
  int owner_id=-1;bool dock=false,search=false,menu=false,transient=false;
  unsigned role=scoped_role;
  if(folderPreview)role=home_surface_role::kLargeFolder;
  else if(capturedWidgetRole)role=capturedWidgetRole;
  else if(scene_folder)role=scene_folder;
  else if(anonymousSearch)role=2;
  else if(verifiedDock)role=8;
  else if(glass&&filter_role)role=filter_role(original);
  unsigned typed_folder_role=0;
  if(glass&&!folderPreview){
   if(role==home_surface_role::kLargeFolder)typed_folder_role=role;
   else if(role==1&&exact_filter_roles&&exact_filter_roles(original)==1)typed_folder_role=role;
  }
  const bool widget_role=home_surface_role::widget(role);
  if(glass&&widget_role){
   first_glass_event(widget_glass_matches);
   if(!clip&&(widget_snapshot_depth||(shortcut_scene_active&&shortcut_scene_active()))){
    const float* bounds=&at<float>(original,8);
    const Rect4 local{bounds[0],bounds[1],bounds[0]+bounds[2],bounds[1]+bounds[3]};
    const Material* source=nullptr;
    bool ambiguous=false;
    widget_by_extent.roles(clip_extent(local),[&](unsigned i,uint64_t key){
     const auto& candidate=cache[i];
     if(candidate.widget_extent!=key||candidate.owner!=-16||!candidate.canonical.object)return 0u;
     Rect4 stored{};memcpy(&stored,candidate.clip_rect,sizeof(stored));
     if(!aligned_rect(local,stored)||
        !reinterpret_cast<bool(*)(void*,void*)>(engine+kNativeGlassEquals)(candidate.canonical.object,original))return 0u;
     if(source&&(source->circular_clip!=candidate.circular_clip||
        memcmp(&source->clip_raw,&candidate.clip_raw,sizeof(source->clip_raw))))ambiguous=true;
     source=&candidate;
     return 0u;
    });
    if(source&&!ambiguous){
     useWidgetContour(*source,local);
     if(!(__atomic_fetch_or(&interaction_contours,64u,__ATOMIC_RELAXED)&64u)&&report_desktop_glass)
      report_desktop_glass();
    }
   }
   if(!clip)first_glass_event(widget_no_clip);
  }
  if(glass&&role==8&&semantic.has_hotseat&&!clip&&!(__atomic_load_n(&surface_policy,__ATOMIC_RELAXED)&1)){
   surface_event(2);return nullptr;
  }
  if(!clip&&role==8)surface_event(16384);
  if(!clip||(clip->circular&&!widget_role))return original;
  if(widget_role&&!widgetContourEnabled)return original;
  if(glass&&widget_role)owner_id=-16;
  if(glass&&role==8&&semantic.has_hotseat){dock=true;owner_id=semantic.hotseat.id;}
  if(owner_id==-1&&role!=2&&glass&&!projected&&!folderPreview&&!scene_folder&&semantic.has_hotseat){
   const float* b=semantic.hotseat.bounds;float bw=b[2]-b[0],bh=b[3]-b[1];
   dock=width>bw*.85f&&width<bw*1.05f&&fabsf(height-bh)<16*scale&&fabsf(x-(b[0]+b[2])/2)<12*scale&&fabsf(y-(b[1]+b[3])/2)<12*scale;
   if(dock)owner_id=semantic.hotseat.id;
  }
  if(trace)trace->role=role;
  if(!liquid&&(role==2||role==4)&&owner_id==-1)return original;
  if(owner_id==-1&&role==2){owner_id=-2;search=true;}
  if(owner_id==-1&&role==4){
   if(!owned_menu_bits||!owned_menu_valid)return original;
   owner_id=-4;menu=true;transient=true;
  }
  bool offscreen=false;
  float sourceFrame[4]{};
  if(owner_id==-1&&glass&&!projected&&source_frame(*clip,&at<float>(original,8),sourceFrame)){
   owner_id=-5;transient=true;offscreen=true;interaction_ready=true;
   if(!role){
    const auto key=clip_key(clip->local_rect,clip->raw_radii);
    const auto candidates=material_by_clip.roles(key,[&](unsigned i,uint64_t id){
     const auto& previous=cache[i];
     if(previous.clip_key!=id||!previous.folder||previous.interaction||
        memcmp(previous.clip_rect,&clip->local_rect,sizeof(clip->local_rect))||
        memcmp(&previous.clip_raw,&clip->raw_radii,sizeof(clip->raw_radii))||
        !equal_bounds(previous.scene_frame,sourceFrame))return 0u;
     return previous.large_folder?home_surface_role::kLargeFolder:1u;
    });
    role=home_surface_role::unique(candidates);
   }
  }
  if(owner_id==-1&&glass){
   if(!role||(role==1&&!typed_folder_role)){
    const auto match=known_folder_material(original,*clip);
    if(match)role=match;
   }
   if(home_surface_role::folder(role))owner_id=-6;
  }

  if(owner_id==-1&&composed&&interaction_ready&&find_blur(original)){
   unsigned matches=0;
   for(unsigned i=0;i<interaction.graph.menu_count;i++){const auto&b=interaction.graph.menus[i].bounds;
    if(fabsf((b[0]+b[2])/2-x)<3*scale&&fabsf((b[1]+b[3])/2-y)<3*scale&&fabsf((b[2]-b[0])-width)<6*scale&&fabsf((b[3]-b[1])-height)<6*scale)++matches;
   }
   if(matches==1){owner_id=-4;transient=menu=true;}
  }
  if(owner_id==-1&&!glass&&interaction_ready&&interaction.source_id){
   // Verified native FolderInfo source lifecycle + actual rounded native clip
   // coverage + backdrop filter kind. Ordinary fullscreen scrims fail this contract.
   if(classic){owner_id=-3;transient=true;
    for(unsigned i=0;i<interaction.graph.menu_count;i++){const auto&b=interaction.graph.menus[i].bounds;
     if(fabsf((b[0]+b[2])/2-x)<2&&fabsf((b[1]+b[3])/2-y)<2&&fabsf(b[2]-b[0]-width)<2&&fabsf(b[3]-b[1]-height)<2)menu=true;}
   }
   else if(composed&&interaction.source_active&&find_blur(original)){owner_id=-4;transient=menu=true;}
  }
  if(owner_id==-1&&!glass&&interaction_ready&&!composed){
   for(unsigned i=0;i<interaction.graph.folder_count;i++)if(folder_contains(interaction.graph.folders[i],x,y,width,height,2*scale)){
    if(owner_id!=-1)return original;owner_id=interaction.graph.folders[i].id;transient=true;
   }
  }
  if(owner_id==-1)return original;
  if(projected&&!widget_role&&!dock&&!search&&(!home_surface_role::folder(role)||folderPreview||transient||menu))
   return original;
  bool fresh=cache_size<128;unsigned slot=cache_size;
  if(!fresh){slot=128;uint64_t oldest=~uint64_t(0);for(unsigned i=0;i<128;i++)if(!cache[i].live&&cache[i].used<oldest){oldest=cache[i].used;slot=i;}
   if(slot==128){++cache_rejections;return original;}
  }
  Material next{};
  next.layer=layer_id;next.owner=owner_id;next.dock=dock;next.search=search;next.interaction=transient||!glass;next.menu=menu;
  next.folder_preview=folderPreview;
  next.folder=!dock&&!search&&!menu&&owner_id!=-16;next.offscreen=offscreen;
  next.large_folder=next.folder&&role==home_surface_role::kLargeFolder;
  if(next.folder){
   next.folder_filter=original;next.folder_epoch=folder_epoch;
   next.typed_folder_role=!next.interaction&&!next.folder_preview?typed_folder_role:0;
  }
  next.full_scene=home_folder_source::full_scene(dock,search,next.interaction,widget_filter_space_ready)||owner_id==-16;
  next.widget_epoch=widget_epoch;
  if(owner_id==-16)next.widget_filter=original;
  next.square_widget=(role&home_surface_role::kSquareWidget)!=0;
  next.clock_widget=(role&home_surface_role::kClockWidget)!=0;
  if(liquid&&(!dock||(__atomic_load_n(&surface_policy,__ATOMIC_RELAXED)&1))&&!make_material(next,original)){
   release_material(next);++cache_rejections;
   return original;
  }
  next.original=original;
  retain_native_identity(next,original);
  material=&cache[slot];
  auto& oldIndex=material->folder_preview?material_by_preview:material_by_layer;
  oldIndex.replace(slot,material->layer,0);
  if(unkeyed_dock_slot==slot)unkeyed_dock_slot=~0u;
  if(unkeyed_search_slot==slot)unkeyed_search_slot=~0u;
  if(next.layer)layerIndex.replace(slot,0,next.layer);
  else if(next.search)unkeyed_search_slot=slot;
  else unkeyed_dock_slot=slot;
  material_by_uniforms.replace(slot,material->uniforms,next.uniforms);
  owned_filters.replace(2*slot,material->filter,next.filter);
  owned_filters.replace(2*slot+1,material->composed_filter,next.composed_filter);
  material_by_clip.replace(slot,material->clip_key,0);
  widget_by_extent.replace(slot,material->widget_extent,0);
  if(fresh)++cache_size;else {
   if(material->typed_folder_role)++folder_geometry_revision;
   release_material(*material);++cache_recycles;
  }
  *material=next;
  if(next.typed_folder_role)++folder_geometry_revision;
  material->folder_geometry_revision=folder_geometry_revision;
  // ClipGeometry precedes the first role binding. Only request a second
  // frame for a new slot, never in the recycling/scrolling loop.
  if(fresh&&!next.interaction&&glass_request_frame&&(next.folder||next.dock||next.owner==-16))
   glass_request_frame();
 }else __atomic_add_fetch(&moving_hits,1,__ATOMIC_RELAXED);
 if(glass&&material->folder&&!material->folder_preview&&(scene_folder||filter_role)&&
    (material->folder_filter!=original||material->folder_epoch!=folder_epoch||
     material->folder_geometry_revision!=folder_geometry_revision||
     (scene_folder&&scene_folder!=material->typed_folder_role))){
  auto role=scene_folder?scene_folder:filter_role(original);
  if(clip&&!material->interaction){
   const auto typed=scene_folder||role==home_surface_role::kLargeFolder?role:
     role==1&&exact_filter_roles&&exact_filter_roles(original)==1?1u:0u;
   if(typed&&material->typed_folder_role!=typed){
    material->typed_folder_role=typed;
    ++folder_geometry_revision;
   }
   if(!role||(role==1&&!typed)){
    const auto match=known_folder_material(original,*clip);
    if(match)role=match;
   }
  }
  if(home_surface_role::folder(role)){
   const bool large=role==home_surface_role::kLargeFolder;
   if(large&&!material->large_folder&&glass_request_frame)glass_request_frame();
   material->large_folder=large;
  }
  material->folder_filter=original;
  material->folder_epoch=folder_epoch;
  material->folder_geometry_revision=folder_geometry_revision;
 }
 if(material->dock&&!animated_dock_transform){
  if(!observe_dock_paint){auto dock=dlopen(home_runtime_path("libliquidtab_home_dock_layout_v16.so"),RTLD_NOW|RTLD_NOLOAD);if(dock)observe_dock_paint=reinterpret_cast<decltype(observe_dock_paint)>(dlsym(dock,"mi_home_observe_dock_paint"));}
  if(observe_dock_paint){
   observe_dock_paint(x,y,width,height,scale,clip?clip->raw_radii.tl.x:-1);
   if(clip)surface_event(32);
  }
 }
 const auto surfacePolicy=__atomic_load_n(&surface_policy,__ATOMIC_ACQUIRE);
 // SaveLayer accepts a null backdrop. Preserve the layer, its foreground
 // icons and hit testing, including projected Dock replays during app exit.
 if(glass&&material->dock&&!(surfacePolicy&1)){surface_event(2);return nullptr;}
 if(glass&&material->offscreen){
  if(read_interactions()&&!interaction.source_active){
   int rebound=-1;
   for(unsigned i=0;i<semantic.count;i++)if(folder_contains(semantic.folders[i],x,y,width,height,2*scale)){
    if(rebound!=-1){rebound=-2;break;}rebound=semantic.folders[i].id;
   }
   material->owner=rebound>=0?rebound:-6;material->offscreen=false;material->interaction=false;
  }
 }
 const bool projected_folder=projected&&glass&&clip&&material->folder&&!material->interaction&&!material->folder_preview;
 const bool projected_dock=animated_dock_transform&&material->dock&&clip;
 // Search uses the wallpaper texture in desktop coordinates even at
 // non-unit density. Keep the native clip and transformed surface_frame
 // through launcher transitions without switching to a scene snapshot.
 const bool searchLens=glass&&liquid&&material->search;
 if(projected&&!projected_folder&&!projected_dock&&!searchLens&&material->owner!=-16)return original;
 if((projected_folder||projected_dock)&&liquid&&!widget_filter_space_ready)return original;
 if(material->owner==-16&&(tilted_widget||!home_widget_filter_space::axis(m))){
  home_widget_filter_space::Plane plane;
  if(!widget_filter_space_ready||(!projected&&!home_widget_filter_space::plane(m,plane)))return original;
  tilted_widget=true;
 }
 if(material->owner!=-16&&!material->folder&&!projected_dock&&!searchLens&&fabsf(m[5]-scale)>.001f)return original;
 material->full_scene=projected_dock||home_folder_source::full_scene(material->dock,material->search,material->interaction,widget_filter_space_ready)||material->owner==-16;
 if(trace){trace->stage=5;trace->owner=material->owner;trace->flags=(material->dock?1:0)|(material->search?2:0)|(material->menu?4:0)|(material->full_scene?8:0);}
 if(liquid&&(material->owner==-16||material->folder||material->dock)){memcpy(material->input_matrix,m,64);if(glass)memcpy(material->filter_local,static_cast<unsigned char*>(original)+8,16);else if(clip){material->filter_local[0]=clip->local_rect.left;material->filter_local[1]=clip->local_rect.top;material->filter_local[2]=clip->local_w;material->filter_local[3]=clip->local_h;}}
 material->scene_frame[0]=x;material->scene_frame[1]=y;material->scene_frame[2]=width;material->scene_frame[3]=height;material->scene_scale=scale;
 material->canvas=canvas;
 if(liquid&&!material->live){
  live_materials[live_material_count++]=material;
  material->live=true;
 }
 material->used=++cache_clock;
 if(clip){
  const auto key=clip_key(clip->local_rect,clip->raw_radii);
  const auto index=unsigned(material-cache);
  const auto extent=material->owner==-16?clip_extent(clip->local_rect):0;
  material_by_clip.replace(index,material->clip_key,key);
  widget_by_extent.replace(index,material->widget_extent,extent);
  material->clip_key=key;
  material->clip_layer=clip->layer;
  material->widget_extent=extent;
  memcpy(material->clip_rect,&clip->local_rect,16);material->clip_raw=clip->raw_radii;
  material->circular_clip=material->owner==-16&&clip->circular;
  if(material->large_folder&&!material->interaction&&!clip->tilted&&fabsf(clip->local_w-clip->local_h)<1.f)
   square_folder_contour={clip->raw_radii,true};
 }
 const home_widget_snapshot::Frame widget_frame{x,y,width,height};
 float widget_mapping[4]{};
 const bool widget_mapped=(liquid||(!widget_snapshot_depth&&clip))&&
  resolve_widget_anchor(*material,original,clip,tilted_widget,widget_frame,widget_mapping);
 if(!liquid)return glass?native_surface(*material,original,surfacePolicy,native_edge(*material,clip)):original;
 if(!material->uniforms){
  // The Java bootstrap can switch materials in the same process. Reuse
  // its contour record and allocate optics only when first needed.
  Material optical{};
  optical.menu=material->menu;
  if(!make_material(optical,original)){release_material(optical);return original;}
  const auto slot=unsigned(material-cache);
  material_by_uniforms.replace(slot,nullptr,optical.uniforms);
  owned_filters.replace(2*slot,nullptr,optical.filter);
  owned_filters.replace(2*slot+1,nullptr,optical.composed_filter);
  material->filter=optical.filter; material->uniforms=optical.uniforms;
  material->composed_filter=optical.composed_filter;
  material->runtime_owner=optical.runtime_owner; material->composed_owner=optical.composed_owner;
 }
 if(clip&&!apply_shape(*material,*clip))return original;
 if(!material->shape_ready&&material->uniforms[kHome_dockCurve]==0&&material->uniforms[kHome_cornerRadii]==0&&
    !material->dock&&!material->large_folder)return original;
 if(trace)trace->stage=6;
 void* state=nullptr;
 if(wallpaper_feed_ready){
  void* context=at<void*>(canvas,0);
  void* owner=context?at<void*>(context,0):nullptr;
  void* bridge=owner?at<void*>(owner,8):nullptr;
  state=bridge?at<void*>(bridge,16):nullptr;
 }
 if(state&&at<void*>(state,0x28)&&at<void*>(state,0x60)){
  // Import a pending backdrop for refraction without retaining its hardware buffer.
  reinterpret_cast<void(*)(void*)>(engine+kEngineConsumeBackdrop)(state);
 }
 const Pair texture=state?at<Pair>(state,0):Pair{};
 const bool scene_only=!texture.object||!texture.control;
 if(scene_only){
  // Native Glass SaveLayer provides its own scene input. Restrict this
  // fallback to desktop surfaces with verified geometry and role.
  if(!glass||material->offscreen||material->folder_preview||
      (!material->dock&&!material->search&&!material->folder&&material->owner!=-16))return original;
  material->full_scene=true;
 }else{
  if(!raster_source.backdrop.object)
   __android_log_print(ANDROID_LOG_INFO,"LiquidTabHomeKyant","native PassBlur GPU texture available: state=%p texture=%p",state,texture.object);
  if(raster_source.backdrop.object!=texture.object||raster_source.backdrop.control!=texture.control){
   // The texture dimensions are immutable for this GPU allocation. Measure
   // the actual source on handoff, not the screen or a rescaled snapshot.
   struct TextureSize{long width,height;};
   auto getter=at<void*>(at<void*>(texture.object,0),0x28);
   const auto size=reinterpret_cast<TextureSize(*)(void*)>(getter)(texture.object);
   if(size.width<1||size.height<1||size.width>16384||size.height>16384)return original;
   raster_source.width=size.width;raster_source.height=size.height;
   const uint32_t extent=(uint32_t(size.width)<<16)|uint32_t(size.height);
   if(__atomic_load_n(&wallpaper_size,__ATOMIC_RELAXED)!=extent){
    __atomic_store_n(&wallpaper_size,extent,__ATOMIC_RELAXED);
    if(report_desktop_glass)report_desktop_glass();
   }
   home_engine_shared::replace(raster_source.backdrop,texture,release_owner());
  }
  const auto generation=at<uint64_t>(state,24);
  if(generation!=last_generation){last_generation=generation;__atomic_add_fetch(&source_updates,1,__ATOMIC_RELAXED);__atomic_store_n(&source_generation,generation,__ATOMIC_RELAXED);}
 }
 material->scene_only=scene_only;
 material->projected_folder=projected_folder;
 material->projected_dock=projected_dock;
 material->frame[0]=x;material->frame[1]=y;material->frame[2]=width;material->frame[3]=height;
 {unsigned tint=__atomic_load_n(&menu_tint_packed,__ATOMIC_ACQUIRE);
  if(material->folder||material->dock||material->menu||(surfacePolicy&home_surface::glasmio))tint=theme_tint(tint);
  const bool dark=(tint&128)!=0;
  material->uniforms[kHome_tintStrength]=material->menu?home_menu_tint::uniform(true,tint):material->search?.08f:0.f;
  material->uniforms[kHome_linearBackdrop]=0;
  material->uniforms[kHome_desktopGlassRole]=material->folder?2.f:material->dock?1.f:material->owner==-16?3.f:0.f;
  float* base=material->uniforms+kHome_baseColor;
  material->clock_snapshot=material->clock_widget&&widget_snapshot_depth;
  material->uniforms[kHome_glasmioDarkWeight]=dark?1.f:0.f;
  memset(base,0,4*sizeof(float));
  material->uniforms[kHome_edgeAppearance]=home_desktop_edge::uniform(
   __atomic_load_n(&edge_appearance,__ATOMIC_RELAXED),dark,material->clock_snapshot);
 }
// Dock must mask its entire optical output with the configured contour.
 // Mode 0 relies on the vendor clip and only changes refraction/rim.
 material->uniforms[kHome_folderAxisScale]=material->uniforms[kHome_folderAxisScale+1]=0;
 material->uniforms[kHome_sceneFlags]=(projected_folder||projected_dock)?6:material->full_scene?3:2;
 material->world_scale=clip?clip->scale:scale;
 material->uniforms[kHome_lensSize]=width; material->uniforms[kHome_lensSize+1]=height;
 material->uniforms[kHome_offset]=-(x-width/2); material->uniforms[kHome_offset+1]=-(y-height/2);
 material->uniforms[kHome_canvasSize]=semantic.viewport[0];material->uniforms[kHome_canvasSize+1]=semantic.viewport[1];
 material->widget_anchor[0]=material->widget_anchor[1]=1;material->widget_anchor[2]=material->widget_anchor[3]=0;
 // Only sampling changes during the native image-capture call. Shape, size,
 // native cached foreground and all Hero/animation ownership remain original.
 if(widget_snapshot_ready&&material->owner==-16&&widget_snapshot_depth){
  __atomic_add_fetch(&widget_capture_trace.draws,1,__ATOMIC_RELAXED);
  if(widget_mapped){
   memcpy(material->widget_anchor,widget_mapping,16);
   material->uniforms[kHome_sceneFlags]=4;
   memcpy(material->uniforms+kHome_sceneToDesktop,widget_mapping,16);
   auto index=__atomic_fetch_add(&widget_capture_trace.mapped,1,__ATOMIC_RELAXED);
   auto& row=widget_capture_trace.rows[index&31];row.layer=layer_id;
   memcpy(row.capture,&widget_frame,16);memcpy(row.map,widget_mapping,16);
  }else __atomic_add_fetch(&widget_capture_trace.missing,1,__ATOMIC_RELAXED);
 }

 float optical_scale=material->interaction&&clip?clip->scale:scale;
 material->uniforms[kHome_refractionHeight]=material->search?fminf(18*optical_scale,height*.22f):18*optical_scale;
 if(material->search)material->uniforms[kHome_refractionAmount]=-fminf(20*optical_scale,height*.25f);
 update_liquid_optics(*material);
 memcpy(material->world,material->frame,16);material->optical_scale=optical_scale;
 for(unsigned i=0;i<4;i++)material->world_radius[i]=material->uniforms[kHome_cornerRadii+i];
 if(glass)memcpy(static_cast<unsigned char*>(material->filter)+8,static_cast<unsigned char*>(original)+8,32);
 else{
  // Classic/compose filters do not carry the Glass ABI's mutable XYWH fields.
  // Supply the exact native clip rectangle in this SaveLayer's local space.
  float* bounds=&at<float>(material->filter,8);
  bounds[0]=(x-width/2-m[12])/m[0];bounds[1]=(y-height/2-m[13])/m[5];bounds[2]=width/m[0];bounds[3]=height/m[5];
 }

 if(trace)trace->stage=8;
 if(material->folder_preview)record_folder_preview(16);
 if(material->owner==-16){
  material->widget_replacement_source=original;
  __atomic_add_fetch(&widget_glass_paints,1,__ATOMIC_RELAXED);
  if(capturedWidgetRole)first_glass_event(widget_capture_contours);
 }
 if(classic)++reveal_stats.rendered;
 if(material->menu){auto&r=menu_paint_trace.rows[menu_paint_trace.count++&127];r.layer=layer_id;r.x=x;r.y=y;r.w=width;r.h=height;r.radius=material->uniforms[kHome_cornerRadii];r.scale=material->world_scale;r.classic=classic;r.full_scene=material->full_scene;}
 if(material->menu)capture_menu_draw(*material,canvas,layer_bounds,paint,classic?1:glass?2:3);
 __atomic_add_fetch(&paints,1,__ATOMIC_RELAXED);
 if(material->composed_filter){memcpy(static_cast<unsigned char*>(material->composed_filter)+8,static_cast<unsigned char*>(material->filter)+8,32);return material->composed_filter;}
 return material->filter;
}
extern "C" __attribute__((visibility("hidden"))) int mi_home_skip_native_material(void* filter,void*canvas){
 if(!use_liquid_material()||failed||!filter)return 0;
 const auto type=at<uintptr_t>(filter,0);
 if(type==engine+kVtRuntimeFilter||type==engine+kVtComposeFilter){
  const auto index=owned_filters.find(filter,[](unsigned index,const void* key){
   const auto& material=cache[index/2];
   return (index&1?material.composed_filter:material.filter)==key;
  });
  if(index<2*cache_size){++overlay_trace.owned;return 1;}
 }
 if(type==engine+kVtGlassFilter){
  ++overlay_trace.glass;
  for(unsigned i=0;i<live_material_count;i++){
   const auto& material=*live_materials[i];
   if(material.canvas!=canvas)continue;
   if(material.widget_replacement_source==filter){++overlay_trace.owned;return 1;}
   if(material.original==filter)++overlay_trace.same_live_original;
  }
 }else ++overlay_trace.other;
 return 0;
}
static Material* contents_material(void*self){
 void*v=at<void*>(self,0x2a8);if(!v)return nullptr;void*data=at<void*>(v,0);
 if(!data)return nullptr;
 if(last_contents_material&&last_contents_material->uniforms==data)return last_contents_material;
 const auto slot=material_by_uniforms.find(data,[](unsigned i,const void*key){return cache[i].uniforms==key;});
 if(slot<cache_size){
  last_contents_material=&cache[slot];
  return last_contents_material;
 }
 return nullptr;
}
#ifdef LIQUIDTAB_LSP_INPROCESS
#include "home_filter_layout.h"
static HomeFilterLayout filter_layout;
#else
#include "../inprocess/home_filter_layout.h"
// The standalone analysis build only handles its original, byte-checked image.
static constexpr HomeFilterLayout filter_layout{352,136,40};
#endif
extern "C" void mi_home_runtime_snapshot_hook();
extern "C" {__attribute__((visibility("hidden"))) void* mi_home_runtime_snapshot_original=nullptr;}
static void use_scene_projection(Material& material,float mode){
 material.uniforms[kHome_sceneFlags]=mode;
 if(material.scene_only){
  first_glass_event(scene_only_paints);
  if(material.search)record_search_input(true);
 }
}
static bool project_surface_snapshot(Material& folder,void* snapshot,const float* effect){
 home_folder_filter_space::ProjectedMapping mapping{};
 const float* transform=&at<float>(snapshot,16);
 const auto& frame=folder.scene_frame;
 const float crop[]={fmaxf(0,-(frame[0]-frame[2]*.5f)),fmaxf(0,-(frame[1]-frame[3]*.5f))};
 if(!home_folder_filter_space::resolve_projected(folder.filter_local,folder.input_matrix,effect,
                                                 transform,crop,mapping,
                                                 folder.owner==-16?folder.widget_anchor:nullptr))return false;
 auto texture=at<Pair>(snapshot,0).object;
 if(!texture)return false;
 struct Size {long w,h;};
 auto table=at<void*>(texture,0);
 auto size=reinterpret_cast<Size(*)(void*)>(at<void*>(table,0x28))(texture);
 auto y_scale=reinterpret_cast<float(*)(void*)>(at<void*>(table,0x38))(texture);
 if(size.w<1||size.h<1||(y_scale!=1&&y_scale!=-1))return false;
 float* u=folder.uniforms;
 use_scene_projection(folder,7);
 u[kHome_canvasSize]=size.w;u[kHome_canvasSize+1]=size.h;
 u[kHome_nativeClipInfo+2]=1;u[kHome_nativeClipInfo+3]=y_scale;
 u[kHome_lensSize]=folder.filter_local[2];u[kHome_lensSize+1]=folder.filter_local[3];
 memcpy(u+kHome_offset,mapping.local.origin,8);
 memcpy(u+kHome_sceneToDesktop+2,mapping.desktop.origin,8);
 memcpy(u+kHome_tiltedTextureToLocal,mapping.local.basis,16);
 memcpy(u+kHome_tiltedTextureToDesktop,mapping.desktop.basis,16);
 memcpy(u+kHome_projectionSlope,mapping.local.weight,8);
 memcpy(u+kHome_projectionSlope+2,mapping.desktop.weight,8);
 u[kHome_projectionIntercept]=mapping.local.weight[2];
 u[kHome_projectionIntercept+1]=mapping.desktop.weight[2];
 for(unsigned i=0;i<4;i++)u[kHome_cornerRadii+i]=folder.world_radius[i]/folder.world_scale;
 map_legacy_lens(u,mapping.scale);
 return true;
}
extern "C" __attribute__((visibility("hidden"))) void mi_home_runtime_snapshot(void*self,void*caller_sp,const void*entity){
 if(!use_liquid_material()||failed||at<void*>(self,0x298)!=owned_stage)return;++runtime_trace.snapshots;
 auto* snapshot=static_cast<unsigned char*>(caller_sp)+filter_layout.snapshot_stack;
 if(at<unsigned char>(snapshot,filter_layout.valid_offset)!=1)return;
 Material*v=contents_material(self);if(v)++runtime_trace.snapshot_selected;
 if(v&&v->scene_only){
  const auto& source=at<Pair>(snapshot,0);
  void* descriptors=at<void*>(self,0x2b8);
  const auto end=reinterpret_cast<uintptr_t>(at<void*>(self,0x2c0));
  if(!source.object||!source.control||!descriptors||end-reinterpret_cast<uintptr_t>(descriptors)!=filter_layout.sampler_bytes())return;
  // RenderFilter copies the sampler descriptors after GetSnapshot and
  // installs the native snapshot as sampler 0. Bind the same texture to
  // sampler 1 for descriptor completeness. Scene-only shaders never read it.
  home_engine_shared::replace(at<Pair>(descriptors,filter_layout.background_pair()),source,release_owner());
 }
 if(v&&v->projected_dock){
  project_surface_snapshot(*v,snapshot,&at<float>(self,kWidgetFilterEffect));
  return;
 }
 if(v&&v->owner==-16&&!v->full_scene){
  home_widget_runtime::Mapping mapping{};const float*sm=&at<float>(snapshot,16);
  if(home_widget_runtime::resolve(v->scene_frame,sm,v->widget_anchor,mapping)){
   float*u=v->uniforms;u[kHome_sceneFlags]=4;memcpy(u+kHome_sceneToDesktop,mapping.sample,16);
   memcpy(u+kHome_offset,mapping.offset,8);memcpy(u+kHome_lensSize,mapping.lens,8);
   u[kHome_nativeClipInfo+2]=v->scene_scale*mapping.scale;
   for(unsigned i=0;i<4;i++)u[kHome_cornerRadii+i]=v->world_radius[i]*v->scene_scale/v->world_scale*mapping.scale;
   map_legacy_lens(u,v->scene_scale*mapping.scale);
   // Independently compare the shader's inverse coverage / sample transform
   // against the retained canonical desktop crop at all corners and midpoints.
   // Primitive-only audit at native capture boundaries, never screenshot fitting.
   if(widget_snapshot_depth){home_widget_snapshot::Frame reference{};bool found;
    pthread_mutex_lock(&widget_anchor_mutex);found=widget_anchors.reference(v->layer,v->widget_intrinsic[0],v->widget_intrinsic[1],reference);pthread_mutex_unlock(&widget_anchor_mutex);
    if(found){auto&r=widget_alignment_audit.rows[widget_alignment_audit.checked++&31];r.layer=v->layer;memcpy(r.reference,&reference,16);memcpy(r.capture,v->scene_frame,16);memcpy(r.sample,mapping.sample,16);double error=0;
     for(unsigned yi=0;yi<3;yi++)for(unsigned xi=0;xi<3;xi++){
      float tx=-u[kHome_offset]+u[kHome_lensSize]*(xi*.5f),ty=-u[kHome_offset+1]+u[kHome_lensSize+1]*(yi*.5f);
      float ax=tx*u[kHome_sceneToDesktop]+u[kHome_sceneToDesktop+2],ay=ty*u[kHome_sceneToDesktop+1]+u[kHome_sceneToDesktop+3];
      double ex=double(reference.x)-double(reference.w)*.5+double(reference.w)*xi*.5,ey=double(reference.y)-double(reference.h)*.5+double(reference.h)*yi*.5;
      error=fmax(error,fmax(fabs(double(ax)-ex),fabs(double(ay)-ey)));
      if(xi==0&&yi==0){r.actual[0]=ax;r.actual[1]=ay;}if(xi==2&&yi==2){r.actual[2]=ax;r.actual[3]=ay;}
     }
     r.error=error;widget_alignment_audit.max_error=fmax(widget_alignment_audit.max_error,error);if(error>.001)++widget_alignment_audit.failed;
    }else ++widget_alignment_audit.missing;
   }

  }
  return;
 }
 if(v&&v->owner==-16&&v->full_scene&&widget_filter_space_ready){
  home_widget_filter_space::Mapping mapping{};
  const float*sm=&at<float>(snapshot,16);const float*effect=&at<float>(self,kWidgetFilterEffect);
  if(home_widget_filter_space::resolve_viewport(v->filter_local,v->input_matrix,effect,sm,v->widget_anchor,mapping)){
   Pair t=at<Pair>(snapshot,0);if(!t.object)return;struct Size{long w,h;};auto get=at<void*>(at<void*>(t.object,0),0x28);auto size=reinterpret_cast<Size(*)(void*)>(get)(t.object);
   if(size.w<1||size.h<1)return;
   float*u=v->uniforms;use_scene_projection(*v,3);u[kHome_canvasSize]=size.w;u[kHome_canvasSize+1]=size.h;
   auto get_y=at<void*>(at<void*>(t.object,0),0x38);u[kHome_nativeClipInfo+3]=reinterpret_cast<float(*)(void*)>(get_y)(t.object);
   memcpy(u+kHome_lensSize,mapping.lens,8);memcpy(u+kHome_offset,mapping.offset,8);memcpy(u+kHome_sceneToDesktop,mapping.desktop,16);
   if(fabsf(mapping.axes[0]-mapping.axes[1])>.0001f){
    memcpy(u+kHome_folderAxisScale,mapping.axes,8);
    first_glass_event(widget_press_maps);
   }else u[kHome_folderAxisScale]=u[kHome_folderAxisScale+1]=0;
   u[kHome_nativeClipInfo+2]=mapping.scale;
   for(unsigned i=0;i<4;i++)u[kHome_cornerRadii+i]=v->world_radius[i]/v->world_scale*mapping.scale;
   map_legacy_lens(u,mapping.scale);
  }else{
   home_widget_filter_space::TiltedMapping tilted{};
   if(!home_widget_filter_space::resolve_tilted(v->filter_local,v->input_matrix,effect,sm,v->widget_anchor,tilted)){
    if(!project_surface_snapshot(*v,snapshot,effect))v->uniforms[kHome_sceneFlags]=6;
    return;
   }
   Pair t=at<Pair>(snapshot,0);if(!t.object)return;
   struct Size{long w,h;};
   auto get_size=at<void*>(at<void*>(t.object,0),0x28);
   auto size=reinterpret_cast<Size(*)(void*)>(get_size)(t.object);
   auto get_y=at<void*>(at<void*>(t.object,0),0x38);
   float y_scale=reinterpret_cast<float(*)(void*)>(get_y)(t.object);
   if(size.w<1||size.h<1||(y_scale!=1&&y_scale!=-1))return;
   float*u=v->uniforms;
   use_scene_projection(*v,5);u[kHome_canvasSize]=size.w;u[kHome_canvasSize+1]=size.h;
   u[kHome_nativeClipInfo+2]=1;u[kHome_nativeClipInfo+3]=y_scale;
   memcpy(u+kHome_lensSize,tilted.lens,8);memcpy(u+kHome_offset,tilted.localOffset,8);
   memcpy(u+kHome_sceneToDesktop+2,tilted.desktopOrigin,8);
   memcpy(u+kHome_tiltedTextureToLocal,tilted.textureToLocal,16);
   memcpy(u+kHome_tiltedTextureToDesktop,tilted.textureToDesktop,16);
   for(unsigned i=0;i<4;i++)u[kHome_cornerRadii+i]=v->world_radius[i]/v->world_scale;
   map_legacy_lens(u,tilted.scale);
  }
  return;
 }
 if(v&&(v->folder||v->dock)&&v->full_scene&&widget_filter_space_ready){
  home_folder_filter_space::Mapping mapping{};const float*sm=&at<float>(snapshot,16);const float*effect=&at<float>(self,kWidgetFilterEffect);
  if(!v->interaction&&!v->folder_preview&&(v->projected_folder||
       home_folder_filter_space::needs_projection(effect)||home_folder_filter_space::needs_projection(sm))){
   // The original SaveLayer still owns the pass, texture and animation.
   // An edge-on plane has no drawable area or usable inverse.
   if(!project_surface_snapshot(*v,snapshot,effect))v->uniforms[kHome_sceneFlags]=6;
   return;
  }
  if(home_folder_filter_space::resolve(v->filter_local,v->input_matrix,effect,sm,mapping)){
   Pair t=at<Pair>(snapshot,0);if(!t.object)return;struct Size{long w,h;};auto get=at<void*>(at<void*>(t.object,0),0x28);auto size=reinterpret_cast<Size(*)(void*)>(get)(t.object);if(size.w<1||size.h<1)return;
   float*u=v->uniforms;use_scene_projection(*v,3);u[kHome_canvasSize]=size.w;u[kHome_canvasSize+1]=size.h;
   auto get_y=at<void*>(at<void*>(t.object,0),0x38);u[kHome_nativeClipInfo+3]=reinterpret_cast<float(*)(void*)>(get_y)(t.object);
   memcpy(u+kHome_lensSize,mapping.lens,8);memcpy(u+kHome_offset,mapping.offset,8);memcpy(u+kHome_sceneToDesktop,mapping.desktop,16);memcpy(u+kHome_folderAxisScale,mapping.axis,8);
   float optical=fminf(mapping.axis[0],mapping.axis[1]);u[kHome_nativeClipInfo+2]=optical;
   for(unsigned i=0;i<4;i++)u[kHome_cornerRadii+i]=v->world_radius[i]/v->world_scale*optical;
   map_legacy_lens(u,optical);
   if(v->dock){surface_event(1024);return;}
   auto&r=folder_scene_trace.rows[folder_scene_trace.count++&63];r={};r.layer=v->layer;for(unsigned i=0;i<4;i++){unsigned j=i==0?0:i==1?5:i==2?12:13;r.canvas[i]=v->input_matrix[j];r.effect[i]=effect[j];r.snapshot[i]=sm[j];}memcpy(r.lens,mapping.lens,8);memcpy(r.offset,mapping.offset,8);memcpy(r.desktop,mapping.desktop,16);memcpy(r.axis,mapping.axis,8);if(fabsf(mapping.axis[0]-mapping.axis[1])>.001f)++folder_scene_trace.anisotropic;
   return;
  }else if(!v->dock){++folder_scene_trace.rejected;auto&r=folder_reject_trace.rows[folder_reject_trace.count++&15];r.layer=v->layer;memcpy(r.local,v->filter_local,16);memcpy(r.canvas,v->input_matrix,64);memcpy(r.effect,effect,64);memcpy(r.snapshot,sm,64);}
 }
 if(!v||!v->full_scene)return;
 Pair t=at<Pair>(snapshot,0);if(!t.object)return;
 struct Size{long w,h;};auto get=at<void*>(at<void*>(t.object,0),0x28);Size size=reinterpret_cast<Size(*)(void*)>(get)(t.object);
 const float*sm=&at<float>(snapshot,16);const float*em=reinterpret_cast<const float*>(entity);
 if(!isfinite(em[0])||!isfinite(em[5])||em[0]<=0||em[5]<=0||fabsf(em[1])>.001f||fabsf(em[4])>.001f)return;
 // TextureFilterInput::GetSnapshot returns Entity * texture_transform.
 // Retained folder snapshots remove entity placement here. Menus instead
 // anchor the actual snapshot to their output frame below, preserving crops.
 float mapped[16]{};for(unsigned i=0;i<16;i++)mapped[i]=(i%5==0)?1:0;
 mapped[0]=sm[0]/em[0];mapped[5]=sm[5]/em[5];
 mapped[12]=(sm[12]-em[12])/em[0];mapped[13]=(sm[13]-em[13])/em[5];
 // Canceling entity placement erases an animated input crop's origin. The
 // physical frame plus the actual snapshot transform supplies it directly.
 if(v->menu&&!home_menu_mapping::desktop(v->scene_frame,sm,mapped))return;
 const float*m=mapped;float sx=m[0],sy=m[5];
 if(v->menu){auto &r=quality_trace.rows[quality_trace.count++&255];r={v->layer,1,(uint32_t)size.w,(uint32_t)size.h,0,0,m[0],m[5],em[0],em[5]};auto* backdrop=raster_source.backdrop.object;if(backdrop){auto ws=reinterpret_cast<Size(*)(void*)>(at<void*>(at<void*>(backdrop,0),0x28))(backdrop);r.wall_width=ws.w;r.wall_height=ws.h;}}

 if(size.w<1||size.h<1||sx<=0||fabsf(sx-sy)>.001f||fabsf(m[1])>.001f||fabsf(m[4])>.001f)return;
 const float*frame=v->scene_frame;float optical=v->scene_scale;
 float*u=v->uniforms;
 u[kHome_sceneToDesktop]=sx;u[kHome_sceneToDesktop+1]=sy;u[kHome_sceneToDesktop+2]=m[12];u[kHome_sceneToDesktop+3]=m[13];


 auto get_y=at<void*>(at<void*>(t.object,0),0x38);float y_scale=reinterpret_cast<float(*)(void*)>(get_y)(t.object);if(y_scale!=1&&y_scale!=-1)return;u[kHome_nativeClipInfo+3]=y_scale;
 use_scene_projection(*v,3);
 u[kHome_canvasSize]=size.w;u[kHome_canvasSize+1]=size.h;
 u[kHome_lensSize]=frame[2]/sx;u[kHome_lensSize+1]=frame[3]/sy;
 u[kHome_offset]=-((frame[0]-frame[2]/2-m[12])/sx);u[kHome_offset+1]=-((frame[1]-frame[3]/2-m[13])/sy);
 u[kHome_nativeClipInfo+2]=v->scene_scale/sx;
 for(unsigned i=0;i<4;i++)u[kHome_cornerRadii+i]=v->world_radius[i]*v->scene_scale/v->world_scale/sx;
 if(v->menu){
  home_menu_contour::Mapping mapping{};
  if(!home_menu_contour::snapshot(v->world_scale,v->world_radius,sx,mapping))return;
  u[kHome_nativeClipInfo+2]=mapping.scale;
  for(unsigned i=0;i<4;i++)u[kHome_cornerRadii+i]=mapping.radii[i];
  auto&r=optics_trace.rows[optics_trace.count++&127];r[0]=frame[2];r[1]=frame[3];r[2]=v->world_radius[0];r[3]=mapping.radii[0];r[4]=sx;r[5]=v->scene_scale;r[6]=v->world_scale;r[7]=mapping.scale;
 }
 // Native backdrop input contains only content already painted BELOW this
 // widget. Keep it as the first sampler, as for moving folders. For an
 // offscreen widget cache, only transparent-wallpaper resolution needs the
 // canonical desktop anchor; coverage and foreground stay in native space.
 if(v->owner==-16){
  const float*a=v->widget_anchor;
  u[kHome_sceneToDesktop]=sx*a[0];u[kHome_sceneToDesktop+1]=sy*a[1];
  u[kHome_sceneToDesktop+2]=m[12]*a[0]+a[2];u[kHome_sceneToDesktop+3]=m[13]*a[1]+a[3];
 }
 map_legacy_lens(u,optical/sx,v->search);
 if(v->dock){surface_event(1024);return;}


 if(v->menu){auto&r=mapping_trace.rows[mapping_trace.count++&127];r.layer=v->layer;unsigned n=0;r.values[n++]=size.w;r.values[n++]=size.h;for(unsigned i=0;i<4;i++)r.values[n++]=frame[i];for(unsigned i:{0u,5u,12u,13u})r.values[n++]=sm[i];for(unsigned i:{0u,5u,12u,13u})r.values[n++]=em[i];for(unsigned i:{0u,5u,12u,13u})r.values[n++]=m[i];r.values[n++]=u[kHome_offset];r.values[n++]=u[kHome_offset+1];r.values[n++]=u[kHome_lensSize];r.values[n++]=u[kHome_lensSize+1];}
 static unsigned logs;if(logs++<40)__android_log_print(ANDROID_LOG_INFO,"LiquidTabHomeKyant","menu native scene snapshot layer=%llu texture=%ldx%ld transform=%.3f,%.3f,%.2f,%.2f yscale=%.0f",(unsigned long long)v->layer,size.w,size.h,sx,sy,m[12],m[13],y_scale);
 if(v->menu)publish_menu_draw(*v,size.w,size.h,m);
}
extern "C" __attribute__((visibility("hidden"))) void* mi_home_runtime_inputs(void* self,void* original){
 if(!use_liquid_material()||failed||at<void*>(self,0x298)!=owned_stage)return original;
 const Pair& native_backdrop=raster_source.backdrop;
 if(!runtime_trace.input_tid)runtime_trace.input_tid=gettid();
 Material* selected=contents_material(self);if(selected){++runtime_trace.selected;if(selected->full_scene)++runtime_trace.full_scene;}
 void* descriptors=at<void*>(self,0x2b8);uintptr_t length=reinterpret_cast<uintptr_t>(at<void*>(self,0x2c0))-reinterpret_cast<uintptr_t>(descriptors);
 if(!selected||!descriptors||length!=filter_layout.sampler_bytes())return original;
 if(!selected->scene_only&&(!native_backdrop.object||!native_backdrop.control))return original;
 first_glass_event(edge_runtime_paints);
 const unsigned menuTint=theme_tint(__atomic_load_n(&menu_tint_packed,__ATOMIC_ACQUIRE));
 const bool dark=(menuTint&128)!=0;
 float* uniforms=selected->uniforms;
 update_liquid_optics(*selected);
 uniforms[kHome_glasmioDarkWeight]=dark?1.f:0.f;
 uniforms[kHome_edgeAppearance]=home_desktop_edge::uniform(
  __atomic_load_n(&edge_appearance,__ATOMIC_RELAXED),dark,selected->clock_snapshot);
 if(selected->menu){
  // Cached shortcut layers can render without running choose_filter again.
  selected->uniforms[kHome_tintStrength]=home_menu_tint::uniform(true,menuTint);
  if(__atomic_load_n(&menu_tint_drawn,__ATOMIC_RELAXED)!=menuTint){
   __atomic_store_n(&menu_tint_drawn,menuTint,__ATOMIC_RELEASE);
   if(report_desktop_glass)report_desktop_glass();
  }
 }
 // Unchanged ordinary folders need no repeated contour diagnostics.
 if(selected->folder&&(selected->large_folder||(selected->reported_folder_style&(1u<<31)))){
  const auto*u=selected->uniforms;
  const float scale=fmaxf(u[kHome_nativeClipInfo+2],.001f);
  const unsigned radius=unsigned(lroundf(fminf(65535.f,100.f*u[kHome_cornerRadii]/scale)));
  const unsigned curve=unsigned(lroundf(100.f*u[kHome_dockCurve]));
  const unsigned drawn=radius|(curve<<16);
  if(selected->folder&&!selected->interaction&&!selected->folder_preview){
   const unsigned style=drawn|(selected->large_folder?1u<<31:0u);
   if(selected->reported_folder_style!=style||!selected->reported_folder_bounds){
    uint64_t bounds=0;
    for(unsigned i=0;i<4;++i)
     bounds|=uint64_t(uint16_t(lroundf(selected->scene_frame[i])))<<(i*16);
    auto* row=&folder_shape_draws[selected->layer%16];
    for(auto& candidate:folder_shape_draws){
     const auto old=__atomic_load_n(&candidate.bounds,__ATOMIC_ACQUIRE);
     if(!old||old==bounds){row=&candidate;break;}
    }
    selected->reported_folder_style=style;
    selected->reported_folder_bounds=bounds;
    const bool changed=__atomic_exchange_n(&row->style,style,__ATOMIC_RELAXED)!=style;
    const bool moved=__atomic_exchange_n(&row->bounds,bounds,__ATOMIC_RELEASE)!=bounds;
    if((changed||moved)&&report_desktop_glass)report_desktop_glass();
   }
  }
  if(selected->large_folder){
   first_glass_event(large_folder_paints);
   __atomic_store_n(&large_folder_drawn_shape,drawn,__ATOMIC_RELEASE);
   if(selected->folder_preview){
    const uint64_t preview=uint64_t(drawn)|(uint64_t(selected->folder_config)<<32);
    if(__atomic_load_n(&folder_preview_drawn,__ATOMIC_RELAXED)!=preview){
     __atomic_store_n(&folder_preview_drawn,preview,__ATOMIC_RELEASE);
     if(report_desktop_glass)report_desktop_glass();
    }
   }
   if(__atomic_exchange_n(&large_folder_drawn_config,selected->folder_config,__ATOMIC_ACQ_REL)!=
      selected->folder_config&&report_desktop_glass)
    report_desktop_glass();
  }
 }
 if(selected->folder||selected->dock){
  // This stage also runs when Flutter replays an existing desktop layer.
  const unsigned opacity=__atomic_load_n(&desktop_tint_percent,__ATOMIC_ACQUIRE);
  float* color=selected->uniforms+kHome_baseColor;
  color[0]=color[1]=color[2]=dark?0.f:1.f;
  color[3]=float(opacity)/100.f;
  const unsigned tint=opacity|(dark?128u:0);
  auto* surface_tint=selected->dock?&dock_tint_drawn:&folder_tint_drawn;
  if(__atomic_load_n(surface_tint,__ATOMIC_RELAXED)!=tint){
   __atomic_store_n(surface_tint,tint,__ATOMIC_RELEASE);
   __atomic_store_n(&desktop_tint_drawn,tint,__ATOMIC_RELEASE);
   if(report_desktop_glass)report_desktop_glass();
  }
 }
 if(selected->owner==-16){
  refresh_widget_shape(*selected);
  // Retained layers also read the current setting here. The clock face
  // remains in the foreground, and cached clock captures keep their clear base.
  const unsigned opacity=__atomic_load_n(&widget_tint_percent,__ATOMIC_ACQUIRE);
  auto* base=selected->uniforms+kHome_baseColor;
  if(!selected->clock_snapshot){
   const uint32_t argb=dark?widget_dark_base:widget_light_base;
   for(unsigned i=0;i<3;i++)base[i]=float((argb>>(16-i*8))&255u)/255.f;
   base[3]=float(opacity)/100.f;
  }else{
   base[3]=0.f;
  }
  first_glass_event(widget_runtime_paints);
  const unsigned style=(selected->square_widget?1u:0u)|(selected->uniforms[kHome_nativeClipInfo]>.5f?2u:0u)|
   (selected->circular_clip?4u:0u)|(selected->clock_widget?8u:0u);
  if(!selected->clock_snapshot&&selected->world_scale>0.f){
   const unsigned radius=unsigned(lroundf(100.f*selected->world_radius[0]/selected->world_scale));
   const uint64_t optics=uint64_t(radius)<<32|uint64_t(selected->folder_config)<<16|
     uint64_t(lroundf(base[3]*255.f))<<8|style;
   if(selected->reported_widget_optics!=optics){
    selected->reported_widget_optics=optics;
    const auto* frame=selected->scene_frame;
    uint64_t bounds=0;
    for(unsigned i=0;i<4;i++)bounds|=uint64_t(uint16_t(lroundf(frame[i])))<<(i*16);
    auto& row=widget_optics[selected->layer%8];
    __atomic_store_n(&row[1],optics,__ATOMIC_RELAXED);
    __atomic_store_n(&row[0],bounds,__ATOMIC_RELEASE);
    if(report_desktop_glass)report_desktop_glass();
   }
  }
  if(!selected->interaction&&selected->uniforms[kHome_sceneFlags]==3.f&&selected->reported_widget_style!=style){
   selected->reported_widget_style=style;
   const auto* frame=selected->scene_frame;
   uint64_t bounds=0;
   for(unsigned i=0;i<4;++i)bounds|=(uint64_t(uint16_t(lroundf(frame[i])))<<(i*16));
   for(auto& draw:widget_shape_draws){
    const auto old=__atomic_load_n(&draw.bounds,__ATOMIC_ACQUIRE);
    if(old!=bounds&&old)continue;
    const bool changed=__atomic_exchange_n(&draw.style,style,__ATOMIC_RELAXED)!=style||!old;
    if(!old)__atomic_store_n(&draw.bounds,bounds,__ATOMIC_RELEASE);
    if(changed&&report_desktop_glass)report_desktop_glass();
    break;
   }
  }
  if(selected->uniforms[kHome_sceneFlags]==5)first_glass_event(widget_drag_paints);
 }
 if(selected->scene_only){
  // The snapshot hook replaces mode 6 only after resolving the real crop.
  selected->uniforms[kHome_sceneFlags]=6;
  selected->uniforms[kHome_sceneFlags+1]=2;
  selected->uniforms[kHome_linearBackdrop]=1;
  at<uint16_t>(descriptors,0)=0x101;
  at<uint16_t>(descriptors,filter_layout.sampler_stride)=0x101;
  return original;
 }
 Pair& background=at<Pair>(descriptors,filter_layout.background_pair());
 home_engine_shared::replace(background,native_backdrop,release_owner());
 at<uint16_t>(descriptors,filter_layout.sampler_stride)=0x101;
 selected->uniforms[kHome_desktopSize]=semantic.viewport[0];selected->uniforms[kHome_desktopSize+1]=semantic.viewport[1];
 auto ys=at<void*>(at<void*>(native_backdrop.object,0),0x38);selected->uniforms[kHome_sceneFlags+1]=reinterpret_cast<float(*)(void*)>(ys)(native_backdrop.object);

 if(selected->full_scene){
  at<uint16_t>(descriptors,0)=0x101;
  selected->uniforms[kHome_linearBackdrop]=1;
  return original;
 }
 Pair& texture_input=raster_source.input;
 Pair* bound=texture_input.object?&at<Pair>(texture_input.object,8):nullptr;
 if(!bound||bound->object!=native_backdrop.object||bound->control!=native_backdrop.control){
  const float sx=semantic.viewport[0]/raster_source.width,sy=semantic.viewport[1]/raster_source.height;
  if(bound){
   home_engine_shared::replace(*bound,native_backdrop,release_owner());
   float* mapping=&at<float>(texture_input.object,24);
   mapping[0]=sx;mapping[5]=sy;
  }else{
   Pair copy=native_backdrop;
   home_engine_shared::retain(copy);
   float mapping[16]{};
   mapping[0]=sx;mapping[5]=sy;mapping[10]=mapping[15]=1;
   reinterpret_cast<void(*)(void*,void*,void*)>(engine+kEngineMakeTextureInput)(&texture_input,&copy,mapping);
   home_engine_shared::release(copy,release_owner()); // Native moves the copy on success.
   if(!texture_input.object){failed=true;return original;}
   log("owned Kyant shader connected to native wallpaper GPU texture");
  }
 }
 at<uint16_t>(descriptors,0)=0x101; // verified min/mag linear descriptor, target shader only.
 selected->uniforms[kHome_linearBackdrop]=1;
 static thread_local void* vector[3];
 vector[0]=&texture_input;vector[1]=reinterpret_cast<unsigned char*>(&texture_input)+sizeof(Pair);vector[2]=vector[1];
 if(selected->search)record_search_input(false);
 return vector;
}
extern "C" void mi_home_end_replay_hook();
extern "C" {__attribute__((visibility("hidden"))) void* mi_home_end_replay_original=nullptr;}
extern "C" __attribute__((visibility("hidden"))) void mi_home_end_replay(void*canvas){
 if(folder_preview_clip.canvas==canvas)folder_preview_clip={};
 unsigned remaining=0;
 for(unsigned i=0;i<live_material_count;i++){
  auto* material=live_materials[i];
  if(material->canvas!=canvas){
   live_materials[remaining++]=material;
   continue;
  }
  material->live=false;
  material->widget_replacement_source=nullptr;
 }
 live_material_count=remaining;
}
struct Patch {
 uintptr_t* module;uintptr_t offset;void* hook;void** original;
 unsigned char saved[4];unsigned char* relay;bool borrowed;unsigned char previous_jump[64];
 bool active=false;
 bool liquid_only() const {
  return original==&mi_home_runtime_original||original==&mi_home_runtime_snapshot_original||
         original==&mi_home_hyper_material_original;
 }
};
static Patch patches[]={
 {&engine,uintptr_t{},reinterpret_cast<void*>(apply_layer_clip<&round_clip_original>),&round_clip_original,{},nullptr},
 {&engine,uintptr_t{},reinterpret_cast<void*>(apply_layer_clip<&super_clip_original>),&super_clip_original,{},nullptr},
 {&engine,kNativeGlassShared,reinterpret_cast<void*>(mi_home_widget_share_hook),&mi_home_widget_share_original,{},nullptr},
 {&engine,kWidgetSnapshot_call,reinterpret_cast<void*>(mi_home_widget_capture_hook),nullptr,{},nullptr},
 {&engine,kEngineEndReplay,reinterpret_cast<void*>(mi_home_end_replay_hook),&mi_home_end_replay_original,{},nullptr},
 {&engine,kRuntimeSnapshotJoin,reinterpret_cast<void*>(mi_home_runtime_snapshot_hook),&mi_home_runtime_snapshot_original,{},nullptr},
 {&engine,kEngineClipGeometry,reinterpret_cast<void*>(mi_home_clip_hook),&mi_home_clip_original,{},nullptr},
 {&engine,kEngineRuntimeRender,reinterpret_cast<void*>(mi_home_runtime_hook),&mi_home_runtime_original,{},nullptr},
 {&engine,kEngineSaveLayer,reinterpret_cast<void*>(mi_home_save_layer_hook),&mi_home_save_layer_original,{},nullptr},
 {&engine,kEngineHyperMaterial,reinterpret_cast<void*>(mi_home_hyper_material_hook),&mi_home_hyper_material_original,{},nullptr}};
static void jump(unsigned char* p,void* target){const uint32_t code[2]={0x58000051,0xd61f0220};memcpy(p,code,8);memcpy(p+8,&target,8);}
static bool patch(Patch& p,bool on){
 if(!p.offset)return true;
 if(p.offset==kWidgetSnapshot_call&&!widget_snapshot_ready)return true;
 if(p.original==&mi_home_widget_share_original&&(!p.offset||!copy_filter_role))return true;
 const size_t page=getpagesize();auto* target=reinterpret_cast<unsigned char*>(*p.module+p.offset);
 uintptr_t low=reinterpret_cast<uintptr_t>(target)&~(page-1);
 if(on&&!p.relay){
  for(uintptr_t delta=page;delta<0x07f00000&&!p.relay;delta+=page)for(int side=0;side<2;side++){
   uintptr_t hint=side?low-delta:low+delta;
   void* memory=mmap(reinterpret_cast<void*>(hint),page,PROT_READ|PROT_WRITE,MAP_PRIVATE|MAP_ANONYMOUS|MAP_FIXED_NOREPLACE,-1,0);
   if(memory!=MAP_FAILED){p.relay=static_cast<unsigned char*>(memory);break;}
  }
  if(!p.relay)return false;
  jump(p.relay,p.hook);if(p.original){memcpy(p.relay+32,target,4);jump(p.relay+36,target+4);}
  __builtin___clear_cache(reinterpret_cast<char*>(p.relay),reinterpret_cast<char*>(p.relay+64));
  if(mprotect(p.relay,page,PROT_READ|PROT_EXEC))return false;
  if(p.original)*p.original=p.relay+32;
 }
 if(p.borrowed){
  if(mprotect(p.relay,page,PROT_READ|PROT_WRITE|PROT_EXEC))return false;
  if(on){jump(p.relay,p.hook);memcpy(p.relay+32,p.saved,4);jump(p.relay+36,target+4);if(p.original)*p.original=p.relay+32;}else memcpy(p.relay,p.previous_jump,64);
  __builtin___clear_cache(reinterpret_cast<char*>(p.relay),reinterpret_cast<char*>(p.relay+64));if(mprotect(p.relay,page,PROT_READ|PROT_EXEC))return false;
 }
 if(mprotect(reinterpret_cast<void*>(low),page,PROT_READ|PROT_WRITE|PROT_EXEC))return false;
 if(on){intptr_t delta=p.relay-target;uint32_t branch=0x14000000|((delta>>2)&0x03ffffff);__atomic_store_n(reinterpret_cast<uint32_t*>(target),branch,__ATOMIC_RELEASE);}
 else memcpy(target,p.saved,4);
 __builtin___clear_cache(reinterpret_cast<char*>(target),reinterpret_cast<char*>(target+4));
 return mprotect(reinterpret_cast<void*>(low),page,PROT_READ|PROT_EXEC)==0;
}
__attribute__((constructor)) static void prepare(){
#ifdef LIQUIDTAB_LSP_INPROCESS
 if(auto runtime=dlopen(home_runtime_path("libliquidtab_home_runtime.so"),RTLD_NOW|RTLD_NOLOAD)){
  auto layout=reinterpret_cast<bool(*)(HomeFilterLayout*,size_t)>(dlsym(runtime,"mi_home_filter_layout"));
  if(!layout||!layout(&filter_layout,sizeof(filter_layout)))return;
  auto sources=reinterpret_cast<void(*)(uintptr_t*)>(dlsym(runtime,"mi_home_folder_clip_sources"));
  uintptr_t offsets[3]{};
  if(sources)sources(offsets);
  clip_layer_id_offset=offsets[0];
  if(clip_layer_id_offset){
   patches[0].offset=offsets[1];
   patches[1].offset=offsets[2];
  }
 }else return;
 // Validate the ACTUAL patch plan as well as the discovery descriptors. A
 // correctly discovered method cannot authorize a different literal address.
 for(auto& p:patches)if(p.offset&&p.module==&engine&&!home_engine_patch_allowed(p.offset,p.original!=nullptr)){
  if(p.offset==kWidgetSnapshot_call){p.offset=0;continue;}
  if(p.original!=&mi_home_widget_share_original)return;
  p.offset=0;
 }
#endif
 char name[128]{};FILE* f=fopen("/proc/self/cmdline","r");if(!f)return;
 fread(name,1,sizeof(name)-1,f);fclose(f);if(strcmp(name,"com.miui.home"))return;
 dl_iterate_phdr(find_engine,nullptr);if(matches!=1)return;
 widget_filter_space_ready=true;for(const auto&c:kWidgetFilterSpaceChecks)if(!c.pc||memcmp(reinterpret_cast<void*>(engine+c.pc),c.bytes,4))widget_filter_space_ready=false;
 if(!widget_filter_space_ready)log("widget filter-space unavailable: native producer/consumer contract mismatch");
 for(const auto&c:kWidgetStageChecks)if(!c.pc||memcmp(reinterpret_cast<void*>(engine+c.pc),c.bytes,c.size))return;
 widget_snapshot_ready=kWidgetSnapshot_call&&kWidgetSnapshot_target&&kWidgetSnapshot_continuation==kWidgetSnapshot_call+4;
#ifdef LIQUIDTAB_LSP_INPROCESS
 widget_snapshot_ready=widget_snapshot_ready&&home_engine_patch_allowed(kWidgetSnapshot_call,false);
#endif
 for(const auto&c:kWidgetSnapshotChecks)if(!c.pc||memcmp(reinterpret_cast<void*>(engine+c.pc),c.bytes,c.size))widget_snapshot_ready=false;
 if(widget_snapshot_ready){
  const uint32_t branch=at<uint32_t>(reinterpret_cast<void*>(engine+kWidgetSnapshot_call),0);
  const int32_t displacement=int32_t(branch<<6)>>4;
  widget_snapshot_ready=(branch>>26)==0x25&&kWidgetSnapshot_call+displacement==kWidgetSnapshot_target;
 }
 if(!widget_snapshot_ready)log("widget snapshot mapping unavailable: native capture ABI contract mismatch");
 mi_home_widget_capture_target=reinterpret_cast<void*>(engine+kWidgetSnapshot_target);mi_home_widget_capture_continue=reinterpret_cast<void*>(engine+kWidgetSnapshot_continuation);
 wallpaper_feed_ready=kEngineConsumeBackdrop&&kEngineMakeTextureInput;
 for(const auto& check:kWallpaperChecks)if(!check.offset||memcmp(reinterpret_cast<void*>(engine+check.offset),check.bytes,24))wallpaper_feed_ready=false;
 for(const auto& check:kNativeChecks)if(!check.offset||memcmp(reinterpret_cast<void*>(engine+check.offset),check.bytes,24))return;
 if(memcmp(reinterpret_cast<void*>(engine+kNativeGlassEquals),kNativeGlassEqualsBytes,24))return;
 menu_reveal_ready=kVtBlurFilter&&kVtClassicBlurRect&&kVtComposeFilter&&
  kNativeMenuBlurMake&&kEngineInitCompose&&kEngineGetLocalCoverage;
 for(const auto&c:kMenuBlurAbiChecks)if(!c.pc||memcmp(reinterpret_cast<void*>(engine+c.pc),c.bytes,24))menu_reveal_ready=false;
 if(menu_reveal_ready&&(memcmp(reinterpret_cast<void*>(engine+kNativeMenuBlurMake),kNativeMenuBlurMakeBytes,24)||
  memcmp(reinterpret_cast<void*>(engine+kEngineGetLocalCoverage),kEngineLocalCoverageBytes,24)))menu_reveal_ready=false;
 if(!menu_reveal_ready)log("shortcut reveal uses native filters: optional Gaussian ABI unavailable");
 if(memcmp(reinterpret_cast<void*>(engine+kRuntimeSnapshotJoin),kRuntimeSnapshotJoinBytes,24))return;
 void* owner=dlopen("/data/local/tmp/liquidtab-home-probe/libliquidtab_home_probe_v3.so",RTLD_NOW|RTLD_NOLOAD);
 if(!owner)return;source_status=reinterpret_cast<uint64_t(*)()>(dlsym(owner,"mi_home_bridge_status"));
 void* roles=dlopen("/data/local/tmp/liquidtab-home-probe/libliquidtab_home_material_roles_v59.so",RTLD_NOW|RTLD_NOLOAD);
 if(roles){
  filter_role=reinterpret_cast<decltype(filter_role)>(dlsym(roles,"mi_home_filter_role"));
  exact_filter_roles=reinterpret_cast<decltype(exact_filter_roles)>(dlsym(roles,"mi_home_exact_filter_roles"));
  widget_clip_role=reinterpret_cast<decltype(widget_clip_role)>(dlsym(roles,"mi_home_widget_clip_role"));
  widget_filter_epoch=reinterpret_cast<decltype(widget_filter_epoch)>(dlsym(roles,"mi_home_widget_filter_epoch"));
  folder_filter_epoch=reinterpret_cast<decltype(folder_filter_epoch)>(dlsym(roles,"mi_home_folder_filter_epoch"));
  folder_scene_role=reinterpret_cast<decltype(folder_scene_role)>(dlsym(roles,"mi_home_folder_scene_role"));
  read_platform_night=reinterpret_cast<decltype(read_platform_night)>(dlsym(roles,"mi_home_platform_night"));
  copy_filter_role=reinterpret_cast<decltype(copy_filter_role)>(dlsym(roles,"mi_home_copy_filter_role"));
 }
 if(roles)set_animation_glass=reinterpret_cast<void(*)(int)>(dlsym(roles,"mi_home_set_animation_glass"));
 if(roles)set_widget_animation=reinterpret_cast<void(*)(uint64_t)>(dlsym(roles,"mi_home_set_widget_animation"));
 if(!filter_role||!set_animation_glass||!set_widget_animation)return;
 if(roles){curve_generation=reinterpret_cast<uint64_t(*)()>(dlsym(roles,"mi_home_menu_curve_generation"));curve_matches=reinterpret_cast<int(*)(const home_menu_curve::Clip*)>(dlsym(roles,"mi_home_menu_curve_matches"));}
 void*curve_scene=dlopen("/data/local/tmp/liquidtab-home-probe/libliquidtab_home_menu_scene_background_v11.so",RTLD_NOW|RTLD_NOLOAD);
 if(curve_scene)shortcut_scene_active=reinterpret_cast<uint64_t(*)()>(dlsym(curve_scene,"mi_home_shortcut_scene_active"));
 curve_ready=curve_generation&&curve_matches&&shortcut_scene_active;
 for(const auto&check:kMenuContinuousChecks)if(memcmp(reinterpret_cast<void*>(engine+check.pc),check.bytes,check.size))curve_ready=false;

 void* interaction_owner=dlopen("/data/local/tmp/liquidtab-home-probe/libliquidtab_home_folder_interactions_v6.so",RTLD_NOW|RTLD_NOLOAD);
 if(interaction_owner){
  auto status=reinterpret_cast<uint64_t(*)()>(dlsym(interaction_owner,"mi_home_bridge_status"));
  if(status&&(status()&3)==3){
   refresh_interactions=reinterpret_cast<decltype(refresh_interactions)>(dlsym(interaction_owner,"mi_home_refresh_interaction_state"));
   copy_bindings=reinterpret_cast<decltype(copy_bindings)>(dlsym(interaction_owner,"mi_home_refresh_semantic_snapshot"));
  }
 }
#ifdef LIQUIDTAB_LSP_INPROCESS
 if(!copy_bindings){
  auto provider=dlopen(home_runtime_path("libliquidtab_home_semantic_provider.so"),RTLD_NOW|RTLD_NOLOAD);
  if(provider)copy_bindings=reinterpret_cast<decltype(copy_bindings)>(dlsym(provider,"mi_home_refresh_semantic_snapshot"));
  if(copy_bindings)log("using base launcher semantics; folder interaction bindings unavailable");
 }
#endif
 if(!copy_bindings||!source_status)return;
 void*shell=dlopen("/data/local/tmp/liquidtab-home-probe/libliquidtab_home_shell_bootstrap_v3.so",RTLD_NOW|RTLD_NOLOAD);
 if(shell)glass_request_frame=reinterpret_cast<uint64_t(*)()>(dlsym(shell,"mi_home_request_owned_frame"));
 if(!glass_request_frame)return;
#ifdef LIQUIDTAB_LSP_INPROCESS
 if(auto runtime=dlopen(home_runtime_path("libliquidtab_home_runtime.so"),RTLD_NOW|RTLD_NOLOAD)){
  auto wallpaper_layout=reinterpret_cast<int(*)()>(dlsym(runtime,"mi_home_wallpaper_layout_ready"));
  wallpaper_feed_ready=wallpaper_feed_ready&&wallpaper_layout&&wallpaper_layout();
  // Keep the existing single baked widget capture and handoff.
  auto resolve_widget_geometry=reinterpret_cast<uintptr_t(*)(bool)>(dlsym(runtime,"mi_home_widget_geometry_vtable"));
  if(resolve_widget_geometry){
   widget_ellipse_vtable=resolve_widget_geometry(true);
   widget_rect_vtable=resolve_widget_geometry(false);
  }
  auto blur_capable=reinterpret_cast<bool(*)()>(dlsym(runtime,"mi_home_native_blur_capable"));
  native_blur_capable=blur_capable&&blur_capable();
  auto radius_capable=reinterpret_cast<bool(*)()>(dlsym(runtime,"mi_home_native_radius_capable"));
  native_radius_capable=radius_capable&&radius_capable();
  if(auto dock=dlopen(home_runtime_path("libliquidtab_home_dock_layout_v16.so"),RTLD_NOW|RTLD_NOLOAD)){
   matches_dock_backdrop=reinterpret_cast<decltype(matches_dock_backdrop)>(dlsym(dock,"mi_home_matches_dock_backdrop"));
   dock_density=reinterpret_cast<decltype(dock_density)>(dlsym(dock,"mi_home_dock_density"));
  }
  auto resolve_contour=reinterpret_cast<int(*)(uintptr_t*)>(dlsym(runtime,"mi_home_native_contour"));
  uintptr_t contour[6]{};
  if(resolve_contour&&resolve_contour(contour)){
   native_path={contour[0],reinterpret_cast<decltype(native_path.polygon)>(contour[1]),
                reinterpret_cast<decltype(native_path.release)>(contour[2]),
                reinterpret_cast<decltype(native_path.init)>(contour[3]),
                reinterpret_cast<decltype(native_path.destroy)>(contour[4])};
  }
  report_menu_draw=reinterpret_cast<decltype(report_menu_draw)>(dlsym(runtime,"mi_home_report_menu_draw"));
  report_desktop_glass=reinterpret_cast<decltype(report_desktop_glass)>(dlsym(runtime,"mi_home_report_desktop_glass"));
  if(report_menu_draw)menu_blend_offset=resolve_menu_blend_offset(reinterpret_cast<const uint32_t*>(engine+kEngineSaveLayer));
 }else wallpaper_feed_ready=false;
#endif
 if(!wallpaper_feed_ready){
  log("PassBlur source ABI unavailable: using native scene input for desktop glass");
 }
 auto setter=interaction_owner?dlsym(interaction_owner,"mi_home_set_menu_blur"):nullptr;Dl_info owned{};
 if(setter&&!memcmp(setter,kOwnedMenuSetterBytes,24)&&dladdr(setter,&owned)&&owned.dli_fbase){
  owned_menu_bits=reinterpret_cast<uint64_t*>(static_cast<unsigned char*>(owned.dli_fbase)+kOwnedMenuBits);
  owned_menu_valid=reinterpret_cast<uint64_t*>(static_cast<unsigned char*>(owned.dli_fbase)+kOwnedMenuValid);
 }

 const uintptr_t old_offsets[]={kWidgetStageRender,kRuntimeSnapshotJoin,kEngineClipGeometry,kEngineRuntimeRender,kEngineSaveLayer,kEngineHyperMaterial,kNativeGlassShared};
 for(auto& p:patches){if(!p.offset||(p.offset==kWidgetSnapshot_call&&!widget_snapshot_ready)||(p.original==&mi_home_widget_share_original&&!copy_filter_role))continue;memcpy(p.saved,reinterpret_cast<void*>(*p.module+p.offset),4);
  if(p.module==&engine)p.relay=home_relay::claim(engine+p.offset,engine,old_offsets,sizeof(old_offsets)/sizeof(old_offsets[0]),"/liquidtab-home-probe/libliquidtab_home_kyant_");
  if(p.relay){p.borrowed=true;memcpy(p.previous_jump,p.relay,64);}
 }

 ready=true;log("desktop contour engine and owned producer verified");
}
extern "C" __attribute__((visibility("default"))) uintptr_t mi_home_bridge_target(){return ready?engine+kEngineSaveLayer:0;}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_motion(){return __atomic_load_n(&moving_hits,__ATOMIC_RELAXED);}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_metrics(){return (__atomic_load_n(&source_updates,__ATOMIC_RELAXED)<<32)|(__atomic_load_n(&source_generation,__ATOMIC_RELAXED)&0xffffffff);}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_scene_only_paints(){return __atomic_load_n(&scene_only_paints,__ATOMIC_RELAXED);}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_status(){
 const auto mode=active_material_mode();
 return (__atomic_load_n(&paints,__ATOMIC_RELAXED)<<8)|(ready?1:0)|(mode?2:0)|(failed?4:0)|(mode==2?8:0);
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_set_enabled(int value){
 if(!ready||value<0||value>2)return 0;
 const int old_mode=active_material_mode();
 if(old_mode==value)return mi_home_bridge_status();
 if(value==1&&!program&&!init_program())return mi_home_bridge_status();
 if(value&&!native_path.vtable)log("Glasmio path ABI unavailable: shader coverage only, native uniform clips use circular corners");
 auto required=[](const Patch& p,int mode){return mode&&(!p.liquid_only()||mode==1);};
 for(auto& p:patches){
  if(!p.offset||p.active||!required(p,value))continue;
  if(!patch(p,true)){
   if(p.offset==kWidgetSnapshot_call&&patch(p,false)){
    widget_snapshot_ready=false;p.offset=0;
    log("widget snapshot mapping disabled: patch unavailable");continue;
   }
   if(p.original==&mi_home_widget_share_original){patch(p,false);copy_filter_role=nullptr;continue;}
   if(p.original==&round_clip_original||p.original==&super_clip_original){patch(p,false);p.offset=0;continue;}
   patch(p,false);
   for(auto& q:patches)if(q.active&&!required(q,old_mode)&&patch(q,false))q.active=false;
   return mi_home_bridge_status();
  }
  p.active=true;
 }
 // Switch the rendering policy before removing liquid-only hooks. Their
 // fallback still calls the original engine if a replay is already in flight.
 __atomic_store_n(&material_mode,value,__ATOMIC_RELEASE);
 set_animation_glass(value==1);
 set_widget_animation(value==1&&__atomic_load_n(&widget_glass_enabled,__ATOMIC_ACQUIRE));
 for(auto& p:patches)if(p.active&&!required(p,value)&&patch(p,false))p.active=false;
 return mi_home_bridge_status();
}

extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_scene_metrics(){scene_checks.last_flags=cache_recycles;scene_checks.last_window=cache_rejections;return reinterpret_cast<uintptr_t>(&scene_checks);}

// Configuration of our own stable interaction bridge only. No Dart calls,
// allocations, entry patches or rediscovery are needed for a slider update.
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_set_menu_blur(uint64_t centi){
 if(!ready||centi>10000)return 0;
 if(!owned_menu_bits||!owned_menu_valid)return 1; // Menu stays native without the interaction owner.
 double radius=double(centi)/100;uint64_t bits;memcpy(&bits,&radius,8);
 __atomic_store_n(owned_menu_bits,bits,__ATOMIC_RELEASE);__atomic_store_n(owned_menu_valid,1,__ATOMIC_RELEASE);return 1;
}

// All settings setters run on the serialized runtime worker. Publish a
// single redraw only after the complete revision and renderer mode are live.
static thread_local bool settings_dirty;
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_flush_settings(uint64_t){
 if(settings_dirty&&active_material_mode())glass_request_frame();
 settings_dirty=false;
 return 1;
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_set_glass_refraction(uint64_t percent){if(!ready||percent>home_glass_refraction::kMaxPercent)return 0;__atomic_store_n(&glass_refraction_percent,percent,__ATOMIC_RELEASE);settings_dirty=true;return 1;}

extern "C" __attribute__((visibility("default"))) uint64_t mi_home_set_menu_tint(uint64_t packed){if(!ready||!home_menu_tint::valid(packed))return 0;__atomic_store_n(&menu_tint_packed,packed,__ATOMIC_RELEASE);settings_dirty=true;return 1;}

extern "C" __attribute__((visibility("default"))) uint64_t mi_home_set_widget_glass(uint64_t value){
 if(!ready||value>1)return 0;
 __atomic_store_n(&widget_glass_enabled,value,__ATOMIC_RELEASE);
 set_widget_animation(value&&use_liquid_material());settings_dirty=true;return 1;
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_set_widget_tint(uint64_t percent){
 if(!ready||percent>100)return 0;
 __atomic_store_n(&widget_tint_percent,percent>40?40u:unsigned(percent),__ATOMIC_RELEASE);
 settings_dirty=true;
 return 1;
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_set_desktop_tint(uint64_t percent){
 if(!ready||percent>100)return 0;
 __atomic_store_n(&desktop_tint_percent,unsigned(percent),__ATOMIC_RELEASE);
 settings_dirty=true;
 return 1;
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_set_large_folder_shape(uint64_t packed){
 if(!ready||(packed&255u)>200||(packed>>8)>200)return 0;
 __atomic_store_n(&folder_shape,unsigned(packed),__ATOMIC_RELEASE);
 settings_dirty=true;
 return 1;
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_set_desktop_blur(uint64_t centi){
 if(!ready||centi>1600)return 0;
 __atomic_store_n(&desktop_blur_centi,unsigned(centi),__ATOMIC_RELEASE);
 settings_dirty=true;
 return 1;
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_set_edge_appearance(uint64_t value){
 if(!ready||!home_desktop_edge::valid(value))return 0;
 __atomic_store_n(&edge_appearance,unsigned(value),__ATOMIC_RELEASE);
 settings_dirty=true;
 return 1;
}

extern "C" __attribute__((visibility("default"))) uint64_t mi_home_set_glasmio_diffusion(uint64_t value){
 // Accept the legacy protocol field without scheduling a redraw.
 return ready&&value<=100;
}

extern "C" __attribute__((visibility("default"))) uint64_t mi_home_set_surface_policy(uint64_t value){
 if(!ready||value>UINT32_MAX||!home_surface::valid(unsigned(value)))return 0;
 if(__atomic_exchange_n(&surface_policy,unsigned(value),__ATOMIC_ACQ_REL)!=value){
  __atomic_store_n(&surface_events,0u,__ATOMIC_RELAXED);
  settings_dirty=true;
 }
 return 1;
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_set_dock_radius(uint64_t value){if(!ready||value>200)return 0;__atomic_store_n(&dock_radius_percent,value,__ATOMIC_RELEASE);settings_dirty=true;return 1;}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_set_dock_curve(uint64_t value){
 if(!ready||value>200)return 0;
 __atomic_store_n(&dock_curve_percent,value,__ATOMIC_RELEASE);
 settings_dirty=true;
 return 1;
}
