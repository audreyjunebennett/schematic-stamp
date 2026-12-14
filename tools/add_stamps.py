"""Local file picker for Schematic Stamp's prebuilt Windows viewer."""
from pathlib import Path
import hashlib
import os
import shutil
import subprocess
import sys
import tempfile
import zipfile

from litematic_to_schem import convert, save_stamp, DEFAULT_JAR
from extract_library import write_stamp_files
from schem_io import load_schem

ROOT = Path(__file__).resolve().parents[1]
LIB = ROOT / "library" / "redstone"
DIST = ROOT / "web" / "dist"
FORMATS = {".schem", ".litematic"}


def files(path):
    if path.suffix.lower() == ".zip":
        with zipfile.ZipFile(path) as z:
            for entry in z.infolist():
                name = Path(entry.filename).name
                if Path(name).suffix.lower() in FORMATS and not name.startswith("._"):
                    yield Path(name), z.read(entry)
    elif path.suffix.lower() in FORMATS:
        yield path, path.read_bytes()


def add(name, data, prefix, temp):
    key = "local-" + hashlib.sha256(data).hexdigest()[:24]
    dest = LIB / key
    if dest.exists():
        return False
    src = temp / ("input" + name.suffix.lower())
    src.write_bytes(data)
    title = prefix + name.stem
    if src.suffix == ".litematic":
        root, meta = convert(src)
        save_stamp(root, dest, key, "redstone", DEFAULT_JAR, name=title, author=str(meta.get("Author", "")))
    else:
        load_schem(src)
        dest.mkdir(parents=True)
        shutil.copyfile(src, dest / "schematic.schem")
        write_stamp_files(dest, key, "redstone", DEFAULT_JAR, name=title)
    return True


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
    prefix = os.environ.get("STAMP_IMPORT_PREFIX", "")
    count = 0
    found = 0
    with tempfile.TemporaryDirectory() as tmp:
        for path in map(Path, paths):
            for name, data in files(path):
                found += 1
                count += add(name, data, prefix, Path(tmp))
    if not found:
        raise ValueError("No .litematic or Sponge v2 .schem files found.")
    print(f"Added {count}, already present {found-count}. Building the viewer...", flush=True)
    subprocess.run([sys.executable, "tools/stamp.py", "build"], cwd=ROOT, check=True,
                   env={**os.environ, "PYTHONUTF8": "1"})
    for src in [ROOT / "library", ROOT / "build/library"]:
        shutil.copytree(src, DIST / "library", dirs_exist_ok=True)
    public = ROOT / "web/public"
    shutil.copytree(public / "mc-assets", DIST / "mc-assets", dirs_exist_ok=True)
    shutil.copyfile(public / "catalog.json", DIST / "catalog.json")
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
