#pragma once
#include "engine_resolver.h"
#include "dock_app_image.h"
#include "dock_height_contract.h"
namespace home_dock_app {
inline bool decode_metadata(const home_engine::Elf& elf, std::vector<unsigned char>& unpacked) {
 const auto* debug=elf.named(".gnu_debugdata");
 if(!debug||!elf.bytes(debug->offset,debug->size))return false;
 // XZ_SINGLE reuses the bounded output as history for large dictionaries.
 unpacked.resize(16*1024*1024);xz_crc32_init();xz_crc64_init();
 auto* decoder=xz_dec_init(XZ_SINGLE,0);if(!decoder)return false;
 xz_buf b{};b.in=elf.at(debug->offset);b.in_size=debug->size;b.out=unpacked.data();b.out_size=unpacked.size();
 const auto result=xz_dec_run(decoder,&b);xz_dec_end(decoder);
 if(result!=XZ_STREAM_END||b.in_pos!=b.in_size||!b.out_pos)return false;
 unpacked.resize(b.out_pos);return true;
}
inline uint32_t word(const unsigned char*p){uint32_t w;memcpy(&w,p,4);return w;}
inline bool call_to(uint32_t instruction,uint64_t pc,uint64_t target){
 return (instruction&0xfc000000)==0x94000000&&home_engine::destination(instruction,pc)==int64_t(target);
}
inline void resolve_drag_placeholder(const home_engine::Elf& elf,const home_engine::Definition& background,
                                     const home_engine::Definition& setup,uint64_t cell_height,
                                     HomeDockHeightContract& contract){
 // The same controller's drag setup writes the selected slot to its Rx field.
 // Verify its setter call independently of the generated Rx specializations.
 const uint32_t set_initial_slot[]={0x8b1c8000,0xaa0003e1,0xd2800002};
 uint64_t rx_set=0;
 if(setup.kind!=2||setup.size>256||!elf.code(setup.address,setup.size))return;
 for(uint64_t pc=setup.address;pc+16<=setup.address+setup.size;pc+=4){
  const auto* code=elf.code(pc,16);
  if(memcmp(code,set_initial_slot,sizeof(set_initial_slot))||(word(code+12)&0xfc000000)!=0x94000000)continue;
  if(rx_set)return;
  rx_set=home_engine::destination(word(code+12),pc+12);
 }
 if(!rx_set)return;
 // The phone's drag placeholder publishes its own Offset through an Rx setter.
 // Require both coordinates to be written to the freshly allocated Offset.
 // Replay only the y store, leaving allocation, opacity and delivery native.
 const uint32_t write_offset[]={0xfc5d03a0,0xfc007000,0xfc5d83a0,0xfc00f000,0xf85f03a1,0xaa0003e2};
 uintptr_t x_return=0,store=0;
 for(uint64_t pc=background.address+12;pc+28<=background.address+background.size;pc+=4){
  const auto* writes=elf.code(pc,28);
  const auto* allocation=elf.code(pc-4,4);
  if(!writes||!allocation||memcmp(writes,write_offset,sizeof(write_offset))||
     !call_to(word(writes+24),pc+24,rx_set)||(word(allocation)&0xfc000000)!=0x94000000)continue;
  const auto* stub=elf.code(home_engine::destination(word(allocation),pc-4),12);
  if(!stub||(word(stub)&0xffe0001f)!=0xd2800002||(word(stub+4)&0xffe0001f)!=0xf2a00002||
     (word(stub+8)&0xfc000000)!=0x14000000)continue;
  const uint32_t y_producer[]={0x4ea01c01,0x6e201c00,0x1e600822,0xfc5e03a0,0x1e602841,0xf85f83a0,0xfc1d83a1};
  if(pc-background.address<76)continue;
  const auto producer=pc-52;
  const auto* native_y=elf.code(producer,4+sizeof(y_producer));
  if(!native_y||!call_to(word(native_y),producer,cell_height)||
     memcmp(native_y+4,y_producer,sizeof(y_producer)))continue;
  const uint32_t x_producer[]={0x4ea01c01,0xfc5d83a0,0x1e602822,0xf85f03a1,0xfc1d03a2};
  const auto* native_x=elf.code(producer-24,4+sizeof(x_producer));
  if(!native_x||(word(native_x)&0xfc000000)!=0x94000000||
     memcmp(native_x+4,x_producer,sizeof(x_producer)))continue;
  if(store)return;
  x_return=producer-20;
  store=pc+12;
 }
 if(!store)return;
 contract.drag_placeholder_x_return=x_return;
 contract.drag_placeholder_y_store=store;
 memcpy(contract.drag_placeholder_words,elf.code(store-12,sizeof(write_offset)),sizeof(write_offset));
}
inline uint32_t config_rx_receiver(const home_engine::Elf&elf,const home_engine::Definition&config,uint64_t rx){
 // currentConfig returns the value of its own GridConfig Rx field.
 if(config.size<24)return 0;
 const auto pc=config.address+config.size-24;
 const auto*p=elf.code(pc,24);
 if(!p||(word(p)&0xffe00fff)!=0xb8400001||word(p+4)!=0x8b1c8021||
    !call_to(word(p+8),pc+8,rx)||word(p+12)!=0xaa1d03ef||
    word(p+16)!=0xa8c179fd||word(p+20)!=0xd65f03c0)return 0;
 return word(p);
}
inline bool rx_config_call(const home_engine::Elf&elf,uint64_t pc,uint32_t receiver,uint64_t rx){
 const auto*p=receiver?elf.code(pc-8,12):nullptr;
 return p&&word(p)==receiver&&word(p+4)==0x8b1c8021&&call_to(word(p+8),pc,rx);
}
// All inline Dock height consumers must read the same GridConfig field as
// hotSeatsHeight. The position cache uses D1, while the getter returns D0.
// Recover the load from its producer, including the inlined currentConfig form.
struct GridHeightRead {
 uint64_t pc=0;
 uint32_t load=0;
 bool via_rx=false;
 bool accepts(uint32_t op,unsigned dest)const{
  return pc&&(op&~31u)==load&&((op&31)==dest||dest==32);
 }
};
inline GridHeightRead grid_height_read(const home_engine::Elf& elf,const home_engine::Definition& height,
                                       const home_engine::Definition& config,uint64_t rx){
 if(height.kind!=2||config.kind!=2||!height.size||height.size>256||height.size%4||
    !elf.code(height.address,height.size))return {};
 const auto receiver=rx?config_rx_receiver(elf,config,rx):0;
 GridHeightRead found;
 for(uint64_t pc=height.address;pc+8<=height.address+height.size;pc+=4){
  const auto* code=elf.code(pc,8);
  const auto op=word(code+4);
  if((op&0xffe00fff)!=0xfc400000)continue;
  const bool inlined=pc>=height.address+8&&rx_config_call(elf,pc,receiver,rx);
  if(!inlined&&!call_to(word(code),pc,config.address))continue;
  const unsigned field=(op>>12)&511;
  if(found.pc||!field||field>255)return {};
  found={pc,op,inlined};
 }
 return found;
}
inline bool inlined_indicator_sum(const home_engine::Elf&elf,uint64_t pc,const home_engine::Definition&owner,uint64_t margin){
 const auto*tail=elf.code(pc+4,24);
 if(!tail||pc<owner.address||pc+28>owner.address+owner.size||
    word(tail+4)!=0xfc5f83a2||word(tail+8)!=(0x1e602840|((word(tail)&31)<<16))||
    word(tail+12)!=0xaa1d03ef||word(tail+16)!=0xa8c179fd||word(tail+20)!=0xd65f03c0)return false;
 unsigned sums=0;
 for(uint64_t at=owner.address;at+8<=pc;at+=4){
  const auto*pair=elf.code(at,8);
  if(pair&&call_to(word(pair),at,margin)&&word(pair+4)==0xfc1f83a0)++sums;
 }
 return sums==1;
}
inline void resolve_layer_position_builder(const home_engine::Elf&elf,const home_engine::Definition&build,
                                           const home_engine::Definition&rx_value,
                                           const home_engine::Definition&apply_parent_data,
                                           HomeDockHeightContract&contract){
 // The native Layer Obx reads the boxed height from LayerPosition and forwards
 // that same object through a frame local to Positioned.height. Check the
 // corresponding Positioned -> StackParentData height copy as well.
 if(build.kind!=2||rx_value.kind!=2||apply_parent_data.kind!=2||
    build.size>1024||apply_parent_data.size>2048||
    !elf.code(build.address,build.size)||!elf.code(apply_parent_data.address,apply_parent_data.size))return;
 unsigned field_checks=0;
 for(uint64_t pc=apply_parent_data.address;pc+12<=apply_parent_data.address+apply_parent_data.size;pc+=4){
  const auto*code=elf.code(pc,12);
  if(word(code)==0xb8427020&&word(code+4)==0x8b1c8000&&word(code+8)==0xb8423044)++field_checks;
 }
 if(field_checks!=1)return;
 const auto frame=build.address+build.size;
 const auto*head=elf.code(frame,8);
 if(!head||word(head)!=0xa9bf79fd||word(head+4)!=0xaa0f03fd)return;
 unsigned matches=0;
 for(uint64_t pc=frame+8;pc<frame+1024;pc+=4){
  const auto*read=elf.code(pc-4,36);
  if(!read||word(read+4)==0xd65f03c0)break;
  // Rx getter, LayerPosition.height, decompress the boxed double, spill.
  if(!call_to(word(read+4),pc,rx_value.address)||word(read+8)!=0xb841b002||
     word(read+12)!=0x8b1c8042||(word(read)&0xffe00fff)!=0xf84003a1||
     (word(read+32)&0xffe00fff)!=0xf80003a2)continue;
  const auto spill=word(read+32)&0x001ff000;
  for(uint64_t store=pc+32;store<frame+1024;store+=4){
   const auto*out=elf.code(store,8);
   if(!out||word(out)==0xd65f03c0)break;
   if((word(out)&~31u)==(0xf80003a0|spill))break;
   if(word(out)==(0xf84003a1|spill)&&word(out+4)==0xb8027001)++matches;
  }
 }
 if(matches==1)contract.layer_position_builder=frame;
}
inline constexpr uint32_t dirty_entry[]={0xa9bf79fd,0xaa0f03fd,0xaa0103e2};
inline void resolve_layer_rebuild(const home_engine::Elf&elf,const home_engine::Definition&create_state,
                                  const home_engine::Definition&mark,HomeDockHeightContract&contract){
 if(!contract.layer_position_builder||create_state.kind!=2||mark.kind!=2||
    create_state.size>256||mark.size<84||mark.size>256||
    !elf.code(create_state.address,create_state.size)||!elf.code(mark.address,mark.size))return;
 const auto*head=elf.code(mark.address,12);
 if(memcmp(head,dirty_entry,sizeof(dirty_entry)))return;
 // Confirm the receiver's dirty flag and BuildOwner read before dispatch.
 const uint32_t dirty[]={0x910082c0,0xb8033040,0xb841b041,0x8b1c8021};
 unsigned dirty_checks=0;
 for(uint64_t pc=mark.address;pc+sizeof(dirty)<=mark.address+mark.size;pc+=4)
  if(!memcmp(elf.code(pc,sizeof(dirty)),dirty,sizeof(dirty)))++dirty_checks;
 if(dirty_checks!=1)return;
 unsigned matches=0,cid=0;
 for(uint64_t pc=create_state.address;pc+12<=create_state.address+create_state.size;pc+=4){
  const auto*code=elf.code(pc,12);
  const auto w=word(code);
  if((w&0xfc000000)!=0x94000000||word(code+8)!=0xb8013001)continue;
  const auto*stub=elf.code(home_engine::destination(w,pc),12);
  if(!stub||(word(stub)&0xffe0001f)!=0xd2800002||(word(stub+4)&0xffe0001f)!=0xf2a00002||
     (word(stub+8)&0xfc000000)!=0x14000000)continue;
  const auto tag=((word(stub)>>5)&0xffffu)|(((word(stub+4)>>5)&0xffffu)<<16);
  cid=(tag>>12)&0xfffff;++matches;
 }
 if(matches!=1||!cid)return;
 contract.layer_state_cid=cid;
 contract.mark_element_dirty=mark.address;
}
inline bool native_indicator_height(const home_engine::Elf&elf,uint64_t pc,uint64_t margin,
                                    uint64_t prepare_in,uint64_t play_out){
 // Getter and inlined reactive initializer: hotseat margin + native height.
 auto*immediate=elf.code(pc-12,28);
 if(immediate&&call_to(word(immediate),pc-12,margin)&&word(immediate+8)==0xfc1f03a0){
  const auto height=word(immediate+16)&31, reload=word(immediate+20);
  if((reload&~31u)==0xfc5f03a0&&
     (word(immediate+24)&~31u)==(0x1e602800|(height<<16)|((reload&31)<<5)))return true;
 }
 // Launcher-mode animation retains the same sum in a frame local.
 auto*value=elf.code(pc+4,8);
 if(!value||(word(value)&31)!=0||(word(value+4)&0xffe00fff)!=0xfc0003a0)return false;
 const uint32_t spill=word(value+4);
 for(uint64_t at=pc+12;at<pc+96;at+=4){
  auto*sum=elf.code(at,20);
  if(!sum||word(sum)==0xd65f03c0)break;
  if(!call_to(word(sum),at,margin)||word(sum+4)!=0x4ea01c01||
     word(sum+8)!=(spill|0x00400000)||(word(sum+12)&~31u)!=0x1e612800||
     (word(sum+16)&0xffe00fff)!=0xfc0003a2)continue;
  const auto reload=(word(sum+16)|0x00400000)&~31u;
  for(uint64_t use=at+20;use<at+192;use+=4){
   auto*call=elf.code(use-8,12);if(!call||word(call+8)==0xd65f03c0)break;
   if((call_to(word(call+8),use,prepare_in)||call_to(word(call+8),use,play_out))&&
      (word(call)==reload||word(call+4)==reload))return true;
  }
 }
 return false;
}
inline void resolve_indicator_anchor(const home_engine::Elf&elf,const home_engine::Definition&create,
                                     uint64_t align,uint64_t media,HomeDockHeightContract&contract){
 // The original builder boxes its computed bottom for AnimatedPositioned.
 // Locate that dataflow near the semantic Workspace owner, then require the
 // same anonymous frame to contain native pixel alignment and viewport reads.
 const uint32_t shape[]={0x1e613802,0xfc5b83a0,0x1e603841,0x6e201c00,0x4e61f402,0xfc1b83a2};
 if(create.kind!=2||create.size>4096||!elf.code(create.address,create.size))return;
 const uint64_t start=create.address+create.size;
 unsigned matches=0;
 for(uint64_t pc=start;pc<start+4096;pc+=4){
  auto*code=elf.code(pc,sizeof(shape));if(!code||memcmp(code,shape,sizeof(shape)))continue;
  uint64_t frame=pc;
  while(frame>start){
   auto*head=elf.code(frame,8);
   if(head&&word(head)==0xa9bf79fd&&word(head+4)==0xaa0f03fd)break;
   frame-=4;
  }
  if(frame==start)continue;
  bool pixel_alignment=false,viewport=false;
  for(uint64_t at=frame;at<pc+640;at+=4){
   auto*p=elf.code(at,4);if(!p)break;const auto w=word(p);
   if(w==0xd65f03c0)break;
   pixel_alignment|=at<pc&&call_to(w,at,align);
   viewport|=at>pc&&call_to(w,at,media);
  }
  if(!pixel_alignment||!viewport)continue;
  if(++matches>1){contract.indicator_anchor=contract.indicator_builder=0;memset(contract.indicator_words,0,sizeof(shape));return;}
  contract.indicator_anchor=pc;contract.indicator_builder=frame;
  memcpy(contract.indicator_words,shape,sizeof(shape));
 }
}
// Unique stable business semantics plus dataflow. Internal addresses, layout
// offsets and inline copies are discovered once per process, then cached.
class Resolver {
 public:
 HomeDockHeightContract contract{};std::string error;
 bool reject(const char*why){contract={};error=why;return false;}
 bool prepare(const char*path){
  contract={};error.clear();std::vector<unsigned char>file;ImageFile image;
  if(!image.load(path,file,error))return false;
  return prepare_bytes(file);
 }
 bool prepare_bytes(const std::vector<unsigned char>&file){
  contract={};error.clear();home_engine::Elf elf;if(!elf.open(file))return reject("Dock app ELF rejected");
  std::vector<unsigned char>unpacked;
  if(!decode_metadata(elf,unpacked))return reject("Dock semantic decode rejected");
  home_engine::Elf metadata;if(!metadata.open(unpacked))return reject("Dock semantic ELF rejected");
  const char*height="GridController.hotSeatsHeight",*config="GridController.currentConfig",*background="HotseatLayerGetxController.backgroundLayout";
  const char*dock_height="HotSeatsConstants2.hotSeatsHeight",*dock_config="HotSeatsConstants2._dockGridConfig";
  const char*margin="GridController.hotSeatsMarginBottom",*indicator="GridController.workspaceIndicatorMarginBottom";
  const char*prepare_in="LauncherModeTransitionController.prepareInAnimation",*play_out="LauncherModeTransitionController.playOut";
  const char*create="Workspace._createIndicator",*align="PixelPerfect|alignPixel",*media="MediaQuery.sizeOf";
  const char*layer="_LayerState.build",*rx_value="RxObjectMixin.value",*positioned="Positioned.applyParentData";
  const char*layer_create="Layer.createState",*mark_dirty="Element.markNeedsBuild";
  const char*cell_height="GridController.dockCellHeight",*background_setup="HotseatLayerGetxController._setupBackground";
  std::unordered_map<std::string,home_engine::Definition>defs;
  metadata.definitions({height,config,background,dock_height,dock_config,margin,indicator,prepare_in,play_out,create,align,media,layer,rx_value,positioned,layer_create,mark_dirty,cell_height,background_setup},defs);
  for(auto name:{height,config,background,dock_height,dock_config,margin,indicator,prepare_in,play_out})
   if(!defs.count(name))return reject("Dock semantic owner missing/ambiguous");
  const auto&h=defs.at(height);const auto&c=defs.at(config);const auto&bg=defs.at(background);
  if(h.kind!=2||c.kind!=2||bg.kind!=2||h.size>256||bg.size>16384||!elf.code(h.address,h.size)||!elf.code(c.address,c.size)||!elf.code(bg.address,bg.size))return reject("Dock semantic ownership rejected");
  const uint64_t rx=defs.count(rx_value)?defs.at(rx_value).address:0;
  const uint32_t rx_receiver=rx?config_rx_receiver(elf,c,rx):0;
  const auto reader=grid_height_read(elf,h,c,rx);
  if(!reader.pc)return reject("Dock height getter dataflow missing/ambiguous");
  const auto load=reader.load;
  const bool getter_uses_rx=reader.via_rx;
  const auto&dh=defs.at(dock_height);const auto&dc=defs.at(dock_config);
  if(dh.kind!=2||dc.kind!=2||dh.size>256||dc.size>16384||!elf.code(dh.address,dh.size)||!elf.code(dc.address,dc.size))return reject("Dock effective config owner rejected");
  unsigned dock_reads=0,config_relations=0;
  for(uint64_t pc=dh.address;pc+8<=dh.address+dh.size;pc+=4){auto*p=elf.code(pc,8);auto w=word(p);if((w&0xfc000000)==0x94000000&&home_engine::destination(w,pc)==int64_t(dc.address)&&word(p+4)==load)++dock_reads;}
  for(uint64_t pc=dc.address;pc+4<=dc.address+dc.size;pc+=4){auto w=word(elf.code(pc,4));if((w&0xfc000000)==0x94000000&&home_engine::destination(w,pc)==int64_t(c.address))++config_relations;}
  if(!config_relations&&getter_uses_rx&&config_rx_receiver(elf,dc,rx)==rx_receiver)config_relations=1;
  if(dock_reads!=1||config_relations!=1)return reject("Dock effective config producer relationship rejected");
  const unsigned field=(load>>12)&511;if(!field||field>255)return reject("Dock height field rejected");
  // The background layout independently consumes the icon width and height
  // through the same current GridConfig; prove that nested read relationship.
  unsigned width_matches=0,height_matches=0;uint32_t icon=0,iw=0,ih=0;
  for(uint64_t pc=bg.address;pc+16<=bg.address+bg.size;pc+=4){auto*p=elf.code(pc,16);uint32_t a=word(p),n=word(p+4),extend=word(p+8),leaf=word(p+12);
   if((a&0xfc000000)!=0x94000000||home_engine::destination(a,pc)!=int64_t(c.address)||
      (n&0xffe00fff)!=0xb8400001||extend!=0x8b1c8021||(leaf&0xffe00fff)!=0xfc400020)continue;
   unsigned f=(n>>12)&511,dim=(leaf>>12)&511;if(!f||f>255||!dim||dim>255)continue;
   if(!icon){icon=f;iw=dim;}if(f!=icon)return reject("Dock icon ownership ambiguous");
   if(dim==iw)++width_matches;else if(!ih||ih==dim){ih=dim;++height_matches;}else return reject("Dock icon dimension ambiguous");
  }
  if(!width_matches||height_matches!=1||!ih)return reject("Dock icon dimensions unverified");
  HomeDockHeightContract next{};next.height_field=field;next.icon_field=icon;next.icon_width=iw;next.icon_height=ih;
  next.grid_height_getter=h.address;
  const auto*text=elf.named(".text");if(!text||text->size>64*1024*1024||!elf.bytes(text->offset,text->size))return reject("Dock executable range rejected");
  bool getter=false,indicator_getter=false;
  const auto&native_indicator=defs.at(indicator);
  for(uint64_t off=0;off+8<=text->size;off+=4){const auto*p=elf.at(text->offset+off);uint32_t w=word(p);uint64_t pc=text->address+off;
   if((w&0xfc000000)!=0x94000000||(word(p+4)&~31u)!=(load&~31u))continue;
   const bool in_getter=pc>=h.address&&pc<h.address+h.size;
   const bool in_indicator=pc>=native_indicator.address&&pc<native_indicator.address+native_indicator.size;
   const bool inlined=getter_uses_rx&&(in_getter||in_indicator)&&rx_config_call(elf,pc,rx_receiver,rx);
   if(!inlined&&!call_to(w,pc,c.address)&&!call_to(w,pc,dc.address))continue;
   if(native_indicator_height(elf,pc,defs.at(margin).address,defs.at(prepare_in).address,defs.at(play_out).address)||
      (inlined&&in_indicator&&inlined_indicator_sum(elf,pc,native_indicator,defs.at(margin).address))){
    ++next.indicator_height_reads;
    indicator_getter|=pc>=native_indicator.address&&pc<native_indicator.address+native_indicator.size;
    continue;
   }
   if(in_indicator)return reject("Native workspace indicator height isolation unverified");
   if(next.count==64)return reject("Dock inline height consumer budget exceeded");
   uint64_t owner=pc;bool framed=false;
   for(unsigned back=0;back<16384&&owner>=text->address+4;back++,owner-=4){auto*q=elf.code(owner,8);if(q&&word(q)==0xa9bf79fd&&word(q+4)==0xaa0f03fd){framed=true;break;}}
   if(!framed)return reject("Dock height consumer frame owner missing");
   next.owners[next.count]=owner;
   next.sites[next.count]=pc+4;next.words[next.count]=word(p+4);next.producers[next.count++]=w;getter|=in_getter;
  }
  if(!getter||next.count<2)return reject("Dock inline height consumers missing");
  if(!indicator_getter)return reject("Native workspace indicator height isolation unverified");
  if(defs.count(create)&&defs.count(align)&&defs.count(media))
   resolve_indicator_anchor(elf,defs.at(create),defs.at(align).address,defs.at(media).address,next);
  if(defs.count(layer)&&defs.count(rx_value)&&defs.count(positioned))
   resolve_layer_position_builder(elf,defs.at(layer),defs.at(rx_value),defs.at(positioned),next);
  if(defs.count(layer_create)&&defs.count(mark_dirty))
   resolve_layer_rebuild(elf,defs.at(layer_create),defs.at(mark_dirty),next);
  if(defs.count(cell_height)&&defs.count(background_setup))
   resolve_drag_placeholder(elf,bg,defs.at(background_setup),defs.at(cell_height).address,next);
  contract=next;return true;
 }
};
}
