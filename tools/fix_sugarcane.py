"""Rebuild redstone-sugarcane-observer with the observer one block higher, watching for the third cane block.
With the observer level with the piston, the piston head entering and leaving the watched spot retriggers it
forever (seen on the redstone bench). Run from the repo root."""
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

stamp = Path("library/redstone/redstone-sugarcane-observer")
w, h, l, arr, palette = load_schem(stamp / "schematic.schem")
if h != 3:
    print(f"{stamp.name}: already rebuilt, nothing to do (re-import it from Cubiq to redo)")
    sys.exit(0)
grid = np.full((h + 1, l, w), AIR, dtype=object)
for y in range(h):
    for z in range(l):
        for x in range(w):
            grid[y, z, x] = palette[arr[(y * l + z) * w + x]]
assert grid[2, 3, 1].startswith("minecraft:observer"), grid[2, 3, 1]
assert grid[2, 2, 1].startswith("minecraft:sugar_cane"), grid[2, 2, 1]
wire = "minecraft:redstone_wire[east=none,north=none,power=0,south=none,west=none]"
grid[3, 3, 1] = grid[2, 3, 1]
grid[2, 3, 1] = AIR
grid[2, 4, 1] = "minecraft:stone"
grid[3, 4, 1] = wire
connect_wires(grid)
names, lookup = [AIR], {AIR: 0}
vol = np.zeros(grid.shape, dtype=np.int64)
for idx, s in np.ndenumerate(grid):
    if s not in lookup:
        lookup[s] = len(names)
        names.append(s)
    vol[idx] = lookup[s]
root = build_schem(vol, names, nbtlib.List[nbtlib.Compound](), data_version=CURRENT_DATA_VERSION,
                   name="redstone-sugarcane-observer", author="", created_by="fix_sugarcane.py")
root.save(stamp / "schematic.schem", gzipped=True)
mat = generated(stamp, "materials.json")
mat.write_text(json.dumps({**json.loads(mat.read_text(encoding="utf-8")), "items": materials_for_schem(stamp / "schematic.schem")}, indent=2) + "\n", encoding="utf-8")
print("rebuilt", stamp, grid.shape)
