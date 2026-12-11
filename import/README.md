# import/

Put schematics you own here, one folder per source, exactly as you downloaded or saved them. Nothing in this folder is committed except this file, `sources.json` and `handbuilt/` (our own drawings).

`sources.json` lists every source the tools know: where it comes from, who made it, its licence, whether it was paid for, its format, which library category it goes in, and which folder it lives in. Run

```
npm run stamp -- sources
```

to see which sources are on disk and which are already in the library.

```
npm run stamp -- fetch              # what is missing and how to get it
npm run stamp -- fetch cubiq        # download a source that offers its files
```

Then

```
npm run stamp -- import             # every source on disk
npm run stamp -- import cubiq       # just one
```

Import never overwrites a stamp that is already in the library (stamps are often edited after import); add `--force` to redo one.

## Formats

| `format` | What goes in the folder | Importer |
|---|---|---|
| `schem-folders` | one sub-folder per category, each holding Sponge `.schem` files | `tools/extract_library.py` |
| `world` | a saved showcase world (`level.dat`, `region/`), builds standing apart on a flat floor | `tools/world_to_schem.py` |
| `litematic` | Litematica `.litematic` files, listed under `items` | `tools/litematic_to_schem.py` |
| `legacy-schematic` | MCEdit / WorldEdit `.schematic` (pre-1.13), listed under `items` | `tools/legacy_schematic_to_schem.py` |
| `structure-nbt` | structure block `.nbt` files, listed under `items` | `tools/structure_to_schem.py` |
| `cubiq` | Cubiq circuit exports, `<id>.nbt` plus `<id>.json` | `tools/import_cubiq.py` |
| `layout` | hand-drawn layer layouts (`.txt`, see `tools/layout_to_stamp.py`) | `tools/layout_to_stamp.py` |

## Adding a source

1. Make a folder here and put the files in it.
2. Add an entry to `sources.json`:

```json
{
  "id": "my-boats",
  "name": "Boats I built",
  "author": "you",
  "url": "",
  "licence": "private",
  "paid": false,
  "format": "litematic",
  "folder": "my-boats",
  "category": "boats",
  "items": [
    { "file": "sloop.litematic", "id": "boats-sloop", "name": "Sloop" }
  ]
}
```

3. Run `npm run stamp -- import my-boats`, then `npm run stamp -- build`.

A source that lives somewhere else (for example inside a launcher profile) can stay there: set its path in `stamp.config.json` under `"sources": { "<id>": "<path>" }`.
