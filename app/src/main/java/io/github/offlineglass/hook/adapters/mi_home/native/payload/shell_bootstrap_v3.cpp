// Observe native Shell identity only; do not enter Dart or claim accessibility.
#include <link.h>
#include <dlfcn.h>
#include "provider_refresh.generated.h"
#include "dock_frame_request.generated.h"
#include <sys/mman.h>
#include <unistd.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include "shell_bootstrap.generated.h"
#include "owned_relay_pool.h"
static uintptr_t engine;static unsigned engine_matches;static bool ready,enabled;
extern "C" {__attribute__((visibility("hidden"))) uintptr_t mi_home_shell_owner,mi_home_shell_ambiguous;__attribute__((visibility("hidden"))) void* mi_home_shell_original;__attribute__((visibility("hidden"))) void* mi_home_shell_thunk_original;void mi_home_shell_hook();void mi_home_shell_thunk_hook();}
struct Patch {uintptr_t offset;void* target;void** original;unsigned char saved[4];unsigned char* relay;bool borrowed;unsigned char previous_jump[64];};
static Patch hooks[]={{kShellFrame,reinterpret_cast<void*>(mi_home_shell_hook),&mi_home_shell_original,{},nullptr},{kShellFrameThunk,reinterpret_cast<void*>(mi_home_shell_thunk_hook),&mi_home_shell_thunk_original,{},nullptr}};
static void jump(unsigned char* p,void* target){const uint32_t code[2]={0x58000051,0xd61f0220};memcpy(p,code,8);memcpy(p+8,&target,8);}
static bool patch(Patch& hook,bool on){
 const size_t page=getpagesize();auto* target=reinterpret_cast<unsigned char*>(engine+hook.offset);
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
  if(mprotect(hook.relay,page,7))return false;
  if(on){jump(hook.relay,hook.target);memcpy(hook.relay+32,hook.saved,4);jump(hook.relay+36,target+4);*hook.original=hook.relay+32;}else memcpy(hook.relay,hook.previous_jump,64);
  __builtin___clear_cache(reinterpret_cast<char*>(hook.relay),reinterpret_cast<char*>(hook.relay+64));if(mprotect(hook.relay,page,5))return false;
 }
 if(mprotect(reinterpret_cast<void*>(low),page,PROT_READ|PROT_WRITE|PROT_EXEC))return false;
 if(on){intptr_t delta=hook.relay-target;uint32_t branch=0x14000000|((delta>>2)&0x03ffffff);__atomic_store_n(reinterpret_cast<uint32_t*>(target),branch,__ATOMIC_RELEASE);}
 else memcpy(target,hook.saved,4);
 __builtin___clear_cache(reinterpret_cast<char*>(target),reinterpret_cast<char*>(target+4));
 return mprotect(reinterpret_cast<void*>(low),page,PROT_READ|PROT_EXEC)==0;
}


static int modules(dl_phdr_info*i,size_t,void*){if(i->dlpi_name&&strstr(i->dlpi_name,"/libhyper_os_flutter.so")){engine=i->dlpi_addr;++engine_matches;}return 0;}
__attribute__((constructor))static void prepare(){char n[128]{};FILE*f=fopen("/proc/self/cmdline","r");if(!f)return;fread(n,1,127,f);fclose(f);if(strcmp(n,"com.miui.home"))return;dl_iterate_phdr(modules,nullptr);if(engine_matches!=1)return;
 if(memcmp(reinterpret_cast<void*>(engine+kShellFrame),kShellFrameBytes,24)||memcmp(reinterpret_cast<void*>(engine+kShellFrameThunk),kShellFrameThunkBytes,24))return;
 if(memcmp(reinterpret_cast<unsigned char*>(engine+kShellSemantics)+4,kShellSemanticsBytes+4,20))return;
 if(memcmp(reinterpret_cast<void*>(engine+kDockScheduleFrame),kDockScheduleFrameBytes,24))return;
 for(auto&h:hooks){memcpy(h.saved,reinterpret_cast<void*>(engine+h.offset),4);h.relay=home_relay::claim(engine+h.offset,engine,&h.offset,1,"/liquidtab-home-probe/libliquidtab_home_shell_bootstrap_");if(h.relay){h.borrowed=true;memcpy(h.previous_jump,h.relay,64);}}ready=true;}
extern "C" __attribute__((visibility("default"))) uintptr_t mi_home_bridge_target(){return ready?engine+kShellFrame:0;}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_status(){return (ready?1:0)|(enabled?2:0)|(__atomic_load_n(&mi_home_shell_owner,__ATOMIC_ACQUIRE)?256:0)|(__atomic_load_n(&mi_home_shell_ambiguous,__ATOMIC_ACQUIRE)?512:0);}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_set_enabled(int v){if(!ready)return 0;enabled=v!=0;for(auto&h:hooks)if(!patch(h,v!=0))return 0;return mi_home_bridge_status();}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_refresh_owned_semantics(){
 auto owner=__atomic_load_n(&mi_home_shell_owner,__ATOMIC_ACQUIRE);if(!enabled||!owner||__atomic_load_n(&mi_home_shell_ambiguous,__ATOMIC_ACQUIRE))return 0;
 void* module=dlopen("/data/local/tmp/liquidtab-home-probe/libliquidtab_home_semantic_provider.so",RTLD_NOW|RTLD_NOLOAD);if(!module)return 0;
 auto status=reinterpret_cast<uint64_t(*)()>(dlsym(module,"mi_home_bridge_status"));Dl_info info{};if(!status||!dladdr(reinterpret_cast<void*>(status),&info)||!info.dli_fbase||(status()&3)!=3)return 0;
 uintptr_t base=reinterpret_cast<uintptr_t>(info.dli_fbase);auto slot=reinterpret_cast<uintptr_t*>(base+kProviderOwnerPlatform);
 uintptr_t previous=__atomic_load_n(slot,__ATOMIC_ACQUIRE);if(previous&&previous!=owner)return 0;
 auto native=*reinterpret_cast<void(**)(uintptr_t,bool)>(base+kProviderNativeSemanticsResume);if(!native||memcmp(reinterpret_cast<void*>(native),kShellSemanticsBytes,4))return 0;
 __atomic_store_n(slot,owner,__ATOMIC_RELEASE);native(owner,false);native(owner,true);return 1;
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_metrics(){return mi_home_bridge_status();}

extern "C" __attribute__((visibility("default"))) uint64_t mi_home_request_owned_frame(){
 auto owner=__atomic_load_n(&mi_home_shell_owner,__ATOMIC_ACQUIRE);
 if(!enabled||!owner||__atomic_load_n(&mi_home_shell_ambiguous,__ATOMIC_ACQUIRE))return 0;
 reinterpret_cast<void(*)(uintptr_t)>(engine+kDockScheduleFrame)(owner);return 1;
}
