#pragma once
#include <stdint.h>

namespace home_arm64 {
inline uint32_t direct_branch(uintptr_t from, uintptr_t to) {
 if ((from | to) & 3) return 0;
 constexpr uintptr_t reach = 128 * 1024 * 1024;
 if (to >= from ? to - from >= reach : from - to > reach) return 0;
 return 0x14000000 | (((to - from) >> 2) & 0x03ffffff);
}
}
