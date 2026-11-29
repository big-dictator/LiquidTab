from pathlib import Path
import lzma,struct,sys,json
from resolve_contract import Elf,unique,ContractError
ANCHORS=['RenderRepaintBoundary.toImageSync','RenderBox.size','RenderRepaintBoundary.toImage','_NativePicture.toImageSync','WidgetSnapshotManager.prepareSnapshot','OffsetLayer.toImage','_NativeScene.toImage']
def resolve(data,symbols=None):
 e=Elf(data)
 if symbols is None:symbols=Elf(lzma.decompress(e.section_bytes(e.sections['.gnu_debugdata']))).symbols()
 def method(n):return unique(symbols,n)[1:3]
 def w(a):return struct.unpack_from('<I',data,e.file_offset(a,4))[0]
 def call(n,target):
  a,z=method(n);t,_=method(target);hits=[pc for pc,v in e.calls(a,z)if v==t]
  if len(hits)!=1:raise ContractError('capture plan call ambiguous: '+n+' -> '+target)
  return hits[0]
 sync,sn=method(ANCHORS[0]);size,z=method(ANCHORS[1]);getter=call(ANCHORS[0],ANCHORS[1])
 if w(size+20)&0xffe00fff!=0xb8400001:raise ContractError('RenderBox size producer changed')
 field=w(size+20)>>12&511
 joins=[a for a in range(sync,getter,4)if w(a)==0xfc1e83a0 and w(a-4)==0x1e6e1000]
 if len(joins)!=1:raise ContractError('resolved pixel ratio consumer ambiguous')
 join=joins[0]
 if w(sync)!=0xa9bf79fd or w(sync+4)!=0xaa0f03fd or w(sync+12)!=0xaa0103e3 or w(join+4)!=0xb8433060:raise ContractError('capture receiver/stack ABI changed')
 async_start,an=method(ANCHORS[2]);async_get=call(ANCHORS[2],ANCHORS[1]);picture,pn=method(ANCHORS[3]);async_hits=[a for a in range(async_start,async_get,4)if w(a)==0xb8433060]
 if len(async_hits)!=1 or w(async_start+12)!=0xaa0103e3 or w(async_start+20)!=0xfc1e03a0 or w(picture)!=0xa9bf79fd or w(picture+4)!=0xaa0f03fd or w(picture+12)!=0xaa0103e0 or w(picture+28)!=0xf100005f or w(picture+36)!=0xf100007f:raise ContractError('async/picture capture ABI changed')
 manager_call=call(ANCHORS[4],ANCHORS[2]);layer,ln=method(ANCHORS[5]);scene,_=method(ANCHORS[6]);scene_calls=[a for a,t in e.calls(layer,ln)if t==scene]
 if len(scene_calls)!=2:raise ContractError('native async floor/ceil consumers ambiguous')
 if w(async_hits[0]-4)&0xffe003ff!=0xf80003a4:raise ContractError('native rounding flag spill changed')
 rounding_spill=((w(async_hits[0]-4)>>12&511)^256)-256
 layer_call=call(ANCHORS[2],ANCHORS[5])
 if w(layer_call-8)&0xffe003ff!=0xf84003a3 or ((w(layer_call-8)>>12&511)^256)-256!=rounding_spill:raise ContractError('native rounding flag consumer changed')
 conversions=[w(a)for a in range(layer,layer+ln,4)if w(a)&0xfffffc00 in (0x9e700000,0x9e680000)]
 if sum(v&0xfffffc00==0x9e700000 for v in conversions)!=2 or sum(v&0xfffffc00==0x9e680000 for v in conversions)!=2:raise ContractError('native two-axis floor/ceil rounding changed')
 checks=[]
 for a in [sync,sync+32,join-8,size+12,getter-4,async_start+12,async_hits[0]-4,picture,picture+24,manager_call-16,layer_call-12]+scene_calls:checks.append((a,data[e.file_offset(a,24):e.file_offset(a,24)+24].hex()))
 return dict(generic_join=join,async_join=async_hits[0],picture_join=picture+12,manager_return=manager_call+4,rounding_spill=rounding_spill,size_field=field,checks=checks)

def header(r):
 s='#pragma once\n#include <stdint.h>\n'
 for k,v in r.items():
  if isinstance(v,int):s+=f'static constexpr int kWidgetPlan_{k}={v};\n'
 s+='struct WidgetPlanCheck{uintptr_t pc;unsigned char bytes[24];};\nstatic constexpr WidgetPlanCheck kWidgetPlanChecks[]={\n'
 for a,h in r['checks']:s+='{'+str(a)+',{'+','.join(str(x)for x in bytes.fromhex(h))+'}},\n'
 return s+'};\n'
if __name__=='__main__':
 r=resolve(Path(sys.argv[1]).read_bytes());Path(sys.argv[2]).write_text(header(r));print(json.dumps(r,indent=2))

