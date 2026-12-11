#!/usr/bin/env python3
"""
Redstone dust connection shapes for schematics that do not store them.

Legacy schematics stored only a wire's power and hand-drawn layouts store
nothing, so the side connections are recomputed from the neighbouring blocks
the way the game would draw them.
"""
from __future__ import annotations

import numpy as np

AIR = "minecraft:air"
WIRE = "minecraft:redstone_wire"
OPPOSITE = {"north": "south", "south": "north", "east": "west", "west": "east"}
STEP = {"north": (0, -1), "south": (0, 1), "west": (-1, 0), "east": (1, 0)}
CONDUCTORS = frozenset(
    {
        "minecraft:stone", "minecraft:smooth_stone", "minecraft:cobblestone", "minecraft:dirt",
        "minecraft:grass_block", "minecraft:sand", "minecraft:gravel", "minecraft:bricks",
        "minecraft:obsidian", "minecraft:snow_block", "minecraft:clay", "minecraft:netherrack",
        "minecraft:nether_bricks", "minecraft:quartz_block", "minecraft:redstone_lamp",
        "minecraft:dropper", "minecraft:dispenser", "minecraft:bedrock", "minecraft:soul_sand",
        "minecraft:stone_bricks", "minecraft:terracotta",
    }
)
ALWAYS_ATTACH = frozenset(
    {
        WIRE,
        "minecraft:redstone_torch",
        "minecraft:redstone_wall_torch",
        "minecraft:redstone_block",
        "minecraft:comparator",
        "minecraft:lever",
    }
)


def base_name(state: str) -> str:
    return state.split("[", 1)[0]


def state_props(state: str) -> dict[str, str]:
    if "[" not in state:
        return {}
    return dict(p.split("=", 1) for p in state[state.index("[") + 1 : -1].split(","))


def is_conductor(state: str) -> bool:
    base = base_name(state)
    if base.endswith(("_slab", "_stairs")):
        return False
    return base in CONDUCTORS or base.endswith(("_wool", "_terracotta", "_planks", "_concrete"))


def wire_attaches(state: str, direction: str) -> bool:
    """Whether dust draws a side toward this neighbour, which lies `direction` from it."""
    base = base_name(state)
    if base in ALWAYS_ATTACH:
        return True
    if base == "minecraft:repeater":
        return state_props(state)["facing"] in (direction, OPPOSITE[direction])
    if base == "minecraft:observer":
        return state_props(state)["facing"] == direction
    return False


def connect_wires(states: np.ndarray) -> None:
    """Fill in redstone_wire side connections in place; states is (y, z, x) of str."""
    height, length, width = states.shape

    def at(x: int, y: int, z: int) -> str:
        if 0 <= x < width and 0 <= y < height and 0 <= z < length:
            return states[y, z, x]
        return AIR

    is_wire = np.vectorize(lambda s: base_name(s) == WIRE)(states)
    for y, z, x in zip(*np.nonzero(is_wire)):
        power = state_props(states[y, z, x]).get("power", "0")
        above_open = not is_conductor(at(x, y + 1, z))
        sides: dict[str, str] = {}
        for d, (dx, dz) in STEP.items():
            nx, nz = x + dx, z + dz
            beside = at(nx, y, nz)
            if wire_attaches(beside, d):
                sides[d] = "side"
            elif above_open and base_name(at(nx, y + 1, nz)) == WIRE:
                sides[d] = "up"
            elif not is_conductor(beside) and base_name(at(nx, y - 1, nz)) == WIRE:
                sides[d] = "side"
        if len(sides) == 1:
            only = next(iter(sides))
            sides[OPPOSITE[only]] = "side"
        elif not sides:
            sides = {d: "side" for d in STEP}
        props = {d: sides.get(d, "none") for d in ("east", "north", "south", "west")}
        props["power"] = power
        states[y, z, x] = f"{WIRE}[" + ",".join(f"{k}={props[k]}" for k in sorted(props)) + "]"
