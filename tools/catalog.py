#!/usr/bin/env python3
"""Scan library/<category>/*/stamp.json and print stamp counts."""
from __future__ import annotations

import argparse
from pathlib import Path

from schem_io import CATALOGS, iter_library_stamps


def count_category(library: Path, category: str) -> int:
    return len(iter_library_stamps(library, category))


def main() -> None:
    parser = argparse.ArgumentParser(description="Print library stamp counts.")
    parser.add_argument(
        "--library",
        type=Path,
        default=Path(__file__).resolve().parent.parent / "library",
    )
    args = parser.parse_args()
    total = 0
    for category in CATALOGS:
        n = count_category(args.library, category)
        if n:
            print(f"{category}: {n}")
            total += n
    print(f"total: {total}")


if __name__ == "__main__":
    main()
