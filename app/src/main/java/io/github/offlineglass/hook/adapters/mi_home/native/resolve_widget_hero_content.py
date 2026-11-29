"""Bind MAML Hero content without removing Hero or changing its motion."""
from pathlib import Path
import struct,lzma,sys,json
from resolve_contract import Elf,unique,ContractError
from resolve_widget_flight_source import resolve as source_resolve
ANCHORS=['MamlHeroSourceProxy.build','_PositionedSnapshot.build','MamlHeroTag.hashCode','MamlHeroTag.==','_MamlHeroSourceVisualTransitionState.dispose','buildMamlHero']
def resolve(data,symbols=None):
 e=Elf(data)
 if symbols is None:symbols=Elf(lzma.decompress(e.section_bytes(e.sections['.gnu_debugdata']))).symbols()
 src=source_resolve(data,symbols)
 def method(n):return unique(symbols,n)[1:3]
 def w(a):return struct.unpack_from('<I',data,e.file_offset(a,4))[0]
 def cid(a):
  x,y=w(a),w(a+4)
  return ((((x>>5)&65535)|(((y>>5)&65535)<<16))>>12)&0xfffff if x&0xffe0001f==0xd2800002 and y&0xffe0001f==0xf2a00002 else None
 p,n=method(ANCHORS[0]);end,_=method(ANCHORS[1]);checks={p};calls=e.calls(p,n)
 # Native this is captured at Context[15], and only this.tag[11] is consumed.
 if w(p+12)!=0xf81f83a1 or w(p+32)&0xffe00fff!=0xf80003a1 or w(p+36)&0xffe00fff!=0xb8000020 or w(p+40)&0xffe00fff!=0xb8400002 or w(p+44)!=0x8b1c8042:raise ContractError('proxy captured tag ABI changed')
 child=[a for a in range(p,p+n,4)if w(a)&0xffe00fff==0xb8000001 and w(a-8)&0xffc003ff==0x91400361 and w(a-4)&0xffc003ff==0xf9400021 and w(a+4)>>26==0b100101]
 if len(child)!=1:raise ContractError('Hero live child consumer ambiguous')
 child=child[0];child_field=w(child)>>12&511;context_slot=w(p+32)>>12&511
 if context_slot&256:context_slot-=512
 context_widget_field=w(p+36)>>12&511;proxy_tag_field=w(p+40)>>12&511
 hero_alloc=[(a,t)for a,t in calls if cid(t)!=None and w(a+4)==0xaa0003e3 and w(a+16)==0xb800b060]
 if len(hero_alloc)!=1:raise ContractError('proxy Hero allocation ambiguous')
 hero=cid(hero_alloc[0][1]);checks.add(hero_alloc[0][1]);checks.add(p+24)
 if w(child-8)&0xffc003ff!=0x91400361 or w(child-4)&0xffc003ff!=0xf9400021:raise ContractError('native Hero empty child pool changed')
 empty_pool=((w(child-8)>>10)&4095)*4096+((w(child-4)>>10)&4095)*8
 # Closure for the native placeholder must keep its original empty child; putting
 # live content here as well would duplicate the source while the overlay flies.
 if end-(p+n)!=76:raise ContractError('native placeholder closure bounds changed')
 closure=p+n
 seq=[0xb8417001,0x8b1c8021,0xb840f020,0x8b1c8000,0xb840b001,0x8b1c8021]
 if [w(closure+16+4*i)for i in range(6)]!=seq:raise ContractError('placeholder only-tag consumer changed')
 placeholder=closure+60
 if w(placeholder)!=0xb800f001 or w(placeholder-4)!=0xf9400fa1:raise ContractError('placeholder child store changed')
 q,m=method(ANCHORS[2]);loads=[a for a in range(q,q+m,4)if w(a)&0xffe00fff in [0xf8400002,0xf8400003]]
 if len(loads)!=2:raise ContractError('Hero tag primitive identity changed')
 fields=[w(a)>>12&511 for a in loads];q,m=method(ANCHORS[3]);types=[a for a in range(q,q+m,4)if w(a)&0xffc003ff==0xf100007f]
 if len(types)!=1:raise ContractError('Hero tag equality type ambiguous')
 tagcid=w(types[0])>>10&4095
 if not all(any(w(a)>>12&511==f and w(a)&0xffe00fff in [0xf8400023,0xf8400044,0xf8400041]for a in range(q,q+m,4))for f in fields):raise ContractError('tag hash/equality identity mismatch')
 # Use the x1 receiver barrier attached to the native Hero field store.
 root,root_size=method(ANCHORS[5])
 barriers=[]
 for at,dst in e.calls(root,root_size):
  if at<root+24 or w(at-24)&0xffe00fff!=0xb8000020:continue
  if [w(at-i) for i in (20,16,12,8,4)]!=[0x385ff030,0x385ff011,0x8a500a30,0xea5c821f,0x54000040]:continue
  if [w(dst+i) for i in (0,4,8)]!=[0xf81f8dfe,0xf81f8de1,0xaa0103e1]:continue
  if w(dst+12)&0xffc003ff==0xf940035e and w(dst+16)==0xd63f03c0:barriers.append((at,dst))
 if len(barriers)!=1:raise ContractError('native Hero field write barrier missing/ambiguous')
 barrier_call,barrier=barriers[0];barrier_slot=(w(barrier+12)>>10&4095)*8
 dispose,dn=method(ANCHORS[4])
 if w(dispose)!=0xa9bf79fd:raise ContractError('source disposal ABI changed')
 checks.update([child,child-32,closure,placeholder,types[0],loads[0],barrier_call-24,barrier,dispose])
 return dict(source_dispose=dispose,barrier_slot=barrier_slot,proxy_build=p,hero_child_join=child,placeholder_child_join=placeholder,hero_cid=hero,hero_child_field=child_field,hero_tag_field=(w(hero_alloc[0][0]+16)>>12&511),source_tag_field=(w(src['source_child_join']-32)>>12&511),proxy_tag_field=proxy_tag_field,context_slot=context_slot,context_widget_field=context_widget_field,closure_context_field=(w(closure+16)>>12&511),native_empty_pool=empty_pool,tag_cid=tagcid,tag_first=fields[0],tag_second=fields[1],checks=[(a,data[e.file_offset(a,24):e.file_offset(a,24)+24].hex())for a in sorted(checks)])
def header(r):
 h='#pragma once\n#include <stdint.h>\n'
 for k,v in r.items():
  if isinstance(v,int):h+=f'static constexpr int kWidgetHero_{k}={v};\n'
 h+='struct WidgetHeroCheck{uintptr_t pc;unsigned char bytes[24];};\nstatic constexpr WidgetHeroCheck kWidgetHeroChecks[]={\n'
 for a,b in r['checks']:h+='{'+str(a)+',{'+','.join(str(x)for x in bytes.fromhex(b))+'}},\n'
 return h+'};\n'
if __name__=='__main__':
 r=resolve(Path(sys.argv[1]).read_bytes());Path(sys.argv[2]).write_text(header(r));Path(sys.argv[2]).with_suffix('.inc').write_text(''.join(f'.equ kWidgetHero_{k}, {r[k]}\n' for k in ['context_slot','hero_child_field','barrier_slot']));print(json.dumps(r,indent=2))
