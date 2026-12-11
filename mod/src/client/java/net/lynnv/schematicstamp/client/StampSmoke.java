package net.lynnv.schematicstamp.client;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * In-game check, run with {@code gradlew runClient -Psmoke}: makes a flat creative world, ghosts a stamp,
 * locks and rotates it, builds it through the integrated server, opens the stamp book, takes screenshots
 * into the run folder and logs "STAMP SMOKE PASSED" or "STAMP SMOKE FAILED", then quits.
 */
final class StampSmoke {
	private static final Logger LOG = LogUtils.getLogger();
	static final boolean ENABLED = Boolean.getBoolean("schematicstamp.smoke");
	private static final String STAMP = System.getProperty("schematicstamp.smokeStamp", "redstone-and-gate");

	private int stage;
	private int ticks;
	private int waitUntil;
	private final List<String> failures = new ArrayList<>();

	void tick(Minecraft client) {
		if (stage < 0) {
			return;
		}
		ticks++;
		try {
			if (ticks > 6000) {
				throw new IllegalStateException("timed out at stage " + stage);
			}
			if (stage == 0 && ticks > 80 && client.gui.overlay() == null && client.level == null) {
				CreateWorldScreen.openFresh(client, () -> client.gui.setScreen(new TitleScreen()));
				stage = 1;
			} else if (stage == 1 && client.gui.screen() instanceof CreateWorldScreen screen) {
				screen.getUiState().setName("Schematic Stamp Smoke");
				screen.getUiState().setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
				screen.getUiState().getNormalPresetList().stream()
						.filter(entry -> entry.preset().is(WorldPresets.FLAT))
						.findFirst().ifPresent(screen.getUiState()::setWorldType);
				var create = CreateWorldScreen.class.getDeclaredMethod("onCreate");
				create.setAccessible(true);
				create.invoke(screen);
				stage = 2;
				waitUntil = Integer.MAX_VALUE;
			} else if (stage >= 2 && client.level != null && client.player != null && client.getSingleplayerServer() != null) {
				if (waitUntil == Integer.MAX_VALUE) {
					waitUntil = ticks + 100;
				}
				if (ticks >= waitUntil) {
					inWorld(client);
				}
			}
		} catch (Exception e) {
			LOG.error("STAMP SMOKE FAILED at stage " + stage, e);
			stage = -1;
			client.stop();
		}
	}

	private void inWorld(Minecraft client) {
		GhostController ghost = SchematicStampClient.ghost();
		StampLibrary library = SchematicStampClient.library();
		switch (stage) {
			case 2 -> {
				library.reload(client, SchematicStampClient.config());
				check(!library.all().isEmpty(), "library has stamps (" + library.all().size() + ")");
				StampPackage stamp = library.byId(STAMP);
				check(stamp != null, "stamp " + STAMP + " is in the library");
				if (stamp == null) {
					finish(client);
					return;
				}
				client.player.setXRot(55f);
				client.player.setYRot(0f);
				try {
					ghost.startFollow(stamp);
				} catch (Exception e) {
					check(false, "ghost loads: " + e);
				}
				next(40);
			}
			case 3 -> {
				check(ghost.active() && ghost.visible(), "ghost follows the look");
				check(ghost.lookAt() != null, "ghost has a target block");
				shot(client, "stamp-smoke-1-follow");
				ghost.toggleLock();
				check(ghost.mode() == GhostController.Mode.LOCKED, "] locks the ghost");
				SchematicStampClient.persistHologram(client);
				next(20);
			}
			case 4 -> {
				int before = ghost.rotation();
				ghost.rotate(1);
				check(ghost.rotation() != before, "rotation turns the ghost");
				shot(client, "stamp-smoke-2-locked-rotated");
				buildThroughServer(client, ghost);
				next(60);
			}
			case 5 -> {
				Map<String, Integer> placed = ghost.placedCounts(client.level);
				int total = ghost.loaded().cells().size();
				int done = placed.values().stream().mapToInt(Integer::intValue).sum();
				LOG.info("Stamp smoke: {} of {} blocks match after building", done, total);
				check(done * 10 >= total * 9, "built blocks are counted (" + done + " of " + total + ")");
				shot(client, "stamp-smoke-3-built");
				client.gui.setScreen(new StampBookScreen(SchematicStampClient.config()));
				next(40);
			}
			case 6 -> {
				check(client.gui.screen() instanceof StampBookScreen, "stamp book opens");
				check(client.gui.screen() instanceof StampBookScreen book && book.visibleCount() > 0, "stamp book shows stamps");
				shot(client, "stamp-smoke-4-book");
				client.gui.setScreen(null);
				ghost.cancel();
				SchematicStampClient.persistHologram(client);
				check(!ghost.active(), "cancel clears the ghost");
				next(20);
			}
			default -> finish(client);
		}
	}

	private void buildThroughServer(Minecraft client, GhostController ghost) {
		var server = client.getSingleplayerServer();
		List<Map.Entry<BlockPos, net.minecraft.world.level.block.state.BlockState>> cells = new ArrayList<>();
		for (SchemLoader.Cell cell : ghost.loaded().cells()) {
			BlockPos pos = ghost.worldPos(cell);
			if (pos != null) {
				cells.add(Map.entry(pos.immutable(), cell.state()));
			}
		}
		server.execute(() -> {
			var level = server.overworld();
			for (var cell : cells) {
				level.setBlock(cell.getKey(), cell.getValue(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
			}
		});
	}

	private void next(int wait) {
		stage++;
		waitUntil = ticks + wait;
	}

	private void check(boolean ok, String what) {
		LOG.info("Stamp smoke {}: {}", ok ? "ok  " : "FAIL", what);
		if (!ok) {
			failures.add(what);
		}
	}

	private void shot(Minecraft client, String name) {
		Screenshot.grab(client.gameDirectory, name + ".png", client.gameRenderer.mainRenderTarget(), 1,
				message -> LOG.info("Screenshot: {}", message.getString()));
	}

	private void finish(Minecraft client) {
		if (failures.isEmpty()) {
			LOG.info("STAMP SMOKE PASSED");
		} else {
			LOG.error("STAMP SMOKE FAILED: {}", String.join("; ", failures));
		}
		stage = -1;
		client.stop();
	}
}
