"""Open the built stamp book locally. Only the generated web/dist tree is served."""
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.request import urlopen
import sys
import json
import os
import subprocess
import tempfile
import threading
import zipfile
import io
import webbrowser

ROOT = Path(__file__).resolve().parents[1] / "web" / "dist"
HOST = ("127.0.0.1", 5187)
URL = "http://%s:%d/" % HOST


IMPORT_LOCK = threading.Lock()


def import_files(data, category):
    with tempfile.TemporaryDirectory() as folder, zipfile.ZipFile(io.BytesIO(data)) as batch:
        paths = []
        if len(batch.infolist()) > 100 or sum(i.file_size for i in batch.infolist()) > 128 * 1024**2:
            raise ValueError("Select at most 100 files and 128 MiB per batch.")
        for index, entry in enumerate(batch.infolist()):
            # Never extract user paths. Each selected file gets a separate directory.
            name = Path(entry.filename).name
            path = Path(folder) / str(index) / name
            if ":" in name or getattr(os.path, "isreserved", lambda _: False)(name) or path.suffix.lower() not in {".zip", ".schem", ".litematic"}:
                raise ValueError("Choose .litematic, Sponge v2 .schem or ZIP files.")
            path.parent.mkdir()
            path.write_bytes(batch.read(entry))
            paths.append(str(path))
        if not paths:
            raise ValueError("No files selected.")
        result = Path(folder) / "result.json"
        proc = subprocess.run([sys.executable, str(ROOT.parents[1] / "tools/add_stamps.py"), *paths],
                              env={**os.environ, "STAMP_CATEGORY": category, "STAMP_RESULT": str(result),
                                   "PYTHONUTF8": "1"}, capture_output=True, encoding="utf8", errors="replace")
        if proc.returncode:
            log = ROOT.parents[1] / "build/import-error.log"
            log.write_text(proc.stdout + proc.stderr, encoding="utf8")
            raise ValueError("Import failed. Check the format and build/import-error.log.")
        return result.read_bytes()


class Viewer(SimpleHTTPRequestHandler):
    def __init__(self, *args, **kwargs):
        super().__init__(*args, directory=str(ROOT), **kwargs)

    def do_POST(self):
        origin = URL.rstrip("/")
        if (self.headers.get("Origin") != origin or self.headers.get("Host") != "%s:%d" % self.server.server_address
                or self.headers.get("X-Stamp-Import") != "1"):
            return self.send_error(403)
        if self.path not in ("/import/redstone", "/import/others"):
            return self.send_error(404)
        if not IMPORT_LOCK.acquire(False):
            return self.send_error(409)
        try:
            size = int(self.headers.get("Content-Length", 0))
            if not 0 < size <= 129 * 1024**2:
                return self.send_error(413)
            result = import_files(self.rfile.read(size), self.path.split("/")[-1])
            self.send_response(200)
        except (ValueError, OSError, zipfile.BadZipFile) as error:
            result = json.dumps({"error": str(error)}).encode()
            self.send_response(400)
        finally:
            IMPORT_LOCK.release()
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(result)))
        self.end_headers()
        self.wfile.write(result)

    def log_message(self, *args):
        pass

    def end_headers(self):
        self.send_header("Cache-Control", "no-cache")
        super().end_headers()


if __name__ == "__main__":
    from watch_stamps import main as watch_folder
    page = URL + (sys.argv[1] if len(sys.argv) > 1 else "")
    try:
        server = ThreadingHTTPServer(HOST, Viewer)
    except OSError:
        with urlopen(URL + "catalog.json", timeout=3) as res:
            if res.read() != (ROOT / "catalog.json").read_bytes():
                raise RuntimeError("Another app is using port 5187")
        if '--headless' not in sys.argv:
            webbrowser.open(page)
            watch_folder()  # First launch alongside a pre-watcher server.
    else:
        if "--headless" not in sys.argv:
            webbrowser.open(page)
        threading.Thread(target=watch_folder, daemon=True).start()
        server.serve_forever()
