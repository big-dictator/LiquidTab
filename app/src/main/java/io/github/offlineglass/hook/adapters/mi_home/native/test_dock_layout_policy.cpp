#include "dock_layout_policy.h"
#include <cassert>
#include <limits>
#include <utility>
#include <initializer_list>
int main(){
    for(auto dims:{std::pair<double,double>{1080,2400},{1220,2712},{1440,3200},{1440,2880}}){
        for(double density:{2.75,3.2,4.0}){
            double w=dims.first/density,h=dims.second/density,bar=94,margin=std::fmin(22.5,w*.06);
            float b[]={0,float((h-margin-bar)*density),float(dims.first),float((h-margin)*density)};
            home_dock::Geometry g{};assert(home_dock::resolve(dims.first,dims.second,b,w,w-8,bar,g));
            assert(std::abs(g.margin-margin)<.001);
            double left=(w-(w-8))/2+g.inset,right=w-left-g.width;
            assert(std::abs(left-g.margin)<.001&&std::abs(right-g.margin)<.001);
            for(double cell:{80.,94.,108.}){
                double offset=home_dock::centered_offset(bar,cell);
                assert(offset+cell/2==bar/2);
                double old=-9.456,shift=offset-old;
                // Native drag target top moves by the same amount as native child layout.
                assert(std::abs((1000+old+shift)-(1000+offset))<1e-9);
            }
            for(int count:{2,3,4,5})for(double icon:{48.,56.,60.}){
                double native_step=92,native_span=(count-1)*native_step;
                double first=g.width/2-native_span/2+home_dock::horizontal_shift(g.width,bar,native_step,count,0);
                double last=g.width/2+native_span/2+home_dock::horizontal_shift(g.width,bar,native_step,count,count-1);
                double vertical=(bar-icon)/2;
                assert(std::abs((first-icon/2)-vertical)<1e-9);
                assert(std::abs((g.width-last-icon/2)-vertical)<1e-9);
            }
            for(int percent:{0,1,25,50,75,100}){
                const double desired=margin*percent/100.;
                float moved[]={0,float((h-desired-bar)*density),float(dims.first),float((h-desired)*density)};
                home_dock::Geometry adjusted{};
                assert(home_dock::resolve(dims.first,dims.second,moved,w,w-8,bar,adjusted,margin,percent));
                assert(std::abs(adjusted.margin-desired)<1e-9);
                const double left=4+adjusted.inset;
                assert(std::abs(left-desired)<1e-9);
                assert(std::abs(w-left-adjusted.width-desired)<1e-9);
                if(percent==0)assert(std::abs(adjusted.width-w)<1e-9);
                // Rebind from an owner already shifted by the previous update.
                // The original native maximum stays fixed; there is no feedback.
                home_dock::Geometry rebound{};
                assert(home_dock::resolve(dims.first,dims.second,moved,w,w-8,bar,rebound,margin,percent));
                assert(rebound.width==adjusted.width);
                for(int count:{2,3,4,5}){
                    const double step=92,span=(count-1)*step,icon=60;
                    const double first=adjusted.width/2-span/2+home_dock::horizontal_shift(adjusted.width,bar,step,count,0);
                    const double last=adjusted.width/2+span/2+home_dock::horizontal_shift(adjusted.width,bar,step,count,count-1);
                    assert(std::abs(first-icon/2-(bar-icon)/2)<1e-9);
                    assert(std::abs(adjusted.width-last-icon/2-(bar-icon)/2)<1e-9);
                }
                // Parent relocation and native global drag/long-press geometry
                // use exactly the same outer delta, plus the accepted centering.
                double delta=margin-desired,old=-9.456,aligned=home_dock::centered_offset(bar,94);
                assert(std::abs((h-margin-bar+old)+(delta+aligned-old)-(h-desired-bar+aligned))<1e-9);
                // Native grid margin and painted outer margin have different
                // origins. Apply only the measured displacement to the former.
                const double gridMargin=margin+9.456;
                assert(std::abs((gridMargin-delta)-9.456-desired)<1e-9);
            }
        }
    }
    float invalid[]={0,1800,1080,2300};home_dock::Geometry g{};
    assert(!home_dock::resolve(1080,2400,invalid,393,385,94,g));
    assert(!home_dock::resolve(0,2400,invalid,393,385,94,g));
    assert(!home_dock::resolve(1080,std::numeric_limits<double>::quiet_NaN(),invalid,393,385,94,g));
    assert(!home_dock::resolve(1080,2400,invalid,393,385,94,g,22.5,-1));
    assert(!home_dock::resolve(1080,2400,invalid,393,385,94,g,22.5,101));
    assert(!home_dock::resolve(1080,2400,invalid,393,385,94,g,-1,50));
    assert(!home_dock::resolve(1080,2400,invalid,393,385,94,g,std::numeric_limits<double>::quiet_NaN(),50));
    // An already verified owner may still report a previous animated height.
    // New native constraints remain authoritative for the Dock being built.
    float stale[]={0,2060,1080,2350};
    assert(!home_dock::resolve(1080,2400,stale,393,385,139,g,22.5,35,115,94));
    assert(home_dock::resolve(1080,2400,stale,393,385,139,g,22.5,35,115,94,true));
    assert(g.height==139&&std::abs(g.margin-22.5*.35)<1e-9);
    stale[1]=2350;
    assert(!home_dock::resolve(1080,2400,stale,393,385,139,g,22.5,35,115,94,true));
    // A rebind can report a translated Dock with a valid size. The verified
    // native margin, supplied by the positioning caller, remains authoritative.
    constexpr double screen=392.72727272727275, native=23.47, height=106.624;
    constexpr double scale=1220/screen;
    for(double observed:{23.47,49.349}){
        float owner[]={13.f,float(2656-(observed+height)*scale),
                       1207.f,float(2656-observed*scale)};
        assert(home_dock::resolve(1220,2656,owner,screen,384.377,height,g,native,65));
        assert(std::abs(g.margin-native*.65)<1e-9);
        assert(std::abs(g.width-(screen-2*g.margin))<1e-9);
    }

    // Reproduce the current phone's native margin. At 100% the glass is
    // narrower than 85% of the viewport, even with valid native constraints.
    // A narrower configuration can also have a margin greater than half
    // the selected Dock height. Neither condition invalidates ownership.
    for(double native_margin:{32.926,38.0}){
        for(int margin_percent:{100,65,0,100}){
            double desired=native_margin*margin_percent/100.;
            double previous_height=height;
            for(int height_percent:{75,130,100,75}){
                double next_height=home_dock::height(92.716,63.519,height_percent);
                float owner[]={13.f,float(2656-(desired+previous_height)*scale),
                               1207.f,float(2656-desired*scale)};
                assert(home_dock::resolve(1220,2656,owner,screen,384.377,
                    next_height,g,native_margin,margin_percent,previous_height,92.716));
                assert(std::abs(g.margin-desired)<1e-9);
                assert(std::abs(g.width-(screen-2*desired))<1e-9);
                assert(g.height==next_height);
                previous_height=next_height;
            }
        }
    }
    // Delivery of the native callbacks can leave the old parent constraints.
    // Allow the normal layout a frame to catch up before replaying a request.
    home_dock::ParentHeightRecovery recovery;
    using Action=home_dock::ParentHeightRecovery::Action;
    const double base=92.716, desired=home_dock::height(base,63.519,115);
    assert(recovery.check(base,desired)==Action::WaitForLayout);
    assert(recovery.check(desired,desired)==Action::None);
    for(int attempt=0;attempt<2;++attempt){
        assert(recovery.check(base,desired)==Action::WaitForLayout);
        assert(recovery.check(base,desired)==Action::Refresh);
    }
    assert(!recovery.can_retry()&&recovery.check(base,desired)==Action::None);
    assert(recovery.check(desired,desired)==Action::None);
    assert(recovery.can_retry());
    assert(recovery.check(desired,base)==Action::WaitForLayout);
    assert(recovery.check(desired,base)==Action::Refresh);
}
