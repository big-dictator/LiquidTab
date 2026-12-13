#pragma once
#include <string_view>
#include "launcher_semantics_sites.h"
#include "material_role_sites.h"

namespace home_material_roles {
using home_engine::Elf;
using home_engine::Definition;
using home_dock_app::word;
using home_launcher_sites::unique_window;
struct Call {uintptr_t at,target;};

template<class Compare>
bool resolve(const Elf& elf,const Elf& metadata,Compare&& compare,HomeMaterialRoleSites& out){
 out={};HomeMaterialRoleSites next{};
 enum Owner {Folder,Search,Ancestor,Generic,Compat,Dark,Light,Native,Frame,GenericBuild,DockBuild,
             StateBuild,Visit,Wrapper,Root,Single,Header,Multi,Stack,Sliver,Component,Portal,
             SliverWidget,KeyIterator,ValueIterator,MapValues,Splay,Count};
 const char* owners[Count]={
  "_FolderGlassLightWidget.createState","CapsuleIndicator.createState","Element.findAncestorStateOfType",
  "_GlassWidgetState._buildGlassFilter","ImageFilterCompat.glass","_DockGlassWidgetState._buildDarkGlassFilter",
  "_DockGlassWidgetState._buildLightGlassFilter","_GlassImageFilter.nativeFilter","WidgetsBinding.drawFrame",
  "_GlassWidgetState.build","_DockGlassWidgetState.build","StatefulElement.build","Element.visitChildElements",
  "_GlassImageFilter._toNativeImageFilter","RootElement.visitChildren","SingleChildRenderObjectElement.visitChildren",
  "_SliverPersistentHeaderElement.visitChildren","MultiChildRenderObjectElement.visitChildren","StackListElement.visitChildren",
  "SliverMultiBoxAdaptorElement.visitChildren","_MultiChildComponentElement.visitChildren","_OverlayPortalElement.visitChildren",
  "SliverMultiBoxAdaptorWidget.createElement","_SplayTreeIterator.moveNext","_SplayTreeValueIterator.moveNext",
  "SplayTreeMap.values","_SplayTree._splayMin"
 };
 std::vector<Definition> defs[Count];
 std::unordered_map<std::string_view,unsigned> needed;
 for(unsigned index=0;index<Count;++index)needed.emplace(owners[index],index);
 metadata.visit_definitions([&](const char* name,Definition def){
  const auto found=needed.find(name);
  if(found!=needed.end()&&def.kind==2&&defs[found->second].size()<4)defs[found->second].push_back(def);
 });
 for(unsigned index=0;index<Count;++index){
  if(index==GenericBuild){if(defs[index].empty()||defs[index].size()==4)return false;}
  else if(index==Single){if(defs[index].size()>1)return false;}
  else if(defs[index].size()!=1)return false;
  for(const auto& def:defs[index])if(!def.size||def.size>16384||def.size%4||!elf.code(def.address,def.size))return false;
 }
 auto owner=[&](Owner which){return defs[which][0];};
 auto read=[&](uintptr_t pc){const auto* ptr=elf.code(pc,4);return ptr?word(ptr):0u;};
 auto calls=[&](uintptr_t address,size_t size){
  std::vector<Call> result;
  const auto* code=elf.code(address,size);
  if(code)for(size_t offset=0;offset+4<=size;offset+=4){
   const auto instruction=word(code+offset);if((instruction>>26)!=0x25)continue;
   const auto at=address+offset;result.push_back({at,uintptr_t(home_engine::destination(instruction,at))});
  }
  return result;
 };
 auto flow=[&](Owner which){const auto def=owner(which);return calls(def.address,def.size);};
 auto verified=[&](uintptr_t pc,size_t size){return pc&&compare(elf,pc,size);};
 next.platform_night=[&]()->uintptr_t{
  const char* event="ThemeChangeSignals.handleConfigEvent";
  const char* apply="ThemeResourcesSystem.applyNightMode";
  const char* setter="ThemeResourcesSystem.setNightModeEnable";
  const char* clear="ThemeResourcesSystem._clearRenderCaches";
  std::unordered_map<std::string,Definition> theme;
  metadata.definitions({apply,setter,clear},theme);
  if(theme.size()!=3)return 0;
  for(const auto& item:theme){
   const auto& body=item.second;
   if(body.kind!=2||body.size<16||body.size>8192||body.size%4||!verified(body.address,body.size))return 0;
  }
  const auto body=theme.at(apply);
  // The Dart entry takes a boxed bool in x2 and starts with a relocatable frame push.
  if(read(body.address)!=0xa9bf79fd||read(body.address+4)!=0xaa0f03fd||
     read(body.address+12)!=0xaa0203e0)return 0;
  unsigned setters=0,clears=0;
  for(const auto& call:calls(body.address,body.size)){
   setters+=call.target==theme.at(setter).address;
   clears+=call.target==theme.at(clear).address;
  }
  if(setters!=1||clears!=1)return 0;
  unsigned edges=0;
  bool verified_event=false;
  metadata.visit_definitions([&](const char* name,Definition def){
   if(std::string_view(name)!=event||def.kind!=2||def.size<40||def.size>8192||def.size%4)return;
   for(const auto& call:calls(def.address,def.size)){
    if(call.target!=body.address)continue;
    ++edges;
    if(call.at<def.address+36)continue;
    // Decode Android uiMode & UI_MODE_NIGHT_MASK and pass its Dart bool in x2.
    const uint32_t mode[]{
     0xd3407c21,0x121c0422,0x7100805f,0x910082d0,0x9100c2d1,0x9a910201,0xaa0103e2,
    };
    bool match=(read(call.at-36)&0xffe00fff)==0xf8400001&&
     (read(call.at-4)&0xffe00fff)==0xf84003a1;
    for(unsigned i=0;i<sizeof(mode)/sizeof(*mode);++i)
     match=match&&read(call.at-32+4*i)==mode[i];
    verified_event=match&&verified(def.address,def.size);
   }
  });
  return edges==1&&verified_event?body.address:0;
 }();
 if(defs[Single].empty()){
  // AOT can fold the single-child visitor into another identical body.
  // Derive the child from mount's tagged write and verify the complete visitor.
  const char* mount_name="SingleChildRenderObjectElement.mount";
  std::unordered_map<std::string,Definition> mounts;
  metadata.definitions({mount_name},mounts);
  if(mounts.size()!=1)return false;
  const auto mount=mounts.at(mount_name);
  if(mount.size<16||mount.size>16384||!verified(mount.address,mount.size))return false;
  unsigned child=0;
  for(auto pc=mount.address;pc+16<=mount.address+mount.size;pc+=4){
   if((read(pc)&0xffe00fff)!=0xb8000020||read(pc+4)!=0x385ff030||
      read(pc+8)!=0x385ff011||read(pc+12)!=0x8a500a30)continue;
   const unsigned field=(read(pc)>>12)&511;
   if(child&&child!=field)return false;
   child=field;
  }
  if(!child)return false;
  const auto root=owner(Root);
  if(root.size!=64||!verified(root.address,64)||(read(root.address+16)&0xffe00fff)!=0xb8400022)return false;
  metadata.visit_definitions([&](const char* name,Definition def){
   const std::string_view symbol(name),suffix="Element.visitChildren";
   if(defs[Single].size()>1||def.kind!=2||def.size!=64||symbol.size()<suffix.size()||
      symbol.substr(symbol.size()-suffix.size())!=suffix)return;
   if(read(def.address+16)!=(0xb8400022|(child<<12)))return;
   for(unsigned offset=0;offset<64;offset+=4)
    if(offset!=16&&read(def.address+offset)!=read(root.address+offset))return;
   if(!verified(def.address,64))return;
   if(defs[Single].empty()||defs[Single].front().address!=def.address)defs[Single].push_back(def);
  });
  if(defs[Single].size()!=1)return false;
 }
 auto tag=[&](uintptr_t pc){
  const auto lo=read(pc),hi=read(pc+4),branch=read(pc+8);
  if((lo&0xffe0001f)!=0xd2800002||(hi&0xffe0001f)!=0xf2a00002)return 0u;
  const bool direct=(branch>>26)==5&&verified(pc,12);
  const bool thread_stub=branch==0xaa1603e1&&read(pc+12)==0xf9411b44&&read(pc+16)==0xd61f0080&&verified(pc,20);
  const bool typed_thread_stub=branch==0xf9411b44&&read(pc+12)==0xd61f0080&&verified(pc,16);
  if(!direct&&!thread_stub&&!typed_thread_stub)return 0u;
  return ((lo>>5&65535)|((hi>>5&65535)<<16))>>12;
 };
 auto state_tag=[&](Owner which){
  const auto sites=flow(which);
  return sites.empty()||!verified(sites.front().at,4)?0u:tag(sites.front().target);
 };
 auto any_unique=[&](Owner which,auto&& check){
  uintptr_t hit=0;const auto def=owner(which);
  for(auto pc=def.address;pc+4<=def.address+def.size;pc+=4)if(check(pc,def.address+def.size)){
   if(hit)return uintptr_t(0);
   hit=pc;
  }
  return hit;
 };
 next.folder_cid=state_tag(Folder);next.search_cid=state_tag(Search);
 const auto ancestor=any_unique(Ancestor,[&](auto pc,auto end){
  if(pc+12>end||(read(pc)&0xffe0001f)!=0xd2800011||read(pc+4)!=0xeb11001f)return false;
  for(auto load=pc+8;load+4<=std::min(end,pc+32);load+=4)
   if((read(load)&0xffe00c00)==0xb8400000&&((read(load)>>12)&511)==63)return verified(load,4);
  return false;
 });
 if(!next.folder_cid||!next.search_cid||!verified(ancestor,8))return false;
 next.stateful_cid=read(ancestor)>>5&65535;
 const uint32_t exit[]={0xaa1d03ef,0xa8c179fd,0xd65f03c0};
 auto factory=[&](Owner which,uintptr_t callee){
  Call hit{};
  for(const auto& call:flow(which)){
   if((callee&&call.target!=callee)||read(call.at+4)!=exit[0]||read(call.at+8)!=exit[1]||read(call.at+12)!=exit[2])continue;
   if(hit.at||!verified(call.at,16))return Call{};
   hit=call;
  }
  return hit;
 };
 uintptr_t general=0;
 for(const auto& call:flow(Generic))if(call.target==owner(Compat).address){
  if(general||!verified(call.at,16)||read(call.at+4)!=exit[0]||read(call.at+8)!=exit[1]||read(call.at+12)!=exit[2])return false;
  general=call.at+4;
 }
 const auto dark=factory(Dark,0),light=factory(Light,0);
 if(!general||!dark.at||!light.at||dark.target!=light.target)return false;
 next.glass_factory=general;next.dark_factory=dark.at+4;next.light_factory=light.at+4;
 const uint32_t native_exit[]={0xaa1d03ef},frame_exit[]={0xaa1603e0,0xaa1d03ef,0xa8c179fd,0xd65f03c0};
 next.native_ready=unique_window(elf,owner(Native),native_exit,compare);
 next.frame_ready=unique_window(elf,owner(Frame),frame_exit,compare);
 const auto frame=owner(Frame).address;
 if(!next.native_ready||!next.frame_ready||read(frame+12)!=0xf81b03a1||!verified(frame,16)||
    !any_unique(Frame,[&](auto pc,auto){return read(pc)==0xd2802471&&verified(pc,4);}))return false;
 const auto native_calls=flow(Native);
 if(native_calls.size()!=2||!verified(native_calls[0].at,4)||!verified(native_calls[1].at,4))return false;
 const auto native_init=native_calls[1].at;
 const bool widget_handoff=read(native_init-8)==0xf9400ba2&&read(native_init-4)==0xf81f83a0&&
  read(native_init+4)==0xf85f83a0&&native_init+8==next.native_ready&&verified(native_init-8,20);
 next.wrapper_cid=tag(native_calls[0].target);
 const auto ctor_calls=calls(dark.target,0x96c);
 const auto initial_spill=[&](Owner which,uint32_t expected){
  const auto pc=any_unique(which,[&](auto at,auto){
   return at<owner(which).address+40&&(read(at)&0xffe00fff)==0xf80003a1;});
  return verified(pc,4)&&read(pc)==expected;
 };
 if(!initial_spill(Generic,0xf81f03a1)||!initial_spill(Dark,0xf81f83a1))return false;
 const auto& primitive=home_material_primitive_fields;
 uintptr_t initializer=0;
 for(const auto& call:ctor_calls){
  std::vector<unsigned> fields;
  for(auto pc=call.target;pc<call.target+0x500;pc+=4){
   const auto instruction=read(pc);const auto field=instruction>>12&511;
   if((instruction&0xffe00c00)!=0xfc000000||((instruction>>5)&31)!=5||field<7||field>255)continue;
   fields.push_back(field);
  }
  std::sort(fields.begin(),fields.end());fields.erase(std::unique(fields.begin(),fields.end()),fields.end());
  if(fields.size()<16)continue;
  if(initializer||fields.size()!=sizeof(primitive)/sizeof(*primitive)||!std::equal(fields.begin(),fields.end(),primitive)||
     !verified(call.at,4)||!verified(call.target,0x500))return false;
  initializer=call.target;
 }
 if(!initializer||initializer<=dark.target)return false;
 for(const auto& call:calls(dark.target,initializer-dark.target)){
  const auto id=tag(call.target);if(!id)continue;
  if(next.glass_cid||!verified(call.at,4))return false;
  next.glass_cid=id;
 }
 const auto generic=owner(Generic).address;
 for(const auto& def:defs[GenericBuild])for(const auto& call:calls(def.address,def.size))if(call.target==generic){
  if(next.generic_build||!verified(call.at,4))return false;
  next.generic_build=def.address;
  for(const auto& alloc:calls(def.address,def.size)){
   if(read(alloc.at+4)!=0xaa0003e1||read(alloc.at+12)!=0xb800f020)continue;
   if(next.backdrop_cid||!verified(alloc.at,16))return false;
   next.backdrop_cid=tag(alloc.target);
  }
 }
 next.dock_build=owner(DockBuild).address;
 const auto state_slot=any_unique(StateBuild,[&](auto pc,auto end){return pc+12<=end&&
  (read(pc)&0xffe0001f)==0xd2800011&&(read(pc+4)&0xffe0001f)==0xf2a00011&&read(pc+8)==0x8b11001e;});
 const auto visit_slot=any_unique(Visit,[&](auto pc,auto end){return pc+16<=end&&read(pc)==0xd34c7c00&&
  (read(pc+4)&0xffc003ff)==0x9100001e&&read(pc+8)==0xf87e7abe&&read(pc+12)==0xd63f03c0;});
 const auto wrapper=any_unique(Wrapper,[&](auto pc,auto end){return pc+8<=end&&
  (read(pc)&0xffe0001f)==0xd2800011&&read(pc+4)==0xb8716820;});
 if(!verified(state_slot,12)||!verified(visit_slot,16)||!verified(wrapper,8)||!next.glass_cid||!next.wrapper_cid||
    !next.generic_build||!next.backdrop_cid||!verified(next.generic_build,16)||!verified(next.dock_build,16))return false;
 next.state_slot=(read(state_slot)>>5&65535)|((read(state_slot+4)>>5&65535)<<16);
 next.visit_slot=read(visit_slot+4)>>10&4095;next.wrapper_field=read(wrapper)>>5&65535;
 const auto sliver=flow(SliverWidget);
 if(sliver.empty()||!verified(sliver.back().at,4))return false;
 const auto map=calls(sliver.back().target,0x100);
 if(map.empty()||!verified(map.front().at,4)||!(next.map_cid=tag(map.front().target)))return false;
 const std::pair<Owner,unsigned> collection[]={{KeyIterator,35},{ValueIterator,23},{MapValues,7},{Splay,15}};
 for(const auto& item:collection){
  const auto def=owner(item.first);bool found=false;
  for(auto pc=def.address;pc+4<=def.address+def.size;pc+=4){
   const auto instruction=read(pc);
   if((instruction&0xffe00c00)==0xb8400000&&(instruction>>12&511)==item.second){
    if(!verified(pc,4))return false;
    found=true;
   }
  }
  if(!found)return false;
 }
 struct ChildRule {Owner which;unsigned kind,offset,extra;};
 const ChildRule children[]={{Root,1,0,0},{Single,1,0,0},{Header,1,0,0},{Multi,2,67,0},
  {Stack,3,71,0},{Sliver,3,71,0},{Component,2,59,0},{Portal,1,67,71}};
 for(const auto& child:children){
  const auto def=owner(child.which);unsigned offset=child.offset;
  if(!offset){
   const auto instruction=read(def.address+16);
   if(def.size!=64||(instruction&0xffe00fff)!=0xb8400022)return false;
   offset=instruction>>12&511;
  }else{
   bool seen=false,extra_seen=child.extra==0;
   for(auto pc=def.address;pc+4<=def.address+def.size;pc+=4){
    const auto instruction=read(pc);if((instruction&0xffe00c00)!=0xb8400000)continue;
    if((instruction>>12&511)==offset)seen=verified(pc,4);
    if((instruction>>12&511)==child.extra)extra_seen=verified(pc,4);
   }
   if(!seen||!extra_seen)return false;
  }
  if(!offset||!verified(def.address,24))return false;
  next.children[next.child_count++]={def.address,child.kind,offset,child.extra};
 }
 // Widget ownership is independent of the common glass producer and menu.
 // Derive its classes from allocation and constructor edges in this image.
 next.widget_owners=[&]()->HomeMaterialRoleSites::WidgetOwners{
  if(!widget_handoff)return {};
  const char* renderer="RendererBinding.drawFrame";
  std::unordered_map<std::string,Definition> frame_owners;
  metadata.definitions({renderer},frame_owners);
  if(frame_owners.size()!=1)return {};
  unsigned scene_calls=0;
  for(const auto& call:flow(Frame))if(call.target==frame_owners.at(renderer).address&&call.at<next.frame_ready){
   if(read(call.at-4)!=0xf85b03a1||!verified(call.at-4,8))return {};
   ++scene_calls;
  }
  if(scene_calls!=1)return {};
  const char* names[]={"ScrollAwareMamlWidget.createState","_ScrollAwareMamlWidgetState.didUpdateWidget",
   "WidgetMiuiBuilder.build","WidgetGadgetBuilder.build","WidgetStackedBuilder.build",
   "WidgetStackedBuilder._getContainerKey","WidgetSnapshotManager.buildWidgetForThumbnail"};
  Definition defs[7]{};unsigned count[7]{};
  std::unordered_map<std::string_view,unsigned> lookup;
  for(unsigned index=0;index<7;++index)lookup.emplace(names[index],index);
  metadata.visit_definitions([&](const char* name,Definition def){
   const auto match=lookup.find(name);
   if(match==lookup.end()||def.kind!=2)return;
   defs[match->second]=def;++count[match->second];
  });
  for(unsigned index=0;index<7;++index){
   const auto& def=defs[index];
   if(count[index]!=1||!def.size||def.size>16384||def.size%4||!verified(def.address,def.size))return {};
  }
  const auto call_sites=[&](unsigned index){return calls(defs[index].address,defs[index].size);};
  HomeMaterialRoleSites::WidgetOwners result{};
  const char* layout_name="MiuiWidgetContainer._buildLayout";
  std::unordered_map<std::string,Definition> layouts;
  metadata.definitions({layout_name},layouts);
  unsigned miui_model=0;
  if(layouts.size()==1){
   const auto layout=layouts.at(layout_name);
   if(layout.kind==2&&layout.size<=8192&&verified(layout.address,layout.size)){
    for(auto pc=layout.address;pc+16<=layout.address+layout.size;pc+=4){
     const auto load=read(pc);
     if((load&0xffe00fff)!=0xb8400022||read(pc+4)!=0x8b1c8042||
        (read(pc+8)&0xffe00fff)!=0xb8400043||read(pc+12)!=0x8b1c8063)continue;
     if(miui_model)return {};
     miui_model=(load>>12)&511u;
    }
   }
  }
  if(!miui_model)return {};
  for(const auto& call:call_sites(0))if(const auto id=tag(call.target)){
   if(result.maml_state)return {};
   result.maml_state=id;
  }
  for(auto pc=defs[1].address;pc+8<=defs[1].address+defs[1].size;pc+=4){
   if((read(pc)&0xffe0001f)!=0xd2800011||read(pc+4)!=0xeb11009f)continue;
   if(result.maml_widget)return {};
   result.maml_widget=(read(pc)>>5)&65535;
  }
  for(unsigned index=2;index<=3;++index){
   const auto end=defs[index].address+defs[index].size;
   for(const auto& call:call_sites(index)){
    const auto id=tag(call.target);
    if(!id||call.at+8>end||read(call.at+4)!=0xaa0003e1)continue;
    const auto following=calls(call.at+4,std::min(uint64_t(256),end-call.at-4));
    if(following.empty()||std::none_of(following.begin(),following.end(),
           [&](const Call& item){return item.target==defs[6].address;}))continue;
    const auto ctor=following.front().target;
    bool accepts_owner=false;uintptr_t model_store=0;unsigned stores=0;
    for(auto pc=ctor;pc<ctor+48;pc+=4)if(read(pc)==0xaa0103e5)accepts_owner|=verified(pc,4);
    const unsigned model_field=index==2?miui_model:11;
    for(auto pc=ctor;pc<ctor+576;pc+=4)if(read(pc)==(0xb80000a0|(model_field<<12))){model_store=pc;++stores;}
    if(!accepts_owner||stores!=1||!verified(model_store,4))continue;
    auto& container=result.containers[index-2];
    if(container&&container!=id)return {};
    container=id;
    result.model_fields[index-2]=(read(model_store)>>12)&511u;
   }
  }
  uintptr_t key_call=0;
  const auto stack_calls=call_sites(4);
  for(const auto& call:stack_calls)if(call.target==defs[5].address){
   if(key_call)return {};
   key_call=call.at;
  }
  if(!key_call)return {};
  for(const auto& call:stack_calls)if(call.at>key_call)if(const auto id=tag(call.target)){
   if(result.containers[2])return {};
   result.containers[2]=id;
  }
  if(!result||result.containers[0]==result.containers[1]||
     result.containers[0]==result.containers[2]||result.containers[1]==result.containers[2])return {};
  return result;
 }();
 next.widget_grid=[&]()->HomeMaterialRoleSites::WidgetGrid{
  if(!next.widget_owners)return {};
  const char* fix="ItemInfoModel.fixInvalidSpan";
  const char* init="MiuiWidgetGetxController.initWidgetSize";
  const char* size="GridController.getMiuiWidgetSizeSpec";
  const char* layout="MiuiWidgetContainer._buildLayout";
  std::unordered_map<std::string,Definition> defs;
  metadata.definitions({fix,init,size,layout},defs);
  if(defs.size()!=4)return {};
  for(const auto& item:defs)
   if(item.second.kind!=2||!item.second.size||!verified(item.second.address,item.second.size))return {};
  const auto fix_entry=defs.at(fix).address;
  const auto x=read(fix_entry),y=read(fix_entry+12);
  if((x&0xffe00fff)!=0xf8400022||(y&0xffe00fff)!=0xf8400023||
     read(fix_entry+4)!=0xf100005f||read(fix_entry+16)!=0xf100007f)return {};
  const auto sizing=defs.at(init);
  unsigned sized=0;
  for(auto pc=sizing.address;pc+8<=sizing.address+sizing.size;pc+=4)
   if(read(pc)==(x&~0x20u)&&read(pc+4)==(y&~0x20u))++sized;
  unsigned calls_size=0;
  for(const auto& call:calls(sizing.address,sizing.size))calls_size+=call.target==defs.at(size).address;
  if(sized!=1||calls_size!=1)return {};
  const auto owner=defs.at(layout);
  unsigned model=0;
  for(auto pc=owner.address;pc+16<=owner.address+owner.size;pc+=4){
   const auto load=read(pc);
   if((load&0xffe00fff)!=0xb8400022||read(pc+4)!=0x8b1c8042||
      (read(pc+8)&0xffe00fff)!=0xb8400043||read(pc+12)!=0x8b1c8063)continue;
   const auto candidate=(load>>12)&511u;
   if(candidate!=next.widget_owners.model_fields[0])continue;
   if(model&&model!=candidate)return {};
   model=candidate;
  }
  if(!model)return {};
  HomeMaterialRoleSites::WidgetGrid result{(x>>12)&511u,(y>>12)&511u,model,0};
  const char* gadget="GadgetWidgetContainer.buildWidget";
  const char* width="WidgetContainerWidget.widgetContainerWidth";
  const char* height="WidgetContainerWidget.widgetContainerHeight";
  std::unordered_map<std::string,Definition> shared;
  metadata.definitions({gadget,width,height},shared);
  if(shared.size()!=3)return result;
  for(const auto& def:shared)if(def.second.kind!=2||def.second.size>8192||
     !verified(def.second.address,def.second.size))return result;
  for(const auto* axis:{width,height}){
   const auto body=shared.at(axis);
   const auto built=shared.at(gadget);
   unsigned model_reads=0,spans=0,callers=0;
   const auto gadget_model=next.widget_owners.model_fields[1];
   for(auto pc=body.address;pc+8<=body.address+body.size;pc+=4){
    if(read(pc)==(0xb8400020|(gadget_model<<12))&&read(pc+4)==0x8b1c8000)++model_reads;
    if(read(pc)==(x&~0x20u)&&read(pc+4)==(y&~0x20u))++spans;
   }
   for(const auto& call:calls(built.address,built.size))callers+=call.target==body.address;
   if(model_reads<2||!spans||callers!=1)return result;
  }
  result.gadget_model=next.widget_owners.model_fields[1];
  return result;
 }();
 next.large_folder=[&]()->HomeMaterialRoleSites::LargeFolder{
  const char* predicate="FolderIconWidget.is1x1Folder";
  const char* controller="FolderIconGetxController.putIfAbsent";
  const char* folder_build="_FolderGlassLightWidgetState.build";
  const char* folder_filter="FolderBlurUtils.buildFolderGlass";
  const char* reactive_value="RxObjectMixin.value";
  const char* large_predicate="FolderInfoModel.isBigFolder";
  const char* mount_update="StatefulElement.update";
  std::unordered_map<std::string,Definition> folder;
  metadata.definitions({predicate,controller,folder_build,folder_filter,reactive_value,mount_update},folder);
  if(folder.size()!=6)return {};
  for(const auto& row:folder)if(row.second.kind!=2||row.second.size>8192||
    row.second.size%4||!verified(row.second.address,row.second.size))return {};
  const auto edge=[&](const char* from,const char* to){
   uintptr_t result=0;
   const auto body=folder.at(from);
   for(const auto& call:calls(body.address,body.size))if(call.target==folder.at(to).address){
    if(result)return uintptr_t(0);
    result=call.at;
   }
   return result;
  };
  const auto check=edge(predicate,controller),readController=edge(folder_build,reactive_value);
  const auto filterCall=edge(folder_build,folder_filter);
  if(!check||!readController||!filterCall||readController+4>=filterCall)return {};
  // Read the same State.widget reference as the native glass builder. Obtain
  // its field from both the initial null check and the retained receiver.
  const auto build=folder.at(folder_build);
  unsigned stateWidget=0, widgetLoads=0;
  for(auto pc=build.address;pc+12<=filterCall;pc+=4){
   const auto load=read(pc),reg=load&31u;
   if((load&0xffe00fe0)!=0xb8400000||(reg!=1&&reg!=2)||
      read(pc+4)!=(0x8b1c8000|(reg<<5)|reg)||
      read(pc+8)!=(0x6b16001f|(reg<<5)))continue;
   const auto field=(load>>12)&511u;
   if(!field||field>127||(stateWidget&&stateWidget!=field))return {};
   stateWidget=field;++widgetLoads;
  }
  if(widgetLoads!=2)return {};

  // Native glass reads a field of FolderIconGetxController on its own widget.
  // Thumbnail icons use a separate widget with a different field layout.
  const auto loadController=read(readController-20),reactiveField=read(readController-12);
  if((loadController&0xffe00fff)!=0xb8400022||read(readController-16)!=0x8b1c8042||
     (reactiveField&0xffe0001f)!=0xd2800011||read(readController-8)!=0xb8716841||
     read(readController-4)!=0x8b1c8021)return {};
  const auto update=folder.at(mount_update);
  unsigned elementWidget=0;
  for(auto pc=update.address+8;pc+24<=update.address+update.size;pc+=4){
   const auto store=read(pc);
   if((store&0xffe00fff)!=0xb8000060||read(pc-8)!=0xf85f03a0||
      read(pc-4)!=0xf85f83a3||read(pc+4)!=0x385ff070||read(pc+8)!=0x385ff011||
      read(pc+12)!=0x8a500a30||read(pc+16)!=0xea5c821f)continue;
   if(elementWidget)return {};
   elementWidget=(store>>12)&511u;
  }
  if(!elementWidget)return {};

  const auto factory=folder.at(controller);
  unsigned controllerCid=0;
  for(const auto& call:calls(factory.address,factory.size)){
   if(call.at+20>factory.address+factory.size||read(call.at+4)!=0xaa0003e1||
      read(call.at+8)!=0xf85f03a2||read(call.at+12)!=0xf81f03a0||
      (read(call.at+20)>>26)!=0x25)continue;
   const auto id=tag(call.target);
   if(!id||controllerCid)return {};
   controllerCid=id;
  }
  if(!controllerCid)return {};
  const auto mode=read(check+4),sentinel=read(check+12),value=read(check+24),compareSmall=read(check+28);
  if((mode&0xffe00fff)!=0xb8400001||(value&0xffe00fff)!=0xf8400022||
     (sentinel&0xffc003ff)!=0xf9400370||
     (compareSmall&0xffc003ff)!=0xf100005f||read(check+32)!=0x910082d0||
     read(check+36)!=0x9100c2d1||read(check+40)!=0x9a910200)return {};
  HomeMaterialRoleSites::LargeFolder found{};
  found.state_widget_field=stateWidget;
  found.element_widget_field=elementWidget;
  found.widget_controller_field=(loadController>>12)&511u;
  found.controller_cid=controllerCid;
  found.controller_mode_field=(mode>>12)&511u;
  found.mode_value_field=(value>>12)&511u;
  found.sentinel_pool_offset=((sentinel>>10)&4095u)*8;
  found.small_mode=(compareSmall>>10)&4095u;

  // Use the launcher's own large-folder enum predicate on the same ItemType
  // value. Reject new or ambiguous modes instead of inferring from size.
  Definition big{};unsigned directPredicates=0;
  metadata.visit_definitions([&](const char* name,Definition body){
   if(std::string_view(name)!=large_predicate||body.kind!=2||body.size<32||
      body.size>256||body.size%4||read(body.address)!=value)return;
   ++directPredicates;
   if(verified(body.address,body.size))big=body;
  });
  if(directPredicates!=1||!big.size)return {};
  const auto end=big.address+big.size;
  uintptr_t trueBranch=0;
  auto pc=big.address+4;
  auto addMode=[&](uint32_t instruction){
   if((instruction&0xffc003ff)!=0xf100005f||found.big_mode_count==16)return false;
   const auto item=(instruction>>10)&4095u;
   if(item==found.small_mode)return false;
   for(unsigned i=0;i<found.big_mode_count;++i)if(found.big_modes[i]==item)return false;
   found.big_modes[found.big_mode_count++]=item;return true;
  };
  for(;pc+8<=end;pc+=8){
   if(!addMode(read(pc)))return {};
   const auto branch=read(pc+4);
   if((branch&0xff00001f)!=0x54000000){
    if((branch&0xff00001f)!=0x54000001||trueBranch!=pc+8||
       read(pc+8)!=0x910082c0||(read(pc+12)>>26)!=5||
       pc+32>=end||((branch>>5)&0x7ffffu)!=3)return {};
    pc+=16;
    break;
   }
   const auto target=pc+4+4*((branch>>5)&0x7ffffu);
   if(target>=end||(trueBranch&&trueBranch!=target))return {};
   trueBranch=target;
  }
  if(!trueBranch||pc+20>=end||!addMode(read(pc))||read(pc+4)!=0x910082d0||
     read(pc+8)!=0x9100c2d1||read(pc+12)!=0x9a910201||
     read(pc+16)!=0xaa0103e0||read(pc+20)!=0xd65f03c0)return {};
  return found;
 }();
 next.widget_decoration=[&]()->HomeMaterialRoleSites::WidgetDecoration{
  const char* inner="ViewWidgetConverter.inflateWidgetInner";
  const char* inflate="ViewWidgetConverter.inflate";
  const char* get_xml="FrbResourcesImpl.getXml";
  const char* get_resources="FrbTypedArrayAdapter.getCachedFrbResources";
  const char* image_init="FlutterImageView.initAttributesFromTypedArray";
  const char* drawable="FrbTypedArrayAdapter._getDrawableSyncImpl";
  const char* resource_id="FrbTypedArrayImpl.getResourceId";
  const char* cache="DrawableInflateCache.getOrLoad";
  const char* loader="ResourcesWrapper.getDrawableForDensitySync";
  const char* string="allocateOneByteString";
  std::unordered_map<std::string,Definition> image;
  metadata.definitions({inner,inflate,get_xml,get_resources,image_init,drawable,
                        resource_id,cache,loader,string},image);
  if(image.size()!=10)return {};
  for(const auto& item:image)if(item.second.kind!=2||!item.second.size||
      item.second.size>16384||!verified(item.second.address,item.second.size))return {};
  auto edge=[&](const char* from,const char* to){
   const auto body=image.at(from);uintptr_t hit=0;
   for(const auto& call:calls(body.address,body.size))if(call.target==image.at(to).address){
    if(hit)return uintptr_t(0);
    hit=call.at;
   }
   return hit;
  };
  HomeMaterialRoleSites::WidgetDecoration result{};
  const auto str=image.at(string);
  unsigned strings=0;
  for(auto pc=str.address;pc+24<=str.address+str.size;pc+=4){
   const auto lo=read(pc),hi=read(pc+4);
   if((lo&0xffe0001f)!=0xd2800010||(hi&0xffe0001f)!=0xf2a00010||
      read(pc+8)!=0xaa100042||read(pc+12)!=0xf81ff002||read(pc+16)!=0xf800701f||
      read(pc+20)!=0xb8007006)continue;
   result.string_cid=((lo>>5&65535u)|(hi>>5&65535u)<<16)>>12;++strings;
  }
  if(strings!=1)return {};
  const auto xml=edge(inner,get_xml),decode=edge(inner,inflate),resources=edge(inner,get_resources);
  if(!resources||!xml||!decode||resources>=xml||xml>=decode)return result;
  for(const auto* name:{inner,image_init,drawable}){
   const auto entry=image.at(name).address;
   if(read(entry)!=0xa9bf79fd||read(entry+4)!=0xaa0f03fd)return result;
  }
  // The parameter slots are reused before child creation. Identify the
  // retained closure object that actually feeds Android resource lookup.
  const auto retained=read(resources-16),package=read(resources-8),layout=read(xml-24);
  if((retained&0xffe0001f)!=0x92800011||read(resources-12)!=0xf8716ba0||
     (package&0xffe00fff)!=0xb8400001||read(resources-4)!=0x8b1c8021||
     read(xml-40)!=retained||read(xml-36)!=0xf8716ba0||
     (layout&0xffe00fff)!=0xb8400001||read(xml-20)!=0x8b1c8021||
     read(xml-4)!=0xaa0303e1||read(xml-8)!=0xf8407022||read(xml-16)!=0x93417c22)return result;
  const int payload_spill=-int(((retained>>5)&65535u)+1);
  const unsigned package_field=(package>>12)&511u,layout_field=(layout>>12)&511u;
  if(payload_spill>=-8||payload_spill<-1024||payload_spill%8||package_field==layout_field)return result;
  const auto origin=image.at(inner);
  unsigned boxes=0,mint=0;
  uintptr_t mint_allocator=0;
  for(auto pc=origin.address;pc+44<=resources;pc+=4){
   if(read(pc)!=retained||read(pc+4)!=0xf8316ba2||read(pc+8)!=(0xb8000040|(package_field<<12))||
      read(pc+20)!=0x937f7860||read(pc+24)!=0xeb80047f||read(pc+28)!=0x54000060||
      read(pc+36)!=0xf8007003||read(pc+40)!=(0xb8000040|(layout_field<<12)))continue;
   const auto branch=read(pc+32);
   if((branch>>26)!=37)continue;
   const auto stub=uintptr_t(home_engine::destination(branch,pc+32));
   const auto lo=read(stub+24),hi=read(stub+28);
   if(!verified(stub,40)||(lo&0xffe0001f)!=0xd2800001||(hi&0xffe0001f)!=0xf2a00001||
      read(stub+32)!=0xf81ff001||read(stub+36)!=0xd65f03c0)continue;
   mint=((lo>>5&65535u)|(hi>>5&65535u)<<16)>>12;++boxes;
   mint_allocator=stub;
  }
  if(boxes!=1||!mint)return result;
  result.mint_cid=mint;
  // Both the prederived entry and the live typed-array lookup feed the
  // same unboxed resource ID here, before boxing and the drawable cache key.
  const auto lookup=edge(drawable,resource_id),cached=edge(drawable,cache),uncached=edge(drawable,loader);
  if(!lookup||!cached||!uncached||lookup>=uncached||uncached>=cached)return result;
  const auto lookup_body=image.at(drawable);
  if(lookup-44<lookup_body.address||lookup+32>lookup_body.address+lookup_body.size||
     read(lookup+4)!=0xaa0003e3||(read(lookup+8)&0xfff07fffu)!=0xf85003a2||
     (read(lookup+12)&0xfff07fffu)!=0xf81003a3||read(lookup+16)!=0x937f7860||
     read(lookup+20)!=0xeb80047f)return result;
  const auto receiver_reload=read(lookup+8);
  const auto resource_spill=read(lookup+12);
  if((receiver_reload&0x001ff000u)==(resource_spill&0x001ff000u)||
     read(lookup+24)!=0x54000060||
     !home_dock_app::call_to(read(lookup+28),lookup+28,mint_allocator))return result;
  const auto prederived=read(lookup-36);
  if(read(lookup-40)!=0xaa0003e3||prederived>>26!=5||
     uintptr_t(home_engine::destination(prederived,lookup-36))!=lookup+8)return result;
  const auto init=image.at(image_init);
  result.route=lookup+8;
  result.inflate_begin=origin.address;result.inflate_end=origin.address+origin.size;
  result.image_begin=init.address;result.image_end=init.address+init.size;
  result.payload_spill=payload_spill;result.package_field=package_field;
  result.layout_field=layout_field;
  return result;
 }();
 const auto& decoration=next.widget_decoration;
 next.remote_view_identity=[&]()->HomeMaterialRoleSites::RemoteViewIdentity{
  const char* id="FlutterView.viewId";
  const char* tag="ViewWidgetConverter.createViewFromTag";
  const char* context="FlutterViewController.setResourceContext";
  std::unordered_map<std::string,Definition> native;
  metadata.definitions({id,tag,context},native);
  if(native.size()!=3)return {};
  for(const auto& row:native)if(row.second.kind!=2||row.second.size<32||
     row.second.size>8192||row.second.size%4||!verified(row.second.address,row.second.size))return {};
  const auto view_id=native.at(id).address;
  const auto controller=read(view_id),view_field=read(view_id+20);
  if((controller&0xffe00fff)!=0xb8400022||read(view_id+4)!=0x8b1c8042||
     (view_field&0xffe00fff)!=0xb8400040||read(view_id+24)!=0x8b1c8000||
     read(view_id+28)!=0xd65f03c0)return {};
  const unsigned controller_field=(controller>>12)&511u;
  const auto body=native.at(tag);
  const auto ctx=native.at(context).address;
  uintptr_t site=0;
  for(const auto& edge:calls(body.address,body.size))if(edge.target==ctx){
   if(site||edge.at<body.address+28)return {};
   site=edge.at;
  }
  const auto package=read(ctx+16);
  if(!site||read(site-28)!=(0xb8400001|(controller_field<<12))||read(site-24)!=0x8b1c8021||
     (read(site-16)&0xffe00fff)!=0xb8400082||read(site-12)!=0x8b1c8042||
     read(ctx+8)!=0xaa0203e0||read(ctx+12)!=0xaa0103e4||(package&0xffe00fff)!=0xb8000080)return {};
  return {controller_field,(package>>12)&511u,(view_field>>12)&511u};
 }();
 const auto& identity=next.remote_view_identity;
 next.step_background_setter=[&]()->uintptr_t{
  if(!identity||!decoration.string_cid||!decoration.mint_cid)return 0;
  const char* set="FlutterViewController.setBackgroundResource";
  const char* theme="FlutterViewController._resolveResourceTheme";
  const char* cache="DrawableInflateCache.getOrLoad";
  const char* set_runtime="FlutterViewController.setBackgroundAtRuntime";
  std::unordered_map<std::string,Definition> methods;
  metadata.definitions({set,theme,cache,set_runtime},methods);
  if(!methods.count(set)||!methods.count(theme)||!methods.count(cache))return 0;
  const auto body=methods.at(set);
  const auto minimum=body.address;
  if(body.kind!=2||body.size<64||body.size>8192||body.size%4||!verified(minimum,body.size)||
     read(minimum)!=0xa9bf79fd||read(minimum+4)!=0xaa0f03fd||
     read(minimum+12)!=0xf81f83a1||read(minimum+16)!=0xf81f03a2)return 0;
  unsigned theme_calls=0,load_calls=0,clear_paths=0,package_reads=0;
  for(const auto& edge:calls(minimum,body.size)){
   theme_calls+=edge.target==methods.at(theme).address;
   load_calls+=edge.target==methods.at(cache).address;
  }
  const auto runtime=methods.find(set_runtime);
  const bool runtime_verified=runtime!=methods.end()&&runtime->second.kind==2&&
    runtime->second.size>=16&&runtime->second.size<=8192&&verified(runtime->second.address,runtime->second.size);
  for(auto pc=minimum;pc+40<=minimum+body.size;pc+=4){
   package_reads+=read(pc)==(0xb8400001|(identity.package_name<<12))&&read(pc+4)==0x8b1c8021;
   if(read(pc)!=0x6b16007f||read(pc+4)!=0x54000040||
      (read(pc+8)&0xff00001f)!=0x35000003)continue;
   // A zero resource clears this view's backdrop either through its Dart
   // dispatch slot or by calling the explicit runtime-background setter.
   const bool dispatch=read(pc+12)==0xf85f83a4&&read(pc+16)==0xf85ff080&&read(pc+20)==0xd34c7c00;
   const bool direct=runtime_verified&&read(pc+12)==0xf85f83a1&&read(pc+16)==0xaa1603e2&&
     home_dock_app::call_to(read(pc+20),pc+20,runtime->second.address)&&
     read(pc+24)==0xaa1603e0&&read(pc+36)==0xd65f03c0;
   clear_paths+=dispatch||direct;
  }
  return theme_calls==1&&load_calls==1&&package_reads==1&&clear_paths==1?minimum:0;
 }();
 next.calendar_tint=[&]()->HomeMaterialRoleSites::CalendarTint{
  if(!identity||!decoration.string_cid||!decoration.mint_cid)return {};
  const char* apply="AppWidgetHostViewState._applyBlurOnViews";
  const char* from_default="ColorStateList.getDefaultColor";
  const char* opaque="DrawableDecoration.isOpaqueBackground";
  const char* child="FlutterViewGroup.getChildAt";
  const char* bind="FlutterViewGroup._bindChildViewHierarchy";
  const char* progress="_srcAtopProgressBarTint";
  const char* alpha8="_progressBarAlpha8";
  const char* channels[]={"Color.a","Color.r","Color.g","Color.b"};
  std::unordered_map<std::string,Definition> native;
  metadata.definitions({apply,from_default,opaque,child,bind,progress,alpha8,
                        channels[0],channels[1],channels[2],channels[3]},native);
  if(native.size()!=11)return {};
  for(const auto& row:native)if(row.second.kind!=2||row.second.size<8||
     row.second.size>8192||row.second.size%4||!verified(row.second.address,row.second.size))return {};
  auto unique_call=[&](const char* from,const char* to){
   const auto body=native.at(from);
   uintptr_t found=0;
   for(const auto& call:calls(body.address,body.size))if(call.target==native.at(to).address){
    if(found)return uintptr_t(0);
    found=call.at;
   }
   return found;
  };
  HomeMaterialRoleSites::CalendarTint result{};
  for(size_t i=0;i<4;++i){
   const auto getter=native.at(channels[i]).address;
   const auto load=read(getter);
   if((load&0xffe00fff)!=0xfc400020||read(getter+4)!=0xd65f03c0)return {};
   result.color_channels[i]=(load>>12)&511u;
  }
  const auto children=native.at(child);
  unsigned groups=0,lists=0;
  for(auto pc=children.address;pc+24<=children.address+children.size;pc+=4){
   const auto move=read(pc);
   if((move&0xffe0001f)==0x92800011&&read(pc+4)==0x8b110084&&
      (read(pc+8)&0xffc003ff)==0xf100009f&&(read(pc+12)&0xff00001f)==0x54000009){
    result.group_first=((move>>5)&65535u)+1;result.group_count=((read(pc+8)>>10)&4095u)+1;++groups;
   }
   if((move&0xffe0001f)!=0xd2800011||read(pc+4)!=0xb8716864||read(pc+8)!=0x8b1c8084||
      (read(pc+12)&0xffe00fff)!=0xb8400083||read(pc+16)!=0x93417c60||
      read(pc+20)!=0xeb00005f)continue;
   result.children=(move>>5)&65535u;result.list_length=(read(pc+12)>>12)&511u;++lists;
  }
  unsigned arrays=0;
  for(auto pc=children.address;pc+20<=children.address+children.size;pc+=4){
   if((read(pc)&0xffe00fff)!=0xb8400081||read(pc+4)!=0x8b1c8021||read(pc+8)!=0x8b020830||
      (read(pc+12)&0xffe00fff)!=0xb8400203||read(pc+16)!=0x8b1c8063)continue;
   result.list_data=(read(pc)>>12)&511u;result.array_start=(read(pc+12)>>12)&511u;++arrays;
  }
  if(groups!=1||lists!=1||arrays!=1||result.group_count>32||
     read(children.address+20)!=(0xb8400024|(identity.controller<<12)))return {};
  // Follow the same LayoutChild wrappers that the native hierarchy binder
  // removes when connecting child controllers to their parent.
  const auto hierarchy=native.at(bind);
  uintptr_t join=0;
  for(auto pc=hierarchy.address;pc+24<=hierarchy.address+hierarchy.size;pc+=4){
   const auto move=read(pc),load=read(pc+12),branch=read(pc+20);
   const auto receiver=load&31u;
   if((move&0xffe0001f)!=0xd2800011||(read(pc+4)&0xfffffc1f)!=0xeb11001f||
      read(pc+8)!=0x54000081||(load&0xffe00c00)!=0xb8400000||
      read(pc+16)!=(0x8b1c8000u|receiver<<5|receiver)||branch>>26!=5)continue;
   const auto target=uintptr_t(home_engine::destination(branch,pc+20));
   if(join&&target!=join)continue;
   if(target<=pc||target+24>hierarchy.address+hierarchy.size)continue;
   const auto tag_register=read(target)&31u;
   if(read(target)!=(0xf85ff000u|receiver<<5|tag_register)||
      read(target+4)!=(0xd34c7c00u|tag_register<<5|tag_register)||
      (read(target+8)&0xffe0001f)!=0x92800011||
      read(target+12)!=(0x8b110010u|tag_register<<5)||
      (read(target+16)&0xffc003ff)!=0xf100021f||
      (read(target+20)&0xff00001f)!=0x54000009)continue;
   join=target;
   const unsigned cid=(move>>5)&65535u;
   for(unsigned i=0;i<result.wrapper_count;++i)if(result.wrappers[i].cid==cid)return {};
   if(result.wrapper_count>=sizeof(result.wrappers)/sizeof(*result.wrappers))return {};
   result.wrappers[result.wrapper_count++]={cid,(load>>12)&511u};
  }
  if(!result.wrapper_count)return {};
  result.view_first=((read(join+8)>>5)&65535u)+1;
  result.view_count=((read(join+16)>>10)&4095u)+1;
  // The host's blur target lookup uses the same growable-list representation.
  const auto body=native.at(apply);
  const auto origin=body.address,end=origin+body.size;
  const auto opaque_check=unique_call(apply,opaque);
  if(!unique_call(apply,from_default)||!opaque_check||
     read(origin)!=0xa9bf79fd||read(origin+4)!=0xaa0f03fd||
     (read(origin+12)&0xffe00fff)!=0xf80003a2||
     read(origin+16)!=0xd2800000||(read(origin+20)&0xffe00fff)!=0xf80003a0||
     read(origin+24)!=(0xb8400041|(result.list_length<<12))||
     read(origin+40)!=(0xb8400041|(result.list_data<<12))||
     read(origin+44)!=0x8b1c8021||read(origin+48)!=0x8b000830||
     read(origin+52)!=(0xb8400203|(result.array_start<<12))||
     read(origin+56)!=0x8b1c8063||read(origin+60)!=(0xb8400061|(identity.controller<<12)))return {};
  auto spill=[](uint32_t word){return int((word>>12)&511u)-512;};
  result.list_spill=spill(read(origin+12));result.index_spill=spill(read(origin+20));
  auto pool=[&](uintptr_t pc,unsigned reg){
   const auto add=read(pc),load=read(pc+4);
   if((add&0xffc003ffu)!=(0x91400360u|reg)||
      (load&0xffc003ffu)!=(0xf9400000u|reg<<5|reg))return 0u;
   return (((add>>10)&4095u)<<12)+(((load>>10)&4095u)*8);
  };
  // This other native consumer returns the same canonical color when alpha is zero.
  const auto alpha=native.at(alpha8).address;
  const auto progress_body=native.at(progress);
  if(read(alpha+28)!=0x9358fc01||read(alpha+36)!=0x12001c22)return {};
  unsigned fallback=0;
  for(const auto& call:calls(progress_body.address,progress_body.size)){
   if(call.target!=alpha||read(call.at+4)!=0xf81e03a0||read(call.at+8)!=0xb50000c0)continue;
   if(fallback)return {};
   fallback=pool(call.at+12,0);
  }
  if(!fallback)return {};
  unsigned routes=0;
  for(auto pc=origin+12;pc+80<=end;pc+=4){
   if(read(pc)!=0x1e6c1001||read(pc+4)!=0x1e612060||read(pc+8)!=0x910082d0||
      read(pc+12)!=0x9100c2d1||read(pc+16)!=0x9a91c200||
      (read(pc+20)&0xfff8001f)!=0x37200000||
      (read(pc-8)&0xffe00fff)!=0xfc4003a1||read(pc-4)!=0x1e622823)continue;
   const auto target=pc+20+4*((read(pc+20)>>5)&16383u);
   if(target<=pc||target+8>end||pool(target,4)!=fallback||
      (read(pc+32)&0xffe00fff)!=0xf84003a3||read(pc+56)!=0xaa0303e1||
      (read(pc+68)&0xffc003ffu)!=0x9100001e||read(pc+72)!=0xf87e7abe||
      read(pc+76)!=0xd63f03c0||opaque_check+56>end||
      read(opaque_check+44)!=read(pc+68)||read(opaque_check+48)!=read(pc+72)||
      read(opaque_check+52)!=read(pc+76))continue;
   result.color_spill=spill(read(pc+32));result.route=pc;++routes;
  }
  if(routes!=1)return {};
  result.transparent_pool=fallback;
  return result;
 }();
 auto& clock=next.clock_widget;
 auto verified_methods=[&](const std::unordered_set<std::string>& names){
  std::unordered_map<std::string,Definition> defs;
  metadata.definitions(names,defs);
  if(defs.size()!=names.size())return decltype(defs){};
  for(const auto& item:defs){
   const auto& body=item.second;
   if(body.kind!=2||body.size<16||body.size>8192||body.size%4||
      !verified(body.address,body.size))return decltype(defs){};
  }
  return defs;
 };
 next.maml_radius=[&]()->HomeMaterialRoleSites::MamlRadius{
  const char* publish="MamlWidgetGetxController._pushWidgetRadius";
  const char* compute="MamlWidgetGetxController.computeRoundedCornersRadius";
  const char* density="DeviceConfig.systemDensity";
  const char* set="MamlController.putVariableNumber";
  const char* run="MamlController._checkAndRun";
  const auto defs=verified_methods({publish,compute,density,set,run});
  if(defs.empty())return {};
  const auto producer=defs.at(publish),setter=defs.at(set);
  // The widget host converts its logical radius to MAML pixels before
  // submitting the variable. Leave all other putVariableNumber callers alone.
  if(read(setter.address)!=0xa9bf79fd||read(setter.address+4)!=0xaa0f03fd||
     read(setter.address+20)!=0xfc1e83a0)return {};
  const auto writes=calls(setter.address,setter.size);
  if(std::count_if(writes.begin(),writes.end(),[&](const Call& edge){
   return edge.target==defs.at(run).address;
  })!=1)return {};
  uintptr_t measured=0,density_read=0,write=0;
  for(const auto& edge:calls(producer.address,producer.size)){
   if(edge.target==defs.at(compute).address){
    if(measured)return {};
    measured=edge.at;
   }
   if(edge.target==defs.at(density).address){
    if(density_read)return {};
    density_read=edge.at;
   }
   if(edge.target==setter.address){
    if(write||edge.at<producer.address+12||read(edge.at-12)!=0x4ea21c40||
       (read(edge.at-8)&0xffc003ff)!=0x91400362||
       (read(edge.at-4)&0xffc003ff)!=0xf9400042)return {};
    write=edge.at;
   }
  }
  if(!measured||measured>=density_read||density_read>=write)return {};
  unsigned pixels=0;
  for(auto pc=density_read+4;pc<write;pc+=4)pixels+=read(pc)==0x1e600822;
  const unsigned variable_pool=(((read(write-8)>>10)&4095u)<<12)+
                               (((read(write-4)>>10)&4095u)*8);
  return pixels==1&&variable_pool?
   HomeMaterialRoleSites::MamlRadius{setter.address,write+4,variable_pool}:HomeMaterialRoleSites::MamlRadius{};
 }();
 next.widget_stack_background=[&]()->HomeMaterialRoleSites::WidgetStackBackground{
  const char* wrap="WidgetContainerWidget.wrapWithStackBackground";
  const char* maml="MamlWidgetContainer._mamlWidget";
  const char* phone="MiuiWidgetContainer._buildPhoneWidgetContainer";
  const char* pad="MiuiWidgetContainer._buildPadWidgetContainer";
  const char* pad_scale="MiuiWidgetContainer._wrapPadHostViewWithFullSizeScale";
  const char* maml_radius="MamlWidgetGetxController.computeRoundedCornersRadius";
  const char* miui_radius="MiuiWidgetGetxController.computeRoundedCornersRadius";
  const char* miui_view="MiuiWidgetGetxController.buildAppWidgetView";
  std::unordered_map<std::string,Definition> functions;
  metadata.definitions({wrap,maml,phone,pad,pad_scale,maml_radius,miui_radius,miui_view},functions);
  if(!functions.count(wrap))return {};
  const auto wrapper=functions.at(wrap);
  const auto entry=wrapper.address;
  if(wrapper.kind!=2||wrapper.size<88||wrapper.size>1024||!verified(entry,wrapper.size)||
     read(entry)!=0xa9bf79fd||read(entry+4)!=0xaa0f03fd||read(entry+12)!=0xaa0303e0||
     (read(entry+24)&0xffe00fff)!=0xf80003a3||(read(entry+28)&0xffe00fff)!=0xf80003a5)return {};
  // Match the branch that returns the original foreground before building
  // the native stack background and its opacity/filter wrappers.
  if(read(entry+60)!=(read(entry+28)^0x00400007u)||
     (read(entry+64)&0xfff8001f)!=0x36200002||
     read(entry+68)!=(read(entry+24)^0x00400003u)||
     read(entry+72)!=0xaa1d03ef||read(entry+76)!=0xa8c179fd||read(entry+80)!=0xd65f03c0)return {};
  HomeMaterialRoleSites::WidgetStackBackground result{};
  unsigned count=0;
  for(const auto* factory:{maml,phone,pad}){
   const bool is_maml=factory==maml;
   const auto producer=functions.find(factory),radius=functions.find(is_maml?maml_radius:miui_radius);
   const auto view=functions.find(miui_view);
   if(producer==functions.end()||radius==functions.end()||(!is_maml&&view==functions.end()))continue;
   const auto body=producer->second;
   if(body.kind!=2||!body.size||body.size>4096||!verified(body.address,body.size))continue;
   // AOT places the Obx render closure just after its named factory. Verify
   // the entire route from the native radius/view producers through the
   // backdrop call. Placeholder-only factories never participate here.
   const auto begin=body.address+body.size;
   if(read(begin)!=0xa9bf79fd||read(begin+4)!=0xaa0f03fd||read(begin+12)!=0xf9400ba0)continue;
   uintptr_t call_site=0;
   bool uses_radius=false,uses_view=is_maml;
   for(const auto& call:calls(begin,1024)){
    uses_radius|=call.target==radius->second.address;
    if(!is_maml)uses_view|=call.target==view->second.address;
    if(call.target!=entry)continue;
    if(call_site||!uses_radius||!uses_view){call_site=0;break;}
    // Child in x3 and the native unboxed radius in d0 must reach the wrapper.
    const auto child=read(call.at-8),radius_arg=read(call.at-4);
    const bool direct_child=(child&0xffe00fff)==0xf84003a3;
    const bool maml_child=is_maml&&read(call.at-20)==0xaa0103e3&&read(call.at+4)==0xaa0003e1;
    const auto scale=functions.find(pad_scale);
    const auto scale_call=read(call.at-24);
    const bool pad_child=factory==pad&&scale!=functions.end()&&(scale_call>>26)==37&&
     uintptr_t(home_engine::destination(scale_call,call.at-24))==scale->second.address&&
     read(call.at-12)==0xaa0003e3;
    if(!direct_child&&!maml_child&&!pad_child)continue;
    if((radius_arg&0xffe00fff)!=0xfc4003a0&&(read(call.at-8)&0xffe00fff)!=0xfc4003a0)continue;
    call_site=call.at;
   }
   if(call_site&&verified(begin,call_site+8-begin))result.live_callers[count++]=call_site+4;
  }
  if(count)result.entry=entry;
  return result;
 }();
 next.widget_clip=[&]()->HomeMaterialRoleSites::WidgetClip{
  if(!next.widget_owners)return {};
  const char* render="RenderObjectElement.renderObject";
  const char* layer="RenderObject.layer";
  const char* set_engine="Layer.engineLayer=";
  const char* dispose="_NativeEngineLayer._dispose$Method$FfiNative";
  const char* create_element="SingleChildRenderObjectWidget.createElement";
  const auto base=verified_methods({render,layer,set_engine,dispose,create_element});
  if(base.empty())return {};
  auto field=[](uint32_t instruction){return (instruction>>12)&511u;};
  auto& element=base.at(render);
  auto& getter=base.at(layer);
  if((read(element.address)&0xffe00fff)!=0xb8400020||read(element.address+4)!=0x8b1c8000||
     (read(getter.address)&0xffe00fff)!=0xb8400022||read(getter.address+4)!=0x8b1c8042||
     (read(getter.address+8)&0xffe00fff)!=0xb8400040||read(getter.address+12)!=0x8b1c8000||
     read(getter.address+16)!=0xd65f03c0)return {};
  HomeMaterialRoleSites::WidgetClip result{};
  const auto create_element_body=base.at(create_element);
  unsigned element_allocations=0;
  for(const auto& edge:calls(create_element_body.address,create_element_body.size))if(const auto cid=tag(edge.target)){
   result.element_type=cid;++element_allocations;
  }
  if(element_allocations!=1)return {};
  result.render_field=field(read(element.address));
  result.handle_field=field(read(getter.address));
  result.layer_field=field(read(getter.address+8));
  const auto setter=base.at(set_engine);
  unsigned setters=0;
  for(auto pc=setter.address;pc+56<=setter.address+setter.size;pc+=4){
   if((read(pc)&0xffe00fff)!=0xb8400041||read(pc+4)!=0x8b1c8021||
      (read(pc+16)&0xffe00fff)!=0xb8400023||read(pc+20)!=0x8b1c8063||
      (read(pc+28)&0xffe00fff)!=0xb8400061||read(pc+32)!=0x8b1c8021||
      (read(pc+44)&0xffe00fff)!=0xf8400024||read(pc+48)!=0xf9400081)continue;
   const auto engine_field=field(read(pc));
   bool store=false,dispose_call=false;
   for(auto p=pc+52;p<setter.address+setter.size;p+=4)
    store|=read(p)==(0xb8000040|(engine_field<<12));
   for(const auto& call:calls(pc+52,setter.address+setter.size-pc-52))
    dispose_call|=call.target==base.at(dispose).address;
   if(!store||!dispose_call)continue;
   result.engine_field=engine_field;result.native_ref_field=field(read(pc+16));
   result.holder_field=field(read(pc+28));result.peer_field=field(read(pc+44));++setters;
  }
  if(setters!=1)return {};
  const char* create[]={"ClipRRect.createRenderObject","ClipRSuperellipse.createRenderObject"};
  const char* paint[]={"RenderClipRRect.paint","RenderClipRSuperellipse.paint"};
  const char* push[]={"PaintingContext.pushClipRRectImage","PaintingContext.pushClipRSuperellipse"};
  const char* scene[]={"ClipRRectLayer.addToScene","ClipRSuperellipseLayer.addToScene"};
  const char* scene_push[]={"_NativeSceneBuilder.pushClipRRect","_NativeSceneBuilder.pushClipRSuperellipse"};
  for(unsigned i=0;i<2;++i){
   const auto defs=verified_methods({create[i],paint[i],push[i],scene[i],scene_push[i]});
   if(defs.empty())continue;
   const auto a=defs.at(create[i]),b=defs.at(paint[i]),c=defs.at(scene[i]);
   unsigned render_cls=0,layer_cls=0,allocs=0,layer_matches=0,pushes=0,scene_matches=0;
   for(const auto& call:calls(a.address,a.size))if(const unsigned cid=tag(call.target)){
    render_cls=cid;++allocs;
   }
   for(const auto& call:calls(b.address,b.size))pushes+=call.target==defs.at(push[i]).address;
   for(auto pc=b.address;pc+52<=b.address+b.size;pc+=4){
    if(read(pc)!=(0xb8400067|(result.handle_field<<12))||read(pc+4)!=0x8b1c80e7||
       read(pc+12)!=(0xb84000e8|(result.layer_field<<12))||read(pc+16)!=0x8b1c8108||
       read(pc+40)!=0xd34c7c84||(read(pc+44)&0xffe0001f)!=0xd2800011||
       read(pc+48)!=0xeb11009f)continue;
    layer_cls=(read(pc+44)>>5)&65535u;++layer_matches;
   }
   for(const auto& call:calls(c.address,c.size))
    if(call.target==defs.at(scene_push[i]).address&&call.at+16<=c.address+c.size&&
       read(call.at+8)==0xaa0003e2&&
       (read(call.at+12)>>26)==0x25&&
       uintptr_t(home_engine::destination(read(call.at+12),call.at+12))==setter.address)
     ++scene_matches;
   if(allocs==1&&pushes==1&&layer_matches==1&&scene_matches==1){
    result.render_types[i]=render_cls;result.layer_types[i]=layer_cls;
   }
  }
  if(result.render_types[0]||result.render_types[1]){
   if(read(setter.address)!=0xa9bf79fd||read(setter.address+4)!=0xaa0f03fd)return {};
   result.mount=setter.address;
  }
  // The home container owns the card clip above ScrollAwareMamlWidget.
  // Confirm the native content branch computes a card radius, then find
  // the container allocated by the builder and given to the thumbnail manager.
  const char* builder="WidgetMamlBuilder.build";
  const char* container="MamlWidgetContainer._buildContentWidget";
  const char* content="MamlWidgetContainer._mamlWidget";
  const char* radius="MamlWidgetGetxController.computeRoundedCornersRadius";
  const char* thumbnail="WidgetSnapshotManager.buildWidgetForThumbnail";
  const auto maml=verified_methods({builder,container,content,radius,thumbnail});
  if(maml.empty())return result;
  const auto widget=maml.at(builder),outer=maml.at(container),inner=maml.at(content);
  const auto outer_calls=calls(outer.address,outer.size),inner_calls=calls(inner.address,inner.size);
  const auto invokes=[](const auto& edges,uintptr_t target){
   return std::any_of(edges.begin(),edges.end(),[&](const Call& edge){return edge.target==target;});
  };
  if(!invokes(outer_calls,inner.address)||!invokes(inner_calls,maml.at(radius).address))return result;
  const auto built=calls(widget.address,widget.size);
  const auto snapshot=maml.at(thumbnail).address;
  unsigned owner=0;
  uintptr_t constructor=0;
  for(size_t i=0;i+2<built.size();++i){
   const auto candidate=tag(built[i].target);
   if(!candidate||read(built[i+1].at-16)!=0xaa0003e1)continue;
   const auto consumer=std::find_if(built.begin()+i+2,built.end(),[&](const Call& call){
    return call.target==snapshot;
   });
   if(consumer==built.end()||consumer->at-built[i+1].at>80)continue;
   // The first consumer constructs the allocated container. The snapshot
   // consumer reloads that same object from the allocation's frame slot.
   const auto save=read(built[i].at+4),load=read(consumer->at-12);
   if((save&0xffe00fff)!=0xf80003a0||(load&0xffe00fff)!=0xf84003a2||
      (save&0x001ff000)!=(load&0x001ff000))continue;
   if(!verified(built[i+1].target,12)||(owner&&(owner!=candidate||constructor!=built[i+1].target)))return result;
   owner=candidate;
   constructor=built[i+1].target;
  }
  if(owner&&std::find(std::begin(next.widget_owners.containers),std::end(next.widget_owners.containers),owner)==
            std::end(next.widget_owners.containers))result.maml_container=owner;
  return result;
 }();
 const char* create_clock="GadgetClock.createState";
 const char* update_clock="_GadgetClock.didUpdateWidget";
 const char* build_clock="_GadgetClock.build";
 const char* maml_from_zip="MamlAppWidget.fromZip";
 const auto gadget=verified_methods({create_clock,update_clock,build_clock,maml_from_zip});
 if(!gadget.empty()){
  const auto create=gadget.at(create_clock),update=gadget.at(update_clock),build=gadget.at(build_clock);
  unsigned state=0,widget=0,allocators=0,checks=0,hosts=0;
  for(const auto& call:calls(create.address,create.size))if(const auto cid=tag(call.target)){
   state=cid;++allocators;
  }
  for(auto pc=update.address;pc+8<=update.address+update.size;pc+=4){
   if((read(pc)&0xffe0001f)==0xd2800011&&read(pc+4)==0xeb11009f){
    widget=(read(pc)>>5)&65535u;++checks;
   }
  }
  for(const auto& call:calls(build.address,build.size))hosts+=call.target==gadget.at(maml_from_zip).address;
  if(allocators==1&&checks==1&&hosts==1){clock.gadget_state=state;clock.gadget_widget=widget;}
 }
 // The backdrop can be an ancestor of GadgetClock. Resolve the container's
 // own model discriminator and confirm its clock arm allocates that child.
 if(clock.gadget_widget&&next.widget_owners){
  const char* container_build="GadgetWidgetContainer.buildWidget";
  const char* resize="GadgetGetxController.getResizeScale";
  const auto defs=verified_methods({container_build,resize});
  if(!defs.empty()){
   const auto body=defs.at(container_build);
   const auto model=next.widget_owners.model_fields[1];
   uintptr_t clock_child=0;unsigned clock_children=0;
   for(const auto& call:calls(body.address,body.size))if(tag(call.target)==clock.gadget_widget){
    clock_child=call.at;++clock_children;
   }
   auto branch_target=[&](uintptr_t pc){
    const int32_t delta=(read(pc)>>5)&0x7ffff;
    return pc+4*(delta-(delta&0x40000?0x80000:0));
   };
   HomeMaterialRoleSites::ClockWidget candidate{};
   unsigned matches=0;
   for(auto pc=body.address;clock_children==1&&model&&pc+108<=clock_child;pc+=4){
    const auto field=read(pc+12);
    if(read(pc)!=(0xb8400003|(model<<12))||read(pc+4)!=0x8b1c8063||
       (field&0xffe0001f)!=0xd2800011||read(pc+16)!=0xb8716861||read(pc+24)!=0x93417c22)continue;
    const auto begin=pc+36;
    const auto cmp_max=read(begin),cmp_min=read(begin+8),cmp_low=read(begin+16);
    const auto cmp_exact=read(begin+24),cmp_last=read(begin+40);
    if((cmp_max&0xffc003ff)!=0xf100005f||(cmp_min&0xffc003ff)!=0xf100005f||
       (cmp_low&0xffc003ff)!=0xf100005f||(cmp_last&0xffc003ff)!=0xf100005f||
       (cmp_exact&0xffc003ff)!=0x7100003f)continue;
    const auto arm=begin+56;
    if((read(begin+4)&0xff00001f)!=0x5400000c||(read(begin+12)&0xff00001f)!=0x5400000c||
       (read(begin+20)&0xff00001f)!=0x5400000c||(read(begin+28)&0xff00001f)!=0x54000000||
       (read(begin+44)&0xff00001f)!=0x5400000a||branch_target(begin+12)!=arm||
       branch_target(begin+28)!=arm||branch_target(begin+44)!=arm||
       (read(arm)&0xffe00fff)!=0xb8400004||(read(clock_child+12)&0xffe00fff)!=0xb8000020)continue;
    const unsigned min=(cmp_min>>10)&4095u,max=(cmp_max>>10)&4095u,exact=((cmp_exact>>10)&4095u)/2;
    if(!exact||exact!=((cmp_low>>10)&4095u)||((cmp_exact>>10)&1u)||
       min!=((cmp_last>>10)&4095u)||exact>=min||min>max)continue;
    unsigned resize_calls=0;
    for(const auto& call:calls(arm,clock_child-arm))resize_calls+=call.target==defs.at(resize).address;
    if(resize_calls!=1)continue;
    candidate.gadget_type_field=(field>>5)&65535u;
    candidate.gadget_type_exact=exact;candidate.gadget_type_min=min;candidate.gadget_type_max=max;++matches;
   }
   if(matches==1){
    clock.gadget_type_field=candidate.gadget_type_field;clock.gadget_type_exact=candidate.gadget_type_exact;
    clock.gadget_type_min=candidate.gadget_type_min;clock.gadget_type_max=candidate.gadget_type_max;
   }
  }
 }
 if(next.widget_owners&&decoration.string_cid){
  const char* title="_ScrollAwareMamlWidgetState.mamlTitle";
  const char* attach="_ScrollAwareMamlWidgetState._attachController";
  const char* registration="WidgetControllerLifecycle._registerMamlController";
  const char* predicate="MamlWidgetUtils.isClock";
  const char* catalog="MamlWidgetUtils.clockMamls";
  const auto defs=verified_methods({title,attach,registration,predicate,catalog});
  if(!defs.empty()){
   const auto pool_slot=[&](uintptr_t pc,unsigned reg){
    const auto hi=read(pc),lo=read(pc+4);
    if((hi&0xffc003ff)!=(0x91400360|reg)||(lo&0xffc003ff)!=(0xf9400000|(reg<<5)|reg))return 0u;
    return ((hi>>10)&4095u)*4096+((lo>>10)&4095u)*8;
   };
   const auto title_load=read(defs.at(title).address+16);
   const unsigned model=(title_load>>12)&511u;
   const auto factory=defs.at(attach);
   unsigned registrations=0,model_loads=0;
   for(const auto& call:calls(factory.address,factory.size))if(call.target==defs.at(registration).address){
    ++registrations;
    if(call.at<factory.address+96||read(call.at-12)!=0xaa0503e1)continue;
    for(auto pc=call.at-96;pc+4<call.at;pc+=4){
     const auto load=read(pc);
     if((load&0xffe00fff)==0xb8400025&&read(pc+4)==0x8b1c80a5)
      model_loads+=((load>>12)&511u)==model?1:2;
    }
   }
   const auto body=defs.at(predicate);
   unsigned id=0,uri=0,keyword=0,keyword_count=0;
   bool ambiguous=false;
   for(auto pc=body.address;pc+8<=body.address+body.size;pc+=4){
    const auto imm=read(pc),load=read(pc+4);
    if((imm&0xffe0001f)==0xd2800011){
     auto* field=load==0xb8716802?&id:load==0xb8716801?&uri:nullptr;
     if(field){ambiguous|=*field!=0;*field=(imm>>5)&65535u;}
    }
    if(uri&&pc+12<=body.address+body.size&&read(pc+8)==0xa90005f0){
     if(auto offset=pool_slot(pc,16)){keyword=offset;++keyword_count;}
    }
   }
   unsigned count=0;
   uintptr_t target=0;
   const auto ids=defs.at(catalog);
   for(const auto& call:calls(ids.address,ids.size)){
    if(call.at<ids.address+8||(read(call.at-8)&0xffc003ff)!=0x91400362)continue;
    const auto offset=pool_slot(call.at-8,2);
    if(!offset||count==32||(target&&target!=call.target)){ambiguous=true;break;}
    clock.ids[count++]=offset;target=call.target;
   }
   if(!ambiguous&&defs.at(title).size>=20&&(title_load&0xffe00fff)==0xb8400041&&model&&
      registrations==1&&model_loads==1&&id&&uri&&keyword_count==1&&count){
    clock.maml_model=model;clock.maml_id=id;clock.maml_uri=uri;
    clock.keyword_pool=keyword;clock.id_count=count;
   }
  }
 }
 next.folder_layer=[&]()->HomeMaterialRoleSites::FolderLayer{
  const char* getter="RenderBackdropFilter.layer";
  const char* setter="BackdropFilterLayer.filter=";
  const char* scene="BackdropFilterLayer.addToScene";
  const char* push="_NativeSceneBuilder.pushBackdropFilter";
  std::unordered_map<std::string,Definition> layer;
  metadata.definitions({getter,setter,scene,push},layer);
  if(layer.size()!=4)return {};
  for(const auto& row:layer)
   if(row.second.kind!=2||row.second.size<24||row.second.size>2048||
      row.second.size%4||!verified(row.second.address,row.second.size))return {};
  HomeMaterialRoleSites::FolderLayer result{};
  const auto get=layer.at(getter);
  const auto load_mask=0xffe00fffu;
  auto field=[](uint32_t opcode){return (opcode>>12)&511u;};
  for(auto pc=get.address;pc+48<=get.address+get.size;pc+=4){
   if((read(pc)&load_mask)!=0xb8400020||read(pc+4)!=0x8b1c8000||
      (read(pc+8)&load_mask)!=0xb8400003||read(pc+12)!=0x8b1c8063||
      read(pc+16)!=0xaa0303e0||read(pc+32)!=0xf85ff004||read(pc+36)!=0xd34c7c84||
      (read(pc+40)&0xffe0001f)!=0xd2800011||read(pc+44)!=0xeb11009f)continue;
   if(result.layer_cid)return {};
   result.handle_field=field(read(pc));
   result.layer_field=field(read(pc+8));
   result.layer_cid=(read(pc+40)>>5)&65535u;
  }
  if(!result.handle_field||!result.layer_field||!result.layer_cid)return {};
  const auto set=layer.at(setter);
  for(auto pc=set.address+8;pc+20<=set.address+set.size;pc+=4){
   if(read(pc-8)!=0xf85f83a1||read(pc-4)!=0xf85f03a0||(read(pc)&load_mask)!=0xb8000020||
      read(pc+4)!=0x385ff030||read(pc+8)!=0x385ff011||
      read(pc+12)!=0x8a500a30||read(pc+16)!=0xea5c821f)continue;
   if(result.filter_field)return {};
   result.filter_field=field(read(pc));
  }
  if(!result.filter_field)return {};
  const auto add=layer.at(scene);
  unsigned reads=0,pushes=0,identities=0;
  for(auto pc=add.address;pc+16<=add.address+add.size;pc+=4){
   if((read(pc)&load_mask)==0xb8400064&&field(read(pc))==result.filter_field&&
      read(pc+4)==0x8b1c8084&&read(pc+8)==0xf81e03a4&&read(pc+12)==0x6b16009f)++reads;
   if((read(pc)>>26)==0x25&&uintptr_t(home_engine::destination(read(pc),pc))==layer.at(push).address&&
      pc>=add.address+16&&read(pc-16)==0xf85e03a2){
    ++pushes;
    if(next.widget_clip.mount&&pc+16<=add.address+add.size&&
       read(pc+4)==0xf85f83a1&&read(pc+8)==0xaa0003e2&&
       home_dock_app::call_to(read(pc+12),pc+12,next.widget_clip.mount))++identities;
   }
  }
  // The effective layer filter can survive a value-equal render filter
  // assignment. The same field is the filter passed to the scene builder.
  result.scene_identity=identities==1;
  return reads==1&&pushes==1?result:HomeMaterialRoleSites::FolderLayer{};
 }();
 out=next;return true;
}
}
