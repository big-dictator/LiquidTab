"""Resolve folder/search filter ownership from real state and native conversion contracts."""
from pathlib import Path
import argparse, hashlib, json, lzma, struct
from resolve_contract import Elf, ContractError, unique

def resolve(data, symbols=None):
 e=Elf(data)
 if symbols is None: symbols=Elf(lzma.decompress(e.section_bytes(e.sections['.gnu_debugdata']))).symbols()
 def method(name):
  _,pc,size,_=unique(symbols,name);return pc,size
 def word(pc):return struct.unpack_from('<I',data,e.file_offset(pc,4))[0]
 def find(pc,size,value):
  hits=[a for a in range(pc,pc+size,4) if word(a)==value]
  if len(hits)!=1:raise ContractError('instruction contract is ambiguous')
  return hits[0]
 def cid(name):
  pc,size=method(name); calls=e.calls(pc,size)
  # createState's first call allocates its own state before default field stores.
  if not calls:raise ContractError('missing state allocation')
  target=calls[0][1];lo,hi=word(target),word(target+4)
  if lo&0xffe0001f!=0xd2800002 or hi&0xffe0001f!=0xf2a00002:raise ContractError('state allocator tags changed')
  return (((lo>>5)&65535)|(((hi>>5)&65535)<<16))>>12,target
 folder,fa=cid('_FolderGlassLightWidget.createState');search,sa=cid('CapsuleIndicator.createState')
 ancestor,asz=method('Element.findAncestorStateOfType')
  # Derive StatefulElement CID from its immediate compare followed by loading state+63.
 candidates=[]
 for a in range(ancestor,ancestor+asz-16,4):
  w=word(a)
  if w&0xffe0001f==0xd2800011 and word(a+4)==0xeb11001f:
   for b in range(a+8,min(a+32,ancestor+asz),4):
    if word(b)&0xffe00c00==0xb8400000 and ((word(b)>>12)&511)==63:candidates.append((w>>5)&65535)
 if len(candidates)!=1:raise ContractError('StatefulElement field contract changed')
 generic,gs=method('_GlassWidgetState._buildGlassFilter');compat,cs=method('ImageFilterCompat.glass')
 calls=[a for a,dst in e.calls(generic,gs) if dst==compat]
 if len(calls)!=1:raise ContractError('glass factory relation ambiguous')
 entries={'RoleGlassFactory':calls[0]+4}
 ctor=None
 for name,key in [('_DockGlassWidgetState._buildDarkGlassFilter','RoleDarkFactory'),('_DockGlassWidgetState._buildLightGlassFilter','RoleLightFactory')]:
  pc,sz=method(name)
  hits=[(a,d) for a,d in e.calls(pc,sz) if word(a+4)==0xaa1d03ef and word(a+8)==0xa8c179fd and word(a+12)==0xd65f03c0]
  if len(hits)!=1:raise ContractError('Dock glass return relation changed')
  entries[key]=hits[0][0]+4
  if ctor is not None and ctor!=hits[0][1]:raise ContractError('Dock filters do not share constructor')
  ctor=hits[0][1]
 native,ns=method('_GlassImageFilter.nativeFilter');ncalls=e.calls(native,ns)
 if len(ncalls)!=2:raise ContractError('lazy native initializer changed')
 initializer=ncalls[-1][1]
 # Common normal exit after every supported native glass FFI variant.
 boundary=min(s[1] for s in symbols if s[1]>initializer and s[2]>0)
 rows=[a for a in range(initializer,boundary,4) if word(a)==0xaa1603e0 and word(a+4)==0xaa1d03ef and word(a+8)==0xa8c179fd and word(a+12)==0xd65f03c0]
 if len(rows)!=1:raise ContractError('native conversion exit ambiguous')
 # Observe the lazy getter's universal normal exit, after every FFI version.
 entries['RoleNativeReady']=find(native,ns,0xaa1d03ef)
 frame,fs=method('WidgetsBinding.drawFrame')
 entries['RoleBootstrap']=find(frame,fs,0xaa1603e0)
 # Verify retained receiver and root-element field in the real frame method.
 if word(frame+12)!=0xf81b03a1 or not any(word(a)==0xd2802471 for a in range(frame,frame+fs,4)):
  raise ContractError('binding receiver/root contract changed')
 # Fresh constructor's initializer stores the primitive style fields. No Dart refs
 # or cached hash fields are retained; these values survive moving GC unchanged.
 initcalls=e.calls(ctor,0x96c)
 initializers=[]
 for _,target in initcalls:
  stores=[]
  for a in range(target,target+0x500,4):
   w=word(a)
   if w&0xffe00c00==0xfc000000 and ((w>>5)&31)==5:
    off=(w>>12)&511;off=off-512 if off&256 else off
    if off>=7:stores.append(off)
  if len(set(stores))>=16:initializers.append((target,sorted(set(stores))))
 if len(initializers)!=1:raise ContractError('primitive initializer is ambiguous')
 # Larger fields use STR [x5,x17] after offset materialization; source doubles
 # below 256 already distinguish every current style without pointer identity.
 primitive=initializers[0][1]
 def receiver_spill(pc):
  rows=[]
  for a in range(pc,pc+40,4):
   w=word(a)
   if w&0xffe00fff==0xf80003a1:
    off=(w>>12)&511;off=off-512 if off&256 else off;rows.append((off,a))
  if len(rows)!=1:raise ContractError('factory receiver spill changed')
  return rows[0]
 generic_spill,gspillpc=receiver_spill(generic)
 dark,ds=method('_DockGlassWidgetState._buildDarkGlassFilter');dock_spill,dspillpc=receiver_spill(dark)
 builders=[(pc,sz) for name,pc,sz,_ in symbols if name=='_GlassWidgetState.build' and any(dst==generic for _,dst in e.calls(pc,sz))]
 if len(builders)!=1:raise ContractError('state build/factory relation ambiguous')
 generic_build=builders[0][0];dock_build,_=method('_DockGlassWidgetState.build')
 state_build,sbs=method('StatefulElement.build')
 slots=[]
 for a in range(state_build,state_build+sbs-12,4):
  lo,hi=word(a),word(a+4)
  if lo&0xffe0001f==0xd2800011 and hi&0xffe0001f==0xf2a00011 and word(a+8)==0x8b11001e:
   slots.append(((lo>>5)&65535)|(((hi>>5)&65535)<<16))
 if len(slots)!=1:raise ContractError('State.build dispatch slot changed')
 child_visit,child_visit_size=method('Element.visitChildElements')
 visit_sites=[]
 for a in range(child_visit,child_visit+child_visit_size-12,4):
  if word(a)&0xffc003ff!=0x9100001e or word(a+4)!=0xf87e7abe or word(a+8)!=0xd63f03c0:continue
  if word(a-4)==0xd34c7c00:visit_sites.append(a)
 if len(visit_sites)!=1:raise ContractError('Element.visitChildren dispatch relation changed')
 visit_slot=word(visit_sites[0])>>10&4095
 wrapper_reader,wrapper_reader_size=method('_GlassImageFilter._toNativeImageFilter')
 wrapper_sites=[a for a in range(wrapper_reader,wrapper_reader+wrapper_reader_size-4,4)
                if word(a)&0xffe0001f==0xd2800011 and word(a+4)==0xb8716820]
 if len(wrapper_sites)!=1:raise ContractError('Glass filter native wrapper field changed')
 wrapper_field=word(wrapper_sites[0])>>5&65535
 def allocation_tag(target):
  lo,hi=word(target),word(target+4)
  if lo&0xffe0001f!=0xd2800002 or hi&0xffe0001f!=0xf2a00002:raise ContractError('allocator tag ABI changed')
  return (((lo>>5)&65535)|(((hi>>5)&65535)<<16))>>12
 allocs=[dst for a,dst in e.calls(ctor,initializers[0][0]-ctor) if word(dst)&0xffe0001f==0xd2800002 and word(dst+4)&0xffe0001f==0xf2a00002]
 if len(allocs)!=1:raise ContractError('glass filter allocation ambiguous')
 glass_alloc=allocs[0];glass_cid=allocation_tag(glass_alloc)
 backdrop_allocs=[dst for a,dst in e.calls(generic_build,builders[0][1]) if word(a+4)==0xaa0003e1 and word(a+12)==0xb800f020]
 if len(backdrop_allocs)!=1:raise ContractError('BackdropFilter ownership store changed')
 backdrop_alloc=backdrop_allocs[0];backdrop_cid=allocation_tag(backdrop_alloc)
 child_contracts=[]
 for name in ['RootElement.visitChildren','SingleChildRenderObjectElement.visitChildren','_SliverPersistentHeaderElement.visitChildren']:
  pc,sz=method(name);w=word(pc+16)
  if sz!=64 or w&0xffe00fff!=0xb8400022:raise ContractError('single child layout changed')
  child_contracts.append((pc,1,(w>>12)&511,0))
 for name,kind,off,extra in [('MultiChildRenderObjectElement.visitChildren',2,67,0),('StackListElement.visitChildren',3,71,0),('SliverMultiBoxAdaptorElement.visitChildren',3,71,0),('_MultiChildComponentElement.visitChildren',2,59,0),('_OverlayPortalElement.visitChildren',1,67,71)]:
  pc,sz=method(name);child_contracts.append((pc,kind,off,extra))
 # Framework leaf visitor can be shared across multiple leaf Element classes.
 for name,pc,sz,_ in symbols:
  if name.endswith('Element.visitChildren') and sz<=12 and word(pc)==0xaa1603e0 and word(pc+4)==0xd65f03c0:child_contracts.append((pc,0,0,0))
 sliver,ss=method('SliverMultiBoxAdaptorWidget.createElement')
 sliver_ctor=e.calls(sliver,ss)[-1][1]
 map_alloc=e.calls(sliver_ctor,0x100)[0][1]
 lo,hi=word(map_alloc),word(map_alloc+4)
 if lo&0xffe0001f!=0xd2800002 or hi&0xffe0001f!=0xf2a00002:raise ContractError('child map allocation changed')
 mapcid=(((lo>>5)&65535)|(((hi>>5)&65535)<<16))>>12
 wrapper_alloc=ncalls[0][1];lo,hi=word(wrapper_alloc),word(wrapper_alloc+4)
 wrappercid=(((lo>>5)&65535)|(((hi>>5)&65535)<<16))>>12
 checks={}
 for pc in [sliver,sliver_ctor,map_alloc,wrapper_alloc,gspillpc,dspillpc,generic_build,dock_build,state_build,glass_alloc,backdrop_alloc,child_visit,wrapper_reader]:checks[pc]=list(data[e.file_offset(pc,24):e.file_offset(pc,24)+24])
 for name,required in [('_SplayTreeIterator.moveNext',[35]),('_SplayTreeValueIterator.moveNext',[23]),('SplayTreeMap.values',[7]),('_SplayTree._splayMin',[15])]:
  pc,size=method(name);checks[pc]=list(data[e.file_offset(pc,24):e.file_offset(pc,24)+24])
  for field in required:
   loads=[a for a in range(pc,pc+size,4) if word(a)&0xffe00c00==0xb8400000 and ((word(a)>>12)&511)==field]
   if not loads:raise ContractError('native child collection field changed')
   for a in loads:checks[a]=list(data[e.file_offset(a,24):e.file_offset(a,24)+24])
 for pc in list(entries.values())+[fa,sa,ancestor,frame,native,initializer,initializers[0][0]]+[r[0] for r in child_contracts]:
  checks[pc]=list(data[e.file_offset(pc,24):e.file_offset(pc,24)+24])
 return dict(sourceSha256=hashlib.sha256(data).hexdigest(),entries=entries,folderCid=folder,searchCid=search,statefulCid=candidates[0],mapCid=mapcid,wrapperCid=wrappercid,glassCid=glass_cid,backdropCid=backdrop_cid,stateBuildSlot=slots[0],childVisitSlot=visit_slot,glassWrapperField=wrapper_field,genericBuild=generic_build,dockBuild=dock_build,genericSpill=generic_spill,dockSpill=dock_spill,primitiveOffsets=primitive,childContracts=sorted(set(child_contracts)),checks=checks)

def header(r):
 out=['#pragma once','#include <stdint.h>']
 for k,v in r['entries'].items():out.append(f'static constexpr uintptr_t k{k}=0x{v:x};')
 for k in ['folderCid','searchCid','statefulCid','mapCid','wrapperCid','stateBuildSlot','childVisitSlot','glassWrapperField','genericBuild','dockBuild','glassCid','backdropCid']:out.append(f'static constexpr unsigned k{k}={r[k]};')
 out.append('static constexpr unsigned kPrimitiveOffsets[]={'+','.join(map(str,r['primitiveOffsets']))+'};')
 out.append('struct ChildContract {uintptr_t pc;unsigned kind,offset,extra;};')
 out.append('static constexpr ChildContract kChildContracts[]={'+','.join('{0x%x,%d,%d,%d}'%tuple(v) for v in r['childContracts'])+'};')
 out.append('struct RoleCheck {uintptr_t pc;unsigned char bytes[24];};')
 out.append('static constexpr RoleCheck kRoleChecks[]={'+','.join('{0x%x,{'%int(k)+','.join(map(str,v))+'}}' for k,v in r['checks'].items())+'};')
 return '\n'.join(out)+'\n'
if __name__=='__main__':
 p=argparse.ArgumentParser();p.add_argument('elf',type=Path);p.add_argument('out',type=Path);a=p.parse_args()
 r=resolve(a.elf.read_bytes());a.out.write_text(header(r),encoding='utf-8');a.out.with_suffix('.inc').write_text(f'.equ ROLE_GENERIC_SPILL, {r["genericSpill"]}\n.equ ROLE_DOCK_SPILL, {r["dockSpill"]}\n');a.out.with_suffix('.json').write_text(json.dumps(r,indent=2),encoding='utf-8')
