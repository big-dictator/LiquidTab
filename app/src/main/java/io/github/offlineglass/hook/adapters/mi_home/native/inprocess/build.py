"""Immutable, target-private LSP payloads; no root loaders or target mutation."""
from pathlib import Path
import subprocess,re,json,hashlib,concurrent.futures,datetime,shutil,sys
N=Path(__file__).resolve().parents[1];P=N/'payload';I=Path(__file__).resolve().parent
sys.path.insert(0,str(I));from engine_consumers import rewrite_engine_literals,validate_source
root=Path.cwd().resolve()
out=root/'app/build/home-inprocess';out.mkdir(parents=True,exist_ok=True)
assets=root/'app/src/main/assets/mi_home_inprocess';assets.mkdir(parents=True,exist_ok=True)
import os
tool=Path(os.environ['ANDROID_NDK_HOME'])/'toolchains/llvm/prebuilt/windows-x86_64/bin'
# Generated descriptors carry semantic owners and verified code/field/call
# relationships. Numeric baseline PCs stay in this offline rewrite evidence.
mapping={int(k):v for k,v in json.loads((I/'engine_rewrite_evidence.json').read_text()).items()}
field_roles=json.loads((I/'engine_field_roles.json').read_text())
def rewrite_header(s):
 for role,index in field_roles.items():s=re.sub(r'(\b'+re.escape(role)+r'\s*=\s*)(0x[0-9a-fA-F]+|[0-9]+)(\s*;)',lambda m:m[1]+'home_engine_value(%d)'%index+m[3],s)
 def field(m):
  value=int(m[2],0)
  return m[1]+('home_engine_value(%d)'%mapping[value]if value in mapping else m[2])+m[3]
 s=re.sub(r'(\b[kA-Za-z_][A-Za-z_0-9]*\s*=\s*)(0x[0-9a-fA-F]+|[0-9]+)(\s*;)',field,s)
 # The old clipRoundRect control-flow probe isn't a geometry object ABI.
 # Object layout is checked by the rect/radii/source getter and vtable roles.
 if 'kMenuContinuousChecks' in s:
  removed={r['pc']for r in json.loads((I/'engine_removed_probe_evidence.json').read_text())}
  s=re.sub(r'^\s*\{(0x[0-9a-fA-F]+|[0-9]+),[^\n]+\n',lambda m:''if int(m[1],0)in removed else m[0],s,flags=re.M)
 s=re.sub(r'(^\s*\{\s*)(0x[0-9a-fA-F]+|[0-9]+)(\s*,)',field,s,flags=re.M)
 if 'home_engine_value('in s:s=s.replace('constexpr','const')
 return s
for folder in [P,N]:
 for header in folder.glob('*.h'):
  if header.name=='kyant_shader_folder_scene.generated.h':continue
  (out/header.name).write_text(rewrite_header(header.read_text()))
# Build the active shader into this build's generated includes. Its runtime
# stage and uniform offsets must come from the same GLSL as the bridge.
subprocess.run([sys.executable,str(N/'compile_desktop_shader.py'),'--output',str(out/'shader'),
                '--header',str(out/'kyant_shader_folder_scene.generated.h')],check=True)
xz_objects=[]
for name in ['xz_crc32','xz_crc64','xz_dec_lzma2','xz_dec_stream']:
 obj=out/(name+'.o')
 subprocess.run([str(tool/'aarch64-linux-android35-clang.cmd'),'-c','-fPIC','-O2','-DXZ_USE_CRC64','-I'+str(I/'xz'),str(I/'xz'/(name+'.c')),'-o',str(obj)],check=True)
 xz_objects.append(str(obj))
jobs=[
 ('libliquidtab_home_probe_v3.so',P/'scaffold_bridge_v3.cpp',P/'scaffold_v3.S'),
 ('libliquidtab_home_semantic_provider.so',N/'semantics_provider.cpp',N/'semantics_hooks.S'),
 ('libliquidtab_home_dock_layout_v16.so',P/'dock_layout_v16.cpp',P/'dock_layout_v16.S'),
 ('libliquidtab_home_menu_scene_background_v11.so',P/'menu_scene_background_v11.cpp',P/'menu_scene_background_v11.S'),
 ('libliquidtab_home_folder_interactions_v6.so',P/'folder_interactions_v6.cpp',P/'folder_interactions_v6.S'),
 ('libliquidtab_home_code_guard_settings_v33.so',P/'cold_code_guard_settings_v33.cpp',P/'cold_code_guard.S'),
 ('libliquidtab_home_shell_bootstrap_v3.so',P/'shell_bootstrap_v3.cpp',P/'shell_bootstrap_v2.S'),
 ('libliquidtab_home_material_roles_v59.so',P/'material_roles_v59.cpp',P/'material_roles_v59.S'),
 ('libliquidtab_home_kyant_v163.so',P/'kyant_bridge_v163.cpp',P/'kyant_hook_v163.S'),
 ('libliquidtab_home_runtime.so',I/'home_runtime.cpp',I/'widget_startup.S')]
# Include the actual payload/assembly and builder, not only entry headers.
# Payload-only fixes must always produce a distinct runtime generation.
generation_files={p for p in I.rglob('*')if p.is_file()and p.suffix in {'.h','.cpp','.c','.json','.py'}}
generation_files|={p for folder in [P,N]for p in folder.iterdir()if p.is_file()and p.suffix in {'.h','.inc'}}
generation_files|={p for _,source,assembly in jobs for p in [source,assembly]if p is not None}
generation_files|={N/'compile_desktop_shader.py',N/'DesktopGlasmioOptics.kt',P/'kyant_folder_scene.frag'}
generation=hashlib.sha256(b''.join(p.relative_to(N).as_posix().encode()+b'\0'+p.read_bytes()for p in sorted(generation_files))).hexdigest()[:16]
(out/'runtime_generation.generated.h').write_text('#define HOME_RUNTIME_GENERATION "'+generation+'"\n')

def shared_relay_source(s,name):
 matches=list(re.finditer(r'for\(uintptr_t (?:delta|d)=page;',s));assert len(matches)==1,(name,len(matches))
 start=matches[0].start();begin=s.index('{',start);depth=1;end=begin+1
 while depth:
  if s[end]=='{':depth+=1
  elif s[end]=='}':depth-=1
  end+=1
 receiver=re.search(r'(\b\w+(?:\.relay)?)\s*=\s*(?:static_cast<unsigned char\*>\((?:memory|m)\)|\(unsigned char\*\)m)',s[start:end])
 assert receiver,(name,'unknown relay assignment')
 target='t'if name in {'libliquidtab_home_dock_layout_v16.so','libliquidtab_home_menu_scene_background_v11.so','libliquidtab_home_folder_interactions_v6.so'}else'target'
 s=s[:start]+receiver[1]+'=static_cast<unsigned char*>(home_allocate_relay(reinterpret_cast<uintptr_t>('+target+')));'+s[end:]
 s,count=re.subn(r'\bmprotect\((relay|\w+\.relay),page,',r'home_relay_protect(\1,page,',s)
 assert count>=1 and 'MAP_FIXED_NOREPLACE'not in s,(name,'unmigrated relay allocation')
 if name!='libliquidtab_home_code_guard_settings_v33.so':
  s,targets=re.subn(r'\bmprotect\(((?:reinterpret_cast<void\*>\(low\)|\(void\*\)low),(?:page|length),)',r'home_target_protect(\1',s)
  assert targets>=2,(name,'target code protection missing')
 return s

def build(job):
 name,source,assembly=job;s=source.read_text()
 if source.parent!=I:
  s='#include "engine_binding_api.h"\n'+s
  s=shared_relay_source(s,name)
  s=s.replace('__attribute__((constructor))','')
  s+='\nextern "C" __attribute__((visibility("default"))) void mi_home_bridge_prepare(){prepare();}\n'
  s=rewrite_engine_literals(s,mapping)
  s=re.sub(r'\bmemcmp\(', 'home_checked_memcmp(',s)
  s=re.sub(r'"/data/local/tmp/liquidtab-home-probe/(lib[A-Za-z0-9_]+\.so)"',lambda m:'home_runtime_path("'+m[1]+'")',s)
  if name=='libliquidtab_home_semantic_provider.so':
   s+='''
extern "C" __attribute__((visibility("default"))) bool mi_home_visit_legacy_model(bool(*visit)(const void*,size_t,void*),void*context){if(!visit)return false;pthread_mutex_lock(&model_mutex);bool result=visit(&model,sizeof(model),context);pthread_mutex_unlock(&model_mutex);return result;}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_bind_semantics_owner(uintptr_t owner){if(!enabled||!owner)return 0;void*o=reinterpret_cast<void*>(owner);if(owner_platform&&owner_platform!=o)return 0;owner_platform=o;auto native=reinterpret_cast<void(*)(void*,bool)>(mi_home_semantics_state_original);if(!native)return 0;native(o,false);native(o,true);return 1;}
extern "C" __attribute__((visibility("default"))) uint64_t mi_home_refresh_owned_semantics(){return mi_home_bind_semantics_owner(reinterpret_cast<uintptr_t>(owner_platform));}
'''
  if name=='libliquidtab_home_folder_interactions_v6.so':
   s=s.replace('static int (*legacy_bindings)(Snapshot*);', 'static int (*legacy_bindings)(Snapshot*);\nstatic bool(*visit_legacy)(bool(*)(const void*,size_t,void*),void*);static uint64_t(*refresh_legacy)();')
   a=s.index('  auto* legacy_lock=');b=s.index('\n }',a)
   s=s[:a]+'''  seeded=visit_legacy&&visit_legacy([](const void*data,size_t size,void*context)->bool{return static_cast<Model*>(context)->seed_legacy(data,size);},&model);'''+s[b:]
   marker='if(!legacy_bindings)return;'
   s=s.replace(marker,marker+'''visit_legacy=reinterpret_cast<decltype(visit_legacy)>(dlsym(old,"mi_home_visit_legacy_model"));refresh_legacy=reinterpret_cast<decltype(refresh_legacy)>(dlsym(old,"mi_home_refresh_owned_semantics"));if(!visit_legacy||!refresh_legacy)return;''')
   a=s.index(' if(!enabled)return 0;void*owner=');b=s.index('\n}',a)
   s=s[:a]+' return enabled&&refresh_legacy?refresh_legacy():0;'+s[b:]
   s+='\nextern "C" __attribute__((visibility("default"))) void mi_home_owned_menu_storage(uint64_t**bits,uint64_t**valid){*bits=&mi_home_config_blur_bits;*valid=&mi_home_config_blur_valid;}\n'
  if name=='libliquidtab_home_shell_bootstrap_v3.so':
   a=s.index(' uintptr_t base=reinterpret_cast<uintptr_t>(info.dli_fbase);');b=s.index('\n}',a)
   s=s[:a]+''' auto bind=reinterpret_cast<uint64_t(*)(uintptr_t)>(dlsym(module,"mi_home_bind_semantics_owner"));return bind?bind(owner):0;'''+s[b:]
  if name=='libliquidtab_home_kyant_v163.so':
   s=s.replace('#include "owned_menu_config.generated.h"','')
   begin=s.index(' auto setter=interaction_owner?');end=s.index('\n\n const uintptr_t old_offsets',begin)
   s=s[:begin]+''' auto storage=interaction_owner?reinterpret_cast<void(*)(uint64_t**,uint64_t**)>(dlsym(interaction_owner,"mi_home_owned_menu_storage")):nullptr;
 if(storage&&refresh_interactions)storage(&owned_menu_bits,&owned_menu_valid);'''+s[end:]
  assert not re.search(r'"/data/local/tmp/liquidtab-home-probe/lib[^"/]+\.so"',s)
 generated=out/(name+'.cpp');generated.write_text(s)
 cmd=[str(tool/'aarch64-linux-android35-clang++.cmd'),'-shared','-fPIC','-O2','-std=c++17','-DXZ_USE_CRC64','-DLIQUIDTAB_LSP_INPROCESS','-static-libstdc++','-Wl,--exclude-libs,ALL','-Wl,--no-undefined','-Wl,-z,max-page-size=16384','-I'+str(out),'-I'+str(N),'-I'+str(P),'-I'+str(I),str(generated)]
 if name=='libliquidtab_home_runtime.so':
  guard_name='libliquidtab_home_code_guard_settings_v33.so'
  guard_source=P/'cold_code_guard_settings_v33.cpp'
  guard=shared_relay_source(guard_source.read_text(),guard_name)
  guard=guard.replace('__attribute__((constructor))','')
  guard=re.sub(r'\bmi_home_bridge_', 'mi_home_core_guard_',guard)
  guard=re.sub(r'\bmemcmp\(', 'home_checked_memcmp(',rewrite_engine_literals(guard,mapping))
  guard_output=out/'home_core_guard.cpp'
  guard_output.write_text('''#include "engine_binding_api.h"
extern "C" uintptr_t mi_home_engine_offset(unsigned);
extern "C" void* mi_home_allocate_relay(uintptr_t);
extern "C" int mi_home_engine_compare(const void*,const void*,size_t);
#define home_engine_value mi_home_engine_offset
#define home_allocate_relay mi_home_allocate_relay
#define home_checked_memcmp mi_home_engine_compare
'''+guard+
   '\nextern "C" void mi_home_core_guard_prepare(){prepare();}\n')
  cmd+= [str(guard_output),str(P/'cold_code_guard.S')]+xz_objects+['-lbinder_ndk','-landroid']
 if assembly:cmd.append(str(assembly))
 cmd+=['-llog','-ldl','-o',str(out/name)]
 result=subprocess.run(cmd,capture_output=True,text=True)
 if result.returncode:raise RuntimeError(name+'\n'+result.stderr)
 return name
with concurrent.futures.ThreadPoolExecutor(max_workers=2)as pool:
 for name in pool.map(build,jobs):print('compiled',name)
manifest={'schema':1,'backend':'lsp-in-process','files':[]}
archive=None;archived=[]
for name,_,_ in jobs:
 data=(out/name).read_bytes();dest=assets/name
 if dest.exists()and dest.read_bytes()!=data:
  if archive is None:
   archive=root/'trash/mi-home-inprocess-assets'/datetime.datetime.now().strftime('%Y%m%d-%H%M%S');archive.mkdir(parents=True,exist_ok=False)
  old=dest.read_bytes();target=archive/name;assert not target.exists() and archive.resolve().is_relative_to((root/'trash').resolve())
  shutil.move(dest,target);assert target.read_bytes()==old and not dest.exists();archived.append({'source':str(dest),'destination':str(target),'sha256':hashlib.sha256(old).hexdigest()})
 dest.write_bytes(data);manifest['files'].append({'name':name,'sha256':hashlib.sha256(data).hexdigest()})
mf=assets/'manifest.json'
if archive is not None:
 if mf.exists():
  old=mf.read_bytes();dest=archive/'previous-manifest.json';assert not dest.exists();shutil.move(mf,dest);assert dest.read_bytes()==old;archived.append({'source':str(mf),'destination':str(dest),'sha256':hashlib.sha256(old).hexdigest()})
 (archive/'moves.json').write_text(json.dumps(archived,indent=2)+'\n')
mf.write_text(json.dumps(manifest,indent=2)+'\n')
native=root/'app/src/main/jniLibs/arm64-v8a';native.mkdir(parents=True,exist_ok=True)
for name,_,_ in jobs:
 dest=native/name;data=(out/name).read_bytes()
 if dest.exists()and dest.read_bytes()!=data:
  previous=dest.read_bytes()
  backup=root/'trash/mi-home-native-entry'/datetime.datetime.now().strftime('%Y%m%d-%H%M%S-%f')
  backup.mkdir(parents=True,exist_ok=False);target=backup/name
  assert backup.resolve().is_relative_to((root/'trash').resolve())and not target.exists()
  shutil.move(dest,target);assert target.read_bytes()==previous and not dest.exists()
  (backup/'moves.json').write_text(json.dumps([{'source':str(dest),'destination':str(target),'sha256':hashlib.sha256(previous).hexdigest()}],indent=2))
 dest.write_bytes(data)
print('staged',len(jobs),'in-process libraries; no executable loaders')
