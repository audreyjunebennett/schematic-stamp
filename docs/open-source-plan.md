# Open-source plan

Goal: publish the code (viewer, tools, mods) on GitHub without anyone else's schematics, and make it easy for someone else to bring their own schematics in and run the whole pipeline.

## What is in the repo today

| Content | Where | Whose | Ships? |
|---|---|---|---|
| Harbour / dock pack ("Girl Powers II"): barrels, boats, boxes, chests, cranes, details, fish_drying, loads, others, piers, vegetation | `library/<category>/` (1,408 tracked `stamp.json`); schematics read from a local Modrinth profile | purchased | no |
| Fantasy, Medieval, Modern house packs (worlds) | `import/<pack> World/`, `library/*_houses/` (untracked) | purchased | no |
| Japanese house pack (world) | `import/japanesehousepack/` | purchased / third party | no |
| Auto potion brewer (abfielder, Carnage808OG) and the 16 brewers derived from it | `import/abfielder/`, `library/redstone/redstone-brew*`, `silver-*`, `buildprint-voice/redstone-pack/` | purchased | no |
| Cubiq circuits (25 `.nbt` + `.json`) | `import/cubiq/` (tracked) | Cubiq Team, licence unknown | no, fetch script instead |
| Reliable dropper elevator (zipsi) | `import/planetminecraft/` | third party, licence unknown | no |
| Klausmond elevators, drawn by hand from his videos | `import/handbuilt/*.txt` | our drawing of his design | ask |
| Your own in-game builds | `import/ingame/*.litematic` | yours | your call |
| Circuits drawn in code from minecraft.wiki / redstonestudio examples | `tools/build_circuits.py` → `library/redstone/` | ours (author "Buildprint") | yes |

The git history also holds the purchased packs' `stamp.json`/`materials.json`, the Cubiq `.nbt` files and the brewer schematics under `buildprint-voice/`. Removing them now does not remove them from history.

**Recommendation:** publish a new repository with a fresh history, made from a cleaned tree. Keep this repository private as the working copy.

## Target layout

```
import/                 your downloads, exactly as downloaded (git-ignored)
  README.md             how to add a source (committed)
  sources.json          known sources: url, author, licence, paid, format, category (committed)
  <source-id>/          one folder per source
library/                stamps made from imports: <category>/<id>/schematic.schem + stamp.json (git-ignored)
build/library/          generated: previews, thumb.webp, materials.json (git-ignored)
web/public/             generated: catalog.json, mc-assets/ (git-ignored)
tools/                  Python pipeline; one entry point, tools/stamp.py
web/  mod/  buildprint-voice/
```

Our own circuits are made from code (`stamp generate`), so a fresh clone gets them without shipping any schematic.

## One command line

`node scripts/python.mjs tools/stamp.py <command>` (wrapped by `npm run stamp -- <command>`):

| Command | Does |
|---|---|
| `doctor` | checks Python, Node, the Minecraft client jar (from `stamp.config.json` or `STAMP_MC_JAR`) |
| `sources` | lists `import/sources.json`, and which are present on disk |
| `import [source…]` | turns each source into library stamps, picking the importer by format |
| `generate` | builds our own circuits and brewer variants (variants only when their base stamp is present) |
| `build` | previews → thumbnails → materials → catalog → web assets → guides, skipping stamps that have not changed |
| `check` | redstone lint and all tests |

Formats, each kept as its own importer behind `import`:

| Format | Importer |
|---|---|
| Sponge `.schem` folder | `extract_library.py` |
| Litematica `.litematic` | `litematic_to_schem.py` |
| MCEdit/WorldEdit `.schematic` | `legacy_schematic_to_schem.py` |
| Structure block `.nbt` | `structure_to_schem.py` |
| Showcase world (Anvil `.mca`) | `world_to_schem.py` |
| Cubiq export (`.nbt` + `.json`) | `import_cubiq.py` |
| Hand-drawn layer text | `layout_to_stamp.py` |

## Clean-up before publishing

- No machine paths: the client jar, the Modrinth profile and the Girl Powers folder come from `stamp.config.json` (git-ignored, with an example file) or env vars.
- `buildprint-voice/`: drop the audit, backup, memory-lab and test-instance folders; keep the source, the gradle build and the catalog scripts. The brewer schematics in `redstone-pack/` are made by `generate`, not committed.
- A `LICENSE` at the root (the mod is CC0 today), a `README` that starts with a five-step "get it running", and `docs/pipeline.md` describing each step and what it reads and writes.
- Minecraft textures and the client jar are never committed; the docs say to point at your own jar.
