"""Resolve evidence from the actual Dart ELF; never accept a version/offset map.

This is an offline contract checker, not an enabled launcher hook. Missing or
ambiguous symbols must prevent deployment. Original semantic debug symbols are
used with instruction relationships; obfuscated runtime names are not inputs.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import lzma
import struct
import zipfile
from pathlib import Path


class ContractError(ValueError):
    pass


class Elf:
    def __init__(self, data: bytes):
        self.data = data
        if data[:6] != b"\x7fELF\x02\x01" or struct.unpack_from("<H", data, 18)[0] != 183:
            raise ContractError("expected little-endian AArch64 ELF64")
        offset = struct.unpack_from("<Q", data, 40)[0]
        stride, count, names_index = struct.unpack_from("<HHH", data, 58)
        if stride != 64 or not count or names_index >= count:
            raise ContractError("invalid section table")
        headers = [struct.unpack_from("<IIQQQQIIQQ", data, offset + i * stride)
                   for i in range(count)]
        names = self.section_bytes(headers[names_index])
        self.sections = {self.string(names, h[0]): h for h in headers}
        self.headers = headers

    @staticmethod
    def string(data, offset):
        end = data.find(b"\0", offset)
        if not 0 <= offset <= end:
            raise ContractError("invalid string offset")
        return data[offset:end].decode("utf-8", errors="strict")

    def section_bytes(self, h):
        start, length = h[4], h[5]
        if start + length > len(self.data):
            raise ContractError("section outside file")
        return self.data[start:start + length]

    def symbols(self):
        result = []
        for h in self.headers:
            if h[1] not in (2, 11):
                continue
            if h[9] != 24 or h[6] >= len(self.headers):
                raise ContractError("invalid symbol table")
            names = self.section_bytes(self.headers[h[6]])
            table = self.section_bytes(h)
            for offset in range(0, len(table), 24):
                name, info, _, section, value, size = struct.unpack_from("<IBBHQQ", table, offset)
                if name and section:
                    result.append((self.string(names, name), value, size, info & 15))
        return result

    def file_offset(self, address, length):
        matches = [h for h in self.headers if h[1] == 1 and h[2] & 4
                   and h[3] <= address and address + length <= h[3] + h[5]]
        if len(matches) != 1:
            raise ContractError("address is not uniquely inside executable code")
        h = matches[0]
        return h[4] + address - h[3]

    def calls(self, address, size):
        offset = self.file_offset(address, size)
        result = []
        for i in range(0, size - 3, 4):
            word = struct.unpack_from("<I", self.data, offset + i)[0]
            if word >> 26 == 0b100101:
                imm = word & 0x3ffffff
                if imm & (1 << 25):
                    imm -= 1 << 26
                result.append((address + i, address + i + (imm << 2)))
        return result


def unique(symbols, name):
    matches = [s for s in symbols if s[0] == name and s[2] > 0]
    if len(matches) != 1:
        raise ContractError(f"{name}: expected one semantic definition, got {len(matches)}")
    return matches[0]


def resolve(data):
    elf = Elf(data)
    exports = {s[0] for s in elf.symbols()}
    if not {"_kDartIsolateSnapshotInstructions", "_kDartIsolateSnapshotData"} <= exports:
        raise ContractError("Dart isolate snapshot exports missing")
    section = elf.sections.get(".gnu_debugdata")
    if section is None:
        raise ContractError("semantic debug metadata missing; no name/offset fallback")
    symbols = Elf(lzma.decompress(elf.section_bytes(section))).symbols()
    names = ["_HotseatWidgetState._buildBackground", "_HotseatWidgetState._buildItems",
             "_DockBackgroundViewState.build", "_DockBackgroundViewState._buildStrategy",
             "_DockGlassWidgetState._buildDarkGlassFilter",
             "_DockGlassWidgetState._buildLightGlassFilter",
             "_DockBackgroundViewState.dispose"]
    entries = {}
    for name in names:
        _, address, size, _ = unique(symbols, name)
        elf.file_offset(address, size)
        entries[name] = {"address": address, "size": size,
                         "entryBytes": data[elf.file_offset(address, 16):elf.file_offset(address, 16) + 16].hex()}
    background = entries[names[0]]
    calls = elf.calls(background["address"], background["size"])
    if len(calls) != 1:
        raise ContractError("phone background must have a single construction call")
    _, allocation = calls[0]
    elf.file_offset(allocation, 12)
    # The unknown widget identity must be proven separately before any mutation.
    return {"schema": 1, "sha256": hashlib.sha256(data).hexdigest(),
            "entries": entries, "phoneBackgroundAllocator": allocation,
            "deploymentAllowed": False,
            "unresolved": ["phone background widget identity and ownership",
                           "clean backdrop texture handoff to Kyant material",
                           "native render ABI and lifecycle binding"]}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("apk", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    with zipfile.ZipFile(args.apk) as apk:
        path = "lib/arm64-v8a/libapp.so"
        if apk.namelist().count(path) != 1:
            raise ContractError("missing or duplicate Dart application library")
        result = resolve(apk.read(path))
    args.output.write_text(json.dumps(result, indent=2), encoding="utf-8")


if __name__ == "__main__":
    main()
