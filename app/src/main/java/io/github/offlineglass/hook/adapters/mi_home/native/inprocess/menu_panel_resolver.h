#pragma once
#include "menu_panel_sites.h"
#include "launcher_semantics_sites.h"
#include <string_view>

namespace home_menu_panel {
template<class Compare>
bool resolve(const home_engine::Elf& elf,const home_engine::Elf& metadata,Compare&& compare,HomeMenuPanelSites& out){
 using home_engine::Definition;
 using home_dock_app::word;
 out={};HomeMenuPanelSites next{};
 enum Role {ClassicEq,Classic,ComposeEq,Compose,Gaussian,ColorEq,UiColor,Radius,Build,End,Start,Blur,
   Scope,Create,Update,Enabled,RenderPaint,CreateElement,ReadRender,Filter,Foreground,Rect,ClassicCtor,ClassicFfi,Count};
 const char* names[Count]={"_ClassicBlurRectImageFilter.==","_ClassicBlurRectImageFilter.nativeFilter",
  "_ComposeImageFilter.==","_ComposeImageFilter.nativeFilter","_GaussianBlurImageFilter.==","ColorFilter.==",
  "Color.withValues","BlurUtilities.getShortcutMenuBlurRadiusPx","ShortcutMenuAnimationFolmeState.build",
  "HyperDispersionShadow.Shadow_Regular","ShortcutMenuAnimationFolmeState.startAnim","_ShortCutBlurChild.createState",
  "ShortcutMenuAnimationFolme.createState","BackdropFilter.createRenderObject","BackdropFilter.updateRenderObject",
  "RenderBackdropFilter.enabled=","RenderObject.markNeedsPaint","SingleChildRenderObjectWidget.createElement",
  "RenderObjectElement.renderObject","RenderBackdropFilter.filter=","ImageFiltered.createRenderObject","Rect.==",
  "_ImageFilter._initClassicBlurRect","_ImageFilter.__initClassicBlurRectV2$Method$FfiNative"};
 std::vector<Definition> defs[Count];
 std::unordered_map<std::string_view,unsigned> index;
 for(unsigned i=0;i<Count;i++)index.emplace(names[i],i);
 metadata.visit_definitions([&](const char* name,Definition def){
  const auto found=index.find(name);
  if(found!=index.end()&&def.kind==2&&defs[found->second].size()<16)defs[found->second].push_back(def);
 });
 for(unsigned i=0;i<Count;i++){
  if(i==Rect||i==RenderPaint){if(defs[i].empty()||defs[i].size()==16)return false;}
  else if(i==ClassicCtor||i==ClassicFfi){if(defs[i].size()>1)return false;}
  else if(defs[i].size()!=1)return false;
  for(const auto& def:defs[i])if(def.size>16384||def.size%4||!elf.code(def.address,def.size))return false;
 }
 const auto get=[&](Role role){return defs[role].front();};
 const auto address=[&](Role role){return get(role).address;};
 const auto end=[&](Role role){const auto def=get(role);return def.address+def.size;};
 const auto read=[&](uintptr_t pc){const auto* code=elf.code(pc,4);return code?word(code):0u;};
 const auto checked=[&](uintptr_t pc,size_t count){return pc&&compare(elf,pc,count);};
 const auto off=[](uint32_t ins){const auto offset=int((ins>>12)&511);return offset<256?offset:offset-512;};
 const auto find=[&](uintptr_t from,uintptr_t to,auto&& check){
  uintptr_t hit=0;
  for(auto pc=from;pc<to;pc+=4)if(check(pc)){if(hit)return uintptr_t(0);hit=pc;}
  return hit;
 };
 struct Call{uintptr_t pc,target;};
 const auto calls=[&](uintptr_t pc,size_t size){
  std::vector<Call> result;
  if(!elf.code(pc,size))return result;
  for(auto at=pc;at+4<=pc+size;at+=4){
   const auto ins=read(at);if(ins>>26==0x25)result.push_back({at,uintptr_t(home_engine::destination(ins,at))});
  }
  return result;
 };
 const auto flow=[&](Role role){return calls(address(role),get(role).size);};
 const auto tag=[&](uintptr_t pc){
  const auto lo=read(pc),hi=read(pc+4);
  return (lo&0xffe0001f)==0xd2800002&&(hi&0xffe0001f)==0xf2a00002&&checked(pc,8)?
   ((lo>>5&65535)|((hi>>5&65535)<<16))>>12:0u;
 };
 const auto allocation=[&](Role role,bool render=false){
  unsigned cid=0;
  for(const auto& call:flow(role)){
   if(render&&read(call.pc+4)!=0xaa0003e1)continue;
   if(const auto value=tag(call.target)){
    if(cid||!checked(call.pc,render?8:4))return 0u;
    cid=value;
   }
  }
  return cid;
 };
 const auto equality=[&](const Definition& def){
  const auto pc=find(def.address,def.address+def.size-4,[&](auto at){
   return (read(at)&0xffe0001f)==0xd2800011&&(read(at+4)&0xffe0fc1f)==0xeb00001f;});
  return checked(pc,8)?read(pc)>>5&65535:0u;
 };
 const uint32_t ret[]={0xaa1d03ef,0xa8c179fd,0xd65f03c0};
 for(auto role:{Classic,Compose}){
  const auto native=flow(role);
  const auto pc=home_launcher_sites::unique_window(elf,get(role),ret,compare);
  if(!pc||native.size()!=2||!checked(address(role),get(role).size))return false;
  if(role==Classic)next.classic=pc;else next.compose=pc;
 }
 next.classic_cid=equality(get(ClassicEq));next.compose_cid=equality(get(ComposeEq));
 next.gaussian_cid=equality(get(Gaussian));next.color_cid=equality(get(ColorEq));next.ui_color_cid=allocation(UiColor);
 next.scope_cid=allocation(Scope);next.state_cid=next.scope_cid;next.blur_cid=allocation(Blur);
 next.render_cid=allocation(Create,true);next.element_cid=allocation(CreateElement);
 auto doubles=[&](const Definition& def){
  std::unordered_set<unsigned> fields;
  for(auto pc=def.address;pc<def.address+def.size;pc+=4)if((read(pc)&0xffe00fe0)==0xfc400020)fields.insert((read(pc)>>12)&511);
  return fields;
 };
 const auto gaussian=doubles(get(Gaussian));
 if(gaussian.size()<8||gaussian.size()>24||!gaussian.count(7)||!gaussian.count(15)||
    !checked(address(Gaussian),get(Gaussian).size))return false;
 std::copy(gaussian.begin(),gaussian.end(),next.gaussian_fields);
 std::sort(next.gaussian_fields,next.gaussian_fields+gaussian.size());
 for(const auto& def:defs[Rect])if(doubles(def)==std::unordered_set<unsigned>{7,15,23,31}){
  const auto cid=equality(def);if(!cid)continue;
  if(next.rect_cid||!checked(def.address,def.size))return false;
  next.rect_cid=cid;
 }
 if(!next.classic_cid||!next.compose_cid||!next.gaussian_cid||!next.color_cid||!next.ui_color_cid||
    !next.scope_cid||!next.blur_cid||!next.render_cid||!next.element_cid||!next.rect_cid)return false;
 const auto radius=address(Radius),region=end(Build);
 if(radius<=region||radius-region>=4096)return false;
 unsigned radius_calls=0,classic_calls=0;
 for(const auto& item:calls(region,radius-region)){
  if(item.target==radius){if(!checked(item.pc,4))return false;++radius_calls;}
  if(tag(item.target)==next.classic_cid){if(!checked(item.pc,4))return false;++classic_calls;}
 }
 if(radius_calls!=1||classic_calls!=1)return false;
 auto classic_ctor=defs[ClassicCtor].empty()?end(Classic):address(ClassicCtor);
 size_t classic_size=defs[ClassicCtor].empty()?0:get(ClassicCtor).size;
 if(!classic_size){
  if(defs[ClassicFfi].size()!=1)return false;
  for(const auto& item:calls(classic_ctor,0x600))if(item.target==address(ClassicFfi)){
   if(classic_size)return false;
   classic_size=item.pc-classic_ctor+4;
  }
 }
 unsigned classic_fields=0;
 for(auto pc=classic_ctor;pc<classic_ctor+classic_size;pc+=4){
  const auto ins=read(pc);
  if(ins==0xf841b003)classic_fields|=8;
  if((ins&0xffe00fe0)!=0xb8400000)continue;
  switch(off(ins)){case 59:classic_fields|=1;break;case 63:classic_fields|=2;break;case 107:classic_fields|=4;break;}
 }
 if(classic_fields!=15||!checked(classic_ctor,classic_size))return false;
 const auto render=read(address(ReadRender));
 const auto filter=find(address(Filter),end(Filter)-16,[&](auto pc){
  return read(pc)==0xf85f83a1&&read(pc+4)==0xf85f03a0&&
   (read(pc+8)&0xffe00fff)==0xb8000020&&read(pc+12)==0x385ff030&&read(pc+16)==0x385ff011;
 });
 if((render&0xffe00fff)!=0xb8400020||!checked(address(ReadRender),4)||!checked(filter,20))return false;
 next.render_field=off(render);next.filter_field=off(read(filter+8));
 next.create=address(Create);next.update=address(Update);
 const uint32_t update_end[]={0xaa1603e0,0xaa1d03ef,0xa8c179fd,0xd65f03c0};
 next.updated=home_launcher_sites::unique_window(elf,get(Update),update_end,compare);
 const auto updates=flow(Update),creates=flow(Create);
 if(updates.empty()||creates.empty()||updates.back().pc+4!=next.updated||
    read(updates.back().pc-8)!=0xf85e83a1||!checked(updates.back().pc-8,12))return false;
 int spills[4]{};
 for(auto pc=next.update;pc<next.update+48&&pc<next.updated;pc+=4){
  const auto ins=read(pc);
  if((ins&0xffe00fe0)!=0xf80003a0)continue;
  const auto reg=ins&31;if(!reg||reg>3||spills[reg]||!checked(pc,4))return false;
  spills[reg]=off(ins);
 }
 if(spills[1]!=-8||spills[2]!=-16||spills[3]!=-24)return false;
 next.widget_spill=spills[1];next.backdrop_context=spills[2];next.render_spill=spills[3];
 if(!checked(next.create,24)||!checked(next.update,24))return false;
 int image_filter=0,image_enabled=0;
 for(auto pc=address(Foreground);pc<end(Foreground);pc+=4){
  const auto ins=read(pc);
  if((ins&0xffe00fff)==0xb8400022)image_filter=image_filter||!checked(pc,4)?-1:off(ins);
  if((ins&0xffe00fff)==0xb8400023)image_enabled=image_enabled||!checked(pc,4)?-1:off(ins);
 }
 // Both launcher divider factories feed a single alpha argument to
 // Color.withValues, then use its result exclusively as the Divider color.
 // Reuse their own boxed zero for the alpha, keeping layout and actions native.
 const char* divider_names[]={"ShortcutMenuMirror._buildDivider","ShortcutMenuStackedWidget._buildDivider"};
 const char* theme_name="Theme.of";
 std::unordered_map<std::string,Definition> divider_defs;
 metadata.definitions({divider_names[0],divider_names[1]},divider_defs);
 std::vector<uintptr_t> divider_themes;
 metadata.visit_definitions([&](const char* name,Definition def){
  if(std::string_view(name)==theme_name&&def.kind==2&&divider_themes.size()<8)
   divider_themes.push_back(def.address);
 });
 if(!divider_themes.empty()&&divider_themes.size()<8)for(unsigned i=0;i<2;++i){
  const auto item=divider_defs.find(divider_names[i]);
  if(item==divider_defs.end())continue;
  const auto body=item->second;
  if(body.kind!=2||body.size<100||body.size>1024||!checked(body.address,body.size))continue;
  const auto finish=body.address+body.size;
  const auto rgba=find(body.address,finish,[&](auto pc){
   return home_dock_app::call_to(read(pc),pc,address(UiColor));
  });
  if(rgba<body.address+24||rgba+56>=finish||
     !find(body.address,rgba,[&](auto pc){
      for(const auto target:divider_themes)if(home_dock_app::call_to(read(pc),pc,target))return true;
      return false;
     }))continue;
  if((read(rgba-20)&0xffc003ffu)!=0x91400370||
     (read(rgba-16)&0xffc003ffu)!=0xf9400210||read(rgba-12)!=0xf90001f0||
     (read(rgba-8)&0xffc003ffu)!=0x91400364||
     (read(rgba-4)&0xffc003ffu)!=0xf9400084||
     (read(rgba+4)&0xffe00fff)!=0xf80003a0||
     (read(rgba+8)>>26)!=37||
     !tag(home_engine::destination(read(rgba+8),rgba+8))||
     read(rgba+12)!=0xaa0003e1)continue;
  const auto zero=find(rgba+16,std::min(rgba+56,finish-16),[&](auto pc){
   return (read(pc)&0xffc003ffu)==0xf9400360&&
    read(pc+4)==0xb8013020&&read(pc+8)==0xb8017020&&
    read(pc+12)==(read(rgba+4)^0x00400000u)&&read(pc+16)==0xb801b020;
  });
  if(zero&&checked(zero,20))next.dividers[i]={rgba-12,((read(zero)>>10)&4095u)*8};
 }
 const auto steady_panel=next;
 const bool transition=[&](){
 const auto ctor=creates.back().pc;
 if(read(ctor-4)!=0xf81f83a0||read(ctor-8)!=0xf85f03a5||read(ctor-12)!=0xf85f83a3||!checked(ctor-12,16))return false;
 next.create_args=ctor-4;next.enabled=address(Enabled);
 const auto enabled=next.enabled;const auto enabled_read=read(enabled+8);
 if(get(Enabled).size!=64||read(enabled)!=0xa9bf79fd||read(enabled+4)!=0xaa0f03fd||
    (enabled_read&0xffe00fff)!=0xb8400020||read(enabled+12)!=0x8b1c8000||read(enabled+16)!=0x6b02001f||
    read(enabled+20)!=0x540000a1||read(enabled+40)!=(0xb8000022|(enabled_read&0x001ff000))||!checked(enabled,64))return false;
 bool paint=false;
 for(const auto& item:defs[RenderPaint])paint|=home_dock_app::call_to(read(enabled+44),enabled+44,item.address);
 if(!paint)return false;
 const auto first=end(Radius),last=address(End);
 if(last<=first||last-first>=0x2000)return false;
 const auto expression=find(first,last-24,[&](auto pc){
  return (read(pc)&0xffe01fff)==0x1e601001&&read(pc+4)==0x1e610802&&
   (read(pc+8)&0xffe01fff)==0x1e601000&&read(pc+12)==0x1e602841;
 });
 if(!checked(expression,28)||(read(expression+16)&0xffe00fff)!=0xf84003a2||
    (read(expression+20)&0xffe00fff)!=0xfc0003a1||(read(expression+24)&0xffe00fff)!=0xb8400040)return false;
 next.context_spill=off(read(expression+16));next.context_state=off(read(expression+24));
 const unsigned regs[]={3,5,6,4,0,1,2,7};
 next.apply=find(expression,last-28,[&](auto pc){
  for(unsigned index=0;index<8;index++){
   const auto ins=read(pc+4*index);
   if((ins&0xffe00fe0)!=0xfc4003a0||(ins&31)!=regs[index])return false;
  }
  return true;
 });
 if(!checked(next.apply,32))return false;
 std::unordered_set<int> geometry;
 for(unsigned i=0;i<8;i++){next.geometry[i]=off(read(next.apply+i*4));geometry.insert(next.geometry[i]);}
 if(geometry.size()!=8||next.geometry[4]!=off(read(expression+20)))return false;
 const auto alpha=find(next.apply,last-4,[&](auto pc){
  return read(pc)==0xfc407000&&(read(pc+4)&0xffe00fff)==0xfc0003a0&&off(read(pc+4))==next.geometry[7];
 });
 next.capture=find(expression,next.apply,[&](auto pc){
  return (read(pc)&0xffe00fff)==0xf80003a0&&read(pc-4)==0xd63f03c0&&(read(pc+4)>>26)==0x25;
 });
 if(!alpha||!next.capture||!checked(alpha-4,12)||!checked(next.capture-4,12)||(read(alpha-4)&0xffe00fff)!=0xf84003a0||
    off(read(alpha-4))!=off(read(next.capture)))return false;
 next.alpha=alpha+4;next.begin=address(Start);
 if(!checked(next.begin,20)||read(next.begin)!=0xa9bf79fd||read(next.begin+4)!=0xaa0f03fd||
    (read(next.begin+8)&0xffc003ff)!=0xd10001ef||read(next.begin+12)!=0xaa0103e0||read(next.begin+16)!=0xf81f83a1)return false;
 const auto closing=find(first,expression,[&](auto pc){
  if((read(pc)&0xffe00fff)!=0xb8400001||read(pc+4)!=0x8b1c8021||(read(pc+8)&0xfff8001f)!=0x37200001)return false;
  const auto offset=(read(pc+8)>>5)&0x3fff;const auto dest=pc+8+(int(offset)-(offset&0x2000?0x4000:0))*4;
  return (read(dest)&0xffe00fff)==0xb8400001&&checked(dest,4);
 });
 if(!checked(closing,12))return false;
 next.closing_field=off(read(closing));
 if(image_filter<=0||image_enabled<=0)return false;
 const auto foreground=find(next.apply,next.alpha-16,[&](auto pc){
  return (read(pc)&0xffe00fff)==0xf84003a0&&(read(pc+4)&0xffe00fff)==0xf80003a1&&
   (read(pc+8)&0xffe00fff)==0xb8000020&&off(read(pc+8))==image_filter&&
   (read(pc+12)&0xffe00fff)==0xf84003a0&&(read(pc+16)&0xffe00fff)==0xb8000020&&off(read(pc+16))==image_enabled&&
   read(pc-4)==0xaa0003e1&&(read(pc-8)>>26)==0x25;
 });
 if(!foreground||!checked(foreground-8,28))return false;
 next.foreground_spill=off(read(foreground+12));
 if(next.foreground_spill>=0||geometry.count(next.foreground_spill)||!find(next.capture,next.apply,[&](auto pc){
  return (read(pc)&0xffe00fff)==0xf80003a4&&off(read(pc))==next.foreground_spill&&checked(pc,4);
 }))return false;

 return true;
 }();
 out=transition?next:steady_panel;
 out.opacity_force=[&](){
  const char* render_set="RenderOpacity.forceDistributeFromLayer=";
  const char* layer_set="OpacityLayer.forceDistributeFromLayer=";
  const char* update="Opacity.updateRenderObject";
  const char* create="Opacity.createRenderObject";
  const char* compose="RenderOpacity.updateCompositedLayer";
  const char* scene="OpacityLayer.addToScene";
  const char* push="_NativeSceneBuilder.pushOpacity";
  const char* ffi="_NativeSceneBuilder.__pushOpacity$Method$FfiNative";
  std::unordered_map<std::string,Definition> opacity;
  metadata.definitions({render_set,layer_set,update,create,compose,scene,push,ffi},opacity);
  if(opacity.size()!=8)return uintptr_t(0);
  for(const auto& item:opacity){
   const auto& def=item.second;
   if(def.kind!=2||def.size>16384||def.size%4||!elf.code(def.address,def.size))return uintptr_t(0);
  }
  const auto setter=[&](const char* name){
   const auto def=opacity.at(name);
   const auto load=find(def.address,def.address+def.size,[&](auto pc){return (read(pc)&0xffe00fff)==0xb8400020;});
   const auto store=find(def.address,def.address+def.size,[&](auto pc){return (read(pc)&0xffe00fff)==0xb8000022;});
   return load&&store&&off(read(load))==off(read(store))&&checked(def.address,def.size)?off(read(load)):0;
  };
  const auto edge=[&](const char* caller,const char* dest){
   const auto def=opacity.at(caller);uintptr_t pc=0;
   for(const auto& item:calls(def.address,def.size))if(item.target==opacity.at(dest).address){
    if(pc||!checked(item.pc,4))return uintptr_t(0);
    pc=item.pc;
   }
   return pc;
  };
  const int render_field=setter(render_set),layer_field=setter(layer_set);
  const auto update_site=edge(update,render_set),compose_site=edge(compose,layer_set);
  if(!render_field||!layer_field||!update_site||!compose_site||!checked(update_site-12,16)||
     !checked(compose_site-12,16)||(read(update_site-12)&0xffe00fff)!=0xb8400002||
     (read(compose_site-12)&0xffe00fff)!=0xb8400002||off(read(compose_site-12))!=render_field)return uintptr_t(0);
  const int widget_field=off(read(update_site-12));const auto creator=opacity.at(create);
  const auto create_site=find(creator.address,creator.address+creator.size,[&](auto pc){
   return (read(pc)&0xffe00fff)==0xb8400022&&off(read(pc))==widget_field;
  });
  const auto push_site=edge(scene,push);
  if(!checked(create_site,4)||!push_site||!edge(push,ffi))return uintptr_t(0);
  const auto flag=find(push_site-32,push_site,[&](auto pc){
   return (read(pc)&0xffe00fff)==0xb8400003&&off(read(pc))==layer_field;
  });
  const auto limit=find(opacity.at(scene).address,push_site,[&](auto pc){return (read(pc)&0xffc003ff)==0xf100009f&&(read(pc)>>10&4095)==255;});
  if(!checked(flag,4)||!checked(limit,4))return uintptr_t(0);
  // The menu's Opacity widget is initialized after the boxed alpha is read.
  // Validate its allocator, double field, and consecutive native bool stores.
  // The unrelated transition geometry can change without invalidating this route.
  const auto first=end(Radius),last=address(End);
  if(last<=first||last-first>=0x2000)return uintptr_t(0);
  const auto target=find(first+32,last-12,[&](auto pc){
   if((read(pc)&0xffe00fff)!=0xb8000001||off(read(pc))!=widget_field||
      read(pc-8)!=0x9100c2c1||(read(pc-4)&0xffe00fff)!=0xb8000001||
      off(read(pc-4))==widget_field||(read(pc-12)&0xffe00fff)!=0xfc000000||
      (read(pc-16)&0xffe00fff)!=0xf80003a0||(read(pc-20)&0xffe00fff)!=0xfc4003a0||
      (read(pc-24)>>26)!=0x25||!checked(pc-24,28))return false;
   const auto allocator=uintptr_t(home_engine::destination(read(pc-24),pc-24));
   return tag(allocator)&&checked(allocator,12);
  });
  return target;
 }();
 // The animated panel wraps its child in ImageFiltered, then puts that
 // exact widget under the verified Opacity allocation. Identify its bool
 // store from these two consumers, independently of the spring geometry.
 if(out.opacity_force&&image_filter>0&&image_enabled>0){
  const auto opacity=out.opacity_force;
  const auto child=read(opacity+8),reload=read(opacity+4);
  if((child&0xffe00fff)==0xb8000001&&(reload&0xffe00fff)==0xf84003a1&&checked(opacity+4,8)){
   const auto first=std::max(end(Radius),opacity-0x100);
   out.foreground_enabled_store=find(first+24,opacity-8,[&](auto pc){
    const auto save=read(pc-12);
    if((read(pc)&0xffe00fff)!=0xb8000020||off(read(pc))!=image_enabled||
       (read(pc-8)&0xffe00fff)!=0xb8000020||off(read(pc-8))!=image_filter||
       (read(pc-4)&0xffe00fff)!=0xf84003a0||(read(pc+4)&0xffe00fff)!=0xf84003a0||
       read(pc+8)!=((child&~31u)|0x20)||
       (save&0xffe00fff)!=0xf80003a1||off(save)!=off(reload)||
       (read(pc-16)&0xffe00fff)!=0xf84003a0||read(pc-20)!=0xaa0003e1||
       read(pc-24)>>26!=0x25||!checked(pc-24,36))return false;
    return tag(home_engine::destination(read(pc-24),pc-24))!=0;
   });
  }
 }
 return true;
}
}
