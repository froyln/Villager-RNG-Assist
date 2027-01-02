package io.github.froyln.vrng.game;

import io.github.froyln.vrng.core.Crack;
import io.github.froyln.vrng.core.Offer;
import io.github.froyln.vrng.core.Planner;
import io.github.froyln.vrng.core.RemoteClock;
import io.github.froyln.vrng.core.Simulator;
import io.github.froyln.vrng.core.Targets;
import io.github.froyln.vrng.core.TimingCalibration;
import io.github.froyln.vrng.core.Tracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.inventory.menu.VillagerScreen;
import net.minecraft.client.sound.instance.SimpleSoundInstance;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.entity.living.mob.MobEntity;
import net.minecraft.entity.living.mob.passive.VillagerEntity;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.inventory.menu.TraderMenu;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.LiteralText;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.village.trade.TradeOffer;
import net.minecraft.world.village.trade.TradeOffers;
import net.minecraft.world.village.trade.Trader;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import io.github.froyln.vrng.core.ClientTickPhase;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;

/**
 * Human-assisted Villager RNG state machine.
 *
 * <p>NEVER clicks slots, NEVER sends packets, NEVER opens/closes GUIs. It only listens
 * to villager sound packets, cracks/tracks the RNG, and coaches the player on when to
 * press Esc (with automatic miss detection and reopen recovery).
 */
public final class AssistController {
	public enum Phase {
		IDLE,
		WAIT_GUI,
		COLLECT_SOUNDS,
		WAIT_TRADE,
		PLANNING,
		COUNTDOWN,
		POST_CLOSE,
		DONE
	}

	private static final long BEAT_NS = 500_000_000L;

	private final AssistConfig config;
	private final TimingCalibration calibration;
	private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "vrng-worker");
		t.setDaemon(true);
		return t;
	});

	private volatile Phase phase = Phase.IDLE;
	private volatile String headline = "";
	private volatile String detail = "";
	private volatile String subDetail = "";
	private AtomicBoolean cancelled = new AtomicBoolean(false);
	private final ClientTickPhase tickPhase = new ClientTickPhase();
	private Future<List<Simulator>> crackJob;
	private Future<Tracker> catchupJob;
	private Future<Planner.Window> planJob;
	private final java.util.concurrent.atomic.AtomicInteger planProgressPct = new java.util.concurrent.atomic.AtomicInteger(0);
	private final java.util.concurrent.atomic.AtomicInteger planWindowsFound = new java.util.concurrent.atomic.AtomicInteger(0);
	private boolean cueLocked, clipPlaying, readyChimePlayed;
	private boolean readyClickBeepPlayed;
	private boolean guiWasOpen;
	private boolean tradeUnlockedReset;
	private int lastKnownResetTimer;
	/** How many ticks lastKnownResetTimer may be off. */
	private int resetTimerError;
	/** The same for the timers of a freshly cracked tracker; applied once it is locked. */
	private int unspreadTimerError;
	private long closedAtTick;
	/** Close count when the reset was last known to be paused; any later close ends that. */
	private long pausedCloseSeq = -1L;
	/** A trade sound was fed to the tracker but its candidate ticks are not all simulated yet. */
	private boolean tradePending;
	/** What the current plan assumes, and for how many ticks reality has differed. */
	private Simulator plannedSurroundings;
	private int surroundingsChangedTicks;
	/** Offer that the pending trade uses. */
	private int pendingOffer = -1;
	private int firstPageOffer;
	/** The player moved the RNG after the plan was made; plan again once the tracker caught up. */
	private boolean replan;
	/** Tick at which the GUI was reopened during the reset countdown, or -1. */
	private long reopenTick;
	/** Aimed send time of the close packet, or 0 when the client tick phase is unknown. */
	private long aimSendNs;

	private VillagerEntity villager;
	private double[] site;
	private int profession;
	private int career, level;
	private List<Offer> initialOffers = new ArrayList<>();
	private int[] offerUses = new int[0];
	private int[] offerMaxUses = new int[0];
	private Targets.Objective objective;

	// Sound collection & cracking
	private long soundCursor;
	private long lastClickSoundTick;
	private long nextOptimalClickTick;
	private int lastOptimalHypCount;
	private final List<GameClock.SoundRecord> bufferedSounds = new ArrayList<>();
	private final List<Long> crackTicks = new ArrayList<>();
	private final List<Float> crackPitches = new ArrayList<>();
	private boolean cracking;
	private long crackedOriginTick;
	private Tracker tracker;

	// Planning & countdown
	private Planner.Window window;
	private long targetCenterNs;
	private int lastBeatPlayed = -1;
	private long closeSeqAtCountdown;
	/** Close packets sent while the GUI was last seen open. */
	private long closeSeqWhileOpen;
	private long escPressNs;
	private boolean escWasDown;

	// Post-close miss detection & reopen recovery
	private boolean closeHit;
	private long actualCloseTick;
	private long missDeltaTicks;
	private int resetTicksRemainingAtClose;
	private long generateTargetTick;
	private double lastErrorMs;

	public AssistController(AssistConfig config, TimingCalibration calibration) {
		this.config = config;
		this.calibration = calibration;
	}

	public Phase phase() {
		return phase;
	}

	public boolean isActive() {
		return phase != Phase.IDLE;
	}

	public String headline() {
		return headline;
	}

	public String detail() {
		return detail;
	}

	public String subDetail() {
		return subDetail;
	}

	public Planner.Window window() {
		return window;
	}

	public boolean isCloseHit() {
		return closeHit;
	}

	public long missDeltaTicks() {
		return missDeltaTicks;
	}

	public int planProgressPct() {
		return planProgressPct.get();
	}

	/** Compact connection / clock health badge for the HUD corner. */
	public String clockBadge(Minecraft mc) {
		if (!GameClock.clockFresh()) return "LAG!";
		if (slowServer()) return String.format("%.1f TPS!", RemoteClock.tps());
		if (!GameClock.remote) return "0ms";
		long rtt = GameClock.rttMs();
		return rtt > 0 ? (rtt + "ms") : "MP";
	}

	public boolean isClockStale() {
		return !GameClock.clockFresh() || slowServer();
	}

	/** Predicted ticks drift too much to hit a window. */
	private static boolean slowServer() {
		return RemoteClock.tps() < 19.5;
	}

	public double secondsToTarget() {
		if (phase != Phase.COUNTDOWN || targetCenterNs == 0L) return 0.0;
		return (targetCenterNs - System.nanoTime()) / 1_000_000_000.0;
	}

	public double secondsUntilGenerate() {
		if (phase != Phase.POST_CLOSE) return 0.0;
		long now = GameClock.currentTick();
		return Math.max(0.0, (generateTargetTick - now) / 20.0);
	}

	public void start(Minecraft mc) {
		if (mc.world == null || mc.player == null) return;
		if (!GameClock.ready()) {
			chat(mc, "Server tick clock not ready yet — wait 2 seconds and press F7 again.");
			return;
		}
		try {
			this.objective = Targets.parse(config.target);
		} catch (IllegalArgumentException e) {
			chat(mc, "Invalid target in config: " + e.getMessage());
			return;
		}
		VillagerEntity v = nearestVillager(mc, 4.5);
		if (v == null) {
			chat(mc, "No villager within 4.5 blocks. Stand next to a villager and press F7.");
			return;
		}
		// Restarting, say with other targets, must not forget a level that is already unlocked.
		boolean stillPaused = tradeUnlockedReset && v == this.villager && mc.screen instanceof VillagerScreen
				&& GameClock.lastClientCloseSeq == pausedCloseSeq;
		int timer = lastKnownResetTimer, timerError = resetTimerError;
		resetState();
		if (stillPaused) setPausedReset(timer, timerError);
		this.villager = v;
		this.site = new double[]{v.x, v.y, v.z};
		this.profession = v.getProfession();
		this.soundCursor = GameClock.soundTotalCount();
		this.lastClickSoundTick = 0L;
		this.phase = Phase.WAIT_GUI;
		this.headline = "Open villager trade GUI";
		this.detail = "Target: " + config.target;
		this.subDetail = "Put payment items in the slots of any unlocked trade.";
		chat(mc, "Started! Target: " + config.target + " (min window: " + config.minWindowTicks + " ticks)");
	}

	public void stop(Minecraft mc) {
		cancelJobs();
		phase = Phase.IDLE;
		headline = "";
		detail = "";
		subDetail = "";
		if (mc != null) chat(mc, "Stopped.");
	}

	public void onDisconnect() {
		cancelJobs();
		phase = Phase.IDLE;
	}

	private void cancelJobs() {
		cancelled.set(true);
		if (crackJob != null) crackJob.cancel(true);
		crackJob = null;
		catchupJob = null;
		planJob = null;
		cueLocked = false;
		Metronome.stop();
	}

	private void resetState() {
		cancelJobs();
		cancelled = new AtomicBoolean(false);
		bufferedSounds.clear();
		crackTicks.clear();
		crackPitches.clear();
		cracking = false;
		crackedOriginTick = 0L;
		tracker = null;
		window = null;
		targetCenterNs = 0L;
		lastBeatPlayed = -1;
		escPressNs = 0L;
		escWasDown = false;
		closeHit = false;
		actualCloseTick = -1L;
		missDeltaTicks = 0L;
		resetTicksRemainingAtClose = 40;
		generateTargetTick = -1L;
		lastClickSoundTick = 0L;
		nextOptimalClickTick = 0L;
		lastOptimalHypCount = 0;
		guiWasOpen = false;
		closedAtTick = 0L;
		tradeUnlockedReset = false;
		lastKnownResetTimer = 0;
		tradePending = false;
		replan = false;
	}

	public void tick(Minecraft mc) {
		tickPhase.record(System.nanoTime());
		if (phase == Phase.IDLE) return;
		if (mc.world == null || mc.player == null || villager == null) {
			stop(mc);
			return;
		}
		if (villager.removed || !villager.isAlive()) {
			chat(mc, "Tracked villager is no longer present — stopping.");
			stop(mc);
			return;
		}
		if (GameClock.remote) updateTabPing(mc);
		// Keep villager site updated slightly in case it nudges
		site[0] = villager.x;
		site[1] = villager.y;
		site[2] = villager.z;

		switch (phase) {
			case WAIT_GUI:
				tickWaitGui(mc);
				break;
			case COLLECT_SOUNDS:
				tickCollectSounds(mc);
				break;
			case WAIT_TRADE:
				tickWaitTrade(mc);
				break;
			case PLANNING:
				tickPlanning(mc);
				break;
			case COUNTDOWN:
				tickCountdown(mc);
				break;
			case POST_CLOSE:
				tickPostClose(mc);
				break;
			case DONE:
				tickDone(mc);
				break;
			default:
				break;
		}
		if (villagerOpen(mc)) closeSeqWhileOpen = GameClock.lastClientCloseSeq;
	}

	/** False when the GUI vanished without our close packet: the server closed it. */
	private boolean closedByPlayer() {
		return GameClock.lastClientCloseSeq != closeSeqWhileOpen;
	}

	/** Server tick of the close that was just noticed. */
	private long noticedCloseTick() {
		return closedByPlayer() && GameClock.lastClientCloseEstTick > 0
				? GameClock.lastClientCloseEstTick
				: GameClock.currentTick();
	}

	/** True while the trade GUI of the tracked villager, not of a neighbour, is on screen. */
	private boolean villagerOpen(Minecraft mc) {
		return mc.screen instanceof VillagerScreen && villager != null
				&& GameClock.lastInteractEntityId == villager.getNetworkId();
	}

	private void tickWaitGui(Minecraft mc) {
		if (!villagerOpen(mc)) return;
		List<Offer> current = readOffers(mc);
		if (current.isEmpty()) return;
		if (Targets.chosen(current, objective, new ArrayList<>()) != null) {
			chat(mc, "Target offer is ALREADY available on this villager!");
			phase = Phase.IDLE;
			return;
		}
		initialOffers = current;
		int[] info = VanillaTradeGen.detectCareer(profession, current);
		if (info == null) {
			chat(mc, "Could not identify this villager's career from its offers. Stopping to avoid wrong predictions.");
			phase = Phase.IDLE;
			return;
		}
		career = info[0];
		level = info[1];
		String careerName = VanillaTradeGen.careerName(profession, career);
		if (!VanillaTradeGen.hasNextLevel(profession, career, level)) {
			chat(mc, careerName + " (Lvl " + level + ") is already at max level — no more trades can be unlocked.");
			phase = Phase.IDLE;
			return;
		}
		if (Targets.isBookOnly(config.target)) {
			List<Offer> nextPreview = VanillaTradeGen.previewNextLevel(profession, career, level);
			boolean hasBook = false;
			for (Offer o : nextPreview) {
				if (o.idSell == Targets.enchantedBookId) {
					hasBook = true;
					break;
				}
			}
			if (!hasBook) {
				chat(mc, careerName + " Lvl " + (level + 1) + " unlocks " + nextPreview
						+ " (no Enchanted Book!). Trade normally to advance to the next book level, then press F7.");
				phase = Phase.IDLE;
				return;
			}
		}
		chat(mc, "Detected " + careerName + " Lvl " + level + " -> unlocking Lvl " + (level + 1) + ".");
		soundCursor = GameClock.soundTotalCount();
		lastClickSoundTick = 0L;
		readyClickBeepPlayed = false;
		nextOptimalClickTick = 0L;
		lastOptimalHypCount = 0;
		phase = Phase.COLLECT_SOUNDS;
		headline = "Put the payment in, take it out, repeat (~1.5s)";
		detail = "Sounds: 0 / " + Crack.CRACK_SOUNDS + " (to crack RNG)";
		subDetail = "Only putting it in makes the sound that counts. No exact timing needed.";
	}

	private void tickCollectSounds(Minecraft mc) {
		if (!villagerOpen(mc)) {
			if (guiWasOpen) {
				guiWasOpen = false;
				closedAtTick = noticedCloseTick();
				if (tracker == null) {
					// A seed from before the close is useless: the villager behaves differently since.
					cancelJobs();
					cracking = false;
					tradePending = false;
					crackTicks.clear();
					crackPitches.clear();
					bufferedSounds.clear();
				} else {
					long t = noticedCloseTick();
					tracker.addEvent(Tracker.CLOSE, new long[]{t - 1L, t, t + 1L}, Float.NaN);
				}
			}
			headline = "GUI closed — reopen villager to continue";
			detail = "Or press F7 to restart.";
			return;
		}
		if (restartIfLevelledUp(mc)) return;
		if (!guiWasOpen) {
			guiWasOpen = true;
			long t = GameClock.lastClientInteractEstTick > 0 ? GameClock.lastClientInteractEstTick : GameClock.currentTick();
			if (tracker != null) {
				tracker.addEvent(Tracker.OPEN, new long[]{t - 1L, t, t + 1L}, Float.NaN);
			} else if (tradeUnlockedReset && closedAtTick > 0L && t > closedAtTick) {
				// The reset kept running while the GUI was closed.
				setPausedReset((int) Math.max(1L, lastKnownResetTimer - (t - closedAtTick)), resetTimerError + 1);
			}
			closedAtTick = 0L;
		}
		List<GameClock.SoundRecord> fresh = drainNearSounds();
		if (tracker == null && crackJob == null && catchupJob == null && hasEffectParticles(villager)) {
			for (GameClock.SoundRecord s : fresh) if (s.trade) noteEarlyTrade(mc);
			crackTicks.clear();
			crackPitches.clear();
			headline = "Villager is regenerating — wait a few seconds";
			detail = "Its effect particles use up random numbers (10 s after a level-up).";
			subDetail = "Keep the GUI open; clicking starts counting afterwards.";
			return;
		}
		if (tracker == null) {
			for (GameClock.SoundRecord s : fresh) {
				if (s.trade) noteEarlyTrade(mc);
				if (cracking || catchupJob != null) {
					bufferedSounds.add(s);
					continue;
				}
				collectCrackSound(mc, s);
			}
			if (crackJob != null && crackJob.isDone()) {
				finishCrack(mc);
				return;
			}
			if (catchupJob != null && catchupJob.isDone()) {
				finishCatchup(mc);
				return;
			}
			if (cracking || catchupJob != null) {
				headline = cracking ? "Cracking RNG seed..." : "Syncing state hypotheses...";
				detail = "Keep clicking slowly (~1.5s apart) to narrow state";
				subDetail = "Buffered extra sounds: " + bufferedSounds.size();
			} else {
				headline = "Put the payment in, take it out, repeat (~1.5s)";
				detail = "Sounds: " + crackTicks.size() + " / " + Crack.CRACK_SOUNDS + " (to crack RNG)";
				subDetail = clickCooldownHint();
			}
		} else {
			for (GameClock.SoundRecord s : fresh) {
				if (s.isTradeOrClick() && s.serverTick > 0L) {
					lastClickSoundTick = s.serverTick;
					readyClickBeepPlayed = false;
				}
			}
			feedTrackerSounds(mc, fresh);
			advanceTracker(mc);

			if (tracker.size() == 0) {
				relock(mc, "Lost RNG sync while narrowing — restarting sound collection.");
				return;
			}
			if (tracker.unique() && !tracker.pendingEvents()) {
				boolean alreadyUnlocked = false;
				for (Simulator s : tracker.sims()) {
					if (s.needsInit && s.resetTimer > 0) {
						alreadyUnlocked = true;
						break;
					}
				}
				if (alreadyUnlocked) {
					if (unspreadTimerError > 0) tracker.spreadResetTimers(unspreadTimerError);
					unspreadTimerError = 0;
					PracticeMode.playBeep(mc, 1.5f);
					startPlanning(mc);
				} else {
					phase = Phase.WAIT_TRADE;
					PracticeMode.playBeep(mc, 1.5f);
					headline = "RNG LOCKED! Take ANY unlocked trade NOW";
					detail = "IMPORTANT: KEEP THE GUI OPEN after taking the trade!";
					subDetail = "No timing needed yet — take the trade whenever you're ready.";
				}
			} else {
				headline = "Seed cracked! Keep clicking (~1.5s apart)";
				detail = "Narrowing state: " + tracker.size() + " hypotheses left";
				subDetail = clickCooldownHint();
			}
		}
	}

	/** Potion particles draw random numbers every tick, which neither cracker nor simulator model. */
	private static boolean hasEffectParticles(VillagerEntity v) {
		return (Integer) v.getSyncedData().get(LivingEntity.EFFECT_PARTICLES_COLOR) > 0;
	}

	/** A trade before the seed is known cannot be simulated, but a first use always unlocks. */
	private void noteEarlyTrade(Minecraft mc) {
		if (cracking || catchupJob != null) { // replayed from the buffer
			tradePending = true;
			pendingOffer = openOffer(mc);
		}
		if (adoptClientUses(mc)) {
			chat(mc, "Next level unlocked already — keep the GUI open and keep clicking to lock the RNG.");
		}
	}

	/**
	 * Takes the use counts from the client's own copy of the offers, for trades the tracker could
	 * not follow. True when an offer was used for the first time, which always unlocks.
	 */
	private boolean adoptClientUses(Minecraft mc) {
		if (!villagerOpen(mc)) return false;
		TradeOffers list = ((VillagerScreen) mc.screen).getTrader().getOffers(mc.player);
		if (list == null) return false;
		boolean unlocked = false;
		for (int i = 0; i < offerUses.length && i < list.size(); i++) {
			int uses = list.get(i).getUses();
			if (offerUses[i] == 0 && uses > 0) unlocked = true;
			offerUses[i] = Math.max(offerUses[i], uses);
		}
		if (unlocked) setPausedReset(40, 0);
		return unlocked;
	}

	/** Simulates up to the newest safe tick. True when that completed a trade. */
	private boolean advanceTracker(Minecraft mc) {
		long safeTick = safeTick();
		if (safeTick > tracker.now()) {
			applySurroundings(mc);
			tracker.advanceTo(safeTick);
		}
		if (!tradePending || tracker.size() == 0 || tracker.pendingEvents()) return false;
		tradePending = false;
		if (pendingOffer < 0) return false;
		// The simulators know which of the sounds were trades and which only slot updates.
		int uses = tracker.sims().get(0).toolUses;
		boolean traded = uses > offerUses[pendingOffer];
		if (traded && tracker.sims().get(0).resetTimer == 40) unspreadTimerError = 0; // just restarted
		offerUses[pendingOffer] = uses;
		return traded;
	}

	public double clickCooldownFraction() {
		if (phase != Phase.COLLECT_SOUNDS) return 0.0;
		if (cracking || catchupJob != null) return 0.5;
		long now = GameClock.currentTick();
		long targetTick = lastClickSoundTick > 0L ? lastClickSoundTick + Crack.MIN_GAP : 0L;
		if (tracker != null && nextOptimalClickTick > targetTick) {
			targetTick = nextOptimalClickTick;
		}
		if (targetTick <= 0L || now >= targetTick) return 1.0;
		long span = Math.max(1L, targetTick - lastClickSoundTick);
		return Math.max(0.0, Math.min(1.0, (double) (now - lastClickSoundTick) / span));
	}

	private String clickCooldownHint() {
		if (lastClickSoundTick <= 0L) return "READY — put the payment in now.";
		long now = GameClock.currentTick();
		long targetTick = lastClickSoundTick + Crack.MIN_GAP;
		boolean optimal = false;
		if (tracker != null) {
			if (tracker.size() != lastOptimalHypCount || nextOptimalClickTick < targetTick) {
				lastOptimalHypCount = tracker.size();
				long opt = tracker.optimalClickTick(Math.max(now + 2L, targetTick), 80);
				nextOptimalClickTick = opt > 0L ? opt : targetTick;
			}
			if (nextOptimalClickTick > targetTick) {
				targetTick = nextOptimalClickTick;
				optimal = true;
			}
		}
		long rem = targetTick - now;
		if (rem <= 0L) {
			if (!readyClickBeepPlayed && config.audioMetronome) {
				readyClickBeepPlayed = true;
				try {
					Minecraft.getInstance().getSoundManager().play(
							SimpleSoundInstance.of(SoundEvents.UI_BUTTON_CLICK, 1.8f, 0.25f));
				} catch (Throwable ignored) {
				}
			}
			return "READY — put the payment in NOW!";
		}
		return String.format(optimal ? "Wait %.1fs for best split click..." : "Wait %.1fs before next click...", rem / 20.0);
	}

	/** Adds a click sound to the crack input. True when that completed it and started the crack. */
	private boolean collectCrackSound(Minecraft mc, GameClock.SoundRecord s) {
		if (!s.isTradeOrClick() || s.serverTick <= 0L) return false;
		if (!crackTicks.isEmpty()) {
			long gap = s.serverTick - crackTicks.get(crackTicks.size() - 1);
			if (gap >= -2L && gap < Crack.MIN_GAP) return false;
			if (gap < 0L || gap > Crack.MAX_GAP) { // too long ago, or the clock was corrected backwards
				crackTicks.clear();
				crackPitches.clear();
			}
		}
		crackTicks.add(s.serverTick);
		crackPitches.add(s.pitch);
		lastClickSoundTick = s.serverTick;
		readyClickBeepPlayed = false;
		if (crackTicks.size() < Crack.CRACK_SOUNDS) return false;
		launchCrack(mc);
		return true;
	}

	private void launchCrack(Minecraft mc) {
		cracking = true;
		bufferedSounds.clear();
		final long[] ticks = new long[crackTicks.size()];
		final float[] pitches = new float[crackPitches.size()];
		for (int i = 0; i < ticks.length; i++) {
			ticks[i] = crackTicks.get(i);
			pitches[i] = crackPitches.get(i);
		}
		final long origin = ticks[ticks.length - 1];
		final Simulator ctx = buildContext(mc, origin);
		crackedOriginTick = origin + Crack.ORIGIN_SPAN;
		unspreadTimerError = tradeUnlockedReset ? resetTimerError : 0;
		crackJob = worker.submit(() -> {
			Set<Long> seeds = Crack.seeds(ticks, pitches);
			if (seeds == null || seeds.isEmpty()) return null;
			return Crack.spreadOrigin(Crack.hypotheses(seeds, origin, ctx));
		});
	}

	private void finishCrack(Minecraft mc) {
		List<Simulator> hyps = null;
		try {
			hyps = crackJob.get();
		} catch (Exception e) {
			chat(mc, "Seed cracking failed: " + e.getMessage());
		}
		crackJob = null;
		cracking = false;
		if (hyps == null || hyps.isEmpty()) {
			tradePending = false;
			// Sliding window: drop oldest sound and fold in any buffered clicks instead of starting from 0.
			if (!crackTicks.isEmpty()) {
				crackTicks.remove(0);
				crackPitches.remove(0);
			}
			List<GameClock.SoundRecord> extra = new ArrayList<>(bufferedSounds);
			bufferedSounds.clear();
			for (GameClock.SoundRecord s : extra) {
				if (collectCrackSound(mc, s)) return;
			}
			chat(mc, "Could not crack seed yet — click once more (" + crackTicks.size() + "/" + Crack.CRACK_SOUNDS + " kept).");
			return;
		}
		final List<Simulator> initialHyps = hyps;
		final List<GameClock.SoundRecord> toReplay = new ArrayList<>(bufferedSounds);
		bufferedSounds.clear();
		final long origin = crackedOriginTick;
		final long safeTick = safeTick();
		final int tol = GameClock.remote ? 2 : 1;
		// Run initial catch-up off the render thread so 87k hypotheses never stutter the client.
		catchupJob = worker.submit(() -> {
			Tracker t = new Tracker(initialHyps, origin, tol, 0);
			feedSoundsInto(t, toReplay);
			if (safeTick > t.now()) t.advanceTo(safeTick);
			return t;
		});
	}

	private void finishCatchup(Minecraft mc) {
		Tracker t = null;
		try {
			t = catchupJob.get();
		} catch (Exception e) {
			chat(mc, "State sync failed: " + e.getMessage());
		}
		catchupJob = null;
		if (t == null || t.size() == 0) {
			chat(mc, "Cracked seed but state diverged — keeping last sounds to retry.");
			if (!crackTicks.isEmpty()) {
				crackTicks.remove(0);
				crackPitches.remove(0);
			}
			bufferedSounds.clear();
			tradePending = false;
			return;
		}
		tracker = t;
		feedSoundsInto(tracker, bufferedSounds);
		bufferedSounds.clear();
		chat(mc, "Cracked! " + tracker.size() + " state hypotheses — keep clicking ~1.5s apart.");
	}

	private void tickWaitTrade(Minecraft mc) {
		if (!villagerOpen(mc)) {
			if (guiWasOpen) {
				guiWasOpen = false;
				if (tracker != null) {
					long t = noticedCloseTick();
					tracker.addEvent(Tracker.CLOSE, new long[]{t - 1L, t, t + 1L}, Float.NaN);
				}
			}
			headline = "GUI closed — reopen villager to continue";
			detail = "Or press F7 to restart.";
			return;
		}
		if (restartIfLevelledUp(mc)) return;
		if (!guiWasOpen) {
			guiWasOpen = true;
			if (tracker != null) {
				long t = GameClock.lastClientInteractEstTick > 0 ? GameClock.lastClientInteractEstTick : GameClock.currentTick();
				tracker.addEvent(Tracker.OPEN, new long[]{t - 1L, t, t + 1L}, Float.NaN);
			}
		}
		int page = openPage(mc);
		if (!tradePending && page >= 0) {
			int u = offerUses[page];
			int m = offerMaxUses[page];
			if (u >= m) {
				headline = "This trade is LOCKED — switch to an unlocked page!";
				detail = "Page " + (page + 1) + " is disabled (" + u + "/" + m + " uses).";
			} else {
				if (headline.startsWith("This trade is LOCKED")) {
					headline = "RNG LOCKED! Take ANY unlocked trade NOW";
					detail = "IMPORTANT: KEEP THE GUI OPEN after taking the trade!";
				}
				if (u > 0) {
					int freshPage = firstUnusedOffer();
					if (freshPage >= 0) {
						subDetail = "Tip: page " + (freshPage + 1) + " has 0 uses (100% unlock vs 20% on this page).";
					}
				}
			}
		}
		feedTrackerSounds(mc, drainNearSounds());
		boolean traded = advanceTracker(mc);

		if (tracker.size() == 0) {
			relock(mc, "Lost RNG sync during trade — click payment item to re-sync!");
			return;
		}
		if (traded) {
			boolean unlocked = false;
			for (Simulator s : tracker.sims()) {
				if (s.needsInit && s.resetTimer > 0) {
					unlocked = true;
					break;
				}
			}
			if (unlocked) {
				startPlanning(mc);
			} else {
				headline = "Trade didn't unlock next level — trade ONCE MORE!";
				detail = "Keep the GUI open after trading.";
				int freshPage = firstUnusedOffer();
				subDetail = freshPage >= 0
						? "Tip: switch to page " + (freshPage + 1) + " (0 uses = 100% unlock)!"
						: "Vanilla has a 20% chance on repeat uses; 1st use is 100%.";
			}
		}
	}

	/**
	 * Ticks before this one can be simulated: their sounds must have arrived, because a predicted
	 * ambient sound that has not been heard yet kills the hypothesis.
	 */
	private static long safeTick() {
		return GameClock.currentTick() - (GameClock.remote ? 6L : 2L);
	}

	private int firstUnusedOffer() {
		for (int i = 0; i < offerUses.length; i++) {
			if (offerUses[i] == 0 && offerUses[i] < offerMaxUses[i]) return i;
		}
		return -1;
	}

	/** The next level is unlocked and waits, with {@code timer} ticks left, for the GUI to close. */
	private void setPausedReset(int timer, int error) {
		resetTimerError = error;
		tradeUnlockedReset = true;
		lastKnownResetTimer = timer;
		pausedCloseSeq = GameClock.lastClientCloseSeq;
	}

	/**
	 * Restarts when the villager gained a level behind our back, for example because the GUI was
	 * closed for two seconds while collecting sounds: career level and offers are outdated.
	 */
	private boolean restartIfLevelledUp(Minecraft mc) {
		TradeOffers list = ((VillagerScreen) mc.screen).getTrader().getOffers(mc.player);
		if (list == null || list.size() <= initialOffers.size()) return false;
		relock(mc, "The villager unlocked new trades meanwhile — starting over with them.");
		tradeUnlockedReset = false;
		guiWasOpen = false;
		phase = Phase.WAIT_GUI;
		return true;
	}

	/** Starts over from sound collection, keeping what is known about the villager and its reset. */
	private void relock(Minecraft mc, String why) {
		if (tradePending) adoptClientUses(mc);
		cancelJobs();
		cracking = false;
		tracker = null;
		window = null;
		tradePending = false;
		replan = false;
		crackTicks.clear();
		crackPitches.clear();
		bufferedSounds.clear();
		phase = Phase.COLLECT_SOUNDS;
		chat(mc, why);
	}

	private void startPlanning(Minecraft mc) {
		phase = Phase.PLANNING;
		int lo = Integer.MAX_VALUE, hi = 0;
		for (Simulator s : tracker.sims()) {
			lo = Math.min(lo, s.resetTimer);
			hi = Math.max(hi, s.resetTimer);
		}
		setPausedReset((lo + hi) / 2, (hi - lo + 1) / 2);
		tradePending = false;
		replan = false;
		window = null;
		cueLocked = false;
		planProgressPct.set(0);
		planWindowsFound.set(0);
		Metronome.stop();
		headline = "Searching for best close window... (0%)";
		detail = "Target: " + config.target + " (prefer >= " + config.minWindowTicks + " ticks)";
		subDetail = "Keep the GUI open! Looking up to " + config.horizonMinutes + " min ahead.";

		applySurroundings(mc);
		plannedSurroundings = tracker.sims().get(0).copy();
		surroundingsChangedTicks = 0;
		final List<Simulator> snapshot = new ArrayList<>();
		for (Simulator s : tracker.sims()) snapshot.add(s.copy());
		// Give the player at least 4 seconds (80 ticks) of prep time before the window.
		final long fromTick = Math.max(tracker.now() + 20L, GameClock.currentTick() + 80L);
		final int horizon = config.horizonMinutes * 1200;
		final int minWidth = config.minWindowTicks;
		final List<Offer> currentCopy = new ArrayList<>(initialOffers);
		final Targets.Objective obj = this.objective;

		// Fresh token per search: stops a search that is still running and never inherits its cancellation.
		cancelled.set(true);
		final AtomicBoolean cancel = cancelled = new AtomicBoolean(false);
		planJob = worker.submit(() -> Planner.search(snapshot, fromTick, horizon, obj, currentCopy,
				minWidth, cancel::get, planProgressPct, planWindowsFound));
	}

	private void tickPlanning(Minecraft mc) {
		if (!villagerOpen(mc)) {
			// Player closed early while planning
			handleEarlyClose(mc);
			return;
		}
		if (feedTrackerSounds(mc, drainNearSounds())) replan = true;
		advanceTracker(mc);

		if (tracker.size() == 0) {
			relock(mc, "RNG desynced during planning (external interference) — click payment item to re-sync!");
			return;
		}

		if (replan) {
			headline = "You clicked a slot — plan changes...";
			subDetail = "Keep the GUI open and leave the slots alone!";
			if (tracker.pendingEvents()) return;
			if (tracker.unique()) {
				startPlanning(mc);
			} else {
				phase = Phase.COLLECT_SOUNDS; // plans by itself once locked again
			}
			return;
		}

		if (surroundingsChanged()) {
			startPlanning(mc);
			return;
		}

		int pct = planProgressPct.get();
		int found = planWindowsFound.get();
		headline = "Searching for best close window... (" + pct + "%)";
		subDetail = found > 0
				? "Found " + found + " window(s) so far — scanning for >= " + config.minWindowTicks + "t..."
				: "Keep the GUI open! Looking up to " + config.horizonMinutes + " min ahead.";

		if (planJob != null && planJob.isDone()) {
			try {
				window = planJob.get();
			} catch (Exception e) {
				chat(mc, "Search failed: " + e.getMessage());
			}
			planJob = null;
			if (window == null) {
				chat(mc, "No matching trade found within " + config.horizonMinutes + " minutes. Try adding more targets or increasing horizonMinutes.");
				phase = Phase.IDLE;
				return;
			}
			enterCountdown(mc);
		}
	}

	private void enterCountdown(Minecraft mc) {
		phase = Phase.COUNTDOWN;
		lastBeatPlayed = -1;
		readyChimePlayed = false;
		escPressNs = 0L;
		escWasDown = org.lwjgl.input.Keyboard.isKeyDown(org.lwjgl.input.Keyboard.KEY_ESCAPE);
		closeSeqAtCountdown = GameClock.lastClientCloseSeq;
		updateTargetCenterNs(mc);
		chat(mc, "Plan found! " + window + " — press ESC on GO!");
		if (slowServer()) {
			chat(mc, String.format("Warning: the server runs at %.1f TPS, so the countdown is unreliable.", RemoteClock.tps()));
		}
	}

	/** Called every rendered frame to capture physical Esc keydown at sub-16 ms precision. */
	public void onFrame(Minecraft mc) {
		if (phase != Phase.COUNTDOWN) return;
		boolean down = org.lwjgl.input.Keyboard.isKeyDown(org.lwjgl.input.Keyboard.KEY_ESCAPE);
		if (down && !escWasDown) {
			escPressNs = System.nanoTime();
		}
		escWasDown = down;
	}

	private void updateTargetCenterNs(Minecraft mc) {
		if (window == null || cueLocked) return;
		// To be processed on tick T, the close packet must be sent during tick T-1.
		// Window [first..last] corresponds to send interval [start(first-1), start(last)].
		long rttNs = GameClock.rttMs() * 1_000_000L;
		long startNs = GameClock.startTimeNs(window.first - 1L) - rttNs;
		long endNs = GameClock.startTimeNs(window.last) - rttNs;
		long center = startNs + (endNs - startNs) / 2L;
		long send = tickPhase.nearestTick(center);
		aimSendNs = send >= startNs && send <= endNs ? send : 0L;
		// The key must go down during the client tick before the aimed one: aim at its middle.
		long press = aimSendNs != 0L ? aimSendNs - 25_000_000L : center;
		targetCenterNs = press - Math.round(calibration.biasMs() * 1_000_000.0);
	}

	/** Refreshes the tab-list ping that stands in until a click round trip was measured. */
	private static void updateTabPing(Minecraft mc) {
		try {
			net.minecraft.client.network.PlayerInfo info = mc.getNetworkHandler().getOnlinePlayer(mc.player.getUuid());
			if (info != null) GameClock.tabPingMs = Math.max(0, info.getPing());
		} catch (Throwable ignored) {
		}
	}

	/** Swaps between the soonest and the widest window, before the countdown audio starts. */
	public void switchWindow(Minecraft mc) {
		if (phase != Phase.COUNTDOWN || window == null || window.alternative == null || cueLocked) return;
		Planner.Window next = window.alternative;
		while (next != window && next.first - GameClock.currentTick() < 60L) next = next.alternative;
		if (next == window) {
			chat(mc, "The other windows are too close or already passed.");
			return;
		}
		window = next;
		updateTargetCenterNs(mc);
		chat(mc, "Now aiming: " + window);
	}

	private void tickCountdown(Minecraft mc) {
		// Keep tracker synced with any ambient sounds while waiting
		boolean moved = feedTrackerSounds(mc, drainNearSounds());
		advanceTracker(mc);

		if (tracker.size() == 0) {
			relock(mc, "RNG desynced during wait (zombie/ambient mismatch) — click payment item to re-sync!");
			return;
		}

		// Did the player close the GUI?
		if (!villagerOpen(mc) || GameClock.lastClientCloseSeq != closeSeqAtCountdown) {
			onPlayerClosedGui(mc);
			return;
		}

		if (moved) {
			// Any click the villager answers uses up random numbers, so the window is worthless now.
			Metronome.stop();
			cueLocked = false;
			window = null;
			replan = true;
			phase = Phase.PLANNING;
			chat(mc, "You clicked a trade slot, which changed the RNG — planning again. Don't touch the slots!");
			return;
		}

		// Recompute targetCenterNs each tick to track any minor clock drift
		updateTargetCenterNs(mc);
		long now = System.nanoTime();
		double remSec = (targetCenterNs - now) / 1_000_000_000.0;
		long remTicks = window.first - GameClock.currentTick();

		// If the window already passed without closing, automatically search for the next one!
		if (GameClock.currentTick() > window.last + 2L) {
			chat(mc, "Window passed — searching for next window...");
			startPlanning(mc);
			return;
		}

		if (!cueLocked && remSec > 3.0 && surroundingsChanged()) {
			chat(mc, "Weather or nearby mobs and players changed — planning again.");
			startPlanning(mc);
			return;
		}

		// Gentle "Get ready!" chime at -5.0s so the player has time to put their finger on Esc.
		if (config.audioMetronome && !readyChimePlayed && remSec <= 5.0 && remSec > 3.0) {
			readyChimePlayed = true;
			PracticeMode.playBeep(mc, 0.75f);
		}

		// Start the clip once and freeze the target so sound and bar stay together.
		if (!cueLocked && remSec <= 2.3) {
			cueLocked = true;
			clipPlaying = config.audioMetronome && Metronome.start(targetCenterNs, config.metronomeVolume);
		}
		if (config.audioMetronome && !clipPlaying && remSec < 2.2) {
			for (int b = 3; b >= 0; b--) {
				long beatTime = targetCenterNs - b * BEAT_NS;
				if (now >= beatTime && lastBeatPlayed != b && (lastBeatPlayed < 0 || b < lastBeatPlayed)) {
					lastBeatPlayed = b;
					PracticeMode.playBeep(mc, b == 0 ? 2.0f : 1.0f);
					break;
				}
			}
		}

		int widthMs = window.width() * 50;
		headline = String.format("PRESS ESC IN %.2f s (%d ticks)", Math.max(0.0, remSec), Math.max(0L, remTicks));
		detail = window.width() + "t (" + widthMs + "ms) -> " + window.wanted;
		subDetail = String.format("Bias %+.1f ms", calibration.biasMs());
		if (window.alternative != null && !cueLocked) {
			Planner.Window other = window.alternative;
			subDetail += String.format(" | %s: %s %dt (%dem) in %.0fs", config.keyWindow, other.tag,
					other.width(), other.emeraldCost(), Math.max(0L, other.first - GameClock.currentTick()) / 20.0);
		}
	}

	private void handleEarlyClose(Minecraft mc) {
		// Player closed during PLANNING; treat as a miss so they can reopen right away!
		enterPostClose(mc, noticedCloseTick(), false, 0L);
	}

	private void onPlayerClosedGui(Minecraft mc) {
		long sendNs = closedByPlayer() ? GameClock.lastClientCloseNs : System.nanoTime();
		if (sendNs - targetCenterNs < -200_000_000L) Metronome.stop();
		// Prefer frame-accurate physical Esc keydown timestamp (avoids 50 ms client-tick quantization).
		boolean haveKeyPress = escPressNs > 0L && Math.abs(sendNs - escPressNs) < 200_000_000L;
		// Distance from the aimed moment. The cue plays biasMs earlier, so that is not the reference.
		if (!haveKeyPress && aimSendNs != 0L) {
			lastErrorMs = (sendNs - aimSendNs) / 1_000_000.0;
		} else {
			lastErrorMs = ((haveKeyPress ? escPressNs : sendNs) - targetCenterNs) / 1_000_000.0 - calibration.biasMs();
		}
		if (closedByPlayer() && Math.abs(lastErrorMs) <= 350.0) calibration.recordResidualMs(lastErrorMs);
		config.calibrationSamples = calibration.serialize();
		config.save();

		long closeTick = noticedCloseTick();

		boolean hit = evaluateCloseHit(closeTick);
		long delta = closeDelta(closeTick, hit);
		logClose(closeTick, hit);
		enterPostClose(mc, closeTick, hit, delta);
	}

	private boolean evaluateCloseHit(long closeTick) {
		// The tracker knows about changes since the plan was made.
		if (tracker != null && tracker.size() > 0) {
			return Planner.goodAt(tracker.sims(), closeTick, objective, initialOffers);
		}
		return window != null && window.contains(closeTick);
	}

	private long closeDelta(long closeTick, boolean hit) {
		if (hit || window == null) return 0L;
		return closeTick < window.first ? (closeTick - window.first) : (closeTick - window.last);
	}

	/** One line per attempt, to compare the aimed window with what happened. */
	private void logClose(long closeTick, boolean hit) {
		File log = new File("config", "villager_rng_assist_closes.csv");
		boolean header = !log.exists();
		try (FileWriter out = new FileWriter(log, true)) {
			if (header) out.write("time_ms,first,last,close,hit,error_ms,remote\n");
			out.write(System.currentTimeMillis() + "," + window.first + "," + window.last + "," + closeTick + ","
					+ hit + "," + Math.round(lastErrorMs) + "," + GameClock.remote + "\n");
		} catch (IOException ignored) {
		}
	}

	private void enterPostClose(Minecraft mc, long closeTick, boolean hit, long delta) {
		phase = Phase.POST_CLOSE;
		closeHit = hit;
		actualCloseTick = closeTick;
		reopenTick = -1L;
		missDeltaTicks = delta;

		// Record CLOSE in tracker so if they reopen we know the remaining resetTimer!
		resetTicksRemainingAtClose = 40;
		if (tracker != null && tracker.size() > 0) {
			resetTicksRemainingAtClose = 1;
			for (Simulator s : tracker.sims()) {
				resetTicksRemainingAtClose = Math.max(resetTicksRemainingAtClose, s.resetTimer);
			}
			// Pure client-side clock can be +/-1 tick on a 50 ms boundary, so fork over [t-1, t, t+1].
			long[] closeCands = new long[]{closeTick - 1L, closeTick, closeTick + 1L};
			tracker.addEvent(Tracker.CLOSE, closeCands, Float.NaN);
		}
		generateTargetTick = closeTick + resetTicksRemainingAtClose;
		applyPostCloseBanner(mc, closeTick, hit, delta);
	}

	private void applyPostCloseBanner(Minecraft mc, long closeTick, boolean hit, long delta) {
		if (hit) {
			try {
				mc.getSoundManager().play(SimpleSoundInstance.of(SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, 1.2f));
			} catch (Throwable ignored) {
			}
			headline = String.format("HIT! (%+.0f ms) Keep GUI closed!", lastErrorMs);
			detail = "New trades generating in 2.0s -> " + (window != null ? window.wanted : "");
			subDetail = "Do NOT reopen or walk until the countdown finishes.";
			chat(mc, String.format("HIT on tick %d (%+.1f ms)! Keep GUI closed for 2 seconds.", closeTick, lastErrorMs));
		} else {
			PracticeMode.playBeep(mc, 0.5f);
			String dir = delta < 0 ? (-delta) + "t EARLY" : delta + "t LATE";
			headline = "MISSED (" + dir + ")! RIGHT-CLICK VILLAGER NOW!";
			detail = "Reopen within 2.0s to PAUSE reset and try again without losing a level!";
			subDetail = String.format("Press error: %+.1f ms (saved to calibration)", lastErrorMs);
			chat(mc, String.format("MISSED (%s, %+.1f ms)! Right-click villager NOW to cancel!", dir, lastErrorMs));
		}
	}

	private void tickPostClose(Minecraft mc) {
		// Keep feeding ambient sounds
		List<GameClock.SoundRecord> fresh = drainNearSounds();
		if (tracker != null) {
			feedTrackerSounds(mc, fresh);
			advanceTracker(mc);
		}

		long nowTick = GameClock.currentTick();

		// Did the player reopen the trade GUI before the 40-tick reset finished?
		// - On a MISS: intentional save! Pause reset and re-plan a new window.
		// - On a HIT: accidental early reopen! Pause reset and re-plan so the level isn't wasted.
		if (reopenTick < 0L && villagerOpen(mc)) {
			long at = GameClock.lastClientInteractEstTick >= actualCloseTick
					? GameClock.lastClientInteractEstTick
					: nowTick;
			if (at <= generateTargetTick) {
				reopenTick = at;
				if (tracker != null) tracker.addEvent(Tracker.OPEN, new long[]{at - 1L, at, at + 1L}, Float.NaN);
			}
		}
		if (reopenTick >= 0L && (tracker == null || tracker.size() == 0)) {
			// The villager did something unpredictable while closed, but the reset is paused all the same.
			setPausedReset((int) Math.max(1L, generateTargetTick - reopenTick), 1);
			relock(mc, "Reset paused, but the villager moved — click payment item to re-lock!");
			return;
		}
		// Wait until the sounds around the reopen have arrived.
		if (reopenTick >= 0L && tracker.now() <= reopenTick + 1L) return;
		if (reopenTick >= 0L) {
			boolean stillPending = false;
			int rem = 0;
			for (Simulator s : tracker.sims()) {
				if (s.needsInit && s.resetTimer > 0) {
					stillPending = true;
					rem = s.resetTimer;
					break;
				}
			}
			if (stillPending) {
				if (!closeHit) {
					config.reopenSaves++;
					config.save();
				}
				PracticeMode.playBeep(mc, 1.4f);
				chat(mc, (closeHit ? "Reopened early! " : "SAVED! ")
						+ "Reset paused with " + rem + " ticks left — planning a new window!");
				if (tracker.unique()) {
					startPlanning(mc);
				} else {
					phase = Phase.COLLECT_SOUNDS;
					headline = (closeHit ? "Reopened early! " : "SAVED! ") + "Click payment item to re-lock";
					detail = "Hypotheses: " + tracker.size() + " | Reset paused (" + rem + "t left)";
					subDetail = "Will re-plan automatically once locked.";
				}
				return;
			}
		}

		if (nowTick >= generateTargetTick + 3L) {
			phase = Phase.DONE;
			if (closeHit) {
				headline = "DONE! Reopen villager to see your new trade!";
				detail = "Expected: " + (window != null ? window.wanted : config.target);
				subDetail = "Press F7 to dismiss or start another level.";
				chat(mc, "New trades should be ready! Open the villager to check.");
			} else {
				headline = "Reset timer finished (missed window)";
				detail = "Open villager to see what generated, or press F7 to try the next level.";
				subDetail = "Tip: press F8 to practice the 4-beat rhythm!";
			}
		}
	}

	private void tickDone(Minecraft mc) {
		if (villagerOpen(mc)) {
			List<Offer> now = readOffers(mc);
			if (now.size() > initialOffers.size()) {
				List<Offer> added = now.subList(initialOffers.size(), now.size());
				Offer got = Targets.chosen(added, objective, initialOffers);
				if (got != null) {
					chat(mc, "SUCCESS! Got: " + got);
				} else {
					chat(mc, "Generated: " + added + (closeHit ? " — not the predicted trade. Usual causes: server lag, or someone or something moved near the villager." : ""));
				}
				phase = Phase.IDLE;
			}
		}
	}

	private List<GameClock.SoundRecord> drainNearSounds() {
		long[] next = new long[1];
		List<GameClock.SoundRecord> copy = GameClock.soundsSince(soundCursor, next);
		soundCursor = next[0];
		List<GameClock.SoundRecord> out = new ArrayList<>();
		for (GameClock.SoundRecord s : copy) {
			double dx = s.x - site[0], dy = s.y - site[1], dz = s.z - site[2];
			// Tight 0.85-block radius prevents neighboring villagers in trading halls from poisoning the tracker.
			double d = dx * dx + dy * dy + dz * dz;
			if (d < 0.72 && !closerToOther(s, d)) out.add(s);
		}
		return out;
	}

	/** Packed trading halls put neighbours within the radius; a sound belongs to the nearest villager. */
	private boolean closerToOther(GameClock.SoundRecord s, double distSq) {
		for (Entity e : villager.world.entities) {
			if (!(e instanceof VillagerEntity) || e == villager) continue;
			double dx = s.x - e.x, dy = s.y - e.y, dz = s.z - e.z;
			if (dx * dx + dy * dy + dz * dz < distSq) return true;
		}
		return false;
	}

	/** Feeds new sounds to the tracker. True when the player clicked or traded, which moves the RNG. */
	private boolean feedTrackerSounds(Minecraft mc, List<GameClock.SoundRecord> list) {
		int page = openOffer(mc);
		// Not while a trade is pending: the simulators count that use themselves when they replay it.
		if (!tradePending && page >= 0) {
			int uses = offerUses[page], max = offerMaxUses[page], disabled = disabledOffersExcept(page);
			tracker.forEach(s -> {
				s.toolUses = uses;
				s.maxTradeUses = max;
				s.disabledOffers = disabled;
			});
		}
		feedSoundsInto(tracker, list);
		boolean moved = false;
		for (GameClock.SoundRecord s : list) {
			if (s.serverTick <= 0L || !s.isTradeOrClick()) continue;
			moved = true;
			if (s.trade) {
				tradePending = true;
				pendingOffer = page;
			}
		}
		return moved;
	}

	/**
	 * Index of the offer a trade would use, or -1. On the first page vanilla accepts the payment of
	 * any offer, so the page alone does not tell. Taking the result clears the offer before we can
	 * look, hence the last one seen on this page counts.
	 */
	private int openOffer(Minecraft mc) {
		int page = openPage(mc);
		if (page != 0) {
			firstPageOffer = 0;
			return page;
		}
		VillagerScreen vs = (VillagerScreen) mc.screen;
		TradeOffer paid = ((TraderMenu) vs.menu).getTraderInventory().getOffer();
		TradeOffers list = vs.getTrader().getOffers(mc.player);
		if (paid != null && list != null) {
			for (int i = 0; i < offerUses.length && i < list.size(); i++) {
				if (list.get(i) == paid) firstPageOffer = i;
			}
		}
		return Math.min(firstPageOffer, offerUses.length - 1);
	}

	/** Used-up offers, not counting {@code page}, whose uses the simulators track themselves. */
	private int disabledOffersExcept(int page) {
		int n = 0;
		for (int i = 0; i < offerUses.length; i++) {
			if (i != page && offerUses[i] >= offerMaxUses[i]) n++;
		}
		return n;
	}

	/** Index of the trade page on screen, or -1. */
	private int openPage(Minecraft mc) {
		if (!villagerOpen(mc) || offerUses.length == 0) return -1;
		return Math.max(0, Math.min(((VillagerScreen) mc.screen).currentPage, offerUses.length - 1));
	}

	private static void feedSoundsInto(Tracker target, List<GameClock.SoundRecord> list) {
		for (GameClock.SoundRecord s : list) {
			if (s.serverTick <= 0L) continue;
			if (s.isAmbient()) {
				target.addAmbient(s.serverTick, s.pitch);
			} else if (s.isTradeOrClick()) {
				// Allow +/-1 tick of packet jitter.
				long[] cands = new long[]{s.serverTick - 1L, s.serverTick, s.serverTick + 1L};
				target.addEvent(s.trade ? Tracker.TRADE : Tracker.CLICK, cands, s.pitch);
			}
		}
	}

	private Simulator buildContext(Minecraft mc, long originTick) {
		Simulator ctx = new Simulator(0L, -80, 0, true, 40, 70);
		ctx.profession = profession;
		ctx.career = career;
		ctx.level = level;
		int page = openOffer(mc);
		ctx.disabledOffers = disabledOffersExcept(page);
		if (page >= 0) {
			ctx.toolUses = offerUses[page];
			ctx.maxTradeUses = offerMaxUses[page];
		}
		ctx.needsInit = tradeUnlockedReset;
		ctx.resetTimer = tradeUnlockedReset ? lastKnownResetTimer : 0;
		ctx.now = originTick;
		ctx.takeSurroundings(surroundings(mc, originTick));
		return ctx;
	}

	/** True once the surroundings have differed from the plan's for a second, not for passers-by. */
	private boolean surroundingsChanged() {
		boolean same = tracker.sims().get(0).sameSurroundings(plannedSurroundings);
		surroundingsChangedTicks = same ? 0 : surroundingsChangedTicks + 1;
		return surroundingsChangedTicks >= 20;
	}

	private void applySurroundings(Minecraft mc) {
		Simulator now = surroundings(mc, tracker.now());
		tracker.forEach(s -> s.takeSurroundings(now));
	}

	/** Time, weather and neighbours, which decide what the villager does. */
	private Simulator surroundings(Minecraft mc, long tick) {
		Simulator s = new Simulator(0L, 0, 0, false, 0, 0);
		s.worldTime = GameClock.timeOfDayAt(tick);
		s.timeStopped = GameClock.packetDaylightStopped;
		s.hasSkyLight = mc.world.dimension.hasSkyLight();
		s.raining = mc.world.isRaining();
		s.thundering = mc.world.isThundering();
		s.biomeCanRain = mc.world.getBiome(new BlockPos(villager.x, villager.y, villager.z)).isRainy();
		s.playerClose3 = playerInRange(mc, 3.0);
		s.otherClose3 = mobInRange(mc, VillagerEntity.class, 3.0);
		s.mobNear = mobInRange(mc, MobEntity.class, 8.0);
		return s;
	}

	private List<Offer> readOffers(Minecraft mc) {
		List<Offer> out = new ArrayList<>();
		if (!villagerOpen(mc)) return out;
		Trader trader = ((VillagerScreen) mc.screen).getTrader();
		if (trader == null) return out;
		TradeOffers list = trader.getOffers(mc.player);
		if (list == null) return out;
		int[] uArr = new int[list.size()];
		int[] mArr = new int[list.size()];
		for (int i = 0; i < list.size(); i++) {
			TradeOffer r = list.get(i);
			out.add(VanillaTradeGen.fromRecipe(r));
			uArr[i] = r.getUses();
			mArr[i] = r.getMaxUses();
		}
		this.offerUses = uArr;
		this.offerMaxUses = mArr;
		return out;
	}

	private static VillagerEntity nearestVillager(Minecraft mc, double maxDist) {
		double maxSq = maxDist * maxDist;
		if (mc.screen instanceof VillagerScreen) {
			Entity trading = mc.world.getEntity(GameClock.lastInteractEntityId);
			if (trading instanceof VillagerEntity) return (VillagerEntity) trading;
		}
		// Prefer the adult villager directly under the player's crosshair (essential in trading halls).
		if (mc.crosshairTarget != null && mc.crosshairTarget.entity instanceof VillagerEntity) {
			VillagerEntity looked = (VillagerEntity) mc.crosshairTarget.entity;
			if (!looked.isBaby()) {
				double dx = looked.x - mc.player.x, dy = looked.y - mc.player.y, dz = looked.z - mc.player.z;
				if (dx * dx + dy * dy + dz * dz <= maxSq) return looked;
			}
		}
		VillagerEntity best = null;
		double bestSq = maxSq;
		for (Entity e : mc.world.entities) {
			if (!(e instanceof VillagerEntity)) continue;
			VillagerEntity v = (VillagerEntity) e;
			if (v.isBaby()) continue;
			double dx = v.x - mc.player.x, dy = v.y - mc.player.y, dz = v.z - mc.player.z;
			double d = dx * dx + dy * dy + dz * dz;
			if (d < bestSq) {
				bestSq = d;
				best = v;
			}
		}
		return best;
	}

	/** Vanilla's test for nearby mobs: their box touches the villager's box grown by the range. */
	private boolean mobInRange(Minecraft mc, Class<? extends MobEntity> type, double range) {
		return !mc.world.getEntitiesOfType(type, villager.getShape().grown(range, 3.0, range), e -> e != villager).isEmpty();
	}

	/** Players are tested by distance instead, and any player counts. */
	private boolean playerInRange(Minecraft mc, double range) {
		for (PlayerEntity p : mc.world.players) {
			if (!p.isSpectator() && p.squaredDistanceTo(villager.x, villager.y, villager.z) < range * range) return true;
		}
		return false;
	}

	public static void chat(Minecraft mc, String msg) {
		try {
			if (mc != null && mc.gui != null && mc.gui.getChat() != null) {
				mc.gui.getChat().addMessage(new LiteralText("\u00a76[VRNG Assist]\u00a7r " + msg));
			}
		} catch (Throwable ignored) {
		}
	}
}
