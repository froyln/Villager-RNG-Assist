package io.github.froyln.vrng;

import io.github.froyln.vrng.core.Simulator;
import io.github.froyln.vrng.core.Targets;
import io.github.froyln.vrng.core.TimingCalibration;
import io.github.froyln.vrng.game.AssistConfig;
import io.github.froyln.vrng.game.AssistController;
import io.github.froyln.vrng.game.GameClock;
import io.github.froyln.vrng.game.PracticeMode;
import io.github.froyln.vrng.game.VanillaTradeGen;
import net.fabricmc.api.ClientModInitializer;
import net.minecraft.client.Minecraft;
import org.lwjgl.input.Keyboard;

import java.io.File;

/**
 * Villager RNG Assist (Ornithe 1.12.2).
 *
 * <p>Hotkeys:
 * <ul>
 *   <li>F6: cycle target preset</li>
 *   <li>F7: start / stop assist on nearest villager</li>
 *   <li>F8: toggle 4-beat rhythm practice &amp; auto-calibration</li>
 *   <li>F9: adjust manual timing offset (-5 ms; Shift+F9 for +5 ms; Ctrl+F9 to reset)</li>
 * </ul>
 */
public final class VillagerRngAssist implements ClientModInitializer {
	public static AssistConfig config;
	public static TimingCalibration calibration;
	public static AssistController controller;
	public static PracticeMode practice;

	private static boolean k6, k7, k8, k9, k10;

	@Override
	public void onInitializeClient() {
		VanillaTradeGen.init();
		Simulator.trades = VanillaTradeGen.INSTANCE;
		config = new AssistConfig(new File("config"));
		config.load();
		calibration = new TimingCalibration();
		calibration.restore(config.calibrationSamples);
		calibration.setManualOffsetMs(config.manualOffsetMs);
		controller = new AssistController(config, calibration);
		practice = new PracticeMode(calibration);
	}

	public static void onClientTick(Minecraft mc) {
		if (controller == null) return;
		if (mc.world == null || mc.player == null) return;

		// Ignore hotkeys while typing in chat/sign/anvil or configuring TargetScreen.
		boolean blockHotkeys = mc.screen instanceof net.minecraft.client.gui.screen.ChatScreen
				|| mc.screen instanceof net.minecraft.client.gui.screen.inventory.menu.SignEditScreen
				|| mc.screen instanceof net.minecraft.client.gui.screen.inventory.menu.AnvilScreen
				|| mc.screen instanceof io.github.froyln.vrng.game.TargetScreen;

		boolean down6 = !blockHotkeys && down(config.keyTarget);
		boolean down7 = !blockHotkeys && down(config.keyAssist);
		boolean down8 = !blockHotkeys && down(config.keyPractice);
		boolean down9 = !blockHotkeys && down(config.keyOffset);

		boolean down10 = !blockHotkeys && down(config.keyWindow);
		if (down10 && !k10) controller.switchWindow(mc);
		k10 = down10;

		if (down6 && !k6) {
			boolean shift = Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT);
			if (shift) {
				if (controller.isActive()) controller.stop(mc);
				mc.openScreen(new io.github.froyln.vrng.game.TargetScreen(config, mc.screen));
			} else if (controller.isActive()) {
				AssistController.chat(mc, "Assist is running — press F7 to stop before changing target.");
			} else {
				int next = 0;
				for (int i = 0; i < Targets.PRESETS.length; i++) {
					if (Targets.PRESETS[i].equals(config.target)) {
						next = (i + 1) % Targets.PRESETS.length;
						break;
					}
				}
				config.target = Targets.PRESETS[next];
				config.save();
				AssistController.chat(mc, "Target: " + config.target + " (F7 to start, Shift+F6 for menu)");
			}
		}

		if (down7 && !k7) {
			if (practice.isActive()) practice.stop();
			if (controller.isActive()) {
				controller.stop(mc);
			} else {
				controller.start(mc);
			}
		}

		if (down8 && !k8) {
			if (controller.isActive()) controller.stop(mc);
			practice.toggle(mc);
			if (!practice.isActive()) {
				config.calibrationSamples = calibration.serialize();
				config.save();
			}
			AssistController.chat(mc, practice.isActive()
					? "Practice Mode ON — press SPACE on the GO! chime (F8 to exit)."
					: String.format("Practice Mode OFF (saved bias: %+.1f ms).", calibration.biasMs()));
		}

		if (down9 && !k9) {
			boolean ctrl = Keyboard.isKeyDown(Keyboard.KEY_LCONTROL) || Keyboard.isKeyDown(Keyboard.KEY_RCONTROL);
			boolean shift = Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT);
			if (ctrl) {
				calibration.reset();
				config.calibrationSamples = "";
				calibration.setManualOffsetMs(0.0);
				config.manualOffsetMs = 0.0;
				config.save();
				AssistController.chat(mc, "Timing calibration reset to 0.0 ms.");
			} else {
				double next = calibration.manualOffsetMs() + (shift ? 5.0 : -5.0);
				if (next < -100.0) next = 100.0;
				if (next > 100.0) next = -100.0;
				calibration.setManualOffsetMs(next);
				config.manualOffsetMs = next;
				config.save();
				AssistController.chat(mc, String.format("Manual offset: %+.1f ms (total bias: %+.1f ms)",
						next, calibration.biasMs()));
			}
		}

		k6 = down6;
		k7 = down7;
		k8 = down8;
		k9 = down9;

		controller.tick(mc);
	}

	public static void onFrame(Minecraft mc) {
		if (mc.player == null) return;
		if (practice != null) practice.tick(mc, config.audioMetronome, config.metronomeVolume);
		if (controller != null) controller.onFrame(mc);
	}

	private static boolean down(String name) {
		int key = Keyboard.getKeyIndex(name.toUpperCase(java.util.Locale.ROOT));
		return key != Keyboard.KEY_NONE && Keyboard.isKeyDown(key);
	}

	public static void onDisconnect() {
		GameClock.clear();
		if (controller != null) controller.onDisconnect();
		if (practice != null) practice.stop();
	}
}
