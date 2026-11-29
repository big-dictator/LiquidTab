#pragma once
#include <stdint.h>
namespace home_dock_listener {
struct Contract {unsigned closure,context,worker;uintptr_t entry,dispose_entry;};
struct Result {uintptr_t callback;unsigned visited,matches;bool incomplete;};
// Read the handler retained directly by the verified everAll disposer. Other
// workers can capture arbitrary app models and must not affect this binding.
// References are frame-local and never survive the original Dart callback frame.
template<class Heap>Result find(uintptr_t workers,uintptr_t owner,const Contract& c,const Heap& h){
 Result result{h.nil,0,0,false};
 const auto cid=h.cid(workers);
 if(cid!=90&&cid!=92)return result;
 const auto length=h.size(workers,11)>>1;
 const auto array=cid==92?h.ref(workers,15):workers;
 if(length>128||h.cid(array)!=90||(h.size(array,11)>>1)<length){
  result.incomplete=true;
  return result;
 }
 uintptr_t captured_grid=h.nil;
 bool conflicting=false;
 for(unsigned i=0;i<length;++i){
  ++result.visited;
  const auto worker=h.ref(array,15+4*i);
  if(h.cid(worker)!=c.worker)continue;
  const auto dispose=h.ref(worker,7);
  if(h.cid(dispose)!=c.closure||h.entry(dispose)!=c.dispose_entry)continue;
  const auto retained=h.ref(dispose,23);
  if(h.cid(retained)!=c.context||h.size(retained,7)!=2)continue;
  const auto callback=h.ref(retained,15);
  if(h.cid(callback)!=c.closure||h.entry(callback)!=c.entry||callback==result.callback)continue;
  const auto context=h.ref(callback,23);
  if(h.cid(context)!=c.context||h.size(context,7)!=2||h.ref(context,15)!=owner)continue;
  const auto grid=h.ref(context,19);
  if(!h.object(grid))conflicting=true;
  if(!result.matches){result.callback=callback;captured_grid=grid;}
  else if(captured_grid!=grid)conflicting=true;
  ++result.matches;
 }
 if(conflicting)result.callback=h.nil;
 return result;
}
}
