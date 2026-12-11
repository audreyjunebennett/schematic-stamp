package net.lynnv.schematicstamp.domain;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class StampRotationTest {
	@Test
	void wrapNegativeTurns() {
		assertEquals(3, StampRotation.wrap(-1));
	}

	@Test
	void rotate90AroundCenter() {
		int[] rotated = StampRotation.rotateAround(2, 0, 2.0, 2.0, 1);
		assertArrayEquals(new int[] {0, 1}, rotated);
	}
}
