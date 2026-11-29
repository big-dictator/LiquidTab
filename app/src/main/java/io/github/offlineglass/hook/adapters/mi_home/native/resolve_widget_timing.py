"""Scalar-only MAML handoff contracts. Never replace Hero/content/animation."""
from pathlib import Path
import struct,lzma,sys,json
from resolve_contract import Elf,unique,ContractError
from resolve_widget_shuttle import resolve as shuttle_resolve,ANCHORS as SHUTTLE
from resolve_widget_live_transition import resolve as source_resolve,ANCHORS as SOURCE
ANCHORS=list(dict.fromkeys(SHUTTLE+SOURCE+['AppIconLaunchWrapper.mapAlpha','MamlHeroTag.hashCode','MamlHeroTag.==','MamlHeroRuntime.visualTransitionKind','MamlHeroRuntime.visualTransitionToken']))

def resolve(data,symbols=None):
 e=Elf(data)
 if symbols is None:symbols=Elf(lzma.decompress(e.section_bytes(e.sections['.gnu_debugdata']))).symbols()
 def method(n):return unique(symbols,n)[1:3]
 def w(a):return struct.unpack_from('<I',data,e.file_offset(a,4))[0]
 def field(a,mask):
  if w(a)&0xffe00fff!=mask:raise ContractError('widget timing field producer changed')
  return w(a)>>12&511
 shuttle=shuttle_resolve(data,symbols);source=source_resolve(data,symbols)
 alpha,_=method('AppIconLaunchWrapper.mapAlpha');factory=shuttle['factory'];checks={}
 def check(a,n=24):checks[a]=data[e.file_offset(a,n):e.file_offset(a,n)+n].hex()
 hits=[a for a,t in e.calls(factory,0x8000)if t==alpha and w(a-4)==0x9100c2c1 and w(a+4)==0xf85d83a0 and w(a+8)==0xb8013016]
 if len(hits)!=1:raise ContractError('MAML alpha caller/inner Context ambiguous')
 join=hits[0]+4
 # Native outer Context and pop/push enum are consumed immediately after alpha.
 if w(join+12)!=0xf85f83a1 or w(join+20)!=0x8b1c8042 or w(join+24)!=0xf8407043 or w(join+28)!=0xf100007f:raise ContractError('MAML direction consumer changed')
 direction=field(join+16,0xb8400022)
 scales=[a for a in range(join-1024,join,4)if w(a)&0xffe00fff==0xb8000024 and w(a-4)==0xfc007082 and w(a-8)==0xf81ff086]
 if len(scales)!=1:raise ContractError('MAML current width / source width scale producer ambiguous')
 scale_field=field(scales[0],0xb8000024)
 if w(factory+16)!=0xb8417001 or w(factory+48)!=0xb800b020:raise ContractError('MAML factory parent capture changed')
 root,_=method('buildMamlHero')
 tagstores=[a for a in range(root,root+180,4)if w(a)&0xffe00fff==0xb8000060 and w(a-4)==0xf81c83a2 and w(a-8)==0xf85d03a3]
 if len(tagstores)!=1:raise ContractError('MAML Hero native tag capture ambiguous')
 tag_field=field(tagstores[0],0xb8000060)
 # Source opacity consumer and native tag reference. This is the actual source
 # visual widget, not a similarly shaped Hero proxy.
 source_join=next(a for a,h in source['checks']if bytes.fromhex(h)[:4]==struct.pack('<I',0xfc1d83a1))
 if w(source_join-144)!=0xf81e83a0:raise ContractError('source current widget spill changed')
 kind,_=method('MamlHeroRuntime.visualTransitionKind');token,_=method('MamlHeroRuntime.visualTransitionToken')
 constructors=[a for a,t in e.calls(source['build']-0x8000,0x8000)if t==kind and (a+16,token)in e.calls(a+4,20)]
 if len(constructors)!=1:raise ContractError('source native tag/kind/token constructor ambiguous')
 c=constructors[0]
 if w(c-8)!=0xf85f83a2 or w(c+8)!=0xf85f83a2 or w(c+68)!=0xf85f83a0 or w(c+88)!=0xf8013022:raise ContractError('source tag/token ownership changed')
 target=e.calls(c+60,4)
 if len(target)!=1:raise ContractError('source widget allocator missing')
 a,b=w(target[0][1]),w(target[0][1]+4)
 if a&0xffe0001f!=0xd2800002 or b&0xffe0001f!=0xf2a00002 or ((((a>>5)&65535)|(((b>>5)&65535)<<16))>>12)&0xfffff!=source['widget_cid']:raise ContractError('source widget constructor/type mismatch')
 source_tag=field(c+72,0xb8000020);source_kind=field(c+80,0xb8000022);source_token=field(c+88,0xf8000022);source_show=field(c+96,0xb8000022)
 if source_show!=field(source_join-68,0xb8400001) or field(c+112,0xb8000022)!=source['snapshot_field']:raise ContractError('source producer/opacity consumer disagree')
 q,m=method('MamlHeroTag.hashCode');loads=[a for a in range(q,q+m,4)if w(a)&0xffe00fff in (0xf8400002,0xf8400003)]
 if len(loads)!=2:raise ContractError('tag hash primitive identity ambiguous')
 fields=[w(a)>>12&511 for a in loads];eq,en=method('MamlHeroTag.==')
 types=[a for a in range(eq,eq+en,4)if w(a)&0xffc003ff==0xf100007f]
 if len(types)!=1:raise ContractError('tag equality type ambiguous')
 tag_cid=w(types[0])>>10&4095
 if not all(any(w(a)>>12&511==f and w(a)&0xffe00fff in (0xf8400023,0xf8400044,0xf8400041)for a in range(eq,eq+en,4))for f in fields):raise ContractError('tag equality/hash disagreement')
 for a,h in shuttle['checks']+source['checks']:checks[a]=h
 for a in [hits[0]-8,join,join+16,scales[0]-16,factory+16,root+128,tagstores[0]-8,loads[0],types[0],c-8,c+60,c+84,c+108,target[0][1]]:check(a)
 return dict(alpha_join=join,source_join=source_join,source_cid=source['widget_cid'],inner_scale_field=scale_field,direction_field=direction,parent_field=field(factory+48,0xb8000020),flight_tag_field=tag_field,image_field=shuttle['image_field'],tag_cid=tag_cid,tag_first=fields[0],tag_second=fields[1],source_tag_field=source_tag,source_kind_field=source_kind,source_token_field=source_token,source_show_field=source_show,source_image_field=source['snapshot_field'],checks=sorted(checks.items()))

def header(r):
 h='#pragma once\n#include <stdint.h>\n'
 for k,v in r.items():
  if isinstance(v,int):h+=f'static constexpr unsigned kWidgetTiming_{k}={v};\n'
 h+='struct WidgetTimingCheck{uintptr_t pc;unsigned char bytes[24];};\nstatic constexpr WidgetTimingCheck kWidgetTimingChecks[]={\n'
 for a,b in r['checks']:h+='{'+str(a)+',{'+','.join(str(x)for x in bytes.fromhex(b))+'}},\n'
 return h+'};\n'
if __name__=='__main__':
 r=resolve(Path(sys.argv[1]).read_bytes());Path(sys.argv[2]).write_text(header(r));print(json.dumps({k:v for k,v in r.items()if k!='checks'},indent=2))
