import unittest,sys,lzma,struct
from pathlib import Path
from resolve_contract import Elf,ContractError,unique
from resolve_clock_widget import resolve,ANCHORS
DATA=Path(sys.argv.pop(1)).read_bytes();E=Elf(DATA);S=Elf(lzma.decompress(E.section_bytes(E.sections['.gnu_debugdata']))).symbols()
class ClockBinding(unittest.TestCase):
 def test_native_clock_owner(self):
  r=resolve(DATA);self.assertNotEqual(r['state_cid'],r['container_cid']);self.assertEqual(r['model_field'],11);self.assertGreater(len(r['checks']),5)
 def test_all_other_names_can_change(self):
  renamed=[(name if name in ANCHORS else 'renamed_'+str(i),pc,n,t)for i,(name,pc,n,t)in enumerate(S)];self.assertEqual(resolve(DATA),resolve(DATA,renamed))
 def test_ambiguity_rejected(self):
  for name in ANCHORS:
   with self.assertRaises(ContractError):resolve(DATA,S+[unique(S,name)])
 def test_discriminator_field_break_rejected(self):
  _,pc,n,_=unique(S,'GadgetWidgetContainer.buildWidget');b=bytearray(DATA);struct.pack_into('<I',b,E.file_offset(pc+36,4),0xd503201f)
  with self.assertRaises(ContractError):resolve(bytes(b),S)
 def test_state_allocator_rebind(self):
  _,pc,n,_=unique(S,'GadgetClock.createState');a=E.calls(pc,n)[0][1];b=bytearray(DATA);off=E.file_offset(a,4);w=struct.unpack_from('<I',b,off)[0];imm=(w>>5)&65535;struct.pack_into('<I',b,off,(w&~0x1fffe0)|(((imm+4096)&65535)<<5));self.assertEqual(resolve(bytes(b),S)['state_cid'],resolve(DATA)['state_cid']+1)
 def test_no_alternative_same_signature_fallback(self):
  missing=[s for s in S if s[0]!='_GadgetClock.didUpdateWidget']
  with self.assertRaises(ContractError):resolve(DATA,missing)
if __name__=='__main__':unittest.main()
