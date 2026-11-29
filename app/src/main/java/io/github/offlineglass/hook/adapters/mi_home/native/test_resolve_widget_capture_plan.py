import sys,lzma,struct,unittest
from pathlib import Path
from resolve_contract import Elf,unique,ContractError
from resolve_widget_capture_plan import resolve,ANCHORS
D=Path(sys.argv.pop(1)).read_bytes();E=Elf(D);S=Elf(lzma.decompress(E.section_bytes(E.sections['.gnu_debugdata']))).symbols()
class Contract(unittest.TestCase):
 def test_actual(self):self.assertGreater(resolve(D)['generic_join'],0)
 def test_rename(self):self.assertEqual(resolve(D),resolve(D,[(n if n in ANCHORS else f'noise{i}',a,z,k)for i,(n,a,z,k)in enumerate(S)]))
 def test_ambiguity(self):
  for n in ANCHORS:
   with self.assertRaises(ContractError):resolve(D,S+[unique(S,n)])
 def test_missing(self):
  for n in ANCHORS:
   with self.assertRaises(ContractError):resolve(D,[x for x in S if x[0]!=n])
 def test_size_field_rebind(self):
  b=bytearray(D);a=unique(S,'RenderBox.size')[1]+20;o=E.file_offset(a,4);struct.pack_into('<I',b,o,struct.unpack_from('<I',b,o)[0]+(4<<12));self.assertEqual(resolve(b,S)['size_field'],resolve(D)['size_field']+4)
 def test_consumer_changed(self):
  b=bytearray(D);a=resolve(D)['generic_join']+4;struct.pack_into('<I',b,E.file_offset(a,4),0xd503201f)
  with self.assertRaises(ContractError):resolve(b,S)
 def test_native_floor_ceil_contract(self):
  b=bytearray(D);a=unique(S,'OffsetLayer.toImage')[1];z=unique(S,'OffsetLayer.toImage')[2];hits=[p for p in range(a,a+z,4)if struct.unpack_from('<I',D,E.file_offset(p,4))[0]&0xfffffc00==0x9e700000];self.assertEqual(len(hits),2);struct.pack_into('<I',b,E.file_offset(hits[0],4),0xd503201f)
  with self.assertRaises(ContractError):resolve(b,S)
if __name__=='__main__':unittest.main()
