#pragma once
#include <stdint.h>
static constexpr uintptr_t kMenuContinuousVtable=18405248;
static constexpr uintptr_t kMenuContinuousRectOffset=8;
static constexpr uintptr_t kMenuContinuousRadiiOffset=24;
static constexpr uintptr_t kMenuContinuousGeometrySize=56;
static constexpr uintptr_t kMenuContinuousFillSourceOffset=48;
static constexpr uintptr_t kMenuContinuousPathVtable=18237912;
struct MenuContinuousCheck {uintptr_t pc;unsigned size;unsigned char bytes[72];};
static constexpr MenuContinuousCheck kMenuContinuousChecks[]={
{8369184,12,{0,4,65,45,2,12,66,45,192,3,95,214}},
{14118168,20,{0,24,64,189,1,32,64,189,2,48,64,189,3,40,64,189,192,3,95,214}},
{12870024,72,{40,42,0,240,8,1,30,145,232,7,0,249,232,35,0,145,0,97,0,145,2,33,0,145,32,28,162,110,224,3,129,60,106,220,238,151,168,2,64,249,224,3,21,170,8,209,65,249,0,1,63,214,225,35,0,145,132,2,0,18,226,3,19,42,35,0,128,82,127,161,255,151}},
{8377168,24,{65,136,64,45,67,0,64,189,64,12,64,189,96,32,34,30,32,68,32,30,100,1,0,84}},
{14094548,8,{0,192,0,145,192,3,95,214}},
{12868768,64,{96,6,64,173,232,7,0,249,232,40,0,240,8,97,39,145,255,67,0,57,232,31,0,249,136,2,64,249,224,7,2,173,96,10,192,61,8,209,65,249,255,131,0,57,255,51,0,185,255,67,2,248,255,179,0,57,224,3,134,60,0,1,63,214}},
};
