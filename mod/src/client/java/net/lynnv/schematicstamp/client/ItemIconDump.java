package net.lynnv.schematicstamp.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import net.lynnv.schematicstamp.domain.IconDumpLayout;
import net.lynnv.schematicstamp.domain.MaterialNeed;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import org.slf4j.Logger;

public final class ItemIconDump {
	private static final Logger LOGGER = LogUtils.getLogger();
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final int SETTLE_FRAMES = 4;
	private static final int CAPTURE_TIMEOUT_FRAMES = 120;

	private static DumpSession session;

	private ItemIconDump() {
	}

	public static boolean active() {
		return session != null;
	}

	public record View(List<String> ids, int page, int written, boolean busy, String status) {
	}

	public static View view() {
		return session == null ? null : new View(session.ids, session.page, session.written.size(), session.busy, session.status);
	}

	public static List<String> stampItemIds() {
		TreeSet<String> ids = new TreeSet<>();
		for (StampPackage stamp : SchematicStampClient.library().all()) {
			for (MaterialNeed need : stamp.materials) {
				if (need.id() != null && !need.id().isBlank()) {
					ids.add(need.id());
				}
			}
		}
		return new ArrayList<>(ids);
	}

	public static List<String> allItemIds() {
		TreeSet<String> ids = new TreeSet<>();
		for (Item item : BuiltInRegistries.ITEM) {
			if (item == Items.AIR) {
				continue;
			}
			Identifier id = BuiltInRegistries.ITEM.getKey(item);
			if (id != null) {
				ids.add(id.toString());
			}
		}
		return new ArrayList<>(ids);
	}

	public static void start(Minecraft client, List<String> itemIds) {
		if (itemIds.isEmpty()) {
			tell(client, "No items to dump.");
			return;
		}
		Path outDir = client.gameDirectory.toPath().resolve("schematic-stamp-icons");
		session = new DumpSession(itemIds, outDir);
		report(client, "Dumping " + itemIds.size() + " inventory icons. Leave this screen open — Esc is ignored.", true);
		client.gui.setScreen(new ItemIconDumpScreen());
	}

	public static void onFrameEnd(Minecraft client) {
		DumpSession current = session;
		if (current == null || !(client.gui.screen() instanceof ItemIconDumpScreen)) {
			return;
		}
		current.frames++;
		if (current.busy) {
			if (current.frames == 1 || current.frames % 20 == 0) {
				report(client, "Waiting for screenshot of page " + (current.page + 1) + " (" + current.frames + " frames)…", false);
			}
			if (current.frames > CAPTURE_TIMEOUT_FRAMES) {
				finish(client, "Icon dump timed out waiting for a screenshot. Disable shaders and run /stampicons again.");
			}
			return;
		}
		if (current.frames < SETTLE_FRAMES) {
			report(client, "Drawing page " + (current.page + 1) + " (" + current.written.size() + "/" + current.ids.size() + ")…", false);
			return;
		}
		current.busy = true;
		current.frames = 0;
		report(client, "Capturing page " + (current.page + 1) + "…", true);
		client.execute(() -> capture(client, current));
	}

	private static void capture(Minecraft client, DumpSession current) {
		if (session != current || !(client.gui.screen() instanceof ItemIconDumpScreen)) {
			return;
		}
		report(client, "Reading framebuffer for page " + (current.page + 1) + "…", false);
		try {
			Screenshot.takeScreenshot(client.gameRenderer.mainRenderTarget(), image -> {
				try {
					writePage(client, current, image);
				} catch (Exception e) {
					LOGGER.error("Item icon dump failed", e);
					finish(client, "Icon dump failed: " + e.getMessage());
				} finally {
					image.close();
				}
			});
		} catch (Exception e) {
			LOGGER.error("takeScreenshot failed", e);
			finish(client, "Icon dump failed: " + e.getMessage());
		}
	}

	private static void writePage(Minecraft client, DumpSession current, NativeImage image) throws IOException {
		int scale = Math.max(1, client.getWindow().getGuiScale());
		IconDumpLayout.Page page = IconDumpLayout.page(
				client.getWindow().getGuiScaledWidth(),
				client.getWindow().getGuiScaledHeight()
		);
		int start = current.page * page.pageSize();
		int end = Math.min(current.ids.size(), start + page.pageSize());
		Files.createDirectories(current.outDir);
		int totalOnPage = end - start;
		for (int i = start; i < end; i++) {
			String itemId = current.ids.get(i);
			IconDumpLayout.Cell cell = IconDumpLayout.cell(i - start, page.cols(), scale);
			writeIcon(image, cell, current.outDir.resolve(IconDumpLayout.relativePath(itemId)));
			current.written.put(itemId, IconDumpLayout.relativePath(itemId));
			int doneOnPage = i - start + 1;
			if (doneOnPage == 1 || doneOnPage == totalOnPage || doneOnPage % 50 == 0) {
				report(client, "Writing page " + (current.page + 1) + " icons " + doneOnPage + "/" + totalOnPage + " (" + current.written.size() + "/" + current.ids.size() + ")", false);
			}
		}
		if (end >= current.ids.size()) {
			writeManifest(current);
			finish(client, "Wrote " + current.written.size() + " icons to " + current.outDir.toAbsolutePath());
			return;
		}
		report(client, "Page " + (current.page + 1) + " saved (" + current.written.size() + "/" + current.ids.size() + ")", true);
		current.page++;
		current.frames = 0;
		current.busy = false;
	}

	private static void writeIcon(NativeImage source, IconDumpLayout.Cell cell, Path path) throws IOException {
		int size = cell.fbSize();
		int maxX = Math.min(source.getWidth(), cell.fbX() + size);
		int maxY = Math.min(source.getHeight(), cell.fbY() + size);
		int w = Math.max(1, maxX - cell.fbX());
		int h = Math.max(1, maxY - cell.fbY());
		try (NativeImage crop = new NativeImage(w, h, true)) {
			source.copyRect(crop, cell.fbX(), cell.fbY(), 0, 0, w, h, false, false);
			for (int y = 0; y < h; y++) {
				for (int x = 0; x < w; x++) {
					crop.setPixel(x, y, IconDumpLayout.keyMagenta(crop.getPixel(x, y)));
				}
			}
			Files.createDirectories(path.getParent());
			crop.writeToFile(path);
		}
	}

	private static void writeManifest(DumpSession current) throws IOException {
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("cell", IconDumpLayout.CELL);
		payload.put("count", current.written.size());
		payload.put("icons", current.written);
		Files.writeString(current.outDir.resolve("manifest.json"), GSON.toJson(payload));
	}

	private static void finish(Minecraft client, String message) {
		session = null;
		if (client.gui.screen() instanceof ItemIconDumpScreen) {
			client.gui.setScreen(null);
		}
		tell(client, message);
		LOGGER.info(message);
	}

	private static void report(Minecraft client, String message, boolean chat) {
		if (session != null) {
			session.status = message;
		}
		LOGGER.info("[stampicons] {}", message);
		if (client.player != null) {
			client.player.sendOverlayMessage(Component.literal(message));
			if (chat) {
				client.player.sendSystemMessage(Component.literal(message));
			}
		}
	}

	private static void tell(Minecraft client, String message) {
		report(client, message, true);
	}

	private static final class DumpSession {
		private final List<String> ids;
		private final Path outDir;
		private final Map<String, String> written = new LinkedHashMap<>();
		private int page;
		private int frames;
		private boolean busy;
		private String status = "Starting…";

		private DumpSession(List<String> ids, Path outDir) {
			this.ids = List.copyOf(ids);
			this.outDir = outDir;
		}
	}
}
