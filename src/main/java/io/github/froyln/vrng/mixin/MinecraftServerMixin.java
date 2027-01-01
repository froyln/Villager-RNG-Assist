package io.github.froyln.vrng.mixin;

import io.github.froyln.vrng.game.GameClock;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MinecraftServer.class)
public abstract class MinecraftServerMixin {
	@Inject(method = "tick", at = @At("HEAD"))
	private void vrng$onTickStart(CallbackInfo ci) {
		GameClock.onIntegratedServerTickStart();
	}
}
