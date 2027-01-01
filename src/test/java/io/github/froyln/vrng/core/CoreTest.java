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
}
