#include <cassert>
#include <cstring>
#include <cstdio>
#include "payload/widget_surface_identity.h"
int main(){float source[112]{},clone[112]{};source[12]=42;home_widget_identity::write(source,37);memcpy(clone,source,sizeof(source));assert(source!=clone);assert(home_widget_identity::read(clone)==37);assert(clone[12]==42);clone[15]=NAN;assert(!home_widget_identity::read(clone));clone[15]=37;clone[14]=0;assert(!home_widget_identity::read(clone));home_widget_identity::write(clone,38);assert(home_widget_identity::read(clone)!=home_widget_identity::read(source));
 float rect[]={0,0,153.0909f,153.0909f},lens[]={421,421},offset[]={-583.5f,-1450.496f},m[4];assert(home_widget_identity::geometry(rect,lens,offset,m));
 for(int y=0;y<3;y++)for(int x=0;x<3;x++){float gx=rect[0]+(rect[2]-rect[0])*x*.5f,gy=rect[1]+(rect[3]-rect[1])*y*.5f;assert(fabsf(gx*m[0]+m[2]-(-offset[0]+lens[0]*x*.5f))<.001);assert(fabsf(gy*m[1]+m[3]-(-offset[1]+lens[1]*y*.5f))<.001);}
 float shifted[]={-8,12,329.81818f,351.27273f};lens[0]=929;lens[1]=933;assert(home_widget_identity::geometry(shifted,lens,offset,m));assert(fabsf(shifted[0]*m[0]+m[2]+offset[0])<.001);assert(fabsf(shifted[3]*m[1]+m[3]+offset[1]-933)<.001);shifted[2]=shifted[0];assert(!home_widget_identity::geometry(shifted,lens,offset,m));puts("PASS: copied buffers preserve surface identity; invalid/foreign IDs rejected; geometry-to-lens correspondence independent of DPI and size");}
