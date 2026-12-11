package net.lynnv.schematicstamp.domain;

public final class SchemVarint {
	private SchemVarint() {
	}

	public static int[] decode(byte[] data, int expectedCount) {
		int[] out = new int[expectedCount];
		int i = 0;
		int n = 0;
		while (n < expectedCount) {
			int value = 0;
			int shift = 0;
			while (true) {
				if (i >= data.length) {
					throw new IllegalArgumentException("Truncated schematic BlockData");
				}
				int b = data[i++] & 0xFF;
				value |= (b & 0x7F) << shift;
				if ((b & 0x80) == 0) {
					break;
				}
				shift += 7;
			}
			out[n++] = value;
		}
		return out;
	}

	public static int index(int x, int y, int z, int width, int length) {
		return x + z * width + y * width * length;
	}
}
