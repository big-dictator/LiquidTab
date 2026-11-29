"""Verify the engine's stack geometry ABI from its own clip producer/getters.

The C++ names below are readable semantic APIs in Itanium mangling, not app
obfuscated symbols. No target-version or offset table is accepted.
"""
from pathlib import Path
import lzma,struct,json,sys
from resolve_contract import Elf,unique,ContractError

DISPATCH='_ZN8impeller16DlDispatcherBase21clipRoundSuperellipseERKNS_17RoundSuperellipseEN7flutter8DlClipOpEbb'
CLIP='_ZN8impeller6Canvas12ClipGeometryERKNS_8GeometryENS_6Entity13ClipOperationEbb'
VT='_ZTVN8impeller25RoundSuperellipseGeometryE'
RECT='_ZNK8impeller25RoundSuperellipseGeometry10GetGeoRectEv'
RADII='_ZNK8impeller25RoundSuperellipseGeometry12GetGeoRadii4Ev'
SCALED='_ZNK8impeller13RoundingRadii6ScaledERKNS_5TRectIfEE'
FILL_SOURCE='_ZNK8impeller21FillRoundRectGeometry9GetSourceEv'
FILL_DISPATCH='_ZN8impeller16DlDispatcherBase13clipRoundRectERKNS_9RoundRectEN7flutter8DlClipOpEbb'
PATH_VT='_ZTVN8impeller19RoundRectPathSourceE'

def resolve(data,symbols=None):
 e=Elf(data)
 if symbols is None:symbols=Elf(lzma.decompress(e.section_bytes(e.sections['.gnu_debugdata']))).symbols()
 def one(name):return unique(symbols,name)
 def w(p):return struct.unpack_from('<I',data,e.file_offset(p,4))[0]
 _,producer,size,_=one(DISPATCH);_,clip,_,_=one(CLIP);_,vt,_,_=one(VT)
 _,rect,rs,_=one(RECT);_,radii,ns,_=one(RADII);_,scaled,ss,_=one(SCALED)
 if rs!=12 or tuple(w(rect+i)for i in (0,4,8))!=(0x2d410400,0x2d420c02,0xd65f03c0):raise ContractError('geometry rect getter ABI changed')
 if ns!=20 or tuple(w(radii+i)for i in range(0,20,4))!=(0xbd401800,0xbd402001,0xbd403002,0xbd402803,0xd65f03c0):raise ContractError('geometry radii order/offset changed')
 # Native dispatcher creates a stack-local vtable/Rect/Radii object, then
 # calls ClipGeometry synchronously. Match the constructor and its consumer.
 joins=[]
 for p in range(producer,producer+size-72,4):
  if w(p)&0x9f00001f!=0x90000008 or w(p+4)&0xffc003ff!=0x91000108:continue
  imm=(((w(p)>>5)&0x7ffff)<<2)|((w(p)>>29)&3)
  if imm&(1<<20):imm-=1<<21
  address=(p&~4095)+(imm<<12)+((w(p+4)>>10)&4095)
  if address!=vt+16:continue
  expected={8:0xf90007e8,12:0x910023e8,16:0x91006100,20:0x91002102,28:0x3c8103e0,48:0xd63f0100,52:0x910023e1}
  if any(w(p+k)!=v for k,v in expected.items()):raise ContractError('native stack geometry construction changed')
  calls=dict(e.calls(p,72))
  if calls.get(p+32)!=scaled or calls.get(p+68)!=clip:raise ContractError('geometry construction/clip lifetime relation changed')
  joins.append(p)
 if len(joins)!=1:raise ContractError('continuous geometry producer ambiguous')
 _,source,source_size,_=one(FILL_SOURCE);_,fill,fill_size,_=one(FILL_DISPATCH);_,pathvt,_,_=one(PATH_VT)
 if source_size!=8 or w(source)&0xffc003ff!=0x91000000 or w(source+4)!=0xd65f03c0:raise ContractError('filled clip source getter changed')
 source_offset=(w(source)>>10)&4095
 # Filled clips store a RoundRectPathSource, whose first member is its vtable;
 # the native dispatcher copies the full source Rect + four XY radii after it.
 filled=[]
 for p in range(fill,fill+fill_size-64,4):
  if w(p)!=0xad400660 or w(p+4)!=0xf90007e8:continue
  expected={16:0x390043ff,20:0xf9001fe8,28:0xad0207e0,32:0x3dc00a60,56:0x3c8603e0}
  if any(w(p+k)!=v for k,v in expected.items()):raise ContractError('filled clip source copies changed')
  if w(p+8)&0x9f00001f!=0x90000008 or w(p+12)&0xffc003ff!=0x91000108:raise ContractError('path source vtable load changed')
  imm=(((w(p+8)>>5)&0x7ffff)<<2)|((w(p+8)>>29)&3)
  if imm&(1<<20):imm-=1<<21
  if ((p+8)&~4095)+(imm<<12)+((w(p+12)>>10)&4095)!=pathvt+16:raise ContractError('path source vtable producer disagrees')
  if source_offset!=48:raise ContractError('filled source allocation/getter disagree')
  filled.append(p)
 if len(filled)!=1:raise ContractError('filled clip source construction ambiguous')
 checks=[(rect,12),(radii,20),(joins[0],72),(scaled,24),(source,8),(filled[0],64)]
 return {'vtable':vt+16,'rect_offset':8,'radii_offset':24,'geometry_size':56,
  'fill_source_offset':source_offset,'path_vtable':pathvt+16,
  'checks':[{'pc':p,'bytes':data[e.file_offset(p,n):e.file_offset(p,n)+n].hex()}for p,n in checks]}

def header(r):
 h='#pragma once\n#include <stdint.h>\n'
 for name,key in [('Vtable','vtable'),('RectOffset','rect_offset'),('RadiiOffset','radii_offset'),('GeometrySize','geometry_size'),('FillSourceOffset','fill_source_offset'),('PathVtable','path_vtable')]:h+=f'static constexpr uintptr_t kMenuContinuous{name}={r[key]};\n'
 h+='struct MenuContinuousCheck {uintptr_t pc;unsigned size;unsigned char bytes[72];};\nstatic constexpr MenuContinuousCheck kMenuContinuousChecks[]={\n'
 for c in r['checks']:h+='{'+str(c['pc'])+','+str(len(bytes.fromhex(c['bytes'])))+',{'+','.join(str(b)for b in bytes.fromhex(c['bytes']))+'}},\n'
 return h+'};\n'
if __name__=='__main__':
 r=resolve(Path(sys.argv[1]).read_bytes());Path(sys.argv[2]).write_text(header(r),encoding='utf-8');print(json.dumps(r,indent=2))
