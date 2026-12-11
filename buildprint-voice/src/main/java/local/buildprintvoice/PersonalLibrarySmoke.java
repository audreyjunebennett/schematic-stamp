package local.buildprintvoice;

import com.buildprint.api.BuildprintLibrary;
import com.buildprint.api.BuildprintPlacements;
import com.buildprint.schematic.SchematicManager;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

final class PersonalLibrarySmoke {
    private static final Logger LOG = LoggerFactory.getLogger("Personal blueprint smoke");
    private record Trial(String nickname, String file) {}
    private final List<Trial> trials = List.of(new Trial("copper compass", "copper-compass"), new Trial("silver rocket", "silver-pulse"),
            new Trial("amber latch", "amber-latch"), new Trial("blue counter", "blue-tally"),
            new Trial("golden ladder", "golden-sum"), new Trial("violet pixel", "violet-pixel"));
    private final VoiceClient bridge;
    private int ticks;
    private int index;
    private int phase;
    private int started;
    private BlockPos target;

    PersonalLibrarySmoke(VoiceClient bridge) { this.bridge = bridge; }

    void tick(Minecraft client) throws Exception {
        if (phase == 99 || ++ticks < 85 || !BuildprintLibrary.isAvailable()) return;
        if (phase == 0) {
            if (client.gui.screen() != null) client.gui.setScreen(null);
            target = client.player.blockPosition().offset(index * 7, 1, 7);
            execute(client, "preview redstone " + trials.get(index).nickname() + " here");
            started = ticks;
            phase = 1;
            return;
        }
        if (ticks - started > 250) throw new IllegalStateException("Timed out in personal library phase " + phase);
        switch (phase) {
            case 1 -> {
                if (!verifyPlacement(trials.get(index).file())) return;
                LOG.info("REDSTONE RETRIEVAL PASSED: {} at {}", trials.get(index).nickname(), target);
                if (index == 0) {
                    execute(client, "call this pocket lamp");
                    execute(client, "favorite this");
                    execute(client, "call this redstone components");
                    var prefs = personal();
                    require("redstone/copper-compass.litematic".equals(prefs.fileForNickname("pocket lamp")), "Nickname missing after reload");
                    require(prefs.favorites().contains("redstone/copper-compass.litematic"), "Favorite missing after reload");
                }
                if (index == 0 && Boolean.getBoolean("buildprintvoice.snapshotSmoke")) {
                    client.player.setYRot(0);
                    client.player.setXRot(-4);
                    started = ticks;
                    phase = 8;
                    return;
                }
                execute(client, "remove the blueprint");
                if (++index != trials.size()) {
                    phase = 0;
                    return;
                }
                target = target.offset(2, 0, 0);
                execute(client, "show favorites");
                started = ticks;
                phase = 2;
            }
            case 8 -> {
                if (ticks - started < 28) return;
                var active = SchematicManager.get(BuildprintPlacements.ids()[0]);
                if (!active.isShownByUser()) active.setVisible(true);
                execute(client, "take a snapshot");
                execute(client, "save schematic snapshot as torch capture");
                started = ticks;
                phase = 7;
            }
            case 7 -> {
                var root = client.gameDirectory.toPath();
                if (!java.nio.file.Files.isRegularFile(root.resolve("schematics/torch_capture.litematic"))) return;
                if (!java.nio.file.Files.isDirectory(root.resolve("screenshots"))) return;
                try (var images = java.nio.file.Files.list(root.resolve("screenshots"))) {
                    if (images.noneMatch(path -> path.getFileName().toString().startsWith("copper-compass-"))) return;
                }
                LOG.info("SNAPSHOTS PASSED: in-game PNG and exported Litematic");
                execute(client, "remove the blueprint");
                index++;
                phase = 0;
            }
            case 2 -> {
                if (ticks - started < 12) return;
                require(client.gui.screen() instanceof BlueprintBook book && book.totalEntries() == 1, "Expected one favorite");
                screenshot(client, "favorites");
                execute(client, "choose pocket lamp");
                phase = 3;
            }
            case 3 -> {
                if (!verifyPlacement("copper-compass")) return;
                execute(client, "remove the blueprint");
                target = target.offset(2, 0, 0);
                execute(client, "preview pocket lamp here");
                started = ticks;
                phase = 4;
            }
            case 4 -> {
                if (!verifyPlacement("copper-compass")) return;
                execute(client, "remove the blueprint");
                execute(client, "show placement history");
                started = ticks;
                phase = 5;
            }
            case 5 -> {
                if (ticks - started < 12) return;
                var history = personal().history();
                require(history.size() >= 8 && history.getFirst().x() == target.getX() && history.getFirst().z() == target.getZ(),
                        "Latest history position did not persist");
                require(client.gui.screen() instanceof BlueprintBook book && book.totalEntries() == history.size(), "History book missing entries");
                screenshot(client, "placement-history");
                execute(client, "close book");
                target = target.offset(2, 1, 0);
                execute(client, "show the last blueprint here");
                started = ticks;
                phase = 6;
            }
            case 6 -> {
                if (!verifyPlacement("copper-compass")) return;
                execute(client, "unfavorite this");
                execute(client, "clear nickname");
                var prefs = personal();
                require(prefs.favorites().isEmpty() && prefs.fileForNickname("pocket lamp") == null,
                        "Removed nickname or favorite still present");
                require(prefs.history().getFirst().y() == target.getY(), "Recall did not create a history entry at the new height");
                execute(client, "remove the blueprint");
                LOG.info("PERSONAL LIBRARY PASSED: 6 redstone retrievals, persisted nickname and favorite, collision rejection, history and recall");
                phase = 99;
            }
            default -> throw new IllegalStateException("Unexpected personal library phase " + phase);
        }
    }

    private boolean verifyPlacement(String file) {
        int[] ids = BuildprintPlacements.ids();
        if (ids.length == 0) return false;
        require(ids.length == 1, "More than one preview");
        var build = SchematicManager.get(ids[0]);
        require(build.sourcePath().getFileName().toString().equals(file + ".litematic"), "Wrong file loaded");
        require(VoiceClient.worldAnchor(build, VoiceClient.occupiedAnchor(build)).equals(target), "Wrong preview planting point");
        return true;
    }

    private static PersonalLibrary personal() throws java.io.IOException {
        return PersonalLibrary.read(FabricLoader.getInstance().getConfigDir());
    }

    private void execute(Minecraft client, String command) {
        bridge.execute(client, new VoiceClient.Aim(client.level, client.player.blockPosition(), target), command);
    }

    private static void screenshot(Minecraft client, String name) {
        Screenshot.grab(client.gameDirectory, name + ".png", client.gameRenderer.mainRenderTarget(), 1,
                result -> LOG.info("{}", result.getString()));
    }

    private static void require(boolean value, String error) {
        if (!value) throw new IllegalStateException(error);
    }
}
