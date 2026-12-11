package net.lynnv.schematicstamp.client;

import net.lynnv.schematicstamp.domain.IconDumpLayout;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

public class ItemIconDumpScreen extends Screen {
	public ItemIconDumpScreen() {
		super(Component.literal("Stamp icon dump"));
	}

	@Override
	public boolean isPauseScreen() {
		return true;
	}

	@Override
	public boolean shouldCloseOnEsc() {
		return false;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		graphics.fill(0, 0, this.width, this.height, IconDumpLayout.CHROMA);
		ItemIconDump.View view = ItemIconDump.view();
		if (view == null) {
			return;
		}
		IconDumpLayout.Page page = IconDumpLayout.page(this.width, this.height);
		int start = view.page() * page.pageSize();
		int end = Math.min(view.ids().size(), start + page.pageSize());
		for (int i = start; i < end; i++) {
			Item item = itemFromId(view.ids().get(i));
			if (item == null) {
				continue;
			}
			IconDumpLayout.Cell cell = IconDumpLayout.cell(i - start, page.cols(), 1);
			graphics.item(new ItemStack(item), cell.guiX(), cell.guiY());
		}
		int barTop = this.height - IconDumpLayout.STATUS_H;
		graphics.fill(0, barTop, this.width, this.height, 0xFF101218);
		int pages = Math.max(1, (int) Math.ceil(view.ids().size() / (double) page.pageSize()));
		String line = "Page " + (view.page() + 1) + "/" + pages + "  " + view.written() + "/" + view.ids().size() + "  " + view.status();
		graphics.text(this.font, line, 8, barTop + 5, 0xFFF0D78C);
	}

	private static Item itemFromId(String id) {
		Identifier identifier = Identifier.tryParse(id);
		return identifier == null ? null : BuiltInRegistries.ITEM.getValue(identifier);
	}
}
