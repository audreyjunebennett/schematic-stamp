#!/usr/bin/env python3
"""
Print a stamp's schematic as text layers, one grid per y level, for reading or reviewing redstone.

Each layer is printed with z going down the page and x across. Ports from the stamp's
``circuit.ports`` are listed under the legend with their position and block.

Usage:
    python tools/schem_layers.py library/redstone/redstone-xor-gate
    python tools/schem_layers.py path/to/file.schem
"""
from __future__ import annotations

import argparse
import json
import string
import sys
from pathlib import Path

from schem_io import EMPTY_BLOCKS, load_schem, parse_state

SYMBOLS = {
	"redstone_wire": "-",
	"repeater": ">",
	"comparator": "k",
	"redstone_torch": "t",
	"redstone_wall_torch": "t",
	"lever": "L",
	"stone_button": "b",
	"redstone_lamp": "o",
	"piston": "P",
	"sticky_piston": "S",
	"observer": "O",
	"smooth_stone": "#",
	"hopper": "h",
	"chest": "C",
	"redstone_block": "R",
	"target": "T",
}


def short(state: str) -> str:
	return state.removeprefix("minecraft:")


def render(schem: Path, ports: list[dict] | None = None) -> str:
	width, height, length, blocks, palette = load_schem(schem)
	legend: dict[str, str] = {}
	used: set[str] = set()
	pool = string.ascii_letters + string.digits + "*+=%&$@!?^~" + "αβγδεζηθικλμνξπρστυφχψωΓΔΘΛΞΠΣΦΨΩ" + "".join(chr(c) for c in range(0x410, 0x450))
	spare = iter(c for c in pool if c not in "".join(SYMBOLS.values()))
	lines: list[str] = []

	def symbol(state: str) -> str:
		if state in legend:
			return legend[state]
		base, _ = parse_state(state)
		name = base.removeprefix("minecraft:")
		preferred = SYMBOLS.get(name)
		char = preferred if preferred and preferred not in used else next(spare)
		used.add(char)
		legend[state] = char
		return char

	port_at = {(p["x"], p["y"], p["z"]): p["name"] for p in ports or []}
	grids: list[str] = []
	for y in range(height):
		rows = []
		for z in range(length):
			row = ""
			for x in range(width):
				state = palette[blocks[(y * length + z) * width + x]]
				base, _ = parse_state(state)
				row += "." if base in EMPTY_BLOCKS else symbol(state)
			marks = [f"{port_at[(x, y, z)]}@x{x}" for x in range(width) if (x, y, z) in port_at]
			rows.append(f"  z{z:<2} {row}" + (f"   <- {', '.join(marks)}" if marks else ""))
		grids.append(f"y{y}:\n" + "\n".join(rows))
	lines.append(f"size x{width} y{height} z{length}  (x across, z down, layers bottom to top)")
	lines.append("legend:")
	for state, char in legend.items():
		lines.append(f"  {char}  {short(state)}")
	if ports:
		lines.append("ports:")
		for p in ports:
			lines.append(f"  {p['name']:<3} {p['kind']:<6} x{p['x']} y{p['y']} z{p['z']}  {p.get('block', '')}")
	lines.extend(grids)
	return "\n".join(lines)


def main() -> int:
	parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
	parser.add_argument("target", type=Path, help="stamp folder or .schem file")
	args = parser.parse_args()
	target: Path = args.target
	ports = None
	if target.is_dir():
		stamp = target / "stamp.json"
		if stamp.is_file():
			ports = (json.loads(stamp.read_text(encoding="utf-8")).get("circuit") or {}).get("ports")
		target = target / "schematic.schem"
	sys.stdout.reconfigure(encoding="utf-8")
	print(render(target, ports))
	return 0


if __name__ == "__main__":
	raise SystemExit(main())
