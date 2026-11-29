#pragma once
#include <stdint.h>

struct HomeWidgetReturnSites {
 uintptr_t direction_join, prepare_join;
 uintptr_t make_image;
 uintptr_t impeller_texture, deferred_texture;
 unsigned image_filter_offset, alpha_offset, color_filter_offset, blend_offset;
};
