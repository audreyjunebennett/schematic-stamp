package net.lynnv.schematicstamp.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import net.lynnv.schematicstamp.SchematicStamp;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;

public final class PreviewTextures {
	public record Sprite(Identifier id, int texW, int texH, int cropX, int cropY, int cropW, int cropH) {
	}

	private static final Logger LOGGER = LogUtils.getLogger();
	private static final int SKY_TOLERANCE = 18;
	private final Map<String, Sprite> loaded = new HashMap<>();

	public Sprite get(Path png, String key) {
		Sprite existing = loaded.get(key);
		if (existing != null) {
			return existing;
		}
		if (png == null || !Files.isRegularFile(png)) {
			return null;
		}
		try (InputStream in = Files.newInputStream(png)) {
			NativeImage image = NativeImage.read(in);
			int[] crop = contentCrop(image);
			DynamicTexture texture = new DynamicTexture(() -> "stamp-preview-" + key, image);
			Identifier id = Identifier.fromNamespaceAndPath(SchematicStamp.MOD_ID, "preview/" + sanitize(key));
			Minecraft.getInstance().getTextureManager().register(id, texture);
			Sprite sprite = new Sprite(id, image.getWidth(), image.getHeight(), crop[0], crop[1], crop[2], crop[3]);
			loaded.put(key, sprite);
			return sprite;
		} catch (Exception e) {
			LOGGER.warn("Failed to load stamp preview {}", png, e);
			return null;
		}
	}

	public void release() {
		Minecraft client = Minecraft.getInstance();
		for (Sprite sprite : loaded.values()) {
			client.getTextureManager().release(sprite.id);
		}
		loaded.clear();
	}

	static int[] contentCrop(NativeImage image) {
		int width = image.getWidth();
		int height = image.getHeight();
		int sky = image.getPixel(0, 0);
		int minX = width;
		int minY = height;
		int maxX = -1;
		int maxY = -1;
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) {
				if (nearSky(image.getPixel(x, y), sky)) {
					continue;
				}
				if (x < minX) {
					minX = x;
				}
				if (y < minY) {
					minY = y;
				}
				if (x > maxX) {
					maxX = x;
				}
				if (y > maxY) {
					maxY = y;
				}
			}
		}
		if (maxX < 0) {
			return new int[] {0, 0, width, height};
		}
		int pad = Math.max(4, Math.max(width, height) / 32);
		minX = Math.max(0, minX - pad);
		minY = Math.max(0, minY - pad);
		maxX = Math.min(width - 1, maxX + pad);
		maxY = Math.min(height - 1, maxY + pad);
		int cropW = maxX - minX + 1;
		int cropH = maxY - minY + 1;
		int side = Math.min(Math.max(cropW, cropH), Math.min(width, height));
		int centerX = minX + cropW / 2;
		int centerY = minY + cropH / 2;
		int x0 = Math.max(0, Math.min(width - side, centerX - side / 2));
		int y0 = Math.max(0, Math.min(height - side, centerY - side / 2));
		return new int[] {x0, y0, side, side};
	}

	private static boolean nearSky(int pixel, int sky) {
		int d0 = Math.abs((pixel & 0xFF) - (sky & 0xFF));
		int d1 = Math.abs(((pixel >> 8) & 0xFF) - ((sky >> 8) & 0xFF));
		int d2 = Math.abs(((pixel >> 16) & 0xFF) - ((sky >> 16) & 0xFF));
		return d0 <= SKY_TOLERANCE && d1 <= SKY_TOLERANCE && d2 <= SKY_TOLERANCE;
	}

	private static String sanitize(String key) {
		return key.toLowerCase().replaceAll("[^a-z0-9/._-]", "_");
	}
}
