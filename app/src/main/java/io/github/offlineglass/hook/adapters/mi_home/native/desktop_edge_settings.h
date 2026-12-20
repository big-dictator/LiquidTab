#pragma once
#include <stdint.h>

namespace home_desktop_edge {
constexpr unsigned kOutlineDisabled=1024;
constexpr unsigned kAboveBaseline=2048;
constexpr unsigned kMaxPacked=kAboveBaseline+kOutlineDisabled+1000;
inline bool valid(uint64_t value){return value<=kMaxPacked&&(value&1023)<=1000;}
// Accept the packed strength from older managers but use only the outline bit.
inline float uniform(unsigned value,bool dark,bool capture=false){
 return (capture||(value&kOutlineDisabled)?8.f:0.f)+(dark?4.f:0.f);
}
}
