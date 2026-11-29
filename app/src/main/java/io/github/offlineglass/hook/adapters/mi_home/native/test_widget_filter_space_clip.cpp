#include "payload/widget_filter_space.h"
#include "payload/widget_runtime_mapping.h"
#include <stdio.h>
#include <stdlib.h>
static void near(float a,float b){if(fabsf(a-b)>.003f){fprintf(stderr,"actual %.9f expected %.9f\n",a,b);exit(1);}}
static void matrix(float*m,float s,float tx,float ty){for(unsigned i=0;i<16;i++)m[i]=i%5==0?1:0;m[0]=m[5]=s;m[12]=tx;m[13]=ty;}
static void compare(float width,float height,float scale,float x,float y,float sampleScale,float sampleX,float sampleY,const float*anchor){
 float local[]={0,0,width,height},canvas[16],effect[16],snapshot[16];matrix(canvas,scale,x,y);matrix(effect,scale,0,0);matrix(snapshot,sampleScale,sampleX,sampleY);
 home_widget_filter_space::Mapping actual{};if(!home_widget_filter_space::resolve_viewport(local,canvas,effect,snapshot,anchor,actual))exit(2);
 float frame[]={x+width*scale/2,y+height*scale/2,width*scale,height*scale};
 home_widget_runtime::Mapping accepted{};if(!home_widget_runtime::resolve(frame,snapshot,anchor,accepted))exit(3);
 // Independent oracle: retain the previously accepted native clipped-prefix
 // contract instead of checking the new matrix algebra against itself.
 for(unsigned i=0;i<2;i++){near(actual.offset[i],accepted.offset[i]);near(actual.lens[i],accepted.lens[i]);}
 for(unsigned i=0;i<4;i++)near(actual.desktop[i],accepted.sample[i]);
 for(unsigned iy=0;iy<3;iy++)for(unsigned ix=0;ix<3;ix++){
  float p[]={-accepted.offset[0]+accepted.lens[0]*ix*.5f,-accepted.offset[1]+accepted.lens[1]*iy*.5f};
  near(p[0]*actual.desktop[0]+actual.desktop[2],(x+width*scale*ix*.5f)*anchor[0]+anchor[2]);
  near(p[1]*actual.desktop[1]+actual.desktop[3],(y+height*scale*iy*.5f)*anchor[1]+anchor[3]);
 }
}
int main(){float id[]={1,1,0,0};
 // R160 live failure: same complete 882.55px lens, left111px clipped away.
 compare(337.818176f,339.272736f,2.61249995f,-110.960876f,707.121155f,1,0,-707.121155f,id);
 // Accepted clock static and held-press mappings must remain identical.
 compare(153.090912f,153.090912f,2.75f,583.5f,1450.49597f,1,-583.5f,-1450.49597f,id);
 compare(153.090912f,153.090912f,2.75f,526.393188f,1450.49597f,1,0,0,id);
 unsigned count=3;
 for(float scale:{1.f,2.6125f,2.75f,3.5f,4.f})for(float x:{-400.f,-124.5f,-.001f,0.f,.001f,70.f,1200.f})for(float ss:{.5f,1.f,2.f}){
  compare(338,339,scale,x,707,ss,-fmaxf(x,0.f),-707,id);++count;
 }
 float anchor[]={1.001f,1.001f,75.125f,400.25f};
 compare(338,339,2.75f,-124.5f,-166.5f,1,0,0,anchor);++count;
 printf("%u native viewport cases: accepted crop, nine points, clock and anchor preserved\n",count);
}
