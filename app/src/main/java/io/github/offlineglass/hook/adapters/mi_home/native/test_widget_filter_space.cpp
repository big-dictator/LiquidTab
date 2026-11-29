#include "payload/widget_filter_space.h"
#include <assert.h>
#include <stdio.h>
using namespace home_widget_filter_space;
static void matrix(float*m,float s,float tx,float ty){for(unsigned i=0;i<16;i++)m[i]=i%5==0?1:0;m[0]=m[5]=s;m[12]=tx;m[13]=ty;}
static void check(float cw,float ch,float tx,float ty,float etx,float ety,float ss,float stx,float sty,const float*a){
 float local[]={0,0,cw,ch},c[16],e[16],s[16];matrix(c,2.75f,tx,ty);matrix(e,2.75f,etx,ety);matrix(s,ss,stx,sty);Mapping m{};assert(resolve(local,c,e,s,a,m));
 for(unsigned y=0;y<3;y++)for(unsigned x=0;x<3;x++){
  float lx=cw*x*.5f,ly=ch*y*.5f;
  float ix=(e[0]*lx+e[12]-s[12])/s[0],iy=(e[5]*ly+e[13]-s[13])/s[5];
  assert(fabsf(ix+m.offset[0]-m.lens[0]*x*.5f)<.002f);
  assert(fabsf(iy+m.offset[1]-m.lens[1]*y*.5f)<.002f);
  assert(fabsf(ix*m.desktop[0]+m.desktop[2]-(lx*c[0]+tx)*a[0]-a[2])<.002f);
  assert(fabsf(iy*m.desktop[1]+m.desktop[3]-(ly*c[5]+ty)*a[1]-a[3])<.002f);
 }
}

static void rotate(float*m,float degrees,float sx,float sy,float tx,float ty){
 matrix(m,1,tx,ty);
 float radians=degrees*.01745329252f,c=cosf(radians),s=sinf(radians);
 m[0]=c*sx;m[1]=s*sx;m[4]=-s*sy;m[5]=c*sy;
}

static void drag_transition(float angle,float width,float height){
 const float local[]={8.f,11.f,width,height};
 const float anchor[]={1.01f,1.02f,38.25f,87.75f};
 float canvas[16],effect[16],snapshot[16];
 rotate(canvas,angle,3.f,2.65f,1120.25f,1536.75f);
 rotate(effect,angle,2.85f,2.4f,44.5f,-17.25f);
 rotate(snapshot,0.f,.90f,1.04f,19.25f,35.75f);
 TiltedMapping mapping{};
 assert(resolve_tilted(local,canvas,effect,snapshot,anchor,mapping));
 assert(mapping.lens[0]==width&&mapping.lens[1]==height);
 for(float fy:{0.f,.5f,1.f})for(float fx:{0.f,.5f,1.f}){
  const float lx=local[0]+fx*width,ly=local[1]+fy*height;
  const float u=(effect[0]*lx+effect[4]*ly+effect[12]-snapshot[12])/snapshot[0];
  const float v=(effect[1]*lx+effect[5]*ly+effect[13]-snapshot[13])/snapshot[5];
  auto& t=mapping.textureToLocal;
  assert(fabsf(t[0]*u+t[2]*v+mapping.localOffset[0]-fx*width)<.001f);
  assert(fabsf(t[1]*u+t[3]*v+mapping.localOffset[1]-fy*height)<.001f);
  auto& d=mapping.textureToDesktop;
  const float x=(canvas[0]*lx+canvas[4]*ly+canvas[12])*anchor[0]+anchor[2];
  const float y=(canvas[1]*lx+canvas[5]*ly+canvas[13])*anchor[1]+anchor[3];
  assert(fabsf(d[0]*u+d[2]*v+mapping.desktopOrigin[0]-x)<.002f);
  assert(fabsf(d[1]*u+d[3]*v+mapping.desktopOrigin[1]-y)<.002f);
 }
 canvas[7]=.025f;
 assert(!resolve_tilted(local,canvas,effect,snapshot,anchor,mapping));
 canvas[7]=0;
 effect[0]=effect[1]=0;
 assert(!resolve_tilted(local,canvas,effect,snapshot,anchor,mapping));
}

int main(){float a[]={1,1,0,0};
 check(421/2.75f,421/2.75f,583.5f,1450.496f,0,0,1,-583.5f,-1450.496f,a);
 // Press crop includes caption/padding; lens is NOT stretched to 448x576.
 check(421/2.75f,421/2.75f,518.193f,1450.496f,13.5f,0,1,0,0,a);
 // Offscreen page clipping, native capture scale, 1.5k/2k coordinates.
 for(float tx:{-215.f,-.25f,0.f,1200.f,1920.f})for(float ss:{.5f,1.f,1.5f,2.f})
  check(338,339,tx,432,17,12,ss,-fmaxf(tx,0.f),-432,a);
 float anchor[]={1.001f,1.001f,75.125f,400.25f};check(338,339,0,0,0,0,1,0,0,anchor);
 float desktop[16],pass[16],texture[16];
 matrix(desktop,2.75f,518.193f,1450.496f);
 matrix(pass,2.75f,13.5f,0);
 matrix(texture,1.f,0,0);
 desktop[15]=.99989998f;desktop[10]=.94f;
 pass[5]=2.59f;texture[5]=.96f;
 const float local[]={1.f,2.f,153.09f,151.02f};
 Mapping pressed{};
 assert(resolve_viewport(local,desktop,pass,texture,anchor,pressed));
 assert(fabsf(pressed.axes[0]-pressed.axes[1])>.001f);
 for(unsigned i=0;i<2;i++){
  const unsigned d=i?5:0,t=12+i;
  for(float fraction:{0.f,.5f,1.f}){
   const float l=local[i]+fraction*local[i+2];
   const float tex=(component(pass,d)*l+component(pass,t)-component(texture,t))/component(texture,d);
   const float screen=(component(desktop,d)*l+component(desktop,t))*anchor[i]+anchor[2+i];
   assert(fabsf(tex+pressed.offset[i]-pressed.lens[i]*fraction)<.002f);
   assert(fabsf(tex*pressed.desktop[i]+pressed.desktop[2+i]-screen)<.002f);
  }
 }
 float c[16];matrix(c,1,0,0);Mapping m;float r[]={0,0,100,100};c[4]=.1f;assert(!resolve(r,c,c,c,a,m));
 for(float tilt:{0.f,.02f,2.75f,-9.f,12.f,0.f}){
  drag_transition(tilt,148.f,148.f);
  drag_transition(tilt,360.f,328.f);
 }
 puts("filter-space: original scenes, press and tilted drag handoff passed");
}
