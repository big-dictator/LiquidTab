#pragma once
#include <math.h>
#include <initializer_list>
#include <stdint.h>
namespace home_native_menu {
// Primitive frame from the verified native assembly join. The module's glass
// follows this trajectory; no clock, replacement easing or terminal-size crop.
struct Frame {double left,top,width,height,scale,radius,alpha,target_width,target_height;};
inline bool valid(const Frame&f){
 for(double v:{f.left,f.top,f.width,f.height,f.scale,f.radius,f.alpha,f.target_width,f.target_height})if(!isfinite(v))return false;
 return f.width>=0&&f.height>=0&&f.scale>=0&&f.radius>=0&&f.target_width>0&&f.target_height>0&&f.alpha>=0&&f.alpha<=1;
}
inline bool foreground(bool liquid,uintptr_t nil,uintptr_t native,uintptr_t&out){
 out=native;if(native!=nil+32&&native!=nil+48)return false;
 if(liquid)out=nil+48;return true;
}
struct Slots {
 struct Slot {unsigned thread=0;bool pending=false,applied=false;Frame frame{};};Slot values[8];
 Slot* find(unsigned thread,bool create){if(!thread)return nullptr;for(auto&s:values){unsigned owner=__atomic_load_n(&s.thread,__ATOMIC_ACQUIRE);if(owner==thread)return &s;if(create&&!owner&&__atomic_compare_exchange_n(&s.thread,&owner,thread,false,__ATOMIC_ACQ_REL,__ATOMIC_ACQUIRE))return &s;}return nullptr;}
};
}
