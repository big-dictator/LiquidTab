from pathlib import Path
import subprocess,re,hashlib
root=Path('D:/LiquidTab-workspace');n=Path(__file__).resolve().parent;p=n/'payload';out=root/'work/LiquidTab/app/build/home-native'
s=(root/'analysis/miui-home/801028602-20261107/implementation/kyant-menu-tint-v64.frag').read_text()
a=s.index('vec4 readBackdropLinear(');b=s.index('float radiusAt',a);functions=s[a:b];s=s[:a]+s[b:]
functions=functions.replace('vec4 readBackdropLinear(vec2 p) {','vec4 readBackdropLinear(vec2 p) {\n    if(sceneFlags.x==4.0) p=p*sceneToDesktop.xy+sceneToDesktop.zw;')
functions=functions.replace('vec2 dx=dFdx(p),dy=dFdy(p);','vec2 dx=dFdx(p),dy=dFdy(p);\n    if(sceneFlags.x==4.0){dx*=sceneToDesktop.xy;dy*=sceneToDesktop.xy;}')
s=s.replace('out vec4 fragColor;',functions+'\nout vec4 fragColor;').replace('sceneFlags.x==1.0 || sceneFlags.x>=3.0','sceneFlags.x==1.0 || sceneFlags.x==3.0')
(p/'kyant_widget_snapshot.frag').write_text(s)
tool=root/'analysis/mi-gallery-20261018/flutter-tools'
subprocess.run([str(tool/'impellerc.exe'),'--runtime-stage-vulkan','--runtime-stage-gles','--iplr','--entry-point-prefix=home_'+hashlib.sha256(s.encode()).hexdigest()[:16]+'_','--input='+str(p/'kyant_widget_snapshot.frag'),'--sl='+str(out/'kyant-widget-snapshot.iplr'),'--spirv='+str(out/'kyant-widget-snapshot.spv'),'--include='+str(tool/'shader_lib')],check=True)
blob=(out/'kyant-widget-snapshot.iplr').read_bytes();h='#pragma once\nstatic const unsigned char kHomeKyantShader[]={'+','.join(map(str,blob))+'};\n';offset=0;constants={}
for m in re.finditer(r'uniform\s+(float|vec[234])\s+(\w+)\s*(?:\[(\d+)\])?\s*;',s):
 constants[m[2]]=offset//4;h+=f'static constexpr unsigned kHome_{m[2]}={offset//4};\n';offset+=(1 if m[1]=='float'else int(m[1][-1]))*int(m[3]or 1)*4
old=(p/'kyant_shader_v64.generated.h').read_text()
for name,value in constants.items():assert re.search(r'kHome_'+name+r'=(\d+);',old)[1]==str(value),name
assert offset==560;h+=f'static constexpr unsigned kHomeUniformBytes={offset};\n';(p/'kyant_shader_widget_snapshot.generated.h').write_text(h)
print('PASS shader Vulkan/GLES; unchanged560-byte uniform ABI;',len(blob),'bytes')
