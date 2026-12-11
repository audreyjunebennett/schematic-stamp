import argparse
from pathlib import Path

from PIL import Image, ImageOps

FOLDERS = {"assetsjn": "others"}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("profile", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=True)
    for sheet in sorted((args.profile / "schematics/full_sheet_schematics").glob("*.schem")):
        category = FOLDERS.get(sheet.stem, sheet.stem)
        images = sorted((args.profile / "schematic-stamp" / category).glob("*/preview_0.png"))
        if not images:
            continue
        mosaic = Image.new("RGB", (480, 480), "#223041")
        for slot in range(9):
            index = round(slot * (len(images) - 1) / 8)
            with Image.open(images[index]) as image:
                thumbnail = ImageOps.fit(image.convert("RGB"), (158, 158), Image.Resampling.LANCZOS)
                mosaic.paste(thumbnail, (slot % 3 * 160 + 1, slot // 3 * 160 + 1))
        mosaic.save(args.output / f"{sheet.stem}.png")


if __name__ == "__main__":
    main()
