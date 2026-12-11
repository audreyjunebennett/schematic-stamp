import argparse
import csv
from collections import Counter
import hashlib
import json
from pathlib import Path
import re
import shutil

import nbtlib
import numpy as np
from catalog_alias_plan import ADJECTIVES, NOUNS, rows

REV="c89c506f24e5476d822166fa6f87cef1f52bb6ff"
REPO="Rektoooooo/computational-redstone"
SOURCE=Path("redstone-complete-upstream")
ROOT=Path("redstone-full-pack")
DEST=ROOT/"schematics/redstone"
EXISTING=Path("redstone-pack/schematics/redstone")
AIR={"minecraft:air","minecraft:cave_air","minecraft:void_air"}
FAMILIES={"addition":"arithmetic","subtraction":"arithmetic","multiplier":"arithmetic",
          "latches":"memory","registers":"registers","sequential":"counters","alus":"arithmetic logic",
          "uis":"interfaces","gamedesign":"game design","callstack":"call stack",
          "cpu-ep04-controlrom":"CPU control ROM","cpu-ep05-instrmem":"CPU instruction memory",
          "cpu-ep06-progcounter":"CPU program counter","cpu-ep07-branching":"CPU branching",
          "cpu-ep09-datamem":"CPU data memory","cpu-ep10-io":"CPU input output"}


def measure(tile):
    regions=tile["Regions"]
    if len(regions)!=1:
        raise ValueError(f"Expected single-region Litematic, have {len(regions)}")
    region=next(iter(regions.values()))
    dims=tuple(int(region["Size"][axis]) for axis in "xyz")
    if min(dims)<=0:
        raise ValueError(f"Expected positive region dimensions: {dims}")
    w,h,l=dims
    palette=region["BlockStatePalette"]
    bits=max(2,(len(palette)-1).bit_length())
    values=np.asarray(region["BlockStates"]).view(np.uint64)
    offsets=np.arange(w*h*l,dtype=np.int64)*bits
    positions=(offsets//64).astype(np.intp)
    shifts=(offsets%64).astype(np.uint64)
    indexes=values[positions]>>shifts
    crosses=shifts+bits>64
    indexes[crosses]|=values[positions[crosses]+1]<<(64-shifts[crosses])
    indexes&=(1<<bits)-1
    air=[i for i,state in enumerate(palette) if str(state["Name"]) in AIR]
    live=np.flatnonzero(~np.isin(indexes,air))
    if not len(live):
        raise ValueError("Empty component")
    x,y,z=live%w,live//(w*l),(live//w)%l
    anchor=((int(x.min())+int(x.max()))//2,int(y.min()),(int(z.min())+int(z.max()))//2)
    return dims,anchor,len(live)


def sha256(path): return hashlib.sha256(path.read_bytes()).hexdigest()


def main():
    parser=argparse.ArgumentParser()
    parser.add_argument("profile",type=Path)
    args=parser.parse_args()
    duplicates={sha256(p):p.name for p in EXISTING.glob("*.litematic")}
    catalog=rows(args.profile/"config/buildprintvoice-catalog.tsv")
    reserved={r[2].lower() for r in catalog}
    # Pick widely separated common words, then refine with the recorded-audio audit.
    pool=(f"{ADJECTIVES[(j*17+i)%len(ADJECTIVES)]} {NOUNS[(j*11+i*3)%len(NOUNS)]}"
          for i in range(len(ADJECTIVES)) for j in range(len(NOUNS)))
    DEST.mkdir(parents=True,exist_ok=True)
    status_count=Counter()
    with (ROOT/"catalog.tsv").open("w",encoding="utf-8",newline="") as out, (ROOT/"import-audit.tsv").open("w",encoding="utf-8",newline="") as audit:
        writer=csv.writer(out,delimiter="\t",lineterminator="\n")
        report=csv.writer(audit,delimiter="\t",lineterminator="\n")
        for path in sorted(SOURCE.rglob("*.litematic")):
            relative=path.relative_to(SOURCE).as_posix()
            checksum=sha256(path)
            if checksum in duplicates:
                report.writerow((relative,"already installed",duplicates[checksum],checksum))
                status_count["already installed"]+=1
                continue
            group=path.parent.name
            meta=json.loads(path.with_suffix(".manifest.json").read_text(encoding="utf-8"))
            data=nbtlib.load(path)
            dims,anchor,count=measure(data)
            alias=next(n for n in pool if n not in reserved)
            reserved.add(alias)
            stem=f"upstream-{group}-{path.stem}"
            family=FAMILIES.get(group,group)
            labelled=meta.get("profile",{}).get("confidence")=="labelled" and not re.fullmatch(r"build-\d+",path.stem)
            status="Source-labelled; circuit unverified" if labelled else "Unidentified reference build"
            if relative=="combinational/a-gt-b.litematic":
                status="Reference only: equality failed in Java 26.3 test"
            # Date/creator attribution remain untouched in the original schematic bytes.
            title=path.stem.replace("-"," ").title() if labelled else f"{family.title()} · {path.stem.replace('-',' ').title()}"
            if group=="combinational" and path.stem=="a-gt-b": title="Magnitude comparator (reference)"
            if path.stem=="pulse-generator-4-tick": title="Pulse generator board (multiple circuits)"
            counts=meta.get("full_census",{})
            details=dict(title=title,family=family,source=meta.get("source_world",group),revision=REV,
                         sourceFile=relative,sourceUrl=f"https://github.com/{REPO}/blob/{REV}/worlds/primitives/{relative}",
                         status=status + (" · detail preview" if np.prod(dims)>220000 else ""),dimensions=" × ".join(map(str,dims)),materials=", ".join(
                             f"{n} {block.replace('_',' ')}" for block,n in Counter(counts).most_common(3)),
                         blocks=count,materialCounts=counts,labels=meta.get("labels",[]),ports=[],
                         upstreamPorts=meta.get("ports",{}),sourceOrigin=meta.get("source_origin"),
                         thumbnailIsDetail=bool(np.prod(dims)>220000))
            shutil.copyfile(path,DEST/(stem+".litematic"))
            (DEST/(stem+".component.json")).write_text(json.dumps(details,ensure_ascii=False,indent=2)+"\n",encoding="utf-8")
            writer.writerow((f"redstone/{stem}.litematic","redstone",alias,*anchor))
            report.writerow((relative,status,stem,checksum))
            status_count[status]+=1
    print(dict(status_count))


if __name__=="__main__": main()
