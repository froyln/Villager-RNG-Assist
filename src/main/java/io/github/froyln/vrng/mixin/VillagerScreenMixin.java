package io.github.froyln.vrng.mixin;

import io.github.froyln.vrng.VillagerRngAssist;
import io.github.froyln.vrng.game.AssistHud;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.inventory.menu.VillagerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(VillagerScreen.class)
public abstract class VillagerScreenMixin extends Screen {
	@Inject(method = "render", at = @At("TAIL"))
	private void vrng$onRender(int mouseX, int mouseY, float tickDelta, CallbackInfo ci) {
		if (VillagerRngAssist.controller != null) {
			AssistHud.renderOnVillagerScreen(this.minecraft, this.width, this.height, VillagerRngAssist.controller);
		}
	}
}
