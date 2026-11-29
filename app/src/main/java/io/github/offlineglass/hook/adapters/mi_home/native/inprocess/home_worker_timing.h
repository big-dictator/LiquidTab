#pragma once
#include <stdint.h>

// Frame observers can wake the worker, but only their own deadline advances.
struct HomeWorkerTiming {
 static constexpr int64_t interval_ms=250;
 int64_t refresh_at=0,draw_at=0;

 bool refresh_due(int64_t now)const{return now>=refresh_at;}
 bool draw_due(int64_t now)const{return now>=draw_at;}
 void refreshed(int64_t now){refresh_at=now+interval_ms;}
 void reported(int64_t now){draw_at=now+interval_ms;}

 int timeout(int64_t now,bool refreshing,bool draw_pending)const{
  int64_t next=-1;
  if(refreshing)next=refresh_at;
  if(draw_pending&&(next<0||draw_at<next))next=draw_at;
  if(next<0)return -1;
  return next<=now?0:int(next-now);
 }
};
