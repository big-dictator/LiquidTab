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
#include "native_readback.generated.h"
#include "owned_relay_pool.h"
#include "source_quality.generated.h"
#include "owned_menu_config.generated.h"
#include "menu_animation.generated.h"
#include "folder_source_policy.h"
#include "glass_refraction_policy.h"
#include "menu_snapshot_contour.h"
#include "menu_continuous_policy.h"
#include "menu_continuous.generated.h"
#include "menu_snapshot_mapping.h"
#include "kyant_shader_widget_snapshot.generated.h"
#include "widget_snapshot.generated.h"
#include "widget_snapshot_mapping.h"
#include "widget_runtime_mapping.h"
#include "widget_input_affine.h"
#include "widget_surface_identity.h"
#include "widget_stage.generated.h"
#include "widget_image_placement.generated.h"
#include <pthread.h>
#include "menu_tint_policy.h"
extern "C" void mi_home_save_layer_hook();
extern "C" void mi_home_hyper_material_hook();
extern "C" {
__attribute__((visibility("hidden"))) void* mi_home_save_layer_original=nullptr;
__attribute__((visibility("hidden"))) void* mi_home_hyper_material_original=nullptr;
}
static uintptr_t engine,rust;static unsigned rust_matches;
static unsigned matches;
static bool ready,enabled,failed;static bool widget_snapshot_ready;
static thread_local unsigned widget_snapshot_depth;
static thread_local void*widget_capture_result;static thread_local uintptr_t widget_capture_dl;static thread_local uint64_t widget_capture_width,widget_capture_height;
struct WidgetCaptureLink{uintptr_t dl;uint64_t layer,width,height,texture;float sample[4];};static WidgetCaptureLink widget_capture_links[64];static unsigned widget_capture_link_count;
static pthread_mutex_t widget_anchor_mutex=PTHREAD_MUTEX_INITIALIZER;
static home_widget_snapshot::Anchors widget_anchors;
struct WidgetCaptureRow {uint64_t layer;float capture[4],map[4];};struct WidgetCaptureTrace {uint64_t scopes,draws,mapped,missing;WidgetCaptureRow rows[32];};static WidgetCaptureTrace widget_capture_trace;
struct WidgetAlignmentAudit{uint64_t checked,missing,failed;double max_error;struct Row{uint64_t layer;float reference[4],capture[4],actual[4],sample[4];double error;}rows[32];};static WidgetAlignmentAudit widget_alignment_audit;
struct WidgetRuntimeSnapshots{uint64_t count;struct Row{uint64_t layer,depth;float values[44];}rows[64];};static WidgetRuntimeSnapshots widget_runtime_snapshots;
extern "C" {void mi_home_widget_capture_hook();__attribute__((visibility("hidden"))) void*mi_home_widget_capture_target=nullptr;__attribute__((visibility("hidden"))) void*mi_home_widget_capture_continue=nullptr;}
extern "C" __attribute__((visibility("hidden"))) void mi_home_widget_capture_enter(void*list,uint64_t width,uint64_t height,void*result){if(!widget_snapshot_depth){__builtin_memcpy(&widget_capture_dl,list,8);widget_capture_width=width;widget_capture_height=height;widget_capture_result=result;}++widget_snapshot_depth;__atomic_add_fetch(&widget_capture_trace.scopes,1,__ATOMIC_RELAXED);}
extern "C" __attribute__((visibility("hidden"))) void mi_home_widget_capture_leave(){if(widget_snapshot_depth&&!--widget_snapshot_depth){uintptr_t texture=0;if(widget_capture_result)__builtin_memcpy(&texture,widget_capture_result,8);
 struct Size{long w,h;};Size actual{};if(texture){void*t=reinterpret_cast<void*>(texture);actual=reinterpret_cast<Size(*)(void*)>((*reinterpret_cast<void***>(t))[5])(t);}
 pthread_mutex_lock(&widget_anchor_mutex);for(auto&link:widget_capture_links)if(link.dl==widget_capture_dl){link.texture=texture;if(actual.w>0&&actual.h>0&&actual.w<=16384&&actual.h<=16384){link.width=actual.w;link.height=actual.h;}}pthread_mutex_unlock(&widget_anchor_mutex);widget_capture_result=nullptr;widget_capture_dl=0;widget_capture_width=widget_capture_height=0;}}

static uint64_t paints,created;
static unsigned diagnostics;
static uint64_t source_updates,source_generation;
static uint64_t glass_refraction_percent=100;
static uint64_t widget_glass_enabled=0;
static uint64_t dock_radius_percent=100;
static uint64_t menu_tint_packed=8;
static uint64_t (*glass_request_frame)();
struct RefractionRow {uint64_t calls;float before,after;};struct GlassRefractionTrace {uint64_t percent;RefractionRow folders,dock,menus,search;};static volatile GlassRefractionTrace glass_refraction_trace;
static float glass_amount(float native,bool dock,bool search,bool menu){unsigned percent=__atomic_load_n(&glass_refraction_percent,__ATOMIC_ACQUIRE);float result=home_glass_refraction::amount(native,search,percent);glass_refraction_trace.percent=percent;auto*row=search?&glass_refraction_trace.search:menu?&glass_refraction_trace.menus:dock?&glass_refraction_trace.dock:&glass_refraction_trace.folders;++row->calls;row->before=native;row->after=result;return result;}
static thread_local uint64_t last_generation=~uint64_t(0);
extern "C" void mi_home_clip_hook();
extern "C" {__attribute__((visibility("hidden"))) void* mi_home_clip_original=nullptr;}
static uint64_t (*source_status)();
static int (*copy_bindings)(home_semantics::Snapshot*);
static int (*filter_role)(void*);
static void (*set_animation_glass)(int);
static void (*set_widget_animation)(uint64_t);
static int (*copy_interactions)(home_interactions::State*);
static uint64_t *owned_menu_bits,*owned_menu_valid;
static thread_local home_interactions::State interaction;
static thread_local home_semantics::Snapshot semantic;
static void* program;
static void* owned_stage;
struct Pair {void* object;void* control;};
static thread_local Pair native_backdrop{}, texture_input{};
static thread_local void* native_state;
extern "C" void mi_home_runtime_hook();
extern "C" {__attribute__((visibility("hidden"))) void* mi_home_runtime_original=nullptr;}
template<class T> static T& at(void* p,size_t n){return *reinterpret_cast<T*>(static_cast<unsigned char*>(p)+n);}
static void* zero(size_t n){return calloc(1,n);}
static void log(const char* event){__android_log_print(ANDROID_LOG_INFO,"LiquidTabHomeKyant","%s",event);}
static uint16_t field(unsigned char* t,int index){auto* v=t-*reinterpret_cast<int32_t*>(t);int o=4+index*2;return o<*reinterpret_cast<uint16_t*>(v)?*reinterpret_cast<uint16_t*>(v+o):0;}
static unsigned char* indirect(unsigned char* t,int index){int o=field(t,index);if(!o)return nullptr;auto* p=t+o;return p+*reinterpret_cast<uint32_t*>(p);}
static int find_engine(dl_phdr_info* info,size_t,void*){
 if(info->dlpi_name&&strstr(info->dlpi_name,"/libapp_launcher.so")){rust=info->dlpi_addr;++rust_matches;}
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
 void* original;void* filter;void* composed_filter;float* uniforms;
 uint64_t layer;int owner;bool dock,shape_ready,search,interaction,menu;
 float local_width,local_height;home_shape::Radii radii;
 bool offscreen,full_scene,live;void* canvas;uint64_t used;Pair runtime_owner,composed_owner;Pair canonical;Pair offscreen_input;float input_matrix[16];
 uint32_t widget_token;float clip_rect[4];home_shape::Radii clip_raw;bool clip_bound;
 float widget_intrinsic[2];float widget_anchor[4];float scene_frame[4],scene_scale;float frame[4],owner_bounds[4],world[4],world_scale,world_radius[4],optical_scale;

};
struct SceneChecks {uint64_t owned_calls,owned_false,owned_true,last_flags,last_window,other_calls;};static SceneChecks scene_checks;
extern "C" {__attribute__((visibility("hidden"))) void* mi_home_readback_original=nullptr;}
extern "C" __attribute__((visibility("hidden"))) bool mi_home_observe_native_readback(void* filter){
 bool native=reinterpret_cast<bool(*)(void*)>(mi_home_readback_original)(filter);
 if(enabled&&filter&&at<uintptr_t>(filter,0)==engine+kVtGlassFilter&&filter_role&&filter_role(filter)==1){
  __atomic_add_fetch(&scene_checks.owned_calls,1,__ATOMIC_RELAXED);__atomic_add_fetch(native?&scene_checks.owned_true:&scene_checks.owned_false,1,__ATOMIC_RELAXED);
  __atomic_store_n(&scene_checks.last_flags,at<uint32_t>(filter,52),__ATOMIC_RELAXED);__atomic_store_n(&scene_checks.last_window,at<uint8_t>(filter,56),__ATOMIC_RELAXED);
  return native;
 }else __atomic_add_fetch(&scene_checks.other_calls,1,__ATOMIC_RELAXED);
 return native;
}
static thread_local Material cache[128]{};
static thread_local unsigned cache_size;static thread_local uint64_t cache_clock;
static uint64_t cache_recycles,cache_rejections;
struct SurfaceRow{uint64_t layer;unsigned stage;int owner;unsigned role,flags;float x,y,w,h;};struct SurfaceTrace{uint64_t count;SurfaceRow rows[128];};static volatile SurfaceTrace surface_trace;
struct NativeOverlayTrace{uint64_t owned,glass,other,same_live_original;};static volatile NativeOverlayTrace overlay_trace;
struct RuntimeTrace{uint64_t calls,own_stage,selected,full_scene,snapshots,snapshot_selected;unsigned choose_tid,input_tid;};static volatile RuntimeTrace runtime_trace;
struct WidgetStageBinding{void*uniforms;uint64_t layer;uint32_t token;float snapshot[16];};
static WidgetStageBinding widget_stage_bindings[256];static unsigned widget_stage_next;static uint32_t widget_token_next;
static pthread_mutex_t widget_stage_mutex=PTHREAD_MUTEX_INITIALIZER;
static void widget_unbind(void*u,uint32_t token){pthread_mutex_lock(&widget_stage_mutex);for(auto&b:widget_stage_bindings)if(b.uniforms==u||(token&&b.token==token))b={};pthread_mutex_unlock(&widget_stage_mutex);}
static uint64_t moving_hits;
struct RevealStats{uint64_t matched,no_clip,rendered;};static volatile RevealStats reveal_stats;
struct MenuPaintRow{uint64_t layer;float x,y,w,h,radius,scale;unsigned classic,full_scene;};
struct MenuPaintTrace{uint64_t count;MenuPaintRow rows[128];};static volatile MenuPaintTrace menu_paint_trace;
struct MenuOpticsTrace{uint64_t count;float rows[128][8];};static volatile MenuOpticsTrace optics_trace;
struct MappingRow{uint64_t layer;float values[22];};struct MappingTrace{uint64_t count;MappingRow rows[128];};static volatile MappingTrace mapping_trace;
struct FilterQualityRow {uint64_t vt,layer;float sx,sy,rect[4];};static struct {uint64_t count;FilterQualityRow rows[256];} filter_quality;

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
static thread_local uint64_t source_frame_id;
static thread_local float source_owner_frame[4],source_glass_frame[4],source_frame_scale;
static bool equal_bounds(const float*a,const float*b){for(unsigned i=0;i<4;i++)if(fabsf(a[i]-b[i])>2)return false;return true;}

extern "C" void mi_home_copy_native_filter(Pair*,void*,uintptr_t);
extern "C" void mi_home_make_menu_blur(Pair*,uintptr_t,float,float);
static bool make_material(Material& result,void* original){
 void* native_blur=find_blur(original);if(!native_blur&&!result.menu)return false;
 void* data=zero(kHomeUniformBytes),*meta=zero(48),*samplers=zero(32),*shader=zero(96),*holder=zero(72);
 if(!data||!meta||!samplers||!shader||!holder)return false;
 at<void*>(meta,32)=data;at<uint64_t>(meta,40)=kHomeUniformBytes;
 at<void*>(shader,48)=program;at<void*>(shader,56)=meta;
 at<void*>(shader,64)=samplers;
 at<unsigned char*>(shader,72)=static_cast<unsigned char*>(samplers)+32;
 at<unsigned char*>(shader,80)=static_cast<unsigned char*>(samplers)+32;
 reinterpret_cast<void(*)(void*,void*)>(engine+kEngineInitShader)(holder,shader);
 void* runtime=at<void*>(holder,48);
 if(!runtime||at<uintptr_t>(runtime,0)!=engine+kVtRuntimeFilter)return false;
 float* uniforms=at<float*>(at<void*>(runtime,72),0);
 if(!uniforms)return false;
 uniforms[kHome_canvasSize]=semantic.viewport[0];uniforms[kHome_canvasSize+1]=semantic.viewport[1];
 uniforms[kHome_depthEffect]=.2f;uniforms[kHome_tintStrength]=.08f;uniforms[kHome_nativeClipInfo+3]=-1;
 result.runtime_owner=at<Pair>(holder,48);
 result.original=original;result.filter=runtime;result.uniforms=uniforms;
 if(result.menu&&native_blur&&at<uintptr_t>(original,0)!=engine+kVtGlassFilter){
  void* input=find_blur(original);if(!input)return false;
  Pair retained{};
  if(at<uintptr_t>(input,0)==engine+kVtClassicBlurRect){
   float sx=at<float>(input,40),sy=at<float>(input,44);
   if(!isfinite(sx)||!isfinite(sy)||sx<0||sy<0)return false;
   // The reveal Classic has tint/color stages. Keep only a native Gaussian,
   // with exactly its animated sigma; zero needs no native inner filter.
   if(sx>=.000244140625f||sy>=.000244140625f){mi_home_make_menu_blur(&retained,engine+kNativeMenuBlurMake,sx,sy);if(!retained.object||!retained.control||at<uintptr_t>(retained.object,0)!=engine+kVtBlurFilter)return false;}
  }else {uintptr_t shared=reinterpret_cast<uintptr_t>(at<void*>(at<void*>(input,0),16));mi_home_copy_native_filter(&retained,input,shared);}
  if(retained.object){
  alignas(16) unsigned char outer[72]{},inner[72]{},combined[72]{};
  at<Pair>(outer,48)=at<Pair>(holder,48);at<Pair>(inner,48)=retained;
  reinterpret_cast<void(*)(void*,void*,void*)>(engine+kEngineInitCompose)(combined,outer,inner);
  result.composed_owner=at<Pair>(combined,48);result.composed_filter=result.composed_owner.object;
  if(retained.control)reinterpret_cast<void(*)(void*)>(engine+kEngineReleaseTexture)(&retained);
  if(!result.composed_filter||at<uintptr_t>(result.composed_filter,0)!=engine+kVtComposeFilter)return false;
  }

 }

 if(at<uintptr_t>(original,0)==engine+kVtGlassFilter&&!result.dock&&!result.search)
  mi_home_copy_native_filter(&result.canonical,original,engine+kNativeGlassShared);
 free(data);free(meta);free(samplers);free(shader);free(holder);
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
struct Radius2 {float x,y;};
struct Radius4 {float tl,tr,br,bl;};
struct ClipRecord {
 void* canvas;float x,y,w,h,local_w,local_h,scale;Radius4 radii;
 home_shape::Radii raw_radii;bool super;Rect4 local_rect;
};
static thread_local ClipRecord clips[32]{};static thread_local unsigned clip_tick;
static uint64_t (*curve_generation)();static int (*curve_matches)(const home_menu_curve::Clip*);static uint64_t (*shortcut_scene_active)();static bool curve_ready;
struct MenuCurveTrace {uint64_t checks,converted,cached,rejected,inactive;struct Row{uint64_t generation;float left,top,width,height,scale,before,after;unsigned operation;}rows[128];};static MenuCurveTrace menu_curve_trace;
struct ContinuousGeometry {uintptr_t vtable;home_shape::Rect rect;home_shape::Radii radii;};
static_assert(sizeof(ContinuousGeometry)==kMenuContinuousGeometrySize&&offsetof(ContinuousGeometry,rect)==kMenuContinuousRectOffset&&offsetof(ContinuousGeometry,radii)==kMenuContinuousRadiiOffset);
static thread_local ContinuousGeometry curve_geometries[32];static thread_local unsigned curve_geometry_tick;
static thread_local ContinuousGeometry dock_geometries[32];static thread_local unsigned dock_geometry_tick;
struct DockClipTrace{uint64_t checked,owned,ambiguous;float percent,radius;};static DockClipTrace dock_clip_trace;
static bool owned_menu_clip(const home_menu_curve::Clip&clip){
 if(!curve_ready||!shortcut_scene_active||!shortcut_scene_active()){++menu_curve_trace.inactive;return false;}
 uint64_t generation=curve_generation();if(!generation)return false;++menu_curve_trace.checks;
 struct Entry {uint64_t generation;home_menu_curve::Clip clip;bool result;};static thread_local Entry entries[16]{};static thread_local unsigned tick;
 for(const auto&e:entries)if(e.generation==generation&&!memcmp(&e.clip,&clip,sizeof(clip))){++menu_curve_trace.cached;return e.result;}
 bool match=curve_matches(&clip)==1;entries[tick++&15]={generation,clip,match};if(!match)++menu_curve_trace.rejected;return match;
}

static void* continuous_geometry(const Rect4&rect,const home_shape::Radii&raw,const home_menu_curve::Clip&clip,unsigned operation){
 auto&replacement=curve_geometries[curve_geometry_tick++&31];replacement={engine+kMenuContinuousVtable,{rect.left,rect.top,rect.right,rect.bottom},raw};
 auto&r=menu_curve_trace.rows[menu_curve_trace.converted++&127];r={curve_generation(),float(clip.left),float(clip.top),float(clip.width),float(clip.height),float(clip.scale),raw.tl.x,replacement.radii.tl.x,operation};return &replacement;
}
extern "C" __attribute__((visibility("hidden"))) void* mi_home_prepare_clip(void* canvas,void* geometry,unsigned operation){
 if(!enabled||!geometry)return geometry;
 uintptr_t vt=at<uintptr_t>(geometry,0);bool super=vt==engine+kVtRoundSuperellipse;
 if(!super&&vt!=engine+kVtRoundRect&&vt!=engine+kVtFillRoundRect)return geometry;
 float m[16];if(!matrix(canvas,m))return geometry;
 Rect4 rect=reinterpret_cast<Rect4(*)(void*)>(engine+kEngineGeoRect)(geometry);
 float scale=hypotf(m[0],m[1]);if(!isfinite(scale)||scale<.01f)return geometry;
 // Only axis aligned paint transforms are supported by this contour mapping.
 if(fabsf(m[1])>.001f||fabsf(m[4])>.001f||fabsf(m[5]-scale)>.001f||m[0]<0)return geometry;
 // The native dispatcher uses a path-backed FillRoundRect for ordinary
 // menu corners; its capsule optimization alone uses RoundRectGeometry.
 // Read the actual PathSource, not the unrelated base-class optional fields.
 if(vt==engine+kVtFillRoundRect&&curve_ready&&shortcut_scene_active()){
  auto*source=static_cast<unsigned char*>(geometry)+kMenuContinuousFillSourceOffset;
  if(at<uintptr_t>(source,0)==engine+kMenuContinuousPathVtable){
   Rect4 bounds=reinterpret_cast<Rect4(*)(void*)>(engine+kEngineGeoRect)(source);home_shape::Radii original{};
   memcpy(&original,source+kMenuContinuousRadiiOffset,sizeof(original));bool uniform=true;
   const float*values=reinterpret_cast<const float*>(&original);
   for(unsigned i=0;i<8;++i)if(!isfinite(values[i])||values[i]<0||fabsf(values[i]-values[i&1])>.0001f)uniform=false;
   home_menu_curve::Clip clip{m[0]*bounds.left+m[12],m[5]*bounds.top+m[13],(bounds.right-bounds.left)*scale,(bounds.bottom-bounds.top)*scale,scale,original.tl.x,original.tl.y};
   if(uniform&&owned_menu_clip(clip)){geometry=continuous_geometry(bounds,original,clip,operation);super=true;rect=bounds;}
  }
 }
 Radius4 radii;home_shape::Radii raw{};
 if(super){radii=reinterpret_cast<Radius4(*)(void*)>(engine+kEngineGeoRadii4)(geometry);memcpy(&raw,static_cast<unsigned char*>(geometry)+kNativeRadiiOffset,sizeof(raw));}
 else {Radius2 r=reinterpret_cast<Radius2(*)(void*)>(engine+kEngineGeoRadii)(geometry);radii={r.x,r.x,r.x,r.x};raw={{r.x,r.y},{r.x,r.y},{r.x,r.y},{r.x,r.y}};}
 for(float f:reinterpret_cast<const float(&)[8]>(raw))if(!isfinite(f)||f<0)return geometry;

 if(!super&&vt==engine+kVtRoundRect){
  home_menu_curve::Clip clip{m[0]*rect.left+m[12],m[5]*rect.top+m[13],(rect.right-rect.left)*scale,(rect.bottom-rect.top)*scale,scale,raw.tl.x,raw.tl.y};
  if(owned_menu_clip(clip)){
   // Exact native stack layout verified from DlDispatcherBase's producer.
   // Native ClipGeometry consumes it synchronously, just as its own caller does.
   geometry=continuous_geometry(rect,raw,clip,operation);super=true;
  }
 }
 auto& c=clips[clip_tick++%32];
 c={canvas,m[0]*(rect.left+rect.right)/2+m[4]*(rect.top+rect.bottom)/2+m[12],m[1]*(rect.left+rect.right)/2+m[5]*(rect.top+rect.bottom)/2+m[13],(rect.right-rect.left)*scale,(rect.bottom-rect.top)*scale,rect.right-rect.left,rect.bottom-rect.top,scale,{radii.tl*scale,radii.tr*scale,radii.br*scale,radii.bl*scale},raw,super,rect};
 // Native ClipGeometry precedes SaveLayer. Bind its ORIGINAL local shape
 // to a previously verified Dock material on this same canvas. Reject any
 // competing cached owner; no screen-coordinate or class-name guess.
 unsigned percent=__atomic_load_n(&dock_radius_percent,__ATOMIC_ACQUIRE);
 if(percent!=100){
  ++dock_clip_trace.checked;bool dock=false,conflict=false;
  for(unsigned i=0;i<cache_size;i++){
   const auto&v=cache[i];if(!v.clip_bound||v.canvas!=canvas)continue;
   if(memcmp(v.clip_rect,&rect,16)||memcmp(&v.clip_raw,&raw,sizeof(raw)))continue;
   if(v.dock)dock=true;else conflict=true;
  }
  if(dock&&!conflict){
   auto&replacement=dock_geometries[dock_geometry_tick++&31];
   replacement={engine+kMenuContinuousVtable,{rect.left,rect.top,rect.right,rect.bottom},raw};
   float*values=reinterpret_cast<float*>(&replacement.radii);
   float limit=fminf(rect.right-rect.left,rect.bottom-rect.top)*.5f;
   for(unsigned i=0;i<8;i++)values[i]=fminf(values[i]*(percent*.01f),limit);
   ++dock_clip_trace.owned;dock_clip_trace.percent=percent;dock_clip_trace.radius=values[0];
   return &replacement;
  }
  if(dock&&conflict)++dock_clip_trace.ambiguous;
 }
 return geometry;
}
static const ClipRecord* clip_for(void* canvas,float x,float y,float w,float h){
 for(unsigned i=0;i<32&&i<clip_tick;i++){
  const auto& c=clips[(clip_tick-i-1)%32];
  if(c.canvas==canvas&&fabsf(c.w-w)<2&&fabsf(c.h-h)<2&&fabsf(c.x-x)<2&&fabsf(c.y-y)<2)return &c;
 }return nullptr;
}
// These three coverages are actual native SaveLayer inputs/clip limits, not
// guessed screen boxes. A stale clip record can never identify a fullscreen blur.
struct NativeOptionalRect {Rect4 rect;unsigned char has;unsigned char padding[3];};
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
static bool known_folder_material(void*original,const ClipRecord&clip){
 for(unsigned i=0;i<cache_size;i++){const auto&v=cache[i];
  if(v.dock||v.search||v.owner==-16||!v.canonical.object)continue;
  if(reinterpret_cast<bool(*)(void*,void*)>(engine+kNativeGlassEquals)(v.canonical.object,original))return true;
 }return false;
}
static bool source_frame(const ClipRecord& clip,const float*r){
 if(!copy_interactions||!copy_interactions(&interaction)||!interaction.source_id||!interaction.source_active||interaction.density<=0||interaction.density>10)return false;
 const double*a=interaction.anchor;double pw=a[2]-a[0],ph=a[3]-a[1];
 for(unsigned i=0;i<4;i++)if(!isfinite(a[i])||!isfinite(r[i]))return false;
 // The native source wrapper supplies the real widget frame before the first
 // offscreen paint. Its own Glass rectangle is centered horizontally, with
 // caption space below, exactly as for the semantic folder-owner contract.
 double right=pw-r[0]-r[2],bottom=ph-r[1]-r[3];
 if(pw<=0||ph<=0||r[2]<=0||r[3]<=0||r[0]<-.5||r[1]<-.5||right<-.5||bottom<-.5||fabs(r[0]-right)>1||bottom<r[1]-.5||fabs(r[2]-clip.local_w)>.05||fabs(r[3]-clip.local_h)>.05)return false;
 float density=interaction.density;
 for(unsigned i=0;i<4;i++)source_owner_frame[i]=a[i]*density;
 source_glass_frame[0]=(a[0]+r[0]+r[2]/2)*density;source_glass_frame[1]=(a[1]+r[1]+r[3]/2)*density;
 source_glass_frame[2]=r[2]*density;source_glass_frame[3]=r[3]*density;
 source_frame_id=interaction.source_id;source_frame_scale=density;return true;
}
static bool apply_shape(Material& material,const ClipRecord& original){
 ClipRecord adjusted=original;
 if(material.dock){
  unsigned percent=__atomic_load_n(&dock_radius_percent,__ATOMIC_ACQUIRE);
  if(percent!=100){
   float factor=percent*.01f,limit=fminf(original.local_w,original.local_h)*.5f;
   float*raw=reinterpret_cast<float*>(&adjusted.raw_radii);
   for(unsigned i=0;i<8;i++)raw[i]=fminf(raw[i]*factor,limit);
   float*r=reinterpret_cast<float*>(&adjusted.radii);
   for(unsigned i=0;i<4;i++)r[i]=fminf(r[i]*factor,limit*original.scale);
   if(percent==0)adjusted.super=false;
  }
 }
 const ClipRecord&c=adjusted;
 float* u=material.uniforms;
 for(unsigned i=0;i<4;i++)u[kHome_cornerRadii+i]=reinterpret_cast<const float*>(&c.radii)[i];
 u[kHome_nativeClipInfo]=c.super?1:0;u[kHome_nativeClipInfo+2]=c.scale;
 if(!c.super)return true;
 if(!material.shape_ready||material.local_width!=c.local_w||material.local_height!=c.local_h||memcmp(&material.radii,&c.raw_radii,sizeof(c.raw_radii))){
  home_shape::Rect rect{0,0,c.local_w,c.local_h};home_shape::Parameters params{};
  reinterpret_cast<void(*)(void*,const void*,const void*)>(engine+kEngineMakeSuperellipse)(&params,&rect,&c.raw_radii);
  const float* raw=reinterpret_cast<const float*>(&params);
  for(unsigned i=0;i<104;i++)if(!isfinite(raw[i]))return false;
  home_shape::pack(u+kHome_nativeClipParameters,params);u[kHome_nativeClipInfo+1]=params.same?1:0;
  material.local_width=c.local_w;material.local_height=c.local_h;material.radii=c.raw_radii;material.shape_ready=true;
  __android_log_print(ANDROID_LOG_INFO,"LiquidTabHomeKyant","native contour layer=%llu owner=%d local=%.2fx%.2f radius=%.2f n=%.3f same=%u",(unsigned long long)material.layer,material.owner,c.local_w,c.local_h,c.radii.tl,params.quadrants[0].top.n,params.same);
 }
 return true;
}
extern "C" __attribute__((visibility("hidden"))) void* mi_home_choose_filter(void* canvas,void* original,const uint64_t* call_context,const void* layer_bounds){
 if(!enabled||failed||!source_status||!original||!copy_bindings)return original;
 uint64_t source=source_status();if((source&3)!=3||!((source>>8)&0xffffff))return original;
 const uintptr_t vt=at<uintptr_t>(original,0);
 if(vt==engine+kVtBlurFilter||vt==engine+kVtClassicBlurRect||vt==engine+kVtBlurRect||vt==engine+kVtComposeFilter){auto*leaf=find_blur(original);if(leaf){auto&r=filter_quality.rows[filter_quality.count++&255];r.vt=vt-engine;r.layer=call_context[2];r.sx=at<float>(leaf,40);r.sy=at<float>(leaf,44);memcpy(r.rect,static_cast<unsigned char*>(original)+8,16);}}
 bool glass=vt==engine+kVtGlassFilter;volatile SurfaceRow*trace=nullptr;
 if(glass){runtime_trace.choose_tid=gettid();auto index=surface_trace.count++&127;trace=&surface_trace.rows[index];trace->layer=call_context[2];trace->stage=1;trace->owner=0;trace->role=0;trace->flags=0;}
 unsigned scoped_role=!glass&&filter_role?filter_role(original):0;
 bool classic=vt==engine+kVtClassicBlurRect&&scoped_role==4; // Menu reveal only; other Classic passes stay native.
 if(classic)++reveal_stats.matched;
 bool composed=vt==engine+kVtComposeFilter;
 if(!glass&&!classic&&!composed)return original;
 if(!copy_bindings(&semantic))return original;if(trace)trace->stage=2;
 float m[16];if(!matrix(canvas,m))return original;
 float scale=hypotf(m[0],m[1]);if(!isfinite(scale)||scale<.01f)return original;
 if(trace)trace->stage=3;
 bool interaction_ready=!glass&&copy_interactions&&copy_interactions(&interaction);
 const ClipRecord* clip=nullptr;float x,y,width,height;
 if(glass){
  const float* r=&at<float>(original,8);for(int i=0;i<4;i++)if(!isfinite(r[i]))return original;
  if(r[2]<=0||r[3]<=0)return original;
  x=m[0]*(r[0]+r[2]/2)+m[4]*(r[1]+r[3]/2)+m[12];y=m[1]*(r[0]+r[2]/2)+m[5]*(r[1]+r[3]/2)+m[13];
  width=r[2]*scale;height=r[3]*scale;clip=clip_for(canvas,x,y,width,height);
 }else{
  clip=interaction_clip(canvas,m,layer_bounds,classic,original,scoped_role==4);if(!clip){if(classic)++reveal_stats.no_clip;static thread_local uint64_t seen[16]{};static thread_local unsigned n;uint64_t id=call_context[2];bool known=false;for(unsigned i=0;i<n;i++)known|=seen[i]==id;
   if(classic&&!known&&n<16){seen[n++]=id;const double*r=&at<double>(original,kClassicClipRect);__android_log_print(ANDROID_LOG_INFO,"LiquidTabHomeKyant","unmatched classic layer=%llu rect=%.2f,%.2f,%.2f,%.2f",(unsigned long long)id,r[0],r[1],r[2],r[3]);}return original;}
  x=clip->x;y=clip->y;width=clip->w;height=clip->h;
 }
 if(trace){trace->stage=4;trace->x=x;trace->y=y;trace->w=width;trace->h=height;}
 uint64_t layer_id=call_context[3]==1?call_context[2]:0;if(!layer_id)return original;
 Material* material=nullptr;
 for(unsigned i=0;i<cache_size;i++)if(cache[i].layer==layer_id){material=&cache[i];break;}
 if(material&&material->owner==-16&&!__atomic_load_n(&widget_glass_enabled,__ATOMIC_ACQUIRE))return original;
 if(!material){
  if(!clip)return original;
  int owner_id=-1;bool dock=false,search=false,menu=false,transient=false;
  unsigned role=glass&&filter_role?filter_role(original):scoped_role;
  if(role==16&&!__atomic_load_n(&widget_glass_enabled,__ATOMIC_ACQUIRE))return original;
  if(glass&&role==8&&semantic.has_hotseat){dock=true;owner_id=semantic.hotseat.id;}
  if(owner_id==-1&&glass&&semantic.has_hotseat){
   const float* b=semantic.hotseat.bounds;float bw=b[2]-b[0],bh=b[3]-b[1];
   dock=width>bw*.85f&&width<bw*1.05f&&fabsf(height-bh)<16*scale&&fabsf(x-(b[0]+b[2])/2)<12*scale&&fabsf(y-(b[1]+b[3])/2)<12*scale;
   if(dock)owner_id=semantic.hotseat.id;
  }
  if(trace)trace->role=role;
  if(owner_id==-1&&role==2){owner_id=-2;search=true;}
  if(owner_id==-1&&role==4){owner_id=-4;menu=true;transient=true;}
  if(owner_id==-1&&glass&&role==16)owner_id=-16; // Typed widget background only; native content/input remain untouched.
  bool offscreen=false;
  if(owner_id==-1&&glass&&clip&&source_frame(*clip,&at<float>(original,8))){owner_id=-5;transient=true;offscreen=true;interaction_ready=true;}
  if(owner_id==-1&&glass&&(role==1||known_folder_material(original,*clip)))owner_id=-6;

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
  bool fresh=cache_size<128;unsigned slot=cache_size;
  if(!fresh){slot=128;uint64_t oldest=~uint64_t(0);for(unsigned i=0;i<128;i++)if(!cache[i].live&&cache[i].used<oldest){oldest=cache[i].used;slot=i;}
   if(slot==128){++cache_rejections;return original;}
   auto&old=cache[slot];widget_unbind(old.uniforms,old.widget_token);for(Pair*q:{&old.composed_owner,&old.runtime_owner,&old.canonical,&old.offscreen_input})if(q->control)reinterpret_cast<void(*)(void*)>(engine+kEngineReleaseTexture)(q);
   old={};++cache_recycles;
  }
  material=&cache[slot];material->layer=layer_id;material->owner=owner_id;material->dock=dock;material->search=search;material->interaction=transient||!glass;material->menu=menu;material->offscreen=offscreen;material->full_scene=home_folder_source::full_scene(dock,search,material->interaction)||owner_id==-16;
  if(owner_id==-16){auto next=__atomic_add_fetch(&widget_token_next,1,__ATOMIC_RELAXED);if(next>16777215)return original;material->widget_token=next;}
  if(!make_material(*material,original)){log("material allocation rejected");return original;}
  if(fresh)++cache_size;
  __android_log_print(ANDROID_LOG_INFO,"LiquidTabHomeKyant","owned live semantic layer=%llu owner=%d dock=%d bounds=%.1f,%.1f %.1fx%.1f epoch=%llu interaction=%u menu=%u source=%llu",(unsigned long long)layer_id,owner_id,dock,x,y,width,height,(unsigned long long)semantic.epoch,material->interaction,material->menu,(unsigned long long)(interaction_ready?interaction.source_id:0));
 }else __atomic_add_fetch(&moving_hits,1,__ATOMIC_RELAXED);
 if(glass&&material->offscreen){
  if(copy_interactions&&copy_interactions(&interaction)&&!interaction.source_active){material->offscreen=false;material->interaction=false;material->owner=-6;}
  int rebound=-1;
  for(unsigned i=0;i<semantic.count;i++)if(folder_contains(semantic.folders[i],x,y,width,height,2*scale)){
   if(rebound!=-1){rebound=-2;break;}rebound=semantic.folders[i].id;
  }
  if(rebound>=0&&!interaction.source_active){material->owner=rebound;material->offscreen=false;material->interaction=false;}
 }
 material->full_scene=home_folder_source::full_scene(material->dock,material->search,material->interaction)||material->owner==-16;
 if(trace){trace->stage=5;trace->owner=material->owner;trace->flags=(material->dock?1:0)|(material->search?2:0)|(material->menu?4:0)|(material->full_scene?8:0);}
 material->scene_frame[0]=x;material->scene_frame[1]=y;material->scene_frame[2]=width;material->scene_frame[3]=height;material->scene_scale=scale;
 material->canvas=canvas;material->live=true;material->used=++cache_clock;
 if(clip){memcpy(material->clip_rect,&clip->local_rect,16);material->clip_raw=clip->raw_radii;material->clip_bound=true;}
 if(clip&&!apply_shape(*material,*clip))return original;
 if(!material->shape_ready&&material->uniforms[kHome_cornerRadii]==0&&!material->dock)return original;
 if(trace)trace->stage=6;
 void* context=at<void*>(canvas,0);
 void* owner=context?at<void*>(context,0):nullptr;
 void* bridge=owner?at<void*>(owner,8):nullptr;
 void* state=bridge?at<void*>(bridge,16):nullptr;
 if(!state)return original;
 if(at<void*>(state,0x28)&&at<void*>(state,0x60))reinterpret_cast<void(*)(void*)>(engine+kEngineConsumeBackdrop)(state);
 Pair texture=at<Pair>(state,0);
 if(!texture.object||!texture.control)return original;
 if(!native_state)__android_log_print(ANDROID_LOG_INFO,"LiquidTabHomeKyant","native PassBlur GPU texture available: state=%p texture=%p",state,texture.object);
 native_backdrop=texture;native_state=state;
 uint64_t generation=at<uint64_t>(state,24);
 if(generation!=last_generation){last_generation=generation;__atomic_add_fetch(&source_updates,1,__ATOMIC_RELAXED);__atomic_store_n(&source_generation,generation,__ATOMIC_RELAXED);}
 material->frame[0]=x;material->frame[1]=y;material->frame[2]=width;material->frame[3]=height;
 if(!material->interaction&&!material->dock&&!material->search)for(unsigned i=0;i<semantic.count;i++)if(semantic.folders[i].id==material->owner)memcpy(material->owner_bounds,semantic.folders[i].bounds,16);
 {auto tint=__atomic_load_n(&menu_tint_packed,__ATOMIC_ACQUIRE);material->uniforms[kHome_tintStrength]=home_menu_tint::uniform(material->menu,tint);}
// Dock must mask its entire optical output with the configured contour.
 // Mode 0 relies on the vendor clip and only changes refraction/rim.
 material->uniforms[kHome_sceneFlags]=material->full_scene?3:2;
 material->world_scale=clip?clip->scale:scale;
 material->uniforms[kHome_lensSize]=width; material->uniforms[kHome_lensSize+1]=height;
 material->uniforms[kHome_offset]=-(x-width/2); material->uniforms[kHome_offset+1]=-(y-height/2);
 material->uniforms[kHome_canvasSize]=semantic.viewport[0];material->uniforms[kHome_canvasSize+1]=semantic.viewport[1];
 material->widget_anchor[0]=material->widget_anchor[1]=1;material->widget_anchor[2]=material->widget_anchor[3]=0;
 // Only sampling changes during the native image-capture call. Shape, size,
 // native cached foreground and all Hero/animation ownership remain original.
 if(widget_snapshot_ready&&material->owner==-16){
  home_widget_snapshot::Frame frame{x,y,width,height};float mapping[4]{};bool mapped=false;
  pthread_mutex_lock(&widget_anchor_mutex);widget_anchors.viewport(semantic.viewport[0],semantic.viewport[1]);
  float local_width=at<float>(original,16),local_height=at<float>(original,20);material->widget_intrinsic[0]=local_width;material->widget_intrinsic[1]=local_height;
  if(widget_snapshot_depth)mapped=widget_anchors.lookup(layer_id,frame,local_width,local_height,mapping);else widget_anchors.observe(layer_id,frame,local_width,local_height);
  pthread_mutex_unlock(&widget_anchor_mutex);
  if(widget_snapshot_depth){__atomic_add_fetch(&widget_capture_trace.draws,1,__ATOMIC_RELAXED);
   if(mapped){
    pthread_mutex_lock(&widget_anchor_mutex);auto&link=widget_capture_links[widget_capture_link_count++&63];link={widget_capture_dl,layer_id,widget_capture_width,widget_capture_height};memcpy(link.sample,mapping,16);pthread_mutex_unlock(&widget_anchor_mutex);
    memcpy(material->widget_anchor,mapping,16);material->uniforms[kHome_sceneFlags]=4;memcpy(material->uniforms+kHome_sceneToDesktop,mapping,16);auto index=__atomic_fetch_add(&widget_capture_trace.mapped,1,__ATOMIC_RELAXED);auto&r=widget_capture_trace.rows[index&31];r.layer=layer_id;memcpy(r.capture,&frame,16);memcpy(r.map,mapping,16);}
   else __atomic_add_fetch(&widget_capture_trace.missing,1,__ATOMIC_RELAXED);
  }
 }

 float optical_scale=material->interaction&&clip?clip->scale:scale;
 material->uniforms[kHome_refractionHeight]=material->search?fminf(18*optical_scale,height*.22f):18*optical_scale;
 material->uniforms[kHome_refractionAmount]=glass_amount(material->search?-fminf(20*optical_scale,height*.25f):-20*optical_scale,material->dock,material->search,material->menu);
 memcpy(material->world,material->frame,16);material->optical_scale=optical_scale;
 for(unsigned i=0;i<4;i++)material->world_radius[i]=material->uniforms[kHome_cornerRadii+i];
 if(glass)memcpy(static_cast<unsigned char*>(material->filter)+8,static_cast<unsigned char*>(original)+8,32);
 else{
  // Classic/compose filters do not carry the Glass ABI's mutable XYWH fields.
  // Supply the exact native clip rectangle in this SaveLayer's local space.
  float* bounds=&at<float>(material->filter,8);
  bounds[0]=(x-width/2-m[12])/m[0];bounds[1]=(y-height/2-m[13])/m[5];bounds[2]=width/m[0];bounds[3]=height/m[5];
 }
 if(material->owner==-16)home_widget_identity::write(material->uniforms+kHome_nativeClipParameters,material->widget_token);
 if(trace)trace->stage=8;
 if(classic)++reveal_stats.rendered;
 if(material->menu){auto&r=menu_paint_trace.rows[menu_paint_trace.count++&127];r.layer=layer_id;r.x=x;r.y=y;r.w=width;r.h=height;r.radius=material->uniforms[kHome_cornerRadii];r.scale=material->world_scale;r.classic=classic;r.full_scene=material->full_scene;}
 __atomic_add_fetch(&paints,1,__ATOMIC_RELAXED);
 if(material->composed_filter){memcpy(static_cast<unsigned char*>(material->composed_filter)+8,static_cast<unsigned char*>(material->filter)+8,32);return material->composed_filter;}
 return material->filter;
}
extern "C" __attribute__((visibility("hidden"))) int mi_home_skip_native_material(void* filter,void*canvas){
 if(!enabled||failed||!filter)return 0;
 for(unsigned i=0;i<cache_size;i++)if(cache[i].filter==filter||cache[i].composed_filter==filter){++overlay_trace.owned;return 1;}
 if(at<uintptr_t>(filter,0)==engine+kVtGlassFilter){++overlay_trace.glass;for(unsigned i=0;i<cache_size;i++)if(cache[i].canvas==canvas&&cache[i].live&&cache[i].original==filter)++overlay_trace.same_live_original;}else ++overlay_trace.other;
 return 0;
}
static Material* contents_material(void*self){
 void*v=at<void*>(self,0x2a8);if(!v)return nullptr;void*data=at<void*>(v,0);
 for(unsigned i=0;i<cache_size;i++)if(cache[i].uniforms==data)return &cache[i];
 if(data){uint32_t token=home_widget_identity::read(static_cast<float*>(data)+kHome_nativeClipParameters);
  if(token)for(unsigned i=0;i<cache_size;i++)if(cache[i].owner==-16&&cache[i].widget_token==token){
   // Borrow state only. The cloned vector is owned by native Contents; this
   // temporary view never releases or allocates any material/texture owner.
   static thread_local Material copy;copy=cache[i];copy.uniforms=static_cast<float*>(data);return &copy;
  }
 }
 return nullptr;
}
extern "C" void mi_home_runtime_snapshot_hook();
extern "C" {__attribute__((visibility("hidden"))) void* mi_home_runtime_snapshot_original=nullptr;}
extern "C" __attribute__((visibility("hidden"))) void mi_home_runtime_snapshot(void*self,void*snapshot,const void*entity){
 if(!enabled||failed||at<void*>(self,0x298)!=owned_stage)return;++runtime_trace.snapshots;
 Material*v=contents_material(self);if(v)++runtime_trace.snapshot_selected;
 if(v&&v->owner==-16&&at<unsigned char>(snapshot,136)==1){
  auto&r=widget_runtime_snapshots.rows[widget_runtime_snapshots.count++&63];r.layer=v->layer;r.depth=widget_snapshot_depth;
  memcpy(r.values,&at<float>(snapshot,16),64);memcpy(r.values+16,entity,64);memcpy(r.values+32,v->scene_frame,16);
  memcpy(r.values+36,v->uniforms+kHome_canvasSize,8);memcpy(r.values+38,v->uniforms+kHome_lensSize,8);memcpy(r.values+40,v->uniforms+kHome_offset,8);r.values[42]=v->uniforms[kHome_sceneFlags];r.values[43]=v->scene_scale;
 }
 if(v&&v->owner==-16&&!v->full_scene&&at<unsigned char>(snapshot,136)==1){
  home_widget_runtime::Mapping mapping{};const float*sm=&at<float>(snapshot,16);
  if(home_widget_runtime::resolve(v->scene_frame,sm,v->widget_anchor,mapping)){
   float*u=v->uniforms;u[kHome_sceneFlags]=4;memcpy(u+kHome_sceneToDesktop,mapping.sample,16);
   if(widget_snapshot_depth){pthread_mutex_lock(&widget_anchor_mutex);for(auto&link:widget_capture_links)if(link.dl==widget_capture_dl&&link.layer==v->layer)memcpy(link.sample,mapping.sample,16);pthread_mutex_unlock(&widget_anchor_mutex);}
   memcpy(u+kHome_offset,mapping.offset,8);memcpy(u+kHome_lensSize,mapping.lens,8);
   u[kHome_nativeClipInfo+2]=v->scene_scale*mapping.scale;
   for(unsigned i=0;i<4;i++)u[kHome_cornerRadii+i]=v->world_radius[i]*v->scene_scale/v->world_scale*mapping.scale;
   u[kHome_refractionHeight]=18*v->scene_scale*mapping.scale;u[kHome_refractionAmount]=glass_amount(-20*v->scene_scale*mapping.scale,false,false,false);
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
 if(!v||!v->full_scene||at<unsigned char>(snapshot,136)!=1)return;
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
 if(v->menu){auto &r=quality_trace.rows[quality_trace.count++&255];r={v->layer,1,(uint32_t)size.w,(uint32_t)size.h,0,0,m[0],m[5],em[0],em[5]};if(native_backdrop.object){auto ws=reinterpret_cast<Size(*)(void*)>(at<void*>(at<void*>(native_backdrop.object,0),0x28))(native_backdrop.object);r.wall_width=ws.w;r.wall_height=ws.h;}}

 if(size.w<1||size.h<1||sx<=0||fabsf(sx-sy)>.001f||fabsf(m[1])>.001f||fabsf(m[4])>.001f)return;
 const float*frame=v->scene_frame;float optical=v->scene_scale;
 float*u=v->uniforms;
 u[kHome_sceneFlags]=3;
 u[kHome_sceneToDesktop]=sx;u[kHome_sceneToDesktop+1]=sy;u[kHome_sceneToDesktop+2]=m[12];u[kHome_sceneToDesktop+3]=m[13];


 auto get_y=at<void*>(at<void*>(t.object,0),0x38);float y_scale=reinterpret_cast<float(*)(void*)>(get_y)(t.object);if(y_scale!=1&&y_scale!=-1)return;u[kHome_nativeClipInfo+3]=y_scale;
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
 u[kHome_refractionHeight]=18*optical/sx;u[kHome_refractionAmount]=glass_amount(-20*optical/sx,v->dock,v->search,v->menu);
 if(v->owner==-16){
  pthread_mutex_lock(&widget_stage_mutex);unsigned slot=256;for(unsigned i=0;i<256;i++)if(widget_stage_bindings[i].uniforms==u){slot=i;break;}
  if(slot==256)slot=widget_stage_next++&255;auto&b=widget_stage_bindings[slot];b.uniforms=u;b.layer=v->layer;b.token=v->widget_token;memcpy(b.snapshot,sm,64);pthread_mutex_unlock(&widget_stage_mutex);
 }

 if(v->menu){auto&r=mapping_trace.rows[mapping_trace.count++&127];r.layer=v->layer;unsigned n=0;r.values[n++]=size.w;r.values[n++]=size.h;for(unsigned i=0;i<4;i++)r.values[n++]=frame[i];for(unsigned i:{0u,5u,12u,13u})r.values[n++]=sm[i];for(unsigned i:{0u,5u,12u,13u})r.values[n++]=em[i];for(unsigned i:{0u,5u,12u,13u})r.values[n++]=m[i];r.values[n++]=u[kHome_offset];r.values[n++]=u[kHome_offset+1];r.values[n++]=u[kHome_lensSize];r.values[n++]=u[kHome_lensSize+1];}
 static unsigned logs;if(logs++<40)__android_log_print(ANDROID_LOG_INFO,"LiquidTabHomeKyant","menu native scene snapshot layer=%llu texture=%ldx%ld transform=%.3f,%.3f,%.2f,%.2f yscale=%.0f",(unsigned long long)v->layer,size.w,size.h,sx,sy,m[12],m[13],y_scale);
}
extern "C" __attribute__((visibility("hidden"))) void* mi_home_runtime_inputs(void* self,void* original){
 ++runtime_trace.calls;runtime_trace.input_tid=gettid();if(at<void*>(self,0x298)==owned_stage)++runtime_trace.own_stage;
 if(!enabled||failed||at<void*>(self,0x298)!=owned_stage||!native_backdrop.object||!native_backdrop.control)return original;
 Material* selected=contents_material(self);if(selected){++runtime_trace.selected;if(selected->full_scene)++runtime_trace.full_scene;}
 void* descriptors=at<void*>(self,0x2b8);uintptr_t length=reinterpret_cast<uintptr_t>(at<void*>(self,0x2c0))-reinterpret_cast<uintptr_t>(descriptors);
 if(!selected||!descriptors||length!=80)return original;
 Pair& background=at<Pair>(descriptors,64);
 if(background.object!=native_backdrop.object){__atomic_add_fetch(reinterpret_cast<int64_t*>(native_backdrop.control)+1,1,__ATOMIC_RELAXED);if(background.control)reinterpret_cast<void(*)(void*)>(engine+kEngineReleaseTexture)(&background);background=native_backdrop;}
 at<uint16_t>(descriptors,40)=0x101;
 selected->uniforms[kHome_desktopSize]=semantic.viewport[0];selected->uniforms[kHome_desktopSize+1]=semantic.viewport[1];
 auto ys=at<void*>(at<void*>(native_backdrop.object,0),0x38);selected->uniforms[kHome_sceneFlags+1]=reinterpret_cast<float(*)(void*)>(ys)(native_backdrop.object);

 if(selected&&selected->full_scene){
  void*samplers=at<void*>(self,0x2b8);if(samplers)at<uint16_t>(samplers,0)=0x101;return original;
 }
 if(!texture_input.object){
  Pair copy=native_backdrop;
  __atomic_add_fetch(reinterpret_cast<int64_t*>(copy.control)+1,1,__ATOMIC_RELAXED);
  float identity[16]{};for(int i=0;i<4;i++)identity[i*5]=1;
  struct TextureSize{long width,height;};
  void* get_size=at<void*>(at<void*>(native_backdrop.object,0),0x28);
  TextureSize size=reinterpret_cast<TextureSize(*)(void*)>(get_size)(native_backdrop.object);
  if(size.width<1||size.height<1||size.width>16384||size.height>16384){failed=true;return original;}
  identity[0]=semantic.viewport[0]/size.width;identity[5]=semantic.viewport[1]/size.height;
  __android_log_print(ANDROID_LOG_INFO,"LiquidTabHomeKyant","live wallpaper texture=%ldx%ld mapping=%.2f,%.2f",size.width,size.height,identity[0],identity[5]);
  reinterpret_cast<void(*)(void*,void*,void*)>(engine+kEngineMakeTextureInput)(&texture_input,&copy,identity);
  if(!texture_input.object){failed=true;return original;}
  log("owned Kyant shader connected to native wallpaper GPU texture");
 }
 Pair& bound=at<Pair>(texture_input.object,8);
 if(bound.object!=native_backdrop.object){
  __atomic_add_fetch(reinterpret_cast<int64_t*>(native_backdrop.control)+1,1,__ATOMIC_RELAXED);
  reinterpret_cast<void(*)(void*)>(engine+kEngineReleaseTexture)(&bound);
  bound=native_backdrop;
  struct TextureSize{long width,height;};
  void* get_size=at<void*>(at<void*>(native_backdrop.object,0),0x28);
  TextureSize size=reinterpret_cast<TextureSize(*)(void*)>(get_size)(native_backdrop.object);
  if(size.width<1||size.height<1||size.width>16384||size.height>16384){failed=true;return original;}
  float* mapping=&at<float>(texture_input.object,24);
  mapping[0]=semantic.viewport[0]/size.width;mapping[5]=semantic.viewport[1]/size.height;
 }
 void* samplers=at<void*>(self,0x2b8);
 if(!samplers||reinterpret_cast<uintptr_t>(at<void*>(self,0x2c0))-reinterpret_cast<uintptr_t>(samplers)!=80)return original;
 at<uint16_t>(samplers,0)=0x101; // verified min/mag linear descriptor, target shader only.
 static thread_local void* vector[3];
 vector[0]=&texture_input;vector[1]=reinterpret_cast<unsigned char*>(&texture_input)+sizeof(Pair);vector[2]=vector[1];
 return vector;
}
extern "C" void mi_home_end_replay_hook();
extern "C" {__attribute__((visibility("hidden"))) void* mi_home_end_replay_original=nullptr;}
extern "C" __attribute__((visibility("hidden"))) void mi_home_end_replay(void*canvas){for(unsigned i=0;i<cache_size;i++)if(cache[i].canvas==canvas)cache[i].live=false;}
// Observe original deferred-image composition. No replay, widget mutation or
// destination change. Caller keeps image, wrapper and retained list alive.
struct WidgetPlacementTrace{uint64_t count;struct Row{uint64_t image,dl,layer,width,height,capture_width,capture_height,depth;float src[4],dst[4],matrix[16],world[4],sample[4];}rows[96];};static WidgetPlacementTrace widget_placement_trace;
extern "C" {__attribute__((visibility("hidden"))) void*mi_home_widget_placement_original=nullptr;}
struct WidgetPlacementKinds{uint64_t calls,canvas,deferred,gpu,other;uint64_t image_vt[16],dispatcher_vt[16];};static WidgetPlacementKinds widget_placement_kinds;
extern "C" __attribute__((visibility("hidden"))) void mi_home_widget_placement(void*self,void**image,const float*src,const float*dst,unsigned sampling,bool attributes,unsigned constraint){
 if(enabled&&image&&*image){
  auto seq=__atomic_fetch_add(&widget_placement_kinds.calls,1,__ATOMIC_RELAXED);auto ivt=at<uintptr_t>(*image,0);auto dvt=at<uintptr_t>(self,0);widget_placement_kinds.image_vt[seq&15]=ivt-engine;widget_placement_kinds.dispatcher_vt[seq&15]=dvt-engine;
  if(dvt==engine+kWidgetImage_canvas_vtable){++widget_placement_kinds.canvas;
   float m[16];void*canvas=static_cast<unsigned char*>(self)+kWidgetImage_canvas_field;uint64_t dl=0,width=0,height=0;
   if(ivt==engine+kWidgetImage_image_vtable){++widget_placement_kinds.deferred;void*w=at<void*>(*image,16);if(w&&at<uintptr_t>(w,0)==engine+kWidgetImage_wrapper_vtable){dl=at<uintptr_t>(w,32);width=at<unsigned>(w,24);height=at<unsigned>(w,28);}}
   else if(ivt==engine+kWidgetImage_impeller_vtable){++widget_placement_kinds.gpu;uint64_t size=reinterpret_cast<uint64_t(*)(void*)>(engine+kWidgetImage_impeller_size)(*image);width=uint32_t(size);height=size>>32;}
   else if(ivt==engine+kWidgetImage_gpu_vtable){++widget_placement_kinds.gpu;uint64_t size=reinterpret_cast<uint64_t(*)(void*)>(engine+kWidgetImage_gpu_size)(*image);width=uint32_t(size);height=size>>32;}
   else ++widget_placement_kinds.other;
   if(width&&height&&canvas&&matrix(canvas,m)){
    auto&r=widget_placement_trace.rows[__atomic_fetch_add(&widget_placement_trace.count,1,__ATOMIC_RELAXED)%96];r={};r.image=reinterpret_cast<uintptr_t>(*image);r.dl=dl;r.width=width;r.height=height;
    uintptr_t texture=ivt==engine+kWidgetImage_impeller_vtable?at<uintptr_t>(*image,16):0;if(texture)r.dl=texture;r.depth=widget_snapshot_depth;
    pthread_mutex_lock(&widget_anchor_mutex);
    WidgetCaptureLink source{};bool linked=false;
    for(unsigned i=0;i<64;i++)if((texture&&widget_capture_links[i].texture==texture)||(dl&&widget_capture_links[i].dl==dl)){source=widget_capture_links[i];linked=true;break;}
    if(linked){r.layer=source.layer;r.capture_width=source.width;r.capture_height=source.height;memcpy(r.sample,source.sample,16);
     // Propagate original capture provenance through the native second crop.
     // No picture replay or image replacement: these four floats are evidence.
     if(widget_snapshot_depth&&widget_capture_dl&&dst[2]>dst[0]&&dst[3]>dst[1]&&fabsf(m[1])<.001f&&fabsf(m[4])<.001f&&m[0]>0&&m[5]>0&&m[15]==1){
      float sx=(src[2]-src[0])/((dst[2]-dst[0])*m[0]),sy=(src[3]-src[1])/((dst[3]-dst[1])*m[5]);
      float tx=src[0]-(m[0]*dst[0]+m[12])*sx,ty=src[1]-(m[5]*dst[1]+m[13])*sy;
      auto&next=widget_capture_links[widget_capture_link_count++&63];next={widget_capture_dl,source.layer,widget_capture_width,widget_capture_height};
      next.sample[0]=source.sample[0]*sx;next.sample[1]=source.sample[1]*sy;next.sample[2]=source.sample[0]*tx+source.sample[2];next.sample[3]=source.sample[1]*ty+source.sample[3];
     }
    }pthread_mutex_unlock(&widget_anchor_mutex);
    memcpy(r.src,src,16);memcpy(r.dst,dst,16);memcpy(r.matrix,m,64);r.world[0]=m[0]*dst[0]+m[4]*dst[1]+m[12];r.world[1]=m[1]*dst[0]+m[5]*dst[1]+m[13];r.world[2]=m[0]*dst[2]+m[4]*dst[3]+m[12];r.world[3]=m[1]*dst[2]+m[5]*dst[3]+m[13];
   }
  }
 }
 reinterpret_cast<void(*)(void*,void**,const float*,const float*,unsigned,bool,unsigned)>(mi_home_widget_placement_original)(self,image,src,dst,sampling,attributes,constraint);
}

struct Patch {uintptr_t* module;uintptr_t offset;void* hook;void** original;unsigned char saved[4];unsigned char* relay;bool borrowed;unsigned char previous_jump[64];};
extern "C" {void mi_home_quality_add_hook();void mi_home_quality_readd_hook();void mi_home_quality_vsync_hook();
__attribute__((visibility("hidden"))) void *mi_home_quality_add_original,*mi_home_quality_readd_original,*mi_home_quality_vsync_original;}
struct CaptureQualityStats {uint64_t calls,changed;float before,after;unsigned before_flags,after_flags;};static CaptureQualityStats capture_quality;
extern "C" __attribute__((visibility("hidden"))) void mi_home_quality_window(void*window,unsigned readd){
 if(!enabled||!window||!source_status||(source_status()&3)!=3)return;++capture_quality.calls;
 float scale=at<float>(window,kQualityScale);uint32_t flags=at<uint32_t>(window,kQualityFlags),divisor=flags&31;
 if(!isfinite(scale)||scale<=0||scale>1||!divisor||divisor>16||(divisor&(divisor-1)))return;
 bool changed=scale<1||divisor!=1;if(!changed)return;
 capture_quality.before=scale;capture_quality.before_flags=flags;at<float>(window,kQualityScale)=1;at<uint32_t>(window,kQualityFlags)=(flags&~31u)|1;
 // This runs only at the launcher's normal native refresh boundary. The native
 // function below owns destruction/recreation; never call it from a loader.
 if(readd)at<unsigned char>(window,kQualityMark)=1;
 capture_quality.after=1;capture_quality.after_flags=(flags&~31u)|1;++capture_quality.changed;
}
struct QualityOwner {void*delegate;void*native;uint64_t id;unsigned tries,tick;bool done;};static thread_local QualityOwner quality_owners[8];static thread_local unsigned quality_owner_count;
static uint64_t quality_vsync_calls,quality_locks,quality_refreshes,quality_missing;
extern "C" __attribute__((visibility("hidden"))) void mi_home_quality_vsync(void*delegate){
 if(!enabled||!delegate||!source_status||(source_status()&3)!=3)return;++quality_vsync_calls;
 auto native=at<void*>(delegate,0);auto arc=at<void*>(delegate,8);if(!native||!arc||(reinterpret_cast<uintptr_t>(native)&7)||(reinterpret_cast<uintptr_t>(arc)&7))return;
 uint64_t id=at<uint64_t>(native,72);QualityOwner*entry=nullptr;
 for(unsigned i=0;i<quality_owner_count;i++)if(quality_owners[i].delegate==delegate&&quality_owners[i].native==native&&quality_owners[i].id==id){entry=&quality_owners[i];break;}
 if(!entry){if(quality_owner_count==8)return;entry=&quality_owners[quality_owner_count++];*entry={delegate,native,id,0,0,false};}
 if(entry->done||entry->tries==8||(entry->tick++&31))return;
 auto*lock=static_cast<unsigned char*>(arc)+16;unsigned char expected=0;
 if(!__atomic_compare_exchange_n(lock,&expected,1,false,__ATOMIC_ACQUIRE,__ATOMIC_RELAXED))return;++quality_locks;
 auto window=reinterpret_cast<void*(*)(void*,uint64_t)>(rust+kQualityGetWindow)(static_cast<unsigned char*>(arc)+56,id);
 if(window){++entry->tries;mi_home_quality_window(window,1);
  if(at<unsigned char>(window,kQualityMark)&1){reinterpret_cast<void(*)(void*)>(mi_home_quality_readd_original)(window);++quality_refreshes;}
  entry->done=at<float>(window,kQualityScale)==1&&(at<uint32_t>(window,kQualityFlags)&31)==1&&!(at<unsigned char>(window,kQualityMark)&1);
 }else {entry->done=true;++quality_missing;}
 expected=1;if(!__atomic_compare_exchange_n(lock,&expected,0,false,__ATOMIC_RELEASE,__ATOMIC_RELAXED))reinterpret_cast<void(*)(void*)>(rust+kQualityUnlock)(lock);
}
extern "C" __attribute__((visibility("default"))) uintptr_t mi_home_bridge_quality_metrics(){return reinterpret_cast<uintptr_t>(&capture_quality);}
extern "C" {__attribute__((visibility("hidden"))) void*mi_home_stage_render_original=nullptr;}
struct WidgetInputTrace{uint64_t seen,matched,rejected,missed;struct Row{uint64_t layer;float snapshot[16],entity[16],inverse[16],mapping[4];}rows[32];};static WidgetInputTrace widget_input_trace;static uint64_t widget_clone_trace[4];
extern "C" __attribute__((visibility("hidden"))) bool mi_home_stage_render(void*self,const void*context,const void*entity,void*pass){
 bool changed=false;float saved[16];float*inverse=&at<float>(self,0x40);
 if(enabled&&!failed&&at<void*>(self,0x88)==owned_stage){
  __atomic_add_fetch(&widget_input_trace.seen,1,__ATOMIC_RELAXED);void*meta=at<void*>(self,0x98);float*u=meta?at<float*>(meta,0):nullptr;
  WidgetStageBinding b{};bool found=false;
  pthread_mutex_lock(&widget_stage_mutex);for(const auto&v:widget_stage_bindings)if(v.uniforms&&v.uniforms==u){b=v;found=true;break;}pthread_mutex_unlock(&widget_stage_mutex);
  bool clone=false;
  if(!found&&u){uint32_t token=home_widget_identity::read(u+kHome_nativeClipParameters);
   if(token){pthread_mutex_lock(&widget_stage_mutex);for(const auto&v:widget_stage_bindings)if(v.token==token){b=v;clone=found=true;break;}pthread_mutex_unlock(&widget_stage_mutex);}
  }
  if(found){float mapping[4],identity[16]{};for(unsigned i=0;i<16;i++)identity[i]=i%5==0?1:0;
   // This native RuntimeEffectFilter producer constructs an identity source
   // matrix on its PRIVATE Contents object. Preserve unrelated producers.
   bool ordinary=true;for(unsigned i=0;i<16;i++)ordinary&=isfinite(inverse[i])&&fabsf(inverse[i]-identity[i])<.00001f;
   bool valid=false;
   if(clone){
    __atomic_add_fetch(&widget_clone_trace[0],1,__ATOMIC_RELAXED);
    void*g=at<void*>(self,0x38);NativeOptionalRect bounds{};
    if(g){auto get=at<void*>(at<void*>(g,0),0x88);bounds=reinterpret_cast<NativeOptionalRect(*)(void*,const float*)>(get)(g,identity);}
    if(bounds.has==1)valid=home_widget_identity::geometry(reinterpret_cast<const float*>(&bounds.rect),u+kHome_lensSize,u+kHome_offset,mapping);
    __atomic_add_fetch(&widget_clone_trace[valid?1:2],1,__ATOMIC_RELAXED);
   }else valid=ordinary&&home_widget_input::resolve(b.snapshot,reinterpret_cast<const float*>(entity),identity,mapping);
   if(valid){
    auto index=__atomic_fetch_add(&widget_input_trace.matched,1,__ATOMIC_RELAXED);auto&r=widget_input_trace.rows[index&31];r.layer=b.layer;memcpy(r.snapshot,b.snapshot,64);memcpy(r.entity,entity,64);memcpy(r.inverse,inverse,64);memcpy(r.mapping,mapping,16);
    memcpy(saved,inverse,64);memcpy(inverse,identity,64);inverse[0]=mapping[0];inverse[5]=mapping[1];inverse[12]=mapping[2];inverse[13]=mapping[3];changed=true;
   }else __atomic_add_fetch(&widget_input_trace.rejected,1,__ATOMIC_RELAXED);
  }else __atomic_add_fetch(&widget_input_trace.missed,1,__ATOMIC_RELAXED);
 }
 bool result=reinterpret_cast<bool(*)(void*,const void*,const void*,void*)>(mi_home_stage_render_original)(self,context,entity,pass);
 // Contents is private to this draw. Native Render uploads its vertex data
 // before returning; never mutate the shared material uniform vector.
 if(changed)memcpy(inverse,saved,64);
 return result;
}
static Patch patches[]={
 {&engine,kWidgetStageRender,reinterpret_cast<void*>(mi_home_stage_render),&mi_home_stage_render_original,{},nullptr},
 {&engine,kWidgetImage_draw,reinterpret_cast<void*>(mi_home_widget_placement),&mi_home_widget_placement_original,{},nullptr},
 {&engine,kWidgetSnapshot_call,reinterpret_cast<void*>(mi_home_widget_capture_hook),nullptr,{},nullptr},
 {&rust,kQualityVsync,reinterpret_cast<void*>(mi_home_quality_vsync_hook),&mi_home_quality_vsync_original,{},nullptr},
 {&rust,kRustQualityAdd,reinterpret_cast<void*>(mi_home_quality_add_hook),&mi_home_quality_add_original,{},nullptr},
 {&rust,kRustQualityReadd,reinterpret_cast<void*>(mi_home_quality_readd_hook),&mi_home_quality_readd_original,{},nullptr},
 {&engine,0xc424a8,reinterpret_cast<void*>(mi_home_end_replay_hook),&mi_home_end_replay_original,{},nullptr},
 {&engine,kRuntimeSnapshotJoin,reinterpret_cast<void*>(mi_home_runtime_snapshot_hook),&mi_home_runtime_snapshot_original,{},nullptr},
 {&engine,kEngineClipGeometry,reinterpret_cast<void*>(mi_home_clip_hook),&mi_home_clip_original,{},nullptr},
 {&engine,kEngineRuntimeRender,reinterpret_cast<void*>(mi_home_runtime_hook),&mi_home_runtime_original,{},nullptr},
 {&engine,kNativeNeedsReadback,reinterpret_cast<void*>(mi_home_observe_native_readback),&mi_home_readback_original,{},nullptr},
 {&engine,kEngineSaveLayer,reinterpret_cast<void*>(mi_home_save_layer_hook),&mi_home_save_layer_original,{},nullptr},
 {&engine,kEngineHyperMaterial,reinterpret_cast<void*>(mi_home_hyper_material_hook),&mi_home_hyper_material_original,{},nullptr}};
static void jump(unsigned char* p,void* target){const uint32_t code[2]={0x58000051,0xd61f0220};memcpy(p,code,8);memcpy(p+8,&target,8);}
static bool patch(Patch& p,bool on){
 if(p.offset==kWidgetSnapshot_call&&!widget_snapshot_ready)return true;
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
 char name[128]{};FILE* f=fopen("/proc/self/cmdline","r");if(!f)return;
 fread(name,1,sizeof(name)-1,f);fclose(f);if(strcmp(name,"com.miui.home"))return;
 dl_iterate_phdr(find_engine,nullptr);if(matches!=1||rust_matches!=1)return;
 if(memcmp((void*)(rust+kQualityVsync),kQualityVsyncBytes,24)||memcmp((void*)(rust+kQualityGetWindow),kQualityGetWindowBytes,24)||memcmp((void*)(rust+kQualityUnlock),kQualityUnlockBytes,24))return;
 if(memcmp((void*)(rust+kRustQualityAdd),kRustQualityAddBytes,24)||memcmp((void*)(rust+kRustQualityReadd),kRustQualityReaddBytes,24))return;
 for(const auto&c:kWidgetStageChecks)if(memcmp(reinterpret_cast<void*>(engine+c.pc),c.bytes,c.size))return;
 for(const auto&c:kWidgetImageChecks)if(memcmp(reinterpret_cast<void*>(engine+c.pc),c.bytes,c.size))return;
 widget_snapshot_ready=true;for(const auto&c:kWidgetSnapshotChecks)if(memcmp(reinterpret_cast<void*>(engine+c.pc),c.bytes,c.size))widget_snapshot_ready=false;
 if(!widget_snapshot_ready)log("widget snapshot mapping unavailable: native capture ABI contract mismatch");
 mi_home_widget_capture_target=reinterpret_cast<void*>(engine+kWidgetSnapshot_target);mi_home_widget_capture_continue=reinterpret_cast<void*>(engine+kWidgetSnapshot_continuation);
 for(const auto& check:kNativeChecks)if(memcmp(reinterpret_cast<void*>(engine+check.offset),check.bytes,24))return;
 if(memcmp(reinterpret_cast<void*>(engine+kNativeGlassEquals),kNativeGlassEqualsBytes,24))return;
 for(const auto&c:kMenuBlurAbiChecks)if(memcmp(reinterpret_cast<void*>(engine+c.pc),c.bytes,24))return;
 if(memcmp(reinterpret_cast<void*>(engine+kNativeMenuBlurMake),kNativeMenuBlurMakeBytes,24))return;
 if(memcmp(reinterpret_cast<void*>(engine+kNativeNeedsReadback),kNativeNeedsReadbackBytes,24))return;
 if(memcmp(reinterpret_cast<void*>(engine+kRuntimeSnapshotJoin),kRuntimeSnapshotJoinBytes,24))return;
 if(memcmp(reinterpret_cast<void*>(engine+kEngineGetLocalCoverage),kEngineLocalCoverageBytes,24))return;
 void* owner=dlopen("/data/local/tmp/liquidtab-home-probe/libliquidtab_home_probe_v3.so",RTLD_NOW|RTLD_NOLOAD);
 if(!owner)return;source_status=reinterpret_cast<uint64_t(*)()>(dlsym(owner,"mi_home_bridge_status"));
 void* provider=dlopen("/data/local/tmp/liquidtab-home-probe/libliquidtab_home_semantic_provider.so",RTLD_NOW|RTLD_NOLOAD);
 if(!provider)return;copy_bindings=reinterpret_cast<int(*)(home_semantics::Snapshot*)>(dlsym(provider,"mi_home_copy_semantic_bindings"));
 void* roles=dlopen("/data/local/tmp/liquidtab-home-probe/libliquidtab_home_material_roles_v59.so",RTLD_NOW|RTLD_NOLOAD);
 if(roles)filter_role=reinterpret_cast<int(*)(void*)>(dlsym(roles,"mi_home_filter_role"));
 if(roles)set_animation_glass=reinterpret_cast<void(*)(int)>(dlsym(roles,"mi_home_set_animation_glass"));
 if(roles)set_widget_animation=reinterpret_cast<void(*)(uint64_t)>(dlsym(roles,"mi_home_set_widget_animation"));
 if(!filter_role||!set_animation_glass||!set_widget_animation)return;
 if(roles){curve_generation=reinterpret_cast<uint64_t(*)()>(dlsym(roles,"mi_home_menu_curve_generation"));curve_matches=reinterpret_cast<int(*)(const home_menu_curve::Clip*)>(dlsym(roles,"mi_home_menu_curve_matches"));}
 void*curve_scene=dlopen("/data/local/tmp/liquidtab-home-probe/libliquidtab_home_menu_scene_background_v11.so",RTLD_NOW|RTLD_NOLOAD);
 if(curve_scene)shortcut_scene_active=reinterpret_cast<uint64_t(*)()>(dlsym(curve_scene,"mi_home_shortcut_scene_active"));
 curve_ready=curve_generation&&curve_matches&&shortcut_scene_active;
 for(const auto&check:kMenuContinuousChecks)if(memcmp(reinterpret_cast<void*>(engine+check.pc),check.bytes,check.size))curve_ready=false;

 void* interaction_owner=dlopen("/data/local/tmp/liquidtab-home-probe/libliquidtab_home_folder_interactions_v6.so",RTLD_NOW|RTLD_NOLOAD);
 if(interaction_owner){copy_interactions=reinterpret_cast<int(*)(home_interactions::State*)>(dlsym(interaction_owner,"mi_home_copy_interaction_state"));copy_bindings=reinterpret_cast<int(*)(home_semantics::Snapshot*)>(dlsym(interaction_owner,"mi_home_copy_semantic_bindings"));}
 if(!copy_bindings||!source_status||!copy_interactions||!init_program())return;
 void*shell=dlopen("/data/local/tmp/liquidtab-home-probe/libliquidtab_home_shell_bootstrap_v3.so",RTLD_NOW|RTLD_NOLOAD);
 if(shell)glass_request_frame=reinterpret_cast<uint64_t(*)()>(dlsym(shell,"mi_home_request_owned_frame"));
 if(!glass_request_frame)return;
 auto setter=interaction_owner?dlsym(interaction_owner,"mi_home_set_menu_blur"):nullptr;Dl_info owned{};
 if(!setter||memcmp(setter,kOwnedMenuSetterBytes,24)||!dladdr(setter,&owned)||!owned.dli_fbase)return;
 owned_menu_bits=reinterpret_cast<uint64_t*>(static_cast<unsigned char*>(owned.dli_fbase)+kOwnedMenuBits);owned_menu_valid=reinterpret_cast<uint64_t*>(static_cast<unsigned char*>(owned.dli_fbase)+kOwnedMenuValid);

 const uintptr_t old_offsets[]={kWidgetStageRender,kRuntimeSnapshotJoin,kEngineClipGeometry,kEngineRuntimeRender,kNativeNeedsReadback,kEngineSaveLayer,kEngineHyperMaterial};
 for(auto& p:patches){if(p.offset==kWidgetSnapshot_call&&!widget_snapshot_ready)continue;memcpy(p.saved,reinterpret_cast<void*>(*p.module+p.offset),4);
  if(p.module==&engine)p.relay=home_relay::claim(engine+p.offset,engine,old_offsets,7,"/liquidtab-home-probe/libliquidtab_home_kyant_");
  if(p.relay){p.borrowed=true;memcpy(p.previous_jump,p.relay,64);}
 }

 ready=true;log("Kyant program ready; engine and owned producer verified; replacement disabled");
}
extern "C" __attribute__((visibility("default"))) uintptr_t mi_home_bridge_target(){return ready?engine+kEngineSaveLayer:0;}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_motion(){return __atomic_load_n(&moving_hits,__ATOMIC_RELAXED);}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_metrics(){return (__atomic_load_n(&source_updates,__ATOMIC_RELAXED)<<32)|(__atomic_load_n(&source_generation,__ATOMIC_RELAXED)&0xffffffff);}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_status(){return (__atomic_load_n(&paints,__ATOMIC_RELAXED)<<8)|(ready?1:0)|(enabled?2:0)|(failed?4:0);}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_set_enabled(int value){
 if(!ready)return 0;
 if(value){
  for(auto& p:patches)if(!patch(p,true)){for(auto& q:patches)patch(q,false);enabled=false;return 0;}
  enabled=true;set_animation_glass(1);
 }else {set_animation_glass(0);enabled=false;for(auto& p:patches)patch(p,false);}
 return mi_home_bridge_status();
}

extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_scene_metrics(){scene_checks.last_flags=cache_recycles;scene_checks.last_window=cache_rejections;return reinterpret_cast<uintptr_t>(&scene_checks);}

// Configuration of our own stable interaction bridge only. No Dart calls,
// allocations, entry patches or rediscovery are needed for a slider update.
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_set_menu_blur(uint64_t centi){
 if(!ready||!owned_menu_bits||!owned_menu_valid||centi>10000)return 0;
 double radius=double(centi)/100;uint64_t bits;memcpy(&bits,&radius,8);
 __atomic_store_n(owned_menu_bits,bits,__ATOMIC_RELEASE);__atomic_store_n(owned_menu_valid,1,__ATOMIC_RELEASE);return 1;
}

extern "C" __attribute__((visibility("default"))) uint64_t mi_home_set_glass_refraction(uint64_t percent){if(!ready||percent>300)return 0;__atomic_store_n(&glass_refraction_percent,percent,__ATOMIC_RELEASE);glass_request_frame();return 1;}

extern "C" __attribute__((visibility("default"))) uint64_t mi_home_set_menu_tint(uint64_t packed){if(!ready||!home_menu_tint::valid(packed))return 0;__atomic_store_n(&menu_tint_packed,packed,__ATOMIC_RELEASE);glass_request_frame();return 1;}

extern "C" __attribute__((visibility("default"))) uint64_t mi_home_set_widget_glass(uint64_t value){if(!ready||value>1)return 0;__atomic_store_n(&widget_glass_enabled,value,__ATOMIC_RELEASE);set_widget_animation(value);glass_request_frame();return 1;}

extern "C" __attribute__((visibility("default"))) uint64_t mi_home_set_dock_radius(uint64_t value){if(!ready||value>200)return 0;__atomic_store_n(&dock_radius_percent,value,__ATOMIC_RELEASE);glass_request_frame();return 1;}
