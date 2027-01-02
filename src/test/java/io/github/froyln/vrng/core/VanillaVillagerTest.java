package io.github.froyln.vrng.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import com.google.common.base.Predicate;
import io.github.froyln.vrng.game.GameClock;
import io.github.froyln.vrng.game.VanillaTradeGen;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;

import net.minecraft.Bootstrap;
import net.minecraft.block.Blocks;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ai.goal.GoalSelector;
import net.minecraft.entity.living.mob.MobEntity;
import net.minecraft.entity.living.mob.passive.VillagerEntity;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.entity.living.player.PlayerInventory;
import net.minecraft.inventory.menu.ActionType;
import net.minecraft.inventory.menu.TraderMenu;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.stat.Stat;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.profiler.Profiler;
import net.minecraft.world.World;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.Biomes;
import net.minecraft.world.chunk.ChunkSource;
import net.minecraft.world.dimension.OverworldDimension;
import net.minecraft.world.village.SavedVillageData;
import net.minecraft.world.village.Village;
import net.minecraft.world.village.trade.TradeOffer;
import net.minecraft.world.village.trade.TradeOffers;

/**
 * Runs Minecraft's own villager and trade menu in a stub world next to the {@link Simulator}. The
 * other tests only show that the mod agrees with itself; this one notices wrong assumptions about
 * vanilla.
 */
@RunWith(GameRunner.class)
public class VanillaVillagerTest {
	private static final int RUNS = 60;
	private static TradeGen previousTrades;

	@BeforeClass
	public static void startGame() {
		Bootstrap.init();
		VanillaTradeGen.init();
		previousTrades = Simulator.trades;
		Simulator.trades = VanillaTradeGen.INSTANCE;
	}

	@AfterClass
	public static void restoreTrades() {
		Simulator.trades = previousTrades;
	}

	@Test
	public void playerCloseAndMobNear() throws Exception {
		compare(new Scene(2.0, 6.0, false, false), 1, 300);
	}

	@Test
	public void playerFartherAway() throws Exception {
		compare(new Scene(4.0, 6.0, false, false), 1, 300);
	}

	@Test
	public void otherVillagerReachedOnlyByItsBox() throws Exception {
		compare(new Scene(4.0, 3.4, false, false), 1, 300);
	}

	@Test
	public void loneVillagerOverMinutes() throws Exception {
		compare(new Scene(2.0, 0.0, false, false), 1, 6000);
	}

	@Test
	public void night() throws Exception {
		compare(new Scene(2.0, 6.0, true, false), 1, 300);
	}

	@Test
	public void thunderstormAtNoon() throws Exception {
		compare(new Scene(2.0, 6.0, false, true), 1, 300);
	}

	@Test
	public void farmer() throws Exception {
		compare(new Scene(2.0, 6.0, false, false), 0, 300);
	}

	@Test
	public void soundsOfARealTradeAreTracked() throws Exception {
		Random random = new Random(8L);
		for (ActionType how : new ActionType[]{ActionType.PICKUP, ActionType.QUICK_MOVE}) {
			for (int wait : new int[]{5, 19, 20, 21, 40, 120}) {
				Vanilla v = new Vanilla(random.nextLong(), new Scene(2.0, 6.0, false, false), 1);
				TradeOffers offers = new TradeOffers();
				offers.add(new TradeOffer(new ItemStack(Items.PAPER, 10), Items.EMERALD));
				set(v.villager, "traderOffers", offers);
				Simulator sim = v.model();
				TraderMenu menu = v.open();
				for (int i = 0; i < 30; i++) v.tick();
				while (sim.now < 30L) sim.tick();
				Tracker tracker = new Tracker(Collections.singletonList(sim), 30L, 1, 0);

				v.sounds.clear();
				v.player.inventory.setCursorItem(new ItemStack(Items.PAPER, 10));
				menu.onClickSlot(0, 0, ActionType.PICKUP, v.player);
				for (int i = 0; i < wait; i++) v.tick();
				menu.onClickSlot(2, 0, how, v.player);
				long end = v.now + 3L;
				while (v.now < end) v.tick();

				for (Sound s : v.sounds) {
					GameClock.SoundRecord r = s.record();
					if (r.isAmbient()) {
						tracker.addAmbient(s.tick, s.pitch);
					} else {
						assertTrue(s.name, r.isTradeOrClick());
						long[] ticks = {s.tick - 1L, s.tick, s.tick + 1L};
						tracker.addEvent(s.tick == 30L ? Tracker.CLICK : Tracker.TRADE, ticks, s.pitch);
					}
				}
				tracker.advanceTo(end);
				String at = how + " after " + wait + " ticks";
				assertEquals(at, 1, tracker.size());
				assertEquals(at, v.random.seed, tracker.sims().get(0).seed);
				assertEquals(at, 1, offers.get(0).getUses());
				assertEquals(at, 1, tracker.sims().get(0).toolUses);
			}
		}
	}

	/** Same random state on every tick with the GUI open, then after closing until the new trades. */
	private static void compare(Scene scene, int profession, int openTicks) throws Exception {
		Random random = new Random(42L);
		int finished = 0;
		for (int run = 0; run < RUNS; run++) {
			Vanilla v = new Vanilla(random.nextLong(), scene, profession);
			Simulator sim = v.model();
			v.open();
			int ticks = 20 + random.nextInt(openTicks);
			for (int i = 0; i < ticks; i++) {
				v.tick();
				sim.tick();
				assertEquals("run " + run + ", open tick " + i, v.random.seed, sim.seed);
			}
			v.villager.setCustomer(null);
			sim.close();
			for (int i = 0; i < 40; i++) {
				sim.tick();
				if (sim.lost) break; // walks off, which the stub world cannot do and the mod reports
				v.tick();
				assertEquals("run " + run + ", closed tick " + i, v.random.seed, sim.seed);
			}
			if (sim.lost) continue;
			finished++;
			TradeOffers offers = (TradeOffers) get(v.villager, "traderOffers");
			assertEquals(offers.size(), sim.generated.offers.size());
			for (int i = 0; i < offers.size(); i++) {
				assertEquals(VanillaTradeGen.fromRecipe(offers.get(i)), sim.generated.offers.get(i));
			}
		}
		assertTrue("only " + finished + " runs finished", finished > RUNS / 2);
	}

	private static final class Scene {
		final double playerDistance;
		/** Distance of another villager, or 0. */
		final double otherDistance;
		final boolean night;
		final boolean storm;

		Scene(double playerDistance, double otherDistance, boolean night, boolean storm) {
			this.playerDistance = playerDistance;
			this.otherDistance = otherDistance;
			this.night = night;
			this.storm = storm;
		}
	}

	private static final class Sound {
		final String name;
		final float pitch;
		final long tick;

		Sound(String name, float pitch, long tick) {
			this.name = name;
			this.pitch = pitch;
			this.tick = tick;
		}

		GameClock.SoundRecord record() {
			GameClock.clear();
			GameClock.onSoundPacket(name, pitch, 0, 0, 0, false, 1L);
			GameClock.SoundRecord r = GameClock.soundsSince(0L, new long[1]).get(0);
			GameClock.clear();
			return r;
		}
	}

	/** A real villager at the origin, trading with a player, with only its random calls observed. */
	private static final class Vanilla {
		final List<Sound> sounds = new ArrayList<>();
		final Scene scene;
		final VillagerEntity villager;
		final StubPlayer player;
		final CountingRandom random;
		final int divider;
		long now;

		Vanilla(long seed, Scene scene, int profession) throws Exception {
			this.scene = scene;
			StubWorld world = allocate(StubWorld.class);
			world.owner = this;
			world.nearby = new ArrayList<>();
			world.villages = allocate(StubVillages.class);
			set(world, "profiler", new Profiler());
			set(world, "players", new ArrayList<>());
			set(world, "dimension", allocate(StubDimension.class));
			set(world, "random", new Random(1L));

			player = allocate(StubPlayer.class);
			player.x = scene.playerDistance;
			player.world = world;
			set(player, "inventory", new PlayerInventory(player));
			set(player, "passengers", new ArrayList<>());
			set(player, "shape", new Box(player.x - 0.3, 0.0, -0.3, player.x + 0.3, 1.8, 0.3));
			world.players.add(player);

			villager = villager(world, 0.0);
			villager.setProfession(profession);
			random = new CountingRandom(seed);
			set(villager, "random", random);
			divider = 1 + (int) ((seed >>> 8) & 63L);
			set(villager, "profession", divider); // name clash in the mappings: the AI scan divider
			set(villager, "traderOffers", new TradeOffers());
			set(villager, "career", 1);
			set(villager, "careerLevel", 1);
			set(villager, "levelUpCountdown", 40);
			set(villager, "levelUp", true);
			villager.ambientSoundDelay = -80;
			villager.onGround = true;
			set(get(villager, "goalSelector"), "profiler", world.profiler);
			method(villager.getClass(), "initGoals").invoke(villager);
			if (scene.otherDistance > 0.0) villager(world, scene.otherDistance);
		}

		private static VillagerEntity villager(StubWorld world, double z) {
			VillagerEntity v = new VillagerEntity(null);
			v.world = world;
			v.setPosition(0.0, 0.0, z);
			world.nearby.add(v);
			return v;
		}

		/** The mod's model of this villager in its current state. */
		Simulator model() {
			Simulator s = new Simulator(random.seed, -80, 0, false, 0, divider);
			s.profession = villager.getProfession();
			s.career = 1;
			s.level = 1;
			s.needsInit = true;
			s.resetTimer = 40;
			s.playerClose3 = scene.playerDistance < 3.0;
			s.otherClose3 = scene.otherDistance > 0.0 && scene.otherDistance < 3.6;
			s.mobNear = scene.otherDistance > 0.0;
			s.hasSkyLight = true;
			s.worldTime = scene.night ? 18000L : 6000L;
			s.raining = scene.storm;
			s.thundering = scene.storm;
			s.open();
			return s;
		}

		TraderMenu open() {
			villager.setCustomer(player);
			TraderMenu menu = new TraderMenu(player.inventory, villager, player.world);
			player.menu = menu;
			return menu;
		}

		/** The parts of a villager's tick that draw random numbers while it stands still. */
		void tick() throws Exception {
			if (random.nextInt(1000) < villager.ambientSoundDelay++) {
				villager.ambientSoundDelay = -80;
				villager.playAmbientSound();
			}
			try {
				((GoalSelector) get(villager, "goalSelector")).tick();
				method(villager.getClass(), "mobAiTick").invoke(villager);
			} catch (InvocationTargetException e) {
				throw new AssertionError(e.getCause());
			}
			now++;
		}
	}

	/** java.util.Random with a readable state. */
	private static final class CountingRandom extends Random {
		long seed;

		CountingRandom(long state) {
			super(0L);
			seed = state & ((1L << 48) - 1L);
		}

		@Override
		protected int next(int bits) {
			seed = (seed * 0x5DEECE66DL + 0xBL) & ((1L << 48) - 1L);
			return (int) (seed >>> (48 - bits));
		}
	}

	private static final class StubDimension extends OverworldDimension {
		@Override
		public boolean hasSkyLight() {
			return true;
		}
	}

	private static final class StubVillages extends SavedVillageData {
		StubVillages() {
			super("unused");
		}

		@Override
		public void markForUpdate(BlockPos pos) {
		}

		@Override
		public Village getNearestVillage(BlockPos pos, int radius) {
			return null;
		}
	}

	private static final class StubPlayer extends PlayerEntity {
		StubPlayer() {
			super(null, null);
		}

		@Override
		public boolean isSpectator() {
			return false;
		}

		@Override
		public boolean isCreative() {
			return false;
		}

		@Override
		public boolean isAlive() {
			return true;
		}

		@Override
		public float getEyeHeight() {
			return 1.62F;
		}

		@Override
		public String getName() {
			return "player";
		}

		@Override
		public void incrementStat(Stat stat) {
		}

		@Override
		public void incrementStat(Stat stat, int amount) {
		}
	}

	private static final class StubWorld extends World {
		Vanilla owner;
		List<Entity> nearby;
		SavedVillageData villages;

		StubWorld() {
			super(null, null, null, null, false);
		}

		@Override
		protected ChunkSource createChunkCache() {
			return null;
		}

		@Override
		protected boolean isChunkLoadedAt(int x, int z, boolean allowEmpty) {
			return true;
		}

		@Override
		public BlockState getBlockState(BlockPos pos) {
			return Blocks.AIR.defaultState();
		}

		@Override
		public boolean containsMaterial(Box box, Material material) {
			return false;
		}

		@Override
		public boolean isSunny() {
			return !owner.scene.night && !owner.scene.storm;
		}

		@Override
		public boolean isRaining() {
			return owner.scene.storm;
		}

		@Override
		public Biome getBiome(BlockPos pos) {
			return Biomes.PLAINS;
		}

		@Override
		public SavedVillageData getVillages() {
			return villages;
		}

		@Override
		public <T extends Entity> List<T> getEntitiesOfType(Class<? extends T> type, Box box, Predicate<? super T> filter) {
			List<T> out = new ArrayList<>();
			for (Entity e : nearby) {
				if (!type.isInstance(e) || !e.getShape().intersects(box)) continue;
				T t = type.cast(e);
				if (filter == null || filter.apply(t)) out.add(t);
			}
			return out;
		}

		@Override
		public void playSound(PlayerEntity except, double x, double y, double z, SoundEvent sound, SoundCategory category,
				float volume, float pitch) {
			owner.sounds.add(new Sound(sound.getLocation().getPath(), pitch, owner.now));
		}

		@Override
		public boolean addEntity(Entity entity) {
			return true;
		}

		@Override
		public void doEntityEvent(Entity entity, byte event) {
		}
	}

	/** Creates an object without its constructor, which would need a whole running game. */
	private static <T> T allocate(Class<T> type) throws Exception {
		Class<?> unsafe = Class.forName("sun.misc.Unsafe");
		Field instance = unsafe.getDeclaredField("theUnsafe");
		instance.setAccessible(true);
		return type.cast(unsafe.getMethod("allocateInstance", Class.class).invoke(instance.get(null), type));
	}

	private static Field field(Class<?> type, String name) {
		for (Class<?> c = type; c != null; c = c.getSuperclass()) {
			try {
				Field f = c.getDeclaredField(name);
				f.setAccessible(true);
				return f;
			} catch (NoSuchFieldException ignored) {
				// look in the superclass
			}
		}
		throw new AssertionError(name);
	}

	private static void set(Object target, String name, Object value) throws Exception {
		field(target.getClass(), name).set(target, value);
	}

	private static Object get(Object target, String name) throws Exception {
		return field(target.getClass(), name).get(target);
	}

	private static Method method(Class<?> type, String name) {
		for (Class<?> c = type; c != null; c = c.getSuperclass()) {
			try {
				Method m = c.getDeclaredMethod(name);
				m.setAccessible(true);
				return m;
			} catch (NoSuchMethodException ignored) {
				// look in the superclass
			}
		}
		throw new AssertionError(name);
	}
}
