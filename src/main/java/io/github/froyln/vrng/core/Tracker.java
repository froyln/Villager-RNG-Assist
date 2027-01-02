package io.github.froyln.vrng.core;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * Follows a set of villager RNG hypotheses through observed events.
 *
 * <p>Timeline convention: an event at server tick T (click, trade, GUI close/open) is
 * processed at the start of tick T, before the villager update of tick T. Ambient
 * sounds labelled T come from the villager update of tick T.
 *
 * <p>Events whose exact tick is unknown (remote servers) carry several candidate ticks;
 * hypotheses fork over them and wrong forks die on the next sound that does not match.
 */
public final class Tracker {
	public static final int CLICK = 0, TRADE = 1, CLOSE = 2, OPEN = 3;

	public static final class Event {
		public final int id;
		public final int type;
		/** Candidate ticks, ascending. */
		public final long[] ticks;
		public final float pitch;

		Event(int id, int type, long[] ticks, float pitch) {
			this.id = id;
			this.type = type;
			this.ticks = ticks;
			this.pitch = pitch;
		}

		long first() {
			return ticks[0];
		}

		long last() {
			return ticks[ticks.length - 1];
		}

		boolean candidate(long t) {
			for (long x : ticks) if (x == t) return true;
			return false;
		}
	}

	public static final class Ambient {
		public final long tick;
		public final float pitch;

		Ambient(long tick, float pitch) {
			this.tick = tick;
			this.pitch = pitch;
		}
	}

	public static final class Hyp {
		public final Simulator sim;
		final BitSet applied;
		/** Number of observed ambient sounds this hypothesis has explained. */
		int ambientIdx;
		/** Total distance in ticks between the applied events and their most likely ticks. */
		int offBy;

		Hyp(Simulator sim, BitSet applied, int ambientIdx, int offBy) {
			this.sim = sim;
			this.applied = applied;
			this.ambientIdx = ambientIdx;
			this.offBy = offBy;
		}

		Hyp copy() {
			return new Hyp(sim.copy(), (BitSet) applied.clone(), ambientIdx, offBy);
		}
	}

	/**
	 * Hypotheses this many ticks worse than the best are dropped. A hypothesis running one tick
	 * off fits every sound within its tolerance, so only its accumulated distance gives it away.
	 * Noisy server labels also push the true one behind for a while, so it gets more room there.
	 */
	private final int maxExtraOff;

	private final List<Event> events = new ArrayList<>();
	private final List<Ambient> ambients = new ArrayList<>();
	private List<Hyp> hyps = new ArrayList<>();
	/** Tick tolerance for ambient sound labels. */
	private final int ambientTol;
	private long now;
	private int maxHyps = 200000;
	/** Set when the hypothesis count exploded and had to be cut. */
	public boolean truncated;

	/**
	 * @param initial  simulators whose {@code now} is the first villager update still to apply
	 * @param ambientTol tick tolerance of ambient sound labels (0 singleplayer)
	 */
	public Tracker(List<Simulator> initial, long now, int ambientTol, int firstAmbientIdx) {
		this.now = now;
		this.ambientTol = ambientTol;
		this.maxExtraOff = ambientTol > 1 ? 5 : 2;
		for (Simulator s : initial) {
			s.now = now;
			hyps.add(new Hyp(s, new BitSet(), firstAmbientIdx, 0));
		}
	}

	public long now() {
		return now;
	}

	public int size() {
		return hyps.size();
	}

	public List<Simulator> sims() {
		List<Simulator> out = new ArrayList<>(hyps.size());
		for (Hyp h : hyps) out.add(h.sim);
		return out;
	}

	/** Shares the observed ambient list (every tracker must see all ambient sounds in order). */
	public void addAmbient(long tick, float pitch) {
		ambients.add(new Ambient(tick, pitch));
	}

	public int ambientCount() {
		return ambients.size();
	}

	public Event addEvent(int type, long[] ticks, float pitch) {
		Event e = new Event(events.size(), type, ticks, pitch);
		events.add(e);
		return e;
	}

	/**
	 * True when no further sound can narrow the hypotheses: they share the RNG state and differ
	 * at most in the paused reset timer. {@link Planner} handles the remaining timers.
	 */
	public boolean unique() {
		if (hyps.isEmpty()) return false;
		String k = hyps.get(0).sim.rngKey();
		for (Hyp h : hyps) if (!h.sim.rngKey().equals(k)) return false;
		return true;
	}

	public boolean pendingEvents() {
		for (Event e : events) if (e.last() >= now) return true;
		return false;
	}

	/** Applies all villager updates for ticks before {@code target}. */
	public void advanceTo(long target) {
		while (now < target && !hyps.isEmpty()) {
			step();
		}
		if (hyps.isEmpty()) now = Math.max(now, target);
	}

	private void step() {
		long t = now;
		List<Event> here = new ArrayList<>();
		for (Event e : events) {
			if (e.first() <= t && e.last() >= t && e.candidate(t)) here.add(e);
		}
		List<Hyp> next = new ArrayList<>(hyps.size());
		for (Hyp h : hyps) {
			List<Hyp> branch = new ArrayList<>();
			branch.add(h);
			for (Event e : here) {
				List<Hyp> nb = new ArrayList<>();
				for (Hyp b : branch) {
					if (b.applied.get(e.id)) {
						nb.add(b);
						continue;
					}
					boolean lastChance = e.last() == t;
					if (!lastChance) nb.add(b.copy()); // branch where the event happens later
					if (apply(b, e)) {
						b.applied.set(e.id);
						b.offBy += (int) Math.abs(t - e.ticks[e.ticks.length / 2]);
						nb.add(b);
					}
				}
				branch = nb;
			}
			for (Hyp b : branch) {
				if (update(b, t)) next.add(b);
			}
		}
		hyps = (!here.isEmpty() || t % 100 == 0) ? compact(next) : next;
		now = t + 1;
	}

	private static boolean same(float a, float b) {
		return Float.floatToIntBits(a) == Float.floatToIntBits(b);
	}

	private boolean apply(Hyp h, Event e) {
		Simulator s = h.sim;
		switch (e.type) {
			case CLICK: {
				float p = s.click();
				return !Float.isNaN(p) && same(p, e.pitch) && !s.lost;
			}
			case TRADE: {
				// Emptying the result slot re-checks the offer first, which sounds like a click when
				// the villager has been quiet long enough. The trade itself then follows at once.
				float p = s.ls > -60 ? s.click() : s.trade();
				return same(p, e.pitch) && !s.lost;
			}
			case CLOSE:
				s.close();
				return true;
			case OPEN:
				s.open();
				return true;
			default:
				return false;
		}
	}

	/** Villager update of tick t, checked against the observed ambient sounds. */
	private boolean update(Hyp h, long t) {
		float p = h.sim.tick();
		if (h.sim.lost) return false;
		if (!Float.isNaN(p)) {
			if (h.ambientIdx >= ambients.size()) return false;
			Ambient a = ambients.get(h.ambientIdx);
			if (Math.abs(a.tick - t) > ambientTol || !same(a.pitch, p)) return false;
			h.ambientIdx++;
		} else if (h.ambientIdx < ambients.size()) {
			Ambient a = ambients.get(h.ambientIdx);
			if (a.tick + ambientTol <= t) return false; // heard a sound this hypothesis never made
		}
		return true;
	}

	private List<Hyp> compact(List<Hyp> list) {
		LinkedHashMap<String, Hyp> map = new LinkedHashMap<>();
		int best = Integer.MAX_VALUE;
		for (Hyp h : list) {
			map.merge(h.sim.key() + "|" + h.applied + "|" + h.ambientIdx, h, (a, b) -> b.offBy < a.offBy ? b : a);
			// Hypotheses still waiting for an event would look better than they are.
			if (h.applied.cardinality() == events.size()) best = Math.min(best, h.offBy);
		}
		List<Hyp> out = new ArrayList<>(map.values());
		if (best != Integer.MAX_VALUE) {
			final int limit = best + maxExtraOff;
			out.removeIf(h -> h.offBy >= limit);
		}
		if (out.size() > maxHyps) {
			truncated = true;
			out = new ArrayList<>(out.subList(0, maxHyps));
		}
		return out;
	}

	/** Adds hypotheses whose paused reset timer is up to {@code by} ticks off; no sound reveals it. */
	public void spreadResetTimers(int by) {
		List<Hyp> out = new ArrayList<>();
		for (Hyp h : hyps) {
			for (int d = -by; d <= by; d++) {
				if (h.sim.resetTimer + d <= 0) continue;
				Hyp c = h.copy();
				c.sim.resetTimer += d;
				out.add(c);
			}
		}
		hyps = compact(out);
	}

	/** Removes all hypotheses (state lost). */
	public void clear() {
		hyps.clear();
	}

	/** Applies a mutation to every hypothesis (for example known offers context). */
	public void forEach(java.util.function.Consumer<Simulator> fn) {
		for (Hyp h : hyps) fn.accept(h.sim);
	}

	/**
	 * Finds a future tick in [{@code minTick}, {@code minTick + maxScan}] where clicking
	 * the payment slot best splits the remaining hypotheses (minimizing the largest
	 * equivalence bucket of resulting pitches). Returns -1 if already unique or empty.
	 */
	public long optimalClickTick(long minTick, int maxScan) {
		if (hyps.size() <= 1) return -1L;
		// Cap sample size so this stays instantaneous (< 2 ms) even with hundreds of hypotheses.
		int limit = Math.min(hyps.size(), 256);
		List<Simulator> sims = new ArrayList<>(limit);
		int step = Math.max(1, hyps.size() / limit);
		for (int i = 0; i < hyps.size() && sims.size() < limit; i += step) {
			Simulator c = hyps.get(i).sim.copy();
			while (c.now < minTick && !c.lost) c.tick();
			if (!c.lost) sims.add(c);
		}
		if (sims.size() <= 1) return -1L;

		long bestTick = minTick;
		int bestWorstBucket = sims.size();
		java.util.HashMap<Integer, Integer> buckets = new java.util.HashMap<>();
		for (int offset = 0; offset <= maxScan; offset++) {
			buckets.clear();
			int silent = 0;
			for (Simulator s : sims) {
				Simulator c = s.copy();
				float p = c.click();
				if (Float.isNaN(p)) {
					silent++;
				} else {
					int bits = Float.floatToIntBits(p);
					buckets.merge(bits, 1, Integer::sum);
				}
			}
			int worst = silent;
			for (int v : buckets.values()) if (v > worst) worst = v;
			if (worst < bestWorstBucket) {
				bestWorstBucket = worst;
				bestTick = minTick + offset;
				if (worst <= 1) break;
			}
			for (Simulator s : sims) if (!s.lost) s.tick();
		}
		return bestTick;
	}
}
