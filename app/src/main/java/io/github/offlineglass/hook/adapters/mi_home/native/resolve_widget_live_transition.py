from pathlib import Path
import struct,lzma,sys,json
from resolve_contract import Elf,unique,ContractError
ANCHORS=['_MamlHeroSourceVisualTransitionState.build','MamlViewState.build','MamlHeroSourceVisualTransition.createState','_MamlHeroSourceVisualTransitionState.didUpdateWidget','Opacity.createRenderObject']
def resolve(data,symbols=None):
 e=Elf(data)
 if symbols is None:symbols=Elf(lzma.decompress(e.section_bytes(e.sections['.gnu_debugdata']))).symbols()
 def method(n):return unique(symbols,n)[1:3]
 def w(a):return struct.unpack_from('<I',data,e.file_offset(a,4))[0]
 p,n=method(ANCHORS[0]);end,_=method(ANCHORS[1]);checks={p}
 if not 0<end-p-n<4096 or w(p)!=0xa9bf79fd:raise ContractError('source transition closure bounds changed')
 q,m=method(ANCHORS[2]);alloc=[]
 for at,t in e.calls(q,m):
  a,b=w(t),w(t+4)
  if a&0xffe0001f==0xd2800002 and b&0xffe0001f==0xf2a00002:alloc.append((t,((((a>>5)&65535)|((b>>5&65535)<<16))>>12)&0xfffff))
 if len(alloc)!=1:raise ContractError('source transition state allocation ambiguous')
 state=alloc[0][1];checks.add(alloc[0][0]);q,m=method(ANCHORS[3]);types=[at for at in range(q,q+m-4,4)if w(at)&0xffe0001f==0xd2800011 and w(at+4)==0xeb11009f]
 if len(types)!=1:raise ContractError('source transition widget type ambiguous')
 widget=w(types[0])>>5&65535;checks.add(types[0])
 # Native source child flows through Opacity.child; the two alpha values are
 # computed from the original progress, then cached-snapshot overlay is stacked.
 sites=[at for at in range(p+n,end-48,4)if w(at)==0xfc1d83a1 and w(at+4)==0xfc1d03a0 and w(at+8)&0xffe00fff==0xb8400001 and w(at+12)==0x8b1c8021 and w(at+16)==0xf81f83a1 and w(at+32)==0xfc00f000 and w(at+52)==0xb800b001]
 if len(sites)!=1:raise ContractError('live source to opacity child flow ambiguous')
 site=sites[0];child=w(site+8)>>12&511;checks.update([site,site+20,site+48]);q,m=method(ANCHORS[4])
 if not any(w(at)==0xfc40f020 for at in range(q,q+m,4)):raise ContractError('native Opacity alpha consumer missing')
 checks.add(q)
 joins=[a for a in range(p+n,end-16,4) if w(a)==0xf81f03a3 and w(a+4)==0x6b16007f and w(a-4)==0x8b1c8063 and w(a-8)&0xffe00fff==0xb8400003 and w(a-28)==0xb840b040 and w(a-32)==0x8b1c8042]
 if len(joins)!=1:raise ContractError('source snapshot state/widget/consumer ambiguous')
 join=joins[0];snapshot=w(join-8)>>12&511;checks.update([join-32,join])
 return dict(build=p,snapshot_join=join,snapshot_field=snapshot,state_cid=state,widget_cid=widget,child_field=child,checks=[(at,data[e.file_offset(at,24):e.file_offset(at,24)+24].hex())for at in sorted(checks)])
def header(r):
 h='#pragma once\n#include <stdint.h>\n'
 for k,v in r.items():
  if isinstance(v,int):h+=f'static constexpr unsigned kWidgetLive_{k}={v};\n'
 h+='struct WidgetLiveCheck{uintptr_t pc;unsigned char bytes[24];};\nstatic constexpr WidgetLiveCheck kWidgetLiveChecks[]={\n'
 for p,b in r['checks']:h+='{'+str(p)+',{'+','.join(str(x)for x in bytes.fromhex(b))+'}},\n'
 return h+'};\n'
if __name__=='__main__':
 r=resolve(Path(sys.argv[1]).read_bytes());Path(sys.argv[2]).write_text(header(r));print(json.dumps(r,indent=2))
