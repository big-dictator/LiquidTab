#include <android/log.h>
#include <link.h>
#include <pthread.h>
#include <sys/mman.h>
#include <unistd.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include "search_owner_v2.generated.h"
#include "kyant_engine.generated.h"

struct Pair {void* object;void* control;};
struct Queue {uint64_t head,tail;Pair entries[64];};
extern "C" {
__attribute__((visibility("hidden"))) Queue mi_home_search_queue{};
__attribute__((visibility("hidden"))) uint64_t mi_home_search_stats[3]{};
__attribute__((visibility("hidden"))) void* mi_home_search_owner_original=nullptr;
__attribute__((visibility("hidden"))) uintptr_t mi_home_search_glass_vtable;
void mi_home_search_owner_hook();
void mi_home_search_tap_hook();
__attribute__((visibility("hidden"))) void* mi_home_search_tap_original=nullptr;
}
static uintptr_t dart,engine;
static unsigned dart_matches,engine_matches;
static bool ready,enabled;
static Pair retained[64]{};
static unsigned retained_count,next_slot;
static pthread_mutex_t mutex=PTHREAD_MUTEX_INITIALIZER;

static int modules(dl_phdr_info* info,size_t,void*){
 if(info->dlpi_name&&strstr(info->dlpi_name,"/libapp.so")){dart=info->dlpi_addr;++dart_matches;}
 if(info->dlpi_name&&strstr(info->dlpi_name,"/libhyper_os_flutter.so")){engine=info->dlpi_addr;++engine_matches;}
 return 0;
}
static void release(Pair& pair){
 if(pair.control)reinterpret_cast<void(*)(void*)>(engine+kEngineReleaseTexture)(&pair);
 pair={};
}
static void consume(){
 uint64_t tail=__atomic_load_n(&mi_home_search_queue.tail,__ATOMIC_RELAXED);
 uint64_t head=__atomic_load_n(&mi_home_search_queue.head,__ATOMIC_ACQUIRE);
 while(tail<head){
  Pair pair=mi_home_search_queue.entries[tail&63];
  bool duplicate=false;
  for(unsigned i=0;i<retained_count;i++)if(retained[i].object==pair.object){duplicate=true;break;}
  if(duplicate)release(pair);
  else {
   unsigned slot=retained_count<64?retained_count++:(next_slot++&63);
   release(retained[slot]);retained[slot]=pair;
   __android_log_print(ANDROID_LOG_INFO,"LiquidTabHomeSearch","owned search native filter=%p retained=%u",pair.object,retained_count);
  }
  ++tail;__atomic_store_n(&mi_home_search_queue.tail,tail,__ATOMIC_RELEASE);
 }
}
extern "C" __attribute__((visibility("default"))) int mi_home_is_search_filter(void* filter){
 if(!filter||!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE))return 0;
 pthread_mutex_lock(&mutex);consume();int found=0;
 for(unsigned i=0;i<retained_count;i++)if(retained[i].object==filter){found=1;break;}
 pthread_mutex_unlock(&mutex);return found;
}

struct Patch {uintptr_t offset;void* target;void** original;unsigned char saved[4];unsigned char* relay;};
static Patch hooks[]={{kSearchCapsuleBuild,reinterpret_cast<void*>(mi_home_search_owner_hook),&mi_home_search_owner_original,{},nullptr},{kSearchTap,reinterpret_cast<void*>(mi_home_search_tap_hook),&mi_home_search_tap_original,{},nullptr}};
static void jump(unsigned char* p,void* target){const uint32_t code[2]={0x58000051,0xd61f0220};memcpy(p,code,8);memcpy(p+8,&target,8);}
static bool patch(Patch& hook,bool on){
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
 if(mprotect(reinterpret_cast<void*>(low),page,PROT_READ|PROT_WRITE|PROT_EXEC))return false;
 if(on){intptr_t delta=hook.relay-target;uint32_t branch=0x14000000|((delta>>2)&0x03ffffff);__atomic_store_n(reinterpret_cast<uint32_t*>(target),branch,__ATOMIC_RELEASE);}
 else memcpy(target,hook.saved,4);
 __builtin___clear_cache(reinterpret_cast<char*>(target),reinterpret_cast<char*>(target+4));
 return mprotect(reinterpret_cast<void*>(low),page,PROT_READ|PROT_EXEC)==0;
}
__attribute__((constructor)) static void prepare(){
 char name[128]{};FILE* f=fopen("/proc/self/cmdline","r");if(!f)return;fread(name,1,127,f);fclose(f);
 if(strcmp(name,"com.miui.home"))return;
 dl_iterate_phdr(modules,nullptr);if(dart_matches!=1||engine_matches!=1)return;
 for(const auto& c:kSearchChecks)if(memcmp(reinterpret_cast<void*>(dart+c.offset),c.bytes,24))return;
 bool destructor_checked=false;
 for(const auto& c:kNativeChecks)if(c.offset==kEngineReleaseTexture){
  if(memcmp(reinterpret_cast<void*>(engine+c.offset),c.bytes,24))return;destructor_checked=true;
 }
 if(!destructor_checked)return;
 mi_home_search_glass_vtable=engine+kVtGlassFilter;
 for(auto& hook:hooks)memcpy(hook.saved,reinterpret_cast<void*>(dart+hook.offset),4);ready=true;
}
extern "C" __attribute__((visibility("default"))) uintptr_t mi_home_bridge_target(){return ready?dart+kSearchCapsuleBuild:0;}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_metrics(){return reinterpret_cast<uintptr_t>(mi_home_search_stats);}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_status(){return (__atomic_load_n(&mi_home_search_queue.head,__ATOMIC_ACQUIRE)<<8)|(ready?1:0)|(__atomic_load_n(&enabled,__ATOMIC_ACQUIRE)?2:0);}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_set_enabled(int value){
 if(!ready)return 0;
 if(!value)__atomic_store_n(&enabled,false,__ATOMIC_RELEASE);
 for(auto& hook:hooks)if(!patch(hook,value!=0)){for(auto& undo:hooks)patch(undo,false);return 0;}
 if(value)__atomic_store_n(&enabled,true,__ATOMIC_RELEASE);
 return mi_home_bridge_status();
}
// Called only after peers have resumed. The retained objects are all native.
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_cleanup(){
 if(enabled)return 0;
 pthread_mutex_lock(&mutex);consume();
 for(unsigned i=0;i<retained_count;i++)release(retained[i]);retained_count=next_slot=0;
 pthread_mutex_unlock(&mutex);return 1;
}
