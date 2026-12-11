package local.buildprintvoice;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntFunction;

final class BlueprintBook extends Screen {
    private record Card(Identifier texture, int x, int y, int width, int height, int labelHeight,
                        Component number, List<FormattedCharSequence> name) {}
    private final List<BlueprintCatalog.Entry> entries;
    private final Consumer<BlueprintCatalog.Entry> choose;
    private final boolean hasAim;
    private final IntFunction<String> detail;
    private final List<Card> cards = new ArrayList<>();
    private int columns;
    private int pageSize;
    private int page;

    BlueprintBook(String title, List<BlueprintCatalog.Entry> entries, boolean hasAim,
                  Consumer<BlueprintCatalog.Entry> choose) {
        this(title, entries, hasAim, choose, slot -> "");
    }

    BlueprintBook(String title, List<BlueprintCatalog.Entry> entries, boolean hasAim,
                  Consumer<BlueprintCatalog.Entry> choose, IntFunction<String> detail) {
        super(Component.literal(title));
        this.entries = entries;
        this.hasAim = hasAim;
        this.choose = choose;
        this.detail = detail;
    }

    @Override
    protected void init() {
        releaseTextures();
        int availableWidth = Math.max(1, width - 16);
        columns = Math.max(1, Math.min(4, availableWidth / 108));
        int cardWidth = Math.min(180, availableWidth / columns);
        int titleWidth = Math.max(1, cardWidth - 14);
        var names = entries.stream().map(entry -> font.split(
                Component.literal(BlueprintCatalog.title(entry.nickname())).withStyle(ChatFormatting.BOLD), titleWidth))
                .toList();
        int lines = names.stream().mapToInt(List::size).max().orElse(1);
        int availableHeight = Math.max(1, height - 63);
        int labelHeight = 12 + lines * 10;
        int imageHeight = Math.min(88, Math.max(0, availableHeight - labelHeight - 6));
        int cardHeight = 6 + imageHeight + labelHeight;
        int rows = Math.max(1, Math.min(2, availableHeight / cardHeight));
        pageSize = columns * rows;
        page = Math.min(page, pageCount() - 1);
        int left = (width - columns * cardWidth) / 2;
        for (int slot = 0; slot < pageSize && page * pageSize + slot < entries.size(); slot++) {
            int index = page * pageSize + slot;
            var entry = entries.get(index);
            int x = left + (slot % columns) * cardWidth;
            int y = 33 + (slot / columns) * cardHeight;
            var texture = imageHeight == 0 ? null : thumbnail(entry, slot);
            var number = Component.literal(Integer.toString(slot + 1)).withStyle(ChatFormatting.BOLD);
            cards.add(new Card(texture, x + 2, y, cardWidth - 4, imageHeight, labelHeight, number, names.get(index)));
            var option = addRenderableWidget(Button.builder(Component.literal(
                    (slot + 1) + ". " + BlueprintCatalog.title(entry.nickname())), button -> choose.accept(entry))
                    .bounds(x + 2, y, cardWidth - 4, cardHeight - 4)
                    .build());
            option.active = hasAim;
            String description = entry.component() == null ? BlueprintCatalog.title(entry.category())
                    : entry.component().description();
            String extra = detail.apply(page * pageSize + slot);
            if (entry.component() != null || !extra.isEmpty() || !description.equals(title.getString())) {
                option.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(
                        description + (extra.isEmpty() ? "" : "\n" + extra))));
            }

        }
        addRenderableWidget(Button.builder(Component.literal("Previous"), button -> turn(-1))
                .bounds(width / 2 - 112, height - 25, 65, 20).build()).active = page > 0;
        addRenderableWidget(Button.builder(Component.literal("Next"), button -> turn(1))
                .bounds(width / 2 + 47, height - 25, 65, 20).build()).active = page + 1 < pageCount();
    }

    void turn(int delta) {
        int next = Math.clamp(page + delta, 0, pageCount() - 1);
        if (next == page) return;
        page = next;
        rebuildWidgets();
    }

    boolean chooseSlot(int oneBasedSlot) {
        int index = page * pageSize + oneBasedSlot - 1;
        if (!hasAim || oneBasedSlot < 1 || oneBasedSlot > pageSize || index >= entries.size()) return false;
        choose.accept(entries.get(index));
        return true;
    }

    boolean chooseNamed(String requested) {
        String name = BlueprintCatalog.normalize(requested);
        var matches = entries.subList(page * pageSize, Math.min((page + 1) * pageSize, entries.size()))
                .stream().filter(entry -> name.equals(BlueprintCatalog.normalize(entry.nickname()))
                        || name.equals(BlueprintCatalog.categoryName(entry.category()) + " " + BlueprintCatalog.normalize(entry.nickname())))
                .distinct().toList();
        if (!hasAim || matches.size() != 1) return false;
        choose.accept(matches.getFirst());
        return true;
    }

    int currentPage() { return page; }
    int totalEntries() { return entries.size(); }

    private int pageCount() { return Math.max(1, (entries.size() + pageSize - 1) / pageSize); }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractRenderState(graphics, mouseX, mouseY, delta);
        graphics.centeredText(font, title, width / 2, 9, 0xFFFFFFFF);
        String hint = hasAim ? "Say “choose option one” or “choose” and the full name" : "Aim at a block before opening the book to place";
        if (hasAim && !entries.isEmpty() && entries.getFirst().sheet()) hint = "Preview images show samples from each full sheet";
        graphics.centeredText(font, hint, width / 2, 21, 0xFFCED8E3);
        for (Card card : cards) {
            int center = card.x() + card.width() / 2;
            int imageLeft = center - card.height() / 2;
            boolean hover = mouseX >= card.x() && mouseX < card.x() + card.width()
                    && mouseY >= card.y() && mouseY < card.y() + card.height() + card.labelHeight();
            graphics.fill(card.x() + 1, card.y() + 1, card.x() + card.width() - 1,
                    card.y() + card.height() + card.labelHeight(), hover ? 0xFF334454 : 0xFF242C36);
            if (card.texture() != null) {
                graphics.blit(card.texture(), imageLeft, card.y() + 2, imageLeft + card.height(),
                        card.y() + card.height() + 2, 0, 1, 0, 1);
            } else if (card.height() >= 20) {
                graphics.centeredText(font, "No image", center, card.y() + card.height() / 2 - 4, 0xFFB2BDCB);
            }
            int label = card.y() + card.height() + 2;
            graphics.text(font, card.number(), card.x() + 5, card.y() + 4, 0xFFFFD37E);
            label -= 8;
            for (var line : card.name()) {
                label += 10;
                graphics.centeredText(font, line, center, label, 0xFFFFFFFF);
            }
        }
        graphics.centeredText(font, (page + 1) + " / " + pageCount(), width / 2, height - 19, 0xFFFFFFFF);
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void removed() { releaseTextures(); }

    private Identifier thumbnail(BlueprintCatalog.Entry entry, int slot) {
        if (!Files.isRegularFile(entry.thumbnail())) return null;
        try (var stream = Files.newInputStream(entry.thumbnail())) {
            var image = NativeImage.read(stream);
            Identifier id = Identifier.fromNamespaceAndPath("buildprintvoice", "book/" + slot);
            Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> entry.nickname(), image));
            return id;
        } catch (IOException e) {
            return null;
        }
    }

    private void releaseTextures() {
        var textures = Minecraft.getInstance().getTextureManager();
        for (Card card : cards) if (card.texture() != null) textures.release(card.texture());
        cards.clear();
    }
}
