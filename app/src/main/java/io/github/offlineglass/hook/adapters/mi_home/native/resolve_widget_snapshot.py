"""Resolve the native image-capture call and its outgoing ABI, without app names."""
from pathlib import Path
import lzma,sys,json,struct
from resolve_contract import Elf,unique,ContractError
CALLER='_ZN7flutter12_GLOBAL__N_120DoMakeRasterSnapshotERK5sk_spINS_11DisplayListEEN8impeller5TSizeIiEEbbRKNSt3_fl12basic_stringIcNS9_11char_traitsIcEENS9_9allocatorIcEEEERKNS9_10shared_ptrINS6_11AiksContextEEE'
TARGET='_ZN8impeller20DisplayListToTextureERK5sk_spIN7flutter11DisplayListEENS_5TSizeIlEERNS_11AiksContextEbbbNSt3_fl17basic_string_viewIcNSA_11char_traitsIcEEEENS_12RenderTarget10ColorGamutERKNS_6MatrixES7_'
def resolve(data,symbols=None):
 e=Elf(data)
 if symbols is None:symbols=Elf(lzma.decompress(e.section_bytes(e.sections['.gnu_debugdata']))).symbols()
 _,caller,size,_=unique(symbols,CALLER);_,target,_,_=unique(symbols,TARGET)
 joins=[p for p,t in e.calls(caller,size)if t==target]
 if len(joins)!=1:raise ContractError('native snapshot texture submission ambiguous')
 pc=joins[0]
 def raw(at,n):o=e.file_offset(at,n);return data[o:o+n]
 # Stack slots0..47 carry string_view, gamut, matrix and trailing context. All
 # register/FP arguments and return registers must survive our scope wrapper.
 expected=(0xa9027fff,0xb90013fa,0xa90077fb)
 if struct.unpack('<3I',raw(pc-12,12))!=expected:raise ContractError('snapshot outgoing stack ABI changed')
 if struct.unpack('<I',raw(pc+4,4))[0]!=0xf94037f4:raise ContractError('native snapshot return consumer changed')
 return {'call':pc,'target':target,'continuation':pc+4,'stack_bytes':48,'checks':[{'pc':p,'bytes':raw(p,n).hex()}for p,n in [(pc-52,60),(target,24)]]}
def header(r):
 h='#pragma once\n#include <stdint.h>\n'
 for key in ['call','target','continuation','stack_bytes']:h+=f'static constexpr uintptr_t kWidgetSnapshot_{key}={r[key]};\n'
 h+='struct WidgetSnapshotCheck {uintptr_t pc;unsigned size;unsigned char bytes[60];};\nstatic constexpr WidgetSnapshotCheck kWidgetSnapshotChecks[]={\n'
 for c in r['checks']:h+='{'+str(c['pc'])+','+str(len(bytes.fromhex(c['bytes'])))+',{'+','.join(map(str,bytes.fromhex(c['bytes'])))+'}},\n'
 return h+'};\n'
if __name__=='__main__':
 r=resolve(Path(sys.argv[1]).read_bytes());Path(sys.argv[2]).write_text(header(r));print(json.dumps(r,indent=2))
