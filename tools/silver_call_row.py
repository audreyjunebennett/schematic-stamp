"""Silver call row: several silver call brewers side by side, each called by its own button near the ground.

Copies redstone-silver-call (run tools/silver_call.py first) COUNT times along x with a one-block gap between
neighbours. Calibrated sensors hear 16 blocks, so a neighbour's call button, counter button, potion chest and top
dispenser are all in range; vibrations travel in straight lines and only wool stops them. This traces every such line
from each brewer to every other brewer's sensor and puts white wool where it crosses a gap, and nowhere else, so each
press calls only its own brewer. Run from the repo root: python tools/silver_call_row.py [count] [--compact]

--compact puts the brewers side by side with no gap and finds the fewest wool blocks that still cut every line, placed
in spare air inside the brewers but never next to anything that carries or makes a redstone signal (so the wool can
never be powered and change the machine) and never in an item frame's spot or on a brewer's own call lines.

--shared-lift (implies --compact) keeps only the middle brewer's dropper lift: the others lose theirs, and a hopper line
one block above the floor carries their potions sideways into the middle brewer's hoppers, so every potion ends up in
the middle chest."""
import copy
from brewer_setup import SETUP, block_notes
import json
import shutil
import sys
from pathlib import Path

import nbtlib

sys.path.insert(0, str(Path(__file__).resolve().parent))
from schem_io import decode_blockdata, generated, materials_for_schem  # noqa: E402

SRC = Path("library/redstone/redstone-silver-call")
ARGS = [a for a in sys.argv[1:] if not a.startswith("--")]
SHARED = "--shared-lift" in sys.argv
COMPACT = "--compact" in sys.argv or SHARED
COUNT = int(ARGS[0]) if ARGS else 3
OUT = Path(f"library/redstone/redstone-silver-call-row-{COUNT}"
           + ("-shared-lift" if SHARED else "-compact" if COMPACT else ""))
MIDDLE = COUNT // 2
LIFT = ({(3, y, 9) for y in range(10)} | {(x, y, 10) for x in (3, 4, 5) for y in range(10)}
        | {(x, 0, z) for x in range(4, 8) for z in (9, 10)} | {(7, 0, 11), (3, 0, 8)})
HOPPER = "minecraft:hopper[enabled=true,facing={}]"
AIR = "minecraft:air"
WOOL = "minecraft:white_wool"
NAMES = "123456789"


def encode(values) -> list[int]:
    out = []
    for v in values:
        while True:
            byte = v & 0x7F
            v >>= 7
            out.append(byte | (0x80 if v else 0))
            if not v:
                break
    return [b - 256 if b > 127 else b for b in out]


root = nbtlib.load(SRC / "schematic.schem")
w, h, l = int(root["Width"]), int(root["Height"]), int(root["Length"])
palette = {int(v): str(k) for k, v in root["Palette"].items()}
data = decode_blockdata(bytes(root["BlockData"]), w, h, l)
one = {(x, y, z): palette[data[x + z * w + y * w * l]] for y in range(h) for z in range(l) for x in range(w)}
src = json.loads((SRC / "stamp.json").read_text(encoding="utf-8"))
ports = {p["name"]: (p["x"], p["y"], p["z"]) for p in src["circuit"]["ports"]}
sensor = next((x, y, z) for (x, y, z), s in one.items() if s.startswith("minecraft:calibrated_sculk_sensor"))
STEP = w if COMPACT else w + 1
GAPS = [i * STEP + w for i in range(COUNT - 1)] if not COMPACT else []
SIGNAL_PARTS = ("redstone_wire", "repeater", "comparator", "redstone_torch", "redstone_wall_torch", "lever", "button",
                "observer", "sculk_sensor", "redstone_block", "daylight_detector", "pressure_plate", "target")

cells: dict[tuple[int, int, int], str] = {}
bes, entities = [], []
for i in range(COUNT):
    dx = i * STEP
    for (x, y, z), s in one.items():
        if s != AIR:
            cells[(x + dx, y, z)] = s
    for be in root["BlockEntities"]:
        c = copy.deepcopy(be)
        px, py, pz = (int(v) for v in c["Pos"])
        c["Pos"] = nbtlib.IntArray([px + dx, py, pz])
        bes.append(c)
    for e in root.get("Entities", []):
        c = copy.deepcopy(e)
        c["Pos"][0] = nbtlib.Double(float(c["Pos"][0]) + dx)
        if "block_pos" in c:
            bx, by, bz = (int(v) for v in c["block_pos"])
            c["block_pos"] = nbtlib.IntArray([bx + dx, by, bz])
        entities.append(c)


def samples(a, b, steps=4000):
    """How many of `steps` evenly spaced points on the line between block centres a and b fall in each cell."""
    ax, ay, az = (v + 0.5 for v in a)
    bx, by, bz = (v + 0.5 for v in b)
    out: dict[tuple[int, int, int], int] = {}
    for k in range(steps + 1):
        t = k / steps
        p = tuple(int((u + (v - u) * t) // 1) for u, v in ((ax, bx), (ay, by), (az, bz)))
        out[p] = out.get(p, 0) + 1
    return out


def crossed(a, b, xs):
    """Cells on the straight line between the centres of blocks a and b that lie in the given x columns."""
    return {p for p in samples(a, b) if p[0] in xs}


def sensor_at(i):
    return (sensor[0] + i * STEP, *sensor[1:])


def port_at(name, j):
    x, y, z = ports[name]
    return (x + j * STEP, y, z)


lines = [(port_at(name, j), sensor_at(i)) for i in range(COUNT) for j in range(COUNT) if j != i
         for name in ("F", "K", "N", "D")]
shield = set()
if not COMPACT:
    for a, b in lines:
        shield |= crossed(a, b, set(GAPS))
else:
    W0 = (COUNT - 1) * STEP + w
    keep_clear = set()
    for i in range(COUNT):
        for name in ("F", "K"):
            keep_clear |= set(samples(port_at(name, i), sensor_at(i)))
    frames = {tuple(int(float(v) // 1) for v in e["Pos"]) for e in entities}

    def usable(p):
        x, y, z = p
        if not (0 <= x < W0 and 0 <= y < h and 0 <= z < l) or cells.get(p, AIR) != AIR or p in keep_clear or p in frames:
            return False
        for d in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
            n = cells.get((x + d[0], y + d[1], z + d[2]), AIR)
            if any(part in n for part in SIGNAL_PARTS):
                return False
        return True

    options = []
    for a, b in lines:
        hits = samples(a, b)
        length = sum((u - v) ** 2 for u, v in zip(a, b)) ** 0.5
        options.append({p for p, n in hits.items() if n >= 0.3 * 4000 / length and usable(p)})
    left = set(range(len(lines)))
    for k in list(left):
        assert options[k], f"no spot for wool on the line {lines[k]}"
    while left:
        best = max({p for k in left for p in options[k]}, key=lambda p: (sum(p in options[k] for k in left), -p[1]))
        shield.add(best)
        left = {k for k in left if best not in options[k]}
for p in shield:
    assert cells.get(p, AIR) == AIR, (p, cells[p])
    cells[p] = WOOL

removed = set()
lanes = set()
if SHARED:
    for i in range(COUNT):
        if i == MIDDLE:
            continue
        dx = i * STEP
        for x, y, z in LIFT:
            removed.add((x + dx, y, z))
            cells.pop((x + dx, y, z), None)
        if i < MIDDLE:
            xs, facing = range(dx + 3, MIDDLE * STEP + 2), "east"
        else:
            xs, facing = range(MIDDLE * STEP + 4, dx + 3), "west"
            removed.add((dx + 3, 1, 8))
            cells.pop((dx + 3, 1, 8), None)
        for x in xs:
            p = (x, 1, 8)
            assert cells.get(p, AIR) in (AIR,) or cells[p].startswith("minecraft:hopper"), (p, cells[p])
            assert p not in shield, p
            cells[p] = HOPPER.format(facing)
            lanes.add(p)
        cells[(dx + 2, 1, 8)] = HOPPER.format(facing)
    bes = [be for be in bes if tuple(int(v) for v in be["Pos"]) not in removed]

W = (COUNT - 1) * STEP + w
names = [AIR] + sorted({s for s in cells.values()} - {AIR})
index = {s: n for n, s in enumerate(names)}
blocks = [index[cells.get((x, y, z), AIR)] for y in range(h) for z in range(l) for x in range(W)]
out_root = copy.deepcopy(root)
out_root["Width"] = nbtlib.Short(W)
out_root["Palette"] = nbtlib.Compound({s: nbtlib.Int(n) for s, n in index.items()})
out_root["PaletteMax"] = nbtlib.Int(len(names))
out_root["BlockData"] = nbtlib.ByteArray(encode(blocks))
out_root["BlockEntities"] = nbtlib.List[nbtlib.Compound](bes)
out_root["Entities"] = nbtlib.List[nbtlib.Compound](entities)
if OUT.exists():
    shutil.rmtree(OUT)
OUT.mkdir(parents=True)
out_root.save(OUT / "schematic.schem", gzipped=True)

row_ports = []
for i in range(COUNT):
    for p in src["circuit"]["ports"]:
        q = dict(p, name=p["name"] + NAMES[i], x=p["x"] + i * STEP,
                 description=f"brewer {NAMES[i]}: " + p["description"])
        row_ports.append(q)
if SHARED:
    row_ports = [p for p in row_ports if not (p["name"][0] == "N" and p["name"][1:] != NAMES[MIDDLE])]
    for i in range(COUNT):
        row_ports.append({"name": f"B{NAMES[i]}", "kind": "input", "x": 2 + i * STEP, "y": 2, "z": 8, "block": "hopper",
                          "description": f"brewer {NAMES[i]}: hopper under the brewing stand, where finished potions drop"})
    row_ports.append({"name": "C", "kind": "input", "x": 7 + MIDDLE * STEP, "y": 0, "z": 9, "block": "hopper",
                      "description": "shared lift clock: put one item in this hopper pair once to start it"})
holds = [f"H{NAMES[i]}" for i in range(COUNT)]


def call(button, i):
    return [{"press": f"{button}{NAMES[i]}"},
            {"window": {"ticks": 80, "toggles": {hh: ([2, 2] if k == i else [0, 0]) for k, hh in enumerate(holds)}}},
            {"run": 40}]


def quiet(event, at):
    return [{"vibrate": event, "at": at}, {"window": {"ticks": 60, "toggles": {hh: [0, 0] for hh in holds}}}]


def batch(i):
    toggles = {f"L{NAMES[k]}": ([2, 2] if k == i else [0, 0]) for k in range(COUNT)}
    toggles.update({f"D{NAMES[k]}": ([6, 6] if k == i else [0, 0]) for k in range(COUNT)})
    return [{"press": f"F{NAMES[i]}"}, {"window": {"ticks": 300, "toggles": toggles}}, {"run": 200}]


tests = [
    {"steps": [{"run": 40}, {"expect": {hh: 1 for hh in holds}}] + sum((call("F", i) for i in range(COUNT)), [])
              + sum((call("F", i) for i in reversed(range(COUNT))), [])},
    {"steps": [{"run": 40}] + sum((call("K", i) for i in range(COUNT)), [])},
    {"steps": [{"run": 40}] + sum((quiet("block_activate", f"D{NAMES[i]}") for i in range(COUNT)), [])
              + sum((quiet("container_open", n["name"]) for n in row_ports if n["name"][0] == "N"), [])},
    {"steps": [{"run": 40}] + sum((batch(i) for i in range(COUNT)), [])},
]
if SHARED:
    chest = f"N{NAMES[MIDDLE]}"
    tests.append({"steps": [{"run": 40}, {"give": "minecraft:redstone", "at": "C"}]
                  + [{"give": "minecraft:splash_potion", "amount": 3, "at": f"B{NAMES[i]}"} for i in range(COUNT)]
                  + [{"items": {chest: [3 * COUNT, 3 * COUNT], **{f"B{NAMES[i]}": [0, 0] for i in range(COUNT)}},
                      "ticks": 1200}]})
signals = [f"F{NAMES[i]} or K{NAMES[i]} press → only H{NAMES[i]} goes out once: only brewer {NAMES[i]} loads a batch"
           for i in range(COUNT)] + ["a call loads only its own brewer: its droppers fire once and its dispenser three times",
                                     "any potion chest opened or top dispenser firing empty → every hold torch stays lit"]
if SHARED:
    signals.append(f"potions dropped under any brewer's stand → all end up in the middle chest N{NAMES[MIDDLE]}")
layout = (" side by side with no gap, sharing the middle brewer's dropper lift: a hopper line one block above the floor"
          " carries the outer brewers' potions into it, so every potion lands in the middle chest (27 slots: empty it"
          " every nine batches) and the outer chests are spare storage; the wool sits in spare air inside the brewers,"
          " never touching redstone" if SHARED else " side by side with no gap; the wool sits in spare air inside the brewers, never touching redstone"
          if COMPACT else " side by side, one block apart; the wool sits in the gaps")
description = (
    f"{COUNT} silver brewers with sculk call{layout}, each with its own call button near the"
    " ground and its own counter button. Each brewer's calibrated sculk sensor (tuned to 10, a button press) hears"
    " 16 blocks, which reaches the neighbours' buttons, so white wool blocks cut every straight line from each brewer's"
    " buttons, potion chest and top dispenser to the other brewers' sensors; a press"
    f" calls only its own brewer. Keep those {len(shield)} wool blocks and the two on each counter. Each brewer is"
    " otherwise the silver call stamp: see it for stocking and priming. Proved on the redstone bench."
)
stamp = {
    "id": OUT.name, "category": "redstone",
    "name": f"Silver Brewer Row of {COUNT} with Sculk Calls" + (", one lift" if SHARED else ", compact" if COMPACT else ""),
    "description": description, "tags": src["tags"], "author": src.get("author", ""), "source": src.get("source", ""),
    "nickname": ("silver call row" + (f" {COUNT}" if COUNT != 3 else ""))
                + (" one lift" if SHARED else " compact" if COMPACT else ""),
    "circuit": {"library": "buildprint", "ports": row_ports, "signals": signals, "tests": tests},
}
stamp["setup"] = SETUP[OUT.name][1]
stamp["blockNotes"] = block_notes(OUT / "schematic.schem")
(OUT / "stamp.json").write_text(json.dumps(stamp, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
generated(OUT, "materials.json", create=True).write_text(
    json.dumps({"items": materials_for_schem(OUT / "schematic.schem", roles=True)}, indent=2) + "\n", encoding="utf-8")
print(f"{OUT.name}: {W}x{h}x{l}, {len(shield)} shield wool at {sorted(shield)}")
if SHARED:
    print(f"lift removed from {COUNT - 1} brewers ({len(removed)} cells), {len(lanes)} lane hoppers at {sorted(lanes)}")
