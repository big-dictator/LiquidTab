import sys,unittest,lzma,struct
from pathlib import Path
from resolve_contract import Elf,ContractError,unique
from resolve_maml_clock import resolve,ANCHORS
DATA=Path(sys.argv.pop(1)).read_bytes();E=Elf(DATA);S=Elf(lzma.decompress(E.section_bytes(E.sections['.gnu_debugdata']))).symbols()
class MamlClockBinding(unittest.TestCase):
 def test_native_predicate_and_model(self):
  r=resolve(DATA);self.assertEqual(r['widget_model_field'],11);self.assertGreater(len(r['id_pools']),1);self.assertNotIn(r['keyword_pool'],r['id_pools'])
 def test_nonsemantic_names_can_all_change(self):
  renamed=[(n if n in ANCHORS else 'renamed_'+str(i),a,z,t)for i,(n,a,z,t)in enumerate(S)];self.assertEqual(resolve(DATA),resolve(DATA,renamed))
 def test_semantic_ambiguities(self):
  for name in ANCHORS:
   with self.assertRaises(ContractError):resolve(DATA,S+[unique(S,name)])
 def test_predicate_field_changed_rebinds(self):
  _,a,z,_=unique(S,'MamlWidgetUtils.isClock');b=bytearray(DATA);pos=E.file_offset(a+56,4);w=struct.unpack_from('<I',b,pos)[0];self.assertEqual(w&0xffe0001f,0xd2800011);struct.pack_into('<I',b,pos,w+(8<<5));self.assertEqual(resolve(bytes(b),S)['id_field'],resolve(DATA)['id_field']+8)
 def test_model_registration_break_rejected(self):
  _,a,z,_=unique(S,'_ScrollAwareMamlWidgetState._attachController');b=bytearray(DATA)
  hit=next(pc for pc,t in E.calls(a,z)if t==unique(S,'WidgetControllerLifecycle._registerMamlController')[1]);struct.pack_into('<I',b,E.file_offset(hit,4),0xd503201f)
  with self.assertRaises(ContractError):resolve(bytes(b),S)
 def test_missing_clock_set_has_no_name_fallback(self):
  with self.assertRaises(ContractError):resolve(DATA,[s for s in S if s[0]!='MamlWidgetUtils.clockMamls'])
if __name__=='__main__':unittest.main()
