#!/usr/bin/env python3
"""
Import a pre-1.13 MCEdit/WorldEdit .schematic (numeric block ids) into the
library as a stamp.

Block ids and data values are translated with the same conventions the game's
1.13 flattening used. Only the ids in LEGACY_BLOCKS are supported: an unknown
id stops the import and names the id, so the table can be extended. Redstone
wire connections are recomputed from neighbours, since legacy wire stored only
its power. Block entities keep their position and id; their legacy contents
(numeric item ids) are dropped.

Usage:
  node scripts/python.mjs tools/legacy_schematic_to_schem.py import/pmc/elevator.schematic \
      --category redstone --id redstone-dropper-elevator --name "Dropper Elevator"
"""
from __future__ import annotations

import argparse
from pathlib import Path

import nbtlib
import numpy as np

from extract_library import DEFAULT_DEST
from litematic_to_schem import build_schem, save_stamp, slugify
from redstone_wire import base_name, connect_wires
from schem_io import DEFAULT_JAR

AIR = "minecraft:air"
STATE_DATA_VERSION = 4556
"""States are written with current block names, so the game must not upgrade them."""

COLORS = (
    "white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray",
    "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black",
)
HORIZONTAL = ("south", "west", "north", "east")
SIX_WAY = ("down", "up", "north", "south", "west", "east")
WALL_TORCH = {1: "east", 2: "west", 3: "south", 4: "north"}
STONE_SLABS = {
    0: "smooth_stone_slab",
    1: "sandstone_slab",
    3: "cobblestone_slab",
    4: "brick_slab",
    5: "stone_brick_slab",
    6: "nether_brick_slab",
    7: "quartz_slab",
}
PLANKS = ("oak", "spruce", "birch", "jungle", "acacia", "dark_oak")
SIMPLE = {
    1: "stone",
    2: "grass_block",
    3: "dirt",
    4: "cobblestone",
    7: "bedrock",
    12: "sand",
    13: "gravel",
    20: "glass",
    41: "gold_block",
    42: "iron_block",
    45: "bricks",
    48: "mossy_cobblestone",
    49: "obsidian",
    57: "diamond_block",
    80: "snow_block",
    82: "clay",
    87: "netherrack",
    89: "glowstone",
    98: "stone_bricks",
    112: "nether_bricks",
    123: "redstone_lamp",
    124: "redstone_lamp[lit=true]",
    152: "redstone_block",
    155: "quartz_block",
    165: "slime_block",
    172: "terracotta",
}
TILE_ENTITY_IDS = {
    "Chest": "minecraft:chest",
    "Comparator": "minecraft:comparator",
    "Dropper": "minecraft:dropper",
    "Hopper": "minecraft:hopper",
    "Trap": "minecraft:dispenser",
    "Furnace": "minecraft:furnace",
    "Sign": "minecraft:sign",
}


def _facing6(data: int) -> str:
    return SIX_WAY[data & 7] if (data & 7) < 6 else "down"


def legacy_state(block_id: int, data: int) -> str:
    """Modern block state for a legacy id/data pair; raises KeyError if unsupported."""
    if block_id == 0:
        return AIR
    if block_id in SIMPLE:
        return "minecraft:" + SIMPLE[block_id]
    if block_id == 5:
        return f"minecraft:{PLANKS[data % 6]}_planks"
    if block_id == 35:
        return f"minecraft:{COLORS[data & 15]}_wool"
    if block_id == 95:
        return f"minecraft:{COLORS[data & 15]}_stained_glass"
    if block_id == 159:
        return f"minecraft:{COLORS[data & 15]}_terracotta"
    if block_id == 44 and (data & 7) in STONE_SLABS:
        half = "top" if data & 8 else "bottom"
        return f"minecraft:{STONE_SLABS[data & 7]}[type={half},waterlogged=false]"
    if block_id in (50, 75, 76):
        lit = "true" if block_id != 75 else "false"
        torch = "torch" if block_id == 50 else "redstone_torch"
        wall = "wall_torch" if block_id == 50 else "redstone_wall_torch"
        lit_prop = "" if block_id == 50 else f",lit={lit}"
        if data in WALL_TORCH:
            return f"minecraft:{wall}[facing={WALL_TORCH[data]}{lit_prop}]"
        return f"minecraft:{torch}" + (f"[lit={lit}]" if block_id != 50 else "")
    if block_id == 55:
        return f"minecraft:redstone_wire[power={data & 15}]"
    if block_id in (93, 94):
        powered = "true" if block_id == 94 else "false"
        return (
            f"minecraft:repeater[delay={(data >> 2) + 1},facing={HORIZONTAL[data & 3]},"
            f"locked=false,powered={powered}]"
        )
    if block_id in (149, 150):
        mode = "subtract" if data & 4 else "compare"
        powered = "true" if data & 8 else "false"
        return f"minecraft:comparator[facing={HORIZONTAL[data & 3]},mode={mode},powered={powered}]"
    if block_id == 154:
        enabled = "false" if data & 8 else "true"
        facing = _facing6(data)
        return f"minecraft:hopper[enabled={enabled},facing={'down' if facing == 'up' else facing}]"
    if block_id in (23, 158):
        name = "dispenser" if block_id == 23 else "dropper"
        triggered = "true" if data & 8 else "false"
        return f"minecraft:{name}[facing={_facing6(data)},triggered={triggered}]"
    raise KeyError(f"unsupported legacy block id {block_id}:{data}")


def convert(schematic: Path) -> nbtlib.File:
    src = nbtlib.load(schematic)
    width, height, length = int(src["Width"]), int(src["Height"]), int(src["Length"])
    ids = np.frombuffer(bytes(np.asarray(src["Blocks"], dtype=np.int8)), dtype=np.uint8).astype(np.int32)
    if "AddBlocks" in src:
        raise KeyError("AddBlocks (block ids above 255) are not supported")
    data = np.asarray(src["Data"], dtype=np.int8).astype(np.int32) & 15

    states = np.empty(width * height * length, dtype=object)
    cache: dict[tuple[int, int], str] = {}
    for i, key in enumerate(zip(ids.tolist(), data.tolist())):
        if key not in cache:
            cache[key] = legacy_state(*key)
        states[i] = cache[key]
    states = states.reshape(height, length, width)
    connect_wires(states)

    names = [AIR]
    lookup = {AIR: 0}
    vol = np.zeros(states.shape, dtype=np.int64)
    for idx, state in np.ndenumerate(states):
        if state not in lookup:
            lookup[state] = len(names)
            names.append(state)
        vol[idx] = lookup[state]

    entities = nbtlib.List[nbtlib.Compound]()
    for te in src.get("TileEntities", []):
        x, y, z = int(te["x"]), int(te["y"]), int(te["z"])
        legacy_id = str(te["id"])
        entities.append(
            nbtlib.Compound(
                {
                    "Id": nbtlib.String(TILE_ENTITY_IDS.get(legacy_id, base_name(states[y, z, x]))),
                    "Pos": nbtlib.IntArray([x, y, z]),
                }
            )
        )

    return build_schem(
        vol,
        names,
        entities,
        data_version=STATE_DATA_VERSION,
        name=schematic.stem,
        author="",
        created_by="legacy_schematic_to_schem.py",
    )


def main() -> None:
    parser = argparse.ArgumentParser(description="Import a legacy .schematic into library/ as a stamp.")
    parser.add_argument("schematic", type=Path)
    parser.add_argument("--category", required=True)
    parser.add_argument("--id", help="Stamp id (default: <category>-<file name>)")
    parser.add_argument("--name", help="Display name (default: file name)")
    parser.add_argument("--author", default="")
    parser.add_argument("--description", default="")
    parser.add_argument("--source", default="", help="Where the schematic came from (URL)")
    parser.add_argument("--dest", type=Path, default=DEFAULT_DEST)
    parser.add_argument("--jar", type=Path, default=DEFAULT_JAR)
    args = parser.parse_args()

    root = convert(args.schematic)
    stamp_id = args.id or f"{slugify(args.category)}-{slugify(args.schematic.stem)}"
    save_stamp(
        root,
        args.dest / args.category / stamp_id,
        stamp_id,
        args.category,
        args.jar,
        name=args.name or args.schematic.stem.replace("_", " ").title(),
        description=args.description,
        author=args.author,
        source=args.source,
    )


if __name__ == "__main__":
    main()
