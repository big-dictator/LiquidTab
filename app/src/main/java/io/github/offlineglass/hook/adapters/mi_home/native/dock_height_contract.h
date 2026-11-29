#pragma once
#include <stdint.h>
// Module ABI. PCs/field offsets come from the currently loaded app's semantic
// metadata and verified producer/read relationships, never a version table.
struct HomeDockHeightContract {
 uint32_t size=sizeof(HomeDockHeightContract),count=0;
 uint32_t height_field=0,icon_field=0,icon_width=0,icon_height=0;
 uint32_t indicator_height_reads=0;
 uintptr_t indicator_builder=0,indicator_anchor=0,layer_position_builder=0;
 uintptr_t mark_element_dirty=0;
 uintptr_t grid_height_getter=0;
 uint32_t layer_state_cid=0;
 uint32_t indicator_words[6]{};
 uintptr_t drag_placeholder_x_return=0,drag_placeholder_y_store=0;
 uint32_t drag_placeholder_words[6]{};
 uintptr_t sites[64]{};
 uintptr_t owners[64]{};
 uint32_t words[64]{};
 uint32_t producers[64]{};
};
