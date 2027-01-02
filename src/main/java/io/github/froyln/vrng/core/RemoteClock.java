package io.github.froyln.vrng.core;

/**
 * Estimates the server tick clock purely from client-received {@code WorldTimeS2CPacket}s
 * (sent every 20 ticks). Works identically on singleplayer (0-ping) and remote servers,
 * with no server-side hooks.
 */
public final class RemoteClock {
	public static final long TICK_NS = 50_000_000L;
	/** The time packet leaves right after the tick starts; network delay is part of the clock. */
	private static final long SEND_LEAD_NS = 2_000_000L;
	/**
	 * Click sounds leave at the very start of a tick, so a little jitter would push them into the
	 * previous one. Sounds are labelled with this margin, which still fits ambient sounds sent
	 * later in the tick.
	 */
	private static final long SOUND_MARGIN_NS = 20_000_000L;

	private static final class Anchor {
		final long tick;
		final long start;
		final long arrival;

		Anchor(long tick, long arrival, long start) {
			this.tick = tick;
			this.start = start - SEND_LEAD_NS;
			this.arrival = arrival;
		}
	}

	private static volatile Anchor anchor;
	private static volatile boolean confirmed;
	private static long pendingTick = Long.MIN_VALUE;
	/** Arrival minus tick time of the previous time packet, or MAX_VALUE. */
	private static long lastRawOffset = Long.MAX_VALUE;

	private RemoteClock() {
	}

	public static synchronized void clear() {
		anchor = null;
		confirmed = false;
		pendingTick = Long.MIN_VALUE;
		lastRawOffset = Long.MAX_VALUE;
	}

	public static boolean ready() {
		return anchor != null && confirmed;
	}

	public static synchronized void anchor(long tick, long arrival) {
		Anchor a = anchor;
		if (a == null) {
			anchor = new Anchor(tick, arrival, arrival);
			confirmed = false;
			pendingTick = Long.MIN_VALUE;
			return;
		}
		long diff = tick - a.tick;
		if (diff == 0L) return;
		if (diff > 0L && diff % 20L == 0L) {
			// Packets can only be late, never early, and a lagging server catches up: a single late
			// packet must not move the clock, two in a row mean the ticks really shifted.
			long raw = arrival - tick * TICK_NS;
			long start = Math.min(raw, lastRawOffset) + tick * TICK_NS;
			lastRawOffset = raw;
			anchor = new Anchor(tick, arrival, start);
			confirmed = true;
			pendingTick = Long.MIN_VALUE;
			return;
		}
		if (!confirmed) {
			anchor = new Anchor(tick, arrival, arrival);
			pendingTick = Long.MIN_VALUE;
			return;
		}
		if (pendingTick != Long.MIN_VALUE && tick - pendingTick == 20L) {
			anchor = new Anchor(tick, arrival, arrival);
			confirmed = true;
			pendingTick = Long.MIN_VALUE;
			return;
		}
		pendingTick = tick;
		lastRawOffset = Long.MAX_VALUE;
	}

	public static long tickNow(long nano) {
		Anchor a = anchor;
		if (a == null) return 0L;
		return a.tick + Math.floorDiv(nano - a.start, TICK_NS);
	}

	/** Tick in which a sound that arrived at {@code nano} was played. */
	public static long soundTick(long nano) {
		return anchor == null ? 0L : tickNow(nano + SOUND_MARGIN_NS);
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
