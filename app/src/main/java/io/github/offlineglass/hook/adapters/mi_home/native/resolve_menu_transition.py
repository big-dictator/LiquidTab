"""Resolve the real menu's frame assembly, before Flutter widget allocation.

Geometry, clip, content transform and opacity use one module-owned frame. All
addresses and frame offsets come from this ELF's semantic/structural contracts.
"""
import struct,lzma,argparse,json
from pathlib import Path
from resolve_contract import Elf,unique,ContractError
def resolve(data,symbols=None):
 e=Elf(data)
 if symbols is None:symbols=Elf(lzma.decompress(e.section_bytes(e.sections['.gnu_debugdata']))).symbols()
 def word(p):return struct.unpack_from('<I',data,e.file_offset(p,4))[0]
 def off(w):
  v=(w>>12)&511;return v-512 if v&256 else v
 def imm_double(w):
  imm=(w>>13)&255;b=(imm>>6)&1;exp=((1-b)<<10)|((255 if b else 0)<<2)|((imm>>4)&3)
  return struct.unpack('<d',struct.pack('<Q',((imm>>7)<<63)|(exp<<52)|((imm&15)<<48)))[0]
 _,r,rs,_=unique(symbols,'BlurUtilities.getShortcutMenuBlurRadiusPx');_,end,_,_=unique(symbols,'HyperDispersionShadow.Shadow_Regular');start=r+rs
 if not 0<end-start<0x2000:raise ContractError('menu transition closure region missing')
 radius=[p for p in range(start,end-20,4) if word(p)&0xffe01fff==0x1e601001 and word(p+4)==0x1e610802 and word(p+8)&0xffe01fff==0x1e601000 and word(p+12)==0x1e602841]
 if len(radius)!=1:raise ContractError('terminal radius expression ambiguous')
 radius_expr=radius[0];capture=radius_expr;context=word(radius_expr+16);store_radius=word(radius_expr+20)
 if context&0xffe00fff!=0xf84003a2 or store_radius&0xffe00fff!=0xfc0003a1:raise ContractError('transition context/radius spill ABI changed')
 groups=[]
 regs=[3,5,6,4,0,1,2,7]
 for p in range(capture,end-32,4):
  words=[word(p+i*4) for i in range(8)]
  if all(w&0xffe00fe0==0xfc4003a0 and w&31==reg for w,reg in zip(words,regs)):groups.append(p)
 if len(groups)!=1:raise ContractError('complete geometry spill group ambiguous')
 apply=groups[0];fields=dict(zip(['width','height','top','scale','radius','target_width','target_height','left'],[off(word(apply+i*4)) for i in range(8)]))
 if fields['radius']!=off(store_radius) or len(set(fields.values()))!=8:raise ContractError('geometry spills overlap or disagree')
 alpha=[p+4 for p in range(apply,end-4,4) if word(p)==0xfc407000 and word(p+4)&0xffe00fff==0xfc0003a0 and off(word(p+4))==fields['left']]
 if len(alpha)!=1:raise ContractError('final menu opacity assembly ambiguous')
 # UI State from real closure context; target Rect feeds unscaled constraints.
 if word(capture+24)&0xffe00fff!=0xb8400040:raise ContractError('closure context state ABI changed')
 target=[]
 for p in range(capture,capture+0x80,4):
  w=word(p)
  if w&0xffe00fff==0xb8400001 and word(p+20)==0xfc417020 and word(p+24)==0xfc407022:target.append(off(w))
 if len(target)!=1:raise ContractError('target rectangle/constraint relationship changed')
 closing=[]
 for p in range(start,capture,4):
  if word(p)&0xffe00fff==0xb8400001 and word(p+4)==0x8b1c8021 and word(p+8)&0xfff8001f==0x37200001:
   branch=word(p+8);delta=(branch>>5)&0x3fff;delta=delta-0x4000 if delta&0x2000 else delta;dest=p+8+delta*4
   if word(dest)&0xffe00fff==0xb8400001:closing.append((off(word(p)),off(word(dest))))
 if len(closing)!=1:raise ContractError('opening/closing anchor selection ambiguous')
 directions=[]
 for p in range(capture-0xa0,capture,4):
  if word(p)&0xffc003ff==0x7100001f:
   loads=[word(a) for a in range(p-24,p,4) if word(a)&0xffe00fff==0xb8400020]
   if len(loads)==1:directions.append((off(loads[0]),(word(p)>>10)&4095))
 if len(directions)!=1:raise ContractError('menu vertical placement contract ambiguous')
 _,creator,cs,_=unique(symbols,'ShortcutMenuAnimationFolme.createState');alloc=[]
 for _,t in e.calls(creator,cs):
  lo,hi=word(t),word(t+4)
  if lo&0xffe0001f==0xd2800002 and hi&0xffe0001f==0xf2a00002:alloc.append(((((lo>>5)&65535)|(((hi>>5)&65535)<<16))>>12)&0xfffff)
 if len(alloc)!=1:raise ContractError('menu state allocation ambiguous')
 # Locate the real opacity assembly independently of the geometry controller.
 # Runtime uses this join to apply the module's own opening timeline; the
 # native boxed value is checked only as an ABI/lifecycle contract.
 fade=[p for p in range(radius_expr,apply,4) if word(p)&0xffe00fff==0xf80003a0 and word(p-4)==0xd63f03c0 and word(p+4)>>26==0b100101]
 if len(fade)!=1:raise ContractError('actual menu fade value join ambiguous')
 opacity_box=off(word(fade[0]));alpha_pc=alpha[0]
 if word(alpha_pc-4)!=0xfc407000 or word(alpha_pc-8)&0xffe00fff!=0xf84003a0 or off(word(alpha_pc-8))!=opacity_box:raise ContractError('fade source is not the final opacity object')
 result=dict(capture=fade[0],apply=apply,alpha=alpha_pc,context_spill=off(context),context_state=off(word(radius_expr+24)),state_cid=alloc[0],target_field=target[0],anchor_field=closing[0][1],closing_field=closing[0][0],direction_field=directions[0][0],top_value=directions[0][1],height_ratio=19,end_radius=imm_double(word(radius_expr))+imm_double(word(radius_expr+8)),spills=fields)
 # Height ratio is unboxed on the state, loaded before the earlier height lerp.
 ratios=[off(word(p)) for p in range(start,capture,4) if word(p)&0xffe00fff==0xfc400020]
 if ratios.count(19)!=1:raise ContractError('terminal height factor ABI changed')
 for k in ['capture','apply','alpha']:result[k+'_bytes']=data[e.file_offset(result[k],24):e.file_offset(result[k],24)+24].hex()
 _,begin,begin_size,_=unique(symbols,'ShortcutMenuAnimationFolmeState.startAnim')
 # The observer relays the first instruction, then resumes the actual method.
 # Require the Dart frame and State receiver spill before accepting that entry.
 if begin_size<24 or word(begin)!=0xa9bf79fd or word(begin+4)!=0xaa0f03fd or word(begin+8)&0xffc003ff!=0xd10001ef or word(begin+12)!=0xaa0103e0 or word(begin+16)!=0xf81f83a1:
  raise ContractError('menu animation begin frame/receiver ABI changed')
 result['begin']=begin;result['begin_bytes']=data[e.file_offset(begin,24):e.file_offset(begin,24)+24].hex()
 # Menu geometry/opacity also encloses an ImageFiltered foreground blur. Its
 # enabled spill is independent of the backdrop radius. Resolve the real
 # widget field consumers before allowing a module override of that spill.
 _,create,create_size,_=unique(symbols,'ImageFiltered.createRenderObject')
 filter_fields=[];enabled_fields=[]
 for p in range(create,create+create_size,4):
  w=word(p)
  if w&0xffe00fff==0xb8400022:filter_fields.append(off(w))
  if w&0xffe00fff==0xb8400023:enabled_fields.append(off(w))
 if len(filter_fields)!=1 or len(enabled_fields)!=1:raise ContractError('ImageFiltered filter/enabled semantics ambiguous')
 candidates=[]
 for p in range(apply,alpha_pc-16,4):
  a,b,c,d,f=[word(p+i*4) for i in range(5)]
  if a&0xffe00fff==0xf84003a0 and b&0xffe00fff==0xf80003a1 and c&0xffe00fff==0xb8000020 and off(c)==filter_fields[0] and d&0xffe00fff==0xf84003a0 and f&0xffe00fff==0xb8000020 and off(f)==enabled_fields[0]:
   if word(p-4)!=0xaa0003e1 or word(p-8)>>26!=0b100101:raise ContractError('foreground widget allocation relationship changed')
   candidates.append((p,off(d)))
 if len(candidates)!=1:raise ContractError('menu foreground enabled assembly ambiguous')
 pc,spill=candidates[0]
 if spill>=0 or spill in fields.values() or not any(word(p)&0xffe00fff==0xf80003a4 and off(word(p))==spill for p in range(capture,apply,4)):raise ContractError('foreground predicate/spill relationship changed')
 result['foreground']=pc;result['foreground_spill']=spill;result['foreground_bytes']=data[e.file_offset(pc,24):e.file_offset(pc,24)+24].hex()
 return result
def header(r):
 lines=['#pragma once']
 for key,name in [('capture','kMenuFrameCapture'),('apply','kMenuFrameApply'),('alpha','kMenuFrameAlpha'),('begin','kMenuFrameBegin'),('foreground','kMenuForegroundCheck')]:
  lines.append(f'static constexpr uintptr_t {name}={hex(r[key])};');lines.append('static const unsigned char '+name+'Bytes[]={'+','.join(str(b) for b in bytes.fromhex(r[key+'_bytes']))+'};')
 for k in ['context_spill','context_state','state_cid','target_field','anchor_field','closing_field','direction_field','top_value','height_ratio','foreground_spill']:lines.append(f'static constexpr int kTransition_{k}={r[k]};')
 for k,v in r['spills'].items():lines.append(f'static constexpr int kTransitionSpill_{k}={v};')
 lines.append(f'static constexpr double kTransitionEndRadius={r["end_radius"]};')
 return '\n'.join(lines)+'\n'
if __name__=='__main__':
 p=argparse.ArgumentParser();p.add_argument('dart');p.add_argument('out');a=p.parse_args();r=resolve(Path(a.dart).read_bytes());Path(a.out).write_text(header(r),encoding='utf-8');Path(a.out).with_suffix('.inc').write_text(f'#define TRANSITION_CONTEXT_SPILL {r["context_spill"]}\n',encoding='utf-8');print(json.dumps(r,indent=2))
