"""Verify the Assistant/Desktop transition in the APK which Gradle will deliver."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import struct
from zipfile import ZipFile


def class_descriptors(dex):
    # References may remain after a class is removed. Read class_defs instead.
    _, strings, _, types = struct.unpack_from("<4I", dex, 56)
    count, start = struct.unpack_from("<II", dex, 96)
    for offset in range(start, start + 32 * count, 32):
        type_id, = struct.unpack_from("<I", dex, offset)
        name_id, = struct.unpack_from("<I", dex, types + 4 * type_id)
        pos, = struct.unpack_from("<I", dex, strings + 4 * name_id)
        while dex[pos] & 128:
            pos += 1
        yield dex[pos + 1:dex.index(0, pos + 1)]


def verify(apk):
    with ZipFile(apk) as archive:
        scope = archive.read("META-INF/xposed/scope.list")
        if scope != archive.read("assets/xposed_scope"):
            raise ValueError("Modern and legacy scope lists differ")
        required = {"android", "com.miui.home", "com.miui.personalassistant", "com.mi.health"}
        missing = required.difference(scope.decode().splitlines())
        if missing:
            raise ValueError(f"Missing Assistant scope: {sorted(missing)}")

        prefix = b"Lio/github/offlineglass/hook/adapters/personalassistant/"
        missing = {prefix + name + b";" for name in (
            b"AssistantWidgetTransitions", b"AssistantDesktopReturn", b"AssistantWidgetTaskBridge",
            b"AssistantWallpaperHold", b"AssistantStepHandoff")}
        for name in archive.namelist():
            if re.fullmatch(r"classes(?:[0-9]+)?\.dex", name):
                missing.difference_update(class_descriptors(archive.read(name)))
        if missing:
            raise ValueError(f"Missing widget transition classes: {sorted(missing)}")

        lib = "libliquidtab_home_runtime.so"
        assets = "assets/mi_home_inprocess/"
        runtime = archive.read("lib/arm64-v8a/" + lib)
        manifest = json.loads(archive.read(assets + "manifest.json"))
        digests = [entry["sha256"] for entry in manifest["files"] if entry["name"] == lib]
        if runtime != archive.read(assets + lib) or digests != [hashlib.sha256(runtime).hexdigest()]:
            raise ValueError("Launcher runtime copies or manifest digest disagree")
        for role in (b"ShortcutSceneAnimator._handleShortcutSignal", b"checkAndRecoverOnResume",
                     b"lt_widget_scene_original", b"lt_scene_deadline", b"lt_immediate_sites",
                     b"LiquidTab widget shortcut signals held", b"miui.wallpaper.animation"):
            if role not in runtime:
                raise ValueError(f"Launcher widget transition capability missing: {role.decode()}")
    print(f"PASS Assistant widget APK: {apk.name}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("artifact", type=Path)
    artifact = parser.parse_args().artifact
    if artifact.is_dir():
        metadata = json.loads((artifact / "output-metadata.json").read_text(encoding="utf-8"))
        if not metadata["elements"]:
            raise ValueError("No packaged APK in variant metadata")
        for element in metadata["elements"]:
            verify(artifact / element["outputFile"])
    else:
        verify(artifact)
