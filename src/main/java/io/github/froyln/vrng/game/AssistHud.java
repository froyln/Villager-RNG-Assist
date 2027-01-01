package io.github.froyln.vrng.game;

import io.github.froyln.vrng.core.Planner;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.Window;

/**
 * Renders the Villager RNG Assist coaching panel, rhythm-game timing bar with 3-2-1-GO
 * beat lamps, click-cooldown indicator, and miss-recovery alert on top of both the
 * VillagerScreen and the in-game HUD.
 */
public final class AssistHud {
	private AssistHud() {
	}

	public static void renderOnVillagerScreen(Minecraft mc, int screenWidth, int screenHeight,
			AssistController ctrl) {
		if (!ctrl.isActive()) return;
		renderPanel(mc, screenWidth, 6, ctrl);
	}

	public static void renderOnGameGui(Minecraft mc, AssistController ctrl, PracticeMode practice) {
		Window win = new Window(mc);
		int sw = win.getWidth();
		if (practice.isActive()) {
			renderPractice(mc, sw, 10, practice);
			return;
		}
		if (!ctrl.isActive()) return;
		if (mc.screen == null) {
			renderPanel(mc, sw, 12, ctrl);
		}
	}

	private static void renderPanel(Minecraft mc, int sw, int topY, AssistController ctrl) {
		TextRenderer tr = mc.textRenderer;
		AssistController.Phase p = ctrl.phase();

		int boxW = 310;
		boolean isCountdown = (p == AssistController.Phase.COUNTDOWN);
		boolean isPostClose = (p == AssistController.Phase.POST_CLOSE);
		boolean isCollect = (p == AssistController.Phase.COLLECT_SOUNDS);
		boolean isPlanning = (p == AssistController.Phase.PLANNING);
		int boxH = isCountdown ? 70 : (isPostClose || isCollect || isPlanning ? 56 : 44);
		int left = (sw - boxW) / 2;

		int borderColor = 0xCC44AAFF;
		int bgColor = 0xCC10141A;
		int headColor = 0xFFFFFF;
		if (isCountdown && ctrl.window() != null) {
			double rem = ctrl.secondsToTarget();
			if (Math.abs(rem) <= ctrl.window().width() * 0.025) {
				borderColor = 0xFF55FF55;
				headColor = 0x55FF55;
			} else if (rem <= 1.6) {
				borderColor = 0xFFFFDD33;
				headColor = 0xFFFF55;
			}
		} else if (isPostClose) {
			if (ctrl.isCloseHit()) {
				borderColor = 0xFF44FF44;
				bgColor = 0xCC0D2412;
				headColor = 0x55FF55;
			} else {
				boolean pulse = ((System.currentTimeMillis() / 140L) & 1L) == 0L;
				borderColor = pulse ? 0xFFFF3333 : 0xFFFFAA00;
				bgColor = pulse ? 0xDD380A0A : 0xDD220808;
				headColor = pulse ? 0xFF5555 : 0xFFFF55;
			}
		} else if (p == AssistController.Phase.WAIT_TRADE) {
			borderColor = 0xFF55FF55;
			headColor = 0x55FF55;
		} else if (isCollect && ctrl.clickCooldownFraction() >= 1.0) {
			borderColor = 0xCC55DD88;
		}

		GuiElement.fill(left - 1, topY - 1, left + boxW + 1, topY + boxH + 1, borderColor);
		GuiElement.fill(left, topY, left + boxW, topY + boxH, bgColor);

		String headline = ctrl.headline();
		if (isCountdown && ctrl.window() != null) {
			double rem = Math.max(0.0, ctrl.secondsToTarget());
			long remTicks = Math.max(0L, Math.round(rem * 20.0));
			headline = String.format("PRESS ESC IN %.2f s (%d ticks)", rem, remTicks);
		}
		drawCentered(tr, headline, sw / 2, topY + 5, headColor);

		// Compact clock / RTT health badge in the top-right corner of the panel
		String badge = ctrl.clockBadge(mc);
		int badgeColor = ctrl.isClockStale() ? 0xFFFF4444 : 0xFF7799BB;
		tr.drawWithShadow(badge, left + boxW - tr.getWidth(badge) - 4, topY + 4, badgeColor);

		drawCentered(tr, truncate(tr, ctrl.detail(), boxW - 12), sw / 2, topY + 17, 0xDDDDDD);
		drawCentered(tr, truncate(tr, ctrl.subDetail(), boxW - 12), sw / 2, topY + 28, 0x99AABB);

		if (isCountdown) {
			double rem = ctrl.secondsToTarget();
			renderBeatLamps(tr, sw / 2, topY + 40, rem);
			renderTimingBar(left + 12, topY + 53, boxW - 24, 10, rem, ctrl.window());
		} else if (isPostClose) {
			renderGenerateBar(left + 12, topY + 40, boxW - 24, 10, ctrl.secondsUntilGenerate(), ctrl.isCloseHit());
		} else if (isCollect) {
			renderCooldownBar(left + 12, topY + 40, boxW - 24, 9, ctrl.clickCooldownFraction());
		} else if (isPlanning) {
			renderProgressBar(left + 12, topY + 40, boxW - 24, 9, ctrl.planProgressPct() / 100.0);
		}
	}

	private static void renderProgressBar(int x, int y, int w, int h, double frac) {
		GuiElement.fill(x, y, x + w, y + h, 0xFF1D222A);
		double clamped = Math.max(0.0, Math.min(1.0, frac));
		GuiElement.fill(x, y, x + (int) Math.round(clamped * w), y + h, 0xFF44AAFF);
	}

	/** 3 - 2 - 1 - GO! beat lamps that light up in sync with the 500 ms metronome. */
	private static void renderBeatLamps(TextRenderer tr, int cx, int y, double remSec) {
		String[] labels = {"3", "2", "1", "GO!"};
		double[] times = {1.5, 1.0, 0.5, 0.0};
		int spacing = 46;
		int startX = cx - (spacing * 3) / 2;
		for (int i = 0; i < 4; i++) {
			int x = startX + i * spacing;
			boolean active = remSec <= times[i] + 0.04 && remSec >= times[i] - 0.35;
			boolean passed = remSec < times[i] - 0.35;
			int bg = active ? (i == 3 ? 0xFF2ECC40 : 0xFFFFBB22) : (passed ? 0xFF334455 : 0xFF1D222A);
			int fg = active ? 0xFF101010 : (passed ? 0xFF8899AA : 0xFF667788);
			int w = i == 3 ? 26 : 16;
			GuiElement.fill(x - w / 2, y, x + w / 2, y + 10, bg);
			tr.draw(labels[i], x - tr.getWidth(labels[i]) / 2, y + 1, fg);
		}
	}

	private static void renderCooldownBar(int x, int y, int w, int h, double frac) {
		GuiElement.fill(x, y, x + w, y + h, 0xFF1D222A);
		double clamped = Math.max(0.0, Math.min(1.0, frac));
		int fillW = (int) Math.round(clamped * w);
		int color = clamped >= 1.0 ? 0xFF33CC66 : 0xFFDDAA33;
		GuiElement.fill(x, y, x + fillW, y + h, color);
	}

	/**
	 * Rhythm-game bar: shows a 2.0-second approach from right to left into a green target
	 * zone centered at 0.0s (width scaled to the actual window width in ms).
	 */
	private static void renderTimingBar(int x, int y, int w, int h, double remSec, Planner.Window win) {
		GuiElement.fill(x, y, x + w, y + h, 0xFF1D222A);

		double minS = -0.4, maxS = 2.0;
		double span = maxS - minS;
		int zeroX = x + (int) Math.round((-minS / span) * w);

		double halfWinSec = (win != null ? win.width() * 0.025 : 0.025);
		int winLeft = x + (int) Math.round(((-halfWinSec - minS) / span) * w);
		int winRight = x + (int) Math.round(((halfWinSec - minS) / span) * w);
		if (winRight <= winLeft + 2) {
			winLeft = zeroX - 2;
			winRight = zeroX + 2;
		}
		GuiElement.fill(winLeft, y, winRight, y + h, 0xFF2ECC40);
		GuiElement.fill(zeroX, y - 1, zeroX + 1, y + h + 1, 0xFFFFFFFF);

		for (int b = 1; b <= 3; b++) {
			int bx = x + (int) Math.round(((b * 0.5 - minS) / span) * w);
			GuiElement.fill(bx, y + 2, bx + 1, y + h - 2, 0x88FFFFFF);
		}

		if (remSec <= maxS && remSec >= minS) {
			int cx = x + (int) Math.round(((remSec - minS) / span) * w);
			int cursorColor = Math.abs(remSec) <= halfWinSec ? 0xFF55FF55 : 0xFFFFDD33;
			GuiElement.fill(cx - 2, y - 2, cx + 2, y + h + 2, cursorColor);
		}
	}

	private static void renderGenerateBar(int x, int y, int w, int h, double remSec, boolean hit) {
		GuiElement.fill(x, y, x + w, y + h, 0xFF1D222A);
		double frac = Math.max(0.0, Math.min(1.0, remSec / 2.0));
		int fillW = (int) Math.round(frac * w);
		int color = hit ? 0xFF44CC55 : 0xFFFF4444;
		GuiElement.fill(x, y, x + fillW, y + h, color);
	}

	private static void renderPractice(Minecraft mc, int sw, int topY, PracticeMode practice) {
		TextRenderer tr = mc.textRenderer;
		int boxW = 310;
		int boxH = 82;
		int left = (sw - boxW) / 2;

		GuiElement.fill(left - 1, topY - 1, left + boxW + 1, topY + boxH + 1, 0xCCFFAA33);
		GuiElement.fill(left, topY, left + boxW, topY + boxH, 0xCC12141A);

		drawCentered(tr, "PRACTICE MODE — Press SPACE/E on GO! (F8 to exit)", sw / 2, topY + 5, 0xFFCC44);
		drawCentered(tr, practice.lastResult(), sw / 2, topY + 17, practice.lastColor());
		drawCentered(tr, practice.statsLine(), sw / 2, topY + 28, 0xBBBBCC);
		double rem = practice.remainingSeconds();
		renderBeatLamps(tr, sw / 2, topY + 40, rem);
		renderTimingBar(left + 12, topY + 53, boxW - 24, 10, rem, null);
		renderSpreadStrip(left + 12, topY + 67, boxW - 24, 10, practice.recentOffsetsMs());
	}

	/** Plots the last 10 practice presses on a -100ms..+100ms scale with a green ±25ms (1t) center. */
	private static void renderSpreadStrip(int x, int y, int w, int h, double[] offsets) {
		GuiElement.fill(x, y, x + w, y + h, 0xFF141820);
		int mid = x + w / 2;
		int w2t = w / 4; // ±50 ms = ±25% of ±100 ms range
		int w1t = w / 8; // ±25 ms = ±12.5%
		GuiElement.fill(mid - w2t, y + 1, mid + w2t, y + h - 1, 0x44FFFF55);
		GuiElement.fill(mid - w1t, y + 1, mid + w1t, y + h - 1, 0x6655FF55);
		GuiElement.fill(mid, y, mid + 1, y + h, 0xAAFFFFFF);
		for (int i = 0; i < offsets.length; i++) {
			double clamped = Math.max(-100.0, Math.min(100.0, offsets[i]));
			int px = mid + (int) Math.round((clamped / 100.0) * (w / 2.0 - 2));
			double abs = Math.abs(offsets[i]);
			int c = abs <= 25.0 ? 0xFF55FF55 : (abs <= 50.0 ? 0xFFFFFF55 : 0xFFFF5555);
			int size = (i == offsets.length - 1) ? 2 : 1;
			GuiElement.fill(px - size, y + h / 2 - size, px + size + 1, y + h / 2 + size + 1, c);
		}
	}

	private static void drawCentered(TextRenderer tr, String s, int cx, int y, int color) {
		if (s == null || s.isEmpty()) return;
		tr.drawWithShadow(s, cx - tr.getWidth(s) / 2.0f, y, color);
	}

	private static String truncate(TextRenderer tr, String s, int maxW) {
		if (s == null) return "";
		if (tr.getWidth(s) <= maxW) return s;
		String out = s;
		while (out.length() > 4 && tr.getWidth(out + "...") > maxW) {
			out = out.substring(0, out.length() - 1);
		}
		return out + "...";
	}
}
