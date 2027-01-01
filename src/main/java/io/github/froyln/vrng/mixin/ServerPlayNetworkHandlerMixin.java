package io.github.froyln.vrng.mixin;

import io.github.froyln.vrng.game.GameClock;
import net.minecraft.network.packet.c2s.play.CloseInventoryMenuC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.server.network.handler.ServerPlayNetworkHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayNetworkHandler.class)
public abstract class ServerPlayNetworkHandlerMixin {
	@Inject(method = "handleCloseInventoryMenu", at = @At("HEAD"))
	private void vrng$onCloseMenu(CloseInventoryMenuC2SPacket packet, CallbackInfo ci) {
		GameClock.onIntegratedServerCloseMenu();
	}

	@Inject(method = "handleInteractEntity", at = @At("HEAD"))
	private void vrng$onInteractEntity(PlayerInteractEntityC2SPacket packet, CallbackInfo ci) {
		GameClock.onIntegratedServerInteractEntity();
	}
}
