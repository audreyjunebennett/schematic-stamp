#!/usr/bin/env python3
"""Unit tests for schem_io display rules, origin, and shopping helpers."""
from __future__ import annotations

import tempfile
import unittest
from array import array
from pathlib import Path

import nbtlib

from schem_io import (
    block_roles,
    BUILD_LIBRARY,
    REPO_LIBRARY,
    build_aabb,
    generated,
    generated_dir,
    is_plain_solid,
    idx_xyz,
    is_display_only,
    load_schem,
    origin_from_aabb,
    parse_state,
    slug_to_name,
    to_item_id,
)


class SchemIoTests(unittest.TestCase):
    def test_parse_state(self) -> None:
        base, props = parse_state("minecraft:oak_stairs[facing=north,half=bottom]")
        self.assertEqual(base, "minecraft:oak_stairs")
        self.assertEqual(props["facing"], "north")
        self.assertEqual(props["half"], "bottom")

    def test_slug_to_name(self) -> None:
        self.assertEqual(slug_to_name("boats-azure-comet-x170-z23"), "Boats Azure Comet X170 Z23")

    def test_wall_banner_item(self) -> None:
        self.assertEqual(to_item_id("minecraft:white_wall_banner"), "minecraft:white_banner")

    def test_display_only_blocks(self) -> None:
        self.assertTrue(is_display_only("minecraft:water", 3))
        self.assertTrue(is_display_only("minecraft:gray_concrete", 0))
        self.assertTrue(is_display_only("minecraft:gray_wool", 0))
        self.assertFalse(is_display_only("minecraft:gray_wool", 1))
        self.assertFalse(is_display_only("minecraft:yellow_wool", 2))
        self.assertTrue(is_display_only("minecraft:yellow_wool", 0))
        self.assertFalse(is_display_only("minecraft:oak_planks", 0))

    def test_origin_center_xz_min_y(self) -> None:
        w, h, l = 7, 5, 7
        idx_to_name = {
            0: "minecraft:air",
            1: "minecraft:gray_wool",
            2: "minecraft:oak_planks",
        }
        arr = array("H", [0] * (w * h * l))
        arr[idx_xyz(1, 0, 1, w, l)] = 1
        arr[idx_xyz(5, 2, 5, w, l)] = 2
        aabb = build_aabb(w, h, l, arr, idx_to_name)
        self.assertIsNotNone(aabb)
        assert aabb is not None
        self.assertEqual(aabb, (5, 2, 5, 5, 2, 5))
        ox, oy, oz = origin_from_aabb(aabb)
        self.assertEqual(ox, 5.0)
        self.assertEqual(oy, 2)
        self.assertEqual(oz, 5.0)


def frame(x: float, y: float, z: float, facing: int, item: str | None = None) -> nbtlib.Compound:
    entity = nbtlib.Compound(
        {
            "Id": nbtlib.String("minecraft:item_frame"),
            "Pos": nbtlib.List[nbtlib.Double]([nbtlib.Double(x), nbtlib.Double(y), nbtlib.Double(z)]),
            "Facing": nbtlib.Byte(facing),
        }
    )
    if item:
        entity["Item"] = nbtlib.Compound({"id": nbtlib.String(item), "count": nbtlib.Int(1)})
    return entity


class LoadSchemFrameTests(unittest.TestCase):
    def test_item_frames_fill_the_empty_cell_they_hang_in(self) -> None:
        root = nbtlib.File(
            {
                "Version": nbtlib.Int(2),
                "Width": nbtlib.Short(2),
                "Height": nbtlib.Short(2),
                "Length": nbtlib.Short(1),
                "Palette": nbtlib.Compound(
                    {"minecraft:air": nbtlib.Int(0), "minecraft:hopper": nbtlib.Int(1), "minecraft:light[level=15]": nbtlib.Int(2)}
                ),
                "BlockData": nbtlib.ByteArray([1, 0, 2, 0]),
                "Entities": nbtlib.List[nbtlib.Compound](
                    [
                        frame(0.5, 1.03, 0.5, 1, "minecraft:nether_wart"),
                        frame(0.5, 0.5, 0.5, 2),
                        nbtlib.Compound({"Id": nbtlib.String("minecraft:armor_stand"), "Pos": nbtlib.List[nbtlib.Double]([nbtlib.Double(1.5), nbtlib.Double(1.0), nbtlib.Double(0.5)])}),
                    ]
                ),
            }
        )
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "t.schem"
            root.save(path, gzipped=True)
            w, h, l, arr, names = load_schem(path)
        self.assertEqual(names[arr[idx_xyz(0, 1, 0, w, l)]], "minecraft:item_frame[facing=up,item=nether_wart]")
        self.assertEqual(names[arr[idx_xyz(0, 0, 0, w, l)]], "minecraft:hopper")
        self.assertEqual(names[arr[idx_xyz(1, 1, 0, w, l)]], "minecraft:air")


class BlockRoleTests(unittest.TestCase):
    def test_plain_solid_blocks_exclude_shapes_and_special_blocks(self) -> None:
        for base in ("minecraft:smooth_stone", "minecraft:blue_concrete", "minecraft:quartz_bricks", "minecraft:oak_planks"):
            self.assertTrue(is_plain_solid(base), base)
        for base in (
            "minecraft:stone_slab", "minecraft:redstone_block", "minecraft:glass", "minecraft:soul_sand",
            "minecraft:blue_concrete_powder", "minecraft:stone_button", "minecraft:mud", "minecraft:hopper",
        ):
            self.assertFalse(is_plain_solid(base), base)

    def test_solid_blocks_touching_redstone_carry_power_and_others_are_any(self) -> None:
        names = {
            0: "minecraft:air",
            1: "minecraft:smooth_stone",
            2: "minecraft:redstone_wall_torch[facing=east,lit=true]",
            3: "minecraft:piston[extended=false,facing=up]",
            4: "minecraft:dropper[facing=up,triggered=false]",
        }
        w, h, l = 5, 1, 1
        arr = array("i", [1, 2, 1, 1, 3])
        roles = block_roles(w, h, l, arr, names)
        self.assertEqual(roles, ["power", "exact", "power", "exact", "exact"])
        self.assertEqual(block_roles(3, 1, 1, array("i", [1, 4, 1]), names), ["any", "exact", "any"])

    def test_generated_files_leave_the_repo_library(self) -> None:
        stamp = REPO_LIBRARY / "redstone" / "redstone-silver-call"
        self.assertEqual(generated(stamp, "thumb.webp"), BUILD_LIBRARY / "redstone" / "redstone-silver-call" / "thumb.webp")
        self.assertEqual(generated_dir(REPO_LIBRARY), BUILD_LIBRARY)
        with tempfile.TemporaryDirectory() as tmp:
            scratch = Path(tmp) / "redstone" / "copy"
            self.assertEqual(generated(scratch, "materials.json"), scratch / "materials.json")


if __name__ == "__main__":
    unittest.main()
