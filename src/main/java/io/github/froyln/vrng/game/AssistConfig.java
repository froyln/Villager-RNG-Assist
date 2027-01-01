package io.github.froyln.vrng.game;

import io.github.froyln.vrng.core.Targets;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.Properties;

/** Persistent configuration in config/villager_rng_assist.properties. */
public final class AssistConfig {
	public String target = Targets.PRESETS[0];
	public int horizonMinutes = 33;
	public int minWindowTicks = 2;
	public double manualOffsetMs = 0.0;
	public boolean audioMetronome = true;
	public float metronomeVolume = 0.7f;

	/** LWJGL key names. */
	public String keyTarget = "F6", keyAssist = "F7", keyPractice = "F8", keyOffset = "F9", keyWindow = "F10";
	public String calibrationSamples = "";
	public int reopenSaves = 0;

	private final File file;

	public AssistConfig(File configDir) {
		this.file = new File(configDir, "villager_rng_assist.properties");
	}

	public void load() {
		if (!file.isFile()) {
			save();
			return;
		}
		Properties p = new Properties();
		try (FileInputStream in = new FileInputStream(file)) {
			p.load(in);
		} catch (Exception ignored) {
			return;
		}
		keyTarget = p.getProperty("keyTarget", keyTarget).trim();
		keyAssist = p.getProperty("keyAssist", keyAssist).trim();
		keyPractice = p.getProperty("keyPractice", keyPractice).trim();
		keyOffset = p.getProperty("keyOffset", keyOffset).trim();
		keyWindow = p.getProperty("keyWindow", keyWindow).trim();
		calibrationSamples = p.getProperty("calibrationSamples", "");
		try {
			if (p.getProperty("reopenSaves") != null) {
				reopenSaves = Math.max(0, Integer.parseInt(p.getProperty("reopenSaves").trim()));
			}
		} catch (NumberFormatException ignored) {
		}
		String t = p.getProperty("target");
		if (t != null && !t.trim().isEmpty()) {
			try {
				Targets.parse(t.trim());
				target = t.trim();
			} catch (IllegalArgumentException ignored) {
			}
		}
		try {
			if (p.getProperty("horizonMinutes") != null) {
				horizonMinutes = Math.max(1, Math.min(120, Integer.parseInt(p.getProperty("horizonMinutes").trim())));
			}
		} catch (NumberFormatException ignored) {
		}
		try {
			if (p.getProperty("minWindowTicks") != null) {
				minWindowTicks = Math.max(1, Math.min(4, Integer.parseInt(p.getProperty("minWindowTicks").trim())));
			}
		} catch (NumberFormatException ignored) {
		}
		try {
			if (p.getProperty("manualOffsetMs") != null) {
				manualOffsetMs = Math.max(-200.0, Math.min(200.0, Double.parseDouble(p.getProperty("manualOffsetMs").trim())));
			}
		} catch (NumberFormatException ignored) {
		}
		if (p.getProperty("audioMetronome") != null) {
			audioMetronome = Boolean.parseBoolean(p.getProperty("audioMetronome").trim());
		}
		try {
			if (p.getProperty("metronomeVolume") != null) {
				metronomeVolume = Math.max(0.05f, Math.min(1.0f, Float.parseFloat(p.getProperty("metronomeVolume").trim())));
			}
		} catch (NumberFormatException ignored) {
		}
	}

	public void save() {
		Properties p = new Properties();
		p.setProperty("keyTarget", keyTarget);
		p.setProperty("keyAssist", keyAssist);
		p.setProperty("keyPractice", keyPractice);
		p.setProperty("keyOffset", keyOffset);
		p.setProperty("keyWindow", keyWindow);
		p.setProperty("calibrationSamples", calibrationSamples);
		p.setProperty("reopenSaves", String.valueOf(reopenSaves));
		p.setProperty("target", target);
		p.setProperty("horizonMinutes", String.valueOf(horizonMinutes));
		p.setProperty("minWindowTicks", String.valueOf(minWindowTicks));
		p.setProperty("manualOffsetMs", String.format(java.util.Locale.ROOT, "%.1f", manualOffsetMs));
		p.setProperty("audioMetronome", String.valueOf(audioMetronome));
		p.setProperty("metronomeVolume", String.format(java.util.Locale.ROOT, "%.2f", metronomeVolume));
		try {
			File parent = file.getParentFile();
			if (parent != null) parent.mkdirs();
			try (FileOutputStream out = new FileOutputStream(file)) {
				p.store(out, "Villager RNG Assist config. target: comma-separated list of unbreaking3, efficiency5, silk, fortune3, sharpness5, looting3, protection4, feather4, respiration3, depth3, power5, infinity, mending, frostwalker2, book:ID:LVL[:MAXPRICE], offer:BUY:SELL, tool:ITEM:MAXPRICE[:ENC:LVL...]");
			}
		} catch (Exception ignored) {
		}
	}
}
