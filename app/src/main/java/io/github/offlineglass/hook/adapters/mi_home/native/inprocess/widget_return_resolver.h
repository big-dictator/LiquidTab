#pragma once
#include "../payload/widget_return_contract.h"
#include "engine_resolver.h"

namespace home_widget_return {
template<class Compare>
uintptr_t dart_site(const home_engine::Elf& elf,const home_engine::Elf& metadata,Compare&& verify){
 using home_engine::Definition;
 const char* capture="captureMamlHeroSourceSync";
 const char* bytes="MamlHeroRuntime.getUsableSnapshotBytes";
 const char* hero="buildMamlHero";
 const char* direction="HeroFlightDirection._enumToString";
 std::unordered_map<std::string,Definition> defs;
 if(!metadata.definitions({capture,bytes,hero,direction},defs)||defs.size()!=4)return 0;
 const auto& c=defs.at(capture);const auto& b=defs.at(bytes);
 const auto& h=defs.at(hero);const auto& d=defs.at(direction);
 if(c.kind!=2||b.kind!=2||h.kind!=2||d.kind!=2||!verify(elf,h.address,16)||!verify(elf,d.address,24))return 0;
 auto w=[&](uint64_t pc){const auto* code=elf.code(pc,4);uint32_t v=0;if(code)memcpy(&v,code,4);return v;};
 auto calls=[&](uint64_t pc,uint64_t target){
  auto op=w(pc);return (op&0xfc000000)==0x94000000&&home_engine::destination(op,pc)==int64_t(target);
 };
 // Each generated shuttle creates its context, stores the HeroFlightDirection,
 // then branches to capture and caches the image and bytes in that same context.
 const auto* text=elf.named(".text");
 if(!text||text->size>64*1024*1024)return 0;
 const auto* code=elf.code(text->address,text->size);if(!code)return 0;
 uintptr_t site=0;
 for(uint64_t offset=0;offset+4<=text->size;offset+=4){
  uint32_t op;memcpy(&op,code+offset,4);
  if((op&0xfc000000)!=0x94000000)continue;
  const uint64_t pc=text->address+offset;
  if(home_engine::destination(op,pc)!=int64_t(c.address))continue;
  bool caches=false;
  for(unsigned step=1;step<=32;++step)caches|=calls(pc+step*4,b.address);
  if(!caches)continue;
  const uint64_t boundary=pc>2048?pc-2048:0;
  for(uint64_t p=pc-32;p>=boundary&&p>32;p-=4){
   if(w(p)!=0xb840f040||w(p+4)!=0x8b1c8000||w(p-4)!=0xf85f03a2)continue;
   if(w(p+16)!=0x6b10001f||w(p+28)!=0x9a910201||w(p+36)!=0xb8013041)continue;
   if(!verify(elf,p-4,44)||!verify(elf,pc,8)||site)return 0;
   site=p+8; // x0 is the decompressed enum. Replay the displaced pool load.
  }
 }
 return site;
}
template<class Compare>
uintptr_t prepare_site(const home_engine::Elf& elf,const home_engine::Elf& metadata,Compare&& verify){
 const char* owner="MamlWidgetGetxController.prepareLaunchSnapshot";
 const char* cache="WidgetSnapshotManager.prepareSnapshot";
 const char* capture="RenderRepaintBoundary.toImage";
 const char* scene="OffsetLayer.toImage";
 std::unordered_map<std::string,home_engine::Definition> defs;
 if(!metadata.definitions({owner,cache,capture,scene},defs)||defs.size()!=4)return 0;
 for(const auto& item:defs)if(item.second.kind!=2||item.second.size>4096||!item.second.size)return 0;
 // The widget controller awaits this exact cache producer before launch.
 // The cache producer submits a RepaintBoundary scene asynchronously.
 auto w=[&](uint64_t pc){
  const auto* code=elf.code(pc,4);uint32_t value=0;if(code)memcpy(&value,code,4);return value;
 };
 auto find_call=[&](const char* caller,const char* callee){
  const auto function=defs.at(caller);
  uint64_t call=0;
  for(uint64_t pc=function.address;pc+4<=function.address+function.size;pc+=4){
   const auto op=w(pc);
   if((op&0xfc000000)!=0x94000000||home_engine::destination(op,pc)!=int64_t(defs.at(callee).address))continue;
   if(call||!verify(elf,pc,4))return uint64_t(0);
   call=pc;
  }
  return call;
 };
 const auto call=find_call(cache,capture);
 if(!find_call(owner,cache)||!find_call(capture,scene)||!call||!verify(elf,call-16,24))return 0;
 // RepaintBoundary receiver restored into x1 and DPR passed as d0. Use the
 // relocatable descriptor load immediately before BL, preserving Dart's LR.
 if((w(call-16)&0xffe00fff)!=0xf84003a1||w(call-12)!=0x4ea11c20||
    (w(call-8)&0xffc003ff)!=0x91400364||(w(call-4)&0xffc003ff)!=0xf9400084||
    w(call+4)!=0xaa0003e1)return 0;
 return call-4;
}
template<class Compare>
bool engine_sites(const home_engine::Elf& elf,const home_engine::Elf& metadata,Compare&& verify,HomeWidgetReturnSites& out){
 const char* make="_ZN8impeller15DlImageImpeller4MakeENSt3_fl10shared_ptrINS_7TextureEEEN7flutter7DlImage13OwningContextE";
 const char* filter="_ZN8impeller16DlDispatcherBase14setImageFilterEPKN7flutter13DlImageFilterE";
 const char* texture="_ZNK8impeller15DlImageImpeller16impeller_textureEv";
 const char* deferred="_ZNK7flutter26DlDeferredImageGPUImpeller16impeller_textureEv";
 const char* color="_ZN8impeller16DlDispatcherBase8setColorEN7flutter7DlColorE";
 const char* color_filter="_ZN8impeller16DlDispatcherBase14setColorFilterEPKN7flutter13DlColorFilterE";
 const char* blend="_ZN8impeller16DlDispatcherBase12setBlendModeENS_9BlendModeE";
 const char* dispatch="_ZNK7flutter15DrawImageRectOp8dispatchERNS_12DlOpReceiverE";
 std::unordered_map<std::string,home_engine::Definition> defs;
 if(!metadata.definitions({make,filter,texture,deferred,color,color_filter,blend,dispatch},defs)||defs.size()!=8)return false;
 const auto& m=defs.at(make);const auto& f=defs.at(filter);
 if(m.kind!=2||f.kind!=2||m.size<80||m.size>512||f.size!=8||
    !verify(elf,m.address,m.size)||!verify(elf,f.address,8))return false;
 auto w=[&](uint64_t pc){uint32_t v;memcpy(&v,elf.code(pc,4),4);return v;};
 // The native bridge consumes the shared texture and writes an intrusive image
 // into its explicit result slot. Do not call a differently lowered ABI.
 if(w(m.address+12)!=0xf9400036||w(m.address+16)!=0xaa0003f3)return false;
 unsigned transfer=0,output=0;
 for(uint64_t p=m.address;p+4<=m.address+m.size;p+=4){
  transfer+=w(p)==0xa9007ebf;output+=w(p)==0xf9000260;
 }
 const uint32_t store=w(f.address);
 if(transfer!=1||output!=1||(store&0xffc003ff)!=0xf9000001||w(f.address+4)!=0xd65f03c0)return false;
 const auto& t=defs.at(texture);const auto& d=defs.at(deferred);
 if(t.kind!=2||d.kind!=2||t.size<16||d.size<16||
    !verify(elf,t.address,t.size)||!verify(elf,d.address,d.size))return false;
 const auto& c=defs.at(color);const auto& cf=defs.at(color_filter);const auto& bm=defs.at(blend);
 if(c.size!=16||cf.size!=8||bm.size!=8||!verify(elf,c.address,16)||!verify(elf,cf.address,8)||!verify(elf,bm.address,8))return false;
 if(w(c.address)!=0x3dc00020||w(c.address+4)!=0x6e002000||(w(c.address+8)&0xffe00fff)!=0x3c800000||
    (w(cf.address)&0xffc003ff)!=0xf9000001||(w(bm.address)&0xffc003ff)!=0x39000001)return false;
 const auto& draw=defs.at(dispatch);
 if(draw.size<64||draw.size>256||!verify(elf,draw.address,draw.size))return false;
 unsigned disposal=0;
 for(uint64_t pc=draw.address;pc+32<=draw.address+draw.size;pc+=4){
  if(w(pc)==0x91002261&&w(pc+4)==0x12800000&&w(pc+12)==0x7100041f&&
     w(pc+28)==0xf9400908)++disposal;
 }
 if(disposal!=1)return false;
 out.alpha_offset=((w(c.address+8)>>12)&511)+12;
 out.color_filter_offset=((w(cf.address)>>10)&4095)*8;
 out.blend_offset=(w(bm.address)>>10)&4095;
 out.make_image=m.address;
 out.impeller_texture=t.address;out.deferred_texture=d.address;
 out.image_filter_offset=((store>>10)&4095)*8;
 return out.image_filter_offset>0;
}
}
