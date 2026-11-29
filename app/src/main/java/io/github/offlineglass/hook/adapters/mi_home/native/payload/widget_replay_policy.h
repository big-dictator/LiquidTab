#pragma once
#include <stdint.h>
#include <stddef.h>
#include <string.h>
namespace home_widget_replay {
template<class T> inline T get(const void*p,size_t offset){T v;memcpy(&v,static_cast<const unsigned char*>(p)+offset,sizeof(v));return v;}
struct Abi {uintptr_t list_vtable,glass_vtable;unsigned backdrop_op,list_op;};
struct Inspection {unsigned lists=0,ops=0,owned=0,other=0,invalid=0;uint32_t histogram[132]{};};
inline void inspect(const void*dl,const Abi&abi,int(*role)(void*),Inspection&out,const void**stack,unsigned depth=0){
 if(!dl||depth==16||out.lists==128||get<uintptr_t>(dl,0)!=abi.list_vtable){++out.invalid;return;}
 for(unsigned i=0;i<depth;i++)if(stack[i]==dl){++out.invalid;return;}
 stack[depth]=dl;++out.lists;
 auto bytes=get<size_t>(dl,24);auto data=get<const unsigned char*>(dl,16);auto first=get<const size_t*>(dl,40);auto end=get<const size_t*>(dl,48);
 uintptr_t low=reinterpret_cast<uintptr_t>(first),high=reinterpret_cast<uintptr_t>(end);
 if(!data||!first||!bytes||bytes>1048576||high<low||(high-low)%8||(high-low)/8>2048){++out.invalid;return;}
 size_t count=(high-low)/8;
 for(size_t i=0;i<count;i++){
  if(++out.ops>4096){++out.invalid;return;}
  size_t at=first[i],next=i+1<count?first[i+1]:bytes;
  if(next>bytes||at>=next||next-at<8){++out.invalid;return;}
  const void*op=data+at;unsigned type=get<unsigned>(op,0);if(type>=132){++out.invalid;return;}++out.histogram[type];
  if(type==abi.list_op){if(next-at<24){++out.invalid;return;}inspect(get<void*>(op,16),abi,role,out,stack,depth+1);}
  if(type==abi.backdrop_op){
   if(next-at<88){++out.invalid;return;}
   void*filter=get<void*>(op,40);if(!filter)continue;
   if(get<uintptr_t>(filter,0)==abi.glass_vtable){int r=role(filter);if(r==16)++out.owned;else ++out.other;}
  }
 }
}
inline bool owned(const Inspection&i){return i.owned&& !i.other&&!i.invalid;}
struct Entry {uintptr_t identity;uint32_t id,epoch;bool accepted;};
struct Cache {
 Entry rows[64]{};unsigned cursor=0;
 bool find(uintptr_t identity,uint32_t id,uint32_t epoch,bool&result)const{for(const auto&r:rows)if(r.identity==identity&&r.id==id&&r.epoch==epoch){result=r.accepted;return true;}return false;}
 void put(uintptr_t identity,uint32_t id,uint32_t epoch,bool accepted){rows[cursor++&63]={identity,id,epoch,accepted};}
};
}
