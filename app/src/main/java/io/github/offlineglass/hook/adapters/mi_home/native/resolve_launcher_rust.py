"""Resolve the launcher-owned native semantics and background quality roles."""
from pathlib import Path
import argparse
import lzma
import re
import struct

from resolve_contract import ContractError, Elf

ROLES = {
    "kRustQualityReadd": ("pass_blur_window", "PassBlurWindow13readd_if_need", 0x60),
    "kRustQualityAdd": ("pass_blur_window", "PassBlurWindow8add_impl", 0x42c),
    "kQualityVsync": ("embedding6window", "WindowDelegate8on_vsync", 0x114),
    "kQualityGetWindow": ("PassBlurWindow", "RandomStateE7get_mutj", 0xcc),
    "kQualityUnlock": ("parking_lot9raw_mutex", "RawMutex11unlock_slow", 0x2dc),
    "kRustSemantics": ("DynPlatformCallbacks", "on_update_semantics_for_window", 0x30),
}


def resolve(data, symbols=None):
    elf = Elf(data)
    if symbols is None:
        symbols = Elf(lzma.decompress(elf.section_bytes(elf.sections[".gnu_debugdata"]))).symbols()
    result = {}
    for role, (owner, method, size) in ROLES.items():
        matches = {(pc, extent) for name, pc, extent, kind in symbols
                   if kind == 2 and extent > 0 and owner in name and method in name}
        if len(matches) != 1:
            raise ContractError(f"{role}: native owner missing or ambiguous")
        pc, extent = matches.pop()
        if extent != size:
            raise ContractError(f"{role}: native frame size changed")
        offset = elf.file_offset(pc, size)
        result[role] = (pc, data[offset:offset + size])
    return result


def normalized(body):
    words = list(struct.unpack(f"<{len(body) // 4}I", body))
    for i, word in enumerate(words):
        if word & 0x7c000000 == 0x14000000:
            words[i] &= 0xfc000000
        if word & 0x9f000000 == 0x10000000:
            words[i] &= 0x9f00001f
        if word & 0x9f000000 == 0x90000000:
            words[i] &= 0x9f00001f
            # Only mask immediates in a direct consumer of this page address.
            if i + 1 < len(words):
                follower = words[i + 1]
                if follower & 0xffc00000 in (0x91000000, 0xf9400000) and follower >> 5 & 31 == word & 31:
                    words[i + 1] &= 0xffc003ff
    return words


def generate(source, verified_reference, headers, output):
    current = resolve(source)
    reference = resolve(verified_reference)
    for role, (_, body) in current.items():
        previous = normalized(reference[role][1])
        present = normalized(body)
        for index, (old, new) in enumerate(zip(previous, present)):
            if old == new:
                continue
            # Native-only slots and allocation sizes remain consumed by the
            # original methods. Their surrounding dataflow still must match.
            native_operands = {
                "kRustQualityReadd": {0x3c: (0xffc003ff, 0xf9400108)},
                "kRustQualityAdd": {
                    0x220: (0xffc003ff, 0xf9400129),
                    0x2fc: (0xffe0001f, 0x52800009),
                    0x324: (0xffc003ff, 0xf9400042),
                    0x3ac: (0xffe0001f, 0x52800008),
                    0x3c4: (0xffc003ff, 0xf9400042),
                },
                "kQualityUnlock": {0x78: (0xffc003ff, 0xf9400308)},
            }
            mask, opcode = native_operands.get(role, {}).get(index * 4, (0xffffffff, 0))
            if old & mask == new & mask == opcode:
                continue
            raise ContractError(f"{role}: unverified instruction change at +{index * 4:#x}")
    output.mkdir(parents=True, exist_ok=True)
    for file in ("source_quality.generated.h", "semantics_provider.generated.h"):
        text = (headers / file).read_text()
        for role, (pc, body) in current.items():
            if role not in text:
                continue
            byte_name = "kSemanticsBytes" if role == "kRustSemantics" else role + "Bytes"
            text, addresses = re.subn(rf"\b{role}=0x[0-9a-f]+", f"{role}={pc:#x}", text)
            text, guards = re.subn(rf"\b{byte_name}\[\]=\{{[^}}]+\}}",
                                   byte_name + "[]={" + ",".join(map(str, body[:24])) + "}", text)
            if addresses != 1 or guards != 1:
                raise ContractError(f"{role}: missing generated consumer")
        (output / file).write_text(text)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    for arg in ("source", "reference", "headers", "output"):
        parser.add_argument(arg, type=Path)
    args = parser.parse_args()
    generate(args.source.read_bytes(), args.reference.read_bytes(), args.headers, args.output)
