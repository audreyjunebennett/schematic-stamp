package net.lynnv.schematicstamp.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.lynnv.schematicstamp.SchematicStamp;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

public class SchematicStampClient implements ClientModInitializer {
	public static final KeyMapping.Category STAMP_CATEGORY = KeyMapping.Category.register(
			Identifier.fromNamespaceAndPath(SchematicStamp.MOD_ID, "stamp")
	);

	public static KeyMapping openBookKey;
	public static KeyMapping cancelKey;
	public static KeyMapping lockKey;

	private static StampConfig config;
	private static final StampLibrary library = new StampLibrary();
	private static final GhostController ghost = new GhostController();
	private static final StampSmoke smoke = StampSmoke.ENABLED ? new StampSmoke() : null;

	public static StampConfig config() {
		return config;
	}

	public static StampLibrary library() {
		return library;
	}

	public static GhostController ghost() {
		return ghost;
	}

	@Override
	public void onInitializeClient() {
		openBookKey = KeyMappingHelper.registerKeyMapping(
				new KeyMapping(
						"key.schematic-stamp.open_book",
						InputConstants.Type.KEYBOARD,
						InputConstants.UNKNOWN.getValue(),
						STAMP_CATEGORY
				)
		);
		cancelKey = KeyMappingHelper.registerKeyMapping(
				new KeyMapping(
						"key.schematic-stamp.cancel",
						InputConstants.Type.KEYBOARD,
						InputConstants.UNKNOWN.getValue(),
						STAMP_CATEGORY
				)
		);
		lockKey = KeyMappingHelper.registerKeyMapping(
				new KeyMapping(
						"key.schematic-stamp.lock",
						InputConstants.Type.KEYBOARD,
						InputConstants.KEY_RBRACKET,
						STAMP_CATEGORY
				)
		);

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (config == null) {
				config = StampConfig.load(client);
				library.reload(client, config);
			}
			while (openBookKey.consumeClick()) {
				if (client.player != null) {
					library.reload(client, config);
					client.gui.setScreen(new StampBookScreen(config));
				}
			}
			while (cancelKey.consumeClick()) {
				ghost.cancel();
				persistHologram(client);
			}
			while (lockKey.consumeClick()) {
				if (ghost.active()) {
					ghost.toggleLock();
					persistHologram(client);
				}
			}
			ghost.tick(client, config);
			StampHud.tickClicks(client);
			if (smoke != null) {
				smoke.tick(client);
			}
		});

		ClientCommandRegistrationCallback.EVENT.register((dispatcher, buildContext) -> {
			dispatcher.register(ClientCommands.literal("stampicons")
					.executes(context -> {
						ItemIconDump.start(Minecraft.getInstance(), ItemIconDump.stampItemIds());
						return 1;
					})
					.then(ClientCommands.literal("all").executes(context -> {
						ItemIconDump.start(Minecraft.getInstance(), ItemIconDump.allItemIds());
						return 1;
					})));
		});

		HudElementRegistry.addLast(
				Identifier.fromNamespaceAndPath(SchematicStamp.MOD_ID, "stamp_hud"),
				StampHud::extract
		);

		LevelRenderEvents.COLLECT_SUBMITS.register(context -> GhostRenderer.submit(context, ghost, config == null ? new StampConfig() : config));
	}

	public static void persistHologram(Minecraft client) {
		if (config == null || client.level == null) {
			return;
		}
		String key = GhostController.worldKey(client);
		if (key.isEmpty()) {
			return;
		}
		StampConfig.HologramSave save = ghost.toSave();
		if (save == null) {
			config.holograms.remove(key);
		} else {
			config.holograms.put(key, save);
		}
		config.save(client);
	}
}
