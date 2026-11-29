#pragma once
#include <cmath>
#include <stdint.h>
namespace home_menu_background {
inline uint64_t radius(uint64_t original, bool scoped, double dp, double density, double ratio) {
    if (!scoped || !std::isfinite(dp) || dp<0 || dp>100 || !std::isfinite(density) ||
        density<=0 || density>8 || !std::isfinite(ratio) || ratio<0 || ratio>1) return original;
    return static_cast<uint64_t>(std::round(dp*density*ratio));
}
}
