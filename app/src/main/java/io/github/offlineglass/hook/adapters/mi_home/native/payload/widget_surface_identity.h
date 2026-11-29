#pragma once
#include <math.h>
#include <stdint.h>
namespace home_widget_identity {
// These are the first native octant radius vec4's z/w components. The
// attributed shader reads only its x component; shape packing reserves y/z/w.
constexpr unsigned magic_slot=14,token_slot=15;
constexpr float magic=126941.f;
inline void write(float*parameters,uint32_t token){parameters[magic_slot]=magic;parameters[token_slot]=float(token);}
inline uint32_t read(const float*parameters){float v=parameters[token_slot];if(parameters[magic_slot]!=magic||!isfinite(v)||v<1||v>16777215||floorf(v)!=v)return 0;return uint32_t(v);}
// A copied shader has no FilterInput snapshot callback. Bind its OWN geometry
// to the original module lens rectangle, rather than using a screen-size guess.
inline bool geometry(const float*rect,const float*lens,const float*offset,float*out){
 for(unsigned i=0;i<4;i++)if(!isfinite(rect[i]))return false;
 for(unsigned i=0;i<2;i++)if(!isfinite(lens[i])||!isfinite(offset[i])||lens[i]<=0)return false;
 float w=rect[2]-rect[0],h=rect[3]-rect[1];if(w<=0||h<=0)return false;
 out[0]=lens[0]/w;out[1]=lens[1]/h;out[2]=-offset[0]-rect[0]*out[0];out[3]=-offset[1]-rect[1]*out[1];return true;
}
}
