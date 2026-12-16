import io
import tempfile
import unittest
import zipfile
from pathlib import Path

from PIL import Image

from mc_block_models import MinecraftAssets
from render_ingame_preview import pack_atlas


class PackResolutionTests(unittest.TestCase):
    def test_one_pixel_detail_and_vanilla_fallback(self):
        with tempfile.TemporaryDirectory() as tmp:
            jar, pack = Path(tmp) / "client.jar", Path(tmp) / "pack.zip"
            for file, name, size in [(jar, "base", 16), (pack, "detail", 32)]:
                tile = Image.new("RGBA", (size, size), "black")
                tile.putpixel((0, 0), (255, 0, 0, 255))
                buf = io.BytesIO()
                tile.save(buf, "PNG")
                with zipfile.ZipFile(file, "w") as z:
                    z.writestr(f"assets/minecraft/textures/block/{name}.png", buf.getvalue())
            assets = MinecraftAssets(jar, pack)
            try:
                atlas, uv = pack_atlas(["block/base", "block/detail"], assets)
                # Two 32px sprites, each inside a 1px border that repeats its edge.
                self.assertEqual(atlas.size, (68, 34))
                self.assertEqual(uv["block/detail"], (35 / 68, 1 / 34, 67 / 68, 33 / 34))
                # The 16px vanilla red pixel doubles; the pack's stays one pixel; borders copy the edge.
                self.assertEqual([atlas.getpixel((x, 1))[0] for x in (0, 1, 2, 3, 34, 35, 36)], [255, 255, 255, 0, 255, 255, 0])
            finally:
                assets.close()
