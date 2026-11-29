#pragma once
// Only primitive state crosses the two adjacent, call-free Dart joins. No
// objects, heap addresses, callbacks into Dart, or radius epsilon are retained.
struct MenuZeroRevealGate {
 bool pending=false;
 bool begin(bool liquid,double radius){pending=liquid&&radius==0;return pending;}
 bool end(){bool value=pending;pending=false;return value;}
};
struct MenuZeroRevealStates {
 struct Slot {unsigned thread=0;MenuZeroRevealGate gate;};Slot slots[8];
 MenuZeroRevealGate* find(unsigned thread,bool create){
  if(!thread)return nullptr;
  for(auto&s:slots){unsigned owner=__atomic_load_n(&s.thread,__ATOMIC_ACQUIRE);if(owner==thread)return &s.gate;
   if(create&&!owner&&__atomic_compare_exchange_n(&s.thread,&owner,thread,false,__ATOMIC_ACQ_REL,__ATOMIC_ACQUIRE))return &s.gate;}
  return nullptr;
 }
};
