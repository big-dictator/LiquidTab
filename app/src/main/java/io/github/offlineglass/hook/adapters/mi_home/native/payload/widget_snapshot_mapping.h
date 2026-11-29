#pragma once
#include <stdint.h>
#include <math.h>
#include "role_cache_policy.h"
#include "native_shape.h"
namespace home_widget_snapshot {
struct Frame {float x,y,w,h;}; // native physical center and extent
inline bool valid(Frame f){return isfinite(f.x)&&isfinite(f.y)&&isfinite(f.w)&&isfinite(f.h)&&f.w>0&&f.h>0;}
inline bool same(Frame a,Frame b){return a.x==b.x&&a.y==b.y&&a.w==b.w&&a.h==b.h;}
inline bool mapping(Frame desktop,Frame capture,float*out){
 if(!valid(desktop)||!valid(capture))return false;
 out[0]=desktop.w/capture.w;out[1]=desktop.h/capture.h;
 out[2]=desktop.x-desktop.w*.5f-(capture.x-capture.w*.5f)*out[0];
 out[3]=desktop.y-desktop.h*.5f-(capture.y-capture.h*.5f)*out[1];
 for(unsigned i=0;i<4;i++)if(!isfinite(out[i]))return false;
 return true;
}
struct Contour {
 home_shape::Rect bounds{};
 home_shape::Radii radii{};
 unsigned role=0;
 bool circular=false;
};
struct Row {uint64_t layer=0;Frame latest{},settled{};float local_width=0,local_height=0;bool stable=false;Contour contour{};};
struct Anchors {
 Row rows[128]{};unsigned cursor=0;float width=0,height=0;
 home_role_cache::ObjectIndex<128,256,uint64_t> by_layer;
 void viewport(float w,float h){if(width!=w||height!=h){for(auto&r:rows)r={};by_layer={};cursor=0;width=w;height=h;}}
 unsigned slot(uint64_t layer)const{
  return by_layer.find(layer,[this](unsigned i,uint64_t id){return rows[i].layer==id;});
 }
 void observe(uint64_t layer,Frame f,float local_width,float local_height,const Contour* contour=nullptr){
  if(!isfinite(local_width)||!isfinite(local_height)||local_width<=0||local_height<=0)return;
  if(!layer||!valid(f)||f.x-f.w*.5f<-.25f||f.y-f.h*.5f<-.25f||f.x+f.w*.5f>width+.25f||f.y+f.h*.5f>height+.25f)return;
  unsigned index=slot(layer);
  if(index==128){
   index=cursor++&127;
   by_layer.replace(index,rows[index].layer,layer);
   rows[index]={};rows[index].layer=layer;
  }
  Row*row=&rows[index];
  if(fabsf(row->local_width-local_width)>.001f||fabsf(row->local_height-local_height)>.001f){
   row->stable=false;row->latest={};row->local_width=local_width;row->local_height=local_height;row->contour={};
  }
  // Intrinsic dimensions and viewport own layout invalidation. Press/unlock
  // transforms only change the painted extent; even a motionless held press
  // must never become the canonical desktop crop. Also reject a spring's
  // near-rest samples: a quarter-pixel epsilon admitted fractional drift.
  if(row->stable&&(f.w!=row->settled.w||f.h!=row->settled.h))return;
  if(contour&&home_surface_role::widget(contour->role))row->contour=*contour;
  if(same(row->latest,f)){row->settled=f;row->stable=true;}
  row->latest=f;
 }
 bool reference(uint64_t layer,float local_width,float local_height,Frame&out)const{
  const auto i=slot(layer);if(i==128)return false;
  const auto&r=rows[i];
  if(!(fabsf(r.local_width-local_width)<.001f&&fabsf(r.local_height-local_height)<.001f))return false;
  out=r.stable?r.settled:r.latest;return valid(out);
 }
 bool lookup(uint64_t layer,Frame capture,float local_width,float local_height,float*out)const{
  Frame base{};
  return reference(layer,local_width,local_height,base)&&mapping(base,capture,out);
 }
 bool lookup_contour(uint64_t layer,home_shape::Rect bounds,Contour&out)const{
  const auto i=slot(layer);if(i==128)return false;
  const auto& contour=rows[i].contour;
  const auto& old=contour.bounds;
  if(!contour.role||!(fabsf(old.left-bounds.left)<=.05f&&fabsf(old.top-bounds.top)<=.05f&&
     fabsf(old.right-bounds.right)<=.05f&&fabsf(old.bottom-bounds.bottom)<=.05f))return false;
  out=contour;return true;
 }
};
}
