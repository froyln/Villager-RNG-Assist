package io.github.froyln.vrng.game;

import io.github.froyln.vrng.core.Offer;
import io.github.froyln.vrng.core.Targets;
import io.github.froyln.vrng.core.TradeGen;
import net.minecraft.client.resource.language.I18n;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.entity.living.mob.passive.VillagerEntity;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.text.LiteralText;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.village.trade.TradeOffer;
import net.minecraft.world.village.trade.TradeOffers;
import net.minecraft.world.village.trade.Trader;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/** Vanilla 1.12.2 trade table bridge backed by {@link VillagerEntity#TRADE_SOURCES}. */
public final class VanillaTradeGen implements TradeGen {
	public static final VanillaTradeGen INSTANCE = new VanillaTradeGen();

	private VanillaTradeGen() {
	}

	public static void init() {
		Targets.enchantedBookId = Item.getId(Items.ENCHANTED_BOOK);
		Offer.namer = new Offer.Namer() {
			@Override
			public String item(int id, int meta) {
				try {
					Item it = Item.byId(id);
					if (it != null) return new ItemStack(it, 1, meta).getHoverName();
				} catch (Throwable ignored) {
				}
				return "item#" + id;
			}

			@Override
			public String enchantment(int id) {
				try {
					Enchantment e = Enchantment.byId(id);
					if (e != null) {
						String key = e.getTranslationKey();
						String translated = I18n.translate(key);
						if (translated != null && !translated.equals(key)) return translated;
						return key.startsWith("enchantment.") ? key.substring(12) : key;
					}
				} catch (Throwable ignored) {
				}
				return "enchantment#" + id;
			}
		};
	}

	@Override
	public int careerCount(int profession) {
		VillagerEntity.TradeSource[][][][] table = VillagerEntity.TRADE_SOURCES;
		if (profession < 0 || profession >= table.length) return -1;
		return table[profession].length;
	}

	/** True when this villager's career has at least one more level to unlock. */
	public static boolean hasNextLevel(int profession, int career, int currentLevel) {
		VillagerEntity.TradeSource[][][][] table = VillagerEntity.TRADE_SOURCES;
		if (profession < 0 || profession >= table.length) return false;
		VillagerEntity.TradeSource[][][] careers = table[profession];
		if (career < 1 || career > careers.length) return false;
		return currentLevel < careers[career - 1].length;
	}

	/** Human-readable vanilla 1.12.2 career name (profession 0..4, 1-based career). */
	public static String careerName(int profession, int career) {
		String[][] names = {
				{"Farmer", "Fisherman", "Shepherd", "Fletcher"},
				{"Librarian", "Cartographer"},
				{"Cleric"},
				{"Armorer", "Weapon Smith", "Tool Smith"},
				{"Butcher", "Leatherworker"}
		};
		if (profession >= 0 && profession < names.length && career >= 1 && career <= names[profession].length) {
			return names[profession][career - 1];
		}
		return "Villager";
	}

	/**
	 * Returns the item IDs that the next career level unlocks (deterministic across RNG).
	 * Used to warn the player immediately if their target item cannot appear on this level.
	 */
	public static List<Offer> previewNextLevel(int profession, int career, int currentLevel) {
		if (!hasNextLevel(profession, career, currentLevel)) return java.util.Collections.emptyList();
		Rng fixed = new Rng() {
			@Override public int nextBits(int bits) { return bits <= 0 ? 0 : 49 & ((1 << bits) - 1); }
			@Override public int nextInt(int bound) { return bound <= 0 ? 0 : 49 % bound; }
			@Override public float nextFloat() { return 49.0f / 16777216.0f; }
		};
		return INSTANCE.generate(fixed, profession, career, currentLevel + 1).offers;
	}

	@Override
	public Result generate(Rng rng, int profession, int career, int level) {
		List<Offer> out = new ArrayList<>();
		VillagerEntity.TradeSource[][][][] table = VillagerEntity.TRADE_SOURCES;
		if (profession < 0 || profession >= table.length) return new Result(out, true);
		VillagerEntity.TradeSource[][][] careers = table[profession];
		if (career < 1 || career > careers.length || level < 1) return new Result(out, false);
		VillagerEntity.TradeSource[][] levels = careers[career - 1];
		if (level > levels.length) return new Result(out, false);
		VillagerEntity.TradeSource[] sources = levels[level - 1];
		if (sources == null) return new Result(out, false);

		Random random = TradeGen.asRandom(rng);
		TradeOffers recipes = new TradeOffers();
		Trader dummy = new DummyTrader();
		boolean incomplete = false;
		for (VillagerEntity.TradeSource src : sources) {
			if (src instanceof VillagerEntity.MapForEmeralds) {
				VillagerEntity.MapForEmeralds map = (VillagerEntity.MapForEmeralds) src;
				int price = map.emeralds.pick(random);
				recipes.add(new TradeOffer(
						new ItemStack(Items.EMERALD, price),
						new ItemStack(Items.COMPASS),
						new ItemStack(Items.FILLED_MAP)));
				continue;
			}
			try {
				src.provide(dummy, recipes, random);
			} catch (Throwable t) {
				incomplete = true;
			}
		}
		for (TradeOffer r : recipes) out.add(fromRecipe(r));
		return new Result(out, incomplete);
	}

	public static Offer fromRecipe(TradeOffer r) {
		ItemStack b1 = r.getPrimaryPayment();
		ItemStack b2 = r.getSecondaryPayment();
		ItemStack sell = r.getResult();
		int id1 = Item.getId(b1.getItem());
		int meta1 = b1.getMetadata();
		int n1 = b1.getSize();
		boolean has2 = r.hasSecondaryPayment() && !b2.isEmpty();
		int id2 = has2 ? Item.getId(b2.getItem()) : -1;
		int meta2 = has2 ? b2.getMetadata() : 0;
		int n2 = has2 ? b2.getSize() : 0;
		int idSell = Item.getId(sell.getItem());
		int metaSell = sell.getMetadata();
		int nSell = sell.getSize();
		return new Offer(id1, meta1, n1, id2, meta2, n2, idSell, metaSell, nSell, enchantsOf(sell));
	}

	private static int[] enchantsOf(ItemStack stack) {
		if (stack == null || stack.isEmpty() || !stack.hasNbt()) return null;
		NbtCompound tag = stack.getNbt();
		if (tag == null) return null;
		List<int[]> out = new ArrayList<>();
		for (String key : new String[]{"StoredEnchantments", "ench"}) {
			NbtList list = tag.getList(key, 10);
			for (int i = 0; i < list.size(); ++i) {
				NbtCompound c = list.getCompound(i);
				out.add(new int[]{c.getShort("id") & 0xFFFF, c.getShort("lvl")});
			}
		}
		if (out.isEmpty()) return null;
		out.sort((a, b) -> Integer.compare(a[0], b[0]));
		int[] res = new int[out.size() * 2];
		for (int i = 0; i < out.size(); ++i) {
			res[2 * i] = out.get(i)[0];
			res[2 * i + 1] = out.get(i)[1];
		}
		return res;
	}

	/** Detects (1-based career, 1-based level) from the currently visible offers. */
	public static int[] detectCareer(int profession, List<Offer> current) {
		int filledMapId = Item.getId(Items.FILLED_MAP);
		List<int[]> observed = new ArrayList<>();
		for (Offer o : current) observed.add(o.pattern(filledMapId));
		Rng fixed = new Rng() {
			@Override
			public int nextBits(int bits) {
				return bits <= 0 ? 0 : 49 & ((1 << bits) - 1);
			}

			@Override
			public int nextInt(int bound) {
				return bound <= 0 ? 0 : 49 % bound;
			}

			@Override
			public float nextFloat() {
				return 49.0f / 16777216.0f;
			}
		};
		int count = INSTANCE.careerCount(profession);
		for (int c = 1; c <= count; ++c) {
			List<int[]> cumulative = new ArrayList<>();
			for (int lvl = 1; lvl <= 8; ++lvl) {
				Result r = INSTANCE.generate(fixed, profession, c, lvl);
				if (r.offers.isEmpty()) break;
				for (Offer o : r.offers) cumulative.add(o.pattern(filledMapId));
				if (samePattern(cumulative, observed)) return new int[]{c, lvl};
			}
		}
		return null;
	}

	private static boolean samePattern(List<int[]> a, List<int[]> b) {
		if (a.size() != b.size()) return false;
		for (int i = 0; i < a.size(); ++i) {
			if (!Arrays.equals(a.get(i), b.get(i))) return false;
		}
		return true;
	}

	private static final class DummyTrader implements Trader {
		@Override public void setCustomer(PlayerEntity player) {}
		@Override public PlayerEntity getCustomer() { return null; }
		@Override public TradeOffers getOffers(PlayerEntity player) { return null; }
		@Override public void setOffers(TradeOffers offers) {}
		@Override public void trade(TradeOffer offer) {}
		@Override public void updateOffer(ItemStack stack) {}
		@Override public Text getDisplayName() { return new LiteralText(""); }
		@Override public World getTradeWorld() { return null; }
		@Override public BlockPos getTradePos() { return BlockPos.ORIGIN; }
	}
}
