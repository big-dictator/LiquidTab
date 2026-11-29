"""Resolve the remaining launcher-owned search and shortcut bindings."""
from pathlib import Path
import argparse
import lzma
import re
import struct

from resolve_contract import ContractError, Elf, unique
from resolve_menu_filter_graph import resolve as menu_graph


def generate(data, source, output):
    elf = Elf(data)
    symbols = Elf(lzma.decompress(elf.section_bytes(elf.sections[".gnu_debugdata"]))).symbols()
    output.mkdir(parents=True, exist_ok=True)

    def method(name):
        return unique(symbols, name)[1:3]

    def code(pc, size):
        at = elf.file_offset(pc, size)
        return data[at:at + size]

    def words(pc, size):
        return struct.unpack(f"<{size // 4}I", code(pc, size))

    def match(name, shape, delta=0):
        sites = []
        for symbol, pc, size, kind in symbols:
            if symbol != name or kind != 2 or not size:
                continue
            pattern = words(pc, size)
            for i in range(len(pattern) - len(shape) + 1):
                if all(w is None or w == pattern[i + j] for j, w in enumerate(shape)):
                    sites.append(pc + 4 * i + delta)
        if len(set(sites)) != 1:
            raise ContractError(f"{name}: executable window missing or ambiguous")
        return sites[0]

    def allocation(name, consumer=None):
        pc, extent = method(name)
        candidates = []
        for site, target in elf.calls(pc, extent):
            if consumer is not None and not consumer(site):
                continue
            lo, hi, branch = words(target, 12)
            if lo & 0xffe0001f == 0xd2800002 and hi & 0xffe0001f == 0xf2a00002 and branch >> 26 == 5:
                candidates.append((((lo >> 5 & 65535) | ((hi >> 5 & 65535) << 16)) >> 12, target))
        if len(candidates) != 1:
            raise ContractError(f"{name}: owning allocator missing or ambiguous")
        return candidates[0]

    def blob(pc, length):
        return "{" + ",".join(map(str, code(pc, length))) + "}"

    def update(text, name, pc, byte_name=None, length=24):
        text, count = re.subn(rf"\b{name}=0x[0-9a-f]+", f"{name}={pc:#x}", text)
        if count != 1:
            raise ContractError(f"{name}: generated address consumer missing")
        if byte_name:
            text, count = re.subn(rf"\b{byte_name}\[\]=\{{[^}}]+\}}", byte_name + "[]=" + blob(pc, length), text)
            if count != 1:
                raise ContractError(f"{byte_name}: generated guard consumer missing")
        return text

    # Search ownership is established by the capsule's own state and the shared
    # material roles resolver. This table protects the two native capsule methods.
    build, _ = method("_CapsuleIndicatorState.build")
    tap = match("_CapsuleIndicatorState._handleTap",
                (0xa9bf79fd,0xaa0f03fd,0xd10021ef,0xb840b020,0x8b1c8000,0x6b16001f))
    allocation("CapsuleIndicator.createState")
    (output / "search_owner_v2.generated.h").write_text(
        "#pragma once\n#include <stdint.h>\n"
        f"static constexpr uintptr_t kSearchCapsuleBuild={build:#x},kSearchTap={tap:#x};\n"
        "struct SearchCheck {uintptr_t offset;unsigned char bytes[24];};\n"
        "static constexpr SearchCheck kSearchChecks[]={"
        f"{{{build:#x},{blob(build,24)}}},{{{tap:#x},{blob(tap,24)}}}"
        "};\n")

    folder = "ShortcutMenuHelper._setSourceFolderInShortcutMenu"
    folder_entry, _ = method(folder)
    clear = match(folder, (0xaa1603e0,0xaa1d03ef,0xa8c179fd,0xd65f03c0,0xf8407022))
    selected = clear + 16
    if words(selected, 16) != (0xf8407022,0x937f7840,0xeb80045f,0x54000060):
        raise ContractError("Shortcut folder selection branch changed")
    rect = match("ShortcutMenuHelper._recordAnchorGlobalRect",
                 (0xb804b020,0x385ff030,0x385ff011,0x8a500a30,0xea5c821f,0x54000040))
    blur = match("BlurUtilities.getShortcutMenuBlurRadiusPx",
                 (0x1e610802,0x4ea21c40,0xaa1d03ef,0xa8c179fd,0xd65f03c0))
    interaction_file = "interaction_contract_v3.generated.h"
    interaction = (source / interaction_file).read_text()
    for name, pc, guard in (("kFolderSource", selected, None), ("kFolderSourceClear", clear, None),
                             ("kSourceAnchorJoin", rect, "kSourceAnchorBytes"),
                             ("kShortcutBlurJoin", blur, "kShortcutBlurBytes")):
        interaction = update(interaction, name, pc, guard)
    checks = "".join(f"{{{pc:#x},{blob(pc,length)},{length}}},\n"
                     for pc, length in ((folder_entry,24),(selected,24),(clear,16)))
    interaction, count = re.subn(r"(kInteractionChecks\[\]=\{\n).*?\n\};",
                                 lambda m: m[1] + checks + "};", interaction, flags=re.S)
    if count != 1:
        raise ContractError("Folder interaction guard consumer missing")
    (output / interaction_file).write_text(interaction)

    transition = "scene_transition.generated.h"
    scene = (source / transition).read_text()
    hooks = [
        ("kDimObserve", "LauncherBlurGetxController.dimming=", (0xfc1f03a0,0xb8433020,0x8b1c8000,0xaa0003e1,0xf81f83a0)),
        ("kLayerScaleObserve", "ShortcutMenuLayerGetxController._onScaleUpdate", (0xa9bf79fd,0xaa0f03fd,0xd10041ef,0xaa0103e3,0xaa0203e0,0xf81f83a1)),
        ("kLayerAlphaObserve", "ShortcutMenuLayerGetxController._onAlphaUpdate", (0xfc1e83a0,0x6e211c21,0x1e602020,None,0xf85f83a1,0xb8457020)),
    ]
    for name, owner, shape in hooks:
        scene = update(scene, name, match(owner, shape), name + "Bytes")
    (output / transition).write_text(scene)

    graph = menu_graph(data, symbols)
    (output / "menu_filter_graph.generated.h").write_text(
        "#pragma once\n"
        f"static constexpr unsigned kMenuGaussianCid={graph['gaussian_cid']},kMenuColorCid={graph['color_cid']};\n"
        "static constexpr unsigned kMenuGaussianDoubles[]={"
        + ",".join(map(str, graph["gaussian_double_fields"])) + "};\n"
        f"static constexpr unsigned kMenuUiColorCid={graph['ui_color_cid']};\n")
    compose = graph["compose_ready"]
    (output / "menu_compose.generated.h").write_text(
        "#pragma once\n" + f"static constexpr uintptr_t kMenuComposeReady={compose:#x};\n"
        f"static const unsigned char kMenuComposeReadyBytes[]={blob(compose,16)};\n")
    create, _ = method("BackdropFilter.createRenderObject")
    update_pc, _ = method("BackdropFilter.updateRenderObject")
    (output / "menu_backdrop.generated.h").write_text(
        "#pragma once\n#include <stdint.h>\n"
        f"static constexpr unsigned kComposeDartCid={graph['compose_cid']};\n"
        f"static constexpr uintptr_t kMenuBackdropCreate={create:#x};\n"
        f"static const unsigned char kMenuBackdropCreateBytes[]={blob(create,24)};\n"
        f"static constexpr uintptr_t kMenuBackdropUpdate={update_pc:#x};\n"
        f"static const unsigned char kMenuBackdropUpdateBytes[]={blob(update_pc,24)};\n")
    menu_state, _ = allocation("_ShortCutBlurChild.createState")
    menu_scope, _ = allocation("ShortcutMenuAnimationFolme.createState")
    (output / "menu_roles.generated.h").write_text(
        "#pragma once\n"
        f"static constexpr unsigned kMenuBlurCid={menu_state},kMenuScopeCid={menu_scope};\n")
    render_cid, _ = allocation("BackdropFilter.createRenderObject",
                               lambda site: words(site+4,4)==(0xaa0003e1,))
    element_cid, _ = allocation("SingleChildRenderObjectWidget.createElement")
    render_reader, _ = method("RenderObjectElement.renderObject")
    read = words(render_reader,4)[0]
    if read & 0xffe00fff != 0xb8400020:
        raise ContractError("RenderObjectElement native render field changed")
    filter_write = match("RenderBackdropFilter.filter=",(0xf85f83a1,0xf85f03a0,None,0x385ff030,0x385ff011),8)
    store = words(filter_write,4)[0]
    if store & 0xffe00fff != 0xb8000020:
        raise ContractError("RenderBackdropFilter filter store changed")
    (output / "menu_render.generated.h").write_text(
        "#pragma once\n"
        f"static constexpr unsigned kMenuRenderElementCid={element_cid},kMenuRenderCid={render_cid},"
        f"kMenuElementRenderField={read >> 12 & 511},kMenuRenderFilterField={store >> 12 & 511};\n")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    for arg in ("source", "headers", "output"):
        parser.add_argument(arg, type=Path)
    args = parser.parse_args()
    generate(args.source.read_bytes(), args.headers, args.output)
