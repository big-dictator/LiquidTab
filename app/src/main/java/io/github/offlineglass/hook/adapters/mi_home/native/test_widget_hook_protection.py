from pathlib import Path
import re
p=Path(__file__).resolve().parent/'payload';defs={}
for f in p.glob('*.generated.h'):
 for n,v in re.findall(r'(?:constexpr|const)\s+(?:unsigned|uintptr_t|int|uint64_t)\s+(k\w+)\s*=\s*(0x[0-9a-fA-F]+|[0-9]+)',f.read_text()):defs[n]=int(v,0)
roles=(p/'material_roles_v58.cpp').read_text();guard=(p/'cold_code_guard_settings_v33.cpp').read_text();protected={defs[n]//4096 for n in re.findall(r'dart\+(k\w+)',guard)if n in defs}
active=re.findall(r'\{(k\w+),reinterpret_cast<void\*>\(',roles);missing=[n for n in active if n not in defs or defs[n]//4096 not in protected];assert not missing,missing
print('PASS protected pages cover',len(active),'active Dart material hooks')
assert 'engine+kWidgetSnapshot_call' in guard
print('PASS native cached-image capture call is protected')
