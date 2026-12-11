package local.buildprintvoice;

import com.buildprint.api.BuildprintLibrary;
import com.buildprint.api.BuildprintPlacements;
import com.buildprint.schematic.SchematicManager;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class MemoryLab {
    private static final Logger LOG = LoggerFactory.getLogger("BuildPrint memory lab");
    private static final int IDLE_TICKS = 200;
    private static final int COMMAND_INTERVAL = 10;
    private static final int CYCLES = 12;
    private final VoiceClient voice;
    private BlockPos start;
    private BlockPos target;
    private int elapsed;
    private int command;
    private int placement = -1;

    MemoryLab(VoiceClient voice) {
        this.voice = voice;
    }

    void tick(Minecraft client) {
        if (!BuildprintLibrary.isAvailable()) return;
        if (start == null) {
            if (client.gui.screen() != null) client.gui.setScreen(null);
            start = client.player.blockPosition().offset(2, 1, 3);
            LOG.info("MEMORY LAB IDLE");
        }
        if (++elapsed < IDLE_TICKS) return;
        if (elapsed == IDLE_TICKS) {
            LOG.info("MEMORY LAB BOAT");
            target = start;
            voice.execute(client, aim(client, target), "show boat brave quarry");
            return;
        }
        if (placement < 0 && command < CYCLES * 3) {
            int[] ids = BuildprintPlacements.ids();
            if (ids.length == 0) return;
            if (ids.length != 1) throw new IllegalStateException("Unexpected placement count " + ids.length);
            placement = ids[0];
            assertAnchor(target);
        }
        int workTicks = elapsed - IDLE_TICKS;
        if (command < CYCLES * 3 && workTicks % COMMAND_INTERVAL == 0) {
            int cycle = command / 3;
            String phrase = switch (command % 3) {
                case 0 -> {
                    target = start.offset((cycle % 4) * 9 - 14, cycle % 5 - 2, (cycle % 3) * 10 - 10);
                    yield "move it here";
                }
                case 1 -> "rotate it right 90 degrees";
                default -> "rotate it left 90 degrees";
            };
            voice.execute(client, aim(client, target), phrase);
            assertAnchor(target);
            int expectedRotation = command % 3 == 1 ? 90 : 0;
            if (BuildprintPlacements.rotation(placement) != expectedRotation) {
                throw new IllegalStateException("Incorrect rotation at command " + command);
            }
            if (++command == CYCLES * 3) {
                voice.execute(client, aim(client, target), "remove");
                if (BuildprintPlacements.ids().length != 0) throw new IllegalStateException("Boat preview was not removed");
                LOG.info("MEMORY LAB SETTLE");
            }
        }
        if (workTicks >= CYCLES * 3 * COMMAND_INTERVAL + IDLE_TICKS) {
            LOG.info("MEMORY LAB PASSED: {} moves, {} rotations, preview removed", CYCLES, CYCLES * 2);
            client.stop();
        }
    }

    private VoiceClient.Aim aim(Minecraft client, BlockPos pos) {
        return new VoiceClient.Aim(client.level, client.player.blockPosition(), pos);
    }

    private void assertAnchor(BlockPos expected) {
        var build = SchematicManager.get(placement);
        if (build == null || !VoiceClient.worldAnchor(build, VoiceClient.occupiedAnchor(build)).equals(expected)) {
            throw new IllegalStateException("Boat did not reach " + expected);
        }
    }
}
