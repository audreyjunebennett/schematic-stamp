package net.lynnv.schematicstamp.domain;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import org.junit.jupiter.api.Test;

class BuildAabbTest {
	@Test
	void originIsCenterXzMinY() {
		IntBox box = new IntBox(2, 4, 6, 5, 10, 9);
		assertEquals(4.0, BuildAabb.originX(box));
		assertEquals(4, BuildAabb.originY(box));
		assertEquals(8.0, BuildAabb.originZ(box));
	}

	@Test
	void skipsDisplayAndAir() {
		List<BuildAabb.LocalCell> cells = List.of(
				new BuildAabb.LocalCell(0, 0, 0, "minecraft:gray_concrete"),
				new BuildAabb.LocalCell(1, 0, 1, "minecraft:water"),
				new BuildAabb.LocalCell(2, 1, 2, "minecraft:oak_planks"),
				new BuildAabb.LocalCell(4, 3, 5, "minecraft:oak_planks"),
				new BuildAabb.LocalCell(9, 9, 9, "minecraft:air")
		);
		IntBox box = BuildAabb.ofBuildCells(cells);
		assertEquals(new IntBox(2, 1, 2, 4, 3, 5), box);
	}

	@Test
	void emptyWhenOnlyDisplay() {
		assertNull(BuildAabb.ofBuildCells(List.of(
				new BuildAabb.LocalCell(0, 0, 0, "minecraft:water")
		)));
	}
}
