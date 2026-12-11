import argparse
import csv
from pathlib import Path

from catalog_alias_plan import rows, spoken, transcript_matches


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("output", type=Path)
    parser.add_argument("results", type=Path, nargs="+")
    args = parser.parse_args()
    aliases = dict(rows(Path("blueprint-aliases.tsv")))
    candidates = {}
    for path in args.results:
        for filename, nickname, transcript, _ in rows(path):
            candidates.setdefault((filename, nickname), []).append(transcript)
    catalog = rows(Path("blueprint-catalog.tsv"))
    accepted = []
    pending = []
    for filename, group, nickname, *_ in catalog:
        nickname = aliases.get(filename, nickname)
        expected = spoken(filename, group, nickname)
        possible = candidates.get((filename, nickname), [])
        valid = next((text for text in possible if transcript_matches(text, expected)
                      or group == "boats" and transcript_matches(
                          text.lower().replace("preview the bow ", "preview the boat "), expected)), None)
        if valid is None:
            pending.append((filename, nickname, expected, possible))
        else:
            accepted.append((filename, valid))
    for entry in pending:
        print(*entry, sep=" | ")
    print(f"{len(accepted)} of {len(catalog)} voice commands verified")
    if pending:
        raise SystemExit(1)
    with args.output.open("w", encoding="utf-8", newline="") as stream:
        writer = csv.writer(stream, delimiter="\t", lineterminator="\n")
        writer.writerows(accepted)


if __name__ == "__main__":
    main()
