package io.github.froyln.vrng.core;

/**
 * Estimates the tick clock of a remote server from time update packets.
 * The server sends a time update every 20 ticks with the total world time at the
 * start of that tick (before the world ticks). The packet arrives about 25 ms
 * (half a tick) plus the network delay after the tick start.
 */
public final class RemoteClock {
	public static final long TICK_NS = 50_000_000L;
	public static final long CENTER_NS = 25_000_000L;

	private static final class Anchor {
		final long tick;
		final long start;
		final long arrival;

		Anchor(long tick, long arrival) {
			this.tick = tick;
			this.start = arrival - CENTER_NS;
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

	public static synchronized void anchor(long tick, long arrival) {
		Anchor a = anchor;
		if (a == null) {
			anchor = new Anchor(tick, arrival);
			confirmed = false;
			pendingTick = Long.MIN_VALUE;
			return;
		}
		long diff = tick - a.tick;
		if (diff == 0L) return;
		if (diff > 0L && diff % 20L == 0L) {
			anchor = new Anchor(tick, arrival);
			confirmed = true;
			pendingTick = Long.MIN_VALUE;
			return;
		}
		if (!confirmed) {
			anchor = new Anchor(tick, arrival);
			pendingTick = Long.MIN_VALUE;
			return;
		}
		if (pendingTick != Long.MIN_VALUE && tick - pendingTick == 20L) {
			anchor = new Anchor(tick, arrival);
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
