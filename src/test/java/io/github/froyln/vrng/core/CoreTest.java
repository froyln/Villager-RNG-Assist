package io.github.froyln.vrng.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class CoreTest {
	@Test
	public void cracksKnownSeed() {
		long[] ticks = {2275, 2298, 2319, 2341, 2363};
		float[] pitches = {1.0666162F, 0.9660221F, 0.82506764F, 0.8746008F, 0.99071425F};
		assertTrue(Cracker.crack(ticks, pitches, 1, 7).contains(199938037544172L));
	}

	@Test
	public void predictsClientTick() {
		ClientTickPhase phase = new ClientTickPhase();
		for (int i = 0; i < 40; i++) phase.record(7_000_000L + i * 50_000_000L);
		assertEquals(5_007_000_000L, phase.nearestTick(5_000_000_000L), 1000L);
	}

	@Test
	public void calibrationSurvivesRestartAndIgnoresHits() {
		TimingCalibration a = new TimingCalibration();
		a.recordErrorMs(40);
		a.recordResidualMs(0);
		TimingCalibration b = new TimingCalibration();
		b.restore(a.serialize());
		assertEquals(40.0, b.biasMs(), 1e-9);
	}

	@Test
	public void reopenBefore40TicksPausesResetTimer() {
		Simulator s = new Simulator(123456789L, -80, 0, true, 40, 70);
		s.trading = true;
		s.needsInit = true;
		s.resetTimer = 40;
		s.now = 100L;
		java.util.List<Simulator> init = java.util.Collections.singletonList(s);
		Tracker t = new Tracker(init, 100L, 0, 0);
		t.addEvent(Tracker.CLOSE, new long[]{100L}, Float.NaN);
		t.addEvent(Tracker.OPEN, new long[]{115L}, Float.NaN);
		t.advanceTo(120L);
		assertEquals(1, t.size());
		Simulator after = t.sims().get(0);
		assertTrue(after.trading);
		assertTrue(after.needsInit);
		assertEquals(25, after.resetTimer);
	}

	@Test
	public void trackerToleratesPacketBoundaryTickJitter() {
		Simulator truth = new Simulator(987654321L, -80, 1, true, 40, 70);
		truth.now = 500L;
		Simulator copy = truth.copy();
		// Advance truth 25 ticks, then simulate a click at tick 525 followed by ticks 525..527
		for (int i = 0; i < 25; i++) truth.tick();
		float clickPitch = truth.click();
		assertTrue(!Float.isNaN(clickPitch));
		for (int i = 0; i < 3; i++) truth.tick();

		// Feed the click to Tracker with a +1 tick packet-boundary error (labeled 526, candidates 525..527)
		Tracker t = new Tracker(java.util.Collections.singletonList(copy), 500L, 1, 0);
		t.addEvent(Tracker.CLICK, new long[]{525L, 526L, 527L}, clickPitch);
		t.advanceTo(528L);
		assertEquals(1, t.size());
		assertEquals(truth.seed, t.sims().get(0).seed);
	}

	@Test
	public void optimalClickTickFindsSplittingTick() {
		Simulator a = new Simulator(111111111L, -80, 0, true, 40, 25);
		Simulator b = new Simulator(111111111L, -80, 0, true, 40, 70);
		a.now = 100L;
		b.now = 100L;
		Tracker t = new Tracker(java.util.Arrays.asList(a, b), 100L, 0, 0);
		long opt = t.optimalClickTick(121L, 60);
		// randomTickDivider fires at tick 125 on 'a' (consuming nextInt(50)), so clicking >= 126 splits them!
		assertTrue("expected optimal tick >= 125, got " + opt, opt >= 125L && opt <= 181L);
	}

	@Test
	public void plannerFindsWindowAndMatchesSimulatedClose() {
		// Synthetic trade generator: produces Unbreaking III enchanted book whenever nextInt(8) == 0.
		Simulator.trades = new TradeGen() {
			@Override
			public int careerCount(int profession) {
				return 1;
			}

			@Override
			public Result generate(Rng rng, int profession, int career, int level) {
				boolean good = rng.nextInt(8) == 0;
				int price = 10 + rng.nextInt(20);
				Offer o = new Offer(340, 0, 1, 388, 0, price, Targets.enchantedBookId, 0, 1,
						good ? new int[]{34, 3} : new int[]{16, 1});
				return new Result(java.util.Collections.singletonList(o), false);
			}
		};
		try {
			Simulator truth = new Simulator(555555555L, -80, 0, true, 40, 50);
			truth.profession = 1;
			truth.career = 1;
			truth.level = 1;
			truth.trading = true;
			truth.needsInit = true;
			truth.resetTimer = 40;
			truth.now = 1000L;

			Targets.Objective obj = Targets.parse("unbreaking3");
			Planner.Window win = Planner.search(
					java.util.Collections.singletonList(truth.copy()),
					1020L, 2000, obj, java.util.Collections.emptyList(), 2, () -> false);
			assertTrue("expected a matching close window", win != null);
			assertTrue(win.first >= 1020L);

			// Replay closing on win.first on the truth simulator and confirm we get the exact wanted book!
			while (truth.now < win.first) truth.tick();
			truth.close();
			for (int i = 0; i < 45 && truth.generated == null; i++) truth.tick();
			assertTrue(truth.generated != null);
			assertTrue(Targets.chosen(truth.generated.offers, obj, java.util.Collections.emptyList()) != null);
		} finally {
			Simulator.trades = null;
		}
	}

	@Test
	public void targetShorthandPriceCapsWork() {
		Targets.Objective obj = Targets.parse("mending:14,unbreaking3:20");
		Offer cheapMending = new Offer(340, 0, 1, 388, 0, 12, Targets.enchantedBookId, 0, 1, new int[]{70, 1});
		Offer priceyMending = new Offer(340, 0, 1, 388, 0, 22, Targets.enchantedBookId, 0, 1, new int[]{70, 1});
		Offer cheapUnb = new Offer(340, 0, 1, 388, 0, 20, Targets.enchantedBookId, 0, 1, new int[]{34, 3});
		assertTrue(obj.matches(cheapMending));
		assertTrue(!obj.matches(priceyMending));
		assertTrue(obj.matches(cheapUnb));
		assertTrue(Targets.isBookOnly("mending:14,unbreaking3:20"));
		assertTrue(!Targets.isBookOnly("mending:14,tool:278:15:32:3"));
	}

	@Test
	public void tradeFirstUseGuaranteedAndSkipsNextInt5() {
		Simulator a = new Simulator(4242424242L, -80, 0, true, 40, 70);
		a.toolUses = 0;
		long callsBefore = a.calls;
		a.trade();
		// 2 nextFloat (pitch) + 1 nextInt(4) = 3 calls; nextInt(5) must NOT be called when toolUses becomes 1!
		assertEquals(callsBefore + 3, a.calls);
		assertTrue(a.needsInit);
		assertEquals(40, a.resetTimer);

		Simulator b = new Simulator(4242424242L, -80, 0, true, 40, 70);
		b.toolUses = 1;
		long callsBeforeB = b.calls;
		b.trade();
		// 2 nextFloat + 1 nextInt(4) + 1 nextInt(5) = 4 calls (or more if rejection, >= 4)
		assertTrue(b.calls >= callsBeforeB + 4);
	}

	@Test
	public void remoteClockLocksOn20TickPeriodicUpdates() {
		RemoteClock.clear();
		assertTrue(!RemoteClock.ready());
		RemoteClock.anchor(1001L, 1_000_000_000L);
		assertTrue(!RemoteClock.ready());
		RemoteClock.anchor(1021L, 2_000_000_000L);
		assertTrue(RemoteClock.ready());
		assertEquals(1021L, RemoteClock.tickNow(2_000_000_000L));
		assertEquals(1022L, RemoteClock.tickNow(2_050_000_000L));
		assertTrue(RemoteClock.fresh(2_500_000_000L, 2_500_000_000L));
		assertTrue(!RemoteClock.fresh(5_000_000_000L, 2_500_000_000L));
		RemoteClock.clear();
	}

	@Test
	public void fullEndToEndCrackNarrowTradePlanAndVerify() {
		Simulator.trades = new TradeGen() {
			@Override
			public int careerCount(int profession) {
				return 1;
			}

			@Override
			public Result generate(Rng rng, int profession, int career, int level) {
				boolean mending = rng.nextInt(10) == 0;
				int price = 10 + rng.nextInt(15);
				Offer o = new Offer(340, 0, 1, 388, 0, price, Targets.enchantedBookId, 0, 1,
						mending ? new int[]{70, 1} : new int[]{34, 2});
				return new Result(java.util.Collections.singletonList(o), false);
			}
		};
		try {
			// Ground-truth villager with an unknown seed and unknown internal timers
			Simulator truth = new Simulator(0x123456789ABCL, -80, 2, true, 53, 87);
			truth.profession = 1;
			truth.career = 1;
			truth.level = 1;
			truth.trading = true;
			truth.toolUses = 0;
			truth.maxTradeUses = 7;
			truth.now = 500L;

			// 1) Simulate 6 human-spaced clicks (~31 ticks apart)
			long[] ticks = new long[Crack.CRACK_SOUNDS];
			float[] pitches = new float[Crack.CRACK_SOUNDS];
			for (int i = 0; i < Crack.CRACK_SOUNDS; i++) {
				for (int k = 0; k < 31; k++) truth.tick();
				ticks[i] = truth.now;
				pitches[i] = truth.click();
				assertTrue(!Float.isNaN(pitches[i]));
			}
			// Note: after ticks[last], truth.now == origin, BEFORE truth.tick() for tick origin.

			// 2) Crack seed from the 6 pitches
			java.util.Set<Long> seeds = Crack.seeds(ticks, pitches);
			assertTrue("expected cracked seeds to include truth.seed", seeds.contains(truth.seed));

			// 3) Expand into hypotheses & narrow using optimalClickTick
			Simulator ctx = new Simulator(0L, -80, 0, true, 40, 70);
			ctx.profession = 1;
			ctx.career = 1;
			ctx.level = 1;
			ctx.toolUses = 0;
			ctx.maxTradeUses = 7;
			long origin = ticks[ticks.length - 1];
			Tracker tracker = new Tracker(Crack.hypotheses(seeds, origin, ctx), origin, 0, 0);

			int clicks = 0;
			while (!tracker.unique() && clicks < 15) {
				long nextClick = Math.max(truth.now + 25L, tracker.optimalClickTick(truth.now + 25L, 60));
				while (truth.now < nextClick) truth.tick();
				float p = truth.click();
				assertTrue(!Float.isNaN(p));
				truth.tick(); // advance truth through tick nextClick to match tracker.advanceTo(nextClick + 1)
				tracker.addEvent(Tracker.CLICK, new long[]{nextClick}, p);
				tracker.advanceTo(nextClick + 1L);
				clicks++;
			}
			assertTrue("expected tracker to converge to unique state", tracker.unique());
			assertEquals(truth.seed, tracker.sims().get(0).seed);

			// 4) Player takes trade (keeping GUI open)
			for (int k = 0; k < 10; k++) truth.tick();
			long tradeTick = truth.now;
			float tradePitch = truth.trade();
			truth.tick(); // advance truth through tradeTick to match tracker.advanceTo(tradeTick + 1)
			tracker.addEvent(Tracker.TRADE, new long[]{tradeTick}, tradePitch);
			tracker.advanceTo(tradeTick + 1L);
			assertTrue(tracker.unique());
			assertTrue(tracker.sims().get(0).needsInit);

			// 5) Plan a Mending <= 20 window and verify closing on truth produces Mending <= 20!
			Targets.Objective obj = Targets.parse("mending:20");
			Planner.Window win = Planner.search(tracker.sims(), tradeTick + 20L, 2000, obj,
					java.util.Collections.emptyList(), 2, () -> false);
			assertTrue("expected a Mending <= 20 close window", win != null);
			while (truth.now < win.first) truth.tick();
			truth.close();
			for (int i = 0; i < 45 && truth.generated == null; i++) truth.tick();
			assertTrue(truth.generated != null);
			Offer got = Targets.chosen(truth.generated.offers, obj, java.util.Collections.emptyList());
			assertTrue("expected generated offer to match Mending <= 20", got != null);
		} finally {
			Simulator.trades = null;
		}
	}

	@Test
	public void gameClockRttMatchesActionIdAcrossOverlappingClicks() {
		io.github.froyln.vrng.game.GameClock.clear();
		// Click 1 (action 10) at t=1000ms, Click 2 (action 11) at t=1060ms; Confirm for action 10 arrives at t=1080ms.
		io.github.froyln.vrng.game.GameClock.onClientSendClick(2, (short) 10, 1_000_000_000L);
		io.github.froyln.vrng.game.GameClock.onClientSendClick(15, (short) 11, 1_060_000_000L);
		// Deposit click into slot 15 must NOT clobber lastResultClickNs!
		assertEquals(1_000_000_000L, io.github.froyln.vrng.game.GameClock.lastResultClickNs);
		io.github.froyln.vrng.game.GameClock.onMenuConfirmPacket((short) 10, false, 1_080_000_000L);
		// True RTT for action 10 is 80ms, NOT 20ms (1080 - 1060).
		assertEquals(80L, io.github.froyln.vrng.game.GameClock.measuredRttMs());
		io.github.froyln.vrng.game.GameClock.clear();
	}

	@Test
	public void gameClockMonotonicSoundCursorSurvivesTrim() {
		io.github.froyln.vrng.game.GameClock.clear();
		long cursor = io.github.froyln.vrng.game.GameClock.soundTotalCount();
		for (int i = 0; i < 4200; i++) {
			io.github.froyln.vrng.game.GameClock.onSoundPacket("entity.villager.yes", 1.0f, 0, 0, 0, true, i * 1_000_000L);
			if (i == 4100) {
				long[] next = new long[1];
				io.github.froyln.vrng.game.GameClock.soundsSince(cursor, next);
				cursor = next[0];
			}
		}
		long[] next = new long[1];
		java.util.List<io.github.froyln.vrng.game.GameClock.SoundRecord> tail =
				io.github.froyln.vrng.game.GameClock.soundsSince(cursor, next);
		assertEquals(99, tail.size());
		assertEquals(4200L, next[0]);
		io.github.froyln.vrng.game.GameClock.clear();
	}

	@Test
	public void tradeIsOnlyDecidedOnceAllCandidateTicksAreSimulated() {
		Simulator truth = new Simulator(4242424242L, -80, 0, true, 40, 70);
		truth.now = 100L;
		Tracker t = new Tracker(java.util.Collections.singletonList(truth.copy()), 100L, 1, 0);
		for (int i = 0; i < 10; i++) truth.tick();
		t.addEvent(Tracker.TRADE, new long[]{109L, 110L, 111L}, truth.trade());
		// The client hears the sound during tick 110 but may only simulate older ticks.
		t.advanceTo(109L);
		assertTrue(t.pendingEvents());
		assertTrue(!t.sims().get(0).needsInit);
		t.advanceTo(112L);
		assertTrue(!t.pendingEvents());
		assertEquals(1, t.size());
		assertTrue(t.sims().get(0).needsInit);
		assertEquals(1, t.sims().get(0).toolUses);
	}

	@Test
	public void closeTickIncludesTheRoundTrip() {
		io.github.froyln.vrng.game.GameClock.clear();
		long s = 1_000_000_000L;
		io.github.froyln.vrng.game.GameClock.onWorldTimePacket(1000L, 0L, false, s);
		io.github.froyln.vrng.game.GameClock.onWorldTimePacket(1020L, 20L, false, 2 * s);
		long send = 2 * s + 60_000_000L;
		io.github.froyln.vrng.game.GameClock.onClientSendClose(send);
		long noPing = io.github.froyln.vrng.game.GameClock.lastClientCloseEstTick;
		// 300 ms of ping is 6 ticks; it must be neither ignored nor capped.
		io.github.froyln.vrng.game.GameClock.onClientSendClick(0, (short) 1, 2 * s);
		io.github.froyln.vrng.game.GameClock.onMenuConfirmPacket((short) 1, false, 2 * s + 320_000_000L);
		io.github.froyln.vrng.game.GameClock.tabPingMs = 300L;
		io.github.froyln.vrng.game.GameClock.onClientSendClose(send);
		assertEquals(noPing + 6L, io.github.froyln.vrng.game.GameClock.lastClientCloseEstTick);
		io.github.froyln.vrng.game.GameClock.clear();
	}

	@Test
	public void clickSoundsSurviveJitterAroundTheTickStart() {
		RemoteClock.clear();
		RemoteClock.anchor(1001L, 1_000_000_000L);
		RemoteClock.anchor(1021L, 2_000_000_000L);
		for (long jitterMs = -15L; jitterMs <= 25L; jitterMs += 5L) {
			assertEquals(1025L, RemoteClock.soundTick(2_200_000_000L + jitterMs * 1_000_000L));
		}
		RemoteClock.clear();
	}

	@Test
	public void oneLateTimePacketDoesNotMoveTheClock() {
		RemoteClock.clear();
		long s = 1_000_000_000L, late = 120_000_000L;
		RemoteClock.anchor(1000L, s);
		RemoteClock.anchor(1020L, 2 * s);
		long before = RemoteClock.startOf(1100L);
		RemoteClock.anchor(1040L, 3 * s + late);
		assertEquals(before, RemoteClock.startOf(1100L));
		// Late again: the server really lost time.
		RemoteClock.anchor(1060L, 4 * s + late);
		assertEquals(before + late, RemoteClock.startOf(1100L));
		RemoteClock.clear();
	}

	@Test
	public void cracksWithEveryTickLabelOffByOne() {
		java.util.Random r = new java.util.Random(5);
		for (int run = 0; run < 20; run++) {
			Simulator truth = new Simulator(r.nextLong(), -80, r.nextInt(3), true, 1 + r.nextInt(79), 1 + r.nextInt(119));
			long[] ticks = new long[Crack.CRACK_SOUNDS];
			float[] pitches = new float[Crack.CRACK_SOUNDS];
			for (int i = 0; i < ticks.length; i++) {
				int gap = 25 + r.nextInt(25);
				for (int k = 0; k < gap; k++) truth.tick();
				ticks[i] = truth.now + r.nextInt(3) - 1;
				pitches[i] = truth.click();
			}
			assertTrue("run " + run, Crack.seeds(ticks, pitches).contains(truth.seed));
		}
	}

	@Test
	public void locksAgainAfterCloseAndReopenWithUncertainTicks() {
		java.util.Random r = new java.util.Random(7);
		int runs = 0;
		for (int run = 0; run < 60; run++) {
			Simulator truth = new Simulator(r.nextLong(), -80, r.nextInt(3), true, 30, 60);
			truth.now = 100L;
			truth.needsInit = true;
			truth.resetTimer = 40;
			Tracker t = new Tracker(java.util.Collections.singletonList(truth.copy()), 100L, 1, 0);
			t.addEvent(Tracker.CLOSE, new long[]{109L, 110L, 111L}, Float.NaN);
			t.addEvent(Tracker.OPEN, new long[]{124L, 125L, 126L}, Float.NaN);
			while (truth.now < 110L) truth.tick();
			truth.close();
			while (truth.now < 125L) truth.tick();
			truth.open();
			if (truth.lost) continue; // started walking: not a tracker matter
			for (int c = 0; c < 6; c++) {
				for (int k = 0; k < 30; k++) truth.tick();
				long at = truth.now;
				t.addEvent(Tracker.CLICK, new long[]{at - 1L, at, at + 1L}, truth.click());
				t.advanceTo(at + 2L);
			}
			runs++;
			assertTrue("run " + run, t.unique());
			assertTrue(t.sims().stream().anyMatch(s -> s.resetTimer == truth.resetTimer));
		}
		assertTrue(runs > 30);
	}

	@Test
	public void paymentSoundIsNotMistakenForTheTradeOnSlowServers() {
		io.github.froyln.vrng.game.GameClock.clear();
		long ms = 1_000_000L, t0 = 1_000L * ms;
		io.github.froyln.vrng.game.GameClock.onClientSendClick(0, (short) 1, t0);
		io.github.froyln.vrng.game.GameClock.onMenuConfirmPacket((short) 1, false, t0 + 200 * ms);
		// Result clicked 150 ms after paying: the payment's sound arrives after that click.
		io.github.froyln.vrng.game.GameClock.onClientSendClick(2, (short) 2, t0 + 150 * ms);
		io.github.froyln.vrng.game.GameClock.onSoundPacket("entity.villager.yes", 1f, 0, 0, 0, false, t0 + 210 * ms);
		io.github.froyln.vrng.game.GameClock.onSoundPacket("entity.villager.yes", 1f, 0, 0, 0, false, t0 + 360 * ms);
		java.util.List<io.github.froyln.vrng.game.GameClock.SoundRecord> heard =
				io.github.froyln.vrng.game.GameClock.soundsSince(0L, new long[1]);
		assertTrue(!heard.get(0).trade);
		assertTrue(heard.get(1).trade);
		io.github.froyln.vrng.game.GameClock.clear();
	}

	@Test
	public void heldRightClickKeepsTheFirstReopenTick() {
		io.github.froyln.vrng.game.GameClock.clear();
		long s = 1_000_000_000L;
		io.github.froyln.vrng.game.GameClock.onWorldTimePacket(1000L, 0L, true, s);
		io.github.froyln.vrng.game.GameClock.onWorldTimePacket(1020L, 20L, true, 2 * s);
		io.github.froyln.vrng.game.GameClock.onClientSendInteract(7, 2 * s);
		io.github.froyln.vrng.game.GameClock.onClientSendClose(2 * s + 100_000_000L);
		io.github.froyln.vrng.game.GameClock.onClientSendInteract(7, 2 * s + 500_000_000L);
		long first = io.github.froyln.vrng.game.GameClock.lastClientInteractEstTick;
		io.github.froyln.vrng.game.GameClock.onClientSendInteract(7, 2 * s + 700_000_000L);
		assertEquals(first, io.github.froyln.vrng.game.GameClock.lastClientInteractEstTick);
		assertEquals(io.github.froyln.vrng.game.GameClock.lastClientCloseEstTick + 8L, first);
		io.github.froyln.vrng.game.GameClock.clear();
	}

	@Test
	public void timeOfDayFollowsTheTickOfItsPacket() {
		io.github.froyln.vrng.game.GameClock.clear();
		io.github.froyln.vrng.game.GameClock.onWorldTimePacket(5000L, 12000L, true, 1_000_000_000L);
		assertEquals(12019L, io.github.froyln.vrng.game.GameClock.timeOfDayAt(5020L));
		io.github.froyln.vrng.game.GameClock.onWorldTimePacket(5020L, -12000L, true, 2_000_000_000L);
		assertEquals(12000L, io.github.froyln.vrng.game.GameClock.timeOfDayAt(5050L));
		io.github.froyln.vrng.game.GameClock.clear();
	}

	@Test
	public void locksWithTickToleranceWhenFollowingTheClickHint() {
		java.util.Random r = new java.util.Random(3);
		for (int run = 0; run < 3; run++) {
			Simulator truth = new Simulator(r.nextLong(), -80, r.nextInt(3), true, 1 + r.nextInt(79), 1 + r.nextInt(119));
			truth.now = 500L;
			Simulator ctx = new Simulator(0L, -80, 0, true, 40, 70);
			Tracker t = new Tracker(Crack.hypotheses(java.util.Collections.singleton(truth.seed), 500L, ctx), 500L, 1, 0);
			int clicks = 0;
			while (!t.unique() && t.size() > 0 && clicks < 25) {
				long next = Math.max(truth.now + 22L, t.optimalClickTick(truth.now + 22L, 80));
				while (truth.now < next) hear(truth, t);
				long at = truth.now;
				t.addEvent(Tracker.CLICK, new long[]{at - 1L, at, at + 1L}, truth.click());
				for (int i = 0; i < 6; i++) hear(truth, t);
				t.advanceTo(at + 2L);
				clicks++;
			}
			assertTrue("run " + run + " after " + clicks + " clicks", t.unique());
			while (truth.now > t.now()) t.advanceTo(truth.now);
			assertEquals(truth.seed, t.sims().get(0).seed);
		}
	}

	private static void hear(Simulator truth, Tracker t) {
		long at = truth.now;
		float ambient = truth.tick();
		if (!Float.isNaN(ambient)) t.addAmbient(at, ambient);
	}

	@Test
	public void idleSoundWhileTradingIsNotAClick() {
		io.github.froyln.vrng.game.GameClock.clear();
		for (String n : new String[]{"trading", "ambient", "yes", "no"}) {
			io.github.froyln.vrng.game.GameClock.onSoundPacket("entity.villager." + n, 1f, 0, 0, 0, true, 1L);
		}
		java.util.List<io.github.froyln.vrng.game.GameClock.SoundRecord> s =
				io.github.froyln.vrng.game.GameClock.soundsSince(0L, new long[1]);
		for (int i = 0; i < 4; i++) {
			assertEquals(i < 2, s.get(i).isAmbient());
			assertEquals(i >= 2, s.get(i).isTradeOrClick());
		}
		io.github.froyln.vrng.game.GameClock.clear();
	}

	@Test
	public void lateResultClickMakesASlotSoundBeforeTheTrade() {
		Simulator truth = new Simulator(31337L, -80, 0, true, 40, 70);
		truth.now = 100L;
		Tracker t = new Tracker(java.util.Collections.singletonList(truth.copy()), 100L, 1, 0);
		for (int i = 0; i < 40; i++) truth.tick();
		long at = truth.now;
		// Vanilla order, checked against the real TradeResultSlot: slot update, then trade.
		t.addEvent(Tracker.TRADE, new long[]{at - 1L, at, at + 1L}, truth.click());
		t.addEvent(Tracker.TRADE, new long[]{at - 1L, at, at + 1L}, truth.trade());
		t.advanceTo(at + 2L);
		assertEquals(1, t.size());
		assertEquals(1, t.sims().get(0).toolUses);
		while (truth.now < t.now()) truth.tick();
		assertEquals(truth.seed, t.sims().get(0).seed);
	}

	@Test
	public void calibrationConvergesInsteadOfDrifting() {
		TimingCalibration c = new TimingCalibration();
		double landed = 0.0;
		for (int i = 0; i < 40; i++) {
			// Player is always 30 ms late against the cue, which plays biasMs early.
			landed = 30.0 - c.biasMs();
			c.recordResidualMs(landed);
		}
		assertEquals(0.0, landed, 1e-6);
		c.setManualOffsetMs(10.0);
		for (int i = 0; i < 40; i++) c.recordResidualMs(30.0 - c.biasMs());
		assertEquals("manual offset must keep its effect", 40.0, c.biasMs(), 1e-6);
	}

	@Test
	public void loneVillagerNeverStartsWatchingAMob() {
		Simulator s = new Simulator(99L, -80, 0, false, 0, 60);
		s.mobNear = false;
		for (int i = 0; i < 20000; i++) {
			s.tick();
			assertTrue(!s.watchingEntity);
		}
	}

	@Test
	public void thunderstormAtNoonCountsAsNight() {
		// At night the villager rolls once more per scan, to go indoors.
		assertEquals(callsAfterClose(true, false), callsAfterClose(false, false));
		assertTrue(callsAfterClose(true, true) > callsAfterClose(true, false));
	}

	private static long callsAfterClose(boolean rain, boolean thunder) {
		Simulator s = new Simulator(5L, -80, 0, false, 0, 110);
		s.worldTime = 6000L;
		s.raining = rain;
		s.thundering = thunder;
		s.close();
		s.tick();
		return s.calls;
	}

	@Test
	public void uncertainResetTimersAreAllKept() {
		Simulator s = new Simulator(1L, -80, 0, true, 40, 70);
		s.needsInit = true;
		s.resetTimer = 2;
		Tracker t = new Tracker(java.util.Collections.singletonList(s), 0L, 1, 0);
		t.spreadResetTimers(2);
		int[] timers = t.sims().stream().mapToInt(x -> x.resetTimer).sorted().toArray();
		org.junit.Assert.assertArrayEquals(new int[]{1, 2, 3, 4}, timers);
		assertTrue(t.unique());
	}

	@Test
	public void tabPingRemovesTheTickWaitFromTheMeasuredPing() {
		io.github.froyln.vrng.game.GameClock.clear();
		io.github.froyln.vrng.game.GameClock.remote = true;
		io.github.froyln.vrng.game.GameClock.onClientSendClick(0, (short) 1, 1_000_000_000L);
		io.github.froyln.vrng.game.GameClock.onMenuConfirmPacket((short) 1, false, 1_120_000_000L);
		long[][] tabAndRtt = {{80, 80}, {300, 120}, {70, 70}, {10, 100}, {0, 100}};
		for (long[] c : tabAndRtt) {
			io.github.froyln.vrng.game.GameClock.tabPingMs = c[0];
			assertEquals(c[1], io.github.froyln.vrng.game.GameClock.rttMs());
		}
		io.github.froyln.vrng.game.GameClock.clear();
	}

	@Test
	public void clockFollowsASlowServer() {
		RemoteClock.clear();
		long arrival = 0L;
		for (int i = 0; i < 15; i++) {
			arrival = i * 20L * 1_000_000_000L / 19L; // steady 19 TPS
			RemoteClock.anchor(1000L + 20L * i, arrival);
		}
		assertEquals(1280L, RemoteClock.soundTick(arrival));
		assertEquals(0L, (arrival - RemoteClock.startOf(1280L)) / 10_000_000L);
		assertEquals(19.0, RemoteClock.tps(), 0.05);
		RemoteClock.clear();
	}

	@Test
	public void pauseMovesTheClockAtOnce() {
		RemoteClock.clear();
		long s = 1_000_000_000L;
		for (int i = 0; i < 3; i++) RemoteClock.anchor(1000L + 20L * i, i * s);
		RemoteClock.anchor(1060L, 33 * s); // 30 s pause
		assertEquals(1060L, RemoteClock.soundTick(33 * s));
		assertEquals(20.0, RemoteClock.tps(), 1e-9);
		RemoteClock.clear();
	}

	@Test
	public void brokenToolTargetsAreRejectedWhenParsed() {
		Targets.parse("tool:278:15:32:3:34:3");
		for (String bad : new String[]{"tool:278:15:abc:3", "tool:278:15:32"}) {
			try {
				Targets.parse(bad);
				org.junit.Assert.fail(bad);
			} catch (IllegalArgumentException expected) {
				// good
			}
		}
	}

	@Test
	public void wrongLabelOfTheLastCrackedClickStillLocksRight() {
		java.util.Random r = new java.util.Random(12L);
		for (int run = 0; run < 6; run++) {
			Simulator truth = new Simulator(r.nextLong(), -80, r.nextInt(3), true, 1 + r.nextInt(79), 1 + r.nextInt(119));
			truth.now = 500L;
			truth.click();
			long label = 500L + (run % 2 == 0 ? 1L : -1L);
			java.util.List<Simulator> start = Crack.spreadOrigin(Crack.hypotheses(
					java.util.Collections.singleton(truth.seed), label, new Simulator(0L, -80, 0, true, 40, 70)));
			Tracker t = new Tracker(start, label + Crack.ORIGIN_SPAN, 2, 0);
			for (int click = 0; click < 40 && !(t.unique() && !t.pendingEvents()); click++) {
				for (int i = 28 + r.nextInt(15); i > 0; i--) hear(truth, t);
				long at = truth.now;
				t.addEvent(Tracker.CLICK, new long[]{at - 1L, at, at + 1L}, truth.click());
				for (int i = 0; i < 8; i++) hear(truth, t);
				t.advanceTo(at + 3L);
			}
			assertTrue("run " + run, t.unique());
			t.advanceTo(truth.now);
			assertEquals("run " + run, truth.seed, t.sims().get(0).seed);
		}
	}
}
