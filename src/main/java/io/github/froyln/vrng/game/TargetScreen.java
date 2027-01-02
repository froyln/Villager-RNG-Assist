package io.github.froyln.vrng.game;

import io.github.froyln.vrng.VillagerRngAssist;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * In-game multi-target & settings screen. Opened via the "RNG Config" button on the
 * villager trade screen or by pressing Shift+F6 anywhere.
 */
public final class TargetScreen extends Screen {
	private static final String[][] BOOKS = {
			{"unbreaking3", "Unbreaking III"},
			{"efficiency5", "Efficiency V"},
			{"silk", "Silk Touch"},
			{"fortune3", "Fortune III"},
			{"mending", "Mending"},
			{"sharpness5", "Sharpness V"},
			{"looting3", "Looting III"},
			{"protection4", "Protection IV"},
			{"feather4", "Feather Falling IV"},
			{"respiration3", "Respiration III"},
			{"depth3", "Depth Strider III"},
			{"power5", "Power V"},
			{"infinity", "Infinity"},
			{"frostwalker2", "Frost Walker II"}
	};

	private static final int ID_BOOK_BASE = 100;
	private static final int ID_PRESET_BASE = 150;
	private static final int ID_MIN_WIN = 200;
	private static final int ID_HORIZON = 201;
	private static final int ID_AUDIO = 202;
	private static final int ID_MAX_PRICE = 203;
	private static final int ID_START = 300;
	private static final int ID_PRACTICE = 301;
	private static final int ID_DONE = 302;

	private static final String[][] QUICK_PRESETS = {
			{"Top 4", "unbreaking3,efficiency5,silk,fortune3"},
			{"Mending", "mending"},
			{"Combat", "sharpness5,looting3,power5,infinity"},
			{"Armor", "protection4,feather4,respiration3,depth3"},
			{"Dia Pick", "tool:278:15:32:3:34:3"}
	};

	private final AssistConfig config;
	/** Screen to go back to. Its container stays open on the server, so it must not just vanish. */
	private final Screen parent;
	private final Set<String> selected = new LinkedHashSet<>();
	private final List<String> customExtras = new ArrayList<>();
	private final AssistStats stats;
	private int maxBookPrice = -1;
	/** Price caps set per book in the config file; kept until the Max Price button or a preset is used. */
	private final java.util.Map<String, Integer> ownCaps = new java.util.HashMap<>();

	public TargetScreen(AssistConfig config, Screen parent) {
		this.parent = parent;
		this.config = config;
		this.stats = AssistStats.load();
		parseExisting(config.target);
	}

	private void parseExisting(String raw) {
		selected.clear();
		customExtras.clear();
		maxBookPrice = -1;
		ownCaps.clear();
		if (raw == null) return;
		Set<String> known = new LinkedHashSet<>();
		for (String[] b : BOOKS) known.add(b[0]);
		for (String part : raw.split(",")) {
			String s = part.trim().toLowerCase();
			if (s.isEmpty()) continue;
			String base = s;
			int price = -1;
			if (!s.startsWith("book:") && !s.startsWith("offer:") && !s.startsWith("tool:")) {
				int colon = s.indexOf(':');
				if (colon > 0) {
					base = s.substring(0, colon);
					try {
						price = Integer.parseInt(s.substring(colon + 1));
					} catch (NumberFormatException ignored) {
					}
				}
			}
			if (known.contains(base)) {
				selected.add(base);
				ownCaps.put(base, price);
			} else {
				customExtras.add(s);
			}
		}
		// One shared price is what the button shows; otherwise every book keeps its own.
		if (new java.util.HashSet<>(ownCaps.values()).size() == 1) {
			maxBookPrice = ownCaps.values().iterator().next();
			ownCaps.clear();
		}
		if (selected.isEmpty() && customExtras.isEmpty()) {
			selected.add("unbreaking3");
		}
	}

	@Override
	public void init() {
		this.buttons.clear();
		int cx = this.width / 2;
		int top = Math.max(12, (this.height - 266) / 2);

		// Quick preset strip (5 buttons across 304 px)
		int preW = 58;
		int preGap = 3;
		int totalPreW = QUICK_PRESETS.length * preW + (QUICK_PRESETS.length - 1) * preGap;
		int preStart = cx - totalPreW / 2;
		for (int i = 0; i < QUICK_PRESETS.length; i++) {
			this.buttons.add(new ButtonWidget(ID_PRESET_BASE + i, preStart + i * (preW + preGap), top + 16, preW, 17, QUICK_PRESETS[i][0]));
		}

		int colW = 148;
		int gap = 8;
		int leftCol = cx - colW - gap / 2;
		int rightCol = cx + gap / 2;

		for (int i = 0; i < BOOKS.length; i++) {
			int col = i % 2;
			int row = i / 2;
			int x = col == 0 ? leftCol : rightCol;
			int y = top + 38 + row * 21;
			this.buttons.add(new ButtonWidget(ID_BOOK_BASE + i, x, y, colW, 18, bookLabel(i)));
		}

		int settingsY = top + 38 + 7 * 21 + 5;
		this.buttons.add(new ButtonWidget(ID_MAX_PRICE, cx - 152, settingsY, 148, 19, maxPriceLabel()));
		this.buttons.add(new ButtonWidget(ID_MIN_WIN, cx + 4, settingsY, 148, 19, minWinLabel()));

		int settingsY2 = settingsY + 23;
		this.buttons.add(new ButtonWidget(ID_HORIZON, cx - 152, settingsY2, 148, 19, horizonLabel()));
		this.buttons.add(new ButtonWidget(ID_AUDIO, cx + 4, settingsY2, 148, 19, audioLabel()));

		int actionY = settingsY2 + 25;
		this.buttons.add(new ButtonWidget(ID_START, cx - 152, actionY, 118, 20, "Save & Start"));
		ButtonWidget practiceButton = new ButtonWidget(ID_PRACTICE, cx - 28, actionY, 96, 20, "Practice (F8)");
		practiceButton.active = parent == null; // practice needs all GUIs closed
		this.buttons.add(practiceButton);
		this.buttons.add(new ButtonWidget(ID_DONE, cx + 74, actionY, 78, 20, "Done"));
	}

	private String maxPriceLabel() {
		if (!ownCaps.isEmpty()) return "Max Price: per book";
		return maxBookPrice <= 0 ? "Max Price: Any" : "Max Price: <= " + maxBookPrice + " em.";
	}

	private String bookLabel(int idx) {
		boolean on = selected.contains(BOOKS[idx][0]);
		return (on ? "\u00a7a[x] " : "\u00a77[ ] ") + BOOKS[idx][1];
	}

	private String minWinLabel() {
		return "Window: " + config.minWindowTicks + "t (" + (config.minWindowTicks * 50) + "ms)";
	}

	private String horizonLabel() {
		return "Search: " + config.horizonMinutes + " min";
	}

	private String audioLabel() {
		if (!config.audioMetronome) return "Audio: OFF";
		return "Audio: " + Math.round(config.metronomeVolume * 100f) + "%";
	}

	private void commitConfig() {
		List<String> parts = new ArrayList<>();
		for (String k : selected) {
			int cap = ownCaps.getOrDefault(k, maxBookPrice);
			parts.add(cap > 0 ? k + ":" + cap : k);
		}
		parts.addAll(customExtras);
		if (parts.isEmpty()) parts.add("unbreaking3");
		config.target = String.join(",", parts);
		config.save();
	}

	@Override
	protected void buttonClicked(ButtonWidget button) {
		int id = button.id;
		if (id >= ID_BOOK_BASE && id < ID_BOOK_BASE + BOOKS.length) {
			int idx = id - ID_BOOK_BASE;
			String key = BOOKS[idx][0];
			if (selected.contains(key)) {
				if (selected.size() + customExtras.size() > 1) selected.remove(key);
			} else {
				selected.add(key);
			}
			button.message = bookLabel(idx);
			return;
		}
		if (id >= ID_PRESET_BASE && id < ID_PRESET_BASE + QUICK_PRESETS.length) {
			int idx = id - ID_PRESET_BASE;
			selected.clear();
			customExtras.clear();
			ownCaps.clear();
			Set<String> known = new LinkedHashSet<>();
			for (String[] b : BOOKS) known.add(b[0]);
			for (String s : QUICK_PRESETS[idx][1].split(",")) {
				String trimmed = s.trim();
				if (known.contains(trimmed)) selected.add(trimmed);
				else if (!trimmed.isEmpty()) customExtras.add(trimmed);
			}
			for (ButtonWidget b : this.buttons) {
				if (b.id >= ID_BOOK_BASE && b.id < ID_BOOK_BASE + BOOKS.length) {
					b.message = bookLabel(b.id - ID_BOOK_BASE);
				} else if (b.id == ID_MAX_PRICE) {
					b.message = maxPriceLabel();
				}
			}
			return;
		}
		if (id == ID_MAX_PRICE) {
			ownCaps.clear();
			int[] opts = {-1, 12, 16, 20, 28, 38};
			int next = opts[0];
			for (int i = 0; i < opts.length; i++) {
				if (opts[i] == maxBookPrice) {
					next = opts[(i + 1) % opts.length];
					break;
				}
			}
			maxBookPrice = next;
			button.message = maxPriceLabel();
		} else if (id == ID_MIN_WIN) {
			config.minWindowTicks = (config.minWindowTicks % 3) + 1;
			button.message = minWinLabel();
		} else if (id == ID_HORIZON) {
			int[] opts = {5, 15, 33, 60};
			int next = opts[0];
			for (int i = 0; i < opts.length; i++) {
				if (opts[i] == config.horizonMinutes) {
					next = opts[(i + 1) % opts.length];
					break;
				}
			}
			config.horizonMinutes = next;
			button.message = horizonLabel();
		} else if (id == ID_AUDIO) {
			if (!config.audioMetronome) {
				config.audioMetronome = true;
				config.metronomeVolume = 0.3f;
			} else if (config.metronomeVolume < 0.45f) {
				config.metronomeVolume = 0.5f;
			} else if (config.metronomeVolume < 0.65f) {
				config.metronomeVolume = 0.7f;
			} else if (config.metronomeVolume < 0.9f) {
				config.metronomeVolume = 1.0f;
			} else {
				config.audioMetronome = false;
			}
			button.message = audioLabel();
		} else if (id == ID_START) {
			commitConfig();
			this.minecraft.openScreen(parent);
			if (VillagerRngAssist.controller != null) {
				VillagerRngAssist.controller.start(this.minecraft);
			}
		} else if (id == ID_PRACTICE) {
			commitConfig();
			this.minecraft.openScreen(parent);
			if (VillagerRngAssist.practice != null && !VillagerRngAssist.practice.isActive()) {
				VillagerRngAssist.practice.toggle(this.minecraft);
			}
		} else if (id == ID_DONE) {
			commitConfig();
			this.minecraft.openScreen(parent);
		}
	}

	/** A pause would stop the server ticks that the clock counts. */
	@Override
	public boolean shouldPauseGame() {
		return false;
	}

	@Override
	protected void keyPressed(char chr, int key) {
		if (key == org.lwjgl.input.Keyboard.KEY_ESCAPE) this.minecraft.openScreen(parent);
	}

	@Override
	public void render(int mouseX, int mouseY, float tickDelta) {
		this.renderBackground();
		int cx = this.width / 2;
		int top = Math.max(12, (this.height - 266) / 2);
		GuiElement.fill(cx - 162, top - 6, cx + 162, top + 258, 0xBB10141A);

		String title = "Villager RNG Assist — Select Wanted Books";
		this.textRenderer.drawWithShadow(title, cx - this.textRenderer.getWidth(title) / 2.0f, top + 2, 0xFFDD44);

		String tip = customExtras.isEmpty()
				? "Tip: selecting 3-4 books makes 2-3 tick (100-150ms) windows much more common!"
				: "Active custom target: " + String.join(", ", customExtras);
		this.textRenderer.drawWithShadow(tip, cx - this.textRenderer.getWidth(tip) / 2.0f, top + 262,
				customExtras.isEmpty() ? 0xAABBCC : 0x55FF55);

		double bias = VillagerRngAssist.calibration != null ? VillagerRngAssist.calibration.biasMs() : config.manualOffsetMs;
		String statsLine = stats.summary(config.reopenSaves, bias);
		this.textRenderer.drawWithShadow(statsLine, cx - this.textRenderer.getWidth(statsLine) / 2.0f, top + 273, 0x88CC99);

		super.render(mouseX, mouseY, tickDelta);
	}
}
