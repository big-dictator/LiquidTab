#pragma once
#include <cmath>
#include <cstdint>
#include "home_glasmio_contour.h"

namespace home_surface {
// Low byte: independent Dock visibility and optical recipe. Upper bytes: native blur.
constexpr unsigned glasmio=2u;
constexpr unsigned defaults=1u|(100u<<8)|(100u<<16)|(100u<<24);
inline bool valid(unsigned value){
 return (value&255u)<=(1u|glasmio)&&((value>>8)&255u)<=200&&((value>>16)&255u)<=200&&(value>>24)<=200;
}
inline unsigned blur(unsigned policy,bool dock,bool folder,bool widget){
 return dock?(policy>>8)&255u:folder?(policy>>16)&255u:widget?policy>>24:100u;
}
// The native filter accepts only one physical radius. Match its diagonal
// to the Glasmio clip instead of asking the vendor engine for a curve.
inline float glass_radius(float logical,float density,unsigned curve,float width=0,float height=0){
 if(!std::isfinite(logical)||logical<0||!std::isfinite(density)||density<=0||density>16||curve>200)return -1;
 if(!logical||!curve)return std::fmax(.25f,logical*density);
 const home_glasmio::Corner shape(width>0?width*.5f:2*logical,height>0?height*.5f:2*logical,logical,logical,curve);
 struct Calibration {float sx,sy,scale;unsigned strength;};
 static thread_local Calibration cache[12]{};
 static thread_local unsigned next=0;
 for(const auto& c:cache)if(c.strength==curve&&c.sx==shape.sx&&c.sy==shape.sy)
  return std::fmax(.25f,logical*density*c.scale);
 float lo=0,hi=1;
 for(unsigned i=0;i<16;i++){
  const float m=(lo+hi)*.5f;
  if(shape.distance(m,m)>0)lo=m;else hi=m;
 }
 const float factor=(lo+hi)*.5f/(1.f-.70710678119f);
 cache[next++%12]={shape.sx,shape.sy,factor,curve};
 return std::fmax(.25f,logical*density*factor);
}
inline bool scale(float& a,float& b,unsigned percent){
 if(percent==100||percent>200||!std::isfinite(a)||!std::isfinite(b)||
    a<0||b<0||a>=1000||b>=1000||(!a&&!b))return false;
 a=std::fmin(999.f,a*(percent*.01f));
 b=std::fmin(999.f,b*(percent*.01f));
 return true;
}
}
