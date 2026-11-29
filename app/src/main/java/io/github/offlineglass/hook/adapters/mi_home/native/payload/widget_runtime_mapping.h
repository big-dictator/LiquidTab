#pragma once
#include <math.h>
namespace home_widget_runtime {
struct Mapping{float offset[2],lens[2],sample[4],scale;};
// TextureFilterInput snapshots carry their own origin. During press/drag it is
// local to the cached widget, even when the last desktop paint was in screen
// coordinates. Sampling and coverage must both consume this same transform.
inline bool resolve(const float*frame,const float*snapshot,const float*anchor,Mapping&out){
 for(unsigned i=0;i<4;i++)if(!isfinite(frame[i])||!isfinite(anchor[i]))return false;
 for(unsigned i:{0u,1u,4u,5u,12u,13u})if(!isfinite(snapshot[i]))return false;
 float sx=snapshot[0],sy=snapshot[5];
 if(frame[2]<=0||frame[3]<=0||sx<=0||sy<=0||fabsf(sx-sy)>.001f||fabsf(snapshot[1])>.001f||fabsf(snapshot[4])>.001f||anchor[0]<=0||anchor[1]<=0)return false;
 // The native render target clips an offscreen widget at viewport0. Its
 // snapshot translation then stops at0; that is NOT the widget lens origin.
 // Carry the clipped-away prefix into coverage and cancel it from sampling.
 float clipped_x=fminf(frame[0]-frame[2]*.5f,0.f),clipped_y=fminf(frame[1]-frame[3]*.5f,0.f);
 out.offset[0]=(snapshot[12]-clipped_x)/sx;out.offset[1]=(snapshot[13]-clipped_y)/sy;
 out.lens[0]=frame[2]/sx;out.lens[1]=frame[3]/sy;
 out.sample[0]=sx*anchor[0];out.sample[1]=sy*anchor[1];
 out.sample[2]=(frame[0]-frame[2]/2+snapshot[12]-clipped_x)*anchor[0]+anchor[2];
 out.sample[3]=(frame[1]-frame[3]/2+snapshot[13]-clipped_y)*anchor[1]+anchor[3];out.scale=1/sx;
 return true;
}
}
