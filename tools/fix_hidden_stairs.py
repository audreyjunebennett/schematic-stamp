"""Rebuild redstone-hidden-stairs so the dust runs up a stone staircase behind the pistons instead of on top of them.
Dust on a piston pops off as soon as the piston extends (seen on the redstone bench), so Cubiq's layout stops working.
Run from the repo root."""
import json
import sys
from pathlib import Path

import nbtlib
import numpy as np

sys.path.insert(0, "tools")
from litematic_to_schem import build_schem  # noqa: E402
from redstone_wire import AIR, connect_wires  # noqa: E402
from schem_io import generated, load_schem, materials_for_schem  # noqa: E402
from structure_to_schem import CURRENT_DATA_VERSION  # noqa: E402

stamp = Path("library/redstone/redstone-hidden-stairs")
w, h, l, arr, palette = load_schem(stamp / "schematic.schem")
grid = np.full((h, l, w + 1), AIR, dtype=object)
for y in range(h):
    for z in range(l):
        for x in range(w):
            grid[y, z, x] = palette[arr[(y * l + z) * w + x]]
if not all(grid[y, z, x].startswith("minecraft:redstone_wire") for y, z, x in [(1, 1, 1), (2, 2, 1), (3, 3, 1)]):
    print(f"{stamp.name}: already rebuilt, nothing to do (re-import it from Cubiq to redo)")
    sys.exit(0)
wire = "minecraft:redstone_wire[east=none,north=none,power=0,south=none,west=none]"
for y, z, x in [(1, 1, 1), (2, 2, 1), (3, 3, 1)]:
    assert grid[y, z, x].startswith("minecraft:redstone_wire"), grid[y, z, x]
    grid[y, z, x] = AIR
for y, z in [(0, 0), (0, 1), (1, 2), (2, 3)]:
    grid[y, z, 2] = "minecraft:stone"
for y, z in [(1, 0), (1, 1), (2, 2), (3, 3)]:
    grid[y, z, 2] = wire
connect_wires(grid)
names, lookup = [AIR], {AIR: 0}
vol = np.zeros(grid.shape, dtype=np.int64)
for idx, s in np.ndenumerate(grid):
    if s not in lookup:
        lookup[s] = len(names)
        names.append(s)
    vol[idx] = lookup[s]
root = build_schem(vol, names, nbtlib.List[nbtlib.Compound](), data_version=CURRENT_DATA_VERSION,
                   name="redstone-hidden-stairs", author="", created_by="fix_hidden_stairs.py")
root.save(stamp / "schematic.schem", gzipped=True)
generated(stamp, "materials.json", create=True).write_text(json.dumps({**json.loads(generated(stamp, "materials.json").read_text(encoding="utf-8")), "items": materials_for_schem(stamp / "schematic.schem")}, indent=2) + "\n", encoding="utf-8")
print("rebuilt", stamp, grid.shape)
