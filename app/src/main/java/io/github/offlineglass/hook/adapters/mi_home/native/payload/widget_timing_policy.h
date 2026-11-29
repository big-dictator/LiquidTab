#pragma once
#include <stdint.h>
namespace home_widget_timing {
// Mild delay, with unchanged endpoints and a strictly positive derivative.
// This changes widget opacity only; the app surface and motion stay native.
inline double closing_alpha(double a){return a>=0&&a<=1?a*(0.5+0.5*a):a;}
struct Key{uint64_t heap;int64_t first,second;};
inline bool equal(Key a,Key b){return a.heap==b.heap&&a.first==b.first&&a.second==b.second;}
struct Row{Key key{};uint64_t image_frame=0,hidden_frame=0;int64_t token=0;bool used=false,visible=false,holding=false,moving=false;};
class Handoffs{
 Row rows[128]{};unsigned next=0;
 public:
 void clear(){for(auto&r:rows)r=Row{};next=0;}
 Row&find(Key key){for(auto&r:rows)if(r.used&&equal(r.key,key))return r;auto&r=rows[next++%128];r=Row{};r.used=true;r.key=key;return r;}
 void emitted(Key key,uint64_t frame,bool moving=false){auto&r=find(key);r.image_frame=frame;r.moving|=moving;}
 bool source(Key key,int64_t token,bool visible,uint64_t frame){
  auto&r=find(key);
  if(visible){if(!r.visible){r.moving=false;r.image_frame=0;}r.visible=true;r.holding=false;r.token=token;return false;}
  if(r.visible){r.visible=false;r.holding=true;r.hidden_frame=frame;r.token=token;}
  // A prepared image is not yet a visible moving flight. Keep only the cached
  // source overlay until the original flight geometry starts moving. Never
  // prolong the live child or retain a stationary duplicate during the flight.
  if(!r.holding||r.token!=token)return false;
  if(frame<r.hidden_frame||frame-r.hidden_frame>=12||r.moving){r.holding=false;return false;}
  return true;
 }
};
}
