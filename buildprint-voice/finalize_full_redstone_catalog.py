import csv
from pathlib import Path
import re

root = Path("redstone-full-pack")
proof = Path("full-redstone-audit")
proof.mkdir(exist_ok=True)
log = Path("full-redstone-test-instance/logs/latest.log").read_text(encoding="utf-8")
if "PLACEMENT BATCH PASSED: 241 previews placed, moved, rotated and removed" not in log:
    raise SystemExit("Full in-game placement check did not complete")
coords = dict((match[1], match.groups()[1:]) for match in re.finditer(
    r"PLACED (redstone/\S+\.litematic) \| .*? \| local anchor BlockPos\{x=(-?\d+), y=(-?\d+), z=(-?\d+)\}", log))
def read(path):
    with Path(path).open(encoding="utf-8-sig",newline="") as stream:
        return list(csv.reader(stream,delimiter="\t"))
voice = {}
for filename in ("full-redstone-voice-audit/results.tsv","full-redstone-voice-final/results.tsv"):
    for file, alias, transcript, status in read(filename):
        if status=="pass":
            voice[file,alias]=transcript
catalog=read(root/"catalog-final.tsv")
if len(catalog)!=241 or len(coords)!=len(catalog):
    raise SystemExit("Missing catalog entries or in-game anchors")
if len({r[2] for r in catalog})!=len(catalog):
    raise SystemExit("Duplicate voice name")
changed=0
with (root/"catalog-install.tsv").open("w",encoding="utf-8",newline="") as stream, (proof/"voice-verified.tsv").open("w",encoding="utf-8",newline="") as receipt:
    writer=csv.writer(stream,delimiter="\t",lineterminator="\n")
    evidence=csv.writer(receipt,delimiter="\t",lineterminator="\n")
    for file,category,alias,*preliminary in catalog:
        rendered=(root/"previews"/Path(file).name).with_suffix(".png")
        if not rendered.is_file(): raise SystemExit(f"Missing preview for {file}")
        runtime=coords[file]
        changed+=tuple(preliminary)!=runtime
        writer.writerow((file,category,alias,*runtime))
        evidence.writerow((file,alias,voice[file,alias]))
print(f"Verified 241 voice names and confirmed in-game anchors; {changed} anchors adjusted to BuildPrint's interpretation")
