package net.lynnv.schematicstamp.client;

import com.mojang.logging.LogUtils;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;

public final class StampLibrary {
	private static final Logger LOGGER = LogUtils.getLogger();
	private final List<StampPackage> packages = new ArrayList<>();
	private final Map<String, StampPackage> byId = new HashMap<>();
	private final List<String> categories = new ArrayList<>();

	public void reload(Minecraft client, StampConfig config) {
		packages.clear();
		byId.clear();
		categories.clear();
		Path root = config.libraryDir(client);
		packages.addAll(StampPackage.scan(root));
		for (StampPackage stamp : packages) {
			byId.put(stamp.id, stamp);
		}
		categories.addAll(StampPackage.categories(packages));
		LOGGER.info("Loaded {} stamp packages from {}", packages.size(), root.toAbsolutePath());
	}

	public List<StampPackage> all() {
		return packages;
	}

	public List<String> categories() {
		return categories;
	}

	public StampPackage byId(String id) {
		return byId.get(id);
	}

	public List<StampPackage> inTab(String tab, StampConfig config) {
		if ("favorites".equals(tab)) {
			return packages.stream().filter(p -> config.favorites.contains(p.id)).toList();
		}
		return packages.stream().filter(p -> p.category.equals(tab)).toList();
	}
}
