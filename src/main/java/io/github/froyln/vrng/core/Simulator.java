package io.github.froyln.vrng.core;

/**
 * Per-tick model of one 1.12.2 villager's Random: ambient sound, AI task RNG,
 * randomTickDivider, trade reset countdown and trade generation.
 *
 * <p>Model ported from "Villager RNG Manipulator" 0.5.0 (1.12.2 Forge). Sounds return
 * the exact pitch (adult villager: (nextFloat - nextFloat) * 0.2 + 1) or NaN when silent.
 */
public final class Simulator implements TradeGen.Rng {
	/** Task table in EntityAITasks order: priority and mutex bits of the RNG-relevant tasks. */
	// 0 Swim(0,4) 1 Avoid(1,1) 2 Trade(1,5) 3 Look(1,2) 4 MoveIndoors(2,1) 5 Restrict(3,0)
	// 6 OpenDoor(4,0) 7 MoveRestr(5,1) 8 Mate(6,3) 9 Golem(7,3) 10 Watch2(9,3)
	// 11 Interact(9,3) 12 Wander(9,1) 13 Watch(10,2)
	private static final int[] PRIO = {0, 1, 1, 1, 2, 3, 4, 5, 6, 7, 9, 9, 9, 10};
	private static final int[] MUTEX = {4, 1, 5, 2, 1, 0, 0, 1, 3, 3, 3, 3, 1, 2};

	public static volatile TradeGen trades;

	public long seed;
	/** livingSoundTime. */
	public int ls;
	/** EntityAITasks tick counter (task scan every third tick). */
	public int tc;
	/** GUI open: villager.isTrading() is true. */
	public boolean trading;
	/** LookAtTradePlayer task active and timer (lookTime). */
	public boolean lookActive;
	public int look;
	/** WatchClosest2 (player) task active and lookTime. */
	public boolean watchingPlayer;
	public int lookPlayer;
	/** WatchClosest (EntityLiving) task active and lookTime. */
	public boolean watchingEntity;
	public int lookEntity;
	public int randomTickDivider;
	/** timeUntilReset. */
	public int resetTimer;
	/** needsInitilization. */
	public boolean needsInit;
	public long calls;
	/** The model can no longer follow the villager (it started walking, mating, ...). */
	public boolean lost;
	public int profession = -1;
	/** 1-based career id (0 = unknown). */
	public int career;
	/** 1-based career level (0 = unknown). */
	public int level;
	public int disabledOffers;
	/** toolUses of the recipe that is traded (the last one). */
	public int toolUses;
	public int maxTradeUses = 7;
	public long worldTime = -1L;
	public boolean timeStopped;
	public boolean hasSkyLight = true;
	public boolean raining;
	public boolean thundering;
	public boolean biomeCanRain = true;
	/** Player within 3 blocks (WatchClosest2 range). */
	public boolean playerClose3;
	/** Another villager within 3 blocks (VillagerInteract). */
	public boolean otherClose3;
	/** Another mob in range of WatchClosest (8 blocks, 3 vertically). */
	public boolean mobNear = true;
	public TradeGen.Result generated;
	/** Absolute tick (see {@link #tick}) of the villager update that generated the offers. */
	public long generatedTick = -1L;
	/** Absolute number of the next villager update (server tick). */
	public long now;

	public Simulator(long seed, int ls, int tc, boolean lookActive, int look, int randomTickDivider) {
		this.seed = seed & Lcg.MASK;
		this.ls = ls;
		this.tc = tc;
		this.trading = true;
		this.lookActive = lookActive;
		this.look = look;
		this.randomTickDivider = randomTickDivider;
	}

	public Simulator copy() {
		Simulator s = new Simulator(seed, ls, tc, lookActive, look, randomTickDivider);
		s.trading = trading;
		s.watchingPlayer = watchingPlayer;
		s.lookPlayer = lookPlayer;
		s.watchingEntity = watchingEntity;
		s.lookEntity = lookEntity;
		s.resetTimer = resetTimer;
		s.needsInit = needsInit;
		s.calls = calls;
		s.lost = lost;
		s.profession = profession;
		s.career = career;
		s.level = level;
		s.disabledOffers = disabledOffers;
		s.toolUses = toolUses;
		s.maxTradeUses = maxTradeUses;
		s.generated = generated;
		s.generatedTick = generatedTick;
		s.now = now;
		s.takeSurroundings(this);
		return s;
	}

	/** True when the villager would behave the same, apart from the time of day running on. */
	public boolean sameSurroundings(Simulator o) {
		return timeStopped == o.timeStopped && hasSkyLight == o.hasSkyLight && raining == o.raining
				&& thundering == o.thundering && biomeCanRain == o.biomeCanRain
				&& playerClose3 == o.playerClose3 && otherClose3 == o.otherClose3 && mobNear == o.mobNear;
	}

	/** Copies what the villager perceives, as opposed to its own state. */
	public void takeSurroundings(Simulator o) {
		worldTime = o.worldTime;
		timeStopped = o.timeStopped;
		hasSkyLight = o.hasSkyLight;
		raining = o.raining;
		thundering = o.thundering;
		biomeCanRain = o.biomeCanRain;
		playerClose3 = o.playerClose3;
		otherClose3 = o.otherClose3;
		mobNear = o.mobNear;
	}

	/** Key of the RNG-relevant state; equal keys behave identically from now on. */
	public String key() {
		return rngKey() + " " + resetTimer;
	}

	/** Like {@link #key()} without the reset timer, which is paused and inaudible while trading. */
	public String rngKey() {
		return seed + " " + ls + " " + tc % 3 + " " + trading + " " + lookActive + " " + (lookActive ? look : 0)
				+ " " + watchingPlayer + " " + (watchingPlayer ? lookPlayer : 0) + " " + watchingEntity + " "
				+ (watchingEntity ? lookEntity : 0) + " " + randomTickDivider + " " + needsInit
				+ " " + toolUses + " " + now;
	}

	@Override
	public int nextBits(int bits) {
		++calls;
		seed = seed * Lcg.A + Lcg.C & Lcg.MASK;
		return (int) (seed >>> 48 - bits);
	}

	@Override
	public int nextInt(int bound) {
		if ((bound & -bound) == bound) {
			return (int) ((long) bound * (long) nextBits(31) >> 31);
		}
		int bits, val;
		do {
			bits = nextBits(31);
			val = bits % bound;
		} while (bits - val + (bound - 1) < 0);
		return val;
	}

	@Override
	public float nextFloat() {
		return (float) nextBits(24) / 1.6777216E7f;
	}

	/** EntityLiving.getSoundPitch() for an adult. */
	private float pitch() {
		float f = nextFloat();
		float f2 = nextFloat();
		return (f - f2) * 0.2F + 1.0F;
	}

	/** One villager update (server tick {@link #now}). Returns the ambient sound pitch or NaN. */
	public float tick() {
		++now;
		if (worldTime >= 0L && !timeStopped) ++worldTime;
		float sound = Float.NaN;
		if (nextInt(1000) < ls++) {
			ls = -80;
			sound = pitch();
		}
		tasks();
		if (--randomTickDivider <= 0) {
			randomTickDivider = 70 + nextInt(50);
		}
		if (!trading && resetTimer > 0 && --resetTimer <= 0 && needsInit) {
			int disabled = disabledOffers + (toolUses >= maxTradeUses ? 1 : 0);
			for (int i = 0; i < disabled; ++i) {
				nextInt(6);
				nextInt(6);
			}
			disabledOffers = 0;
			TradeGen gen = trades;
			if (profession >= 0 && gen != null) {
				if (career != 0 && level != 0) {
					level++;
				} else {
					int n = gen.careerCount(profession);
					if (n <= 0) {
						lost = true;
					} else {
						career = nextInt(n) + 1;
						level = 1;
					}
				}
				if (!lost) {
					generated = gen.generate(this, profession, career, level);
					generatedTick = now - 1;
					if (generated.incomplete) lost = true;
				}
			} else {
				lost = true;
			}
			needsInit = false;
		}
		return sound;
	}

	/** 1.12.2 WorldProvider.isDaytime(): world.getSkylightSubtracted() < 4. */
	private boolean isDay() {
		if (!hasSkyLight) return true;
		if (worldTime < 0L) return true;
		int i = (int) (worldTime % 24000L);
		if (i < 0) i += 24000;
		float f = ((float) i + 1.0F) / 24000.0F - 0.25F;
		if (f < 0.0F) ++f;
		if (f > 1.0F) --f;
		float f1 = 1.0F - (float) ((Math.cos((double) f * Math.PI) + 1.0D) / 2.0D);
		f = f + (f1 - f) / 3.0F;
		float b = 1.0F - (float) (Math.cos((double) f * (Math.PI * 2.0)) * 2.0D + 0.5D);
		if (b < 0.0F) b = 0.0F;
		if (b > 1.0F) b = 1.0F;
		b = 1.0F - b;
		if (raining) b *= 1.0F - 5.0F / 16.0F;
		if (thundering) b *= 1.0F - 5.0F / 16.0F;
		int sub = (int) ((1.0F - b) * 11.0F);
		return sub < 4;
	}

	private boolean wantsIndoors() {
		if (!hasSkyLight) return false;
		return !isDay() || (raining && !biomeCanRain);
	}

	/** EntityAITasks.canUse(): all tasks are interruptible, higher priority (lower number) preempts. */
	private boolean canUse(int idx) {
		int prio = PRIO[idx];
		int mutex = MUTEX[idx];
		if (trading && idx != 2 && prio >= PRIO[2] && (mutex & MUTEX[2]) != 0) return false;
		if (lookActive && idx != 3 && prio >= PRIO[3] && (mutex & MUTEX[3]) != 0) return false;
		if (watchingPlayer && idx != 10 && prio >= PRIO[10] && (mutex & MUTEX[10]) != 0) return false;
		if (watchingEntity && idx != 13 && prio >= PRIO[13] && (mutex & MUTEX[13]) != 0) return false;
		return true;
	}

	private void tasks() {
		boolean scan = tc % 3 == 0;
		tc++;
		if (scan) {
			// 3 LookAtTradePlayer (1,2)
			if (lookActive) {
				if (!canUse(3) || look <= 0) lookActive = false;
			} else if (trading && canUse(3)) {
				lookActive = true;
				look = 40 + nextInt(40);
			}
			// 4 MoveIndoors (2,1): 0 would start walking to a village door (unknown geometry).
			if (canUse(4) && wantsIndoors()) {
				if (nextInt(50) == 0) lost = true;
			}
			// 8 VillagerMate (6,3)
			if (canUse(8)) {
				nextInt(500);
			}
			// 10 WatchClosest2 player (9,3)
			if (watchingPlayer) {
				if (!canUse(10) || lookPlayer <= 0 || !playerClose3) watchingPlayer = false;
			} else if (!trading && canUse(10)) {
				nextFloat(); // chance 1.0F: always passes
				if (playerClose3) {
					watchingPlayer = true;
					lookPlayer = 40 + nextInt(40);
				}
			}
			// 11 VillagerInteract (9,3)
			if (!trading && canUse(11)) {
				float g = nextFloat();
				if (g < 0.02F && otherClose3) lost = true;
			}
			// 12 WanderAvoidWater (9,1)
			if (!trading && canUse(12)) {
				int r = nextInt(120);
				if (r == 0) lost = true;
			}
			// 13 WatchClosest EntityLiving (10,2)
			if (watchingEntity) {
				if (!canUse(13) || lookEntity <= 0) watchingEntity = false;
			} else if (canUse(13)) {
				float f = nextFloat();
				if (f < 0.02F && mobNear) {
					watchingEntity = true;
					lookEntity = 40 + nextInt(40);
				}
			}
		} else {
			if (lookActive && look <= 0) lookActive = false;
			if (watchingPlayer && (lookPlayer <= 0 || !playerClose3)) watchingPlayer = false;
			if (watchingEntity && lookEntity <= 0) watchingEntity = false;
		}
		if (lookActive) --look;
		if (watchingPlayer) --lookPlayer;
		if (watchingEntity) --lookEntity;
	}

	/** Click on a payment slot that re-checks the result (verifySellingItem). Pitch or NaN. */
	public float click() {
		if (ls > -60) {
			ls = -80;
			return pitch();
		}
		return Float.NaN;
	}

	/** Taking the result (useRecipe): sound plus RNG. Returns the pitch of the "yes" sound. */
	public float trade() {
		ls = -80;
		float p = pitch();
		nextInt(4); // int i = 3 + rand.nextInt(4)
		++toolUses;
		boolean reset;
		if (toolUses == 1) {
			reset = true; // short-circuit: rand.nextInt(5) is not called
		} else {
			reset = nextInt(5) == 0;
		}
		if (reset) {
			resetTimer = 40;
			needsInit = true;
		}
		return p;
	}

	public void close() {
		trading = false;
	}

	public void open() {
		trading = true;
	}
}
