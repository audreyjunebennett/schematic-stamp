import argparse
import collections
import csv
from pathlib import Path
import re

CATEGORIES = {
    "barrels": "barrel", "boats": "boat", "boxes": "box", "chests": "chest",
    "cranes": "crane", "details": "detail", "fish_drying": "fish drying", "loads": "load",
    "others": "miscellaneous", "piers": "pier", "vegetation": "vegetation",
    "japanese_houses": "japanese house", "modern_houses": "modern house",
    "medieval_houses": "medieval house", "fantasy_houses": "fantasy house",
}
SHEETS = "full_sheet_schematics"
ORIGINAL_NAME = re.compile(r"[^-]+-(.+)-x\d+-z\d+$")
ADJECTIVES = (
    "silver copper yellow green purple golden blue red white black brown winter summer spring "
    "autumn velvet quiet rapid magic giant little flying floating dancing lucky ruby gentle sunny "
    "frozen happy velvet bronze amber wooden marble paper glass ocean forest mountain river "
    "thunder calm bright olive honey lemon vanilla rocky misty royal wild urban tropical clear"
).split()
NOUNS = (
    "lantern tiger planet cabin garden pocket rocket meadow hammer pencil falcon pine forest "
    "mountain river apple basket bridge candle castle dolphin eagle feather flower guitar "
    "island lemon marble mirror monkey ocean orange panda parrot pebble pillow rabbit rainbow "
    "robot rose sailor salmon seal shadow shell silver sparrow spider star stone tower train "
    "turtle valley violin whale window wolf zebra"
).split()


def rows(path):
    with path.open(encoding="utf-8-sig", newline="") as file:
        return list(csv.reader(file, delimiter="\t"))


def write(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("w", encoding="utf-8", newline="") as file:
        csv.writer(file, delimiter="\t", lineterminator="\n").writerows(data)


def spoken(filename, group, alias):
    if group == SHEETS:
        return f"preview the full {alias} sheet here"
    return f"preview the {CATEGORIES[group]} {alias} here"


def transcript_matches(transcript, expected):
    words = re.sub(r"[^a-z]+", " ", transcript.lower()).strip()
    for sounded, canonical in (("chess", "chest"), ("peer", "pier"), ("pierre", "pier"),
                               ("cran", "crane"), ("fish drawing", "fish drying")):
        for prefix in ("preview the ", "preview the full "):
            if words.startswith(prefix + sounded + " "):
                words = prefix + canonical + words[len(prefix + sounded):]
    return words == expected or words == expected.removesuffix(" here")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("output", type=Path)
    parser.add_argument("results", nargs="*", type=Path)
    parser.add_argument("--known-only", action="store_true")
    args = parser.parse_args()
    catalog = rows(Path("blueprint-catalog.tsv"))
    override_path = Path("blueprint-aliases.tsv")
    overrides = dict(rows(override_path))
    history = collections.defaultdict(set)
    tested = {}
    for result in args.results:
        for filename, alias, transcript, _ in rows(result):
            tested[filename, alias] = transcript
            history[filename].add(alias)
    originals = (ORIGINAL_NAME.fullmatch(Path(row[0]).stem) for row in catalog)
    reserved = {row[2] for row in catalog} | set(overrides.values()) | {alias for _, alias in tested}
    reserved.update(match[1].replace("-", " ") for match in originals if match)
    preferred = {}
    for filename, group, nickname, *_ in catalog:
        if group == SHEETS:
            nickname = CATEGORIES[{"assetsjn": "others"}.get(Path(filename).stem, Path(filename).stem)]
        preferred[filename] = overrides.get(filename, nickname)
    groups = collections.Counter((row[1], preferred[row[0]]) for row in catalog)
    queue = []
    pools = {}
    for filename, group, nickname, *_ in catalog:
        alias = preferred[filename]
        if group == SHEETS:
            overrides[filename] = alias
        if group in ("boats", "barrels"):
            continue
        expected = spoken(filename, group, alias)
        transcript = tested.get((filename, alias))
        if args.results and group != SHEETS and (groups[group, alias] > 1
                or transcript is not None and not transcript_matches(transcript, expected)):
            if group not in pools:
                # Spread both words across the list so adjacent choices sound distinct.
                offset = list(CATEGORIES).index(group) * 7
                pairs = (f"{ADJECTIVES[(n * 17 + k + offset) % len(ADJECTIVES)]} "
                         f"{NOUNS[(n * 11 + offset) % len(NOUNS)]}"
                         for k in range(len(ADJECTIVES)) for n in range(len(NOUNS)))
                pools[group] = pairs
            alias = next(pair for pair in pools[group] if pair not in reserved and pair not in history[filename])
            reserved.add(alias)
            overrides[filename] = alias
            expected = spoken(filename, group, alias)
            transcript = None
        if transcript is None or not transcript_matches(transcript, expected):
            if args.known_only and group != SHEETS and not history[filename] and filename not in overrides:
                continue
            queue.append((len(queue), filename, alias, expected))
    write(override_path, sorted(overrides.items()))
    write(args.output / "phrases.tsv", queue)
    print(f"{len(queue)} names queued, {len(overrides)} metadata overrides")


if __name__ == "__main__":
    main()
