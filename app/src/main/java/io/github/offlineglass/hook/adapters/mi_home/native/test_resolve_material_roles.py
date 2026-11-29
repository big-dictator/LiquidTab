import unittest,sys,lzma,struct
from pathlib import Path
from resolve_contract import Elf,ContractError
from resolve_material_roles import resolve
class Roles(unittest.TestCase):
 @classmethod
 def setUpClass(cls):
  cls.data=Path(sys.argv[1]).read_bytes();cls.e=Elf(cls.data);cls.symbols=Elf(lzma.decompress(cls.e.section_bytes(cls.e.sections['.gnu_debugdata']))).symbols();cls.base=resolve(cls.data,cls.symbols)
 def test_actual_roles_and_shared_folder_path(self):
  r=self.base;self.assertNotEqual(r['folderCid'],r['searchCid']);self.assertEqual(r['genericSpill'],-16);self.assertEqual(r['dockSpill'],-8);self.assertTrue(any(k==3 for _,k,_,_ in r['childContracts']))
 def test_nonsemantic_renames(self):
  keep={'_FolderGlassLightWidget.createState','CapsuleIndicator.createState','Element.findAncestorStateOfType','_GlassWidgetState._buildGlassFilter','ImageFilterCompat.glass','_DockGlassWidgetState._buildDarkGlassFilter','_DockGlassWidgetState._buildLightGlassFilter','_GlassImageFilter.nativeFilter','WidgetsBinding.drawFrame','_GlassWidgetState.build','_DockGlassWidgetState.build','StatefulElement.build','RootElement.visitChildren','SingleChildRenderObjectElement.visitChildren','_SliverPersistentHeaderElement.visitChildren','MultiChildRenderObjectElement.visitChildren','StackListElement.visitChildren','SliverMultiBoxAdaptorElement.visitChildren','_MultiChildComponentElement.visitChildren','_OverlayPortalElement.visitChildren','SliverMultiBoxAdaptorWidget.createElement','_SplayTreeIterator.moveNext','_SplayTreeValueIterator.moveNext','SplayTreeMap.values','_SplayTree._splayMin'}
  keep.update({'Element.visitChildElements','_GlassImageFilter._toNativeImageFilter'})
  sy=[(name if name in keep or name.endswith('Element.visitChildren') else f'renamed_{i}',pc,sz,kind) for i,(name,pc,sz,kind) in enumerate(self.symbols)]
  self.assertEqual(resolve(self.data,sy),self.base)
 def test_ambiguous_state_rejected(self):
  sy=self.symbols+[next(s for s in self.symbols if s[0]=='CapsuleIndicator.createState')]
  with self.assertRaises(ContractError):resolve(self.data,sy)
 def test_receiver_spill_rebuild(self):
  data=bytearray(self.data);pc=next(s[1] for s in self.symbols if s[0]=='_GlassWidgetState._buildGlassFilter');off=self.e.file_offset(pc+16,4);w=struct.unpack_from('<I',data,off)[0];struct.pack_into('<I',data,off,(w&~(511<<12))|(((-24)&511)<<12))
  self.assertEqual(resolve(bytes(data),self.symbols)['genericSpill'],-24)
 def test_getter_uses_universal_return(self):
  pc=next(s[1] for s in self.symbols if s[0]=='_GlassImageFilter.nativeFilter');self.assertGreater(self.base['entries']['RoleNativeReady'],pc);self.assertLess(self.base['entries']['RoleNativeReady'],pc+48)
 def test_native_getter_abi_rejected(self):
  data=bytearray(self.data);pc=self.base['entries']['RoleNativeReady'];data[self.e.file_offset(pc,4):self.e.file_offset(pc,4)+4]=b'\0'*4
  with self.assertRaises(ContractError):resolve(bytes(data),self.symbols)
if __name__=='__main__':unittest.main(argv=[sys.argv[0]])
