#pragma once
#include "dock_refresh_sites.h"
#include "launcher_semantics_sites.h"
#include <string_view>

namespace home_dock_refresh {
// A stale/modified position callback is not permission to invoke it. Keep a
// smaller delivery contract: a verified build scope plus the State created by
// HotseatWidget. Only the matching mounted Element may receive markNeedsBuild.
template<class Compare>
bool resolve_direct(const home_engine::Elf& elf,const home_engine::Elf& metadata,Compare&& compare,HomeDockRefreshSites& out){
 using home_dock_app::word;
 out={};
 constexpr auto build="BuildOwner.buildScope",hotseat="HotseatWidget.createState";
 std::unordered_map<std::string,home_engine::Definition> defs;
 metadata.definitions({build,hotseat},defs);
 if(defs.size()!=2)return false;
 const auto& scope=defs.at(build);const auto& create=defs.at(hotseat);
 if(scope.kind!=2||scope.size<40||scope.size>16384||scope.size%4||
    create.kind!=2||create.size!=56)return false;
 const auto* frame=elf.code(scope.address,scope.size);
 const auto* code=elf.code(create.address,create.size);
 if(!frame||!code||word(frame)!=0xa9bf79fd||word(frame+4)!=0xaa0f03fd||
    word(frame+8)!=0xd102a1ef||!compare(elf,scope.address,12)||
    !compare(elf,create.address,create.size))return false;
 const uint32_t pick[]={0xaa1603e3,0xf81783a3};
 const uint32_t dispatch[]={0xf90001e1,0xaa0103e0,0xf9405364,0xf841f002,0xd63f0040,0xf85683a0};
 const auto choose=home_launcher_sites::unique_window(elf,scope,pick,compare);
 const auto call=home_launcher_sites::unique_window(elf,scope,dispatch,compare);
 if(!choose||!call||choose>=call)return false;
 // The allocated state is spilled and returned unchanged after initialization.
 if(word(code)!=0xa9bf79fd||word(code+4)!=0xaa0f03fd||word(code+8)!=0xd10021ef||
    word(code+24)>>26!=0x25||word(code+28)!=0xaa0003e1||word(code+32)!=0xf81f83a0||
    word(code+36)>>26!=0x25||word(code+40)!=0xf85f83a0||word(code+44)!=0xaa1d03ef||
    word(code+48)!=0xa8c179fd||word(code+52)!=0xd65f03c0)return false;
 const auto alloc=home_engine::destination(word(code+24),create.address+24);
 const auto* stub=elf.code(alloc,12);
 if(!stub||!compare(elf,alloc,12)||(word(stub)&0xffe0001f)!=0xd2800002||
    (word(stub+4)&0xffe0001f)!=0xf2a00002||word(stub+8)>>26!=5)return false;
 const unsigned tag=((word(stub)>>5)&65535)|(((word(stub+4)>>5)&65535)<<16);
 if(!(tag>>12))return false;
 out.choose=choose;out.invoke=call+8;out.hotseat_cid=tag>>12;
 return true;
}

template<class Compare>
bool resolve(const home_engine::Elf& elf,const home_engine::Elf& metadata,Compare&& compare,HomeDockRefreshSites& out){
 using home_engine::Definition;
 using home_dock_app::word;
 out={};HomeDockRefreshSites next{};
 enum Role {Obx,Hotseat,Listen,ObxInit,Build,Data,Update,Notify,Center,Position,Margin,Config,Height,
             Init,EverAll,Ever,Cancel,Dispose,Showing,Hide,Rx,Count};
 const char* names[Count]={"ObxWidget.createState","HotseatWidget.createState","GetStream.listen","ObxState.initState",
  "BuildOwner.buildScope","LightSubscription.onData","ObxState._updateTree","GetStream._notifyData",
  "HotseatLayerGetxController.getCenterLocation","LayerPositionMixin.setLayerPosition",
  "HotseatLayerGetxController._getTotalHotSeatsMarginBottom","GridController.currentConfig","GridController.hotSeatsHeight",
  "HotseatLayerGetxController.onInit","everAll","ever","everAll.cancel","Worker.dispose",
  "ShortcutMenuHelper.isShortcutMenuShowing","ShortcutMenuGetXController.onHide","RxObjectMixin.value"};
 Definition definitions[Count]{};unsigned counts[Count]{};
 std::unordered_map<std::string_view,unsigned> lookup;
 for(unsigned index=0;index<Count;index++)lookup.emplace(names[index],index);
 metadata.visit_definitions([&](const char* name,Definition def){
  const auto role=lookup.find(name);if(role==lookup.end()||def.kind!=2||(role->second==Update&&def.size!=40))return;
  definitions[role->second]=def;++counts[role->second];
 });
 for(unsigned index=0;index<Count;index++){
  const auto& def=definitions[index];
  if(counts[index]!=1||!def.size||def.size>16384||def.size%4||!elf.code(def.address,def.size)){
   if(index==Init||index==EverAll||index==Ever||index==Cancel||index==Dispose||index==Showing||index==Hide){
    definitions[index]={};continue;
   }
   return false;
  }
 }
 const auto verified=[&](uintptr_t pc,size_t size){return pc&&compare(elf,pc,size);};
 const auto address=[&](Role role){return definitions[role].address;};
 const auto read=[&](uintptr_t pc){const auto* code=elf.code(pc,4);return code?word(code):0u;};
 struct Call{uintptr_t pc,target;};
 const auto calls=[&](uintptr_t pc,size_t size){
  std::vector<Call> found;
  const auto* code=elf.code(pc,size);if(!code)return found;
  for(size_t delta=0;delta+4<=size;delta+=4){
   const auto ins=word(code+delta);
   if(ins>>26==0x25)found.push_back({pc+delta,uintptr_t(home_engine::destination(ins,pc+delta))});
  }
  return found;
 };
 const auto flow=[&](Role owner){return calls(address(owner),definitions[owner].size);};
 auto matching_calls=[&](Role caller,Role callee){
  std::vector<uintptr_t> result;
  for(const auto& call:flow(caller))if(call.target==address(callee))result.push_back(call.pc);
  return result;
 };
 const auto shape=[&](Role owner,const auto& pattern){return home_launcher_sites::unique_window(elf,definitions[owner],pattern,compare);};
 const auto equal=[&](uintptr_t pc,const auto& pattern){
  const auto* code=elf.code(pc,sizeof(pattern));
  return code&&!memcmp(code,pattern,sizeof(pattern))&&verified(pc,sizeof(pattern));
 };
 const auto tag=[&](uintptr_t pc,unsigned reg){
  const auto lo=read(pc),hi=read(pc+4);
  return (lo&0xffe0001f)==(0xd2800000|reg)&&(hi&0xffe0001f)==(0xf2a00000|reg)&&verified(pc,8)?
   ((lo>>5)&65535)|(((hi>>5)&65535)<<16):0u;
 };
 const auto cid=[&](Role owner){
  for(const auto& call:flow(owner))if(read(call.target+8)>>26==5)
   if(const auto found=tag(call.target,2))return verified(call.pc,4)&&verified(call.target+8,4)?found>>12:0u;
  return 0u;
 };
 const uint32_t pick[]={0xaa1603e3,0xf81783a3},dispatch[]={0xf90001e1,0xaa0103e0,0xf9405364,0xf841f002,0xd63f0040};
 const uint32_t notify[]={0xa90001f0,0xf9412364,0xf841f002,0xd63f0040};
 const uint32_t bound[]={0xa9bf79fd,0xaa0f03fd,0xf9400fa0,0xb8417001,0x8b1c8021};
 next.choose=shape(Build,pick);const auto call=shape(Build,dispatch),notify_call=shape(Notify,notify);
 if(!next.choose||!call||!notify_call||read(address(Build)+8)!=0xd102a1ef||
    !verified(address(Build),12)||!equal(address(Update),bound))return false;
 next.invoke=call+8;next.descriptor=((read(notify_call+4)>>10)&4095)*8;
 next.bound_callback=address(Update);
 bool data_store=false;
 for(auto pc=address(Data);pc<address(Data)+std::min(uint64_t(60),definitions[Data].size);pc+=4)
  if(read(pc)==0xb801b040)data_store|=verified(pc,4);
 const auto obx_init=flow(ObxInit);
 if(obx_init.empty()||!verified(obx_init[0].pc,4)||!data_store)return false;
 const auto closure=tag(obx_init[0].target+24,4);
 next.closure_cid=closure>>12;next.closure_tag=closure;
 next.obx_cid=cid(Obx);next.hotseat_cid=cid(Hotseat);next.subscription_cid=cid(Listen);
 if(!next.closure_cid||!next.obx_cid||!next.hotseat_cid||!next.subscription_cid)return false;
 const uint32_t frame[]={0xa9bf79fd,0xaa0f03fd};
 const auto owner_from=[&](uintptr_t pc,unsigned limit){
  for(unsigned delta=4;delta<limit&&pc>=delta;delta+=4)if(equal(pc-delta,frame))return pc-delta;
  return uintptr_t(0);
 };
 const auto* text=elf.named(".text");
 if(!text||text->size>64*1024*1024||!elf.bytes(text->offset,text->size))return false;
 const auto* code=elf.at(text->offset);
 for(uint64_t offset=0;offset+4<=text->size;offset+=4){
  const auto ins=word(code+offset);if(ins>>26!=0x25)continue;
  const auto pc=text->address+offset;
  const auto target=uintptr_t(home_engine::destination(ins,pc));
  if(target==address(Center)){
   if(next.parent_builder||!verified(pc,4))return false;
   next.parent_builder=owner_from(pc,512);
   if(!next.parent_builder)return false;
  }
  if(target!=address(Position))continue;
  const auto start=owner_from(pc,1024);if(!start)continue;
  const auto roots=calls(start,pc-start+4);
  if(roots.size()!=4||roots[0].target!=address(Margin)||read(start+12)!=0xf9400fa0)continue;
  const auto operand=read(roots[1].pc+4);
  if(roots[1].target==address(Config)){
   const auto reader=home_dock_app::grid_height_read(elf,definitions[Height],definitions[Config],address(Rx));
   if(!reader.accepts(operand,1)||!verified(reader.pc-(reader.via_rx?8:0),reader.via_rx?16:8))continue;
  }else if(roots[1].target!=address(Height)||operand!=0x4ea01c01)continue;
  const uint32_t body[]={0xa9bf79fd,0xaa0f03fd,0xd10061ef,0xf9400fa0,0xb8417002,0x8b1c8042,
   0xf81f03a2,0xb840f040,0x8b1c8000,0xaa0003e1,0xf81f83a0,0,0xf85f03a0,0xfc1e83a0,0xb8413001,
   0x8b1c8021,0,operand,0xfc5e83a0,0xaa1603e1,0,0xf85f83a1,0xaa0003e2,0,
   0xaa1603e0,0xaa1d03ef,0xa8c179fd,0xd65f03c0};
  for(unsigned index=0;index<sizeof(body)/4;index++)if(body[index]&&read(start+index*4)!=body[index])return false;
  if(next.position_callback||!verified(start,sizeof(body)))return false;
  next.position_callback=start;next.position_return=roots[0].pc+4;
  if(operand==0x4ea01c01){next.height_return=roots[1].pc+4;next.height_store=next.height_return+8;}
 }
 if(!next.parent_builder||!next.position_callback)return false;
 // Position subscriptions are optional. Even if their storage changes,
 // the independently verified build dispatcher must still refresh the Dock.
 auto bind_subscriptions=[&](){
  if(!address(Init)||!address(EverAll))return false;
  const auto registration=matching_calls(Init,EverAll);
  if(registration.size()!=1)return false;
  const auto register_pc=registration[0];
  if(register_pc<address(Init)+20||!verified(register_pc-20,24))return false;
  const auto allocation=register_pc-12;
  const auto closures=calls(allocation,4);
  if(closures.size()!=1||tag(closures[0].target+24,4)!=closure||
     read(register_pc-8)!=0xf85d03a1||read(register_pc-4)!=0xaa0003e2)return false;
  const auto init_calls=calls(address(Init),32);
  if(init_calls.empty()||!verified(init_calls[0].pc,4))return false;
  const auto context_alloc=init_calls[0].target;
  const uint32_t context[]={0xd28003e2,0x8b010842,0x927cec42,0xf9403340};
  if(!equal(context_alloc,context))return false;
  next.context_tag=tag(context_alloc+56,16);next.context_cid=next.context_tag>>12;
  if(!next.context_cid)return false;
  const auto pool=[&](uintptr_t pc){
   const auto hi=read(pc),lo=read(pc+4);
   return (hi&0xffc003ff)==0x91400361&&(lo&0xffc003ff)==0xf9400021&&verified(pc,8)?
    ((hi>>10)&4095)*4096+((lo>>10)&4095)*8:0u;
  };
  if(!pool(allocation-8))return false;
  // The live worker list and the verified closure factory are independent.
  // Failure to prove either path must not take the other one down. Never
  // publish a partial field, pool or disposer contract.
  auto bind_worker=[&](){
   if(!address(Cancel)||!address(Dispose)||!address(Ever)||
      register_pc+28>address(Init)+definitions[Init].size||!verified(register_pc+4,24)||
      read(register_pc+4)!=0xaa0003e2||(read(register_pc+8)&0xffe00fff)!=0xf84003a0||
      read(register_pc+12)!=0xf81f03a2||read(register_pc+16)!=0xb840b001||
      read(register_pc+20)!=0xb840f003||read(register_pc+24)!=0x8b1c8063)return false;
   uint64_t field=0;
   const auto local=(read(register_pc+8)>>12)&511;
   for(auto pc=address(Init);pc+16<=register_pc;pc+=4){
    const auto first=read(pc),store=read(pc+12);
    if((first&0xffe0001f)!=0xd2800011||read(pc+4)!=0xb8716864||read(pc+8)!=0x8b1c8084||
       (store&0xffe00fff)!=0xf80003a4||((store>>12)&511)!=local)continue;
    if(field||!verified(pc,16))return false;
    field=(first>>5)&65535;
   }
   const uint32_t cancel[]={0xf9400ba0,0xb8417001,0x8b1c8021,0xb8413022,0x8b1c8042};
   const uint32_t dispose[]={0xb8407020,0x8b1c8000,0xf90001e0};
   const uint32_t retain[]={0xf85f03a0,0xf81e83a3,0xb800f060};
   const auto retention=shape(EverAll,retain);
   if(!retention||read(retention-16)!=0xf81f03a2||!verified(retention-16,4)||
      !equal(address(Cancel)+12,cancel)||!shape(Dispose,dispose))return false;
   const auto cid_worker=cid(EverAll);
   if(!field||!cid_worker||cid_worker!=cid(Ever))return false;
   next.worker_field=field;next.worker_cid=cid_worker;next.worker_dispose=address(Cancel);
   return true;
  };
  auto bind_factory=[&](){
   decltype(next.position_pools) offsets{};
   const auto getter=address(Height)+12;const auto grid=read(getter+4);
   const uint32_t limit[]={0x8b000043,0xf9403750,0xeb10007f};
   if(read(getter)!=0xf9403f40||(grid&0xffc003ff)!=0xf9400000||read(getter+8)!=0x6b16001f||
      !verified(getter,12)||!equal(context_alloc+16,limit))return false;
   unsigned captured=0,pools=0;
   for(auto pc=address(Init);pc+12<=allocation-12;pc+=4)
    if(read(pc)==read(getter)&&read(pc+4)==grid&&read(pc+8)==read(getter+8)){
     if(!verified(pc,12))return false;
     ++captured;
    }
   for(const auto& item:flow(Init)){
    if(item.target!=closures[0].target)continue;
    unsigned found=0;bool context_argument=false;
    for(unsigned delta=0;delta<16;delta+=4){
     const auto pc=item.pc-16+delta;
     context_argument|=read(pc)==0xf85f03a2;
     const auto value=delta<12?pool(pc):0;
     if(value){if(found)return false;found=value;}
    }
    if(!found||!context_argument)continue;
    if(pools==16||!verified(item.pc-16,20))return false;
    for(unsigned index=0;index<pools;index++)if(offsets[index]==found)return false;
    offsets[pools++]=found;
   }
   if(captured!=1||!pools)return false;
   next.grid_slot=((grid>>10)&4095)*8;
   if(!next.grid_slot)return false;
   memcpy(next.position_pools,offsets,sizeof(offsets));
   return true;
  };
  const bool worker=bind_worker(),factory=bind_factory();
  return worker||factory;
 };
 if(!bind_subscriptions()){
  next.grid_slot=next.worker_field=next.worker_cid=next.worker_dispose=0;
  memset(next.position_pools,0,sizeof(next.position_pools));
 }
 const auto getter=address(Showing)&&address(Hide)?matching_calls(Showing,Rx):std::vector<uintptr_t>{};
 if(getter.size()==1){
  const auto read_rx=read(getter[0]-8);
  const auto extend=read(getter[0]-4);
  if((read_rx&0xffe00fff)==0xb8400001&&extend==0x8b1c8021&&(read(getter[0]+4)&0xfff8001f)==0x37200000&&verified(getter[0]-8,16)){
   unsigned slots=0,closing=0,values=0;
   for(auto pc=address(Showing);pc+12<=getter[0]-8;pc+=4)
    if(read(pc)==0xf9403f40&&(read(pc+4)&0xffc003ff)==0xf9400000&&read(pc+8)==0x6b16001f&&verified(pc,12)){
     next.menu_slot=((read(pc+4)>>10)&4095)*8;++slots;
    }
   for(auto pc=address(Hide);pc+12<=address(Hide)+definitions[Hide].size;pc+=4)
    if(read(pc)==read_rx&&read(pc+4)==extend&&read(pc+8)==0x9100c2c2&&verified(pc,12))++closing;
   for(auto pc=address(Rx);pc+24<=address(Rx)+definitions[Rx].size;pc+=4)
    if((read(pc)&0xffe00fff)==0xb8400020&&read(pc+4)==0x8b1c8000&&read(pc+20)==0xaa1d03ef&&verified(pc,24)){
     next.menu_value=(read(pc)>>12)&511;++values;
    }
   if(slots==1&&closing==1&&values==1)next.menu_field=(read_rx>>12)&511;
   else next.menu_slot=next.menu_field=next.menu_value=0;
  }
 }
 out=next;return true;
}
}
