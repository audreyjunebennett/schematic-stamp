package net.lynnv.schematicstamp.domain;

import java.util.Set;

public final class DisplayBlocks {
	public static final Set<String> EMPTY = Set.of(
			"minecraft:air",
			"minecraft:cave_air",
			"minecraft:void_air",
			"minecraft:structure_void",
			"minecraft:barrier",
			"minecraft:light",
			"minecraft:moving_piston"
	);

	public static final Set<String> ALWAYS_DISPLAY = Set.of(
			"minecraft:water",
			"minecraft:gray_concrete"
	);

	public static final Set<String> Y0_FRAME = Set.of(
			"minecraft:gray_wool",
			"minecraft:yellow_wool"
	);

	private DisplayBlocks() {
	}

	public static String baseId(String state) {
		int bracket = state.indexOf('[');
		return bracket < 0 ? state : state.substring(0, bracket);
	}

	public static boolean isEmpty(String baseId) {
		return EMPTY.contains(baseId);
	}

	public static boolean isDisplayOnly(String baseId, int localY) {
		if (ALWAYS_DISPLAY.contains(baseId)) {
			return true;
		}
		return localY == 0 && Y0_FRAME.contains(baseId);
	}

	public static boolean isBuildBlock(String baseId, int localY) {
		return !isEmpty(baseId) && !isDisplayOnly(baseId, localY);
	}
}
