package net.lynnv.schematicstamp.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.lynnv.schematicstamp.domain.InventoryMath;
import net.lynnv.schematicstamp.domain.MaterialNeed;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

public final class StampHud {
	public record HitBox(int x, int y, int w, int h, Runnable action) {
		public boolean contains(int mx, int my) {
			return mx >= x && my >= y && mx < x + w && my < y + h;
		}
	}

	private static final List<HitBox> BUTTONS = new ArrayList<>();
	private static boolean wasLeftDown;

	private StampHud() {
	}

	public static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		BUTTONS.clear();
		Minecraft client = Minecraft.getInstance();
		GhostController ghost = SchematicStampClient.ghost();
		StampConfig config = SchematicStampClient.config();
		if (client.player == null || !ghost.active()) {
			return;
		}
		Font font = client.font;
		int width = graphics.guiWidth();
		int height = graphics.guiHeight();
		int y = height - 42;
		int x = width / 2 - 160;
		addButton(graphics, font, x, y, 40, 16, "Cancel", () -> {
			ghost.cancel();
			SchematicStampClient.persistHologram(client);
		});
		x += 42;
		addButton(graphics, font, x, y, 40, 16, ghost.mode() == GhostController.Mode.LOCKED ? "Unlock" : "Lock", () -> {
			ghost.toggleLock();
			SchematicStampClient.persistHologram(client);
		});
		x += 42;
		addButton(graphics, font, x, y, 36, 16, config.verifierOn ? "Tint" : "Ghost", () -> {
			config.verifierOn = !config.verifierOn;
			config.save(client);
		});
		x += 38;
		addButton(graphics, font, x, y, 16, 16, "U", () -> ghost.nudge(client, 1, 0));
		x += 18;
		addButton(graphics, font, x, y, 16, 16, "D", () -> ghost.nudge(client, -1, 0));
		x += 18;
		addButton(graphics, font, x, y, 16, 16, "C", () -> ghost.nudge(client, 0, 1));
		x += 18;
		addButton(graphics, font, x, y, 16, 16, "A", () -> ghost.nudge(client, 0, -1));
		x += 20;
		addButton(graphics, font, x, y, 16, 16, "<", () -> ghost.rotate(-1));
		x += 18;
		addButton(graphics, font, x, y, 16, 16, ">", () -> ghost.rotate(1));
		x += 22;
		addButton(graphics, font, x, y, 22, 16, "Lo", () -> setAlpha(client, config, 0));
		x += 24;
		addButton(graphics, font, x, y, 22, 16, "Mid", () -> setAlpha(client, config, 1));
		x += 24;
		addButton(graphics, font, x, y, 22, 16, "Hi", () -> setAlpha(client, config, 2));

		if (!ghost.lookedBlockName().isEmpty()) {
			graphics.centeredText(font, Component.literal(ghost.lookedBlockName()), width / 2, height / 2 + 12, 0xFFFFFFFF);
		}

		drawMaterials(graphics, font, client, ghost, config, width, height);
	}

	public static void tickClicks(Minecraft client) {
		if (client.gui.screen() != null || !SchematicStampClient.ghost().active()) {
			wasLeftDown = false;
			return;
		}
		boolean down = client.mouseHandler.isLeftPressed();
		if (down && !wasLeftDown) {
			int mx = (int) client.mouseHandler.getScaledXPos(client.getWindow());
			int my = (int) client.mouseHandler.getScaledYPos(client.getWindow());
			for (HitBox box : BUTTONS) {
				if (box.contains(mx, my)) {
					box.action().run();
					break;
				}
			}
		}
		wasLeftDown = down;
	}

	private static void setAlpha(Minecraft client, StampConfig config, int preset) {
		config.alphaPreset = preset;
		config.save(client);
	}

	private static void addButton(GuiGraphicsExtractor graphics, Font font, int x, int y, int w, int h, String label, Runnable action) {
		graphics.fill(x, y, x + w, y + h, 0xAA202428);
		graphics.outline(x, y, x + w, y + h, 0xFFD0C8B0);
		graphics.centeredText(font, Component.literal(label), x + w / 2, y + 4, 0xFFECE6D8);
		BUTTONS.add(new HitBox(x, y, w, h, action));
	}

	private static void drawMaterials(
			GuiGraphicsExtractor graphics,
			Font font,
			Minecraft client,
			GhostController ghost,
			StampConfig config,
			int width,
			int height
	) {
		StampPackage stamp = ghost.stamp();
		if (stamp == null || stamp.materials.isEmpty() || client.player == null) {
			return;
		}
		Map<String, Integer> placed = ghost.placedCounts(client.level);
		Map<String, Integer> inventory = PlayerInventories.carriedCounts(client.player);
		int count = Math.min(12, stamp.materials.size());
		int startX = width / 2 - count * 20 / 2;
		int y = height - 64;
		for (int i = 0; i < count; i++) {
			MaterialNeed need = stamp.materials.get(i);
			int x = startX + i * 20;
			Item item = itemFromId(need.id());
			if (item != null) {
				graphics.item(new ItemStack(item), x, y);
			}
			int done = placed.getOrDefault(need.id(), 0);
			int have = inventory.getOrDefault(need.id(), 0);
			boolean shortOn = InventoryMath.isShort(need.count(), done, have);
			if (shortOn) {
				graphics.fill(x, y, x + 16, y + 16, 0x66FF2020);
			}
			graphics.text(font, done + "/" + need.count(), x, y + 16, shortOn ? 0xFFFF6666 : 0xFFFFFFFF, true);
		}
	}

	private static Item itemFromId(String id) {
		Identifier identifier = Identifier.tryParse(id);
		if (identifier == null) {
			return null;
		}
		return BuiltInRegistries.ITEM.getValue(identifier);
	}
}
