"""Locate MAML flight image and its original animated shuttle from semantic calls."""
from pathlib import Path
import struct,lzma,sys,json
from resolve_contract import Elf,unique,ContractError
ANCHORS=['buildMamlHero','captureMamlHeroSourceSync','MamlHeroRuntime.getUsableSnapshotBytes','_MamlSnapshotImage.build','_MamlHeroSourceVisualTransitionState.build']
def resolve(data,symbols=None):
 e=Elf(data)
 if symbols is None:symbols=Elf(lzma.decompress(e.section_bytes(e.sections['.gnu_debugdata']))).symbols()
 def method(n):return unique(symbols,n)[1:3]
 def w(p):return struct.unpack_from('<I',data,e.file_offset(p,4))[0]
 capture,_=method(ANCHORS[1]);getbytes,_=method(ANCHORS[2]);text=e.sections['.text'];hits=[]
 for at,t in e.calls(text[3],text[5]):
  if t==capture and any(dst==getbytes for pc,dst in e.calls(at+4,128)):hits.append(at)
 if len(hits)!=1:raise ContractError('MAML shuttle capture/bytes producer ambiguous')
 at=hits[0];starts=[p for p in range(at-2048,at,4)if w(p)==0xa9bf79fd and w(p+4)==0xaa0f03fd]
 if not starts:raise ContractError('shuttle context prologue missing')
 start=starts[-1];exits=[p for p in range(at,at+1024,4)if w(p)==0xd65f03c0 and w(p-4)==0xa8c179fd]
 if not exits:raise ContractError('shuttle factory exit missing')
 end=exits[0]+4;calls=e.calls(start,end-start);last=calls[-1][0] # AnimatedBuilder allocator, before epilogue
 # Function -> AllocateClosure -> AnimatedBuilder(listenable,builder).
 allocs=[p for p,t in calls if p<last and w(p+4)==0xf81f03a0 and w(p+8)>>26==0b100101]
 if len(allocs)!=1:raise ContractError('shuttle animated builder closure ambiguous')
 pc=allocs[0];a,b=w(pc-8),w(pc-4)
 if a&0xffc003ff!=0x91400361 or b&0xffc003ff!=0xf9400021:raise ContractError('shuttle function pool changed')
 pool=((a>>10)&4095)*4096+((b>>10)&4095)*8
 # Snapshot image and bytes must be stored in the same newly allocated Context.
 bc=[a for a,d in calls if d==getbytes]
 if len(bc)!=1:raise ContractError('shuttle bytes producer ambiguous')
 bc=bc[0]
 if w(bc+4)!=0xf85f03a3:raise ContractError('shuttle capture context reload changed')
 stores=[]
 for store in range(bc+8,bc+20,4):
  if w(store)&0xffe00fff!=0xb8000060:continue
  if [w(store+i) for i in (4,8,12,16)]!=[0x385ff070,0x385ff011,0x8a500a30,0xea5c821f]:continue
  if w(store+20)!=0x54000040 or w(store+24)>>26!=0b100101 or w(store+28)!=0xaa0303e2:continue
  stores.append(store)
 if len(stores)!=1:raise ContractError('shuttle capture join changed')
 bytes_store=stores[0];join=bytes_store+28
 image_store=at+8
 if w(at+4)!=0xf85f03a3 or w(image_store)&0xffe00fff!=0xb8000060:raise ContractError('shuttle image producer changed')
 image=w(image_store)>>12&511;bytes_field=w(bytes_store)>>12&511
 root,rn=method(ANCHORS[0]);rootcalls=e.calls(root,rn)
 # Its final AllocateClosure is the flightShuttleBuilder stored in Hero's field.
 roots=[a for a,d in rootcalls if d==e.calls(pc,4)[0][1] and w(a+4)==0xaa0003e1 and w(a+12)==0xb8017001]
 if len(roots)!=1:raise ContractError('semantic Hero shuttle ownership changed')
 ra=roots[0];u,v=w(ra-8),w(ra-4)
 if u&0xffc003ff!=0x91400361 or v&0xffc003ff!=0xf9400021:raise ContractError('Hero shuttle Function pool changed')
 factory_pool=((u>>10)&4095)*4096+((v>>10)&4095)*8
 snapshot,n=method(ANCHORS[3]);source,sn=method(ANCHORS[4]);checks={start,at,pc-8,snapshot,join,bc,ra-8}
 return dict(capture_join=join,image_field=image,bytes_field=bytes_field,factory_pool=factory_pool,factory=start,builder_pool=pool,snapshot_build=snapshot,snapshot_size=n,source_build=source,checks=[(p,data[e.file_offset(p,24):e.file_offset(p,24)+24].hex())for p in sorted(checks)])
def header(r):
 h='#pragma once\n#include <stdint.h>\n'
 for k,v in r.items():
  if isinstance(v,int):h+=f'static constexpr unsigned kWidgetShuttle_{k}={v};\n'
 h+='struct WidgetShuttleCheck{uintptr_t pc;unsigned char bytes[24];};\nstatic constexpr WidgetShuttleCheck kWidgetShuttleChecks[]={\n'
 for a,b in r['checks']:h+='{'+str(a)+',{'+','.join(str(x)for x in bytes.fromhex(b))+'}},\n'
 return h+'};\n'
if __name__=='__main__':
 r=resolve(Path(sys.argv[1]).read_bytes());Path(sys.argv[2]).write_text(header(r));print(json.dumps(r,indent=2))
