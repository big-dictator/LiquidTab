"""Resolve the launcher's own MAML clock predicate and typed controller path."""
from pathlib import Path
import lzma,struct,json,sys
from resolve_contract import Elf,unique,ContractError
ANCHORS=['MamlWidgetUtils.isClock','MamlWidgetUtils.clockMamls','ScrollAwareMamlWidget.createState','_ScrollAwareMamlWidgetState.didUpdateWidget','_ScrollAwareMamlWidgetState.mamlTitle','_ScrollAwareMamlWidgetState._attachController','WidgetControllerLifecycle._registerMamlController']
def resolve(data,symbols=None):
 e=Elf(data)
 if symbols is None:symbols=Elf(lzma.decompress(e.section_bytes(e.sections['.gnu_debugdata']))).symbols()
 def method(n):return unique(symbols,n)[1:3]
 def w(p):return struct.unpack_from('<I',data,e.file_offset(p,4))[0]
 checks=set()
 def field(pc,expected):
  if w(pc)&0xffe00fff!=expected:raise ContractError('typed MAML field changed')
  checks.add(pc);return(w(pc)>>12)&511
 p,n=method('ScrollAwareMamlWidget.createState');calls=[c for c in e.calls(p,n)if w(c[1])&0xffe0001f==0xd2800002 and w(c[1]+4)&0xffe0001f==0xf2a00002]
 if len(calls)!=1:raise ContractError('MAML state allocator ambiguous')
 a=calls[0][1];lo,hi=w(a),w(a+4)
 if lo&0xffe0001f!=0xd2800002 or hi&0xffe0001f!=0xf2a00002:raise ContractError('MAML allocator tags changed')
 state=((((lo>>5)&65535)|(((hi>>5)&65535)<<16))>>12)&0xfffff;checks.add(a)
 p,n=method('_ScrollAwareMamlWidgetState.didUpdateWidget');types=[a for a in range(p,p+n-4,4)if w(a)&0xffe0001f==0xd2800011 and w(a+4)==0xeb11009f]
 if len(types)!=1:raise ContractError('MAML widget type ambiguous')
 widget=w(types[0])>>5&65535;checks.add(types[0])
 # The typed widget owns its MamlWidgetInfoModel directly. Independently
 # verify the title consumer and native controller-registration producer.
 p,n=method('_ScrollAwareMamlWidgetState.mamlTitle')
 model=field(p+16,0xb8400041)
 p,n=method('_ScrollAwareMamlWidgetState._attachController');register,rs=method('WidgetControllerLifecycle._registerMamlController')
 matches=[at for at,target in e.calls(p,n)if target==register]
 if len(matches)!=1:raise ContractError('MAML model registration ambiguous')
 at=matches[0]
 loads=[a for a in range(at-96,at,4)if w(a)&0xffe00fff==0xb8400025 and w(a+4)==0x8b1c80a5]
 if len(loads)!=1 or (w(loads[0])>>12&511)!=model or w(at-12)!=0xaa0503e1:raise ContractError('MAML widget model producer/consumer disagree')
 checks.update([loads[0],at-12])
 p,n=method('MamlWidgetUtils.isClock');ids=[a for a in range(p,p+n-4,4)if w(a)&0xffe0001f==0xd2800011 and w(a+4)in (0xb8716802,0xb8716801)]
 if len(ids)!=2:raise ContractError('native clock predicate fields changed')
 id_field=w(ids[0])>>5&65535;uri_field=w(ids[1])>>5&65535;checks.update(ids)
 def pool(pc,reg):
  a,b=w(pc),w(pc+4)
  if a&0xffc003ff!=0x91400360|reg or b&0xffc003ff!=(0xf9400000|(reg<<5)|reg):raise ContractError('native clock literal pool load changed')
  checks.add(pc);return ((a>>10)&4095)*4096+((b>>10)&4095)*8
 keyword_sites=[a for a in range(ids[1],p+n-8,4)if w(a)&0xffc003ff==0x91400370 and w(a+8)==0xa90005f0]
 if len(keyword_sites)!=1:raise ContractError('clock URI predicate token ambiguous')
 keyword=pool(keyword_sites[0],16)
 p,n=method('MamlWidgetUtils.clockMamls');tokens=[];targets=[]
 for at,target in e.calls(p,n):
  if w(at-8)&0xffc003ff==0x91400362:
   tokens.append(pool(at-8,2));targets.append(target)
 if not 1<=len(tokens)<=32 or len(set(targets))!=1:raise ContractError('clock ID set literal producer changed')
 checks.add(p)
 return dict(state_cid=state,widget_cid=widget,widget_model_field=model,id_field=id_field,uri_field=uri_field,keyword_pool=keyword,id_pools=tokens,checks=[(a,data[e.file_offset(a,24):e.file_offset(a,24)+24].hex())for a in sorted(checks)])
def header(r):
 h='#pragma once\n#include <stdint.h>\n'
 for k,v in r.items():
  if isinstance(v,int):h+=f'static constexpr unsigned kMamlClock_{k}={v};\n'
 h+='static constexpr unsigned kMamlClockIdPools[]={'+','.join(map(str,r['id_pools']))+'};\nstruct MamlClockCheck {uintptr_t pc;unsigned char bytes[24];};\nstatic constexpr MamlClockCheck kMamlClockChecks[]={\n'
 for a,b in r['checks']:h+='{'+str(a)+',{'+','.join(str(x)for x in bytes.fromhex(b))+'}},\n'
 return h+'};\n'
if __name__=='__main__':
 r=resolve(Path(sys.argv[1]).read_bytes());Path(sys.argv[2]).write_text(header(r),encoding='utf-8');print(json.dumps(r,indent=2))
