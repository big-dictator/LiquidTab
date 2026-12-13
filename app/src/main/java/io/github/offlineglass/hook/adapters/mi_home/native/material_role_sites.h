#pragma once
#include <stdint.h>
#include "payload/widget_floating_sites.h"
inline constexpr unsigned home_material_primitive_fields[]={7,15,23,43,51,59,67,79,87,95,103,115,123,131,139,147,155,167,175,187,195,203,211,219,227,235,243};

struct HomeMaterialRoleSites {
 struct Child { uintptr_t pc; unsigned kind,offset,extra; };
 uintptr_t glass_factory=0,dark_factory=0,light_factory=0,native_ready=0,frame_ready=0;
 uintptr_t generic_build=0,dock_build=0;
 uintptr_t platform_night=0;
 unsigned folder_cid=0,search_cid=0,stateful_cid=0,map_cid=0,wrapper_cid=0,
          glass_cid=0,backdrop_cid=0,state_slot=0,visit_slot=0,wrapper_field=0;
 unsigned child_count=0;
 Child children[24]{};
 struct WidgetOwners {
  unsigned maml_widget=0,maml_state=0,containers[3]{},model_fields[2]{};
  explicit operator bool() const {
   return maml_widget&&maml_state&&containers[0]&&containers[1]&&containers[2];
  }
 } widget_owners;
 struct WidgetGrid { unsigned span_x=0,span_y=0,miui_model=0,gadget_model=0; } widget_grid;
 struct WidgetClip {
  uintptr_t mount=0;
  unsigned maml_container=0;
  unsigned element_type=0,render_field=0,handle_field=0,layer_field=0,engine_field=0;
  unsigned native_ref_field=0,holder_field=0,peer_field=0;
  unsigned render_types[2]{},layer_types[2]{};
 } widget_clip;
 struct MamlRadius {
  uintptr_t setter=0,return_site=0;
  unsigned variable_pool=0;
 } maml_radius;
 struct WidgetStackBackground {
  uintptr_t entry=0;
  uintptr_t live_callers[4]{};
 } widget_stack_background;
 HomeWidgetFloatingSites widget_floating;
 struct WidgetDecoration {
  uintptr_t route=0;
  uintptr_t inflate_begin=0,inflate_end=0,image_begin=0,image_end=0;
  int payload_spill=0;
  unsigned package_field=0,layout_field=0,string_cid=0,mint_cid=0;
 } widget_decoration;
 struct RemoteViewIdentity {
  unsigned controller=0,package_name=0,view_id=0;
  explicit operator bool() const { return controller&&package_name&&view_id; }
 } remote_view_identity;
 uintptr_t step_background_setter=0;
 struct CalendarTint {
  uintptr_t route=0;
  unsigned transparent_pool=0;
  int list_spill=0,index_spill=0,color_spill=0;
  unsigned group_first=0,group_count=0,children=0,list_length=0,list_data=0,array_start=0;
  unsigned view_first=0,view_count=0;
  struct ChildWrapper { unsigned cid,field; } wrappers[12]{};
  unsigned wrapper_count=0;
  unsigned color_channels[4]{};
 } calendar_tint;
 struct ClockWidget {
  unsigned gadget_widget=0,gadget_state=0;
  unsigned gadget_type_field=0,gadget_type_exact=0,gadget_type_min=0,gadget_type_max=0;
  unsigned maml_model=0,maml_id=0,maml_uri=0,keyword_pool=0,id_count=0,ids[32]{};
 } clock_widget;
 struct LargeFolder {
  unsigned state_widget_field=0,element_widget_field=0,widget_controller_field=0;
  unsigned controller_cid=0,controller_mode_field=0,mode_value_field=0,sentinel_pool_offset=0;
  unsigned big_mode_count=0,big_modes[16]{},small_mode=0;
 } large_folder;
 struct FolderLayer {
  unsigned handle_field=0,layer_field=0,layer_cid=0,filter_field=0;
  bool scene_identity=false;
 } folder_layer;
};
