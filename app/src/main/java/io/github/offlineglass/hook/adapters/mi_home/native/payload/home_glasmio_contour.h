#pragma once
#include <cmath>
#include "native_shape.h"

// Glasmio 0.1.6 GlassSdf.kt, regular continuous rectangle. Work in units
// of each corner radius. The shader evaluates this same field in pixels.
namespace home_glasmio {
constexpr float reach=1.52866495f;
constexpr unsigned segments=64;
inline float unit(float v){return v<0?0:v>1?1:v;}
struct Corner {
 float sx,sy,cx,cy,strength;
 Corner(float halfWidth,float halfHeight,float rx,float ry,unsigned percent){
  sx=std::fmin(reach,halfWidth/rx);
  sy=std::fmin(reach,halfHeight/ry);
  cx=unit(2.89155704f*(1-sx/reach));
  cy=unit(2.89155704f*(1-sy/reach));
  strength=percent*.01f;
 }

 // A short side truncates the extended shoulder. Ease into the tangent at
 // the symmetry axis so the two half-corners meet without a subpixel notch.
 static float tangent(float bend,float span,float gap){
  if(span>=reach)return bend;
  const float k=unit(1-(span-gap)/(reach-span));
  return bend+(1-bend)*k*k*(3-2*k);
 }
 // x/y are inward distances from the two adjacent sides. Only the sign
 // is used to locate the outline. Extend the shoulders beyond 100% within
 // their tangent points, without switching to a different curve family.
 float distance(float x,float y)const{
  const float qx=std::fmax(1-x,0.f),qy=std::fmax(1-y,0.f);
  const float round=std::sqrt(qx*qx+qy*qy)-1+std::fmin(1-std::fmin(x,y),0.f);
  if(strength==0)return round;
  if(strength>1){
   const float shoulder=unit(1-x/sx)*unit(1-y/sy);
   const float stretch=1+1.3f*(strength-1)*shoulder*shoulder;
   x*=stretch;y*=stretch;
  }
  const float a=std::fmax(1-x/reach,0.f),b=std::fmax(1-y/reach,0.f);
  const float t=std::fmin(a,b)/std::fmax(std::fmax(a,b),1e-6f);
  const float d=std::sqrt(a*a+b*b);
  const float p=((((-.926054f*t+3.15601f)*t-3.64122f)*t+1.26803f)*t+.268531f)*t*t;
  const float raw=d+1-1/(1-p*unit(d));
  const float weight=unit((b>a?1.f:-1.f)*(t-1)+.5f);
  const float u=std::fmax(1-x,0.f),v=std::fmax(1-y,0.f);
  const float alt=1+(std::sqrt(u*u+v*v)-1)/reach;
  const float base=reach+(1-reach)*std::fmax(cx,cy);
  const float tx=tangent(cx,sx,x),ty=tangent(cy,sy,y);
  const float field=std::fmin(base-std::fmin(x,y),0.f)+reach*(raw-1+(alt-raw)*(tx+(ty-tx)*weight));
  return strength>=1?field:round+(field-round)*strength;
 }

 // Sample from the centre of the expanded corner, not the circle centre.
 // The straight-to-curve tangent can start 1.529 radii from the vertex.
 home_shape::Point point(unsigned j,unsigned count)const{
  if(!j)return {0,sy};
  if(j==count)return {sx,0};
  // Concentrate vertices around the diagonal where the strongest shoulder bends.
  const float theta=j*(1.57079632679f/count);
  const float angle=theta+.075f*std::sin(4*theta);
  const float x=std::cos(angle),y=std::sin(angle);
  float lo=0,hi=1/std::fmax(x,y);
  for(int iter=0;iter<16;++iter){
   const float k=(lo+hi)*.5f;
   if(distance(sx*(1-k*x),sy*(1-k*y))>0)hi=k;else lo=k;
  }
  return {sx*(1-lo*x),sy*(1-lo*y)};
 }
};
}
