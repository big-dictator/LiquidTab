import sys,lzma,struct,unittest
from pathlib import Path
from resolve_contract import Elf,unique,ContractError
from resolve_backdrop_lifecycle import resolve
DATA=Path(sys.argv.pop(1)).read_bytes();E=Elf(DATA);S=Elf(lzma.decompress(E.section_bytes(E.sections['.gnu_debugdata']))).symbols()
class LifecycleTests(unittest.TestCase):
 def test_final_actual_render_after_all_setters(self):
  r=resolve(DATA);self.assertEqual((r['widget'],r['context'],r['render']),(-8,-16,-24))
 def test_unrelated_rename(self):
  changed=[(('noise_'+str(i)) if 'Folder' in s[0] or s[0].startswith('a.') else s[0],*s[1:]) for i,s in enumerate(S)];self.assertEqual(resolve(DATA,S),resolve(DATA,changed))
 def test_duplicate_semantic_rejected(self):
  with self.assertRaises(ContractError):resolve(DATA,S+[unique(S,'BackdropFilter.updateRenderObject')])
 def test_changed_return_or_receiver_rejected(self):
  r=resolve(DATA)
  for p in [r['pc'],r['pc']-12]:
   b=bytearray(DATA);struct.pack_into('<I',b,E.file_offset(p,4),0xd503201f)
   with self.assertRaises(ContractError):resolve(bytes(b),S)
if __name__=='__main__':unittest.main()
