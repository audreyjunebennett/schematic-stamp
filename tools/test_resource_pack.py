"""Exercise pack precedence without redistributing game or pack assets."""
import io
import tempfile
import unittest
import zipfile
from pathlib import Path

from PIL import Image

from mc_block_models import MinecraftAssets


class ResourcePackTests(unittest.TestCase):
    def test_local_overlay(self):
        with tempfile.TemporaryDirectory() as folder:
            jar = Path(folder) / "client.jar"
            pack = Path(folder) / "pack.zip"
            root = "assets/minecraft/"
            for path, color in [(jar, "blue"), (pack, "red")]:
                with zipfile.ZipFile(path, "w") as z:
                    image = io.BytesIO()
                    Image.new("RGBA", (16, 16), color).save(image, "PNG")
                    z.writestr(root + "textures/block/test.png", image.getvalue())
                    if path == jar:
                        z.writestr(root + "models/block/base.json", '{"textures":{"top":"block/test"}}')
                        z.writestr(root + "blockstates/target.json", '{"variants":{"":{"model":"block/base"}}}')
                    else:
                        z.writestr(root + "models/block/custom.json", '{"parent":"block/base"}')
                        z.writestr(root + "blockstates/target.json", '{"variants":{"power=0":{"model":"block/custom"}}}')
            for overlay, model, pixel in [(None, "block/base", (0, 0, 255, 255)), (pack, "block/custom", (255, 0, 0, 255))]:
                assets = MinecraftAssets(jar, overlay)
                try:
                    self.assertEqual(assets.models_for_state("minecraft:target")[0]["model"], model)
                    self.assertEqual(assets.resolve_model(model)["textures"]["top"], "block/test")
                    self.assertEqual(assets.load_texture("block/test").getpixel((0, 0)), pixel)
                finally:
                    assets.close()
