#pragma once
#include <stdint.h>
#include <string.h>
namespace home_dock_callback {
struct Values {uint64_t context_tag,closure_tag;uintptr_t nil,controller,grid,function,entry;};
// Two fresh objects only, using the exact original Context(2)/Closure layout.
// No slow allocator, VM call, existing-object store or write barrier is needed.
inline uintptr_t allocate(uintptr_t* top_slot,uintptr_t end,const Values& v){
 uintptr_t top=*top_slot;
 if(!top||(top&7)||top>UINTPTR_MAX-80||top+80>=end)return 0;
 auto* p=reinterpret_cast<unsigned char*>(top);
 const uint64_t nil_pair=uint32_t(v.nil)|(uint64_t(uint32_t(v.nil))<<32);
 for(unsigned i=0;i<80;i+=8)memcpy(p+i,&nil_pair,8);
 uint64_t tag=v.context_tag|(uint64_t(32)<<4);memcpy(p,&tag,8);
 uint32_t count=2;memcpy(p+8,&count,4);
 uint32_t ref=uint32_t(v.controller);memcpy(p+16,&ref,4);ref=uint32_t(v.grid);memcpy(p+20,&ref,4);
 memcpy(p+32,&v.closure_tag,8);ref=uint32_t(v.function);memcpy(p+52,&ref,4);
 ref=uint32_t(top+1);memcpy(p+56,&ref,4);memcpy(p+64,&v.entry,8);
 __atomic_store_n(top_slot,top+80,__ATOMIC_RELEASE);return top+33;
}
}
