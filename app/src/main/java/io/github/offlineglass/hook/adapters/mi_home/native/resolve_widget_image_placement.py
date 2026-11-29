"""Observe the native deferred-image destination after actual layer transforms."""
from pathlib import Path
import lzma,struct,sys,json
from resolve_contract import Elf,unique,ContractError
ANCHORS=['_ZN8impeller16DlDispatcherBase13drawImageRectE5sk_spIN7flutter7DlImageEERKNS_5TRectIfEES8_NS2_15DlImageSamplingEbNS2_19DlSrcRectConstraintE','_ZN8impeller18CanvasDlDispatcher9GetCanvasEv','_ZTVN8impeller18CanvasDlDispatcherE','_ZNK7flutter26DlDeferredImageGPUImpeller7GetSizeEv','_ZNK7flutter26DlDeferredImageGPUImpeller16impeller_textureEv','_ZTVN7flutter26DlDeferredImageGPUImpellerE','_ZTVN7flutter26DlDeferredImageGPUImpeller12ImageWrapperE','_ZTVN7flutter10DlImageGPUE','_ZNK7flutter10DlImageGPU7GetSizeEv']
ANCHORS+=['_ZTVN8impeller15DlImageImpellerE','_ZNK8impeller15DlImageImpeller7GetSizeEv','_ZNK8impeller15DlImageImpeller16impeller_textureEv']
ANCHORS+=['_ZN8impeller18CanvasDlDispatcherC2ERNS_14ContentContextERNS_12RenderTargetEbbNS_9BlendModeENS_5TRectIiEE','_ZN8impeller6Canvas15SetupRenderPassEv']
def resolve(data,symbols=None):
 e=Elf(data)
 if symbols is None:symbols=Elf(lzma.decompress(e.section_bytes(e.sections['.gnu_debugdata']))).symbols()
 def method(n):return unique(symbols,n)[1:3]
 def w(a):return struct.unpack_from('<I',data,e.file_offset(a,4))[0]
 draw,size=method(ANCHORS[0]);getter,n=method(ANCHORS[1]);vt,_=method(ANCHORS[2]);gs,gn=method(ANCHORS[3]);texture,tn=method(ANCHORS[4]);image,_=method(ANCHORS[5]);wrapper,_=method(ANCHORS[6])
 if n!=8 or w(getter)&0xffc003ff!=0x91000000 or w(getter+4)!=0xd65f03c0:raise ContractError('native canvas unique_ptr getter changed')
 field=w(getter)>>10&4095
 ctor,cn=method(ANCHORS[12]);setup,_=method(ANCHORS[13]);calls=[a for a,t in e.calls(ctor,cn)if t==setup]
 if len(calls)!=1 or w(calls[0]-4)&0xffc003ff!=0x91000280 or w(calls[0]-4)>>10&4095!=field:raise ContractError('Canvas must be the inline object returned by GetCanvas')
 if w(draw)!=0x6db63bef or w(draw+68)!=0xf941d108 or w(draw+80)!=0xd63f0100 or w(draw+84)!=0xf9400001:raise ContractError('native image strong owner/canvas consumer changed')
 if w(gs)!=0xf9400808 or w(gs+8)!=0xf9400d00 or w(gs+12)!=0xd65f03c0 or w(texture)!=0xf940080a:raise ContractError('deferred image wrapper/size getter changed')
 checks=[]
 for a,n in [(draw,96),(getter,8),(gs,16),(texture,24)]:checks.append((a,data[e.file_offset(a,n):e.file_offset(a,n)+n].hex()))
 a=calls[0]-4;checks.append((a,data[e.file_offset(a,24):e.file_offset(a,24)+24].hex()))
 gpu,_=method(ANCHORS[7]);gpu_size,gsn=method(ANCHORS[8]);checks.append((gpu_size,data[e.file_offset(gpu_size,32):e.file_offset(gpu_size,32)+32].hex()))
 impeller,_=method(ANCHORS[9]);impeller_size,_=method(ANCHORS[10]);impeller_texture,_=method(ANCHORS[11])
 if w(impeller_texture)!=0xf9400c09 or w(impeller_texture+4)!=0x3dc00400 or w(impeller_size)!=0xf9400800:raise ContractError('Impeller image texture owner ABI changed')
 for a in [impeller_size,impeller_texture]:checks.append((a,data[e.file_offset(a,32):e.file_offset(a,32)+32].hex()))
 return dict(draw=draw,canvas_field=field,canvas_vtable=vt+16,image_vtable=image+16,wrapper_vtable=wrapper+16,gpu_vtable=gpu+16,gpu_size=gpu_size,impeller_vtable=impeller+16,impeller_size=impeller_size,checks=checks)
def header(r):
 h='#pragma once\n#include <stdint.h>\n'
 for k,v in r.items():
  if isinstance(v,int):h+=f'static constexpr uintptr_t kWidgetImage_{k}={v};\n'
 h+='struct WidgetImageCheck{uintptr_t pc;unsigned size;unsigned char bytes[96];};\nstatic constexpr WidgetImageCheck kWidgetImageChecks[]={\n'
 for a,b in r['checks']:h+='{'+str(a)+','+str(len(bytes.fromhex(b)))+',{'+','.join(str(x)for x in bytes.fromhex(b))+'}},\n'
 return h+'};\n'
if __name__=='__main__':
 r=resolve(Path(sys.argv[1]).read_bytes());Path(sys.argv[2]).write_text(header(r));print(json.dumps({k:v for k,v in r.items()if k!='checks'},indent=2))
