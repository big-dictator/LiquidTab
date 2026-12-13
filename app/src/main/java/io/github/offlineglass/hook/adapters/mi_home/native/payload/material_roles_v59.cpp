#include "widget_return_contract.h"
#include "widget_floating_sites.h"
#include "arm64_direct_branch.h"
#include "menu_tint_policy.h"
#include "engine_shared_pair.h"
#include <time.h>
// Primitive leaf observers. Never allocate/call Dart or retain a Dart pointer.
#include <android/log.h>
#include <link.h>
#include <pthread.h>
#include <sys/mman.h>
#include <unistd.h>
#include <sys/syscall.h>
#include <time.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <errno.h>
#ifdef LIQUIDTAB_LSP_INPROCESS
#include <string_view>
#include "material_role_sites.h"
static HomeMaterialRoleSites material_roles;
static const auto& kfolderCid=material_roles.folder_cid;
static const auto& ksearchCid=material_roles.search_cid;
static const auto& kstatefulCid=material_roles.stateful_cid;
static const auto& kmapCid=material_roles.map_cid;
static const auto& kwrapperCid=material_roles.wrapper_cid;
static const auto& kstateBuildSlot=material_roles.state_slot;
static const auto& kchildVisitSlot=material_roles.visit_slot;
static const auto& kglassWrapperField=material_roles.wrapper_field;
static const auto& kgenericBuild=material_roles.generic_build;
static const auto& kdockBuild=material_roles.dock_build;
static const auto& kglassCid=material_roles.glass_cid;
static const auto& kbackdropCid=material_roles.backdrop_cid;
static const auto& kRoleGlassFactory=material_roles.glass_factory;
static const auto& kRoleDarkFactory=material_roles.dark_factory;
static const auto& kRoleLightFactory=material_roles.light_factory;
static const auto& kRoleNativeReady=material_roles.native_ready;
static const auto& kRoleBootstrap=material_roles.frame_ready;
static const auto& kChildContracts=material_roles.children;
using ChildContract=HomeMaterialRoleSites::Child;
static constexpr auto& kPrimitiveOffsets=home_material_primitive_fields;
#else
#include "material_roles_v11.generated.h"
#endif
#ifdef LIQUIDTAB_LSP_INPROCESS
#include "menu_panel_sites.h"
#define kMenuClassicCid kLegacyMenuClassicCid
#define kMenuRectCid kLegacyMenuRectCid
#define kMenuClassicReady kLegacyMenuClassicReady
#include "menu_animation.generated.h"
#undef kMenuClassicCid
#undef kMenuRectCid
#undef kMenuClassicReady
static HomeMenuPanelSites menu_panel;
extern "C" {
__attribute__((visibility("hidden"))) int64_t menu_panel_context_spill;
}
static const auto& kMenuBlurCid=menu_panel.blur_cid;
static const auto& kMenuScopeCid=menu_panel.scope_cid;
static const auto& kComposeDartCid=menu_panel.compose_cid;
static const auto& kMenuClassicCid=menu_panel.classic_cid;
static const auto& kMenuRectCid=menu_panel.rect_cid;
static const auto& kMenuGaussianCid=menu_panel.gaussian_cid;
static const auto& kMenuColorCid=menu_panel.color_cid;
static const auto& kMenuUiColorCid=menu_panel.ui_color_cid;
static const auto& kMenuGaussianDoubles=menu_panel.gaussian_fields;
static const auto& kMenuRenderElementCid=menu_panel.element_cid;
static const auto& kMenuRenderCid=menu_panel.render_cid;
static const auto& kMenuElementRenderField=menu_panel.render_field;
static const auto& kMenuRenderFilterField=menu_panel.filter_field;
static const auto& kTransition_context_state=menu_panel.context_state;
static const auto& kTransition_state_cid=menu_panel.state_cid;
static const auto& kTransition_closing_field=menu_panel.closing_field;
static const auto& kTransition_foreground_spill=menu_panel.foreground_spill;
static const auto& kTransitionSpill_width=menu_panel.geometry[0];
static const auto& kTransitionSpill_height=menu_panel.geometry[1];
static const auto& kTransitionSpill_top=menu_panel.geometry[2];
static const auto& kTransitionSpill_scale=menu_panel.geometry[3];
static const auto& kTransitionSpill_radius=menu_panel.geometry[4];
static const auto& kTransitionSpill_target_width=menu_panel.geometry[5];
static const auto& kTransitionSpill_target_height=menu_panel.geometry[6];
static const auto& kTransitionSpill_left=menu_panel.geometry[7];
static const auto& kMenuClassicReady=menu_panel.classic;
static const auto& kMenuComposeReady=menu_panel.compose;
static const auto& kMenuBackdropCreate=menu_panel.create;
static const auto& kMenuBackdropUpdate=menu_panel.update;
static const auto& kBackdropUpdated=menu_panel.updated;
static const auto& kBackdropCreateArgs=menu_panel.create_args;
static const auto& kBackdropEnabledSetter=menu_panel.enabled;
static const auto& kMenuFrameBegin=menu_panel.begin;
static const auto& kMenuFrameCapture=menu_panel.capture;
static const auto& kMenuFrameApply=menu_panel.apply;
static const auto& kMenuFrameAlpha=menu_panel.alpha;
static const auto& kMenuOpacityForce=menu_panel.opacity_force;
#else
#include "menu_roles.generated.h"
#include "menu_backdrop.generated.h"
#include "menu_render.generated.h"
#include "menu_compose.generated.h"
#include "menu_filter_graph.generated.h"
#include "menu_animation.generated.h"
#include "backdrop_lifecycle.generated.h"
#include "menu_transition.generated.h"
#include "menu_opacity.generated.h"
#endif
#include "native_menu_frame.h"
#include "menu_continuous_policy.h"
#include "menu_opacity_policy.h"
#include "role_cache_policy.h"
#include "dock_unlock.generated.h"
#include "surface_role_policy.h"
#ifndef LIQUIDTAB_LSP_INPROCESS
#include "widget_owners.generated.h"
#endif
#include "widget_timing.generated.h"
#include "widget_timing_policy.h"
#include "widget_discovery_policy.h"
#include "widget_capture_plan.generated.h"
static bool widget_plan_ready;
static bool widget_owner_ready,widget_timing_ready;static unsigned widget_animation_enabled;
static uint64_t (*native_widget_clip_id)(uintptr_t);
static uint64_t widget_clip_ids[256]{};
static uint64_t widget_clip_claims;
static thread_local bool widget_clip_mount_pending;
extern "C" {
__attribute__((visibility("hidden"))) unsigned mi_home_widget_clip_types[2]{};
__attribute__((visibility("hidden"))) unsigned mi_home_widget_clip_engine_field;
}
extern "C" __attribute__((visibility("default"))) unsigned mi_home_widget_clip_role(uint64_t id){
 if(!id||id>>62)return 0;
 const auto entry=__atomic_load_n(&widget_clip_ids[id%256],__ATOMIC_ACQUIRE);
 return (entry>>2)==id?entry&3:0;
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_widget_clip_bindings(){
 return __atomic_load_n(&widget_clip_claims,__ATOMIC_RELAXED);
}
static unsigned widget_timing_reset;static uint64_t widget_ui_frame;static home_widget_timing::Handoffs widget_handoffs;
struct WidgetTimingTrace{uint64_t flight,opening,closing,remapped,source,hidden,held,emitted;double before,after;};static WidgetTimingTrace widget_timing_trace;
struct WidgetSourceHistory{uint64_t count;struct Row{uint64_t frame,flags;double snapshot,live,output;}rows[64];};static WidgetSourceHistory widget_source_history;
struct WidgetOwnerTrace{uint64_t matched_state,matched_container,captured;};static WidgetOwnerTrace widget_owner_trace;
static bool dock_owner_ready;
#include "owned_relay_pool.h"
#include <initializer_list>
#include "kyant_engine.generated.h"
#include "interaction_engine_v43.generated.h"
using home_engine_shared::Pair;
static uintptr_t dart,engine;static unsigned dart_matches,engine_matches;
static bool ready,enabled,menu_binding_ready,transition_ready,opacity_ready;static unsigned animation_glass,opacity_glass;
static thread_local home_widget_discovery::Owner bootstrap_owners[8];
static thread_local home_widget_discovery::Owner* draw_owner;
static unsigned bootstrap_generation;
static thread_local unsigned bootstrap_generation_seen;
static thread_local bool widget_waiting_for_draw,widget_native_before_draw,widget_repaint_pending;
static thread_local bool folder_layer_mounted;
static unsigned widget_filter_epoch;
static unsigned folder_filter_epoch;
static uint64_t folder_scene_roles[512]{};
static uint64_t widget_decoration_layouts,widget_decoration_drawables;
static uint64_t widget_decoration_hits,widget_decoration_rejected;
static unsigned widget_decoration_stages,widget_decoration_seen_layout;
static uint64_t step_backdrop_rule,step_backdrop_hits;
static unsigned step_root_drawable;
static uint64_t calendar_tint_rule,calendar_tint_applied;
static uint32_t calendar_light_color;
static unsigned calendar_tint_stages;
static uint64_t folder_large_seen,folder_small_seen,folder_owner_mismatch,folder_mode_mismatch;
static uint64_t folder_preview_owner_count;
static uint64_t folder_layer_captures,folder_layer_retained;
static uint64_t large_folder_scene_bindings,small_folder_scene_bindings;
extern "C" __attribute__((visibility("default"))) unsigned mi_home_folder_scene_role(uint64_t id){
 if(!id||id>>58)return 0;
 const auto binding=__atomic_load_n(&folder_scene_roles[id%512],__ATOMIC_ACQUIRE);
 return binding>>6==id?binding&63:0;
}
static void bind_folder_scene(uint64_t id,unsigned role){
 if(!id||id>>58)return;
 const uint64_t binding=(id<<6)|role;
 if(__atomic_exchange_n(&folder_scene_roles[id%512],binding,__ATOMIC_ACQ_REL)==binding)return;
 auto* count=role==home_surface_role::kLargeFolder?&large_folder_scene_bindings:&small_folder_scene_bindings;
 __atomic_add_fetch(count,1,__ATOMIC_RELAXED);
 __atomic_add_fetch(&folder_filter_epoch,1,__ATOMIC_RELEASE);
}
static bool exact_desktop_filter(unsigned role){
 return home_surface_role::widget(role)||role==home_surface_role::kLargeFolder;
}
static unsigned widget_clone_matches;
static bool widget_clone_shape_ready;
static uint64_t(*request_widget_frame)();
static unsigned platform_night;
static pthread_mutex_t mutex=PTHREAD_MUTEX_INITIALIZER;
struct Handoff {Pair pair;unsigned role;};
static Handoff queue[256];static uint64_t head,tail;
static Handoff retained[home_role_cache::capacity];static constexpr unsigned retained_count=home_role_cache::capacity;
static home_role_cache::BankSlots retained_slots;
struct Signature {uint64_t bits[sizeof(kPrimitiveOffsets)/sizeof(unsigned)];unsigned role;};
static Signature signatures[128];static unsigned signature_count;
static thread_local home_widget_discovery::PendingFilters<Signature> pending_desktop_filters;
static Handoff widget_clones[64];static unsigned widget_clone_cursor;
static Handoff folder_clones[64];static unsigned folder_clone_cursor;
static home_role_cache::PointerIndex<home_role_cache::capacity,512> retained_index;
static home_role_cache::ObjectIndex<home_role_cache::capacity,512,uint64_t> retained_equivalence;
static home_role_cache::PointerIndex<64,128> widget_index,folder_index;
static uint64_t widget_lazy_handoffs,widget_native_handoffs;
static void(*report_widget_handoff)();
struct Unknown {uintptr_t pc;unsigned cid;};
struct Stats {uint64_t factory,native,queued,bootstrap,nodes,folders,searches,filters,overflow;Unknown unknown[32];unsigned unknown_count;};
static Stats stats;
struct AnimationStats{uint64_t gate_enter,gate_zero,gate_restored,native_ready,native_matched;};static volatile AnimationStats animation_stats;
struct MenuContextRow {unsigned widget,filter,native_ready,depth;unsigned states[32];};struct MenuContextTrace {uint64_t count;MenuContextRow rows[64];};static MenuContextTrace menu_context;

template<class T>static T read(uintptr_t p,int off=0){T v;__builtin_memcpy(&v,reinterpret_cast<void*>(p+off),sizeof(v));return v;}
struct Heap {uintptr_t base,nil,dispatch,pool=0;bool object(uintptr_t p)const{return (p&1)&&p!=nil&&(p>>32)==(base>>32)&&static_cast<uint32_t>(p)>65535;}uintptr_t ref(uintptr_t p,int off)const{return base+read<uint32_t>(p,off);}unsigned cid(uintptr_t p)const{return object(p)?(read<uint64_t>(p,-1)>>12)&0xfffff:0;}};
struct WidgetPlanTrace{uint64_t count;struct Row{uint64_t kind,boundary_cid;double dpr,width,height,rect[4];}rows[32];};static WidgetPlanTrace widget_plan_trace;
extern "C" __attribute__((visibility("hidden"))) void mi_home_widget_plan(uintptr_t boundary,uintptr_t heap,uintptr_t nil,uintptr_t caller,uintptr_t fp,double dpr){
 if(!widget_plan_ready||!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE))return;Heap h{heap<<32,nil,0};auto&r=widget_plan_trace.rows[widget_plan_trace.count++&31];r={};r.kind=caller>dart?caller-dart:caller;r.dpr=dpr;r.boundary_cid=h.cid(boundary);
 if(!h.object(boundary))return;auto size=h.ref(boundary,kWidgetPlan_size_field);if(!h.object(size))return;
 double width=read<double>(size,7),height=read<double>(size,15);if(!isfinite(width)||!isfinite(height)||!isfinite(dpr)||width<=0||height<=0||dpr<=0)return;
 r.width=width;r.height=height;r.rect[2]=width*dpr;r.rect[3]=height*dpr;
 // This native widget-cache producer explicitly selects floor dimensions.
 // The live host/default snapshot uses ceil. Preserve DPR/paint transforms,
 // and select the SAME native ceil branch before its boolean consumer runs.
 // This repairs the complete raster, including foreground, rather than UVs.
 if(caller==dart+kWidgetPlan_manager_return){
  auto flag=read<uintptr_t>(fp,kWidgetPlan_rounding_spill);r.rect[0]=flag==nil+32?1:flag==nil+48?0:-1;r.rect[1]=r.rect[0];
  bool active=__atomic_load_n(&widget_animation_enabled,__ATOMIC_ACQUIRE)&&__atomic_load_n(&animation_glass,__ATOMIC_ACQUIRE);
  if(active&&flag==nil+32){uintptr_t replacement=nil+48;__builtin_memcpy(reinterpret_cast<void*>(fp+kWidgetPlan_rounding_spill),&replacement,8);r.rect[1]=0;}
 }

}
extern "C" __attribute__((visibility("hidden"))) void mi_home_picture_plan(uint64_t width,uint64_t height,uintptr_t caller,uintptr_t parent){
 if(!widget_plan_ready||!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE))return;auto&r=widget_plan_trace.rows[widget_plan_trace.count++&31];r={};r.kind=caller>dart?caller-dart:caller;r.boundary_cid=0;r.dpr=1;r.width=width;r.height=height;r.rect[0]=parent>dart?parent-dart:parent;
}
#include "menu_filter_graph.h"
#include "menu_animation_graph.h"
#include "menu_animation_policy.h"
static MenuZeroRevealStates zero_reveals;
static unsigned state_role(uintptr_t element,const Heap&h,unsigned* folder_kind=nullptr){
 if(h.cid(element)!=kstatefulCid)return 0;uintptr_t s=h.ref(element,63);unsigned cid=h.cid(s);
 if(cid==kfolderCid){
#ifdef LIQUIDTAB_LSP_INPROCESS
  const auto& binding=material_roles.large_folder;
  if(binding.controller_cid){
   const auto widget=h.ref(s,binding.state_widget_field);
   if(h.object(widget)&&widget==h.ref(element,binding.element_widget_field)){
    const auto controller=h.ref(widget,binding.widget_controller_field);
    if(h.cid(controller)==binding.controller_cid){
     const auto mode=h.ref(controller,binding.controller_mode_field);
     if(h.pool&&h.object(mode)&&uint32_t(mode)!=uint32_t(read<uintptr_t>(h.pool,binding.sentinel_pool_offset))){
      const auto value=read<int64_t>(mode,binding.mode_value_field);
      if(value==binding.small_mode){
       __atomic_add_fetch(&folder_small_seen,1,__ATOMIC_RELAXED);
       if(folder_kind)*folder_kind=1;
       return 1;
      }
      for(unsigned i=0;i<binding.big_mode_count;++i)if(value==binding.big_modes[i]){
       __atomic_add_fetch(&folder_large_seen,1,__ATOMIC_RELAXED);
       if(folder_kind)*folder_kind=home_surface_role::kLargeFolder;
       return home_surface_role::kLargeFolder;
      }
     }
     __atomic_add_fetch(&folder_mode_mismatch,1,__ATOMIC_RELAXED);
     return 1;
    }
   }
   __atomic_add_fetch(&folder_owner_mismatch,1,__ATOMIC_RELAXED);
  }
#endif
  return 1;
 }
 return cid==ksearchCid?2:menu_binding_ready&&cid==kMenuBlurCid?4:0;
}
#ifdef LIQUIDTAB_LSP_INPROCESS
template<size_t N>
static bool dart_text(uintptr_t value,unsigned cid,const char (&expected)[N],const Heap& h){
 return cid&&h.cid(value)==cid&&read<uint32_t>(value,7)==2*(N-1)&&
        !memcmp(reinterpret_cast<const void*>(value+15),expected,N-1);
}
static int64_t dart_integer(uintptr_t value,unsigned mint,const Heap& h){
 if(!(value&1))return int32_t(value)>>1;
 return h.cid(value)==mint?read<int64_t>(value,7):0;
}
static bool clock_literal(uintptr_t value,uintptr_t token,const Heap& h,bool contains=false){
 if((token&1)==0||token==h.nil)return false;
 if(value==token)return true;
 const auto cid=material_roles.widget_decoration.string_cid;
 if(!cid||h.cid(value)!=cid||((read<uint64_t>(token,-1)>>12)&0xfffffu)!=cid)return false;
 const auto length=read<uint32_t>(value,7),literal=read<uint32_t>(token,7);
 if(!literal||literal>length||length>8192||((length|literal)&1))return false;
 const std::string_view text(reinterpret_cast<const char*>(value+15),length/2);
 const std::string_view keyword(reinterpret_cast<const char*>(token+15),literal/2);
 return contains?text.find(keyword)!=std::string_view::npos:text==keyword;
}
static bool maml_clock(uintptr_t widget,const Heap& h){
 const auto& clock=material_roles.clock_widget;
 if(!h.pool||!clock.id_count)return false;
 const auto model=h.ref(widget,clock.maml_model);
 if(!h.object(model))return false;
 const auto id=h.ref(model,clock.maml_id);
 for(unsigned i=0;i<clock.id_count;++i)
  if(clock_literal(id,read<uintptr_t>(h.pool,clock.ids[i]),h))return true;
 // Native isClock falls back to searching the resource URI for its token.
 return clock_literal(h.ref(model,clock.maml_uri),read<uintptr_t>(h.pool,clock.keyword_pool),h,true);
}
#endif
// Typed desktop widget owner surrounding an actual native glass BackdropFilter.
static unsigned widget_owner(uintptr_t element,const Heap&h){
 if(!widget_owner_ready)return 0;
 auto widget=h.ref(element,23);unsigned cid=h.cid(widget);
#ifdef LIQUIDTAB_LSP_INPROCESS
 const auto& binding=material_roles.widget_owners;
 const auto maml_widget=binding.maml_widget,maml_state=binding.maml_state;
 const auto& containers=binding.containers;
 const auto& clock=material_roles.clock_widget;
 if(clock.gadget_widget==cid&&cid&&h.cid(element)==kstatefulCid){
  const auto state=h.ref(element,63);
  if(h.cid(state)==clock.gadget_state&&h.ref(state,15)==element)return home_surface_role::kClockWidget;
 }
#else
 const auto maml_widget=kWidgetOwner_maml_widget,maml_state=kWidgetOwner_maml_state;
 const auto& containers=kWidgetOwnerContainers;
#endif
 if(h.cid(element)==kstatefulCid&&cid==maml_widget){
  const auto state=h.ref(element,63);
  if(h.cid(state)==maml_state&&h.ref(state,15)==element){
   ++widget_owner_trace.matched_state;
#ifdef LIQUIDTAB_LSP_INPROCESS
   if(maml_clock(widget,h))return home_surface_role::kClockWidget;
#endif
   return 16;
  }
 }
 for(unsigned owner:containers)if(cid==owner){
  ++widget_owner_trace.matched_container;
#ifdef LIQUIDTAB_LSP_INPROCESS
  const auto& grid=material_roles.widget_grid;
  if(cid==containers[0]&&grid.miui_model){
   const auto model=h.ref(widget,grid.miui_model);
   if(h.object(model)&&read<int64_t>(model,grid.span_x)==2&&read<int64_t>(model,grid.span_y)==2)
    return home_surface_role::kSquareWidget;
  }
  if(cid==containers[1]&&(clock.gadget_type_field||grid.gadget_model)){
   const auto model=h.ref(widget,binding.model_fields[1]);
   if(h.object(model)){
    const bool square=grid.gadget_model&&read<int64_t>(model,grid.span_x)==2&&read<int64_t>(model,grid.span_y)==2;
    const auto raw=clock.gadget_type_field?read<uint32_t>(model,clock.gadget_type_field):1u;
    const unsigned kind=raw>>1;
    const bool is_clock=!(raw&1)&&(kind==clock.gadget_type_exact||
       (kind>=clock.gadget_type_min&&kind<=clock.gadget_type_max));
    if(square||is_clock)return (square?home_surface_role::kSquareWidget:0u)|(is_clock?home_surface_role::kClockWidget:0u);
   }
  }
#endif
  return 16;
 }
 return 0;
}
#ifdef LIQUIDTAB_LSP_INPROCESS
extern "C" __attribute__((visibility("hidden"))) void mi_home_observe_widget_clip_mount(uintptr_t,uintptr_t,uintptr_t){
 if(!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE)||widget_clip_mount_pending)return;
 widget_clip_mount_pending=true;
 if(request_widget_frame)widget_repaint_pending=!request_widget_frame();
}
static unsigned maml_radius_percent=100;
static uint64_t maml_radius_receipt;
static uint64_t maml_radius_calls;
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_set_maml_radius(uint64_t percent){
 if(percent>200)return 0;
 __atomic_store_n(&maml_radius_percent,unsigned(percent),__ATOMIC_RELEASE);
 return 1;
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_maml_radius_receipt(){
 return __atomic_load_n(&maml_radius_receipt,__ATOMIC_ACQUIRE);
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_maml_radius_binding(){
 return (bool(material_roles.maml_radius.setter)?1u:0u)|(__atomic_load_n(&maml_radius_calls,__ATOMIC_RELAXED)<<1);
}
extern "C" __attribute__((visibility("hidden"))) double mi_home_maml_radius(
 uintptr_t name,uintptr_t,uintptr_t nil,uintptr_t caller,uintptr_t pool,double radius){
 const auto& site=material_roles.maml_radius;
 if(caller!=dart+site.return_site||!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE))return radius;
 __atomic_add_fetch(&maml_radius_calls,1,__ATOMIC_RELAXED);
 // The verified producer loads this managed argument from its own pool.
 // A different Dart string representation cannot invalidate that identity.
 if(!pool||name==nil||name!=read<uintptr_t>(pool,site.variable_pool)||
    !isfinite(radius)||radius<=0||radius>2048)return radius;
 const unsigned percent=__atomic_load_n(&maml_radius_percent,__ATOMIC_ACQUIRE);
 const double applied=radius*(percent/100.);
 const uint64_t receipt=uint64_t(lround(radius*100))|(uint64_t(lround(applied*100))<<24)|(uint64_t(percent)<<48);
 if(__atomic_exchange_n(&maml_radius_receipt,receipt,__ATOMIC_ACQ_REL)!=receipt&&report_widget_handoff)
  report_widget_handoff();
 return applied;
}
struct WidgetClipCandidate {uintptr_t owner=0;uint64_t layer=0;unsigned role=0;};
static uintptr_t widget_clip_layer(uintptr_t element,const Heap& h){
 const auto& clip=material_roles.widget_clip;
 if(h.cid(element)!=clip.element_type)return 0;
 const auto render=h.ref(element,clip.render_field);
 const auto cls=h.cid(render);
 if(!cls)return 0;
 for(unsigned i=0;i<2;++i){
  if(cls!=clip.render_types[i])continue;
  const auto handle=h.ref(render,clip.handle_field);
  if(!h.object(handle))return 0;
  const auto layer=h.ref(handle,clip.layer_field);
  return h.cid(layer)==clip.layer_types[i]?layer:0;
 }
 return 0;
}
static uint64_t native_layer_id(uintptr_t layer,const Heap& h){
 if(!native_widget_clip_id||!material_roles.widget_clip.mount)return 0;
 const auto& clip=material_roles.widget_clip;
 const auto engine_layer=h.ref(layer,clip.engine_field);
 if(!h.object(engine_layer))return 0;
 const auto native=h.ref(engine_layer,clip.native_ref_field);
 if(!h.object(native))return 0;
 const auto holder=h.ref(native,clip.holder_field);
 if(!h.object(holder))return 0;
 const auto table=read<uintptr_t>(holder,clip.peer_field);
 if(table<4096||(table&7))return 0;
 return native_widget_clip_id(read<uintptr_t>(table));
}
static void collect_widget_clip(uintptr_t element,const Heap& h,WidgetClipCandidate (&clips)[64]){
 if(!native_widget_clip_id||!material_roles.widget_clip.mount)return;
 const auto layer=widget_clip_layer(element,h);
 if(!layer)return;
 const auto maml_container=material_roles.widget_clip.maml_container;
 uintptr_t owner=h.ref(element,7);
 unsigned role=0;
 for(unsigned depth=0;depth<48&&h.object(owner);++depth){
  if(widget_clip_layer(owner,h))return; // An internal clip inside the card.
  if((role=widget_owner(owner,h)))break;
  if(maml_container&&h.cid(h.ref(owner,23))==maml_container){
   role=16;
   break;
  }
  owner=h.ref(owner,7);
 }
 if(!role)return;
 const auto id=native_layer_id(layer,h);
 if(!id||id>>62)return;
 for(auto& entry:clips){
  if(entry.owner==owner){
   if(entry.layer!=id){
    // Two sibling clips cannot both be the card, including a previously
    // registered candidate left behind by an earlier tree.
    for(auto key:{entry.layer,id}){
     auto* slot=&widget_clip_ids[key%256];
     auto old=__atomic_load_n(slot,__ATOMIC_ACQUIRE);
     if((old>>2)==key)__atomic_compare_exchange_n(slot,&old,0,false,__ATOMIC_ACQ_REL,__ATOMIC_ACQUIRE);
    }
    entry.role=0;
   }
   return;
  }
  if(!entry.owner){
   entry={owner,id,(role&home_surface_role::kSquareWidget)?2u:1u};
   return;
  }
 }
}
#endif
static void expect_desktop_native(){
 if(draw_owner)draw_owner->expect_native();else widget_waiting_for_draw=true;
}
static unsigned ancestor_role(uintptr_t element,const Heap&h,unsigned* live_folder=nullptr){
 unsigned found=0,inner_folder=0,folder_kinds=0;bool menu_scope=false,hotseat_owner=false,dock_producer=false;
 for(unsigned n=0;n<64&&h.object(element);++n){
  found|=widget_owner(element,h);
  unsigned folder_kind=0;
  const unsigned own=state_role(element,h,live_folder?&folder_kind:nullptr);
  folder_kinds|=folder_kind;
  found|=own;
  if(!menu_scope&&home_surface_role::folder(own))inner_folder|=own;
  if(h.cid(element)==kstatefulCid){unsigned sc=h.cid(h.ref(element,63));menu_scope|=menu_binding_ready&&sc==kMenuScopeCid;hotseat_owner|=sc==kDockOwnerStateCid;dock_producer|=h.cid(h.ref(element,23))==kDockProducerWidgetCid||sc==kDockGlassStateCid;}
  element=h.ref(element,7);
 }
 if(dock_owner_ready&&hotseat_owner&&dock_producer)found|=8;
 // The shortcut overlay can host a folder's own glass producer. Its inner
 // typed owner precedes the menu backdrop scope in the element chain.
 const auto role=home_surface_role::ancestor(found,menu_scope,inner_folder);
 if(live_folder)*live_folder=!menu_scope&&folder_kinds==role?folder_kinds:0;
 if(menu_scope&&home_surface_role::folder(role)&&
    !__atomic_load_n(&folder_preview_owner_count,__ATOMIC_RELAXED)){
  __atomic_store_n(&folder_preview_owner_count,1,__ATOMIC_RELEASE);
  if(report_widget_handoff)report_widget_handoff();
 }
 return role;
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_folder_preview_owner(){
 return __atomic_load_n(&folder_preview_owner_count,__ATOMIC_ACQUIRE);
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_set_widget_decoration(uint64_t layouts){
 if(uint32_t(layouts)>INT32_MAX||(layouts>>32)>INT32_MAX)return 0;
 __atomic_store_n(&widget_decoration_layouts,layouts,__ATOMIC_RELEASE);
 return 1;
}
extern "C" __attribute__((visibility("default"))) void mi_home_widget_decoration_counts(uint64_t*out){
#ifdef LIQUIDTAB_LSP_INPROCESS
 out[0]=material_roles.widget_decoration.route!=0;
#else
 out[0]=0;
#endif
 const auto layouts=__atomic_load_n(&widget_decoration_layouts,__ATOMIC_ACQUIRE);
 out[1]=uint32_t(layouts);
 out[2]=__atomic_load_n(&widget_decoration_hits,__ATOMIC_RELAXED);
 out[3]=__atomic_load_n(&widget_decoration_rejected,__ATOMIC_RELAXED);
 out[4]=layouts>>32;
 out[5]=__atomic_load_n(&widget_decoration_stages,__ATOMIC_RELAXED);
 out[6]=__atomic_load_n(&widget_decoration_seen_layout,__ATOMIC_RELAXED);
 out[7]=__atomic_load_n(&widget_decoration_drawables,__ATOMIC_ACQUIRE);
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_set_widget_decoration_drawables(uint64_t drawables){
 if(uint32_t(drawables)>INT32_MAX||(drawables>>32)>INT32_MAX)return 0;
 __atomic_store_n(&widget_decoration_drawables,drawables,__ATOMIC_RELEASE);
 return 1;
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_set_step_backdrop(uint64_t rule,uint32_t root){
 __atomic_store_n(&step_root_drawable,root,__ATOMIC_RELAXED);
 __atomic_store_n(&step_backdrop_rule,rule,__ATOMIC_RELEASE);
 return 1;
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_step_backdrop_receipt(){
 const uint64_t hits=__atomic_load_n(&step_backdrop_hits,__ATOMIC_RELAXED);
#ifdef LIQUIDTAB_LSP_INPROCESS
 return (hits<<1)|bool(material_roles.step_background_setter);
#else
 return hits<<1;
#endif
}
#ifdef LIQUIDTAB_LSP_INPROCESS
extern "C" __attribute__((visibility("hidden"))) uintptr_t mi_home_step_background_resource(
 uintptr_t controller,uintptr_t heap,uintptr_t nil,uintptr_t resource){
 const auto rule=__atomic_load_n(&step_backdrop_rule,__ATOMIC_ACQUIRE);
 if(!rule||!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE))return resource;
 const Heap h{heap<<32,nil,0};
 const auto& site=material_roles.remote_view_identity;
 const auto& decoration=material_roles.widget_decoration;
 const auto id=dart_integer(resource,decoration.mint_cid,h);
 const bool inner=id==int64_t(rule>>32);
 const bool outer=id!=0&&id==__atomic_load_n(&step_root_drawable,__ATOMIC_RELAXED);
 if((!inner&&!outer)||!h.object(controller)||!dart_text(h.ref(controller,site.package_name),
     decoration.string_cid,"com.mi.health",h))return resource;
 const auto view=dart_integer(h.ref(controller,site.view_id),decoration.mint_cid,h);
 if(!((inner&&view==uint32_t(rule))||(outer&&view==0x01020000)))return resource;
 if(__atomic_add_fetch(&step_backdrop_hits,1,__ATOMIC_RELAXED)==1&&report_widget_handoff)
  report_widget_handoff();
 // The native zero-resource setter clears the decorative view's fill. The
 // independent android.R.id.widget_frame still provides the glass backdrop.
 return 0;
}
#endif
extern "C" __attribute__((visibility("hidden"))) uint64_t mi_home_widget_decoration_resource(
 uint64_t id,uintptr_t heap,uintptr_t nil,uintptr_t frame){
#ifdef LIQUIDTAB_LSP_INPROCESS
 const auto drawables=__atomic_load_n(&widget_decoration_drawables,__ATOMIC_ACQUIRE);
 const auto layouts=__atomic_load_n(&widget_decoration_layouts,__ATOMIC_ACQUIRE);
 if(!drawables||id!=uint32_t(drawables)||!layouts||!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE))return id;
 const auto& sites=material_roles.widget_decoration;
 const Heap h{heap<<32,nil,0};
 __atomic_fetch_or(&widget_decoration_stages,1u,__ATOMIC_RELAXED);
 bool image=false;
 for(unsigned depth=0;depth<24;++depth){
  const auto pc=read<uintptr_t>(frame,8)-dart;
  const auto parent=read<uintptr_t>(frame);
  if(parent<=frame||parent-frame>16384||(parent&7))break;
  frame=parent;
  if(pc>sites.image_begin&&pc<sites.image_end)image=true;
  if(pc<=sites.inflate_begin||pc>=sites.inflate_end)continue;
  if(!image)break;
  __atomic_fetch_or(&widget_decoration_stages,2u,__ATOMIC_RELAXED);
  const auto payload=read<uintptr_t>(frame,sites.payload_spill);
  if(!h.object(payload)||!dart_text(h.ref(payload,sites.package_field),sites.string_cid,"com.mi.health",h))break;
  const auto raw=read<uint32_t>(payload,sites.layout_field);
  const auto number=h.base+raw;
  const int64_t layout=(raw&1)?(h.cid(number)==sites.mint_cid?read<int64_t>(number,7):0):int32_t(raw)>>1;
  if(layout<=0||layout>INT32_MAX)break;
  __atomic_store_n(&widget_decoration_seen_layout,unsigned(layout),__ATOMIC_RELAXED);
  if(layout!=uint32_t(layouts)&&layout!=(layouts>>32))break;
  __atomic_fetch_or(&widget_decoration_stages,4u,__ATOMIC_RELAXED);
  if(__atomic_add_fetch(&widget_decoration_hits,1,__ATOMIC_RELAXED)==1&&report_widget_handoff)
   report_widget_handoff();
  return drawables>>32;
 }
 if(__atomic_add_fetch(&widget_decoration_rejected,1,__ATOMIC_RELAXED)==1&&report_widget_handoff)
  report_widget_handoff();
#endif
 return id;
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_set_calendar_backdrop_palette(uint64_t rule,uint32_t light){
 __atomic_store_n(&calendar_light_color,light,__ATOMIC_RELAXED);
 __atomic_store_n(&calendar_tint_rule,rule,__ATOMIC_RELEASE);
 return 1;
}
extern "C" __attribute__((visibility("default"))) void mi_home_calendar_tint_counts(uint64_t*out){
#ifdef LIQUIDTAB_LSP_INPROCESS
 out[0]=material_roles.calendar_tint.route!=0;
#else
 out[0]=0;
#endif
 out[1]=__atomic_load_n(&calendar_tint_rule,__ATOMIC_ACQUIRE);
 out[2]=__atomic_load_n(&calendar_tint_applied,__ATOMIC_RELAXED);
 out[3]=__atomic_load_n(&calendar_tint_stages,__ATOMIC_RELAXED);
}
extern "C" __attribute__((visibility("hidden"))) double mi_home_calendar_tint_luma(
 uintptr_t,uintptr_t heap,uintptr_t nil,uintptr_t frame,uintptr_t pool,double luminance){
#ifdef LIQUIDTAB_LSP_INPROCESS
 const auto rule=__atomic_load_n(&calendar_tint_rule,__ATOMIC_ACQUIRE);
 if(!rule||!(luminance>=0.&&luminance<=1.)||!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE))return luminance;
 const auto& site=material_roles.calendar_tint;
 const auto& identity=material_roles.remote_view_identity;
 const Heap h{heap<<32,nil,0};
 auto stage=[](unsigned bit){
  if(!(__atomic_load_n(&calendar_tint_stages,__ATOMIC_RELAXED)&bit)&&
     !(__atomic_fetch_or(&calendar_tint_stages,bit,__ATOMIC_RELAXED)&bit)&&report_widget_handoff)
   report_widget_handoff();
 };
 stage(1);

 const auto list=read<uintptr_t>(frame,site.list_spill);
 const auto index=read<int64_t>(frame,site.index_spill);
 auto list_item=[&](uintptr_t items,int64_t offset){
  if(!h.object(items)||offset<0||offset>64)return uintptr_t(0);
  const auto length=read<uint32_t>(items,site.list_length);
  if((length&1)||length<=2*offset)return uintptr_t(0);
  const auto data=h.ref(items,site.list_data);
  if(!h.object(data))return uintptr_t(0);
  return h.ref(data,site.array_start+4*offset);
 };
 auto controller=[&](uintptr_t view){
  if(h.cid(view)-site.view_first>=site.view_count)return uintptr_t(0);
  return h.ref(view,identity.controller);
 };
 auto id_of=[&](uintptr_t view_controller){
  if(!h.object(view_controller))return int64_t(0);
  return dart_integer(h.ref(view_controller,identity.view_id),material_roles.widget_decoration.mint_cid,h);
 };
 auto first_child=[&](uintptr_t parent_controller){
  if(h.cid(parent_controller)-site.group_first>=site.group_count)return uintptr_t(0);
  auto child=list_item(h.ref(parent_controller,site.children),0);
  const auto cid=h.cid(child);
  for(unsigned i=0;i<site.wrapper_count;++i){
   const auto wrapper=site.wrappers[i];
   if(wrapper.cid!=cid)continue;
   child=h.ref(child,wrapper.field);
   break;
  }
  return controller(child);
 };
 const auto target=controller(list_item(list,index));
 if(id_of(target)!=0x01020018)return luminance;
 stage(2);
 if(!dart_text(h.ref(target,identity.package_name),material_roles.widget_decoration.string_cid,
    "com.android.calendar",h))return luminance;
 stage(4);
 const auto content=first_child(target);
 const auto header=first_child(content);
 if(id_of(first_child(header))!=uint32_t(rule))return luminance;
 stage(8);
 // The provider may rebuild before the manager receives the theme change.
 // Accept either verified default resource value at the same background node.
 const auto color=read<uintptr_t>(frame,site.color_spill);
 const auto transparent=read<uintptr_t>(pool,site.transparent_pool);
 const unsigned color_class=h.cid(transparent);
 if(!color_class||h.cid(color)!=color_class||
    read<double>(transparent,site.color_channels[0])!=0.)return luminance;
 stage(16);
 const uint32_t dark=rule>>32;
 const uint32_t light=__atomic_load_n(&calendar_light_color,__ATOMIC_RELAXED);
 bool matches_dark=true,matches_light=true;
 for(unsigned i=0;i<4;++i){
  const double channel=read<double>(color,site.color_channels[i]);
  const unsigned shift=24-8*i;
  matches_dark&=fabs(channel-double(dark>>shift&255u)/255.)<.5/255.;
  matches_light&=fabs(channel-double(light>>shift&255u)/255.)<.5/255.;
 }
 if(!matches_dark&&!matches_light)return luminance;
 if(__atomic_add_fetch(&calendar_tint_applied,1,__ATOMIC_RELAXED)==1&&report_widget_handoff)
  report_widget_handoff();
 // Send this one background through Flutter's transparent fill path. The
 // owned glass pass supplies its tint and the remaining widget views paint normally.
 return 0.;
#else
 return luminance;
#endif
}
static bool enqueue(Pair p,unsigned role){
 if(home_surface_role::widget(role))++widget_owner_trace.captured;
 if(!role||!p.object||!p.control||(read<uintptr_t>(reinterpret_cast<uintptr_t>(p.object))!=engine+kVtGlassFilter&&read<uintptr_t>(reinterpret_cast<uintptr_t>(p.object))!=engine+kVtComposeFilter&&read<uintptr_t>(reinterpret_cast<uintptr_t>(p.object))!=engine+kVtClassicBlurRect))return false;
 uint64_t a=__atomic_load_n(&head,__ATOMIC_RELAXED),b=__atomic_load_n(&tail,__ATOMIC_ACQUIRE);
 if(a-b>=256){++stats.overflow;return false;}
 // The factory and backdrop update can expose the same native object.
 if(exact_desktop_filter(role))for(uint64_t i=b;i<a;++i){
  const auto& item=queue[i&255];
  if(item.role==role&&item.pair.object==p.object&&item.pair.control==p.control)return true;
 }
 home_engine_shared::retain(p);
 queue[a&255]={p,role};__atomic_store_n(&head,a+1,__ATOMIC_RELEASE);++stats.queued;
 if(home_surface_role::widget(role))__atomic_add_fetch(&widget_filter_epoch,1,__ATOMIC_RELEASE);
 if(role==home_surface_role::kLargeFolder)__atomic_add_fetch(&folder_filter_epoch,1,__ATOMIC_RELEASE);
 return true;
}
extern "C" __attribute__((visibility("default"))) unsigned mi_home_widget_filter_epoch(){
 return __atomic_load_n(&widget_filter_epoch,__ATOMIC_ACQUIRE);
}
extern "C" __attribute__((visibility("default"))) unsigned mi_home_folder_filter_epoch(){
 return __atomic_load_n(&folder_filter_epoch,__ATOMIC_ACQUIRE);
}
extern "C" __attribute__((visibility("default"))) void mi_home_folder_role_counts(uint64_t*out){
#ifdef LIQUIDTAB_LSP_INPROCESS
 out[0]=material_roles.large_folder.controller_cid!=0;
#else
 out[0]=0;
#endif
 out[1]=__atomic_load_n(&folder_large_seen,__ATOMIC_RELAXED);
 out[2]=__atomic_load_n(&folder_small_seen,__ATOMIC_RELAXED);
 out[3]=__atomic_load_n(&folder_owner_mismatch,__ATOMIC_RELAXED);
 out[4]=__atomic_load_n(&folder_mode_mismatch,__ATOMIC_RELAXED);
 out[5]=mi_home_folder_filter_epoch();
}
extern "C" __attribute__((visibility("default"))) unsigned mi_home_widget_clone_matches(){
 return __atomic_load_n(&widget_clone_matches,__ATOMIC_RELAXED);
}
static bool capture_wrapper(uintptr_t wrapper,unsigned role,const Heap&h){
 if(h.cid(wrapper)!=kwrapperCid)return false;uintptr_t inner=h.ref(wrapper,7);if(!h.object(inner))return false;
 uintptr_t table=read<uintptr_t>(inner,7);if(!table||table&7)return false;
 uintptr_t holder=read<uintptr_t>(table);if(!holder||holder&7)return false;
 const auto pair=read<Pair>(holder,48);
 if(!pair.object||!pair.control)return false;
 return enqueue(pair,role);
}
static void register_signature(uintptr_t,unsigned);
static Signature signature(uintptr_t,unsigned);
static bool same(const Signature&,const Signature&);
static void capture_filter(uintptr_t f,unsigned role,const Heap&h){
 if(role==4&&h.cid(f)==kMenuClassicCid){
  register_menu_animation(f,h);MenuGraphSignature sig{};uintptr_t wrapper=h.ref(f,111);
  if(menu_animation_graph(f,h,sig)&&menu_animation_owned(sig)&&h.cid(wrapper)==kwrapperCid)capture_wrapper(wrapper,4,h);return;
 }
 if(role==4&&h.cid(f)==kComposeDartCid){register_menu_graph(f,h);uintptr_t wrapper=h.ref(f,15);if(h.cid(wrapper)==kwrapperCid)capture_wrapper(wrapper,4,h);return;}
 if(h.cid(f)!=kglassCid)return;register_signature(f,role);uintptr_t wrapper=h.ref(f,kglassWrapperField);
 if(!exact_desktop_filter(role)){pending_desktop_filters.forget(f,widget_ui_frame);}
 if(h.cid(wrapper)==kwrapperCid){capture_wrapper(wrapper,role,h);return;}
 // A floating desktop item may paint before the next tree scan.
 // Transfer its verified role at the native getter, without waiting a frame.
 if(exact_desktop_filter(role)){
  pending_desktop_filters.remember(f,widget_ui_frame,signature(f,role));
  expect_desktop_native();
 }
}
static void capture_backdrop_layer_filter(uintptr_t render,uintptr_t current,unsigned role,const Heap&h,unsigned live_folder){
#ifdef LIQUIDTAB_LSP_INPROCESS
 if(!live_folder&&role!=home_surface_role::kLargeFolder)return;
 const auto& sites=material_roles.folder_layer;
 if(!sites.layer_cid)return;
 const auto handle=h.ref(render,sites.handle_field);
 if(!h.object(handle))return;
 const auto layer=h.ref(handle,sites.layer_field);
 if(h.cid(layer)!=sites.layer_cid)return;
 const auto filter=h.ref(layer,sites.filter_field);
 if(h.cid(filter)!=kglassCid)return;
 if(live_folder&&sites.scene_identity){
  // The same filter value can be retained by more than one folder. Only
  // the submitted BackdropFilterLayer identifies its actual owner.
  bind_folder_scene(native_layer_id(layer,h),live_folder);
 }
 if(role!=home_surface_role::kLargeFolder)return;
 if(capture_wrapper(h.ref(filter,kglassWrapperField),role,h)){
  __atomic_add_fetch(&folder_layer_captures,1,__ATOMIC_RELAXED);
  if(filter!=current)__atomic_add_fetch(&folder_layer_retained,1,__ATOMIC_RELAXED);
 }
#endif
}
extern "C" __attribute__((visibility("default"))) void mi_home_folder_layer_counts(uint64_t* out){
#ifdef LIQUIDTAB_LSP_INPROCESS
 out[0]=material_roles.folder_layer.layer_cid!=0;
#else
 out[0]=0;
#endif
 out[1]=__atomic_load_n(&folder_layer_captures,__ATOMIC_RELAXED);
 out[2]=__atomic_load_n(&folder_layer_retained,__ATOMIC_RELAXED);
#ifdef LIQUIDTAB_LSP_INPROCESS
 out[3]=material_roles.folder_layer.scene_identity&&native_widget_clip_id;
#else
 out[3]=0;
#endif
 out[4]=__atomic_load_n(&large_folder_scene_bindings,__ATOMIC_RELAXED);
 out[5]=__atomic_load_n(&small_folder_scene_bindings,__ATOMIC_RELAXED);
}
static void capture_render_filter(uintptr_t element,unsigned role,const Heap&h,unsigned live_folder=0){
 if(!home_surface_role::unique(role)||h.cid(element)!=kMenuRenderElementCid)return;
 auto render=h.ref(element,kMenuElementRenderField);if(h.cid(render)!=kMenuRenderCid)return;
 const auto filter=h.ref(render,kMenuRenderFilterField);
 capture_filter(filter,role,h);
 capture_backdrop_layer_filter(render,filter,role,h,live_folder);
}
static Signature signature(uintptr_t object,unsigned role){Signature s{};s.role=role;for(unsigned i=0;i<sizeof(kPrimitiveOffsets)/sizeof(unsigned);i++)s.bits[i]=read<uint64_t>(object,kPrimitiveOffsets[i]);return s;}
static bool same(const Signature&a,const Signature&b){return __builtin_memcmp(a.bits,b.bits,sizeof(a.bits))==0;}
static void register_signature(uintptr_t filter,unsigned role){
 if(exact_desktop_filter(role))return;
 Signature s=signature(filter,role);for(unsigned i=0;i<signature_count;i++)if(same(signatures[i],s)){signatures[i].role|=role;return;}
 if(signature_count<128)signatures[signature_count++]=s;else ++stats.overflow;
}
extern "C" __attribute__((visibility("hidden"))) void mi_home_role_factory(uintptr_t filter,uintptr_t state,uintptr_t heap,uintptr_t nil,uintptr_t dispatch,uintptr_t pool){
 if(!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE))return;++stats.factory;Heap h{heap<<32,nil,0,pool};
 if(h.cid(filter)!=kglassCid||!h.object(state))return;
 unsigned cid=h.cid(state);if(cid>=20000)return;uintptr_t build=read<uintptr_t>(dispatch,(cid+kstateBuildSlot)*8);
 if(build!=dart+kgenericBuild&&build!=dart+kdockBuild)return;
 uintptr_t context=h.ref(state,15);if(h.cid(context)!=kstatefulCid||h.ref(context,63)!=state)return;
 unsigned role=ancestor_role(context,h);if(!role)return;
 if(exact_desktop_filter(role)){capture_filter(filter,role,h);return;}
 pending_desktop_filters.forget(filter,widget_ui_frame);
 register_signature(filter,role);
}
extern "C" __attribute__((visibility("hidden"))) void mi_home_role_native(uintptr_t source,uintptr_t wrapper,uintptr_t heap,uintptr_t nil){
 if(!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE))return;++stats.native;Heap h{heap<<32,nil,0};if(h.cid(source)!=kglassCid)return;
 if(h.cid(wrapper)==kwrapperCid){
  if(draw_owner)draw_owner->native_ready();
  else if(widget_waiting_for_draw)widget_native_before_draw=true;
 }
 Signature s=signature(source,0);
 unsigned pendingRole=0;
 if(h.cid(wrapper)==kwrapperCid&&pending_desktop_filters.take(source,widget_ui_frame,[&](const Signature&stamp){
    pendingRole=stamp.role;return same(stamp,s);})&&capture_wrapper(wrapper,pendingRole,h)){
  widget_repaint_pending=true;
  if(home_surface_role::widget(pendingRole)&&
     __atomic_add_fetch(&widget_lazy_handoffs,1,__ATOMIC_RELAXED)==1&&report_widget_handoff)report_widget_handoff();
  return;
 }
 unsigned role=0;for(unsigned i=0;i<signature_count;i++)if(same(signatures[i],s))role|=signatures[i].role;
 if((role=home_surface_role::unique(role)))capture_wrapper(wrapper,role,h);
}
extern "C" __attribute__((visibility("hidden"))) void mi_home_menu_compose_native(uintptr_t source,uintptr_t wrapper,uintptr_t heap,uintptr_t nil){
 if(!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE))return;++menu_graph_stats.ready;Heap h{heap<<32,nil,0};if(h.cid(source)!=kComposeDartCid)return;MenuGraphSignature s{};if(!menu_graph_build(source,h,s)){++menu_graph_stats.unsupported;return;}
 if(menu_graph_owned(s)){capture_wrapper(wrapper,4,h);++menu_graph_stats.matched;return;}++menu_graph_stats.rejected;
}
extern "C" __attribute__((visibility("hidden"))) void mi_home_menu_classic_native(uintptr_t source,uintptr_t wrapper,uintptr_t heap,uintptr_t nil){
 if(!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE))return;Heap h{heap<<32,nil,0};MenuGraphSignature s{};
 if(!menu_animation_graph(source,h,s))return;++animation_stats.native_ready;
 if(menu_animation_owned(s)){capture_wrapper(wrapper,4,h);++animation_stats.native_matched;}
}
extern "C" __attribute__((visibility("default"))) void mi_home_set_animation_glass(int value){
 __atomic_store_n(&animation_glass,value!=0&&transition_ready,__ATOMIC_RELEASE);
 __atomic_store_n(&opacity_glass,value!=0&&opacity_ready,__ATOMIC_RELEASE);
}
extern "C" __attribute__((visibility("hidden"))) bool mi_home_menu_animation_begin(double radius){
 bool active=__atomic_load_n(&enabled,__ATOMIC_ACQUIRE)&&__atomic_load_n(&animation_glass,__ATOMIC_ACQUIRE);++animation_stats.gate_enter;
 auto*gate=zero_reveals.find(static_cast<unsigned>(syscall(__NR_gettid)),true);bool zero=gate&&gate->begin(active,radius);if(zero)++animation_stats.gate_zero;return zero;
}
extern "C" __attribute__((visibility("hidden"))) bool mi_home_menu_animation_end(){auto*gate=zero_reveals.find(static_cast<unsigned>(syscall(__NR_gettid)),false);bool zero=gate&&gate->end();if(zero)++animation_stats.gate_restored;return zero;}
static void unknown(uintptr_t pc,unsigned cid){for(unsigned i=0;i<stats.unknown_count;i++)if(stats.unknown[i].pc==pc)return;if(stats.unknown_count<32)stats.unknown[stats.unknown_count++]={pc,cid};}
struct Visit {uintptr_t element;unsigned depth;};static thread_local Visit pending[16384];static thread_local uintptr_t map_pending[4096];
static bool widget_timing_active(){return widget_timing_ready&&__atomic_load_n(&enabled,__ATOMIC_ACQUIRE)&&__atomic_load_n(&animation_glass,__ATOMIC_ACQUIRE)&&__atomic_load_n(&widget_animation_enabled,__ATOMIC_ACQUIRE);}
static bool widget_key(uintptr_t tag,const Heap&h,home_widget_timing::Key&key){if(h.cid(tag)!=kWidgetTiming_tag_cid)return false;key={h.base,read<int64_t>(tag,kWidgetTiming_tag_first),read<int64_t>(tag,kWidgetTiming_tag_second)};return true;}
extern "C" __attribute__((visibility("default"))) void mi_home_set_widget_animation(uint64_t value){
 const unsigned next=value==1;
 if(__atomic_exchange_n(&widget_animation_enabled,next,__ATOMIC_ACQ_REL)!=next)
  __atomic_add_fetch(&bootstrap_generation,1,__ATOMIC_RELEASE);
}
extern "C" __attribute__((visibility("default"))) uintptr_t mi_home_widget_timing_metrics(){return reinterpret_cast<uintptr_t>(&widget_timing_trace);}
extern "C" __attribute__((visibility("hidden"))) void mi_home_widget_alpha(uintptr_t context,uintptr_t heap,uintptr_t nil,double*alpha,uintptr_t inner){
 if(!widget_timing_active())return;Heap h{heap<<32,nil,0};if(!h.object(context))return;
 auto parent=h.ref(context,kWidgetTiming_parent_field);if(!h.object(parent))return;home_widget_timing::Key key;
 if(!widget_key(h.ref(parent,kWidgetTiming_flight_tag_field),h,key))return;
 auto direction=h.ref(context,kWidgetTiming_direction_field);if(!h.object(direction))return;auto index=read<int64_t>(direction,7);++widget_timing_trace.flight;
 if(index==0){++widget_timing_trace.opening;if(h.object(h.ref(context,kWidgetTiming_image_field))){bool moving=false;if(h.object(inner)){auto value=h.ref(inner,kWidgetTiming_inner_scale_field);if(h.object(value)){double scale=read<double>(value,7);moving=scale>0&&scale<20&&(scale<0.9999||scale>1.0001);}}(void)moving;++widget_timing_trace.emitted;}}
 else if(index==1){++widget_timing_trace.closing;double a=*alpha,b=home_widget_timing::closing_alpha(a);*alpha=b;widget_timing_trace.before=a;widget_timing_trace.after=b;if(a!=b)++widget_timing_trace.remapped;}
}
extern "C" __attribute__((visibility("hidden"))) void mi_home_widget_source_alpha(uintptr_t widget,uintptr_t heap,uintptr_t nil,double*alpha){
 if(!widget_timing_active())return;Heap h{heap<<32,nil,0};if(h.cid(widget)!=kWidgetTiming_source_cid)return;home_widget_timing::Key key;if(!widget_key(h.ref(widget,kWidgetTiming_source_tag_field),h,key))return;++widget_timing_trace.source;
 bool visible=h.ref(widget,kWidgetTiming_source_show_field)==nil+48;auto token=read<int64_t>(widget,kWidgetTiming_source_token_field);
 bool hold=widget_handoffs.source(key,token,visible,widget_ui_frame);if(!visible)++widget_timing_trace.hidden;
 // The live MAML child is just the clock face; its glass is in the source
 // cached overlay. Keeping the live child alone still exposes empty corners.
 // Hold that existing image at full opacity until native geometry moves.
 bool image=h.object(h.ref(widget,kWidgetTiming_source_image_field));
 auto&r=widget_source_history.rows[widget_source_history.count++&63];r={widget_ui_frame,(visible?1u:0u)|(image?2u:0u)|(hold?4u:0u),alpha[0],alpha[2],alpha[0]};
 if(hold&&image&&alpha[0]<1){alpha[0]=1;r.output=1;++widget_timing_trace.held;}

}
extern "C" __attribute__((visibility("hidden"))) void mi_home_role_bootstrap(uintptr_t binding,uintptr_t heap,uintptr_t nil,uintptr_t dispatch,uintptr_t isolate,uintptr_t pool){
 if(!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE))return;
 ++widget_ui_frame;
 // A lazily materialized filter can become owned after the frame's layer
 // tree was prepared. Coalesce these events into one follow-up frame.
 if(widget_repaint_pending&&request_widget_frame&&request_widget_frame())widget_repaint_pending=false;
 if(__atomic_exchange_n(&widget_timing_reset,0,__ATOMIC_ACQ_REL))widget_handoffs.clear();
 const unsigned generation=__atomic_load_n(&bootstrap_generation,__ATOMIC_ACQUIRE);
 if(bootstrap_generation_seen!=generation){
  for(auto& owner:bootstrap_owners)owner={};
  draw_owner=nullptr;bootstrap_generation_seen=generation;
 }
 home_widget_discovery::Owner* owner=nullptr;
 for(auto& candidate:bootstrap_owners)if(candidate.isolate==isolate||!candidate.isolate){owner=&candidate;break;}
 if(!owner||!isolate)return;
 draw_owner=owner;owner->isolate=isolate;
 if(widget_waiting_for_draw)owner->expect_native();
 if(widget_native_before_draw)owner->native_ready();
 if(folder_layer_mounted)owner->layer_mounted();
 if(widget_clip_mount_pending)owner->ready=true;
 widget_waiting_for_draw=widget_native_before_draw=false;
 folder_layer_mounted=false;
 if(!owner->due(widget_ui_frame)){
  if(widget_clip_mount_pending&&request_widget_frame)widget_repaint_pending=!request_widget_frame();
  return;
 }
 widget_clip_mount_pending=false;
 Heap h{heap<<32,nil,dispatch,pool};if(!h.object(binding))return;
 uintptr_t root=h.ref(binding,291);if(!h.object(root))return;
 const bool followup=!owner->initial;
 const unsigned widget_epoch=mi_home_widget_filter_epoch();
 const unsigned folder_epoch=mi_home_folder_filter_epoch();
 owner->scanned(widget_ui_frame);
 ++stats.bootstrap;unsigned count=0,top=0;pending[top++]={root,0};
 unsigned collection_budget=32768;
#ifdef LIQUIDTAB_LSP_INPROCESS
 WidgetClipCandidate widget_clips[64]{};
#endif
 auto push=[&](uintptr_t child,uintptr_t parent,unsigned depth){if(h.object(child)&&h.ref(child,7)==parent&&depth<1024&&top<16384)pending[top++]={child,depth};};
 while(top&&count++<32768){Visit v=pending[--top];auto e=v.element;++stats.nodes;
  unsigned sr=state_role(e,h);if(home_surface_role::folder(sr))++stats.folders;if(sr==2)++stats.searches;
  uintptr_t widget=h.ref(e,23);
#ifdef LIQUIDTAB_LSP_INPROCESS
  collect_widget_clip(e,h,widget_clips);
#endif
  if(h.cid(widget)==kbackdropCid){
   unsigned live_folder=0;
   unsigned role=ancestor_role(e,h,&live_folder);
   if(!followup||live_folder||exact_desktop_filter(role)){
    if(!followup&&menu_binding_ready&&h.cid(h.ref(widget,15))==kMenuClassicCid)register_menu_animation(h.ref(widget,15),h,role==4);
    if(!followup&&menu_binding_ready&&h.cid(h.ref(widget,15))==kComposeDartCid)register_menu_graph(h.ref(widget,15),h,role==4);
    if(role){capture_filter(h.ref(widget,15),role,h);capture_render_filter(e,role,h,live_folder);++stats.filters;}
   }
  }
  if(!followup&&sr==2){uintptr_t a=e;for(unsigned n=0;n<64&&h.object(a);++n){auto w=h.ref(a,23);if(h.cid(w)==kbackdropCid){capture_filter(h.ref(w,15),2,h);capture_render_filter(a,2,h);++stats.filters;}a=h.ref(a,7);}}
  unsigned cid=h.cid(e);if(cid>=20000)continue;uintptr_t visitor=read<uintptr_t>(dispatch,(cid+kchildVisitSlot)*8);const ChildContract* c=nullptr;
  for(const auto&row:kChildContracts)if(row.pc&&visitor==dart+row.pc){c=&row;break;}
  // Shared empty visitor is verified directly (no child reads or Dart call).
  if(!c){if(visitor>=dart&&visitor<dart+0x2000000&&read<uint32_t>(visitor)==0xaa1603e0&&read<uint32_t>(visitor,4)==0xd65f03c0)continue;unknown(visitor-dart,cid);continue;}
  if(c->kind==3){uintptr_t map=h.ref(e,c->offset);if(h.cid(map)!=kmapCid){unknown(visitor-dart,h.cid(map));continue;}
   uintptr_t node=h.ref(map,35);unsigned mc=0,mn=0,node_cid=h.cid(node);if(h.object(node))map_pending[mc++]=node;
   while(mc&&mn++<4096&&collection_budget){--collection_budget;node=map_pending[--mc];if(h.cid(node)!=node_cid)continue;push(h.ref(node,23),e,v.depth+1);
    for(int off=15;off<=19;off+=4){uintptr_t child=h.ref(node,off);if(h.object(child)&&h.cid(child)==node_cid&&mc<4096)map_pending[mc++]=child;}}
   if(mc)++stats.overflow;
  }
  if(c->kind==1){push(h.ref(e,c->offset),e,v.depth+1);if(c->extra)push(h.ref(e,c->extra),e,v.depth+1);}
  if(c->kind==2){uintptr_t list=h.ref(e,c->offset);unsigned lc=h.cid(list);if(lc!=90&&lc!=92){unknown(visitor-dart,lc);continue;}int32_t length=read<int32_t>(list,11)>>1;if(length<0||length>4096)continue;
   uintptr_t data=lc==92?h.ref(list,15):list;if(h.cid(data)!=90)continue;
   if(unsigned(length)>collection_budget){++stats.overflow;continue;}
   collection_budget-=length;
   for(int i=0;i<length;i++)push(h.ref(data,15+4*i),e,v.depth+1);
  }
 }
#ifdef LIQUIDTAB_LSP_INPROCESS
 bool new_widget_clip=false;
 if(!top)for(const auto& clip:widget_clips){
  if(!clip.layer)break;
  if(!clip.role)continue;
  const uint64_t entry=(clip.layer<<2)|clip.role;
  if(__atomic_exchange_n(&widget_clip_ids[clip.layer%256],entry,__ATOMIC_ACQ_REL)!=entry){
   new_widget_clip=true;
   __atomic_add_fetch(&widget_clip_claims,1,__ATOMIC_RELAXED);
  }
 }
 if(new_widget_clip)widget_repaint_pending=true;
#endif
 if(top)++stats.overflow;
 __builtin_memset(pending,0,sizeof(pending));__builtin_memset(map_pending,0,sizeof(map_pending));
 if((widget_epoch!=mi_home_widget_filter_epoch()||folder_epoch!=mi_home_folder_filter_epoch())&&request_widget_frame)
  widget_repaint_pending=!request_widget_frame();
}
static void release(Pair&p){home_engine_shared::release(p,reinterpret_cast<home_engine_shared::ReleaseOwner>(engine+kEngineReleaseTexture));}
static uint64_t equivalence_key(const void* filter){
 if(!filter)return 0;
 const auto ptr=reinterpret_cast<uintptr_t>(filter);
 const auto type=read<uintptr_t>(ptr);
 if(type!=engine+kVtComposeFilter)return type;
 // Native Compose alias matching already requires these same two owners.
 const uint64_t outer=read<uintptr_t>(ptr,40),inner=read<uintptr_t>(ptr,56);
 return ((outer>>4)^(inner*0x9e3779b97f4a7c15ull))|1;
}
static void consume(){uint64_t b=__atomic_load_n(&tail,__ATOMIC_RELAXED),a=__atomic_load_n(&head,__ATOMIC_ACQUIRE);while(b<a){auto v=queue[b&255];
 const auto i=retained_index.find(v.pair.object,[](unsigned slot,const void*key){return retained[slot].pair.object==key;});
 if(i<retained_count){retained[i].role|=v.role;release(v.pair);}else{const unsigned slot=retained_slots.select(v.role);
  if(slot==home_role_cache::capacity){release(v.pair);++stats.overflow;}else{
   retained_index.replace(slot,retained[slot].pair.object,v.pair.object);
   retained_equivalence.replace(slot,equivalence_key(retained[slot].pair.object),equivalence_key(v.pair.object));
   release(retained[slot].pair);retained[slot]=v;}}
 ++b;__atomic_store_n(&tail,b,__ATOMIC_RELEASE);}}
static unsigned exact_filter_roles(void*key){
 auto roles=[key](const auto&index,const auto&entries){
  return index.roles(key,[&](unsigned slot,const void*object){
   return entries[slot].pair.object==object?entries[slot].role:0u;
  });
 };
 return roles(retained_index,retained)|roles(widget_index,widget_clones)|roles(folder_index,folder_clones);
}
extern "C" __attribute__((visibility("default"))) void mi_home_copy_filter_role(void*source,const Pair*result,bool widgetEnabled){
 if(!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE)||!widget_clone_shape_ready||!result->object||
    !result->control||!source||result->object==source||
    !(mi_home_folder_filter_epoch()||(widgetEnabled&&mi_home_widget_filter_epoch())))return;
 const auto type=engine+kVtGlassFilter;
 if(read<uintptr_t>(reinterpret_cast<uintptr_t>(source))!=type||
    read<uintptr_t>(reinterpret_cast<uintptr_t>(result->object))!=type)return;
 pthread_mutex_lock(&mutex);consume();
 const unsigned exact=home_surface_role::unique(exact_filter_roles(source));
 const bool widget=home_surface_role::widget(exact);
 if(exact==home_surface_role::kLargeFolder||(widget&&widgetEnabled)){
  const unsigned slot_number=(widget?widget_clone_cursor++:folder_clone_cursor++)&63;
  auto& slot=widget?widget_clones[slot_number]:folder_clones[slot_number];
  auto& index=widget?widget_index:folder_index;
  index.replace(slot_number,slot.pair.object,result->object);
  home_engine_shared::retain(*result);
  release(slot.pair);slot={*result,exact};
 }
 pthread_mutex_unlock(&mutex);
 if(widget&&widgetEnabled&&__atomic_add_fetch(&widget_native_handoffs,1,__ATOMIC_RELAXED)==1&&report_widget_handoff)report_widget_handoff();
}
extern "C" __attribute__((visibility("default"))) void mi_home_widget_handoff_counts(uint64_t*out){
 out[0]=__atomic_load_n(&widget_lazy_handoffs,__ATOMIC_RELAXED);
 out[1]=__atomic_load_n(&widget_native_handoffs,__ATOMIC_RELAXED);
}
extern "C" __attribute__((visibility("default"))) unsigned mi_home_exact_filter_roles(void* filter){
 if(!filter||!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE))return 0;
 pthread_mutex_lock(&mutex);
 consume();
 const unsigned roles=exact_filter_roles(filter);
 pthread_mutex_unlock(&mutex);
 return roles;
}
extern "C" __attribute__((visibility("default"))) int mi_home_filter_role(void*filter){
 if(!filter||!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE))return 0;
 const auto address=reinterpret_cast<uintptr_t>(filter);
 const auto vt=read<uintptr_t>(address);
 if(vt!=engine+kVtGlassFilter&&(!menu_binding_ready||
    (vt!=engine+kVtClassicBlurRect&&vt!=engine+kVtComposeFilter)))return 0;
 pthread_mutex_lock(&mutex);consume();
 const unsigned exact=exact_filter_roles(filter);
 if(exact){pthread_mutex_unlock(&mutex);return home_surface_role::resolved(exact,0);}
 const auto key=equivalence_key(filter);
 const unsigned role=retained_equivalence.roles(key,[&](unsigned slot,uint64_t){
  const auto& entry=retained[slot];
  auto* object=entry.pair.object;
  const auto native=reinterpret_cast<uintptr_t>(object);
  if(read<uintptr_t>(native)!=vt)return 0u;
  if(vt==engine+kVtComposeFilter){
   const bool same=read<uintptr_t>(native,40)==read<uintptr_t>(address,40)&&
    read<uintptr_t>(native,56)==read<uintptr_t>(address,56);
   return same?entry.role:0u;
  }
  if(vt==engine+kVtGlassFilter&&exact_desktop_filter(entry.role)&&
     (!widget_clone_shape_ready||memcmp(static_cast<const unsigned char*>(object)+8,
                                      static_cast<const unsigned char*>(filter)+8,32)))return 0u;
  const auto equals=vt==engine+kVtGlassFilter?kNativeGlassEquals:kNativeClassicEquals;
  return reinterpret_cast<bool(*)(void*,void*)>(engine+equals)(object,filter)?entry.role:0u;
 });
 if(home_surface_role::widget(role))__atomic_add_fetch(&widget_clone_matches,1,__ATOMIC_RELAXED);
 pthread_mutex_unlock(&mutex);return home_surface_role::resolved(0,role);
}
extern "C" __attribute__((visibility("hidden"))) void mi_home_menu_widget(uintptr_t widget,uintptr_t context,uintptr_t heap,uintptr_t nil,unsigned arm,uintptr_t pool){
 if(!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE))return;Heap h{heap<<32,nil,0,pool};
 if(h.cid(widget)!=kbackdropCid)return;
 if(arm&&menu_context.count<64){MenuContextRow row{};row.widget=h.cid(widget);uintptr_t f=h.ref(widget,15);row.filter=h.cid(f);
  if(row.filter==kComposeDartCid)row.native_ready=h.cid(h.ref(f,15))==kwrapperCid;
  if(row.filter==kglassCid)row.native_ready=h.cid(h.ref(f,kglassWrapperField))==kwrapperCid;
  auto cursor=context;for(unsigned n=0;n<64&&h.object(cursor)&&row.depth<32;n++){if(h.cid(cursor)==kstatefulCid)row.states[row.depth++]=h.cid(h.ref(cursor,63));cursor=h.ref(cursor,7);}
  bool seen=false;for(unsigned i=0;i<menu_context.count;i++)seen|=__builtin_memcmp(&row,&menu_context.rows[i],sizeof(row))==0;
  if(!seen)menu_context.rows[menu_context.count++]=row;
 }
 unsigned live_folder=0;
 unsigned menu_role=ancestor_role(context,h,&live_folder);if(h.cid(h.ref(widget,15))==kMenuClassicCid)register_menu_animation(h.ref(widget,15),h,menu_role==4);
 if(h.cid(h.ref(widget,15))==kComposeDartCid)register_menu_graph(h.ref(widget,15),h,menu_role==4);
 if(!home_surface_role::unique(menu_role))return;
 capture_filter(h.ref(widget,15),menu_role,h);capture_render_filter(context,menu_role,h,live_folder);
 if(arm&&menu_role==home_surface_role::kLargeFolder)folder_layer_mounted=true;

 // Both menu filter kinds now have lazy-native getter observers. Local widget
 // updates already register the new primitives; do not rescan the desktop
 // tree on each animation tick. A bounded bootstrap remains on module enable.
}
struct UpdatedTrace {uint64_t count;struct Row{unsigned role,widget_filter,render_filter,wrapper_ready;}rows[64];};static volatile UpdatedTrace updated_trace;
extern "C" __attribute__((visibility("hidden"))) void mi_home_backdrop_updated(uintptr_t widget,uintptr_t context,uintptr_t render,uintptr_t heap,uintptr_t nil,uintptr_t pool){
 if(!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE))return;Heap h{heap<<32,nil,0,pool};
 if(h.cid(widget)!=kbackdropCid||h.cid(render)!=kMenuRenderCid)return;
 unsigned live_folder=0;
 unsigned role=ancestor_role(context,h,&live_folder);auto filter=h.ref(render,kMenuRenderFilterField);
 auto &row=updated_trace.rows[updated_trace.count++&63];row.role=role;row.widget_filter=h.cid(h.ref(widget,15));row.render_filter=h.cid(filter);row.wrapper_ready=h.cid(filter)==kglassCid&&h.cid(h.ref(filter,kglassWrapperField))==kwrapperCid;
 if(home_surface_role::folder(role)||role==2||role==4||home_surface_role::widget(role))capture_filter(filter,role,h);
 capture_backdrop_layer_filter(render,filter,role,h,live_folder);
}
static home_native_menu::Slots transition_slots;
struct TransitionTrace {uint64_t captured,applied,alpha,disabled_classic,rejected;double frame[9];};static volatile TransitionTrace transition_trace;
struct TransitionHistory{uint64_t count;double rows[64][3];};static volatile TransitionHistory transition_history;
struct ForegroundTrace{uint64_t frames,native_enabled,overridden,invalid;};static volatile ForegroundTrace foreground_trace;
static uint64_t menu_foreground_frames,menu_foreground_overrides,menu_foreground_invalid;
static bool own_transition(){return __atomic_load_n(&enabled,__ATOMIC_ACQUIRE)&&__atomic_load_n(&animation_glass,__ATOMIC_ACQUIRE);}
static home_menu_curve::Frames curve_frames;
static pthread_mutex_t curve_mutex=PTHREAD_MUTEX_INITIALIZER;
static uint64_t curve_generation;
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_menu_curve_generation(){return transition_ready&&own_transition()?__atomic_load_n(&curve_generation,__ATOMIC_ACQUIRE):0;}
extern "C" __attribute__((visibility("default"))) int mi_home_menu_curve_matches(const home_menu_curve::Clip* clip){
 if(!clip||!transition_ready||!own_transition())return 0;
 pthread_mutex_lock(&curve_mutex);bool found=curve_frames.contains(*clip);pthread_mutex_unlock(&curve_mutex);return found;
}

struct OpacityRouteTrace{uint64_t calls,forced,native_mode,invalid;};static volatile OpacityRouteTrace opacity_route_trace;
extern "C" __attribute__((visibility("hidden"))) uintptr_t mi_home_menu_opacity_route(uintptr_t native,uintptr_t nil){
 ++opacity_route_trace.calls;bool liquid=__atomic_load_n(&enabled,__ATOMIC_ACQUIRE)&&__atomic_load_n(&opacity_glass,__ATOMIC_ACQUIRE);uintptr_t out=native;
 if(!home_menu_opacity::route(liquid,nil,native,out)){++opacity_route_trace.invalid;return native;}
 if(liquid)++opacity_route_trace.forced;else ++opacity_route_trace.native_mode;return out;
}
extern "C" __attribute__((visibility("hidden"))) uintptr_t mi_home_menu_foreground_route(uintptr_t native,uintptr_t nil){
 const bool liquid=__atomic_load_n(&enabled,__ATOMIC_ACQUIRE)&&__atomic_load_n(&opacity_glass,__ATOMIC_ACQUIRE);
 uintptr_t out=native;
 if(!liquid)return out;
 __atomic_add_fetch(&menu_foreground_frames,1,__ATOMIC_RELAXED);
 if(!home_native_menu::foreground(liquid,nil,native,out)){__atomic_add_fetch(&menu_foreground_invalid,1,__ATOMIC_RELAXED);return native;}
 if(out!=native)__atomic_add_fetch(&menu_foreground_overrides,1,__ATOMIC_RELAXED);
 return out;
}
extern "C" __attribute__((visibility("default"))) void mi_home_menu_foreground_counts(uint64_t*out){
#ifdef LIQUIDTAB_LSP_INPROCESS
 out[0]=menu_panel.foreground_enabled_store!=0&&menu_binding_ready;
#else
 out[0]=0;
#endif
 out[1]=__atomic_load_n(&menu_foreground_frames,__ATOMIC_RELAXED);
 out[2]=__atomic_load_n(&menu_foreground_overrides,__ATOMIC_RELAXED);
 out[3]=__atomic_load_n(&menu_foreground_invalid,__ATOMIC_RELAXED);
}
extern "C" __attribute__((visibility("hidden"))) void mi_home_transition_begin(){auto*slot=transition_slots.find(gettid(),true);if(!slot)return;slot->pending=slot->applied=false;transition_history.count=0;}
extern "C" __attribute__((visibility("hidden"))) void mi_home_transition_capture(uintptr_t context,uintptr_t heap,uintptr_t nil,uintptr_t opacity){
 auto*slot=transition_slots.find(gettid(),true);if(!slot)return;slot->pending=slot->applied=false;if(!own_transition())return;
 Heap h{heap<<32,nil,0};if(!h.object(context)||h.cid(opacity)!=62)return;auto state=h.ref(context,kTransition_context_state);if(h.cid(state)!=kTransition_state_cid)return;
 auto closing=h.ref(state,kTransition_closing_field);if(closing!=nil+32&&closing!=nil+48){++transition_trace.rejected;return;}
 slot->frame.alpha=read<double>(opacity,7);slot->pending=isfinite(slot->frame.alpha)&&slot->frame.alpha>=0&&slot->frame.alpha<=1;if(slot->pending)++transition_trace.captured;else ++transition_trace.rejected;
}
extern "C" __attribute__((visibility("hidden"))) void mi_home_transition_apply(uintptr_t frame_pointer,uintptr_t nil){
 auto*slot=transition_slots.find(gettid(),false);if(!slot||!slot->pending||!own_transition())return;auto&f=slot->frame;
 f.left=read<double>(frame_pointer,kTransitionSpill_left);f.top=read<double>(frame_pointer,kTransitionSpill_top);f.width=read<double>(frame_pointer,kTransitionSpill_width);f.height=read<double>(frame_pointer,kTransitionSpill_height);f.scale=read<double>(frame_pointer,kTransitionSpill_scale);f.radius=read<double>(frame_pointer,kTransitionSpill_radius);f.target_width=read<double>(frame_pointer,kTransitionSpill_target_width);f.target_height=read<double>(frame_pointer,kTransitionSpill_target_height);
 if(!home_native_menu::valid(f)){slot->pending=false;++transition_trace.rejected;return;}
 // The third native animation adds ImageFiltered blur around the WHOLE menu.
 // Bypass this separate foreground stage before normal native widget stores;
 // preserve geometry, opacity and the module's two independent blur sliders.
 uintptr_t original=read<uintptr_t>(frame_pointer,kTransition_foreground_spill),replacement=original;
 ++foreground_trace.frames;if(original==nil+32)++foreground_trace.native_enabled;
 if(!home_native_menu::foreground(true,nil,original,replacement)){++foreground_trace.invalid;++transition_trace.rejected;slot->pending=false;return;}
 if(replacement!=original){__builtin_memcpy(reinterpret_cast<void*>(frame_pointer+kTransition_foreground_spill),&replacement,8);++foreground_trace.overridden;}
 // Preserve every native geometry value, including spring overshoot. The
 // renderer owns glass at the real visible native clip on this same frame.
 pthread_mutex_lock(&curve_mutex);curve_frames.publish(f);__atomic_add_fetch(&curve_generation,1,__ATOMIC_RELEASE);pthread_mutex_unlock(&curve_mutex);
 slot->applied=true;++transition_trace.applied;const double*raw=reinterpret_cast<const double*>(&f);for(unsigned i=0;i<9;i++)transition_trace.frame[i]=raw[i];
 if(transition_history.count<64){unsigned n=transition_history.count++;transition_history.rows[n][0]=f.width;transition_history.rows[n][1]=f.height;transition_history.rows[n][2]=f.radius;}
}
extern "C" __attribute__((visibility("hidden"))) double mi_home_transition_alpha(double native){
 auto*slot=transition_slots.find(gettid(),false);if(!slot)return native;bool owned=slot->pending&&slot->applied&&own_transition();slot->pending=slot->applied=false;if(owned)++transition_trace.alpha;return native;
}
extern "C" __attribute__((visibility("hidden"))) bool mi_home_keep_menu_surface(uintptr_t object,uintptr_t heap,uintptr_t nil,unsigned render){
 if(!own_transition())return false;Heap h{heap<<32,nil,0};auto f=object;if(render){if(h.cid(object)!=kMenuRenderCid)return false;f=h.ref(object,kMenuRenderFilterField);}
 // This is the real menu surface, not the separate desktop/foreground blur.
 // Keep it enabled even at sigma0 so its native getter and our replacement
 // actually execute. The renderer strips native Classic tint/color stages.
 MenuGraphSignature signature{};bool owned=menu_animation_graph(f,h,signature)&&menu_animation_owned(signature);if(owned)++transition_trace.disabled_classic;return owned;
}
extern "C" {void mi_home_transition_begin_hook();
__attribute__((visibility("hidden"))) void *mi_home_transition_begin_original;
void mi_home_transition_capture_hook();void mi_home_transition_apply_hook();void mi_home_transition_alpha_hook();void mi_home_disable_create_hook();void mi_home_disable_enabled_hook();
__attribute__((visibility("hidden"))) void *mi_home_transition_capture_original,*mi_home_transition_apply_original,*mi_home_transition_alpha_original,*mi_home_disable_create_original,*mi_home_disable_enabled_original;}
extern "C" {void mi_home_backdrop_updated_hook();
__attribute__((visibility("hidden"))) void *mi_home_backdrop_updated_original;}
extern "C" {void mi_home_menu_animation_begin_hook();void mi_home_menu_animation_end_hook();
__attribute__((visibility("hidden"))) void *mi_home_menu_animation_begin_original,*mi_home_menu_animation_end_original;
void mi_home_menu_classic_hook();
__attribute__((visibility("hidden"))) void *mi_home_menu_classic_original;
void mi_home_menu_compose_hook();
__attribute__((visibility("hidden"))) void *mi_home_menu_compose_original;
void mi_home_menu_create_hook();void mi_home_menu_update_hook();
__attribute__((visibility("hidden"))) void *mi_home_menu_create_original,*mi_home_menu_update_original;}

extern "C" {void mi_home_role_glass_hook();void mi_home_role_dark_hook();void mi_home_role_light_hook();void mi_home_role_native_hook();void mi_home_role_bootstrap_hook();
__attribute__((visibility("hidden"))) void *mi_home_role_glass_original,*mi_home_role_dark_original,*mi_home_role_light_original,*mi_home_role_native_original,*mi_home_role_bootstrap_original;}
extern "C" {void mi_home_opacity_route_hook();__attribute__((visibility("hidden"))) void* mi_home_opacity_route_original;}
#ifdef LIQUIDTAB_LSP_INPROCESS
extern "C" {
void mi_home_menu_mirror_divider_hook();
void mi_home_menu_stacked_divider_hook();
__attribute__((visibility("hidden"))) void* mi_home_menu_mirror_divider_original;
__attribute__((visibility("hidden"))) void* mi_home_menu_stacked_divider_original;
__attribute__((visibility("hidden"))) unsigned mi_home_menu_divider_zero[2]{};
__attribute__((visibility("hidden"))) unsigned mi_home_menu_divider_pending[2]{1,1};
}
extern "C" __attribute__((visibility("default"))) unsigned mi_home_menu_dividers(){
 unsigned result=0;
 for(unsigned i=0;i<2;++i)if(menu_panel.dividers[i].alpha_store){
  result|=1u<<i;
  if(!__atomic_load_n(&mi_home_menu_divider_pending[i],__ATOMIC_RELAXED))result|=1u<<(i+2);
 }
 return result;
}
#endif
extern "C" {void mi_home_calendar_tint_hook();__attribute__((visibility("hidden"))) void* mi_home_calendar_tint_original;}
extern "C" {void mi_home_widget_decoration_hook();__attribute__((visibility("hidden"))) void* mi_home_widget_decoration_original;}
extern "C" {void mi_home_platform_night_hook();__attribute__((visibility("hidden"))) void* mi_home_platform_night_original;}
#ifdef LIQUIDTAB_LSP_INPROCESS
extern "C" {void mi_home_widget_clip_mount_hook();__attribute__((visibility("hidden"))) void* mi_home_widget_clip_mount_original;}
extern "C" {void mi_home_maml_radius_hook();__attribute__((visibility("hidden"))) void* mi_home_maml_radius_original;}
extern "C" {void mi_home_step_background_hook();__attribute__((visibility("hidden"))) void* mi_home_step_background_original;}
extern "C" {
void mi_home_widget_stack_background_hook();
__attribute__((visibility("hidden"))) void* mi_home_widget_stack_background_original;
__attribute__((visibility("hidden"))) uintptr_t mi_home_widget_stack_live_callers[4]{};
__attribute__((visibility("hidden"))) unsigned mi_home_widget_stack_background_enabled;
__attribute__((visibility("hidden"))) uint64_t mi_home_widget_stack_background_hits;
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_set_widget_stack_background(uint64_t owned){
 __atomic_store_n(&mi_home_widget_stack_background_enabled,unsigned(owned!=0),__ATOMIC_RELEASE);
 return 1;
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_widget_stack_background_receipt(){
 return uint64_t(material_roles.widget_stack_background.entry!=0)|
  (__atomic_load_n(&mi_home_widget_stack_background_hits,__ATOMIC_RELAXED)<<1);
}
#endif
extern "C" {void mi_home_foreground_route_hook();__attribute__((visibility("hidden"))) void* mi_home_foreground_route_original;}
extern "C" {void mi_home_widget_alpha_hook();void mi_home_widget_source_alpha_hook();__attribute__((visibility("hidden"))) void*mi_home_widget_alpha_original,*mi_home_widget_source_alpha_original;}
extern "C" {
void mi_home_widget_return_direction_hook();
void mi_home_widget_return_prepare_hook();
__attribute__((visibility("hidden"))) void* mi_home_widget_return_direction_original;
__attribute__((visibility("hidden"))) void* mi_home_widget_return_prepare_original;
}
static uint64_t return_phase, return_prepare_ms;
static uint64_t return_directions[2];
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_widget_return_phase(){
 return __atomic_load_n(&return_phase,__ATOMIC_ACQUIRE);
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_widget_prepare_request(){
 return __atomic_load_n(&return_prepare_ms,__ATOMIC_ACQUIRE);
}
extern "C" __attribute__((visibility("hidden"))) void mi_home_observe_widget_prepare(){
 if(!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE)||!__atomic_load_n(&widget_animation_enabled,__ATOMIC_ACQUIRE))return;
 timespec now{};clock_gettime(CLOCK_MONOTONIC,&now);
 const uint64_t ms=uint64_t(now.tv_sec)*1000+now.tv_nsec/1000000;
 __atomic_store_n(&return_prepare_ms,ms,__ATOMIC_RELEASE);
}
extern "C" __attribute__((visibility("hidden"))) void mi_home_observe_widget_direction(uintptr_t direction,uintptr_t heap,uintptr_t nil){
 if(!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE)||!__atomic_load_n(&widget_animation_enabled,__ATOMIC_ACQUIRE))return;
 Heap h{heap<<32,nil,0};
 if(!h.object(direction))return;
 const auto index=read<int64_t>(direction,7);
 if(index!=0&&index!=1)return;
 timespec now{};clock_gettime(CLOCK_MONOTONIC,&now);
 const uint64_t ms=uint64_t(now.tv_sec)*1000+now.tv_nsec/1000000;
 __atomic_store_n(&return_phase,(ms<<1)|uint64_t(index),__ATOMIC_RELEASE);
 if(__atomic_add_fetch(&return_directions[index],1,__ATOMIC_RELAXED)==1&&report_widget_handoff)report_widget_handoff();
}
extern "C" __attribute__((visibility("default"))) void mi_home_widget_return_directions(uint64_t*out){
 out[0]=__atomic_load_n(&return_directions[0],__ATOMIC_RELAXED);
 out[1]=__atomic_load_n(&return_directions[1],__ATOMIC_RELAXED);
}
extern "C" {
void mi_home_widget_floating_fill_hook();
void mi_home_widget_floating_seen_hook();
__attribute__((visibility("hidden"))) void* mi_home_widget_floating_fill_original;
__attribute__((visibility("hidden"))) void* mi_home_widget_floating_seen_original;
}
static HomeWidgetFloatingSites widget_floating;
struct FloatingImage {uint64_t identity=0;int64_t width=0,height=0;uint64_t frame=0;};
static thread_local FloatingImage floating_images[8]{};
static thread_local unsigned floating_image_cursor;
static uint64_t floating_preserved[2];
static bool floating_enabled(){
 return widget_floating.fill&&__atomic_load_n(&enabled,__ATOMIC_ACQUIRE)&&
  __atomic_load_n(&widget_animation_enabled,__ATOMIC_ACQUIRE);
}
static FloatingImage floating_image(uintptr_t image,uintptr_t heap,uintptr_t nil){
 const Heap h{heap<<32,nil,0};
 if(h.cid(image)!=widget_floating.image_class)return {};
 const auto width=read<int64_t>(image,widget_floating.image_width);
 const auto height=read<int64_t>(image,widget_floating.image_height);
 if(height<1||height>2048||width<1||width>4096||4*width<9*height||4*width>15*height)return {};
 const uintptr_t owner=h.ref(image,widget_floating.image_peer);
 if(!h.object(owner))return {};
 return {owner,width,height,widget_ui_frame};
}
extern "C" __attribute__((visibility("hidden"))) void mi_home_observe_floating_widget(uintptr_t image,uintptr_t heap,uintptr_t nil){
 if(!floating_enabled())return;
 const auto snapshot=floating_image(image,heap,nil);
 if(snapshot.identity)floating_images[floating_image_cursor++&7]=snapshot;
}
struct FloatingCall {uintptr_t target,args;};
extern "C" __attribute__((visibility("hidden"))) FloatingCall mi_home_choose_floating_fill(
 uintptr_t image,uintptr_t heap,uintptr_t nil,uintptr_t caller,uintptr_t pool,uintptr_t args){
 const FloatingCall original{reinterpret_cast<uintptr_t>(mi_home_widget_floating_fill_original),args};
 if(!floating_enabled()||!pool||caller<dart)return original;
 const auto site=caller-dart;
 const unsigned route=site==widget_floating.caller[0]?0:site==widget_floating.caller[1]?1:2;
 if(route==2)return original;
 const auto snapshot=floating_image(image,heap,nil);
 if(!snapshot.identity)return original;
 if(route==1){
  // The mixed app-icon builder can only reuse a real widget cache result.
  FloatingImage* match=nullptr;
  for(auto& row:floating_images)
   if(row.identity==snapshot.identity&&row.width==snapshot.width&&row.height==snapshot.height&&
      snapshot.frame-row.frame<=180){match=&row;break;}
  if(!match)return original;
  *match={};
 }
 const auto plain_args=read<uintptr_t>(pool,widget_floating.plain_args[route]);
 if(!plain_args)return original;
 if(__atomic_add_fetch(&floating_preserved[route],1,__ATOMIC_RELAXED)==1&&report_widget_handoff)report_widget_handoff();
 return {dart+widget_floating.plain,plain_args};
}
extern "C" __attribute__((visibility("default"))) void mi_home_widget_floating_counts(uint64_t*out){
 out[0]=widget_floating.fill!=0;
 out[1]=__atomic_load_n(&floating_preserved[0],__ATOMIC_RELAXED);
 out[2]=__atomic_load_n(&floating_preserved[1],__ATOMIC_RELAXED);
}
extern "C" __attribute__((visibility("default"))) unsigned mi_home_platform_night(){
 return __atomic_load_n(&platform_night,__ATOMIC_ACQUIRE);
}
extern "C" __attribute__((visibility("hidden"))) void mi_home_observe_platform_night(
 uintptr_t mode,uintptr_t,uintptr_t nil){
 using home_menu_tint::PlatformNight;
 if(!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE))return;
 if(mode!=nil+32&&mode!=nil+48)return;
 const unsigned night=unsigned(mode==nil+32?PlatformNight::Dark:PlatformNight::Light);
 if(__atomic_exchange_n(&platform_night,night,__ATOMIC_ACQ_REL)==night)return;
 if(request_widget_frame)request_widget_frame();
 if(report_widget_handoff)report_widget_handoff();
}
struct Patch {uintptr_t offset;void* target;void** original;unsigned char saved[4];unsigned char* relay;bool borrowed;unsigned char previous_jump[64];bool transition,opacity,widget_timing;};
extern "C" {void mi_home_widget_plan_generic_hook();void*mi_home_widget_plan_generic_original;void mi_home_widget_plan_async_hook();void*mi_home_widget_plan_async_original;void mi_home_widget_plan_picture_hook();void*mi_home_widget_plan_picture_original;}
static Patch hooks[]={
 {0,reinterpret_cast<void*>(mi_home_widget_floating_fill_hook),&mi_home_widget_floating_fill_original,{},nullptr},
 {0,reinterpret_cast<void*>(mi_home_widget_floating_seen_hook),&mi_home_widget_floating_seen_original,{},nullptr},
 {0,reinterpret_cast<void*>(mi_home_platform_night_hook),&mi_home_platform_night_original,{},nullptr},
#ifdef LIQUIDTAB_LSP_INPROCESS
 {0,reinterpret_cast<void*>(mi_home_widget_clip_mount_hook),&mi_home_widget_clip_mount_original,{},nullptr},
 {0,reinterpret_cast<void*>(mi_home_maml_radius_hook),&mi_home_maml_radius_original,{},nullptr},
 {0,reinterpret_cast<void*>(mi_home_step_background_hook),&mi_home_step_background_original,{},nullptr},
 {0,reinterpret_cast<void*>(mi_home_widget_stack_background_hook),&mi_home_widget_stack_background_original,{},nullptr},
#endif
 {0,reinterpret_cast<void*>(mi_home_calendar_tint_hook),&mi_home_calendar_tint_original,{},nullptr},
 {0,reinterpret_cast<void*>(mi_home_widget_decoration_hook),&mi_home_widget_decoration_original,{},nullptr},
 {0,reinterpret_cast<void*>(mi_home_widget_return_direction_hook),&mi_home_widget_return_direction_original,{},nullptr},
 {0,reinterpret_cast<void*>(mi_home_widget_return_prepare_hook),&mi_home_widget_return_prepare_original,{},nullptr},
 {kWidgetPlan_async_join,reinterpret_cast<void*>(mi_home_widget_plan_async_hook),&mi_home_widget_plan_async_original,{},nullptr},
 {kWidgetPlan_picture_join,reinterpret_cast<void*>(mi_home_widget_plan_picture_hook),&mi_home_widget_plan_picture_original,{},nullptr},
 {kWidgetPlan_generic_join,reinterpret_cast<void*>(mi_home_widget_plan_generic_hook),&mi_home_widget_plan_generic_original,{},nullptr},
 {kWidgetTiming_alpha_join,reinterpret_cast<void*>(mi_home_widget_alpha_hook),&mi_home_widget_alpha_original,{},nullptr},

 {kMenuOpacityForce,reinterpret_cast<void*>(mi_home_opacity_route_hook),&mi_home_opacity_route_original,{},nullptr},
#ifdef LIQUIDTAB_LSP_INPROCESS
 {0,reinterpret_cast<void*>(mi_home_menu_mirror_divider_hook),&mi_home_menu_mirror_divider_original,{},nullptr},
 {0,reinterpret_cast<void*>(mi_home_menu_stacked_divider_hook),&mi_home_menu_stacked_divider_original,{},nullptr},
#endif
 {0,reinterpret_cast<void*>(mi_home_foreground_route_hook),&mi_home_foreground_route_original,{},nullptr},
 {kMenuFrameBegin,reinterpret_cast<void*>(mi_home_transition_begin_hook),&mi_home_transition_begin_original,{},nullptr},
 {kMenuFrameCapture,reinterpret_cast<void*>(mi_home_transition_capture_hook),&mi_home_transition_capture_original,{},nullptr},
 {kMenuFrameApply,reinterpret_cast<void*>(mi_home_transition_apply_hook),&mi_home_transition_apply_original,{},nullptr},
 {kMenuFrameAlpha,reinterpret_cast<void*>(mi_home_transition_alpha_hook),&mi_home_transition_alpha_original,{},nullptr},
 {kBackdropCreateArgs,reinterpret_cast<void*>(mi_home_disable_create_hook),&mi_home_disable_create_original,{},nullptr},
 {kBackdropEnabledSetter,reinterpret_cast<void*>(mi_home_disable_enabled_hook),&mi_home_disable_enabled_original,{},nullptr},
 {kBackdropUpdated,reinterpret_cast<void*>(mi_home_backdrop_updated_hook),&mi_home_backdrop_updated_original,{},nullptr},
 {kMenuClassicReady,reinterpret_cast<void*>(mi_home_menu_classic_hook),&mi_home_menu_classic_original,{},nullptr},
 {kMenuComposeReady,reinterpret_cast<void*>(mi_home_menu_compose_hook),&mi_home_menu_compose_original,{},nullptr},
 {kMenuBackdropCreate,reinterpret_cast<void*>(mi_home_menu_create_hook),&mi_home_menu_create_original,{},nullptr},
 {kMenuBackdropUpdate,reinterpret_cast<void*>(mi_home_menu_update_hook),&mi_home_menu_update_original,{},nullptr},
 {kRoleGlassFactory,reinterpret_cast<void*>(mi_home_role_glass_hook),&mi_home_role_glass_original,{},nullptr},
 {kRoleDarkFactory,reinterpret_cast<void*>(mi_home_role_dark_hook),&mi_home_role_dark_original,{},nullptr},
 {kRoleLightFactory,reinterpret_cast<void*>(mi_home_role_light_hook),&mi_home_role_light_original,{},nullptr},
 {kRoleNativeReady,reinterpret_cast<void*>(mi_home_role_native_hook),&mi_home_role_native_original,{},nullptr},
 {kRoleBootstrap,reinterpret_cast<void*>(mi_home_role_bootstrap_hook),&mi_home_role_bootstrap_original,{},nullptr}};
static void jump(unsigned char* p,void* target){const uint32_t code[2]={0x58000051,0xd61f0220};memcpy(p,code,8);memcpy(p+8,&target,8);}
static bool write_role_relay(const Patch& hook,unsigned char* target){
 auto* resume=hook.relay+36;
 if(hook.original==&mi_home_widget_floating_seen_original){
  // The displaced instruction supplies x17 to the immediately following
  // Dart stack spill. A literal-loaded jump would replace that stack index.
  const auto branch=home_arm64::direct_branch(
   reinterpret_cast<uintptr_t>(resume),reinterpret_cast<uintptr_t>(target+4));
  if(!branch)return false;
  memcpy(resume,&branch,sizeof(branch));
 }else jump(resume,target+4);
 memcpy(hook.relay+32,hook.saved,4);
 jump(hook.relay,hook.target);
 return true;
}
static char transition_error[384];
static bool patch_rejected(const Patch&hook,const char*stage,int code){
 snprintf(transition_error,sizeof(transition_error),"site=%lx stage=%s errno=%d page=%ld borrowed=%d",(unsigned long)hook.offset,stage,code,sysconf(_SC_PAGESIZE),hook.borrowed?1:0);return false;
}
extern "C" __attribute__((visibility("default"))) const char*mi_home_bridge_last_error(){return transition_error;}
static bool patch(Patch& hook,bool on){
 if(!hook.offset)return true;
 if((hook.offset==kWidgetPlan_generic_join||hook.offset==kWidgetPlan_async_join||hook.offset==kWidgetPlan_picture_join)&&!widget_plan_ready)return true;
 if(hook.widget_timing&&!widget_timing_ready)return true;
 if(hook.transition&&!transition_ready)return true;
 if(hook.opacity&&!opacity_ready)return true;
 const size_t page=getpagesize();auto* target=reinterpret_cast<unsigned char*>(dart+hook.offset);
 uintptr_t low=reinterpret_cast<uintptr_t>(target)&~(page-1);
 if(on&&!hook.relay){
  for(uintptr_t delta=page;delta<0x07f00000&&!hook.relay;delta+=page)for(int side=0;side<2;side++){
   uintptr_t hint=side?low-delta:low+delta;
   void* memory=mmap(reinterpret_cast<void*>(hint),page,PROT_READ|PROT_WRITE,MAP_PRIVATE|MAP_ANONYMOUS|MAP_FIXED_NOREPLACE,-1,0);
   if(memory!=MAP_FAILED){hook.relay=static_cast<unsigned char*>(memory);break;}
  }
  if(!hook.relay)return patch_rejected(hook,"near-relay-allocation",errno);
  if(!write_role_relay(hook,target))return patch_rejected(hook,"resume-branch-range",ERANGE);
  __builtin___clear_cache(reinterpret_cast<char*>(hook.relay),reinterpret_cast<char*>(hook.relay+64));
  if(mprotect(hook.relay,page,PROT_READ|PROT_EXEC))return patch_rejected(hook,"relay-executable",errno);
  *hook.original=hook.relay+32;
 }
 if(hook.borrowed){
  if(mprotect(hook.relay,page,PROT_READ|PROT_WRITE|PROT_EXEC))return patch_rejected(hook,"borrowed-relay-writable",errno);
  if(on){
   if(!write_role_relay(hook,target))return patch_rejected(hook,"resume-branch-range",ERANGE);
   *hook.original=hook.relay+32;
  }else memcpy(hook.relay,hook.previous_jump,64);
  __builtin___clear_cache(reinterpret_cast<char*>(hook.relay),reinterpret_cast<char*>(hook.relay+64));if(mprotect(hook.relay,page,PROT_READ|PROT_EXEC))return patch_rejected(hook,"borrowed-relay-executable",errno);
 }
 if(mprotect(reinterpret_cast<void*>(low),page,PROT_READ|PROT_WRITE|PROT_EXEC))return patch_rejected(hook,"target-writable",errno);
 if(on){intptr_t delta=hook.relay-target;uint32_t branch=0x14000000|((delta>>2)&0x03ffffff);__atomic_store_n(reinterpret_cast<uint32_t*>(target),branch,__ATOMIC_RELEASE);}
 else memcpy(target,hook.saved,4);
 __builtin___clear_cache(reinterpret_cast<char*>(target),reinterpret_cast<char*>(target+4));
 if(mprotect(reinterpret_cast<void*>(low),page,PROT_READ|PROT_EXEC))return patch_rejected(hook,"target-executable",errno);return true;
}

static int modules(dl_phdr_info* info,size_t,void*){if(info->dlpi_name&&strstr(info->dlpi_name,"/libapp.so")){dart=info->dlpi_addr;++dart_matches;}if(info->dlpi_name&&strstr(info->dlpi_name,"/libhyper_os_flutter.so")){engine=info->dlpi_addr;++engine_matches;}return 0;}
__attribute__((constructor)) static void prepare(){
 char name[128]{};FILE*f=fopen("/proc/self/cmdline","r");if(!f)return;fread(name,1,127,f);fclose(f);if(strcmp(name,"com.miui.home"))return;
 dl_iterate_phdr(modules,nullptr);if(dart_matches!=1||engine_matches!=1)return;
 widget_plan_ready=true;for(const auto&c:kWidgetPlanChecks)if(memcmp(reinterpret_cast<void*>(dart+c.pc),c.bytes,24))widget_plan_ready=false;
 widget_timing_ready=true;for(const auto&c:kWidgetTimingChecks)if(memcmp(reinterpret_cast<void*>(dart+c.pc),c.bytes,24))widget_timing_ready=false;
#ifndef LIQUIDTAB_LSP_INPROCESS
 widget_owner_ready=true;for(const auto&c:kWidgetOwnerChecks)if(memcmp(reinterpret_cast<void*>(dart+c.pc),c.bytes,24))widget_owner_ready=false;
#endif
 dock_owner_ready=true;for(const auto&c:kDockUnlockChecks)if(memcmp(reinterpret_cast<void*>(dart+c.pc),c.bytes,24))dock_owner_ready=false;
#ifdef LIQUIDTAB_LSP_INPROCESS
 auto runtime=dlopen(home_runtime_path("libliquidtab_home_runtime.so"),RTLD_NOW|RTLD_NOLOAD);
 if(auto shell=dlopen(home_runtime_path("libliquidtab_home_shell_bootstrap_v3.so"),RTLD_NOW|RTLD_NOLOAD)){
  request_widget_frame=reinterpret_cast<decltype(request_widget_frame)>(dlsym(shell,"mi_home_request_owned_frame"));
  dlclose(shell);
 }
 auto resolve=runtime?reinterpret_cast<bool(*)(HomeMaterialRoleSites*,size_t)>(dlsym(runtime,"mi_home_resolve_material_roles")):nullptr;
 auto panel=runtime?reinterpret_cast<bool(*)(HomeMenuPanelSites*,size_t)>(dlsym(runtime,"mi_home_resolve_menu_panel")):nullptr;
 if(runtime)report_widget_handoff=reinterpret_cast<decltype(report_widget_handoff)>(dlsym(runtime,"mi_home_report_desktop_glass"));
 if(runtime){
  const auto capable=reinterpret_cast<bool(*)()>(dlsym(runtime,"mi_home_native_widget_clip_capable"));
  if(capable&&capable())native_widget_clip_id=reinterpret_cast<decltype(native_widget_clip_id)>(dlsym(runtime,"mi_home_native_widget_clip_id"));
 }
 const bool material_ready=resolve&&resolve(&material_roles,sizeof(material_roles));
 menu_binding_ready=panel&&panel(&menu_panel,sizeof(menu_panel));
 for(unsigned i=0;i<2;++i)mi_home_menu_divider_zero[i]=menu_panel.dividers[i].zero_pool;
 // The native baked image stays on the established Hero handoff.
 if(runtime)dlclose(runtime);
 if(!material_ready)return;
 widget_floating=material_roles.widget_floating;
 widget_owner_ready=bool(material_roles.widget_owners);
 const auto& clip=material_roles.widget_clip;
 mi_home_widget_clip_types[0]=clip.layer_types[0];
 for(unsigned i=0;i<4;++i){
  const auto caller=material_roles.widget_stack_background.live_callers[i];
  mi_home_widget_stack_live_callers[i]=caller?dart+caller:0;
 }
 mi_home_widget_clip_types[1]=clip.layer_types[1];
 mi_home_widget_clip_engine_field=clip.engine_field;
 menu_panel_context_spill=menu_panel.context_spill;
 for(auto& hook:hooks){
  if(hook.original==&mi_home_widget_floating_fill_original)hook.offset=widget_floating.fill;
  else if(hook.original==&mi_home_widget_floating_seen_original)hook.offset=widget_floating.widget_return;
  else if(hook.original==&mi_home_widget_return_direction_original)hook.offset=0;
  else if(hook.original==&mi_home_widget_return_prepare_original)hook.offset=0;
  else if(hook.original==&mi_home_role_glass_original)hook.offset=kRoleGlassFactory;
  else if(hook.original==&mi_home_role_dark_original)hook.offset=kRoleDarkFactory;
  else if(hook.original==&mi_home_role_light_original)hook.offset=kRoleLightFactory;
  else if(hook.original==&mi_home_role_native_original)hook.offset=kRoleNativeReady;
  else if(hook.original==&mi_home_role_bootstrap_original)hook.offset=kRoleBootstrap;
  else if(hook.original==&mi_home_opacity_route_original)hook.offset=menu_panel.opacity_force;
  else if(hook.original==&mi_home_menu_mirror_divider_original)hook.offset=menu_panel.dividers[0].alpha_store;
  else if(hook.original==&mi_home_menu_stacked_divider_original)hook.offset=menu_panel.dividers[1].alpha_store;
  else if(hook.original==&mi_home_calendar_tint_original)hook.offset=material_roles.calendar_tint.route;
  else if(hook.original==&mi_home_widget_decoration_original)hook.offset=material_roles.widget_decoration.route;
  else if(hook.original==&mi_home_platform_night_original)hook.offset=material_roles.platform_night;
  else if(hook.original==&mi_home_widget_clip_mount_original)hook.offset=native_widget_clip_id?clip.mount:0;
 else if(hook.original==&mi_home_maml_radius_original)hook.offset=material_roles.maml_radius.setter;
 else if(hook.original==&mi_home_step_background_original)hook.offset=material_roles.step_background_setter;
  else if(hook.original==&mi_home_widget_stack_background_original)hook.offset=material_roles.widget_stack_background.entry;
  else if(hook.original==&mi_home_foreground_route_original)hook.offset=menu_panel.foreground_enabled_store;
  else if(hook.original==&mi_home_transition_begin_original)hook.offset=menu_panel.begin;
  else if(hook.original==&mi_home_transition_capture_original)hook.offset=menu_panel.capture;
  else if(hook.original==&mi_home_transition_apply_original)hook.offset=menu_panel.apply;
  else if(hook.original==&mi_home_transition_alpha_original)hook.offset=menu_panel.alpha;
  else if(hook.original==&mi_home_disable_create_original)hook.offset=menu_panel.create_args;
  else if(hook.original==&mi_home_disable_enabled_original)hook.offset=menu_panel.enabled;
  else if(hook.original==&mi_home_backdrop_updated_original)hook.offset=menu_panel.updated;
  else if(hook.original==&mi_home_menu_classic_original)hook.offset=menu_panel.classic;
  else if(hook.original==&mi_home_menu_compose_original)hook.offset=menu_panel.compose;
  else if(hook.original==&mi_home_menu_create_original)hook.offset=menu_panel.create;
  else if(hook.original==&mi_home_menu_update_original)hook.offset=menu_panel.update;
 }
#else
 for(const auto&c:kRoleChecks)if(memcmp(reinterpret_cast<void*>(dart+c.pc),c.bytes,24))return;
#endif
 if(memcmp(reinterpret_cast<void*>(engine+kNativeGlassEquals),kNativeGlassEqualsBytes,24))return;
#ifdef LIQUIDTAB_LSP_INPROCESS
 // The engine's verified shared() body copies both 16-byte geometry blocks
 // from its input into the DisplayList object's payload. Native equals
 // alone omits the bounds, so require both copied blocks as well.
 const auto clone=engine+kNativeGlassShared;
 for(unsigned i=0,count=0;i<32;++i){
  const auto pc=clone+4*i;
  if(read<uint32_t>(pc)!=0x3cc08280||read<uint32_t>(pc+4)!=0x3cc18281)continue;
  for(unsigned j=2;j<=9;++j)if(read<uint32_t>(pc+4*j)==0xad010400)++count;
  widget_clone_shape_ready=count==1;
 }
#endif
#ifdef LIQUIDTAB_LSP_INPROCESS
 menu_binding_ready=menu_binding_ready&&kVtClassicBlurRect&&kVtComposeFilter&&kNativeClassicEquals&&
  !memcmp(reinterpret_cast<void*>(engine+kNativeClassicEquals),kNativeClassicEqualsBytes,24);
 transition_ready=menu_binding_ready&&menu_panel.begin&&menu_panel.capture&&menu_panel.apply&&menu_panel.alpha;
 opacity_ready=menu_binding_ready&&menu_panel.opacity_force;
#else
 menu_binding_ready=!memcmp(reinterpret_cast<void*>(dart+kMenuComposeReady),kMenuComposeReadyBytes,sizeof(kMenuComposeReadyBytes))&&
  !memcmp(reinterpret_cast<void*>(dart+kMenuBackdropCreate),kMenuBackdropCreateBytes,24)&&!memcmp(reinterpret_cast<void*>(dart+kMenuBackdropUpdate),kMenuBackdropUpdateBytes,24)&&
  !memcmp(reinterpret_cast<void*>(dart+kBackdropUpdated),kBackdropUpdatedBytes,16)&&
  !memcmp(reinterpret_cast<void*>(dart+kMenuClassicReady),kMenuClassicReadyBytes,sizeof(kMenuClassicReadyBytes))&&!memcmp(reinterpret_cast<void*>(engine+kNativeClassicEquals),kNativeClassicEqualsBytes,24);
 transition_ready=menu_binding_ready&&!memcmp(reinterpret_cast<void*>(dart+kMenuForegroundCheck),kMenuForegroundCheckBytes,24)&&!memcmp(reinterpret_cast<void*>(dart+kMenuFrameBegin),kMenuFrameBeginBytes,24)&&!memcmp(reinterpret_cast<void*>(dart+kMenuFrameCapture),kMenuFrameCaptureBytes,24)&&!memcmp(reinterpret_cast<void*>(dart+kMenuFrameApply),kMenuFrameApplyBytes,24)&&!memcmp(reinterpret_cast<void*>(dart+kMenuFrameAlpha),kMenuFrameAlphaBytes,24)&&!memcmp(reinterpret_cast<void*>(dart+kBackdropCreateArgs),kBackdropCreateArgsBytes,16)&&!memcmp(reinterpret_cast<void*>(dart+kBackdropEnabledSetter),kBackdropEnabledSetterBytes,24);
 opacity_ready=true;for(const auto&c:kMenuOpacityChecks)if(memcmp(reinterpret_cast<void*>(dart+c.pc),c.bytes,24)){opacity_ready=false;break;}
#endif
 uintptr_t old_offsets[sizeof(hooks)/sizeof(Patch)]{};unsigned old_count=0;for(const auto&hook:hooks)old_offsets[old_count++]=hook.offset;
 for(auto&hook:hooks){
  const bool menu_hook=hook.original==&mi_home_foreground_route_original||
   hook.original==&mi_home_menu_compose_original||hook.original==&mi_home_menu_classic_original||
   hook.original==&mi_home_menu_create_original||hook.original==&mi_home_menu_update_original||hook.original==&mi_home_backdrop_updated_original;
  if(!hook.offset||(menu_hook&&!menu_binding_ready)){hook.offset=0;continue;}
  if((hook.offset==kWidgetPlan_generic_join||hook.offset==kWidgetPlan_async_join||hook.offset==kWidgetPlan_picture_join)&&!widget_plan_ready)continue;
  hook.widget_timing=hook.offset==kWidgetTiming_alpha_join||hook.offset==kWidgetTiming_source_join;if(hook.widget_timing&&!widget_timing_ready)continue;hook.opacity=hook.offset==kMenuOpacityForce;if(hook.opacity&&(!opacity_ready||!menu_binding_ready)){hook.offset=0;continue;}hook.transition=hook.offset==kMenuFrameBegin||hook.offset==kMenuFrameCapture||hook.offset==kMenuFrameApply||hook.offset==kMenuFrameAlpha||hook.offset==kBackdropCreateArgs||hook.offset==kBackdropEnabledSetter;if(hook.transition&&!transition_ready)continue;memcpy(hook.saved,reinterpret_cast<void*>(dart+hook.offset),4);
  hook.relay=home_relay::claim(dart+hook.offset,dart,old_offsets,old_count,"/liquidtab-home-probe/libliquidtab_home_material_roles_");
  if(hook.relay){hook.borrowed=true;memcpy(hook.previous_jump,hook.relay,64);}
 }ready=true;
}
extern "C" __attribute__((visibility("default"))) uintptr_t mi_home_bridge_target(){return ready?dart+kRoleGlassFactory:0;}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_metrics(){return reinterpret_cast<uintptr_t>(&menu_graph_stats);}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_status(){return (__atomic_load_n(&head,__ATOMIC_ACQUIRE)<<8)|(ready?1:0)|(__atomic_load_n(&enabled,__ATOMIC_ACQUIRE)?2:0);}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_set_enabled(int value){
 if(!ready)return 0;
 if(!value){
  __atomic_store_n(&enabled,false,__ATOMIC_RELEASE);
#ifdef LIQUIDTAB_LSP_INPROCESS
  __atomic_store_n(&mi_home_widget_stack_background_enabled,0u,__ATOMIC_RELEASE);
#endif
  __atomic_store_n(&platform_night,unsigned(home_menu_tint::PlatformNight::Unknown),__ATOMIC_RELEASE);
 }
 if(value)transition_error[0]=0;
 for(auto&hook:hooks)if(!patch(hook,value!=0)){
#ifdef LIQUIDTAB_LSP_INPROCESS
  if((hook.original==&mi_home_menu_mirror_divider_original||hook.original==&mi_home_menu_stacked_divider_original)&&value){
   menu_panel.dividers[hook.original==&mi_home_menu_stacked_divider_original]={};
   patch(hook,false);hook.offset=0;continue;
  }
  if((hook.original==&mi_home_widget_clip_mount_original||hook.original==&mi_home_maml_radius_original||
      hook.original==&mi_home_step_background_original||hook.original==&mi_home_widget_stack_background_original)&&value){
   __android_log_print(ANDROID_LOG_WARN,"LiquidTabHomeRoles","Optional widget entry unavailable: %s",transition_error);
   if(hook.original==&mi_home_step_background_original)material_roles.step_background_setter=0;
   if(hook.original==&mi_home_widget_stack_background_original)material_roles.widget_stack_background.entry=0;
   patch(hook,false);hook.offset=0;continue;
  }
#endif
  if((hook.original==&mi_home_widget_return_direction_original||hook.original==&mi_home_widget_return_prepare_original||
      hook.original==&mi_home_widget_floating_fill_original||hook.original==&mi_home_widget_floating_seen_original||
      hook.original==&mi_home_platform_night_original||hook.original==&mi_home_calendar_tint_original)&&value){patch(hook,false);hook.offset=0;continue;}
  char rejected[sizeof(transition_error)];memcpy(rejected,transition_error,sizeof(rejected));for(auto&undo:hooks)patch(undo,false);memcpy(transition_error,rejected,sizeof(rejected));return 0;}
 if(value){__atomic_store_n(&widget_timing_reset,1,__ATOMIC_RELEASE);__atomic_add_fetch(&bootstrap_generation,1,__ATOMIC_RELEASE);__atomic_store_n(&enabled,true,__ATOMIC_RELEASE);}return mi_home_bridge_status();
}
// Retain a bounded native-only role cache across disabling/re-enabling; no Dart
// objects, textures, timers, allocations or work survive in the disabled path.
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_cleanup(){return 1;}
