#pragma once
#include "engine_resolver.h"
#include <array>

namespace assistant_scale {
struct Routes {
 uint64_t setter{}, feed_scale{};
 std::array<uint64_t,4> gesture_returns{};
 std::array<uint64_t,2> state_returns{};
};

template<class Compare>
bool resolve(const home_engine::Elf& elf,const home_engine::Elf& meta,Compare compare,Routes& out){
 out={};
 const std::array<std::string,4> gestures={"AssistantTransitionController.scrollNewParams",
  "AssistantTransitionController.scrollOldParams","AssistantTransitionController.scrollEndNewParams",
  "AssistantTransitionController.scrollEndOldParams"};
 const std::string setter="OverlayTransitionController.setLayerScale",feed="FeedOverlayState.getShortcutMenuLayerScale",
  state="LauncherState.getAssistantScale",workspace="WorkspaceStateTransitionController.setShortcutMenuLayerProperty";
 std::unordered_set<std::string> names(gestures.begin(),gestures.end());
 names.insert({setter,feed,state,workspace});
 std::unordered_map<std::string,home_engine::Definition> defs;
 meta.definitions(names,defs);
 if(defs.size()!=names.size())return false;
 std::unordered_set<uint64_t> distinct;
 for(const auto& entry:defs){
  const auto& d=entry.second;
  if(d.kind!=2||!d.size||d.size>8192||d.size%4||!distinct.insert(d.address).second||
     !elf.code(d.address,d.size))return false;
 }
 auto word=[&](uint64_t pc){uint32_t w;memcpy(&w,elf.code(pc,4),4);return w;};
 Routes found;
 auto s=defs.at(setter),f=defs.at(feed);
 // The setter spills its unboxed d0 argument. The feed state getter is a leaf
 // returning either its own pool constant or unit scale in d0.
 const uint32_t saved_arg[]={0xa9bf79fd,0xaa0f03fd,0xd10041ef,0xaa0103e0,0xf81f83a1,0xfc1f03a0};
 if(s.size<sizeof(saved_arg)||memcmp(elf.code(s.address,sizeof(saved_arg)),saved_arg,sizeof(saved_arg))||
    !compare(elf,s.address,sizeof(saved_arg))||f.size!=32||!compare(elf,f.address,f.size))return false;
 const uint32_t mask[]={0xffe00fff,~0u,~0u,0xffc003ff,0xffc003ff,~0u,~0u,~0u};
 const uint32_t value[]={0xb8400020,0x8b1c8000,0x37200080,0x91400371,0xfd400220,0x14000002,0x1e6e1000,0xd65f03c0};
 for(unsigned i=0;i<8;++i)if((word(f.address+4*i)&mask[i])!=value[i])return false;
 found.setter=s.address;found.feed_scale=f.address;
 for(size_t i=0;i<gestures.size();++i){
  const auto d=defs.at(gestures[i]);
  for(auto pc=d.address;pc<d.address+d.size;pc+=4){
   auto w=word(pc);
   if((w>>26)!=0x25||home_engine::destination(w,pc)!=s.address)continue;
   if(found.gesture_returns[i]||!compare(elf,pc,4))return false;
   found.gesture_returns[i]=pc+4;
  }
  if(!found.gesture_returns[i])return false;
 }
 // The short semantic forwarder identifies the Dart dispatch slot for scale.
 // Match that very slot in workspace state settlement (alpha uses another).
 auto a=defs.at(state),b=defs.at(workspace);
 if(a.size!=40||!compare(elf,a.address,a.size))return false;
 const uint64_t dispatch=a.address+8;
 if(word(dispatch)!=0xf85ff020||word(dispatch+4)!=0xd34c7c00||
    (word(dispatch+8)&0xffc003ff)!=0xd100001e||word(dispatch+12)!=0xf87e7abe||
    word(dispatch+16)!=0xd63f03c0)return false;
 found.state_returns[0]=dispatch+20;
 for(auto pc=b.address;pc+20<=b.address+b.size;pc+=4){
  if(memcmp(elf.code(pc,20),elf.code(dispatch,20),20))continue;
  if(found.state_returns[1]||!compare(elf,pc,20))return false;
  found.state_returns[1]=pc+20;
 }
 if(!found.state_returns[1])return false;
 out=found;return true;
}
}
