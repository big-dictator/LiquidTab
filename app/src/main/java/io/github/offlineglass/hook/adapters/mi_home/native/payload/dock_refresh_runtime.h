#pragma once
#ifdef LIQUIDTAB_LSP_INPROCESS
#include "dock_refresh_sites.h"
#include "material_role_sites.h"
extern "C" __attribute__((visibility("hidden"))) HomeDockRefreshSites layout_refresh_contract;
HomeDockRefreshSites layout_refresh_contract;
static_assert(offsetof(HomeDockRefreshSites,descriptor)==72);
static HomeMaterialRoleSites layout_material_contract;
static const auto& kDockRefreshChoose=layout_refresh_contract.choose;
static const auto& kDockRefreshInvoke=layout_refresh_contract.invoke;
static const auto& kDockObxStateCid=layout_refresh_contract.obx_cid;
static const auto& kDockHotseatStateCid=layout_refresh_contract.hotseat_cid;
static const auto& kDockSubscriptionCid=layout_refresh_contract.subscription_cid;
static const auto& kDockClosureCid=layout_refresh_contract.closure_cid;
static const auto& kDockBoundCallback=layout_refresh_contract.bound_callback;
static const auto& kDockParentBuilder=layout_refresh_contract.parent_builder;
static const auto& kDockPositionCallback=layout_refresh_contract.position_callback;
static const auto& kDockPositionReturn=layout_refresh_contract.position_return;
static const auto& kDockPositionWorkerField=layout_refresh_contract.worker_field;
static const auto& kDockWorkerCid=layout_refresh_contract.worker_cid;
static const auto& kDockContextCid=layout_refresh_contract.context_cid;
static const auto& kDockPositionHeightReturn=layout_refresh_contract.height_return;
static const auto& kDockPositionHeightStore=layout_refresh_contract.height_store;
static const auto& kDockPositionWorkerDispose=layout_refresh_contract.worker_dispose;
static const auto& kDockPositionGridSlot=layout_refresh_contract.grid_slot;
static const auto& kDockPositionContextTag=layout_refresh_contract.context_tag;
static const auto& kDockPositionClosureTag=layout_refresh_contract.closure_tag;
static const auto& kDockPositionFunctionPools=layout_refresh_contract.position_pools;
static const auto& kDockMenuControllerSlot=layout_refresh_contract.menu_slot;
static const auto& kDockMenuVisibilityField=layout_refresh_contract.menu_field;
static const auto& kDockMenuValueField=layout_refresh_contract.menu_value;
static const auto& kstatefulCid=layout_material_contract.stateful_cid;
static const auto& kchildVisitSlot=layout_material_contract.visit_slot;
static const auto& kmapCid=layout_material_contract.map_cid;
static const auto& kChildContracts=layout_material_contract.children;
using ChildContract=HomeMaterialRoleSites::Child;
#else
#include "dock_refresh.generated.h"
#include "material_roles_v11.generated.h"
#endif
#include "dock_position_listener.h"
#include "dock_callback_allocation.h"
// Temporary managed references remain within this UI-frame observation.
// Reuse the original position callback retained by everAll in the controller's
// Worker list. No managed object is created or written by this bridge.
// The original Dart frame spills the callback into its existing GC-tracked local
// and the normal framework invokes it. C++ never invokes managed code.
struct DockRefreshTrace {uint64_t requests,walks,nodes,parent,child,delivered,ambiguous,missing,phase;uintptr_t builders[16];unsigned builder_count;uint64_t position,positioned;};
static DockRefreshTrace dock_refresh_trace;
enum RefreshPhase { PositionCache, PositionedParent, DockParent, HeightBuilder, DockChild, Indicator };
static unsigned refresh_generation=1,served_generation,phase_generation,refresh_attempts;
static RefreshPhase refresh_phase=PositionCache;
static RefreshPhase next_refresh_phase(){
 // The native position listener runs after layout_refresh_invoke returns.
 // Decide whether the Positioned parent is stale on the next root build,
 // after the listener has had a chance to publish its new LayerPosition.
 return static_cast<RefreshPhase>(refresh_phase+1);
}
static thread_local uintptr_t dock_callback_frame;
static thread_local bool dock_direct_child;
static unsigned dock_direct_rebuilds;
static bool dock_has_writer(){return kDockPositionWorkerField||kDockPositionGridSlot;}
static bool dock_direct_only(){return !kDockObxStateCid;}
static std::atomic<bool> dock_menu_visible{false};
static std::atomic<unsigned> dock_menu_deferrals{0};
static uint64_t (*request_native_frame)();
static void request_frame(){if(request_native_frame)request_native_frame();}
template<class T>static T refresh_read(uintptr_t p,int off=0){T value;memcpy(&value,reinterpret_cast<void*>(p+off),sizeof(value));return value;}
struct DockHeap {
 uintptr_t base,nil,dispatch;
 bool object(uintptr_t p)const{return(p&1)&&p!=nil&&(p>>32)==(base>>32)&&uint32_t(p)>65535;}
 uintptr_t ref(uintptr_t p,int off)const{return base+refresh_read<uint32_t>(p,off);}
 unsigned cid(uintptr_t p)const{return object(p)?(refresh_read<uint64_t>(p,-1)>>12)&0xfffff:0;}
 unsigned size(uintptr_t p,int off)const{return refresh_read<uint32_t>(p,off);}
 uintptr_t entry(uintptr_t p)const{return refresh_read<uintptr_t>(p,31);}
};
static bool dock_menu_showing(const DockHeap& h,uintptr_t thread){
 if(!kDockMenuControllerSlot)return shortcut_scene_active&&shortcut_scene_active();
 const auto fields=refresh_read<uintptr_t>(thread,120);
 const auto controller=refresh_read<uintptr_t>(fields,kDockMenuControllerSlot);
 if(!h.object(controller))return false; // Native predicate has yet to initialize its controller.
 const auto visibility=h.ref(controller,kDockMenuVisibilityField);
 return h.object(visibility)&&h.ref(visibility,kDockMenuValueField)==h.nil+32;
}
static uintptr_t subscribed_callback(uintptr_t state,const DockHeap& h){
 auto subscription=h.ref(state,23);
 auto callback=h.cid(subscription)==kDockSubscriptionCid?h.ref(subscription,27):h.nil;
 return h.cid(callback)==kDockClosureCid&&h.ref(callback,23)==state&&
        h.entry(callback)==base+kDockBoundCallback?callback:h.nil;
}
static uintptr_t positioned_parent_element(uintptr_t element,uintptr_t builder,const DockHeap& h){
 auto context=h.ref(builder,23);
 if(h.cid(context)!=kDockContextCid)return h.nil;
 auto layer=h.ref(context,15);
 if(!h.object(layer))return h.nil;
 const auto controller=h.ref(layer,19);
 if(!h.object(controller))return h.nil;
 uintptr_t selected=h.nil;
 for(unsigned depth=0;depth<64&&h.object(element);++depth){
  element=h.ref(element,7);
  if(h.cid(element)!=kstatefulCid)continue;
  auto state=h.ref(element,63);
  if(h.cid(state)!=height_contract.layer_state_cid||h.ref(state,15)!=element)continue;
  auto widget=h.ref(state,11);
  if(!h.object(widget)||widget!=h.ref(element,23)||h.ref(widget,19)!=controller)continue;
  if(selected!=h.nil)return h.nil;
  selected=element;
 }
 return selected;
}
static unsigned dock_distance(uintptr_t element,const DockHeap& h){
 for(unsigned distance=0;distance<64&&h.object(element);++distance){
  if(h.cid(element)==kstatefulCid&&h.cid(h.ref(element,63))==kDockHotseatStateCid)return distance;
  element=h.ref(element,7);
 }return 999;
}
static unsigned dock_position_matches,dock_position_workers,dock_position_misses,dock_position_recreated,dock_position_fallback_stage;
static uintptr_t dock_position_pool_entry;
static uintptr_t dock_position_callback(uintptr_t builder,const DockHeap& h,uintptr_t thread,uintptr_t pool){
 auto context=h.ref(builder,23);if(h.cid(context)!=kDockContextCid)return h.nil;
 auto layer=h.ref(context,15);if(!h.object(layer))return h.nil;
 auto controller=h.ref(layer,19);if(!h.object(controller))return h.nil;
 home_dock_listener::Result result{h.nil,0,0,false};
 if(kDockPositionWorkerField&&kDockWorkerCid&&kDockPositionWorkerDispose){
  auto workers=h.ref(controller,kDockPositionWorkerField);
  result=home_dock_listener::find(workers,controller,{kDockClosureCid,kDockContextCid,kDockWorkerCid,
      base+kDockPositionCallback,base+kDockPositionWorkerDispose},h);
 }
 __atomic_store_n(&dock_position_matches,result.matches,__ATOMIC_RELAXED);
 __atomic_store_n(&dock_position_workers,result.visited,__ATOMIC_RELAXED);
 if(result.callback!=h.nil)return result.callback;
 __atomic_add_fetch(&dock_position_misses,1,__ATOMIC_RELAXED);
 __atomic_store_n(&dock_position_fallback_stage,1,__ATOMIC_RELAXED);
 if(result.matches||result.incomplete||!kDockPositionGridSlot)return h.nil;
 const auto fields=refresh_read<uintptr_t>(thread,120);
 const auto grid=refresh_read<uintptr_t>(fields,kDockPositionGridSlot);
 const auto entry=base+kDockPositionCallback;
 if(!h.object(grid))return h.nil;
 __atomic_store_n(&dock_position_fallback_stage,2,__ATOMIC_RELAXED);
 uintptr_t function=0;
 for(const auto offset:kDockPositionFunctionPools){
  if(!offset)break;
  const auto candidate=refresh_read<uintptr_t>(pool,offset);
  if(!h.object(candidate)||refresh_read<uintptr_t>(candidate,7)!=entry)continue;
  // AOT shares one executable body across equivalent Function objects.
  // Both the entry and Context(owner, grid) layout are verified before use.
  if(function&&h.cid(function)!=h.cid(candidate))return h.nil;
  if(function)continue;
  function=candidate;
  __atomic_store_n(&dock_position_pool_entry,offset,__ATOMIC_RELAXED);
 }
 if(!function)return h.nil;
 __atomic_store_n(&dock_position_fallback_stage,3,__ATOMIC_RELAXED);
 // Existing Dart BuildOwner will spill this fresh Closure into its tracked
 // local and call it normally. No pointer survives the current UI frame.
 auto* top=reinterpret_cast<uintptr_t*>(thread+96);
 const auto end=refresh_read<uintptr_t>(thread,104);
 // Dart's new-space object alignment includes a heap-page offset. The
 // allocator stub advances its exact top, which need not be 16-byte aligned.
 const auto fresh=home_dock_callback::allocate(top,end,
     {kDockPositionContextTag,kDockPositionClosureTag,h.nil,controller,grid,function,entry});
 if(!fresh)return h.nil;
 __atomic_store_n(&dock_position_fallback_stage,4,__ATOMIC_RELAXED);
 __atomic_add_fetch(&dock_position_recreated,1,__ATOMIC_RELAXED);
 return fresh;
}
extern "C" __attribute__((visibility("hidden"))) uintptr_t layout_refresh_choose(uintptr_t root,uintptr_t heap,uintptr_t nil,uintptr_t dispatch,uintptr_t frame,uintptr_t thread,uintptr_t pool){
 if(!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE))return nil;
 DockHeap h{heap<<32,nil,dispatch};
 // Only the actual view root's default build scope; nested layout scopes stay native.
 if(!h.object(root)||h.object(h.ref(root,7)))return nil;
 dock_callback_frame=0;dock_direct_child=false;
 // The shortcut overlay keeps a source rectangle captured from the native
 // RenderBox. Keep the committed Dock position and cell layout together while
 // that rectangle is in use. Resume the pending generation on the next
 // ordinary root build after the shortcut scene closes.
 const bool menu_visible=dock_menu_showing(h,thread);
 dock_menu_visible.store(menu_visible,std::memory_order_release);
 if(menu_visible){
  ++dock_menu_deferrals;
  margin_alignment.discard(__atomic_load_n(&refresh_generation,__ATOMIC_ACQUIRE));
  return nil;
 }
 layout_apply_requested_geometry();
 layout_consume_alignment();
 layout_verify_parent_height();
 const unsigned generation=__atomic_load_n(&refresh_generation,__ATOMIC_ACQUIRE);
 if(__atomic_load_n(&served_generation,__ATOMIC_ACQUIRE)==generation)return nil;
 const auto final_phase=!dock_direct_only()&&height_contract.indicator_builder?Indicator:DockChild;
 if(phase_generation!=generation){
  phase_generation=generation;refresh_phase=dock_direct_only()?DockChild:dock_has_writer()?PositionCache:DockParent;refresh_attempts=0;
 }
 if(refresh_phase==PositionedParent&&!layout_needs_parent_rebuild(generation)){refresh_phase=DockParent;refresh_attempts=0;}
 if(++refresh_attempts>4){
  ++dock_refresh_trace.missing;
  if(refresh_phase==PositionCache)position_missed_generation=generation;
  // A not-yet-created optional position listener must not suppress the verified
  // parent/child rebuild callbacks as well. Each phase still has a strict
  // bound; missing/ambiguous callbacks are never invoked.
  if(refresh_phase<final_phase){refresh_phase=next_refresh_phase();refresh_attempts=0;request_frame();return nil;}
  __atomic_store_n(&served_generation,generation,__ATOMIC_RELEASE);return nil;
 }
 struct Visit{uintptr_t element;unsigned depth;};
 static thread_local Visit pending[16384];static thread_local uintptr_t map_pending[4096];
 unsigned top=0,count=0,matches=0,best=999;uintptr_t selected=nil;
 uintptr_t hotseat=nil;unsigned hotseats=0;
 pending[top++]={root,0};++dock_refresh_trace.walks;
 auto push=[&](uintptr_t child,uintptr_t parent,unsigned depth){if(h.object(child)&&h.ref(child,7)==parent&&depth<1024&&top<16384)pending[top++]={child,depth};};
 while(top&&count++<32768){
  auto v=pending[--top];auto element=v.element;++dock_refresh_trace.nodes;
  if(h.cid(element)==kstatefulCid){
   auto state=h.ref(element,63);
   if(refresh_phase==DockChild&&height_contract.mark_element_dirty&&
      h.cid(state)==kDockHotseatStateCid&&h.ref(state,15)==element&&
      h.object(h.ref(state,11))&&h.ref(state,11)==h.ref(element,23)){
    hotseat=element;++hotseats;
   }
   if(!dock_direct_only()&&h.cid(state)==kDockObxStateCid&&h.ref(state,15)==element){
    auto widget=h.ref(element,23);auto builder=h.object(widget)?h.ref(widget,11):nil;
    auto entry=h.cid(builder)==kDockClosureCid?refresh_read<uintptr_t>(builder,31):0;
    if(entry>=base&&entry<base+0x4000000){bool seen=false;for(unsigned i=0;i<dock_refresh_trace.builder_count;i++)seen|=dock_refresh_trace.builders[i]==entry-base;if(!seen&&dock_refresh_trace.builder_count<16)dock_refresh_trace.builders[dock_refresh_trace.builder_count++]=entry-base;}
    bool height_builder=false;for(unsigned i=0;i<height_contract.count;i++)height_builder|=entry==base+height_contract.owners[i];
    unsigned distance=999;
    if(refresh_phase<=DockParent)distance=entry==base+kDockParentBuilder?0:999;
    else if(refresh_phase==DockChild||(refresh_phase==HeightBuilder&&height_builder))distance=dock_distance(element,h);
    else if(refresh_phase==Indicator&&entry==base+height_contract.indicator_builder)distance=0;
    uintptr_t callback=nil;
    if(distance<999){
     if(refresh_phase==PositionCache)callback=builder;
     else if(refresh_phase==PositionedParent)callback=positioned_parent_element(element,builder,h);
     else callback=subscribed_callback(state,h);
    }
    if(h.object(callback)){
     if(distance<best){best=distance;selected=callback;matches=1;}
     else if(distance==best&&callback!=selected)++matches;
    }
   }
  }
  unsigned cid=h.cid(element);if(cid>=20000)continue;
  auto visitor=refresh_read<uintptr_t>(dispatch,(cid+kchildVisitSlot)*8);const ChildContract* contract=nullptr;
  for(const auto& row:kChildContracts)if(row.pc&&visitor==base+row.pc){contract=&row;break;}
  if(!contract)continue;
  if(contract->kind==1){push(h.ref(element,contract->offset),element,v.depth+1);if(contract->extra)push(h.ref(element,contract->extra),element,v.depth+1);}
  if(contract->kind==2){auto list=h.ref(element,contract->offset);unsigned lc=h.cid(list);if(lc!=90&&lc!=92)continue;int length=refresh_read<int>(list,11)>>1;if(length<0||length>4096)continue;auto data=lc==92?h.ref(list,15):list;if(h.cid(data)!=90)continue;for(int i=0;i<length;i++)push(h.ref(data,15+4*i),element,v.depth+1);}
  if(contract->kind==3){auto map=h.ref(element,contract->offset);if(h.cid(map)!=kmapCid)continue;auto node=h.ref(map,35);unsigned mc=0,mn=0,nc=h.cid(node);if(h.object(node))map_pending[mc++]=node;while(mc&&mn++<4096){node=map_pending[--mc];if(h.cid(node)!=nc)continue;push(h.ref(node,23),element,v.depth+1);for(int off=15;off<=19;off+=4){auto child=h.ref(node,off);if(h.object(child)&&h.cid(child)==nc&&mc<4096)map_pending[mc++]=child;}}}
 }
 memset(pending,0,sizeof(pending));memset(map_pending,0,sizeof(map_pending));
 // A retained Hotseat can lose its stream subscription during theme/grid
 // changes. Rebuild only its unique attached StatefulElement, in the same
 // traversal. No pointers survive this frame and ambiguity never retries
 // through a different owner.
 if(!top&&!matches&&hotseats==1){
  selected=hotseat;matches=1;dock_direct_child=true;
 }
 if(matches!=1||top){if(matches>1)++dock_refresh_trace.ambiguous;request_frame();return nil;}
 if(refresh_phase==PositionCache){
  selected=dock_position_callback(selected,h,thread,pool);
  if(selected==nil){request_frame();return nil;}
 }
 dock_callback_frame=frame;
 request_frame();
 return selected;
}
extern "C" __attribute__((visibility("hidden"))) uint64_t layout_refresh_invoke(uintptr_t callback,uintptr_t heap,uintptr_t nil,uintptr_t frame){
 DockHeap h{heap<<32,nil,0};
 if(!dock_callback_frame||dock_callback_frame!=frame)return 0;
 const bool positioned=refresh_phase==PositionedParent;
 const bool direct=dock_direct_child&&refresh_phase==DockChild;
 if(direct){
  if(!height_contract.mark_element_dirty||phase_generation!=__atomic_load_n(&refresh_generation,__ATOMIC_ACQUIRE)||
     h.cid(callback)!=kstatefulCid||layout_menu_visible())return 2;
  const auto state=h.ref(callback,63);
  if(h.cid(state)!=kDockHotseatStateCid||h.ref(state,15)!=callback||
     h.ref(state,11)!=h.ref(callback,23))return 2;
  ++dock_direct_rebuilds;
 }else if(positioned){
  // The selected object is an Element. Never fall back to interpreting it as a closure.
  if(phase_generation!=__atomic_load_n(&refresh_generation,__ATOMIC_ACQUIRE)||
      !layout_needs_parent_rebuild(phase_generation)||h.cid(callback)!=kstatefulCid)return 2;
  auto state=h.ref(callback,63);
  if(h.cid(state)!=height_contract.layer_state_cid||h.ref(state,15)!=callback)return 2;
 }else{
  if(h.cid(callback)!=kDockClosureCid)return 0;
  const auto entry=h.entry(callback);
  if(entry!=base+kDockBoundCallback&&entry!=base+kDockPositionCallback)return 0;
 }
 dock_callback_frame=0;
 ++dock_refresh_trace.delivered;
 if(refresh_phase==PositionCache){
  position_refresh.published(phase_generation);++dock_refresh_trace.position;
 }else if(positioned){
  position_refresh.rebuilt(phase_generation);++dock_refresh_trace.positioned;
 }
 if(refresh_phase==DockParent)++dock_refresh_trace.parent;
 if(refresh_phase==DockChild)++dock_refresh_trace.child;
 if(refresh_phase==(!dock_direct_only()&&height_contract.indicator_builder?Indicator:DockChild)){
  __atomic_store_n(&served_generation,phase_generation,__ATOMIC_RELEASE);
 }
 refresh_phase=next_refresh_phase();
 refresh_attempts=0;dock_refresh_trace.phase=refresh_phase;
 return (positioned||direct)?base+height_contract.mark_element_dirty:1;
}
