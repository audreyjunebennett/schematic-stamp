#!/usr/bin/env python3
"""
Remembers per-stamp results between runs so the gallery and web export only redo stamps whose files changed.

Each entry is keyed by name (usually the stamp folder) and stored with the size and modification time of the files it
was computed from; any change to those files, or a file appearing or disappearing, recomputes it. The cache lives in
<repo>/.cache and is safe to delete: the next run rebuilds it.
"""
from __future__ import annotations

import json
import os
from pathlib import Path
from typing import Callable, TypeVar

REPO = Path(__file__).resolve().parent.parent
CACHE_DIR = REPO / ".cache"
T = TypeVar("T")


def signature(files: list[Path]) -> list:
    sig = []
    for f in files:
        try:
            st = os.stat(f)
            sig.append([f.name, st.st_size, st.st_mtime_ns])
        except FileNotFoundError:
            sig.append([f.name, None, None])
    return sig


class StampCache:
    """Use as a context manager, or call save() when done."""

    def __init__(self, name: str, version: int = 1):
        self.path = CACHE_DIR / f"{name}.json"
        self.version = version
        self.entries: dict[str, dict] = {}
        self.hits = self.misses = 0
        self.dirty = False
        if self.path.is_file():
            try:
                data = json.loads(self.path.read_text(encoding="utf-8"))
                if data.get("version") == version:
                    self.entries = data.get("entries", {})
            except (OSError, ValueError):
                self.entries = {}

    def get(self, key: str, files: list[Path], compute: Callable[[], T]) -> T:
        sig = signature(files)
        entry = self.entries.get(key)
        if entry is not None and entry["sig"] == sig:
            self.hits += 1
            return entry["value"]
        self.misses += 1
        value = compute()
        self.entries[key] = {"sig": sig, "value": value}
        self.dirty = True
        return value

    def prune(self, keep: set[str]) -> None:
        """Drops entries for stamps that no longer exist (only call after a full run)."""
        gone = set(self.entries) - keep
        for key in gone:
            del self.entries[key]
        self.dirty = self.dirty or bool(gone)

    def save(self) -> None:
        if not self.dirty:
            return
        CACHE_DIR.mkdir(parents=True, exist_ok=True)
        tmp = self.path.with_suffix(".tmp")
        tmp.write_text(json.dumps({"version": self.version, "entries": self.entries}, separators=(",", ":")), encoding="utf-8")
        tmp.replace(self.path)
        self.dirty = False

    def summary(self) -> str:
        return f"{self.misses} recomputed, {self.hits} unchanged"

    def __enter__(self) -> "StampCache":
        return self

    def __exit__(self, *exc) -> None:
        self.save()
