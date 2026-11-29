"""Bind shortcut-scene params to the actual launcher blur controller.

The older window-blur route is not used by this launcher's long press scene.
Verify the fresh parameter store, signal handler call, and controller consumer.
"""
from pathlib import Path
import argparse,hashlib,json,lzma,struct
from resolve_contract import Elf,ContractError,unique

def resolve(data, semantic_symbols=None):
    e=Elf(data)
    symbols=semantic_symbols if semantic_symbols is not None else Elf(lzma.decompress(e.section_bytes(e.sections['.gnu_debugdata']))).symbols()
    def method(name):
        _,pc,size,_=unique(symbols,name)
        start=e.file_offset(pc,size)
        return pc,size,data[start:start+size]
    def words(pc,size):return struct.unpack('<'+'I'*(size//4),data[e.file_offset(pc,size):e.file_offset(pc,size)+size])
    params,size,body=method('BlurLayerParams.getShortcutShowParams')
    # A native allocation followed by the first unboxed-double store. Other
    # parameter stores are identified by allocation layout, not fixed offsets.
    stores=[params+i for i in range(0,len(body)-3,4) if struct.unpack_from('<I',body,i)[0]==0xfc007000]
    if len(stores)!=1:raise ContractError('shortcut blur-radius store is ambiguous')
    target=stores[0]
    if not any(pc<target for pc,_ in e.calls(params,size)):raise ContractError('parameter allocation must precede store')
    setters=[s for s in symbols if s[0]=='LauncherBlurGetxController.blurRadius=']
    _,setter,setter_size,_=unique(setters,'LauncherBlurGetxController.blurRadius=')
    if words(setter,16)[-1]!=0xfc1f03a0:raise ContractError('blur controller double argument ABI changed')
    _,setto,setto_size,_=unique(symbols,'LauncherBlurGetxController.setTo')
    consumers=[pc for pc,dst in e.calls(setto,setto_size) if dst==setter]
    if len(consumers)!=1 or words(consumers[0]-8,8)!=(0xfc407020,0xf85f83a1):
        raise ContractError('controller must consume the parameter first double')
    handlers=[s for s in symbols if s[0]=='BlurViewsSceneAnimator._handleBlurSignal' and s[2]>128]
    if len(handlers)!=1:raise ContractError('scene signal handler is ambiguous')
    _,handler,handler_size,_=handlers[0]
    if sum(dst==params for _,dst in e.calls(handler,handler_size))!=2:
        raise ContractError('shortcut scene parameter calls changed')
    # Verify adjacent stores for dimming and scene scale in the same freshly
    # allocated parameter object, then verify setTo reads the second double.
    dim_stores=[params+i for i in range(0,len(body)-3,4) if struct.unpack_from('<I',body,i)[0]==0xfc00f000]
    scale_stores=[params+i for i in range(0,len(body)-3,4) if struct.unpack_from('<I',body,i)[0]==0xfc017000]
    if len(dim_stores)!=1 or len(scale_stores)!=1 or dim_stores[0]!=target+8 or scale_stores[0]!=target+20:
        raise ContractError('shortcut dim/scale allocation layout changed')
    _,dim_setter,dim_size,_=unique(symbols,'LauncherBlurGetxController.dimming=')
    if words(dim_setter,16)[-1]!=0xfc1f03a0:raise ContractError('dimming double ABI changed')
    dim_consumers=[pc for pc,dst in e.calls(setto,setto_size) if dst==dim_setter]
    if len(dim_consumers)!=1 or words(dim_consumers[0]-8,8)!=(0xfc40f020,0xf85f83a1):
        raise ContractError('controller must consume the second parameter double')
    _,build,bsize,_=unique(symbols,'_LauncherBlurWidgetState.build')
    _,multiply,msize,_=unique(symbols,'_LauncherBlurWidgetState._multiplyAlphaWithColor')
    _,basecolor,_,_=unique(symbols,'LauncherBlurGetxController.baseColor')
    if not 0<multiply-build<0x4000:raise ContractError('launcher backdrop closure region changed')
    calls=[pc for pc,dst in e.calls(build+bsize,multiply-build-bsize) if dst==basecolor]
    if len(calls)!=1:raise ContractError('launcher backdrop color producer ambiguous')
    gates=[p+24 for p in range(calls[0],multiply-28,4) if words(p,28)[0]==0xfc407000 and words(p,28)[2:]==(0x6e211c21,0x1e612000,0x910082d0,0x9100c2d1,0x9a91c202)]
    if len(gates)!=1:raise ContractError('backdrop radius-only visibility gate ambiguous')
    gate=gates[0]
    if sum(dst==multiply for pc,dst in e.calls(gate,0x300))!=2:raise ContractError('backdrop gate color consumer changed')
    # The second Rx value is dimming (clamped 0..1); its boxed spill precedes
    # the scale read and the radius-only visibility test.
    rx_value=unique(symbols,'RxObjectMixin.value')[1]
    rx=[pc for pc,dst in e.calls(calls[0],gate-calls[0]) if dst==rx_value]
    if len(rx)!=3:raise ContractError('backdrop radius/dim/scale Rx relationship changed')
    spill=words(rx[2]-4,4)[0]
    if spill&0xffe00fff!=0xf80003a0:raise ContractError('boxed dimming spill changed')
    dim_spill=(spill>>12)&511;dim_spill=dim_spill-512 if dim_spill&256 else dim_spill
    color_calls=[pc for pc,dst in e.calls(gate,0x300) if dst==multiply]
    dim_word=words(color_calls[0]-4,4)[0]
    if dim_word&0xffe00fff!=0xfc0003a2:raise ContractError('native animated dim spill changed')
    color_dim_spill=(dim_word>>12)&511;color_dim_spill=color_dim_spill-512 if color_dim_spill&256 else color_dim_spill
    context_word=words(gate+4,4)[0]
    if context_word&0xffe00fff!=0xf84003a3:raise ContractError('backdrop context spill changed')
    context_spill=(context_word>>12)&511;context_spill=context_spill-512 if context_spill&256 else context_spill
    _,mode_setter,_,_=unique(symbols,'LauncherBlurGetxController._blurMode=')
    mode_word=words(mode_setter+12,4)[0];base_word=words(basecolor,4)[0]
    if mode_word&0xffe00fff!=0xb8400022 or base_word!=mode_word:raise ContractError('scene mode getter/setter disagree')
    mode_field=(mode_word>>12)&511
    # Both folder and app menu signals feed the same mode into _toggleBlur.
    _,toggle,toggle_size,_=unique(symbols,'BlurViewsSceneAnimator._toggleBlur')
    mode_pools=[]
    immediate_flags=[]
    for pc,dst in e.calls(handler,handler_size):
        if dst!=params:continue
        routes=[p for p,t in e.calls(pc,0x50)if t==toggle]
        if len(routes)!=1:raise ContractError('menu scene route ambiguous')
        route=routes[0];hi,lo=words(route-20,8)
        if words(route-12,4)!=(0x910082c5,):
            raise ContractError('shortcut immediate flag producer changed')
        immediate_flags.append(route-12)
        if hi&0xffc003ff!=0x91400362 or lo&0xffc003ff!=0xf9400042:raise ContractError('menu mode pool producer changed')
        mode_pools.append(((hi>>10)&4095)*4096+((lo>>10)&4095)*8)
    if len(mode_pools)!=2 or len(set(mode_pools))!=1:raise ContractError('folder/app shortcut modes disagree')
    allocs=[]
    for pc,dst in e.calls(multiply,msize):
        lo,hi=words(dst,8)
        if lo&0xffe0001f==0xd2800002 and hi&0xffe0001f==0xf2a00002:allocs.append((((lo>>5)&65535)|(((hi>>5)&65535)<<16)))
    if len(allocs)!=1:raise ContractError('native color allocation ambiguous')
    color=dict(dimSpill=color_dim_spill,contextSpill=context_spill,controllerField=19,modeField=mode_field,modePool=mode_pools[0],colorCid=allocs[0]>>12,colorTag=allocs[0])
    # Context controller field is shared by the original baseColor invocation.
    if words(calls[0]-44,4)[0]!=0xb8413041:raise ContractError('native controller context field changed')
    _,rx_greater,_,_=unique(symbols,'RxNumExt|>')
    visibility_calls=[pc for pc,dst in e.calls(gate,multiply-gate)if dst==rx_greater]
    if len(visibility_calls)!=2:raise ContractError('native final Visibility gates ambiguous')
    _,visibility,_,_=unique(symbols,'Visibility.build')
    if words(visibility+16,4)[0]!=0xb8413020:raise ContractError('Visibility.visible field changed')
    # Both native branches carry the bool result to Visibility.visible, while
    # dimming was already saved as the unboxed original animation sample.
    for pc in visibility_calls:
        if words(pc-4,4)[0]!=0xf942d764:raise ContractError('Visibility radius comparator ABI changed')
    def allocation_tag(dst):
        lo,hi,branch=words(dst,12)
        if lo&0xffe0001f==0xd2800002 and hi&0xffe0001f==0xf2a00002 and branch>>26==5:
            return (lo>>5&65535)|((hi>>5&65535)<<16)
        return None
    _,container,container_size,_=unique(symbols,'Container.build')
    _,padding,_,_=unique(symbols,'Container._paddingIncludingDecoration')
    _,direction,_,_=unique(symbols,'Directionality.maybeOf')
    padding_call=[p for p,t in e.calls(container,container_size)if t==padding]
    direction_call=[p for p,t in e.calls(container,container_size)if t==direction]
    if len(padding_call)!=1 or len(direction_call)!=1:raise ContractError('native Container wrapper order changed')
    colored=[];expand=[]
    for pc,dst in e.calls(container,container_size):
        tag=allocation_tag(dst)
        if tag is None:continue
        if padding_call[0]<pc<direction_call[0] and words(pc-20,4)[0]==0xb8417002 and words(pc+4,24)[0]==0xaa0003e1 and words(pc+4,24)[2:5]==(0xb800f020,0xf85e03a0,0xb800b020):colored.append(tag)
        w=words(pc+4,20)
        if pc<padding_call[0] and w[0]==0xaa0003e1 and w[1]&0xffc003ff==0x91400360 and w[2]&0xffc003ff==0xf9400000 and w[4]==0xb800f020:
            expand.append((tag,((w[1]>>10)&4095)*4096+((w[2]>>10)&4095)*8))
    if len(colored)!=1 or len(expand)!=1:raise ContractError(('native color/expand wrapper allocation ambiguous',colored,expand))
    for name in ['ColoredBox.createRenderObject','ConstrainedBox.createRenderObject','IgnorePointer.createRenderObject']:
        _,pc,_,_=unique(symbols,name)
        if words(pc+12,4)[0]!=0xb840f020:raise ContractError(name+' property consumer changed')
    _,scroll,scroll_size,_=unique(symbols,'ScrollableState.build');ignore=[]
    for pc,dst in e.calls(scroll,scroll_size):
        tag=allocation_tag(dst)
        if tag is None:continue
        w=words(pc+4,32)
        if w[0]==0xaa0003e1 and w[3]==0xb800f020 and w[5]==0xb800b020 and w[7]==0xb8007020:ignore.append(tag)
    if len(ignore)!=1:raise ContractError('native keyed IgnorePointer allocation ambiguous')
    returns=[p for p in range(gate,multiply-12,4)if words(p,12)==(0xaa1d03ef,0xa8c179fd,0xd65f03c0) and (words(p-4,4)[0]==0xb802b001 or words(p-8,8)==(0xb802b028,0xaa0103e0))]
    if len(returns)!=2:raise ContractError('native background Visibility return joins ambiguous')
    visibility_tags=[]
    for end in returns:
        call=e.calls(gate,end-gate)[-1];tag=allocation_tag(call[1])
        if tag is None:raise ContractError('Visibility return allocation changed')
        visibility_tags.append(tag)
    if len(set(visibility_tags))!=1:raise ContractError('native Visibility result types disagree')
    space=[]
    for pc in range(multiply,multiply+msize-8,4):
        hi,lo,store=words(pc,12)
        if hi&0xffc003ff==0x91400361 and lo&0xffc003ff==0xf9400021 and store==0xb8027001:
            space.append(((hi>>10)&4095)*4096+((lo>>10)&4095)*8)
    if len(space)!=1:raise ContractError('native ColorSpace initializer changed')
    color.update(visibilityCid=visibility_tags[0]>>12,colorSpacePool=space[0],coloredTag=colored[0],ignoreTag=ignore[0],expandTag=expand[0][0],expandPool=expand[0][1])
    entries={'BackdropWrapFirst':returns[0],'BackdropWrapSecond':returns[1],'BackdropVisibleFirst' :visibility_calls[0]+4,'BackdropVisibleSecond':visibility_calls[1]+4,'BackdropDimColorFirst' :color_calls[0]+4,'BackdropDimColorSecond':color_calls[1]+4,'LauncherBackdropVisible':gate,'ShortcutSceneRadius':target,'SceneRadiusObserve':setter+12,
             'ShortcutSceneDim':dim_stores[0],'ShortcutSceneScale':scale_stores[0]}
    _,animate,_,_=unique(symbols,'LauncherBlurGetxController.animTo')
    if not any(t==animate for _,t in e.calls(toggle,toggle_size)) or not any(t==setto for _,t in e.calls(toggle,toggle_size)):
        raise ContractError('shortcut transition dispatch changed')
    _,capability,capability_size,_=unique([row for row in symbols if row[2]>128],'BlurViewsSceneAnimator._handleBlurCapabilityChanged')
    cap_calls=e.calls(capability,capability_size)
    cap_routes=[route for pc,dst in cap_calls if dst==params
                for route,target in cap_calls if pc<route<=pc+32 and target==toggle]
    if len(cap_routes)!=1:raise ContractError('shortcut capability reapply route ambiguous')
    cap=cap_routes[0]-8
    if words(cap,4)!=(0x9100c2c5,) or words(cap-8,8)!=words(immediate_flags[0]-8,8):
        raise ContractError('shortcut capability reapply flag or mode changed')
    entries.update(ShortcutAnimateFirst=immediate_flags[0],ShortcutAnimateSecond=immediate_flags[1],
                   ShortcutAnimateCapability=cap)
    return {'sourceSha256':hashlib.sha256(data).hexdigest(),'dimSpill':dim_spill,'color':color,'entries':{
        key:{'address':pc,'bytes':list(data[e.file_offset(pc,24):e.file_offset(pc,24)+24])} for key,pc in entries.items()}}

def header(result):
    lines=['#pragma once','#include <stdint.h>',f'#define HOME_BACKDROP_DIM_SPILL {result["dimSpill"]}']
    lines += [f'static constexpr long kBackdropColor{key}={value};' for key,value in result['color'].items()]
    for name,row in result['entries'].items():
        lines += [f'static constexpr uintptr_t k{name}=0x{row["address"]:x};',
                  f'static constexpr unsigned char k{name}Bytes[]={{'+','.join(map(str,row['bytes']))+'};']
    return '\n'.join(lines)+'\n'
if __name__=='__main__':
    p=argparse.ArgumentParser();p.add_argument('elf',type=Path);p.add_argument('out',type=Path);a=p.parse_args()
    result=resolve(a.elf.read_bytes());a.out.write_text(header(result),encoding='utf-8')
    a.out.with_name('scene_menu_spill.generated.inc').write_text(f'#define HOME_BACKDROP_DIM_SPILL {result["dimSpill"]}\n#define HOME_BACKDROP_COLOR_DIM_SPILL {result["color"]["dimSpill"]}\n#define HOME_BACKDROP_CONTEXT_SPILL {result["color"]["contextSpill"]}\n#define HOME_BACKDROP_CONTROLLER_FIELD {result["color"]["controllerField"]}\n#define HOME_BACKDROP_MODE_FIELD {result["color"]["modeField"]}\n#define HOME_BACKDROP_MODE_POOL_HIGH {result["color"]["modePool"]>>12}\n#define HOME_BACKDROP_MODE_POOL_LOW {result["color"]["modePool"]&4095}\n',encoding='utf-8')
    with a.out.with_name('scene_menu_spill.generated.inc').open('a',encoding='utf-8') as out:
        for key in ['colorTag','coloredTag','ignoreTag','expandTag','expandPool','colorSpacePool']:
            out.write(f'#define HOME_BACKDROP_{key.upper()} {result["color"][key]}\n')
    a.out.with_suffix('.json').write_text(json.dumps(result,indent=2)+'\n',encoding='utf-8')
