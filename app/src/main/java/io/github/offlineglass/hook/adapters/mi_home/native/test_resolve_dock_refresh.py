from pathlib import Path
import sys,struct,lzma,unittest
from resolve_dock_refresh import resolve
from resolve_contract import Elf,unique,ContractError
DATA=Path(sys.argv.pop(1)).read_bytes();E=Elf(DATA);S=Elf(lzma.decompress(E.section_bytes(E.sections['.gnu_debugdata']))).symbols()
class RefreshContracts(unittest.TestCase):
 def test_actual_registered_callback_chain(self):
  r=resolve(DATA);self.assertEqual(r['closure_cid'],57);self.assertEqual(r['callback_descriptor'],576);self.assertGreater(len(r['checks']),10)
  self.assertIn((r['registration'],unique(S,'everAll')[1]),E.calls(*unique(S,'HotseatLayerGetxController.onInit')[1:3]));self.assertEqual(r['worker_field'],291)
 def test_unrelated_opaque_rename(self):
  keep={'ObxWidget.createState','HotseatWidget.createState','GetStream.listen','ObxState.initState','BuildOwner.buildScope','LightSubscription.onData','ObxState._updateTree','GetStream._notifyData','HotseatLayerGetxController.getCenterLocation','LayerPositionMixin.setLayerPosition','HotseatLayerGetxController._getTotalHotSeatsMarginBottom','GridController.currentConfig','HotseatLayerGetxController.onInit','everAll','ever','Worker.dispose'}
  keep.update({'GridController.hotSeatsHeight','everAll.cancel','ShortcutMenuHelper.isShortcutMenuShowing','ShortcutMenuGetXController.onHide','RxObjectMixin.value'})
  changed=[(n if n in keep else 'opaque_'+str(i),a,z,t) for i,(n,a,z,t) in enumerate(S)]
  self.assertEqual(resolve(DATA),resolve(DATA,changed))
 def test_ambiguity_rejected(self):
  for name in ['BuildOwner.buildScope','ObxWidget.createState','HotseatLayerGetxController.getCenterLocation']:
   with self.assertRaises(ContractError):resolve(DATA,S+[unique(S,name)])
 def test_frame_and_callback_contract_changes_rejected(self):
  r=resolve(DATA)
  for site in [r['choose'],r['invoke'],r['bound_callback'],unique(S,'BuildOwner.buildScope')[1]+8]:
   d=bytearray(DATA);struct.pack_into('<I',d,E.file_offset(site,4),0xd503201f)
   with self.assertRaises(ContractError):resolve(bytes(d),S)
 def test_rebuilt_state_class_rebinds(self):
  a,z=unique(S,'ObxWidget.createState')[1:3];site=E.calls(a,z)[0][1]+4;d=bytearray(DATA);o=E.file_offset(site,4)
  struct.pack_into('<I',d,o,struct.unpack_from('<I',d,o)[0]^(1<<5))
  r=resolve(bytes(d),S);self.assertNotEqual(r['obx_cid'],resolve(DATA)['obx_cid'])
 def test_retained_worker_chain_mutations_rejected(self):
  r=resolve(DATA)
  for site in [r['registration']+4,r['worker_producer']+4,r['registration']-8,r['position_callback']+56]:
   d=bytearray(DATA);struct.pack_into('<I',d,E.file_offset(site,4),0xd503201f)
   with self.assertRaises(ContractError):resolve(bytes(d),S)
 def test_rebuilt_worker_list_field_rebinds(self):
  r=resolve(DATA);d=bytearray(DATA);o=E.file_offset(r['worker_producer'],4);w=struct.unpack_from('<I',d,o)[0]
  struct.pack_into('<I',d,o,w+(4<<5));self.assertEqual(resolve(bytes(d),S)['worker_field'],r['worker_field']+4)
 def test_dock_menu_gate_uses_live_native_visibility(self):
  r=resolve(DATA);self.assertGreater(r['menu_slot'],0);self.assertGreater(r['menu_value'],0)
  getter=unique(S,'ShortcutMenuHelper.isShortcutMenuShowing')[1:3]
  reader=next(pc-8 for pc,dst in E.calls(*getter) if dst==unique(S,'RxObjectMixin.value')[1])
  close,extent=unique(S,'ShortcutMenuGetXController.onHide')[1:3]
  load=struct.unpack_from('<I',DATA,E.file_offset(reader,4))[0]
  writer=next(pc for pc in range(close,close+extent,4) if struct.unpack_from('<I',DATA,E.file_offset(pc,4))[0]==load)
  d=bytearray(DATA)
  struct.pack_into('<I',d,E.file_offset(reader,4),load+(4<<12))
  self.assertEqual(resolve(bytes(d),S)['menu_slot'],0)
  struct.pack_into('<I',d,E.file_offset(writer,4),load+(4<<12))
  self.assertEqual(resolve(bytes(d),S)['menu_field'],r['menu_field']+4)
unittest.main()
