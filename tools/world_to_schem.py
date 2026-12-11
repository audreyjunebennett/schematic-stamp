#!/usr/bin/env python3
"""
Cut every build out of a superflat showcase world into library stamps.

Showcase packs ship as worlds with builds laid out on a grid on flat ground.
This tool:
  1. reads the flat generator layers (or samples the world) to find ground Y,
  2. maps every column that has blocks above the ground,
  3. groups nearby columns into builds (gap tolerance, small specks dropped),
  4. copies each build's blocks from ground+1 up (the pad layer is dropped) + block entities into a Sponge v2 .schem,
  5. writes library/<category>/<stamp-id>/ like extract_library.py does.

Usage:
  node scripts/python.mjs tools/world_to_schem.py "import/japanesehousepack" --category japanese_houses --dry-run
  node scripts/python.mjs tools/world_to_schem.py "import/japanesehousepack" --category japanese_houses
"""
from __future__ import annotations

import argparse
import time
from collections import Counter, deque
from dataclasses import dataclass, field
from pathlib import Path

import nbtlib
import numpy as np

from anvil import iter_world_chunks
from extract_library import DEFAULT_DEST, write_stamp_files
from schem_io import DEFAULT_JAR, EMPTY_BLOCKS

AIR_NAMES = frozenset({"minecraft:air", "minecraft:cave_air", "minecraft:void_air"})
BE_SKIP_KEYS = frozenset({"id", "x", "y", "z", "keepPacked"})


def base_name(state: str) -> str:
    return state.split("[", 1)[0]


# ---------------------------------------------------------------- ground


def flat_ground_top(world: Path) -> tuple[int, str] | None:
    """(top ground Y, top layer block) from a superflat level.dat, or None."""
    try:
        data = nbtlib.load(world / "level.dat")["Data"]
        gen = data["WorldGenSettings"]["dimensions"]["minecraft:overworld"]["generator"]
        if str(gen["type"]) != "minecraft:flat":
            return None
        layers = gen["settings"]["layers"]
    except (KeyError, OSError):
        return None
    total = sum(int(layer["height"]) for layer in layers)
    if total == 0:
        return None
    return -64 + total - 1, str(layers[-1]["block"])


# ---------------------------------------------------------------- pass 1


def scan_footprint(world: Path, ground_y: int):
    """Per chunk: 16x16 bool mask of columns with any block above ground."""
    """Per chunk: 16x16 int16 top Y of columns with blocks above ground (else ground_y)."""
    masks: dict[tuple[int, int], np.ndarray] = {}
    for chunk in iter_world_chunks(world):
        tops = np.full((16, 16), ground_y, dtype=np.int16)
        for sy in sorted(chunk.sections):
            palette, idx = chunk.sections[sy]
            if sy * 16 + 15 <= ground_y:
                continue
            solid = np.array([p not in AIR_NAMES for p in palette])
            if not solid.any():
                continue
            vol = solid[idx.reshape(16, 16, 16)]  # y, z, x
            first = max(0, ground_y + 1 - sy * 16)
            for ly in range(first, 16):
                tops[vol[ly]] = sy * 16 + ly
        if (tops > ground_y).any():
            masks[(chunk.cx, chunk.cz)] = tops
    return masks


def assemble(masks: dict[tuple[int, int], np.ndarray], ground_y: int):
    """(footprint bool grid, top-Y grid, origin x, origin z)."""
    cxs = [k[0] for k in masks]
    czs = [k[1] for k in masks]
    cx0, cz0 = min(cxs), min(czs)
    shape = ((max(czs) - cz0 + 1) * 16, (max(cxs) - cx0 + 1) * 16)
    tops = np.full(shape, ground_y, dtype=np.int16)
    for (cx, cz), m in masks.items():
        oz, ox = (cz - cz0) * 16, (cx - cx0) * 16
        tops[oz : oz + 16, ox : ox + 16] = m
    return tops > ground_y, tops, cx0 * 16, cz0 * 16


def dilate(mask: np.ndarray, r: int) -> np.ndarray:
    out = mask.copy()
    for _ in range(r):
        grown = out.copy()
        grown[1:, :] |= out[:-1, :]
        grown[:-1, :] |= out[1:, :]
        grown[:, 1:] |= out[:, :-1]
        grown[:, :-1] |= out[:, 1:]
        out = grown
    return out


def label_components(mask: np.ndarray) -> tuple[np.ndarray, int]:
    """4-connected labels (1..n) via scanline BFS; 0 = background."""
    labels = np.zeros(mask.shape, dtype=np.int32)
    h, w = mask.shape
    n = 0
    for z0, x0 in zip(*np.nonzero(mask)):
        if labels[z0, x0]:
            continue
        n += 1
        labels[z0, x0] = n
        queue = deque([(z0, x0)])
        while queue:
            z, x = queue.popleft()
            for nz, nx in ((z - 1, x), (z + 1, x), (z, x - 1), (z, x + 1)):
                if 0 <= nz < h and 0 <= nx < w and mask[nz, nx] and not labels[nz, nx]:
                    labels[nz, nx] = n
                    queue.append((nz, nx))
    return labels, n


@dataclass
class Build:
    label: int
    minx: int
    minz: int
    maxx: int
    maxz: int
    columns: np.ndarray  # bool [z, x] within the bbox
    miny: int = 0
    maxy: int = 0
    vol: np.ndarray | None = None  # global palette ids [y, z, x]
    block_entities: list = field(default_factory=list)

    @property
    def width(self) -> int:
        return self.maxx - self.minx + 1

    @property
    def length(self) -> int:
        return self.maxz - self.minz + 1


def find_builds(grid, ox, oz, gap: int, min_columns: int, tops=None) -> list[Build]:
    labels, n = label_components(dilate(grid, gap))
    labels[~grid] = 0
    builds: list[Build] = []
    zs, xs = np.nonzero(labels)
    lab = labels[zs, xs]
    order = np.argsort(lab, kind="stable")
    zs, xs, lab = zs[order], xs[order], lab[order]
    bounds = np.flatnonzero(np.diff(lab)) + 1
    for gz, gx in zip(np.split(zs, bounds), np.split(xs, bounds)):
        if len(gz) < min_columns:
            continue
        l = int(labels[gz[0], gx[0]])
        z0, z1, x0, x1 = gz.min(), gz.max(), gx.min(), gx.max()
        cols = labels[z0 : z1 + 1, x0 : x1 + 1] == l
        b = Build(l, int(x0 + ox), int(z0 + oz), int(x1 + ox), int(z1 + oz), cols)
        if tops is not None:
            b.maxy = int(tops[gz, gx].max())
        builds.append(b)
    # row-major order (north to south, then west to east), rows bucketed by 8 blocks
    builds.sort(key=lambda b: (b.minz // 8, b.minx))
    return builds


# ---------------------------------------------------------------- pass 2


def fill_builds(world: Path, builds: list[Build], base_y: int, max_y: int = 320):
    """Copy blocks from base_y up (callers pass ground+1 so display pads are left out)."""
    ground_y = base_y
    palette: dict[str, int] = {"minecraft:air": 0}
    by_chunk: dict[tuple[int, int], list[Build]] = {}
    for b in builds:
        for cx in range(b.minx >> 4, (b.maxx >> 4) + 1):
            for cz in range(b.minz >> 4, (b.maxz >> 4) + 1):
                by_chunk.setdefault((cx, cz), []).append(b)
        top = b.maxy if b.maxy > ground_y else max_y - 1
        b.vol = np.zeros((top - ground_y + 1, b.length, b.width), dtype=np.int32)

    for chunk in iter_world_chunks(world):
        hits = by_chunk.get((chunk.cx, chunk.cz))
        if not hits:
            continue
        cbx, cbz = chunk.cx * 16, chunk.cz * 16
        for sy, (pal, idx) in chunk.sections.items():
            y_lo = sy * 16
            if y_lo + 15 < ground_y:
                continue
            gids = np.array([palette.setdefault(s, len(palette)) for s in pal], dtype=np.int32)
            vol = gids[idx.reshape(16, 16, 16)]
            for b in hits:
                # overlap of chunk and build bbox in x/z
                x0, x1 = max(cbx, b.minx), min(cbx + 15, b.maxx)
                z0, z1 = max(cbz, b.minz), min(cbz + 15, b.maxz)
                if x0 > x1 or z0 > z1:
                    continue
                ly0 = max(0, ground_y - y_lo)
                ly1 = min(16, ground_y + b.vol.shape[0] - y_lo)
                if ly0 >= ly1:
                    continue
                part = vol[ly0:ly1, z0 - cbz : z1 - cbz + 1, x0 - cbx : x1 - cbx + 1]
                vy = y_lo + ly0 - ground_y
                b.vol[vy : vy + part.shape[0], z0 - b.minz : z1 - b.minz + 1,
                      x0 - b.minx : x1 - b.minx + 1] = part
        for be in chunk.block_entities:
            x, y, z = int(be["x"]), int(be["y"]), int(be["z"])
            for b in hits:
                if (b.minx <= x <= b.maxx and b.minz <= z <= b.maxz and y >= ground_y
                        and b.columns[z - b.minz, x - b.minx]):
                    b.block_entities.append(be)

    names = [None] * len(palette)
    for s, i in palette.items():
        names[i] = s
    empty = np.array([base_name(s) in EMPTY_BLOCKS for s in names])
    for b in builds:
        v = b.vol
        v[:, ~b.columns] = 0  # neighbour bleed outside this build's footprint
        occupied = np.nonzero(~empty[v].reshape(v.shape[0], -1).all(axis=1))[0]
        if len(occupied) == 0:
            b.vol = None
            continue
        b.miny = int(occupied[0]) + ground_y
        b.maxy = int(occupied[-1]) + ground_y
        b.vol = v[occupied[0] : occupied[-1] + 1]
    return names


# ---------------------------------------------------------------- write


def encode_varints(values: np.ndarray) -> bytes:
    out = bytearray()
    for v in values.tolist():
        while True:
            byte = v & 0x7F
            v >>= 7
            if v:
                out.append(byte | 0x80)
            else:
                out.append(byte)
                break
    return bytes(out)


def write_schem(path: Path, b: Build, names: list[str], data_version: int, stamp_id: str) -> None:
    flat = b.vol.reshape(-1)  # y, z, x == x + z*W + y*W*L
    used, local = np.unique(flat, return_inverse=True)
    palette = nbtlib.Compound({names[g]: nbtlib.Int(i) for i, g in enumerate(used)})
    entities = nbtlib.List[nbtlib.Compound]()
    for be in b.block_entities:
        entry = nbtlib.Compound({k: v for k, v in be.items() if k not in BE_SKIP_KEYS})
        entry["Id"] = nbtlib.String(str(be["id"]))
        entry["Pos"] = nbtlib.IntArray(
            [int(be["x"]) - b.minx, int(be["y"]) - b.miny, int(be["z"]) - b.minz]
        )
        if 0 <= entry["Pos"][1] < b.vol.shape[0]:
            entities.append(entry)
    root = nbtlib.File(
        {
            "Version": nbtlib.Int(2),
            "DataVersion": nbtlib.Int(data_version),
            "Width": nbtlib.Short(b.width),
            "Height": nbtlib.Short(b.vol.shape[0]),
            "Length": nbtlib.Short(b.length),
            "Offset": nbtlib.IntArray([0, 0, 0]),
            "PaletteMax": nbtlib.Int(len(used)),
            "Palette": palette,
            "BlockData": nbtlib.ByteArray(
                np.frombuffer(encode_varints(local.astype(np.int64)), dtype=np.int8).copy()
            ),
            "BlockEntities": entities,
            "Metadata": nbtlib.Compound(
                {
                    "Name": nbtlib.String(stamp_id),
                    "CreatedBy": nbtlib.String("world_to_schem.py"),
                    "SourceMinX": nbtlib.Int(b.minx),
                    "SourceMinY": nbtlib.Int(b.miny),
                    "SourceMinZ": nbtlib.Int(b.minz),
                }
            ),
        },
        root_name="",
    )
    path.parent.mkdir(parents=True, exist_ok=True)
    root.save(path, gzipped=True)


def world_data_version(world: Path) -> int:
    try:
        return int(nbtlib.load(world / "level.dat")["Data"]["DataVersion"])
    except (KeyError, OSError):
        return 0


# ---------------------------------------------------------------- main


def main() -> None:
    parser = argparse.ArgumentParser(description="Cut builds out of a showcase world into library/.")
    parser.add_argument("world", type=Path, help="World folder (contains level.dat and region/)")
    parser.add_argument("--category", required=True, help="Library folder, e.g. japanese_houses")
    parser.add_argument("--prefix", help="Stamp id prefix (default: category)")
    parser.add_argument("--dest", type=Path, default=DEFAULT_DEST)
    parser.add_argument("--jar", type=Path, default=DEFAULT_JAR)
    parser.add_argument("--ground-y", type=int, help="Top ground Y (default: from flat generator)")
    parser.add_argument("--gap", type=int, default=1,
                        help="Join parts closer than this many blocks into one build")
    parser.add_argument("--min-columns", type=int, default=12,
                        help="Drop footprints smaller than this (labels, stray plants)")
    parser.add_argument("--min-height", type=int, default=3, help="Drop builds shorter than this")
    parser.add_argument("--limit", type=int, help="Only write the first N builds")
    parser.add_argument("--dry-run", action="store_true", help="List builds; write nothing")
    args = parser.parse_args()

    world = args.world
    flat = flat_ground_top(world)
    if args.ground_y is not None:
        ground_y, ground_block = args.ground_y, (flat[1] if flat else "minecraft:grass_block")
    elif flat:
        ground_y, ground_block = flat
    else:
        parser.error("Not a superflat world; pass --ground-y")
    prefix = args.prefix or args.category.replace("_", "-")

    t = time.time()
    print(f"scan {world.name}: ground y={ground_y} ({ground_block})")
    masks = scan_footprint(world, ground_y)
    if not masks:
        print("no builds found")
        return
    grid, tops, ox, oz = assemble(masks, ground_y)
    builds = find_builds(grid, ox, oz, args.gap, args.min_columns, tops)
    print(f"  {len(builds)} footprints in {time.time() - t:.0f}s")
    if args.limit:
        builds = builds[: args.limit]

    if args.dry_run:
        sizes = Counter((b.width, b.length) for b in builds)
        for b in builds[:40]:
            print(f"  x{b.minx} z{b.minz}  {b.width}x{b.length}")
        print(f"  most common sizes: {sizes.most_common(8)}")
        return

    names = fill_builds(world, builds, ground_y + 1)
    data_version = world_data_version(world)
    written = 0
    for n, b in enumerate(builds, 1):
        if b.vol is None or b.vol.shape[0] < args.min_height:
            continue
        stamp_id = f"{prefix}-{n:04d}-x{b.minx}-z{b.minz}"
        out_dir = args.dest / args.category / stamp_id
        write_schem(out_dir / "schematic.schem", b, names, data_version, stamp_id)
        write_stamp_files(out_dir, stamp_id, args.category, args.jar,
                          name=f"{prefix.replace('-', ' ').title()} {n}")
        written += 1
        if written % 100 == 0:
            print(f"  {written} written")
    print(f"Done: {written} stamps -> {args.dest / args.category} ({time.time() - t:.0f}s)")


if __name__ == "__main__":
    main()
