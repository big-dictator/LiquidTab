#pragma once
#include "launcher_semantics_sites.h"
#include "menu_scene_sites.h"
#include <string_view>

namespace home_menu_scene {
template<class Compare>
bool resolve(const home_engine::Elf& elf,const home_engine::Elf& metadata,Compare&& compare,HomeMenuSceneSites& out){
 using home_engine::Definition;
 using home_dock_app::word;
 using Site=HomeMenuSceneSites;
 out={};Site next{};
 enum Owner {Params,Radius,Dim,SetTo,Signal,Toggle,Capability,Animate,Build,Color,BaseColor,Mode,Value,Greater,
             Visibility,Container,Padding,Direction,Colored,Constrained,Ignore,Scroll,Alpha,Scale,Count};
 const char* names[Count]={
  "BlurLayerParams.getShortcutShowParams","LauncherBlurGetxController.blurRadius=",
  "LauncherBlurGetxController.dimming=","LauncherBlurGetxController.setTo","BlurViewsSceneAnimator._handleBlurSignal",
  "BlurViewsSceneAnimator._toggleBlur","BlurViewsSceneAnimator._handleBlurCapabilityChanged",
  "LauncherBlurGetxController.animTo","_LauncherBlurWidgetState.build","_LauncherBlurWidgetState._multiplyAlphaWithColor",
  "LauncherBlurGetxController.baseColor","LauncherBlurGetxController._blurMode=","RxObjectMixin.value","RxNumExt|>",
  "Visibility.build","Container.build","Container._paddingIncludingDecoration","Directionality.maybeOf",
  "ColoredBox.createRenderObject","ConstrainedBox.createRenderObject","IgnorePointer.createRenderObject","ScrollableState.build",
  "ShortcutMenuLayerGetxController._onAlphaUpdate","ShortcutMenuLayerGetxController._onScaleUpdate"};
 Definition owners[Count]{};unsigned hits[Count]{};
 std::unordered_map<std::string_view,unsigned> index;
 for(unsigned i=0;i<Count;i++)index.emplace(names[i],i);
 metadata.visit_definitions([&](const char* name,Definition def){
  const auto match=index.find(name);if(match==index.end()||def.kind!=2)return;
  if((match->second==Signal||match->second==Capability)&&def.size<=128)return;
  if((match->second==Alpha||match->second==Scale)&&def.size<=40)return;
  owners[match->second]=def;++hits[match->second];
 });
 for(unsigned i=0;i<Count;i++)if(hits[i]!=1||owners[i].size>16384||owners[i].size%4||!elf.code(owners[i].address,owners[i].size))return false;
 const auto address=[&](Owner role){return owners[role].address;};
 const auto read=[&](uintptr_t pc){const auto* p=elf.code(pc,4);return p?word(p):0u;};
 const auto verified=[&](uintptr_t pc,size_t size){return pc&&compare(elf,pc,size);};
 struct Call {uintptr_t pc,target;};
 const auto calls=[&](uintptr_t start,size_t size){
  std::vector<Call> result;
  if(!elf.code(start,size))return result;
  for(auto pc=start;pc+4<=start+size;pc+=4){const auto ins=read(pc);
   if(ins>>26==0x25)result.push_back({pc,uintptr_t(home_engine::destination(ins,pc))});
  }
  return result;
 };
 const auto flow=[&](Owner role){return calls(address(role),owners[role].size);};
 auto target_calls=[&](const auto& sites,Owner role){
  std::vector<uintptr_t> result;
  for(const auto& item:sites)if(item.target==address(role))result.push_back(item.pc);
  return result;
 };
 const auto find=[&](uintptr_t start,uintptr_t end,auto&& pred){
  uintptr_t result=0;
  for(auto pc=start;pc<end;pc+=4)if(pred(pc)){if(result)return uintptr_t(0);result=pc;}
  return result;
 };
 auto decode_pool=[](uint32_t add,uint32_t load){return ((add>>10)&4095)*4096+((load>>10)&4095)*8;};
 auto pool_pair=[&](uintptr_t pc,uint32_t add,uint32_t load){
  const auto first=read(pc),second=read(pc+4);
  return (first&0xffc003ff)==add&&(second&0xffc003ff)==load?decode_pool(first,second):0u;
 };
 auto alloc=[&](uintptr_t pc){
  const auto low=read(pc),high=read(pc+4);
  if((low&0xffe0001f)!=0xd2800002||(high&0xffe0001f)!=0xf2a00002||read(pc+8)>>26!=5||!verified(pc,12))return 0u;
  return (low>>5&65535)|((high>>5&65535)<<16);
 };
 const auto params_end=address(Params)+owners[Params].size;
 const auto radius=find(address(Params),params_end,[&](auto pc){return read(pc)==0xfc007000;});
 const auto dim=find(address(Params),params_end,[&](auto pc){return read(pc)==0xfc00f000;});
 if(!radius||dim!=radius+8||read(radius+20)!=0xfc017000||!verified(radius,24))return false;
 const auto params_calls=flow(Params);
 if(params_calls.empty()||params_calls.front().pc>=radius||!verified(params_calls.front().pc,4))return false;
 const auto setters=flow(SetTo);
 for(const auto role:{Radius,Dim}){
  const auto consumption=target_calls(setters,role);
  if(consumption.size()!=1||read(consumption[0]-8)!=(role==Radius?0xfc407020u:0xfc40f020u)||
     read(consumption[0]-4)!=0xf85f83a1||!verified(consumption[0]-8,12)||read(address(role)+12)!=0xfc1f03a0)return false;
 }
 next.sites[Site::Radius]=radius;next.sites[Site::Dim]=dim;
 next.sites[Site::RadiusObserve]=address(Radius)+12;next.sites[Site::DimObserve]=address(Dim)+12;
 const auto toggles=flow(Toggle);
 if(target_calls(toggles,Animate).empty()||target_calls(toggles,SetTo).empty()||!verified(address(Toggle),owners[Toggle].size))return false;
 const auto signals=target_calls(flow(Signal),Params);
 if(signals.size()!=2)return false;
 for(unsigned i=0;i<2;i++){
  const auto routes=target_calls(calls(signals[i],0x50),Toggle);
  if(routes.size()!=1||read(routes[0]-12)!=0x910082c5||!verified(signals[i],4)||!verified(routes[0]-20,24))return false;
  const auto mode=pool_pair(routes[0]-20,0x91400362,0xf9400042);
  if(!mode||(i&&next.mode_pool!=mode))return false;
  next.mode_pool=mode;next.sites[Site::AnimateFirst+i]=routes[0]-12;
 }
 const auto capabilities=flow(Capability);
 for(auto pc:target_calls(capabilities,Params))for(auto route:target_calls(capabilities,Toggle))if(pc<route&&route<=pc+32){
  if(next.sites[Site::Capability]||read(route-8)!=0x9100c2c5||
     pool_pair(route-16,0x91400362,0xf9400042)!=next.mode_pool||!verified(pc,route-pc+4))return false;
  next.sites[Site::Capability]=route-8;
 }
 const auto build_end=address(Build)+owners[Build].size,color=address(Color);
 if(build_end>=color||color-build_end>0x4000)return false;
 const auto base_calls=target_calls(calls(build_end,color-build_end),BaseColor);
 const uint32_t gate_shape[]={0x6e211c21,0x1e612000,0x910082d0,0x9100c2d1,0x9a91c202};
 if(base_calls.size()!=1||read(base_calls[0]-44)!=0xb8413041||!verified(base_calls[0]-44,48))return false;
 const auto gate=find(base_calls[0],color-24,[&](auto pc){
  const auto* tail=elf.code(pc+8,sizeof(gate_shape));
  return read(pc)==0xfc407000&&tail&&!memcmp(tail,gate_shape,sizeof(gate_shape));
 });
 if(!verified(gate,32)||read(gate+28)!=0xf85e03a3)return false;
 const auto color_calls=target_calls(calls(gate+24,0x300),Color);
 const auto rx_calls=target_calls(calls(base_calls[0],gate+24-base_calls[0]),Value);
 if(color_calls.size()!=2||rx_calls.size()!=3||read(color_calls[0]-4)!=0xfc1903a2||read(rx_calls[2]-4)!=0xf81f83a0)return false;
 next.sites[Site::ColorFirst]=color_calls[0]+4;next.sites[Site::ColorSecond]=color_calls[1]+4;
 const auto mode_word=read(address(Mode)+12);
 if((mode_word&0xffe00fff)!=0xb8400022||read(address(BaseColor))!=mode_word||
    !verified(address(Mode)+12,4)||!verified(address(BaseColor),4))return false;
 next.mode_field=mode_word>>12&511;
 for(const auto& call:flow(Color)){
  const auto tag=alloc(call.target);if(!tag)continue;
  if(next.color_tag||!verified(call.pc,4))return false;
  next.color_tag=tag;
 }
 const auto visibility=target_calls(calls(gate+24,color-gate-24),Greater);
 if(visibility.size()!=2||read(address(Visibility)+16)!=0xb8413020||!verified(address(Visibility)+16,4))return false;
 const auto descriptor=read(visibility.front()-4);
 if((descriptor&0xffc003ff)!=0xf9400364)return false;
 for(auto pc:visibility)if(read(pc-4)!=descriptor||!verified(pc-4,8))return false;
 unsigned wrap_count=0;
 for(auto pc=gate+24;pc+12<=color;pc+=4){
  if(read(pc)!=0xaa1d03ef||read(pc+4)!=0xa8c179fd||read(pc+8)!=0xd65f03c0||
     (read(pc-4)!=0xb802b001&&(read(pc-8)!=0xb802b028||read(pc-4)!=0xaa0103e0)))continue;
  const auto preceding=calls(gate+24,pc-gate-24);
  if(wrap_count>=2||preceding.empty()||!verified(preceding.back().pc,4)||!verified(pc-8,20))return false;
  const auto cid=alloc(preceding.back().target)>>12;
  if(!cid||(wrap_count&&cid!=next.visibility_cid))return false;
  next.visibility_cid=cid;next.sites[Site::WrapFirst+wrap_count++]=pc;
 }
 const auto color_space=find(color,color+owners[Color].size-8,[&](auto pc){
  return pool_pair(pc,0x91400361,0xf9400021)&&read(pc+8)==0xb8027001;
 });
 if(!verified(color_space,12))return false;
 next.color_space_pool=pool_pair(color_space,0x91400361,0xf9400021);
 const auto container_calls=flow(Container);
 const auto padding=target_calls(container_calls,Padding),direction=target_calls(container_calls,Direction);
 if(padding.size()!=1||direction.size()!=1||padding[0]>=direction[0]||!verified(padding[0],4)||!verified(direction[0],4))return false;
 for(const auto& call:container_calls){
  const auto pc=call.pc,tag=uintptr_t(alloc(call.target));if(!tag)continue;
  if(pc>padding[0]&&pc<direction[0]&&read(pc-20)==0xb8417002&&read(pc+4)==0xaa0003e1&&
     read(pc+12)==0xb800f020&&read(pc+16)==0xf85e03a0&&read(pc+20)==0xb800b020){
   if(next.colored_tag||!verified(pc-20,44))return false;
   next.colored_tag=tag;
  }
  const auto pool=pool_pair(pc+8,0x91400360,0xf9400000);
  if(pc<padding[0]&&read(pc+4)==0xaa0003e1&&pool&&read(pc+20)==0xb800f020){
   if(next.expand_tag||!verified(pc,24))return false;
   next.expand_tag=tag;next.expand_pool=pool;
  }
 }
 for(auto role:{Colored,Constrained,Ignore})if(read(address(role)+12)!=0xb840f020||!verified(address(role)+12,4))return false;
 for(const auto& call:flow(Scroll)){
  const auto pc=call.pc;
  if(read(pc+4)!=0xaa0003e1||read(pc+16)!=0xb800f020||read(pc+24)!=0xb800b020||read(pc+32)!=0xb8007020)continue;
  const auto tag=alloc(call.target);if(!tag)continue;
  if(next.ignore_tag||!verified(pc,36))return false;
  next.ignore_tag=tag;
 }
 const uint32_t scale_shape[]={0xa9bf79fd,0xaa0f03fd,0xd10041ef,0xaa0103e3,0xaa0203e0,0xf81f83a1};
 next.sites[Site::ScaleObserve]=home_launcher_sites::unique_window(elf,owners[Scale],scale_shape,compare);
 next.sites[Site::AlphaObserve]=find(address(Alpha),address(Alpha)+owners[Alpha].size-20,[&](auto pc){
  return read(pc)==0xfc1e83a0&&read(pc+4)==0x6e211c21&&read(pc+8)==0x1e602020&&
    (read(pc+12)&0xff00001f)==0x5400000b&&read(pc+16)==0xf85f83a1&&
    (read(pc+20)&0xffe00fff)==0xb8400020&&read(pc+24)==0x8b1c8000;
 });
 const auto allocation_size=[](uint64_t tag){return ((tag>>8)&15)*16;};
 if(wrap_count!=2||allocation_size(next.color_tag)!=48||allocation_size(next.colored_tag)!=32||
    allocation_size(next.expand_tag)!=32||allocation_size(next.ignore_tag)!=32||
    !verified(next.sites[Site::AlphaObserve],28))return false;
 for(auto pc:next.sites)if(!verified(pc,4))return false;
 out=next;return true;
}
}
