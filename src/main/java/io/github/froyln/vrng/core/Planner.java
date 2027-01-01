package io.github.froyln.vrng.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Finds the server ticks at which closing the trade GUI makes the villager generate a
 * wanted offer, and groups them into windows of consecutive good ticks.
 */
public final class Planner {
	public static final class Window {
		/** First and last good close tick (inclusive). */
		public final long first, last;
		public final List<Offer> offers;
		public final Offer wanted;
		/** The other choice (soonest / widest / cheapest), or null. */
		public Window alternative;
		/** Human-readable label ("widest", "soonest", "cheapest"). */
		public String tag = "best";

		Window(long first, long last, List<Offer> offers, Offer wanted) {
			this.first = first;
			this.last = last;
			this.offers = offers;
			this.wanted = wanted;
		}

		public int width() {
			return (int) (last - first + 1);
		}

		public boolean contains(long tick) {
			return tick >= first && tick <= last;
		}

		/** Emerald cost of the wanted offer (lowest of primary/secondary emerald price), or 999. */
		public int emeraldCost() {
			if (wanted == null) return 999;
			// Enchanted book trades: id1=book(340), id2=emerald(388) or id1=emerald(388)
			if (wanted.id2 == 388) return wanted.n2;
			if (wanted.id1 == 388) return wanted.n1;
			return wanted.n1;
		}

		@Override
		public String toString() {
			return "close in ticks [" + first + ".." + last + "] (" + width() + " tick" + (width() == 1 ? "" : "s")
					+ ") -> " + offers;
		}
	}

	private Planner() {
	}

	/**
	 * Outcome of closing the GUI at tick {@code close} for every hypothesis. Returns the
	 * generated offers when all hypotheses agree, otherwise null.
	 */
	public static List<Offer> outcome(List<Simulator> atClose) {
		List<Offer> first = null;
		for (Simulator base : atClose) {
			Simulator s = base.copy();
			s.close();
			int limit = Math.max(0, s.resetTimer) + 4;
			for (int i = 0; i < limit && s.generated == null && !s.lost; ++i) s.tick();
			if (s.lost || s.generated == null) return null;
			if (first == null) first = s.generated.offers;
			else if (!first.equals(s.generated.offers)) return null;
		}
		return first;
	}

	/** What closing at tick {@code close} produces, given hypotheses at tick {@code close} or earlier. */
	public static List<Offer> outcomeAt(List<Simulator> sims, long close) {
		List<Simulator> at = new ArrayList<>();
		for (Simulator s : sims) {
			Simulator c = s.copy();
			while (c.now < close) {
				c.tick();
				if (c.lost) return null;
			}
			at.add(c);
		}
		return outcome(at);
	}

	/**
	 * Scans close ticks from {@code from} for {@code horizon} ticks.
	 *
	 * @param sims     hypotheses with the GUI open and needsInit set, all at the same tick &lt;= from
	 * @param minWidth preferred window width; the earliest window at least this wide wins,
	 *                 otherwise the widest window found
	 * @param cancel   polled to stop early
	 */
	public static Window search(List<Simulator> sims, long from, int horizon, Targets.Objective objective,
			List<Offer> current, int minWidth, java.util.function.BooleanSupplier cancel) {
		return search(sims, from, horizon, objective, current, minWidth, cancel, null, null);
	}

	/**
	 * Scans close ticks from {@code from} for {@code horizon} ticks, optionally reporting
	 * scan progress (0..100) and count of matching windows found so far.
	 */
	public static Window search(List<Simulator> sims, long from, int horizon, Targets.Objective objective,
			List<Offer> current, int minWidth, java.util.function.BooleanSupplier cancel,
			java.util.concurrent.atomic.AtomicInteger progressPct,
			java.util.concurrent.atomic.AtomicInteger windowsFound) {
		List<Simulator> cur = new ArrayList<>();
		for (Simulator s : sims) {
			Simulator c = s.copy();
			while (c.now < from) {
				c.tick();
				if (c.lost) return null;
			}
			cur.add(c);
		}
		Window best = null;
		Window soonest = null;
		Window cheapest = null;
		long runStart = -1;
		List<Offer> runOffers = null;
		Offer runWanted = null;
		int hSafe = Math.max(1, horizon);
		for (int i = 0; i <= horizon; ++i) {
			if ((i & 255) == 0) {
				if (progressPct != null) progressPct.set((int) ((100L * i) / hSafe));
				if (cancel != null && cancel.getAsBoolean()) return linkCycle(best, soonest, cheapest);
			}
			long t = from + i;
			List<Offer> out = i < horizon ? outcome(cur) : null;
			Offer wanted = out == null ? null : Targets.chosen(out, objective, current);
			boolean good = wanted != null;
			if (good && runStart < 0) {
				runStart = t;
				runOffers = out;
				runWanted = wanted;
			} else if (!good && runStart >= 0) {
				Window w = new Window(runStart, t - 1, runOffers, runWanted);
				if (windowsFound != null) windowsFound.incrementAndGet();
				if (soonest == null) soonest = w;
				if (cheapest == null || w.emeraldCost() < cheapest.emeraldCost()) cheapest = w;
				if (best == null || w.width() > best.width()
						|| (w.width() == best.width() && w.emeraldCost() < best.emeraldCost())) {
					best = w;
				}
				if (w.width() >= minWidth) {
					if (progressPct != null) progressPct.set(100);
					return linkCycle(w, soonest, cheapest);
				}
				runStart = -1;
				runOffers = null;
			}
			for (Simulator s : cur) {
				s.tick();
				if (s.lost) return linkCycle(best, soonest, cheapest);
			}
		}
		if (progressPct != null) progressPct.set(100);
		return linkCycle(best, soonest, cheapest);
	}

	/** Links distinct windows (primary -> soonest -> cheapest -> primary) into a cycle for F10. */
	private static Window linkCycle(Window primary, Window soonest, Window cheapest) {
		if (primary == null) return null;
		primary.tag = "widest";
		if (soonest != null && soonest != primary) soonest.tag = "soonest";
		if (cheapest != null && cheapest != primary && cheapest != soonest) cheapest.tag = "cheapest";
		List<Window> ring = new ArrayList<>(3);
		ring.add(primary);
		if (soonest != null && soonest != primary) ring.add(soonest);
		if (cheapest != null && cheapest != primary && cheapest != soonest) ring.add(cheapest);
		if (ring.size() > 1) {
			for (int i = 0; i < ring.size(); i++) {
				ring.get(i).alternative = ring.get((i + 1) % ring.size());
			}
		}
		return primary;
	}
}
