from pathlib import Path
import sys,lzma,struct,unittest
from resolve_contract import Elf,unique,ContractError
from resolve_widget_image_placement import resolve,ANCHORS
D=Path(sys.argv.pop(1)).read_bytes();E=Elf(D);S=Elf(lzma.decompress(E.section_bytes(E.sections['.gnu_debugdata']))).symbols()
class PlacementContract(unittest.TestCase):
 def test_semantic_canvas_and_image(self):self.assertGreater(resolve(D)['canvas_field'],0)
 def test_rename(self):self.assertEqual(resolve(D),resolve(D,[(n if n in ANCHORS else f'renamed{i}',a,z,k)for i,(n,a,z,k)in enumerate(S)]))
 def test_ambiguity(self):
  for n in ANCHORS:
   with self.assertRaises(ContractError):resolve(D,S+[unique(S,n)])
 def test_rebind(self):
  b=bytearray(D);pc=unique(S,ANCHORS[1])[1];off=E.file_offset(pc,4);struct.pack_into('<I',b,off,struct.unpack_from('<I',b,off)[0]+(8<<10));_,a,z,_=unique(S,ANCHORS[12]);setup=unique(S,ANCHORS[13])[1];pc=next(pc for pc,t in E.calls(a,z)if t==setup)-4;off=E.file_offset(pc,4);struct.pack_into('<I',b,off,struct.unpack_from('<I',b,off)[0]+(8<<10));self.assertEqual(resolve(bytes(b),S)['canvas_field'],resolve(D)['canvas_field']+8)
 def test_broken_consumer(self):
  b=bytearray(D);pc=resolve(D)['draw'];struct.pack_into('<I',b,E.file_offset(pc+84,4),0xd503201f)
  with self.assertRaises(ContractError):resolve(bytes(b),S)
if __name__=='__main__':unittest.main()
