#!/usr/bin/env python3
"""
Remove showcase pad blocks from Sponge v2 .schem files and delete *-replaced
duplicate folders.

Pad rules:
  - water / bubble_column at any Y
  - wool, concrete (not powder), and smooth stone on Y=0
Bottom Y slices that are only pad/air are cropped so placement sits on the
actual build. Pre-existing empty air (e.g. hanging loads) is left in place.
"""
from __future__ import annotations

import argparse
import gzip
import json
import shutil
from array import array
from collections import defaultdict
from pathlib import Path

import nbtlib
import numpy as np

import stamp_config
from schem_io import DEFAULT_JAR, decode_blockdata, generated, idx_xyz, materials_for_schem, parse_state

EMPTY_BLOCKS = frozenset(
    {
        "minecraft:air",
        "minecraft:cave_air",
        "minecraft:void_air",
        "minecraft:structure_void",
        "minecraft:barrier",
        "minecraft:light",
        "minecraft:moving_piston",
    }
)

WATER_BLOCKS = frozenset(
    {
        "minecraft:water",
        "minecraft:bubble_column",
    }
)

PAD_Y0_EXACT = frozenset(
    {
        "minecraft:smooth_stone",
        "minecraft:smooth_stone_slab",
    }
)

REPLACED_SUFFIX = "-replaced"


def is_y0_pad(base: str) -> bool:
    if base in PAD_Y0_EXACT:
        return True
    if base.endswith("_wool"):
        return True
    if base.endswith("_concrete") and not base.endswith("_concrete_powder"):
        return True
    return False


def is_display(base: str, y: int) -> bool:
    if base in WATER_BLOCKS:
        return True
    return y == 0 and is_y0_pad(base)


def encode_varint(value: int) -> bytes:
    out = bytearray()
    while True:
        byte = value & 0x7F
        value >>= 7
        if value:
            out.append(byte | 0x80)
        else:
            out.append(byte)
            return bytes(out)


def encode_blockdata(indices: array) -> bytes:
    out = bytearray()
    for value in indices:
        out.extend(encode_varint(int(value)))
    return bytes(out)


def load_root(path: Path) -> nbtlib.File:
    with gzip.open(path, "rb") as handle:
        return nbtlib.File.parse(handle)


def entity_pos(entity: nbtlib.Compound) -> tuple[int, int, int] | None:
    pos = entity.get("Pos")
    if pos is None or len(pos) < 3:
        return None
    return int(pos[0]), int(pos[1]), int(pos[2])


def strip_schem(path: Path) -> dict[str, int]:
    root = load_root(path)
    width, height, length = int(root["Width"]), int(root["Height"]), int(root["Length"])
    idx_to_name = {int(v): str(k) for k, v in root["Palette"].items()}
    arr = decode_blockdata(bytes(root["BlockData"]), width, height, length)

    def base_at(x: int, y: int, z: int) -> str:
        state = idx_to_name[arr[idx_xyz(x, y, z, width, length)]]
        base, _props = parse_state(state)
        return base

    def layer_has_build(y: int) -> bool:
        for z in range(length):
            for x in range(width):
                base = base_at(x, y, z)
                if base not in EMPTY_BLOCKS and not is_display(base, y):
                    return True
        return False

    def layer_has_display(y: int) -> bool:
        for z in range(length):
            for x in range(width):
                if is_display(base_at(x, y, z), y):
                    return True
        return False

    y_start = 0
    while y_start < height and not layer_has_build(y_start) and layer_has_display(y_start):
        y_start += 1
    y_end = height
    while y_end > y_start and not layer_has_build(y_end - 1) and layer_has_display(y_end - 1):
        y_end -= 1

    new_height = y_end - y_start
    if new_height <= 0:
        raise ValueError(f"{path} became empty after pad strip")

    removed = 0
    for y in range(0, y_start):
        for z in range(length):
            for x in range(width):
                if is_display(base_at(x, y, z), y):
                    removed += 1
    for y in range(y_end, height):
        for z in range(length):
            for x in range(width):
                if is_display(base_at(x, y, z), y):
                    removed += 1

    new_states: list[str] = []
    for y in range(y_start, y_end):
        for z in range(length):
            for x in range(width):
                state = idx_to_name[arr[idx_xyz(x, y, z, width, length)]]
                base, _props = parse_state(state)
                if is_display(base, y):
                    new_states.append("minecraft:air")
                    removed += 1
                else:
                    new_states.append(state)

    if removed == 0 and y_start == 0 and y_end == height:
        return {
            "removed": 0,
            "cropped_bottom": 0,
            "old_height": height,
            "new_height": height,
            "changed": 0,
        }

    palette: dict[str, int] = {}
    new_indices = array("H")
    for state in new_states:
        if state not in palette:
            palette[state] = len(palette)
        new_indices.append(palette[state])

    encoded = encode_blockdata(new_indices)
    root["Width"] = nbtlib.Short(width)
    root["Height"] = nbtlib.Short(new_height)
    root["Length"] = nbtlib.Short(length)
    root["Palette"] = nbtlib.Compound({name: nbtlib.Int(i) for name, i in palette.items()})
    root["PaletteMax"] = nbtlib.Int(len(palette))
    root["BlockData"] = nbtlib.ByteArray(np.frombuffer(encoded, dtype=np.int8).copy())

    if "BlockEntities" in root:
        kept = nbtlib.List[nbtlib.Compound]()
        for entity in root["BlockEntities"]:
            pos = entity_pos(entity)
            if pos is None:
                kept.append(entity)
                continue
            x, y, z = pos
            if not (0 <= x < width and y_start <= y < y_end and 0 <= z < length):
                continue
            base = base_at(x, y, z)
            if is_display(base, y):
                continue
            entity["Pos"] = nbtlib.IntArray([x, y - y_start, z])
            kept.append(entity)
        root["BlockEntities"] = kept

    root.save(path, gzipped=True)
    return {
        "removed": removed,
        "cropped_bottom": y_start,
        "old_height": height,
        "new_height": new_height,
        "changed": 1,
    }


def write_materials(stamp_dir: Path, jar: Path) -> None:
    rows = materials_for_schem(stamp_dir / "schematic.schem", jar)
    generated(stamp_dir, "materials.json", create=True).write_text(
        json.dumps(rows, indent=2) + "\n",
        encoding="utf-8",
    )


def iter_schems(root: Path) -> list[Path]:
    skip_dirs = {
        "guides",
        "renders",
        "shopping-lists",
    }
    out: list[Path] = []
    for path in root.rglob("*.schem"):
        if REPLACED_SUFFIX in path.parts:
            continue
        if any(part in skip_dirs for part in path.parts):
            continue
        out.append(path)
    return sorted(out)


def delete_replaced_folders(root: Path) -> list[Path]:
    deleted: list[Path] = []
    for path in sorted(root.iterdir()):
        if path.is_dir() and path.name.endswith(REPLACED_SUFFIX):
            shutil.rmtree(path)
            deleted.append(path)
    return deleted


def main() -> None:
    parser = argparse.ArgumentParser(description="Strip schematic showcase pads and drop -replaced copies.")
    parser.add_argument(
        "--root",
        type=Path,
        default=stamp_config.profile_dir("schematics"),
        required=stamp_config.profile_dir("schematics") is None,
    )
    parser.add_argument("--dry-run", action="store_true")
    parser.add_argument("--skip-delete", action="store_true")
    parser.add_argument(
        "--rewrite-materials",
        action="store_true",
        help="Recount materials.json from the stripped schematic",
    )
    parser.add_argument("--jar", type=Path, default=DEFAULT_JAR)
    args = parser.parse_args()
    root = args.root
    if not root.is_dir():
        raise SystemExit(f"missing schematics dir: {root}")

    if not args.skip_delete:
        replaced = [p for p in root.iterdir() if p.is_dir() and p.name.endswith(REPLACED_SUFFIX)]
        print(f"replaced folders: {len(replaced)}")
        for path in replaced:
            print(f"  delete {path.name}")
            if not args.dry_run:
                shutil.rmtree(path)

    files = iter_schems(root)
    print(f"schems to strip: {len(files)}")
    if args.dry_run:
        print("dry-run: no files written")
        return

    folder_stats: dict[str, list[int]] = defaultdict(lambda: [0, 0, 0, 0])
    changed = 0
    removed_total = 0
    cropped = 0
    for path in files:
        stats = strip_schem(path)
        folder = path.parent.name
        folder_stats[folder][0] += 1
        folder_stats[folder][1] += stats["changed"]
        folder_stats[folder][2] += stats["removed"]
        folder_stats[folder][3] += 1 if stats["cropped_bottom"] else 0
        changed += stats["changed"]
        removed_total += stats["removed"]
        if stats["cropped_bottom"]:
            cropped += 1
        if args.rewrite_materials and stats["changed"] and generated(path.parent, "materials.json").is_file():
            write_materials(path.parent, args.jar)
    for folder, (total, n_changed, n_removed, n_cropped) in sorted(folder_stats.items()):
        print(
            f"  {folder}: {n_changed}/{total} changed, "
            f"{n_removed} pad blocks removed, {n_cropped} cropped"
        )
    print(
        f"Done: {changed}/{len(files)} files changed, "
        f"{removed_total} pad blocks removed, {cropped} cropped"
    )


if __name__ == "__main__":
    main()
