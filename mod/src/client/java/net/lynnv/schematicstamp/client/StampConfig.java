package net.lynnv.schematicstamp.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

public final class StampConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Type HOLOGRAM_MAP = new TypeToken<Map<String, HologramSave>>() {}.getType();

	public String libraryPath = "";
	public List<String> favorites = new ArrayList<>();
	public String lastTab = "boats";
	public String lastStampId = "";
	public int lastViewIndex = 0;
	public String lastSearch = "";
	public boolean haveMaterialsFilter = false;
	public int alphaPreset = 1;
	public boolean verifierOn = true;

	public transient Map<String, HologramSave> holograms = new HashMap<>();

	public record HologramSave(
			String stampId,
			int x,
			int y,
			int z,
			int nudgeX,
			int nudgeY,
			int nudgeZ,
			int rotation,
			boolean locked
	) {
		public BlockPos lookAt() {
			return new BlockPos(x, y, z);
		}

		public BlockPos nudge() {
			return new BlockPos(nudgeX, nudgeY, nudgeZ);
		}
	}

	public static Path configFile(Minecraft client) {
		return client.gameDirectory.toPath().resolve("config").resolve("schematic-stamp.json");
	}

	public static Path hologramFile(Minecraft client) {
		return client.gameDirectory.toPath().resolve("config").resolve("schematic-stamp-holograms.json");
	}

	public static StampConfig load(Minecraft client) {
		StampConfig config = new StampConfig();
		Path path = configFile(client);
		if (Files.isRegularFile(path)) {
			try {
				config = GSON.fromJson(Files.readString(path), StampConfig.class);
				if (config == null) {
					config = new StampConfig();
				}
			} catch (Exception ignored) {
				config = new StampConfig();
			}
		}
		if (config.favorites == null) {
			config.favorites = new ArrayList<>();
		}
		config.holograms = loadHolograms(client);
		return config;
	}

	private static Map<String, HologramSave> loadHolograms(Minecraft client) {
		Path path = hologramFile(client);
		if (!Files.isRegularFile(path)) {
			return new HashMap<>();
		}
		try {
			Map<String, HologramSave> map = GSON.fromJson(Files.readString(path), HOLOGRAM_MAP);
			return map != null ? map : new HashMap<>();
		} catch (Exception ignored) {
			return new HashMap<>();
		}
	}

	public void save(Minecraft client) {
		try {
			Path path = configFile(client);
			Files.createDirectories(path.getParent());
			StampConfig copy = new StampConfig();
			copy.libraryPath = libraryPath;
			copy.favorites = favorites;
			copy.lastTab = lastTab;
			copy.lastStampId = lastStampId;
			copy.lastViewIndex = lastViewIndex;
			copy.lastSearch = lastSearch;
			copy.haveMaterialsFilter = haveMaterialsFilter;
			copy.alphaPreset = alphaPreset;
			copy.verifierOn = verifierOn;
			Files.writeString(path, GSON.toJson(copy));
			Files.writeString(hologramFile(client), GSON.toJson(holograms));
		} catch (IOException ignored) {
		}
	}

	public Set<String> favoriteSet() {
		return new LinkedHashSet<>(favorites);
	}

	public void toggleFavorite(String stampId) {
		if (favorites.contains(stampId)) {
			favorites.remove(stampId);
		} else {
			favorites.add(stampId);
		}
	}

	public float alpha() {
		return switch (alphaPreset) {
			case 0 -> 0.25f;
			case 2 -> 0.80f;
			default -> 0.50f;
		};
	}

	public Path libraryDir(Minecraft client) {
		if (libraryPath != null && !libraryPath.isBlank()) {
			return Path.of(libraryPath);
		}
		return client.gameDirectory.toPath().resolve("schematic-stamp");
	}
}
