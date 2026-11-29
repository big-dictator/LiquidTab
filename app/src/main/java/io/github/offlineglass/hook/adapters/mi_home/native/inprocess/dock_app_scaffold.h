#pragma once
#include "dock_app_geometry.h"
#include "dock_scaffold_contract.h"

namespace home_dock_app {
inline bool resolve_scaffold(const home_engine::Elf& elf, const home_engine::Elf& metadata,
                             uintptr_t loaded_base, HomeDockScaffoldContract& out) {
    const char* build = "_HotseatWidgetState.build";
    const char* items = "_HotseatWidgetState._buildItems";
    const char* strategy = "_DockBackgroundViewState._buildStrategy";
    std::unordered_map<std::string, home_engine::Definition> owners;
    metadata.definitions({build, items, strategy}, owners);
    for (auto name : {build, items, strategy})
        if (!owners.count(name) || owners.at(name).kind != 2) return false;
    const auto begin = owners.at(build).address;
    const auto end = owners.at(items).address;
    const auto& glass = owners.at(strategy);
    if (end <= begin || end - begin >= 16384 || glass.size > 4096 ||
        !elf.code(begin, end - begin) || !elf.code(glass.address, glass.size)) return false;

    struct Allocation { uintptr_t site, target, generic; uint32_t tag; };
    auto matches_loaded = [&](uintptr_t address, size_t size) {
        const auto* code = elf.code(address, size);
        return code && (!loaded_base || !memcmp(code, reinterpret_cast<const void*>(loaded_base + address), size));
    };
    auto allocation = [&](uintptr_t site, unsigned size, Allocation& out) {
        const auto target = home_engine::destination(word(elf.code(site, 4)), site);
        const auto* stub = elf.code(target, 12);
        if (!stub || (word(stub) & 0xffe0001f) != 0xd2800002 ||
            (word(stub + 4) & 0xffe0001f) != 0xf2a00002 ||
            (word(stub + 8) >> 26) != 5) return false;
        const uint32_t tag = ((word(stub) >> 5) & 65535) | (((word(stub + 4) >> 5) & 65535) << 16);
        const auto generic = home_engine::destination(word(stub + 8), target + 8);
        const uint32_t heap_abi[] = {0xd3482c44, 0xd37cec84, 0xa9461740, 0x8b040003};
        if (((tag >> 8) & 15) != size / 16 || (tag >> 12) < 100 ||
            !matches_loaded(target, 12) || !matches_loaded(generic, sizeof(heap_abi)) ||
            memcmp(elf.code(generic, sizeof(heap_abi)), heap_abi, sizeof(heap_abi))) return false;
        out = {site, uintptr_t(target), uintptr_t(generic), tag};
        return true;
    };
    auto pool_load = [](const unsigned char* code) {
        return (word(code) & 0xff8003ff) == 0x91000361 && (word(code + 4) & 0xffc003ff) == 0xf9400021;
    };

    Allocation stack{}, material{};
    for (auto pc = begin; pc + 60 <= end; pc += 4) {
        const auto* code = elf.code(pc, 60);
        if (word(code) >> 26 != 0x25) continue;
        const auto* init = code + 4;
        const uint32_t tail[] = {0xf85d83a1, 0xb800b001, 0xaa1d03ef, 0xa8c179fd, 0xd65f03c0};
        if (word(init + 8) != 0xb800f001 || word(init + 20) != 0xb8017001 ||
            word(init + 32) != 0xb801b001 || memcmp(init + 36, tail, sizeof(tail)) ||
            !pool_load(init) || !pool_load(init + 12) || !pool_load(init + 24)) continue;
        if (stack.site || !matches_loaded(pc, 60) || !allocation(pc, 32, stack)) return false;
    }
    uint32_t pool_offset = 0;
    for (auto pc = glass.address; pc + 36 <= glass.address + glass.size; pc += 4) {
        const auto* code = elf.code(pc, 36);
        if (word(code) >> 26 != 0x25) continue;
        const uint32_t prefix[] = {0xf801f01f, 0xfc5e03a0, 0xfc00b000};
        const uint32_t suffix[] = {0xb8013001, 0x1e6e1001, 0xfc017001};
        if (memcmp(code + 4, prefix, sizeof(prefix)) || !pool_load(code + 16) ||
            memcmp(code + 24, suffix, sizeof(suffix))) continue;
        if (material.site || !matches_loaded(pc, 36) || !allocation(pc, 48, material)) return false;
        const auto add = word(code + 16);
        pool_offset = (((add >> 10) & 4095) << ((add & (1u << 22)) ? 12 : 0))
                    + (((word(code + 20) >> 10) & 4095) * 8);
    }
    if (!stack.site || !material.site || stack.generic != material.generic || stack.tag == material.tag) return false;
    out = {stack.target, stack.generic, stack.site + 4, stack.tag, material.tag, pool_offset};
    return true;
}
}
