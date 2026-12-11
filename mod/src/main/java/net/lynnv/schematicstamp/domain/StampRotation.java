package net.lynnv.schematicstamp.domain;

public final class StampRotation {
	private StampRotation() {
	}

	public static int wrap(int turns) {
		int wrapped = turns % 4;
		return wrapped < 0 ? wrapped + 4 : wrapped;
	}

	public static int[] rotateAround(int x, int z, double originX, double originZ, int turns) {
		double dx = (x + 0.5) - originX;
		double dz = (z + 0.5) - originZ;
		int t = wrap(turns);
		double rx = dx;
		double rz = dz;
		for (int i = 0; i < t; i++) {
			double nx = rz;
			double nz = -rx;
			rx = nx;
			rz = nz;
		}
		int outX = (int) Math.floor(originX + rx);
		int outZ = (int) Math.floor(originZ + rz);
		return new int[] {outX, outZ};
	}
}
