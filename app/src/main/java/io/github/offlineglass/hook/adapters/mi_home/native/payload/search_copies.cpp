#include <android/log.h>
#include <link.h>
#include <dlfcn.h>
#include <pthread.h>
#include <sys/mman.h>
#include <unistd.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include "kyant_engine.generated.h"
#include "search_copies.generated.h"

struct Pair {void* object;void* control;};
static uintptr_t engine;
static unsigned matches;
static bool ready,enabled;
static int (*canonical)(void*);
static Pair copies[128]{};
static unsigned count,next;
static uint64_t transfers;
static pthread_mutex_t mutex=PTHREAD_MUTEX_INITIALIZER;
extern "C" {
void mi_home_search_copy_hook();
__attribute__((visibility("hidden"))) void* mi_home_search_copy_original=nullptr;
}
static int modules(dl_phdr_info* info,size_t,void*){
 if(info->dlpi_name&&strstr(info->dlpi_name,"/libhyper_os_flutter.so")){engine=info->dlpi_addr;++matches;}return 0;
}
static void release(Pair& pair){
 if(pair.control)reinterpret_cast<void(*)(void*)>(engine+kEngineReleaseTexture)(&pair);pair={};
}
extern "C" __attribute__((visibility("hidden"))) void mi_home_search_copy(void* source,const Pair* result){
 if(!enabled||!source||!result||!result->object||!result->control)return;
 bool owned=canonical(source)!=0;
 pthread_mutex_lock(&mutex);
 if(!owned)for(unsigned i=0;i<count;i++)if(copies[i].object==source){owned=true;break;}
 if(owned){
  bool known=false;for(unsigned i=0;i<count;i++)if(copies[i].object==result->object){known=true;break;}
  if(!known){
   unsigned slot=count<128?count++:(next++&127);
   __atomic_add_fetch(reinterpret_cast<int64_t*>(result->control)+1,1,__ATOMIC_RELAXED);
   release(copies[slot]);copies[slot]=*result;
  }
  uint64_t value=__atomic_add_fetch(&transfers,1,__ATOMIC_RELAXED);
  if(value<=3)__android_log_print(ANDROID_LOG_INFO,"LiquidTabHomeSearch","search ownership copied %p -> %p",source,result->object);
 }
 pthread_mutex_unlock(&mutex);
}
extern "C" __attribute__((visibility("default"))) int mi_home_is_search_filter(void* filter){
 if(!enabled||!filter)return 0;
 if(canonical(filter))return 1;
 pthread_mutex_lock(&mutex);int found=0;
 for(unsigned i=0;i<count;i++)if(copies[i].object==filter){found=1;break;}
 pthread_mutex_unlock(&mutex);return found;
}
struct Patch {unsigned char saved[4];unsigned char* relay;};
static Patch hook{};
static void jump(unsigned char* p,void* target){const uint32_t code[2]={0x58000051,0xd61f0220};memcpy(p,code,8);memcpy(p+8,&target,8);}
static bool patch(bool on){
 const size_t page=getpagesize();auto* target=reinterpret_cast<unsigned char*>(engine+kSearchShared);
 uintptr_t low=reinterpret_cast<uintptr_t>(target)&~(page-1);
 if(on&&!hook.relay){
  for(uintptr_t delta=page;delta<0x07f00000&&!hook.relay;delta+=page)for(int side=0;side<2;side++){
   uintptr_t hint=side?low-delta:low+delta;
   void* memory=mmap(reinterpret_cast<void*>(hint),page,PROT_READ|PROT_WRITE,MAP_PRIVATE|MAP_ANONYMOUS|MAP_FIXED_NOREPLACE,-1,0);
   if(memory!=MAP_FAILED){hook.relay=static_cast<unsigned char*>(memory);break;}
  }
  if(!hook.relay)return false;
  jump(hook.relay,reinterpret_cast<void*>(mi_home_search_copy_hook));memcpy(hook.relay+32,target,4);jump(hook.relay+36,target+4);
  __builtin___clear_cache(reinterpret_cast<char*>(hook.relay),reinterpret_cast<char*>(hook.relay+64));
  if(mprotect(hook.relay,page,PROT_READ|PROT_EXEC))return false;
  mi_home_search_copy_original=hook.relay+32;
 }
 if(mprotect(reinterpret_cast<void*>(low),page,PROT_READ|PROT_WRITE|PROT_EXEC))return false;
 if(on){intptr_t delta=hook.relay-target;uint32_t branch=0x14000000|((delta>>2)&0x03ffffff);__atomic_store_n(reinterpret_cast<uint32_t*>(target),branch,__ATOMIC_RELEASE);}
 else memcpy(target,hook.saved,4);
 __builtin___clear_cache(reinterpret_cast<char*>(target),reinterpret_cast<char*>(target+4));
 return mprotect(reinterpret_cast<void*>(low),page,PROT_READ|PROT_EXEC)==0;
}
__attribute__((constructor)) static void prepare(){
 char name[128]{};FILE* f=fopen("/proc/self/cmdline","r");if(!f)return;fread(name,1,127,f);fclose(f);if(strcmp(name,"com.miui.home"))return;
 dl_iterate_phdr(modules,nullptr);if(matches!=1)return;
 if(memcmp(reinterpret_cast<void*>(engine+kSearchShared),kSearchSharedBytes,24))return;
 void* owner=dlopen("/data/local/tmp/liquidtab-home-probe/libliquidtab_home_search_owner_v2.so",RTLD_NOW|RTLD_NOLOAD);if(!owner)return;
 canonical=reinterpret_cast<int(*)(void*)>(dlsym(owner,"mi_home_is_search_filter"));if(!canonical)return;
 memcpy(hook.saved,reinterpret_cast<void*>(engine+kSearchShared),4);ready=true;
}
extern "C" __attribute__((visibility("default"))) uintptr_t mi_home_bridge_target(){return ready?engine+kSearchShared:0;}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_status(){return (__atomic_load_n(&transfers,__ATOMIC_RELAXED)<<8)|(ready?1:0)|(enabled?2:0);}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_set_enabled(int value){
 if(!ready)return 0;if(!value)enabled=false;if(!patch(value!=0))return 0;if(value)enabled=true;return mi_home_bridge_status();
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_cleanup(){
 if(enabled)return 0;pthread_mutex_lock(&mutex);
 for(unsigned i=0;i<count;i++)release(copies[i]);count=next=0;
 pthread_mutex_unlock(&mutex);return 1;
}
