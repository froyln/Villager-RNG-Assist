package io.github.froyln.vrng.game;

import io.github.froyln.vrng.core.TimingCalibration;
import net.minecraft.client.Minecraft;
import net.minecraft.client.sound.instance.SimpleSoundInstance;
import net.minecraft.sound.SoundEvents;
import org.lwjgl.input.Keyboard;

/**
 * Interactive 4-beat rhythm trainer (toggle with F8). Measures your press offset against a
 * 50 ms (1-tick) and 100 ms (2-tick) window and feeds the result into {@link TimingCalibration}.
 */
public final class PracticeMode {
	private static final long BEAT_NS = 500_000_000L; // 500 ms per beat (120 BPM)
	private static final long ROUND_PREP_NS = 4 * BEAT_NS; // 3..2..1..GO!

	private final TimingCalibration calibration;
	private boolean active;
	private long targetNs;
	private int lastBeatPlayed = -1;
	private boolean keyDown;
	private boolean scheduled, clipPlaying;
	private int attempts, hits1Tick, hits2Tick;
	private final double[] recentOffsetsMs = new double[10];
	private int recentCount;
	private int recentCursor;
	private String lastResult = "Press SPACE (or E) on the GO! chime";
	private int lastColor = 0xFFFFFF;

	public PracticeMode(TimingCalibration calibration) {
		this.calibration = calibration;
	}

	public boolean isActive() {
		return active;
	}

	public void toggle(Minecraft mc) {
		active = !active;
		if (active) {
			attempts = 0;
			hits1Tick = 0;
			hits2Tick = 0;
			recentCount = 0;
			recentCursor = 0;
			lastResult = "Listen to 3-2-1-GO! Press SPACE (or E) on GO!";
			lastColor = 0xFFFFAA;
			scheduleNextRound(System.nanoTime() + 400_000_000L);
		}
	}

	public void stop() {
		active = false;
		Metronome.stop();
	}

	private void scheduleNextRound(long startNs) {
		targetNs = startNs + ROUND_PREP_NS;
		lastBeatPlayed = -1;
		scheduled = false;
	}

	/** Called every rendered frame. */
	public void tick(Minecraft mc, boolean audioEnabled, float volume) {
		if (!active) return;
		long now = System.nanoTime();
		long remainingNs = targetNs - now;

		// Play 4-beat metronome: beats at -1500ms (3), -1000ms (2), -500ms (1), 0ms (GO!)
		if (audioEnabled && !scheduled && remainingNs <= 2_300_000_000L) {
			scheduled = true;
			clipPlaying = Metronome.start(targetNs, volume);
		}
		if (audioEnabled && scheduled && !clipPlaying) {
			for (int b = 3; b >= 0; b--) {
				long beatTime = targetNs - b * BEAT_NS;
				if (now >= beatTime && lastBeatPlayed != b && (lastBeatPlayed < 0 || b < lastBeatPlayed)) {
					lastBeatPlayed = b;
					playBeep(mc, b == 0 ? 2.0f : 1.0f);
					break;
				}
			}
		}

		// Only poll SPACE/E when no screen (e.g. chat) is open so typing never triggers practice hits.
		boolean down = mc.screen == null
				&& (Keyboard.isKeyDown(Keyboard.KEY_SPACE) || Keyboard.isKeyDown(Keyboard.KEY_E));
		if (down && !keyDown && remainingNs < 900_000_000L) {
			double errMs = (now - targetNs) / 1_000_000.0;
			// Score consistency around the usual bias, which the real countdown compensates.
			double off = calibration.sampleCount() == 0 ? errMs : errMs - calibration.autoBiasMs();
			calibration.recordErrorMs(errMs);
			recentOffsetsMs[recentCursor] = off;
			recentCursor = (recentCursor + 1) % recentOffsetsMs.length;
			if (recentCount < recentOffsetsMs.length) recentCount++;
			attempts++;
			double abs = Math.abs(off);
			if (abs <= 25.0) {
				hits1Tick++;
				hits2Tick++;
				lastResult = String.format("PERFECT 1-tick! (%+.1f ms)", errMs);
				lastColor = 0x55FF55;
			} else if (abs <= 50.0) {
				hits2Tick++;
				lastResult = String.format("HIT 2-tick (%+.1f ms)", errMs);
				lastColor = 0xFFFF55;
			} else {
				lastResult = String.format("%s (%+.1f ms)", errMs < 0 ? "EARLY" : "LATE", errMs);
				lastColor = 0xFF5555;
			}
			scheduleNextRound(now + 900_000_000L);
		} else if (remainingNs < -450_000_000L) {
			lastResult = "No press — next round...";
			lastColor = 0xAAAAAA;
			scheduleNextRound(now + 600_000_000L);
		}
		keyDown = down;
	}

	/** Recent bias-adjusted press offsets in ms (oldest first) for the spread strip. */
	public double[] recentOffsetsMs() {
		double[] out = new double[recentCount];
		int start = recentCount < recentOffsetsMs.length ? 0 : recentCursor;
		for (int i = 0; i < recentCount; i++) {
			out[i] = recentOffsetsMs[(start + i) % recentOffsetsMs.length];
		}
		return out;
	}

	public double remainingSeconds() {
		return (targetNs - System.nanoTime()) / 1_000_000_000.0;
	}

	public String lastResult() {
		return lastResult;
	}

	public int lastColor() {
		return lastColor;
	}

	public String statsLine() {
		if (attempts == 0) return String.format("Bias: %+.1f ms (F8 to exit)", calibration.biasMs());
		return String.format("1-tick: %d/%d (%d%%) | 2-tick: %d/%d (%d%%) | Bias: %+.1f ms",
				hits1Tick, attempts, (100 * hits1Tick) / attempts,
				hits2Tick, attempts, (100 * hits2Tick) / attempts,
				calibration.biasMs());
	}

	public static void playBeep(Minecraft mc, float pitch) {
		try {
			mc.getSoundManager().play(SimpleSoundInstance.of(SoundEvents.BLOCK_NOTE_PLING, pitch));
		} catch (Throwable ignored) {
		}
	}
}
