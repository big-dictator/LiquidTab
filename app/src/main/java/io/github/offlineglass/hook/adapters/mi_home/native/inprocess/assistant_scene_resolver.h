#pragma once
#include "engine_resolver.h"

namespace assistant_scene {
// Start only at the accepted vertical navigation gesture, after the sequencer's
// cancellation and eligibility checks. Horizontal feed paging uses another path.
template<class Compare>
uint64_t navigation_start(const home_engine::Elf& elf,const home_engine::Elf& meta,Compare compare){
 const std::string down="GestureEventSequencer.handleDownEvent", check="GestureEventSequencer.canStartGesture",
                   start="GestureModeStateManager.onGestureStart";
 std::unordered_map<std::string,home_engine::Definition> defs;
 meta.definitions({down,check,start},defs);
 if(defs.size()!=3)return 0;
 const auto from=defs.at(down),to=defs.at(start);
 if(from.kind!=2||to.kind!=2||from.size<16||from.size>8192||from.size%4||to.size<16)return 0;
 const auto* code=elf.code(from.address,from.size);
 const auto* entry=elf.code(to.address,16);
 const uint32_t frame[]={0xa9bf79fd,0xaa0f03fd};
 if(!code||!entry||memcmp(entry,frame,8)||!compare(elf,to.address,16))return 0;
 uint64_t checked=0,began=0;
 for(unsigned i=0;i<from.size;i+=4){
  uint32_t w;memcpy(&w,code+i,4);
  if(w>>26!=0x25)continue;
  const auto pc=from.address+i; const auto dest=home_engine::destination(w,pc);
  if(dest==defs.at(check).address){if(checked||!compare(elf,pc,4))return 0;checked=pc;}
  if(dest==to.address){if(began||!compare(elf,pc,4))return 0;began=pc;}
 }
 return checked&&began>checked?to.address:0;
}

struct Routes {
 uint64_t animate=0,settle=0;
 std::vector<uint64_t> home,drag,app,app_immediate;
};

// The shortcut scene stream has separate overview, app and home arms, including
// asynchronous continuations. Identify the void stream listener through its tear-off
// and its own callees, independently of the previously active launcher state.
struct WidgetScene { uint64_t listener{}, resume_settle{}; };
template<class Compare>
WidgetScene widget_scene(const home_engine::Elf& elf,const home_engine::Elf& meta,Compare compare){
 const std::string listener="ShortcutSceneAnimator._handleShortcutSignal";
 const std::string controller="ShortcutMenuLayerGetxController.";
 const std::string home="ShortcutLayerParams.getHomeStateParams",recent="ShortcutLayerParams.getRecentStateParams",
                   app="ShortcutLayerParams.getAppStateParams",resume=controller+"checkAndRecoverOnResume",
                   settle=controller+"setTo",helper="ShortcutSceneAnimator.launcherContainerElement";
 std::unordered_map<std::string,home_engine::Definition> defs;
 meta.definitions({home,recent,app,resume,settle,helper},defs);
 if(defs.size()!=6)return {};
 std::vector<home_engine::Definition> adapters,bodies;
 meta.visit_definitions([&](const char* label,home_engine::Definition d){
  if(d.kind!=2||label!=listener||d.size<16||d.size>32768||d.size%4||!elf.code(d.address,d.size))return;
  (d.size<=64?adapters:bodies).push_back(d);
 });
 if(adapters.size()!=1||bodies.size()!=1)return {};
 const auto body=bodies[0];
 auto calls=[&](home_engine::Definition d,uint64_t target){
  std::vector<uint64_t> pcs;
  if(d.size>32768||!elf.code(d.address,d.size))return pcs;
  for(auto pc=d.address;pc+4<=d.address+d.size;pc+=4){
   uint32_t op;memcpy(&op,elf.code(pc,4),4);
   if(op>>26==0x25&&home_engine::destination(op,pc)==target)pcs.push_back(pc);
  }
  return pcs;
 };
 if(calls(adapters[0],body.address).size()!=1||!compare(elf,adapters[0].address,adapters[0].size)||
    !compare(elf,body.address,body.size))return {};
 const uint32_t frame[]={0xa9bf79fd,0xaa0f03fd};
 if(memcmp(elf.code(body.address,8),frame,8))return {};
 const uint32_t null_return[]={0xaa1603e0,0xaa1d03ef,0xa8c179fd,0xd65f03c0};
 unsigned returns=0;
 for(auto pc=body.address;pc<body.address+body.size;pc+=4){
  uint32_t op;memcpy(&op,elf.code(pc,4),4);
  if(op!=null_return[3])continue;
  if(pc<body.address+12||memcmp(elf.code(pc-12,16),null_return,16))return {};
  ++returns;
 }
 if(!returns)return {};
 for(const auto& role:{home,recent,app,helper,settle})if(calls(body,defs.at(role).address).empty())return {};
 const auto recover=defs.at(resume);
 const auto params=calls(recover,defs.at(home).address),writes=calls(recover,defs.at(settle).address);
 if(params.size()!=1||writes.size()!=1||writes[0]<=params[0]||!compare(elf,recover.address,recover.size))return {};
 return {body.address,writes[0]+4};
}

struct WallpaperRoutes {
 uint64_t send=0;
 std::vector<uint64_t> callers;
};

// Match the body, not the identically named Dart tear-off. Both axis updates
// write the reactive scale, then the controller publishes alpha and scale to the overlay.
template<class Compare>
uint64_t scale_update(const home_engine::Elf& elf,const home_engine::Elf& meta,Compare compare){
 const std::string owner="ShortcutMenuLayerGetxController.";
 std::unordered_map<std::string,home_engine::Definition> dependencies;
 meta.definitions({"RxObjectMixin.value",owner+"_syncOverlayAlphaAndScale"},dependencies);
 if(dependencies.size()!=2)return 0;
 std::unordered_set<uint64_t> setters;
 meta.visit_definitions([&](const char* label,home_engine::Definition d){
  if(d.kind==2&&!strcmp(label,"RxObjectMixin.value="))setters.insert(d.address);
 });
 uint64_t result=0;unsigned matches=0;
 meta.visit_definitions([&](const char* label,home_engine::Definition d){
  if(label!=owner+"_onScaleUpdate"||d.kind!=2||d.size<32||d.size>512||d.size%4)return;
  auto bytes=elf.code(d.address,d.size);if(!bytes)return;
  unsigned writes=0,reads=0,outputs=0;bool returns_null=false;uint64_t setter=0;
  for(unsigned i=0;i<d.size;i+=4){
   uint32_t op;memcpy(&op,bytes+i,4);
   if(op>>26!=0x25)continue;
   auto dest=home_engine::destination(op,d.address+i);
   if(setters.count(dest)){if(setter&&setter!=dest)return;setter=dest;++writes;}
   if(dest==dependencies.at("RxObjectMixin.value").address)++reads;
   if(dest==dependencies.at(owner+"_syncOverlayAlphaAndScale").address){
    ++outputs;
    uint32_t next=0;if(i+8<=d.size)memcpy(&next,bytes+i+4,4);
    returns_null=writes==2&&reads==1&&next==0xaa1603e0;
   }
  }
  if(writes==2&&reads==1&&outputs==1&&returns_null&&compare(elf,d.address,d.size)){
   result=d.address;++matches;
  }
 });
 return matches==1?result:0;
}

template<class Compare>
bool resolve_wallpaper(const home_engine::Elf& elf,const home_engine::Elf& meta,Compare compare,WallpaperRoutes& out){
 out={};
 const std::string owner="WallpaperSceneAnimator.";
 const std::string send=owner+"_sendCommand";
 std::unordered_set<std::string> names{send};
 for(const std::string role:{"Home","App","HomeHide"}){
  names.insert(owner+"_handleTo"+role);
  names.insert(owner+"_get"+role+"WallpaperAnimationCommand");
 }
 std::unordered_map<std::string,home_engine::Definition> defs;
 meta.definitions(names,defs);
 if(!defs.count(send))return false;
 auto word=[&](uint64_t pc){uint32_t w=0;if(auto b=elf.code(pc,4))memcpy(&w,b,4);return w;};
 auto calls=[&](uint64_t pc,uint64_t dest){auto w=word(pc);return w>>26==0x25&&home_engine::destination(w,pc)==dest;};
 WallpaperRoutes found;
 const auto entry=defs.at(send);
 if(entry.kind!=2||word(entry.address)!=0xa9bf79fd||word(entry.address+4)!=0xaa0f03fd||
    !compare(elf,entry.address,16))return false;
 found.send=entry.address;
 auto command_site=[&](const std::string& role)->uint64_t{
  auto h=defs.find(owner+"_handleTo"+role),c=defs.find(owner+"_get"+role+"WallpaperAnimationCommand");
  if(h==defs.end()||c==defs.end())return 0;
  const auto handler=h->second,command=c->second;
  if(handler.kind!=2||command.kind!=2||handler.size>2048||!elf.code(handler.address,handler.size))return 0;
  uint64_t site=0;
  for(auto pc=handler.address+12;pc+8<=handler.address+handler.size;pc+=4){
   if(!calls(pc,found.send))continue;
   // Require the returned command in x2 and a discarded send result.
   if(site||!calls(pc-12,command.address)||word(pc-4)!=0xaa0003e2||
      word(pc+4)!=0xaa1603e0||!compare(elf,pc-12,20))return 0;
   site=pc+4;
  }
  return site;
 };
 for(const std::string role:{"Home","App"}){
  auto site=command_site(role);
  if(!site)return false;
  found.callers.push_back(site);
 }
 if(auto hide=command_site("HomeHide"))found.callers.push_back(hide);
 out=std::move(found);return true;
}

// Only accept scene dispatches which pass the returned Home parameters in x2.
// setTo is the launcher's own immediate route. It cancels the current spring.
template<class Compare>
bool resolve(const home_engine::Elf& elf,const home_engine::Elf& meta,Compare compare,Routes& out){
 out={};
 const std::string prefix="ShortcutLayerParams.";
 const std::string home=prefix+"getHomeStateParams",drag=prefix+"getHomeDragStateParams",
                   hold=prefix+"getHomeHoldStateParams",app=prefix+"getAppStateParams";
 const std::string controller="ShortcutMenuLayerGetxController.";
 const std::string animate=controller+"animTo",settle=controller+"setTo",cancel="LayerAnimHelper.cancel";
 const std::string owner="ShortcutSceneAnimator._handleShortcutSignal";
 std::unordered_map<std::string,home_engine::Definition> defs;
 meta.definitions({home,drag,hold,app,animate,settle,cancel},defs);
 const auto appDef=defs.find(app);
 if(defs.size()!=(appDef==defs.end()?6u:7u))return false;
 home_engine::Definition scene{};unsigned owners=0;
 std::unordered_set<uint64_t> producers;
 meta.visit_definitions([&](const char* name,home_engine::Definition d){
  if(d.kind!=2)return;
  if(owner==name&&d.size>128){scene=d;++owners;}
  if(!strncmp(name,prefix.data(),prefix.size()))producers.insert(d.address);
 });
 if(owners!=1||scene.size>32768)return false;
 auto instruction=[&](uint64_t pc){uint32_t w=0;if(auto b=elf.code(pc,4))memcpy(&w,b,4);return w;};
 auto call=[&](uint64_t pc)->uint64_t{auto w=instruction(pc);return (w>>26)==0x25?home_engine::destination(w,pc):0;};
 auto calls=[&](const auto& d,uint64_t target){
  unsigned count=0;if(d.size>32768)return count;
  for(auto pc=d.address;pc+4<=d.address+d.size;pc+=4)count+=call(pc)==target;
  return count;
 };
 const uint32_t frame[]={0xa9bf79fd,0xaa0f03fd};
 for(const auto& key:{animate,settle}){
  const auto& d=defs.at(key);const auto b=elf.code(d.address,20);
  if(d.kind!=2||!b||memcmp(b,frame,sizeof(frame))||instruction(d.address+12)!=0xf81f83a1||
     instruction(d.address+16)!=0xf81f03a2||!compare(elf,d.address,20))return false;
 }
 Routes found;
 found.animate=defs.at(animate).address;found.settle=defs.at(settle).address;
 if(calls(defs.at(animate),found.settle)!=1||calls(defs.at(settle),defs.at(cancel).address)!=1)return false;
 bool immediate=false;
 auto collect=[&](const home_engine::Definition& body,Routes& output,bool container){
  for(auto pc=body.address;pc+8<=body.address+body.size;pc+=4){
   auto source=call(pc);
   bool stable=source==defs.at(home).address;
   bool to_app=appDef!=defs.end()&&source==appDef->second.address;
   if(!stable&&!to_app&&source!=defs.at(drag).address&&source!=defs.at(hold).address)continue;
   auto spill=instruction(pc+4);
   if((spill&0xffe00fff)!=0xf80003a0)continue;
   auto load=(spill&0x1ff000)|0xf84003a2u;
   // Follow the branches from this particular producer, stopping at an
   // overwritten spill, another producer, or the end of this dispatch arm.
   std::vector<uint64_t> pending{pc+8};
   std::unordered_set<uint64_t> visited;
   while(!pending.empty()){
    auto q=pending.back();pending.pop_back();
    if(q<=pc||q>=body.address+body.size||q>pc+384||!visited.insert(q).second)continue;
    const uint32_t w=instruction(q);
    const auto dest=call(q);
    if(producers.count(dest)||(w&0xffffffe0)==(spill&0xffffffe0))continue;
    if(instruction(q-4)==load&&dest==found.settle&&stable)immediate=true;
    if(instruction(q-4)==load&&dest==found.settle&&to_app){
     if(!compare(elf,pc,8)||!compare(elf,q-4,8))return false;
     output.app_immediate.push_back(q+4);
    }
    if(instruction(q-4)==load&&dest==found.animate){
     if(container){
      // This helper discards the Future. A caller consuming it must run natively.
      uint64_t after=q+4;
      if((instruction(after)>>26)==5)after=home_engine::destination(instruction(after),after);
      if(after<body.address||after+4>body.address+body.size||instruction(after)!=0xaa1603e0||
         !compare(elf,q+4,4)||!compare(elf,after,4))return false;
     }
     if(!compare(elf,pc,8)||!compare(elf,q-4,8))return false;
     (stable?output.home:to_app?output.app:output.drag).push_back(q+4);
    }
    if(dest==found.settle||dest==found.animate||w==0xd65f03c0)continue;
    if((w>>26)==5){pending.push_back(home_engine::destination(w,q));continue;}
    auto branch=[&](unsigned bits){
     int32_t offset=int32_t(((w>>5)&((1u<<bits)-1))<<(32-bits))>>(32-bits);
     pending.push_back(q+int64_t(offset)*4);
    };
    if((w&0xff000010)==0x54000000||(w&0x7e000000)==0x34000000)branch(19);
    if((w&0x7e000000)==0x36000000)branch(14);
    pending.push_back(q+4);
   }
  }
  return true;
 };
 if(!collect(scene,found,false))return false;
 // The signal handler delegates some application transitions to the container.
 // Resolve the helper only when called by this scene and when its animation
 // arguments come from the native app-state producer.
 const std::string helperName="ShortcutSceneAnimator.launcherContainerElement";
 std::unordered_map<std::string,home_engine::Definition> extra;
 meta.definitions({helperName},extra);
 if(extra.size()==1&&appDef!=defs.end()){
  const auto body=extra.at(helperName);
  if(body.kind==2&&body.size>=16&&body.size<=2048&&elf.code(body.address,body.size)&&
     calls(scene,body.address)&&calls(body,appDef->second.address)==1){
   Routes additional;
   if(collect(body,additional,true)&&!additional.app.empty()&&additional.app.size()==calls(body,found.animate)){
    found.app.insert(found.app.end(),additional.app.begin(),additional.app.end());
   }
  }
 }
 if(!immediate||found.home.empty()||found.drag.empty()||found.app_immediate.size()>32||
    found.home.size()+found.drag.size()+found.app.size()>32)return false;
 // Never choose between settling Home and suppressing a spring at an ambiguous caller.
 std::unordered_set<uint64_t> stable_sites(found.home.begin(),found.home.end());
 for(auto pc:found.app)if(stable_sites.count(pc))return false;
 for(auto pc:found.drag)if(stable_sites.count(pc))return false;
 out=std::move(found);return true;
}
}

