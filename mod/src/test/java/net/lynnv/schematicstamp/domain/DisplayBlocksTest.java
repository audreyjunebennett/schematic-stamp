package net.lynnv.schematicstamp.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DisplayBlocksTest {
	@Test
	void waterAndPadAreDisplayOnly() {
		assertTrue(DisplayBlocks.isDisplayOnly("minecraft:water", 0));
		assertTrue(DisplayBlocks.isDisplayOnly("minecraft:gray_concrete", 5));
		assertTrue(DisplayBlocks.isDisplayOnly("minecraft:gray_wool", 0));
		assertFalse(DisplayBlocks.isDisplayOnly("minecraft:gray_wool", 1));
		assertFalse(DisplayBlocks.isDisplayOnly("minecraft:oak_planks", 0));
	}

	@Test
	void buildBlocksSkipAirAndDisplay() {
		assertFalse(DisplayBlocks.isBuildBlock("minecraft:air", 1));
		assertFalse(DisplayBlocks.isBuildBlock("minecraft:water", 0));
		assertTrue(DisplayBlocks.isBuildBlock("minecraft:oak_planks", 0));
	}

	@Test
	void baseIdStripsProperties() {
		assertEquals("minecraft:oak_stairs", DisplayBlocks.baseId("minecraft:oak_stairs[facing=east]"));
	}
}
