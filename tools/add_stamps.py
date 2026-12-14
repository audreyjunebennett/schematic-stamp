"""Local file picker for Schematic Stamp's prebuilt Windows viewer."""
from pathlib import Path
import hashlib
import os
import json
import shutil
import subprocess
import sys
import tempfile
import zipfile

from litematic_to_schem import convert, save_stamp, DEFAULT_JAR
from extract_library import write_stamp_files
from schem_io import load_schem
from stamp_lock import exclusive

ROOT = Path(__file__).resolve().parents[1]
LIB = ROOT / "library"
DIST = ROOT / "web" / "dist"
FORMATS = {".schem", ".litematic"}


def files(path):
    if path.suffix.lower() == ".zip":
        with zipfile.ZipFile(path) as z:
            if sum(i.file_size for i in z.infolist()) > 256 * 1024**2:
                raise ValueError("ZIP exceeds 256 MiB expanded")
            for entry in z.infolist():
                name = Path(entry.filename).name
                if Path(name).suffix.lower() in FORMATS and not name.startswith("._"):
                    yield Path(name), z.read(entry)
    elif path.suffix.lower() in FORMATS:
        yield path, path.read_bytes()


def add(name, data, prefix, temp, category):
    key = "local-" + hashlib.sha256(data).hexdigest()[:24]
    for existing in LIB.glob("*/" + key):
        if (existing / "stamp.json").is_file():
            return existing, False
    dest = LIB / category / key
    src = temp / ("input" + name.suffix.lower())
    src.write_bytes(data)
    title = prefix + name.stem
    if src.suffix == ".litematic":
        root, meta = convert(src)
        save_stamp(root, dest, key, category, DEFAULT_JAR, name=title, author=str(meta.get("Author", "")))
    else:
        load_schem(src)
        dest.mkdir(parents=True)
        shutil.copyfile(src, dest / "schematic.schem")
        write_stamp_files(dest, key, category, DEFAULT_JAR, name=title)
    return dest, True


def main(paths):
    if not paths:
        import tkinter as tk
        from tkinter import filedialog
        window = tk.Tk()
        window.withdraw()
        paths = filedialog.askopenfilenames(title="Add to Schematic Stamp", filetypes=[
            ("Litematica, Sponge v2 or ZIP", "*.litematic *.schem *.zip")])
        window.destroy()
    if not paths:
        return
    with exclusive(ROOT / "build/import.lock"):
        import_paths(paths)


def import_paths(paths):
    prefix = os.environ.get("STAMP_IMPORT_PREFIX", "")
    category = os.environ.get("STAMP_CATEGORY", "redstone")
    if category not in ("redstone", "others"):
        raise ValueError("Unknown category")
    selected = None
    count = 0
    found = 0
    pending = False
    with tempfile.TemporaryDirectory() as tmp:
        for path in map(Path, paths):
            for name, data in files(path):
                found += 1
                dest, added = add(name, data, prefix, Path(tmp), category)
                pending |= not (DIST / "library" / dest.parent.name / dest.name / "stamp.json").exists()
                if selected is None or (added and count == 0):
                    selected = dest
                count += added
    if not found:
        raise ValueError("No .litematic or Sponge v2 .schem files found.")
    print(f"Added {count}, already present {found-count}. Building the viewer...", flush=True)
    if not pending and not count and os.environ.get("STAMP_WATCH"):
        return
    subprocess.run([sys.executable, "tools/stamp.py", "build"], cwd=ROOT, check=True,
                   env={**os.environ, "PYTHONUTF8": "1"})
    for src in [ROOT / "library", ROOT / "build/library"]:
        shutil.copytree(src, DIST / "library", dirs_exist_ok=True)
    public = ROOT / "web/public"
    shutil.copytree(public / "mc-assets", DIST / "mc-assets", dirs_exist_ok=True)
    tmp_catalog = DIST / "catalog.tmp"
    shutil.copyfile(public / "catalog.json", tmp_catalog)
    tmp_catalog.replace(DIST / "catalog.json")
    if result := os.environ.get("STAMP_RESULT"):
        Path(result).write_text(json.dumps(dict(added=count, skipped=found-count,
            category=selected.parent.name, id=selected.name)), encoding="utf8")
    print("Ready! Refresh Schematic Stamp with Ctrl+Shift+R and search by filename.")


if __name__ == "__main__":
    os.chdir(ROOT)
    try:
        main(sys.argv[1:])
    except Exception:
        import traceback
        traceback.print_exc()
        raise SystemExit(1)
    finally:
        if len(sys.argv) == 1:
            input("Press Enter to close.")
