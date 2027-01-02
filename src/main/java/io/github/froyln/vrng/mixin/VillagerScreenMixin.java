package io.github.froyln.vrng.mixin;

import io.github.froyln.vrng.VillagerRngAssist;
import io.github.froyln.vrng.game.AssistHud;
import io.github.froyln.vrng.game.TargetScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.inventory.menu.VillagerScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(VillagerScreen.class)
public abstract class VillagerScreenMixin extends Screen {
	private static final int VRNG_CONFIG_BTN = 19420;

	@Inject(method = "init", at = @At("TAIL"))
	private void vrng$onInit(CallbackInfo ci) {
		this.buttons.add(new ButtonWidget(VRNG_CONFIG_BTN, this.width - 82, 4, 78, 20, "RNG Config"));
	}

	@Inject(method = "buttonClicked", at = @At("HEAD"), cancellable = true)
	private void vrng$onButtonClicked(ButtonWidget button, CallbackInfo ci) {
		if (button != null && button.id == VRNG_CONFIG_BTN && VillagerRngAssist.config != null) {
			if (VillagerRngAssist.controller.isActive()) VillagerRngAssist.controller.stop(this.minecraft);
			this.minecraft.openScreen(new TargetScreen(VillagerRngAssist.config, this));
			ci.cancel();
		}
	}

	@Inject(method = "render", at = @At("TAIL"))
	private void vrng$onRender(int mouseX, int mouseY, float tickDelta, CallbackInfo ci) {
		if (VillagerRngAssist.controller != null) {
			AssistHud.renderOnVillagerScreen(this.minecraft, this.width, this.height, VillagerRngAssist.controller);
		}
	}
}
