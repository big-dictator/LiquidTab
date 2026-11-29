#include <initializer_list>
#include <cassert>
#include <cstdio>
#include "payload/widget_scene_mapping.h"
using namespace home_widget_scene;
void close(float a,float b){assert(fabsf(a-b)<.004f);}
void check(float*frame,float*entity,float*tex,float*anchor){
 Mapping m{};assert(resolve(frame,entity,tex,anchor,m));
 for(unsigned y=0;y<3;y++)for(unsigned x=0;x<3;x++){
  float fx=frame[0]+frame[2]*(x*.5f-.5f),fy=frame[1]+frame[3]*(y*.5f-.5f);
  float qx=(entity[0]*fx+entity[12]-tex[12])/tex[0],qy=(entity[5]*fy+entity[13]-tex[13])/tex[5];
  close(qx*m.desktop[0]+m.desktop[2],fx*anchor[0]+anchor[2]);
  close(qy*m.desktop[1]+m.desktop[3],fy*anchor[1]+anchor[3]);
 }
}
int main(){
 float clock[]={794,1658.39563f,463.0975f,463.0975f},em[16]{},tex[16]{},a[]={1,1,0,0};em[0]=em[5]=tex[0]=tex[5]=1;em[12]=-562.45125f;em[13]=-1426.84688f;
 Mapping m{};assert(resolve(clock,em,tex,a,m));close(m.frame[0]-m.frame[2]/2,0);close(m.frame[1]-m.frame[3]/2,0);check(clock,em,tex,a);
 float calendar[]={340,892.99597f,929,933};em[12]=0;em[13]=-426.49597f;check(calendar,em,tex,a);assert(resolve(calendar,em,tex,a,m));close(m.frame[0]-m.frame[2]/2,-124.5f);
 em[0]=em[5]=.8f;em[12]=-40;em[13]=-260;tex[0]=tex[5]=1.5;tex[12]=7;tex[13]=-2;check(calendar,em,tex,a);
 float capture[]={210.5f,210.5f,421,421};a[2]=583.5f;a[3]=1450.5f;check(capture,em,tex,a);
 em[1]=.3;assert(!resolve(clock,em,tex,a,m));em[1]=0;em[0]=NAN;assert(!resolve(clock,em,tex,a,m));
 puts("PASS: press/partial viewport/scale/cache-anchor source and coverage agree at nine points; invalid transforms rejected");
}
