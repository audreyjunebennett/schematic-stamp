package net.lynnv.schematicstamp.domain;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class InventoryMath {
	private InventoryMath() {
	}

	public static int remaining(int expected, int placed) {
		return Math.max(0, expected - placed);
	}

	public static boolean isShort(int expected, int placed, int inventory) {
		return remaining(expected, placed) > inventory;
	}

	public static boolean isCovered(List<MaterialNeed> expected, Map<String, Integer> placed, Map<String, Integer> inventory) {
		for (MaterialNeed need : expected) {
			int have = inventory.getOrDefault(need.id(), 0);
			int done = placed.getOrDefault(need.id(), 0);
			if (isShort(need.count(), done, have)) {
				return false;
			}
		}
		return true;
	}

	public static Map<String, Integer> remainingCounts(List<MaterialNeed> expected, Map<String, Integer> placed) {
		Map<String, Integer> remaining = new LinkedHashMap<>();
		for (MaterialNeed need : expected) {
			int left = remaining(need.count(), placed.getOrDefault(need.id(), 0));
			if (left > 0) {
				remaining.put(need.id(), left);
			}
		}
		return remaining;
	}

	public static void addCount(Map<String, Integer> counts, String id, int amount) {
		if (id == null || id.isEmpty() || amount <= 0) {
			return;
		}
		counts.merge(id, amount, Integer::sum);
	}
}
