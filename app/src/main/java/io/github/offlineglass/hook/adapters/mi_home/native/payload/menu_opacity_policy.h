#pragma once
#include <stdint.h>
namespace home_menu_opacity {
inline bool route(bool liquid,uintptr_t nil,uintptr_t native,uintptr_t&out){
 out=native;if(native!=nil+32&&native!=nil+48)return false;
 if(liquid)out=nil+32;return true;
}
}
