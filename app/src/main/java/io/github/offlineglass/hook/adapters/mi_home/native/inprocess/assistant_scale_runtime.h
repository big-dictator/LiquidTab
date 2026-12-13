#pragma once
#include "assistant_scale_resolver.h"

// Written only by the config worker. Publish the ratio after both routes are
// installed, so a partially supported launcher always uses its native values.
extern "C" {
__attribute__((visibility("hidden"),used)) uint64_t lt_feed_ratio=UINT64_MAX;
__attribute__((visibility("hidden"),used)) uintptr_t lt_feed_gestures[5]{},lt_feed_states[3]{};
__attribute__((visibility("hidden"),used)) void *lt_feed_setter=nullptr,*lt_feed_state=nullptr;
}
static std::atomic<int> assistant_scale_binding{0};
#define LT_LOAD_RATIO "adrp x17,lt_feed_ratio\n add x17,x17,:lo12:lt_feed_ratio\n ldar x17,[x17]\n"
#define LT_FIND_SCALE_SITE(sites) \
 "adrp x16," #sites "\n add x16,x16,:lo12:" #sites "\n" \
 "1: ldr x17,[x16],#8\n cbz x17,4f\n cmp x17,x30\n b.ne 1b\n"
#define LT_SCALE_D0 \
 LT_LOAD_RATIO "cmn x17,#1\n b.eq 3f\n cbnz x17,2f\n fmov d0,#1.0\n b 3f\n" \
 "2: str q1,[sp,#-16]!\n fmov d1,#1.0\n fsub d0,d0,d1\n fmov d1,x17\n" \
 "fmul d0,d0,d1\n fmov d1,#1.0\n fadd d0,d0,d1\n ldr q1,[sp],#16\n 3:\n"
#define LT_ORIGINAL(name) "adrp x16," #name "\n ldr x16,[x16,:lo12:" #name "]\n"
__attribute__((naked)) static void assistant_drag_scale(){
 asm volatile(LT_HOLD_WIDGET_SCALE(lt_overlay_scale_hits) LT_LOAD_RATIO "cmn x17,#1\n b.eq 4f\n" LT_FIND_SCALE_SITE(lt_feed_gestures)
              LT_SCALE_D0 "4:\n" LT_ORIGINAL(lt_feed_setter) "br x16\n");
}
__attribute__((naked)) static void assistant_state_scale(){
 asm volatile(LT_LOAD_RATIO "cmn x17,#1\n b.eq 4f\n" LT_FIND_SCALE_SITE(lt_feed_states)
              "str x30,[sp,#-16]!\n" LT_ORIGINAL(lt_feed_state) "blr x16\n ldr x30,[sp],#16\n"
              LT_SCALE_D0 "ret\n 4:\n" LT_ORIGINAL(lt_feed_state) "br x16\n");
}
#undef LT_LOAD_RATIO
#undef LT_FIND_SCALE_SITE
#undef LT_SCALE_D0
#undef LT_ORIGINAL

static void bind_assistant_scale(){
 static std::mutex discovery;
 std::lock_guard<std::mutex> guard(discovery);
 if(!assistant_scale_binding.load()&&home_api){
  LauncherImage image{"libapp.so"};
  const bool bound=image.discover([&](const auto& elf,const auto& meta,const auto& compare){
   assistant_scale::Routes r;
   if(!assistant_scale::resolve(elf,meta,compare,r))return false;
   for(unsigned i=0;i<r.gesture_returns.size();++i)lt_feed_gestures[i]=image.base+r.gesture_returns[i];
   for(unsigned i=0;i<r.state_returns.size();++i)lt_feed_states[i]=image.base+r.state_returns[i];
   return home_api->hook(reinterpret_cast<void*>(image.base+r.setter),
                         reinterpret_cast<void*>(assistant_drag_scale),&lt_feed_setter)==0&&
          home_api->hook(reinterpret_cast<void*>(image.base+r.feed_scale),
                         reinterpret_cast<void*>(assistant_state_scale),&lt_feed_state)==0;
  });
  if(image.count)assistant_scale_binding.store(bound?1:-1);
 }
}

static void configure_assistant_scale(int percent){
 if(percent!=100)bind_assistant_scale();
 uint64_t bits=UINT64_MAX;
 if(percent<100&&assistant_scale_binding.load()==1){
  const double fraction=percent/100.0;
  memcpy(&bits,&fraction,sizeof(bits));
 }
 __atomic_store_n(&lt_feed_ratio,bits,__ATOMIC_RELEASE);
}
