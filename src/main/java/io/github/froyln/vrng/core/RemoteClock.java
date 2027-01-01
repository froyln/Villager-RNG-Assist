package io.github.froyln.vrng.core;

/**
 * Estimates the server tick clock purely from client-received {@code WorldTimeS2CPacket}s
 * (sent every 20 ticks). Works identically on singleplayer (0-ping) and remote servers,
 * with no server-side hooks.
 */
public final class RemoteClock {
	public static final long TICK_NS = 50_000_000L;
	/** Default assumed latency offset for remote servers. */
	public static final long REMOTE_CENTER_NS = 25_000_000L;
	/** Near-zero latency offset for 0-ping / local connections. */
	public static final long LOCAL_CENTER_NS = 2_000_000L;

	private static final class Anchor {
		final long tick;
		final long start;
		final long arrival;

		Anchor(long tick, long arrival, long centerNs) {
			this.tick = tick;
			this.start = arrival - centerNs;
			this.arrival = arrival;
		}
	}

	private static volatile Anchor anchor;
	private static volatile boolean confirmed;
	private static long pendingTick = Long.MIN_VALUE;

	private RemoteClock() {
	}

	public static synchronized void clear() {
		anchor = null;
		confirmed = false;
		pendingTick = Long.MIN_VALUE;
	}

	public static boolean ready() {
		return anchor != null && confirmed;
	}

	public static void anchor(long tick, long arrival) {
		anchor(tick, arrival, REMOTE_CENTER_NS);
	}

	public static synchronized void anchor(long tick, long arrival, long centerNs) {
		Anchor a = anchor;
		if (a == null) {
			anchor = new Anchor(tick, arrival, centerNs);
			confirmed = false;
			pendingTick = Long.MIN_VALUE;
			return;
		}
		long diff = tick - a.tick;
		if (diff == 0L) return;
		if (diff > 0L && diff % 20L == 0L) {
			anchor = new Anchor(tick, arrival, centerNs);
			confirmed = true;
			pendingTick = Long.MIN_VALUE;
			return;
		}
		if (!confirmed) {
			anchor = new Anchor(tick, arrival, centerNs);
			pendingTick = Long.MIN_VALUE;
			return;
		}
		if (pendingTick != Long.MIN_VALUE && tick - pendingTick == 20L) {
			anchor = new Anchor(tick, arrival, centerNs);
			confirmed = true;
			pendingTick = Long.MIN_VALUE;
			return;
		}
		pendingTick = tick;
	}

	public static long tickNow(long nano) {
		Anchor a = anchor;
		if (a == null) return 0L;
		return a.tick + Math.floorDiv(nano - a.start, TICK_NS);
	}

	public static long startOf(long tick) {
		Anchor a = anchor;
		if (a == null) return 0L;
		return a.start + (tick - a.tick) * TICK_NS;
	}

	public static boolean fresh(long nano, long maxNs) {
		Anchor a = anchor;
		return a != null && confirmed && nano - a.arrival <= maxNs;
	}
}
