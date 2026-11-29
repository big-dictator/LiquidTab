#include <cassert>
#include <cstdio>
#include "role_cache_policy.h"
int main(){
 unsigned roles[home_role_cache::capacity]{};
 home_role_cache::BankSlots slots;
 auto put=[&](unsigned r){unsigned s=slots.select(r);assert(s<home_role_cache::capacity);roles[s]=r;return s;};
 unsigned folder=put(1),large=put(home_surface_role::kLargeFolder),search=put(2),dock=put(8),menu=put(4);
 for(unsigned n=0;n<10000;n++)put(16);
 assert(roles[folder]==1&&roles[search]==2&&roles[dock]==8&&roles[menu]==4);
 assert(roles[large]==home_surface_role::kLargeFolder);
 for(unsigned n=0;n<10000;n++)put(4);
 assert(roles[folder]==1&&roles[search]==2&&roles[dock]==8);
 assert(roles[large]==home_surface_role::kLargeFolder);
 assert(slots.select(20)==home_role_cache::capacity);
 home_role_cache::BankSlots order;
 for(unsigned round=0;round<3;++round)
  for(unsigned i=0;i<home_role_cache::bank_size;++i){
   assert(order.select(4)==2*home_role_cache::bank_size+i);
   assert(order.select(16)==4*home_role_cache::bank_size+i);
  }
 home_role_cache::PointerIndex<8,2> exact;
 const void* objects[8]{};
 const auto first=reinterpret_cast<const void*>(uintptr_t(0x1000));
 const auto second=reinterpret_cast<const void*>(uintptr_t(0x1020)); // Same bucket.
 auto replace=[&](unsigned slot,const void* object){
  exact.replace(slot,objects[slot],object);objects[slot]=object;
 };
 auto verify=[&](const void* object,unsigned expected){
  assert(exact.roles(object,[&](unsigned i,const void* key){return objects[i]==key?1u<<i:0u;})==expected);
 };
 replace(0,first);replace(1,second);replace(2,first);
 verify(first,5);verify(second,2);
 replace(0,nullptr);verify(first,4);
 replace(2,second);verify(first,0);verify(second,6);
 replace(0,first);verify(first,1);
 puts("PASS: widget/menu saturation preserves other roles; ambiguous role rejected");
}
