"""Serialize browser, picker and watched-folder builds on Windows."""
from contextlib import contextmanager
import msvcrt
import time


@contextmanager
def exclusive(path, wait=True):
    path.parent.mkdir(exist_ok=True)
    with path.open("a+b") as lock:
        lock.seek(0)
        while True:
            try:
                msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
                break
            except OSError:
                if not wait:
                    yield False
                    return
                time.sleep(0.5)
        yield True  # Closing the handle also releases the lock.
