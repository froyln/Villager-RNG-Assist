package io.github.froyln.vrng.game;

import io.github.froyln.vrng.core.Planner;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.Window;

/**
 * Renders the Villager RNG Assist coaching panel, rhythm-game timing bar, and
 * miss-recovery alert on top of both the VillagerScreen and the in-game HUD.
 */
public final class AssistHud {
	private AssistHud() {
	}

	public static void renderOnVillagerScreen(Minecraft mc, int screenWidth, int screenHeight,
			AssistController ctrl) {
		if (!ctrl.isActive()) return;
		renderPanel(mc, screenWidth, 8, ctrl);
	}

	public static void renderOnGameGui(Minecraft mc, AssistController ctrl, PracticeMode practice) {
		Window win = new Window(mc);
		int sw = win.getWidth();
		if (practice.isActive()) {
			renderPractice(mc, sw, 10, practice);
			return;
		}
		if (!ctrl.isActive()) return;
		// When the trade GUI is closed, show the POST_CLOSE alert (HIT or MISS! REOPEN NOW!)
		// or WAIT_GUI / DONE prompt.
		if (mc.screen == null) {
			renderPanel(mc, sw, 12, ctrl);
		}
	}

	private static void renderPanel(Minecraft mc, int sw, int topY, AssistController ctrl) {
		TextRenderer tr = mc.textRenderer;
		AssistController.Phase p = ctrl.phase();

		int boxW = 300;
		boolean hasBar = (p == AssistController.Phase.COUNTDOWN)
				|| (p == AssistController.Phase.POST_CLOSE);
		int boxH = hasBar ? 58 : 44;
		int left = (sw - boxW) / 2;

		int borderColor = 0xCC44AAFF;
		int bgColor = 0xCC10141A;
		int headColor = 0xFFFFFF;
		if (p == AssistController.Phase.COUNTDOWN && ctrl.window() != null) {
			double rem = ctrl.secondsToTarget();
			if (Math.abs(rem) <= ctrl.window().width() * 0.025) {
				borderColor = 0xFF55FF55;
				headColor = 0x55FF55;
			} else if (rem <= 1.6) {
				borderColor = 0xFFFFDD33;
				headColor = 0xFFFF55;
			}
		} else if (p == AssistController.Phase.POST_CLOSE) {
			if (ctrl.isCloseHit()) {
				borderColor = 0xFF44FF44;
				bgColor = 0xCC0D2412;
				headColor = 0x55FF55;
			} else {
				// Pulse red to catch the player's eye within the 2-second reopen window!
				boolean pulse = ((System.currentTimeMillis() / 140L) & 1L) == 0L;
				borderColor = pulse ? 0xFFFF3333 : 0xFFFFAA00;
				bgColor = pulse ? 0xDD380A0A : 0xDD220808;
				headColor = pulse ? 0xFF5555 : 0xFFFF55;
			}
		} else if (p == AssistController.Phase.WAIT_TRADE) {
			borderColor = 0xFF55FF55;
			headColor = 0x55FF55;
		}

		// Panel background & 1px border
		GuiElement.fill(left - 1, topY - 1, left + boxW + 1, topY + boxH + 1, borderColor);
		GuiElement.fill(left, topY, left + boxW, topY + boxH, bgColor);

		String headline = ctrl.headline();
		if (p == AssistController.Phase.COUNTDOWN && ctrl.window() != null) {
			double rem = Math.max(0.0, ctrl.secondsToTarget());
			long remTicks = Math.max(0L, Math.round(rem * 20.0));
			headline = String.format("PRESS ESC IN %.2f s (%d ticks)", rem, remTicks);
		}
		drawCentered(tr, headline, sw / 2, topY + 5, headColor);
		drawCentered(tr, truncate(tr, ctrl.detail(), boxW - 12), sw / 2, topY + 17, 0xDDDDDD);
		drawCentered(tr, truncate(tr, ctrl.subDetail(), boxW - 12), sw / 2, topY + 28, 0x99AABB);

		if (p == AssistController.Phase.COUNTDOWN) {
			renderTimingBar(left + 12, topY + 41, boxW - 24, 10, ctrl.secondsToTarget(), ctrl.window());
		} else if (p == AssistController.Phase.POST_CLOSE) {
			renderGenerateBar(left + 12, topY + 41, boxW - 24, 10, ctrl.secondsUntilGenerate(), ctrl.isCloseHit());
		}
	}

	/**
	 * Rhythm-game bar: shows a 2.0-second approach from right to left into a green target
	 * zone centered at 0.0s (width scaled to the actual window width in ms).
	 */
	private static void renderTimingBar(int x, int y, int w, int h, double remSec, Planner.Window win) {
		GuiElement.fill(x, y, x + w, y + h, 0xFF1D222A);

		// Target zone is centered at 20% from the left so the cursor approaches from the right
		// and overshoots slightly left if late. Span shown: -0.4s .. +2.0s (2.4s total).
		double minS = -0.4, maxS = 2.0;
		double span = maxS - minS;
		int zeroX = x + (int) Math.round((-minS / span) * w);

		// Green window zone
		double halfWinSec = (win != null ? win.width() * 0.025 : 0.025);
		int winLeft = x + (int) Math.round(((-halfWinSec - minS) / span) * w);
		int winRight = x + (int) Math.round(((halfWinSec - minS) / span) * w);
		if (winRight <= winLeft + 2) {
			winLeft = zeroX - 2;
			winRight = zeroX + 2;
		}
		GuiElement.fill(winLeft, y, winRight, y + h, 0xFF2ECC40);
		GuiElement.fill(zeroX, y - 1, zeroX + 1, y + h + 1, 0xFFFFFFFF);

		// Beat tick marks at +0.5s, +1.0s, +1.5s
		for (int b = 1; b <= 3; b++) {
			int bx = x + (int) Math.round(((b * 0.5 - minS) / span) * w);
			GuiElement.fill(bx, y + 2, bx + 1, y + h - 2, 0x88FFFFFF);
		}

		// Moving cursor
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
		int boxW = 300;
		int boxH = 56;
		int left = (sw - boxW) / 2;

		GuiElement.fill(left - 1, topY - 1, left + boxW + 1, topY + boxH + 1, 0xCCFFAA33);
		GuiElement.fill(left, topY, left + boxW, topY + boxH, 0xCC12141A);

		drawCentered(tr, "PRACTICE MODE — Press SPACE on GO! (F8 to exit)", sw / 2, topY + 5, 0xFFCC44);
		drawCentered(tr, practice.lastResult(), sw / 2, topY + 17, practice.lastColor());
		drawCentered(tr, practice.statsLine(), sw / 2, topY + 28, 0xBBBBCC);
		renderTimingBar(left + 12, topY + 41, boxW - 24, 10, practice.remainingSeconds(), null);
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
