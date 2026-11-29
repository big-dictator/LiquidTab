
#include <link.h>
#include <dlfcn.h>
#include <pthread.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <sys/mman.h>
#include <unistd.h>
#include "paged_semantic_contract_v5.h"
#include "provider_refresh.generated.h"
#include "paged_interaction_state_v5.h"
#include "semantics_provider.generated.h"
#include "interaction_contract_v3.generated.h"
using namespace home_semantics;
static_assert(Model::legacy_prefix_bytes()==kProviderModelBytes,"owned semantic provider POD layout drift");
using InteractionState=home_interactions::State;
static Model model;static Snapshot paged_bindings{};static InteractionSnapshot published{};static InteractionState dump{};
static int (*legacy_bindings)(Snapshot*);
static pthread_mutex_t model_mutex=PTHREAD_MUTEX_INITIALIZER,publication_mutex=PTHREAD_MUTEX_INITIALIZER;
extern "C" void mi_home_source_anchor_hook();extern "C" void mi_home_shortcut_blur_hook();
extern "C" {__attribute__((visibility("hidden"))) void *mi_home_source_anchor_resume,*mi_home_shortcut_blur_resume;
 __attribute__((visibility("hidden"))) uint64_t mi_home_source_anchor[4]{},mi_home_source_density=0,mi_home_native_blur_dp=0,mi_home_config_blur_bits=0,mi_home_config_blur_valid=0;}
static uintptr_t rust,dart,provider;static unsigned rm,dm,pm;static bool ready,enabled,seeded;
static uint64_t packets,rejections;
extern "C" void mi_home_interaction_semantics_hook();extern "C" void mi_home_folder_source_hook();extern "C" void mi_home_folder_source_clear_hook();
extern "C" {__attribute__((visibility("hidden"))) void *mi_home_interaction_previous,*mi_home_folder_source_resume,*mi_home_folder_source_clear_resume;__attribute__((visibility("hidden"))) uint64_t mi_home_folder_source_id=0,mi_home_folder_source_active=0;}
static int modules(dl_phdr_info*i,size_t,void*){
 if(i->dlpi_name&&strstr(i->dlpi_name,"/libapp_launcher.so")){rust=i->dlpi_addr;++rm;}
 if(i->dlpi_name&&strstr(i->dlpi_name,"/libapp.so")){dart=i->dlpi_addr;++dm;}
 if(i->dlpi_name&&strstr(i->dlpi_name,"/libliquidtab_home_semantic_provider.so")){provider=i->dlpi_addr;++pm;}
 return 0;
}
struct MenuIdentifiers {uint64_t remaining,packets,window_count,name_count;uint64_t windows[16];char names[96][96];};static MenuIdentifiers identifiers{64};
static void capture_identifiers(uint64_t window,const StringView*strings,uint64_t count){
 if(!__atomic_load_n(&identifiers.remaining,__ATOMIC_ACQUIRE))return;__atomic_sub_fetch(&identifiers.remaining,1,__ATOMIC_RELAXED);++identifiers.packets;
 bool known=false;for(unsigned i=0;i<identifiers.window_count;i++)known|=identifiers.windows[i]==window;if(!known&&identifiers.window_count<16)identifiers.windows[identifiers.window_count++]=window;
 for(uint64_t i=0;i<count&&i<2048;i++){const auto&v=strings[i];if(v.size<17||v.size>95||memcmp(v.data,"com.miui.home:id/",17))continue;char value[96]{};memcpy(value,v.data,v.size);
  bool seen=false;for(unsigned j=0;j<identifiers.name_count;j++)seen|=!strcmp(identifiers.names[j],value);if(!seen&&identifiers.name_count<96)memcpy(identifiers.names[identifiers.name_count++],value,96);
 }
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_menu_identifiers(){__atomic_store_n(&identifiers.remaining,64,__ATOMIC_RELEASE);return reinterpret_cast<uintptr_t>(&identifiers);}
extern "C" __attribute__((visibility("hidden"))) void mi_home_interaction_observe(void*,uint64_t window,const void* bytes,uint64_t length,const StringView* strings,uint64_t count,const void*,uint64_t){
 if(!enabled)return;capture_identifiers(window,strings,count);if(window!=0)return;
 pthread_mutex_lock(&model_mutex);
 if(!seeded){
  auto* legacy_lock=reinterpret_cast<pthread_mutex_t*>(provider+kProviderModelMutex);
  pthread_mutex_lock(legacy_lock);seeded=model.seed_legacy(reinterpret_cast<void*>(provider+kProviderModel),kProviderModelBytes);pthread_mutex_unlock(legacy_lock);
 }
 if(seeded){Snapshot unused{};InteractionSnapshot next{};model.update(bytes,length,strings,count,unused,&next,false);
  if(next.epoch){pthread_mutex_lock(&publication_mutex);published=next;if(unused.epoch)paged_bindings=unused;pthread_mutex_unlock(&publication_mutex);}
  else __atomic_add_fetch(&rejections,1,__ATOMIC_RELAXED);
 }
 __atomic_add_fetch(&packets,1,__ATOMIC_RELAXED);pthread_mutex_unlock(&model_mutex);
}
extern "C" __attribute__((visibility("default"))) int mi_home_copy_interaction_state(InteractionState* out){
 if(!out||!enabled)return 0;pthread_mutex_lock(&publication_mutex);out->graph=published;pthread_mutex_unlock(&publication_mutex);
 out->source_id=__atomic_load_n(&mi_home_folder_source_id,__ATOMIC_ACQUIRE);out->source_active=__atomic_load_n(&mi_home_folder_source_active,__ATOMIC_ACQUIRE);
 for(unsigned i=0;i<4;i++){uint64_t bits=__atomic_load_n(&mi_home_source_anchor[i],__ATOMIC_ACQUIRE);memcpy(&out->anchor[i],&bits,8);}
 uint64_t density=__atomic_load_n(&mi_home_source_density,__ATOMIC_ACQUIRE),blur=__atomic_load_n(&mi_home_native_blur_dp,__ATOMIC_ACQUIRE);memcpy(&out->density,&density,8);memcpy(&out->native_blur_dp,&blur,8);
 return out->graph.epoch!=0||out->source_id!=0;
}
struct Patch{uintptr_t address;void* replacement;void** resume;uint32_t saved;unsigned char* relay;bool chained;};
static Patch patches[5]{};
static void jump(unsigned char*p,void*t){const uint32_t code[]={0x58000051,0xd61f0220};memcpy(p,code,8);memcpy(p+8,&t,8);}
__attribute__((constructor))static void prepare(){
 char name[128]{};FILE*f=fopen("/proc/self/cmdline","r");if(!f)return;fread(name,1,127,f);fclose(f);if(strcmp(name,"com.miui.home"))return;
 dl_iterate_phdr(modules,nullptr);if(rm!=1||dm!=1||pm!=1)return;
 void*old=dlopen("/data/local/tmp/liquidtab-home-probe/libliquidtab_home_semantic_provider.so",RTLD_NOW|RTLD_NOLOAD);if(!old)return;legacy_bindings=(int(*)(Snapshot*))dlsym(old,"mi_home_copy_semantic_bindings");if(!legacy_bindings)return;
 if(memcmp(reinterpret_cast<void*>(dart+kSourceAnchorJoin),kSourceAnchorBytes,24)||memcmp(reinterpret_cast<void*>(dart+kShortcutBlurJoin),kShortcutBlurBytes,24))return;
 for(const auto&c:kInteractionChecks)if(memcmp(reinterpret_cast<void*>(dart+c.offset),c.bytes,c.length))return;
 if(memcmp(reinterpret_cast<void*>(rust+kRustSemantics+4),kSemanticsBytes+4,20))return;
 uint32_t branch=*reinterpret_cast<uint32_t*>(rust+kRustSemantics);if(branch>>26!=5)return;
 int64_t imm=branch&0x3ffffff;if(imm&(1<<25))imm-=1<<26;
 auto* previous=reinterpret_cast<unsigned char*>(rust+kRustSemantics+(imm<<2));const uint32_t expected[]={0x58000051,0xd61f0220};
 if(memcmp(previous,expected,8))return;void* destination{};memcpy(&destination,previous+8,8);if(reinterpret_cast<uintptr_t>(destination)!=provider+kProviderHook)return;
 mi_home_interaction_previous=previous;
 patches[0]={rust+kRustSemantics,reinterpret_cast<void*>(mi_home_interaction_semantics_hook),&mi_home_interaction_previous,branch,nullptr,true};
 patches[1]={dart+kFolderSource,reinterpret_cast<void*>(mi_home_folder_source_hook),&mi_home_folder_source_resume,*reinterpret_cast<uint32_t*>(dart+kFolderSource),nullptr,false};
 patches[2]={dart+kFolderSourceClear,reinterpret_cast<void*>(mi_home_folder_source_clear_hook),&mi_home_folder_source_clear_resume,*reinterpret_cast<uint32_t*>(dart+kFolderSourceClear),nullptr,false};
 patches[3]={dart+kSourceAnchorJoin,reinterpret_cast<void*>(mi_home_source_anchor_hook),&mi_home_source_anchor_resume,*reinterpret_cast<uint32_t*>(dart+kSourceAnchorJoin),nullptr,false};
 patches[4]={dart+kShortcutBlurJoin,reinterpret_cast<void*>(mi_home_shortcut_blur_hook),&mi_home_shortcut_blur_resume,*reinterpret_cast<uint32_t*>(dart+kShortcutBlurJoin),nullptr,false};ready=true;
}
extern "C" __attribute__((visibility("default"))) uintptr_t mi_home_bridge_target(){return ready?patches[0].address:0;}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_status(){return (__atomic_load_n(&packets,__ATOMIC_RELAXED)<<8)|(ready?1:0)|(enabled?2:0);}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_metrics(){mi_home_copy_interaction_state(&dump);return reinterpret_cast<uintptr_t>(&dump);}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_set_enabled(int v){
 if(!ready)return 0;size_t page=getpagesize();if(!v)enabled=false;
 for(auto&p:patches){auto*t=reinterpret_cast<unsigned char*>(p.address);uintptr_t low=p.address&~(page-1);
  if(v&&!p.relay){
   for(uintptr_t delta=page;delta<0x7f00000&&!p.relay;delta+=page)for(int side=0;side<2;side++){
    void*m=mmap(reinterpret_cast<void*>(side?low-delta:low+delta),page,3,MAP_PRIVATE|MAP_ANONYMOUS|MAP_FIXED_NOREPLACE,-1,0);if(m!=MAP_FAILED){p.relay=static_cast<unsigned char*>(m);break;}}
   if(!p.relay)return 0;jump(p.relay,p.replacement);
   if(!p.chained){memcpy(p.relay+32,&p.saved,4);jump(p.relay+36,t+4);*p.resume=p.relay+32;}
   __builtin___clear_cache(reinterpret_cast<char*>(p.relay),reinterpret_cast<char*>(p.relay+64));if(mprotect(p.relay,page,5))return 0;
  }
  if(mprotect(reinterpret_cast<void*>(low),page,7))return 0;
  uint32_t word=v?0x14000000|(((p.relay-t)>>2)&0x3ffffff):p.saved;__atomic_store_n(reinterpret_cast<uint32_t*>(t),word,__ATOMIC_RELEASE);
  __builtin___clear_cache(reinterpret_cast<char*>(t),reinterpret_cast<char*>(t+4));if(mprotect(reinterpret_cast<void*>(low),page,5))return 0;
 }enabled=v!=0;return mi_home_bridge_status();
}

extern "C" __attribute__((visibility("default"))) uint64_t mi_home_set_menu_blur(uint64_t centi_dp){
 if(centi_dp>10000)return 0;double value=centi_dp?double(centi_dp)/100:.01;uint64_t bits;memcpy(&bits,&value,8);__atomic_store_n(&mi_home_config_blur_bits,bits,__ATOMIC_RELEASE);__atomic_store_n(&mi_home_config_blur_valid,1,__ATOMIC_RELEASE);return 1;
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_menu_blur_default(){uint64_t bits=__atomic_load_n(&mi_home_native_blur_dp,__ATOMIC_ACQUIRE);double value;memcpy(&value,&bits,8);return value>=0&&value<=100?uint64_t(value*100+.5):0;}

extern "C" __attribute__((visibility("default"))) int mi_home_copy_semantic_bindings(Snapshot*out){
 if(!out||!enabled)return 0;pthread_mutex_lock(&publication_mutex);*out=paged_bindings;pthread_mutex_unlock(&publication_mutex);
 return out->epoch?1:legacy_bindings(out);
}

// Called with peer threads RUNNING. The verified native Shell setter queues
// semantics changes on its own task runner; no Dart entry point is called.
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_refresh_owned_semantics(){
 if(!enabled)return 0;void*owner=*reinterpret_cast<void**>(provider+kProviderOwnerPlatform);
 auto native=*reinterpret_cast<void(**)(void*,bool)>(provider+kProviderNativeSemanticsResume);
 if(!owner||!native)return 0;native(owner,false);native(owner,true);return 1;
}
