import sys,lzma,struct,unittest
from pathlib import Path
from resolve_contract import Elf,unique,ContractError
from resolve_menu_opacity import resolve
DATA=Path(sys.argv.pop(1)).read_bytes();E=Elf(DATA);S=Elf(lzma.decompress(E.section_bytes(E.sections['.gnu_debugdata']))).symbols()
class OpacityTests(unittest.TestCase):
 def test_actual_menu_to_native_chain(self):
  r=resolve(DATA);self.assertEqual((r['widget_field'],r['render_field'],r['layer_field']),(27,115,87));self.assertGreater(len(r['checks']),7)
 def test_unrelated_names_and_noise(self):
  changed=[(('noise_'+str(i)) if n.startswith('a.') or 'Folder' in n else n,p,z,t) for i,(n,p,z,t) in enumerate(S)];changed.append(('unrelated.forceDistributeFromLayer=',1234,32,2));self.assertEqual(resolve(DATA,S),resolve(DATA,changed))
 def test_ambiguous_semantics_rejected(self):
  for n in ['RenderOpacity.forceDistributeFromLayer=','OpacityLayer.addToScene','Opacity.createRenderObject']:
   with self.assertRaises(ContractError):resolve(DATA,S+[unique(S,n)])
 def test_menu_store_and_alpha_boundary_changes_rejected(self):
  r=resolve(DATA)
  for pc in [r['site'],r['alpha_boundary']]:
   b=bytearray(DATA);struct.pack_into('<I',b,E.file_offset(pc,4),0xd503201f)
   with self.assertRaises(ContractError):resolve(bytes(b),S)
 def test_widget_property_rebuild_rebinds(self):
  r=resolve(DATA);b=bytearray(DATA);sites=[r['site']]
  for name,mask in [('Opacity.updateRenderObject',0xb8400002),('Opacity.createRenderObject',0xb8400022)]:
   _,p,z,_=unique(S,name)
   sites.extend(a for a in range(p,p+z,4) if (struct.unpack_from('<I',DATA,E.file_offset(a,4))[0]&0xffe00fff)==mask and ((struct.unpack_from('<I',DATA,E.file_offset(a,4))[0]>>12)&511)==r['widget_field'])
  self.assertEqual(len(sites),3)
  for pc in sites:
   pos=E.file_offset(pc,4);w=struct.unpack_from('<I',b,pos)[0];struct.pack_into('<I',b,pos,(w&~0x1ff000)|(31<<12))
  self.assertEqual(resolve(bytes(b),S)['widget_field'],31)
if __name__=='__main__':unittest.main()
