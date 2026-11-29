#pragma once
#include "native_menu_frame.h"
#include <string.h>
namespace home_menu_curve {
// Actual native clip, in screen pixels; scale is logical -> physical.
struct Clip {double left,top,width,height,scale,radius_x,radius_y;};
inline bool matches(const home_native_menu::Frame& f,const Clip& c){
 if(!home_native_menu::valid(f)||f.width<=0||f.height<=0)return false;
 for(double v:{c.left,c.top,c.width,c.height,c.scale,c.radius_x,c.radius_y})if(!isfinite(v))return false;
 if(c.scale<=0||c.width<=0||c.height<=0||c.radius_x<=0||c.radius_y<=0)return false;
 // RoundRect normalizes a uniform radius when the animated height is tiny.
 // Keep that measured radius, including the normalization, without inflation.
 double r=fmin(f.radius,fmin(f.width,f.height)*.5)*c.scale;
 const double tolerance=.25; // subpixel comparison, independent of screen size
 return fabs(c.left-f.left*c.scale)<=tolerance&&fabs(c.top-f.top*c.scale)<=tolerance&&
  fabs(c.width-f.width*c.scale)<=tolerance&&fabs(c.height-f.height*c.scale)<=tolerance&&
  fabs(c.radius_x*c.scale-r)<=tolerance&&fabs(c.radius_y*c.scale-r)<=tolerance;
}
// POD only: no managed references or cross-frame target objects.
struct Frames {
 home_native_menu::Frame frames[64]{};unsigned count=0,next=0;
 void publish(const home_native_menu::Frame& f){frames[next++&63]=f;if(count<64)++count;}
 bool contains(const Clip& c)const{
  for(unsigned i=0;i<count;++i)if(matches(frames[(next-i-1)&63],c))return true;
  return false;
 }
};
}
