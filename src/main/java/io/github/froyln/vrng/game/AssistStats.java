package io.github.froyln.vrng.game;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;

/** Summarizes lifetime close accuracy from config/villager_rng_assist_closes.csv. */
public final class AssistStats {
	public final int attempts;
	public final int hits;
	public final double avgAbsErrorMs;

	private AssistStats(int attempts, int hits, double avgAbsErrorMs) {
		this.attempts = attempts;
		this.hits = hits;
		this.avgAbsErrorMs = avgAbsErrorMs;
	}

	public static AssistStats load() {
		File log = new File("config", "villager_rng_assist_closes.csv");
		if (!log.isFile()) return new AssistStats(0, 0, 0.0);
		int total = 0, hits = 0;
		double absSum = 0.0;
		try (BufferedReader br = new BufferedReader(new FileReader(log))) {
			String line;
			boolean first = true;
			while ((line = br.readLine()) != null) {
				if (first) {
					first = false;
					if (line.startsWith("time_ms")) continue;
				}
				String[] p = line.split(",");
				if (p.length < 6) continue;
				total++;
				if ("true".equalsIgnoreCase(p[4].trim())) hits++;
				try {
					absSum += Math.abs(Double.parseDouble(p[5].trim()));
				} catch (NumberFormatException ignored) {
				}
			}
		} catch (Exception ignored) {
		}
		return new AssistStats(total, hits, total == 0 ? 0.0 : absSum / total);
	}

	public String summary(int saves, double biasMs) {
		if (attempts == 0) {
			return String.format("No closes logged yet | Calibrated bias: %+.1f ms", biasMs);
		}
		return String.format("Lifetime: %d/%d hits (%d%%) | %d saved | Avg |err|: %.0f ms | Bias: %+.1f ms",
				hits, attempts, (100 * hits) / attempts, saves, avgAbsErrorMs, biasMs);
	}
}
