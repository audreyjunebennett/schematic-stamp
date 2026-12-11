package net.lynnv.schematicstamp.domain;

public final class BuildAabb {
	private BuildAabb() {
	}

	public static IntBox ofBuildCells(Iterable<LocalCell> cells) {
		int minX = Integer.MAX_VALUE;
		int minY = Integer.MAX_VALUE;
		int minZ = Integer.MAX_VALUE;
		int maxX = Integer.MIN_VALUE;
		int maxY = Integer.MIN_VALUE;
		int maxZ = Integer.MIN_VALUE;
		boolean any = false;
		for (LocalCell cell : cells) {
			if (!DisplayBlocks.isBuildBlock(cell.baseId(), cell.y())) {
				continue;
			}
			any = true;
			minX = Math.min(minX, cell.x());
			minY = Math.min(minY, cell.y());
			minZ = Math.min(minZ, cell.z());
			maxX = Math.max(maxX, cell.x());
			maxY = Math.max(maxY, cell.y());
			maxZ = Math.max(maxZ, cell.z());
		}
		if (!any) {
			return null;
		}
		return new IntBox(minX, minY, minZ, maxX, maxY, maxZ);
	}

	public static double originX(IntBox box) {
		return (box.minX() + box.maxX() + 1) / 2.0;
	}

	public static int originY(IntBox box) {
		return box.minY();
	}

	public static double originZ(IntBox box) {
		return (box.minZ() + box.maxZ() + 1) / 2.0;
	}

	public record LocalCell(int x, int y, int z, String baseId) {
	}
}
