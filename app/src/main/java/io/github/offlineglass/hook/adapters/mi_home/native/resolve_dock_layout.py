"""Resolve Dock layout from current semantic metadata and native call/field contracts.
Generated addresses/tags are execution handles for the validated input, never version maps.
"""
from pathlib import Path
import struct,lzma,json,re,hashlib,argparse
from resolve_contract import Elf,unique

def generate(source,scaffold,output,transform=None):
    p=Path(output)
    p.mkdir(parents=True,exist_ok=True)
    elf=Elf(source.read_bytes());symbols=Elf(lzma.decompress(elf.section_bytes(elf.sections['.gnu_debugdata']))).symbols();symbols=transform(symbols) if transform else symbols
    def code(a,n):o=elf.file_offset(a,n);return elf.data[o:o+n]
    def words(a,n):return struct.unpack('<'+'I'*(n//4),code(a,n))
    def select(name,pattern):
     _,a,s,_=unique(symbols,name);w=words(a,s);hits=[a+i*4 for i in range(len(w)-len(pattern)+1) if list(w[i:i+len(pattern)])==pattern];assert len(hits)==1,(name,hits);return hits[0]
    margin=select('HotseatLayerGetxController._getTotalHotSeatsMarginBottom',[0xfc407000,0xaa1d03ef,0xa8c179fd,0xd65f03c0])+4
    # Only the actual Dock parent location consumes this argument override.
    # Never scale the shared grid getter for workspace/folder/search consumers.
    _,location,location_size,_=unique(symbols,'HotseatLayerGetxController.getCenterLocation')
    _,grid_margin,_,_=unique(symbols,'GridController.hotSeatsMarginBottom')
    _,current_config,current_size,_=unique(symbols,'GridController.currentConfig')
    _,rx_value,rx_size,_=unique(symbols,'RxObjectMixin.value')
    _,real_width,real_width_size,_=unique(symbols,'GridController.realScreenWidth')
    cw=words(current_config,current_size)
    if cw[3]!=0xf9403f40 or cw[4]&0xffc003ff!=0xf9400000 or cw[5]!=0x6b16001f:
     raise ValueError('Grid controller isolate field unavailable')
    grid_slot=(cw[4]>>10&4095)*8
    if cw[-6]&0xffe00fff!=0xb8400001 or cw[-5]!=0x8b1c8021 or (current_config+current_size-16,rx_value) not in elf.calls(current_config,current_size):
     raise ValueError('Grid controller config ownership unavailable')
    rx_field=cw[-6]>>12&511
    rx_loads=[a for a in range(rx_value,rx_value+rx_size-12,4)
              if words(a,4)[0]&0xffe00fff==0xb8400020 and words(a+4,8)==(0x8b1c8000,0xf9402370)]
    if len(rx_loads)!=1:raise ValueError('Grid config Rx value field unavailable')
    value_field=words(rx_loads[0],4)[0]>>12&511
    widths={words(site+4,4)[0]>>12&511 for site,target in elf.calls(real_width,real_width_size)
            if target==current_config and words(site+4,4)[0]&0xffe00fe0==0xfc400000}
    if len(widths)!=1:raise ValueError('Grid config screen width field unavailable')
    width_field=widths.pop()
    _,height_getter,_,_=unique(symbols,'GridController.hotSeatsHeight')
    _,location_calculator,_,_=unique(symbols,'WidgetLocationCalculator.calCenterLocation')
    lcalls=elf.calls(location,location_size)
    outer_calls=[site for site,t in lcalls if t==grid_margin]
    height_calls=[(site,t) for site,t in lcalls if t in (current_config,height_getter)]
    assert len(outer_calls)==len(height_calls)==1
    height_site,height_target=height_calls[0]
    assert height_site<outer_calls[0]
    if height_target==current_config:
     assert words(height_site+4,4)[0]&0xffffffe0==0xfc44b000
    assert sum(t==location_calculator for _,t in lcalls)==1
    outer_margin=outer_calls[0]+4
    assert words(outer_margin,8)==(0x4ea01c03,0xfc5f83a0)
    assert outer_margin < next(site for site,t in lcalls if t==location_calculator)
    candidates=[s for s in symbols if s[0]=='HotseatLayerGetxController.calHotseatCenterPosition' and s[2]>64];assert len(candidates)==1
    _,ca,cs,_=candidates[0];cw=words(ca,cs);hits=[ca+i*4 for i in range(1,len(cw)-2) if list(cw[i:i+3])==[0xfc00f000,0xaa1d03ef,0xa8c179fd]];assert len(hits)==1;center=hits[0]-4
    assert words(center,4)==(0xfc5f03a0,)
    delegate=select('HotSeatLayoutDelegate.cellLayout',[0xfc42b0a0,0xfc1883a0]);_,da,ds,_=unique(symbols,'HotSeatLayoutDelegate.cellLayout')
    relayout=select('HotSeatLayoutDelegate.shouldRelayout',[0xaa1d03ef,0xa8c179fd,0xd65f03c0])
    # Actual native height is produced by the GridController.dockCellHeight call and saved in the original frame.
    _,hc,hs,_=unique(symbols,'GridController.dockCellHeight');assert any(t==hc for _,t in elf.calls(da,ds))
    _,pa,ps,_=unique(symbols,'PositionedDirectional.build');factories=[]
    for _,t in elf.calls(pa,ps):
     w=words(t,0x240)
     if all(x in w for x in [0xb8027001,0xb8023001,0xb8013001,0xb800b001]):factories.append(t)
    assert len(factories)==1,factories
    factory=factories[0];allocs=[]
    for site,t in elf.calls(factory,0x240):
     a,b,c=words(t,12)
     if a&0xffe0001f==0xd2800002 and b&0xffe0001f==0xf2a00002 and c>>26==5:allocs.append((site,t,((a>>5)&65535)|(((b>>5)&65535)<<16)))
    assert len(allocs)==1,allocs
    alloc_site,allocator,tag=allocs[0];assert (tag>>8)&15==3
    pool_add,pool_load=words(alloc_site-8,8)
    if pool_add&0xffc003ff!=0x91400361 or pool_load&0xffc003ff!=0xf9400021:
     raise ValueError('Positioned type argument producer changed')
    positioned_pool=((pool_add>>10)&4095)*4096+((pool_load>>10)&4095)*8
    _,apply,aps,_=unique(symbols,'Positioned.applyParentData')
    # This source path uses generic ParentDataWidget type arguments plus six nullable coordinate fields.
    assert words(allocator,4)[0]&31==2
    build=int(re.search(r'kScopeReturn = (0x[0-9a-f]+)',scaffold.read_text())[1],16)
    # The fresh native Stack owns only the Dock producer. Preserve its original
    # alignment/fit initialization, allow the background to reach the viewport
    # when the requested margin is smaller than the native parent inset.
    stack_init=words(build,36)
    assert stack_init[2]==0xb800f001 and stack_init[5]==0xb8017001 and stack_init[8]==0xb801b001
    for i in [0,3,6]:assert stack_init[i]&0xff8003ff==0x91000361 and stack_init[i+1]&0xffc003ff==0xf9400021
    _,stack_create,_,_=unique(symbols,'Stack.createRenderObject')
    _,stack_paint,stack_paint_size,_=unique(symbols,'RenderStack.paint')
    _,push_clip,_,_=unique(symbols,'PaintingContext.pushClipRect')
    assert any(t==push_clip for site,t in elf.calls(stack_paint,stack_paint_size))
    sw=words(stack_paint,stack_paint_size);clip_loads=[]
    for i in range(len(sw)-5):
     if sw[i]&0xffe00fff==0xb8400041 and sw[i+1]==0x8b1c8021 and sw[i+2]&0xff8003ff==0x91000370 and sw[i+3]&0xffc003ff==0xf9400210 and sw[i+4]==0x6b10003f and sw[i+5]&0xff00001f==0x54000000:
      later_load=sw[i]&~(31<<5)
      if not any(sw[j:j+2]==(later_load,0x8b1c8021) for j in range(i+6,min(i+80,len(sw)-1))):
       continue
      a,b=sw[i+2:i+4];clip_loads.append((stack_paint+i*4,(((a>>10)&4095)<<(12 if a&(1<<22) else 0))+((b>>10)&4095)*8))
    assert len(clip_loads)==1,clip_loads
    clip_site,clip_none_pool=clip_loads[0]
    _,background,bs,_=unique(symbols,'HotseatLayerGetxController.backgroundLayout')
    xdefs={a:s for name,a,s,t in symbols if name=='HotseatLayerGetxController.calculatePositionX' and s>0}
    xcalled=[(site,t) for site,t in elf.calls(background,bs) if t in xdefs];assert len(xcalled)==1
    background_return=xcalled[0][0]+4;xa=xcalled[0][1];xw=words(xa,xdefs[xa])
    xexits=[xa+i*4 for i in range(len(xw)-2) if list(xw[i:i+3])==[0xaa1d03ef,0xa8c179fd,0xd65f03c0]]
    assert len(xexits)==2,xexits
    xfull,xpacked=xexits
    assert words(xfull-4,4)==(0x1e622860,) and words(xpacked-4,4)==(0x1e612840,)
    checks={build,build+12,build+24,stack_create,clip_site,margin,center,delegate,pa,factory,allocator,alloc_site-8,apply,hc,xfull,xpacked,background_return,outer_margin,relayout,current_config,current_config+current_size-24,rx_loads[0],real_width}
    header='#pragma once\n#include <stdint.h>\n'
    for k,v in [('kDockBuild',build),('kDockBuildClipResume',build+32),('kDockMargin',margin),('kDockCenter',center),('kDockDelegate',delegate),('kDockPositionedTag',tag),('kDockXFull',xfull),('kDockXPacked',xpacked),('kDockBackgroundReturn',background_return),('kDockOuterMargin',outer_margin),('kDockShouldRelayout',relayout)]:header+=f'static constexpr uintptr_t {k}=0x{v:x};\n'
    header+='struct DockLayoutCheck{uintptr_t offset;unsigned char bytes[24];};\nstatic constexpr DockLayoutCheck kDockLayoutChecks[]={\n'
    for a in sorted(checks):header+='{0x%x,{%s}},\n'%(a,','.join(map(str,code(a,24))))
    header+='};\n';(p/'dock_layout.generated.h').write_text(header)
    # Resolve the producer's glass class from its verified semantic strategy construction.
    _,strategy,ss,_=unique(symbols,'_DockBackgroundViewState._buildStrategy')
    glass=[]
    for site,t in elf.calls(strategy,ss):
     if words(site+4,4)==(0xf801f01f,):
      a,b,c=words(t,12)
      if a&0xffe0001f==0xd2800002 and b&0xffe0001f==0xf2a00002 and c>>26==5:
       glass.append((((a>>5)&65535)|(((b>>5)&65535)<<16))>>12)
    assert len(glass)==1,glass
    # Assembler constants are generated from the same verified allocation contract.
    fields=f'.equ DOCK_GRID_SLOT,{grid_slot}\n.equ DOCK_GRID_RX_FIELD,{rx_field}\n.equ DOCK_RX_VALUE_FIELD,{value_field}\n.equ DOCK_SCREEN_WIDTH_FIELD,{width_field}\n'
    fields+=f'.equ DOCK_POSITIONED_POOL_PAGE,{positioned_pool>>12}\n.equ DOCK_POSITIONED_POOL_LOW,{positioned_pool&4095}\n'
    (p/'dock_layout_asm.generated.inc').write_text(f'.equ DOCK_POSITIONED_TAG,0x{tag:x}\n.equ DOCK_GLASS_CID,{glass[0]}\n.equ DOCK_CLIP_NONE_PAGE,0x{clip_none_pool>>12:x}\n.equ DOCK_CLIP_NONE_LOW,0x{clip_none_pool&4095:x}\n'+fields+'.macro DOCK_STACK_INIT\n'+''.join(f' .inst 0x{w:x}\n' for w in stack_init[:6])+'.endm\n')
    report={'sourceSha256':hashlib.sha256(elf.data).hexdigest(),'buildReturn':hex(build),'clipNonePool':hex(clip_none_pool),'clipNoneCompare':hex(clip_site),'totalMarginReturn':hex(margin),'centerYRead':hex(center),'delegateOffsetRead':hex(delegate),'positionedFactory':hex(factory),'positionedAllocator':hex(allocator),'positionedTag':hex(tag),'xFullExit':hex(xfull),'xPackedExit':hex(xpacked),'backgroundReturn':hex(background_return),'outerMarginArgument':hex(outer_margin),'geometry':'measured native outer margin times configured percentage; same margin for left/right/bottom; native parent, cell and hit geometry; no screenshot pixel constants'}
    (p/'dock-layout-contract.json').write_text(json.dumps(report,indent=2));return report

if __name__=='__main__':
    parser=argparse.ArgumentParser()
    parser.add_argument('source',type=Path)
    parser.add_argument('scaffold',type=Path)
    parser.add_argument('output',type=Path)
    args=parser.parse_args()
    print(json.dumps(generate(args.source,args.scaffold,args.output),indent=2))
