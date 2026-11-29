#pragma once
// Values only: no managed addresses or cached object hash fields survive GC.
struct MenuGraphSignature {uint64_t words[192];unsigned count;};
struct MenuGraphStats {uint64_t registered,ready,matched,rejected,unsupported;unsigned last_cid,last_matrix_cid,last_reason;};
static MenuGraphStats menu_graph_stats;
static bool menu_graph_equal(const MenuGraphSignature&a,const MenuGraphSignature&b){return a.count==b.count&&__builtin_memcmp(a.words,b.words,a.count*8)==0;}
static bool menu_graph_push(MenuGraphSignature&s,uint64_t w){if(s.count==192)return false;s.words[s.count++]=w;return true;}
template<class H>static bool menu_graph_number(uintptr_t v,const H&h,uint64_t&bits){double d=0;if(!(v&1))d=double(int32_t(v)/2);else if(h.cid(v)==62){bits=read<uint64_t>(v,7);return true;}else return false;__builtin_memcpy(&bits,&d,8);return true;}
template<class H>static bool menu_graph_build(uintptr_t f,const H&h,MenuGraphSignature&s,unsigned depth=0){
 if(depth>6)return false;unsigned cid=h.cid(f);if(!menu_graph_push(s,cid))return false;
 if(cid==kComposeDartCid)return menu_graph_build(h.ref(f,7),h,s,depth+1)&&menu_graph_build(h.ref(f,11),h,s,depth+1);
 if(cid==kMenuGaussianCid){for(unsigned off:kMenuGaussianDoubles){if(!off)break;if(!menu_graph_push(s,read<uint64_t>(f,off)))return false;}return true;}
 if(cid!=kMenuColorCid){menu_graph_stats.last_cid=cid;menu_graph_stats.last_reason=1;return false;}
 // Match values used by ColorFilter equality/native mode and matrix consumers.
 uint64_t kind=read<uint64_t>(f,19);if(!menu_graph_push(s,kind))return false;
 if(kind==1){auto color=h.ref(f,7),mode=h.ref(f,11);menu_graph_stats.last_cid=h.cid(color);
  if(h.cid(color)!=kMenuUiColorCid||!h.object(mode)){menu_graph_stats.last_reason=2;return false;}
  auto space=h.ref(color,39);if(!h.object(space)){menu_graph_stats.last_reason=6;return false;}
  auto mi=read<uint64_t>(mode,7);auto name=h.ref(space,15);if(!h.object(name)){menu_graph_stats.last_reason=7;return false;}
  int length=read<int32_t>(name,7)>>1;if(length<1||length>64){menu_graph_stats.last_reason=7;return false;}
  if(!menu_graph_push(s,length))return false;for(int i=0;i<length;i++)if(!menu_graph_push(s,read<unsigned char>(name,15+i)))return false;
  for(unsigned off=7;off<=31;off+=8)if(!menu_graph_push(s,read<uint64_t>(color,off)))return false;
  return menu_graph_push(s,mi);
 }
 if(kind==3||kind==4)return true;
 if(kind!=2||h.ref(f,7)!=h.nil||h.ref(f,11)!=h.nil){menu_graph_stats.last_reason=2;return false;}
 auto list=h.ref(f,15);unsigned lc=h.cid(list);menu_graph_stats.last_matrix_cid=lc;
 if(lc!=90&&lc!=91&&lc!=92){menu_graph_stats.last_reason=3;return false;}
 int length=read<int32_t>(list,11)>>1;if(length!=20){menu_graph_stats.last_reason=4;return false;}
 auto data=lc==92?h.ref(list,15):list;if(h.cid(data)!=90&&h.cid(data)!=91)return false;
 for(unsigned i=0;i<20;i++){uint64_t bits;if(!menu_graph_number(h.ref(data,15+4*i),h,bits)){menu_graph_stats.last_reason=5;return false;}if(!menu_graph_push(s,bits))return false;}
 return true;
}
static MenuGraphSignature menu_graphs[32];static unsigned menu_graph_scopes[32],menu_graph_count,menu_graph_next;
static bool menu_graph_owned(const MenuGraphSignature&s){for(unsigned i=0;i<menu_graph_count;i++)if(menu_graph_equal(s,menu_graphs[i]))return menu_graph_scopes[i]==1;return false;}
template<class H>static void register_menu_graph(uintptr_t f,const H&h,bool owned=true){MenuGraphSignature s{};if(!menu_graph_build(f,h,s)){++menu_graph_stats.unsupported;return;}for(unsigned i=0;i<menu_graph_count;i++)if(menu_graph_equal(s,menu_graphs[i])){menu_graph_scopes[i]|=owned?1:2;return;}unsigned slot=menu_graph_count<32?menu_graph_count++:menu_graph_next++%32;menu_graphs[slot]=s;menu_graph_scopes[slot]=owned?1:2;++menu_graph_stats.registered;}
