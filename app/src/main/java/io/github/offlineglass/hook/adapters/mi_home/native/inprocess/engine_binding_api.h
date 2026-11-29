#pragma once
#include "runtime_paths.h"
#include <stdint.h>
#include <string.h>
#include <sys/mman.h>
#include <unistd.h>
#include <errno.h>
static void*home_allocate_relay(uintptr_t target){
 static auto handle=dlopen(home_runtime_path("libliquidtab_home_runtime.so"),RTLD_NOW|RTLD_NOLOAD);
 static auto allocate=handle?reinterpret_cast<void*(*)(uintptr_t)>(dlsym(handle,"mi_home_allocate_relay")):nullptr;
 return allocate?allocate(target):nullptr;
}
static int home_relay_protect(void*slot,size_t,int protection){
 const size_t page=getpagesize();auto address=reinterpret_cast<uintptr_t>(slot);
 // Slots share an owned page. It must stay executable while any other slot
 // can be in flight; new slots are written only after allocation grants RWX.
 return mprotect(reinterpret_cast<void*>(address&~(page-1)),page,protection|PROT_EXEC);
}
static int home_target_protect(void* page,size_t length,int protection){
 if((protection&(PROT_WRITE|PROT_EXEC))==(PROT_WRITE|PROT_EXEC)){
  static auto guard=dlopen(home_runtime_path("libliquidtab_home_runtime.so"),RTLD_NOW|RTLD_NOLOAD);
  static auto protect=guard?reinterpret_cast<bool(*)(uintptr_t,size_t)>(dlsym(guard,"mi_home_guard_protect_target")):nullptr;
  if(!protect||!protect(reinterpret_cast<uintptr_t>(page),length)){errno=EINVAL;return -1;}
 }
 return mprotect(page,length,protection);
}
static uintptr_t home_engine_value(unsigned index){
 auto handle=dlopen(home_runtime_path("libliquidtab_home_runtime.so"),RTLD_NOW|RTLD_NOLOAD);
 auto resolve=handle?reinterpret_cast<uintptr_t(*)(unsigned)>(dlsym(handle,"mi_home_engine_offset")):nullptr;
 return resolve?resolve(index):0;
}
static int home_checked_memcmp(const void*a,const void*b,size_t n){
 static auto handle=dlopen(home_runtime_path("libliquidtab_home_runtime.so"),RTLD_NOW|RTLD_NOLOAD);
 static auto compare=handle?reinterpret_cast<int(*)(const void*,const void*,size_t)>(dlsym(handle,"mi_home_engine_compare")):nullptr;
 return compare?compare(a,b,n):memcmp(a,b,n);
}
static bool home_engine_patch_allowed(uintptr_t offset,bool replay){
 auto handle=dlopen(home_runtime_path("libliquidtab_home_runtime.so"),RTLD_NOW|RTLD_NOLOAD);
 auto check=handle?reinterpret_cast<int(*)(uintptr_t,int)>(dlsym(handle,"mi_home_engine_patch_allowed")):nullptr;
 return check&&check(offset,replay?1:0);
}
