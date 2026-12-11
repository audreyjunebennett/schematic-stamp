package net.lynnv.schematicstamp.client;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import net.lynnv.schematicstamp.domain.StampRotation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

public final class GhostController {
	private static final Logger LOGGER = LogUtils.getLogger();
	private static final double F3_TARGET_RANGE = 20.0;
	public enum Mode {
		IDLE,
		FOLLOW,
		LOCKED
	}

	private Mode mode = Mode.IDLE;
	private StampPackage stamp;
	private SchemLoader.LoadedStamp loaded;
	private BlockPos lookAt;
	private BlockPos nudge = BlockPos.ZERO;
	private int rotation;
	private String lookedBlockName = "";

	public Mode mode() {
		return mode;
	}

	public boolean active() {
		return mode != Mode.IDLE && loaded != null;
	}

	public boolean visible() {
		if (!active()) {
			return false;
		}
		if (mode == Mode.LOCKED) {
			return lookAt != null;
		}
		return lookAt != null;
	}

	public StampPackage stamp() {
		return stamp;
	}

	public SchemLoader.LoadedStamp loaded() {
		return loaded;
	}

	public BlockPos lookAt() {
		return lookAt;
	}

	public BlockPos nudge() {
		return nudge;
	}

	public int rotation() {
		return rotation;
	}

	public String lookedBlockName() {
		return lookedBlockName;
	}

	public void startFollow(StampPackage stamp) throws IOException {
		this.stamp = stamp;
		this.loaded = SchemLoader.load(stamp);
		this.mode = Mode.FOLLOW;
		this.nudge = BlockPos.ZERO;
		this.rotation = 0;
		this.lookAt = null;
		LOGGER.info("Started stamp ghost {} with {} blocks", stamp.id, loaded.cells().size());
	}

	public void cancel() {
		mode = Mode.IDLE;
		stamp = null;
		loaded = null;
		lookAt = null;
		nudge = BlockPos.ZERO;
		rotation = 0;
		lookedBlockName = "";
	}

	public void toggleLock() {
		if (mode == Mode.FOLLOW && lookAt != null) {
			mode = Mode.LOCKED;
		} else if (mode == Mode.LOCKED) {
			mode = Mode.FOLLOW;
		}
	}

	public void rotate(int deltaTurns) {
		rotation = StampRotation.wrap(rotation + deltaTurns);
	}

	public void nudge(Minecraft client, int up, int closer) {
		if (!active() || client.player == null) {
			return;
		}
		int y = nudge.getY() + up;
		Direction facing = client.player.getDirection();
		BlockPos moved = nudge.relative(facing, closer);
		nudge = new BlockPos(moved.getX(), y, moved.getZ());
	}

	public void tick(Minecraft client, StampConfig config) {
		if (client.level == null || client.player == null) {
			return;
		}
		if (mode == Mode.IDLE) {
			tryRestore(client, config);
			return;
		}
		if (mode == Mode.FOLLOW) {
			rotation = StampRotation.wrap(client.player.getDirection().get2DDataValue());
			lookAt = followTarget(client);
		}
		lookedBlockName = "";
		if (mode == Mode.LOCKED && lookAt != null && loaded != null) {
			BlockPos ghost = firstGhostAlongLook(client);
			if (ghost != null) {
				BlockState expected = expectedAt(ghost);
				if (expected != null) {
					lookedBlockName = expected.getBlock().getName().getString();
				}
			}
		}
	}

	public BlockPos worldPos(SchemLoader.Cell cell) {
		if (lookAt == null || loaded == null) {
			return null;
		}
		int[] rotated = StampRotation.rotateAround(cell.x(), cell.z(), loaded.originX(), loaded.originZ(), rotation);
		int dx = rotated[0] - (int) Math.floor(loaded.originX());
		int dz = rotated[1] - (int) Math.floor(loaded.originZ());
		int dy = cell.y() - loaded.originY();
		return lookAt.offset(dx + nudge.getX(), dy + nudge.getY(), dz + nudge.getZ());
	}

	public BlockState expectedAt(BlockPos world) {
		if (loaded == null) {
			return null;
		}
		for (SchemLoader.Cell cell : loaded.cells()) {
			BlockPos pos = worldPos(cell);
			if (world.equals(pos)) {
				return cell.state();
			}
		}
		return null;
	}

	public Map<String, Integer> placedCounts(ClientLevel level) {
		Map<String, Integer> placed = new HashMap<>();
		if (loaded == null || level == null || !visible()) {
			return placed;
		}
		for (SchemLoader.Cell cell : loaded.cells()) {
			BlockPos pos = worldPos(cell);
			if (pos != null && level.getBlockState(pos).equals(cell.state())) {
				placed.merge(cell.itemId(), 1, Integer::sum);
			}
		}
		return placed;
	}

	public StampConfig.HologramSave toSave() {
		if (mode != Mode.LOCKED || lookAt == null || stamp == null) {
			return null;
		}
		return new StampConfig.HologramSave(
				stamp.id,
				lookAt.getX(),
				lookAt.getY(),
				lookAt.getZ(),
				nudge.getX(),
				nudge.getY(),
				nudge.getZ(),
				rotation,
				true
		);
	}

	public void restore(StampPackage stamp, StampConfig.HologramSave save) throws IOException {
		startFollow(stamp);
		this.lookAt = save.lookAt();
		this.nudge = save.nudge();
		this.rotation = save.rotation();
		this.mode = save.locked() ? Mode.LOCKED : Mode.FOLLOW;
	}

	public static String worldKey(Minecraft client) {
		if (client.level == null) {
			return "";
		}
		String server = "singleplayer";
		ServerData data = client.getCurrentServer();
		if (data != null && data.ip != null && !data.ip.isBlank()) {
			server = data.ip;
		} else if (client.getSingleplayerServer() != null) {
			server = "singleplayer:" + client.getSingleplayerServer().getWorldData().getLevelName();
		}
		return server + "|" + client.level.dimension().identifier();
	}

	private void tryRestore(Minecraft client, StampConfig config) {
		String key = worldKey(client);
		StampConfig.HologramSave save = config.holograms.get(key);
		if (save == null || !save.locked()) {
			return;
		}
		StampPackage found = SchematicStampClient.library().byId(save.stampId());
		if (found == null) {
			return;
		}
		try {
			restore(found, save);
		} catch (IOException ignored) {
		}
	}

	private static BlockPos followTarget(Minecraft client) {
		Entity camera = client.getCameraEntity();
		if (camera == null) {
			camera = client.player;
		}
		if (camera == null) {
			return null;
		}
		HitResult hit = camera.pick(F3_TARGET_RANGE, 1.0f, false);
		if (hit instanceof BlockHitResult blockHit && blockHit.getType() == HitResult.Type.BLOCK) {
			return blockHit.getBlockPos();
		}
		return null;
	}

	private BlockPos firstGhostAlongLook(Minecraft client) {
		if (client.gameRenderer == null || loaded == null) {
			return null;
		}
		Vec3 start = client.gameRenderer.mainCamera().position();
		Vec3 look = client.player.getViewVector(1.0f);
		for (int i = 1; i <= 80; i++) {
			Vec3 sample = start.add(look.scale(i * 0.25));
			BlockPos pos = BlockPos.containing(sample);
			if (expectedAt(pos) != null && expectedAt(pos) != Blocks.AIR.defaultBlockState()) {
				return pos;
			}
		}
		return null;
	}
}
