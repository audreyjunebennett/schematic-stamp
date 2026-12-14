# Local schematic imports

Build the viewer using the README setup. Run `python tools/open_viewer.py` with the same Python environment used to build the assets. This opens the built viewer at http://127.0.0.1:5187. The import button uses this local server.

- Use **Add schematics** in the viewer to select schematic files or ZIP archives.
- Run `python tools/add_stamps.py` without arguments to open the desktop picker if Tk is installed.
- To watch a folder, add `"watchFolder": "/path/to/schematics"` to your local `stamp.config.json` or set `STAMP_WATCH_FOLDER`. Restart the local viewer after changing the setting.

Imports rebuild the local catalog and assets. Keep generated assets and local configuration out of Git.
