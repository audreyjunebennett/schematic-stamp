package net.lynnv.schematicstamp.client;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.lynnv.schematicstamp.domain.BuildAabb;
import net.lynnv.schematicstamp.domain.DisplayBlocks;
import net.lynnv.schematicstamp.domain.IntBox;
import net.lynnv.schematicstamp.domain.SchemVarint;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

public final class SchemLoader {
	public record Cell(int x, int y, int z, BlockState state, String itemId) {
	}

	public record LoadedStamp(
			String stampId,
			List<Cell> cells,
			IntBox aabb,
			double originX,
			int originY,
			double originZ
	) {
	}

	private SchemLoader() {
	}

	public static LoadedStamp load(StampPackage stamp) throws IOException {
		return load(stamp.schematic, stamp.id);
	}

	public static LoadedStamp load(Path schem, String stampId) throws IOException {
		CompoundTag root = NbtIo.readCompressed(schem, NbtAccounter.unlimitedHeap());
		int width = root.getShortOr("Width", (short) 0);
		int height = root.getShortOr("Height", (short) 0);
		int length = root.getShortOr("Length", (short) 0);
		CompoundTag paletteTag = root.getCompoundOrEmpty("Palette");
		Map<Integer, String> palette = new HashMap<>();
		for (String key : paletteTag.keySet()) {
			palette.put(paletteTag.getIntOr(key, 0), key);
		}
		byte[] blockData = root.getByteArray("BlockData").orElse(new byte[0]);
		int[] indices = SchemVarint.decode(blockData, width * height * length);
		List<Cell> cells = new ArrayList<>();
		List<BuildAabb.LocalCell> aabbCells = new ArrayList<>();
		for (int y = 0; y < height; y++) {
			for (int z = 0; z < length; z++) {
				for (int x = 0; x < width; x++) {
					int pal = indices[SchemVarint.index(x, y, z, width, length)];
					String raw = palette.getOrDefault(pal, "minecraft:air");
					String base = DisplayBlocks.baseId(raw);
					aabbCells.add(new BuildAabb.LocalCell(x, y, z, base));
					if (!DisplayBlocks.isBuildBlock(base, y)) {
						continue;
					}
					BlockState state = parseState(raw);
					if (state.isAir()) {
						continue;
					}
					cells.add(new Cell(x, y, z, state, itemId(state)));
				}
			}
		}
		IntBox box = BuildAabb.ofBuildCells(aabbCells);
		if (box == null) {
			box = new IntBox(0, 0, 0, Math.max(0, width - 1), Math.max(0, height - 1), Math.max(0, length - 1));
		}
		return new LoadedStamp(stampId, List.copyOf(cells), box, BuildAabb.originX(box), BuildAabb.originY(box), BuildAabb.originZ(box));
	}

	private static BlockState parseState(String raw) {
		try {
			return BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, raw, false).blockState();
		} catch (Exception ignored) {
			return Blocks.AIR.defaultBlockState();
		}
	}

	private static String itemId(BlockState state) {
		Item item = state.getBlock().asItem();
		Identifier id = BuiltInRegistries.ITEM.getKey(item);
		return id != null ? id.toString() : BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
	}
}
