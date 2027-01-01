package io.github.froyln.vrng.mixin;

import io.github.froyln.vrng.VillagerRngAssist;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
	@Inject(method = "tick", at = @At("TAIL"))
	private void vrng$onClientTick(CallbackInfo ci) {
		VillagerRngAssist.onClientTick((Minecraft) (Object) this);
	}
}
