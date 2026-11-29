"""Resolve the post-update render binding, after all native widget setters."""
import lzma,struct,json,argparse
from pathlib import Path
from resolve_contract import Elf,unique,ContractError
def resolve(data,symbols=None):
 e=Elf(data)
 if symbols is None:symbols=Elf(lzma.decompress(e.section_bytes(e.sections['.gnu_debugdata']))).symbols()
 _,p,size,_=unique(symbols,'BackdropFilter.updateRenderObject')
 def word(a):return struct.unpack_from('<I',data,e.file_offset(a,4))[0]
 exits=[a for a in range(p,p+size-12,4) if [word(a+i) for i in (0,4,8,12)]==[0xaa1603e0,0xaa1d03ef,0xa8c179fd,0xd65f03c0]]
 if len(exits)!=1:raise ContractError('Backdrop update universal return ambiguous')
 # Original widget/context/render arguments are all Dart GC-visible spills.
 spills={}
 for a in range(p,min(p+0x30,exits[0]),4):
  w=word(a)
  if w&0xffe00fe0==0xf80003a0:
   reg=w&31;off=(w>>12)&511;spills[reg]=off-512 if off&256 else off
 if set(spills)!={1,2,3} or len(set(spills.values()))!=3:raise ContractError('Backdrop update argument spills changed')
 calls=e.calls(p,size)
 if not calls or calls[-1][0]+4!=exits[0]:raise ContractError('Backdrop post-update is not after all setters')
 w=word(calls[-1][0]-8);off=(w>>12)&511;off=off-512 if off&256 else off
 if w&0xffe00fff!=0xf84003a1 or off!=spills[3]:raise ContractError('final setter must receive the real render object')
 _,create,cs,_=unique(symbols,'BackdropFilter.createRenderObject');cc=e.calls(create,cs);ctor=cc[-1][0]
 if word(ctor-4)!=0xf81f83a0 or word(ctor-8)!=0xf85f03a5 or word(ctor-12)!=0xf85f83a3:raise ContractError('create filter/enabled argument ABI changed')
 _,setter,ss,_=unique(symbols,'RenderBackdropFilter.enabled=')
 if ss!=64:raise ContractError('render enabled setter ABI changed')
 read=word(setter+8)
 paint={a for name,a,size,kind in symbols if name=='RenderObject.markNeedsPaint' and size and kind==2}
 if ([word(setter+i) for i in (0,4,12,16,20)]!=[0xa9bf79fd,0xaa0f03fd,0x8b1c8000,0x6b02001f,0x540000a1]
     or read&0xffe00fff!=0xb8400020 or word(setter+40)!=(0xb8000022|(read&0x001ff000))
     or len([(a,t) for a,t in e.calls(setter,ss) if a==setter+44 and t in paint])!=1):
  raise ContractError('render enabled setter ABI changed')
 return dict(pc=exits[0],widget=spills[1],context=spills[2],render=spills[3],bytes=data[e.file_offset(exits[0],16):e.file_offset(exits[0],16)+16].hex(),create_args=ctor-4,create_args_bytes=data[e.file_offset(ctor-4,16):e.file_offset(ctor-4,16)+16].hex(),enabled_setter=setter,enabled_setter_bytes=data[e.file_offset(setter,24):e.file_offset(setter,24)+24].hex())
def header(r):
 out='#pragma once\nstatic constexpr uintptr_t kBackdropUpdated='+hex(r['pc'])+';\nstatic constexpr int kBackdropWidgetSpill='+str(r['widget'])+',kBackdropContextSpill='+str(r['context'])+',kBackdropRenderSpill='+str(r['render'])+';\nstatic const unsigned char kBackdropUpdatedBytes[]={'+','.join(str(b) for b in bytes.fromhex(r['bytes']))+'};\n'
 for k,name in [('create_args','kBackdropCreateArgs'),('enabled_setter','kBackdropEnabledSetter')]:out+='static constexpr uintptr_t '+name+'='+hex(r[k])+';\nstatic const unsigned char '+name+'Bytes[]={'+','.join(str(b) for b in bytes.fromhex(r[k+'_bytes']))+'};\n'
 return out
if __name__=='__main__':
 p=argparse.ArgumentParser();p.add_argument('dart');p.add_argument('output');a=p.parse_args();r=resolve(Path(a.dart).read_bytes());Path(a.output).write_text(header(r),encoding='utf-8');Path(a.output).with_suffix('.inc').write_text('\n'.join(f'#define BACKDROP_{k.upper()}_SPILL {r[k]}' for k in ['widget','context','render'])+'\n',encoding='utf-8');print(json.dumps(r))
