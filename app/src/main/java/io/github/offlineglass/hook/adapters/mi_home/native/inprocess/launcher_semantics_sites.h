#pragma once
#include "dock_app_geometry.h"
#include "source_quality.generated.h"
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
 enum Slot {Vsync,Add,Readd,Lookup,Unlock,Count};
 struct Rule {const char* scope;const char* owner;const char* action;const unsigned char* prefix;};
 const Rule rules[Count]={
  {"15engine_platform","14WindowDelegate","8on_vsync",kQualityVsyncBytes},
  {"16pass_blur_window","14PassBlurWindow","8add_impl",kRustQualityAddBytes},
  {"16pass_blur_window","14PassBlurWindow","13readd_if_need",kRustQualityReaddBytes},
  {"7HashMap","14PassBlurWindow","7get_mutj",kQualityGetWindowBytes},
  {"11parking_lot","8RawMutex","11unlock_slow",kQualityUnlockBytes},
 };
 Definition sites[Count]{};
 unsigned counts[Count]{};
 metadata.visit_definitions([&](const char* name,Definition definition){
  if(definition.kind!=2||strncmp(name,"_R",2))return;
  for(unsigned index=0;index<Count;index++){
   const auto& rule=rules[index];
   if(strstr(name,rule.scope)&&strstr(name,rule.owner)&&strstr(name,rule.action)){
    sites[index]=definition;++counts[index];
   }
  }
 });
 for(unsigned index=0;index<Count;index++){
  const auto& site=sites[index];
  if(counts[index]!=1||site.size<24||site.size>16384||site.size%4)return false;
  const auto*entry=elf.code(site.address,site.size);
  if(!entry||!compare(elf,site.address,24))return false;
  if(index!=Readd&&memcmp(entry,rules[index].prefix,24))return false;
 }
 const auto readd=sites[Readd].address;
 const auto* prefix=elf.code(readd,24);
 const auto first=word(prefix),branch=word(prefix+4);
 if((first&0xffc003ff)!=0x39400008||(branch&0xfff8001f)!=0x36000008||
    memcmp(prefix+8,kRustQualityReaddBytes+8,12))return false;
 const auto immediate=(branch>>5)&0x3fff;
 const auto done=readd+4+4*(int(immediate)-(immediate&0x2000?0x4000:0));
 const auto* ret=elf.code(done,4);
 const auto mark=(first>>10)&4095;
 if(done<readd+24||done>=readd+sites[Readd].size||!ret||word(ret)!=0xd65f03c0||
    !compare(elf,done,4)||!mark)return false;
 const auto find_field=[&](uint32_t shape)->uint32_t{
  const auto& owner=sites[Add];
  const auto* body=elf.code(owner.address,owner.size);
  uint32_t found=0;
  for(size_t off=0;off<owner.size;off+=4){
   const auto instruction=word(body+off);
   if((instruction&0xffc003ff)!=shape)continue;
   if(found||!compare(elf,owner.address+off,4))return 0;
   found=(instruction>>10)&4095;
  }
  return found;
 };
 const unsigned scale=4*find_field(0xbd400268u),flags=4*find_field(0xb9400262u);
 if(scale<64||scale>512||flags!=scale+4||mark<=flags||mark-flags>32||
    find_field(0x39000260u)!=mark)return false;
 out={sites[Vsync].address,sites[Add].address,readd,sites[Lookup].address,sites[Unlock].address,scale,flags,mark};
 return true;
}
}
