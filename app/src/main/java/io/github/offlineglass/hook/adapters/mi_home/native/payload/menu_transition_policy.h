#pragma once
#include <math.h>
namespace home_menu_transition {
struct Rect {double left,top,right,bottom;};
struct Frame {double left,top,width,height,scale,radius,alpha,target_width,target_height;};
inline double clamp(double x,double a,double b){return x<a?a:x>b?b:x;}
inline bool finite(const Rect&r){return isfinite(r.left)&&isfinite(r.top)&&isfinite(r.right)&&isfinite(r.bottom)&&r.right>r.left&&r.bottom>r.top;}
// Native supplies measured bounds and lifecycle. This module owns the
// complete visual frame: rigid content scale, placement, clip and opacity.
inline bool frame(Rect end,Rect anchor,double progress,double height_ratio,bool top_aligned,double end_radius,Frame&out){
 if(!finite(end)||!finite(anchor)||!isfinite(progress)||!isfinite(height_ratio)||height_ratio<=0||!isfinite(end_radius)||end_radius<0)return false;
 double w=end.right-end.left,h=end.bottom-end.top;
 // Native initRect stores H/W, used by its collapsing-height animation.
 // Our rigid frame uses the measured target H directly in either direction.
 if(fabs(height_ratio-h/w)>fmax(1.,height_ratio)*.00001)return false;
 (void)top_aligned;
 double t=clamp(progress,0,1),q=1-t,ease=1-q*q*q,scale=.92+.08*ease;
 double px=clamp((anchor.left+anchor.right)/2,end.left,end.right),py=clamp((anchor.top+anchor.bottom)/2,end.top,end.bottom);
 out={px+(end.left-px)*scale,py+(end.top-py)*scale,w*scale,h*scale,scale,clamp(end_radius,0,fmin(w,h)/2)*scale,ease,w,h};
 if(t==1){out.left=end.left;out.top=end.top;out.width=w;out.height=h;out.scale=1;out.alpha=1;}
 return true;
}
struct Slots {
 struct Slot {unsigned thread=0;bool pending=false,applied=false,timeline=false;double started=0;Frame frame;};Slot values[8];
 Slot* find(unsigned thread,bool create){if(!thread)return nullptr;for(auto&s:values){unsigned owner=__atomic_load_n(&s.thread,__ATOMIC_ACQUIRE);if(owner==thread)return &s;if(create&&!owner&&__atomic_compare_exchange_n(&s.thread,&owner,thread,false,__ATOMIC_ACQ_REL,__ATOMIC_ACQUIRE))return &s;}return nullptr;}
};
}
