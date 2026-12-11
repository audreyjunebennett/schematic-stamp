package net.lynnv.schematicstamp.client;

import java.util.HashMap;
import java.util.Map;
import net.lynnv.schematicstamp.domain.InventoryMath;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;

public final class PlayerInventories {
	private PlayerInventories() {
	}

	public static Map<String, Integer> carriedCounts(Player player) {
		Map<String, Integer> counts = new HashMap<>();
		Inventory inventory = player.getInventory();
		for (ItemStack stack : inventory.getNonEquipmentItems()) {
			addStack(counts, stack);
		}
		ItemStack offhand = inventory.getItem(Inventory.SLOT_OFFHAND);
		if (offhand != null && !offhand.isEmpty()) {
			boolean already = false;
			for (ItemStack stack : inventory.getNonEquipmentItems()) {
				if (stack == offhand) {
					already = true;
					break;
				}
			}
			if (!already) {
				addStack(counts, offhand);
			}
		}
		return counts;
	}

	private static void addStack(Map<String, Integer> counts, ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return;
		}
		InventoryMath.addCount(counts, itemId(stack), stack.getCount());
		ItemContainerContents contents = stack.get(DataComponents.CONTAINER);
		if (contents == null) {
			return;
		}
		contents.nonEmptyItemCopyStream().forEach(inner -> InventoryMath.addCount(counts, itemId(inner), inner.getCount()));
	}

	public static String itemId(ItemStack stack) {
		Identifier id = BuiltInRegistries.ITEM.getKey(stack.getItem());
		return id != null ? id.toString() : "minecraft:air";
	}
}
