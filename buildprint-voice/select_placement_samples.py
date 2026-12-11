import csv
import math
from collections import Counter, defaultdict
from pathlib import Path

from catalog_alias_plan import CATEGORIES, SHEETS, rows

root = Path("placement-test-instance")
catalog = rows(Path("trimmed-blueprint-catalog.tsv"))
catalog_by_file = {row[0]: row for row in catalog}
groups = defaultdict(list)
with Path("schematic-crop-audit.tsv").open(encoding="utf-8") as stream:
    audit = list(csv.DictReader(stream, delimiter="\t"))
for entry in audit:
    groups[entry["file"].split("/")[0]].append(entry)

volume_before = sum(math.prod(map(int, d["original"].split("x"))) for d in audit)
volume_after = sum(math.prod(map(int, d["trimmed"].split("x"))) for d in audit)
print(f"Volume: {volume_before:,} -> {volume_after:,} ({1-volume_after/volume_before:.1%} less)")
individual = [d for d in audit if not d["file"].startswith(SHEETS + "/")]
before = sum(math.prod(map(int, d["original"].split("x"))) for d in individual)
after = sum(math.prod(map(int, d["trimmed"].split("x"))) for d in individual)
print(f"Individual design volume: {before:,} -> {after:,} ({1-after/before:.1%} less)")
print(Counter(d["status"] for d in audit))
with (root/"placement-samples.tsv").open("w",encoding="utf-8",newline="") as stream:
    manifest = csv.writer(stream,delimiter="\t",lineterminator="\n")
    selected = []
    for group, options in sorted(groups.items()):
        options.sort(key=lambda x:math.prod(map(int,x["trimmed"].split("x"))) / math.prod(map(int,x["original"].split("x"))))
        candidates = [options[0], options[len(options)//2], options[-1]]
        if group == SHEETS:
            wanted = ["barrels.schem", "boats.schem", "vegetation.schem"]
            candidates = [next(x for x in options if Path(x["file"]).name==name) for name in wanted]
        for option in candidates:
            f = option["file"]
            path=Path(f)
            dest=root/"schematics"/path
            dest.parent.mkdir(parents=True,exist_ok=True)
            dest.write_bytes((Path("trimmed-schematics")/path).read_bytes())
            row = catalog_by_file[f]
            voice = f"Preview the full {row[2]} sheet here." if group==SHEETS else f"Preview the {CATEGORIES[group]} {row[2]} here."
            print(f, option["original"], "->", option["trimmed"])
            manifest.writerow((f,voice,*option["trimmed"].split("x"),*row[3:]))
            selected.append(row)
with (root/"config/buildprintvoice-catalog.tsv").open("w",encoding="utf-8",newline="") as stream:
    csv.writer(stream,delimiter="\t",lineterminator="\n").writerows(selected)
