#!/usr/bin/env python3
"""Unit tests for the Anvil reader and world_to_schem segmentation/writer."""
from __future__ import annotations

import tempfile
import unittest
from pathlib import Path

import numpy as np

from anvil import unpack_indices
from schem_io import load_schem
from world_to_schem import Build, find_builds, label_components, write_schem


def pack(values: list[int], bits: int) -> np.ndarray:
    per_long = 64 // bits
    longs = []
    for i in range(0, len(values), per_long):
        word = 0
        for j, v in enumerate(values[i : i + per_long]):
            word |= v << (j * bits)
        longs.append(word)
    return np.array(longs, dtype=np.uint64).view(np.int64)


class AnvilTests(unittest.TestCase):
    def test_unpack_round_trip(self) -> None:
        values = [i % 17 for i in range(4096)]  # 17 entries -> 5 bits
        out = unpack_indices(pack(values, 5), palette_len=17)
        self.assertEqual(out.tolist(), values)

    def test_minimum_four_bits(self) -> None:
        values = [i % 2 for i in range(4096)]
        out = unpack_indices(pack(values, 4), palette_len=2)
        self.assertEqual(out.tolist(), values)


class SegmentationTests(unittest.TestCase):
    def test_label_components(self) -> None:
        mask = np.zeros((6, 6), dtype=bool)
        mask[0:2, 0:2] = True
        mask[4:6, 4:6] = True
        _labels, n = label_components(mask)
        self.assertEqual(n, 2)

    def test_gap_joins_and_min_columns_drops(self) -> None:
        grid = np.zeros((20, 30), dtype=bool)
        grid[2:8, 2:8] = True      # house
        grid[2:8, 9:12] = True     # porch one block away -> joined with gap 1
        grid[2:8, 20:26] = True    # second house far away
        grid[15, 15] = True        # label speck
        builds = find_builds(grid, ox=100, oz=-50, gap=1, min_columns=5)
        self.assertEqual(len(builds), 2)
        first, second = builds
        self.assertEqual((first.minx, first.maxx, first.minz), (102, 111, -48))
        self.assertFalse(first.columns[0, 6])  # gap column is not part of the build
        self.assertEqual(second.minx, 120)

        apart = find_builds(grid, ox=0, oz=0, gap=0, min_columns=5)
        self.assertEqual(len(apart), 3)


class WriteSchemTests(unittest.TestCase):
    def test_round_trip(self) -> None:
        names = ["minecraft:air", "minecraft:stone", "minecraft:oak_stairs[facing=north]"]
        vol = np.zeros((2, 3, 4), dtype=np.int32)  # y, z, x
        vol[0, 1, 2] = 1
        vol[1, 2, 3] = 2
        build = Build(1, 10, 20, 13, 22, np.ones((3, 4), dtype=bool), miny=-60, maxy=-59, vol=vol)
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "schematic.schem"
            write_schem(path, build, names, 3955, "test")
            w, h, l, arr, pal = load_schem(path)
        self.assertEqual((w, h, l), (4, 2, 3))
        self.assertEqual(pal[arr[2 + 1 * w]], "minecraft:stone")
        self.assertEqual(pal[arr[3 + 2 * w + 1 * w * l]], "minecraft:oak_stairs[facing=north]")


if __name__ == "__main__":
    unittest.main()
