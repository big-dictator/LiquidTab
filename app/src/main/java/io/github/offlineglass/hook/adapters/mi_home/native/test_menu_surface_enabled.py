from pathlib import Path
p=Path(__file__).resolve().parent/'payload';s=(p/'material_roles_v54.S').read_text();c=(p/'material_roles_v54.cpp').read_text()
for name in ['mi_home_disable_create_hook','mi_home_disable_enabled_hook']:
 a=s.index(name+':');b=s.index('.size '+name,a);t=s[a:b];assert 'bl mi_home_keep_menu_surface' in t and 'add x9,x22,#32' in t and 'add x9,x22,#48' not in t
assert 'if(!own_transition())return false' in c
assert 'menu_animation_graph(f,h,signature)&&menu_animation_owned(signature)' in c
assert '{kWidgetTiming_source_join,reinterpret_cast' not in c
print('PASS menu-owned surface stays enabled; native mode gate / ownership / foreground isolation preserved')
