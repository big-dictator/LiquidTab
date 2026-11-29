from pathlib import Path
import sys,lzma,struct,unittest
from resolve_contract import Elf,unique,ContractError
from resolve_widget_timing import resolve,ANCHORS
D=Path(sys.argv.pop(1)).read_bytes();E=Elf(D);S=Elf(lzma.decompress(E.section_bytes(E.sections['.gnu_debugdata']))).symbols()
class TimingContract(unittest.TestCase):
 def test_unique_native_consumers(self):
  r=resolve(D);self.assertNotEqual(r['alpha_join'],r['source_join']);self.assertNotEqual(r['tag_first'],r['tag_second'])
 def test_renamed_unrelated_symbols(self):self.assertEqual(resolve(D),resolve(D,[(n if n in ANCHORS else f'renamed{i}',a,z,k)for i,(n,a,z,k)in enumerate(S)]))
 def test_ambiguity(self):
  for n in ANCHORS:
   with self.assertRaises(ContractError):resolve(D,S+[unique(S,n)])
 def test_missing(self):
  for n in ANCHORS:
   with self.assertRaises(ContractError):resolve(D,[s for s in S if s[0]!=n])
 def test_direction_rebind(self):
  r=resolve(D);b=bytearray(D);off=E.file_offset(r['alpha_join']+16,4);struct.pack_into('<I',b,off,struct.unpack_from('<I',b,off)[0]+(4<<12));self.assertEqual(resolve(bytes(b),S)['direction_field'],r['direction_field']+4)
 def test_broken_source_consumer(self):
  b=bytearray(D);struct.pack_into('<I',b,E.file_offset(resolve(D)['source_join']+52,4),0xd503201f)
  with self.assertRaises(ContractError):resolve(bytes(b),S)
if __name__=='__main__':unittest.main()
