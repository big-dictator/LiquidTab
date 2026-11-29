#pragma once
#include <stdint.h>
#include <string.h>
#include <mutex>
#include "dock_geometry_settings.h"
#include "desktop_edge_settings.h"
#include "glass_refraction_policy.h"
// Fixed, bounded own-Binder payload. Never an Android framework transaction map.
static constexpr uint32_t home_magic=0x4c544831,home_protocol=14;
static constexpr unsigned home_config_size=26;
static uint64_t home_widget_decoration(const int*c){
 return c[0]&&c[3]&&c[8] ? uint64_t(unsigned(c[18]))|(uint64_t(unsigned(c[19]))<<32) : 0;
}
static uint64_t home_widget_decoration_drawables(const int*c){
 return home_widget_decoration(c)&&c[22]>0&&c[23]>0&&c[22]!=c[23] ?
  uint64_t(unsigned(c[22]))|(uint64_t(unsigned(c[23]))<<32) : 0;
}
static uint64_t home_calendar_tint_rule(const int*c){
 return c[0]&&c[3]&&c[8]&&c[24]>0&&(uint32_t(c[25])>>24)==255 ?
  uint64_t(unsigned(c[24]))|(uint64_t(unsigned(c[25]))<<32) : 0;
}
static bool home_peer_allowed(unsigned appid,unsigned target_uid,unsigned peer_uid){
 return appid>=10000&&appid<100000&&target_uid>=10000&&peer_uid==target_uid/100000*100000+appid;
}
static bool home_config_valid(const int*c){
 const int maxima[]={1,10000,10000,1,100,home_glass_refraction::kMaxPercent,255,100,1,200,home_dock::kMaxHeightPercent,200,home_desktop_edge::kMaxPacked,100,1600,100,200,200,INT32_MAX,INT32_MAX};
 for(unsigned i=0;i<sizeof(maxima)/sizeof(*maxima);i++)if(c[i]<0||c[i]>maxima[i])return false;
 return c[22]>=0&&c[23]>=0&&c[24]>=0&&(c[6]&127)<=100&&c[10]>=int(home_dock::kMinHeightPercent)&&home_desktop_edge::valid(c[12]);
}
// Binder callbacks only enqueue. The single renderer worker consumes newest
// revisions; an older registration reply must not overwrite a concurrent push.
struct HomeConfigInbox {
 std::mutex mutex;int values[home_config_size]{};int64_t revision=0;
 bool submit(int64_t next,const int*c){
  if(next<=0||!home_config_valid(c))return false;
  std::lock_guard<std::mutex>hold(mutex);
  if(next>revision){revision=next;memcpy(values,c,sizeof(values));}return true;
 }
 int64_t latest(int64_t after,int*c){
  std::lock_guard<std::mutex>hold(mutex);if(revision<=after)return 0;
  memcpy(c,values,sizeof(values));return revision;
 }
};
// A native launcher constructs and caches Dart widget/layout objects. Its
// ownership modes must change at a fresh process boundary, in both directions.
// Numeric parameter changes keep the current process and its verified bindings.
struct HomeActivationPolicy {
 bool known=false,master=false,liquid=false;
 uint64_t decoration=0,drawables=0;
 bool needs_reload(const int*c){
  const bool next_master=c[0]!=0,next_liquid=c[3]!=0;
  const uint64_t next_decoration=home_widget_decoration(c),next_drawables=home_widget_decoration_drawables(c);
  const bool reload=known&&(master!=next_master||(master&&next_master&&
      (liquid!=next_liquid||decoration!=next_decoration||drawables!=next_drawables)));
  known=true;master=next_master;liquid=next_liquid;decoration=next_decoration;drawables=next_drawables;return reload;
 }
};
