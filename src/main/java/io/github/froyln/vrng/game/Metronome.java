package io.github.froyln.vrng.game;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;

/** 3-2-1-GO as one audio clip, so the beat spacing does not depend on ticks or frames. */
public final class Metronome {
	private static final int RATE = 44100;
	private static final long PAD_NS = 1_000_000_000L;
	private static final long LEAD_IN_NS = 1_500_000_000L;
	private static Clip clip;
	private static boolean failed;

	private Metronome() {
	}

	private static void load() {
		if (clip != null || failed) return;
		try {
			byte[] data = new byte[RATE * 2 * 3]; // 3 s, 16 bit mono
			for (int beat = 0; beat < 4; beat++) {
				int at = RATE + beat * RATE / 2;
				int length = RATE * 60 / 1000;
				double hz = beat == 3 ? 1320.0 : 660.0;
				for (int i = 0; i < length; i++) {
					double env = Math.min(1.0, i / 90.0) * (1.0 - (double) i / length);
					int v = (int) (Math.sin(2.0 * Math.PI * hz * i / RATE) * env * 12000.0);
					data[(at + i) * 2] = (byte) v;
					data[(at + i) * 2 + 1] = (byte) (v >> 8);
				}
			}
			Clip c = AudioSystem.getClip();
			c.open(new AudioFormat(RATE, 16, 1, true, false), data, 0, data.length);
			clip = c;
		} catch (Throwable t) {
			failed = true;
		}
	}

	/** Schedules GO at {@code goNs}. False if not possible (use the in-game beeps then). */
	public static boolean start(long goNs) {
		load();
		if (clip == null) return false;
		long lead = goNs - LEAD_IN_NS - System.nanoTime();
		if (lead < 0L || lead > PAD_NS) return false;
		clip.stop();
		clip.flush();
		clip.setFramePosition((int) ((PAD_NS - lead) * RATE / 1_000_000_000L));
		clip.start();
		return true;
	}

	public static void stop() {
		if (clip != null) {
			clip.stop();
			clip.flush();
		}
	}
}
