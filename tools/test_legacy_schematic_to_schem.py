#!/usr/bin/env python3
"""Unit tests for legacy_schematic_to_schem."""
from __future__ import annotations

import tempfile
import unittest
from pathlib import Path

import nbtlib
import numpy as np

from legacy_schematic_to_schem import convert, legacy_state
from schem_io import idx_xyz, load_schem


def legacy_file(path: Path, blocks: dict[tuple[int, int, int], tuple[int, int]], size: tuple[int, int, int]) -> None:
    w, h, l = size
    ids = np.zeros(w * h * l, dtype=np.int8)
    data = np.zeros(w * h * l, dtype=np.int8)
    for (x, y, z), (block_id, meta) in blocks.items():
        i = idx_xyz(x, y, z, w, l)
        ids[i] = np.uint8(block_id).view(np.int8)
        data[i] = meta
    nbtlib.File(
        {
            "Width": nbtlib.Short(w),
            "Height": nbtlib.Short(h),
            "Length": nbtlib.Short(l),
            "Materials": nbtlib.String("Alpha"),
            "Blocks": nbtlib.ByteArray(ids),
            "Data": nbtlib.ByteArray(data),
            "Entities": nbtlib.List[nbtlib.Compound](),
            "TileEntities": nbtlib.List[nbtlib.Compound](
                [nbtlib.Compound({"id": nbtlib.String("Dropper"), "x": nbtlib.Int(0), "y": nbtlib.Int(0), "z": nbtlib.Int(0)})]
            ),
        },
        root_name="Schematic",
    ).save(path, gzipped=True)


class LegacyStateTests(unittest.TestCase):
    def test_redstone_components_follow_flattening(self) -> None:
        self.assertEqual(legacy_state(158, 1), "minecraft:dropper[facing=up,triggered=false]")
        self.assertEqual(legacy_state(154, 3), "minecraft:hopper[enabled=true,facing=south]")
        self.assertEqual(
            legacy_state(94, 1 | 4),
            "minecraft:repeater[delay=2,facing=west,locked=false,powered=true]",
        )
        self.assertEqual(
            legacy_state(149, 3 | 4), "minecraft:comparator[facing=east,mode=subtract,powered=false]"
        )
        self.assertEqual(legacy_state(76, 4), "minecraft:redstone_wall_torch[facing=north,lit=true]")
        self.assertEqual(legacy_state(75, 5), "minecraft:redstone_torch[lit=false]")
        self.assertEqual(legacy_state(159, 4), "minecraft:yellow_terracotta")
        self.assertEqual(legacy_state(44, 8), "minecraft:smooth_stone_slab[type=top,waterlogged=false]")

    def test_unknown_id_is_reported(self) -> None:
        with self.assertRaises(KeyError):
            legacy_state(250, 0)


class ConvertTests(unittest.TestCase):
    def test_wire_connections_and_block_entities(self) -> None:
        blocks = {
            (0, 0, 0): (158, 1),
            (1, 0, 0): (55, 3),
            (2, 0, 0): (55, 2),
            (1, 0, 1): (76, 5),
        }
        with tempfile.TemporaryDirectory() as tmp:
            src = Path(tmp) / "t.schematic"
            legacy_file(src, blocks, (3, 1, 2))
            schem = convert(src)
            out = Path(tmp) / "t.schem"
            schem.save(out, gzipped=True)
            w, _h, l, arr, names = load_schem(out)

        self.assertEqual(names[arr[idx_xyz(0, 0, 0, w, l)]], "minecraft:dropper[facing=up,triggered=false]")
        self.assertEqual(
            names[arr[idx_xyz(1, 0, 0, w, l)]],
            "minecraft:redstone_wire[east=side,north=none,power=3,south=side,west=none]",
        )
        self.assertEqual(
            names[arr[idx_xyz(2, 0, 0, w, l)]],
            "minecraft:redstone_wire[east=side,north=none,power=2,south=none,west=side]",
        )
        entity = schem["BlockEntities"][0]
        self.assertEqual(str(entity["Id"]), "minecraft:dropper")
        self.assertEqual(list(entity["Pos"]), [0, 0, 0])


if __name__ == "__main__":
    unittest.main()
