#pragma once
#include <algorithm>
#include <cerrno>
#include <climits>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <string>
#include <vector>
extern "C" {
#include "xz/xz.h"
}
namespace home_dock_app {
// Android's linker names a directly mapped library as APK!/lib/ABI/name.so.
// That name is NOT a filesystem path. Read the unique ZIP_STORED entry in
// place, without extraction, cache files, shell commands or another dlopen.
class ImageFile {
 FILE*file_=nullptr;uint64_t size_=0;
 static uint16_t u16(const unsigned char*p){return uint16_t(p[0])|(uint16_t(p[1])<<8);}
 static uint32_t u32(const unsigned char*p){return uint32_t(u16(p))|(uint32_t(u16(p+2))<<16);}
 bool read(uint64_t at,void*out,size_t n){
  return at<=size_&&n<=size_-at&&at<=uint64_t(LONG_MAX)&&!fseek(file_,long(at),SEEK_SET)&&fread(out,1,n,file_)==n;
 }
 public:
 ~ImageFile(){if(file_)fclose(file_);}
 ImageFile()=default;ImageFile(const ImageFile&)=delete;ImageFile&operator=(const ImageFile&)=delete;
 bool load(const char*path,std::vector<unsigned char>&out,std::string&why){
  out.clear();why.clear();if(file_){fclose(file_);file_=nullptr;}
  auto fail=[&](const std::string&message){out.clear();why=message;return false;};
  if(!path||!path[0]||strlen(path)>4095)return fail("Dock image path rejected");
  std::string container=path,entry;const auto separator=container.find("!/");
  if(separator!=std::string::npos){entry=container.substr(separator+2);container.resize(separator);
   if(entry.rfind("lib/",0)!=0||entry.find("..")!=std::string::npos||entry.find('\\')!=std::string::npos||entry.find('!')!=std::string::npos)return fail("Dock APK entry path rejected");}
  file_=fopen(container.c_str(),"rb");if(!file_)return fail("Dock image container inaccessible errno="+std::to_string(errno));
  if(fseek(file_,0,SEEK_END))return fail("Dock image seek rejected");const auto end=ftell(file_);
  if(end<64)return fail("Dock image container too small");size_=uint64_t(end);
  constexpr uint64_t limit=64*1024*1024;
  if(entry.empty()){
   if(size_>limit)return fail("Dock ELF size rejected");out.resize(size_);
   return read(0,out.data(),out.size())?true:fail("Dock ELF incomplete");
  }
  const auto tail_size=size_t(std::min<uint64_t>(size_,65557));std::vector<unsigned char>tail(tail_size);
  if(!read(size_-tail_size,tail.data(),tail.size()))return fail("Dock APK tail incomplete");
  size_t eocd=tail.size();unsigned matches=0;
  for(size_t pos=0;pos+22<=tail.size();pos++)if(u32(tail.data()+pos)==0x06054b50&&pos+22+u16(tail.data()+pos+20)==tail.size()){eocd=pos;++matches;}
  if(matches!=1)return fail("Dock APK directory end missing/ambiguous");const auto*e=tail.data()+eocd;
  const uint32_t count=u16(e+10),central_size=u32(e+12),central_offset=u32(e+16);
  if(u16(e+4)||u16(e+6)||u16(e+8)!=count||!count||count==65535||central_size>16*1024*1024||
     central_offset>size_-tail_size+eocd||central_size>size_-tail_size+eocd-central_offset)return fail("Dock APK directory bounds rejected");
  std::vector<unsigned char>central(central_size);if(!read(central_offset,central.data(),central.size()))return fail("Dock APK directory incomplete");
  size_t cursor=0;unsigned found=0;uint32_t local=0,length=0,crc=0;
  for(uint32_t i=0;i<count;i++){
   if(cursor>central.size()||central.size()-cursor<46)return fail("Dock APK directory record truncated");const auto*c=central.data()+cursor;
   if(u32(c)!=0x02014b50)return fail("Dock APK directory signature rejected");
   size_t name=u16(c+28),extra=u16(c+30),comment=u16(c+32),record=46+name+extra+comment;
   if(record>central.size()-cursor)return fail("Dock APK entry bounds rejected");
   if(name==entry.size()&&!memcmp(c+46,entry.data(),name)){
    if(++found!=1)return fail("Dock APK library ambiguous");
    if(u16(c+8)&1||u16(c+10)!=0||u32(c+20)!=u32(c+24)||u16(c+34)||u32(c+24)<64||u32(c+24)>limit)return fail("Dock APK library storage rejected");
    local=u32(c+42);length=u32(c+24);crc=u32(c+16);
   }cursor+=record;
  }
  if(cursor!=central.size()||found!=1)return fail("Dock APK library missing/directory invalid");
  unsigned char header[30];if(!read(local,header,sizeof(header))||u32(header)!=0x04034b50||u16(header+6)&1||u16(header+8)!=0||u16(header+26)!=entry.size())return fail("Dock APK local header rejected");
  std::vector<unsigned char>name(entry.size());if(!read(uint64_t(local)+30,name.data(),name.size())||memcmp(name.data(),entry.data(),name.size()))return fail("Dock APK local owner mismatch");
  const uint64_t begin=uint64_t(local)+30+name.size()+u16(header+28);
  if(begin>central_offset||length>central_offset-begin)return fail("Dock APK library overlaps directory");
  out.resize(length);if(!read(begin,out.data(),out.size()))return fail("Dock APK library incomplete");
  xz_crc32_init();if(xz_crc32(out.data(),out.size(),0)!=crc)return fail("Dock APK library checksum rejected");
  return true;
 }
};
}
