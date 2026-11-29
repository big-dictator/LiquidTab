from pathlib import Path
import sys,struct,lzma,unittest
from resolve_contract import Elf,unique,ContractError
from resolve_widget_live_transition import resolve,ANCHORS
D=Path(sys.argv.pop(1)).read_bytes();E=Elf(D);S=Elf(lzma.decompress(E.section_bytes(E.sections['.gnu_debugdata']))).symbols()
class LiveTransitionContract(unittest.TestCase):
 def test_native_live_child(self):self.assertGreater(resolve(D)['child_field'],0)
 def test_renaming_unrelated_symbols(self):self.assertEqual(resolve(D),resolve(D,[(n if n in ANCHORS else f'renamed{i}',a,z,k)for i,(n,a,z,k)in enumerate(S)]))
 def test_ambiguous_semantics_rejected(self):
  for n in ANCHORS:
   with self.assertRaises(ContractError):resolve(D,S+[unique(S,n)])
 def test_child_field_rebinds(self):
  r=resolve(D);pc=next(a for a,h in r['checks']if bytes.fromhex(h)[:4]==struct.pack('<I',0xfc1d83a1))+8;b=bytearray(D);at=E.file_offset(pc,4);w=struct.unpack_from('<I',b,at)[0];struct.pack_into('<I',b,at,w+(4<<12));self.assertEqual(resolve(bytes(b),S)['child_field'],r['child_field']+4)
 def test_broken_child_consumer_rejected(self):
  r=resolve(D);pc=next(a for a,h in r['checks']if bytes.fromhex(h)[:4]==struct.pack('<I',0xfc1d83a1))+52;b=bytearray(D);struct.pack_into('<I',b,E.file_offset(pc,4),0xd503201f)
  with self.assertRaises(ContractError):resolve(bytes(b),S)
if __name__=='__main__':unittest.main()
