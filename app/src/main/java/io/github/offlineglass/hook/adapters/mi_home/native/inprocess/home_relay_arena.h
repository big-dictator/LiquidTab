#pragma once
#include <stdint.h>
#include <stddef.h>
#include <errno.h>
#include <mutex>
#include <vector>

namespace home_arena {
static constexpr size_t slot_size=64;
static constexpr uintptr_t reach=0x07f00000;
static bool reachable(uintptr_t target,uintptr_t slot){return !(target&3)&&!(slot&3)&&(slot>=target?slot-target<reach:target-slot<reach);}
struct Backend {
 size_t page;
 void*(*map)(uintptr_t,size_t);
 int(*writable_executable)(uintptr_t,size_t);
 void(*release)(void*,size_t);
};
// Only this module's immutable 64-byte relay slots are shared. Allocation and
// preparation are serialized, never done on a paint/frame callback. A new slot
// cannot overlap an existing one; live pages always retain execute permission.
class Pool {
 struct Page {uintptr_t address;size_t used;};
 std::vector<Page>pages;std::mutex mutex;size_t count=0;
 public:
 void*allocate(uintptr_t target,const Backend&backend){
  std::lock_guard<std::mutex>hold(mutex);
  if((target&3)||!target||backend.page<slot_size||backend.page%slot_size||(backend.page&(backend.page-1))){errno=EINVAL;return nullptr;}
  for(auto&p:pages){
   if(p.used>backend.page-slot_size||!reachable(target,p.address+p.used))continue;
   if(backend.writable_executable(p.address,backend.page))return nullptr;
   auto slot=p.address+p.used;p.used+=slot_size;++count;return reinterpret_cast<void*>(slot);
  }
  if(pages.size()>=32){errno=ENOMEM;return nullptr;}
  const uintptr_t low=target&~(backend.page-1);
  for(uintptr_t delta=backend.page;delta<reach;delta+=backend.page)for(unsigned side=0;side<2;side++){
   if((side&&delta>low)||(!side&&delta>UINTPTR_MAX-low))continue;
   uintptr_t address=side?low-delta:low+delta;if(!reachable(target,address))continue;
   void*memory=backend.map(address,backend.page);
   if(memory==reinterpret_cast<void*>(UINTPTR_MAX)||!memory)continue;
   // MAP_FIXED_NOREPLACE must return this exact unused address. Never accept
   // a kernel ignoring the flag and silently returning a far-away mapping.
   if(reinterpret_cast<uintptr_t>(memory)!=address){if(backend.release)backend.release(memory,backend.page);errno=ENOTSUP;return nullptr;}
   pages.push_back({address,slot_size});++count;return memory;
  }
  return nullptr;
 }
 uint64_t metrics(){std::lock_guard<std::mutex>hold(mutex);return (uint64_t(pages.size())<<32)|count;}
};
}
