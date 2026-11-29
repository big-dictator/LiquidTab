#pragma once
#include "semantic_contract.h"
#include <mutex>
#include <cmath>
namespace home_dock {
// Observe only our already verified native snapshot. Wallpaper/content updates
// do not rearm a tree walk; a first ready owner or recreated viewport does.
class BindingLifecycle {
 std::mutex mutex;bool known=false;int32_t owner=0;float width=0,height=0;
 public:
 bool observe(const home_semantics::Snapshot&s){
  if(!s.has_hotseat||!std::isfinite(s.viewport[0])||!std::isfinite(s.viewport[1])||s.viewport[0]<=0||s.viewport[1]<=0||
   !std::isfinite(s.hotseat.bounds[0])||!std::isfinite(s.hotseat.bounds[1])||!std::isfinite(s.hotseat.bounds[2])||!std::isfinite(s.hotseat.bounds[3])||
   s.hotseat.bounds[2]<=s.hotseat.bounds[0]||s.hotseat.bounds[3]<=s.hotseat.bounds[1])return false;
  std::lock_guard<std::mutex>hold(mutex);
  const bool changed=!known||owner!=s.hotseat.id||width!=s.viewport[0]||height!=s.viewport[1];
  known=true;owner=s.hotseat.id;width=s.viewport[0];height=s.viewport[1];return changed;
 }
 void reset(){std::lock_guard<std::mutex>hold(mutex);known=false;}
};
}
