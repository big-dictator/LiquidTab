#pragma once
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <algorithm>
#include <string>
#include <vector>
#include <unordered_map>
#include <unordered_set>
extern "C" {
#include "xz/xz.h"
}
#include "engine_contract.generated.h"
#include "dock_app_image.h"
namespace home_engine {
struct Header{unsigned char ident[16];uint16_t type,machine;uint32_t version;uint64_t entry,phoff,shoff;uint32_t flags;uint16_t ehsize,phsize,phnum,shsize,shnum,shstr;};
struct Section{uint32_t name,type;uint64_t flags,address,offset,size;uint32_t link,info;uint64_t align,entsize;};
struct Symbol{uint32_t name;unsigned char info,other;uint16_t section;uint64_t address,size;};
static_assert(sizeof(Header)==64&&sizeof(Section)==64&&sizeof(Symbol)==24);
struct Definition{uint64_t address,size;unsigned kind;};
struct Binding{uint64_t address=0,window=0,limit=0;std::vector<unsigned char> bytes;bool validation=false,field=false;};
static std::string canonical(const char*raw){
 std::string n=raw;
 for(size_t i=0;i<n.size();i++)if(n[i]>='0'&&n[i]<='9'){
  size_t end=i;while(end<n.size()&&n[end]>='0'&&n[end]<='9')++end;
  if(end+2<n.size()&&n[end]=='$'&&n[end+1]=='_'&&n[end+2]>='0'&&n[end+2]<='9'){
   end+=2;while(end<n.size()&&n[end]>='0'&&n[end]<='9')++end;n.replace(i,end-i,"{lambda}");i+=7;
  }
 }return n;
}
class Elf {
 const std::vector<unsigned char>*data_;Header header_{};std::vector<Section>sections_;
 public:
 bool bytes(uint64_t at,uint64_t n)const{return at<=data_->size()&&n<=data_->size()-at;}
 const unsigned char*at(uint64_t offset)const{return data_->data()+offset;}
 bool open(const std::vector<unsigned char>&data){
  data_=&data;if(data.size()<sizeof(Header))return false;memcpy(&header_,data.data(),64);
  if(memcmp(header_.ident,"\177ELF\2\1",6)||header_.machine!=183||header_.shsize!=64||!header_.shnum||header_.shstr>=header_.shnum||!bytes(header_.shoff,uint64_t(header_.shnum)*64))return false;
  sections_.resize(header_.shnum);memcpy(sections_.data(),at(header_.shoff),sections_.size()*64);return true;
 }
 const char*string(const Section&s,uint64_t offset)const{
  if(offset>=s.size||!bytes(s.offset,s.size))return nullptr;
  auto*p=reinterpret_cast<const char*>(at(s.offset+offset));return memchr(p,0,s.size-offset)?p:nullptr;
 }
 const Section*named(const char*name)const{
  const auto&names=sections_[header_.shstr];for(const auto&s:sections_){auto*n=string(names,s.name);if(n&&!strcmp(n,name))return &s;}return nullptr;
 }
 const unsigned char*code(uint64_t pc,size_t size)const{
  const unsigned char*result=nullptr;unsigned hits=0;
  for(const auto&s:sections_)if(s.type==1&&(s.flags&4)&&pc>=s.address&&size<=s.size&&pc-s.address<=s.size-size&&bytes(s.offset+pc-s.address,size)){result=at(s.offset+pc-s.address);++hits;}
  return hits==1?result:nullptr;
 }
 const unsigned char*data(uint64_t address,size_t size)const{
  for(const auto& s:sections_)if(s.type==1&&(s.flags&2)&&!(s.flags&4)&&
     address>=s.address&&size<=s.size&&address-s.address<=s.size-size&&
     bytes(s.offset+address-s.address,size))return at(s.offset+address-s.address);
  return nullptr;
 }
 template<class Visitor> void visit_definitions(Visitor&& visit)const{
  for(const auto&s:sections_){if(s.type!=2||s.entsize!=24||s.link>=sections_.size()||s.size%24||!bytes(s.offset,s.size))continue;
   for(uint64_t offset=0;offset<s.size;offset+=24){Symbol symbol{};memcpy(&symbol,at(s.offset+offset),24);if(!symbol.section||!symbol.size)continue;
    auto*raw=string(sections_[s.link],symbol.name);if(raw)visit(raw,Definition{symbol.address,symbol.size,unsigned(symbol.info&15)});
   }
  }
 }
 bool definitions(const std::unordered_set<std::string>&needed,std::unordered_map<std::string,Definition>&out)const{
  std::unordered_set<std::string>ambiguous;
  visit_definitions([&](const char*raw,Definition definition){
   auto n=canonical(raw);if(needed.count(n)&&!out.emplace(n,definition).second)ambiguous.insert(n);
  });
  for(const auto&n:ambiguous)out.erase(n);return true;
 }
};
static int64_t destination(uint32_t w,uint64_t pc){int64_t n=w&0x3ffffff;if(n&(1<<25))n-=1<<26;return pc+n*4;}
class Resolver {
 public:
 // The native tint builder copies this vector unchanged into the glass
 // tint parameters. Require the unique checked copy, not a struct offset.
 static Binding resolve_widget_tint(const Elf& elf,const Definition& owner){
  if(owner.kind!=2||owner.size>1024||!elf.code(owner.address,owner.size))return {};
  Binding result;unsigned matches=0;
  for(uint64_t pc=owner.address;pc+24<=owner.address+owner.size;pc+=4){
   const auto*code=elf.code(pc,24);if(!code)return {};
   uint32_t words[6];memcpy(words,code,sizeof(words));
   if((words[0]&~(127u<<15))!=0xa9402428||words[1]!=0xcb080129||
      words[2]!=0xf100353f||words[3]!=0x54000063||
      words[4]!=0x3dc00100||words[5]!=0x3d800400)continue;
   unsigned offset=((words[0]>>15)&127)*8;
   if(offset<40||offset>512)return {};
   ++matches;result.address=offset;result.window=pc;result.bytes.assign(code,code+24);
  }
  return matches==1?result:Binding{};
 }
 Binding widget_tint;
 struct WidgetGeometry {uint64_t vtable=0,slot=0,method=0;} widget_ellipse,widget_rect;
 struct FolderClips {uint64_t id_offset=0,round_rect=0,superellipse=0;} folder_clips;
 std::vector<Binding>bindings;
 std::string error;
 bool can_patch(uint64_t offset,bool replay)const{
  if(offset&&(offset==folder_clips.round_rect||offset==folder_clips.superellipse))return replay;
  for(unsigned i=0;i<bindings.size();i++){
   const auto&b=bindings[i];const auto&r=engine_contracts[i];
   if(b.address!=offset||b.field||b.validation||r.kind!=2||b.bytes.empty())continue;
   if(!replay)return true;
   size_t skip=b.address-b.window;if(skip+4>b.bytes.size())return false;
   uint32_t w;memcpy(&w,b.bytes.data()+skip,4);
   // A one-word trampoline cannot replay a PC-relative instruction unchanged.
   if((w&0x7c000000)==0x14000000||(w&0xff000010)==0x54000000||
      (w&0x7e000000)==0x34000000||(w&0x7e000000)==0x36000000||
      (w&0x1f000000)==0x10000000||(w&0x3b000000)==0x18000000)return false;
   return true;
  }return false;
 }
 bool prepare(const char*path){
  bindings.clear();error.clear();
  home_dock_app::ImageFile image;
  std::vector<unsigned char>file;
  std::string reason;
  if(!image.load(path,file,reason)){error="engine image: "+reason;return false;}
  return prepare_bytes(file);
 }
 bool prepare_bytes(const std::vector<unsigned char>&file){
  bindings.clear();widget_tint={};widget_ellipse={};widget_rect={};folder_clips={};error.clear();std::vector<Binding>resolved;Elf elf;if(!elf.open(file)){error="engine ELF structure rejected";return false;}
  auto*debug=elf.named(".gnu_debugdata");if(!debug||!elf.bytes(debug->offset,debug->size)){error="semantic engine metadata missing";return false;}
  std::vector<unsigned char>unpacked(16*1024*1024);xz_crc32_init();xz_crc64_init();auto*decoder=xz_dec_init(XZ_DYNALLOC,16*1024*1024);
  if(!decoder){error="semantic decoder allocation failed";return false;}
  xz_buf buffer{};buffer.in=elf.at(debug->offset);buffer.in_size=debug->size;buffer.out=unpacked.data();buffer.out_size=unpacked.size();
  auto result=xz_dec_run(decoder,&buffer);xz_dec_end(decoder);
  if(result!=XZ_STREAM_END||buffer.in_pos!=buffer.in_size||!buffer.out_pos){error="semantic engine metadata decode rejected";return false;}unpacked.resize(buffer.out_pos);
  Elf metadata;if(!metadata.open(unpacked)){error="semantic engine ELF rejected";return false;}
  std::unordered_set<std::string>needed;
  for(const auto&r:engine_contracts){needed.insert(r.semantic);for(unsigned j=0;j<r.calls;j++)needed.insert(r.relations[j].semantic);}
  constexpr char tint_owner[]="_ZN8impeller12_GLOBAL__N_120BuildGlassTintConfigEPKN7flutter18DlGlassImageFilterE";
  constexpr char ellipse_owner[]="_ZTVN8impeller15EllipseGeometryE";
  constexpr char ellipse_mesh[]="_ZNK8impeller15EllipseGeometry17GetPositionBufferERKNS_14ContentContextERKNS_6EntityERNS_10RenderPassE";
  constexpr char rect_owner[]="_ZTVN8impeller16FillRectGeometryE";
  constexpr char rect_mesh[]="_ZNK8impeller16FillRectGeometry17GetPositionBufferERKNS_14ContentContextERKNS_6EntityERNS_10RenderPassE";
  constexpr char assign_old[]="_ZN7flutter5Layer14AssignOldLayerEPS0_";
  constexpr char is_replacing[]="_ZNK7flutter5Layer11IsReplacingEPNS_11DiffContextEPKS0_";
  constexpr char round_clip[]="_ZNK7flutter14ClipRRectLayer9ApplyClipERNS_15LayerStateStack14MutatorContextE";
  constexpr char super_clip[]="_ZNK7flutter22ClipRSuperellipseLayer9ApplyClipERNS_15LayerStateStack14MutatorContextE";
  needed.insert(tint_owner);
  needed.insert(ellipse_owner);
  needed.insert(ellipse_mesh);
  needed.insert(rect_owner);
  needed.insert(rect_mesh);
  needed.insert(assign_old);
  needed.insert(is_replacing);
  needed.insert(round_clip);
  needed.insert(super_clip);
  std::unordered_map<std::string,Definition>definitions;metadata.definitions(needed,definitions);
  auto instructions=[&](const char* name,uint32_t* words,size_t size)->uint64_t{
   const auto it=definitions.find(name);
   if(it==definitions.end()||it->second.kind!=2||it->second.size<size)return 0;
   const auto address=it->second.address;
   const auto* code=elf.code(address,size);
   if(!code)return 0;
   memcpy(words,code,size);
   return address;
  };
  uint32_t assign[3],replacing[5];
  if(instructions(assign_old,assign,sizeof(assign))&&instructions(is_replacing,replacing,sizeof(replacing))){
   // AssignOldLayer copies the retained identity; IsReplacing compares the
   // same field. All four accesses must agree before any layer is inspected.
   constexpr uint32_t access_mask=0xffc003ff;
   const uint32_t slot=assign[0]&~access_mask;
   if(slot&&assign[0]==(0xf9400028|slot)&&assign[1]==(0xf9000008|slot)&&assign[2]==0xd65f03c0&&
      replacing[0]==(0xf9400008|slot)&&replacing[1]==(0xf9400049|slot)&&
      replacing[2]==0xeb09011f&&replacing[3]==0x1a9f17e0&&replacing[4]==0xd65f03c0){
    const uint32_t round_entry[]={0xaa0003e8,0xbc45cd00,0xb9403109,0x2d408502,0x1e212000,0xbd400d00};
    const uint32_t super_entry[]={0xf81c0ffe,0xa9015ff8,0xa90257f6,0xa9034ff4,0xaa0003f4,0xf9400020};
    uint32_t words[6];
    const auto round= instructions(round_clip,words,sizeof(words));
    if(round&&!memcmp(words,round_entry,sizeof(words)))folder_clips.round_rect=round;
    const auto super= instructions(super_clip,words,sizeof(words));
    if(super&&!memcmp(words,super_entry,sizeof(words)))folder_clips.superellipse=super;
    folder_clips.id_offset=(slot>>10)*sizeof(uint64_t);
   }
  }
  if(auto tint=definitions.find(tint_owner);tint!=definitions.end())
   widget_tint=resolve_widget_tint(elf,tint->second);
  auto geometry=[&](const char* owner,const char* producer)->WidgetGeometry{
   const auto type=definitions.find(owner),mesh=definitions.find(producer);
   if(type==definitions.end()||mesh==definitions.end()||type->second.kind!=1||
      type->second.size!=24*sizeof(uint64_t)||mesh->second.kind!=2||!elf.code(mesh->second.address,4))return {};
   const auto base=type->second.address;
   if(const auto* bytes=elf.data(base,type->second.size)){
    uint64_t slots[24];memcpy(slots,bytes,sizeof(slots));
    if(!slots[0]&&!slots[1]&&slots[4]==mesh->second.address)
     return {base+16,base+32,mesh->second.address};
   }
   return {};
  };
  widget_ellipse=geometry(ellipse_owner,ellipse_mesh);
  widget_rect=geometry(rect_owner,rect_mesh);
  for(const auto&r:engine_contracts){
   auto found=definitions.find(r.semantic);if(found==definitions.end()||found->second.kind!=r.kind){error=std::string("semantic owner missing/ambiguous: ")+r.role;return false;}
   const auto&d=found->second;Binding b;b.validation=r.validation;b.field=r.field_scale>=0;
   if(r.kind==1){if(d.size!=r.symbol_size||r.offset>=d.size){error=std::string("vtable ABI changed: ")+r.role;return false;}b.address=d.address+r.offset;resolved.push_back(b);continue;}
   if(d.size>1024*1024||!elf.code(d.address,d.size)){error=std::string("engine executable ownership rejected: ")+r.role;return false;}
   unsigned hits=0;size_t n=r.count*4;
   for(uint64_t pc=d.address;pc+n<=d.address+d.size;pc+=4){
    if(r.entry&&pc!=d.address)break;auto*data=elf.code(pc,n);if(!data)break;bool match=true;
    for(unsigned j=0;j<r.count;j++){uint32_t word;memcpy(&word,data+j*4,4);if((word&r.masks[j])!=(r.words[j]&r.masks[j])){match=false;break;}}
    if(!match)continue;
    for(unsigned j=0;j<r.calls;j++){const auto&relation=r.relations[j];auto target=definitions.find(relation.semantic);uint32_t word;memcpy(&word,data+relation.word*4,4);
     if(target==definitions.end()||destination(word,pc+relation.word*4)!=int64_t(target->second.address+relation.offset)){match=false;break;}}
    if(match){++hits;b.address=r.validation?d.address:pc+r.target_in_window;if(b.field){uint32_t word;memcpy(&word,data,4);b.address=((word>>10)&4095)<<r.field_scale;if(!b.address||b.address>8192){error=std::string("native field range rejected: ")+r.role;return false;}}b.window=pc;b.limit=d.address+d.size;b.bytes.assign(data,data+n);}
   }
   // A field-layout probe may appear twice inside ONE unique semantic owner;
   // it is never used as a hook/call location. Both occurrences prove the same
   // ABI. Executable locations always require exactly one full match.
   if((!r.validation&&hits!=1)||(r.validation&&!hits)){error=std::string("engine structure missing/ambiguous: ")+r.role+" matches="+std::to_string(hits);return false;}
   resolved.push_back(std::move(b));
  }
  uint64_t shape_write=0,shape_read=0;
  for(unsigned i=0;i<resolved.size();i++){
   if(!strcmp(engine_contracts[i].role,"kNativeMaterialHasShape"))shape_write=resolved[i].address;
   if(!strcmp(engine_contracts[i].role,"kNativeMaterialHasShapeRead"))shape_read=resolved[i].address;
  }
  if(!shape_write||shape_write!=shape_read){error="native Canvas field read/write relationship rejected";return false;}
  bindings=std::move(resolved);return true;
 }
};
}
