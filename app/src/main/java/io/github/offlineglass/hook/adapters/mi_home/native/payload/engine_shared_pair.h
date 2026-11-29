#pragma once
#include <stdint.h>

namespace home_engine_shared {
struct Pair { void* object; void* control; };
using ReleaseOwner = void (*)(void*);

inline void retain(Pair pair) {
 if(pair.control)
  __atomic_add_fetch(static_cast<uint64_t*>(pair.control)+1,1,__ATOMIC_RELAXED);
}

inline void release(Pair& pair,ReleaseOwner release_owner) {
 void* control=pair.control;
 pair={};
 // The engine's outlined shared_ptr destructor takes the control block in x0.
 if(control)release_owner(control);
}

inline bool replace(Pair& target,Pair source,ReleaseOwner release_owner) {
 if(target.object==source.object&&target.control==source.control)return false;
 if(target.control!=source.control){
  retain(source);
  auto previous=target;
  target=source;
  release(previous,release_owner);
 }else{
  target=source;
 }
 return true;
}
}
