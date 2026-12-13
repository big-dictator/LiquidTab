#include <android/log.h>
#include <link.h>
#include <pthread.h>
#include <sys/mman.h>
#include <unistd.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include "semantic_contract.h"
#include "semantics_provider.generated.h"
using namespace home_semantics;
static uintptr_t rust,engine;static unsigned matches,engine_matches;static bool ready,enabled;
static Model model;
static Snapshot bindings{};
static uint64_t binding_revision;
static pthread_mutex_t model_mutex=PTHREAD_MUTEX_INITIALIZER,binding_mutex=PTHREAD_MUTEX_INITIALIZER;
static void* owner_platform;
static bool external_requested,reported_error;
static const char* binding_error="launcher semantics modules missing or ambiguous";
static void(*binding_observer)(const Snapshot*);
extern "C" void mi_home_semantics_hook();
extern "C" void mi_home_semantics_state_hook();
extern "C" {__attribute__((visibility("hidden"))) void* mi_home_semantics_original=nullptr;__attribute__((visibility("hidden"))) void* mi_home_semantics_state_original=nullptr;}
extern "C" __attribute__((visibility("hidden"))) int mi_home_keep_semantics(void* owner,int value){
 if(!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE))return value;
 if(!owner_platform)owner_platform=owner;
 if(owner_platform!=owner)return value;
 __atomic_store_n(&external_requested,value!=0,__ATOMIC_RELEASE);
 return 1;
}
extern "C" __attribute__((visibility("hidden"))) void mi_home_observe_semantics(void*,uint64_t window,const void* bytes,uint64_t length,const StringView* strings,uint64_t count,const void*,uint64_t){
 if(!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE)||window!=0)return;
 pthread_mutex_lock(&model_mutex);Snapshot next{};bool published=false;
 if(model.update(bytes,length,strings,count,next)){
  pthread_mutex_lock(&binding_mutex);bool first=bindings.epoch==0;bindings=next;
  __atomic_add_fetch(&binding_revision,1,__ATOMIC_RELEASE);pthread_mutex_unlock(&binding_mutex);
  published=true;
  if(first)__android_log_print(ANDROID_LOG_INFO,"LiquidTabHomeSemantic","verified native launcher graph: folders=%u viewport=%.0fx%.0f",next.count,next.viewport[0],next.viewport[1]);
 }else if(!reported_error){reported_error=true;__android_log_print(ANDROID_LOG_WARN,"LiquidTabHomeSemantic","native semantic contract rejected: %s",model.error());}
 pthread_mutex_unlock(&model_mutex);
 auto observer=__atomic_load_n(&binding_observer,__ATOMIC_ACQUIRE);
 if(published&&observer)observer(&next);
}
extern "C" __attribute__((visibility("default"))) void mi_home_set_binding_observer(void(*observer)(const Snapshot*)){
 __atomic_store_n(&binding_observer,observer,__ATOMIC_RELEASE);
 Snapshot current{};pthread_mutex_lock(&binding_mutex);current=bindings;pthread_mutex_unlock(&binding_mutex);
 if(observer&&current.epoch)observer(&current);
}
extern "C" __attribute__((visibility("default"))) int mi_home_copy_semantic_bindings(Snapshot* out){
 if(!out||!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE))return 0;
 pthread_mutex_lock(&binding_mutex);*out=bindings;pthread_mutex_unlock(&binding_mutex);return out->epoch!=0;
}
extern "C" __attribute__((visibility("default"))) int mi_home_refresh_semantic_snapshot(Snapshot* out,uint64_t* seen){
 if(!out||!seen||!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE))return 0;
 const auto revision=__atomic_load_n(&binding_revision,__ATOMIC_ACQUIRE);
 if(!revision)return 0;
 if(revision==*seen)return 1;
 pthread_mutex_lock(&binding_mutex);
 *out=bindings;
 *seen=__atomic_load_n(&binding_revision,__ATOMIC_RELAXED);
 pthread_mutex_unlock(&binding_mutex);
 return 1;
}
static int find_modules(dl_phdr_info* info,size_t,void*){
 if(info->dlpi_name&&strstr(info->dlpi_name,"/libapp_launcher.so")){rust=info->dlpi_addr;++matches;}
 if(info->dlpi_name&&strstr(info->dlpi_name,"/libhyper_os_flutter.so")){engine=info->dlpi_addr;++engine_matches;}
 return 0;
}
struct Patch {uintptr_t* module;uintptr_t offset;void* hook;void** original;unsigned char saved[4];unsigned char* relay;};
static Patch patches[]={{&rust,0,reinterpret_cast<void*>(mi_home_semantics_hook),&mi_home_semantics_original,{},nullptr},{&engine,kSemanticsEnabled,reinterpret_cast<void*>(mi_home_semantics_state_hook),&mi_home_semantics_state_original,{},nullptr}};
static void jump(unsigned char* p,void* target){const uint32_t code[2]={0x58000051,0xd61f0220};memcpy(p,code,8);memcpy(p+8,&target,8);}
static bool patch(Patch& p,bool on){
 const size_t page=getpagesize();auto* target=reinterpret_cast<unsigned char*>(*p.module+p.offset);
 uintptr_t low=reinterpret_cast<uintptr_t>(target)&~(page-1);
 if(on&&!p.relay){
  for(uintptr_t delta=page;delta<0x07f00000&&!p.relay;delta+=page)for(int side=0;side<2;side++){
   uintptr_t hint=side?low-delta:low+delta;
   void* memory=mmap(reinterpret_cast<void*>(hint),page,PROT_READ|PROT_WRITE,MAP_PRIVATE|MAP_ANONYMOUS|MAP_FIXED_NOREPLACE,-1,0);
   if(memory!=MAP_FAILED){p.relay=static_cast<unsigned char*>(memory);break;}
  }
  if(!p.relay)return false;
  jump(p.relay,p.hook);memcpy(p.relay+32,target,4);jump(p.relay+36,target+4);
  __builtin___clear_cache(reinterpret_cast<char*>(p.relay),reinterpret_cast<char*>(p.relay+64));
  if(mprotect(p.relay,page,PROT_READ|PROT_EXEC))return false;
  *p.original=p.relay+32;
 }
 if(mprotect(reinterpret_cast<void*>(low),page,PROT_READ|PROT_WRITE|PROT_EXEC))return false;
 if(on){intptr_t delta=p.relay-target;uint32_t branch=0x14000000|((delta>>2)&0x03ffffff);__atomic_store_n(reinterpret_cast<uint32_t*>(target),branch,__ATOMIC_RELEASE);}
 else memcpy(target,p.saved,4);
 __builtin___clear_cache(reinterpret_cast<char*>(target),reinterpret_cast<char*>(target+4));
 return mprotect(reinterpret_cast<void*>(low),page,PROT_READ|PROT_EXEC)==0;
}


__attribute__((constructor)) static void prepare(){
 char name[128]{};FILE* f=fopen("/proc/self/cmdline","r");if(!f)return;fread(name,1,127,f);fclose(f);if(strcmp(name,"com.miui.home"))return;
 dl_iterate_phdr(find_modules,nullptr);
 if(matches!=1||engine_matches!=1)return;
#ifdef LIQUIDTAB_LSP_INPROCESS
 auto runtime=dlopen(home_runtime_path("libliquidtab_home_runtime.so"),RTLD_NOW|RTLD_NOLOAD);
 auto resolve=runtime?reinterpret_cast<uintptr_t(*)()>(dlsym(runtime,"mi_home_resolve_semantics_site")):nullptr;
 const auto site=resolve?resolve():0;
 if(runtime)dlclose(runtime);
 if(!site||site<=rust){binding_error="window semantics callback ownership or argument ABI rejected";return;}
 patches[0].offset=site-rust;
#else
 patches[0].offset=kRustSemantics;
 if(memcmp(reinterpret_cast<void*>(rust+kRustSemantics),kSemanticsBytes,24))return;
#endif
 if(memcmp(reinterpret_cast<void*>(engine+kSemanticsEnabled),kSemanticsEnabledBytes,24)){binding_error="engine semantics enable ABI rejected";return;}
 for(auto& p:patches)memcpy(p.saved,reinterpret_cast<void*>(*p.module+p.offset),4);ready=true;
}
extern "C" __attribute__((visibility("default"))) uintptr_t mi_home_bridge_target(){return ready?rust+patches[0].offset:0;}
extern "C" __attribute__((visibility("default"))) const char* mi_home_bridge_last_error(){return ready?nullptr:binding_error;}
#ifdef LIQUIDTAB_LSP_INPROCESS
extern "C" __attribute__((visibility("default"))) uintptr_t mi_home_owned_semantics_relay(){
 if(!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE)||!patches[0].relay)return 0;
 const auto site=mi_home_bridge_target(),relay=reinterpret_cast<uintptr_t>(patches[0].relay);
 const uint32_t branch=0x14000000u|uint32_t(((relay-site)>>2)&0x03ffffff);
 return __atomic_load_n(reinterpret_cast<const uint32_t*>(site),__ATOMIC_ACQUIRE)==branch?relay:0;
}
#endif
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_status(){return (__atomic_load_n(&binding_revision,__ATOMIC_ACQUIRE)<<8)|(ready?1:0)|(__atomic_load_n(&enabled,__ATOMIC_ACQUIRE)?2:0);}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_metrics(){return reinterpret_cast<uintptr_t>(&bindings);}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_set_enabled(int value){
 if(!ready)return 0;
 if(!value)__atomic_store_n(&enabled,false,__ATOMIC_RELEASE);
 for(auto& p:patches)if(!patch(p,value!=0))return 0;
 if(value)__atomic_store_n(&enabled,true,__ATOMIC_RELEASE);
 return mi_home_bridge_status();
}
// Run only after the loader has resumed all peer threads. The native setter
// posts to the engine task runner and may take locks.
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_cleanup(){
 if(!__atomic_load_n(&enabled,__ATOMIC_ACQUIRE)&&owner_platform)
  reinterpret_cast<void(*)(void*,bool)>(engine+kSemanticsEnabled)(owner_platform,__atomic_load_n(&external_requested,__ATOMIC_ACQUIRE));
 return 1;
}
