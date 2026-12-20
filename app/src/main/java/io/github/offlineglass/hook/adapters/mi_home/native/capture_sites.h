#pragma once
#include <stdint.h>
#include <cstring>

// Discovered once from the launcher's own window implementation. Only used
// at window creation and explicit quality changes, never from a frame callback.
struct HomeCaptureSites {
 uintptr_t add=0,enhance=0;
 unsigned scale=0,flags=0;
};

namespace home_capture {
inline bool full_size(void* window,const HomeCaptureSites& sites,bool creating,bool requested){
 if(!requested||!window||!sites.add||!sites.enhance||!sites.scale||sites.flags!=sites.scale+4)return false;
 auto* bytes=static_cast<unsigned char*>(window);
 float scale;uint32_t flags;
 memcpy(&scale,bytes+sites.scale,4);memcpy(&flags,bytes+sites.flags,4);
 const auto rate=flags&31u;
 // pass_blur_set_rate accepts 0 (automatic), 1, 2, 4, 8 and 16. Leave
 // unrelated flags, window lifecycle and any unfamiliar encoding alone.
 if(!(scale>0.f&&scale<=1.f)||rate>16||(rate&(rate-1)))return false;
 const bool upgrade=creating&&scale<1.f;
 if(upgrade){const float full=1.f;memcpy(bytes+sites.scale,&full,4);}
 if(rate!=1){flags=(flags&~31u)|1u;memcpy(bytes+sites.flags,&flags,4);}
 return upgrade||rate!=1;
}
}
