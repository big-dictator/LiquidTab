#pragma once
#include <cmath>
#include <cstdint>
#include <cstring>
#include "dock_geometry_settings.h"

namespace home_dock {
inline bool store_height_result(void*saved_vectors,uint32_t load,double value){
    if(!saved_vectors||(load&0xffe00fe0u)!=0xfc400000u)return false;
    auto*slot=static_cast<unsigned char*>(saved_vectors)+(load&31u)*16;
    std::memcpy(slot,&value,sizeof(value));std::memset(slot+8,0,8);return true;
}
struct Geometry { double inset, margin, scale, width, height; };
// All inputs come from native layout/semantics. Units are converted once here.
inline bool resolve(double viewport_w, double viewport_h, const float owner[4],
                    double logical_screen_w, double parent_w, double parent_h,
                    Geometry& out, double maximum_margin = -1, int percent = 100, double previous_h = 0, double native_h = 0,
                    bool same_bound_owner = false) {
    const double values[]={viewport_w,viewport_h,logical_screen_w,parent_w,parent_h,
                           owner[0],owner[1],owner[2],owner[3]};
    for(double v:values)if(!std::isfinite(v))return false;
    if(viewport_w<=0||viewport_h<=0||logical_screen_w<=0||parent_w<=0||parent_h<=0)return false;
    const double scale=viewport_w/logical_screen_w;
    const double owner_h=(owner[3]-owner[1])/scale;
    if(owner_h<=0 || (!same_bound_owner && std::abs(owner_h-parent_h)>1 &&
       std::abs(owner_h-previous_h)>1 && std::abs(owner_h-native_h)>1) ||
       std::abs((owner[0]+owner[2])/2-viewport_w/2)>scale ||
       owner[1]<viewport_h*.7 || owner[3]>viewport_h+scale*.001)return false;
    if(percent<0||percent>100||!std::isfinite(maximum_margin))return false;
    // The maximum is the UNMODIFIED native grid margin, never the already moved
    // semantic owner. Reapplying a percentage must not shrink it a second time.
    if(maximum_margin<0){if(percent!=100)return false;maximum_margin=(viewport_h-owner[3])/scale;}
    // The native margin and the selected height are independent. Validate
    // the resulting inset against the viewport, not against the Dock height.
    if(maximum_margin<0||maximum_margin>=logical_screen_w/2)return false;
    const double margin=maximum_margin*percent/100.;
    const double parent_edge=(logical_screen_w-parent_w)/2;
    const double inset=margin-parent_edge;
    const double width=parent_w-2*inset;
    // Positioned permits negative insets: at zero the glass fills the viewport
    // while the native icon cells remain within its full parent hit region.
    if(parent_edge<0||inset < -parent_edge||width<=0||width>logical_screen_w+.001)return false;
    out={inset,margin,scale,width,parent_h};return true;
}
inline double height(double native_height,double icon_extent,int percent){
    if(!std::isfinite(native_height)||!std::isfinite(icon_extent)||native_height<=0||icon_extent<0||percent<int(kMinHeightPercent)||percent>int(kMaxHeightPercent))return native_height;
    return std::fmax(native_height*percent/100.,std::fmin(native_height,icon_extent));
}
class ParentHeightRecovery {
    static constexpr unsigned max_retries = 2;
    unsigned retries_ = 0;
    bool waiting_ = false;
public:
    enum class Action { None, WaitForLayout, Refresh };
    void reset() { retries_ = 0; waiting_ = false; }
    static bool mismatch(double actual, double target) {
        return std::isfinite(actual)&&std::isfinite(target)&&actual>0&&target>0&&
               std::abs(actual-target)>.25;
    }
    bool can_retry() const { return retries_ < max_retries; }
    Action check(double actual, double target) {
        if(!mismatch(actual,target)){ reset();return Action::None; }
        if(!can_retry())return Action::None;
        if(!waiting_){ waiting_=true;return Action::WaitForLayout; }
        waiting_=false;
        ++retries_;
        return Action::Refresh;
    }
};
inline double centered_offset(double parent_height,double native_cell_height){
    return (parent_height-native_cell_height)/2;
}
// With square icons, equal inner padding on four sides reduces to an endpoint
// center distance of dock_width - dock_height; the icon size cancels out.
inline double horizontal_shift(double width,double height,double native_step,int count,int index){
    if(count<2||index<0||index>=count)return 0;
    return ((width-height)-(count-1)*native_step)*(double(index)/(count-1)-.5);
}
}
