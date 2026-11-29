from pathlib import Path
import sys,lzma,struct,unittest
from resolve_contract import Elf,unique,ContractError
from resolve_dock_unlock import resolve
DATA=Path(sys.argv.pop(1)).read_bytes();E=Elf(DATA);S=Elf(lzma.decompress(E.section_bytes(E.sections['.gnu_debugdata']))).symbols()
class DockUnlock(unittest.TestCase):
 def test_native_hotseat_and_non_item_contract(self):
  r=resolve(DATA,S);self.assertEqual((r['widget_tag']>>8&15)*16,48);self.assertEqual((r['offset_tag']>>8&15)*16,32);self.assertGreater(r['dock_state_cid'],0)
 def test_all_nonsemantic_names_renamed(self):
  keep={'_UnlockWidgetState.didUpdateWidget','_HotseatWidgetState._buildItems','_UnlockWidgetState.isCurrentScreen','_UnlockWidgetState.isNextScreen','_UnlockWidgetState._debugShortcutInfo','_UnlockWidgetState._resolveCellLocationInfo','_UnlockWidgetState._prepareAnimationIfNeed','_UnlockWidgetState.prepareUserPresentAnimation','Offset./','Offset.*','_DockGlassWidget.createState','_DockGlassWidgetState.build','UnlockAnimWidget.createState','_UnlockWidgetState.initState','HotseatWidget.createState','_DockBackgroundViewState._buildStrategy'}
  changed=[(n if n in keep else 'opaque_'+str(i),a,z,t)for i,(n,a,z,t)in enumerate(S)];self.assertEqual(resolve(DATA,S),resolve(DATA,changed))
 def test_semantic_ambiguity_rejected(self):
  for n in ['_DockGlassWidget.createState','_HotseatWidgetState._buildItems','_UnlockWidgetState._resolveCellLocationInfo']:
   with self.assertRaises(ContractError):resolve(DATA,S+[unique(S,n)])
 def test_widget_shape_and_nullability_changes_rejected(self):
  r=resolve(DATA,S)
  for site in [r['hotseat_creator']+40,r['non_item_creator']+32,unique(S,'_UnlockWidgetState.isCurrentScreen')[1]+32,unique(S,'_UnlockWidgetState._debugShortcutInfo')[1]+12]:
   d=bytearray(DATA);struct.pack_into('<I',d,E.file_offset(site,4),0xd503201f)
   with self.assertRaises(ContractError):resolve(bytes(d),S)
 def test_rebuilt_dock_state_rebinds(self):
  a,z=unique(S,'_DockGlassWidget.createState')[1:3];target=E.calls(a,z)[0][1];d=bytearray(DATA);p=E.file_offset(target,4);w=struct.unpack_from('<I',d,p)[0];imm=w>>5&65535
  struct.pack_into('<I',d,p,(w&~(65535<<5))|((imm+4096)<<5));self.assertEqual(resolve(bytes(d),S)['dock_state_cid'],resolve(DATA,S)['dock_state_cid']+1)
 def test_rebuilt_frame_spill_does_not_change_abi(self):
  r=resolve(DATA,S);d=bytearray(DATA);p=E.file_offset(r['hotseat_creator']+8,4);w=struct.unpack_from('<I',d,p)[0];struct.pack_into('<I',d,p,w^(1<<12));self.assertEqual(resolve(bytes(d),S)['widget_tag'],r['widget_tag'])
 def test_location_contract_rejects_changed_return_or_consumer(self):
  r=resolve(DATA,S)
  a,z=unique(S,'_UnlockWidgetState._prepareAnimationIfNeed')[1:3]
  call=next(pc for pc,target in E.calls(a,z) if target==r['location'])
  for site in [r['location'],r['location']+40,call,unique(S,'_UnlockWidgetState.isNextScreen')[1]+28]:
   d=bytearray(DATA);struct.pack_into('<I',d,E.file_offset(site,4),0xd503201f)
   with self.assertRaises(ContractError):resolve(bytes(d),S)
unittest.main()
