package io.github.froyln.vrng.mixin;

import io.github.froyln.vrng.VillagerRngAssist;
import io.github.froyln.vrng.game.AssistHud;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GameGui;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameGui.class)
public abstract class GameGuiMixin {
	@Shadow
	@Final
	private Minecraft minecraft;

	@Inject(method = "render", at = @At("TAIL"))
	private void vrng$onRender(float tickDelta, CallbackInfo ci) {
		if (VillagerRngAssist.controller != null && VillagerRngAssist.practice != null) {
			VillagerRngAssist.onFrame(this.minecraft);
			AssistHud.renderOnGameGui(this.minecraft, VillagerRngAssist.controller, VillagerRngAssist.practice);
		}
	}
}
