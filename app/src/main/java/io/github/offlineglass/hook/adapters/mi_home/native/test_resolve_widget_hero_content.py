from pathlib import Path
import sys,struct,lzma,unittest
from resolve_contract import Elf,unique,ContractError
from resolve_widget_hero_content import resolve,ANCHORS
D=Path(sys.argv.pop(1)).read_bytes();E=Elf(D);S=Elf(lzma.decompress(E.section_bytes(E.sections['.gnu_debugdata']))).symbols()
class HeroContentContract(unittest.TestCase):
 def test_preserves_hero_and_placeholder(self):
  r=resolve(D);self.assertNotEqual(r['hero_child_join'],r['placeholder_child_join']);self.assertGreater(r['barrier_slot'],0);self.assertLess(r['context_slot'],0)
 def test_rename(self):
  from resolve_widget_flight_source import ANCHORS as A
  self.assertEqual(resolve(D),resolve(D,[(n if n in ANCHORS+A else f'renamed{i}',a,z,k)for i,(n,a,z,k)in enumerate(S)]))
 def test_ambiguity(self):
  for n in ANCHORS:
   with self.assertRaises(ContractError):resolve(D,S+[unique(S,n)])
 def test_missing(self):
  for n in ANCHORS:
   with self.assertRaises(ContractError):resolve(D,[s for s in S if s[0]!=n])
 def test_child_field_rebind(self):
  r=resolve(D);b=bytearray(D);at=E.file_offset(r['hero_child_join'],4);w=struct.unpack_from('<I',b,at)[0];struct.pack_into('<I',b,at,w+(4<<12));self.assertEqual(resolve(bytes(b),S)['hero_child_field'],r['hero_child_field']+4)
 def test_context_stack_rebind(self):
  r=resolve(D);b=bytearray(D);at=E.file_offset(r['proxy_build']+32,4);w=struct.unpack_from('<I',b,at)[0];struct.pack_into('<I',b,at,w+(8<<12));self.assertEqual(resolve(bytes(b),S)['context_slot'],r['context_slot']+8)
 def test_unsafe_placeholder_rejected(self):
  r=resolve(D);b=bytearray(D);struct.pack_into('<I',b,E.file_offset(r['placeholder_child_join']-4,4),0xd503201f)
  with self.assertRaises(ContractError):resolve(bytes(b),S)
 def test_broken_tag_capture_rejected(self):
  r=resolve(D);b=bytearray(D);struct.pack_into('<I',b,E.file_offset(r['proxy_build']+36,4),0xd503201f)
  with self.assertRaises(ContractError):resolve(bytes(b),S)
if __name__=='__main__':unittest.main()
