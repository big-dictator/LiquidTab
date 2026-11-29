#pragma once
#include <math.h>
namespace home_widget_scene {
struct Mapping{float frame[4],desktop[4],scale;};
// The retained backdrop is rendered in Entity space. Both the lens coverage
// and inverse desktop lookup must cross that boundary; the primary texture
// remains the native full-scene backdrop, without readback/replay.
inline bool resolve(const float*frame,const float*entity,const float*texture,const float*anchor,Mapping&out){
 for(unsigned i=0;i<4;i++)if(!isfinite(frame[i])||!isfinite(anchor[i]))return false;
 for(unsigned i:{0u,1u,4u,5u,12u,13u})if(!isfinite(entity[i])||!isfinite(texture[i]))return false;
 float ex=entity[0],ey=entity[5];
 if(frame[2]<=0||frame[3]<=0||ex<=0||ey<=0||fabsf(ex-ey)>.001f||fabsf(entity[1])>.001f||fabsf(entity[4])>.001f||texture[0]<=0||texture[5]<=0||anchor[0]<=0||anchor[1]<=0)return false;
 out.frame[0]=frame[0]*ex+entity[12];out.frame[1]=frame[1]*ey+entity[13];out.frame[2]=frame[2]*ex;out.frame[3]=frame[3]*ey;out.scale=ex;
 out.desktop[0]=texture[0]/ex*anchor[0];out.desktop[1]=texture[5]/ey*anchor[1];
 out.desktop[2]=(texture[12]-entity[12])/ex*anchor[0]+anchor[2];out.desktop[3]=(texture[13]-entity[13])/ey*anchor[1]+anchor[3];
 return true;
}
}
