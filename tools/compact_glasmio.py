"""Repack the pinned Glasmio 0.1.6 icon catalog without changing glyph data."""
import gzip
import hashlib
import json
import re
import sys
from pathlib import Path

# Built-in controls and SfSymbol literals, excluding the generated full catalog.
# Add any dynamically constructed app symbols here as well.
CONTROLS = set("""
angle arrow.backward arrow.clockwise arrow.counterclockwise arrow.down arrow.down.circle
arrow.down.circle.fill arrow.forward arrow.left arrow.right arrow.up arrow.up.arrow.down
arrow.uturn.backward backward backward.fill bell book calendar camera character checkmark
chevron.backward chevron.down chevron.forward chevron.left chevron.right chevron.up
chevron.up.chevron.down circle circle.dotted clock clock.fill cloud doc.on.doc
document.on.clipboard document.on.document dot.radiowaves.left.and.right ellipsis
exclamationmark exclamationmark.triangle eye eyedropper face.smiling folder forward
forward.fill gear gearshape globe heart house house.fill icloud icloud.fill info
info.circle inset.filled.bottomthird.rectangle line.3.horizontal lock magnifyingglass
mic minus moon music.house music.house.fill music.note music.note.list music.note.square.stack.fill
paintpalette pause pause.fill pencil person person.fill photo play play.fill plus
plus.square.on.square progress.indicator questionmark radio radio.fill rectangle
rectangle.3.group safari safari.fill scissors shadow sidebar.left sparkles speaker
speaker.slash.fill speaker.wave.1.fill speaker.wave.2.fill speaker.wave.3.fill square
square.3.layers.3d square.and.arrow.up square.dashed square.stack square.stack.fill
star star.fill trash waveform wifi xmark xmark.circle
""".split())


def pack(src, dest, sources):
    data = (src / "index.sfc").read_bytes()
    if hashlib.sha256(data).hexdigest() != "c871c3ce1132bc8cf9f5886acd8d3060ddf338070b19aa2d1e182b4638218a87":
        raise ValueError("Review the Glasmio catalog and built-in icons after dependency changes")
    header, *entries = gzip.decompress(data).decode().splitlines()
    index = {}
    for line in entries:
        key, shard, offset, size = line.split("\t")
        index[key] = (shard, int(offset), int(size))

    def read(key):
        shard, offset, size = index[key]
        with (src / (shard + ".sfc")).open("rb") as f:
            f.seek(offset)
            payload = f.read(size)
        if len(payload) != size:
            raise ValueError("Truncated icon data: " + key)
        return payload

    lines = gzip.decompress((src / "names.sfc").read_bytes()).decode().splitlines()
    names = {line.split("\t")[0]: line.split("\t")[-1] for line in lines}
    used = CONTROLS.copy()
    for path in sources.rglob("*"):
        if path.suffix in (".java", ".kt"):
            literals = re.findall(r'"([a-z0-9._]+)"', path.read_text("utf8"))
            used.update(name for name in literals if name in names)
    # Include locale, RTL and filled forms, even when selected by the library.
    roots = {names[name] for name in used}
    keep = roots.copy()
    for root in roots:
        for suffix in (".fill", ".rtl", ".fill.rtl", ".rtl.fill"):
            if root + suffix in names:
                keep.add(names[root + suffix])
    selected = {key for key in index if key.startswith("symbols/fill-images/")}
    selected.update(("symbols/index.json", "symbols/resource-selection.json.sfgz"))
    for name in keep:
        key = "symbols/" + name + ".json"
        selected.add(key)
        symbol = json.loads(gzip.decompress(read(key)))
        selected.update(v["asset"] for v in symbol.get("systemVariants", []) if v.get("asset"))
    catalog = json.loads(gzip.decompress(read("symbols/index.json")))
    catalog["symbols"] = [s for s in catalog["symbols"] if names.get(s, s) in keep]

    dest.mkdir(parents=True, exist_ok=True)
    def write_table(name, rows):
        (dest / name).write_bytes(gzip.compress(("\n".join(rows) + "\n").encode(), mtime=0))
    write_table("names.sfc", [line for line in lines if line.split("\t")[-1] in keep])
    rows = [header]
    shard_id = 0
    block = bytearray()
    for key in sorted(selected, key=index.__getitem__):
        payload = read(key)
        if key == "symbols/index.json":
            payload = gzip.compress(json.dumps(catalog, separators=(",", ":")).encode(), mtime=0)
        if len(block) + len(payload) > 1024 * 1024:
            (dest / f"{shard_id}.sfc").write_bytes(block)
            block.clear()
            shard_id += 1
        rows.append(f"{key}\t{shard_id}\t{len(block)}\t{len(payload)}")
        block.extend(payload)
    (dest / f"{shard_id}.sfc").write_bytes(block)
    write_table("index.sfc", rows)
    print(f"Glasmio: kept {len(keep)} symbols, {len(selected)} resources in {shard_id + 1} shards")


if __name__ == "__main__":
    pack(*map(Path, sys.argv[1:]))
