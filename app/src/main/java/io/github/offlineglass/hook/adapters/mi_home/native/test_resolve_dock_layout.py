"""Current-input resolver tests; never deploy mutated evidence."""
from pathlib import Path
from tempfile import TemporaryDirectory
import sys,struct
from resolve_dock_layout import generate
source,scaffold=map(Path,sys.argv[1:3])
keep={'HotseatLayerGetxController._getTotalHotSeatsMarginBottom','HotseatLayerGetxController.calHotseatCenterPosition','HotSeatLayoutDelegate.cellLayout','HotSeatLayoutDelegate.shouldRelayout','GridController.dockCellHeight','PositionedDirectional.build','Positioned.applyParentData','_DockBackgroundViewState._buildStrategy','HotseatLayerGetxController.backgroundLayout','HotseatLayerGetxController.calculatePositionX','HotseatLayerGetxController.getCenterLocation','GridController.hotSeatsMarginBottom','GridController.currentConfig','WidgetLocationCalculator.calCenterLocation','Stack.createRenderObject','RenderStack.paint','PaintingContext.pushClipRect'}
with TemporaryDirectory() as temp:
    keep.update({'GridController.hotSeatsHeight','GridController.realScreenWidth','RxObjectMixin.value'})
    root=Path(temp)
    baseline=generate(source,scaffold,root/'baseline')
    renamed=generate(source,scaffold,root/'renamed',lambda rows:[(n if n in keep else 'opaque_'+str(i),a,z,t)for i,(n,a,z,t)in enumerate(rows)])
    assert baseline==renamed
    noise=generate(source,scaffold,root/'noise',lambda rows:rows+[('HotseatLayerGetxController.calculatePositionX',next(a for n,a,z,t in rows if n=='Positioned.applyParentData'),32,2)])
    assert noise==baseline
    def duplicate(rows):
        return rows+[next(s for s in rows if s[0]=='GridController.dockCellHeight')]
    try:generate(source,scaffold,root/'ambiguous',duplicate)
    except ValueError:pass
    else:raise AssertionError('ambiguous native role accepted')
    # Rebuilt class identity: the allocator still fulfills the same structural contract.
    from resolve_contract import Elf
    data=bytearray(source.read_bytes());elf=Elf(data);alloc=int(baseline['positionedAllocator'],16);off=elf.file_offset(alloc+4,4)
    word=struct.unpack_from('<I',data,off)[0];struct.pack_into('<I',data,off,word^(1<<5));rebuilt=root/'rebuilt.so';rebuilt.write_bytes(data)
    rebound=generate(rebuilt,scaffold,root/'rebound')
    assert rebound['positionedTag']!=baseline['positionedTag']
    assert rebound['xFullExit']==baseline['xFullExit']
    def duplicate_location(rows):
        return rows+[next(s for s in rows if s[0]=='HotseatLayerGetxController.getCenterLocation')]
    try:generate(source,scaffold,root/'ambiguous_location',duplicate_location)
    except ValueError:pass
    else:raise AssertionError('ambiguous Dock parent accepted')
    # The semantic parent must really feed its margin into the location calculator.
    data=bytearray(source.read_bytes());elf=Elf(data);site=int(baseline['outerMarginArgument'],16)
    struct.pack_into('<I',data,elf.file_offset(site,4),0xd503201f)
    changed=root/'changed-location.so';changed.write_bytes(data)
    try:generate(changed,scaffold,root/'broken_location')
    except AssertionError:pass
    else:raise AssertionError('broken margin argument contract accepted')
    for field,delta in [('clipNoneCompare',16),('buildReturn',32)]:
        data=bytearray(source.read_bytes());elf=Elf(data);site=int(baseline[field],16)+delta
        struct.pack_into('<I',data,elf.file_offset(site,4),0xd503201f);changed=root/('broken-'+field+'.so');changed.write_bytes(data)
        try:generate(changed,scaffold,root/('broken-'+field))
        except AssertionError:pass
        else:raise AssertionError('broken Dock clipping contract accepted')
print('PASS: native resolver, opaque rename, unrelated candidate, ambiguity rejection, rebuilt class rebind')
