package io.github.froyln.vrng.mixin;

import io.github.froyln.vrng.VillagerRngAssist;
import io.github.froyln.vrng.game.GameClock;
import io.netty.channel.ChannelHandlerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.network.Connection;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.CloseInventoryMenuC2SPacket;
import net.minecraft.network.packet.c2s.play.InventoryMenuClickSlotC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.network.packet.s2c.play.CustomSoundEventS2CPacket;
import net.minecraft.network.packet.s2c.play.InventoryMenuConfirmS2CPacket;
import net.minecraft.network.packet.s2c.play.SoundEventS2CPacket;
import net.minecraft.network.packet.s2c.play.WorldTimeS2CPacket;
import net.minecraft.sound.SoundEvent;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Connection.class)
public abstract class ConnectionMixin {
	@Shadow
	public abstract boolean isLocal();

	@Inject(method = "channelRead0(Lio/netty/channel/ChannelHandlerContext;Lnet/minecraft/network/packet/Packet;)V", at = @At("HEAD"))
	private void vrng$onPacketReceive(ChannelHandlerContext ctx, Packet<?> packet, CallbackInfo ci) {
		long now = System.nanoTime();
		if (packet instanceof WorldTimeS2CPacket) {
			WorldTimeS2CPacket wt = (WorldTimeS2CPacket) packet;
			GameClock.onWorldTimePacket(wt.getTime(), wt.getTimeOfDay(), isLocal(), now);
		} else if (packet instanceof InventoryMenuConfirmS2CPacket) {
			GameClock.onMenuConfirmPacket(((InventoryMenuConfirmS2CPacket) packet).getActionId(), isLocal(), now);
		} else if (packet instanceof SoundEventS2CPacket) {
			SoundEventS2CPacket p = (SoundEventS2CPacket) packet;
			SoundEvent s = p.getSound();
			if (s != null && s.getLocation() != null) {
				GameClock.onSoundPacket(s.getLocation().getPath(), p.getPitch(), p.getX(), p.getY(), p.getZ(), isLocal(), now);
			}
		} else if (packet instanceof CustomSoundEventS2CPacket) {
			CustomSoundEventS2CPacket p = (CustomSoundEventS2CPacket) packet;
			String n = p.getSound();
			if (n != null) {
				int k = n.indexOf(':');
				if (k >= 0) n = n.substring(k + 1);
				GameClock.onSoundPacket(n, p.getPitch(), p.getX(), p.getY(), p.getZ(), isLocal(), now);
			}
		}
	}

	@Inject(method = "send(Lnet/minecraft/network/packet/Packet;)V", at = @At("HEAD"))
	private void vrng$onPacketSend(Packet<?> packet, CallbackInfo ci) {
		long now = System.nanoTime();
		if (packet instanceof CloseInventoryMenuC2SPacket) {
			GameClock.onClientSendClose(now);
		} else if (packet instanceof InventoryMenuClickSlotC2SPacket) {
			InventoryMenuClickSlotC2SPacket p = (InventoryMenuClickSlotC2SPacket) packet;
			GameClock.onClientSendClick(p.getSlot(), p.getActionId(), now);
		} else if (packet instanceof PlayerInteractEntityC2SPacket) {
			PlayerInteractEntityC2SPacket p = (PlayerInteractEntityC2SPacket) packet;
			Minecraft mc = Minecraft.getInstance();
			Entity target = mc.world == null ? null : p.getInteractTarget(mc.world);
			if (target != null && p.getAction() != PlayerInteractEntityC2SPacket.Action.ATTACK) {
				GameClock.onClientSendInteract(target.getNetworkId(), now);
			}
		}
	}

	@Inject(method = "disconnect", at = @At("HEAD"))
	private void vrng$onDisconnect(Text reason, CallbackInfo ci) {
		try {
			Minecraft mc = Minecraft.getInstance();
			if (mc != null && mc.getNetworkHandler() != null
					&& mc.getNetworkHandler().getConnection() == (Object) this) {
				VillagerRngAssist.onDisconnect();
			}
		} catch (Throwable ignored) {
		}
	}
}
