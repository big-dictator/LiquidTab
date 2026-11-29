#pragma once
#include <stdint.h>

namespace home_widget_discovery {
struct Owner {
 uintptr_t isolate=0;
 uint64_t next_scan=0;
 bool initial=true,waiting=false,ready=false;
 void expect_native(){waiting=true;}
 void native_ready(){if(waiting){waiting=false;ready=true;}}
 void layer_mounted(){ready=true;next_scan=0;}
 bool due(uint64_t frame)const{return initial||(ready&&frame>=next_scan);}
 void scanned(uint64_t frame){
  initial=false;ready=false;
  next_scan=frame+8;
 }
};

// A live Dart producer can assign its role before the lazy native getter.
// Keep only the verified identity and immutable primitive values for this
// frame. Never dereference an address retained from a previous callback.
template<class Stamp> struct PendingFilters {
 struct Entry{uintptr_t identity=0;uint64_t frame=0;Stamp stamp{};};
 Entry entries[64]{};
 bool remember(uintptr_t identity,uint64_t frame,const Stamp& stamp){
  Entry* vacant=nullptr;
  for(auto& entry:entries){
   if(entry.identity==identity&&entry.frame==frame){
    entry.stamp=stamp;
    return true;
   }
   if(!vacant&&(!entry.identity||entry.frame!=frame))vacant=&entry;
  }
  if(!vacant)return false;
  *vacant={identity,frame,stamp};
  return true;
 }
 void forget(uintptr_t identity,uint64_t frame){
  for(auto& entry:entries)if(entry.identity==identity&&entry.frame==frame)entry={};
 }
 template<class Matches>bool take(uintptr_t identity,uint64_t frame,Matches matches){
  for(auto& entry:entries){
   if(entry.identity!=identity||entry.frame!=frame)continue;
   bool owned=matches(entry.stamp);
   entry={};
   return owned;
  }
  return false;
 }
};
}
