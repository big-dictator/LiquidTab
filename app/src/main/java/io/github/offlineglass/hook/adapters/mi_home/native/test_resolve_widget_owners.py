from pathlib import Path
import unittest,sys,lzma,struct
from resolve_contract import Elf,unique,ContractError
from resolve_widget_owners import resolve,ANCHORS
D=Path(sys.argv.pop(1)).read_bytes();E=Elf(D);S=Elf(lzma.decompress(E.section_bytes(E.sections['.gnu_debugdata']))).symbols()
class WidgetContracts(unittest.TestCase):
 def test_current_native_owners(self):
  r=resolve(D);self.assertEqual(len(r['containers']),3);self.assertEqual(len(set(r['containers'])),3)
 def test_nonsemantic_symbols_renamed(self):
  renamed=[(n if n in ANCHORS else f'noise_{i}',a,z,k)for i,(n,a,z,k)in enumerate(S)];self.assertEqual(resolve(D),resolve(D,renamed))
 def test_semantic_ambiguity(self):
  for n in ANCHORS:
   with self.assertRaises(ContractError):resolve(D,S+[unique(S,n)])
 def test_reallocated_state_rebinds(self):
  start,size=unique(S,ANCHORS[0])[1:3]
  verified={address for address,_ in resolve(D)['checks']}
  allocators=[target for _,target in E.calls(start,size) if target in verified]
  self.assertEqual(len(allocators),1)
  pos=E.file_offset(allocators[0],8)
  low,high=struct.unpack_from('<2I',D,pos)
  tag=((low>>5)&65535)|(((high>>5)&65535)<<16)
  updated=tag+0x1000
  b=bytearray(D)
  struct.pack_into('<2I',b,pos,(low&0xffe0001f)|((updated&65535)<<5),
                   (high&0xffe0001f)|((updated>>16)<<5))
  self.assertEqual(resolve(bytes(b),S)['maml_state'],resolve(D)['maml_state']+1)
 def test_matching_constructor_noise_rejected(self):
  p,n=unique(S,'WidgetMiuiBuilder.build')[1:3];q,m=unique(S,'WidgetGadgetBuilder.build')[1:3]
  def tag(t):
   a,b=struct.unpack_from('<2I',D,E.file_offset(t,8));return a&0xffe0001f==0xd2800002 and b&0xffe0001f==0xf2a00002
  a,t=[(a,t)for a,t in E.calls(p,n)if tag(t)][-1];target=[t for a,t in E.calls(q,m)if tag(t)][0];b=bytearray(D);struct.pack_into('<I',b,E.file_offset(a,4),0x94000000|(((target-a)//4)&0x3ffffff))
  with self.assertRaises(ContractError):resolve(bytes(b),S)
 def test_missing_capability_rejects(self):
  with self.assertRaises(ContractError):resolve(D,[x for x in S if x[0]!=ANCHORS[-1]])
if __name__=='__main__':unittest.main()
