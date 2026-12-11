package net.lynnv.schematicstamp.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class IconDumpLayoutTest {
	@Test
	void pageFitsWholeCellsInsideMargin() {
		IconDumpLayout.Page page = IconDumpLayout.page(480, 270);
		assertEquals(29, page.cols());
		assertEquals(15, page.rows());
		assertEquals(435, page.pageSize());
	}

	@Test
	void cellMapsGuiToFramebuffer() {
		IconDumpLayout.Cell cell = IconDumpLayout.cell(3, 10, 4);
		assertEquals(56, cell.guiX());
		assertEquals(8, cell.guiY());
		assertEquals(224, cell.fbX());
		assertEquals(32, cell.fbY());
		assertEquals(64, cell.fbSize());
	}

	@Test
	void chromaKeysNearMagenta() {
		assertEquals(0, IconDumpLayout.keyMagenta(0xFFFF00FF));
		assertEquals(0, IconDumpLayout.keyMagenta(0xFFF800F9));
		assertEquals(0xFF3A2A1A, IconDumpLayout.keyMagenta(0xFF3A2A1A));
	}

	@Test
	void relativePathUsesNamespaceFolder() {
		assertEquals("oak_stairs.png", IconDumpLayout.fileName("minecraft:oak_stairs"));
		assertEquals("minecraft/oak_stairs.png", IconDumpLayout.relativePath("minecraft:oak_stairs"));
	}
}
