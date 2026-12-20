#pragma once
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <algorithm>
#include <initializer_list>
#include <string>
#include <vector>
#include <unordered_map>
#include <unordered_set>
extern "C" {
#include "xz/xz.h"
}
#include "engine_contract.generated.h"
#include "dock_app_image.h"
#include "home_filter_layout.h"
namespace home_engine {
struct Header{unsigned char ident[16];uint16_t type,machine;uint32_t version;uint64_t entry,phoff,shoff;uint32_t flags;uint16_t ehsize,phsize,phnum,shsize,shnum,shstr;};
struct Section{uint32_t name,type;uint64_t flags,address,offset,size;uint32_t link,info;uint64_t align,entsize;};
struct Symbol{uint32_t name;unsigned char info,other;uint16_t section;uint64_t address,size;};
static_assert(sizeof(Header)==64&&sizeof(Section)==64&&sizeof(Symbol)==24);
struct Definition{uint64_t address,size;unsigned kind;};
struct Binding{uint64_t address=0,window=0,limit=0;std::vector<unsigned char> bytes;bool validation=false,field=false;};
struct NativeContour {
 Binding polygon,release_path,init_path,destroy_geometry,path_source;
 uint64_t table=0;
};
static constexpr char contour_polygon[]="_ZN6SkPath7PolygonE6SkSpanIK7SkPointEb14SkPathFillTypeb";
static constexpr char contour_polygon_builder[]="_ZN13SkPathBuilder10addPolygonE6SkSpanIK7SkPointEb";
static constexpr char contour_polygon_detach[]="_ZN13SkPathBuilder6detachEPK8SkMatrix";
static constexpr char contour_release[]="_ZN6SkPathD2Ev";
static constexpr char contour_init[]="_ZN7flutter6DlPathC2ERK6SkPath";
static constexpr char contour_destroy[]="_ZN8impeller16FillPathGeometryD2Ev";
static constexpr char contour_geometry[]="_ZTVN8impeller16FillPathGeometryE";
static constexpr char contour_source[]="_ZNK8impeller16FillPathGeometry9GetSourceEv";
static constexpr char contour_dispatch[]="_ZN8impeller16DlDispatcherBase8clipPathERKN7flutter6DlPathENS1_8DlClipOpEb";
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
 template<class Visitor> void visit_definitions(Visitor&& visit,bool include_dynamic=false)const{
  for(const auto&s:sections_){if((s.type!=2&&!(include_dynamic&&s.type==11))||
      s.entsize!=24||s.link>=sections_.size()||s.size%24||!bytes(s.offset,s.size))continue;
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
// Some ROM images keep symbols in the ELF itself, and some move them to
// mini debug info. Both describe the same image. Conflicting definitions
// are discarded before any instruction or vtable can be bound.
static const char* engine_metadata(const Elf& elf,const std::unordered_set<std::string>& needed,
                                  std::unordered_map<std::string,Definition>& definitions){
 std::unordered_set<std::string> ambiguous;
 auto consume=[&](const char* raw,Definition definition){
  auto name=canonical(raw);
  if(!needed.count(name))return;
  auto [it,inserted]=definitions.emplace(name,definition);
  const auto& old=it->second;
  if(!inserted&&(old.address!=definition.address||old.size!=definition.size||old.kind!=definition.kind))
   ambiguous.insert(std::move(name));
 };
 elf.visit_definitions(consume,true);
 const auto* debug=elf.named(".gnu_debugdata");
 const char* warning=nullptr;
 if(debug){
  constexpr size_t limit=16*1024*1024;
  warning="mini debug metadata rejected";
  if(debug->size<=limit&&elf.bytes(debug->offset,debug->size)){
   std::vector<unsigned char> bytes(1024*1024);xz_crc32_init();xz_crc64_init();
   auto* decoder=xz_dec_init(XZ_DYNALLOC,limit);
   if(decoder){
    xz_buf buffer{};buffer.in=elf.at(debug->offset);buffer.in_size=debug->size;
    buffer.out=bytes.data();buffer.out_size=bytes.size();
    auto result=xz_dec_run(decoder,&buffer);
    while(result==XZ_OK&&buffer.out_pos==buffer.out_size&&bytes.size()<limit){
     bytes.resize(std::min(limit,bytes.size()*2));
     buffer.out=bytes.data();buffer.out_size=bytes.size();
     result=xz_dec_run(decoder,&buffer);
    }
    xz_dec_end(decoder);
    if(result==XZ_STREAM_END&&buffer.in_pos==buffer.in_size&&buffer.out_pos){
     bytes.resize(buffer.out_pos);
     Elf metadata;
     if(metadata.open(bytes)){metadata.visit_definitions(consume);warning=nullptr;}
    }
   }
  }
 }
 for(const auto& name:ambiguous)definitions.erase(name);
 return warning;
}
static int64_t destination(uint32_t w,uint64_t pc){int64_t n=w&0x3ffffff;if(n&(1<<25))n-=1<<26;return pc+n*4;}
static constexpr char clip_geometry[]="_ZN8impeller6Canvas12ClipGeometryERKNS_8GeometryENS_6Entity13ClipOperationEbb";
static constexpr char clip_geometry_with_aa[]=
 "_ZN8impeller6Canvas12ClipGeometryERKNS_8GeometryENS_6Entity13ClipOperationEbbN7flutter18DlClipCornerAaModeE";
static constexpr char superellipse_dispatch[]=
 "_ZN8impeller16DlDispatcherBase21clipRoundSuperellipseERKNS_17RoundSuperellipseEN7flutter8DlClipOpEbb";

static Binding verified_window(const Elf& elf,const Definition& owner,uint64_t address,size_t size){
 if(owner.kind!=2||address<owner.address||size>owner.size||address-owner.address>owner.size-size)return {};
 const auto* code=elf.code(address,size);if(!code)return {};
 return {address,address,owner.address+owner.size,{code,code+size}};
}

static NativeContour resolve_native_contour(const Elf& elf,
    const std::unordered_map<std::string,Definition>& definitions,const Definition* clip){
 auto find=[&](const char* name)->const Definition*{
  auto it=definitions.find(name);return it==definitions.end()?nullptr:&it->second;
 };
 auto entry=[&](const char* name,std::initializer_list<uint32_t> words)->Binding{
  const auto* owner=find(name);
  if(!owner)return {};
  auto window=verified_window(elf,*owner,owner->address,words.size()*4);
  if(window.bytes.size()!=words.size()*4||memcmp(window.bytes.data(),words.begin(),window.bytes.size()))return {};
  return window;
 };
 // These native functions have LTO-lowered entries: SkPath destination
 // is x0, SkPathD2 takes the data pointer, and Contains takes s0/s1.
 const auto* polygon=find(contour_polygon);
 const auto* builder=find(contour_polygon_builder);
 const auto* detach=find(contour_polygon_detach);
 if(!polygon||!builder||!detach||!clip||builder->kind!=2||detach->kind!=2)return {};
 auto poly=verified_window(elf,*polygon,polygon->address,0x98);
 if(!poly.address)return {};
 uint32_t word[0x98/4];memcpy(word,poly.bytes.data(),sizeof(word));
 auto calls=[](uint32_t w,uint64_t pc,uint64_t target){
  return (w>>26)==0x25&&destination(w,pc)==int64_t(target);
 };
 if(word[5]!=0xaa0003f3||word[9]!=0x910023e0||
    !calls(word[0x80/4],poly.address+0x80,builder->address)||
    word[0x84/4]!=0x910023e1||word[0x88/4]!=0xaa1303e0||word[0x8c/4]!=0xaa1f03e2||
    !calls(word[0x94/4],poly.address+0x94,detach->address))return {};
 auto release=entry(contour_release,{0xa9bf4ffe,0xb4000360,0xaa0003f3,0x12800000,0xaa1303e1});
 auto source=entry(contour_source,{0x9100c000,0xd65f03c0});
 auto destroy=entry(contour_destroy,{0xf81e0ffe,0xa9014ff4,0xf9402013});
 const auto* init_owner=find(contour_init);
 if(!init_owner||!release.address||!source.address||!destroy.address)return {};
 auto init=verified_window(elf,*init_owner,init_owner->address,24*4);
 if(!init.address)return {};
 uint32_t ctor[24];memcpy(ctor,init.bytes.data(),sizeof(ctor));
 if(ctor[5]!=0xaa0003f4||ctor[6]!=0xf9000008||ctor[7]!=0x52800600||
    ctor[8]!=0xaa0103f3||ctor[10]!=0xf9400276||ctor[19]!=0xb9400a6a||
    ctor[20]!=0x3940366b||ctor[23]!=0xf8018d16)return {};
 const auto* table=find(contour_geometry);
 const auto* dispatch=find(contour_dispatch);
 uint64_t slots[25];
 if(!table||table->kind!=1||table->size!=sizeof(slots)||!dispatch||dispatch->kind!=2||dispatch->size>2048)return {};
 const auto* data=elf.data(table->address,sizeof(slots));
 const auto* code=elf.code(dispatch->address,dispatch->size);
 if(!data||!code)return {};
 memcpy(slots,data,sizeof(slots));
 if(slots[0]||slots[1]||slots[2]!=destroy.address||slots[24]!=source.address)return {};
 // Verify the dispatcher is still constructing a FillPathGeometry with
 // inline DlPath at +48, then passing its stack address to Canvas.
 constexpr uint32_t layout[]={
  0x390023ff,0x390063ff,0xb9002bff,0xf801c3ff,0x390093ff,0xf9001bf5,0x3c8383e0
 };
 bool matched=false;
 for(size_t i=7;i+22<dispatch->size/4;i++){
  uint32_t w[29];memcpy(w,code+(i-7)*4,sizeof(w));
  if(memcmp(w+7,layout,sizeof(layout))||w[2]!=0x3cc082c0||w[3]!=0xf90003e8||
     w[22]!=0x910003e1||w[24]!=0x52800023||w[25]!=0x2a1f03e4)continue;
  if((w[0]&0x9f00001f)!=0x90000008||(w[1]&0xffc003ff)!=0x91000108)continue;
  const uint64_t pc=dispatch->address+(i-7)*4;
  int64_t page_delta=((w[0]>>29)&3)|((w[0]>>3)&0x1ffffc);
  if(page_delta&(1<<20))page_delta-=1<<21;
  const uint64_t vtable=(pc&~4095ull)+page_delta*4096+((w[1]>>10)&0xfff);
  const unsigned call=w[26]==0x2a1f03e5?27:26;
  if(vtable==table->address+16&&calls(w[call],pc+call*4,clip->address))matched=true;
 }
 if(!matched)return {};
 return {std::move(poly),std::move(release),std::move(init),std::move(destroy),
         std::move(source),table->address+16};
}

// Preserve the first instruction for the replay trampoline. The number of
// saved FP registers and the local frame size are compiler choices.
static Binding resolve_save_layer_entry(const Elf& elf,const Definition& owner){
 constexpr uint32_t pair_mask=0xffc003e0;
 constexpr unsigned saved_general_pairs=6;
 constexpr unsigned max_fp_pairs=4;
 uint32_t w[saved_general_pairs+max_fp_pairs+1];
 const auto* code=owner.size>=sizeof(w)?elf.code(owner.address,sizeof(w)):nullptr;
 if(!code)return {};
 memcpy(w,code,sizeof(w));
 const uint32_t first=w[0];
 const unsigned top=first&31;
 if((first&pair_mask)!=0x6d8003e0||top<9||top>15||(top&1)==0)return {};
 const unsigned fp_pairs=(top-7)/2;
 constexpr uint32_t general_pairs[]={0xa9007bfd,0xa9006ffc,0xa90067fa,0xa9005ff8,0xa90057f6,0xa9004ff4};
 const unsigned pairs=fp_pairs+sizeof(general_pairs)/sizeof(general_pairs[0]);
 const auto frame_slots=(first>>15)&127;
 if(frame_slots!=128-2*pairs||((first>>10)&31)!=top-1)return {};
 for(unsigned i=1;i<fp_pairs;i++){
  const unsigned reg=top-2*i;
  if(w[i]!=(0x6d0003e0|((2*i)<<15)|((reg-1)<<10)|reg))return {};
 }
 for(unsigned i=fp_pairs;i<pairs;i++)
  if(w[i]!=(general_pairs[i-fp_pairs]|((2*i)<<15)))return {};
 const uint32_t locals=w[pairs];
 if((locals&0xffc003ff)!=0xd10003ff||!(locals&0x003ffc00)||((locals>>10)&15))return {};
 return verified_window(elf,owner,owner.address,(pairs+1)*4);
}

static Binding resolve_glass_copy(const Elf& elf,const Definition& owner,const Definition& allocator,
                                  const EngineContract& contract){
 auto entry=verified_window(elf,owner,owner.address,18*4);
 if(!entry.address)return {};
 uint32_t w[18];memcpy(w,entry.bytes.data(),sizeof(w));
 for(unsigned i=0;i<5;i++)if(w[i]!=contract.words[i])return {};
 // shared() allocates the object and writes the copy through its native x8
 // result. Accept a larger allocation only with the same leading geometry.
 const unsigned size=(w[5]>>5)&0xffff;
 if((w[5]&0xffe0001f)!=0x52800000||size<0x158||size>4096||(size&7)||
    w[6]!=0xaa0803f3||(w[7]&0xfc000000)!=0x94000000||
    destination(w[7],owner.address+7*4)!=int64_t(allocator.address)||
    w[8]!=0x3cc08280||w[9]!=0x3cc18281||w[17]!=0xad010400)return {};
 return entry;
}

// RuntimeEffectFilterContents::RenderFilter is intercepted at the first read
// of the returned optional. Resolve the whole producer before exposing a site.
// No scan, symbol lookup or byte decoding on the render thread.
struct RuntimeFilterProof {
 HomeFilterLayout layout;
 Binding snapshot,uniforms;
};

static unsigned imm12(uint32_t w){return (w>>10)&4095;}
static bool same_operands(uint32_t w,uint32_t pattern){
 return (w&0xffc003ffu)==(pattern&0xffc003ffu);
}

// Both copies (the filter and its captured render function) must advance
// source and destination by the same stride, copy a trailing shared_ptr and
// retain the control block before looping back.
static bool sampler_copy(const uint32_t* w,size_t count,unsigned stride,unsigned src,unsigned dst){
 if(stride<40||stride>128||(stride&7))return false;
 const auto load=0xf9400008u|(src<<5)|((stride-16)<<7);
 const auto store=0xf9000008u|(dst<<5)|((stride-16)<<7);
 for(unsigned j=4;j+8<count&&j<24;++j){
  if(w[j]!=load||w[j+1]!=store||w[j+2]!=load+1024||w[j+3]!=store+1024)continue;
  return (w[j+4]&0xff00001f)==0xb4000008&&
         ((w[j+4]>>5)&0x7ffff)==((0u-j-4)&0x7ffff)&&
         w[j+5]==0x91002101&&w[j+6]==0x52800020&&
         (w[j+7]&0xfc000000)==0x94000000&&w[j+8]==(0x14000000|((0u-j-8)&0x3ffffff));
 }
 return false;
}

static RuntimeFilterProof resolve_runtime_filter(const Elf& elf,const Definition& render){
 if(render.kind!=2||render.size<48*4||render.size>64*1024||render.size%4)return {};
 const auto* code=elf.code(render.address,render.size);
 if(!code)return {};
 std::vector<uint32_t> w(render.size/4);
 memcpy(w.data(),code,render.size);
 const auto n=w.size();
 // The relay uses x22 (self), x20 (Entity) and the unmodified caller SP.
 if(!same_operands(w[8],0xd10003ff)||w[10]!=0xaa0303f4||w[11]!=0xaa0203f5||
    w[13]!=0xaa0003f6||!same_operands(w[15],0xf90003e9)||imm12(w[15])*8+8!=imm12(w[8]))return {};
 const unsigned frame=imm12(w[8]);
 unsigned join=0,vector=0,loop=0,capture=0,end=0;
 HomeFilterLayout layout;
 for(unsigned j=16;j+9<n;++j){
  // Virtual GetSnapshot writes to x8. Check the engagement flag, texture
  // null-check and texture size call all refer to the same returned object.
  if(w[j-6]==0xaa1503e3&&w[j-5]==0xaa1403e4&&w[j-4]==0x52800026&&w[j-3]==0xf9400909&&
     same_operands(w[j-2],0x910003e8)&&w[j-1]==0xd63f0120&&same_operands(w[j],0x394003e8)&&
     (w[j+1]&0xfff8001f)==0x36000008&&(w[j+2]&0xffc003e0)==0x910003e0){
   const unsigned base=imm12(w[j-2]),flag=imm12(w[j]),reg=w[j+2]&31;
   unsigned k=j+3;
   if((w[k]&0xffffffe0)==(w[j-2]&0xffffffe0)&&(w[k]&31)!=reg)++k;
   if(join||frame<128||base%8||base<32||flag<base+80||flag>base+256||flag%8||flag+8>frame-8||
      reg<19||reg>28||!same_operands(w[k],0xf9400000|(reg<<5))||
      imm12(w[j+2])+8*imm12(w[k])!=base||(w[k+1]&0xff00001f)!=0xb4000000||
      w[k+2]!=0xf9400008||w[k+3]!=0xf9401508||w[k+4]!=0xd63f0100)return {};
   join=j;layout.snapshot_stack=base;layout.valid_offset=flag-base;
  }
  // Source vector and uniforms are read from the very same x22.
  if(w[j]==0xf94162d7&&w[j+1]==0xf9415eda&&w[j+2]==0xeb1a02e0&&
     (w[j+3]&0xff00001f)==0x54000000&&w[j+4]==0xf94156c8&&w[j+5]==0xa9402508){
   if(vector)return {};
   vector=j;
  }
  if(same_operands(w[j],0x91000368)&&w[j+2]==0xeb17011f&&(w[j+3]&0xff00001f)==0x54000000){
   const unsigned stride=imm12(w[j]),idx=w[j+1]&31;
   if(idx<19||idx>29||w[j+1]!=(0x91000000|(stride<<10)|(idx<<5)|idx)||
      w[j+4]!=(0x8b00035b|(idx<<16))||w[j+5]!=(0x8b0002a9|(idx<<16))||
      !sampler_copy(w.data()+j,n-j,stride,27,9))continue;
   if(loop)return {};
   loop=j;layout.sampler_stride=stride;
  }
  // Validate the stage and uniforms shared_ptrs in the closure. Register
  // allocation can change. Their positions must agree with the snapshot.
  if(!loop||w[j]!=0xf9414ec8||w[j+1]!=0xf94152da||w[j+3]!=0xf90017e8||
     (w[j+4]&0xffc07fff)!=0xa9006b68||((w[j+4]>>15)&127)*8!=layout.valid_offset+8||
     (w[j+5]&0xff00001f)!=0xb400001a||w[j+6]!=0x91002341||w[j+7]!=0x52800020||
     (w[j+8]&0xfc000000)!=0x94000000)continue;
  unsigned k=j+9;
  if(w[k]==0xf90013fa)++k;
  if(k+10>=n||(w[k]&0xffffffe0)!=0xf94156c0||(w[k+1]&0xffffffe0)!=0xf9415ac0)continue;
  const unsigned value=w[k]&31,control=w[k+1]&31;
  unsigned pos=k+2,base=27;
  if((w[pos]&0xffc003e0)==0x910003e0&&imm12(w[pos])==imm12(w[join+2]))base=w[pos++]&31;
  if(!join||value==control||value==31||control==31||base==31||
     w[pos]!=0xcb1502f6||w[pos+1]!=(0xf9000fe0|value)||
     w[pos+2]!=(0xa9000000|((layout.valid_offset+24)<<12)|(control<<10)|(base<<5)|value)||
     (w[pos+3]&0xff00001f)!=(0xb4000000|control)||w[pos+4]!=(0x91002001|(control<<5))||
     w[pos+5]!=0x52800020||(w[pos+6]&0xfc000000)!=0x94000000||
     destination(w[pos+6],4*(pos+6))!=destination(w[j+8],4*(j+8)))continue;
  if(capture)return {};
  capture=k;end=pos+7;
 }
 if(!join||join>=vector||vector>=loop||loop>=capture)return {};
 // Verify the live image over the complete proof, but expose only the LDRB
 // as the replayable join. Neither adjacent branch is ever relocated.
 auto snapshot=verified_window(elf,render,render.address,4*end);
 if(!snapshot.address)return {};
 snapshot.address+=4*join;
 return {layout,std::move(snapshot),verified_window(elf,render,render.address+4*capture,4*(end-capture))};
}

static constexpr char canvas_getter[]="_ZN8impeller18CanvasDlDispatcher9GetCanvasEv";
static constexpr char render_getter[]="_ZN8impeller18CanvasDlDispatcher9GetRenderEv";
static constexpr char canvas_table[]="_ZTVN8impeller18CanvasDlDispatcherE";
struct CanvasAccess {
 uint64_t slot=0,getter=0;
 unsigned load=0,canvas=0,renderer=0;
};

static CanvasAccess resolve_canvas_access(const Elf& elf,const Definition* table,
                                          const Definition* getter,const Definition* render){
 if(!table||table->kind!=1||table->size<24||table->size>4096||table->size%8||
    !getter||getter->kind!=2||getter->size!=8)return {};
 const auto* bytes=elf.data(table->address,table->size);
 const auto* code=elf.code(getter->address,8);
 uint64_t header[2];uint32_t w[2];
 if(!bytes||!code)return {};
 memcpy(header,bytes,16);memcpy(w,code,8);
 if(header[0]||header[1]||!same_operands(w[0],0x91000000)||w[1]!=0xd65f03c0||
    imm12(w[0])<8||imm12(w[0])%8)return {};
 CanvasAccess result;
 result.canvas=imm12(w[0]);
 for(unsigned j=16;j<table->size;j+=8){
  uint64_t entry;memcpy(&entry,bytes+j,8);
  if(entry!=getter->address)continue;
  if(result.slot)return {};
  result.slot=table->address+j;result.getter=entry;
  result.load=0xf9400108u|((j-16)<<7); // ldr x8, [x8, #slot]
 }
 if(!result.slot)return {};
 // Optional constructor probe also stores the render owner.
 if(render&&render->kind==2&&render->size==8){
  if(const auto* p=elf.code(render->address,8)){
   memcpy(w,p,8);
   if(same_operands(w[0],0xf9400000)&&w[1]==0xd65f03c0&&imm12(w[0])*8>result.canvas)
    result.renderer=imm12(w[0])*8;
  }
 }
 return result;
}

static bool vector_load(uint32_t word,unsigned regs,unsigned offset){
 // Q loads use scaled LDR when aligned, otherwise signed unscaled LDUR.
 return (offset%16==0&&word==(0x3dc00000|regs|(offset<<6)))||
        (offset<256&&word==(0x3cc00000|regs|(offset<<12)));
}

static unsigned captured_sampler_window(const unsigned char* bytes,size_t size,unsigned stride){
 // LDP x24,x25 reads begin/end, then the loop copies to x26.
 uint32_t w[64];const unsigned count=std::min<size_t>(size/4,64);
 memcpy(w,bytes,count*4);
 unsigned hits=0;
 for(unsigned j=12;j+4<count;++j){
  if(w[j]!=(0x91000318|(stride<<10))||w[j+1]!=(0x9100035a|(stride<<10))||
     w[j+2]!=0xeb19031f||(w[j+3]&0xff00001f)!=0x54000000)continue;
  if(sampler_copy(w+j,count-j,stride,24,26))++hits;
 }
 return hits==1?count*4:0;
}

struct GeometryDispatch { Binding call;const Definition* target=nullptr; };
static GeometryDispatch resolve_geometry_dispatch(const Elf& elf,const Definition& dispatcher,
                                                  const Definition& scale,const Definition* clip,
                                                  const Definition* clip_aa,const EngineContract& contract,
                                                  const CanvasAccess& canvas){
 GeometryDispatch binding;
 if(dispatcher.kind!=2||dispatcher.size>16384||contract.count!=18)return {};
 const auto* code=elf.code(dispatcher.address,dispatcher.size);
 if(!code)return {};
 constexpr size_t prefix_words=17;
 for(uint64_t offset=0;offset+contract.count*4<=dispatcher.size;offset+=4){
  const uint64_t pc=dispatcher.address+offset;
  uint32_t w[18];memcpy(w,code+offset,sizeof(w));
  bool match=true;
  for(unsigned i=0;i<prefix_words;i++)
   if(i==11 ? (!canvas.slot||w[i]!=canvas.load) : (w[i]&contract.masks[i])!=(contract.words[i]&contract.masks[i])){match=false;break;}
  if(!match||destination(w[8],pc+8*4)!=int64_t(scale.address))continue;

  // The same geometry producer may pass an additional corner-AA enum in
  // w5. The clip relay already preserves x0-x8; the geometry remains x1.
  const bool has_aa=w[17]==0x2a1f03e5; // mov w5, wzr (default corner AA)
  const auto* target=has_aa?clip_aa:clip;
  if(!target||target->kind!=2)continue;
  const size_t count=contract.count+has_aa;
  auto candidate=verified_window(elf,dispatcher,pc,count*4);
  if(!candidate.address)continue;
  uint32_t call;memcpy(&call,candidate.bytes.data()+(count-1)*4,4);
  if((call&0xfc000000)!=0x94000000||destination(call,pc+(count-1)*4)!=int64_t(target->address))continue;
  if(binding.target)return {};
  binding={std::move(candidate),target};
 }
 return binding;
}

struct SnapshotCapture { Binding owner_window,call,target,continuation; };

static SnapshotCapture resolve_widget_snapshot(const Elf& elf,const Definition& owner,
                                               const Definition& target,const Definition& allocator,
                                               const EngineContract& target_contract,bool texture_pool){
 if(owner.kind!=2||target.kind!=2||allocator.kind!=2||owner.size>16384)return {};
 auto receiver=verified_window(elf,target,target.address,target_contract.count*4);
 if(!receiver.address)return {};
 for(unsigned i=0;i<target_contract.count;i++){
  uint32_t word;memcpy(&word,receiver.bytes.data()+i*4,4);
  if((word&target_contract.masks[i])!=(target_contract.words[i]&target_contract.masks[i]))return {};
 }
 const auto* body=elf.code(owner.address,owner.size);
 if(!body)return {};
 // The texture pool overload appends two words at SP+48. Locate the
 // call by its output pair, stack writes, native callee, and image consumer.
 const unsigned before=13+texture_pool;
 constexpr unsigned after=6;
 SnapshotCapture found;
 for(uint64_t offset=before*4;offset+(1+after)*4<=owner.size;offset+=4){
  uint32_t call;memcpy(&call,body+offset,4);
  const uint64_t pc=owner.address+offset;
  if((call>>26)!=0x25||destination(call,pc)!=int64_t(target.address))continue;
  const auto* start=body+offset-before*4;
  uint32_t w[14+1+after]{};
  memcpy(w,start,(before+1+after)*4);
  const auto arg_slot=((w[0]>>10)&4095)*8;
  const auto flag_slot=((w[2]>>10)&4095)*4;
  const auto result_slot=(w[4]>>10)&4095;
  if((w[0]&0xffc003ff)!=0xf94003e1||w[1]!=0xf9000fe8||
     (w[2]&0xffc003ff)!=0xb94003e8||arg_slot!=flag_slot+4||
     w[3]!=0x2a1f03e5||(w[4]&0xffc003ff)!=0x910003e0||
     result_slot<64||result_slot%8||result_slot>=4096-16||
     w[5]!=0x12000386||w[7]!=0x12000107)continue;
  auto callee_saved_arg=[](uint32_t word,unsigned dest){
   const auto source=(word>>16)&31;
   return (word&0xffe0ffff)==(0xaa0003e0|dest)&&source>=19&&source<=28;
  };
  if(!callee_saved_arg(w[6],2)||!callee_saved_arg(w[8],3)||!callee_saved_arg(w[9],4))continue;
  if(texture_pool){
   const auto pool=w[10]&31,length=(w[10]>>10)&31;
   if((w[10]&0xffff83e0)!=0xa90303e0||pool<19||pool>28||
      length<19||length>28||pool==length)continue;
  }
  const auto stack=10+texture_pool;
  const auto gamut=w[stack+1]&31;
  if(w[stack]!=0xa9027fff||(w[stack+1]&~31u)!=0xb90013e0||
     gamut<19||gamut>28||w[stack+2]!=0xa90077fb)continue;

  const auto* next=w+before+1;
  const auto texture=next[0]&31;
  if(next[0]!=(0xf94003e0|((result_slot/8)<<10)|texture)||
     texture<19||texture>28||(next[1]&0xff00001f)!=(0xb4000000|texture)||
     next[2]!=0x52801700||(next[3]>>26)!=0x25||
     destination(next[3],pc+16)!=int64_t(allocator.address)||
     next[4]!=(0xf94003e8|(((result_slot+8)/8)<<10))||next[5]!=0x4f03f600)continue;
  if(found.call.address)return {};
  found.owner_window=verified_window(elf,owner,pc-before*4,(before+2)*4);
  found.call=verified_window(elf,owner,pc,(1+after)*4);
  found.continuation=verified_window(elf,owner,pc+4,after*4);
  if(!found.owner_window.address||!found.call.address||!found.continuation.address)return {};
 }
 if(found.call.address)found.target=std::move(receiver);
 return found;
}

class Resolver {
 public:
 HomeFilterLayout filter_layout;
 CanvasAccess canvas_access;
 Binding wallpaper_save,wallpaper_import;
 struct WidgetGeometry {uint64_t vtable=0,slot=0,method=0;} widget_ellipse,widget_rect;
 struct FolderClips {
  uint64_t id_offset=0,round_rect=0,superellipse=0,engine_layer_vtable=0,engine_layer_value=0;
 } folder_clips;
 NativeContour native_contour;
 Binding glass_blur,glass_radius;
 std::vector<Binding>bindings;
 std::string error,degraded;
 void resolve_wallpaper_layout(const Elf& elf,const Binding& save,const Binding& consume){
  if(!save.address||!consume.address)return;
  uint32_t entry[20],import[65];
  const auto span=save.limit-save.address;
  const auto* begin=span>=sizeof(entry)?elf.code(save.address,span):nullptr;
  const auto* import_code=elf.code(consume.address,sizeof(import));
  if(!begin||!import_code||consume.limit-consume.address<sizeof(import))return;
  memcpy(entry,begin,sizeof(entry));memcpy(import,import_code,sizeof(import));
  // Verify the pending AHB, importer and texture generation fields against
  // their owning method before reading the PassBlur object from SaveLayer.
  if(std::count(std::begin(entry),std::end(entry),0xaa0003f3)!=1||
     import[6]!=0xf9401400||import[12]!=0xf9403269||
     import[60]!=0xf9400e69||import[64]!=0xf9000e69)return;
  auto reg=[](uint32_t w){return w&31;};
  auto base=[](uint32_t w){return(w>>5)&31;};
  auto cbz=[](uint32_t w,unsigned r){return(w&0xff00001f)==(0xb4000000|r);};
  Binding matched;
  for(auto pc=save.address;pc+116<=save.limit;pc+=4){
   const auto* bytes=begin+(pc-save.address);
   uint32_t call;memcpy(&call,bytes+27*4,4);
   if((call>>26)!=0x25||destination(call,pc+27*4)!=int64_t(consume.address))continue;
   uint32_t w[29];memcpy(w,bytes,sizeof(w));
   // SaveLayer obtains the state via canvas->context->owner->bridge. Track
   // the registers across these loads and through the import call. Their
   // numbers may change while the object and texture layout stay identical.
   const auto owner=reg(w[3]),bridge=reg(w[10]),state=reg(w[12]),pending=reg(w[23]);
   const auto control=(w[12]>>10)&31,texture_control=(w[28]>>10)&31;
   if(w[0]!=0xf9400269||w[1]!=0x3dc00120||w[2]!=0xf9400528||
      (w[3]&~31u)!=0x9e660000||owner<19||owner>28||!cbz(w[9],owner)||
      w[10]!=(0xf9400400|(owner<<5)|bridge)||bridge==31||!cbz(w[11],bridge)||
      (w[12]&0xffff8000)!=0xa9410000||base(w[12])!=bridge||state<19||state>28||
      control==state||control<19||control>28||!cbz(w[22],state)||
      w[23]!=(0xf9403000|(state<<5)|pending)||pending==31||
      w[25]!=(0xb4000060|pending)||w[26]!=(0xaa0003e0|(state<<16))||
      (w[28]&0xffff8000)!=0xa9400000||base(w[28])!=state||
      reg(w[28])==31||texture_control==31||reg(w[28])==texture_control)continue;
   if(matched.address)return;
   matched.address=matched.window=pc;matched.bytes.assign(bytes,bytes+sizeof(w));
  }
  if(!matched.address)return;
  wallpaper_save=std::move(matched);
  wallpaper_import.address=wallpaper_import.window=consume.address;
  wallpaper_import.bytes.assign(import_code,import_code+sizeof(import));
 }
 bool disable_optional(unsigned index,const std::string& reason){
  const auto& contract=engine_contracts[index];
  if(!contract.optional){error=reason+": "+contract.role;return false;}
  if(degraded.size()<1200){
   if(!degraded.empty())degraded+=", ";
   degraded+=reason+": "+std::string(contract.role);
  }
  return true;
 }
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
  bindings.clear();filter_layout={};canvas_access={};wallpaper_save={};wallpaper_import={};widget_ellipse={};widget_rect={};folder_clips={};native_contour={};glass_blur={};glass_radius={};error.clear();degraded.clear();
  home_dock_app::ImageFile image;
  std::vector<unsigned char>file;
  std::string reason;
  if(!image.load(path,file,reason)){error="engine image: "+reason;return false;}
  return prepare_bytes(file);
 }
 bool prepare_bytes(const std::vector<unsigned char>&file){
  bindings.clear();filter_layout={};canvas_access={};wallpaper_save={};wallpaper_import={};widget_ellipse={};widget_rect={};folder_clips={};native_contour={};glass_blur={};glass_radius={};error.clear();degraded.clear();
  std::vector<Binding>resolved;resolved.reserve(home_engine_contract_count);
  Elf elf;if(!elf.open(file)){error="engine ELF structure rejected";return false;}
  std::unordered_set<std::string>needed;
  for(const auto&r:engine_contracts){needed.insert(r.semantic);for(unsigned j=0;j<r.calls;j++)needed.insert(r.relations[j].semantic);}
  const EngineContract* snapshot_caller=nullptr;
  const EngineContract* snapshot_target=nullptr;
  for(const auto& r:engine_contracts){
   if(!strcmp(r.role,"kWidgetSnapshot_call"))snapshot_caller=&r;
   if(!strcmp(r.role,"kWidgetSnapshot_target"))snapshot_target=&r;
  }
  const auto pool_caller=std::string(snapshot_caller?snapshot_caller->semantic:"")+"PNS6_19SnapshotTexturePoolEl";
  const auto pool_target=std::string(snapshot_target?snapshot_target->semantic:"")+"PNS_19SnapshotTexturePoolEl";
  if(snapshot_caller&&snapshot_target){needed.insert(pool_caller);needed.insert(pool_target);}
  constexpr char glass_acquire[]="_ZN8impeller6Canvas24AcquireGlassBlurTexturesEPKN7flutter18DlGlassImageFilterERKNS_5TRectIfEENSt3_fl8optionalImEEfRNS_18MiGlassCacheResultEb";
  constexpr char find_glass[]="_ZN8impeller6Canvas15FindGlassFilterEPKN7flutter13DlImageFilterEi";
  needed.insert(find_glass);
  needed.insert(render_getter);
  needed.insert(glass_acquire);
  needed.insert(clip_geometry_with_aa);
  needed.insert("_Znwm");
  constexpr char ellipse_owner[]="_ZTVN8impeller15EllipseGeometryE";
  constexpr char ellipse_mesh[]="_ZNK8impeller15EllipseGeometry17GetPositionBufferERKNS_14ContentContextERKNS_6EntityERNS_10RenderPassE";
  constexpr char rect_owner[]="_ZTVN8impeller16FillRectGeometryE";
  constexpr char rect_mesh[]="_ZNK8impeller16FillRectGeometry17GetPositionBufferERKNS_14ContentContextERKNS_6EntityERNS_10RenderPassE";
  constexpr char assign_old[]="_ZN7flutter5Layer14AssignOldLayerEPS0_";
  constexpr char is_replacing[]="_ZNK7flutter5Layer11IsReplacingEPNS_11DiffContextEPKS0_";
  constexpr char round_clip[]="_ZNK7flutter14ClipRRectLayer9ApplyClipERNS_15LayerStateStack14MutatorContextE";
  constexpr char super_clip[]="_ZNK7flutter22ClipRSuperellipseLayer9ApplyClipERNS_15LayerStateStack14MutatorContextE";
  constexpr char layer_wrapper[]="_ZTVN7flutter11EngineLayerE";
  constexpr char retained_layer_consumer[]="_ZN5tonic13FfiDispatcherIN7flutter12SceneBuilderEMS2_FvRKN3fml6RefPtrINS1_11EngineLayerEEEEXadL_ZNS2_11addRetainedES8_EEE4CallEPNS_13DartWrappableEP12_Dart_Handle";
  needed.insert(ellipse_owner);
  needed.insert(ellipse_mesh);
  needed.insert(rect_owner);
  needed.insert(rect_mesh);
  needed.insert(assign_old);
  needed.insert(is_replacing);
  needed.insert(round_clip);
  needed.insert(super_clip);
  needed.insert(layer_wrapper);
  needed.insert(retained_layer_consumer);
  for(const auto* name:{contour_polygon,contour_polygon_builder,contour_polygon_detach,contour_release,
      contour_init,contour_destroy,contour_geometry,contour_source,contour_dispatch})needed.insert(name);
  std::unordered_map<std::string,Definition>definitions;
  if(const auto* warning=engine_metadata(elf,needed,definitions))degraded=warning;
  if(definitions.empty()){
   error="semantic engine definitions unavailable";
   if(!degraded.empty())error+=": "+degraded;
   return false;
  }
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
  // addRetained copies the same shared layer as EngineLayer. Derive its
  // member from the paired object/control loads before retaining that layer.
  const auto retained=definitions.find(retained_layer_consumer),wrapper=definitions.find(layer_wrapper);
  if(folder_clips.id_offset&&retained!=definitions.end()&&wrapper!=definitions.end()&&
     wrapper->second.kind==1&&wrapper->second.size>=4*sizeof(uint64_t)&&retained->second.kind==2&&retained->second.size<=1024){
   const auto caller=retained->second;
   unsigned field=0,matches=0;
   for(auto pc=caller.address;pc+24<=caller.address+caller.size;pc+=4){
    const auto* bytes=elf.code(pc,24);if(!bytes)break;
    uint32_t ops[6];memcpy(ops,bytes,sizeof(ops));
    if(ops[0]!=0xf9400bf3||ops[1]!=0x52800020||(ops[2]&0xffc003ff)!=0x91000261||ops[3]>>26!=0x25||
       (ops[4]&0xffc003ff)!=0xf9400274||(ops[5]&0xffc003ff)!=0x3dc00260)continue;
    const unsigned pair=((ops[5]>>10)&4095u)*16;
    if(!pair||pair>256||((ops[4]>>10)&4095u)*8!=pair+8||((ops[2]>>10)&4095u)+8!=pair)continue;
    field=pair;++matches;
   }
   if(matches==1){
    folder_clips.engine_layer_value=field;
    folder_clips.engine_layer_vtable=wrapper->second.address+16;
   }
  }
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
  auto find=[&](const char* name)->const Definition*{
   auto it=definitions.find(name);return it==definitions.end()?nullptr:&it->second;
  };
  // Independently verify the two radius readers in the native blur pipeline.
  // Each consumes the same DlGlassImageFilter argument, rejects nonpositive
  // values and rounds to an integral radius. No offsets from APK versions.
  if(const auto* acquire=find(glass_acquire)){
   uint32_t words[72];
   if(instructions(glass_acquire,words,sizeof(words))){
    unsigned hits[2]={},reg=32;
    for(unsigned j=0;j+12<72;++j){
     const auto word=words[j];
     if((word&0xffffffe0)==0xaa0103e0)reg=word&31;
     if(reg<19||reg>28||(word&0xffc003e0)!=(0xbd400000u|(reg<<5)))continue;
     const unsigned field=(word>>10)&4095;
     if(field!=10&&field!=11)continue;
     const unsigned dest=word&31;
     bool positive=false;
     for(unsigned k=j+1;k<=j+11;++k){
      if(words[k]==(0x1e202008u|(dest<<5)))positive=true;
      if(positive&&(words[k]&0xffffffe0)==(0x1e264000u|(dest<<5))&&
         (words[k+1]&0xfffffc00)==0x5ea1b800u&&((words[k+1]>>5)&31)==(words[k]&31)){
       ++hits[field-10];break;
      }
     }
    }
    if(hits[0]==1&&hits[1]==1)glass_blur=verified_window(elf,*acquire,acquire->address,sizeof(words));
   }
  }
  // DrawHyperMaterial obtains the glass through FindGlassFilter. Verify
  // its two blur reads, the separate positive corner radius and scaling
  // by the canvas transform before enabling writes to a private copy.
  const Definition* draw=nullptr;
  for(const auto& rule:engine_contracts)if(!strcmp(rule.role,"kEngineHyperMaterial"))draw=find(rule.semantic);
  if(const auto* getter=find(find_glass);getter&&draw&&draw->size<=128*1024){
   unsigned matches=0;
   const auto* code=elf.code(draw->address,draw->size);
   auto word=[&](unsigned j){uint32_t x;memcpy(&x,code+4*j,4);return x;};
   if(code)for(unsigned j=0;j+8<draw->size/4;++j){
    if((word(j)&0xfc000000)!=0x94000000||destination(word(j),draw->address+4*j)!=int64_t(getter->address))continue;
    unsigned base=32,fields=0;
    for(unsigned k=j+1;k<draw->size/4&&k<j+60;++k){
     const auto op=word(k);
     if((op&0xffffffe0)==0xaa0003e0){base=op&31;fields=0;}
     if(base<19||base>28||(op&0xffc003e0)!=(0xbd400000u|(base<<5)))continue;
     const unsigned field=(op>>10)&4095,fp=op&31;
     if(field==10||field==11){fields|=1u<<(field-10);continue;}
     if(field!=12||fields!=3||k+2>=draw->size/4||word(k+1)!=(0x1e202008u|(fp<<5))||
        (word(k+2)&0xff00001f)!=0x54000008)continue;
     for(unsigned t=k+3;t<draw->size/4&&t<k+224;++t){
      // FMUL Sd,Sd,Sn (positive radius path).
      if((word(t)&0xffe0ffff)!=(0x1e200800u|(fp<<5)|fp))continue;
      glass_radius=verified_window(elf,*draw,draw->address+4*j,4*(t-j+1));
      ++matches;break;
     }
    }
   }
   if(matches!=1)glass_radius={};
  }
  SnapshotCapture snapshot;
  if(const auto* allocator=find("_Znwm");allocator&&snapshot_caller&&snapshot_target){
   const auto* caller=find(snapshot_caller->semantic);
   const auto* target=find(snapshot_target->semantic);
   if(caller&&target)snapshot=resolve_widget_snapshot(elf,*caller,*target,*allocator,*snapshot_target,false);
   caller=find(pool_caller.c_str());target=find(pool_target.c_str());
   if(caller&&target){
    auto pooled=resolve_widget_snapshot(elf,*caller,*target,*allocator,*snapshot_target,true);
    if(pooled.call.address)snapshot=snapshot.call.address?SnapshotCapture{}:std::move(pooled);
   }
  }
  const auto canvas=resolve_canvas_access(elf,find(canvas_table),find(canvas_getter),find(render_getter));
  if(!canvas.slot){error="Canvas dispatcher getter missing/ambiguous";return false;}
  const Definition* render=nullptr;
  for(const auto& rule:engine_contracts)if(!strcmp(rule.role,"kRuntimeSnapshotJoin"))render=find(rule.semantic);
  const auto filter=render?resolve_runtime_filter(elf,*render):RuntimeFilterProof{};
  if(!filter.snapshot.address){error="runtime filter snapshot or sampler layout rejected";return false;}
  GeometryDispatch geometry_dispatch;
  for(const auto& r:engine_contracts)if(!strcmp(r.semantic,superellipse_dispatch)){
   const auto* owner=find(r.semantic);
   const auto* scale=r.calls==2?find(r.relations[0].semantic):nullptr;
   if(owner&&scale)geometry_dispatch=resolve_geometry_dispatch(elf,*owner,*scale,
                                                              find(clip_geometry),find(clip_geometry_with_aa),r,canvas);
  }
  native_contour=resolve_native_contour(elf,definitions,geometry_dispatch.target);
  auto bind=[&](const EngineContract& r,std::string& reason)->Binding{
   if(&r==snapshot_target||(snapshot_caller&&!strcmp(r.semantic,snapshot_caller->semantic))){
    if(!snapshot.call.address)reason="native snapshot call/stack contract rejected";
    if(&r==snapshot_target)return snapshot.target;
    if(&r==snapshot_caller)return snapshot.call;
    return !strcmp(r.role,"kWidgetSnapshot_continuation")?snapshot.continuation:snapshot.owner_window;
   }
   if(!strcmp(r.semantic,superellipse_dispatch)){
    if(!geometry_dispatch.target)reason="native superellipse-to-Canvas clip call missing/ambiguous";
    return geometry_dispatch.call;
   }
   const bool clip=!strcmp(r.semantic,clip_geometry);
   const auto* owner=clip?geometry_dispatch.target:find(r.semantic);
   if(!owner||owner->kind!=r.kind){
    reason=clip?"native superellipse-to-Canvas clip call missing/ambiguous":"semantic owner missing/ambiguous";
    return {};
   }
   const auto&d=*owner;Binding b;b.validation=r.validation;b.field=r.field_scale>=0;
   if(owner==render&&!r.entry){
    if(!strcmp(r.role,"kRuntimeSnapshotJoin"))return filter.snapshot;
    if(r.count==6&&r.words[0]==0xf94156c8)return filter.uniforms;
   }
   if(r.kind==1){if((d.size!=r.symbol_size&&strcmp(r.semantic,canvas_table))||r.offset>=d.size){reason="vtable ABI changed";return {};}b.address=d.address+r.offset;return b;}
   const auto* code=d.size<=1024*1024?elf.code(d.address,d.size):nullptr;
   if(!code){reason="engine executable ownership rejected";return {};}
   if(!strcmp(r.role,"kNativeGlassShared/kSearchShared")){
    const auto* allocator=find("_Znwm");
    b=allocator&&allocator->kind==2?resolve_glass_copy(elf,d,*allocator,r):Binding{};
    if(!b.address)reason="native glass allocation/copy relationship rejected";
    return b;
   }
   if(!strcmp(r.role,"kEngineSaveLayer")){
    b=resolve_save_layer_entry(elf,d);
    if(!b.address)reason="native SaveLayer stack frame rejected";
    return b;
   }
   const bool getter=!strcmp(r.semantic,canvas_getter);
   const bool image=!strcmp(r.role,"kWidgetImage_draw");
   constexpr char constructor[]="_ZN8impeller18CanvasDlDispatcherC2E";
   const bool ctor=!strncmp(r.semantic,constructor,sizeof(constructor)-1);
   const bool shape=!strcmp(r.role,"kNativeMaterialHasShapeRead");
   const bool closure=strstr(r.semantic,"8impeller27RuntimeEffectFilterContents12RenderFilter")&&strstr(r.semantic,"{lambda}");
   const bool stage=closure&&r.count==9&&r.words[0]==0x6d4d0001;
   const bool sampler=closure&&r.count==12&&r.words[0]==0xf9405ac8;
   const unsigned valid=filter.layout.valid_offset;
   auto matches=[&](unsigned j,uint32_t word,const unsigned char* data){
    if(getter&&j==0)return word==(0x91000000u|(canvas.canvas<<10));
    if(image&&j==17)return word==canvas.load;
    if(ctor&&j==0)return word==(0x91000280u|(canvas.canvas<<10));
    if(ctor&&j==2)return canvas.renderer&&word==(0xf9000293u|(canvas.renderer<<7));
    if(stage&&j==0)return word==(0x6d400001u|((valid+72)<<12));
    if(stage&&j==4)return vector_load(word,1,valid+16);
    if(sampler&&j==0)return word==(0xf94002c8u|((valid+40)<<7));
    if(sampler&&j==1)return vector_load(word,0x2c0,valid+32);
    if(sampler&&j==9)return word==(0xa94066d8u|((valid+48)<<12));
    if(shape&&j>=2&&j<=4){
     uint32_t flag;memcpy(&flag,data,4);
     // The flag and three float reads must move together, in the same Canvas.
     return same_operands(word,r.words[j])&&
            4*imm12(word)+imm12(r.words[0])==4*imm12(r.words[j])+imm12(flag);
    }
    return (word&r.masks[j])==(r.words[j]&r.masks[j]);
   };
   unsigned hits=0;size_t n=r.count*4;
   for(uint64_t pc=d.address;pc+n<=d.address+d.size;pc+=4){
    if(r.entry&&pc!=d.address)break;const auto* data=code+(pc-d.address);bool match=true;
    for(unsigned j=0;j<r.count;j++){uint32_t word;memcpy(&word,data+j*4,4);if(!matches(j,word,data)){match=false;break;}}
    if(!match)continue;
    for(unsigned j=0;j<r.calls;j++){const auto&relation=r.relations[j];auto target=definitions.find(relation.semantic);uint32_t word;memcpy(&word,data+relation.word*4,4);
     if(target==definitions.end()||destination(word,pc+relation.word*4)!=int64_t(target->second.address+relation.offset)){match=false;break;}}
    size_t checked=n;
    if(match&&sampler){
     checked=captured_sampler_window(data,d.address+d.size-pc,filter.layout.sampler_stride);
     if(!checked)continue;
    }
    if(match){++hits;b.address=r.validation?d.address:pc+r.target_in_window;if(b.field){uint32_t word;memcpy(&word,data,4);b.address=((word>>10)&4095)<<r.field_scale;if(!b.address||b.address>8192){reason="native field range rejected";return {};}}b.window=pc;b.limit=d.address+d.size;b.bytes.assign(data,data+checked);}
   }
   // A field-layout probe may appear twice inside ONE unique semantic owner;
   // it is never used as a hook/call location. Both occurrences prove the same
   // ABI. Executable locations always require exactly one full match.
   if((!r.validation&&hits!=1)||(r.validation&&!hits)){reason="engine structure missing/ambiguous (matches="+std::to_string(hits)+")";return {};}
   return b;
  };
  for(unsigned i=0;i<home_engine_contract_count;i++){
   std::string reason;
   auto b=bind(engine_contracts[i],reason);
   if(!b.address&&!disable_optional(i,reason))return false;
   resolved.push_back(std::move(b));
  }
  uint64_t shape_write=0,shape_read=0,shape_rect=0;
  const Binding* save=nullptr;
  const Binding* consume=nullptr;
  for(unsigned i=0;i<resolved.size();i++){
   if(!strcmp(engine_contracts[i].role,"kNativeMaterialRect"))shape_rect=resolved[i].address;
   if(!strcmp(engine_contracts[i].role,"kNativeMaterialHasShape"))shape_write=resolved[i].address;
   if(!strcmp(engine_contracts[i].role,"kNativeMaterialHasShapeRead"))shape_read=resolved[i].address;
   if(!strcmp(engine_contracts[i].role,"kEngineSaveLayer"))save=&resolved[i];
   if(!strcmp(engine_contracts[i].role,"kEngineConsumeBackdrop"))consume=&resolved[i];
  }
  if(!shape_write||shape_write!=shape_read||shape_write!=shape_rect+17){error="native Canvas field read/write relationship rejected";return false;}
  if(save&&consume)resolve_wallpaper_layout(elf,*save,*consume);
  filter_layout=filter.layout;canvas_access=canvas;
  bindings=std::move(resolved);return true;
 }
};
}
