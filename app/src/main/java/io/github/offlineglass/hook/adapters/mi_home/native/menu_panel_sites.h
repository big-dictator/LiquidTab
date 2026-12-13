#pragma once
#include <stdint.h>
struct HomeMenuPanelSites {
 uintptr_t classic=0,compose=0,create=0,update=0,updated=0,create_args=0,enabled=0;
 uintptr_t begin=0,capture=0,apply=0,alpha=0;
 int64_t context_spill=0,widget_spill=0,backdrop_context=0,render_spill=0;
 int context_state=0,state_cid=0,closing_field=0,foreground_spill=0;
 int geometry[8]{};
 unsigned blur_cid=0,scope_cid=0,compose_cid=0,classic_cid=0,rect_cid=0,gaussian_cid=0,color_cid=0,ui_color_cid=0;
 unsigned render_cid=0,element_cid=0,render_field=0,filter_field=0;
 unsigned gaussian_fields[24]{};
 uintptr_t opacity_force=0,foreground_enabled_store=0;
 struct Divider {
  uintptr_t alpha_store=0;
  unsigned zero_pool=0;
 } dividers[2];
};
