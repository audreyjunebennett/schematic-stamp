package net.lynnv.schematicstamp.client.mixin;

import net.lynnv.schematicstamp.client.GhostRenderer;
import net.lynnv.schematicstamp.client.ItemIconDump;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public class GameRendererMixin {
	@Inject(method = "close", at = @At("HEAD"))
	private void schematicStamp$onClose(CallbackInfo ci) {
		GhostRenderer.close();
	}

	@Inject(method = "render", at = @At("TAIL"))
	private void schematicStamp$afterRender(DeltaTracker deltaTracker, boolean advanceGameTime, CallbackInfo ci) {
		ItemIconDump.onFrameEnd(Minecraft.getInstance());
	}
}
