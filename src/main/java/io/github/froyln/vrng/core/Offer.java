package io.github.froyln.vrng.core;

import java.util.Arrays;

/** One villager trade, reduced to raw numbers so the core does not depend on Minecraft classes. */
public final class Offer {
	/** Pluggable item/enchantment names (set by the game side). */
	public interface Namer {
		String item(int id, int meta);

		String enchantment(int id);
	}

	public static volatile Namer namer = new Namer() {
		@Override
		public String item(int id, int meta) {
			return "item#" + id + (meta != 0 ? ":" + meta : "");
		}

		@Override
		public String enchantment(int id) {
			return "enchantment#" + id;
		}
	};

	public final int id1, meta1, n1, id2, meta2, n2, idSell, metaSell, nSell;
	/** Pairs of (enchantment id, level), sorted by id, or null. */
	public final int[] enchants;

	public Offer(int id1, int meta1, int n1, int id2, int meta2, int n2,
			int idSell, int metaSell, int nSell, int[] enchants) {
		this.id1 = id1;
		this.meta1 = meta1;
		this.n1 = n1;
		this.id2 = id2;
		this.meta2 = meta2;
		this.n2 = n2;
		this.idSell = idSell;
		this.metaSell = metaSell;
		this.nSell = nSell;
		this.enchants = enchants == null || enchants.length == 0 ? null : enchants;
	}

	public boolean has(int enchantment, int level) {
		if (enchants == null) return false;
		for (int i = 0; i + 1 < enchants.length; i += 2) {
			if (enchants[i] == enchantment && enchants[i + 1] == level) return true;
		}
		return false;
	}

	public boolean hasAtLeast(int enchantment, int level) {
		if (enchants == null) return false;
		for (int i = 0; i + 1 < enchants.length; i += 2) {
			if (enchants[i] == enchantment && enchants[i + 1] >= level) return true;
		}
		return false;
	}

	public boolean sameItems(Offer o) {
		return id1 == o.id1 && meta1 == o.meta1 && id2 == o.id2 && meta2 == o.meta2
				&& idSell == o.idSell && metaSell == o.metaSell;
	}

	/** Item pattern used to detect the career level (prices and enchantments ignored). */
	public int[] pattern(int filledMapId) {
		return new int[]{id1, id1 == filledMapId ? 0 : meta1, id2, id2 == filledMapId ? 0 : meta2,
				idSell, idSell == filledMapId ? 0 : metaSell};
	}

	@Override
	public String toString() {
		Namer n = namer;
		StringBuilder s = new StringBuilder();
		s.append(n1).append(' ').append(n.item(id1, meta1));
		if (id2 >= 0) s.append(" + ").append(n2).append(' ').append(n.item(id2, meta2));
		s.append(" -> ").append(nSell).append(' ').append(n.item(idSell, metaSell));
		if (enchants != null) {
			s.append(" (");
			for (int i = 0; i + 1 < enchants.length; i += 2) {
				if (i > 0) s.append(", ");
				s.append(n.enchantment(enchants[i])).append(' ').append(roman(enchants[i + 1]));
			}
			s.append(')');
		}
		return s.toString();
	}

	public static String roman(int n) {
		String[] r = {"0", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
		return n >= 0 && n < r.length ? r[n] : String.valueOf(n);
	}

	@Override
	public boolean equals(Object o) {
		if (!(o instanceof Offer)) return false;
		Offer x = (Offer) o;
		return sameItems(x) && n1 == x.n1 && n2 == x.n2 && nSell == x.nSell && Arrays.equals(enchants, x.enchants);
	}

	@Override
	public int hashCode() {
		return Arrays.hashCode(new int[]{id1, meta1, n1, id2, meta2, n2, idSell, metaSell, nSell})
				* 31 + Arrays.hashCode(enchants);
	}
}
