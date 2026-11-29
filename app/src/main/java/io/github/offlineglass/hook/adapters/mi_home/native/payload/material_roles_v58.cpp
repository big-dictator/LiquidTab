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
#include "material_roles_v11.generated.h"
#include "menu_roles.generated.h"
#include "menu_backdrop.generated.h"
#include "menu_render.generated.h"
#include "menu_compose.generated.h"
#include "menu_filter_graph.generated.h"
#include "menu_animation.generated.h"
#include "backdrop_lifecycle.generated.h"
#include "menu_transition.generated.h"
#include "native_menu_frame.h"
#include "menu_continuous_policy.h"
#include "menu_opacity.generated.h"
#include "menu_opacity_policy.h"
#include "role_cache_policy.h"
#include "dock_unlock.generated.h"
#include "surface_role_policy.h"
#include "widget_owners.generated.h"
#include "widget_timing.generated.h"
#include "widget_timing_policy.h"
#include "widget_capture_plan.generated.h"
static bool widget_plan_ready;
static bool widget_owner_ready,widget_timing_ready;static unsigned widget_animation_enabled;
static unsigned widget_timing_reset;static uint64_t widget_ui_frame;static home_widget_timing::Handoffs widget_handoffs;
struct WidgetTimingTrace{uint64_t flight,opening,closing,remapped,source,hidden,held,emitted;double before,after;};static WidgetTimingTrace widget_timing_trace;
struct WidgetSourceHistory{uint64_t count;struct Row{uint64_t frame,flags;double snapshot,live,output;}rows[64];};static WidgetSourceHistory widget_source_history;
struct WidgetOwnerTrace{uint64_t matched_state,matched_container,captured;unsigned count;struct Row{unsigned count,widgets[32],states[32];}rows[16];};static WidgetOwnerTrace widget_owner_trace;
static bool dock_owner_ready;
#include "owned_relay_pool.h"
#include <initializer_list>
#include "kyant_engine.generated.h"
#include "interaction_engine_v43.generated.h"
struct Pair {void* object;void* control;};
static uintptr_t dart,engine;static unsigned dart_matches,engine_matches;
static bool ready,enabled,transition_ready,opacity_ready;static unsigned animation_glass;static unsigned bootstrap_requested;static uintptr_t bootstrap_isolates[8];static unsigned bootstrap_count;
static pthread_mutex_t mutex=PTHREAD_MUTEX_INITIALIZER;
struct Handoff {Pair pair;unsigned role;};
static Handoff queue[256];static uint64_t head,tail;
static Handoff retained[128];static unsigned retained_count,next_slot;
struct Signature {uint64_t bits[sizeof(kPrimitiveOffsets)/sizeof(unsigned)];unsigned role;};
static Signature signatures[128];static unsigned signature_count;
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
static unsigned state_role(uintptr_t element,const Heap&h){
 if(h.cid(element)!=kstatefulCid)return 0;uintptr_t s=h.ref(element,63);unsigned cid=h.cid(s);
 return cid==kfolderCid?1:cid==ksearchCid?2:cid==kMenuBlurCid?4:0;
}
// Typed desktop widget owner surrounding an actual native glass BackdropFilter.
// No widget title, catalog UUID, resource identifier or version allowlist.
static bool widget_owner(uintptr_t element,const Heap&h){
 if(!widget_owner_ready)return false;auto widget=h.ref(element,23);unsigned cid=h.cid(widget);
 if(h.cid(element)==kstatefulCid&&cid==kWidgetOwner_maml_widget&&h.cid(h.ref(element,63))==kWidgetOwner_maml_state){++widget_owner_trace.matched_state;return true;}
 for(unsigned owner:kWidgetOwnerContainers)if(cid==owner){++widget_owner_trace.matched_container;return true;}
 return false;
}
static void widget_record_context(uintptr_t element,const Heap&h){
 if(widget_owner_trace.count>=16)return;WidgetOwnerTrace::Row row{};
 for(unsigned n=0;n<64&&h.object(element)&&row.count<32;++n){auto widget=h.ref(element,23);unsigned i=row.count++;row.widgets[i]=h.cid(widget);row.states[i]=h.cid(element)==kstatefulCid?h.cid(h.ref(element,63)):0;element=h.ref(element,7);}
 for(unsigned i=0;i<widget_owner_trace.count;++i)if(!memcmp(&row,&widget_owner_trace.rows[i],sizeof(row)))return;
 widget_owner_trace.rows[widget_owner_trace.count++]=row;
}
static unsigned ancestor_role(uintptr_t element,const Heap&h){
 unsigned found=0;bool menu_scope=false,hotseat_owner=false,dock_producer=false;
 for(unsigned n=0;n<64&&h.object(element);++n){
  if(widget_owner(element,h))found|=16;
  found|=state_role(element,h);if(h.cid(element)==kstatefulCid){unsigned sc=h.cid(h.ref(element,63));menu_scope|=sc==kMenuScopeCid;hotseat_owner|=sc==kDockOwnerStateCid;dock_producer|=h.cid(h.ref(element,23))==kDockProducerWidgetCid||sc==kDockGlassStateCid;}
  element=h.ref(element,7);
 }
 if(dock_owner_ready&&hotseat_owner&&dock_producer)found|=8;
 return home_surface_role::ancestor(found,menu_scope);
}
static void enqueue(Pair p,unsigned role){
 if(role==16)++widget_owner_trace.captured;
 if(!role||!p.object||!p.control||(read<uintptr_t>(reinterpret_cast<uintptr_t>(p.object))!=engine+kVtGlassFilter&&read<uintptr_t>(reinterpret_cast<uintptr_t>(p.object))!=engine+kVtComposeFilter&&read<uintptr_t>(reinterpret_cast<uintptr_t>(p.object))!=engine+kVtClassicBlurRect))return;
 uint64_t a=__atomic_load_n(&head,__ATOMIC_RELAXED),b=__atomic_load_n(&tail,__ATOMIC_ACQUIRE);
 if(a-b>=256){++stats.overflow;return;}
 __atomic_add_fetch(reinterpret_cast<uint64_t*>(static_cast<unsigned char*>(p.control)+8),1,__ATOMIC_RELAXED);
 queue[a&255]={p,role};__atomic_store_n(&head,a+1,__ATOMIC_RELEASE);++stats.queued;
}
static void capture_wrapper(uintptr_t wrapper,unsigned role,const Heap&h){
 if(h.cid(wrapper)!=kwrapperCid)return;uintptr_t inner=h.ref(wrapper,7);if(!h.object(inner))return;
 uintptr_t table=read<uintptr_t>(inner,7);if(!table||table&7)return;
 uintptr_t holder=read<uintptr_t>(table);if(!holder||holder&7)return;
 enqueue(read<Pair>(holder,48),role);
}
static void register_signature(uintptr_t,unsigned);
static void capture_filter(uintptr_t f,unsigned role,const Heap&h){
 if(role==4&&h.cid(f)==kMenuClassicCid){
  register_menu_animation(f,h);MenuGraphSignature sig{};uintptr_t wrapper=h.ref(f,111);
  if(menu_animation_graph(f,h,sig)&&menu_animation_owned(sig)&&h.cid(wrapper)==kwrapperCid)capture_wrapper(wrapper,4,h);return;
 }
 if(role==4&&h.cid(f)==kComposeDartCid){register_menu_graph(f,h);uintptr_t wrapper=h.ref(f,15);if(h.cid(wrapper)==kwrapperCid)capture_wrapper(wrapper,4,h);return;}
 if(h.cid(f)!=kglassCid)return;register_signature(f,role);uintptr_t wrapper=h.ref(f,319);if(!h.object(wrapper))return;
 // The native field is lazy; the sentinel has no native wrapper CID.
 if(h.cid(wrapper)==kwrapperCid)capture_wrapper(wrapper,role,h);
}
static void capture_render_filter(uintptr_t element,unsigned role,const Heap&h){
 if((role!=1&&role!=2&&role!=4&&role!=8&&role!=16)||h.cid(element)!=kMenuRenderElementCid)return;
 auto render=h.ref(element,kMenuElementRenderField);if(h.cid(render)!=kMenuRenderCid)return;
 capture_filter(h.ref(render,kMenuRenderFilterField),role,h);
}
static Signature signature(uintptr_t object,unsigned role){Signature s{};s.role=role;for(unsigned i=0;i<sizeof(kPrimitiveOffsets)/sizeof(unsigned);i++)s.bits[i]=read<uint64_t>(object,kPrimitiveOffsets[i]);return s;}
static bool same(const Signature&a,const Signature&b){return __builtin_memcmp(a.bits,b.bits,sizeof(a.bits))==0;}
static void register_signature(uintptr_t filter,unsigned role){
 if(role==16)return; // Widget backgrounds bind exact native objects via their typed owner.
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
 if(role==16){capture_filter(filter,role,h);return;}
 register_signature(filter,role);
}
extern "C" __attribute__((visibility("hidden"))) void mi_home_role_native(uintptr_t source,uintptr_t wrapper,uintptr_t heap,uintptr_t nil){
 if(!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE))return;++stats.native;Heap h{heap<<32,nil,0};if(h.cid(source)!=kglassCid)return;
 Signature s=signature(source,0);unsigned role=0;for(unsigned i=0;i<signature_count;i++)if(same(signatures[i],s))role|=signatures[i].role;
 if(role==1||role==2||role==4||role==8||role==16)capture_wrapper(wrapper,role,h);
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
extern "C" __attribute__((visibility("default"))) void mi_home_set_animation_glass(int value){__atomic_store_n(&animation_glass,value!=0&&transition_ready,__ATOMIC_RELEASE);}
extern "C" __attribute__((visibility("hidden"))) bool mi_home_menu_animation_begin(double radius){
 bool active=__atomic_load_n(&enabled,__ATOMIC_ACQUIRE)&&__atomic_load_n(&animation_glass,__ATOMIC_ACQUIRE);++animation_stats.gate_enter;
 auto*gate=zero_reveals.find(static_cast<unsigned>(syscall(__NR_gettid)),true);bool zero=gate&&gate->begin(active,radius);if(zero)++animation_stats.gate_zero;return zero;
}
extern "C" __attribute__((visibility("hidden"))) bool mi_home_menu_animation_end(){auto*gate=zero_reveals.find(static_cast<unsigned>(syscall(__NR_gettid)),false);bool zero=gate&&gate->end();if(zero)++animation_stats.gate_restored;return zero;}
static void unknown(uintptr_t pc,unsigned cid){for(unsigned i=0;i<stats.unknown_count;i++)if(stats.unknown[i].pc==pc)return;if(stats.unknown_count<32)stats.unknown[stats.unknown_count++]={pc,cid};}
struct Visit {uintptr_t element;unsigned depth;};static Visit pending[16384];static uintptr_t map_pending[4096];
static bool widget_timing_active(){return widget_timing_ready&&__atomic_load_n(&enabled,__ATOMIC_ACQUIRE)&&__atomic_load_n(&animation_glass,__ATOMIC_ACQUIRE)&&__atomic_load_n(&widget_animation_enabled,__ATOMIC_ACQUIRE);}
static bool widget_key(uintptr_t tag,const Heap&h,home_widget_timing::Key&key){if(h.cid(tag)!=kWidgetTiming_tag_cid)return false;key={h.base,read<int64_t>(tag,kWidgetTiming_tag_first),read<int64_t>(tag,kWidgetTiming_tag_second)};return true;}
extern "C" __attribute__((visibility("default"))) void mi_home_set_widget_animation(uint64_t value){__atomic_store_n(&widget_animation_enabled,value==1,__ATOMIC_RELEASE);}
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
 if(__atomic_exchange_n(&widget_timing_reset,0,__ATOMIC_ACQ_REL))widget_handoffs.clear();
 if(__atomic_exchange_n(&bootstrap_requested,0,__ATOMIC_ACQ_REL))bootstrap_count=0;
 for(unsigned i=0;i<bootstrap_count;i++)if(bootstrap_isolates[i]==isolate)return;
 if(bootstrap_count==8)return;bootstrap_isolates[bootstrap_count++]=isolate;
 Heap h{heap<<32,nil,dispatch,pool};if(!h.object(binding))return;++stats.bootstrap;unsigned count=0,top=0;
 uintptr_t root=h.ref(binding,291);if(!h.object(root))return;pending[top++]={root,0};
 auto push=[&](uintptr_t child,uintptr_t parent,unsigned depth){if(h.object(child)&&h.ref(child,7)==parent&&depth<1024&&top<16384)pending[top++]={child,depth};};
 while(top&&count++<32768){Visit v=pending[--top];auto e=v.element;++stats.nodes;
  unsigned sr=state_role(e,h);if(sr==1)++stats.folders;if(sr==2)++stats.searches;
  uintptr_t widget=h.ref(e,23);
  if(h.cid(widget)==kbackdropCid){unsigned role=ancestor_role(e,h);if(!role)widget_record_context(e,h);if(h.cid(h.ref(widget,15))==kMenuClassicCid)register_menu_animation(h.ref(widget,15),h,role==4);if(h.cid(h.ref(widget,15))==kComposeDartCid)register_menu_graph(h.ref(widget,15),h,role==4);if(role){capture_filter(h.ref(widget,15),role,h);capture_render_filter(e,role,h);++stats.filters;}}
  if(sr==2){uintptr_t a=e;for(unsigned n=0;n<64&&h.object(a);++n){auto w=h.ref(a,23);if(h.cid(w)==kbackdropCid){capture_filter(h.ref(w,15),2,h);capture_render_filter(a,2,h);++stats.filters;}a=h.ref(a,7);}}
  unsigned cid=h.cid(e);if(cid>=20000)continue;uintptr_t visitor=read<uintptr_t>(dispatch,(cid+0xfc5)*8);const ChildContract* c=nullptr;
  for(const auto&row:kChildContracts)if(visitor==dart+row.pc){c=&row;break;}
  // Shared empty visitor is verified directly (no child reads or Dart call).
  if(!c){if(visitor>=dart&&visitor<dart+0x2000000&&read<uint32_t>(visitor)==0xaa1603e0&&read<uint32_t>(visitor,4)==0xd65f03c0)continue;unknown(visitor-dart,cid);continue;}
  if(c->kind==3){uintptr_t map=h.ref(e,c->offset);if(h.cid(map)!=kmapCid){unknown(visitor-dart,h.cid(map));continue;}
   uintptr_t node=h.ref(map,35);unsigned mc=0,mn=0,node_cid=h.cid(node);if(h.object(node))map_pending[mc++]=node;
   while(mc&&mn++<4096){node=map_pending[--mc];if(h.cid(node)!=node_cid)continue;push(h.ref(node,23),e,v.depth+1);
    for(int off=15;off<=19;off+=4){uintptr_t child=h.ref(node,off);if(h.object(child)&&h.cid(child)==node_cid&&mc<4096)map_pending[mc++]=child;}}
   if(mc)++stats.overflow;
  }
  if(c->kind==1){push(h.ref(e,c->offset),e,v.depth+1);if(c->extra)push(h.ref(e,c->extra),e,v.depth+1);}
  if(c->kind==2){uintptr_t list=h.ref(e,c->offset);unsigned lc=h.cid(list);if(lc!=90&&lc!=92){unknown(visitor-dart,lc);continue;}int32_t length=read<int32_t>(list,11)>>1;if(length<0||length>4096)continue;
   uintptr_t data=lc==92?h.ref(list,15):list;if(h.cid(data)!=90)continue;
   for(int i=0;i<length;i++)push(h.ref(data,15+4*i),e,v.depth+1);
  }
 }
 if(top)++stats.overflow;
 __builtin_memset(pending,0,sizeof(pending));__builtin_memset(map_pending,0,sizeof(map_pending));
}
static void release(Pair&p){if(p.control)reinterpret_cast<void(*)(void*)>(engine+kEngineReleaseTexture)(&p);p={};}
static void consume(){uint64_t b=__atomic_load_n(&tail,__ATOMIC_RELAXED),a=__atomic_load_n(&head,__ATOMIC_ACQUIRE);while(b<a){auto v=queue[b&255];unsigned i=0;for(;i<retained_count;i++)if(retained[i].pair.object==v.pair.object)break;
 if(i<retained_count){retained[i].role|=v.role;release(v.pair);}else{unsigned slot=retained_count<128?retained_count++:128;
  if(slot==128)slot=home_role_cache::victim(v.role,next_slot,[](unsigned i){return retained[i].role;});
  if(slot==128){release(v.pair);++stats.overflow;}else{release(retained[slot].pair);retained[slot]=v;}}
 ++b;__atomic_store_n(&tail,b,__ATOMIC_RELEASE);}}
extern "C" __attribute__((visibility("default"))) int mi_home_filter_role(void*filter){
 if(!filter||!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE))return 0;pthread_mutex_lock(&mutex);consume();unsigned role=0;
 unsigned exact=0;for(unsigned i=0;i<retained_count;i++)if(retained[i].pair.object==filter)exact|=retained[i].role;
 if(exact){pthread_mutex_unlock(&mutex);return home_surface_role::resolved(exact,0);}
 auto vt=read<uintptr_t>(reinterpret_cast<uintptr_t>(filter));
 for(unsigned i=0;i<retained_count;i++){auto p=retained[i].pair.object;auto pv=read<uintptr_t>(reinterpret_cast<uintptr_t>(p));bool same=p==filter;
  if(!same&&pv==vt){if(vt==engine+kVtGlassFilter)same=reinterpret_cast<bool(*)(void*,void*)>(engine+kNativeGlassEquals)(p,filter);
   else if(vt==engine+kVtClassicBlurRect)same=reinterpret_cast<bool(*)(void*,void*)>(engine+kNativeClassicEquals)(p,filter);
   else if(vt==engine+kVtComposeFilter)same=read<uintptr_t>(reinterpret_cast<uintptr_t>(p),40)==read<uintptr_t>(reinterpret_cast<uintptr_t>(filter),40)&&read<uintptr_t>(reinterpret_cast<uintptr_t>(p),56)==read<uintptr_t>(reinterpret_cast<uintptr_t>(filter),56);
  }if(same)role|=retained[i].role;
 }
 pthread_mutex_unlock(&mutex);return home_surface_role::resolved(0,role);
}
extern "C" __attribute__((visibility("hidden"))) void mi_home_menu_widget(uintptr_t widget,uintptr_t context,uintptr_t heap,uintptr_t nil,unsigned arm,uintptr_t pool){
 if(!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE))return;Heap h{heap<<32,nil,0,pool};
 if(h.cid(widget)!=kbackdropCid)return;
 if(arm&&menu_context.count<64){MenuContextRow row{};row.widget=h.cid(widget);uintptr_t f=h.ref(widget,15);row.filter=h.cid(f);
  if(row.filter==kComposeDartCid)row.native_ready=h.cid(h.ref(f,15))==kwrapperCid;
  if(row.filter==kglassCid)row.native_ready=h.cid(h.ref(f,319))==kwrapperCid;
  auto cursor=context;for(unsigned n=0;n<64&&h.object(cursor)&&row.depth<32;n++){if(h.cid(cursor)==kstatefulCid)row.states[row.depth++]=h.cid(h.ref(cursor,63));cursor=h.ref(cursor,7);}
  bool seen=false;for(unsigned i=0;i<menu_context.count;i++)seen|=__builtin_memcmp(&row,&menu_context.rows[i],sizeof(row))==0;
  if(!seen)menu_context.rows[menu_context.count++]=row;
 }
 unsigned menu_role=ancestor_role(context,h);if(h.cid(h.ref(widget,15))==kMenuClassicCid)register_menu_animation(h.ref(widget,15),h,menu_role==4);
 if(h.cid(h.ref(widget,15))==kComposeDartCid)register_menu_graph(h.ref(widget,15),h,menu_role==4);
 if(menu_role!=1&&menu_role!=2&&menu_role!=4&&menu_role!=8&&menu_role!=16)return;
 capture_filter(h.ref(widget,15),menu_role,h);capture_render_filter(context,menu_role,h);
 if(menu_role==16&&arm==1){auto f=h.ref(widget,15);if(h.cid(f)==kglassCid&&h.cid(h.ref(f,319))!=kwrapperCid)__atomic_store_n(&bootstrap_requested,1,__ATOMIC_RELEASE);}

 // Both menu filter kinds now have lazy-native getter observers. Local widget
 // updates already register the new primitives; do not rescan the desktop
 // tree on each animation tick. A bounded bootstrap remains on module enable.
}
struct UpdatedTrace {uint64_t count;struct Row{unsigned role,widget_filter,render_filter,wrapper_ready;}rows[64];};static volatile UpdatedTrace updated_trace;
extern "C" __attribute__((visibility("hidden"))) void mi_home_backdrop_updated(uintptr_t widget,uintptr_t context,uintptr_t render,uintptr_t heap,uintptr_t nil,uintptr_t pool){
 if(!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE))return;Heap h{heap<<32,nil,0,pool};
 if(h.cid(widget)!=kbackdropCid||h.cid(render)!=kMenuRenderCid)return;
 unsigned role=ancestor_role(context,h);auto filter=h.ref(render,kMenuRenderFilterField);
 auto &row=updated_trace.rows[updated_trace.count++&63];row.role=role;row.widget_filter=h.cid(h.ref(widget,15));row.render_filter=h.cid(filter);row.wrapper_ready=h.cid(filter)==kglassCid&&h.cid(h.ref(filter,319))==kwrapperCid;
 if(role==1||role==2||role==4||role==16)capture_filter(filter,role,h);
}
static home_native_menu::Slots transition_slots;
struct TransitionTrace {uint64_t captured,applied,alpha,disabled_classic,rejected;double frame[9];};static volatile TransitionTrace transition_trace;
struct TransitionHistory{uint64_t count;double rows[64][3];};static volatile TransitionHistory transition_history;
struct ForegroundTrace{uint64_t frames,native_enabled,overridden,invalid;};static volatile ForegroundTrace foreground_trace;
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
 ++opacity_route_trace.calls;bool liquid=opacity_ready&&own_transition();uintptr_t out=native;
 if(!home_menu_opacity::route(liquid,nil,native,out)){++opacity_route_trace.invalid;return native;}
 if(liquid)++opacity_route_trace.forced;else ++opacity_route_trace.native_mode;return out;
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
extern "C" {void mi_home_widget_alpha_hook();void mi_home_widget_source_alpha_hook();__attribute__((visibility("hidden"))) void*mi_home_widget_alpha_original,*mi_home_widget_source_alpha_original;}
struct Patch {uintptr_t offset;void* target;void** original;unsigned char saved[4];unsigned char* relay;bool borrowed;unsigned char previous_jump[64];bool transition,opacity,widget_timing;};
extern "C" {void mi_home_widget_plan_generic_hook();void*mi_home_widget_plan_generic_original;void mi_home_widget_plan_async_hook();void*mi_home_widget_plan_async_original;void mi_home_widget_plan_picture_hook();void*mi_home_widget_plan_picture_original;}
static Patch hooks[]={
 {kWidgetPlan_async_join,reinterpret_cast<void*>(mi_home_widget_plan_async_hook),&mi_home_widget_plan_async_original,{},nullptr},
 {kWidgetPlan_picture_join,reinterpret_cast<void*>(mi_home_widget_plan_picture_hook),&mi_home_widget_plan_picture_original,{},nullptr},
 {kWidgetPlan_generic_join,reinterpret_cast<void*>(mi_home_widget_plan_generic_hook),&mi_home_widget_plan_generic_original,{},nullptr},
 {kWidgetTiming_alpha_join,reinterpret_cast<void*>(mi_home_widget_alpha_hook),&mi_home_widget_alpha_original,{},nullptr},

 {kMenuOpacityForce,reinterpret_cast<void*>(mi_home_opacity_route_hook),&mi_home_opacity_route_original,{},nullptr},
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
static bool patch(Patch& hook,bool on){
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
  if(!hook.relay)return false;
  jump(hook.relay,hook.target);
  memcpy(hook.relay+32,target,4);jump(hook.relay+36,target+4);
  __builtin___clear_cache(reinterpret_cast<char*>(hook.relay),reinterpret_cast<char*>(hook.relay+64));
  if(mprotect(hook.relay,page,PROT_READ|PROT_EXEC))return false;
  *hook.original=hook.relay+32;
 }
 if(hook.borrowed){
  if(mprotect(hook.relay,page,PROT_READ|PROT_WRITE|PROT_EXEC))return false;
  if(on){jump(hook.relay,hook.target);memcpy(hook.relay+32,hook.saved,4);jump(hook.relay+36,target+4);*hook.original=hook.relay+32;}else memcpy(hook.relay,hook.previous_jump,64);
  __builtin___clear_cache(reinterpret_cast<char*>(hook.relay),reinterpret_cast<char*>(hook.relay+64));if(mprotect(hook.relay,page,PROT_READ|PROT_EXEC))return false;
 }
 if(mprotect(reinterpret_cast<void*>(low),page,PROT_READ|PROT_WRITE|PROT_EXEC))return false;
 if(on){intptr_t delta=hook.relay-target;uint32_t branch=0x14000000|((delta>>2)&0x03ffffff);__atomic_store_n(reinterpret_cast<uint32_t*>(target),branch,__ATOMIC_RELEASE);}
 else memcpy(target,hook.saved,4);
 __builtin___clear_cache(reinterpret_cast<char*>(target),reinterpret_cast<char*>(target+4));
 return mprotect(reinterpret_cast<void*>(low),page,PROT_READ|PROT_EXEC)==0;
}

static int modules(dl_phdr_info* info,size_t,void*){if(info->dlpi_name&&strstr(info->dlpi_name,"/libapp.so")){dart=info->dlpi_addr;++dart_matches;}if(info->dlpi_name&&strstr(info->dlpi_name,"/libhyper_os_flutter.so")){engine=info->dlpi_addr;++engine_matches;}return 0;}
__attribute__((constructor)) static void prepare(){
 char name[128]{};FILE*f=fopen("/proc/self/cmdline","r");if(!f)return;fread(name,1,127,f);fclose(f);if(strcmp(name,"com.miui.home"))return;
 dl_iterate_phdr(modules,nullptr);if(dart_matches!=1||engine_matches!=1)return;
 widget_plan_ready=true;for(const auto&c:kWidgetPlanChecks)if(memcmp(reinterpret_cast<void*>(dart+c.pc),c.bytes,24))widget_plan_ready=false;
 widget_timing_ready=true;for(const auto&c:kWidgetTimingChecks)if(memcmp(reinterpret_cast<void*>(dart+c.pc),c.bytes,24))widget_timing_ready=false;
 widget_owner_ready=true;for(const auto&c:kWidgetOwnerChecks)if(memcmp(reinterpret_cast<void*>(dart+c.pc),c.bytes,24))widget_owner_ready=false;
 dock_owner_ready=true;for(const auto&c:kDockUnlockChecks)if(memcmp(reinterpret_cast<void*>(dart+c.pc),c.bytes,24))dock_owner_ready=false;
 for(const auto&c:kRoleChecks)if(memcmp(reinterpret_cast<void*>(dart+c.pc),c.bytes,24))return;
 if(memcmp(reinterpret_cast<void*>(engine+kNativeGlassEquals),kNativeGlassEqualsBytes,24))return;
 if(memcmp(reinterpret_cast<void*>(dart+kMenuComposeReady),kMenuComposeReadyBytes,sizeof(kMenuComposeReadyBytes)))return;
 if(memcmp(reinterpret_cast<void*>(dart+kMenuBackdropCreate),kMenuBackdropCreateBytes,24)||memcmp(reinterpret_cast<void*>(dart+kMenuBackdropUpdate),kMenuBackdropUpdateBytes,24))return;
 transition_ready=!memcmp(reinterpret_cast<void*>(dart+kMenuForegroundCheck),kMenuForegroundCheckBytes,24)&&!memcmp(reinterpret_cast<void*>(dart+kMenuFrameBegin),kMenuFrameBeginBytes,24)&&!memcmp(reinterpret_cast<void*>(dart+kMenuFrameCapture),kMenuFrameCaptureBytes,24)&&!memcmp(reinterpret_cast<void*>(dart+kMenuFrameApply),kMenuFrameApplyBytes,24)&&!memcmp(reinterpret_cast<void*>(dart+kMenuFrameAlpha),kMenuFrameAlphaBytes,24)&&!memcmp(reinterpret_cast<void*>(dart+kBackdropCreateArgs),kBackdropCreateArgsBytes,16)&&!memcmp(reinterpret_cast<void*>(dart+kBackdropEnabledSetter),kBackdropEnabledSetterBytes,24);
 if(memcmp(reinterpret_cast<void*>(dart+kBackdropUpdated),kBackdropUpdatedBytes,16))return;
 if(memcmp(reinterpret_cast<void*>(dart+kMenuClassicReady),kMenuClassicReadyBytes,sizeof(kMenuClassicReadyBytes))||memcmp(reinterpret_cast<void*>(engine+kNativeClassicEquals),kNativeClassicEqualsBytes,24))return;
 opacity_ready=true;for(const auto&c:kMenuOpacityChecks)if(memcmp(reinterpret_cast<void*>(dart+c.pc),c.bytes,24)){opacity_ready=false;break;}
 uintptr_t old_offsets[sizeof(hooks)/sizeof(Patch)]{};unsigned old_count=0;for(const auto&hook:hooks)old_offsets[old_count++]=hook.offset;
 for(auto&hook:hooks){hook.widget_timing=hook.offset==kWidgetTiming_alpha_join||hook.offset==kWidgetTiming_source_join;if(hook.widget_timing&&!widget_timing_ready)continue;hook.opacity=hook.offset==kMenuOpacityForce;if(hook.opacity&&!opacity_ready)continue;hook.transition=hook.offset==kMenuFrameBegin||hook.offset==kMenuFrameCapture||hook.offset==kMenuFrameApply||hook.offset==kMenuFrameAlpha||hook.offset==kBackdropCreateArgs||hook.offset==kBackdropEnabledSetter;if(hook.transition&&!transition_ready)continue;memcpy(hook.saved,reinterpret_cast<void*>(dart+hook.offset),4);
  hook.relay=home_relay::claim(dart+hook.offset,dart,old_offsets,old_count,"/liquidtab-home-probe/libliquidtab_home_material_roles_");
  if(hook.relay){hook.borrowed=true;memcpy(hook.previous_jump,hook.relay,64);}
 }ready=true;
}
extern "C" __attribute__((visibility("default"))) uintptr_t mi_home_bridge_target(){return ready?dart+kRoleGlassFactory:0;}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_metrics(){return reinterpret_cast<uintptr_t>(&menu_graph_stats);}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_status(){return (__atomic_load_n(&head,__ATOMIC_ACQUIRE)<<8)|(ready?1:0)|(__atomic_load_n(&enabled,__ATOMIC_ACQUIRE)?2:0);}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_set_enabled(int value){
 if(!ready)return 0;if(!value)__atomic_store_n(&enabled,false,__ATOMIC_RELEASE);
 for(auto&hook:hooks)if(!patch(hook,value!=0)){for(auto&undo:hooks)patch(undo,false);return 0;}
 if(value){__atomic_store_n(&widget_timing_reset,1,__ATOMIC_RELEASE);__atomic_store_n(&bootstrap_requested,1,__ATOMIC_RELEASE);__atomic_store_n(&enabled,true,__ATOMIC_RELEASE);}return mi_home_bridge_status();
}
// Retain a bounded native-only role cache across disabling/re-enabling; no Dart
// objects, textures, timers, allocations or work survive in the disabled path.
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_cleanup(){return 1;}
