package io.github.froyln.vrng.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Turns a run of observed click pitches into the initial set of villager hypotheses. */
public final class Crack {
	/** Number of click sounds fed to the lattice cracker. */
	public static final int CRACK_SOUNDS = 6;
	/** Minimum and maximum tick gap between click sounds that the cracker accepts. */
	public static final int MIN_GAP = 21, MAX_GAP = 75;

	private Crack() {
	}

	/**
	 * Cracks the RNG from click sounds.
	 *
	 * @param ticks   server ticks of the click sounds (ascending, gaps in [MIN_GAP, MAX_GAP])
	 * @param pitches exact pitches
	 * @return states right after the last click (before the villager update of its tick)
	 */
	public static Set<Long> seeds(long[] ticks, float[] pitches) {
		Set<Long> s = Cracker.crack(ticks, pitches, 2, 5);
		// 2..6 extra calls per gap are possible; both tick labels of a gap may be off by one.
		if (s.isEmpty()) s = Cracker.crack(ticks, pitches, 0, 8);
		return s;
	}

	/** {@link #spreadOrigin} returns hypotheses this many ticks after the given ones. */
	public static final long ORIGIN_SPAN = 2L;

	/**
	 * The label of the last cracked click can be a tick off like any other. Hypotheses that start a
	 * tick off fit most later sounds within their tolerance and could win with a wrong clock, so
	 * every start is tried. No sound can fall into the skipped ticks.
	 */
	public static List<Simulator> spreadOrigin(List<Simulator> hyps) {
		List<Simulator> out = new ArrayList<>(hyps.size() * 3);
		for (Simulator h : hyps) {
			for (int ticks = 1; ticks <= 3; ticks++) {
				Simulator s = h.copy();
				for (int i = 0; i < ticks; i++) s.tick();
				out.add(s);
			}
		}
		return out;
	}

	/**
	 * Expands seeds into full simulator hypotheses (sound timer, AI tick phase, look task
	 * timer and random tick divider are unknown). The GUI must be open (trading).
	 */
	public static List<Simulator> hypotheses(Set<Long> seeds, long tick, Simulator context) {
		List<Simulator> out = new ArrayList<>();
		for (long seed : seeds) {
			for (int phase = 0; phase < 3; ++phase) {
				for (int lk = -1; lk <= 79; ++lk) {
					for (int divider = 1; divider < 120; ++divider) {
						Simulator sim = context.copy();
						sim.seed = seed & Lcg.MASK;
						sim.ls = -80;
						sim.tc = phase;
						sim.lookActive = lk >= 0;
						sim.look = Math.max(lk, 0);
						sim.randomTickDivider = divider;
						sim.watchingPlayer = false;
						sim.watchingEntity = false;
						sim.trading = true;
						sim.lost = false;
						sim.now = tick;
						out.add(sim);
					}
				}
			}
		}
		return out;
	}
}
