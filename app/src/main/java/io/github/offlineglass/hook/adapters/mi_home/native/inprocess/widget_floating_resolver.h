#pragma once
#include "../payload/widget_floating_sites.h"
#include "engine_resolver.h"

namespace home_widget_floating {
template<class Compare>
bool resolve(const home_engine::Elf& elf,const home_engine::Elf& metadata,Compare&& verify,HomeWidgetFloatingSites& out){
 const char* owners[]={"SfAnimIconCapture.buildLayersFromWidgetSnapshot","SfWindowAnimImplementor.prepareIconLayers"};
 const char* plain="IconCaptureUtil.fromImage";
 const char* fill="IconCaptureUtil.fromImageWithRoundCornerFill";
 const char* snapshot="WidgetSnapshotManager.getSnapshot";
 const char* clone="Image.clone";
 const char* top="BitmapUtils.fillTopEdge";
 const char* bottom="BitmapUtils.fillBottomEdge";
 std::unordered_map<std::string,home_engine::Definition> defs;
 if(!metadata.definitions({owners[0],owners[1],plain,fill,snapshot,clone,top,bottom},defs)||defs.size()!=8)return false;
 for(const auto& entry:defs)
  if(entry.second.kind!=2||entry.second.size<16||entry.second.size>8192)return false;
 auto w=[&](uint64_t address){uint32_t word=0;if(auto* code=elf.code(address,4))memcpy(&word,code,4);return word;};
 auto calls=[&](const char* owner,const char* target){
  const auto body=defs.at(owner);
  uint64_t found=0;
  for(uint64_t p=body.address;p+4<=body.address+body.size;p+=4){
   const uint32_t op=w(p);
   if((op&0xfc000000)!=0x94000000||home_engine::destination(op,p)!=int64_t(defs.at(target).address))continue;
   if(found||!verify(elf,p,4))return uint64_t(0);
   found=p;
  }
  return found;
 };
 HomeWidgetFloatingSites next{};
 next.fill=defs.at(fill).address;next.plain=defs.at(plain).address;
 if(w(next.fill)!=0xa9bf79fd||w(next.plain)!=0xa9bf79fd||!verify(elf,next.fill,16)||
    !verify(elf,next.plain,16)||!calls(fill,top)||!calls(fill,bottom))return false;
 for(unsigned i=0;i<2;++i){
  const auto plain_call=calls(owners[i],plain),fill_call=calls(owners[i],fill),source=calls(owners[i],snapshot);
  if(!plain_call||!fill_call||!source||source>=plain_call||source>=fill_call||
     !verify(elf,plain_call-8,16)||!verify(elf,fill_call-8,16))return false;
  const auto add=w(plain_call-8),load=w(plain_call-4);
  if((add&0xffc003ff)!=0x91400364||(load&0xffc003ff)!=0xf9400084||
     (w(fill_call-8)&0xffc003ff)!=0x91400364||(w(fill_call-4)&0xffc003ff)!=0xf9400084||
     w(plain_call+4)!=0xaa0003e1||w(fill_call+4)!=0xaa0003e1)return false;
  next.plain_args[i]=((add>>10)&4095)*4096+((load>>10)&4095)*8;
  next.caller[i]=fill_call+4;
  if(i==1){
   // This async frame spills the returned image before checking for null.
   // Hook only the relocatable first spill-address instruction after the call.
   if(w(source+4)!=0x928023f1||w(source+8)!=0xf8316ba0||w(source+12)!=0x6b16001f||
      !verify(elf,source,20))return false;
   next.widget_return=source+4;
  }
 }
 if(!calls(owners[0],clone))return false;
 const auto image=defs.at(clone).address;
 const auto peer=w(image+24),width=w(image+36),height=w(image+44),allocation=w(image+52);
 if((peer&0xffe00fff)!=0xb8400020||(width&0xffe00fff)!=0xf8400022||
    (height&0xffe00fff)!=0xf8400023||(allocation&0xfc000000)!=0x94000000||
    !verify(elf,image+24,36))return false;
 const auto target=home_engine::destination(allocation,image+52);
 if(target<=0||!verify(elf,target,12))return false;
 const auto low=w(target),high=w(target+4);
 if((low&0xffe0001f)!=0xd2800002||(high&0xffe0001f)!=0xf2a00002)return false;
 next.image_class=((((low>>5)&65535)|(((high>>5)&65535)<<16))>>12)&0xfffff;
 next.image_peer=(peer>>12)&511;
 next.image_width=(width>>12)&511;next.image_height=(height>>12)&511;
 if(!next.image_class||next.image_width!=next.image_peer+8||next.image_height!=next.image_width+8)return false;
 out=next;return true;
}
}
