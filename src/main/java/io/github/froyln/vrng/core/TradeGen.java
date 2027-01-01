package io.github.froyln.vrng.core;

import java.util.List;
import java.util.Random;

/**
 * Access to the game's trade tables. The game side implements this with the real
 * vanilla trade lists so no trade table is hardcoded in the core.
 */
public interface TradeGen {
	/** Minimal RNG used by the simulator. */
	interface Rng {
		int nextBits(int bits);

		int nextInt(int bound);

		float nextFloat();
	}

	/** Result of one career level generation. */
	final class Result {
		public final List<Offer> offers;
		/** True when a trade entry could not be simulated (state is lost afterwards). */
		public final boolean incomplete;

		public Result(List<Offer> offers, boolean incomplete) {
			this.offers = offers;
			this.incomplete = incomplete;
		}
	}

	/** Number of careers of a profession (DEFAULT_TRADE_LIST_MAP[profession].length), or -1. */
	int careerCount(int profession);

	/** Runs the trade list entries of one career level (1-based career and level). */
	Result generate(Rng rng, int profession, int career, int level);

	/** java.util.Random view of a simulator RNG (all Random methods go through next(bits)). */
	static Random asRandom(final Rng rng) {
		return new Random(0L) {
			private static final long serialVersionUID = 1L;

			@Override
			protected int next(int bits) {
				return rng.nextBits(bits);
			}
		};
	}
}
