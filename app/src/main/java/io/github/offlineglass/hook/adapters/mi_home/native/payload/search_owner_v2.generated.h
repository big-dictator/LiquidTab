#pragma once
#include <stdint.h>
static constexpr uintptr_t kSearchCapsuleBuild=0x1121694,kSearchTap=0x1121f80;
struct SearchCheck {uintptr_t offset;unsigned char bytes[24];};
static constexpr SearchCheck kSearchChecks[]={{0x1121694,{253,121,191,169,253,3,15,170,239,193,1,209,161,3,31,248,32,176,65,184,0,128,28,139}},{0x1121f80,{253,121,191,169,253,3,15,170,239,33,0,209,32,176,64,184,0,128,28,139,31,0,22,107}}};
