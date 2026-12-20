#pragma once
#include "dock_app_geometry.h"
#include "capture_sites.h"

namespace home_launcher_sites {
using home_engine::Definition;
using home_engine::Elf;
using home_dock_app::word;

struct FolderSites {
 uintptr_t select=0,clear=0,anchor=0,blur=0;
};

using CaptureSites=HomeCaptureSites;

template<size_t Count, class Compare>
static uintptr_t unique_window(const Elf& elf,const Definition& owner,const uint32_t (&shape)[Count],Compare&& compare){
 if(owner.kind!=2||owner.size<sizeof(shape)||owner.size>16384||owner.size%4)return 0;
 const auto*body=elf.code(owner.address,owner.size);if(!body)return 0;
 uintptr_t found=0;
 for(size_t offset=0;offset<=owner.size-sizeof(shape);offset+=4){
  if(memcmp(body+offset,shape,sizeof(shape)))continue;
  const auto pc=owner.address+offset;
  if(found||!compare(elf,pc,sizeof(shape)))return 0;
  found=pc;
 }
 return found;
}

template<class Compare>
static uintptr_t resolve_semantics(const Elf& elf,const Elf& metadata,Compare&& compare){
 Definition callback{},delegate{};unsigned callback_count=0,delegate_count=0;
 metadata.visit_definitions([&](const char* name,Definition definition){
  if(definition.kind!=2||strncmp(name,"_R",2)||!strstr(name,"30on_update_semantics_for_window"))return;
  if(strstr(name,"20DynPlatformCallbacks")&&strstr(name,"24PlatformCallbacksWrapper")&&strstr(name,"25PlatformCallbacksDelegate")){
   callback=definition;++callback_count;
  }else if(strstr(name,"25PlatformCallbacksDelegate")&&strstr(name,"17PlatformCallbacks")&&
           strstr(name,"15engine_platform")&&strstr(name,"18platform_callbacks")){
   delegate=definition;++delegate_count;
  }
 });
 const uint32_t argument_abi[]={
  0xf100005f,0x52800108,0xf9400c00,0x9a8303e3,0x9a9f1442,0xf100009f,
  0x9a8503e5,0x9a840104,0xf10000df,0x9a8703e7,0x9a860106
 };
 if(callback_count!=1||delegate_count!=1||callback.size!=sizeof(argument_abi)+4)return 0;
 const auto*entry=elf.code(callback.address,callback.size);
 if(!entry||memcmp(entry,argument_abi,sizeof(argument_abi)))return 0;
 const auto branch=word(entry+sizeof(argument_abi));
 if((branch>>26)!=5||home_engine::destination(branch,callback.address+sizeof(argument_abi))!=int64_t(delegate.address)||
    !elf.code(delegate.address,4)||!compare(elf,callback.address,callback.size)||!compare(elf,delegate.address,4))return 0;
 return callback.address;
}

template<class Compare>
static bool resolve_folder(const Elf& elf,const Elf& metadata,Compare&& compare,FolderSites& out){
 out={};
 const char*folder="ShortcutMenuHelper._setSourceFolderInShortcutMenu";
 const char*anchor="ShortcutMenuHelper._recordAnchorGlobalRect";
 const char*blur="BlurUtilities.getShortcutMenuBlurRadiusPx";
 std::unordered_map<std::string,Definition> owners;
 metadata.definitions({folder,anchor,blur},owners);
 if(owners.size()!=3)return false;
 const uint32_t selection[]={0xaa1603e0,0xaa1d03ef,0xa8c179fd,0xd65f03c0,
                             0xf8407022,0x937f7840,0xeb80045f,0x54000060};
 const uint32_t frame[]={0xa9bf79fd,0xaa0f03fd,0xd10041ef,0xf81f83a2};
 const auto&folder_owner=owners.at(folder);
 const auto*entry=elf.code(folder_owner.address,32);
 if(!entry||folder_owner.size<32||memcmp(entry,frame,sizeof(frame))||
    (word(entry+16)&0xffe00fff)!=0xb8400020||word(entry+20)!=0x8b1c8000||
    word(entry+24)!=0x6b16001f||!compare(elf,folder_owner.address,32))return false;
 const auto clear=unique_window(elf,folder_owner,selection,compare);
 const uint32_t anchor_barrier[]={0x385ff030,0x385ff011,0x8a500a30,0xea5c821f,0x54000040};
 const uint32_t blur_shape[]={0x1e610802,0x4ea21c40,0xaa1d03ef,0xa8c179fd,0xd65f03c0};
 const auto anchor_owner=owners.at(anchor);
 const auto barrier=unique_window(elf,anchor_owner,anchor_barrier,compare);
 const auto* store=barrier>=anchor_owner.address+8?elf.code(barrier-8,8):nullptr;
 if(!store||word(store)!=0xf85f83a1||(word(store+4)&0xffe00fff)!=0xb8000020)return false;
 const auto anchor_pc=barrier-4;
 const uint32_t reset[]={word(store+4)|22};
 if(!unique_window(elf,anchor_owner,reset,compare)||!compare(elf,barrier-8,8))return false;
 const auto blur_pc=unique_window(elf,owners.at(blur),blur_shape,compare);
 if(!clear||!anchor_pc||!blur_pc)return false;
 out={clear+16,clear,anchor_pc,blur_pc};return true;
}

template<class Compare>
static bool resolve_capture(const Elf& elf,const Elf& metadata,Compare&& compare,CaptureSites& out){
 out={};
 // Match the producer and the later quality update separately. A window
 // resize calls add_impl again. No delegate layout, mutex or vsync hook.
 enum Slot {Create,Add,Rate,Apply,Count};
 Definition sites[Count]{};unsigned counts[Count]{};
 metadata.visit_definitions([&](const char* name,Definition d){
  if(d.kind!=2||strncmp(name,"_R",2)||!strstr(name,"15engine_platform"))return;
  Slot role=Count;
  if(strstr(name,"16pass_blur_window")&&strstr(name,"14PassBlurWindow")){
   if(strstr(name,"8add_impl"))role=Create;
   else if(strstr(name,"3add"))role=Add;
   else if(strstr(name,"18apply_enhance_flag"))role=Apply;
  }else if(strstr(name,"22PlatformMessageHandler")&&strstr(name,"18pass_blur_set_rate"))role=Rate;
  if(role!=Count){sites[role]=d;++counts[role];}
 });
 const unsigned char* code[Count]{};
 for(unsigned j=0;j<Count;++j){
  const auto& d=sites[j];
  if(counts[j]!=1||d.size<20||d.size>16384||d.size%4||!compare(elf,d.address,d.size))return false;
  code[j]=elf.code(d.address,d.size);if(!code[j])return false;
 }
 auto calls=[&](Slot from,Slot to){
  unsigned hits=0;
  for(size_t off=0;off<sites[from].size;off+=4){
   const uint32_t ins=word(code[from]+off);
   if(ins>>26==0x25&&home_engine::destination(ins,sites[from].address+off)==int64_t(sites[to].address))++hits;
  }
  return hits==1;
 };
 if(!calls(Add,Create)||!calls(Rate,Apply))return false;
 // add_impl(&mut window) retains x0 in x19, loads the float passed in
 // s0 and the rate flags forwarded in w2. Validate both field consumers.
 const auto field=[&](Slot role,uint32_t opcode){
  unsigned found=0;
  for(size_t off=0;off<sites[role].size;off+=4){
   const auto ins=word(code[role]+off);
   if((ins&0xffc003ff)!=opcode)continue;
   if(found)return 0u;
   found=4*((ins>>10)&4095u);
  }
  return found;
 };
 bool owner=false,forward=false,rateMask=false,rateStore=false;
 const auto scale=field(Create,0xbd400268u),flags=field(Create,0xb9400262u);
 if(scale<64||scale>512||flags!=scale+4||field(Apply,0xb9400002u)!=flags)return false;
 for(size_t off=0;off<sites[Create].size;off+=4){
  const auto ins=word(code[Create]+off);
  if(off<96&&ins==0xaa0003f3)owner=true;
  if(ins==0x1e204100u)forward=true; // fmov s0, s8
 }
 for(size_t off=0;off<sites[Rate].size;off+=4){
  const auto ins=word(code[Rate]+off);
  if((ins&0xfffffc00u)==0x121b6800u)rateMask=true; // and wD,wN,#0xffffffe0
  if((ins&0xffc00000u)==0xb9000000u&&4*((ins>>10)&4095u)==flags&&rateMask)rateStore=true;
 }
 if(!owner||!forward||!rateStore)return false;
 out={sites[Create].address,sites[Apply].address,scale,flags};
 return true;
}
}
