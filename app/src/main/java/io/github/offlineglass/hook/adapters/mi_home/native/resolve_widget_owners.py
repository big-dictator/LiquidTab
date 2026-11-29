"""Bind glass-owning desktop widget families by their real native producers."""
from pathlib import Path
import lzma,struct,sys,json
from resolve_contract import Elf,unique,ContractError
ANCHORS=['ScrollAwareMamlWidget.createState','_ScrollAwareMamlWidgetState.didUpdateWidget','WidgetMiuiBuilder.build','WidgetGadgetBuilder.build','WidgetStackedBuilder.build','WidgetStackedBuilder._getContainerKey','WidgetSnapshotManager.buildWidgetForThumbnail']
def resolve(data,symbols=None):
 e=Elf(data)
 if symbols is None:symbols=Elf(lzma.decompress(e.section_bytes(e.sections['.gnu_debugdata']))).symbols()
 def method(n):return unique(symbols,n)[1:3]
 def w(a):return struct.unpack_from('<I',data,e.file_offset(a,4))[0]
 def tag(p):
  a,b,c=w(p),w(p+4),w(p+8)
  return ((((a>>5)&65535)|(((b>>5)&65535)<<16))>>12)&0xfffff if a&0xffe0001f==0xd2800002 and b&0xffe0001f==0xf2a00002 and c>>26==5 else None
 checks=set();p,n=method(ANCHORS[0]);a=[t for at,t in e.calls(p,n)if tag(t)is not None]
 if len(a)!=1:raise ContractError('MAML state allocator ambiguous')
 state=tag(a[0]);checks.add(a[0]);p,n=method(ANCHORS[1]);a=[at for at in range(p,p+n-4,4)if w(at)&0xffe0001f==0xd2800011 and w(at+4)==0xeb11009f]
 if len(a)!=1:raise ContractError('MAML typed owner ambiguous')
 widget=w(a[0])>>5&65535;checks.add(a[0]);containers=[];snapshot,_=method(ANCHORS[-1])
 for name in ['WidgetMiuiBuilder.build','WidgetGadgetBuilder.build']:
  p,n=method(name);candidates=[]
  for at,t in e.calls(p,n):
   cid=tag(t)
   if cid is None or w(at+4)!=0xaa0003e1:continue
   following=e.calls(at+4,min(0x100,p+n-at-4))
   if not following or not any(dst==snapshot for a,dst in following):continue
   ctor=following[0][1]
   # Constructor receives the allocated owner in x1, moves it into x5,
   # then stores its model at the same super-container field consumed by build.
   if not any(w(a)==0xaa0103e5 for a in range(ctor,ctor+48,4)):continue
   stores=[a for a in range(ctor,ctor+0x240,4)if w(a)==0xb800b0a0]
   if len(stores)!=1:continue
   candidates.append((cid,t,stores[0],at+4))
  if not candidates or len(set(x[0]for x in candidates))!=1:raise ContractError(name+' container ownership ambiguous')
  containers.append(candidates[0][0]);checks.update(y for x in candidates for y in x[1:])
 p,n=method('WidgetStackedBuilder.build');key,_=method('WidgetStackedBuilder._getContainerKey');sites=[a for a,t in e.calls(p,n)if t==key]
 if len(sites)!=1:raise ContractError('stack key ownership ambiguous')
 alloc=[(a,t)for a,t in e.calls(sites[0]+4,p+n-sites[0]-4)if tag(t)is not None]
 if len(alloc)!=1:raise ContractError('stack widget allocation ambiguous')
 containers.append(tag(alloc[0][1]));checks.update([sites[0],alloc[0][1]])
 return dict(maml_state=state,maml_widget=widget,containers=containers,checks=[(a,data[e.file_offset(a,24):e.file_offset(a,24)+24].hex())for a in sorted(checks)])
def header(r):
 h='#pragma once\n#include <stdint.h>\n'
 for k in ['maml_state','maml_widget']:h+=f'static constexpr unsigned kWidgetOwner_{k}={r[k]};\n'
 h+='static constexpr unsigned kWidgetOwnerContainers[]={'+','.join(map(str,r['containers']))+'};\nstruct WidgetOwnerCheck{uintptr_t pc;unsigned char bytes[24];};\nstatic constexpr WidgetOwnerCheck kWidgetOwnerChecks[]={\n'
 for a,b in r['checks']:h+='{'+str(a)+',{'+','.join(str(v)for v in bytes.fromhex(b))+'}},\n'
 return h+'};\n'
if __name__=='__main__':
 r=resolve(Path(sys.argv[1]).read_bytes());Path(sys.argv[2]).write_text(header(r));print(json.dumps(r,indent=2))
