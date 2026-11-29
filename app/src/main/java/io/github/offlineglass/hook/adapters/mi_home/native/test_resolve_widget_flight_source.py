from pathlib import Path
import sys,struct,lzma,unittest
from resolve_contract import Elf,unique,ContractError
from resolve_widget_flight_source import resolve,ANCHORS
D=Path(sys.argv.pop(1)).read_bytes();E=Elf(D);S=Elf(lzma.decompress(E.section_bytes(E.sections['.gnu_debugdata']))).symbols()
class FlightSourceContract(unittest.TestCase):
 def test_native_body_and_proxy_share_child(self):
  r=resolve(D);self.assertLess(r['source_slot'],0);self.assertLess(r['context_slot'],0);self.assertNotEqual(r['widget_cid'],r['proxy_cid'])
 def test_rename(self):self.assertEqual(resolve(D),resolve(D,[(n if n in ANCHORS else f'renamed{i}',a,z,k)for i,(n,a,z,k)in enumerate(S)]))
 def test_ambiguity(self):
  for n in ANCHORS:
   with self.assertRaises(ContractError):resolve(D,S+[unique(S,n)])
 def test_missing(self):
  for n in ANCHORS:
   with self.assertRaises(ContractError):resolve(D,[s for s in S if s[0]!=n])
 def test_child_stack_rebind(self):
  r=resolve(D);b=bytearray(D);pc=next(a for a,x in r['checks']if struct.unpack_from('<I',bytes.fromhex(x))[0]&0xffe00fff==0xf80003a1);at=E.file_offset(pc,4);w=struct.unpack_from('<I',b,at)[0];struct.pack_into('<I',b,at,w+(8<<12));self.assertEqual(resolve(bytes(b),S)['source_slot'],r['source_slot']+8)
 def test_broken_proxy_rejected(self):
  r=resolve(D);b=bytearray(D);struct.pack_into('<I',b,E.file_offset(r['proxy_join']-20,4),0xd503201f)
  with self.assertRaises(ContractError):resolve(bytes(b),S)
 def test_broken_context_rejected(self):
  r=resolve(D);a=next(a for a,x in r['checks']if bytes.fromhex(x)[:4]==struct.pack('<I',0xb840b086));b=bytearray(D);struct.pack_into('<I',b,E.file_offset(a+4,4),0xd503201f)
  with self.assertRaises(ContractError):resolve(bytes(b),S)
if __name__=='__main__':unittest.main()
