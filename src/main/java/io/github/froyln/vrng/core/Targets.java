package io.github.froyln.vrng.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Target offers. A target list is a comma separated list of names; any of them counts.
 * Names: unbreaking3, efficiency5, silk, fortune3, sharpness5, looting3, protection4,
 * power5, infinity, mending-less 1.12 books via book:ID:LEVEL[:MAXPRICE],
 * offer:BUYID:SELLID, tool:ITEM:MAXPRICE[:ENC:LVL...].
 */
public final class Targets {
	public interface Objective {
		boolean matches(Offer offer);
	}

	public static final String[] PRESETS = {"unbreaking3", "efficiency5", "silk", "fortune3", "sharpness5",
			"looting3", "protection4", "power5", "infinity", "feather4", "respiration3", "depth3",
			"unbreaking3,efficiency5,silk,fortune3"};

	/** Item id of the enchanted book in 1.12.2. */
	public static int enchantedBookId = 403;

	private Targets() {
	}

	public static boolean tradable(Offer o) {
		return o.n1 <= 64 && (o.id2 < 0 || o.n2 <= 64);
	}

	static Objective book(int id, int level, int maxPrice) {
		return o -> o.idSell == enchantedBookId && o.has(id, level) && (maxPrice < 0 || o.n2 <= maxPrice);
	}

	/** Parses a comma separated target list. Throws IllegalArgumentException on unknown names. */
	public static Objective parse(String list) {
		final List<Objective> parts = new ArrayList<>();
		for (String raw : list.split(",")) {
			String name = raw.trim().toLowerCase();
			if (name.isEmpty()) continue;
			parts.add(single(name));
		}
		if (parts.isEmpty()) throw new IllegalArgumentException("empty target list");
		return o -> {
			if (!tradable(o)) return false;
			for (Objective p : parts) {
				if (p.matches(o)) return true;
			}
			return false;
		};
	}

	static Objective single(String name) {
		String base = name;
		int maxPrice = -1;
		// Allow shorthand price cap on named books, e.g. "mending:14" or "unbreaking3:20".
		if (!name.startsWith("book:") && !name.startsWith("offer:") && !name.startsWith("tool:")) {
			int colon = name.indexOf(':');
			if (colon > 0) {
				base = name.substring(0, colon);
				try {
					maxPrice = Integer.parseInt(name.substring(colon + 1));
				} catch (NumberFormatException e) {
					throw new IllegalArgumentException("bad max price in target '" + name + "'");
				}
			}
		}
		switch (base) {
			case "unbreaking3": return book(34, 3, maxPrice);
			case "efficiency5": return book(32, 5, maxPrice);
			case "silk": return book(33, 1, maxPrice);
			case "fortune3": return book(35, 3, maxPrice);
			case "sharpness5": return book(16, 5, maxPrice);
			case "looting3": return book(21, 3, maxPrice);
			case "protection4": return book(0, 4, maxPrice);
			case "feather4": return book(2, 4, maxPrice);
			case "respiration3": return book(5, 3, maxPrice);
			case "depth3": return book(8, 3, maxPrice);
			case "power5": return book(48, 5, maxPrice);
			case "infinity": return book(51, 1, maxPrice);
			case "mending": return book(70, 1, maxPrice);
			case "frostwalker2": return book(9, 2, maxPrice);
			default: break;
		}
		String[] p = name.split(":");
		try {
			if (p[0].equals("book") && p.length >= 3) {
				return book(Integer.parseInt(p[1]), Integer.parseInt(p[2]), p.length > 3 ? Integer.parseInt(p[3]) : -1);
			}
			if (p[0].equals("offer") && p.length == 3) {
				int id1 = Integer.parseInt(p[1]);
				int idSell = Integer.parseInt(p[2]);
				return o -> o.id1 == id1 && o.idSell == idSell;
			}
			if (p[0].equals("tool") && p.length >= 3) {
				int item = Integer.parseInt(p[1]);
				int toolMaxPrice = Integer.parseInt(p[2]);
				if (p.length % 2 == 0) throw new IllegalArgumentException("enchantment without level in '" + name + "'");
				int[] wanted = new int[p.length - 3];
				for (int k = 0; k < wanted.length; k++) wanted[k] = Integer.parseInt(p[k + 3]);
				return o -> {
					if (o.idSell != item || o.n1 > toolMaxPrice) return false;
					for (int k = 0; k < wanted.length; k += 2) {
						if (!o.hasAtLeast(wanted[k], wanted[k + 1])) return false;
					}
					return true;
				};
			}
		} catch (NumberFormatException e) {
			throw new IllegalArgumentException("bad number in target '" + name + "'");
		}
		throw new IllegalArgumentException("unknown target '" + name + "'");
	}

	/** True when every comma-separated target in {@code list} requires an Enchanted Book. */
	public static boolean isBookOnly(String list) {
		boolean any = false;
		for (String raw : list.split(",")) {
			String s = raw.trim().toLowerCase();
			if (s.isEmpty()) continue;
			any = true;
			if (s.startsWith("offer:") || s.startsWith("tool:")) return false;
		}
		return any;
	}

	/** A generated offer list counts when one new offer (not already sold) matches. */
	public static Offer chosen(List<Offer> generated, Objective objective, List<Offer> current) {
		for (Offer o : generated) {
			if (!objective.matches(o)) continue;
			boolean isNew = true;
			for (Offer c : current) {
				if (c.equals(o)) {
					isNew = false;
					break;
				}
			}
			if (isNew) return o;
		}
		return null;
	}
}
