#pragma once
#include <cmath>
#include <cstdint>

namespace home_surface {
constexpr unsigned defaults=1u|(100u<<8)|(100u<<16)|(100u<<24);
inline bool valid(unsigned value){
 return (value&255u)<=1&&((value>>8)&255u)<=200&&((value>>16)&255u)<=200&&(value>>24)<=200;
}
inline unsigned blur(unsigned policy,bool dock,bool folder,bool widget){
 return dock?(policy>>8)&255u:folder?(policy>>16)&255u:widget?policy>>24:100u;
}
// MiGlass SDF has one physical radius and a fixed smoothing law. Its
// diagonal inset equals the round/100% profile; match the fourth-power
// endpoint used by desktop_contour at 200% without altering edge power.
inline float glass_radius(float logical,float density,unsigned curve){
 if(!std::isfinite(logical)||logical<0||!std::isfinite(density)||density<=0||density>16||curve>200)return -1;
 constexpr float fourth=(1.f-.84089641525f)/(1.f-.70710678119f);
 const float scale=curve<=100?1.f:1.f+(fourth-1.f)*float(curve-100)*.01f;
 // A zero radius asks MiGlass to infer a capsule; keep square corners subpixel.
 return std::fmax(.25f,logical*density*scale);
}
inline bool scale(float& a,float& b,unsigned percent){
 if(percent==100||percent>200||!std::isfinite(a)||!std::isfinite(b)||
    a<0||b<0||a>=1000||b>=1000||(!a&&!b))return false;
 a=std::fmin(999.f,a*(percent*.01f));
 b=std::fmin(999.f,b*(percent*.01f));
 return true;
}
}
