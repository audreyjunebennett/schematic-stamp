#!/usr/bin/env python3
"""
Minimal read-only Anvil (.mca) reader for 1.18+ worlds.

Only what the world-to-schem extractor needs: per-chunk block palettes and
packed indices, block entities, and the world's DataVersion.
"""
from __future__ import annotations

import gzip
import io
import zlib
from dataclasses import dataclass, field
from pathlib import Path

import nbtlib
import numpy as np

AIR = "minecraft:air"


def state_string(entry: nbtlib.Compound) -> str:
    name = str(entry["Name"])
    props = entry.get("Properties")
    if not props:
        return name
    inner = ",".join(f"{k}={props[k]}" for k in sorted(props.keys()))
    return f"{name}[{inner}]"


def unpack_indices(data: np.ndarray, palette_len: int, count: int = 4096) -> np.ndarray:
    """Unpack 1.16+ packed longs (entries never straddle longs)."""
    bits = max(4, (palette_len - 1).bit_length())
    per_long = 64 // bits
    words = data.astype(np.int64).view(np.uint64)
    shifts = (np.arange(per_long, dtype=np.uint64) * np.uint64(bits))
    mask = np.uint64((1 << bits) - 1)
    out = ((words[:, None] >> shifts[None, :]) & mask).reshape(-1)
    return out[:count].astype(np.int32)


@dataclass
class Chunk:
    cx: int
    cz: int
    data_version: int
    # section y -> (palette list of state strings, 4096 int32 indices in yzx order)
    sections: dict[int, tuple[list[str], np.ndarray]] = field(default_factory=dict)
    block_entities: list[nbtlib.Compound] = field(default_factory=list)


def parse_chunk(root: nbtlib.Compound) -> Chunk | None:
    if "sections" not in root:
        return None  # pre-1.18 or proto chunk layout
    status = str(root.get("Status", "minecraft:full"))
    if status not in ("minecraft:full", "full"):
        return None
    chunk = Chunk(
        cx=int(root["xPos"]),
        cz=int(root["zPos"]),
        data_version=int(root.get("DataVersion", 0)),
    )
    for section in root["sections"]:
        states = section.get("block_states")
        if states is None:
            continue
        palette = [state_string(p) for p in states["palette"]]
        if len(palette) == 1:
            if palette[0] in ("minecraft:air", "minecraft:cave_air", "minecraft:void_air"):
                continue
            idx = np.zeros(4096, dtype=np.int32)
        else:
            idx = unpack_indices(np.asarray(states["data"]), len(palette))
        chunk.sections[int(section["Y"])] = (palette, idx)
    chunk.block_entities = list(root.get("block_entities", []))
    return chunk


def read_region(path: Path):
    """Yield Chunk objects from one .mca file."""
    raw = path.read_bytes()
    if len(raw) < 8192:
        return
    for i in range(1024):
        entry = int.from_bytes(raw[i * 4 : i * 4 + 4], "big")
        offset, sectors = entry >> 8, entry & 0xFF
        if offset == 0 or sectors == 0:
            continue
        start = offset * 4096
        length = int.from_bytes(raw[start : start + 4], "big")
        kind = raw[start + 4]
        if kind & 0x80:
            continue  # external .mcc chunk; not used by these packs
        payload = raw[start + 5 : start + 4 + length]
        if kind == 1:
            data = gzip.decompress(payload)
        elif kind == 2:
            data = zlib.decompress(payload)
        elif kind == 3:
            data = payload
        else:
            continue
        root = nbtlib.File.parse(io.BytesIO(data))
        chunk = parse_chunk(root)
        if chunk is not None:
            yield chunk


def iter_world_chunks(world: Path):
    for path in sorted((world / "region").glob("r.*.*.mca")):
        yield from read_region(path)
