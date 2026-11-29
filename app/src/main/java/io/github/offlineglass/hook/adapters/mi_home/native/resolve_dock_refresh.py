"""Derive a Dock-only rebuild through existing framework callback frames."""
from pathlib import Path
import struct,lzma,json,sys
from resolve_contract import Elf,unique,ContractError

def resolve(data, symbols=None):
    e=Elf(data)
    s=symbols if symbols is not None else Elf(lzma.decompress(e.section_bytes(e.sections['.gnu_debugdata']))).symbols()
    checks=set()
    def words(a,z):return struct.unpack('<'+'I'*(z//4),data[e.file_offset(a,z):e.file_offset(a,z)+z])
    def definition(n):
        _,a,z,_=unique(s,n);checks.add(a);return a,z
    def pattern(n,p):
        a,z=definition(n);w=words(a,z);hits=[a+i*4 for i in range(len(w)-len(p)+1) if tuple(w[i:i+len(p)])==tuple(p)]
        if len(hits)!=1:raise ContractError((n,'instruction contract',hits))
        checks.add(hits[0]);return hits[0]
    def allocator(n):
        a,z=definition(n)
        for site,t in e.calls(a,z):
            x,y,b=words(t,12)
            if x&0xffe0001f==0xd2800002 and y&0xffe0001f==0xf2a00002 and b>>26==5:
                checks.add(t);return ((((x>>5)&65535)|(((y>>5)&65535)<<16))>>12)
        raise ContractError((n,'allocator'))
    obx=allocator('ObxWidget.createState');hotseat=allocator('HotseatWidget.createState');subscription=allocator('GetStream.listen')
    ai,az=definition('ObxState.initState');closure_alloc=e.calls(ai,az)[0][1];cx,cy=words(closure_alloc+24,8)
    if cx&0xffe0001f!=0xd2800004 or cy&0xffe0001f!=0xf2a00004:raise ContractError('closure allocation tag')
    closure=((((cx>>5)&65535)|(((cy>>5)&65535)<<16))>>12);checks.add(closure_alloc+24)
    # These are original Dart frames. Only an existing registered callback is
    # supplied to an existing nullable local; C++ never calls managed code.
    choose=pattern('BuildOwner.buildScope',[0xaa1603e3,0xf81783a3])
    invoke=pattern('BuildOwner.buildScope',[0xf90001e1,0xaa0103e0,0xf9405364,0xf841f002,0xd63f0040])+8
    # The second outgoing word is an exception-only local, overwritten before
    # any catch use. Normal frame/local pointers and original SP stay intact.
    a,z=definition('BuildOwner.buildScope')
    if words(a+8,4)!=(0xd102a1ef,):raise ContractError('buildScope frame capacity')
    definition('ObxState.initState');definition('LightSubscription.onData')
    if not any(words(t,4)==(0xb801b040,) for t in range(*[definition('LightSubscription.onData')[0],definition('LightSubscription.onData')[0]+60],4)):
        raise ContractError('subscription callback field')
    callbacks=[(a,z) for n,a,z,t in s if n=='ObxState._updateTree' and z==40]
    if len(callbacks)!=1:raise ContractError('bound Obx callback is ambiguous')
    bound,bz=callbacks[0];checks.add(bound)
    if words(bound,20)!=(0xa9bf79fd,0xaa0f03fd,0xf9400fa0,0xb8417001,0x8b1c8021):raise ContractError('bound callback context and arity')
    cbdesc=pattern('GetStream._notifyData',[0xa90001f0,0xf9412364,0xf841f002,0xd63f0040])+4
    descriptor=(words(cbdesc,4)[0]>>10&4095)*8
    # Parent Obx builder is the unique actual caller of Dock center location.
    center,_=definition('HotseatLayerGetxController.getCenterLocation')
    section=e.sections['.text'];code=e.section_bytes(section);base=section[3];sites=[]
    for i in range(0,len(code)-3,4):
        w=struct.unpack_from('<I',code,i)[0]
        if w>>26==0x25:
            imm=w&0x3ffffff;imm=imm-(1<<26) if imm&(1<<25) else imm
            if base+i+imm*4==center:sites.append(base+i)
    if len(sites)!=1:raise ContractError(('Dock parent call',sites))
    starts=[pc for pc in range(sites[0]-4,sites[0]-512,-4) if words(pc,8)==(0xa9bf79fd,0xaa0f03fd)]
    if not starts:raise ContractError('Dock parent closure frame')
    builder=starts[0];checks.add(builder)
    # A separate, registered reactive callback owns the cached LayerPosition.
    set_position,_=definition('LayerPositionMixin.setLayerPosition');total_margin,_=definition('HotseatLayerGetxController._getTotalHotSeatsMarginBottom');grid,_=definition('GridController.currentConfig')
    height_getter,_=definition('GridController.hotSeatsHeight')
    position=[]
    for i in range(0,len(code)-3,4):
        w=struct.unpack_from('<I',code,i)[0]
        if w>>26!=0x25:continue
        imm=w&0x3ffffff;imm=imm-(1<<26) if imm&(1<<25) else imm
        if base+i+imm*4!=set_position:continue
        starts=[pc for pc in range(base+i-4,max(base,base+i-1024),-4) if words(pc,8)==(0xa9bf79fd,0xaa0f03fd)]
        if not starts:continue
        start=starts[0];calls=e.calls(start,base+i-start+4)
        if len(calls)!=4 or calls[0][1]!=total_margin or words(start+12,4)!=(0xf9400fa0,):continue
        read,producer=calls[1]
        if (producer==grid and words(read+4,4)==(0xfc44b001,)) or (
            producer==height_getter and words(read+4,4)==(0x4ea01c01,)):
            position.append((start,calls[0][0]+4,words(read+4,4)[0]))
    if len(position)!=1:raise ContractError(('Dock dimension callback',position))
    position_callback,position_return,height_operand=position[0];checks.update([position_callback,position_return])
    # Prove capture equivalence before coalescing duplicate registrations:
    # the callback reads only Context.owner and Context.grid, ignores its event,
    # and updates that owner's position through the four verified native calls.
    shape=[0xa9bf79fd,0xaa0f03fd,0xd10061ef,0xf9400fa0,0xb8417002,0x8b1c8042,0xf81f03a2,0xb840f040,0x8b1c8000,0xaa0003e1,0xf81f83a0,None,0xf85f03a0,0xfc1e83a0,0xb8413001,0x8b1c8021,None,height_operand,0xfc5e83a0,0xaa1603e1,None,0xf85f83a1,0xaa0003e2,None,0xaa1603e0,0xaa1d03ef,0xa8c179fd,0xd65f03c0]
    if any(expected is not None and actual!=expected for actual,expected in zip(words(position_callback,len(shape)*4),shape)):raise ContractError('position callback capture/event contract')
    checks.update(position_callback+offset for offset in [24,48,72,88])
    # onDim is the item-change listener; it is NOT the cached-position listener.
    # The unique everAll registration retains its Worker in a controller list.
    # Prove the list producer, registration result and list-append consumer.
    init,iz=definition('HotseatLayerGetxController.onInit');ever_all,_=definition('everAll')
    registration=[site for site,t in e.calls(init,iz) if t==ever_all]
    if len(registration)!=1:raise ContractError('Dock position listener registration')
    registration=registration[0];w=words(registration+4,24)
    if w[0]!=0xaa0003e2 or w[1]&0xffe00fff!=0xf84003a0 or w[2]!=0xf81f03a2 or w[3:]!=(0xb840b001,0xb840f003,0x8b1c8063):raise ContractError('Dock worker list append')
    local=(w[1]>>12)&511
    producers=[]
    for pc in range(init,registration,4):
        a,b,c,d=words(pc,16)
        if a&0xffe0001f==0xd2800011 and b==0xb8716864 and c==0x8b1c8084 and d&0xffe00fff==0xf80003a4 and (d>>12)&511==local:producers.append(pc)
    if len(producers)!=1:raise ContractError(('Dock worker list producer',producers))
    producer=producers[0];worker_field=words(producer,4)[0]>>5&65535;checks.update([producer,registration-12,registration+4])
    alloc_site=registration-12;alloc_target=e.calls(alloc_site,4)
    if len(alloc_target)!=1 or words(alloc_target[0][1]+24,8)!=(cx,cy) or words(registration-8,8)!=(0xf85d03a1,0xaa0003e2):raise ContractError('registered original position closure')
    worker=allocator('everAll')
    if worker!=allocator('ever'):raise ContractError('reactive Worker allocation class')
    # everAll owns a dispose closure. Its context directly retains the
    # registered handler before the list of subscriptions. Verify that
    # relationship at both construction and the disposer.
    cancel,_=definition('everAll.cancel')
    if words(cancel+12,20)!=(0xf9400ba0,0xb8417001,0x8b1c8021,0xb8413022,0x8b1c8042):
        raise ContractError('everAll dispose context changed')
    ever,ez=definition('everAll')
    # The incoming handler is saved in -16 and copied into the first Context
    # capture immediately after allocating that Context.
    retain=[p for p in range(ever+8,ever+ez-12,4) if words(p,12)==(0xf85f03a0,0xf81e83a3,0xb800f060)]
    if len(retain)!=1 or words(retain[0]-16,4)!=(0xf81f03a2,):
        raise ContractError('everAll handler retention changed')
    checks.update([cancel+12,retain[0]-16,retain[0]])
    pattern('Worker.dispose',[0xb8407020,0x8b1c8000,0xf90001e0])
    # Context class comes from the shared allocator. Runtime only READS original
    # registered objects; it never creates a managed object or calls Dart.
    _,context_alloc=e.calls(init,32)[0];context_words=words(context_alloc,72)
    if context_words[:4]!=(0xd28003e2,0x8b010842,0x927cec42,0xf9403340):raise ContractError('Context allocator size/TLAB')
    if context_words[14]&0xffe0001f!=0xd2800010 or context_words[15]&0xffe0001f!=0xf2a00010:raise ContractError('Context allocation tag')
    context_tag=((context_words[14]>>5)&65535)|(((context_words[15]>>5)&65535)<<16)
    checks.update([context_alloc,context_alloc+56])
    # Dock layout must use the live menu visibility Rx, not the last painted
    # backdrop mode. Both the native visibility predicate and onHide agree.
    showing,show_size=definition('ShortcutMenuHelper.isShortcutMenuShowing')
    hide,hide_size=definition('ShortcutMenuGetXController.onHide')
    rx,rx_size=definition('RxObjectMixin.value')
    menu_slot=menu_field=menu_value=0
    getter=[site for site,dst in e.calls(showing,show_size) if dst==rx]
    if len(getter)==1:
        read,extend,_,flag=words(getter[0]-8,16)
        static_reads=[pc for pc in range(showing,getter[0]-8,4)
                      if words(pc,4)==(0xf9403f40,) and words(pc+4,4)[0]&0xffc003ff==0xf9400000
                      and words(pc+8,4)==(0x6b16001f,)]
        closes=[pc for pc in range(hide,hide+hide_size-16,4)
                if words(pc,12)==(read,extend,0x9100c2c2)]
        if len(static_reads)==1 and len(closes)==1 and read&0xffe00fff==0xb8400001 and extend==0x8b1c8021 and flag&0xfff8001f==0x37200000:
            menu_slot=((words(static_reads[0]+4,4)[0]>>10)&4095)*8
            menu_field=(read>>12)&511
            checks.update([static_reads[0],getter[0]-8,closes[0]])
    value_reads=[pc for pc in range(rx,rx+rx_size-20,4)
                 if words(pc,4)[0]&0xffe00fff==0xb8400020 and words(pc+4,4)==(0x8b1c8000,)
                 and words(pc+20,4)==(0xaa1d03ef,)]
    if len(value_reads)==1:
        menu_value=(words(value_reads[0],4)[0]>>12)&511
        checks.add(value_reads[0])
    else:menu_slot=menu_field=0
    # The native fallback needs the exact Function used at registration and
    # the same current GridController that the native callback captures.
    function_hi,function_lo=words(alloc_site-8,8)
    if function_hi&0xffc003ff!=0x91400361 or function_lo&0xffc003ff!=0xf9400021:
        raise ContractError('position handler Function pool load changed')
    function_pool=((function_hi>>10)&4095)*4096+((function_lo>>10)&4095)*8
    grid_slot=None
    refresh_pool=[]
    if height_operand==0x4ea01c01:
        getter=words(height_getter+12,12)
        captures=[p for p in range(init,alloc_site-12,4) if words(p,12)==getter]
        if len(captures)!=1 or getter[0]!=0xf9403f40 or getter[1]&0xffc003ff!=0xf9400000 or getter[2]!=0x6b16001f:
            raise ContractError('native position grid owner is not the same current grid')
        grid_slot=((getter[1]>>10)&4095)*8
        if words(context_alloc+16,12)!=(0x8b000043,0xf9403750,0xeb10007f):
            raise ContractError('native Context allocation bounds changed')
        checks.update([height_getter+12,captures[0],alloc_site-8,context_alloc+16,alloc_target[0][1]+36,alloc_target[0][1]+60])
        # The handler is registered through the native closure allocator. Some
        # snapshots attach it to a separate Worker. Enumerate only onInit's
        # actual Context(owner, grid) closure allocations; the live Function
        # entry must uniquely equal the verified position writer.
        for site,destination in e.calls(init,iz):
            if destination!=alloc_target[0][1]:continue
            block=words(site-16,16)
            load_pairs=[(hi,lo) for hi,lo in zip(block,block[1:])
                        if hi&0xffc003ff==0x91400361 and lo&0xffc003ff==0xf9400021]
            if len(load_pairs)!=1 or 0xf85f03a2 not in block:continue
            hi,lo=load_pairs[0]
            refresh_pool.append(((hi>>10)&4095)*4096+((lo>>10)&4095)*8)
            checks.add(site-16)
        if not 1<=len(refresh_pool)<=16 or len(set(refresh_pool))!=len(refresh_pool):
            raise ContractError('position handler Function producers ambiguous')
    position_height_return=position_callback+68 if height_operand==0x4ea01c01 else 0
    if position_height_return:
        checks.add(position_height_return+8)
    return {'choose':choose,'invoke':invoke,'obx_cid':obx,'hotseat_cid':hotseat,'subscription_cid':subscription,'closure_cid':closure,'bound_callback':bound,'parent_builder':builder,'callback_descriptor':descriptor,'position_callback':position_callback,'position_return':position_return,'position_height_return':position_height_return,'worker_field':worker_field,'worker_cid':worker,'context_cid':context_tag>>12,'dispose_entry':cancel,'grid_slot':grid_slot,'function_pool':function_pool,'refresh_pool':refresh_pool,'context_tag':context_tag,'closure_tag':((cx>>5)&65535)|(((cy>>5)&65535)<<16),'menu_slot':menu_slot,'menu_field':menu_field,'menu_value':menu_value,'registration':registration,'worker_producer':producer,'checks':[(a,data[e.file_offset(a,24):e.file_offset(a,24)+24].hex()) for a in sorted(checks)]}

def emit(source,output):
    r=resolve(Path(source).read_bytes());p=Path(output)
    h='#pragma once\n#include <stdint.h>\n'
    for name,key in [('kDockRefreshChoose','choose'),('kDockRefreshInvoke','invoke'),('kDockObxStateCid','obx_cid'),('kDockHotseatStateCid','hotseat_cid'),('kDockSubscriptionCid','subscription_cid'),('kDockClosureCid','closure_cid'),('kDockBoundCallback','bound_callback'),('kDockParentBuilder','parent_builder'),('kDockCallbackDescriptor','callback_descriptor'),('kDockPositionCallback','position_callback'),('kDockPositionReturn','position_return'),('kDockPositionWorkerField','worker_field'),('kDockWorkerCid','worker_cid'),('kDockContextCid','context_cid')]:h+=f'static constexpr uintptr_t {name}=0x{r[key]:x};\n'
    h+=f'static constexpr uintptr_t kDockPositionHeightReturn=0x{r["position_height_return"]:x};\n'
    h+=f'static constexpr uintptr_t kDockPositionHeightStore=0x{(r["position_height_return"]+8) if r["position_height_return"] else 0:x};\n'
    h+=f'static constexpr uintptr_t kDockPositionWorkerDispose=0x{r["dispose_entry"]:x};\n'
    for key in ['grid_slot','context_tag','closure_tag']:
        name=''.join(part.title() for part in key.split('_'))
        h+=f'static constexpr uintptr_t kDockPosition{name}=0x{r[key] or 0:x};\n'
    h+='static constexpr uintptr_t kDockPositionFunctionPools[]={'+','.join(map(hex,r['refresh_pool'] or [0]))+'};\n'
    h+=f'static constexpr uintptr_t kDockMenuControllerSlot={r["menu_slot"]},kDockMenuVisibilityField={r["menu_field"]},kDockMenuValueField={r["menu_value"]};\n'
    h+='struct DockRefreshCheck {uintptr_t offset;unsigned char bytes[24];};\nstatic constexpr DockRefreshCheck kDockRefreshChecks[]={\n'
    for a,b in r['checks']:h+='{0x%x,{%s}},\n'%(a,','.join(str(x) for x in bytes.fromhex(b)))
    (p/'dock_refresh.generated.h').write_text(h+'};\n');(p/'dock_refresh_asm.generated.inc').write_text(f'.equ DOCK_CALLBACK_DESCRIPTOR,0x{r["callback_descriptor"]:x}\n')
    return r
if __name__=='__main__':print(json.dumps(emit(*sys.argv[1:]),indent=2))
