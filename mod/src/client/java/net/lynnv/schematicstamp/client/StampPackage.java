package net.lynnv.schematicstamp.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import net.lynnv.schematicstamp.domain.MaterialNeed;
import org.slf4j.Logger;

public final class StampPackage {
	private static final Logger LOGGER = LogUtils.getLogger();

	public final String id;
	public final String category;
	public final String name;
	public final String description;
	public final List<String> tags;
	public final Path folder;
	public final Path schematic;
	public final Path preview0;
	public final List<MaterialNeed> materials;

	public StampPackage(
			String id,
			String category,
			String name,
			String description,
			List<String> tags,
			Path folder,
			List<MaterialNeed> materials
	) {
		this.id = id;
		this.category = category;
		this.name = name;
		this.description = description;
		this.tags = List.copyOf(tags);
		this.folder = folder;
		this.schematic = folder.resolve("schematic.schem");
		this.preview0 = generatedFolder(folder).resolve("preview_0.png");
		this.materials = List.copyOf(materials);
	}

	public Path preview(int index) {
		return generatedFolder(folder).resolve("preview_" + index + ".png");
	}

	public boolean matches(String query) {
		if (query == null || query.isBlank()) {
			return true;
		}
		String q = query.toLowerCase(Locale.ROOT);
		if (name.toLowerCase(Locale.ROOT).contains(q) || id.toLowerCase(Locale.ROOT).contains(q)) {
			return true;
		}
		for (String tag : tags) {
			if (tag.toLowerCase(Locale.ROOT).contains(q)) {
				return true;
			}
		}
		return false;
	}

	public static StampPackage load(Path stampJson) throws IOException {
		JsonObject json = JsonParser.parseString(Files.readString(stampJson)).getAsJsonObject();
		Path folder = stampJson.getParent();
		String id = stringOr(json, "id", folder.getFileName().toString());
		String category = stringOr(json, "category", folder.getParent().getFileName().toString());
		String name = stringOr(json, "name", id);
		String description = stringOr(json, "description", "");
		List<String> tags = new ArrayList<>();
		if (json.has("tags") && json.get("tags").isJsonArray()) {
			for (JsonElement el : json.getAsJsonArray("tags")) {
				tags.add(el.getAsString());
			}
		}
		if (tags.isEmpty()) {
			tags.add(category);
		}
		return new StampPackage(id, category, name, description, tags, folder, loadMaterials(generatedFolder(folder).resolve("materials.json")));
	}

	/**
	 * Where a stamp's previews and materials.json are. In the repo, library/&lt;category&gt;/&lt;id&gt; holds only
	 * sources and the generated files sit in build/library/&lt;category&gt;/&lt;id&gt;; an installed library keeps
	 * them beside the stamp.
	 */
	static Path generatedFolder(Path folder) {
		Path category = folder.getParent();
		Path library = category == null ? null : category.getParent();
		Path repo = library == null ? null : library.getParent();
		if (repo == null || !library.getFileName().toString().equals("library")) {
			return folder;
		}
		Path built = repo.resolve("build").resolve("library").resolve(category.getFileName()).resolve(folder.getFileName());
		return Files.isDirectory(built) ? built : folder;
	}

	private static List<MaterialNeed> loadMaterials(Path path) throws IOException {
		List<MaterialNeed> items = new ArrayList<>();
		if (!Files.isRegularFile(path)) {
			return items;
		}
		JsonElement root = JsonParser.parseString(Files.readString(path));
		JsonArray array;
		if (root.isJsonArray()) {
			array = root.getAsJsonArray();
		} else if (root.isJsonObject()) {
			array = root.getAsJsonObject().getAsJsonArray("items");
		} else {
			return items;
		}
		if (array == null) {
			return items;
		}
		for (JsonElement el : array) {
			JsonObject item = el.getAsJsonObject();
			items.add(new MaterialNeed(
					stringOr(item, "id", ""),
					item.has("count") ? item.get("count").getAsInt() : 0,
					stringOr(item, "name", stringOr(item, "id", ""))
			));
		}
		return items;
	}

	private static String stringOr(JsonObject json, String key, String fallback) {
		return json.has(key) && json.get(key).isJsonPrimitive() ? json.get(key).getAsString() : fallback;
	}

	public static List<StampPackage> scan(Path libraryRoot) {
		List<StampPackage> packages = new ArrayList<>();
		if (!Files.isDirectory(libraryRoot)) {
			return packages;
		}
		try (DirectoryStream<Path> categories = Files.newDirectoryStream(libraryRoot, Files::isDirectory)) {
			for (Path categoryDir : categories) {
				try (DirectoryStream<Path> stamps = Files.newDirectoryStream(categoryDir, Files::isDirectory)) {
					for (Path stampDir : stamps) {
						Path stampJson = stampDir.resolve("stamp.json");
						if (!Files.isRegularFile(stampJson)) {
							continue;
						}
						try {
							packages.add(load(stampJson));
						} catch (Exception exception) {
							LOGGER.warn("Skipping stamp at {}: {}", stampJson, exception.toString());
						}
					}
				}
			}
		} catch (IOException exception) {
			LOGGER.error("Failed to scan stamp library {}", libraryRoot, exception);
		}
		packages.sort(Comparator.comparing((StampPackage p) -> p.category).thenComparing(p -> p.name));
		return packages;
	}

	public static List<String> categories(List<StampPackage> packages) {
		return packages.stream().map(p -> p.category).distinct().sorted().toList();
	}
}
