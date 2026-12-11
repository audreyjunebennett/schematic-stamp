#!/usr/bin/env python3
"""
Write a small thumb.webp next to each stamp's generated preview_0.png.

The library grids show thousands of tiles; full 512px previews (~150 KB each)
saturate the browser's connections and delay the schematic the user just
clicked. A 128px WebP is a few KB.

  node scripts/python.mjs tools/make_thumbs.py            # every stamp, only missing/stale
  node scripts/python.mjs tools/make_thumbs.py --force    # rebuild all
"""
from __future__ import annotations

import argparse
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

from PIL import Image

from schem_io import generated, generated_dir

THUMB_SIZE = 128
THUMB_NAME = "thumb.webp"
DEFAULT_LIBRARY = Path(__file__).resolve().parent.parent / "library"


def write_thumb(stamp_dir: Path, force: bool = False) -> bool:
    """Create/refresh the stamp's thumb.webp from its preview_0.png. Returns True if written."""
    src = generated(stamp_dir, "preview_0.png")
    dst = generated(stamp_dir, THUMB_NAME)
    if not src.is_file():
        return False
    if not force and dst.is_file() and dst.stat().st_mtime >= src.stat().st_mtime:
        return False
    with Image.open(src) as im:
        im = im.convert("RGBA")
        im.thumbnail((THUMB_SIZE, THUMB_SIZE), Image.LANCZOS)
        im.save(dst, "WEBP", quality=80, method=4)
    return True


def _one(args: tuple[str, bool]) -> bool:
    return write_thumb(Path(args[0]), args[1])


def main() -> None:
    parser = argparse.ArgumentParser(description="Small grid thumbnails from preview_0.png.")
    parser.add_argument("--library", type=Path, default=DEFAULT_LIBRARY)
    parser.add_argument("--category", help="Only this category folder")
    parser.add_argument("--force", action="store_true")
    args = parser.parse_args()
    pattern = f"{args.category}/*" if args.category else "*/*"
    dirs = [str(p.parent) for p in generated_dir(args.library).glob(f"{pattern}/preview_0.png")]
    with ProcessPoolExecutor() as pool:
        written = sum(pool.map(_one, [(d, args.force) for d in dirs], chunksize=64))
    print(f"thumbs: {written} written, {len(dirs) - written} up to date")


if __name__ == "__main__":
    main()
