#pragma once
#include <link.h>
#include <dlfcn.h>
#include <sys/mman.h>
#include <unistd.h>
#include <stdint.h>
#include <string.h>

// Reuse an inactive, verified relay owned by this module. Discovery runs only
// during preparation, before peer threads are stopped. Never inspect app heaps.
namespace home_relay {
static constexpr unsigned kCapacity=32;
struct Request {
 uintptr_t target,base;const uintptr_t* offsets;unsigned count;const char* prefix;
 uintptr_t used[kCapacity];unsigned used_count;unsigned char* result;
};
inline bool inside(const dl_phdr_info*i,uintptr_t p,unsigned flag,size_t bytes=1){
 for(unsigned n=0;n<i->dlpi_phnum;n++){const auto&h=i->dlpi_phdr[n];if(h.p_type==PT_LOAD&&(h.p_flags&flag)&&p>=i->dlpi_addr+h.p_vaddr&&p+bytes>=p&&p+bytes<=i->dlpi_addr+h.p_vaddr+h.p_memsz)return true;}return false;
}
inline int candidate(dl_phdr_info*i,size_t,void*opaque){
 auto&r=*static_cast<Request*>(opaque);if(!i->dlpi_name||!strstr(i->dlpi_name,r.prefix))return 0;
 void*handle=dlopen(i->dlpi_name,RTLD_NOW|RTLD_NOLOAD);if(!handle)return 0;
 auto status=reinterpret_cast<uint64_t(*)()>(dlsym(handle,"mi_home_bridge_status"));
 if(!status||!inside(i,reinterpret_cast<uintptr_t>(status),PF_X)||(status()&2)){dlclose(handle);return 0;}
 for(unsigned n=0;n<i->dlpi_phnum&&!r.result;n++){const auto&h=i->dlpi_phdr[n];if(h.p_type!=PT_LOAD||!(h.p_flags&PF_W)||h.p_memsz>1024*1024)continue;
  auto*begin=reinterpret_cast<unsigned char*>(i->dlpi_addr+h.p_vaddr);size_t length=h.p_memsz;
  for(size_t off=0;off+40<=length;off+=8){uintptr_t words[5];memcpy(words,begin+off,40);bool known=false;for(unsigned k=0;k<r.count;k++)known|=words[0]==r.offsets[k];if(!known)continue;
   if(!inside(i,words[1],PF_X)||!inside(i,words[2],PF_W,8)||!words[4])continue;
   auto address=words[4];bool used=false;for(unsigned k=0;k<r.used_count;k++)used|=r.used[k]==address;if(used)continue;
   intptr_t delta=static_cast<intptr_t>(address-r.target);if(delta<=-0x7f00000||delta>=0x7f00000||(delta&3))continue;
   size_t page=getpagesize();unsigned char resident;if(mincore(reinterpret_cast<void*>(address&~(page-1)),page,&resident))continue;
   auto*relay=reinterpret_cast<unsigned char*>(address);uint32_t a,b,c;uintptr_t hook,resume;
   memcpy(&a,relay,4);memcpy(&b,relay+4,4);memcpy(&hook,relay+8,8);memcpy(&c,relay+32,4);memcpy(&resume,relay+44,8);
   if(a!=0x58000051||b!=0xd61f0220||hook!=words[1]||c!=static_cast<uint32_t>(words[3])||resume!=r.base+words[0]+4)continue;
   uint32_t current;memcpy(&current,reinterpret_cast<void*>(r.base+words[0]),4);if(current!=c)continue;
   r.result=relay;break;
  }
 }
 dlclose(handle);return r.result?1:0;
}
inline unsigned char* claim(uintptr_t target,uintptr_t base,const uintptr_t*offsets,unsigned count,const char*prefix){
#ifdef LIQUIDTAB_LSP_INPROCESS
 // The scoped runtime owns a bounded shared arena. Never scan legacy payload
 // data or borrow another generation's relay in the in-process backend.
 return nullptr;
#else
 static uintptr_t used[kCapacity]{};static unsigned used_count;Request r{target,base,offsets,count,prefix,{},used_count,nullptr};memcpy(r.used,used,sizeof(used));
 if(used_count==kCapacity)return nullptr;dl_iterate_phdr(candidate,&r);if(r.result)used[used_count++]=reinterpret_cast<uintptr_t>(r.result);return r.result;
#endif
}
}
