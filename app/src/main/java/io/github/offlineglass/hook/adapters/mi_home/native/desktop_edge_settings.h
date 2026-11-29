#pragma once
#include <stdint.h>

namespace home_desktop_edge {
constexpr unsigned kOutlineDisabled=1024;
constexpr unsigned kAboveBaseline=2048;
constexpr unsigned kMaxPacked=kAboveBaseline+kOutlineDisabled+1000;
inline bool valid(uint64_t value){return value<=kMaxPacked&&(value&1023)<=1000;}
inline float uniform(unsigned value,bool dark){
 const float delta=float(value&1023)*.001f;
 const float strength=1.f+(value&kAboveBaseline?delta:-delta);
 return (value&kOutlineDisabled?8.f:0.f)+(dark?4.f:0.f)+strength;
}
}
