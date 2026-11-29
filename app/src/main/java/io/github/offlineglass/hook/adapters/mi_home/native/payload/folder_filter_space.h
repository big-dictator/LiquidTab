#pragma once
#include "widget_filter_space.h"
namespace home_folder_filter_space {
struct Mapping{float lens[2],offset[2],desktop[4],axis[2];};
inline bool axis(const float*m){
 for(unsigned i=0;i<16;i++)if(!isfinite(m[i]))return false;
 // The native 2D plane has z=0: independent Z scale/translation do not change
 // XY coverage. Reject actual XY shear/rotation/perspective, not an irrelevant
 // depth component animated by the native launcher.
 return m[0]>0&&m[5]>0&&fabsf(m[1])<.0001f&&fabsf(m[4])<.0001f&&fabsf(m[3])<.0001f&&fabsf(m[7])<.0001f&&fabsf(m[15]-1)<.0001f;
}
// Native FolderAnimController scales X and Y independently while shrinking its
// background. Keep native timing/opacity/geometry; convert BOTH axes of its
// actual input, without replacing the trajectory or waiting for a square frame.
inline bool resolve(const float*local,const float*canvas,const float*effect,
                    const float*snapshot,Mapping&out){
 if(!axis(canvas)||!axis(effect)||!axis(snapshot))return false;
 for(unsigned i=0;i<4;i++)if(!isfinite(local[i]))return false;
 if(local[2]<=0||local[3]<=0)return false;
 for(unsigned a=0;a<2;a++){
  unsigned d=a?5:0,t=a?13:12;float scale=effect[d]/snapshot[d];
  out.axis[a]=scale;out.lens[a]=local[a+2]*scale;
  // Local Glass XY belongs to the PARENT container; EffectTransform already
  // belongs to the glass layer itself. Normalize the filter origin to zero
  // and compose the parent inset into desktop placement exactly once.
  float desktop_origin=canvas[t]+canvas[d]*local[a];
  out.offset[a]=-(effect[t]-snapshot[t])/snapshot[d];
  out.desktop[a]=canvas[d]*snapshot[d]/effect[d];
  out.desktop[a+2]=desktop_origin+canvas[d]*(snapshot[t]-effect[t])/effect[d];
  float prefix=fminf(desktop_origin,0.f)*effect[d]/(canvas[d]*snapshot[d]);
  out.offset[a]-=prefix;out.desktop[a+2]-=prefix*out.desktop[a];
 }
 return true;
}
}
