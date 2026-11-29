"""Resolve the actual shortcut signal -> whole-window blur route from current ELF.

Stable semantic debug metadata plus unique call/register contracts only. Generated
addresses are handles for this input, never a version map or obfuscated-name list.
"""
from pathlib import Path
import argparse, hashlib, json, lzma, struct
from resolve_contract import Elf, ContractError, unique

def resolve(data):
    elf = Elf(data)
    symbols = Elf(lzma.decompress(elf.section_bytes(elf.sections['.gnu_debugdata']))).symbols()
    def method(name):
        _, address, size, _ = unique(symbols, name)
        offset = elf.file_offset(address, size)
        return address, size, data[offset:offset+size]
    setter, _, _ = method('BlurUtils.setBackgroundBlurRadius')
    source, size, body = method('BlurUtilities._setBlur')
    calls = [pc for pc, target in elf.calls(source, size) if target == setter]
    if len(calls) != 1: raise ContractError('whole-background native setter call is ambiguous')
    radius = calls[0]-4
    def word(pc): return struct.unpack_from('<I', data, elf.file_offset(pc,4))[0]
    if word(radius) != 0xaa0003e1: raise ContractError('native int radius must move x0 -> x1')
    # The original ratio is retained in this AOT frame until that native call.
    if word(source+12) != 0xfc1e83a0: raise ContractError('background ratio frame slot changed')
    signal, _, signal_body = method('sendShortcutMenuBlurSignal')
    if struct.unpack_from('<I',signal_body,12)[0] != 0xf81f83a1:
        raise ContractError('shortcut signal bool argument contract changed')
    trigger, trigger_size, _ = method('ShortcutMenuHelper.triggerBlurAnim')
    if sum(target == signal for _, target in elf.calls(trigger,trigger_size)) != 1:
        raise ContractError('shortcut animation must emit this signal once')
    getter, _, getter_body = method('BlurUtilities.getShortcutMenuBlurRadiusPx')
    candidates = [getter+i+4 for i in range(0,len(getter_body)-7,4)
                  if struct.unpack_from('<II',getter_body,i) == (0x1e610802,0x4ea21c40)]
    if len(candidates) != 1: raise ContractError('DPR multiplication join is ambiguous')
    entries = {'MenuSignal':signal+16, 'BackgroundRadius':radius, 'MenuDensity':candidates[0]}
    return {'sourceSha256':hashlib.sha256(data).hexdigest(), 'entries':{
        key:{'address':pc, 'bytes':list(data[elf.file_offset(pc,24):elf.file_offset(pc,24)+24])}
        for key,pc in entries.items()}}

def header(result):
    rows=['#pragma once','#include <stdint.h>']
    for key, value in result['entries'].items():
        rows += [f'static constexpr uintptr_t k{key}=0x{value["address"]:x};',
                 f'static constexpr unsigned char k{key}Bytes[]={{'+','.join(map(str,value['bytes']))+'};']
    return '\n'.join(rows)+'\n'

if __name__ == '__main__':
    parser=argparse.ArgumentParser();parser.add_argument('elf',type=Path);parser.add_argument('out',type=Path)
    args=parser.parse_args();result=resolve(args.elf.read_bytes());args.out.write_text(header(result),encoding='utf-8')
    args.out.with_suffix('.json').write_text(json.dumps(result,indent=2)+'\n',encoding='utf-8')
