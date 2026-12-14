"""Poll the configured schematics folder while signed in. Never write to the source tree."""
import json
import logging
from logging.handlers import RotatingFileHandler
import os
from pathlib import Path
import subprocess
import sys
import time

import stamp_config
from stamp_lock import exclusive

ROOT = stamp_config.REPO
BUILD = ROOT / "build"
STATE = BUILD / "watch-state.json"
LOG = BUILD / "watch.log"
EXTENSIONS = {".schem", ".litematic", ".zip"}


def scan(folder):
    for base, dirs, names in os.walk(folder):
        dirs[:] = [d for d in dirs if not d.startswith(".") and
                   not (Path(base) / d).is_symlink() and not (Path(base) / d).is_junction()]
        for name in names:
            path = Path(base) / name
            if name.startswith((".", "~")) or path.suffix.lower() not in EXTENSIONS or path.is_symlink():
                continue
            try:
                stat = path.stat()
            except OSError:
                continue
            yield path, [stat.st_size, stat.st_mtime_ns]


def process(batch, category, done, retry):
    paths = list(batch)
    result = subprocess.run(
        [sys.executable, str(ROOT / "tools/add_stamps.py"), *map(str, paths)],
        cwd=ROOT, capture_output=True, encoding="utf8", errors="replace",
        env={**os.environ, "PYTHONUTF8": "1", "STAMP_CATEGORY": category, "STAMP_WATCH": "1"},
    )
    if result.returncode:
        if len(paths) > 1:
            for path in paths:
                process({path: batch[path]}, category, done, retry)
            return
        path = paths[0]
        attempt = retry.get(path, (0, 0))[0] + 1
        retry[path] = (attempt, time.monotonic() + (30 if attempt == 1 else 300 if attempt == 2 else 3600))
        logging.error("Could not import %s. %s", path.name, result.stderr[-700:])
        return
    for path, signature in batch.items():
        done[str(path)] = signature
        retry.pop(path, None)
    tmp = STATE.with_suffix(".tmp")
    tmp.write_text(json.dumps(done), encoding="utf8")
    tmp.replace(STATE)
    summary = next((line for line in result.stdout.splitlines() if line.startswith("Added ")), "")
    logging.info("%s %s %s", category, summary, [p.name for p in paths])


def watch(folder):
    try:
        done = json.loads(STATE.read_text(encoding="utf8"))
    except (OSError, ValueError):
        done = {}
    previous, retry = {}, {}
    logging.info("Watching %s", folder)
    while True:
        try:
            current = dict(scan(folder))
            groups = {"redstone": {}, "others": {}}
            for path, signature in current.items():
                if done.get(str(path)) == signature:
                    continue
                if previous.get(path) != signature:
                    retry.pop(path, None)
                    continue
                if retry.get(path, (0, 0))[1] > time.monotonic():
                    continue
                parts = path.relative_to(folder).parts[:-1]
                category = "redstone" if any(d.casefold() == "redstone" for d in parts) else "others"
                groups[category][path] = signature
            previous = current
            for category, entries in groups.items():
                items = list(entries.items())
                for i in range(0, len(items), 40):
                    process(dict(items[i:i+40]), category, done, retry)
        except Exception:
            logging.exception("Scan failed")
        time.sleep(5)


def main():
    BUILD.mkdir(exist_ok=True)
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(message)s",
                        handlers=[RotatingFileHandler(LOG, maxBytes=512000, backupCount=2, encoding="utf8")])
    folder = stamp_config._setting("STAMP_WATCH_FOLDER", "watchFolder")
    if folder:
        with exclusive(BUILD / "watch.lock", wait=False) as acquired:
            if acquired:
                watch(folder)
