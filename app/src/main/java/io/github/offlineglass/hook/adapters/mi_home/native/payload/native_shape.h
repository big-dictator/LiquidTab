#pragma once
#include <stdint.h>
#include <string.h>
#include <math.h>
#include <stddef.h>

namespace home_shape {
struct Point {float x,y;};
struct Radii {Point tl,tr,bl,br;};
struct Rect {float left,top,right,bottom;};
// Current native MakeBoundsRadii ABI, independently checked against the
// semantic geometry getters and their actual call/store relationships.
// This vendor ABI retains corner_radius before n; it differs from current
// upstream Flutter. Circular radius is derived from join-center, matching
// the engine Contains implementation rather than a guessed field.
struct Octant {
    Point offset;
    float a,corner_radius,n,max_theta;
    Point join,circle_center;
    float max_angle;
};
struct Quadrant {Point offset,scale;Octant top,right;};
struct Parameters {
    Quadrant quadrants[4];
    uint8_t same,padding[3];
    float top_split,bottom_split,left_split,right_split;
};
static_assert(sizeof(Octant)==44);
static_assert(sizeof(Quadrant)==104);
static_assert(offsetof(Octant,n)==16);
static_assert(offsetof(Octant,join)==24);
static_assert(sizeof(Parameters)==436);
inline void pack_octant(float* output,const Octant& value){
    const float data[12]={value.offset.x,value.offset.y,value.a,value.n,
        value.join.x,value.join.y,value.circle_center.x,value.circle_center.y,
        hypotf(value.join.x-value.circle_center.x,value.join.y-value.circle_center.y),0,0,0};
    memcpy(output,data,sizeof(data));
}
inline void pack(float* output,const Parameters& value){
    for(unsigned i=0;i<4;i++){
        const auto& q=value.quadrants[i];float* p=output+i*28;
        p[0]=q.offset.x;p[1]=q.offset.y;p[2]=q.scale.x;p[3]=q.scale.y;
        pack_octant(p+4,q.top);pack_octant(p+16,q.right);
    }
}
} // namespace home_shape
