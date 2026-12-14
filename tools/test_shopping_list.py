#!/usr/bin/env python3
"""Tests for library-backed shopping guide paths."""
from __future__ import annotations

import json
import tempfile
import unittest
from pathlib import Path

from shopping_list import (
    preview_href,
    stamp_name,
    stamp_rows,
    web_stamp_record,
    write_catalog_js,
    write_lists_html,
)


class ShoppingListTests(unittest.TestCase):
    def test_preview_href_is_relative_to_guides(self) -> None:
        with tempfile.TemporaryDirectory() as raw:
            root = Path(raw)
            guides = root / "guides"
            stamp = root / "library" / "boats" / "boats-bold-harvest-x254-z44"
            guides.mkdir()
            stamp.mkdir(parents=True)
            href = preview_href(guides, stamp)
            self.assertEqual(
                href,
                "../library/boats/boats-bold-harvest-x254-z44/preview_0.png",
            )
            self.assertEqual(
                preview_href(guides, stamp, 3),
                "../library/boats/boats-bold-harvest-x254-z44/preview_3.png",
            )

    def test_stamp_name_prefers_json(self) -> None:
        with tempfile.TemporaryDirectory() as raw:
            stamp = Path(raw) / "boats-bold-harvest-x254-z44"
            stamp.mkdir()
            (stamp / "stamp.json").write_text(
                json.dumps({"id": "boats-bold-harvest-x254-z44", "name": "Harvest Boat"}),
                encoding="utf-8",
            )
            self.assertEqual(stamp_name(stamp), "Harvest Boat")

    def test_stamp_rows_accepts_bare_list(self) -> None:
        with tempfile.TemporaryDirectory() as raw:
            stamp = Path(raw)
            (stamp / "materials.json").write_text(
                json.dumps([{"id": "minecraft:oak_planks", "count": 11, "name": "Oak Planks"}]),
                encoding="utf-8",
            )
            self.assertEqual(stamp_rows(stamp, Path("missing.jar")), [("Oak Planks", 11)])

    def test_lists_html_lists_categories(self) -> None:
        with tempfile.TemporaryDirectory() as raw:
            out = Path(raw) / "lists.html"
            write_lists_html(out, [("boats", 64), ("loads", 110)])
            text = out.read_text(encoding="utf-8")
            self.assertIn("href='boats.html'", text)
            self.assertIn("Loads", text)
            self.assertIn("(110)", text)
            self.assertIn("index.html", text)

    def test_catalog_js_splits_index_and_material_packs(self) -> None:
        with tempfile.TemporaryDirectory() as raw:
            out = Path(raw) / "catalog.js"
            write_catalog_js(
                out,
                ["boats"],
                [
                    {
                        "id": "boats-bold-harvest-x254-z44",
                        "category": "boats",
                        "name": "Harvest Boat",
                        "tags": ["boats"],
                        "size": "19×18×19",
                        "previews": [
                            "../library/boats/boats-bold-harvest-x254-z44/preview_0.png",
                            "../library/boats/boats-bold-harvest-x254-z44/preview_1.png",
                            "../library/boats/boats-bold-harvest-x254-z44/preview_2.png",
                            "../library/boats/boats-bold-harvest-x254-z44/preview_3.png",
                        ],
                        "schem": "../library/boats/boats-bold-harvest-x254-z44/schematic.schem",
                        "materials": [{"id": "minecraft:oak_planks", "name": "Oak Planks", "count": 11}],
                    }
                ],
            )
            text = out.read_text(encoding="utf-8")
            self.assertTrue(text.startswith("window.STAMP_CATALOG = "))
            self.assertIn("Harvest Boat", text)
            self.assertNotIn("Oak Planks", text)  # materials moved to the category pack
            self.assertNotIn("preview_3.png", text)  # derived from libraryBase in the page
            pack = (Path(raw) / "catalog" / "boats.js").read_text(encoding="utf-8")
            self.assertIn('["boats"]', pack)
            self.assertIn('"minecraft:oak_planks":"Oak Planks"', pack)
            self.assertIn('"boats-bold-harvest-x254-z44":[["minecraft:oak_planks",11]]', pack)

    def test_web_stamp_record_uses_library_urls(self) -> None:
        record = web_stamp_record(
            {
                "id": "boats-bold-harvest-x254-z44",
                "category": "boats",
                "name": "Harvest Boat",
                "previews": ["../library/boats/boats-bold-harvest-x254-z44/preview_0.png"],
                "schem": "../library/boats/boats-bold-harvest-x254-z44/schematic.schem",
            }
        )
        self.assertEqual(record["schem"], "/library/boats/boats-bold-harvest-x254-z44/schematic.schem")
        self.assertEqual(
            record["previews"][0],
            "/library/boats/boats-bold-harvest-x254-z44/preview_0.png",
        )



class ListViewDetailTests(unittest.TestCase):
    def test_summary_names_ports_then_first_sentence(self) -> None:
        import json, tempfile
        from shopping_list import stamp_summary
        with tempfile.TemporaryDirectory() as tmp:
            stamp = Path(tmp)
            (stamp / "stamp.json").write_text(json.dumps({
                "description": "Both inputs on lights the lamp. Second sentence is dropped.",
                "circuit": {"ports": [{"name": "A", "kind": "input"}, {"name": "B", "kind": "input"}, {"name": "Q", "kind": "output"}]},
            }), encoding="utf-8")
            self.assertEqual(stamp_summary(stamp), "A, B → Q · Both inputs on lights the lamp.")

    def test_details_only_in_the_web_index(self) -> None:
        from shopping_list import slim_record
        record = {"id": "x", "category": "boats", "name": "X", "size": "1×1×1", "summary": "s",
                  "materials": [{"name": "Oak Planks", "count": 9}, {"name": "Glass", "count": 2}]}
        self.assertNotIn("blocks", slim_record(record))
        detailed = slim_record(record, details=True)
        self.assertEqual((detailed["blocks"], detailed["main"], detailed["summary"]), (11, ["Oak Planks", "Glass"], "s"))

if __name__ == "__main__":
    unittest.main()
