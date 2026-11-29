import sys,unittest,lzma,struct
from pathlib import Path
from resolve_contract import Elf,ContractError,unique
from resolve_menu_filter_graph import resolve
DATA=Path(sys.argv.pop(1)).read_bytes();E=Elf(DATA);SYMS=Elf(lzma.decompress(E.section_bytes(E.sections['.gnu_debugdata']))).symbols()
class MenuGraphContractTests(unittest.TestCase):
 def test_current_actual_semantics(self):
  r=resolve(DATA);self.assertEqual(r['compose_cid'],9325);self.assertEqual(r['ui_color_cid'],9348);self.assertIn(15,r['gaussian_double_fields'])
 def test_unrelated_symbol_rename(self):
  changed=[(('renamed_'+str(i)) if 'Shortcut' in s[0] or s[0].startswith('a.') else s[0],*s[1:]) for i,s in enumerate(SYMS)];self.assertEqual(resolve(DATA,SYMS),resolve(DATA,changed))
 def test_ambiguous_semantic_definition_rejected(self):
  with self.assertRaises(ContractError):resolve(DATA,SYMS+[unique(SYMS,'_ComposeImageFilter.nativeFilter')])
 def test_native_getter_return_changed_rejected(self):
  r=resolve(DATA);changed=bytearray(DATA);struct.pack_into('<I',changed,E.file_offset(r['compose_ready'],4),0xd503201f)
  with self.assertRaises(ContractError):resolve(bytes(changed),SYMS)
 def test_missing_color_allocation_rejected(self):
  with self.assertRaises(ContractError):resolve(DATA,[s for s in SYMS if s[0]!='Color.withValues'])
if __name__=='__main__':unittest.main()
