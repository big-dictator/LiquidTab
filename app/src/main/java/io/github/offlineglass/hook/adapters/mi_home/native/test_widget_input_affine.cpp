#include <cassert>
#include <cstdio>
#include "payload/widget_input_affine.h"
void matrix(float*m,float x,float y,float tx,float ty){for(int i=0;i<16;i++)m[i]=i%5==0?1:0;m[0]=x;m[5]=y;m[12]=tx;m[13]=ty;}
void check(float*s,float*e,float*c){float out[4];assert(home_widget_input::resolve(s,e,c,out));for(int y=0;y<3;y++)for(int x=0;x<3;x++){
 float gx=x*540.f,gy=y*1200.f;float shaderX=c[0]*gx+c[12],shaderY=c[5]*gy+c[13];float inputX=shaderX*out[0]+out[2],inputY=shaderY*out[1]+out[3];
 assert(fabsf((s[0]*inputX+s[12])-(e[0]*gx+e[12]))<.004f);assert(fabsf((s[5]*inputY+s[13])-(e[5]*gy+e[13]))<.004f);
}}
int main(){float s[16],e[16],c[16],out[4];matrix(c,1,1,0,0);matrix(s,1,1,-583.5,-1450.49597f);matrix(e,1,1,-583.5,-1450.49597f);check(s,e,c);assert(home_widget_input::resolve(s,e,c,out));assert(out[0]==1&&out[1]==1&&out[2]==0&&out[3]==0);
 // Local normalized texture quad and unchanged full-screen texture.
 matrix(s,1,1,-562.45123f,-1426.84692f);matrix(e,463.0975f/1080,463.0975f/2400,0,0);check(s,e,c);
 // Partial viewport crop, cache/local target and independent matrix scaling.
 matrix(s,.8,.8,0,-426.496f);matrix(e,.8,.8,-124.5,-426.496f);check(s,e,c);matrix(c,1.25,.75,13,-17);check(s,e,c);matrix(s,1,1,0,0);matrix(e,1,1,0,0);matrix(c,1,1,0,0);check(s,e,c);
 c[0]=0;assert(!home_widget_input::resolve(s,e,c,out));matrix(c,1,1,0,0);e[4]=.1;assert(!home_widget_input::resolve(s,e,c,out));matrix(e,1,1,0,0);s[12]=NAN;assert(!home_widget_input::resolve(s,e,c,out));puts("PASS: identity preserves baseline; nine-point native transform correspondence; scaled/local/cropped/cache cases and invalid transforms");}
