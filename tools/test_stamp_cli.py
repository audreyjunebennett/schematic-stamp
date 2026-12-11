"""Tests for stamp_config and the stamp command's source handling."""
from __future__ import annotations

import json
import os
import tempfile
import unittest
from pathlib import Path
from unittest import mock

import stamp
import stamp_config


class StampConfigTests(unittest.TestCase):
    def test_environment_overrides_config(self) -> None:
        with mock.patch.dict(os.environ, {"STAMP_MC_JAR": "/games/client.jar", "STAMP_GAME_PROFILE": "/games/profile"}):
            self.assertEqual(stamp_config.minecraft_jar(), Path("/games/client.jar"))
            self.assertEqual(stamp_config.profile_dir("mods"), Path("/games/profile/mods"))

    def test_no_profile_means_no_profile_dir(self) -> None:
        with mock.patch.dict(os.environ, {}, clear=False), mock.patch.object(stamp_config, "load", return_value={}):
            os.environ.pop("STAMP_GAME_PROFILE", None)
            self.assertIsNone(stamp_config.profile_dir("mods"))


class SourceTests(unittest.TestCase):
    def test_manifest_entries_are_complete(self) -> None:
        formats = {"schem-folders", "world", "litematic", "legacy-schematic", "structure-nbt", "cubiq", "layout"}
        ids = set()
        for source in stamp.load_sources():
            self.assertNotIn(source["id"], ids)
            ids.add(source["id"])
            self.assertIn(source["format"], formats, source["id"])
            self.assertTrue(source.get("folder"), source["id"])
            if source["format"] in {"litematic", "legacy-schematic", "structure-nbt"}:
                self.assertTrue(source.get("items"), f"{source['id']} lists its files under items")

    def test_imported_by_items_or_category(self) -> None:
        with tempfile.TemporaryDirectory() as tmp, mock.patch.object(stamp, "LIBRARY", Path(tmp)):
            lib = Path(tmp)
            items = {"id": "x", "category": "redstone", "items": [{"id": "redstone-a"}, {"id": "redstone-b"}]}
            world = {"id": "y", "category": "boats"}
            self.assertFalse(stamp.imported(items))
            self.assertFalse(stamp.imported(world))
            for stamp_id in ("redstone-a", "redstone-b"):
                (lib / "redstone" / stamp_id).mkdir(parents=True)
                (lib / "redstone" / stamp_id / "schematic.schem").write_bytes(b"")
            (lib / "boats" / "boats-1").mkdir(parents=True)
            (lib / "boats" / "boats-1" / "schematic.schem").write_bytes(b"")
            self.assertTrue(stamp.imported(items))
            self.assertTrue(stamp.imported(world))
            self.assertFalse(stamp.imported({"id": "z", "category": "redstone", "marker": "redstone/redstone-c"}))

    def test_config_can_point_a_source_elsewhere(self) -> None:
        with mock.patch.object(stamp_config, "load", return_value={"sources": {"pack": "/elsewhere/pack"}}):
            self.assertEqual(stamp.source_folder({"id": "pack", "folder": "pack"}), Path("/elsewhere/pack"))
            self.assertEqual(stamp.source_folder({"id": "other", "folder": "other"}), stamp.IMPORT / "other")


if __name__ == "__main__":
    unittest.main()
