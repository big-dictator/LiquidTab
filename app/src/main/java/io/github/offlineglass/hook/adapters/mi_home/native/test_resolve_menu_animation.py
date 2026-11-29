import sys,unittest,lzma,struct
from pathlib import Path
from resolve_contract import Elf,unique,ContractError
from resolve_menu_animation import resolve
DATA=Path(sys.argv.pop(1)).read_bytes();ENGINE=Path(sys.argv.pop(1)).read_bytes();E=Elf(DATA);N=Elf(ENGINE)
SYMS=Elf(lzma.decompress(E.section_bytes(E.sections['.gnu_debugdata']))).symbols()
NS=Elf(lzma.decompress(N.section_bytes(N.sections['.gnu_debugdata']))).symbols()
class MenuAnimationTests(unittest.TestCase):
 def test_actual_reveal_and_zero_paint_contract(self):
  r=resolve(DATA,ENGINE);self.assertEqual(r['classic_cid'],9328);self.assertEqual(r['rect_cid'],9364);self.assertLess(r['inline_region'][0],r['inline_region'][1])
 def test_unrelated_rename_noise(self):
  changed=[(('renamed_'+str(i)) if s[0].startswith('a.') or 'Folder' in s[0] else s[0],*s[1:]) for i,s in enumerate(SYMS)]
  self.assertEqual(resolve(DATA,ENGINE),resolve(DATA,ENGINE,changed,NS))
 def test_duplicate_rejected(self):
  with self.assertRaises(ContractError):resolve(DATA,ENGINE,SYMS+[unique(SYMS,'_ClassicBlurRectImageFilter.nativeFilter')],NS)
 def test_rebuilt_allocation_rebinds(self):
  r=resolve(DATA,ENGINE);b=bytearray(DATA);p=E.file_offset(r['allocation'],4);w=struct.unpack_from('<I',b,p)[0];struct.pack_into('<I',b,p,(w&~0x1fffe0)|((((w>>5)&65535)+4096)<<5))
  # Allocation identity and equality must agree; an unrelated similar type fails.
  with self.assertRaises(ContractError):resolve(bytes(b),ENGINE,SYMS,NS)
  _,eq,size,_=unique(SYMS,'_ClassicBlurRectImageFilter.==')
  for pc in range(eq,eq+size,4):
   pos=E.file_offset(pc,4);w=struct.unpack_from('<I',b,pos)[0]
   if w&0xffe0001f==0xd2800011:struct.pack_into('<I',b,pos,(w&~0x1fffe0)|((r['classic_cid']+1)<<5))
  self.assertEqual(resolve(bytes(b),ENGINE,SYMS,NS)['classic_cid'],r['classic_cid']+1)
 def test_getter_or_paint_abi_change_rejected(self):
  r=resolve(DATA,ENGINE)
  for key in ['ready','begin','end']:
   b=bytearray(DATA);struct.pack_into('<I',b,E.file_offset(r[key],4),0xd503201f)
   with self.assertRaises(ContractError):resolve(bytes(b),ENGINE,SYMS,NS)
 def test_native_vector_abi_change_rejected(self):
  r=resolve(DATA,ENGINE);b=bytearray(ENGINE);p=N.file_offset(r['make_blur']+0x70,4);struct.pack_into('<I',b,p,0xd503201f)
  with self.assertRaises(ContractError):resolve(DATA,bytes(b),SYMS,NS)
if __name__=='__main__':unittest.main()
