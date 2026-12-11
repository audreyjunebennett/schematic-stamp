#!/usr/bin/env python3
"""Unit tests for layout_to_stamp."""
from __future__ import annotations

import tempfile
import unittest
from pathlib import Path

from layout_to_stamp import build, parse_layout
from schem_io import idx_xyz, load_schem

LAYOUT = """
# comment
name: Test
category: redstone
id: redstone-test
legend:
  D minecraft:dropper[facing=east,triggered=false]
  C minecraft:comparator[facing=west,mode=compare,powered=false]
  ~ minecraft:redstone_wire
layer 0:
  DC~
layer 2:
  .D
"""


class LayoutTests(unittest.TestCase):
    def test_header_legend_and_layers(self) -> None:
        layout = parse_layout(LAYOUT)
        self.assertEqual(layout.header["id"], "redstone-test")
        self.assertEqual(layout.legend["~"], "minecraft:redstone_wire")
        self.assertEqual(sorted(layout.layers), [0, 2])

    def test_build_places_blocks_wires_and_block_entities(self) -> None:
        schem = build(parse_layout(LAYOUT))
        with tempfile.TemporaryDirectory() as tmp:
            out = Path(tmp) / "t.schem"
            schem.save(out, gzipped=True)
            w, h, l, arr, names = load_schem(out)
        self.assertEqual((w, h, l), (3, 3, 1))
        self.assertEqual(names[arr[idx_xyz(1, 2, 0, w, l)]], "minecraft:dropper[facing=east,triggered=false]")
        self.assertEqual(names[arr[idx_xyz(0, 1, 0, w, l)]], "minecraft:air")
        self.assertEqual(
            names[arr[idx_xyz(2, 0, 0, w, l)]],
            "minecraft:redstone_wire[east=side,north=none,power=0,south=none,west=side]",
        )
        ids = sorted(str(e["Id"]) for e in schem["BlockEntities"])
        self.assertEqual(ids, ["minecraft:comparator", "minecraft:dropper", "minecraft:dropper"])

    def test_unknown_character_is_reported(self) -> None:
        with self.assertRaises(ValueError):
            build(parse_layout("legend:\nlayer 0:\n  X\n"))


if __name__ == "__main__":
    unittest.main()
