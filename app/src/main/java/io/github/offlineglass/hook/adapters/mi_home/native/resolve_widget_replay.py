"""Native retained-image replay ABI, derived from readable engine APIs/call flow.

No launcher class names, screen coordinates, version gates or symbol maps.
"""
from pathlib import Path
import struct,lzma,sys,json
from resolve_contract import Elf,ContractError,unique

def resolve(data,symbols=None):
 e=Elf(data)
 if symbols is None:symbols=Elf(lzma.decompress(e.section_bytes(e.sections['.gnu_debugdata']))).symbols()
 def one(fragment):
  rows=[s for s in symbols if fragment in s[0] and s[0].startswith(('_ZN','_ZTV'))]
  if len(rows)!=1:raise ContractError('ambiguous/missing native semantic API: '+fragment)
  return rows[0]
 def raw(pc,n):return data[e.file_offset(pc,n):e.file_offset(pc,n)+n]
 def w(pc):return struct.unpack('<I',raw(pc,4))[0]
 def expect(pc,words):
  if tuple(w(pc+4*i)for i in range(len(words)))!=tuple(words):raise ContractError('native replay ABI changed at '+hex(pc))
 entries={}
 for key,fragment in {
 'Draw':'DisplayListBuilder13DrawImageRectERK5sk_spINS_7DlImageEERKN8impeller5TRectIfEESA_NS_15DlImageSamplingEPKNS_7DlPaintE',
 'GetSize':'DlDeferredImageGPUImpeller7GetSizeEv','Texture':'DlDeferredImageGPUImpeller16impeller_textureEv',
 'Save':'DisplayListBuilder4SaveEv','Restore':'DisplayListBuilder7RestoreEv',
 'Translate':'DisplayListBuilder9TranslateEff','Scale':'DisplayListBuilder5ScaleEff',
 'Clip':'DisplayListBuilder8ClipRectE','SaveLayer':'DisplayListBuilder9SaveLayerE',
 'DrawList':'DisplayListBuilder15drawDisplayListE','Build':'DisplayListBuilder5BuildEv',
 'Dispatch':'DisplayList13DispatchOneOpE','BackdropDispatch':'SaveLayerBackdropOp8dispatchE',
 'ListDispatch':'DrawDisplayListOp8dispatchE',
 'ImageRecord':'DisplayListBuilder13drawImageRectE5sk_spINS_7DlImageEERKN8impeller5TRectIfEES8_NS_15DlImageSamplingEb',
 }.items():entries[key]=one(fragment)
 expect(entries['GetSize'][1],(0xf9400808,0xb4000068,0xf9400d00,0xd65f03c0))
 expect(entries['Texture'][1],(0xf940080a,0xb400016a,0xf9401949,0x3cc28140))
 # Native optional<Rect> layout and optional<uint64> argument consumption.
 expect(entries['SaveLayer'][1]+20,(0x39404028,0xa9017fff,0x7100051f))
 # Retained DisplayList is immutable and assigned an atomic unique ID by Build.
 build=entries['Build'];ids=[]
 for pc in range(build[1],build[1]+build[2]-24,4):
  if w(pc)==0xb9005ae0 and w(pc-8)&0xff00001f==0x34000000:ids.append(pc)
 if len(ids)!=1:raise ContractError('DisplayList unique ID construction changed')
 expect(ids[0]-48,(0xa9016418,0xf9002408,0xb9403fe8,0xf9001016,0x3c828000,0xf9001c15))
 # Resolve operation tags through the engine's own DispatchOneOp switch table.
 dispatch=entries['Dispatch'][1]
 expect(dispatch+8,(0xb9400028,0x71020d1f))
 expect(dispatch+32,(0x7868792b,0x8b0b094a,0xd61f0140))
 adrp=w(dispatch+20);add=w(dispatch+24);imm=(((adrp>>5)&0x7ffff)<<2)|((adrp>>29)&3)
 if imm&(1<<20):imm-=1<<21
 table=((dispatch+20)&~4095)+(imm<<12)+((add>>10)&4095)
 sh=[h for h in e.headers if h[1]==1 and h[3]<=table and table+264<=h[3]+h[5]]
 if len(sh)!=1:raise ContractError('native operation switch table bounds')
 offset=sh[0][4]+table-sh[0][3];targets=[dispatch+44+4*x for x in struct.unpack_from('<132H',data,offset)]
 tags={}
 for key,target_key in [('BackdropOp','BackdropDispatch'),('ListOp','ListDispatch')]:
  matches=[]
  for tag,start in enumerate(targets):
   for pc in range(start,min(start+28,dispatch+entries['Dispatch'][2]),4):
    ins=w(pc)
    if ins>>26!=0b000101:continue
    imm=ins&0x3ffffff
    if imm&(1<<25):imm-=1<<26
    if pc+imm*4==entries[target_key][1]:matches.append(tag)
  if len(matches)!=1:raise ContractError('native '+key+' consumer ambiguous')
  tags[key]=matches[0]
 # Source fields are verified in the exact native consumers, not inferred by size.
 expect(entries['BackdropDispatch'][1]+8,(0xa9439c06,0xa944ac0a,0xaa0103e8,0xb9401003,0x91005001,0x91002002,0xf9401405))
 expect(entries['ListDispatch'][1]+60,(0xf9400ab6,0xb4000096,0x910022c1))
 image=entries['ImageRecord'];expect(image[1]+68,(0x91032261,0xaa1b03e2))
 image_push=[]
 for pc in range(image[1],image[1]+image[2]-64,4):
  if w(pc)==0x52800ee8 and w(pc+4)==0x3900137f and w(pc+8)==0xb9000368:image_push.append(pc)
 if len(image_push)!=1:raise ContractError('native image operation producer changed')
 expect(image_push[0]+60,(0xf9001f77,))
 values={k:v[1]for k,v in entries.items()if k in ['Draw','Save','Restore','Translate','Scale','Clip','SaveLayer','DrawList','ImageRecord']}
 values['PaintOffset']=200;values['ImageRectOp']=119;values['ImageRectField']=56
 for key,name in [('ImageVtable','_ZTVN7flutter26DlDeferredImageGPUImpellerE'),('WrapperVtable','_ZTVN7flutter26DlDeferredImageGPUImpeller12ImageWrapperE'),('ListVtable','_ZTVN7flutter11DisplayListE')]:values[key]=one(name)[1]+16
 values.update(tags)
 checks=[(s[1],24)for s in entries.values()]+[(ids[0]-48,72)]
 return {'values':values,'checks':[{'pc':pc,'bytes':raw(pc,n).hex()}for pc,n in checks]}

def header(r):
 h='#pragma once\n#include <stdint.h>\n'
 for key,v in r['values'].items():h+=f'static constexpr uintptr_t kWidgetReplay{key}={v};\n'
 h+='struct WidgetReplayCheck {uintptr_t pc;unsigned size;unsigned char bytes[72];};\nstatic constexpr WidgetReplayCheck kWidgetReplayChecks[]={\n'
 for c in r['checks']:h+='{'+str(c['pc'])+','+str(len(bytes.fromhex(c['bytes'])))+',{'+','.join(map(str,bytes.fromhex(c['bytes'])))+'}},\n'
 return h+'};\n'
if __name__=='__main__':
 r=resolve(Path(sys.argv[1]).read_bytes());Path(sys.argv[2]).write_text(header(r));print(json.dumps(r['values'],indent=2))
