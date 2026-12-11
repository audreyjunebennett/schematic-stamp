#!/usr/bin/env python3
"""
Import a vanilla structure-block .nbt file into the library as a stamp.

Structure files from web circuit libraries often store bare block states
(``repeater[facing=north]``) and leave the ground out, since you build them on
the floor of your world. This fills in the missing state properties with the
game's defaults, joins redstone dust the way the game draws it, and puts smooth
stone under every block that has to stand on something.

Usage:
  node scripts/python.mjs tools/structure_to_schem.py downloads/xor_gate.nbt \
      --category redstone --id redstone-xor-gate --name "XOR gate"
"""
from __future__ import annotations

import argparse
import json
import zipfile
from functools import lru_cache
from pathlib import Path

import nbtlib
import numpy as np

from extract_library import DEFAULT_DEST
from litematic_to_schem import build_schem, save_stamp
from redstone_wire import AIR, WIRE, base_name, connect_wires, state_props
from schem_io import DEFAULT_JAR
from world_to_schem import BE_SKIP_KEYS

FLOOR = "minecraft:smooth_stone"
CURRENT_DATA_VERSION = 4903
DEFAULTS = {
    "powered": "false", "lit": "false", "facing": "north", "face": "wall", "delay": "1",
    "mode": "compare", "locked": "false", "power": "0", "inverted": "false", "type": "single",
    "enabled": "true", "extended": "false", "age": "0", "rotation": "0", "level": "0", "axis": "y",
    "half": "bottom", "shape": "straight", "waterlogged": "false", "triggered": "false",
}
LIT_BY_DEFAULT = frozenset({"minecraft:redstone_torch", "minecraft:redstone_wall_torch", "minecraft:furnace"})
NEEDS_FLOOR = frozenset(
    {
        WIRE, "minecraft:repeater", "minecraft:comparator", "minecraft:redstone_torch",
        "minecraft:stone_pressure_plate", "minecraft:oak_pressure_plate", "minecraft:rail",
        "minecraft:powered_rail", "minecraft:detector_rail", "minecraft:activator_rail",
    }
)
FLOOR_FACED = frozenset({"minecraft:lever", "minecraft:stone_button", "minecraft:oak_button"})
SKIP_PROPS = frozenset({"waterlogged"})


@lru_cache(maxsize=None)
def _jar_blockstates(jar: str) -> dict[str, dict[str, list[str]]]:
    """Property names and values each block's model file mentions, keyed by block id."""
    out: dict[str, dict[str, list[str]]] = {}
    with zipfile.ZipFile(jar) as zf:
        prefix = "assets/minecraft/blockstates/"
        for entry in zf.namelist():
            if not entry.startswith(prefix) or not entry.endswith(".json"):
                continue
            doc = json.loads(zf.read(entry))
            props: dict[str, list[str]] = {}

            def note(key: str, value: str) -> None:
                values = props.setdefault(key, [])
                for v in value.split("|"):
                    if v not in values:
                        values.append(v)

            for variant in doc.get("variants", {}):
                for pair in filter(None, variant.split(",")):
                    note(*pair.split("=", 1))
            for part in doc.get("multipart", []):
                for cond in (part.get("when") or {}).get("OR", [part.get("when") or {}]):
                    for key, value in cond.items():
                        note(key, str(value))
            out["minecraft:" + entry[len(prefix):-5]] = props
    return out


def full_state(name: str, props: dict[str, str], jar: Path = DEFAULT_JAR) -> str:
    """The block state with every property its model needs, missing ones at the game default."""
    known = _jar_blockstates(str(jar)).get(name, {})
    merged = dict(props)
    for key, values in known.items():
        if key in merged or key in SKIP_PROPS:
            continue
        if key == "lit" and name in LIT_BY_DEFAULT:
            merged[key] = "true"
        elif DEFAULTS.get(key) in values or (name == WIRE and key in DEFAULTS):
            merged[key] = DEFAULTS[key]
        elif values:
            merged[key] = values[0]
    if not merged:
        return name
    return name + "[" + ",".join(f"{k}={merged[k]}" for k in sorted(merged)) + "]"


def needs_floor(state: str) -> bool:
    base = base_name(state)
    if base in NEEDS_FLOOR:
        return True
    return base in FLOOR_FACED and state_props(state).get("face") == "floor"


def convert(path: Path, jar: Path = DEFAULT_JAR) -> tuple[nbtlib.File, int]:
    """Return (Sponge v2 root, how many layers the floor added below the structure)."""
    src = nbtlib.load(path)
    sx, sy, sz = (int(v) for v in src["size"])
    palette = [
        full_state(str(p["Name"]), {str(k): str(v) for k, v in p.get("Properties", {}).items()}, jar)
        for p in src["palette"]
    ]
    grid = np.full((sy + 1, sz, sx), AIR, dtype=object)
    entities = []
    for block in src["blocks"]:
        x, y, z = (int(v) for v in block["pos"])
        grid[y + 1, z, x] = palette[int(block["state"])]
        if "nbt" in block:
            entry = nbtlib.Compound({k: v for k, v in block["nbt"].items() if k not in BE_SKIP_KEYS})
            entry["Id"] = nbtlib.String(str(block["nbt"].get("id", base_name(grid[y + 1, z, x]))))
            entry["Pos"] = nbtlib.IntArray([x, y + 1, z])
            entities.append(entry)
    for y, z, x in zip(*np.nonzero(np.vectorize(needs_floor)(grid))):
        if grid[y - 1, z, x] == AIR:
            grid[y - 1, z, x] = FLOOR
    shift = 1
    if all(s == AIR for s in grid[0].reshape(-1)):
        grid = grid[1:]
        shift = 0
        for e in entities:
            x, y, z = (int(v) for v in e["Pos"])
            e["Pos"] = nbtlib.IntArray([x, y - 1, z])
    connect_wires(grid)
    names, lookup = [AIR], {AIR: 0}
    vol = np.zeros(grid.shape, dtype=np.int64)
    for idx, s in np.ndenumerate(grid):
        if s not in lookup:
            lookup[s] = len(names)
            names.append(s)
        vol[idx] = lookup[s]
    root = build_schem(
        vol, names, nbtlib.List[nbtlib.Compound](entities), data_version=CURRENT_DATA_VERSION,
        name=path.stem, author="", created_by="structure_to_schem.py",
    )
    return root, shift


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("nbt", type=Path)
    ap.add_argument("--category", required=True)
    ap.add_argument("--id", required=True)
    ap.add_argument("--name", required=True)
    ap.add_argument("--description", default="")
    ap.add_argument("--author", default="")
    ap.add_argument("--source", default="")
    ap.add_argument("--dest", type=Path, default=DEFAULT_DEST)
    args = ap.parse_args()
    root, _ = convert(args.nbt)
    root["Metadata"]["Name"] = nbtlib.String(args.name)
    save_stamp(root, args.dest / args.category / args.id, args.id, args.category, DEFAULT_JAR,
               name=args.name, description=args.description, author=args.author, source=args.source)


if __name__ == "__main__":
    main()
