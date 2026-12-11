import argparse
import copy
import csv
from pathlib import Path
import shutil

import nbtlib as nbt
import numpy as np


AIR = {"minecraft:air", "minecraft:cave_air", "minecraft:void_air"}
DIMENSIONS = ("Width", "Height", "Length")


def decode(data, size):
    raw = np.asarray(data).view(np.uint8)
    if len(raw) == size and not (raw & 128).any():
        return raw.astype(np.uint32)
    ends = np.flatnonzero(raw < 128)
    if len(ends) != size or not len(raw) or ends[-1] != len(raw) - 1:
        raise ValueError("Invalid block data length")
    starts = np.r_[0, ends[:-1] + 1]
    lengths = ends - starts + 1
    if lengths.max() > 5:
        raise ValueError("Invalid palette VarInt")
    indices = np.arange(size)
    values = np.zeros(size, dtype=np.uint32)
    for byte in range(int(lengths.max())):
        valid = indices[lengths > byte]
        values[valid] |= (raw[starts[valid] + byte].astype(np.uint32) & 127) << (7 * byte)
    return values


def encode(values):
    values = np.asarray(values, dtype=np.uint32).ravel()
    if values.max() < 128:
        return nbt.ByteArray(values.astype(np.uint8))
    sizes = np.ones(values.size, dtype=np.int64)
    for bits in (7, 14, 21, 28):
        sizes += values >= (1 << bits)
    offsets = np.cumsum(sizes) - sizes
    encoded = np.zeros(int(sizes.sum()), dtype=np.uint8)
    for byte in range(int(sizes.max())):
        valid = sizes > byte
        encoded[offsets[valid] + byte] = ((values[valid] >> (7 * byte)) & 127) | ((sizes[valid] > byte + 1) * 128)
    return nbt.ByteArray(encoded)


def read(path):
    root = nbt.load(path)
    tag = root.get("Schematic", root)
    if int(tag["Version"]) != 2 or "BiomeData" in tag or tag.get("Entities"):
        return root, tag, None
    dimensions = tuple(int(tag[key]) for key in DIMENSIONS)
    width, height, length = dimensions
    blocks = decode(tag["BlockData"], width * height * length).reshape(height, length, width)
    return root, tag, blocks


def crop(source, dest, pad):
    root, tag, blocks = read(source)
    dims = tuple(int(tag[key]) for key in DIMENSIONS)
    if blocks is None:
        shutil.copy2(source, dest)
        return dims, dims, (0, 0, 0), "unsupported"
    palette = tag["Palette"]
    air_ids = [int(value) for name, value in palette.items() if name.split("[")[0] in AIR]
    occupied = ~np.isin(blocks, air_ids)
    y, z, x = np.nonzero(occupied)
    if not len(x):
        shutil.copy2(source, dest)
        return dims, dims, (0, 0, 0), "empty"
    low = [int(x.min()), int(y.min()), int(z.min())]
    high = [int(x.max()), int(y.max()), int(z.max())]
    entities = tag.get("BlockEntities", ())
    source_offset = tuple(int(v) for v in tag["Offset"])
    for entity in entities:
        pos = tuple(int(v) for v in entity["Pos"])
        if len(pos) != 3 or any(not 0 <= pos[axis] < dims[axis] for axis in range(3)):
            raise ValueError(f"Invalid block entity position in {source}: {pos}")
        low = [min(low[i], pos[i]) for i in range(3)]
        high = [max(high[i], pos[i]) for i in range(3)]
    lower = tuple(max(0, low[i] - (pad[i] if i != 2 else 0)) for i in range(3))
    upper = tuple(min(dims[i], high[i] + 1 + pad[i]) for i in range(3))
    new_dims = tuple(upper[i] - lower[i] for i in range(3))
    if new_dims == dims:
        shutil.copy2(source, dest)
        return dims, dims, lower, "tight"
    x0, y0, z0 = lower
    x1, y1, z1 = upper
    selection = np.s_[y0:y1, z0:z1, x0:x1]
    cropped = blocks[selection]
    if int(occupied.sum()) != int(occupied[selection].sum()):
        raise ValueError(f"Crop excluded an occupied block: {source}")

    original_entities = copy.deepcopy(entities)
    for key, size in zip(DIMENSIONS, new_dims):
        tag[key] = nbt.Short(size)
    tag["Offset"] = nbt.IntArray([source_offset[i] + lower[i] for i in range(3)])
    tag["BlockData"] = encode(cropped)
    for entity in entities:
        entity["Pos"] = nbt.IntArray([int(entity["Pos"][i]) - lower[i] for i in range(3)])
    root.save(dest)

    _, written, written_blocks = read(dest)
    if not np.array_equal(written_blocks, cropped) or written["Palette"] != palette:
        raise ValueError(f"Block states changed on round trip: {dest}")
    if tuple(int(v) for v in written["Offset"]) != tuple(source_offset[i] + lower[i] for i in range(3)):
        raise ValueError(f"Reference offset changed incorrectly: {dest}")
    decoded_entities = written.get("BlockEntities", ())
    if len(decoded_entities) != len(original_entities):
        raise ValueError(f"Block entities changed on round trip: {dest}")
    for original, decoded in zip(original_entities, decoded_entities):
        restored = copy.deepcopy(decoded)
        restored["Pos"] = nbt.IntArray([int(decoded["Pos"][i]) + lower[i] for i in range(3)])
        if restored.snbt() != original.snbt():
            raise ValueError(f"Block entity payload changed on round trip: {dest}")
    return dims, new_dims, lower, "cropped"


def size(dims):
    return "x".join(map(str, dims))


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("source", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("report", type=Path)
    parser.add_argument("--padding", type=int, nargs=3, default=(1, 1, 1), metavar=("X", "Y", "POS_Z"))
    args = parser.parse_args()
    if args.output.resolve().is_relative_to(args.source.resolve()) or any(p < 0 for p in args.padding):
        parser.error("Use a separate output directory and nonnegative padding.")
    if args.output.exists():
        parser.error("Choose a new output directory.")
    counts = {}
    files = sorted(args.source.rglob("*.schem"))
    args.report.parent.mkdir(parents=True, exist_ok=True)
    with args.report.open("w", encoding="utf-8", newline="") as stream:
        report = csv.writer(stream, delimiter="\t", lineterminator="\n")
        report.writerow(("file", "original", "trimmed", "crop_min_x", "crop_min_y", "crop_min_z", "status"))
        for source in files:
            relative = source.relative_to(args.source)
            dest = args.output / relative
            dest.parent.mkdir(parents=True, exist_ok=True)
            original, trimmed, lower, status = crop(source, dest, args.padding)
            report.writerow((relative.as_posix(), size(original), size(trimmed), *lower, status))
            counts[status] = counts.get(status, 0) + 1
    print(f"{len(files)} schematics: {counts}")


if __name__ == "__main__":
    main()
