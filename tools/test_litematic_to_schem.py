#!/usr/bin/env python3
"""Unit tests for litematic_to_schem."""
from __future__ import annotations

import tempfile
import unittest
from pathlib import Path

import nbtlib
import numpy as np

from litematic_to_schem import convert, unpack_litematic_states
from schem_io import idx_xyz, load_schem, to_item_id


def pack_tight(values: list[int], bits: int) -> np.ndarray:
    total = 0
    for i, v in enumerate(values):
        total |= v << (i * bits)
    count = (len(values) * bits + 63) // 64
    longs = [(total >> (64 * i)) & 0xFFFFFFFFFFFFFFFF for i in range(count)]
    return np.array(longs, dtype=np.uint64).view(np.int64)


def block(name: str, **props: str) -> nbtlib.Compound:
    entry = nbtlib.Compound({"Name": nbtlib.String(name)})
    if props:
        entry["Properties"] = nbtlib.Compound({k: nbtlib.String(v) for k, v in props.items()})
    return entry


class UnpackTests(unittest.TestCase):
    def test_values_straddle_longs(self) -> None:
        values = [i % 5 for i in range(100)]  # 5 entries -> 3 bits, 64 % 3 != 0
        out = unpack_litematic_states(pack_tight(values, 3), palette_len=5, count=100)
        self.assertEqual(out.tolist(), values)

    def test_minimum_two_bits(self) -> None:
        values = [i % 2 for i in range(40)]
        out = unpack_litematic_states(pack_tight(values, 2), palette_len=2, count=40)
        self.assertEqual(out.tolist(), values)


class ConvertTests(unittest.TestCase):
    def test_negative_size_region_round_trip(self) -> None:
        palette = [
            block("minecraft:air"),
            block("minecraft:stone"),
            block("minecraft:hopper", facing="down", enabled="true"),
        ]
        sx, sy, sz = 2, 2, 3
        values = [0] * (sx * sy * sz)
        values[idx_xyz(1, 0, 2, sx, sz)] = 1
        values[idx_xyz(0, 1, 0, sx, sz)] = 2
        region = nbtlib.Compound(
            {
                "Position": nbtlib.Compound({"x": nbtlib.Int(1), "y": nbtlib.Int(0), "z": nbtlib.Int(2)}),
                "Size": nbtlib.Compound({"x": nbtlib.Int(-2), "y": nbtlib.Int(2), "z": nbtlib.Int(-3)}),
                "BlockStatePalette": nbtlib.List[nbtlib.Compound](palette),
                "BlockStates": nbtlib.LongArray(pack_tight(values, 2).tolist()),
                "TileEntities": nbtlib.List[nbtlib.Compound](
                    [nbtlib.Compound({"x": nbtlib.Int(0), "y": nbtlib.Int(1), "z": nbtlib.Int(0)})]
                ),
            }
        )
        root = nbtlib.File(
            {
                "MinecraftDataVersion": nbtlib.Int(3337),
                "Metadata": nbtlib.Compound({"Name": nbtlib.String("t"), "Author": nbtlib.String("a")}),
                "Regions": nbtlib.Compound({"r": region}),
            },
            root_name="",
        )
        with tempfile.TemporaryDirectory() as tmp:
            src = Path(tmp) / "t.litematic"
            root.save(src, gzipped=True)
            schem, _meta = convert(src)
            out = Path(tmp) / "t.schem"
            schem.save(out, gzipped=True)
            w, h, l, arr, names = load_schem(out)

        self.assertEqual((w, h, l), (2, 2, 3))
        self.assertEqual(names[arr[idx_xyz(1, 0, 2, w, l)]], "minecraft:stone")
        self.assertEqual(
            names[arr[idx_xyz(0, 1, 0, w, l)]], "minecraft:hopper[enabled=true,facing=down]"
        )
        entity = schem["BlockEntities"][0]
        self.assertEqual(str(entity["Id"]), "minecraft:hopper")
        self.assertEqual(list(entity["Pos"]), [0, 1, 0])


class ItemIdTests(unittest.TestCase):
    def test_redstone_wire_is_redstone_dust(self) -> None:
        self.assertEqual(to_item_id("minecraft:redstone_wire"), "minecraft:redstone")


if __name__ == "__main__":
    unittest.main()
