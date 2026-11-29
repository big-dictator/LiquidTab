#pragma once
namespace home_glass_refraction {
// One setting owns folder, Dock and menu refraction. Search keeps its compact
// native-sized optics. Geometry, alpha, blur and contour remain independent.
constexpr unsigned kMaxPercent=500;
inline float amount(float native_amount,bool search,unsigned percent){
 if(search)return native_amount;
 return native_amount*(percent>kMaxPercent?kMaxPercent:percent)/100.f;
}
}
