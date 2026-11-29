"""Compile the active desktop shader for the two Impeller backends."""
import hashlib
import re
import subprocess
from pathlib import Path

native = Path(__file__).resolve().parent
workspace = next(parent for parent in native.parents if (parent / "work/LiquidTab/AGENTS.md").is_file())
tools = workspace / "analysis/mi-gallery-20261018/flutter-tools"
output = workspace / "work/LiquidTab/app/build/home-native"
output.mkdir(parents=True, exist_ok=True)
source = native / "payload/kyant_folder_scene.frag"
destination = source.with_name("kyant_shader_folder_scene.generated.h")
text = source.read_text(encoding="utf-8")
stage = output / "kyant-folder-scene.iplr"
prefix = "home_" + hashlib.sha256(text.encode()).hexdigest()[:16] + "_"
subprocess.run(
    [str(tools / "impellerc.exe"), "--runtime-stage-vulkan", "--runtime-stage-gles", "--iplr",
     "--entry-point-prefix=" + prefix, "--input=" + str(source), "--sl=" + str(stage),
     "--spirv=" + str(output / "kyant-folder-scene.spv"), "--include=" + str(tools / "shader_lib")],
    check=True,
)
offset = 0
fields = []
for kind, name, count in re.findall(r"uniform\s+(float|vec[234])\s+(\w+)\s*(?:\[(\d+)\])?\s*;", text):
    fields.append(f"static constexpr unsigned kHome_{name}={offset};")
    offset += (1 if kind == "float" else int(kind[-1])) * int(count or 1)
assert fields[-8:] == [
    "static constexpr unsigned kHome_sceneFlags=141;",
    "static constexpr unsigned kHome_edgeAppearance=143;",
    "static constexpr unsigned kHome_tiltedTextureToLocal=144;",
    "static constexpr unsigned kHome_tiltedTextureToDesktop=148;",
    "static constexpr unsigned kHome_baseColor=152;",
    "static constexpr unsigned kHome_desktopBlur=156;",
    "static constexpr unsigned kHome_linearBackdrop=157;",
    "static constexpr unsigned kHome_desktopGlassRole=158;",
]
assert offset == 159
blob = stage.read_bytes()
assert blob[4:8] == b"IPLR"
lines = ["#pragma once", "static const unsigned char kHomeKyantShader[]={" + ",".join(map(str, blob)) + "};",
         *fields, f"static constexpr unsigned kHomeUniformBytes={4 * offset};"]
destination.write_text("\n".join(lines) + "\n", encoding="utf-8")
print(f"PASS Vulkan/GLES desktop shader, {4 * offset} uniform bytes")
