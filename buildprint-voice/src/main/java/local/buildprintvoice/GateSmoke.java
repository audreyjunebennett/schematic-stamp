package local.buildprintvoice;

import com.buildprint.api.BuildprintLibrary;
import com.buildprint.api.BuildprintPlacements;
import com.buildprint.client.gui.PasteScreen;
import com.buildprint.client.paste.PasteService;
import com.buildprint.schematic.Placement;
import com.buildprint.schematic.SchematicManager;
import com.buildprint.schematic.compare.PlacementTransform;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;

final class GateSmoke {
    private static final Logger LOG = LoggerFactory.getLogger("Gate truth-table test");
    private record Case(String stem, String nickname, BlockPos a, BlockPos b, BlockPos output, BlockPos lamp, String table) {
        static Case parse(String line) {
            String[] row = line.split("\\t");
            return new Case(row[0], row[1], pos(row, 2), pos(row, 5), pos(row, 8), pos(row, 11), row[14]);
        }

        private static BlockPos pos(String[] row, int i) {
            return new BlockPos(Integer.parseInt(row[i]), Integer.parseInt(row[i+1]), Integer.parseInt(row[i+2]));
        }
    }

    private final VoiceClient bridge;
    private final ConcurrentLinkedQueue<Probe> probes = new ConcurrentLinkedQueue<>();
    private List<Case> samples;
    private int ticks;
    private int index;
    private int stage;
    private int started;
    private int active;
    private BlockPos target;
    private BlockPos base;

    GateSmoke(VoiceClient bridge) {
        this.bridge = bridge;
        ServerTickEvents.END_LEVEL_TICK.register(world -> {
            if (world.dimension().equals(net.minecraft.world.level.Level.OVERWORLD)) {
                for (Probe probe : probes) if (!probe.done) probe.tick(world);
            }
        });
    }

    void tick(Minecraft client) throws Exception {
        if (stage == 99 || ++ticks < 85 || !BuildprintLibrary.isAvailable()) return;
        if (samples == null) {
            if (client.gui.screen() != null) client.gui.setScreen(null);
            samples = Files.readAllLines(client.gameDirectory.toPath().resolve("gate-cases.tsv")).stream().map(Case::parse).toList();
            base = client.player.blockPosition();
            target = base;
            execute(client, "show me redstone gates");
            started = ticks;
            stage = 4;
            return;
        }
        if (stage == 4) {
            if (ticks < started+20) return;
            if (!(client.gui.screen() instanceof BlueprintBook book) || book.totalEntries() != samples.size()+1) {
                throw new IllegalStateException("Gate book missing entries");
            }
            Screenshot.grab(client.gameDirectory, "gate-book.png", client.gameRenderer.mainRenderTarget(), 1,
                    result -> LOG.info("{}", result.getString()));
            execute(client, "close book");
            stage = 0;
        }
        if (stage == 3) {
            if (probes.stream().anyMatch(probe -> !probe.done)) {
                if (ticks - started > 500) throw new IllegalStateException("Circuit tests timed out");
                return;
            }
            for (Probe probe : probes) {
                if (probe.failure != null) LOG.error("GATE FAILED {} {}°: {}", probe.data.stem(), probe.degrees, probe.failure);
                else LOG.info("GATE PASSED {} {}°: cold 00 and four input combinations, full-strength output",
                        probe.data.stem(), probe.degrees);
            }
            LOG.info("GATE TEST COMPLETE: {} passed of {}", probes.stream().filter(p -> p.failure == null).count(), probes.size());
            stage = 99;
            return;
        }
        Case data = samples.get(index/2);
        if (stage == 0) {
            target = base.offset((index%4-1)*24, 5, (index/4+1)*24);
            execute(client, "preview redstone " + data.nickname() + " here");
            started = ticks;
            stage = 1;
            return;
        }
        if (ticks-started > 200) throw new IllegalStateException("Load/paste timed out: " + data.stem());
        if (stage == 1) {
            int[] ids = BuildprintPlacements.ids();
            if (ids.length == 0) return;
            active = ids[0];
            var build = SchematicManager.get(active);
            if ((index & 1) == 1) execute(client, "turn it right 90 degrees");
            if (!build.sourcePath().getFileName().toString().equals(data.stem()+".litematic")
                    || !VoiceClient.worldAnchor(build, VoiceClient.occupiedAnchor(build)).equals(target)) {
                throw new IllegalStateException("Incorrect gate or planting point");
            }
            execute(client, "show ports");
            execute(client, "make it real");
            if (!(client.gui.screen() instanceof PasteScreen)) throw new IllegalStateException("Missing paste confirmation");
            client.gui.setScreen(null);
            PasteService.paste(build);
            stage = 2;
            return;
        }
        if (PasteService.busy()) return;
        var build = SchematicManager.get(active);
        var live = build.placement();
        var placement = new Placement(live.originX, live.originY, live.originZ);
        placement.setRotation(live.rotation);
        probes.add(new Probe(data, placement, build.schematic().width(), build.schematic().length(),
                client.player.getUUID(), 90*(index&1)));
        execute(client, "remove the blueprint");
        started = ticks;
        stage = ++index == samples.size()*2 ? 3 : 0;
    }

    private void execute(Minecraft client, String command) {
        bridge.execute(client, new VoiceClient.Aim(client.level, client.player.blockPosition(), target), command);
    }

    private static final class Probe {
        private static final int[] VECTORS = {0,1,2,3};
        private final Case data;
        private final Placement placement;
        private final int width, length, degrees;
        private final UUID player;
        private int tick;
        private final StringBuilder errors = new StringBuilder();
        private volatile boolean done;
        private String failure;

        Probe(Case data, Placement placement, int width, int length, UUID player, int degrees) {
            this.data=data; this.placement=placement; this.width=width; this.length=length; this.player=player; this.degrees=degrees;
        }

        void tick(ServerLevel world) {
            try {
                tick++;
                if (tick == 16) check(world, "cold", 0);
                ServerPlayer actor = world.getServer().getPlayerList().getPlayer(player);
                for (int i=0; i<VECTORS.length; i++) {
                    int value=VECTORS[i], start=20+i*26;
                    if (tick==start) {
                        lever(world,actor,data.a(),(value&2)!=0);
                        lever(world,actor,data.b(),(value&1)!=0);
                    }
                    if (tick==start+25) check(world, "input", value);
                }
                if (tick==127) {
                    if (!errors.isEmpty()) failure=errors.toString();
                    done=true;
                }
            } catch (RuntimeException e) {
                failure=e.toString();
                done=true;
            }
        }

        private void check(ServerLevel world, String label, int input) {
            boolean expected=data.table().charAt(input)=='1';
            var lamp=world.getBlockState(point(data.lamp()));
            var output=world.getBlockState(point(data.output()));
            if (!lamp.hasProperty(BlockStateProperties.LIT) || !output.hasProperty(BlockStateProperties.POWERED)) {
                throw new IllegalStateException("Lamp or output repeater missing");
            }
            boolean lit=lamp.getValue(BlockStateProperties.LIT);
            boolean powered=output.getValue(BlockStateProperties.POWERED);
            if (lit!=expected || powered!=expected) {
                errors.append(label).append(' ').append(input).append(" expected ").append(expected)
                        .append("; lamp ").append(lit).append(", output ").append(powered).append(". ");
            }
        }

        private void lever(ServerLevel world, ServerPlayer player, BlockPos local, boolean powered) {
            BlockPos p=point(local);
            var state=world.getBlockState(p);
            if (!(state.getBlock() instanceof LeverBlock lever)) throw new IllegalStateException("Missing lever");
            if (state.getValue(BlockStateProperties.POWERED)!=powered) lever.pull(state,world,p,player);
        }

        private BlockPos point(BlockPos local) {
            var point=new BlockPos.MutableBlockPos();
            PlacementTransform.worldPos(placement,local.getX(),local.getY(),local.getZ(),width,length,point);
            return point.immutable();
        }
    }
}
