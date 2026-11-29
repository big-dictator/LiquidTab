import sys,struct,lzma,unittest
from pathlib import Path
from resolve_contract import Elf,unique,ContractError
from resolve_menu_transition import resolve
DATA=Path(sys.argv.pop(1)).read_bytes();E=Elf(DATA);S=Elf(lzma.decompress(E.section_bytes(E.sections['.gnu_debugdata']))).symbols()
class TransitionTests(unittest.TestCase):
 def test_actual_single_frame_contract(self):
  r=resolve(DATA);self.assertEqual(r['state_cid'],7186);self.assertEqual(r['end_radius'],24);self.assertEqual(len(set(r['spills'].values())),8)
 def test_unrelated_rename_noise(self):
  changed=[(('noise_'+str(i)) if 'Folder' in s[0] or s[0].startswith('a.') else s[0],*s[1:]) for i,s in enumerate(S)];self.assertEqual(resolve(DATA,S),resolve(DATA,changed))
 def test_semantic_ambiguity_rejected(self):
  with self.assertRaises(ContractError):resolve(DATA,S+[unique(S,'HyperDispersionShadow.Shadow_Regular')])
 def test_each_visual_join_change_rejected(self):
  r=resolve(DATA)
  for key in ['capture','apply','alpha','begin','foreground']:
   b=bytearray(DATA);struct.pack_into('<I',b,E.file_offset(r[key],4),0xd503201f)
   with self.assertRaises(ContractError):resolve(bytes(b),S)
 def test_allocation_rebinds_from_actual_creator(self):
  _,p,n,_=unique(S,'ShortcutMenuAnimationFolme.createState');target=E.calls(p,n)[0][1];b=bytearray(DATA);pos=E.file_offset(target,4);w=struct.unpack_from('<I',b,pos)[0];imm=(w>>5)&65535;struct.pack_into('<I',b,pos,(w&~0x1fffe0)|((imm+4096)<<5));self.assertEqual(resolve(bytes(b),S)['state_cid'],7187)
 def test_foreground_enabled_is_not_geometry_or_backdrop(self):
  r=resolve(DATA);self.assertEqual(r['foreground_spill'],-32);self.assertNotIn(r['foreground_spill'],r['spills'].values())
  with self.assertRaises(ContractError):resolve(DATA,S+[unique(S,'ImageFiltered.createRenderObject')])
if __name__=='__main__':unittest.main()
