package local.buildprintvoice;

import com.buildprint.api.BuildprintLibrary;
import com.buildprint.api.BuildprintPlacements;
import com.buildprint.client.gui.PasteScreen;
import com.buildprint.client.paste.PasteService;
import com.buildprint.schematic.LoadedSchematic;
import com.buildprint.schematic.SchematicManager;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.UUID;

final class RedstoneSmoke {
    private static final Logger LOG = LoggerFactory.getLogger("Redstone circuit check");
    private static final List<String> NAMES = List.of("copper compass", "silver rocket", "amber latch",
            "blue counter", "golden ladder", "violet pixel");

    private final VoiceClient bridge;
    private final int trialCount = NAMES.size() * 2;
    private int index;
    private int phase;
    private int ticks;
    private int startedAt;
    private BlockPos base;
    private BlockPos anchor;
    private int activeId;
    private volatile Probe pending;

    RedstoneSmoke(VoiceClient bridge) {
        this.bridge = bridge;
        ServerTickEvents.END_LEVEL_TICK.register(world -> {
            Probe task = pending;
            if (task != null && world.dimension().equals(task.dimension) && !task.complete) task.tick(world);
        });
    }

    void tick(Minecraft client) {
        if (index == trialCount) return;
        ticks++;
        if (!BuildprintLibrary.isAvailable() || ticks < 80) return;
        if (phase == 8) {
            if (ticks < startedAt + 24) return;
            if (!(client.gui.screen() instanceof BlueprintBook book) || book.totalEntries() != NAMES.size()) {
                throw new IllegalStateException("Redstone book should have six entries");
            }
            Screenshot.grab(client.gameDirectory, "redstone-book.png", client.gameRenderer.mainRenderTarget(),
                    1, result -> LOG.info("{}", result.getString()));
            execute(client, client.player.blockPosition(), "close book");
            phase = 0;
        }
        if (base == null) {
            base = client.player.blockPosition();
            execute(client, base, "show me redstone components");
            startedAt = ticks;
            phase = 8;
            return;
        }
        if (phase != 0 && ticks - startedAt > 500) throw new IllegalStateException("Timed out: " + NAMES.get(index / 2));
        if (phase == 0) {
            anchor = base.offset((index % 4 - 1) * 34, 8, (index / 4 + 1) * 34);
            execute(client, anchor, "preview redstone " + NAMES.get(index / 2) + " here");
            startedAt = ticks;
            phase = 1;
            return;
        }
        if (phase == 1) {
            var ids = BuildprintPlacements.ids();
            if (ids.length == 0) return;
            activeId = ids[0];
            LoadedSchematic build = SchematicManager.get(activeId);
            if ((index & 1) == 1) execute(client, anchor, "turn it right 90 degrees");
            if (!VoiceClient.worldAnchor(build, VoiceClient.occupiedAnchor(build)).equals(anchor)) {
                throw new IllegalStateException("Planting point did not survive the turn");
            }
            execute(client, anchor, "show ports");
            for (var port : component(build).ports()) {
                BlockPos p = VoiceClient.worldAnchor(build, port.position());
                String expected = BuildprintPlacements.expectedIn(activeId, p.getX(), p.getY(), p.getZ());
                if (expected == null || (port.input() ? !expected.contains("lever") && !expected.contains("button")
                        : !expected.contains("redstone_lamp"))) {
                    throw new IllegalStateException("Port points at wrong block: " + port.name() + " " + p + " " + expected);
                }
            }
            execute(client, anchor, "make it real");
            if (!(client.gui.screen() instanceof PasteScreen)) throw new IllegalStateException("No paste confirmation");
            client.gui.setScreen(null);
            PasteService.paste(build);
            phase = 2;
            return;
        }
        if (phase == 2) {
            if (PasteService.busy()) return;
            LoadedSchematic build = SchematicManager.get(activeId);
            var local = build.placement();
            var placement = new com.buildprint.schematic.Placement(local.originX, local.originY, local.originZ);
            placement.setRotation(local.rotation);
            placement.setFlipped(local.flipped);
            pending = new Probe(index / 2, client.player.getUUID(), client.level.dimension(),
                    placement, build.schematic().width(), build.schematic().length());
            phase = 3;
            return;
        }
        Probe probe = pending;
        if (probe == null || !probe.complete) return;
        if (probe.failure != null) {
            LOG.error("CIRCUIT FAILED {} rotation {}: {}", NAMES.get(index / 2), (index % 2) * 90, probe.failure);
        } else {
            LOG.info("CIRCUIT PASSED {} rotation {}: {}", NAMES.get(index / 2), (index % 2) * 90, probe.result);
        }
        pending = null;
        execute(client, anchor, "remove the blueprint");
        index++;
        phase = 0;
        if (index == trialCount) LOG.info("REDSTONE SMOKE COMPLETE: {} trials", trialCount);
    }

    private RedstoneComponent component(LoadedSchematic build) {
        try {
            String filename = build.sourcePath().getFileName().toString().replace(".litematic", ".component.json");
            return RedstoneComponent.read(build.sourcePath().resolveSibling(filename));
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private void execute(Minecraft client, BlockPos point, String command) {
        bridge.execute(client, new VoiceClient.Aim(client.level, client.player.blockPosition(), point), command);
    }

    private static final class Probe {
        private final int part;
        private final UUID playerId;
        private final net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension;
        private final com.buildprint.schematic.Placement placement;
        private final int width;
        private final int length;
        private int tick;
        private int initialCounter;
        private int poweredTicks;
        private int litTicks;
        private int assertedPulseTicks;
        private volatile boolean complete;
        private String failure;
        private String result;

        Probe(int part, UUID playerId, net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension,
              com.buildprint.schematic.Placement placement, int width, int length) {
            this.part = part;
            this.playerId = playerId;
            this.dimension = dimension;
            this.placement = placement;
            this.width = width;
            this.length = length;
        }

        void tick(ServerLevel world) {
            try {
                tick++;
                ServerPlayer player = world.getServer().getPlayerList().getPlayer(playerId);
                if (tick < 25) return;
                switch (part) {
                    case 0 -> inverter(world, player);
                    case 1 -> pulse(world, player);
                    case 2 -> latch(world, player);
                    case 3 -> counter(world, player);
                    case 4 -> adder(world, player);
                    case 5 -> display(world, player);
                    default -> throw new IllegalStateException("Unknown trial");
                }
            } catch (RuntimeException e) {
                failure = "tick " + tick + ": " + e.getMessage();
                complete = true;
            }
        }

        private void inverter(ServerLevel world, ServerPlayer player) {
            if (tick == 25) {
                require(lit(world,2,1,1), "input 0 should give output 1");
                lever(world,player,0,2,1,true);
            }
            if (tick == 45) {
                require(!lit(world,2,1,1), "input 1 should give output 0");
                lever(world,player,0,2,1,false);
            }
            if (tick == 65) {
                require(lit(world,2,1,1), "output did not return high");
                pass("0 -> 1; 1 -> 0; 0 -> 1");
            }
        }

        private void pulse(ServerLevel world, ServerPlayer player) {
            if (tick == 25) {
                require(!lit(world,3,2,1), "pulse did not start low");
                lever(world, player, 6,2,1,true);
            }
            if (tick > 25 && tick <= 65) {
                if (world.hasNeighborSignal(pos(3,2,1))) poweredTicks++;
                if (lit(world,3,2,1)) litTicks++;
            }
            if (tick == 65) {
                require(!lit(world,3,2,1), "output still on while trigger held");
                require(poweredTicks == 8, "expected 8 game ticks of power, got " + poweredTicks + "; lamp lit " + litTicks);
                pass("single " + poweredTicks + "-game-tick output pulse with trigger held");
            }
        }

        private void latch(ServerLevel world, ServerPlayer player) {
            if (tick == 25) {
                lever(world,player,3,4,6,true);
                lever(world,player,3,2,10,false);
            }
            if (tick == 48) requireQ(world,false);
            if (tick == 50) lever(world,player,3,2,10,true);
            if (tick == 73) requireQ(world,true);
            if (tick == 75) lever(world,player,3,4,6,false);
            if (tick == 78) lever(world,player,3,2,10,false);
            if (tick == 103) {
                requireQ(world,true);
                pass("write 0, write 1, retain 1 with enable low");
            }
        }

        private void requireQ(ServerLevel world, boolean value) {
            require(lit(world,2,2,2)==value && lit(world,4,2,2)!=value, "Q / inverted Q should be " + value);
        }

        private void counter(ServerLevel world, ServerPlayer player) {
            if (tick == 25) {
                initialCounter = lampBank(world,10,2,2);
                press(world,player,2,2,4);
            }
            if (tick == 65) {
                require(lampBank(world,10,2,2)==((initialCounter+1)&255), "first count: " + initialCounter + " -> " + lampBank(world,10,2,2));
                press(world,player,2,2,4);
            }
            if (tick == 105) {
                require(lampBank(world,10,2,2)==((initialCounter+2)&255), "second count: " + lampBank(world,10,2,2));
                pass(initialCounter + " -> " + ((initialCounter+1)&255) + " -> " + ((initialCounter+2)&255));
            }
        }

        private void adder(ServerLevel world, ServerPlayer player) {
            if (tick == 25 || tick == 55 || tick == 85) {
                int a = tick == 55 ? 255 : tick == 85 ? 1 : 2;
                int b = tick == 25 ? 3 : 1;
                setBank(world,player,2,3,4,a);
                setBank(world,player,2,3,7,b);
                lever(world,player,8,2,6,tick==85);
            }
            if (tick == 54 || tick == 84 || tick == 114) {
                int actual = lampBank(world,10,2,3) + (lit(world,10,19,3) ? 256 : 0);
                int expected = tick == 54 ? 5 : tick == 84 ? 256 : 3;
                require(actual==expected, "sum expected " + expected + ", got " + actual);
                if (tick == 114) pass("2+3=5, 255+1=256, 1+1+carry=3");
            }
        }

        private void display(ServerLevel world, ServerPlayer player) {
            if (tick == 25 || tick == 115) press(world,player,2,6,16);
            if (tick == 70 || tick == 160) require(displayLamps(world)==0, "clear did not blank the display");
            if (tick == 73) press(world,player,2,3,20);
            if (tick == 112) require(displayLamps(world)>0, "plot did not light a pixel");
            if (tick == 160) pass("clear, plot a pixel, clear again");
        }

        private int displayLamps(ServerLevel world) {
            int count=0;
            for (int y=10;y<26;y++) for (int z=2;z<18;z++) if (lit(world,4,y,z)) count++;
            return count;
        }

        private int lampBank(ServerLevel world, int x, int y, int z) {
            int bits=0;
            for (int bit=0;bit<8;bit++) if (lit(world,x,y+2*bit,z)) bits|=1<<bit;
            return bits;
        }

        private void setBank(ServerLevel world,ServerPlayer player,int x,int y,int z,int value) {
            for (int bit=0;bit<8;bit++) lever(world,player,x,y+2*bit,z,(value&(1<<bit))!=0);
        }

        private boolean lit(ServerLevel world,int x,int y,int z) {
            var state=world.getBlockState(pos(x,y,z));
            require(state.hasProperty(BlockStateProperties.LIT), "no lamp at " + x + "," + y + "," + z + ": " + state);
            return state.getValue(BlockStateProperties.LIT);
        }

        private void lever(ServerLevel world,ServerPlayer player,int x,int y,int z,boolean powered) {
            var p=pos(x,y,z);
            var state=world.getBlockState(p);
            if (!(state.getBlock() instanceof LeverBlock lever)) throw new IllegalStateException("missing lever " + x + "," + y + "," + z);
            if (state.getValue(BlockStateProperties.POWERED)!=powered) lever.pull(state,world,p,player);
        }

        private void press(ServerLevel world,ServerPlayer player,int x,int y,int z) {
            var p=pos(x,y,z);
            var state=world.getBlockState(p);
            if (!(state.getBlock() instanceof ButtonBlock button)) throw new IllegalStateException("missing button " + x + "," + y + "," + z);
            button.press(state,world,p,player);
        }

        private BlockPos pos(int x,int y,int z) {
            var point=new BlockPos.MutableBlockPos();
            com.buildprint.schematic.compare.PlacementTransform.worldPos(placement,x,y,z,width,length,point);
            return point.immutable();
        }

        private static void require(boolean condition,String message) {
            if (!condition) throw new IllegalStateException(message);
        }

        private void pass(String description) {
            result=description;
            complete=true;
        }
    }
}
