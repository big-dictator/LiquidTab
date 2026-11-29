"""Bind the original UnlockAnimWidget ABI and the Dock material owner.

The Dock stays a noninteractive child of its existing Positioned parent. Native
unlock state/listeners own timing, scale, translation and alpha, as for folders.
"""
from pathlib import Path
import struct,lzma,json,sys
from resolve_contract import Elf,unique,ContractError

def resolve(data,symbols=None):
 e=Elf(data);s=symbols if symbols is not None else Elf(lzma.decompress(e.section_bytes(e.sections['.gnu_debugdata']))).symbols();checks=set()
 def words(a,z):return struct.unpack_from('<'+'I'*(z//4),data,e.file_offset(a,z))
 def method(n):
  _,a,z,_=unique(s,n);checks.add(a);return a,z
 def tag(a):
  x,y,b=words(a,12)
  if x&0xffe0001f!=0xd2800002 or y&0xffe0001f!=0xf2a00002 or b>>26!=5:return None
  checks.add(a);return ((x>>5)&65535)|(((y>>5)&65535)<<16)
 # didUpdateWidget's generated type check identifies the exact widget class.
 a,z=method('_UnlockWidgetState.didUpdateWidget');w=words(a,z);cids=[]
 for i in range(len(w)-1):
  if w[i]&0xffe0001f==0xd2800011 and w[i+1]==0xeb11009f:cids.append(w[i]>>5&65535)
 if len(cids)!=1:raise ContractError(('Unlock widget type check',cids))
 widget_cid=cids[0]
 a,z=method('_HotseatWidgetState._buildItems');creators=[]
 for pc,target in e.calls(a,z):
  value=tag(target)
  if value is not None and value>>12==widget_cid:creators.append((pc,target,value))
 if len(creators)!=1:raise ContractError('native hotseat unlock creator')
 pc,allocator,widget_tag=creators[0];w=words(pc+4,64)
 # Native fields: child, center Offset, optional ItemInfo, cell type,
 # always-current-screen flag, explicit screen and diagnostic string.
 expected=[0xaa0003e2,0xf85983a0,0xf81f83a2,0xb800b040,0xf85583a0,0xb800f040,0xf85703a0,0xb8013040,0xd2800040,0xf8017040,0x910082c3,0xb8027043,0x92800004,0xf801f044,0xf85883a1,0xb802b041]
 if any((actual&(~(511<<12) if i in [1,2,4,6,14] else 0xffffffff))!=(wanted&(~(511<<12) if i in [1,2,4,6,14] else 0xffffffff))for i,(actual,wanted)in enumerate(zip(w,expected))):raise ContractError('hotseat unlock fields changed')
 checks.update(pc+i for i in [4,28,52])
 # A non-item native search surface uses this same class with null ItemInfo.
 # Read its canonical diagnostic string instead of manufacturing VM objects.
 section=e.sections['.text'];code=e.section_bytes(section);base=section[3];prototypes=[]
 for i in range(0,len(code)-3,4):
  word=struct.unpack_from('<I',code,i)[0]
  if word>>26!=0x25:continue
  imm=word&0x3ffffff;imm-=1<<26 if imm&(1<<25) else 0
  site=base+i
  if site+imm*4!=allocator:continue
  shape=words(site+4,60)
  if shape[6:8]==(0xd2800060,0xf8017020) and shape[12]&0xffc003ff==0xf9400362 and shape[13]==0xb802b022:
   prototypes.append((site,(shape[12]>>10&4095)*8))
 if len(prototypes)!=1:raise ContractError(('non-item unlock prototype',prototypes))
 prototype,key_pool=prototypes[0];checks.update(prototype+i for i in [4,28,52])
 # The non-item flag short-circuits ItemInfo/screen reads in both modes.
 a,z=method('_UnlockWidgetState.isCurrentScreen');w=words(a,z)
 if w[8:11]!=(0xb8427002,0x8b1c8042,0x37200322):raise ContractError('unlock current-screen flag contract')
 checks.add(a+32)
 a,z=method('_UnlockWidgetState.isNextScreen');w=words(a,z)
 if w[7:10]!=(0xb8427001,0x8b1c8021,0x37200321):raise ContractError('unlock next-screen flag contract')
 checks.add(a+28)
 a,z=method('_UnlockWidgetState._debugShortcutInfo')
 if words(a+12,8)!=(0x6b16005f,0x54000061):raise ContractError('nullable native ItemInfo contract')
 a,z=method('Offset./');offsets=[(target,tag(target)) for _,target in e.calls(a,z)];offsets=[(a,t)for a,t in offsets if t is not None]
 if len(offsets)!=1:raise ContractError('native Offset allocation')
 offset_allocator,offset_tag=offsets[0]
 # The preparer consumes the resolver's Offset and applies the vendor scale.
 # Verify both ends of that call before substituting the Dock's own Offset.
 location,z=method('_UnlockWidgetState._resolveCellLocationInfo')
 if words(location,16)!=(0xa9bf79fd,0xaa0f03fd,0xd10101ef,0xf81f83a1):
  raise ContractError('unlock location entry ABI')
 if words(location+40,12)!=(0xb840b001,0x8b1c8021,0x6b16003f):
  raise ContractError('unlock location state/widget ABI')
 returns=[site for site,target in e.calls(location,z) if target==offset_allocator
          and words(site+8,4)==(0xfc007000,) and words(site+20,4)==(0xfc00f000,)]
 if len(returns)!=1:raise ContractError('unlock location Offset return')
 checks.update([location+40,returns[0]])
 prepare,z=method('_UnlockWidgetState._prepareAnimationIfNeed')
 multipliers={a for n,a,_,_ in s if n=='Offset.*'}
 animate,_=method('_UnlockWidgetState.prepareUserPresentAnimation')
 calls=e.calls(prepare,z)
 # Lazy initialization and allocation slow paths can occur between these calls.
 ordered=[(pc,mp,ap) for pc,t in calls if t==location for mp,m in calls if m in multipliers
          for ap,v in calls if v==animate and pc<mp<ap and ap==mp+12]
 if len(ordered)!=1:raise ContractError('unlock prepare Offset consumer')
 pc,mp,_=ordered[0];checks.update([pc,mp])
 a,z=method('_DockGlassWidget.createState');calls=e.calls(a,z)
 if len(calls)!=1:raise ContractError('Dock glass state creator')
 dock_tag=tag(calls[0][1])
 if dock_tag is None:raise ContractError('Dock glass state allocation')
 a,z=method('HotseatWidget.createState');hotseat=tag(e.calls(a,z)[0][1])
 if hotseat is None:raise ContractError('hotseat owner state allocation')
 a,z=method('_DockBackgroundViewState._buildStrategy');producer=[]
 for site,target in e.calls(a,z):
  if words(site+4,4)==(0xf801f01f,):
   value=tag(target)
   if value is not None:producer.append(value>>12);checks.add(site+4)
 if len(producer)!=1:raise ContractError('owned Dock producer construction')
 method('_DockGlassWidgetState.build');method('UnlockAnimWidget.createState');method('_UnlockWidgetState.initState')
 return dict(widget_tag=widget_tag,offset_tag=offset_tag,dock_state_cid=dock_tag>>12,dock_producer_cid=producer[0],hotseat_owner_cid=hotseat>>12,key_pool=key_pool,widget_allocator=allocator,hotseat_creator=creators[0][0],non_item_creator=prototype,location=location,checks=[(a,data[e.file_offset(a,24):e.file_offset(a,24)+24].hex())for a in sorted(checks)])

def emit(source,output):
 r=resolve(Path(source).read_bytes());p=Path(output)
 h='#pragma once\n#include <stdint.h>\n'+f'static constexpr unsigned kDockGlassStateCid={r["dock_state_cid"]};\nstatic constexpr unsigned kDockProducerWidgetCid={r["dock_producer_cid"]};\nstatic constexpr unsigned kDockOwnerStateCid={r["hotseat_owner_cid"]};\n'
 h+=f'static constexpr uintptr_t kDockUnlockLocation=0x{r["location"]:x};\n'
 h+='struct DockUnlockCheck {uintptr_t pc;unsigned char bytes[24];};\nstatic constexpr DockUnlockCheck kDockUnlockChecks[]={\n'
 for a,b in r['checks']:h+='{0x%x,{%s}},\n'%(a,','.join(str(x)for x in bytes.fromhex(b)))
 (p/'dock_unlock.generated.h').write_text(h+'};\n')
 (p/'dock_unlock_asm.generated.inc').write_text(f'.equ DOCK_UNLOCK_TAG,0x{r["widget_tag"]:x}\n.equ DOCK_UNLOCK_OFFSET_TAG,0x{r["offset_tag"]:x}\n.equ DOCK_UNLOCK_KEY_POOL,0x{r["key_pool"]:x}\n.equ DOCK_UNLOCK_KEY_PAGE,DOCK_UNLOCK_KEY_POOL>>12\n.equ DOCK_UNLOCK_KEY_LOW,DOCK_UNLOCK_KEY_POOL&4095\n')
 return r
if __name__=='__main__':print(json.dumps(emit(*sys.argv[1:]),indent=2))
