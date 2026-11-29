import importlib.util
import struct
import unittest
from pathlib import Path

spec = importlib.util.spec_from_file_location("resolver", Path(__file__).with_name("resolve_contract.py"))
resolver = importlib.util.module_from_spec(spec)
spec.loader.exec_module(resolver)


class ContractTests(unittest.TestCase):
    def test_ambiguity_is_rejected(self):
        with self.assertRaises(resolver.ContractError):
            resolver.unique([("background", 16, 4, 2), ("background", 32, 4, 2)], "background")

    def test_missing_semantic_definition_has_no_fallback(self):
        with self.assertRaises(resolver.ContractError):
            resolver.unique([("a.b", 16, 4, 2)], "background")

    def test_unrelated_symbol_renaming_does_not_change_binding(self):
        anchor = ("background", 16, 4, 2)
        for unrelated in ("a.b", "noise.background", "RandomWidget.background"):
            self.assertEqual(anchor, resolver.unique([(unrelated, 32, 4, 2), anchor], "background"))

    def test_relocated_code_is_resolved_from_current_section(self):
        elf = object.__new__(resolver.Elf)
        elf.headers = [(0, 1, 4, 0x4000, 0x100, 16, 0, 0, 4, 0)]
        elf.data = bytearray(0x110)
        # BL +8; target must follow current mapped address, never file offset.
        struct.pack_into("<I", elf.data, 0x100, 0x94000002)
        self.assertEqual([(0x4000, 0x4008)], elf.calls(0x4000, 4))
        elf.headers = [(0, 1, 4, 0x8000, 0x100, 16, 0, 0, 4, 0)]
        self.assertEqual([(0x8000, 0x8008)], elf.calls(0x8000, 4))

    def test_negative_branch_sign_extension(self):
        elf = object.__new__(resolver.Elf)
        elf.headers = [(0, 1, 4, 0x4000, 0, 4, 0, 0, 4, 0)]
        elf.data = struct.pack("<I", 0x97ffffff)
        self.assertEqual([(0x4000, 0x3ffc)], elf.calls(0x4000, 4))

    def test_non_executable_and_out_of_range_addresses_rejected(self):
        elf = object.__new__(resolver.Elf)
        elf.headers = [(0, 1, 0, 0x4000, 0, 16, 0, 0, 4, 0)]
        with self.assertRaises(resolver.ContractError):
            elf.file_offset(0x4000, 4)
        elf.headers = [(0, 1, 4, 0x4000, 0, 16, 0, 0, 4, 0)]
        with self.assertRaises(resolver.ContractError):
            elf.file_offset(0x400c, 8)


if __name__ == "__main__":
    unittest.main()
