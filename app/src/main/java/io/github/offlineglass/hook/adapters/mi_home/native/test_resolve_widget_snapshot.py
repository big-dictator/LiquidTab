import unittest,lzma
from pathlib import Path
from resolve_contract import Elf,ContractError
from resolve_widget_snapshot import resolve,CALLER,TARGET
DATA=Path('analysis/miui-home/801028602-20261107/implementation/libhyper_os_flutter.so').read_bytes();E=Elf(DATA);SYMS=Elf(lzma.decompress(E.section_bytes(E.sections['.gnu_debugdata']))).symbols()
class SnapshotContract(unittest.TestCase):
 def test_actual(self):self.assertEqual(resolve(DATA)['stack_bytes'],48)
 def test_rename_noise(self):self.assertEqual(resolve(DATA,[s if s[0]in(CALLER,TARGET)else('renamed_noise_'+str(i),*s[1:])for i,s in enumerate(SYMS)]),resolve(DATA))
 def test_ambiguity(self):
  with self.assertRaises(ContractError):resolve(DATA,SYMS+[next(s for s in SYMS if s[0]==CALLER)])
 def test_missing(self):
  with self.assertRaises(ContractError):resolve(DATA,[s for s in SYMS if s[0]!=TARGET])
 def test_stack_changed(self):
  p=resolve(DATA)['call'];b=bytearray(DATA);b[E.file_offset(p-4,4)]^=1
  with self.assertRaises(ContractError):resolve(bytes(b))
 def test_return_changed(self):
  p=resolve(DATA)['call'];b=bytearray(DATA);b[E.file_offset(p+4,4)]^=1
  with self.assertRaises(ContractError):resolve(bytes(b))
if __name__=='__main__':unittest.main()
