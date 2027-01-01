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
}
