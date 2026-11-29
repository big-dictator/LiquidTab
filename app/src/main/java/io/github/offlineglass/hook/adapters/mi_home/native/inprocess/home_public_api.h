#pragma once
#include <link.h>
#include <stdint.h>
#include <string.h>
#include <string>
#include <vector>
#include <atomic>

// The target can load its public dependencies in a linker namespace invisible
// to the module's dlopen(RTLD_NOLOAD). Resolve ONLY defined public C exports in
// the unique already-loaded owner image. Never load a second framework copy or
// search Rust implementation names / private object fields.
namespace home_public {
static std::atomic<uint64_t> loader_epoch{1};
struct Program {uint32_t type,flags;uint64_t offset,address,physical,filesz,memsz,align;};
struct Dynamic {int64_t tag;uint64_t value;};
struct Symbol {uint32_t name;uint8_t info,other;uint16_t section;uint64_t value,size;};
static_assert(sizeof(Program)==56&&sizeof(Dynamic)==16&&sizeof(Symbol)==24);
struct Range {uintptr_t begin,end;uint32_t flags;};
struct Image {
 uintptr_t base=0,dynamic=0;size_t dynamic_size=0;std::vector<Range>ranges;
 bool span(uintptr_t p,size_t n,unsigned flags=4)const {
  for(const auto&r:ranges)if((r.flags&flags)==flags&&p>=r.begin&&p<=r.end&&n<=r.end-p)return true;return false;
 }
 uintptr_t pointer(uint64_t value)const {
  if(span(value,1))return value;
  return value<=UINTPTR_MAX-base&&span(base+value,1)?base+value:0;
 }
 template<class T>bool read(uintptr_t p,T&out)const {if(!span(p,sizeof(T)))return false;memcpy(&out,reinterpret_cast<const void*>(p),sizeof(T));return true;}
 uintptr_t find(const char*name,std::string&why,bool unaliased)const {
  if(!dynamic||dynamic_size/16>4096||!span(dynamic,dynamic_size)){why="public dynamic table invalid";return 0;}
  uintptr_t symbols=0,strings=0,hash=0,gnu=0;size_t string_size=0,entry=0;
  for(size_t at=0;at+16<=dynamic_size;at+=16){Dynamic d{};if(!read(dynamic+at,d))return 0;if(!d.tag)break;
   if(d.tag==6)symbols=pointer(d.value);if(d.tag==5)strings=pointer(d.value);if(d.tag==10)string_size=d.value;
   if(d.tag==11)entry=d.value;if(d.tag==4)hash=pointer(d.value);if(d.tag==0x6ffffef5)gnu=pointer(d.value);
  }
  if(!symbols||!strings||entry!=24||!string_size||string_size>16*1024*1024||!span(strings,string_size)){why="public symbol/string ABI invalid";return 0;}
  uint32_t count=0;
  if(hash){if(!read(hash+4,count))return 0;}
  else if(gnu){
   uint32_t buckets=0,first=0,bloom=0;
   if(!read(gnu,buckets)||!read(gnu+4,first)||!read(gnu+8,bloom)||buckets>100000||bloom>100000)return 0;
   uintptr_t table=gnu+16+uint64_t(bloom)*8;if(!span(table,uint64_t(buckets)*4))return 0;
   uint32_t maximum=0;for(unsigned i=0;i<buckets;i++){uint32_t value=0;read(table+i*4,value);if(value>maximum)maximum=value;}
   if(maximum<first)count=first;
   else {uintptr_t chains=table+uint64_t(buckets)*4;uint32_t index=maximum,word=0;
    for(;index<100000;index++){if(!read(chains+uint64_t(index-first)*4,word))return 0;if(word&1){count=index+1;break;}}
   }
  }
  if(!count||count>100000||!span(symbols,uint64_t(count)*24)){why="public hash/symbol extent invalid";return 0;}
  uintptr_t result=0;uint64_t symbol_value=0;unsigned matches=0;
  for(uint32_t i=0;i<count;i++){
   Symbol s{};read(symbols+uint64_t(i)*24,s);
   if(!s.section||(s.info&15)!=2||((s.info>>4)!=1&&(s.info>>4)!=2)||(s.other&3)!=0||s.name>=string_size)continue;
   auto*text=reinterpret_cast<const char*>(strings+s.name);size_t left=string_size-s.name;
   if(!memchr(text,0,left)||strcmp(text,name))continue;
   uintptr_t address=pointer(s.value);
   if(!address||!s.size||!span(address,s.size,1)){why="public export not executable in owner";return 0;}
   result=address;symbol_value=s.value;++matches;
  }
  if(matches!=1){why=matches?"public export ambiguous":"public export missing";return 0;}
  if(unaliased){
   unsigned aliases=0;
   for(uint32_t i=0;i<count;i++){
    Symbol s{};read(symbols+uint64_t(i)*24,s);
    if(s.section&&(s.info&15)==2&&s.value==symbol_value&&++aliases>1){
     why="public hook entry shared with another symbol";return 0;
    }
   }
  }
  return result;
 }
};
static uintptr_t lookup(const char*library,const char*symbol,std::string&why,bool unaliased=false){
 struct Search {const char*library;unsigned count=0;Image image;}search{library};
 dl_iterate_phdr([](dl_phdr_info*info,size_t,void*context)->int{
  auto&s=*static_cast<Search*>(context);if(!info->dlpi_name)return 0;const char*slash=strrchr(info->dlpi_name,'/');const char*name=slash?slash+1:info->dlpi_name;
  if(strcmp(name,s.library))return 0;
  ++s.count;auto&image=s.image;image.base=info->dlpi_addr;
  const auto*program=reinterpret_cast<const Program*>(info->dlpi_phdr);
  if(info->dlpi_phnum>1024)return 0;
  for(unsigned n=0;n<info->dlpi_phnum;n++){
   const auto&p=program[n];if(p.address>UINTPTR_MAX-image.base||p.memsz>UINTPTR_MAX-image.base-p.address)continue;
   if(p.type==1)image.ranges.push_back({image.base+p.address,image.base+p.address+p.memsz,p.flags});
   if(p.type==2){image.dynamic=image.base+p.address;image.dynamic_size=p.memsz;}
  }return 0;
 },&search);
 if(search.count!=1){why=std::string(library)+(search.count?": loaded owner ambiguous":": loaded owner missing");return 0;}
 auto result=search.image.find(symbol,why,unaliased);if(!result)why=std::string(library)+"/"+symbol+": "+why;return result;
}
}
