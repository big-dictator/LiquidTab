"""Build-time evidence -> semantic runtime contracts, never a device/version map.

Legacy numeric addresses are consumed only here to recover the accepted semantic
owner and instruction/field/call contract. Deployed descriptors contain no old
addresses. Each real engine is resolved independently before any hook is loaded.
"""
from pathlib import Path
import re,sys,lzma,json,struct,collections
N=Path(__file__).resolve().parents[1]; P=N/'payload'; I=Path(__file__).resolve().parent
sys.path.insert(0,str(N));from resolve_contract import Elf
SOURCES=[N/'semantics_provider.cpp']+[P/s for s in ['cold_code_guard_settings_v33.cpp','shell_bootstrap_v3.cpp','material_roles_v59.cpp','kyant_bridge_v163.cpp']]
TABLES={'kGuardChecks','kNativeChecks','kWallpaperChecks','kWidgetFilterSpaceChecks','kWidgetStageChecks','kWidgetImageChecks','kWidgetSnapshotChecks','kMenuBlurAbiChecks','kMenuContinuousChecks'}
NUMBER=r'(?:0x[0-9a-fA-F]+|[0-9]+)'
# These checks are used only by optional menu reveal, wallpaper input,
# texture mapping and widget image capture. The runtime stage remains required.
OPTIONAL_TABLES={'kWidgetFilterSpaceChecks','kWidgetImageChecks','kWidgetSnapshotChecks','kMenuBlurAbiChecks'}
OPTIONAL_ROLES={
 'kNativeMenuBlurMake','kNativeClassicEquals','kEngineGetLocalCoverage',
 'kEngineInitCompose','kVtBlurFilter','kVtBlurRect','kVtClassicBlurRect','kVtComposeFilter',
 'kEngineConsumeBackdrop','kEngineMakeTextureInput',
 'kWidgetSnapshot_call','kWidgetSnapshot_target','kWidgetSnapshot_continuation',
 'kWidgetImage_draw','kWidgetImage_canvas_vtable','kWidgetImage_image_vtable',
 'kWidgetImage_wrapper_vtable','kWidgetImage_gpu_vtable','kWidgetImage_gpu_size',
 'kWidgetImage_impeller_vtable','kWidgetImage_impeller_size',
}
def canonical(name):return re.sub(r'\d+\$_\d+','{lambda}',name)
def symbols(e):return [(canonical(n),a,z,k)for n,a,z,k in Elf(lzma.decompress(e.section_bytes(e.sections['.gnu_debugdata']))).symbols()]
def mask(w,prev=0):
 if w&0x7c000000==0x14000000:return 0xfc000000
 if w&0xff000010==0x54000000:return 0xff00001f
 if w&0x7e000000==0x34000000:return 0xff00001f
 if w&0x7e000000==0x36000000:return 0xfff8001f
 if w&0x1f000000==0x10000000:return 0x9f00001f
 if w&0x3b000000==0x18000000:return 0xff00001f
 if prev&0x9f000000==0x90000000 and (prev&31)==((w>>5)&31) and (w&0x7f000000==0x11000000 or w&0x3b000000==0x39000000):return 0xffc003ff
 return 0xffffffff
def branch(w,pc):
 if w&0x7c000000!=0x14000000:return None
 n=w&0x3ffffff;n=n-(1<<26)if n&(1<<25)else n
 return pc+n*4
def owner(ss,pc):
 matches=[s for s in ss if s[2] and s[1]<=pc<s[1]+s[2]]
 return min(matches,key=lambda s:(s[2],s[0]))if matches else None
def needed():
 names=set();raw=set();headers={};sizes={}
 for p in SOURCES:
  s=p.read_text();names.update(re.findall(r'engine\s*\+\s*(k\w+)',s));names.update(re.findall(r'&engine\s*,\s*(k\w+)',s))
  raw.update(int(n,0)for n in re.findall(r'engine\s*\+\s*('+NUMBER+r')\b',s))
 for p in P.glob('*.h'):
  s=p.read_text();headers[p.name]=s
  for table in TABLES:
   m=re.search(r'\b'+table+r'\s*\[\]\s*=\s*\{(.*?)\n\};',s,re.S)
   if m:
    for row in re.finditer(r'^\s*\{\s*('+NUMBER+r')\s*,\s*(?:([0-9]+)\s*,)?\{',m[1],re.M):
     pc=int(row[1],0);raw.add(pc);size=int(row[2])if row[2]else (4 if table=='kWidgetFilterSpaceChecks'else 24);sizes[pc]=max(sizes.get(pc,0),size)
 constants={}
 for s in headers.values():
  for name,value in re.findall(r'\b(k\w+)\s*=\s*('+NUMBER+r')\s*[;,]',s):
   if name in names:
    value=int(value,0)
    if name in constants:assert constants[name]==value,(name,constants[name],value)
    constants[name]=value
 assert names<=constants.keys(),names-constants.keys()
 raw.update(constants.values());return raw,constants,headers,sizes
def create(baseline):
 e=Elf(Path(baseline).read_bytes());ss=symbols(e);raw,names,_,sizes=needed();rows=[];removed=[]
 for pc in sorted(raw):
  o=owner(ss,pc);assert o,hex(pc)
  name,start,size,kind=o
  assert len({s[1]for s in ss if s[0]==name})==1,name
  label='/'.join(sorted(k for k,v in names.items()if v==pc))or name+'@verified-structure'
  # clipRoundRect's old complete control-flow block isn't an object ABI.
  # Curve ownership is instead proven by its separately required rect/radii/
  # source getters and vtable sizes below. This block is never hooked/called.
  if 'DlDispatcherBase13clipRoundRect' in name and not any(v==pc for v in names.values()):
   removed.append({'pc':pc,'semantic':name,'reason':'replace redundant native control-flow probe with required geometry getter/vtable ABI contracts'});continue
  r={'role':label,'semantic':name,'kind':kind,'symbol_size':size,'offset':pc-start,'entry':pc==start,'validation':int('RuntimeEffectContents14RegisterShader' in name),'field_scale':-1,'words':[],'masks':[],'calls':[]}
  if kind==2:
   begin=pc;end=min(start+size,pc+max(24,sizes.get(pc,24)));assert begin%4==end%4==0
   r['target_in_window']=pc-begin;r['offset']=0
   data=e.data[e.file_offset(begin,end-begin):e.file_offset(begin,end-begin)+end-begin]
   words=struct.unpack('<'+'I'*(len(data)//4),data);prev=0
   for i,w in enumerate(words):
    m=mask(w,prev)
    # Only the Shell owner-observer entry: its first instruction is replayed,
    # x0 is captured BEFORE the native method adjusts its private field base.
    # No module consumer reads that field or its immediate.
    if ('Shell20OnAnimatorBeginFrame' in name)and w&0xffc003ff==0x91000000:m=0xffc003ff
    r['words'].append(w);r['masks'].append(m);prev=w
    target=branch(w,begin+i*4)
    if target is not None:
     callee=owner(ss,target)
     if callee and callee[3]==2:r['calls'].append({'word':i,'semantic':callee[0],'offset':target-callee[1]})
   assert len(words)>=1
  else:assert kind==1 and pc-start<size,(label,kind)
  rows.append((pc,r))
 field_rows={}
 # The module directly reads these native Canvas fields. Resolve their actual
 # offsets from the owning native store, rather than carrying a phone's layout.
 for field,method,old,rn,rt,scale,load in [('kNativeMaterialRect','kEngineClipGeometry',832,0,0,4,False),('kNativeMaterialHasShape','kEngineSaveLayer',849,19,31,0,False),('kNativeMaterialHasShapeRead','kEngineHyperMaterial',849,19,8,0,True)]:
  name,start,size,kind=owner(ss,names[method]);locations=[]
  for pc in range(start,start+size,4):
   at=e.file_offset(pc,4);w=struct.unpack_from('<I',e.data,at)[0]
   if w&0x3b400000==(0x39400000 if load else 0x39000000)and (w&31)==rt and (w>>5)&31==rn and ((w>>10)&4095)<<scale==old:locations.append(pc)
  assert locations and(load or len(locations)==1),(field,locations)
  pc=locations[0];data=e.data[e.file_offset(pc,24):e.file_offset(pc,24)+24];words=list(struct.unpack('<6I',data));masks=[mask(w,words[i-1]if i else 0)for i,w in enumerate(words)];masks[0]&=0xffc003ff
  r={'role':field,'semantic':name,'kind':2,'symbol_size':size,'offset':0,'entry':False,'validation':0,'field_scale':scale,'target_in_window':0,'words':words,'masks':masks,'calls':[]}
  if not load:field_rows[field]=len(rows)
  rows.append((None,r))
 # Source evidence is kept separately; runtime header has no historical PCs.
 (I/'engine_contracts.json').write_text(json.dumps({'schema':1,'rows':[r for _,r in rows]},indent=2)+'\n')
 (I/'engine_rewrite_evidence.json').write_text(json.dumps({str(pc):i for i,(pc,_)in enumerate(rows)if pc is not None},indent=2)+'\n')
 (I/'engine_field_roles.json').write_text(json.dumps(field_rows,indent=2)+'\n')
 (I/'engine_removed_probe_evidence.json').write_text(json.dumps(removed,indent=2)+'\n')
 return rows
def candidates(e,ss,r):
 target=[s for s in ss if s[0]==r['semantic']and s[2]>0]
 if len(target)!=1:return []
 name,start,size,kind=target[0]
 if kind!=r['kind']:return []
 if kind==1:return [start+r['offset']]if size==r['symbol_size']else[]
 byname=collections.defaultdict(list)
 for s in ss:byname[s[0]].append(s)
 result=[];n=len(r['words'])*4
 for pc in ([start]if r.get('entry')else range(start,start+size-n+1,4)):
  at=e.file_offset(pc,n);words=struct.unpack('<'+'I'*(n//4),e.data[at:at+n]);prev=0
  if any((a&m)!=(b&m)for a,b,m in zip(words,r['words'],r['masks'])):continue
  ok=True
  for c in r['calls']:
   callee=byname[c['semantic']]
   if len(callee)!=1 or branch(words[c['word']],pc+c['word']*4)!=callee[0][1]+c['offset']:ok=False;break
  if ok:result.append(((words[0]>>10)&4095)<<r['field_scale']if r.get('field_scale',-1)>=0 else pc+r['target_in_window'])
 return [start]if r.get('validation')and result else result
def optional_contracts(rows):
 mapping={int(k):v for k,v in json.loads((I/'engine_rewrite_evidence.json').read_text()).items()}
 optional={i for i,row in enumerate(rows) if row['role'] in OPTIONAL_ROLES}
 assert {rows[i]['role'] for i in optional}==OPTIONAL_ROLES
 for header in sorted(P.glob('*.h')):
  source=header.read_text()
  for table in OPTIONAL_TABLES:
   match=re.search(r'\b'+table+r'\s*\[\]\s*=\s*\{(.*?)\n\};',source,re.S)
   if match:
    optional.update(mapping[int(pc,0)] for pc in re.findall(r'^\s*\{\s*('+NUMBER+r')\s*,',match[1],re.M))
 return optional

def emit():
 rows=json.loads((I/'engine_contracts.json').read_text())['rows'];optional=optional_contracts(rows)
 lines=['#pragma once','struct EngineCall{unsigned word;const char*semantic;unsigned offset;};','struct EngineContract{const char*role;const char*semantic;unsigned kind,symbol_size,offset,target_in_window,count;const uint32_t*words;const uint32_t*masks;unsigned calls;const EngineCall*relations;bool entry,validation;int field_scale;bool optional;};']
 for i,r in enumerate(rows):
  if not r['words']:continue
  lines+=['static const uint32_t engine_words_%d[]={%s};'%(i,','.join(hex(w)for w in r['words'])),'static const uint32_t engine_masks_%d[]={%s};'%(i,','.join(hex(w)for w in r['masks']))]
  if r['calls']:lines+=['static const EngineCall engine_calls_%d[]={%s};'%(i,','.join('{%d,%s,%d}'%(c['word'],json.dumps(c['semantic']),c['offset'])for c in r['calls']))]
 lines+=['static const EngineContract engine_contracts[]={']
 for i,r in enumerate(rows):
  n=len(r['words']);calls=len(r['calls']);lines+=['{%s,%s,%d,%d,%d,%d,%d,%s,%s,%d,%s,%s,%s,%d,%s},'%(json.dumps(r['role']),json.dumps(r['semantic']),r['kind'],r['symbol_size'],r['offset'],r.get('target_in_window',0),n,'engine_words_'+str(i)if n else'nullptr','engine_masks_'+str(i)if n else'nullptr',calls,'engine_calls_'+str(i)if calls else'nullptr',str(r['entry']).lower(),str(bool(r['validation'])).lower(),r['field_scale'],str(i in optional).lower())]
 lines+=['};','static constexpr unsigned home_engine_contract_count=sizeof(engine_contracts)/sizeof(engine_contracts[0]);'];(I/'engine_contract.generated.h').write_text('\n'.join(lines)+'\n')
if __name__=='__main__':
 rows=create(sys.argv[1]);emit();print('contracts',len(rows))
 for path in sys.argv[1:]:
  e=Elf(Path(path).read_bytes());ss=symbols(e);fail=[]
  for _,r in rows:
   c=candidates(e,ss,r)
   if len(c)!=1:fail.append((r['role'],r['semantic'],len(c)))
  print(Path(path).name,'resolved',len(rows)-len(fail),'failed',len(fail));print(*fail,sep='\n')

