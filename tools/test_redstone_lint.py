#!/usr/bin/env python3
"""Unit tests for redstone_lint: each rule on a small hand-made layout, including two bugs the bench caught."""
from __future__ import annotations

import unittest
from pathlib import Path

from redstone_lint import lint, lint_stamp

STONE = "minecraft:stone"
DUST = "minecraft:redstone_wire[east=side,north=none,power=0,south=none,west=side]"
LEVER = "minecraft:lever[face=floor,facing=east,powered=false]"


def codes(cells, size=(40, 4, 4), circuit=None):
	return [(f.code, f.pos) for f in lint(cells, size, circuit)]


class RedstoneLintTests(unittest.TestCase):
	def test_dust_on_stone_is_clean(self) -> None:
		cells = {(0, 0, 0): STONE, (1, 0, 0): STONE, (0, 1, 0): LEVER, (1, 1, 0): DUST}
		self.assertEqual(codes(cells), [])

	def test_bottom_layer_stands_on_the_ground(self) -> None:
		self.assertEqual(codes({(0, 0, 0): LEVER, (1, 0, 0): DUST}), [])

	def test_floating_dust(self) -> None:
		cells = {(0, 0, 0): STONE, (0, 1, 0): LEVER, (1, 1, 0): DUST}
		self.assertIn(("unsupported", (1, 1, 0)), codes(cells))

	def test_wall_torch_on_air(self) -> None:
		cells = {(1, 1, 1): "minecraft:redstone_wall_torch[facing=south,lit=true]"}
		self.assertIn(("unsupported", (1, 1, 1)), codes(cells))
		cells[(1, 1, 0)] = STONE
		self.assertEqual(codes(cells), [])

	def test_dust_on_a_piston(self) -> None:
		"""The original Cubiq hidden staircase: dust on the pistons pops off when they extend."""
		cells = {(1, 0, 0): STONE, (1, 1, 0): LEVER, (1, 0, 1): "minecraft:sticky_piston[extended=false,facing=west]",
				 (1, 1, 1): DUST}
		self.assertIn(("on-piston", (1, 1, 1)), codes(cells))

	def test_observer_watching_a_piston_head(self) -> None:
		"""The original Cubiq sugar cane cell: the observer sees the piston head and retriggers forever."""
		cells = {(1, 0, 2): "minecraft:sugar_cane[age=0]", (2, 0, 2): "minecraft:piston[extended=false,facing=west]",
				 (1, 0, 3): "minecraft:observer[facing=north,powered=false]"}
		self.assertIn(("observer-sees-piston", (1, 0, 3)), codes(cells))

	def test_long_dust_fades(self) -> None:
		cells = {(0, 0, 0): LEVER}
		cells.update({(x, 0, 0): DUST for x in range(1, 20)})
		found = codes(cells)
		self.assertNotIn(("signal-fades", (15, 0, 0)), found)
		self.assertIn(("signal-fades", (16, 0, 0)), found)

	def test_repeater_resets_strength(self) -> None:
		cells = {(0, 0, 0): LEVER}
		cells.update({(x, 0, 0): DUST for x in range(1, 20)})
		cells[(10, 0, 0)] = "minecraft:repeater[delay=1,facing=west,locked=false,powered=false]"
		self.assertEqual([c for c in codes(cells) if c[0] == "signal-fades"], [])

	def test_dust_climbs_unless_cut(self) -> None:
		cells = {(0, 0, 0): LEVER, (1, 0, 0): DUST, (2, 0, 0): STONE, (2, 1, 0): DUST}
		cells.update({(x, 1, 0): DUST for x in range(3, 18)})
		cells.update({(x, 0, 0): STONE for x in range(3, 18)})
		self.assertIn(("signal-fades", (16, 1, 0)), codes(cells))
		cells[(1, 1, 0)] = STONE
		self.assertNotIn(("signal-fades", (16, 1, 0)), codes(cells), "a cut climb leaves the line unpowered, not fading")

	def test_repeater_facing_nothing(self) -> None:
		cells = {(1, 0, 0): "minecraft:repeater[delay=1,facing=west,locked=false,powered=false]"}
		self.assertEqual(sorted(c for c, _ in codes(cells, (3, 1, 1))), ["diode-input-empty", "diode-output-empty"])

	def test_port_on_the_wrong_block(self) -> None:
		"""The item filter's ports were once one block too high."""
		cells = {(1, 0, 0): "minecraft:hopper[enabled=true,facing=down]", (1, 1, 0): "minecraft:hopper[enabled=true,facing=south]"}
		circuit = {"ports": [{"name": "Q", "kind": "output", "x": 1, "y": 2, "z": 0, "block": "hopper"}], "tests": []}
		self.assertIn(("port-block", (1, 2, 0)), codes(cells, (3, 3, 1), circuit))

	def test_grown_plant_port_may_be_empty(self) -> None:
		cells = {(1, 0, 0): "minecraft:sugar_cane[age=0]"}
		circuit = {"ports": [{"name": "G", "kind": "input", "x": 1, "y": 1, "z": 0, "block": "sugar_cane"}], "tests": []}
		self.assertEqual(codes(cells, (3, 3, 1), circuit), [])

	def test_tests_must_name_real_ports(self) -> None:
		circuit = {"ports": [{"name": "A", "kind": "input", "x": 0, "y": 0, "z": 0, "block": "lever"}],
				   "tests": [{"truth": {"in": ["A"], "out": ["Q"], "rows": ["1:1", "10:1"]}}]}
		found = [f.code for f in lint({(0, 0, 0): LEVER}, (1, 1, 1), circuit)]
		self.assertIn("test-port", found)
		self.assertIn("test-row", found)

	def test_library_circuits_with_tests_are_clean(self) -> None:
		library = Path(__file__).resolve().parent.parent / "library" / "redstone"
		for stamp in ("redstone-xor-gate", "redstone-hidden-stairs", "redstone-sugarcane-observer", "redstone-item-filter"):
			with self.subTest(stamp=stamp):
				if not (library / stamp / "schematic.schem").is_file():
					self.skipTest("library schematics are not in git; build or import them first")
				self.assertEqual([f.line() for f in lint_stamp(library / stamp)], [])


if __name__ == "__main__":
	unittest.main()
