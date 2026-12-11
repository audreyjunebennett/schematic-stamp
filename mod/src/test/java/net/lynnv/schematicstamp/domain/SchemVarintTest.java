package net.lynnv.schematicstamp.domain;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class SchemVarintTest {
	@Test
	void decodesSingleAndMultiByte() {
		byte[] data = new byte[] {0x00, 0x01, (byte) 0x80, 0x01};
		assertArrayEquals(new int[] {0, 1, 128}, SchemVarint.decode(data, 3));
	}

	@Test
	void spongeIndexOrder() {
		assertEquals(0, SchemVarint.index(0, 0, 0, 19, 19));
		assertEquals(1, SchemVarint.index(1, 0, 0, 19, 19));
		assertEquals(19, SchemVarint.index(0, 0, 1, 19, 19));
		assertEquals(19 * 19, SchemVarint.index(0, 1, 0, 19, 19));
	}
}
