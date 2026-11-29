"""Menu reveal contract: semantic metadata plus the actual inline filter builder.

No application symbol/version maps. The unsymbolized closure is checked inside
the build-to-radius-getter region; unrelated Classic blur passes are not owners.
"""
import lzma, struct, json, argparse
from pathlib import Path
from resolve_contract import Elf, unique, ContractError

def resolve(data, engine, symbols=None, engine_symbols=None):
 e=Elf(data); n=Elf(engine)
 if symbols is None:symbols=Elf(lzma.decompress(e.section_bytes(e.sections['.gnu_debugdata']))).symbols()
 if engine_symbols is None:engine_symbols=Elf(lzma.decompress(n.section_bytes(n.sections['.gnu_debugdata']))).symbols()
 def word(pc):return struct.unpack_from('<I',data,e.file_offset(pc,4))[0]
 def cid_at(pc,size):
  hits=[(word(a)>>5)&65535 for a in range(pc,pc+size-4,4) if word(a)&0xffe0001f==0xd2800011 and word(a+4)&0xffe0fc1f==0xeb00001f]
  if len(hits)!=1:raise ContractError('equality CID is ambiguous')
  return hits[0]
 _,eq,es,_=unique(symbols,'_ClassicBlurRectImageFilter.==');cid=cid_at(eq,es)
 _,getter,gs,_=unique(symbols,'_ClassicBlurRectImageFilter.nativeFilter')
 exits=[a for a in range(getter,getter+gs-8,4) if [word(a+i) for i in (0,4,8)]==[0xaa1d03ef,0xa8c179fd,0xd65f03c0]]
 if len(exits)!=1 or len(e.calls(getter,gs))!=2:raise ContractError('Classic lazy getter ABI changed')
 _,build,bs,_=unique(symbols,'ShortcutMenuAnimationFolmeState.build')
 _,radius,rs,_=unique(symbols,'BlurUtilities.getShortcutMenuBlurRadiusPx')
 if not 0<radius-build-bs<4096:raise ContractError('menu inline closure region is not bounded')
 calls=e.calls(build+bs,radius-build-bs)
 if sum(t==radius for _,t in calls)!=1:raise ContractError('menu reveal radius consumer changed')
 allocations=[]
 for _,t in calls:
  lo,hi=word(t),word(t+4)
  if lo&0xffe0001f==0xd2800002 and hi&0xffe0001f==0xf2a00002:
   allocated=((((lo>>5)&65535)|(((hi>>5)&65535)<<16))>>12)&0xfffff
   if allocated==cid:allocations.append(t)
 if len(allocations)!=1:raise ContractError('menu reveal Classic allocation missing/ambiguous')
 # Four unboxed coordinates distinguish dart:ui Rect from other Rect libraries.
 rects=[]
 for name,p,s,_ in symbols:
  if name!='Rect.==':continue
  fields={(word(a)>>12)&511 for a in range(p,p+s,4) if word(a)&0xffe00fe0==0xfc400020}
  if fields=={7,15,23,31} and any(word(a)&0xffe0001f==0xd2800011 for a in range(p,p+s,4)):rects.append(cid_at(p,s))
 if len(rects)!=1:raise ContractError('UI rectangle equality contract ambiguous')
 # Source projection used at the native lazy getter. No addresses survive GC.
 _,ctor,cs,_=unique(symbols,'_ImageFilter._initClassicBlurRect') if any(s[0]=='_ImageFilter._initClassicBlurRect' for s in symbols) else ('',getter+gs,0,'')
 if not cs:
  # The constructor immediately follows the semantic getter and calls V2 FFI.
  ffi=unique(symbols,'_ImageFilter.__initClassicBlurRectV2$Method$FfiNative')[1]
  spans=[p for p,t in e.calls(ctor,0x600) if t==ffi]
  if len(spans)!=1:raise ContractError('Classic V2 constructor relationship changed')
  cs=spans[0]-ctor+4
 fields={(word(a)>>12)&511 for a in range(ctor,ctor+cs,4) if word(a)&0xffe00fe0==0xb8400000}
 if not {59,63,107}<=fields or not any(word(a)==0xf841b003 for a in range(ctor,ctor+cs,4)):raise ContractError('Classic color/rectangle/effect native fields changed')
 # Inline reveal builder uses five radius>0 tests to select enabled/colors/Rect.
 # Preserve those selections for liquid glass at zero, then restore sigma
 # before the filter constructor. There is no Dart call between these joins.
 region_start=build+bs
 begins=[a for a in range(region_start,radius-4,4) if word(a)==0x6e201c00 and word(a+4)==0x1e602020]
 ends=[a for a in range(region_start,radius,4) if word(a)==0x4ea11c20]
 if len(begins)!=1 or len(ends)!=1 or not begins[0]<ends[0] or e.calls(begins[0],ends[0]-begins[0]):raise ContractError('menu reveal zero gate/restore ABI changed')
 if sum(word(a)==0x1e602020 for a in range(begins[0],ends[0],4))!=5:raise ContractError('menu reveal enable/color/Rect gates changed')
 def native(owner,method):
  # Unobfuscated Itanium C++ type/member semantics, not app symbol hints.
  anchor=f'{len(owner)}{owner}{len(method)}{method}'
  candidates=[s for s in engine_symbols if anchor in s[0] and s[2]>0]
  if len(candidates)!=1:raise ContractError('native semantic definition ambiguous: '+owner+'::'+method)
  _,p,s,_=candidates[0];return p,engine[n.file_offset(p,24):n.file_offset(p,24)+24].hex()
 equals,eb=native('DlClassicBlurRectImageFilter','equals_')
 make,mb=native('DlBlurImageFilter','Make')
 # This engine uses its internal lowered ABI (out in x0, vector begin/end).
 native_words={struct.unpack_from('<I',engine,n.file_offset(make+off,4))[0] for off in range(0,0x2ec,4)}
 if not {0xaa0003f3,0xaa0703f6,0xf9405bf5,0xa94ba3fd,0xd102c3ff}<=native_words:raise ContractError('native blur lowered out/vector ABI changed')
 abi=[dict(pc=make+off,bytes=engine[n.file_offset(make+off,24):n.file_offset(make+off,24)+24].hex()) for off in (0x38,0x70,0xb8,0x120,0x1fc)]
 result=dict(classic_cid=cid,rect_cid=rects[0],ready=exits[0],ready_bytes=data[e.file_offset(exits[0],16):e.file_offset(exits[0],16)+16].hex(),begin=begins[0],end=ends[0],equals=equals,equals_bytes=eb,make_blur=make,make_blur_bytes=mb,make_abi=abi,inline_region=[build+bs,radius],allocation=allocations[0])
 for key in ('begin','end'):result[key+'_bytes']=data[e.file_offset(result[key],24):e.file_offset(result[key],24)+24].hex()
 return result

def header(r):
 out=['#pragma once','// Generated from current semantic ELF + checked inline menu allocation.']
 for key,name in [('classic_cid','kMenuClassicCid'),('rect_cid','kMenuRectCid'),('ready','kMenuClassicReady'),('begin','kMenuAnimationBegin'),('end','kMenuAnimationEnd'),('equals','kNativeClassicEquals'),('make_blur','kNativeMenuBlurMake')]:out.append(f'static constexpr uintptr_t {name}=0x{r[key]:x};')
 for key,name in [('ready_bytes','kMenuClassicReadyBytes'),('begin_bytes','kMenuAnimationBeginBytes'),('end_bytes','kMenuAnimationEndBytes'),('equals_bytes','kNativeClassicEqualsBytes'),('make_blur_bytes','kNativeMenuBlurMakeBytes')]:out.append('static const unsigned char '+name+'[]={'+','.join(str(b) for b in bytes.fromhex(r[key]))+'};')
 out.append('struct MenuBlurAbiCheck {uintptr_t pc;unsigned char bytes[24];};\nstatic constexpr MenuBlurAbiCheck kMenuBlurAbiChecks[]={')
 for row in r['make_abi']:out.append('{'+hex(row['pc'])+',{'+','.join(str(b) for b in bytes.fromhex(row['bytes']))+'}},')
 out.append('};')
 return '\n'.join(out)+'\n'
if __name__=='__main__':
 p=argparse.ArgumentParser();p.add_argument('dart');p.add_argument('engine');p.add_argument('output');a=p.parse_args();r=resolve(Path(a.dart).read_bytes(),Path(a.engine).read_bytes());Path(a.output).write_text(header(r),encoding='utf-8');print(json.dumps(r,indent=2))
