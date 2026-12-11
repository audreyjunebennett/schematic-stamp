#!/usr/bin/env python3
"""
Put smooth stone under every part the redstone linter finds standing on nothing (dust, repeaters, comparators,
torches, floor switches and plates), editing the schematic in place so block entities and metadata are kept.

Smooth stone is a full block, so a part on it can power it. Each new block's neighbours that react to power
(droppers, pistons, lamps, hoppers, doors...) are listed so you can check the circuit still behaves.

Usage:
    python tools/add_supports.py library/redstone/<id> [more stamp dirs...] [--dry-run]
"""
from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

import nbtlib

from redstone_lint import ALL_SIDES, add, lint_stamp
from schem_io import decode_blockdata, generated, materials_for_schem, parse_state

SUPPORT = "minecraft:smooth_stone"
REACTS = ("dropper", "dispenser", "piston", "redstone_lamp", "hopper", "_door", "_trapdoor", "note_block", "_bulb",
		  "redstone_torch", "redstone_wall_torch", "repeater", "comparator", "observer", "tnt", "rail")


def encode(values) -> bytes:
	out = bytearray()
	for v in values:
		while True:
			byte = v & 0x7F
			v >>= 7
			out.append(byte | (0x80 if v else 0))
			if not v:
				break
	return bytes(out)


def add_supports(folder: Path, dry_run: bool = False) -> list[str]:
	"""Returns one line per added block."""
	schem = folder / "schematic.schem"
	root = nbtlib.load(schem)
	w, h, l = int(root["Width"]), int(root["Height"]), int(root["Length"])
	palette = {int(v): str(k) for k, v in root["Palette"].items()}
	blocks = decode_blockdata(bytes(root["BlockData"]), w, h, l)

	def at(p) -> str:
		x, y, z = p
		if 0 <= x < w and 0 <= y < h and 0 <= z < l:
			return palette[blocks[x + z * w + y * w * l]]
		return "minecraft:air"

	targets = []
	for f in lint_stamp(folder):
		if f.code != "unsupported" or f.pos is None:
			continue
		below = add(f.pos, ALL_SIDES["down"])
		if below[1] >= 0 and parse_state(at(below))[0] in ("minecraft:air", "minecraft:cave_air") and below not in targets:
			targets.append(below)
	lines = []
	for p in targets:
		near = [f"{parse_state(at(add(p, d)))[0].removeprefix('minecraft:')} {name}" for name, d in ALL_SIDES.items()
				if name != "up" and any(r in parse_state(at(add(p, d)))[0] for r in REACTS)]
		lines.append(f"x{p[0]} y{p[1]} z{p[2]} under {parse_state(at(add(p, ALL_SIDES['up'])))[0].removeprefix('minecraft:')}"
					 + (f"; check: next to {', '.join(near)}" if near else ""))
	if dry_run or not targets:
		return lines
	if SUPPORT not in root["Palette"]:
		index = max(palette) + 1
		root["Palette"][SUPPORT] = nbtlib.Int(index)
		root["PaletteMax"] = nbtlib.Int(index + 1)
		palette[index] = SUPPORT
	support = int(root["Palette"][SUPPORT])
	for x, y, z in targets:
		blocks[x + z * w + y * w * l] = support
	root["BlockData"] = nbtlib.ByteArray([b - 256 if b > 127 else b for b in encode(blocks)])
	root.save(schem, gzipped=True)
	materials = generated(folder, "materials.json")
	if materials.is_file():
		data = json.loads(materials.read_text(encoding="utf-8"))
		data["items"] = materials_for_schem(schem, roles=True)
		materials.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")
	return lines


def main() -> int:
	parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
	parser.add_argument("stamps", nargs="+", type=Path)
	parser.add_argument("--dry-run", action="store_true")
	args = parser.parse_args()
	sys.stdout.reconfigure(encoding="utf-8")
	for folder in args.stamps:
		lines = add_supports(folder, args.dry_run)
		print(f"{folder.name}: {len(lines)} support{'s' if len(lines) != 1 else ''}{' (dry run)' if args.dry_run else ''}")
		for line in lines:
			print("  " + line)
	return 0


if __name__ == "__main__":
	raise SystemExit(main())
