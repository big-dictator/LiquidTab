#pragma once
#include <cmath>
#include <mutex>
namespace home_dock {
// A bounded correction of the native position argument, measured at the real
// painted material. Semantics and the native screen safe-area have different
// origins on some devices. Never infer that offset from a model or screenshot.
class MarginAlignment {
 std::mutex lock_;unsigned generation_=0,round_=0,samples_=0,requests_=0;
 double last_=0,correction_=0,candidate_=0;
 bool finished_=false;
 public:
 void reset(){std::lock_guard<std::mutex>g(lock_);generation_=0;round_=samples_=requests_=0;correction_=candidate_=0;finished_=false;}
 double correction(){std::lock_guard<std::mutex>g(lock_);return correction_;}
 bool observe(unsigned generation,bool settled,double viewport_w,double viewport_h,double scale,
              double parent_h,double desired_w,double desired_margin,double x,double y,double w,double h){
  const double inputs[]={viewport_w,viewport_h,scale,parent_h,desired_w,desired_margin,x,y,w,h};
  for(double v:inputs)if(!std::isfinite(v))return false;
  const double tolerance=std::fmax(1.,.25*scale);
  if(!settled||scale<=0||parent_h<=0||viewport_w<=0||viewport_h<=0||desired_margin<0||
     std::abs(x-viewport_w/2)>tolerance||std::abs(w-desired_w*scale)>tolerance||
     std::abs(h-parent_h*scale)>tolerance)return false; // reject unlock/resize/scaled frames
  const double error=(viewport_h-y-h/2)/scale-desired_margin;
  if(std::abs(error)>parent_h/2)return false;
  std::lock_guard<std::mutex>g(lock_);
  if(generation<generation_||round_>=2)return false;
  if(generation_!=generation){generation_=generation;samples_=requests_=0;candidate_=0;finished_=false;}
  if(finished_||candidate_!=0)return false;
  // Moving content can keep changing Y even at the final scale. Stop
  // requesting frames, but allow later natural paints to settle.
  if(!samples_||std::abs(error-last_)*scale>.25){
   last_=error;samples_=1;
   if(requests_>=2)return false;
   ++requests_;return true;
  }
  if(++samples_<2)return true;
  if(std::abs(error)<=.05){finished_=true;return false;}
  candidate_=error;return true;
 }
 bool consume(unsigned generation,double* stack_correction=nullptr){
  std::lock_guard<std::mutex>g(lock_);
  if(generation_!=generation||candidate_==0)return false;
  // The LayerPosition and the retained Stack must never both apply a shift.
  if(stack_correction)*stack_correction+=candidate_;else correction_+=candidate_;
  candidate_=0;++round_;samples_=0;finished_=true;return true;
 }
 void discard(unsigned generation){
  std::lock_guard<std::mutex>g(lock_);
  if(generation_==generation){candidate_=0;samples_=0;}
 }
 // A user update starts a new bounded verification, keeping the native-origin
 // correction; it must not relearn the already shifted margin as the baseline.
 void rearm(){std::lock_guard<std::mutex>g(lock_);round_=samples_=requests_=0;candidate_=0;generation_=0;finished_=false;}
};
}
