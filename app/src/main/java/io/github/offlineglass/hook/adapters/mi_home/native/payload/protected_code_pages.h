#pragma once
#include <stdint.h>
#include <stddef.h>

// Exclude only the pages that contain this adapter's validated entry patches.
// Gaps still go through the engine's original reclaim/pin implementation.
namespace home_code_pages {
struct Range {uintptr_t start,end;};
class Ranges {
 // Include the dynamic Dock contract (up to 64 height consumers) in addition
 // to the fixed renderer and scene sites.
 static constexpr unsigned capacity_=160;
 Range ranges_[capacity_]{};unsigned count_=0;
public:
 unsigned count()const{return count_;}
 size_t bytes()const{size_t n=0;for(unsigned i=0;i<count_;i++)n+=ranges_[i].end-ranges_[i].start;return n;}
 bool add_page(uintptr_t address,size_t size){
  if(!address||!size||(size&(size-1)))return false;
  uintptr_t start=address&~(uintptr_t(size)-1);
  if(start>UINTPTR_MAX-size)return false;
  for(unsigned i=0;i<count_;i++)
   if(start>=ranges_[i].start&&start+size<=ranges_[i].end)return true;
  if(count_==capacity_)return false;
  unsigned position=0;while(position<count_&&ranges_[position].start<start)++position;
  for(unsigned i=count_;i>position;--i)ranges_[i]=ranges_[i-1];
  ranges_[position]={start,start+size};++count_;
  unsigned written=0;
  for(unsigned i=0;i<count_;i++){
   if(written&&ranges_[i].start<=ranges_[written-1].end){
    if(ranges_[i].end>ranges_[written-1].end)ranges_[written-1].end=ranges_[i].end;
   }else ranges_[written++]=ranges_[i];
  }
  count_=written;return true;
 }
 bool add_pages(const uintptr_t* addresses,unsigned count,size_t size){
  if(!addresses||!count||count>capacity_)return false;
  auto next=*this;
  for(unsigned i=0;i<count;++i)if(!next.add_page(addresses[i],size))return false;
  *this=next;
  return true;
 }
 template<class Callback> bool apply(uintptr_t start,size_t length,Callback native,size_t& protected_bytes)const{
  protected_bytes=0;
  if(!length)return native(start,length);
  if(start>UINTPTR_MAX-length)return false;
  uintptr_t cursor=start,end=start+length;
  for(unsigned i=0;i<count_&&cursor<end;i++){
   const auto& range=ranges_[i];
   if(range.end<=cursor)continue;
   if(range.start>=end)break;
   uintptr_t cut_start=range.start>cursor?range.start:cursor;
   uintptr_t cut_end=range.end<end?range.end:end;
   if(cut_start>cursor&&!native(cursor,cut_start-cursor))return false;
   protected_bytes+=cut_end-cut_start;cursor=cut_end;
  }
  return cursor==end||native(cursor,end-cursor);
 }
};
}
