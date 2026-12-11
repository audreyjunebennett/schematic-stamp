package net.lynnv.schematicstamp.client;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import com.mojang.blaze3d.platform.InputConstants;
import net.lynnv.schematicstamp.domain.InventoryMath;
import net.lynnv.schematicstamp.domain.MaterialNeed;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

/**
 * Stamp book GUI. Minecraft 26.2 {@link GuiGraphicsExtractor} is inconsistent:
 * {@code fill} / {@code enableScissor} take x0,y0,x1,y1; {@code outline} takes x,y,w,h;
 * Identifier {@code blit} UVs are u0,u1,v0,v1 (not u,v,u2,v2).
 */
public class StampBookScreen extends Screen {
	private static final Logger LOGGER = LogUtils.getLogger();
	private static final int PANEL_W = 380;
	private static final int PANEL_H = 232;
	private static final int TAB_W = 28;
	private static final int GRID_ORIGIN_X = 32;
	private static final int GRID_ORIGIN_Y = 44;
	private static final int PAGE_ORIGIN_X = 176;
	private static final int PREVIEW = 112;
	private static final int GRID_COLS = 5;
	private static final int GRID_ROWS = 4;
	private static final int CELL = 26;
	private static final int CELL_INNER = 24;
	private static final PreviewTextures PREVIEWS = new PreviewTextures();

	private final StampConfig config;
	private EditBox search;
	private String tab;
	private StampPackage selected;
	private int viewIndex;
	private int gridPage;
	private List<StampPackage> visible = List.of();
	private boolean haveMaterials;

	public StampBookScreen(StampConfig config) {
		super(Component.translatable("screen.schematic-stamp.book"));
		this.config = config;
		this.tab = config.lastTab == null || config.lastTab.isBlank() ? "boats" : config.lastTab;
		List<String> categories = SchematicStampClient.library().categories();
		boolean emptyFavorites = "favorites".equals(this.tab) && config.favorites.isEmpty();
		boolean missingCategory = !"favorites".equals(this.tab) && !categories.contains(this.tab);
		if (emptyFavorites || missingCategory) {
			this.tab = categories.contains("boats") ? "boats" : categories.stream().findFirst().orElse("boats");
		}
		this.viewIndex = config.lastViewIndex;
		this.haveMaterials = config.haveMaterialsFilter;
		StampPackage last = SchematicStampClient.library().byId(config.lastStampId);
		this.selected = last;
	}

	private int panelLeft() {
		return (this.width - PANEL_W) / 2;
	}

	private int panelTop() {
		return (this.height - PANEL_H) / 2;
	}

	@Override
	protected void init() {
		visible = filtered();
		if (selected == null && !visible.isEmpty()) {
			selected = visible.getFirst();
		}
		int left = panelLeft();
		int top = panelTop();
		int bottom = top + PANEL_H;
		search = new EditBox(
				this.font,
				left + GRID_ORIGIN_X,
				top + 8,
				130,
				12,
				Component.translatable("screen.schematic-stamp.search")
		);
		search.setMaxLength(64);
		search.setValue(config.lastSearch);
		search.setResponder(value -> {
			config.lastSearch = value;
			gridPage = 0;
			rebuildGrid();
		});
		addRenderableWidget(search);

		addRenderableWidget(Button.builder(Component.translatable("screen.schematic-stamp.have_materials"), button -> {
			haveMaterials = !haveMaterials;
			config.haveMaterialsFilter = haveMaterials;
			gridPage = 0;
			rebuildGrid();
		}).bounds(left + GRID_ORIGIN_X, top + 24, 130, 16).build());

		addRenderableWidget(Button.builder(Component.literal("<"), button -> changeGridPage(-1))
				.bounds(left + GRID_ORIGIN_X, bottom - 22, 20, 16)
				.build());
		addRenderableWidget(Button.builder(Component.literal(">"), button -> changeGridPage(1))
				.bounds(left + GRID_ORIGIN_X + 100, bottom - 22, 20, 16)
				.build());

		addRenderableWidget(Button.builder(Component.literal("<"), button -> changeView(-1))
				.bounds(left + PAGE_ORIGIN_X, bottom - 40, 20, 16)
				.build());
		addRenderableWidget(Button.builder(Component.literal(">"), button -> changeView(1))
				.bounds(left + PANEL_W - 28, bottom - 40, 20, 16)
				.build());

		addRenderableWidget(Button.builder(Component.translatable("screen.schematic-stamp.star"), button -> {
			if (selected != null) {
				config.toggleFavorite(selected.id);
			}
		}).bounds(left + PAGE_ORIGIN_X, bottom - 22, 50, 16).build());

		addRenderableWidget(Button.builder(Component.translatable("screen.schematic-stamp.place"), button -> place())
				.bounds(left + PAGE_ORIGIN_X + 56, bottom - 22, 72, 16)
				.build());

		rebuildTabs(left, top);
		rebuildGrid();
	}

	private void rebuildTabs(int left, int top) {
		List<String> tabs = new ArrayList<>();
		tabs.add("favorites");
		tabs.addAll(SchematicStampClient.library().categories());
		int y = top + 8;
		int maxY = top + PANEL_H - 24;
		for (String name : tabs) {
			if (y + 16 > maxY) {
				break;
			}
			String tabName = name;
			addRenderableWidget(Button.builder(Component.literal(label(tabName)), button -> {
				tab = tabName;
				gridPage = 0;
				rebuildGrid();
			}).bounds(left + 2, y, TAB_W, 16).build());
			y += 18;
		}
	}

	private void rebuildGrid() {
		visible = filtered();
		int perPage = GRID_COLS * GRID_ROWS;
		int pages = Math.max(1, (int) Math.ceil(visible.size() / (double) perPage));
		if (gridPage >= pages) {
			gridPage = pages - 1;
		}
		if (selected != null && visible.stream().noneMatch(p -> p.id.equals(selected.id))) {
			selected = visible.isEmpty() ? null : visible.getFirst();
		}
	}

	/** Stamps shown in the open tab after search and filter (the in-game check reads it). */
	int visibleCount() {
		return visible == null ? 0 : visible.size();
	}

	private List<StampPackage> filtered() {
		List<StampPackage> source = SchematicStampClient.library().inTab(tab, config);
		Map<String, Integer> inventory = minecraft.player != null ? PlayerInventories.carriedCounts(minecraft.player) : Map.of();
		Map<String, Integer> placed = SchematicStampClient.ghost().placedCounts(minecraft.level);
		List<StampPackage> out = new ArrayList<>();
		for (StampPackage stamp : source) {
			if (!stamp.matches(config.lastSearch)) {
				continue;
			}
			if (haveMaterials && !InventoryMath.isCovered(stamp.materials, placed, inventory)) {
				continue;
			}
			out.add(stamp);
		}
		return out;
	}

	private void changeGridPage(int delta) {
		int perPage = GRID_COLS * GRID_ROWS;
		int pages = Math.max(1, (int) Math.ceil(visible.size() / (double) perPage));
		gridPage = Math.floorMod(gridPage + delta, pages);
	}

	private void changeView(int delta) {
		viewIndex = Math.floorMod(viewIndex + delta, 5);
	}

	private void place() {
		if (selected == null) {
			return;
		}
		saveState();
		try {
			SchematicStampClient.ghost().startFollow(selected);
			onClose();
		} catch (IOException e) {
			LOGGER.warn("Failed to start stamp ghost for {}", selected.id, e);
		}
	}

	private void saveState() {
		config.lastTab = tab;
		config.lastStampId = selected != null ? selected.id : "";
		config.lastViewIndex = viewIndex;
		config.haveMaterialsFilter = haveMaterials;
		config.save(minecraft);
	}

	@Override
	public void onClose() {
		saveState();
		PREVIEWS.release();
		super.onClose();
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (event.key() == InputConstants.KEY_TAB) {
			changeView(1);
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		int left = panelLeft();
		int top = panelTop();
		graphics.fill(left, top, left + PANEL_W, top + PANEL_H, 0xEE1B1D22);
		graphics.outline(left, top, PANEL_W, PANEL_H, 0xFF3A404C);
		graphics.enableScissor(left, top, left + PANEL_W, top + PANEL_H);
		super.extractRenderState(graphics, mouseX, mouseY, delta);

		int perPage = GRID_COLS * GRID_ROWS;
		int start = gridPage * perPage;
		for (int i = 0; i < perPage; i++) {
			int index = start + i;
			int col = i % GRID_COLS;
			int row = i / GRID_COLS;
			int x = left + GRID_ORIGIN_X + col * CELL;
			int y = top + GRID_ORIGIN_Y + row * CELL;
			graphics.fill(x, y, x + CELL_INNER, y + CELL_INNER, 0xFF262A32);
			if (index >= visible.size()) {
				continue;
			}
			StampPackage stamp = visible.get(index);
			PreviewTextures.Sprite preview = PREVIEWS.get(stamp.preview0, stamp.id + "/0");
			if (preview != null) {
				blitPreview(graphics, preview, x + 2, y + 2, 20, 20);
			} else {
				graphics.text(this.font, ellipsize(stamp.name, 20), x + 2, y + 8, 0xFFD0C8B0);
			}
			if (selected != null && selected.id.equals(stamp.id)) {
				graphics.outline(x, y, CELL_INNER, CELL_INNER, 0xFFF0D78C);
			}
			if (mouseX >= x && mouseX < x + CELL_INNER && mouseY >= y && mouseY < y + CELL_INNER) {
				graphics.setTooltipForNextFrame(Component.literal(stamp.name), mouseX, mouseY);
			}
		}

		drawPage(graphics, left + PAGE_ORIGIN_X, top + 8, left + PANEL_W - 6, top + PANEL_H - 44);
		if (visible.isEmpty()) {
			int loaded = SchematicStampClient.library().all().size();
			graphics.text(
					this.font,
					Component.literal(loaded == 0 ? "No stamps in library (" + loaded + ")" : "No stamps in this tab"),
					left + GRID_ORIGIN_X,
					top + PANEL_H - 36,
					0xFFFF6666
			);
		} else {
			graphics.text(
					this.font,
					Component.literal(label(tab) + "  " + visible.size()),
					left + GRID_ORIGIN_X + 24,
					top + PANEL_H - 18,
					0xFFAAAAAA
			);
		}
		graphics.disableScissor();
	}

	@Override
	public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean doubled) {
		int left = panelLeft();
		int top = panelTop();
		int perPage = GRID_COLS * GRID_ROWS;
		int start = gridPage * perPage;
		int mouseX = (int) event.x();
		int mouseY = (int) event.y();
		for (int i = 0; i < perPage; i++) {
			int index = start + i;
			if (index >= visible.size()) {
				break;
			}
			int col = i % GRID_COLS;
			int row = i / GRID_COLS;
			int x = left + GRID_ORIGIN_X + col * CELL;
			int y = top + GRID_ORIGIN_Y + row * CELL;
			if (mouseX >= x && mouseX < x + CELL_INNER && mouseY >= y && mouseY < y + CELL_INNER) {
				selected = visible.get(index);
				return true;
			}
		}
		return super.mouseClicked(event, doubled);
	}

	private void drawPage(GuiGraphicsExtractor graphics, int x, int y, int right, int listBottom) {
		int paneW = Math.max(8, right - x);
		if (selected == null) {
			graphics.text(this.font, Component.translatable("screen.schematic-stamp.empty"), x, y, 0xFF888888);
			return;
		}
		graphics.text(this.font, ellipsize(selected.name, paneW), x, y, 0xFFF0D78C);
		if (viewIndex < 4) {
			PreviewTextures.Sprite preview = PREVIEWS.get(selected.preview(viewIndex), selected.id + "/" + viewIndex);
			int previewY = y + 14;
			if (preview != null) {
				blitPreview(graphics, preview, x, previewY, PREVIEW, PREVIEW);
			} else {
				graphics.fill(x, previewY, x + PREVIEW, previewY + PREVIEW, 0xFF111111);
				graphics.text(this.font, Component.translatable("screen.schematic-stamp.no_preview"), x + 8, previewY + PREVIEW / 2 - 4, 0xFF888888);
			}
			graphics.text(
					this.font,
					Component.translatable("screen.schematic-stamp.view", viewIndex + 1),
					x + 24,
					listBottom + 6,
					0xFFAAAAAA
			);
		} else {
			PreviewTextures.Sprite preview = PREVIEWS.get(selected.preview0, selected.id + "/0");
			int listTop = y + 14;
			if (preview != null) {
				blitPreview(graphics, preview, x, listTop, 64, 64);
				listTop += 68;
			}
			graphics.enableScissor(x, listTop, right, listBottom);
			int row = listTop + 2;
			int textW = Math.max(8, paneW - 22);
			Map<String, Integer> placed = SchematicStampClient.ghost().placedCounts(minecraft.level);
			int maxRows = Math.max(1, (listBottom - row) / 16);
			int shown = Math.min(maxRows, selected.materials.size());
			for (int i = 0; i < shown; i++) {
				MaterialNeed need = selected.materials.get(i);
				Item item = itemFromId(need.id());
				if (item != null) {
					graphics.item(new ItemStack(item), x, row);
				}
				int done = placed.getOrDefault(need.id(), 0);
				String line = done + "/" + need.count() + "  " + need.name();
				graphics.text(this.font, ellipsize(line, textW), x + 20, row + 4, 0xFFECE6D8);
				row += 16;
			}
			graphics.disableScissor();
			Component caption = shown < selected.materials.size()
					? Component.translatable("screen.schematic-stamp.materials")
							.append(Component.literal("  " + shown + "/" + selected.materials.size()))
					: Component.translatable("screen.schematic-stamp.materials");
			graphics.text(this.font, caption, x + 24, listBottom + 6, 0xFFAAAAAA);
		}
	}

	private static void blitPreview(GuiGraphicsExtractor graphics, PreviewTextures.Sprite preview, int x, int y, int w, int h) {
		graphics.blit(
				RenderPipelines.GUI_TEXTURED,
				preview.id(),
				x,
				y,
				(float) preview.cropX(),
				(float) preview.cropY(),
				w,
				h,
				preview.cropW(),
				preview.cropH(),
				preview.texW(),
				preview.texH()
		);
	}

	private String ellipsize(String text, int maxWidth) {
		if (this.font.width(text) <= maxWidth) {
			return text;
		}
		String ellipsis = "...";
		int budget = maxWidth - this.font.width(ellipsis);
		if (budget <= 0) {
			return ellipsis;
		}
		return this.font.plainSubstrByWidth(text, budget) + ellipsis;
	}

	private static String label(String tab) {
		if ("favorites".equals(tab)) {
			return "*";
		}
		if (tab.length() <= 4) {
			return tab;
		}
		return tab.substring(0, 4);
	}

	private static Item itemFromId(String id) {
		Identifier identifier = Identifier.tryParse(id);
		return identifier == null ? null : BuiltInRegistries.ITEM.getValue(identifier);
	}
}
