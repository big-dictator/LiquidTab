#pragma once
#include "dock_layout_sites.h"
#include "dock_app_scaffold.h"
#include "dock_unlock_resolver.h"
#include "launcher_semantics_sites.h"
#include <string_view>

namespace home_dock_layout {
template<class Compare>
bool resolve(const home_engine::Elf& elf,const home_engine::Elf& metadata,Compare&& compare,HomeDockLayoutSites& out){
 using home_engine::Definition;
 using home_dock_app::word;
 out={};HomeDockLayoutSites next{};
 enum Role {Margin,Location,GridMargin,Config,Rx,Width,Height,LocationCalc,Center,Delegate,Relayout,
             CellHeight,Positioned,ApplyParent,RenderStack,PushClip,Background,CalculateX,Count};
 const char* names[Count]={
  "HotseatLayerGetxController._getTotalHotSeatsMarginBottom","HotseatLayerGetxController.getCenterLocation",
  "GridController.hotSeatsMarginBottom","GridController.currentConfig","RxObjectMixin.value",
  "GridController.realScreenWidth","GridController.hotSeatsHeight","WidgetLocationCalculator.calCenterLocation",
  "HotseatLayerGetxController.calHotseatCenterPosition","HotSeatLayoutDelegate.cellLayout","HotSeatLayoutDelegate.shouldRelayout",
  "GridController.dockCellHeight","PositionedDirectional.build","Positioned.applyParentData","RenderStack.paint",
  "PaintingContext.pushClipRect","HotseatLayerGetxController.backgroundLayout","HotseatLayerGetxController.calculatePositionX"};
 std::vector<Definition> candidates[Count];
 std::unordered_map<std::string_view,unsigned> indices;
 for(unsigned index=0;index<Count;index++)indices.emplace(names[index],index);
 metadata.visit_definitions([&](const char* name,Definition def){
  const auto found=indices.find(name);
  if(found==indices.end()||def.kind!=2||(found->second==Center&&def.size<=64))return;
  if(candidates[found->second].size()<4)candidates[found->second].push_back(def);
 });
 for(unsigned index=0;index<Count;index++){
  if(index==CalculateX){if(candidates[index].empty()||candidates[index].size()==4)return false;}
  else if(candidates[index].size()!=1)return false;
  for(const auto& def:candidates[index])if(!def.size||def.size>16384||def.size%4||!elf.code(def.address,def.size))return false;
 }
 auto def=[&](Role which){return candidates[which].front();};
 auto verified=[&](uintptr_t pc,size_t size){return pc&&compare(elf,pc,size);};
 auto read=[&](uintptr_t pc){const auto* bytes=elf.code(pc,4);return bytes?word(bytes):0u;};
 struct Call {uintptr_t pc,target;};
 auto calls=[&](uintptr_t pc,size_t size){
  std::vector<Call> result;
  if(!elf.code(pc,size))return result;
  for(size_t off=0;off+4<=size;off+=4){const auto ins=read(pc+off);
   if(ins>>26==0x25)result.push_back({pc+off,uintptr_t(home_engine::destination(ins,pc+off))});
  }
  return result;
 };
 auto flow=[&](Role role){const auto owner=def(role);return calls(owner.address,owner.size);};
 auto unique_call=[&](const auto& flow,Role target){
  uintptr_t pc=0;
  for(const auto& call:flow)if(call.target==def(target).address){
   if(pc||!verified(call.pc,4))return uintptr_t(0);
   pc=call.pc;
  }
  return pc;
 };
 auto site=[&](Role owner,const auto& words){return home_launcher_sites::unique_window(elf,def(owner),words,compare);};
 const uint32_t margin_pattern[]={0xfc407000,0xaa1d03ef,0xa8c179fd,0xd65f03c0};
 const uint32_t center_pattern[]={0xfc5f03a0,0xfc00f000,0xaa1d03ef,0xa8c179fd};
 const uint32_t return_pattern[]={0xaa1d03ef,0xa8c179fd,0xd65f03c0};
 const auto margin=site(Margin,margin_pattern);
 next.center=site(Center,center_pattern);
 next.relayout=site(Relayout,return_pattern);
 uintptr_t height_read=0;
 for(const auto& call:flow(Delegate))if(call.target==def(CellHeight).address){
  const auto spill=read(call.pc+8);
  if(read(call.pc+4)!=0xf85f03a1||(spill&0xffe00fff)!=0xfc0003a0)continue;
  const int off=(spill>>12)&511;
  if(height_read||off<256||!verified(call.pc,12))return false;
  next.delegate_height_spill=off-512;
  height_read=call.pc;
 }
 const auto delegate=def(Delegate);
 const uint32_t width_pattern[]={0xb841b020,0x8b1c8000,0xfc40f000};
 if(!height_read||read(delegate.address+12)!=0xf81f83a1||!verified(delegate.address+12,4)||
    !site(Delegate,width_pattern))return false;
 for(auto pc=height_read+12;pc+20<=delegate.address+delegate.size;pc+=4){
  const auto load=read(pc),spill=read(pc+4);
  if((load&0xfffffc1f)!=0xfc42b000||(spill&0xffe00fff)!=0xfc0003a0)continue;
  const unsigned source=(load>>5)&31;
  if(source>=29)continue;
  const auto offset=unsigned(next.delegate_height_spill)&511;
  const auto height_load=0xfc4003a1|(offset<<12);
  if(read(pc+12)!=height_load&&read(pc+16)!=height_load)continue;
  bool receiver_proved=false;
  // The receiver is saved at entry. Prove the load from that very slot
  // without relying on a particular compiler-assigned temporary register.
  for(unsigned distance=4;distance<=40&&pc>=delegate.address+distance;distance+=4){
   const auto op=read(pc-distance);
   if(op==(0xf85f83a0|source)){
    receiver_proved=verified(pc-distance,distance+20);break;
   }
   // Only straight-line spills to other locals, reads and address extends
   // which leave both the receiver and its saved frame slot intact.
   if((op&0xffe00fe0)==0xf80003a0&&((op>>12)&511)!=504)continue;
   if((op&31)==source)break;
   if((op&0xffe00c00)!=0xb8400000&&(op&0xffe00c00)!=0xf8400000&&
      (op&0xffe0fc00)!=0x8b008000)break;
  }
  if(!receiver_proved||next.delegate)return false;
  next.delegate=pc;next.delegate_receiver=source;
 }
 if(!margin||!next.center||!next.delegate||!next.relayout)return false;
 next.margin=margin+4;
 const auto location=flow(Location);
 const auto outer=unique_call(location,GridMargin),calculator=unique_call(location,LocationCalc);
 const auto height=unique_call(location,Height),config=unique_call(location,Config);
 if(!outer||!calculator||(height!=0)==(config!=0)||(height?height:config)>=outer||outer>=calculator||
    read(outer+4)!=0x4ea01c03||read(outer+8)!=0xfc5f83a0||!verified(outer+4,8))return false;
 if(config){
  const auto reader=home_dock_app::grid_height_read(elf,def(Height),def(Config),def(Rx).address);
  if(!reader.accepts(read(config+4),32)||!verified(config+4,4)||
     !verified(reader.pc-(reader.via_rx?8:0),reader.via_rx?16:8))return false;
 }
 next.outer=outer+4;
 const auto sample=unique_call(flow(Margin),GridMargin);
 // The original bottom is spilled before any title/device branches. Replay
 // this exact spill after observing d0; never replace the native input here.
 if(sample&&sample+8<=def(Margin).address+def(Margin).size&&
    (read(sample+4)&0xffe00fff)==0xfc0003a0&&((read(sample+4)>>12)&511)>=256&&
    verified(sample,8))next.margin_sample=sample+4;
 const auto grid=def(Config);const auto grid_end=grid.address+grid.size;
 if(grid.size<44||read(grid.address+12)!=0xf9403f40||(read(grid.address+16)&0xffc003ff)!=0xf9400000||
    read(grid.address+20)!=0x6b16001f||!verified(grid.address+12,12)||
    (read(grid_end-24)&0xffe00fff)!=0xb8400001||read(grid_end-20)!=0x8b1c8021||
    unique_call(flow(Config),Rx)!=grid_end-16||!verified(grid_end-24,12))return false;
 next.grid_slot=(read(grid.address+16)>>10&4095)*8;
 next.grid_rx_field=read(grid_end-24)>>12&511;
 const auto rx=def(Rx);
 for(auto pc=rx.address;pc+12<=rx.address+rx.size;pc+=4)
  if((read(pc)&0xffe00fff)==0xb8400020&&read(pc+4)==0x8b1c8000&&read(pc+8)==0xf9402370){
   if(next.rx_value_field||!verified(pc,12))return false;
   next.rx_value_field=read(pc)>>12&511;
  }
 for(const auto& call:flow(Width))if(call.target==grid.address&&(read(call.pc+4)&0xffe00fe0)==0xfc400000){
  const auto field=read(call.pc+4)>>12&511;
  if((next.screen_width_field&&next.screen_width_field!=field)||!verified(call.pc,8))return false;
  next.screen_width_field=field;
 }
 if(!next.rx_value_field||!next.grid_slot||!next.grid_rx_field)return false;
 const auto pool=[](uint32_t add,uint32_t load){return (((add>>10)&4095)<<((add&(1u<<22))?12:0))+((load>>10)&4095)*8;};
 uintptr_t factory=0;
 for(const auto& call:flow(Positioned)){
  const auto* code=elf.code(call.target,0x240);if(!code)continue;
  unsigned stores=0;
  for(unsigned i=0;i<0x240;i+=4)switch(word(code+i)){
   case 0xb8027001:stores|=1;break;case 0xb8023001:stores|=2;break;
   case 0xb8013001:stores|=4;break;case 0xb800b001:stores|=8;break;
  }
  if(stores==15){if(factory||!verified(call.pc,4)||!verified(call.target,0x240))return false;factory=call.target;}
 }
 if(!factory||!verified(def(ApplyParent).address,24))return false;
 for(const auto& alloc:calls(factory,0x240)){
  const auto lo=read(alloc.target),hi=read(alloc.target+4);
  if((lo&0xffe0001f)!=0xd2800002||(hi&0xffe0001f)!=0xf2a00002||read(alloc.target+8)>>26!=5)continue;
  if(next.positioned_tag||!verified(alloc.pc-8,12)||!verified(alloc.target,12))return false;
  next.positioned_tag=(lo>>5&65535)|((hi>>5&65535)<<16);
  const auto add=read(alloc.pc-8),load=read(alloc.pc-4);
  if((add&0xffc003ff)!=0x91400361||(load&0xffc003ff)!=0xf9400021||((next.positioned_tag>>8)&15)!=3)return false;
  next.positioned_type=pool(add,load);
 }
 HomeDockScaffoldContract scaffold{};
 if(!next.positioned_tag||!home_dock_app::resolve_scaffold(elf,metadata,0,scaffold)||
    !verified(scaffold.stack_return-4,60))return false;
 next.build=scaffold.stack_return;next.clip_resume=next.build+32;next.glass_cid=scaffold.glass_tag>>12;
 next.stack_alignment=pool(read(next.build),read(next.build+4));
 next.stack_fit=pool(read(next.build+12),read(next.build+16));
 if(!unique_call(flow(RenderStack),PushClip))return false;
 const auto paint=def(RenderStack);
 for(auto pc=paint.address;pc+24<=paint.address+paint.size;pc+=4){
  const auto load=read(pc),hi=read(pc+8),lo=read(pc+12);
  if((load&0xffe00fff)!=0xb8400041||read(pc+4)!=0x8b1c8021||(hi&0xff8003ff)!=0x91000370||
     (lo&0xffc003ff)!=0xf9400210||read(pc+16)!=0x6b10003f||(read(pc+20)&0xff00001f)!=0x54000000)continue;
  bool copy=false;
  for(auto later=pc+24;later+8<=std::min(paint.address+paint.size,pc+320);later+=4)
   if(read(later)==(load&~(31u<<5))&&read(later+4)==0x8b1c8021)copy|=verified(later,8);
  if(!copy)continue;
  if(next.clip_none||!verified(pc,24))return false;
  next.clip_none=pool(hi,lo);
 }
 Definition horizontal{};
 for(const auto& call:flow(Background))for(const auto& owner:candidates[CalculateX])if(call.target==owner.address){
  if(horizontal.size||!verified(call.pc,8))return false;
  horizontal=owner;next.drag_return=call.pc+4;
 }
 if(!horizontal.size)return false;
 for(auto pc=horizontal.address+4;pc+12<=horizontal.address+horizontal.size;pc+=4){
  if(read(pc)!=return_pattern[0]||read(pc+4)!=return_pattern[1]||read(pc+8)!=return_pattern[2])continue;
  if(!verified(pc-4,16))return false;
  if(read(pc-4)==0x1e622860&&!next.x_full)next.x_full=pc;
  else if(read(pc-4)==0x1e612840&&!next.x_packed)next.x_packed=pc;
  else return false;
 }
 if(!next.x_full||!next.x_packed||!next.clip_none||!next.stack_alignment||!next.stack_fit||!next.screen_width_field)return false;
 home_dock_unlock::resolve(elf,metadata,compare,next.unlock);
 out=next;return true;
}
}
