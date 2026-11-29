from pathlib import Path
import lzma,sys,unittest
from resolve_contract import Elf,ContractError
from resolve_widget_filter_space import resolve
class FilterSpaceContract(unittest.TestCase):
 @classmethod
 def setUpClass(cls):
  cls.data=Path(sys.argv[1]).read_bytes();e=Elf(cls.data)
  cls.symbols=Elf(lzma.decompress(e.section_bytes(e.sections['.gnu_debugdata']))).symbols()
 def test_current(self):self.assertEqual(len(resolve(self.data,self.symbols)),8)
 def test_renamed_unrelated_symbols(self):
  s=[(n if 'FilterContents' in n else 'renamed_internal_'+str(i),a,z,k)for i,(n,a,z,k)in enumerate(self.symbols)]
  self.assertEqual(resolve(self.data,s),resolve(self.data,self.symbols))
 def test_ambiguity(self):
  r=next(x for x in self.symbols if 'FilterContentsFilterInput18SetEffectTransform'in x[0])
  with self.assertRaises(ContractError):resolve(self.data,self.symbols+[r])
 def test_changed_layout(self):
  checks=resolve(self.data,self.symbols);data=bytearray(self.data);e=Elf(data);data[e.file_offset(checks[0][0],4)]^=1
  with self.assertRaises(ContractError):resolve(bytes(data),self.symbols)
 def test_rebinding(self):
  # A new image must be checked again; a prior successful resolution is not a
  # process-global capability cache that bypasses producer/consumer checks.
  good=resolve(self.data,self.symbols);bad=bytearray(self.data);e=Elf(bad);bad[e.file_offset(good[-1][0],4)]^=1
  with self.assertRaises(ContractError):resolve(bytes(bad),self.symbols)
  self.assertEqual(resolve(self.data,self.symbols),good)
if __name__=='__main__':unittest.main(argv=[sys.argv[0]])
