#pragma once
#include <stdint.h>

struct HomeDockUnlockSites {
 uintptr_t location=0;
 uint64_t widget_tag=0,offset_tag=0;
};

struct HomeDockLayoutSites {
 uintptr_t build=0,clip_resume=0,margin=0,center=0,delegate=0,outer=0,relayout=0;
 uintptr_t x_full=0,x_packed=0,drag_return=0;
 uint64_t stack_alignment=0,stack_fit=0,clip_none=0,positioned_tag=0,positioned_type=0,glass_cid=0;
 uint64_t grid_slot=0,grid_rx_field=0,rx_value_field=0,screen_width_field=0;
 unsigned delegate_receiver=0;
 int delegate_height_spill=0;
 HomeDockUnlockSites unlock;
 // Unadjusted grid margin read before title correction in the position writer.
 uintptr_t margin_sample=0;
};
