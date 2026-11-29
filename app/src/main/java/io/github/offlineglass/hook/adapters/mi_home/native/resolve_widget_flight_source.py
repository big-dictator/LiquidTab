"""Resolve native LayerView live-body -> Hero proxy handoff without symbol maps."""
from pathlib import Path
import struct,lzma,sys,json
from resolve_contract import Elf,unique,ContractError
ANCHORS=['LayerViewState._buildLayerBody','MamlHeroRuntime.visualTransitionKind','MamlHeroRuntime.visualTransitionToken','MamlHeroSourceVisualTransition.createState','_MamlHeroSourceVisualTransitionState.didUpdateWidget','LayerView.createState','LayerViewState.didUpdateWidget','_isNeedVerticalClip','FolmeAnimationDriver.popOriginTargetRect']
def resolve(data,symbols=None):
 e=Elf(data)
 if symbols is None:symbols=Elf(lzma.decompress(e.section_bytes(e.sections['.gnu_debugdata']))).symbols()
 def method(n):return unique(symbols,n)[1:3]
 def w(p):return struct.unpack_from('<I',data,e.file_offset(p,4))[0]
 def cid(p):
  a,b=w(p),w(p+4)
  return ((((a>>5)&65535)|(((b>>5)&65535)<<16))>>12)&0xfffff if a&0xffe0001f==0xd2800002 and b&0xffe0001f==0xf2a00002 else None
 for name in ANCHORS:method(name)
 q,m=method('LayerView.createState');alloc=[t for a,t in e.calls(q,m)if cid(t)!=None]
 if len(alloc)!=1:raise ContractError('LayerView state allocation ambiguous')
 state=cid(alloc[0]);checks={alloc[0]}
 q,m=method('LayerViewState.didUpdateWidget');types=[a for a in range(q,q+m-4,4)if w(a)&0xffe0001f==0xd2800011 and w(a+4)==0xeb11009f]
 if len(types)!=1:raise ContractError('LayerView widget type ambiguous')
 widget=w(types[0])>>5&65535;checks.add(types[0])
 # The native body closure is proven by both transition consumers. It constructs
 # a source transition followed by a separate proxy sharing the exact same tag.
 kind,_=method(ANCHORS[1]);token,_=method(ANCHORS[2]);hits=[]
 text=e.sections['.text']
 for a,t in e.calls(text[3],text[5]):
  if t==kind and (a+16,token)in e.calls(a+4,24):hits.append(a)
 if len(hits)!=1:raise ContractError('source transition producer ambiguous')
 a=hits[0];child=a+104;proxy=a+256
 starts=[x for x in range(a-2048,a,4)if w(x)==0xa9bf79fd and w(x+4)==0xaa0f03fd]
 if not starts:raise ContractError('source builder prologue missing')
 start=starts[-1]
 flows=[x for x in range(start,a-20,4)if w(x)&0xffe00fff==0xb8400086 and w(x+4)==0x8b1c80c6 and w(x+8)&0xffe00fff==0xf80003a6 and w(x+12)&0xffe00fff==0xb84000c5 and w(x+16)==0x8b1c80a5]
 if len(flows)!=1:raise ContractError('source builder LayerView context changed')
 flow=flows[0];ctx_slot=w(flow+8)>>12&511
 if ctx_slot&256:ctx_slot-=512
 state_field=w(flow+12)>>12&511;checks.add(flow)
 if w(child)&0xffe00fff!=0xb8000022 or w(child-4)&0xffe00fff!=0xf84003a2:raise ContractError('source live child producer changed')
 if w(proxy)!=0x91409b61 or w(proxy-4)!=0xb800b040 or w(proxy-16)!=0xaa0003e2:raise ContractError('source proxy join changed')
 list_stores=[x for x in range(child,proxy-12,4)if w(x)&0xffe00fff==0xf80003a1 and w(x+4)==0xb800f020 and w(x+8)==0xd2800040 and w(x+12)==0xb800b020]
 if len(list_stores)!=1:raise ContractError('live source list root ambiguous')
 list_store=list_stores[0];checks.add(list_store)
 source_slot=(w(list_store)>>12)&511
 if source_slot&256:source_slot-=512
 # Actual child and proxy share this native stack slot; native wrapper/list code
 # subsequently performs the GC-aware stores, rather than module heap mutation.
 if w(proxy+4)&0xffc003ff!=0xf9400021 or w(proxy+16)!=0xf85d83a2 or w(proxy+20)!=0xf85e83a3 or w(proxy+28)>>26!=0b100101:raise ContractError('proxy to layout child consumer changed')
 q,m=method(ANCHORS[7]);end,_=method(ANCHORS[8]);start=q+m
 empties=[a for a in range(start,end-12,4)if w(a)&0xffc003ff==0xf9400360 and w(a+4)==0xaa1d03ef and w(a+8)==0xa8c179fd and w(a+12)==0xd65f03c0]
 if len(empties)!=1:raise ContractError('native empty flight child ambiguous')
 empty=empties[0];pool=(w(empty)>>10&4095)*8;checks.update([a,child-28,child,proxy-28,proxy+20,empty])
 # Typed state -> element is the same verified Flutter State relation used by
 # material ownership. Closure ctx in fp[-16] carries this LayerView state at15.
 q,m=method(ANCHORS[0]);checks.add(q)
 return dict(state_cid=state,widget_cid=widget,source_child_join=child,proxy_join=proxy+20,source_slot=source_slot,context_slot=ctx_slot,state_field=state_field,proxy_cid=cid(e.calls(proxy-20,4)[0][1]),empty_pool=pool,checks=[(x,data[e.file_offset(x,24):e.file_offset(x,24)+24].hex())for x in sorted(checks)])
def header(r):
 h='#pragma once\n#include <stdint.h>\n'
 for k,v in r.items():
  if isinstance(v,int):h+=f'static constexpr int kWidgetFlight_{k}={v};\n'
 h+='struct WidgetFlightCheck{uintptr_t pc;unsigned char bytes[24];};\nstatic constexpr WidgetFlightCheck kWidgetFlightChecks[]={\n'
 for a,b in r['checks']:h+='{'+str(a)+',{'+','.join(str(x)for x in bytes.fromhex(b))+'}},\n'
 return h+'};\n'
if __name__=='__main__':
 r=resolve(Path(sys.argv[1]).read_bytes());Path(sys.argv[2]).write_text(header(r));Path(sys.argv[2]).with_suffix('.inc').write_text(''.join(f'.equ kWidgetFlight_{k}, {r[k]}\n' for k in ['source_slot','context_slot']));print(json.dumps(r,indent=2))
