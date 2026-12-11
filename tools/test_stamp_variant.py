#!/usr/bin/env python3
"""Unit tests for stamp_variant."""
from __future__ import annotations

import tempfile
import unittest
from pathlib import Path

import nbtlib
import numpy as np

from litematic_to_schem import build_schem
from schem_io import idx_xyz, load_schem
from stamp_variant import make_variant


class MakeVariantTests(unittest.TestCase):
    def test_crop_and_swap_keep_block_entities_in_range(self) -> None:
        names = ["minecraft:air", "minecraft:stone", "minecraft:shulker_box[facing=up]"]
        vol = np.zeros((1, 1, 4), dtype=np.int64)
        vol[0, 0, 1] = 2
        vol[0, 0, 2] = 1
        vol[0, 0, 3] = 2
        entities = nbtlib.List[nbtlib.Compound](
            [
                nbtlib.Compound({"Id": nbtlib.String("minecraft:shulker_box"), "Pos": nbtlib.IntArray([1, 0, 0]),
                                 "Items": nbtlib.List[nbtlib.Compound]()}),
                nbtlib.Compound({"Id": nbtlib.String("minecraft:shulker_box"), "Pos": nbtlib.IntArray([3, 0, 0])}),
            ]
        )
        src = build_schem(vol, names, entities, data_version=4556, name="t", author="", created_by="test")
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "src.schem"
            src.save(path, gzipped=True)
            out = make_variant(path, (1, 0, 0, 2, 0, 0), [("minecraft:shulker_box", "minecraft:barrel[facing=up,open=false]")])
            out_path = Path(tmp) / "out.schem"
            out.save(out_path, gzipped=True)
            w, _h, l, arr, palette = load_schem(out_path)

        self.assertEqual((w, l), (2, 1))
        self.assertEqual(palette[arr[idx_xyz(0, 0, 0, w, l)]], "minecraft:barrel[facing=up,open=false]")
        self.assertEqual(palette[arr[idx_xyz(1, 0, 0, w, l)]], "minecraft:stone")
        self.assertEqual(len(out["BlockEntities"]), 1)
        entity = out["BlockEntities"][0]
        self.assertEqual(str(entity["Id"]), "minecraft:barrel")
        self.assertEqual(list(entity["Pos"]), [0, 0, 0])
        self.assertNotIn("Items", entity)


if __name__ == "__main__":
    unittest.main()
