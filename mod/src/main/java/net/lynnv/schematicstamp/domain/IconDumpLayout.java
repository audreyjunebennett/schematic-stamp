package net.lynnv.schematicstamp.domain;

public final class IconDumpLayout {
	public static final int CELL = 16;
	public static final int MARGIN = 8;
	public static final int STATUS_H = 18;
	public static final int CHROMA = 0xFFFF00FF;
	public static final int CHROMA_TOLERANCE = 12;

	private IconDumpLayout() {
	}

	public record Page(int cols, int rows, int pageSize) {
	}

	public record Cell(int guiX, int guiY, int fbX, int fbY, int fbSize) {
	}

	public static Page page(int guiWidth, int guiHeight) {
		int cols = Math.max(1, (guiWidth - MARGIN) / CELL);
		int rows = Math.max(1, (guiHeight - MARGIN - STATUS_H) / CELL);
		return new Page(cols, rows, cols * rows);
	}

	public static Cell cell(int indexOnPage, int cols, int scale) {
		int col = Math.floorMod(indexOnPage, cols);
		int row = Math.floorDiv(indexOnPage, cols);
		int guiX = MARGIN + col * CELL;
		int guiY = MARGIN + row * CELL;
		return new Cell(guiX, guiY, guiX * scale, guiY * scale, CELL * scale);
	}

	public static int keyMagenta(int pixel) {
		int r = (pixel >> 16) & 0xFF;
		int g = (pixel >> 8) & 0xFF;
		int b = pixel & 0xFF;
		if (Math.abs(r - 255) <= CHROMA_TOLERANCE && g <= CHROMA_TOLERANCE && Math.abs(b - 255) <= CHROMA_TOLERANCE) {
			return 0;
		}
		return pixel;
	}

	public static String fileName(String itemId) {
		int colon = itemId.indexOf(':');
		String path = colon >= 0 ? itemId.substring(colon + 1) : itemId;
		return path.replace('.', '_') + ".png";
	}

	public static String relativePath(String itemId) {
		int colon = itemId.indexOf(':');
		String ns = colon >= 0 ? itemId.substring(0, colon) : "minecraft";
		return ns + "/" + fileName(itemId);
	}
}
