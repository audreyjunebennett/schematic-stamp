package local.buildprintvoice;

import com.buildprint.api.BuildprintLibrary;
import com.buildprint.api.BuildprintPlacements;
import com.buildprint.schematic.LoadedSchematic;
import com.buildprint.schematic.SchematicManager;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.util.List;

final class PlacementBatchSmoke {
    private static final Logger LOG = LoggerFactory.getLogger("BuildPrint placement batch");

    private record Sample(String file, String command, int width, int height, int length, BlockPos localAnchor) {
        static Sample parse(String row) {
            String[] fields = row.split("\\t");
            return new Sample(fields[0], fields[1], Integer.parseInt(fields[2]), Integer.parseInt(fields[3]),
                    Integer.parseInt(fields[4]), new BlockPos(Integer.parseInt(fields[5]),
                    Integer.parseInt(fields[6]), Integer.parseInt(fields[7])));
        }
    }

    private final VoiceClient bridge;
    private List<Sample> samples;
    private int index;
    private int ticks;
    private int startedAt;
    private int removeAt;
    private int activeId = -1;
    private boolean finished;
    private BlockPos target;

    PlacementBatchSmoke(VoiceClient bridge) {
        this.bridge = bridge;
    }

    void tick(Minecraft client) throws Exception {
        if (finished) return;
        ticks++;
        if (samples == null) {
            if (!BuildprintLibrary.isAvailable() || ticks < 80) return;
            samples = Files.readAllLines(client.gameDirectory.toPath().resolve("placement-samples.tsv"))
                    .stream().map(Sample::parse).toList();
            int expected = Boolean.getBoolean("buildprintvoice.fullRedstoneSmoke") ? 241 : 36;
            if (samples.size() != expected) throw new IllegalStateException("Expected " + expected + " placement samples");
        }

        if (activeId >= 0) {
            if (ticks < removeAt) return;
            execute(client, target, "remove the blueprint");
            if (BuildprintPlacements.exists(activeId)) throw new IllegalStateException("Preview was not removed");
            activeId = -1;
            startedAt = 0;
            index++;
            if (index == samples.size()) {
                finished = true;
                LOG.info("PLACEMENT BATCH PASSED: {} previews placed, moved, rotated and removed", index);
            }
            return;
        }

        var sample = samples.get(index);
        if (startedAt == 0) {
            var player = client.player.blockPosition();
            int height = Boolean.getBoolean("buildprintvoice.fullRedstoneSmoke") ? 110 : 18;
            target = player.offset(3, height, 8);
            execute(client, target, sample.command());
            startedAt = ticks;
            return;
        }

        int[] ids = BuildprintPlacements.ids();
        if (ids.length == 0) {
            if (ticks - startedAt > 250) throw new IllegalStateException("Load timed out: " + sample.file());
            return;
        }
        if (ids.length != 1) throw new IllegalStateException("Expected exactly one active preview");
        activeId = ids[0];
        var build = SchematicManager.get(activeId);
        String loaded = client.gameDirectory.toPath().resolve("schematics").toAbsolutePath().normalize()
                .relativize(build.sourcePath().toAbsolutePath().normalize()).toString().replace('\\', '/');
        var model = build.schematic();
        if (!loaded.equals(sample.file()) || model.width() != sample.width() || model.height() != sample.height()
                || model.length() != sample.length()) {
            throw new IllegalStateException("Wrong source or geometry for " + sample.file() + ": " + loaded);
        }
        requireAnchor(sample, build, target);
        BlockPos moved = target.offset(5, 2, -3);
        execute(client, moved, "move it here");
        requireAnchor(sample, build, moved);
        execute(client, moved, "turn it right ninety degrees");
        requireAnchor(sample, build, moved);
        if (BuildprintPlacements.rotation(activeId) != 90) throw new IllegalStateException("Wrong turn for " + sample.file());
        LOG.info("PLACED {} | {} × {} × {} | local anchor {} | world {} -> {} | Y +90°",
                sample.file(), sample.width(), sample.height(), sample.length(), VoiceClient.occupiedAnchor(build), target, moved);
        removeAt = ticks + (Boolean.getBoolean("buildprintvoice.fullRedstoneSmoke") ? 1 : 4);
    }

    private void execute(Minecraft client, BlockPos point, String command) {
        bridge.execute(client, new VoiceClient.Aim(client.level, client.player.blockPosition(), point), command);
    }

    private static void requireAnchor(Sample sample, LoadedSchematic build, BlockPos world) {
        BlockPos local = VoiceClient.occupiedAnchor(build);
        boolean strictMetadata = !Boolean.getBoolean("buildprintvoice.fullRedstoneSmoke");
        if (strictMetadata && !local.equals(sample.localAnchor()) || !VoiceClient.worldAnchor(build, local).equals(world)) {
            throw new IllegalStateException("Wrong planting point for " + sample.file() + ": " + local
                    + " -> " + VoiceClient.worldAnchor(build, local) + ", expected " + sample.localAnchor() + " -> " + world);
        }
    }
}
