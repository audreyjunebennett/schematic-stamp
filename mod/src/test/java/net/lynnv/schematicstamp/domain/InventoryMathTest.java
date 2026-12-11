package net.lynnv.schematicstamp.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class InventoryMathTest {
	@Test
	void remainingAndShortage() {
		assertEquals(3, InventoryMath.remaining(10, 7));
		assertTrue(InventoryMath.isShort(10, 7, 2));
		assertFalse(InventoryMath.isShort(10, 7, 3));
	}

	@Test
	void coveredWhenInventoryMeetsRemaining() {
		List<MaterialNeed> expected = List.of(
				new MaterialNeed("minecraft:oak_planks", 10, "Oak Planks"),
				new MaterialNeed("minecraft:chest", 1, "Chest")
		);
		assertTrue(InventoryMath.isCovered(expected, Map.of("minecraft:oak_planks", 4), Map.of(
				"minecraft:oak_planks", 6,
				"minecraft:chest", 1
		)));
		assertFalse(InventoryMath.isCovered(expected, Map.of(), Map.of(
				"minecraft:oak_planks", 9,
				"minecraft:chest", 1
		)));
	}
}
