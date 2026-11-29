#pragma once
#include <stdint.h>

struct HomeDockRefreshSites {
 uintptr_t choose=0,invoke=0,bound_callback=0,parent_builder=0,position_callback=0,position_return=0,
           height_return=0,height_store=0,worker_dispose=0;
 uint64_t descriptor=0;
 unsigned obx_cid=0,hotseat_cid=0,subscription_cid=0,closure_cid=0,worker_cid=0,context_cid=0;
 uint64_t worker_field=0,grid_slot=0,context_tag=0,closure_tag=0,
          menu_slot=0,menu_field=0,menu_value=0,position_pools[16]{};
};
