"""One import or build at a time, whether it comes from the browser, the file picker or the watched folder."""
from __future__ import annotations

import time
from contextlib import contextmanager
from pathlib import Path

try:
    import msvcrt

    def _try_lock(handle) -> bool:
        try:
            msvcrt.locking(handle.fileno(), msvcrt.LK_NBLCK, 1)
            return True
        except OSError:
            return False
except ImportError:
    import fcntl

    def _try_lock(handle) -> bool:
        try:
            fcntl.flock(handle.fileno(), fcntl.LOCK_EX | fcntl.LOCK_NB)
            return True
        except OSError:
            return False


@contextmanager
def exclusive(path: Path, wait: bool = True):
    """Hold a lock on this file; yields False instead of waiting when wait is False and it is taken."""
    path.parent.mkdir(exist_ok=True)
    with path.open("a+b") as lock:
        lock.seek(0)
        while not _try_lock(lock):
            if not wait:
                yield False
                return
            time.sleep(0.5)
        yield True  # Closing the handle releases the lock.
