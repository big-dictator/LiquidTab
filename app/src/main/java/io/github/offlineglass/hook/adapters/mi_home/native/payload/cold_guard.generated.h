#pragma once
#include <stdint.h>
static constexpr uintptr_t kGuardReclaimHelper=0x1144ff0;
static constexpr uintptr_t kGuardReleaseCold=0x1145098;
struct GuardCheck{uintptr_t offset;unsigned char bytes[24];};
static constexpr GuardCheck kGuardChecks[]={
{0x1144ff0,{254,15,29,248,246,87,1,169,244,79,2,169,243,3,3,170,244,3,1,170,194,2,0,180}},
{0x1145098,{253,123,186,169,252,111,1,169,250,103,2,169,248,95,3,169,246,87,4,169,244,79,5,169}},
{0x11458b4,{254,15,28,248,248,95,1,169,246,87,2,169,244,79,3,169,244,3,0,170,55,0,0,235}},
};
