#pragma once
// Primitive fingerprints registered only from a real menu Element ancestor.
// Coordinates are part of the signature: animation updates cannot reuse the
// final rectangle, nor authorize a fullscreen/other-widget Classic pass.
template<class H>static bool menu_animation_list(uintptr_t list,const H&h,MenuGraphSignature&s){
 if(list==h.nil)return menu_graph_push(s,0);
 unsigned cid=h.cid(list);if(cid!=90&&cid!=91&&cid!=92)return false;
 int length=read<int32_t>(list,11)>>1;if(length<0||length>32)return false;
 if(!menu_graph_push(s,length+1))return false;
 uintptr_t data=cid==92?h.ref(list,15):list;if(h.cid(data)!=90&&h.cid(data)!=91)return false;
 for(int i=0;i<length;i++){auto v=h.ref(data,15+4*i);int64_t value;
  // dart:core compressed Smi / boxed Mint: packed ARGB exceeds Smi range.
  if(!(v&1))value=int32_t(v)/2;else if(h.cid(v)==61)value=read<int64_t>(v,7);else return false;
  if(!menu_graph_push(s,uint64_t(value)))return false;
 }
 return true;
}
template<class H>static bool menu_animation_graph(uintptr_t f,const H&h,MenuGraphSignature&s){
 if(h.cid(f)!=kMenuClassicCid||!menu_graph_push(s,kMenuClassicCid))return false;
 for(unsigned off:{7u,15u,35u,43u,51u}){double v=read<double>(f,off);if(!__builtin_isfinite(v)||!menu_graph_push(s,read<uint64_t>(f,off)))return false;}
 if(!menu_graph_push(s,read<uint64_t>(f,27)))return false;
 if(!menu_animation_list(h.ref(f,59),h,s)||!menu_animation_list(h.ref(f,63),h,s))return false;
 auto rect=h.ref(f,107);if(rect==h.nil)return menu_graph_push(s,0);
 if(h.cid(rect)!=kMenuRectCid||!menu_graph_push(s,1))return false;
 for(unsigned off=7;off<=31;off+=8){double v=read<double>(rect,off);if(!__builtin_isfinite(v)||!menu_graph_push(s,read<uint64_t>(rect,off)))return false;}
 return true;
}
static MenuGraphSignature menu_animation_graphs[32];static unsigned menu_animation_scopes[32],menu_animation_count,menu_animation_next;
static bool menu_animation_owned(const MenuGraphSignature&s){for(unsigned i=0;i<menu_animation_count;i++)if(menu_graph_equal(s,menu_animation_graphs[i]))return menu_animation_scopes[i]==1;return false;}
template<class H>static void register_menu_animation(uintptr_t f,const H&h,bool owned=true){
 MenuGraphSignature s{};if(!menu_animation_graph(f,h,s))return;
 for(unsigned i=0;i<menu_animation_count;i++)if(menu_graph_equal(s,menu_animation_graphs[i])){menu_animation_scopes[i]|=owned?1:2;return;}
 unsigned slot=menu_animation_count<32?menu_animation_count++:menu_animation_next++%32;menu_animation_graphs[slot]=s;menu_animation_scopes[slot]=owned?1:2;
}
