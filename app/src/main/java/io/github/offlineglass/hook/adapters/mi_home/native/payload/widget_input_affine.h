#pragma once
#include <math.h>
namespace home_widget_input {
inline bool axis(const float*m){
 for(unsigned i=0;i<16;i++)if(!isfinite(m[i]))return false;
 return m[0]>0&&m[5]>0&&fabsf(m[1])<.0001f&&fabsf(m[4])<.0001f&&fabsf(m[3])<.0001f&&fabsf(m[7])<.0001f&&fabsf(m[15]-1)<.0001f;
}
// Shader position = ColorSourceInverse * geometry position.
// Snapshot maps input texture pixels into the same render pass as Entity.
// Thus input = inverse(Snapshot) * Entity * inverse(ColorSourceInverse).
inline bool resolve(const float*snapshot,const float*entity,const float*inverse,float*out){
 if(!axis(snapshot)||!axis(entity)||!axis(inverse))return false;
 out[0]=entity[0]/(snapshot[0]*inverse[0]);out[1]=entity[5]/(snapshot[5]*inverse[5]);
 out[2]=(entity[12]-snapshot[12]-entity[0]*inverse[12]/inverse[0])/snapshot[0];
 out[3]=(entity[13]-snapshot[13]-entity[5]*inverse[13]/inverse[5])/snapshot[5];
 for(unsigned i=0;i<4;i++)if(!isfinite(out[i]))return false;
 return true;
}
}
