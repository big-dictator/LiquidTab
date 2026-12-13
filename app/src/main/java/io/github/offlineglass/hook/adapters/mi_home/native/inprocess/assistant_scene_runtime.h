#pragma once
#include "assistant_scene_resolver.h"
#include <android/trace.h>

// The Dart receiver/argument registers are identical for animTo and setTo.
// Tail calls preserve the managed stack, return address and GC metadata.
extern "C" {
__attribute__((visibility("hidden"),used)) void* lt_scene_original=nullptr;
__attribute__((visibility("hidden"),used)) void* lt_feed_nav_original=nullptr;
__attribute__((visibility("hidden"),used)) uint64_t lt_feed_focus_epoch=0,lt_feed_cover_until=0;
__attribute__((visibility("hidden"),used)) uintptr_t lt_scene_routes[33][2]{};
__attribute__((visibility("hidden"),used)) uint64_t lt_scene_deadline=0,lt_scene_hits=0;
__attribute__((visibility("hidden"),used)) void *lt_immediate_original=nullptr,*lt_wallpaper_original=nullptr;
__attribute__((visibility("hidden"),used)) uintptr_t lt_immediate_sites[34]{},lt_wallpaper_sites[4]{};
__attribute__((visibility("hidden"),used)) uint64_t lt_immediate_hits=0,lt_wallpaper_hits=0;
__attribute__((visibility("hidden"),used)) void *lt_scale_update_original=nullptr,*lt_widget_scene_original=nullptr;
__attribute__((visibility("hidden"),used)) uint64_t lt_widget_scene_hits=0;
__attribute__((visibility("hidden"),used)) uint64_t lt_scale_update_hits=0,lt_overlay_scale_hits=0;
}
// Publish neither new scale nor spring ticks during a widget-owned transition.
// These are void Dart setters. The card and app animate on separate surfaces.
#define LT_DESKTOP_DEADLINE \
 "adrp x16,lt_scene_deadline\n add x16,x16,:lo12:lt_scene_deadline\n" \
 "ldar x16,[x16]\n adrp x17,lt_feed_cover_until\n add x17,x17,:lo12:lt_feed_cover_until\n" \
 "ldar x17,[x17]\n cmp x17,x16\n csel x16,x17,x16,hi\n"
#define LT_HOLD_WIDGET_SCALE(counter) LT_DESKTOP_DEADLINE \
 "cbz x16,9f\n mrs x17,cntvct_el0\n cmp x17,x16\n b.hs 9f\n" \
 "adrp x17," #counter "\n ldr x16,[x17,:lo12:" #counter "]\n add x16,x16,#1\n" \
 "str x16,[x17,:lo12:" #counter "]\n mov x0,x22\n ret\n 9:\n"
__attribute__((naked)) static void assistant_scale_update(){
 asm volatile(LT_HOLD_WIDGET_SCALE(lt_scale_update_hits)
  "adrp x16,lt_scale_update_original\n ldr x16,[x16,:lo12:lt_scale_update_original]\n br x16\n");
}
__attribute__((naked)) static void assistant_widget_scene(){
 asm volatile(LT_HOLD_WIDGET_SCALE(lt_widget_scene_hits)
  "adrp x16,lt_widget_scene_original\n ldr x16,[x16,:lo12:lt_widget_scene_original]\n br x16\n");
}
static void assistant_feed_focus(AIBinder* window,bool covered){
 static std::mutex mutex;
 static AIBinder* focused=nullptr;
 static uintptr_t epoch=0;
 static auto* death=AIBinder_DeathRecipient_new([](void* cookie){
  uint64_t old=reinterpret_cast<uintptr_t>(cookie);
  __atomic_compare_exchange_n(&lt_feed_focus_epoch,&old,0,false,__ATOMIC_RELEASE,__ATOMIC_RELAXED);
 });
 std::lock_guard<std::mutex> lock(mutex);
 if(window!=focused){
  __atomic_store_n(&lt_feed_focus_epoch,0,__ATOMIC_RELEASE);
  if(focused){
   AIBinder_unlinkToDeath(focused,death,reinterpret_cast<void*>(epoch));
   AIBinder_decStrong(focused);
  }
  focused=window;
  if(window){
   ++epoch;
   __atomic_store_n(&lt_feed_focus_epoch,epoch,__ATOMIC_RELEASE);
   if(AIBinder_linkToDeath(window,death,reinterpret_cast<void*>(epoch))!=STATUS_OK){
    __atomic_store_n(&lt_feed_focus_epoch,0,__ATOMIC_RELEASE);
    AIBinder_decStrong(window);
    focused=nullptr;
   }
  }
 }else if(window)AIBinder_decStrong(window);
 if(covered){
  uint64_t now,frequency;
  asm volatile("mrs %0,cntvct_el0":"=r"(now));
  asm volatile("mrs %0,cntfrq_el0":"=r"(frequency));
  __atomic_store_n(&lt_feed_cover_until,now+frequency*3/2,__ATOMIC_RELEASE);
  if(ATrace_isEnabled())ATrace_setCounter("LiquidTab feed background covered",1);
 }
}

__attribute__((naked)) static void assistant_feed_navigation_start(){
 asm volatile(
  "adrp x16,lt_feed_focus_epoch\n add x16,x16,:lo12:lt_feed_focus_epoch\n ldar x16,[x16]\n"
  "cbz x16,1f\n mrs x17,cntvct_el0\n"
  "mrs x16,cntfrq_el0\n add x17,x17,x16,lsl #1\n"
  "adrp x16,lt_feed_cover_until\n add x16,x16,:lo12:lt_feed_cover_until\n stlr x17,[x16]\n"
  "1: adrp x16,lt_feed_nav_original\n ldr x16,[x16,:lo12:lt_feed_nav_original]\n br x16\n");
}
static std::mutex assistant_scene_mutex;
static int64_t assistant_scene_token=0;
static std::atomic<bool> assistant_scene_ready;
static std::atomic<unsigned> assistant_scene_bindings;

// The native launcher also submits wallpaper animations directly from its Rust worker.
// This public C export consumes one strong window reference; the bundle stays with the caller.
using WallpaperCommand = void (*)(AIBinder*,const char*,size_t,int32_t,int32_t,int32_t,void*,int32_t);
static WallpaperCommand original_wallpaper_command;
static std::atomic<uint64_t> assistant_wallpaper_commands;
static void assistant_wallpaper_command(AIBinder* window,const char* action,size_t size,
                                        int32_t x,int32_t y,int32_t z,void* extras,int32_t flags){
 static constexpr char zoom[]="miui.wallpaper.animation";
 const auto deadline=std::max(__atomic_load_n(&lt_scene_deadline,__ATOMIC_ACQUIRE),
                              __atomic_load_n(&lt_feed_cover_until,__ATOMIC_ACQUIRE));
 if(deadline && window && extras && flags==0 && size==sizeof(zoom)-1 && action && !memcmp(action,zoom,size)){
  uint64_t now;
  asm volatile("mrs %0,cntvct_el0":"=r"(now));
  if(now<deadline){
   AIBinder_decStrong(window);
   ++assistant_wallpaper_commands;
   if(ATrace_isEnabled())ATrace_setCounter("LiquidTab widget wallpaper commands held",assistant_wallpaper_commands.load());
   return;
  }
 }
 original_wallpaper_command(window,action,size,x,y,z,extras,flags);
}

// These void calls have no animation result to forward. Preserve Dart registers on
// every pass-through, including when an unrelated caller uses the same method.
#define ASSISTANT_SCOPED_SKIP(name) \
 __attribute__((naked)) static void name##_dispatch(){asm volatile( \
 LT_DESKTOP_DEADLINE "cbz x16,4f\n mrs x17,cntvct_el0\n cmp x17,x16\n b.hs 4f\n" \
 "adrp x16," #name "_sites\n add x16,x16,:lo12:" #name "_sites\n" \
 "1: ldr x17,[x16],#8\n cbz x17,4f\n cmp x17,x30\n b.ne 1b\n" \
 "adrp x17," #name "_hits\n ldr x16,[x17,:lo12:" #name "_hits]\n add x16,x16,#1\n str x16,[x17,:lo12:" #name "_hits]\n" \
 "mov x0,x22\n ret\n" \
 "4: adrp x16," #name "_original\n ldr x16,[x16,:lo12:" #name "_original]\n br x16\n");}
ASSISTANT_SCOPED_SKIP(lt_immediate)
ASSISTANT_SCOPED_SKIP(lt_wallpaper)
#undef ASSISTANT_SCOPED_SKIP

__attribute__((naked)) static void assistant_scene_dispatch(){
 asm volatile(
  LT_DESKTOP_DEADLINE "cbz x16,4f\n mrs x17,cntvct_el0\n cmp x17,x16\n b.hs 4f\n"
  "adrp x16,lt_scene_routes\n add x16,x16,:lo12:lt_scene_routes\n"
  "1: ldr x17,[x16],#16\n cbz x17,4f\n cmp x17,x30\n b.ne 1b\n"
  "adrp x17,lt_scene_hits\n ldr x0,[x17,:lo12:lt_scene_hits]\n add x0,x0,#1\n str x0,[x17,:lo12:lt_scene_hits]\n"
  "ldur x17,[x16,#-8]\n cbz x17,3f\n br x17\n"
  "3: mov x0,x22\n ret\n"
  "4: adrp x16,lt_scene_original\n ldr x16,[x16,:lo12:lt_scene_original]\n br x16\n");
}

static bool bind_assistant_scene(){
 if(!home_api)return false;
 if(!original_wallpaper_command){
  std::string why;
  const auto send=home_public::lookup("libhyper_os_ui_public.so","WindowManager_send_wallpaper_command",why,true);
  if(send)home_api->hook(reinterpret_cast<void*>(send),reinterpret_cast<void*>(assistant_wallpaper_command),
                         reinterpret_cast<void**>(&original_wallpaper_command));
 }
 LauncherImage image{"libapp.so"};
 bool inspected=false;
 bool bound=image.discover([&](const auto& elf,const auto& meta,const auto& compare){
  inspected=true;
  const auto widget=assistant_scene::widget_scene(elf,meta,compare);
  const auto update=assistant_scene::scale_update(elf,meta,compare);
  if(update&&!lt_scale_update_original)
   home_api->hook(reinterpret_cast<void*>(image.base+update),reinterpret_cast<void*>(assistant_scale_update),
                  &lt_scale_update_original);
  assistant_scene::Routes found;
  assistant_scene::WallpaperRoutes wallpaper;
  const bool scenes=assistant_scene::resolve(elf,meta,compare,found);
  const bool has_wallpaper=assistant_scene::resolve_wallpaper(elf,meta,compare,wallpaper);
  unsigned bindings=original_wallpaper_command?8:0;
  const auto navigation=assistant_scene::navigation_start(elf,meta,compare);
  if(navigation && home_api->hook(reinterpret_cast<void*>(image.base+navigation),
                   reinterpret_cast<void*>(assistant_feed_navigation_start),&lt_feed_nav_original)==0)bindings|=32;
  if(has_wallpaper){
   for(size_t i=0;i<wallpaper.callers.size();++i)lt_wallpaper_sites[i]=image.base+wallpaper.callers[i];
   if(home_api->hook(reinterpret_cast<void*>(image.base+wallpaper.send),
                     reinterpret_cast<void*>(lt_wallpaper_dispatch),&lt_wallpaper_original)==0)bindings|=4;
  }
  if(!scenes){assistant_scene_bindings.store(bindings);return bindings!=0;}
  if(widget.listener&&!lt_widget_scene_original &&
     home_api->hook(reinterpret_cast<void*>(image.base+widget.listener),reinterpret_cast<void*>(assistant_widget_scene),&lt_widget_scene_original)==0)bindings|=16;
  if(widget.resume_settle)found.app_immediate.push_back(widget.resume_settle);
  if(!found.app_immediate.empty()){
   for(size_t i=0;i<found.app_immediate.size();++i)lt_immediate_sites[i]=image.base+found.app_immediate[i];
   if(home_api->hook(reinterpret_cast<void*>(image.base+found.settle),
                     reinterpret_cast<void*>(lt_immediate_dispatch),&lt_immediate_original)==0)bindings|=2;
  }
  size_t i=0;
  for(auto pc:found.home){lt_scene_routes[i][0]=image.base+pc;lt_scene_routes[i++][1]=image.base+found.settle;}
  for(auto pc:found.drag)lt_scene_routes[i++][0]=image.base+pc;
  for(auto pc:found.app)lt_scene_routes[i++][0]=image.base+pc;
  if(home_api->hook(reinterpret_cast<void*>(image.base+found.animate),
                    reinterpret_cast<void*>(assistant_scene_dispatch),&lt_scene_original)==0)bindings|=1;
  assistant_scene_bindings.store(bindings);
  return bindings!=0;
 });
 assistant_scene_ready.store(bound||original_wallpaper_command);
 if(!inspected)return false; // A mapped image can still lack readable metadata during startup.
 __android_log_print(ANDROID_LOG_INFO,"LiquidTabHomeRuntime","Assistant return desktop scene bound=%d",bound);
 return true;
}

static void assistant_scene_window(int64_t token,bool begin){
 std::lock_guard<std::mutex> guard(assistant_scene_mutex);
 if(begin){
  if(token<=assistant_scene_token)return;
  uint64_t ticks,frequency;
  asm volatile("mrs %0,cntvct_el0":"=r"(ticks));
  asm volatile("mrs %0,cntfrq_el0":"=r"(frequency));
  assistant_scene_token=token;
  // Bound a lost completion even if the Assistant process dies.
  __atomic_store_n(&lt_scene_deadline,ticks+frequency*24/10,__ATOMIC_RELEASE);
 }else if(token==assistant_scene_token){
  __atomic_store_n(&lt_scene_deadline,0,__ATOMIC_RELEASE);
  if(ATrace_isEnabled()){
   ATrace_setCounter("LiquidTab widget shortcut signals held",__atomic_load_n(&lt_widget_scene_hits,__ATOMIC_RELAXED));
   ATrace_setCounter("LiquidTab widget desktop scale ticks held",__atomic_load_n(&lt_scale_update_hits,__ATOMIC_RELAXED));
   ATrace_setCounter("LiquidTab widget desktop scale writes held",__atomic_load_n(&lt_overlay_scale_hits,__ATOMIC_RELAXED));
  }
  __android_log_print(ANDROID_LOG_DEBUG,"LiquidTabHomeRuntime","Assistant return desktop dispatches total=%llu",
                      (unsigned long long)__atomic_load_n(&lt_scene_hits,__ATOMIC_RELAXED));
 }
}
