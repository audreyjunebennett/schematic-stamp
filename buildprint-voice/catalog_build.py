import argparse
import collections
import csv
import re
from pathlib import Path
import nbtlib

NICKNAME = re.compile(r"[^-]+-(.+)-x\d+-z\d+$")
AIR = {"minecraft:air", "minecraft:cave_air", "minecraft:void_air", "minecraft:structure_void"}


def occupied_bounds(tag):
    width, height, length = (int(tag[key]) for key in ("Width", "Height", "Length"))
    data = tag.get("Blocks", tag)
    empty = {int(value) for state, value in data["Palette"].items() if state.split("[")[0] in AIR}
    minimum = [width, height, length]
    maximum = [-1, -1, -1]
    index = value = shift = 0
    for byte in data["Data" if "Data" in data else "BlockData"]:
        unsigned = int(byte) & 255
        value |= (unsigned & 127) << shift
        if unsigned & 128:
            shift += 7
            continue
        if value not in empty:
            position = (index % width, index // (width * length), index // width % length)
            for axis, component in enumerate(position):
                minimum[axis] = min(minimum[axis], component)
                maximum[axis] = max(maximum[axis], component)
        index += 1
        value = shift = 0
    if index != width * height * length or maximum[0] < 0:
        raise ValueError("Empty or malformed schematic")
    return (width, height, length), minimum, maximum


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("library", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--aliases", type=Path, action="append", default=[],
                        help="Alias TSV (relative path, nickname); repeat for blueprint-aliases.tsv and house-aliases.tsv")
    args = parser.parse_args()
    aliases = {}
    for alias_file in args.aliases:
        with alias_file.open(encoding="utf-8-sig", newline="") as stream:
            aliases.update(csv.reader(stream, delimiter="\t"))
    rows = []
    deviations = collections.Counter()
    failures = []
    for file in sorted(args.library.rglob("*.schem")):
        relative = file.relative_to(args.library)
        category = relative.parts[0] if len(relative.parts) > 1 else "uncategorized"
        nickname = NICKNAME.fullmatch(file.stem)
        nickname = nickname[1].replace("-", " ") if nickname else file.stem.replace("-", " ")
        try:
            root = nbtlib.load(file)
            size, low, high = occupied_bounds(root.get("Schematic", root))
        except (KeyError, ValueError, OSError) as error:
            failures.append(f"{relative}: {error}")
            continue
        anchor = ((low[0] + high[0]) // 2, low[1], (low[2] + high[2]) // 2)
        dx, dz = (abs(anchor[i] - (size[i] - 1) // 2) for i in (0, 2))
        deviations[category, max(dx, dz)] += 1
        rows.append((relative.as_posix(), category, aliases.get(relative.as_posix(), nickname), *anchor))
    args.output.parent.mkdir(parents=True, exist_ok=True)
    with args.output.open("w", encoding="utf-8", newline="") as stream:
        csv.writer(stream, delimiter="\t", lineterminator="\n").writerows(rows)
    for category in sorted({key[0] for key in deviations}):
        distances = {distance: count for (group, distance), count in deviations.items() if category == group}
        print(f"{category}: {sum(distances.values())} measured; {sum(v for k,v in distances.items() if k > 0)} off-center; max {max(distances)} blocks")
    print(f"Total: {len(rows)} measured; {len(failures)} skipped")
    for failure in failures:
        print(failure)


if __name__ == "__main__":
    main()
