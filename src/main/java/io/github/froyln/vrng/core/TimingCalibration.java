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

	/** Records how far a real close was from the aimed moment (0 on target), which biasMs() had shifted. */
	public synchronized void recordResidualMs(double residualMs) {
		recordErrorMs(biasMs() + residualMs);
	}

	public synchronized double autoBiasMs() {
		double sum = 0.0;
		for (int i = 0; i < count; i++) sum += samples[i];
		return count == 0 ? 0.0 : sum / count;
	}

	/** Samples, oldest first, as a comma separated list. */
	public synchronized String serialize() {
		StringBuilder b = new StringBuilder();
		int start = count < MAX_SAMPLES ? 0 : cursor;
		for (int i = 0; i < count; i++) {
			if (i > 0) b.append(',');
			b.append(samples[(start + i) % MAX_SAMPLES]);
		}
		return b.toString();
	}

	public synchronized void restore(String text) {
		reset();
		if (text == null) return;
		for (String part : text.split(",")) {
			try {
				double v = Double.parseDouble(part.trim());
				if (!Double.isNaN(v)) recordErrorMs(v);
			} catch (NumberFormatException ignored) {
			}
		}
	}

	public synchronized double biasMs() {
		return autoBiasMs() + manualOffsetMs;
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
