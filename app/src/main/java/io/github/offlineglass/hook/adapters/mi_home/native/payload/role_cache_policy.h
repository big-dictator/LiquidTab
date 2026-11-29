#pragma once
#include <stdint.h>
#include "surface_role_policy.h"
namespace home_role_cache {
template<class RoleAt>unsigned victim(unsigned incoming,unsigned&next,RoleAt role_at){
 for(unsigned n=0;n<128;n++){unsigned i=next++&127;if(role_at(i)==4)return i;}
 // A menu animation must never displace persistent folder/search bindings.
 return incoming==4?128:next++&127;
}
}

namespace home_role_cache {
// Slot identity lives with its retained reference. Updating or recycling a
// slot removes the old identity before the allocator can reuse its address.
template<unsigned Slots, unsigned Buckets, class Key=const void*> class ObjectIndex {
 static_assert((Buckets&(Buckets-1))==0);
 unsigned head[Buckets]{},next[Slots]{};
 static uint64_t key_bits(const void* key){return reinterpret_cast<uintptr_t>(key)>>4;}
 static uint64_t key_bits(uint64_t key){return key;}
 static unsigned bucket(Key key){
  auto bits=key_bits(key);
  return (bits^(bits>>11)^(bits>>22))&(Buckets-1);
 }
public:
 void replace(unsigned slot,Key before,Key after){
  if(before==after)return;
  if(before){
   auto* link=&head[bucket(before)];
   while(*link&&*link!=slot+1)link=&next[*link-1];
   if(*link)*link=next[slot];
  }
  auto& first=head[bucket(after)];
  next[slot]=after?first:0;
  if(after)first=slot+1;
 }
 template<class RoleAt> unsigned roles(Key key,RoleAt at)const{
  unsigned result=0;
  for(unsigned link=head[bucket(key)];link;link=next[link-1])
   result|=at(link-1,key);
  return result;
 }
 template<class Match> unsigned find(Key key,Match matches)const{
  for(unsigned link=head[bucket(key)];link;link=next[link-1])
   if(matches(link-1,key))return link-1;
  return Slots;
 }
};
template<unsigned Slots, unsigned Buckets> using PointerIndex=ObjectIndex<Slots,Buckets>;

constexpr unsigned bank_size=64,capacity=5*bank_size;
inline unsigned bank(unsigned role){switch(role){case 1:case home_surface_role::kLargeFolder:return 0;case 2:return 1;case 4:return 2;case 8:return 3;default:return home_surface_role::widget(role)?4:5;}}
struct BankSlots {
 unsigned used[5]{},next[5]{};
 unsigned select(unsigned role){
  const unsigned index=bank(role);
  if(index==5)return capacity;
  const unsigned first=index*bank_size;
  if(used[index]<bank_size)return first+used[index]++;
  return first+(next[index]++%bank_size);
 }
};
}
