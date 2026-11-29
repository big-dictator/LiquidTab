from pathlib import Path
import sys,struct,lzma,unittest
from resolve_contract import Elf,unique,ContractError
from resolve_widget_shuttle import resolve,ANCHORS
D=Path(sys.argv.pop(1)).read_bytes();E=Elf(D);S=Elf(lzma.decompress(E.section_bytes(E.sections['.gnu_debugdata']))).symbols()
class ShuttleContract(unittest.TestCase):
 def test_native_join(self):
  r=resolve(D);self.assertNotEqual(r['image_field'],r['bytes_field']);self.assertGreater(r['factory_pool'],0)
 def test_rename(self):self.assertEqual(resolve(D),resolve(D,[(n if n in ANCHORS else f'renamed{i}',a,z,k)for i,(n,a,z,k)in enumerate(S)]))
 def test_ambiguity(self):
  for n in ANCHORS:
   with self.assertRaises(ContractError):resolve(D,S+[unique(S,n)])
 def test_missing(self):
  for n in ANCHORS:
   with self.assertRaises(ContractError):resolve(D,[s for s in S if s[0]!=n])
 def test_broken_producer(self):
  r=resolve(D);b=bytearray(D);struct.pack_into('<I',b,E.file_offset(r['capture_join'],4),0xd503201f)
  with self.assertRaises(ContractError):resolve(bytes(b),S)
 def test_field_rebind(self):
  r=resolve(D);b=bytearray(D);at=E.file_offset(r['capture_join']-28,4);w=struct.unpack_from('<I',b,at)[0];struct.pack_into('<I',b,at,w+(4<<12));self.assertEqual(resolve(bytes(b),S)['bytes_field'],r['bytes_field']+4)
if __name__=='__main__':unittest.main()
