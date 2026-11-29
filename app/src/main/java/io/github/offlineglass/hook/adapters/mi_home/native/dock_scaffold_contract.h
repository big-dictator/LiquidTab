#pragma once
#include <stdint.h>

struct HomeDockScaffoldContract {
    uintptr_t target = 0;
    uintptr_t allocator = 0;
    uintptr_t stack_return = 0;
    uint32_t stack_tag = 0;
    uint32_t glass_tag = 0;
    uint32_t glass_pool_offset = 0;
};
