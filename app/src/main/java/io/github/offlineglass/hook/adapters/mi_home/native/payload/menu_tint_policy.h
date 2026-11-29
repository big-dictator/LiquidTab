#pragma once
#include <stdint.h>
namespace home_menu_tint {
enum class PlatformNight : unsigned { Unknown, Light, Dark };
inline bool valid(uint64_t packed){return packed<=228&&(packed&127)<=100;}
inline unsigned with_platform_night(unsigned packed,PlatformNight night){
 if(night==PlatformNight::Unknown)return packed;
 return (packed&127u)|(night==PlatformNight::Dark?128u:0u);
}
// Values outside native [0,.75] distinguish menu-only color from the accepted
// folder/Dock/search highlight, without changing the verified shader uniform ABI.
inline float uniform(bool menu,uint64_t packed){if(!menu)return .08f;float a=float(packed&127)/100.f;return packed&128?-1.f-a:2.f+a;}
}
