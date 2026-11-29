from pathlib import Path
import sys,lzma,struct,unittest
from resolve_contract import Elf,unique,ContractError
from resolve_scene_menu_background import resolve
DATA=Path(sys.argv.pop(1)).read_bytes();E=Elf(DATA);S=Elf(lzma.decompress(E.section_bytes(E.sections['.gnu_debugdata']))).symbols()
KEEP={'Container.build','Container._paddingIncludingDecoration','Directionality.maybeOf','ColoredBox.createRenderObject','ConstrainedBox.createRenderObject','IgnorePointer.createRenderObject','ScrollableState.build','Visibility.build','RxNumExt|>','LauncherBlurGetxController._blurMode=','BlurViewsSceneAnimator._toggleBlur','_LauncherBlurWidgetState.build','_LauncherBlurWidgetState._multiplyAlphaWithColor','LauncherBlurGetxController.baseColor','RxObjectMixin.value','BlurLayerParams.getShortcutShowParams','LauncherBlurGetxController.blurRadius=','LauncherBlurGetxController.dimming=','LauncherBlurGetxController.setTo','LauncherBlurGetxController.animTo','BlurViewsSceneAnimator._handleBlurCapabilityChanged','BlurViewsSceneAnimator._handleBlurSignal'}
class MenuScene(unittest.TestCase):
 def test_native_parameter_consumers(self):
  r=resolve(DATA,S)['entries'];self.assertEqual(r['ShortcutSceneDim']['address']-r['ShortcutSceneRadius']['address'],8)
 def test_all_nonsemantic_symbols_renamed(self):
  renamed=[(n if n in KEEP else 'renamed_'+str(i),a,z,t)for i,(n,a,z,t)in enumerate(S)];self.assertEqual(resolve(DATA,S),resolve(DATA,renamed))
 def test_ambiguity_rejected(self):
  for n in KEEP:
   with self.assertRaises(ContractError):resolve(DATA,S+[unique(S,n)])
 def test_changed_dim_store_rejected(self):
  r=resolve(DATA,S);d=bytearray(DATA);struct.pack_into('<I',d,E.file_offset(r['entries']['ShortcutSceneDim']['address'],4),0xd503201f)
  with self.assertRaises(ContractError):resolve(bytes(d),S)
 def test_changed_backdrop_gate_rejected(self):
  r=resolve(DATA,S);d=bytearray(DATA);struct.pack_into('<I',d,E.file_offset(r['entries']['LauncherBackdropVisible']['address'],4),0xd503201f)
  with self.assertRaises(ContractError):resolve(bytes(d),S)
 def test_color_scope_or_output_changes_rejected(self):
  r=resolve(DATA,S)
  for name in ['BackdropDimColorFirst','BackdropDimColorSecond']:
   d=bytearray(DATA);struct.pack_into('<I',d,E.file_offset(r['entries'][name]['address']-4,4),0xd503201f)
   with self.assertRaises(ContractError):resolve(bytes(d),S)
 def test_rebuilt_dim_spill_rebinds(self):
  r=resolve(DATA,S);gate=r['entries']['LauncherBackdropVisible']['address'];d=bytearray(DATA)
  # Locate the dim boxed spill by the verified Rx read relation, then move it.
  rx=unique(S,'RxObjectMixin.value')[1];calls=[pc for pc,dst in E.calls(gate-0x80,0x80)if dst==rx];site=calls[-1]-4
  p=E.file_offset(site,4);w=struct.unpack_from('<I',d,p)[0];imm=(w>>12)&511;struct.pack_into('<I',d,p,(w&~(511<<12))|(((imm-8)&511)<<12))
  self.assertEqual(resolve(bytes(d),S)['dimSpill'],r['dimSpill']-8)
 def test_colored_box_allocator_rebinds(self):
  r=resolve(DATA,S);old=r['color']['coloredTag'];a,z=unique(S,'Container.build')[1:3];targets=[]
  for pc,t in E.calls(a,z):
   lo,hi=struct.unpack_from('<2I',DATA,E.file_offset(t,8))
   if lo&0xffe0001f==0xd2800002 and hi&0xffe0001f==0xf2a00002 and ((lo>>5&65535)|((hi>>5&65535)<<16))==old:targets.append(t)
  self.assertEqual(len(set(targets)),1);d=bytearray(DATA);p=E.file_offset(targets[0],4);w=struct.unpack_from('<I',d,p)[0];imm=w>>5&65535;struct.pack_into('<I',d,p,(w&~(65535<<5))|((imm+4096)<<5))
  actual=resolve(bytes(d),S);self.assertEqual(actual['color']['coloredTag'],old+4096);self.assertEqual(actual['color']['ignoreTag'],r['color']['ignoreTag'])
 def test_background_return_shape_change_rejected(self):
  r=resolve(DATA,S)
  for name in ['BackdropWrapFirst','BackdropWrapSecond']:
   d=bytearray(DATA);struct.pack_into('<I',d,E.file_offset(r['entries'][name]['address'],4),0xd503201f)
   with self.assertRaises(ContractError):resolve(bytes(d),S)
 def test_relocated_parameter_method_rebinds(self):
  name='BlurLayerParams.getShortcutShowParams';_,a,z,t=unique(S,name);b=a+0x1000;d=bytearray(DATA);start=E.file_offset(a,z);end=E.file_offset(b,z);d[end:end+z]=d[start:start+z]
  def branch(site,dst):struct.pack_into('<I',d,E.file_offset(site,4),0x94000000|(((dst-site)//4)&0x3ffffff))
  for site,dst in E.calls(a,z):branch(b+site-a,dst)
  for n,h,hz,_ in S:
   if n in ('BlurViewsSceneAnimator._handleBlurSignal','BlurViewsSceneAnimator._handleBlurCapabilityChanged') and hz>128:
    for site,dst in E.calls(h,hz):
     if dst==a:branch(site,b)
  changed=[(n,b,z,t)if n==name else(n,p,q,k)for n,p,q,k in S]
  self.assertEqual(resolve(bytes(d),changed)['entries']['ShortcutSceneDim']['address'],resolve(DATA,S)['entries']['ShortcutSceneDim']['address']+0x1000)
unittest.main()
