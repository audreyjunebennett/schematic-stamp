package net.lynnv.schematicstamp.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.logging.LogUtils;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.util.ARGB;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

public final class GhostRenderer {
	private static final Logger LOGGER = LogUtils.getLogger();
	private static final int MISMATCH_TINT = ARGB.color(255, 255, 168, 168);
	private static boolean loggedSubmitFailure;
	private static boolean loggedTesselateFailure;

	private GhostRenderer() {
	}

	public static void close() {
	}

	public static void submit(LevelRenderContext context, GhostController ghost, StampConfig config) {
		if (!ghost.visible() || ghost.loaded() == null) {
			return;
		}
		Minecraft client = Minecraft.getInstance();
		ClientLevel level = client.level;
		if (level == null) {
			return;
		}
		Vec3 camera = context.levelState().cameraRenderState.pos;
		PoseStack poseStack = context.poseStack();
		poseStack.pushPose();
		poseStack.translate(-camera.x, -camera.y, -camera.z);
		float alpha = config.alpha();
		boolean verifier = config.verifierOn;
		try {
			context.submitNodeCollector().submitCustomGeometry(
					poseStack,
					RenderTypes.translucentMovingBlock(),
					(pose, consumer) -> tesselateGhost(client, level, ghost, pose, consumer, alpha, verifier)
			);
		} catch (Throwable t) {
			if (!loggedSubmitFailure) {
				loggedSubmitFailure = true;
				LOGGER.error("Failed to submit stamp ghost blocks", t);
			}
		}
		poseStack.popPose();
	}

	private static void tesselateGhost(
			Minecraft client,
			ClientLevel level,
			GhostController ghost,
			PoseStack.Pose pose,
			VertexConsumer consumer,
			float alpha,
			boolean verifier
	) {
		ModelBlockRenderer renderer = new ModelBlockRenderer(true, false, client.getBlockColors());
		var models = client.getModelManager().getBlockStateModelSet();
		PoseStack.Pose local = pose.copy();
		for (SchemLoader.Cell cell : ghost.loaded().cells()) {
			BlockPos pos = ghost.worldPos(cell);
			if (pos == null) {
				continue;
			}
			BlockState expected = cell.state();
			if (expected.getRenderShape() != RenderShape.MODEL) {
				continue;
			}
			BlockState world = level.getBlockState(pos);
			if (world.equals(expected)) {
				continue;
			}
			boolean mismatch = verifier && !world.isAir();
			try {
				renderer.tesselateBlock(
						(x, y, z, quad, instance) -> {
							fade(instance, alpha, mismatch);
							local.set(pose);
							local.translate(x, y, z);
							consumer.putBakedQuad(local, quad, instance);
						},
						pos.getX(),
						pos.getY(),
						pos.getZ(),
						level,
						pos,
						expected,
						models.get(expected),
						expected.getSeed(pos)
				);
			} catch (Throwable t) {
				if (!loggedTesselateFailure) {
					loggedTesselateFailure = true;
					LOGGER.error("Failed to tesselate stamp ghost block {}", expected, t);
				}
			}
		}
	}

	private static void fade(QuadInstance instance, float alpha, boolean mismatch) {
		for (int i = 0; i < 4; i++) {
			int color = ARGB.multiplyAlpha(instance.getColor(i), alpha);
			if (mismatch) {
				color = ARGB.multiply(color, MISMATCH_TINT);
			}
			instance.setColor(i, color);
		}
	}
}
