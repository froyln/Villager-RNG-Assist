package io.github.froyln.vrng.game;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;

/**
 * Sample-accurate 3-2-1-GO metronome using a single pre-rendered PCM {@link Clip}, so
 * beat spacing is completely immune to client tick or frame-rate jitter.
 */
public final class Metronome {
	private static final int RATE = 44100;
	private static final long PAD_NS = 1_000_000_000L;
	private static final long LEAD_IN_NS = 1_500_000_000L;
	private static Clip clip;
	private static float loadedVolume = -1.0f;
	private static boolean failed;

	private Metronome() {
	}

	private static void load(float volume) {
		float vol = Math.max(0.05f, Math.min(1.0f, volume));
		if (failed) return;
		if (clip != null && Math.abs(vol - loadedVolume) < 0.02f) return;
		if (clip != null) {
			try {
				clip.stop();
				clip.close();
			} catch (Throwable ignored) {
			}
			clip = null;
		}
		try {
			byte[] data = new byte[RATE * 2 * 3]; // 3.0 s, 16-bit mono PCM
			double amp = 14000.0 * vol;
			for (int beat = 0; beat < 4; beat++) {
				int at = RATE + beat * (RATE / 2);
				boolean isGo = (beat == 3);
				int length = RATE * (isGo ? 85 : 50) / 1000;
				double hz = isGo ? 1318.5 : 659.25; // E6 on GO!, E5 on 3-2-1
				for (int i = 0; i < length; i++) {
					// Fast 1.5 ms attack, exponential decay for a crisp percussive click/bell
					double attack = Math.min(1.0, i / 66.0);
					double decay = Math.exp(-5.0 * i / length);
					double env = attack * decay;
					double wave = Math.sin(2.0 * Math.PI * hz * i / RATE);
					if (isGo) {
						wave = 0.72 * wave + 0.28 * Math.sin(2.0 * Math.PI * (hz * 1.5) * i / RATE);
					}
					int v = (int) Math.max(-32767, Math.min(32767, wave * env * amp));
					int idx = (at + i) * 2;
					data[idx] = (byte) v;
					data[idx + 1] = (byte) (v >> 8);
				}
			}
			Clip c = AudioSystem.getClip();
			c.open(new AudioFormat(RATE, 16, 1, true, false), data, 0, data.length);
			clip = c;
			loadedVolume = vol;
		} catch (Throwable t) {
			failed = true;
		}
	}

	/** Schedules GO at {@code goNs} with {@code volume} in [0.05..1.0]. False if unavailable. */
	public static boolean start(long goNs, float volume) {
		load(volume);
		if (clip == null) return false;
		long lead = goNs - LEAD_IN_NS - System.nanoTime();
		if (lead < 0L || lead > PAD_NS) return false;
		clip.stop();
		clip.flush();
		clip.setFramePosition((int) ((PAD_NS - lead) * RATE / 1_000_000_000L));
		clip.start();
		return true;
	}

	public static boolean start(long goNs) {
		return start(goNs, 0.7f);
	}

	public static void stop() {
		if (clip != null) {
			clip.stop();
			clip.flush();
		}
	}
}
