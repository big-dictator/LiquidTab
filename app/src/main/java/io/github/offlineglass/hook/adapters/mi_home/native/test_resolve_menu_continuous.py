import sys,lzma,struct,unittest
from pathlib import Path
from resolve_contract import Elf,ContractError,unique
from resolve_menu_continuous import resolve,DISPATCH,RECT,RADII,VT
DATA=Path(sys.argv.pop(1)).read_bytes();E=Elf(DATA);S=Elf(lzma.decompress(E.section_bytes(E.sections['.gnu_debugdata']))).symbols()
class ContinuousContract(unittest.TestCase):
 def test_actual_stack_geometry(self):
  r=resolve(DATA);self.assertEqual((r['rect_offset'],r['radii_offset'],r['geometry_size']),(8,24,56));self.assertEqual(len(r['checks']),6)
 def test_all_nonsemantic_renames(self):
  from resolve_menu_continuous import SCALED,CLIP,FILL_SOURCE,FILL_DISPATCH,PATH_VT
  required={DISPATCH,RECT,RADII,VT,SCALED,CLIP,FILL_SOURCE,FILL_DISPATCH,PATH_VT}
  changed=[(v[0]if v[0]in required else 'renamed_'+str(i),*v[1:])for i,v in enumerate(S)]
  self.assertEqual(resolve(DATA),resolve(DATA,changed))
 def test_semantic_ambiguity_rejected(self):
  for name in (DISPATCH,RECT,RADII,VT):
   with self.assertRaises(ContractError):resolve(DATA,S+[unique(S,name)])
 def test_changed_geometry_and_consumer_rejected(self):
  r=resolve(DATA)
  for check in r['checks']:
   # Producer checks construction and synchronous ClipGeometry call.
   for delta in ([8,16,20,28,32,52,68]if len(bytes.fromhex(check['bytes']))==72 else ([0,4,16,20,28,32,56]if len(bytes.fromhex(check['bytes']))==64 else ([0]if len(bytes.fromhex(check['bytes']))in (8,12,20)else []))):
    b=bytearray(DATA);struct.pack_into('<I',b,E.file_offset(check['pc']+delta,4),0xd503201f)
    with self.assertRaises(ContractError):resolve(bytes(b),S)
 def test_rebuilt_symbol_must_match_structure(self):
  changed=[(name,pc+4,size,typ)if name==RECT else(name,pc,size,typ)for name,pc,size,typ in S]
  with self.assertRaises(ContractError):resolve(DATA,changed)
if __name__=='__main__':unittest.main()
