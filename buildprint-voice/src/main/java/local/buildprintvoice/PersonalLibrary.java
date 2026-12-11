package local.buildprintvoice;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import net.minecraft.core.BlockPos;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class PersonalLibrary {
    record Placement(String file, String dimension, int x, int y, int z, String placedAt) {}

    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    private final Path path;
    private Map<String, String> nicknames = new LinkedHashMap<>();
    private List<String> favorites = new ArrayList<>();
    private List<Placement> history = new ArrayList<>();

    private PersonalLibrary(Path path) { this.path = path; }

    private record Data(Map<String, String> nicknames, List<String> favorites, List<Placement> history) {}

    static PersonalLibrary read(Path config) throws IOException {
        var library = new PersonalLibrary(config.resolve("buildprintvoice-personal.json"));
        if (!Files.exists(library.path)) return library;
        try (var reader = Files.newBufferedReader(library.path)) {
            var data = JSON.fromJson(reader, Data.class);
            if (data == null) throw new IOException("Empty personal blueprint library");
            if (data.nicknames() != null) library.nicknames.putAll(data.nicknames());
            if (data.favorites() != null) library.favorites.addAll(data.favorites());
            if (data.history() != null) library.history.addAll(data.history());
        } catch (JsonParseException e) {
            throw new IOException("Invalid personal blueprint library", e);
        }
        return library;
    }

    String fileForNickname(String name) {
        return nicknames.entrySet().stream()
                .filter(e -> BlueprintCatalog.normalize(e.getValue()).equals(name))
                .map(Map.Entry::getKey).findFirst().orElse(null);
    }

    BlueprintCatalog.Entry decorate(BlueprintCatalog.Entry entry) {
        String nickname = nicknames.get(entry.file());
        if (nickname == null) return entry;
        return new BlueprintCatalog.Entry(entry.file(), entry.category(), nickname, entry.anchor(), entry.thumbnail(), entry.component());
    }

    List<String> favorites() { return List.copyOf(favorites); }
    List<Placement> history() { return List.copyOf(history); }

    void name(String file, String nickname) throws IOException {
        if (nickname.isEmpty()) nicknames.remove(file);
        else nicknames.put(file, nickname);
        save();
    }

    void favorite(String file, boolean add) throws IOException {
        favorites.remove(file);
        if (add) favorites.addFirst(file);
        save();
    }

    void placed(String file, String dimension, BlockPos point) throws IOException {
        history.addFirst(new Placement(file, dimension, point.getX(), point.getY(), point.getZ(), Instant.now().toString()));
        if (history.size() > 200) history.subList(200, history.size()).clear();
        save();
    }

    private void save() throws IOException {
        Files.createDirectories(path.getParent());
        Path temp = Files.createTempFile(path.getParent(), "buildprintvoice-personal-", ".tmp");
        try {
            Files.writeString(temp, JSON.toJson(new Data(nicknames, favorites, history)) + "\n");
            try {
                Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
