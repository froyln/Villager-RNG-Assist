package io.github.froyln.vrng.core;

/**
 * Tracks the player's measured reaction/rhythm bias (in milliseconds) from practice mode
 * and real close attempts, so the visual/audio countdown can automatically compensate.
 *
 * <p>Positive bias means the player tends to press LATE (after the target beat), so the
 * countdown shifts slightly earlier by {@link #biasMs()} to center their presses on the window.
 */
public final class TimingCalibration {
	private static final int MAX_SAMPLES = 16;
	private final double[] samples = new double[MAX_SAMPLES];
	private int count;
	private int cursor;
	private double manualOffsetMs;

	public synchronized void recordErrorMs(double errorMs) {
		// Ignore extreme outliers (> 350 ms) that indicate distraction or abort.
		if (Math.abs(errorMs) > 350.0) return;
		samples[cursor] = errorMs;
		cursor = (cursor + 1) % MAX_SAMPLES;
		if (count < MAX_SAMPLES) count++;
	}

	public synchronized double biasMs() {
		if (count == 0) return manualOffsetMs;
		double sum = 0.0;
		for (int i = 0; i < count; i++) sum += samples[i];
		return (sum / count) + manualOffsetMs;
	}

	public synchronized int sampleCount() {
		return count;
	}

	public synchronized void setManualOffsetMs(double ms) {
		this.manualOffsetMs = Math.max(-200.0, Math.min(200.0, ms));
	}

	public synchronized double manualOffsetMs() {
		return manualOffsetMs;
	}

	public synchronized void reset() {
		count = 0;
		cursor = 0;
	}
}
