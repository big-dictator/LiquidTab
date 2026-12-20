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
// Only used at the individually verified Hotseat Stack construction site.
// A semantic rectangle may include the title, lag the constraints or be absent
// during the first build. Never use it as the actual layout box in this path.
inline bool resolve_stack(double screen,double parent,double height,double maximum,
                          unsigned percent,double scale,Geometry& out){
    if(!(std::isfinite(screen)&&std::isfinite(parent)&&std::isfinite(height)&&
         std::isfinite(maximum)&&std::isfinite(scale))||screen<=0||scale<=0||
         parent<screen*.5||parent>screen+1./scale||height<=0||height>=parent||
         maximum<0||maximum>=screen*.5||percent>100)return false;
    const double margin=maximum*percent/100.;
    const double width=screen-2*margin;
    if(width<height)return false;
    out={(parent-width)*.5,margin,scale,width,height};
    return true;
}
// All inputs come from native layout/semantics. Units are converted once here.
inline bool resolve(double viewport_w, double viewport_h, const float owner[4],
                    double logical_screen_w, double parent_w, double parent_h,
                    Geometry& out, double maximum_margin = -1, int percent = 100, double previous_h = 0, double native_h = 0,
                    bool same_bound_owner = false, double target_h = 0) {
    const double values[]={viewport_w,viewport_h,logical_screen_w,parent_w,parent_h,
                           owner[0],owner[1],owner[2],owner[3]};
    for(double v:values)if(!std::isfinite(v))return false;
    if(viewport_w<=0||viewport_h<=0||logical_screen_w<=0||parent_w<=0||parent_h<=0)return false;
    const double scale=viewport_w/logical_screen_w;
    const double owner_h=(owner[3]-owner[1])/scale;
    // A re-created semantic owner can already report the newly committed
    // height while this build still has the old parent constraints.
    const bool committed=std::isfinite(target_h)&&target_h>0&&std::abs(owner_h-target_h)<=1;
    if(owner_h<=0 || (!same_bound_owner && !committed && std::abs(owner_h-parent_h)>1 &&
       std::abs(owner_h-previous_h)>1 && std::abs(owner_h-native_h)>1) ||
       std::abs((owner[0]+owner[2])/2-viewport_w/2)>scale ||
       owner[1]<viewport_h*.7 || owner[3]>viewport_h+1.0)return false;
    if(percent<0||percent>100||!std::isfinite(maximum_margin))return false;
    // The maximum is the UNMODIFIED native grid margin, never the already moved
    // semantic owner. Reapplying a percentage must not shrink it a second time.
    if(maximum_margin<0){if(percent!=100)return false;maximum_margin=std::fmax(0.,(viewport_h-owner[3])/scale);}
    // The native margin and the selected height are independent. Validate
    // the resulting inset against the viewport, not against the Dock height.
    if(maximum_margin<0||maximum_margin>=logical_screen_w/2)return false;
    const double margin=maximum_margin*percent/100.;
    const double parent_edge=(logical_screen_w-parent_w)/2;
    const double inset=margin-parent_edge;
    const double width=parent_w-2*inset;
    // Positioned permits negative insets: at zero the glass fills the viewport
    // while the native icon cells remain within its full parent hit region.
    if(parent_w>logical_screen_w+1./scale||inset < -parent_edge||width<=0||width>logical_screen_w+.001)return false;
    out={inset,margin,scale,width,parent_h};return true;
}
inline double height(double native_height,double icon_extent,int percent){
    if(!std::isfinite(native_height)||!std::isfinite(icon_extent)||native_height<=0||icon_extent<0||percent<int(kMinHeightPercent)||percent>int(kMaxHeightPercent))return native_height;
    return std::fmax(native_height*percent/100.,std::fmin(native_height,icon_extent));
}
// A verified HotSeat cell delegate can be constrained to the glass, its
// parent, or the viewport. Use identical limits at shouldRelayout and layout.
// Permit one physical pixel of independent edge rounding, not one logical dp.
struct CellWidths {
    double minimum, maximum;
    bool accepts(double value) const { return value>=minimum && value<=maximum; }
};
inline CellWidths cell_widths(double parent,double screen,const Geometry& g,double original_margin=-1){
    const double pixel=1./g.scale;
    // Some grid delegates retain the native width when the background
    // expands. Accept that width only when backed by a real native margin.
    double minimum=std::fmin(parent,g.width);
    const double native=screen-2*original_margin;
    if(original_margin>=0&&native>=g.height&&native<=screen)minimum=std::fmin(minimum,native);
    return {std::fmax(pixel,minimum-pixel),screen+pixel};
}

// Build-thread only. A delivered position can change bottom with identical
// height. Invalidate its owning Positioned once, never an old generation.
class PositionRefresh {
    unsigned generation_ = 0;
    bool pending_ = false;
public:
    void published(unsigned generation){ generation_=generation; pending_=true; }
    bool pending(unsigned generation)const{ return pending_ && generation_==generation; }
    void rebuilt(unsigned generation){ if(pending(generation)) pending_=false; }
};
// Last resort for an already constructed home when the two native grid
// reads both predate activation. Only accept a full-size unscaled owner.
// The first value is frozen until a real grid read replaces it.
inline double retained_margin(double vw,double vh,const float* bounds,double screen,
                              double parent_w,double parent_h){
    if(!bounds||!std::isfinite(vw)||!std::isfinite(vh)||!std::isfinite(screen)||
       vw<=0||vh<=0||screen<=0)return -1;
    const double scale=vw/screen;
    const double margin=(vh-bounds[3])/scale;
    if(!(margin>=0&&margin<=parent_h&&std::abs(bounds[3]-bounds[1]-parent_h*scale)<=1&&
         std::abs(bounds[2]-bounds[0]-parent_w*scale)<=1&&
         std::abs(bounds[0]+bounds[2]-vw)<=2&&bounds[1]>=vh*.7))return -1;
    return margin;
}
// When both grid reads preceded activation and the semantics include a title,
// only the unscaled, previously verified material can supply the old bottom.
// Keep no view pointers. One extra frame may be requested to confirm stability.
class InitialPaint {
    unsigned generation_=0;
    double vw_=0,vh_=0,scale_=0,w_=0,h_=0,last_=-1,result_=-1;
    bool requested_=false;
    int owner_=-1;
public:
    void arm(unsigned generation,double vw,double vh,double screen,double width,double height,int owner=-1){
        const double scale=vw/screen;
        if(owner_==owner&&generation_==generation&&vw_==vw&&vh_==vh&&scale_==scale&&
           w_==width*scale&&h_==height*scale)return;
        owner_=owner;generation_=generation;vw_=vw;vh_=vh;scale_=scale;w_=width*scale;h_=height*scale;
        last_=result_=-1;requested_=false;
    }
    bool matches(unsigned generation,int owner,double vw,double vh,
                 double x,double y,double w,double h,double scale)const{
        const double bottom=vh_-y-h*.5;
        return generation_&&generation_==generation&&owner_==owner&&vw==vw_&&vh==vh_&&
            scale>0&&std::abs(scale-scale_)<=.0001&&std::abs(2*x-vw_)<=2&&
            std::abs(w-w_)<=1&&std::abs(h-h_)<=1&&y-h*.5>=vh_*.7&&
            bottom>=0&&bottom<=h&&std::isfinite(bottom);
    }
    bool observe(unsigned generation,double x,double y,double w,double h,double scale){
        if(!generation_||generation_!=generation||result_>=0)return false;
        if(!matches(generation,owner_,vw_,vh_,x,y,w,h,scale)){last_=-1;return false;}
        const double bottom=vh_-y-h*.5;
        if(last_>=0&&std::abs(bottom-last_)<=.25){result_=bottom/scale_;return true;}
        last_=bottom;
        if(requested_)return false;
        requested_=true;return true;
    }
    double take(unsigned generation){
        if(generation!=generation_||result_<0)return -1;
        generation_=0;
        return result_;
    }
};
struct StackPlacement {
    double height,top,bottom;
    double center()const{return top+height*.5;}
};
// Vertical offsets belong to the same native Stack as the icon delegate.
// A retained parent may fail to accept a new LayerPosition. Use its measured
// bottom only after a bounded refresh, never as the next percentage baseline.
inline StackPlacement place_stack(double parent,double target,double desired_margin,
                                  double measured_margin,bool retained){
    if(!retained||!std::isfinite(parent)||parent<=0)return {parent,0,0};
    const bool usable=std::isfinite(target)&&target>0&&target>=parent*.5&&target<=parent*2;
    const double height=usable?target:parent;
    const double shift=measured_margin-desired_margin;
    const double bottom=std::isfinite(shift)&&measured_margin>=0&&
        std::abs(shift)<=parent*.5?-shift:0.;
    return {height,parent-height-bottom,bottom};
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
