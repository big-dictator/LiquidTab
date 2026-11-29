"""Bind the built-in clock background through its actual producer and owners."""
from pathlib import Path
import lzma,struct,sys,json
from resolve_contract import Elf,unique,ContractError

ANCHORS=['GadgetClock.createState','_GadgetClock.didUpdateWidget','WidgetGadgetBuilder.build','GadgetWidgetContainer.buildWidget','GadgetGetxController.getResizeScale']
def resolve(data,symbols=None):
 e=Elf(data)
 if symbols is None:symbols=Elf(lzma.decompress(e.section_bytes(e.sections['.gnu_debugdata']))).symbols()
 def method(name):return unique(symbols,name)[1:3]
 def w(pc):return struct.unpack_from('<I',data,e.file_offset(pc,4))[0]
 def tag(pc):
  a,b,c=w(pc),w(pc+4),w(pc+8)
  if a&0xffe0001f!=0xd2800002 or b&0xffe0001f!=0xf2a00002 or c>>26!=5:return None
  return ((((a>>5)&65535)|(((b>>5)&65535)<<16))>>12)&0xfffff
 checks=set()
 p,n=method('GadgetClock.createState');creators=[(a,t,tag(t))for a,t in e.calls(p,n)if tag(t)is not None]
 if len(creators)!=1:raise ContractError('clock state allocator ambiguous')
 state=creators[0][2];checks.add(creators[0][1])
 p,n=method('_GadgetClock.didUpdateWidget');types=[(a,w(a)>>5&65535)for a in range(p,p+n-4,4)if w(a)&0xffe0001f==0xd2800011 and w(a+4)==0xeb11009f]
 if len(types)!=1:raise ContractError('clock widget type check ambiguous')
 clock_widget=types[0][1];checks.add(types[0][0])
 build,bs=method('GadgetWidgetContainer.buildWidget');alloc=[(a,t)for a,t in e.calls(build,bs)if tag(t)==clock_widget]
 if len(alloc)!=1:raise ContractError('clock must have one typed container producer')
 clock_alloc=alloc[0][0];checks.add(alloc[0][1])
 # Verify the same native model field feeds its clock discriminator and the
 # clock child's constructor. All numeric discriminator values are derived.
 prefix=[w(build+i*4)for i in range(14)]
 if prefix[5]&0xffe00fff!=0xb8400003 or prefix[8]&0xffe0001f!=0xd2800011 or prefix[9]!=0xb8716861 or prefix[11]!=0x93417c22:raise ContractError('clock container model/discriminator relationship changed')
 model=(prefix[5]>>12)&511;field=(prefix[8]>>5)&65535
 switch=build+56;v=[w(switch+i*4)for i in range(13)]
 if any(v[i]&0xffc003ff!=0xf100005f for i in [0,2,4,10])or v[6]&0xffc003ff!=0x7100003f:raise ContractError('clock discriminator switch changed')
 def branch(pc):
  ins=w(pc);imm=(ins>>5)&0x7ffff;imm-=1<<19 if imm&(1<<18)else 0;return pc+imm*4
 clock_arm=switch+56
 if (v[1]&15,v[3]&15,v[5]&15,v[7]&15,v[11]&15)!=(12,12,12,0,10)or branch(switch+12)!=clock_arm or branch(switch+28)!=clock_arm or branch(switch+44)!=clock_arm:raise ContractError('clock discriminator arms disagree')
 high=(v[0]>>10)&4095;middle=(v[2]>>10)&4095;low=(v[4]>>10)&4095;exact=((v[6]>>10)&4095)//2
 if exact!=low or (v[6]>>10&4095)%2 or (v[10]>>10&4095)!=middle or not low<middle<=high:raise ContractError('clock type set is not the native clock arm')
 if w(clock_arm)&0xffe00fff!=0xb8400004 or w(clock_alloc+12)&0xffe00fff!=0xb8000020:raise ContractError('clock child model constructor changed')
 resize,_=method('GadgetGetxController.getResizeScale')
 if sum(t==resize for a,t in e.calls(clock_arm,clock_alloc-clock_arm))!=1:raise ContractError('clock sizing producer missing')
 checks.update([build,switch,clock_arm,clock_alloc+4])
 builder,bn=method('WidgetGadgetBuilder.build');containers=[]
 for pc,target in e.calls(builder,bn):
  cid=tag(target)
  if cid is None or w(pc+4)!=0xaa0003e1:continue
  following=[c for c in e.calls(pc+4,48)if tag(c[1])is None]
  if len(following)!=1:continue
  constructor=following[0][1]
  stores=[a for a in range(constructor,constructor+0x70,4)if w(a)&0xffe00fff==0xb80000a0 and (w(a)>>12&511)==model]
  if len(stores)==1:containers.append((cid,target,stores[0],pc+4))
 if len(containers)!=1:raise ContractError('typed gadget container allocation ambiguous')
 container,allocator,store,site=containers[0];checks.update([allocator,store,site])
 return dict(state_cid=state,widget_cid=clock_widget,container_cid=container,model_field=model,type_field=field,clock_type_exact=exact,clock_type_min=middle,clock_type_max=high,
  checks=[(pc,data[e.file_offset(pc,24):e.file_offset(pc,24)+24].hex())for pc in sorted(checks)])

def header(r):
 h='#pragma once\n#include <stdint.h>\n'
 for k,v in r.items():
  if k!='checks':h+=f'static constexpr unsigned kClock_{k}={v};\n'
 h+='struct ClockOwnerCheck {uintptr_t pc;unsigned char bytes[24];};\nstatic constexpr ClockOwnerCheck kClockOwnerChecks[]={\n'
 for pc,body in r['checks']:h+='{'+str(pc)+',{'+','.join(str(v)for v in bytes.fromhex(body))+'}},\n'
 return h+'};\n'
if __name__=='__main__':
 r=resolve(Path(sys.argv[1]).read_bytes());Path(sys.argv[2]).write_text(header(r),encoding='utf-8');print(json.dumps(r,indent=2))
