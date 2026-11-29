#pragma once
#include <math.h>
namespace home_menu_mapping {
// The native snapshot maps source texture pixels into the effect's output
// rectangle. Anchor that rectangle at its real physical desktop frame. An
// animation crop can have a different origin on every frame.
inline bool desktop(const float*frame,const float*snapshot,float*out){
 for(unsigned i=0;i<4;i++)if(!isfinite(frame[i]))return false;
 if(frame[2]<=0||frame[3]<=0)return false;
 for(unsigned i:{0u,1u,4u,5u,12u,13u})if(!isfinite(snapshot[i]))return false;
 if(snapshot[0]<=0||snapshot[5]<=0||fabsf(snapshot[1])>.001f||fabsf(snapshot[4])>.001f)return false;
 out[0]=snapshot[0];out[5]=snapshot[5];
 out[12]=frame[0]-frame[2]/2+snapshot[12];out[13]=frame[1]-frame[3]/2+snapshot[13];return true;
}
}
