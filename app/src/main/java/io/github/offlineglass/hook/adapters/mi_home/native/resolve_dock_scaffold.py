"""Resolve the phone Dock's Stack construction and native glass ABI."""
from pathlib import Path
import lzma
import struct
import sys

from resolve_contract import ContractError, Elf, unique


def resolve(data):
    elf = Elf(data)
    metadata = elf.sections.get(".gnu_debugdata")
    if metadata is None:
        raise ContractError("Dock scaffold semantic metadata missing")
    symbols = Elf(lzma.decompress(elf.section_bytes(metadata))).symbols()

    def owner(name):
        _, start, size, _ = unique(symbols, name)
        return start, size

    def raw(pc, size):
        offset = elf.file_offset(pc, size)
        return data[offset:offset + size]

    def words(pc, count):
        return struct.unpack(f"<{count}I", raw(pc, count * 4))

    def allocator(address, size):
        lo, hi, branch = words(address, 3)
        if lo & 0xffe0001f != 0xd2800002 or hi & 0xffe0001f != 0xf2a00002 or branch >> 26 != 5:
            raise ContractError("Dock allocator stub shape changed")
        tag = (lo >> 5 & 0xffff) | ((hi >> 5 & 0xffff) << 16)
        if (tag >> 8 & 15) != size // 16 or tag >> 12 < 100:
            raise ContractError("Dock allocation size/class invalid")
        displacement = branch & 0x3ffffff
        if displacement & 0x2000000:
            displacement -= 0x4000000
        generic = address + 8 + displacement * 4
        if words(generic, 4) != (0xd3482c44, 0xd37cec84, 0xa9461740, 0x8b040003):
            raise ContractError("Dock allocator heap ABI changed")
        return tag, generic

    start, _ = owner("_HotseatWidgetState.build")
    end, _ = owner("_HotseatWidgetState._buildItems")
    if not 0 < end - start < 16384:
        raise ContractError("Dock phone builder boundary changed")
    tail = (0xf85d83a1, 0xb800b001, 0xaa1d03ef, 0xa8c179fd, 0xd65f03c0)
    stack = []
    for site, target in elf.calls(start, end - start):
        if site + 60 > end:
            continue
        init = words(site + 4, 14)
        if init[9:] != tail or init[2:9:3] != (0xb800f001, 0xb8017001, 0xb801b001):
            continue
        if any(init[i] & 0xff8003ff != 0x91000361 or
               init[i + 1] & 0xffc003ff != 0xf9400021 for i in (0, 3, 6)):
            continue
        stack.append((site, target, *allocator(target, 32)))

    strategy, length = owner("_DockBackgroundViewState._buildStrategy")
    glass = []
    for site, target in elf.calls(strategy, length):
        init = words(site + 4, 8)
        if init[:3] != (0xf801f01f, 0xfc5e03a0, 0xfc00b000):
            continue
        if init[3] & 0xff8003ff != 0x91000361 or init[4] & 0xffc003ff != 0xf9400021:
            continue
        if init[5:] != (0xb8013001, 0x1e6e1001, 0xfc017001):
            continue
        glass.append((site, target, *allocator(target, 48), *init[3:5]))
    if len(stack) != 1 or len(glass) != 1:
        raise ContractError("Dock Stack or glass construction missing/ambiguous")
    site, target, stack_tag, generic = stack[0]
    glass_site, glass_target, glass_tag, glass_generic, pool_base, pool_load = glass[0]
    if generic != glass_generic or stack_tag == glass_tag:
        raise ContractError("Dock Stack/glass allocation relationship changed")
    checks = {pc: raw(pc, 16) for pc in (
        site, site + 12, site + 24, site + 36, target, generic,
        glass_site, glass_site + 16, glass_target)}
    return target, generic, site + 4, stack_tag, glass_tag, pool_base, pool_load, checks


def emit(data, output):
    target, generic, scope, stack, glass, add, load, checks = resolve(data)
    output.mkdir(parents=True, exist_ok=True)
    header = ["#pragma once", "#include <stdint.h>",
              "struct Check {uintptr_t offset; unsigned char bytes[16];};"]
    for name, pc in (("kTarget", target), ("kOriginalAllocator", generic), ("kScopeReturn", scope)):
        header.append(f"static constexpr uintptr_t {name} = {pc:#x};")
    header.append("static constexpr Check kChecks[] = {")
    header.extend("{%#x,{%s}}," % (pc, ",".join(map(str, blob))) for pc, blob in sorted(checks.items()))
    header.append("};")
    (output / "scaffold_config.generated.h").write_text("\n".join(header) + "\n")
    (output / "scaffold_asm.generated.inc").write_text(
        f".equ DOCK_STACK_TAG,{stack:#x}\n.equ DOCK_GLASS_TAG,{glass:#x}\n"
        f".macro DOCK_GLASS_POOL\n .inst {add:#x}\n .inst {load:#x}\n.endm\n")


if __name__ == "__main__":
    emit(Path(sys.argv[1]).read_bytes(), Path(sys.argv[2]))
