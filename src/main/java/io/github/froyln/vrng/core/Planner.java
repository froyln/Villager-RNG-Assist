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
		/** The other choice (soonest vs widest), or null. */
		public Window alternative;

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
		long runStart = -1;
		List<Offer> runOffers = null;
		Offer runWanted = null;
		for (int i = 0; i <= horizon; ++i) {
			if ((i & 255) == 0 && cancel != null && cancel.getAsBoolean()) return link(best, soonest);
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
				if (soonest == null) soonest = w;
				if (best == null || w.width() > best.width()) best = w;
				if (w.width() >= minWidth) return link(w, soonest);
				runStart = -1;
				runOffers = null;
			}
			for (Simulator s : cur) {
				s.tick();
				if (s.lost) return link(best, soonest);
			}
		}
		return link(best, soonest);
	}

	private static Window link(Window chosen, Window soonest) {
		if (chosen != null && soonest != chosen) {
			chosen.alternative = soonest;
			soonest.alternative = chosen;
		}
		return chosen;
	}
}
