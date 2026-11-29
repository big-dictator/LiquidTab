#include <cassert>
#include "inprocess/home_worker_timing.h"

int main(){
 HomeWorkerTiming timing;
 assert(timing.timeout(0,false,false)==-1);
 assert(timing.timeout(0,true,true)==0);

 bool pending=false;
 unsigned refreshed=0,reported=0;
 for(int64_t now=0;now<=1000;++now){
  // Draws arrive faster than either worker deadline.
  if(now<870&&now%8==0)pending=true;
  if(refreshed<4&&timing.refresh_due(now)){
   assert(now==refreshed*250);
   ++refreshed;
   timing.refreshed(now);
  }
  if(pending&&timing.draw_due(now)){
   assert(now==reported*250);
   ++reported;
   pending=false;
   timing.reported(now);
  }
  const auto timeout=timing.timeout(now,refreshed<4,pending);
  assert(timeout>=-1&&timeout<=250);
  if(now==870)assert(timeout==130); // Flush the last draw without another wake.
 }
 assert(refreshed==4&&reported==5&&!pending);
 assert(timing.timeout(1000,false,false)==-1);
}
