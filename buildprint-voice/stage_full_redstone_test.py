import csv
import json
from pathlib import Path
from collections import Counter

root = Path("full-redstone-test-instance")
pack = Path("redstone-full-pack")
with (pack/"catalog-final.tsv").open(encoding="utf-8") as stream, (root/"placement-samples.tsv").open("w",encoding="utf-8",newline="") as final:
    report=csv.writer(final,delimiter="\t",lineterminator="\n")
    for file, category, alias, *anchor in csv.reader(stream,delimiter="\t"):
        data=json.loads((pack/"schematics"/file).with_suffix(".component.json").read_text(encoding="utf-8"))
        report.writerow((file,f"Preview redstone {alias} here",*data["dimensions"].split(" × "),*anchor))
