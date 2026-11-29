"""Resolve the menu-only native opacity distribution capability and its chain."""
from pathlib import Path
import struct,lzma,argparse,json
from resolve_contract import Elf,unique,ContractError
from resolve_menu_transition import resolve as transition
def resolve(data,symbols=None):
 e=Elf(data)
 if symbols is None:symbols=Elf(lzma.decompress(e.section_bytes(e.sections['.gnu_debugdata']))).symbols()
 def word(p):return struct.unpack_from('<I',data,e.file_offset(p,4))[0]
 def off(w):
  n=(w>>12)&511;return n-512 if n&256 else n
 def method(name):return unique(symbols,name)
 checks=[]
 def check(p):checks.append(dict(pc=p,bytes=data[e.file_offset(p,24):e.file_offset(p,24)+24].hex()))
 def setter(name):
  _,p,s,_=method(name);loads=[(a,off(word(a))) for a in range(p,p+s,4) if word(a)&0xffe00fff==0xb8400020]
  stores=[off(word(a)) for a in range(p,p+s,4) if word(a)&0xffe00fff==0xb8000022]
  if len(loads)!=1 or stores!=[loads[0][1]]:raise ContractError(name+': boolean field contract changed')
  check(p);return p,loads[0][1]
 render_setter,render_field=setter('RenderOpacity.forceDistributeFromLayer=')
 layer_setter,layer_field=setter('OpacityLayer.forceDistributeFromLayer=')
 _,update,us,_=method('Opacity.updateRenderObject')
 calls=[p for p,t in e.calls(update,us) if t==render_setter]
 if len(calls)!=1 or word(calls[0]-12)&0xffe00fff!=0xb8400002:raise ContractError('widget force-distribution consumer ambiguous')
 widget_field=off(word(calls[0]-12));check(calls[0]-12)
 _,create,cs,_=method('Opacity.createRenderObject')
 if sum(word(p)&0xffe00fff==0xb8400022 and off(word(p))==widget_field for p in range(create,create+cs,4))!=1:raise ContractError('create/update disagree on opacity route')
 check(create)
 _,compose,ns,_=method('RenderOpacity.updateCompositedLayer')
 calls=[p for p,t in e.calls(compose,ns) if t==layer_setter]
 if len(calls)!=1 or word(calls[0]-12)&0xffe00fff!=0xb8400002 or off(word(calls[0]-12))!=render_field:raise ContractError('render-to-layer route changed')
 check(calls[0]-12)
 _,scene,ss,_=method('OpacityLayer.addToScene');_,push,ps,_=method('_NativeSceneBuilder.pushOpacity')
 pushes=[p for p,t in e.calls(scene,ss) if t==push]
 if len(pushes)!=1:raise ContractError('opacity native scene route ambiguous')
 flags=[p for p in range(pushes[0]-32,pushes[0],4) if word(p)&0xffe00fff==0xb8400003 and off(word(p))==layer_field]
 limits=[p for p in range(scene,pushes[0],4) if word(p)&0xffc003ff==0xf100009f and (word(p)>>10)&4095==255]
 if len(flags)!=1 or len(limits)!=1:raise ContractError('alpha255 source transition/force flag changed')
 check(flags[0]);check(limits[0])
 _,ffi,_,_=method('_NativeSceneBuilder.__pushOpacity$Method$FfiNative')
 if sum(t==ffi for _,t in e.calls(push,ps))!=1:raise ContractError('force flag native handoff missing')
 check(push)
 base=transition(data,symbols);_,end,_,_=method('HyperDispersionShadow.Shadow_Regular')
 sites=[p for p in range(base['alpha'],end,4) if word(p)&0xffe00fff==0xb8000001 and off(word(p))==widget_field]
 if len(sites)!=1:raise ContractError('menu opacity flag store ambiguous')
 site=sites[0]
 if word(site-8)!=0x9100c2c1 or word(site-4)&0xffe00fff!=0xb8000001 or off(word(site-4))==widget_field:raise ContractError('menu-only opacity flag input changed')
 check(site)
 return dict(site=site,widget_field=widget_field,render_field=render_field,layer_field=layer_field,alpha_boundary=limits[0],checks=checks)
def header(r):
 out='#pragma once\nstatic constexpr uintptr_t kMenuOpacityForce='+hex(r['site'])+';\n'
 out+='struct MenuOpacityCheck{uintptr_t pc;unsigned char bytes[24];};\nstatic constexpr MenuOpacityCheck kMenuOpacityChecks[]={\n'
 for row in r['checks']:out+='{'+hex(row['pc'])+',{'+','.join(str(b) for b in bytes.fromhex(row['bytes']))+'}},\n'
 return out+'};\n'
if __name__=='__main__':
 p=argparse.ArgumentParser();p.add_argument('dart');p.add_argument('out');a=p.parse_args();r=resolve(Path(a.dart).read_bytes());Path(a.out).write_text(header(r),encoding='utf-8');print(json.dumps(r,indent=2))
