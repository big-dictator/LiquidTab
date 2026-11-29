from pathlib import Path
import unittest,lzma
from resolve_contract import Elf,ContractError
from resolve_widget_replay import resolve
DATA=Path('analysis/miui-home/801028602-20261107/implementation/libhyper_os_flutter.so').read_bytes()
E=Elf(DATA);SYMS=Elf(lzma.decompress(E.section_bytes(E.sections['.gnu_debugdata']))).symbols()
class NativeReplayContract(unittest.TestCase):
 def test_actual(self):self.assertEqual(resolve(DATA)['values']['ListOp'],126)
 def test_unrelated_rename(self):
  renamed=[(('opaque_'+str(i),)+s[1:])if not s[0].startswith(('_ZN7flutter18DisplayListBuilder','_ZNK7flutter26DlDeferredImageGPUImpeller','_ZTVN7flutter','_ZNK7flutter11DisplayList','_ZNK7flutter19SaveLayerBackdropOp','_ZNK7flutter17DrawDisplayListOp'))else s for i,s in enumerate(SYMS)]
  self.assertEqual(resolve(DATA,renamed),resolve(DATA,SYMS))
 def test_ambiguity(self):
  item=next(s for s in SYMS if s[0]=='_ZTVN7flutter11DisplayListE')
  with self.assertRaises(ContractError):resolve(DATA,SYMS+[item])
 def test_getter_reject(self):
  r=resolve(DATA);pc=next(s[1]for s in SYMS if s[0].endswith('DlDeferredImageGPUImpeller7GetSizeEv'));b=bytearray(DATA);b[E.file_offset(pc+8,4)]^=1
  with self.assertRaises(ContractError):resolve(bytes(b))
 def test_operation_switch_reject(self):
  pc=next(s[1]for s in SYMS if 'DisplayList13DispatchOneOpE' in s[0]);b=bytearray(DATA);b[E.file_offset(pc+12,4)]^=1
  with self.assertRaises(ContractError):resolve(bytes(b))
if __name__=='__main__':unittest.main()
