#pragma once
#include <math.h>
namespace home_menu_contour {
struct Mapping{float scale,radii[4];};
// clip radii are ALREADY physical screen pixels. The snapshot transform is
// the only remaining conversion; content's animated scale must not run twice.
inline bool snapshot(float world_scale,const float*world_radii,float texture_scale,Mapping&out){
 if(!isfinite(world_scale)||world_scale<=0||!isfinite(texture_scale)||texture_scale<=0)return false;
 Mapping next{};next.scale=world_scale/texture_scale;
 for(unsigned i=0;i<4;i++){if(!isfinite(world_radii[i])||world_radii[i]<0)return false;next.radii[i]=world_radii[i]/texture_scale;}
 out=next;return true;
}
}
