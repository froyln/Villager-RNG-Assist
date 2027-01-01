package io.github.froyln.vrng.core;

/**
 * Estimates when future client ticks run. Vanilla 1.12.2 handles GUI keys inside the client
 * tick, so the close packet leaves on a tick, not at the instant the key is pressed.
 */
public final class ClientTickPhase {
	private static final long TICK_NS = RemoteClock.TICK_NS;
	private static final int SAMPLES = 40;
	private final long[] times = new long[SAMPLES];
	private int count, cursor;

	public void record(long nano) {
		times[cursor] = nano;
		cursor = (cursor + 1) % SAMPLES;
		if (count < SAMPLES) count++;
	}

	/** Predicted client tick closest to {@code nano}, or -1 if the phase is not stable. */
	public long nearestTick(long nano) {
		if (count < SAMPLES / 2) return -1L;
		double x = 0.0, y = 0.0;
		for (int i = 0; i < count; i++) {
			double a = 2.0 * Math.PI * Math.floorMod(times[i] - nano, TICK_NS) / TICK_NS;
			x += Math.cos(a);
			y += Math.sin(a);
		}
		if (Math.hypot(x, y) / count < 0.5) return -1L;
		return nano + Math.round(Math.atan2(y, x) / (2.0 * Math.PI) * TICK_NS);
	}
}
