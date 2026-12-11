"""
Install the schematic-stamp house packs into a Minecraft profile for voice.

For each house stamp in ../library/<category>/<stem>/:
  - schematic.schem  -> <profile>/schematics/<category>/<stem>.schem   (what BuildPrint loads)
  - preview_0.png    -> <profile>/schematic-stamp/<category>/<stem>/preview_0.png
                        downscaled (the voice book only shows small thumbnails)
and the profile's config/buildprintvoice-catalog.tsv gets one row per house:
  relative path, category, spoken name (house-aliases.tsv), anchor x y z
computed with catalog_build.occupied_bounds like every other catalog row.

Existing non-house rows are kept untouched. Re-running replaces only house rows
and skips files that are already up to date.

  python install_houses.py --profile "%APPDATA%\\ModrinthApp\\profiles\\Survival with Audrey"
"""
from __future__ import annotations

import argparse
import csv
import os
import shutil
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

import nbtlib
from PIL import Image

from catalog_build import occupied_bounds

HERE = Path(__file__).resolve().parent
CATEGORIES = ("japanese_houses", "modern_houses", "medieval_houses", "fantasy_houses")


def fresh(src: Path, dst: Path) -> bool:
    return dst.is_file() and dst.stat().st_mtime >= src.stat().st_mtime


def install_one(job: tuple[str, str, str, int]) -> tuple[str, tuple[int, int, int] | None, str]:
    stamp_dir, schem_dst, preview_dst, size = map(lambda v: v, job)
    stamp_dir, schem_dst, preview_dst = Path(stamp_dir), Path(schem_dst), Path(preview_dst)
    src = stamp_dir / "schematic.schem"
    try:
        if not fresh(src, schem_dst):
            schem_dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(src, schem_dst)
        preview = stamp_dir / "preview_0.png"
        if preview.is_file() and not fresh(preview, preview_dst):
            preview_dst.parent.mkdir(parents=True, exist_ok=True)
            with Image.open(preview) as im:
                im.thumbnail((size, size), Image.LANCZOS)
                im.save(preview_dst, optimize=True)
        root = nbtlib.load(src)
        dims, low, high = occupied_bounds(root.get("Schematic", root))
        anchor = ((low[0] + high[0]) // 2, low[1], (low[2] + high[2]) // 2)
        return str(stamp_dir), anchor, ""
    except Exception as error:  # report and keep going
        return str(stamp_dir), None, f"{type(error).__name__}: {error}"


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("--profile", type=Path, required=True)
    parser.add_argument("--library", type=Path, default=HERE.parent / "library")
    parser.add_argument("--aliases", type=Path, default=HERE / "house-aliases.tsv")
    parser.add_argument("--categories", nargs="*", default=list(CATEGORIES))
    parser.add_argument("--preview-size", type=int, default=160)
    args = parser.parse_args()

    catalog_path = args.profile / "config" / "buildprintvoice-catalog.tsv"
    if not catalog_path.is_file():
        raise SystemExit(f"No voice catalog at {catalog_path}; install BuildPrint Voice first")
    with args.aliases.open(encoding="utf-8-sig", newline="") as stream:
        names = dict(csv.reader(stream, delimiter="\t"))

    jobs = []
    for category in args.categories:
        for schem in sorted((args.library / category).glob("*/schematic.schem")):
            stem = schem.parent.name
            jobs.append((str(schem.parent),
                         str(args.profile / "schematics" / category / f"{stem}.schem"),
                         str(args.profile / "schematic-stamp" / category / stem / "preview_0.png"),
                         args.preview_size))
    print(f"installing {len(jobs)} houses into {args.profile}")

    rows, failures = [], []
    with ProcessPoolExecutor() as pool:
        for i, (stamp_dir, anchor, error) in enumerate(pool.map(install_one, jobs, chunksize=64), 1):
            stamp_dir = Path(stamp_dir)
            relative = f"{stamp_dir.parent.name}/{stamp_dir.name}.schem"
            if anchor is None:
                failures.append(f"{relative}: {error}")
                continue
            if relative not in names:
                failures.append(f"{relative}: no spoken name in {args.aliases.name}")
                continue
            rows.append([relative, stamp_dir.parent.name, names[relative], *map(str, anchor)])
            if i % 2000 == 0:
                print(f"  {i}/{len(jobs)}")

    with catalog_path.open(encoding="utf-8-sig", newline="") as stream:
        existing = [row for row in csv.reader(stream, delimiter="\t") if row]
    kept = [row for row in existing if row[1] not in args.categories]
    tmp = catalog_path.with_suffix(".tsv.tmp")
    with tmp.open("w", encoding="utf-8", newline="") as stream:
        csv.writer(stream, delimiter="\t", lineterminator="\n").writerows(kept + rows)
    os.replace(tmp, catalog_path)
    print(f"catalog: kept {len(kept)} rows, wrote {len(rows)} house rows -> {catalog_path}")
    if failures:
        print(f"{len(failures)} failures:")
        for line in failures[:20]:
            print("  " + line)
        raise SystemExit(1)


if __name__ == "__main__":
    main()
