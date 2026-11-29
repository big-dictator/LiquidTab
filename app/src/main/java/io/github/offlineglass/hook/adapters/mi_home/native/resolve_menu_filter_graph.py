"""Menu filter graph ABI resolved from semantic equality and lazy-native conversion."""
import lzma,struct
from resolve_contract import Elf,unique,ContractError
def resolve(data,symbols=None):
 e=Elf(data)
 if symbols is None:symbols=Elf(lzma.decompress(e.section_bytes(e.sections['.gnu_debugdata']))).symbols()
 def word(pc):return struct.unpack_from('<I',data,e.file_offset(pc,4))[0]
 def method(name):
  _,pc,size,_=unique(symbols,name);return pc,size
 def cid(name):
  pc,size=method(name);hits=[]
  for a in range(pc,pc+size-4,4):
   w=word(a)
   if w&0xffe0001f==0xd2800011 and word(a+4)&0xffe0fc1f==0xeb00001f:hits.append((w>>5)&65535)
  if len(hits)!=1:raise ContractError('filter CID equality contract ambiguous')
  return hits[0]
 gaussian=cid('_GaussianBlurImageFilter.==');color=cid('ColorFilter.==');compose=cid('_ComposeImageFilter.==')
 pc,size=method('_GaussianBlurImageFilter.==');double_fields=sorted({(word(a)>>12)&511 for a in range(pc,pc+size,4) if word(a)&0xffe00fe0==0xfc400020})
 if len(double_fields)<8 or not {7,15}<=set(double_fields):raise ContractError('Gaussian primitive equality fields missing')
 pc,size=method('_ComposeImageFilter.nativeFilter')
 # Return join must preserve the wrapper x0 and source at the caller's fp+16.
 exits=[a for a in range(pc,pc+size-8,4) if word(a)==0xaa1d03ef and word(a+4)==0xa8c179fd and word(a+8)==0xd65f03c0]
 if len(exits)!=1 or len(e.calls(pc,size))!=2:raise ContractError('Compose lazy native return ABI changed')
 pc,size=method('Color.withValues');colors=[]
 for _,target in e.calls(pc,size):
  lo,hi=word(target),word(target+4)
  if lo&0xffe0001f==0xd2800002 and hi&0xffe0001f==0xf2a00002:colors.append((((lo>>5)&65535)|(((hi>>5)&65535)<<16))>>12)
 if len(colors)!=1:raise ContractError('UI Color allocation contract ambiguous')
 return {'ui_color_cid':colors[0],'compose_cid':compose,'gaussian_cid':gaussian,'color_cid':color,'gaussian_double_fields':double_fields,'compose_ready':exits[0]}
