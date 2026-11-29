#include <dlfcn.h>
#include <link.h>
#include <sys/mman.h>
#include <unistd.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include "menu_background.generated.h"
#include "menu_background_policy.h"
extern "C" {
__attribute__((visibility("hidden"))) uint64_t menu_background_requested=0,menu_background_scope=0,menu_background_density=0;
__attribute__((visibility("hidden"))) void *menu_signal_resume,*menu_radius_resume,*menu_density_resume;
void menu_signal_hook();void menu_radius_hook();void menu_density_hook();
}
static uintptr_t dart;static unsigned matches;static bool ready,enabled;
static uint64_t configured,valid,samples,last_native,last_applied;
static int modules(dl_phdr_info*i,size_t,void*){if(i->dlpi_name&&strstr(i->dlpi_name,"/libapp.so")){dart=i->dlpi_addr;++matches;}return 0;}
extern "C" __attribute__((visibility("hidden"))) uint64_t menu_background_radius(uint64_t original,double ratio){
 if(!enabled)return original;
 bool scope=__atomic_load_n(&menu_background_scope,__ATOMIC_ACQUIRE)!=0;
 if(scope&&!__atomic_load_n(&menu_background_requested,__ATOMIC_ACQUIRE)&&ratio==0)
  __atomic_store_n(&menu_background_scope,0,__ATOMIC_RELEASE);
 uint64_t db=__atomic_load_n(&menu_background_density,__ATOMIC_ACQUIRE),cb=__atomic_load_n(&configured,__ATOMIC_ACQUIRE);
 double density,dp;memcpy(&density,&db,8);memcpy(&dp,&cb,8);
 uint64_t result=home_menu_background::radius(original,scope&&__atomic_load_n(&valid,__ATOMIC_ACQUIRE),dp,density,ratio);
 if(scope){__atomic_add_fetch(&samples,1,__ATOMIC_RELAXED);__atomic_store_n(&last_native,original,__ATOMIC_RELAXED);__atomic_store_n(&last_applied,result,__ATOMIC_RELAXED);}
 return result;
}
struct Patch{uintptr_t offset;void*hook;void**resume;uint32_t saved;unsigned char*relay;};
static Patch patches[]={{kMenuSignal,(void*)menu_signal_hook,&menu_signal_resume},{kBackgroundRadius,(void*)menu_radius_hook,&menu_radius_resume},{kMenuDensity,(void*)menu_density_hook,&menu_density_resume}};
static void jump(unsigned char*p,void*t){const uint32_t words[]={0x58000051,0xd61f0220};memcpy(p,words,8);memcpy(p+8,&t,8);}
__attribute__((constructor)) static void prepare(){
 char name[128]{};FILE*f=fopen("/proc/self/cmdline","r");if(!f)return;fread(name,1,127,f);fclose(f);if(strcmp(name,"com.miui.home"))return;
 dl_iterate_phdr(modules,nullptr);if(matches!=1)return;
 if(memcmp((void*)(dart+kMenuSignal),kMenuSignalBytes,24)||memcmp((void*)(dart+kBackgroundRadius),kBackgroundRadiusBytes,24)||memcmp((void*)(dart+kMenuDensity),kMenuDensityBytes,24))return;
 for(auto&p:patches)memcpy(&p.saved,(void*)(dart+p.offset),4);ready=true;
}
extern "C" __attribute__((visibility("default"))) uintptr_t mi_home_bridge_target(){return ready?dart+kMenuSignal:0;}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_status(){return (__atomic_load_n(&samples,__ATOMIC_RELAXED)<<8)|(ready?1:0)|(enabled?2:0);}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_metrics(){return (__atomic_load_n(&last_native,__ATOMIC_RELAXED)<<32)|__atomic_load_n(&last_applied,__ATOMIC_RELAXED);}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_set_menu_blur(uint64_t centi){if(centi>10000)return 0;double dp=double(centi)/100;uint64_t bits;memcpy(&bits,&dp,8);__atomic_store_n(&configured,bits,__ATOMIC_RELEASE);__atomic_store_n(&valid,1,__ATOMIC_RELEASE);return 1;}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_set_enabled(int on){
 if(!ready)return 0;if(!on)enabled=false;size_t page=getpagesize();
 for(auto&p:patches){auto*t=(unsigned char*)(dart+p.offset);uintptr_t low=(uintptr_t)t&~(page-1);
  if(on&&!p.relay){for(uintptr_t delta=page;delta<0x7f00000&&!p.relay;delta+=page)for(int side=0;side<2;side++){
   void*m=mmap((void*)(side?low-delta:low+delta),page,3,MAP_PRIVATE|MAP_ANONYMOUS|MAP_FIXED_NOREPLACE,-1,0);if(m!=MAP_FAILED){p.relay=(unsigned char*)m;break;}}
   if(!p.relay)return 0;jump(p.relay,p.hook);memcpy(p.relay+32,&p.saved,4);jump(p.relay+36,t+4);__builtin___clear_cache((char*)p.relay,(char*)p.relay+64);if(mprotect(p.relay,page,5))return 0;*p.resume=p.relay+32;}
  if(mprotect((void*)low,page,7))return 0;uint32_t word=on?0x14000000|(((p.relay-t)>>2)&0x3ffffff):p.saved;__atomic_store_n((uint32_t*)t,word,__ATOMIC_RELEASE);__builtin___clear_cache((char*)t,(char*)t+4);if(mprotect((void*)low,page,5))return 0;
 }enabled=on!=0;if(!on){menu_background_requested=0;menu_background_scope=0;}return mi_home_bridge_status();
}
