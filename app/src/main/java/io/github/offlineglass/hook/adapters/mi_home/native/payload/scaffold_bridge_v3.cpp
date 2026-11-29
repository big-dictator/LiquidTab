#include <android/log.h>
#include <link.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <sys/mman.h>
#include <unistd.h>
#include "scaffold_config.generated.h"
#ifdef LIQUIDTAB_LSP_INPROCESS
#include "dock_scaffold_contract.h"
#include "runtime_paths.h"
#include <dlfcn.h>
extern "C" {
__attribute__((visibility("hidden"))) uint64_t mi_home_stack_tag,mi_home_glass_tag,mi_home_glass_pool_offset;
}
#endif

extern "C" void mi_home_scaffold();
extern "C" { __attribute__((visibility("hidden"))) void* mi_home_original_allocator = nullptr; __attribute__((visibility("hidden"))) uintptr_t mi_home_scope_return = 0; __attribute__((visibility("hidden"))) uint64_t mi_home_scaffold_calls = 0; __attribute__((visibility("hidden"))) uint64_t mi_home_stack_total = 0; }
static uintptr_t base;
static uintptr_t target_offset;
static unsigned matches;
static bool ready, enabled;
static unsigned char original[16];
static unsigned char* relay;
static int find_app(dl_phdr_info* info,size_t,void*) {
    if(info->dlpi_name && strstr(info->dlpi_name,"/libapp.so")) {
        base=info->dlpi_addr; ++matches;
    }
    return 0;
}
__attribute__((constructor)) static void prepare() {
    if(ready)return;
    base=0; matches=0;
    char name[128]{};
    FILE* f=fopen("/proc/self/cmdline","r");
    if(!f)return;
    fread(name,1,sizeof(name)-1,f); fclose(f);
    if(strcmp(name,"com.miui.home"))return;
    dl_iterate_phdr(find_app,nullptr);
    if(matches!=1){__android_log_print(ANDROID_LOG_INFO,"LiquidTabHomeProbe","waiting for exactly one loaded Dart application: matches=%u",matches);return;}
#ifdef LIQUIDTAB_LSP_INPROCESS
    auto runtime=dlopen(home_runtime_path("libliquidtab_home_runtime.so"),RTLD_NOW|RTLD_NOLOAD);
    auto resolve=runtime?reinterpret_cast<bool(*)(HomeDockScaffoldContract*)>(dlsym(runtime,"mi_home_resolve_dock_scaffold")):nullptr;
    HomeDockScaffoldContract contract;
    const bool resolved=resolve&&resolve(&contract);
    if(runtime)dlclose(runtime);
    if(!resolved)return;
    target_offset=contract.target;
    mi_home_original_allocator=reinterpret_cast<void*>(base+contract.allocator);
    mi_home_scope_return=base+contract.stack_return;
    mi_home_stack_tag=contract.stack_tag;
    mi_home_glass_tag=contract.glass_tag;
    mi_home_glass_pool_offset=contract.glass_pool_offset;
#else
    for(const auto& check:kChecks)
        if(memcmp(reinterpret_cast<void*>(base+check.offset),check.bytes,16)){__android_log_print(ANDROID_LOG_ERROR,"LiquidTabHomeProbe","instruction contract mismatch at %lx",static_cast<unsigned long>(check.offset));return;}
    mi_home_original_allocator=reinterpret_cast<void*>(base+kOriginalAllocator);
    mi_home_scope_return=base+kScopeReturn;
    target_offset=kTarget;
#endif
    memcpy(original,reinterpret_cast<void*>(base+target_offset),16);
    ready=true;
    __android_log_print(ANDROID_LOG_INFO,"LiquidTabHomeProbe","validated phone-only scaffold; no hook enabled");
}
extern "C" __attribute__((visibility("default"))) uintptr_t mi_home_bridge_target() {
    if(!ready)prepare();
    return ready?base+target_offset:0;
}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_status() {
    return (__atomic_load_n(&mi_home_stack_total,__ATOMIC_RELAXED)<<32)|(__atomic_load_n(&mi_home_scaffold_calls,__ATOMIC_RELAXED)<<8)|(ready?1:0)|(enabled?2:0);
}
// Called only while the external package-restricted loader has stopped peers.
// No allocation, Android logging or locks are allowed here.
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bridge_set_enabled(int value) {
    if(!ready)return 0;
    const size_t page=static_cast<size_t>(getpagesize());
    unsigned char* target=reinterpret_cast<unsigned char*>(base+target_offset);
    uintptr_t low=reinterpret_cast<uintptr_t>(target)&~(page-1);
    size_t length=((reinterpret_cast<uintptr_t>(target)+16+page-1)&~(page-1))-low;
    if(mprotect(reinterpret_cast<void*>(low),length,PROT_READ|PROT_WRITE|PROT_EXEC))return 0;
    if(value) {
        if(!relay) {
            for(uintptr_t delta=page;delta<0x07f00000&&!relay;delta+=page) {
                for(int side=0;side<2;side++) {
                    uintptr_t hint=side?low-delta:low+delta;
                    void* memory=mmap(reinterpret_cast<void*>(hint),page,PROT_READ|PROT_WRITE,MAP_PRIVATE|MAP_ANONYMOUS|MAP_FIXED_NOREPLACE,-1,0);
                    if(memory!=MAP_FAILED){relay=static_cast<unsigned char*>(memory);break;}
                }
            }
            if(!relay){mprotect(reinterpret_cast<void*>(low),length,PROT_READ|PROT_EXEC);return 0;}
            const uint32_t jump[2]={0x58000050,0xd61f0200};
            void* destination=reinterpret_cast<void*>(mi_home_scaffold);
            memcpy(relay,jump,8);memcpy(relay+8,&destination,8);
            __builtin___clear_cache(reinterpret_cast<char*>(relay),reinterpret_cast<char*>(relay+16));
            if(mprotect(relay,page,PROT_READ|PROT_EXEC)){mprotect(reinterpret_cast<void*>(low),length,PROT_READ|PROT_EXEC);return 0;}
        }
        intptr_t delta=reinterpret_cast<intptr_t>(relay)-reinterpret_cast<intptr_t>(target);
        uint32_t branch=0x14000000|((delta>>2)&0x03ffffff);
        __atomic_store_n(reinterpret_cast<uint32_t*>(target),branch,__ATOMIC_RELEASE);
    } else memcpy(target,original,4);
    __builtin___clear_cache(reinterpret_cast<char*>(target),reinterpret_cast<char*>(target+16));
    if(mprotect(reinterpret_cast<void*>(low),length,PROT_READ|PROT_EXEC))return 0;
    enabled=value!=0;
    return mi_home_bridge_status();
}
