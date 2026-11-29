#pragma once
#include <math.h>
#include <stdint.h>

namespace home_widget_return {
struct Rect {
 float left, top, right, bottom;
 float width() const{return right-left;}
 float height() const{return bottom-top;}
 bool valid() const{
  return isfinite(left)&&isfinite(top)&&isfinite(right)&&isfinite(bottom)&&width()>0&&height()>0;
 }
};
inline bool within(Rect inner,Rect outer,float epsilon=0){
 return inner.valid()&&outer.valid()&&inner.left>=outer.left-epsilon&&inner.top>=outer.top-epsilon&&
        inner.right<=outer.right+epsilon&&inner.bottom<=outer.bottom+epsilon;
}
inline Rect intersect(Rect a,Rect b){
 return {fmaxf(a.left,b.left),fmaxf(a.top,b.top),fminf(a.right,b.right),fminf(a.bottom,b.bottom)};
}
inline Rect map(Rect x,Rect source,Rect target){
 const float sx=target.width()/source.width(),sy=target.height()/source.height();
 return {target.left+(x.left-source.left)*sx,target.top+(x.top-source.top)*sy,
         target.left+(x.right-source.left)*sx,target.top+(x.bottom-source.top)*sy};
}
inline bool active(uint64_t phase,uint64_t now,unsigned max_age){
 const uint64_t ms=phase>>1;
 return ms&&now>=ms&&now-ms<=max_age;
}
// MAML's widget manager submits its GPU snapshot before a Hero callback
// exists. Keep that bounded request eligible separately from the short flight.
inline uint64_t capture_ticket(uint64_t flight,uint64_t request_ms,uint64_t now){
 const uint64_t prepare=request_ms&&now>=request_ms&&now-request_ms<=2500?request_ms<<1:0;
 const uint64_t hero=active(flight,now,850)?flight:0;
 return hero>prepare?hero:prepare;
}
inline bool capture_budget(uint64_t width,uint64_t height){
 return width>0&&height>0&&width<=1280&&height<=1280&&width*height<=1024u*1024u;
}
inline bool render_budget(Rect rect,Rect viewport){
 return within(rect,viewport)&&rect.width()*rect.height()<=viewport.width()*viewport.height()*.37f;
}
}
