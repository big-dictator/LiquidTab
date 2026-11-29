#pragma once
#include "dock_layout_sites.h"
#include "dock_app_image.h"
#include "launcher_semantics_sites.h"

namespace home_dock_unlock {

template<class Compare>
bool resolve(const home_engine::Elf& elf, const home_engine::Elf& metadata,
             Compare&& compare, HomeDockUnlockSites& out) {
    using home_engine::Definition;
    using home_dock_app::word;
    out = {};
    enum Role { Location, Prepare, HotseatItems, Indicator, OffsetTranslate, Count };
    const char* names[Count] = {
        "_UnlockWidgetState._resolveCellLocationInfo",
        "_UnlockWidgetState._prepareAnimation",
        "_HotseatWidgetState._buildItems",
        "Workspace._createIndicator",
        "Offset.translate",
    };
    Definition definitions[Count]{};
    bool ambiguous = false;
    metadata.visit_definitions([&](const char* name, Definition candidate) {
        if (candidate.kind != 2) return;
        for (unsigned i = 0; i < Count; ++i) {
            if (strcmp(name, names[i])) continue;
            if (definitions[i].size) ambiguous = true;
            definitions[i] = candidate;
        }
    });
    if (ambiguous) return false;
    for (const auto& def : definitions) {
        if (!def.size || def.size > 16384 || def.size % 4 ||
            !elf.code(def.address, def.size)) return false;
    }
    auto read = [&](uintptr_t pc) {
        const auto* code = elf.code(pc, 4);
        return code ? word(code) : 0u;
    };
    auto call = [&](uintptr_t pc) -> uintptr_t {
        const auto instruction = read(pc);
        return instruction >> 26 == 0x25 ? home_engine::destination(instruction, pc) : 0;
    };
    struct Allocation { uintptr_t generic; uint32_t tag; };
    auto allocation = [&](uintptr_t pc, unsigned bytes) -> Allocation {
        const auto stub = call(pc);
        if (!stub || !elf.code(stub, 12)) return {};
        const uint32_t lo = read(stub), hi = read(stub + 4), jump = read(stub + 8);
        if ((lo & 0xffe0001f) != 0xd2800002 || (hi & 0xffe0001f) != 0xf2a00002 ||
            jump >> 26 != 5 || !compare(elf, stub, 12)) return {};
        const uint32_t tag = (lo >> 5 & 65535) | ((hi >> 5 & 65535) << 16);
        const auto generic = uintptr_t(home_engine::destination(jump, stub + 8));
        const uint32_t heap_abi[] = {0xd3482c44, 0xd37cec84, 0xa9461740, 0x8b040003};
        const auto* entry = elf.code(generic, sizeof(heap_abi));
        if ((tag >> 8 & 15) * 16 != bytes || (tag >> 12) < 100 ||
            !entry || memcmp(entry, heap_abi, sizeof(heap_abi)) ||
            !compare(elf, generic, sizeof(heap_abi))) return {};
        return {generic, tag};
    };
    auto field = [](uint32_t instruction, uint32_t kind, unsigned base, unsigned offset) {
        return (instruction & ~31u) == (kind | (offset << 12) | (base << 5));
    };

    // The UI-thread caller passes the State receiver and uses the returned Offset.
    const auto location = definitions[Location];
    const auto prepare = definitions[Prepare];
    unsigned location_calls = 0;
    for (auto pc = prepare.address + 4; pc + 8 <= prepare.address + prepare.size; pc += 4) {
        if (call(pc) != location.address) continue;
        if (read(pc - 4) != 0xf85f83a1 || (read(pc + 4) & 0xfff00fff) != 0xf81003a0 ||
            !compare(elf, pc - 4, 12)) return false;
        ++location_calls;
    }
    if (location_calls != 1 || read(location.address) != 0xa9bf79fd ||
        read(location.address + 4) != 0xaa0f03fd || !compare(elf, location.address, 16))
        return false;
    const uint32_t state_widget[] = {0xb840b001, 0x8b1c8021, 0x6b16003f};
    const uint32_t item_field[] = {0xb8413023, 0x8b1c8063};
    bool receiver_verified = false;
    for (auto pc = location.address; pc + 24 <= location.address + location.size; pc += 4) {
        if (read(pc) == state_widget[0] && read(pc + 4) == state_widget[1] &&
            read(pc + 8) == state_widget[2] && read(pc + 16) == item_field[0] &&
            read(pc + 20) == item_field[1]) {
            if (receiver_verified || !compare(elf, pc, 24)) return false;
            receiver_verified = true;
        }
    }
    if (!receiver_verified) return false;

    // Match the real hotseat and indicator constructors. Both allocate the
    // same widget, but use their own surface type and page eligibility.
    auto widget = [&](Role owner, unsigned type, unsigned page_flag) -> Allocation {
        const auto def = definitions[owner];
        Allocation result{};
        for (auto pc = def.address; pc + 56 <= def.address + def.size; pc += 4) {
            const auto receiver = read(pc + 4);
            if ((receiver & ~31u) != 0xaa0003e0u) continue;  // mov xN, x0
            const unsigned object = receiver & 31;
            unsigned fields = 0;
            for (unsigned i = 8; i < 72 && pc + i + 4 <= def.address + def.size; i += 4) {
                if (call(pc + i)) break;
                const auto instruction = read(pc + i);
                if (field(instruction, 0xb8000000, object, 11)) fields |= 1;
                if (field(instruction, 0xb8000000, object, 15)) fields |= 2;
                if (field(instruction, 0xf8000000, object, 23) &&
                    read(pc + i - 4) == (0xd2800000u | (type << 5) | (instruction & 31))) fields |= 4;
                if (field(instruction, 0xf8000000, object, 31) &&
                    read(pc + i - 4) == (0x92800000u | (instruction & 31))) fields |= 8;
                if (field(instruction, 0xb8000000, object, 39) &&
                    read(pc + i - 4) == (0x910002c0u | (page_flag << 10) | (instruction & 31))) fields |= 16;
                if (field(instruction, 0xb8000000, object, 43)) fields |= 32;
                if (fields != 63) continue;
                const auto candidate = allocation(pc, 48);
                if (!candidate.tag) break;
                if (result.tag || !compare(elf, pc, i + 4)) return {};
                result = candidate;
                break;
            }
        }
        return result;
    };
    const auto hotseat = widget(HotseatItems, 2, 0x20);
    const auto indicator = widget(Indicator, 1, 0x30);
    if (!hotseat.tag || hotseat.tag != indicator.tag || hotseat.generic != indicator.generic)
        return false;

    const auto translate = definitions[OffsetTranslate];
    Allocation offset{};
    for (auto pc = translate.address; pc + 20 <= translate.address + translate.size; pc += 4) {
        if (read(pc + 8) != 0xfc007000 || read(pc + 16) != 0xfc00f000) continue;
        const auto candidate = allocation(pc, 32);
        if (!candidate.tag || candidate.generic != hotseat.generic || offset.tag ||
            !compare(elf, pc, 20)) return false;
        offset = candidate;
    }
    if (!offset.tag) return false;
    out = {location.address, hotseat.tag, offset.tag};
    return true;
}

}  // namespace home_dock_unlock
